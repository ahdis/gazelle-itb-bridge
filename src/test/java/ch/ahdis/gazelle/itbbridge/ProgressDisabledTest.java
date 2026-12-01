package ch.ahdis.gazelle.itbbridge;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.RestAssured;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Capability progress-events, requirement "Progress can be switched off", and the other half of "A setup without
 * progress is the setup of before": the body a simulator receives from a bridge with
 * {@code bridge.progress.enabled=false}, which is the bridge of before this capability.
 */
@QuarkusTest
@TestProfile(ProgressDisabledTest.Disabled.class)
class ProgressDisabledTest {

    public static class Disabled implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("bridge.progress.enabled", "false");
        }
    }

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    @Test
    void noLookupAndNoParameterForASequenceThatDeclaresIt() {
        Progress.declared();
        Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "S"));
        assertEquals(List.of(), Stubs.simulator.lookups(), "no GET /simulation/v1/sequences");
        assertNull(Progress.progressUrl(Stubs.simulator.onlyRequest()));
    }

    @Test
    void theSetupOfBefore() {
        String session = Itb.initiate();
        Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", "Hello Gazelle"),
                in("message", "Hello"));
        StubSimulator.Request request = Stubs.simulator.onlyRequest();
        assertEquals(Progress.HELLO_GAZELLE_SETUP, request.body(), "byte for byte");
        assertEquals("/simulation/v1/simulations", request.path());
        assertEquals("callback=http%3A%2F%2F127.0.0.1%3A" + RestAssured.port
                + "%2Fsimulation%2Fv1%2Freport%3Fsession%3D" + session, request.rawQuery());
    }

    @Test
    void theEndpointAnswers404() throws InterruptedException {
        String session = Itb.initiate();
        Itb.event(session, Progress.event("m")).then().statusCode(404);
        Itb.event(session, "oops").then().statusCode(404);
        Itb.event("no-such-session", Progress.event("m")).then().statusCode(404);
        Thread.sleep(500);
        assertEquals(0, Stubs.itb.calls().size());
    }
}
