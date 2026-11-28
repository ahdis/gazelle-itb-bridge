package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Requirements "Simulation setup", "Simulation parameters from the inputs", "Callback URL shape" and the default
 * of "Addresses".
 */
@QuarkusTest
class SetupTest {

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    @Test
    void setupReachesTheSimulator() {
        String session = Itb.initiate();
        Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", "Hello Gazelle"),
                in("message", "Hello"));
        StubSimulator.Request request = Stubs.simulator.onlyRequest();
        assertEquals("POST", request.method());
        assertEquals("/simulation/v1/simulations", request.path());
        assertTrue(request.query().containsKey("callback"));
        assertEquals(Itb.tree("{\"sequenceId\": \"Hello Gazelle\", \"timeoutSeconds\": 120, \"simulationParameters\": "
                + "[{\"name\": \"message\", \"value\": \"Hello\", \"type\": \"TEXT\"}]}"), Itb.tree(request.body()));
    }

    /** Capability container-deployment, scenario "Not set": without bridge.loopback-host a URL is called as it is. */
    @Test
    void withoutALoopbackHostTheSimulatorIsCalledAsAddressed() {
        Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "s"));
        assertEquals("127.0.0.1:" + Stubs.simulator.port(), Stubs.simulator.onlyRequest().host());
    }

    @Test
    void anExplicitSetupOperation() {
        Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("operation", "setup"),
                in("sequenceId", "s"));
        assertEquals("/simulation/v1/simulations", Stubs.simulator.onlyRequest().path());
    }

    @Test
    void aTrailingSlashOnTheSimulatorAddress() {
        Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url() + "/"), in("sequenceId", "s"));
        assertEquals("/simulation/v1/simulations", Stubs.simulator.onlyRequest().path());
    }

    @Test
    void controlInputsAreNotParameters() {
        Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "s"),
                in("timeoutSeconds", "300.0", "number", "STRING"), in("message", "Hello"));
        JsonNode body = Itb.tree(Stubs.simulator.onlyRequest().body());
        assertEquals(300, body.get("timeoutSeconds").asInt());
        assertEquals(1, body.get("simulationParameters").size());
        assertEquals("message", body.get("simulationParameters").get(0).get("name").asText());
    }

    @Test
    void aSetupWithoutParameters() {
        Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "s"));
        JsonNode body = Itb.tree(Stubs.simulator.onlyRequest().body());
        assertEquals("s", body.get("sequenceId").asText());
        assertEquals(120, body.get("timeoutSeconds").asInt());
        assertFalse(body.has("simulationParameters") && body.get("simulationParameters").size() > 0);
    }

    @Test
    void aMapInputContributesItsItems() {
        Itb.send(Itb.initiate(), in("simulator", Stubs.simulator.url()), in("sequenceId", "s"),
                Itb.map("parameters", in("a", "1"), in("b", "true", "boolean", "STRING"),
                        in("c", "QUJD", "binary", "BASE_64")));
        assertEquals(Itb.tree("[{\"name\": \"a\", \"value\": \"1\", \"type\": \"TEXT\"}, "
                        + "{\"name\": \"b\", \"value\": \"true\", \"type\": \"BOOLEAN\"}, "
                        + "{\"name\": \"c\", \"value\": \"QUJD\", \"type\": \"FILE\"}]"),
                Itb.tree(Stubs.simulator.onlyRequest().body()).get("simulationParameters"));
    }

    @Test
    void theCallbackOfASetup() {
        String session = Itb.initiate();
        Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", "s"));
        StubSimulator.Request request = Stubs.simulator.onlyRequest();
        // the default public URL is the bridge's own address: 127.0.0.1 and the port it listens on (8161 unless
        // configured; a random one in this test)
        int port = io.restassured.RestAssured.port;
        assertEquals("http://127.0.0.1:" + port + "/simulation/v1/report?session=" + session,
                request.query().get("callback"));
        // one query parameter value: its own ? and = are encoded
        assertEquals("callback=http%3A%2F%2F127.0.0.1%3A" + port + "%2Fsimulation%2Fv1%2Freport%3Fsession%3D" + session,
                request.rawQuery());
    }
}
