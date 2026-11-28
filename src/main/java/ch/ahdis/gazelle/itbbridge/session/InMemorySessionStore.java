package ch.ahdis.gazelle.itbbridge.session;

import ch.ahdis.gazelle.itbbridge.report.ReceivedReport;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Sessions in memory: gone with the process. */
@ApplicationScoped
public class InMemorySessionStore implements SessionStore {

    private static final class Entry {
        final Session session;
        final Deque<String> waiting = new ArrayDeque<>();
        final Deque<ReceivedReport> reports = new ArrayDeque<>();

        Entry(Session session) {
            this.session = session;
        }
    }

    private final Map<String, Entry> sessions = new ConcurrentHashMap<>();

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
