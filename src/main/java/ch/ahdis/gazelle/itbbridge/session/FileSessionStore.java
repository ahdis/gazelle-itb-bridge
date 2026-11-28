package ch.ahdis.gazelle.itbbridge.session;

import ch.ahdis.gazelle.itbbridge.report.ReceivedReport;
import ch.ahdis.gazelle.itbbridge.session.InMemorySessionStore.Held;
import ch.ahdis.gazelle.itbbridge.session.InMemorySessionStore.State;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Sessions that survive a restart (add-container, design D5): the store in memory, and one JSON file per session
 * in a directory, {@code <session id>.json}, written whole after every change of that session and deleted on
 * finalize. The file is written under the session's lock, so the order of the files' states is the order of the
 * changes; there is no second lock and no state shared between sessions.
 *
 * <p>A file is written to a temporary one and moved over the old one: it is the old state or the new, never half
 * of one. Directory mode 700, files 600: an instruction or a report may hold a test system's token.
 *
 * <p>A write that fails is logged, the request is served from memory, and the store is not ready until a write
 * succeeds again.
 */
public class FileSessionStore implements SessionStore, InMemorySessionStore.Journal {

    private static final Logger LOG = Logger.getLogger(FileSessionStore.class);

    static final int VERSION = 1;
    private static final String SUFFIX = ".json";
    /** The session ids are UUIDs the bridge made; a file of any other name is not one of its sessions. */
    private static final Pattern SESSION_FILE = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.json");
    private static final boolean POSIX = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");

    private final Path dir;
    private final ObjectMapper mapper;
    private final InMemorySessionStore memory = new InMemorySessionStore(this);
    /** False from a failed write, delete or load until the next write or delete that succeeds. */
    private volatile boolean ready = true;

    /**
     * Opens the directory, creating it if need be, and loads the sessions in it.
     *
     * @param mapper reads the buffered reports as the callback does, so it must be the application's
     * @param maxAge sessions created longer ago are deleted instead of loaded
     */
    public FileSessionStore(Path dir, Duration maxAge, ObjectMapper mapper) {
        this.dir = dir;
        this.mapper = mapper;
        load(maxAge);
    }

    // --- loading

    private void load(Duration maxAge) {
        List<Path> files;
        try {
            if (POSIX) {
                Files.createDirectories(dir, PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rwx------")));
            } else {
                Files.createDirectories(dir);
            }
            try (Stream<Path> listed = Files.list(dir)) {
                files = listed.filter(file -> SESSION_FILE.matcher(file.getFileName().toString()).matches())
                        .sorted().toList();
            }
        } catch (IOException | RuntimeException e) {
            ready = false;
            LOG.errorf("session store %s cannot be read, sessions are in memory only: %s", dir, e);
            return;
        }
        Instant oldest = Instant.now().minus(maxAge);
        int loaded = 0;
        for (Path file : files) {
            State state;
            try {
                state = read(file);
            } catch (IOException | RuntimeException e) {
                setAside(file, e);
                continue;
            }
            if (state.created().isBefore(oldest)) {
                LOG.infof("session %s was created %s, longer ago than bridge.store.max-age (%s): removed",
                        state.session().id(), state.created(), maxAge);
                removed(state.session().id());
                continue;
            }
            memory.restore(state);
            loaded++;
            LOG.infof("session %s loaded: %d waiting receive(s), %d buffered report(s), %d pending interaction(s)",
                    state.session().id(), state.waiting().size(), state.reports().size(),
                    state.interactions().size());
        }
        LOG.infof("session store %s: %d session(s) loaded", dir, loaded);
    }

    /** A file that cannot be read is kept under another name, for inspection, and is not a session. */
    private void setAside(Path file, Exception why) {
        Path aside = file.resolveSibling(file.getFileName() + ".corrupt");
        try {
            Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING);
            LOG.errorf("session file %s cannot be read and is now %s; its session is not offered: %s",
                    file.getFileName(), aside.getFileName(), why);
        } catch (IOException e) {
            LOG.errorf("session file %s cannot be read (%s) and could not be renamed: %s", file.getFileName(), why, e);
        }
    }

