package ch.ahdis.gazelle.itbbridge;

import ch.ahdis.gazelle.itbbridge.report.ReceivedReport;
import ch.ahdis.gazelle.itbbridge.report.ReportMapper;
import ch.ahdis.gazelle.itbbridge.session.FileSessionStore;
import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import ch.ahdis.gazelle.itbbridge.session.SessionStore.Delivery;
import ch.ahdis.gazelle.itbbridge.session.SessionStore.Interaction;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gitb.model.tr.TAR;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capability session-persistence, without Quarkus: what a store opened on a directory finds of the sessions
 * another one wrote there, which is what a restart is. The mapper is a plain one: the reports here are read from
 * the JSON tree, which is one of the two ways a report is read.
 */
class FileSessionStoreTest {

    static final ObjectMapper JSON = new ObjectMapper();
    static final Duration DAY = Duration.ofHours(24);

    @TempDir
    Path dir;

    private SessionStore open() {
        return new FileSessionStore(dir, DAY, JSON);
    }

    private static Map<String, String> inputs(String itbSession) {
        Map<String, String> inputs = new LinkedHashMap<>();
        inputs.put("interaction", "acknowledge");
        inputs.put("itbSession", itbSession);
        inputs.put("instruction", "Run your client\n(issuer http://127.0.0.1:8102/iua/x; then acknowledge)");
        return inputs;
    }

    private Path file(String session) {
        return dir.resolve(session + ".json");
    }

    private JsonNode onDisk(String session) throws IOException {
        return JSON.readTree(Files.readString(file(session)));
    }

    private List<String> names() throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    private static JsonNode tarWithoutDate(ReceivedReport report) {
        TAR tar = ReportMapper.toTar(report);
        tar.setDate(null);
        return JSON.valueToTree(tar);
    }

    // --- A session is kept on disk

    @Test
    void aSessionIsOnDiskFromInitiateOn() throws IOException {
        SessionStore store = open();
        String session = store.create("http://itb/callback", "itb-1");
        JsonNode json = onDisk(session);
        assertEquals(1, json.get("version").asInt());
        assertEquals(session, json.get("id").asText());
        assertEquals("http://itb/callback", json.get("replyTo").asText());
        assertEquals("itb-1", json.get("itbSession").asText());
        assertTrue(Duration.between(Instant.parse(json.get("created").asText()), Instant.now()).getSeconds() < 60);
        assertEquals(0, json.get("waiting").size());
        assertEquals(0, json.get("reports").size());
        assertEquals(0, json.get("interactions").size());
        assertEquals(List.of(session + ".json"), names());
    }

    @Test
    void aPendingInteractionIsOnDisk() throws IOException {
        SessionStore store = open();
        String session = store.create("http://itb/callback", "itb-1");
        Interaction held = store.addInteraction(session, "c2", null, inputs("itb-1")).orElseThrow();
        JsonNode interaction = onDisk(session).get("interactions").get(0);
        assertEquals(held.id(), interaction.get("id").asText());
        assertEquals("c2", interaction.get("callId").asText());
        assertEquals("http://itb/callback", interaction.get("replyTo").asText());
        assertEquals(held.since().toString(), interaction.get("since").asText());
        assertEquals(inputs("itb-1"), JSON.convertValue(interaction.get("inputs"), LinkedHashMap.class));
    }

