package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static ch.ahdis.gazelle.itbbridge.Itb.context;
import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Requirements "Simulation resume" and "Report of a send step". */
@QuarkusTest
class SendReportTest {

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    private JsonNode setup() {
        return Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "s"));
    }

    @Test
    void theSimulatorReturnsAdditionalInstructions() {
        Stubs.simulator.answer(202,
                "{\"outcome\": \"additional-instructions\", \"simulationId\": \"abc\", \"instruction\": \"Do this\"}");
        JsonNode tar = setup();
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("202", context(tar, "httpStatus"));
        assertEquals("AdditionalInstructions", context(tar, "outcome"));
        assertEquals("abc", context(tar, "simulationId"));
        assertEquals("Do this", context(tar, "instruction"));
        assertEquals(List.of(), Itb.items(tar));
    }

    @Test
    void theSimulatorSwitchesToExecution() {
        Stubs.simulator.answer(201, "{\"outcome\": \"switch-to-execution\"}");
        JsonNode tar = setup();
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("201", context(tar, "httpStatus"));
        assertEquals("SwitchToExecution", context(tar, "outcome"));
        assertEquals("", context(tar, "simulationId"));
        assertEquals("", context(tar, "instruction"));
    }

    @Test
    void resumeReachesTheSimulatorAndKeepsTheSimulationId() {
        Stubs.simulator.answer(201, "{\"outcome\": \"switch-to-execution\"}");
        JsonNode tar = Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url() + "/"),
                in("operation", "resume"), in("simulationId", "abc"));
        StubSimulator.Request request = Stubs.simulator.onlyRequest();
        assertEquals("POST", request.method());
        assertEquals("/simulation/v1/simulations/abc/resume", request.path());
        assertEquals("", request.body(), "no simulation request");
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("abc", context(tar, "simulationId"));
        assertEquals("SwitchToExecution", context(tar, "outcome"));
    }

    @Test
    void aResumeAnsweredWithoutABody() {
        Stubs.simulator.answer(201, "");
        JsonNode tar = Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()),
                in("operation", "resume"), in("simulationId", "a b"));
        assertEquals("/simulation/v1/simulations/a b/resume", Stubs.simulator.onlyRequest().path());
        assertEquals("a b", context(tar, "simulationId"));
        assertEquals("SwitchToExecution", context(tar, "outcome"));
    }

    @Test
    void another2xxWithAnInstruction() {
        Stubs.simulator.answer(200, "{\"simulationId\": \"abc\", \"instruction\": \"Do this\"}");
        JsonNode tar = setup();
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("200", context(tar, "httpStatus"));
        assertEquals("AdditionalInstructions", context(tar, "outcome"));
        assertEquals("Do this", context(tar, "instruction"));
    }

    @Test
    void another2xxWithoutAnInstruction() {
        Stubs.simulator.answer(200, "{\"simulationId\": \"abc\"}");
        JsonNode tar = setup();
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("SwitchToExecution", context(tar, "outcome"));
        assertEquals("abc", context(tar, "simulationId"));
        assertEquals("", context(tar, "instruction"));
    }

    @Test
    void anAnswerThatIsNotAJsonObject() {
        Stubs.simulator.answer(201, "ok");
        JsonNode tar = setup();
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("SwitchToExecution", context(tar, "outcome"));
        assertEquals("", context(tar, "simulationId"));
    }
}
