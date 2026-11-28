package ch.ahdis.gazelle.itbbridge.session;

import ch.ahdis.gazelle.itbbridge.report.ReceivedReport;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Sessions in memory: gone with the process. */
@ApplicationScoped
public class InMemorySessionStore implements SessionStore {

    private static final class Entry {
        final Session session;
        final Deque<String> waiting = new ArrayDeque<>();
        final Deque<ReceivedReport> reports = new ArrayDeque<>();
        /** Pending interactions, apart from the waiting receives: never paired with a report. */
        final List<Held> interactions = new ArrayList<>();

        Entry(Session session) {
            this.session = session;
        }
    }

    /** A pending interaction and its place in the order of arrival over all sessions. */
    private record Held(long arrival, Interaction interaction) {
    }

    private final Map<String, Entry> sessions = new ConcurrentHashMap<>();
    private final AtomicLong arrivals = new AtomicLong();

    @Override
    public String create(String replyTo, String itbSession) {
        String id = UUID.randomUUID().toString();
        sessions.put(id, new Entry(new Session(id, replyTo, itbSession)));
        return id;
    }

    @Override
    public Optional<Session> find(String sessionId) {
        return entry(sessionId).map(entry -> entry.session);
    }

    @Override
    public void remove(String sessionId) {
        if (sessionId != null) {
            sessions.remove(sessionId);
        }
    }

    @Override
    public List<Delivery> addReceive(String sessionId, String callId) {
        return entry(sessionId).map(entry -> {
            synchronized (entry) {
                entry.waiting.add(callId == null ? "" : callId);
                return pair(entry);
            }
        }).orElse(List.of());
    }

    @Override
    public Optional<List<Delivery>> addReport(String sessionId, ReceivedReport report) {
        return entry(sessionId).map(entry -> {
            synchronized (entry) {
                entry.reports.add(report);
                return pair(entry);
            }
        });
    }

    @Override
    public Optional<Interaction> addInteraction(String sessionId, String callId, String replyTo,
                                                Map<String, String> inputs) {
        return entry(sessionId).map(entry -> {
            synchronized (entry) {
                // an entry removed since it was found takes the interaction with it: unreachable, as wanted
                Interaction interaction = new Interaction(UUID.randomUUID().toString(), entry.session.id(),
                        callId == null ? "" : callId,
                        replyTo == null || replyTo.isBlank() ? entry.session.replyTo() : replyTo, Instant.now(),
                        Collections.unmodifiableMap(new LinkedHashMap<>(inputs)));
                entry.interactions.add(new Held(arrivals.incrementAndGet(), interaction));
                return interaction;
            }
        });
    }

    @Override
    public List<Interaction> interactions(String itbSession) {
        List<Held> all = new ArrayList<>();
        for (Entry entry : sessions.values()) {
            synchronized (entry) {
                all.addAll(entry.interactions);
            }
        }
        return all.stream().sorted(Comparator.comparingLong(Held::arrival)).map(Held::interaction)
                .filter(interaction -> itbSession == null || itbSession.isEmpty()
                        || itbSession.equals(interaction.inputs().get("itbSession")))
                .toList();
    }

    /** Walks the sessions: there are as many as ITB sessions running at once, so no second index (design D2). */
    @Override
    public Optional<Interaction> takeInteraction(String id) {
        if (id == null) {
            return Optional.empty();
        }
        for (Entry entry : sessions.values()) {
            synchronized (entry) {
                for (Iterator<Held> held = entry.interactions.iterator(); held.hasNext(); ) {
                    Interaction interaction = held.next().interaction();
                    if (interaction.id().equals(id)) {
                        held.remove();
                        return Optional.of(interaction);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private Optional<Entry> entry(String sessionId) {
        return sessionId == null ? Optional.empty() : Optional.ofNullable(sessions.get(sessionId));
    }

    /** While both sides have one, the head of each makes a pair. Called under the entry's lock. */
    private static List<Delivery> pair(Entry entry) {
        List<Delivery> deliveries = new ArrayList<>();
        while (!entry.waiting.isEmpty() && !entry.reports.isEmpty()) {
            deliveries.add(new Delivery(entry.session.replyTo(), entry.session.id(), entry.waiting.poll(),
                    entry.reports.poll()));
        }
        return deliveries;
    }
}
