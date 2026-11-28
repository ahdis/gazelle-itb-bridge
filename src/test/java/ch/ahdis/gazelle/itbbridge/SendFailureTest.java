package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static ch.ahdis.gazelle.itbbridge.Itb.context;
import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Requirement "A send that fails", and the refused timeout of "Simulation timeout always sent". */
@QuarkusTest
class SendFailureTest {

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    /** A FAILURE TAR with the four context items and one ERROR item; returns the item's text. */
    private static String failure(JsonNode tar) {
        assertEquals("FAILURE", tar.get("result").asText());
        for (String name : List.of("httpStatus", "outcome", "simulationId", "instruction")) {
            assertNotNull(context(tar, name), "context item " + name);
        }
        assertEquals(4, tar.get("context").get("item").size());
        assertEquals("", context(tar, "outcome"));
        List<String> errors = Itb.items(tar, "ERROR");
        assertEquals(1, errors.size(), tar.toString());
        assertEquals(1, tar.get("counters").get("nrOfErrors").asInt());
        return errors.get(0);
    }

    private static void assertNoRequest() {
        assertEquals(List.of(), Stubs.simulator.requests(), "no request reaches the simulator");
    }

    @Test
    void theSimulatorRefusesTheSetup() {
        Stubs.simulator.answer(404, "{\"message\": \"Unknown sequence: nope\"}");
        JsonNode tar = Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "nope"));
        String error = failure(tar);
        assertEquals("404", context(tar, "httpStatus"));
        assertTrue(error.contains("404") && error.contains("Unknown sequence: nope"), error);
    }

    @Test
    void theStartOfALongAnswerIsReported() {
        Stubs.simulator.answer(500, "x".repeat(2000));
        String error = failure(Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "s")));
        assertTrue(error.contains("500"), error);
        assertTrue(error.length() < 600, "cut: " + error.length());
    }

    @Test
    void theSimulatorIsUnreachable() {
        JsonNode tar = Itb.send(Itb.initiate(), in("simulator", "http://127.0.0.1:1"), in("sequenceId", "s"));
        String error = failure(tar);
        assertEquals("", context(tar, "httpStatus"));
        assertTrue(error.contains("simulator unreachable"), error);
    }

    @Test
    void theSimulatorAddressIsNotAUrl() {
        String error = failure(Itb.send(Itb.initiate(), in("simulator", "not a url"), in("sequenceId", "s")));
        assertTrue(error.contains("simulator unreachable"), error);
    }

    @Test
    void theSimulatorInputIsMissing() {
        String error = failure(Itb.send(Itb.initiate(), in("sequenceId", "s")));
        assertTrue(error.contains("simulator"), error);
        assertNoRequest();
    }

    @Test
    void theSequenceIdIsMissing() {
        String error = failure(Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url())));
        assertTrue(error.contains("sequenceId"), error);
        assertNoRequest();
    }

    @Test
    void theSimulationIdIsMissing() {
        String error = failure(Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()),
                in("operation", "resume")));
        assertTrue(error.contains("simulationId"), error);
        assertNoRequest();
    }

    @Test
    void anUnknownOperation() {
        String error = failure(Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()),
                in("operation", "restart"), in("sequenceId", "s")));
        assertTrue(error.contains("restart"), error);
        assertNoRequest();
    }

    @Test
    void anUnknownSession() {
        String error = failure(Itb.send("no-such-session", in("simulator", Stubs.simulator.url()),
                in("sequenceId", "s")));
        assertTrue(error.contains("no-such-session"), error);
        assertNoRequest();
    }

    @Test
    void aTimeoutThatIsNotAPositiveNumber() {
        for (String value : List.of("soon", "0")) {
            String error = failure(Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()),
                    in("sequenceId", "s"), in("timeoutSeconds", value)));
            assertTrue(error.contains("timeoutSeconds"), error);
        }
        assertNoRequest();
    }

    @Test
    void aRefusedResumeKeepsTheSimulationIdInTheContext() {
        Stubs.simulator.answer(404, "gone");
        JsonNode tar = Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("operation", "resume"),
                in("simulationId", "abc"));
        failure(tar);
        assertEquals("abc", context(tar, "simulationId"));
    }
}
