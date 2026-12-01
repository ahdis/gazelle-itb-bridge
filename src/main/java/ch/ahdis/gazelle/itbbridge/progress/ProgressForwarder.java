package ch.ahdis.gazelle.itbbridge.progress;

import ch.ahdis.gazelle.itbbridge.Http;
import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Forwards accepted events to ITB's session log, {@code POST {Gitb-Reply-To}/log} (rest/gitb_client.json,
 * operation {@code log}, schema {@code LogRequest}), never on the request thread (design D4).
 *
 * <p>Per session: a label, the number of events accepted and a queue. {@link #accept} appends and, when no drain
 * runs for that session, starts one on a virtual thread; the drain posts the queue's head, then the next, and ends
 * with an empty queue. So one session's entries reach ITB one after the other in the order they were accepted, and
 * sessions do not wait for each other. A post that fails is logged without the event's text and dropped, never
 * retried. Over {@code bridge.progress.max-events} one notice is queued and the rest is dropped (design D7).
 *
 * <p>All of it is in memory only (design D8): nothing here touches the session store's reports, receives or
 * files, and what is queued when the bridge stops is dropped.
 */
@ApplicationScoped
public class ProgressForwarder {

    /** The event's text is logged at DEBUG only: {@code quarkus.log.category."ch.ahdis.gazelle.itbbridge.progress".level}. */
    private static final Logger LOG = Logger.getLogger("ch.ahdis.gazelle.itbbridge.progress");

    /** How an entry is posted: {@link Http#post} in the application, a fake in a unit test. */
    @FunctionalInterface
    interface Poster {
        Http.Answer post(String url, String json, Duration timeout) throws IOException, InterruptedException;
    }

    private record Entry(int number, String replyTo, String level, String line) {
    }

    private static final class State {
        String label = ProgressEvent.DEFAULT_LABEL;
        int accepted;
        boolean draining;
        boolean ended;
        final Queue<Entry> queue = new ArrayDeque<>();
    }

    private final Poster poster;
    private final ObjectMapper mapper;
    private final Predicate<String> known;
    private final int maxEvents;
    private final Duration forwardTimeout;
    private final Map<String, State> states = new ConcurrentHashMap<>();
    private volatile boolean stopped;

    @Inject
    ProgressForwarder(Http http, ObjectMapper mapper, SessionStore sessions,
                      @ConfigProperty(name = "bridge.progress.max-events") int maxEvents,
                      @ConfigProperty(name = "bridge.progress.forward-timeout") Duration forwardTimeout) {
        this(http::post, mapper, session -> sessions.find(session).isPresent(), maxEvents, forwardTimeout);
    }

    /** @param known whether a session still exists: the state of one that does not is not kept */
    ProgressForwarder(Poster poster, ObjectMapper mapper, Predicate<String> known, int maxEvents,
                      Duration forwardTimeout) {
        this.poster = poster;
        this.mapper = mapper;
        this.known = known;
        this.maxEvents = maxEvents;
        this.forwardTimeout = forwardTimeout;
    }

    /** The label of the session's lines from now on: the first simulated role of the sequence that was set up. */
    public void offer(String sessionId, String label) {
        State state = states.computeIfAbsent(sessionId, id -> new State());
        synchronized (state) {
            state.label = label == null || label.isBlank() ? ProgressEvent.DEFAULT_LABEL : label;
        }
    }

    /**
     * Takes an event of a session that exists and returns at once.
     *
     * @param replyTo the session's Gitb-Reply-To; without one the event is dropped
     */
    public void accept(String sessionId, String replyTo, ProgressEvent event) {
        if (stopped) {
            return;
        }
        if (replyTo == null || replyTo.isBlank()) {
            LOG.debugf("progress %s: no Gitb-Reply-To known, event dropped", sessionId);
            return;
        }
        State state = states.computeIfAbsent(sessionId, id -> new State());
        synchronized (state) {
            if (state.ended) {
                return;
            }
            int number = ++state.accepted;
            if (number <= maxEvents) {
                state.queue.add(new Entry(number, replyTo, event.level(), event.line(state.label)));
            } else if (number == maxEvents + 1) {
                LOG.warnf("progress %s: more than %d events, the rest is dropped", sessionId, maxEvents);
                state.queue.add(new Entry(number, replyTo, "WARNING", ProgressEvent.prefix(state.label)
                        + "further progress events are not shown (limit " + maxEvents + ")"));
            } else {
                state.accepted = maxEvents + 1;   // counted no further: it cannot overflow
                return;
            }
            if (!state.draining) {
                state.draining = true;
                Thread.ofVirtual().name("bridge-progress-" + sessionId).start(() -> drain(sessionId, state));
            }
        }
    }

    /** The session has ended ({@code finalize}): what is not yet forwarded is dropped, the state removed. */
    public void end(String sessionId) {
        State state = sessionId == null ? null : states.remove(sessionId);
        if (state != null) {
            synchronized (state) {
                state.ended = true;
                state.queue.clear();
            }
        }
    }

    private void drain(String sessionId, State state) {
        while (true) {
            Entry entry;
            synchronized (state) {
                entry = stopped ? null : state.queue.poll();
                if (entry == null) {
                    state.draining = false;
                    break;
                }
            }
            post(sessionId, entry);
        }
        // an event that came in while its session was being finalized made a state of its own: it goes here
        if (!known.test(sessionId)) {
            end(sessionId);
        }
    }

    private void post(String sessionId, Entry entry) {
        try {
            ObjectNode request = mapper.createObjectNode();
            request.put("sessionId", sessionId);
            request.put("level", entry.level());
            request.put("message", entry.line());
            LOG.debugf("progress %s #%d: %s", sessionId, entry.number(), entry.line());
            Http.Answer answer = poster.post(entry.replyTo().replaceAll("/+$", "") + "/log",
                    mapper.writeValueAsString(request), forwardTimeout);
            if (answer.is2xx()) {
                LOG.infof("progress %s #%d %s -> HTTP %d", sessionId, entry.number(), entry.level(), answer.status());
            } else {
                LOG.warnf("progress %s #%d %s -> HTTP %d, dropped", sessionId, entry.number(), entry.level(),
                        answer.status());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOG.warnf("progress %s #%d %s not forwarded, dropped: %s", sessionId, entry.number(), entry.level(), e);
        }
    }

    /** The number of sessions with progress state; for tests. */
    int sessions() {
        return states.size();
    }

    @PreDestroy
    void stop() {
        stopped = true;
        states.clear();
    }
}
