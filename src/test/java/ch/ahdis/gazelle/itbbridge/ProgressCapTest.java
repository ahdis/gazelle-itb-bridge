package ch.ahdis.gazelle.itbbridge;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Capability progress-events, requirement "A cap on the events of a session", with a cap of two. */
@QuarkusTest
@TestProfile(ProgressCapTest.CapOfTwo.class)
class ProgressCapTest {

    public static class CapOfTwo implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("bridge.progress.max-events", "2");
        }
    }

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    @Test
    void threeEventsWithACapOfTwoAndThenTwoMore() throws InterruptedException {
        Progress.declared();
        String session = Itb.initiate();
        String progressUrl = Progress.setup(session);
        for (int i = 1; i <= 3; i++) {
            assertEquals(204, StubSimulator.postEvent(progressUrl, Progress.event("event " + i)));
        }
        await().until(() -> Itb.logged().size() == 3);
        for (int i = 4; i <= 5; i++) {
            assertEquals(204, StubSimulator.postEvent(progressUrl, Progress.event("event " + i)));
        }
        Thread.sleep(700);
        assertEquals(List.of("[" + Progress.ROLE + "] event 1", "[" + Progress.ROLE + "] event 2",
                "[" + Progress.ROLE + "] further progress events are not shown (limit 2)"), Itb.logged());
        assertEquals(List.of("INFO", "INFO", "WARNING"),
                Stubs.itb.calls("/log").stream().map(call -> call.body().get("level").asText()).toList());
    }

    @Test
    void anotherSessionHasItsOwnCount() {
        String one = Itb.initiate();
        String two = Itb.initiate();
        for (int i = 1; i <= 3; i++) {
            Itb.event(one, Progress.event("one " + i)).then().statusCode(204);
        }
        Itb.event(two, Progress.event("two 1")).then().statusCode(204);
        await().until(() -> Itb.logged().size() == 4);
        assertEquals(1, Itb.logged().stream().filter(line -> line.equals("[simulator] two 1")).count());
    }
}
