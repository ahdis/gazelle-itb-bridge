package ch.ahdis.gazelle.itbbridge.session;

import ch.ahdis.gazelle.itbbridge.report.ReceivedReport;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The bridge's sessions (design D4). Per session: where ITB wants its notifications, ITB's own session id if it
 * sent one, the receive calls that wait for a report, and the reports that wait for a receive. Adding to either
 * side returns the pairs that are now complete, in order of arrival on each side.
 *
 * <p>A session also holds its pending interactions (add-interaction-relay, design D2): delegated interact steps
 * that wait to be completed. They are apart from the waiting receives, are never paired with a report, and go
 * with the session. Every operation on them is atomic.
 */
public interface SessionStore {

    record Session(String id, String replyTo, String itbSession) {
    }

    /** A receive and the report it gets. */
    record Delivery(String replyTo, String sessionId, String callId, ReceivedReport report) {
    }

    /**
     * A delegated interact step that waits to be completed.
     *
     * @param sessionId the bridge session of the receive that brought it
     * @param callId    the callId of that receive, which the completion notifies
     * @param replyTo   where the completion is notified, or null when neither the receive nor the session had one
     * @param inputs    the step's handlerConfig inputs by name, in order
     */
    record Interaction(String id, String sessionId, String callId, String replyTo, Instant since,
                       Map<String, String> inputs) {
    }

    /** @return the new session's id, unique among all sessions */
    String create(String replyTo, String itbSession);

    Optional<Session> find(String sessionId);

    /** Drops the session with its waiting receives, buffered reports and pending interactions. */
    void remove(String sessionId);

    /** @return the completed pairs; empty also when the session is unknown */
    List<Delivery> addReceive(String sessionId, String callId);

    /** @return the completed pairs, or nothing when the session is unknown */
    Optional<List<Delivery>> addReport(String sessionId, ReceivedReport report);

    /**
     * Holds a delegated interact step in its session.
     *
     * @param replyTo the Gitb-Reply-To of the receive; null or blank for the session's
     * @return the pending interaction, with a new id; nothing when the session is unknown
     */
    Optional<Interaction> addInteraction(String sessionId, String callId, String replyTo, Map<String, String> inputs);

    /**
     * @param itbSession only those whose input {@code itbSession} has this value; null or empty for all
     * @return a snapshot of the pending interactions of all sessions, in order of arrival
     */
    List<Interaction> interactions(String itbSession);

    /** Removes a pending interaction: of several callers with one id, one gets it. */
    Optional<Interaction> takeInteraction(String id);

    /**
     * Whether the store can take a session and keep it (add-container, design D2): always for sessions in memory;
     * for sessions on disk, when they were loaded and the last write succeeded.
     */
    default boolean ready() {
        return true;
    }
}