    @Test
    void theDirectoryAndTheFilesAreTheOwnersOnly() throws IOException {
        Path fresh = dir.resolve("sessions");
        SessionStore store = new FileSessionStore(fresh, DAY, JSON);
        String session = store.create("r", null);
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(fresh)));
        assertEquals("rw-------", PosixFilePermissions.toString(
                Files.getPosixFilePermissions(fresh.resolve(session + ".json"))));
    }

    // --- Sessions are loaded at start

    @Test
    void aPendingInteractionSurvivesARestart() {
        SessionStore before = open();
        String session = before.create("http://itb/callback", "itb-1");
        Interaction held = before.addInteraction(session, "c2", null, inputs("itb-1")).orElseThrow();

        SessionStore after = open();
        assertEquals(new SessionStore.Session(session, "http://itb/callback", "itb-1"),
                after.find(session).orElseThrow());
        assertEquals(List.of(held), after.interactions(null), "same id, since, callId, reply address and inputs");
        assertEquals(List.of(held), after.interactions("itb-1"));
        assertEquals(Optional.of(held), after.takeInteraction(held.id()));
    }

    @Test
    void aWaitingReceiveSurvivesARestart() {
        SessionStore before = open();
        String session = before.create("http://itb/callback", null);
        assertEquals(List.of(), before.addReceive(session, "c1"));

        SessionStore after = open();
        ReceivedReport report = ReceivedReport.read("{\"result\": \"PASSED\"}", JSON);
        List<Delivery> deliveries = after.addReport(session, report).orElseThrow();
        assertEquals(List.of(new Delivery("http://itb/callback", session, "c1", report)), deliveries);
        assertEquals(List.of(), open().addReceive(session, "c9"), "the pair is gone from disk: nothing twice");
    }

    @Test
    void aBufferedReportSurvivesARestartAndGivesTheSameTar() throws IOException {
        String body = "{\"result\":\"FAILED\",\"sequenceId\":\"s\",\"transactionReports\":"
                + "[{\"transaction\":\"ITI-71\",\"result\":\"FAILED\",\"note\":\"n\"}],\"more\":1.50}";
        SessionStore before = open();
        String session = before.create("http://itb/callback", null);
        ReceivedReport received = ReceivedReport.read(body, JSON);
        assertEquals(Optional.of(List.of()), before.addReport(session, received));
        assertEquals(1, onDisk(session).get("reports").size());

        List<Delivery> deliveries = open().addReceive(session, "c1");
        assertEquals(1, deliveries.size());
        ReceivedReport loaded = deliveries.get(0).report();
        assertEquals(received.text(), loaded.text());
        assertEquals(received.refusal(), loaded.refusal());
        assertEquals(tarWithoutDate(received), tarWithoutDate(loaded), "the TAR after a restart is the TAR without one");
        assertEquals(0, onDisk(session).get("reports").size());
    }

    @Test
    void aBodyThatIsNotJsonSurvivesAsItCame() {
        SessionStore before = open();
        String session = before.create("r", null);
        before.addReport(session, ReceivedReport.read("oops {", JSON));
        ReceivedReport loaded = open().addReceive(session, "c1").get(0).report();
        assertEquals("oops {", loaded.text());
        assertFalse(loaded.isJsonObject());
    }

    @Test
    void theOrderOfArrivalSurvivesARestartAndGoesOn() {
        SessionStore before = open();
        String one = before.create("r", null);
        String two = before.create("r", null);
        List<Interaction> added = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            added.add(before.addInteraction(i % 2 == 0 ? one : two, "c" + i, null, inputs("itb-" + i)).orElseThrow());
        }
        SessionStore after = open();
        assertEquals(added, after.interactions(null));
        added.add(after.addInteraction(one, "c6", null, inputs("itb-6")).orElseThrow());
        assertEquals(added, after.interactions(null), "one that arrives after the restart is listed last");
        assertEquals(added, open().interactions(null));
    }

    // --- What has ended is removed from disk

    @Test
    void finalizeLeavesNothingOnDisk() throws IOException {
        SessionStore store = open();
        String session = store.create("r", null);
        store.addInteraction(session, "c2", null, inputs("itb-1"));
        store.addReceive(session, "c1");
        store.remove(session);
        assertEquals(List.of(), names());
        SessionStore after = open();
        assertTrue(after.find(session).isEmpty());
        assertEquals(List.of(), after.interactions(null));
    }

    @Test
    void aCompletedInteractionIsNotOfferedAgain() throws IOException {
        SessionStore store = open();
        String session = store.create("r", null);
        Interaction held = store.addInteraction(session, "c2", null, inputs("itb-1")).orElseThrow();
        assertEquals(Optional.of(held), store.takeInteraction(held.id()));
        assertEquals(0, onDisk(session).get("interactions").size());
        SessionStore after = open();
        assertEquals(List.of(), after.interactions(null));
        assertEquals(Optional.empty(), after.takeInteraction(held.id()));
        assertTrue(after.find(session).isPresent(), "the session goes on");
    }

    // --- A completion is applied once

    @RepeatedTest(20)
    void completedTwiceAtTheSameTime() throws Exception {
        SessionStore store = open();
        String session = store.create("r", null);
        String id = store.addInteraction(session, "c1", null, inputs("itb-1")).orElseThrow().id();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Optional<Interaction>>> taken = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                taken.add(pool.submit(() -> {
                    go.await();
                    return store.takeInteraction(id);
                }));
            }
            go.countDown();
            int got = 0;
            for (Future<Optional<Interaction>> one : taken) {
                got += one.get().isPresent() ? 1 : 0;
            }
            assertEquals(1, got);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(0, onDisk(session).get("interactions").size());
        assertEquals(List.of(session + ".json"), names());
    }

    // --- A file the bridge cannot read

    @Test
    void oneCorruptFileAmongTwo() throws IOException {
        SessionStore before = open();
        String intact = before.create("r", null);
        Interaction held = before.addInteraction(intact, "c2", null, inputs("itb-1")).orElseThrow();
        String cut = before.create("r", null);
        before.addInteraction(cut, "c3", null, inputs("itb-2"));
        String whole = Files.readString(file(cut));
        Files.writeString(file(cut), whole.substring(0, whole.length() / 2));

        SessionStore after = open();
        assertTrue(after.ready(), "one file that cannot be read does not make the store not ready");
        assertEquals(List.of(held), after.interactions(null));
        assertTrue(after.find(cut).isEmpty());
        assertEquals(List.of(intact + ".json", cut + ".json.corrupt").stream().sorted().toList(), names());
        assertEquals(whole.substring(0, whole.length() / 2), Files.readString(dir.resolve(cut + ".json.corrupt")));
        assertEquals(List.of(held), open().interactions(null), "and it is not read again at the next start");
    }

    @Test
    void aFileOfAnotherVersionIsSetAside() throws IOException {
        SessionStore before = open();
        String session = before.create("r", null);
        Files.writeString(file(session), Files.readString(file(session)).replace("\"version\":1", "\"version\":2"));
        SessionStore after = open();
        assertTrue(after.find(session).isEmpty());
        assertEquals(List.of(session + ".json.corrupt"), names());
    }

    @Test
    void aFileThatNamesAnotherSessionIsSetAside() throws IOException {
        SessionStore before = open();
        String one = before.create("r", null);
        String two = before.create("r", null);
        Files.copy(file(one), file(two), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        SessionStore after = open();
        assertTrue(after.find(one).isPresent());
        assertTrue(after.find(two).isEmpty());
        assertTrue(names().contains(two + ".json.corrupt"));
    }

    @Test
    void aFileOfAnotherNameIsIgnored() throws IOException {
        Files.writeString(dir.resolve("notes.json"), "{}");
        Files.writeString(dir.resolve("README"), "not a session");
        SessionStore store = open();
        assertTrue(store.ready());
        assertEquals(List.of("README", "notes.json"), names());
    }

    // --- Old sessions are dropped at start

    @Test
    void aSessionFromLastWeekIsRemovedAtStart() throws IOException {
        SessionStore before = open();
        String old = before.create("r", null);
        before.addInteraction(old, "c1", null, inputs("itb-old"));
        String recent = before.create("r", null);
        Interaction held = before.addInteraction(recent, "c2", null, inputs("itb-recent")).orElseThrow();
        ObjectNode json = (ObjectNode) onDisk(old);
        json.put("created", Instant.now().minus(8, ChronoUnit.DAYS).toString());
        Files.writeString(file(old), JSON.writeValueAsString(json));

        SessionStore after = open();
        assertTrue(after.find(old).isEmpty());
        assertTrue(after.find(recent).isPresent());
        assertEquals(List.of(held), after.interactions(null));
        assertEquals(List.of(recent + ".json"), names());
    }

    @Test
    void aRunningStoreKeepsASessionWhateverItsAge() {
        SessionStore store = new FileSessionStore(dir, Duration.ZERO, JSON);
        String session = store.create("r", null);
        assertTrue(store.find(session).isPresent(), "the age is looked at when the bridge starts, not later");
        assertTrue(new FileSessionStore(dir, Duration.ZERO, JSON).find(session).isEmpty());
    }

    // --- A write that fails

    @Test
    void aWriteThatFailsIsServedFromMemoryAndTheStoreIsNotReadyUntilOneSucceeds() throws IOException {
        Assumptions.assumeFalse("root".equals(System.getProperty("user.name")), "root writes everywhere");
        SessionStore store = open();
        assertTrue(store.ready());
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("r-x------"));
        String session;
        try {
            session = store.create("http://itb/callback", "itb-1");
            assertFalse(store.ready());
            assertEquals("http://itb/callback", store.find(session).orElseThrow().replyTo());
            assertTrue(store.addInteraction(session, "c2", null, inputs("itb-1")).isPresent());
            assertEquals(1, store.interactions("itb-1").size());
            assertEquals(List.of(), names());
        } finally {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
        }
        assertFalse(store.ready(), "not ready until a write succeeds");
        store.addReceive(session, "c1");
        assertTrue(store.ready());
        JsonNode json = onDisk(session);
        assertEquals(1, json.get("interactions").size(), "the file is the whole session, also what it missed");
        assertEquals("c1", json.get("waiting").get(0).asText());
    }

    @Test
    void aDirectoryThatCannotBeMadeLeavesTheSessionsInMemoryAndTheStoreNotReady() throws IOException {
        Path file = dir.resolve("a-file");
        Files.writeString(file, "x");
        SessionStore store = new FileSessionStore(file.resolve("sessions"), DAY, JSON);
        assertFalse(store.ready());
        String session = store.create("r", null);
        assertTrue(store.find(session).isPresent());
        assertFalse(store.ready());
    }
}
