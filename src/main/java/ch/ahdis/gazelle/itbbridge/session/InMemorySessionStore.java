package ch.ahdis.gazelle.itbbridge.session;

import ch.ahdis.gazelle.itbbridge.report.ReceivedReport;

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

/**
 * Sessions in memory: gone with the process, unless a {@link Journal} is told of every change
 * ({@link FileSessionStore}). Which store the application uses is decided in {@link SessionStores}.
 */
public class InMemorySessionStore implements SessionStore {

    /**
     * Told of every change of a session, under that session's lock: two calls for one session never overlap and
     * come in the order of the changes (add-container, design D5).
     */
    interface Journal {

        void changed(State state);

        void removed(String sessionId);
    }

    /** A pending interaction and its place in the order of arrival over all sessions. */
    record Held(long arrival, Interaction interaction) {
    }

    /** All of one session, as it is after a change. */
    record State(Session session, Instant created, List<String> waiting, List<ReceivedReport> reports,
                 List<Held> interactions) {
    }

    private static final class Entry {
        final Session session;
        final Instant created;
        final Deque<String> waiting = new ArrayDeque<>();
        final Deque<ReceivedReport> reports = new ArrayDeque<>();
        /** Pending interactions, apart from the waiting receives: never paired with a report. */
        final List<Held> interactions = new ArrayList<>();
        /** Set under the entry's lock when the session is removed: nothing is journalled for it afterwards. */
        boolean removed;

        Entry(Session session, Instant created) {
            this.session = session;
            this.created = created;
        }
    }

    private static final Journal NONE = new Journal() {
        @Override
        public void changed(State state) {
        }

        @Override
        public void removed(String sessionId) {
        }
    };

    private final Map<String, Entry> sessions = new ConcurrentHashMap<>();
    private final AtomicLong arrivals = new AtomicLong();
    private final Journal journal;

    public InMemorySessionStore() {
        this(NONE);
    }

    InMemorySessionStore(Journal journal) {
        this.journal = journal;
    }

    /** Puts back a session as it was journalled; the order of arrival continues after the highest one restored. */
    void restore(State state) {
        Entry entry = new Entry(state.session(), state.created());
        entry.waiting.addAll(state.waiting());
        entry.reports.addAll(state.reports());
        entry.interactions.addAll(state.interactions());
        for (Held held : state.interactions()) {
            arrivals.accumulateAndGet(held.arrival(), Math::max);
        }
        sessions.put(state.session().id(), entry);
    }

    @Override
    public String create(String replyTo, String itbSession) {
        String id = UUID.randomUUID().toString();
        Entry entry = new Entry(new Session(id, replyTo, itbSession), Instant.now());
        synchronized (entry) {
            sessions.put(id, entry);
            changed(entry);
        }
        return id;
    }

    @Override
    public Optional<Session> find(String sessionId) {
        return entry(sessionId).map(entry -> entry.session);
    }

    @Override
    public void remove(String sessionId) {
        Entry entry = sessionId == null ? null : sessions.remove(sessionId);
        if (entry != null) {
            synchronized (entry) {
                entry.removed = true;
                journal.removed(sessionId);
            }
        }
    }

    @Override
    public List<Delivery> addReceive(String sessionId, String callId) {
        return entry(sessionId).map(entry -> {
            synchronized (entry) {
                entry.waiting.add(callId == null ? "" : callId);
                List<Delivery> deliveries = pair(entry);
                changed(entry);
                return deliveries;
            }
        }).orElse(List.of());
    }

    @Override
    public Optional<List<Delivery>> addReport(String sessionId, ReceivedReport report) {
        return entry(sessionId).map(entry -> {
            synchronized (entry) {
                entry.reports.add(report);
                List<Delivery> deliveries = pair(entry);
                changed(entry);
                return deliveries;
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
                changed(entry);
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
                        changed(entry);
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

    /** Called under the entry's lock, after the change. A session that was removed meanwhile stays removed. */
    private void changed(Entry entry) {
        if (journal != NONE && !entry.removed) {
            journal.changed(new State(entry.session, entry.created, List.copyOf(entry.waiting),
                    List.copyOf(entry.reports), List.copyOf(entry.interactions)));
        }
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
