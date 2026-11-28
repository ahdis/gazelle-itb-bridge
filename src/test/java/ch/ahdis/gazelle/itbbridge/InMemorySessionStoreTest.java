package ch.ahdis.gazelle.itbbridge;

import ch.ahdis.gazelle.itbbridge.report.ReceivedReport;
import ch.ahdis.gazelle.itbbridge.session.InMemorySessionStore;
import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import ch.ahdis.gazelle.itbbridge.session.SessionStore.Interaction;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The pending interactions of the session store (add-interaction-relay, design D2 and D7), without Quarkus.
 * {@link FileSessionStoreContractTest} runs the same tests against the store on disk.
 */
class InMemorySessionStoreTest {

    SessionStore store;

    SessionStore newStore() {
        return new InMemorySessionStore();
    }

    @BeforeEach
    void open() {
        store = newStore();
    }

    private static Map<String, String> inputs(String itbSession) {
        Map<String, String> inputs = new LinkedHashMap<>();
        inputs.put("interaction", "acknowledge");
        inputs.put("itbSession", itbSession);
        inputs.put("instruction", "Run your client");
        return inputs;
    }

    @Test
    void anInteractionIsAddedWithWhatItNeedsToBeCompleted() {
        String session = store.create("http://itb/callback", "itb-1");
        Interaction held = store.addInteraction(session, "c2", null, inputs("itb-1")).orElseThrow();
        assertNotNull(held.id());
        assertEquals(session, held.sessionId());
        assertEquals("c2", held.callId());
        assertEquals("http://itb/callback", held.replyTo(), "the session's reply address");
        assertNotNull(held.since());
        assertEquals(List.of("interaction", "itbSession", "instruction"), List.copyOf(held.inputs().keySet()));
        assertEquals(List.of(held), store.interactions(null));
    }

    @Test
    void theReplyAddressOfTheReceiveComesFirst() {
        String session = store.create("http://itb/callback", null);
        assertEquals("http://itb2/callback",
                store.addInteraction(session, "c2", "http://itb2/callback", inputs("itb-1")).orElseThrow().replyTo());
        assertEquals("http://itb/callback",
                store.addInteraction(session, "c3", " ", inputs("itb-1")).orElseThrow().replyTo());
    }

    @Test
    void theListIsInOrderOfArrivalOverAllSessions() {
        String one = store.create("r", null);
        String two = store.create("r", null);
        List<Interaction> added = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            added.add(store.addInteraction(i % 2 == 0 ? one : two, "c" + i, null, inputs("itb-" + i)).orElseThrow());
        }
        assertEquals(added, store.interactions(null));
    }

    @Test
    void theListIsFilteredByTheInputItbSession() {
        String one = store.create("r", "header-is-not-the-filter");
        String two = store.create("r", null);
        Interaction first = store.addInteraction(one, "c1", null, inputs("itb-1")).orElseThrow();
        Interaction second = store.addInteraction(two, "c2", null, inputs("itb-2")).orElseThrow();
        assertEquals(List.of(first), store.interactions("itb-1"));
        assertEquals(List.of(second), store.interactions("itb-2"));
        assertEquals(List.of(), store.interactions("itb-9"));
        assertEquals(List.of(), store.interactions("header-is-not-the-filter"));
        assertEquals(List.of(first, second), store.interactions(""), "an empty value lists all");
        assertEquals(List.of(first, second), store.interactions(null));
    }

    @Test
    void anInteractionIsTakenOnce() {
        String session = store.create("r", null);
        Interaction first = store.addInteraction(session, "c1", null, inputs("itb-1")).orElseThrow();
        Interaction second = store.addInteraction(session, "c2", null, inputs("itb-1")).orElseThrow();
        assertNotEquals(first.id(), second.id());
        assertEquals(Optional.of(first), store.takeInteraction(first.id()));
        assertEquals(Optional.empty(), store.takeInteraction(first.id()));
        assertEquals(List.of(second), store.interactions(null));
    }

    @Test
    void anUnknownIdTakesNothing() {
        String session = store.create("r", null);
        store.addInteraction(session, "c1", null, inputs("itb-1"));
        assertEquals(Optional.empty(), store.takeInteraction("nope"));
        assertEquals(Optional.empty(), store.takeInteraction(null));
        assertEquals(1, store.interactions(null).size());
    }

    @Test
    void anUnknownSessionHoldsNothing() {
        assertEquals(Optional.empty(), store.addInteraction("no-such-session", "c1", "r", inputs("itb-1")));
        assertEquals(Optional.empty(), store.addInteraction(null, "c1", "r", inputs("itb-1")));
        assertEquals(List.of(), store.interactions(null));
    }

    @Test
    void removingTheSessionDropsItsInteractionsOnly() {
        String one = store.create("r", null);
        String two = store.create("r", null);
        Interaction first = store.addInteraction(one, "c1", null, inputs("itb-1")).orElseThrow();
        Interaction second = store.addInteraction(two, "c2", null, inputs("itb-2")).orElseThrow();
        store.remove(one);
        assertEquals(List.of(second), store.interactions(null));
        assertEquals(Optional.empty(), store.takeInteraction(first.id()));
        assertEquals(Optional.of(second), store.takeInteraction(second.id()));
    }

    @Test
    void anInteractionDoesNotWaitForAReport() {
        String session = store.create("r", null);
        store.addInteraction(session, "c2", null, inputs("itb-1"));
        assertEquals(Optional.of(List.of()), store.addReport(session, ReceivedReport.read("{\"result\": \"PASSED\"}", new ObjectMapper())),
                "the report is buffered, not paired");
        assertEquals(1, store.addReceive(session, "c3").size());
        assertEquals(1, store.interactions(null).size());
    }

    @RepeatedTest(20)
    void ofManyThreadsThatTakeOneIdOneGetsIt() throws Exception {
        String session = store.create("r", null);
        String id = store.addInteraction(session, "c1", null, inputs("itb-1")).orElseThrow().id();
        List<Optional<Interaction>> taken = together(16, i -> () -> store.takeInteraction(id));
        assertEquals(1, taken.stream().filter(Optional::isPresent).count());
        assertEquals(List.of(), store.interactions(null));
    }

    @RepeatedTest(20)
    void aRemoveRacingATakeLeavesTheInteractionTakenOnceOrNotAtAll() throws Exception {
        String session = store.create("r", null);
        String id = store.addInteraction(session, "c1", null, inputs("itb-1")).orElseThrow().id();
        List<Optional<Interaction>> taken = together(8, i -> () -> {
            if (i % 2 == 0) {
                store.remove(session);
                return Optional.empty();
            }
            return store.takeInteraction(id);
        });
        assertTrue(taken.stream().filter(Optional::isPresent).count() <= 1, "taken at most once");
        assertEquals(List.of(), store.interactions(null), "gone either way");
        assertFalse(store.takeInteraction(id).isPresent());
        assertTrue(store.find(session).isEmpty());
    }

    private interface Task<T> {
        Callable<T> of(int index);
    }

    /** Runs the tasks at the same moment, as nearly as a latch can make it. */
    private static <T> List<T> together(int count, Task<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        try {
            CountDownLatch ready = new CountDownLatch(count);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                Callable<T> call = task.of(i);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return call.call();
                }));
            }
            ready.await();
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