    private State read(Path file) throws IOException {
        JsonNode json = mapper.readTree(Files.readString(file));
        if (json == null || !json.isObject()) {
            throw new IOException("not a JSON object");
        }
        if (json.path("version").asInt(-1) != VERSION) {
            throw new IOException("version " + json.path("version") + ", this bridge reads " + VERSION);
        }
        String id = text(json, "id");
        String name = file.getFileName().toString();
        if (!name.substring(0, name.length() - SUFFIX.length()).equals(id)) {
            throw new IOException("the file names session " + id);
        }
        List<String> waiting = new ArrayList<>();
        json.path("waiting").forEach(callId -> waiting.add(callId.asText()));
        List<ReceivedReport> reports = new ArrayList<>();
        json.path("reports").forEach(report -> reports.add(ReceivedReport.read(report.asText(), mapper)));
        List<Held> interactions = new ArrayList<>();
        for (JsonNode held : json.path("interactions")) {
            Map<String, String> inputs = new LinkedHashMap<>();
            held.path("inputs").properties().forEach(input -> inputs.put(input.getKey(), input.getValue().asText()));
            interactions.add(new Held(held.path("arrival").asLong(), new Interaction(required(held, "id"), id,
                    held.path("callId").asText(""), text(held, "replyTo"), Instant.parse(required(held, "since")),
                    java.util.Collections.unmodifiableMap(inputs))));
        }
        return new State(new Session(id, text(json, "replyTo"), text(json, "itbSession")),
                Instant.parse(required(json, "created")), waiting, reports, interactions);
    }

    private static String text(JsonNode object, String name) {
        JsonNode value = object.get(name);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static String required(JsonNode object, String name) throws IOException {
        String value = text(object, name);
        if (value == null) {
            throw new IOException("no " + name);
        }
        return value;
    }

    // --- the journal: called under the session's lock

    @Override
    public void changed(State state) {
        String id = state.session().id();
        ObjectNode json = mapper.createObjectNode();
        json.put("version", VERSION);
        json.put("id", id);
        json.put("replyTo", state.session().replyTo());
        json.put("itbSession", state.session().itbSession());
        json.put("created", state.created().toString());
        ArrayNode waiting = json.putArray("waiting");
        state.waiting().forEach(waiting::add);
        // the report's text: read again at load it gives the report, and so the TAR, it gave when it arrived
        ArrayNode reports = json.putArray("reports");
        state.reports().forEach(report -> reports.add(report.text()));
        ArrayNode interactions = json.putArray("interactions");
        for (Held held : state.interactions()) {
            ObjectNode node = interactions.addObject();
            node.put("id", held.interaction().id());
            node.put("callId", held.interaction().callId());
            node.put("replyTo", held.interaction().replyTo());
            node.put("since", held.interaction().since().toString());
            node.put("arrival", held.arrival());
            ObjectNode inputs = node.putObject("inputs");
            held.interaction().inputs().forEach(inputs::put);
        }
        Path file = dir.resolve(id + SUFFIX);
        Path temporary = dir.resolve(id + SUFFIX + ".tmp");
        try {
            Files.deleteIfExists(temporary);
            Files.createFile(temporary, ownerOnly());
            Files.writeString(temporary, mapper.writeValueAsString(json));
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            ready = true;
        } catch (IOException | RuntimeException e) {
            ready = false;
            LOG.errorf("session %s could not be written to %s, it is in memory only: %s", id, dir, e);
        }
    }

    @Override
    public void removed(String sessionId) {
        try {
            Files.deleteIfExists(dir.resolve(sessionId + SUFFIX));
            ready = true;
        } catch (IOException | RuntimeException e) {
            ready = false;
            LOG.errorf("session %s could not be deleted from %s: %s", sessionId, dir, e);
        }
    }

    private static FileAttribute<?>[] ownerOnly() {
        return POSIX
                ? new FileAttribute<?>[] {PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))}
                : new FileAttribute<?>[0];
    }

    @Override
    public boolean ready() {
        return ready;
    }

    // --- the store: the one in memory, which journals to this

    @Override
    public String create(String replyTo, String itbSession) {
        return memory.create(replyTo, itbSession);
    }

    @Override
    public Optional<Session> find(String sessionId) {
        return memory.find(sessionId);
    }

    @Override
    public void remove(String sessionId) {
        memory.remove(sessionId);
    }

    @Override
    public List<Delivery> addReceive(String sessionId, String callId) {
        return memory.addReceive(sessionId, callId);
    }

    @Override
    public Optional<List<Delivery>> addReport(String sessionId, ReceivedReport report) {
        return memory.addReport(sessionId, report);
    }

    @Override
    public Optional<Interaction> addInteraction(String sessionId, String callId, String replyTo,
                                                Map<String, String> inputs) {
        return memory.addInteraction(sessionId, callId, replyTo, inputs);
    }

    @Override
    public List<Interaction> interactions(String itbSession) {
        return memory.interactions(itbSession);
    }

    @Override
    public Optional<Interaction> takeInteraction(String id) {
        return memory.takeInteraction(id);
    }
}
