package ch.ahdis.gazelle.itbbridge.session;

import ch.ahdis.gazelle.itbbridge.report.ReceivedReport;

import java.util.List;
import java.util.Optional;

/**
 * The bridge's sessions (design D4). Per session: where ITB wants its notifications, ITB's own session id if it
 * sent one, the receive calls that wait for a report, and the reports that wait for a receive. Adding to either
 * side returns the pairs that are now complete, in order of arrival on each side.
 */
public interface SessionStore {

    record Session(String id, String replyTo, String itbSession) {
    }

    /** A receive and the report it gets. */
    record Delivery(String replyTo, String sessionId, String callId, ReceivedReport report) {
    }

    /** @return the new session's id, unique among all sessions */
    String create(String replyTo, String itbSession);

    Optional<Session> find(String sessionId);

    /** Drops the session with its waiting receives and buffered reports. */
    void remove(String sessionId);

    /** @return the completed pairs; empty also when the session is unknown */
    List<Delivery> addReceive(String sessionId, String callId);

    /** @return the completed pairs, or nothing when the session is unknown */
    Optional<List<Delivery>> addReport(String sessionId, ReceivedReport report);
}
