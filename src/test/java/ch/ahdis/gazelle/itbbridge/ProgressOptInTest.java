package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static ch.ahdis.gazelle.itbbridge.Itb.context;
import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capability progress-events, the opt-in at setup: requirements "Progress is offered only to a sequence that
 * declares it", "The progress parameter", "A setup without progress is the setup of before" and "A lookup that
 * fails switches progress off and nothing else". {@link ProgressDisabledTest} has "Progress can be switched off".
 */
@QuarkusTest
class ProgressOptInTest {

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    private static JsonNode parameters(StubSimulator.Request setup) {
        return Itb.tree(setup.body()).path("simulationParameters");
    }

    private static String progressUrlOf(String session) {
        return "http://127.0.0.1:" + RestAssured.port + "/simulation/v1/progress?session=" + session;
    }

    // --- Progress is offered only to a sequence that declares it

    @Test
    void theSequenceDeclaresTheParameter() {
        Progress.declared();
        String session = Itb.initiate();
        Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", "S"));
        assertEquals(progressUrlOf(session), Progress.progressUrl(Stubs.simulator.onlyRequest()));
    }

    @Test
    void theLookupIsOneGetBeforeTheSetup() {
        Progress.declared();
        Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url() + "/"), in("sequenceId", "S"));
        assertEquals(1, Stubs.simulator.lookups().size());
        StubSimulator.Request lookup = Stubs.simulator.lookups().get(0);
        assertEquals("GET", lookup.method());
        assertEquals("/simulation/v1/sequences", lookup.path());
        assertNull(lookup.rawQuery());
        assertEquals("", lookup.body());
        assertEquals("/simulation/v1/simulations", Stubs.simulator.onlyRequest().path());
    }

    @Test
    void anotherSequenceOfTheSameSimulatorDeclaresIt() {
        Progress.declared();
        Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "T"));
        assertNull(Progress.progressUrl(Stubs.simulator.onlyRequest()));
    }

    @Test
    void theParameterIsDeclaredWithAnotherType() {
        Stubs.simulator.sequences("[" + StubSimulator.sequence("S", Progress.ROLE, "progress_url:FILE") + "]");
        Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "S"));
        assertNull(Progress.progressUrl(Stubs.simulator.onlyRequest()));
        assertEquals(1, Stubs.simulator.lookups().size());
    }

    @Test
    void aResumeAndARefusedSendMakeNoLookup() {
        Progress.declared();
        String session = Itb.initiate();
        Itb.send(session, in("simulator", Stubs.simulator.url()), in("operation", "resume"), in("simulationId", "abc"));
        Itb.send(session, in("simulator", Stubs.simulator.url()));
        Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", "S"), in("timeoutSeconds", "0"));
        Itb.send("no-such-session", in("simulator", Stubs.simulator.url()), in("sequenceId", "S"));
        assertEquals(List.of(), Stubs.simulator.lookups());
        assertEquals(1, Stubs.simulator.requests().size(), "the resume only");
    }

    // --- The progress parameter

    @Test
    void theValue() {
        Progress.declared();
        String session = Itb.initiate();
        Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", "S"), in("message", "Hello"));
        assertEquals(Itb.tree("[{\"name\": \"message\", \"value\": \"Hello\", \"type\": \"TEXT\"}, "
                        + "{\"name\": \"progress_url\", \"value\": \"" + progressUrlOf(session) + "\", \"type\": \"TEXT\"}]"),
                parameters(Stubs.simulator.onlyRequest()));
    }

    @Test
    void theTestCaseNamesTheParameterItself() {
        Progress.declared();
        String session = Itb.initiate();
        Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", "S"),
                in("progress_url", "http://elsewhere"), in("message", "Hello"));
        assertEquals(Itb.tree("[{\"name\": \"message\", \"value\": \"Hello\", \"type\": \"TEXT\"}, "
                        + "{\"name\": \"progress_url\", \"value\": \"" + progressUrlOf(session) + "\", \"type\": \"TEXT\"}]"),
                parameters(Stubs.simulator.onlyRequest()));
    }

    // --- A setup without progress is the setup of before

    @Test
    void helloGazelleReceivesTheSetupOfBefore() {
        Stubs.simulator.sequences("[" + StubSimulator.sequence("Hello Gazelle", "Greeter", "message:TEXT", "name:TEXT") + "]");
        String session = Itb.initiate();
        Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", "Hello Gazelle"),
                in("message", "Hello"));
        StubSimulator.Request request = Stubs.simulator.onlyRequest();
        assertEquals(Progress.HELLO_GAZELLE_SETUP, request.body(), "byte for byte");
        assertEquals("/simulation/v1/simulations", request.path());
        assertEquals("callback=http%3A%2F%2F127.0.0.1%3A" + RestAssured.port
                + "%2Fsimulation%2Fv1%2Freport%3Fsession%3D" + session, request.rawQuery());
        assertEquals(1, Stubs.simulator.lookups().size(), "the lookup was made, and changed nothing");
    }

    @Test
    void anInputOfThatNameForASequenceThatDoesNotDeclareIt() {
        Progress.declared();
        Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "T"),
                in("progress_url", "x"), in("message", "Hello"));
        assertEquals(Itb.tree("[{\"name\": \"progress_url\", \"value\": \"x\", \"type\": \"TEXT\"}, "
                        + "{\"name\": \"message\", \"value\": \"Hello\", \"type\": \"TEXT\"}]"),
                parameters(Stubs.simulator.onlyRequest()));
    }

    // --- A lookup that fails switches progress off and nothing else

    @Test
    void theLookupIsAnswered500() {
        Stubs.simulator.sequencesAnswer(500, "{\"message\": \"boom\"}", Duration.ZERO);
        JsonNode tar = Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "S"));
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("201", context(tar, "httpStatus"));
        assertNull(Progress.progressUrl(Stubs.simulator.onlyRequest()));
    }

    @Test
    void theAnswerIsNotAListOrDoesNotListTheSequence() {
        for (String body : List.of("{\"sequences\": []}", "not json", "", "[]",
                "[" + StubSimulator.sequence("other", Progress.ROLE, "progress_url:TEXT") + "]")) {
            Stubs.simulator.reset();
            Stubs.simulator.sequences(body);
            JsonNode tar = Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "S"));
            assertEquals("SUCCESS", tar.get("result").asText(), body);
            assertNull(Progress.progressUrl(Stubs.simulator.onlyRequest()), body);
        }
    }

    @Test
    void theSimulatorIsDown() {
        // the TAR of simulation-messaging's scenario "The simulator is unreachable" (SendFailureTest)
        JsonNode tar = Itb.send(Itb.initiate(), in("simulator", "http://127.0.0.1:1"), in("sequenceId", "S"));
        assertEquals("FAILURE", tar.get("result").asText());
        assertEquals(4, tar.get("context").get("item").size());
        assertEquals("", context(tar, "httpStatus"));
        assertEquals("", context(tar, "outcome"));
        List<String> errors = Itb.items(tar, "ERROR");
        assertEquals(1, errors.size(), tar.toString());
        assertTrue(errors.get(0).contains("simulator unreachable"), errors.get(0));
    }

    @Test
    void theLookupDoesNotAnswer() {
        // the lookup timeout is the default, 3 s; the stub would answer after 8 s, and with the parameter declared
        Stubs.simulator.sequencesAnswer(200, "[" + StubSimulator.sequence("S", Progress.ROLE, "progress_url:TEXT") + "]",
                Duration.ofSeconds(8));
        long start = System.nanoTime();
        JsonNode tar = Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "S"));
        Duration took = Duration.ofNanos(System.nanoTime() - start);
        assertEquals("SUCCESS", tar.get("result").asText());
        assertNull(Progress.progressUrl(Stubs.simulator.onlyRequest()));
        assertTrue(took.compareTo(Duration.ofMillis(2900)) > 0 && took.compareTo(Duration.ofSeconds(4)) < 0,
                "the setup is sent after the lookup timeout and within a second of it: " + took);
    }
}
