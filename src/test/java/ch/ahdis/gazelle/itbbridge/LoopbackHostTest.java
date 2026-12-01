package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Map;

import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capability container-deployment, requirements "The loopback host for outgoing calls" and "Only the bridge's own
 * calls are redirected". The stubs listen on 127.0.0.1, so the loopback host is a name that resolves to it,
 * {@code localhost}, and the stubs tell by the Host header where the bridge sent a request.
 */
@QuarkusTest
@TestProfile(LoopbackHostTest.LoopbackHost.class)
class LoopbackHostTest {

    public static class LoopbackHost implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("bridge.loopback-host", "localhost");
        }
    }

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    private static String simulatorAt(String host) {
        return "http://" + host + ":" + Stubs.simulator.port();
    }

    @Test
    void aSetupForASimulatorOnTheLoopbackGoesToTheConfiguredHost() {
        Itb.send(Itb.initiate(), in("simulator", simulatorAt("127.0.0.1")), in("sequenceId", "s"));
        StubSimulator.Request request = Stubs.simulator.onlyRequest();
        assertEquals("localhost:" + Stubs.simulator.port(), request.host());
        assertEquals("/simulation/v1/simulations", request.path());
        assertTrue(request.query().containsKey("callback"), "the query is kept");
    }

    @Test
    void theIpv6LoopbackGoesToTheConfiguredHost() {
        // nothing listens on [::1]: the request arrives only because it was sent elsewhere
        Itb.send(Itb.initiate(), in("simulator", simulatorAt("[::1]")), in("sequenceId", "s"));
        assertEquals("localhost:" + Stubs.simulator.port(), Stubs.simulator.onlyRequest().host());
    }

    @Test
    void aResumeGoesToTheConfiguredHost() {
        JsonNode tar = Itb.send(Itb.initiate(), in("simulator", simulatorAt("127.0.0.1")), in("operation", "resume"),
                in("simulationId", "sim 1"));
        assertEquals("SUCCESS", tar.get("result").asText());
        StubSimulator.Request request = Stubs.simulator.onlyRequest();
        assertEquals("localhost:" + Stubs.simulator.port(), request.host());
        assertEquals("/simulation/v1/simulations/sim 1/resume", request.path());
    }

    @Test
    void theNotificationGoesToTheConfiguredHost() {
        // Gitb-Reply-To names 127.0.0.1, as ITB's does with localhost
        String session = Itb.initiate(Stubs.itb.replyTo());
        Itb.receive(session, "c1");
        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(200);
        await().until(() -> !Stubs.itb.calls().isEmpty());
        StubItb.Call call = Stubs.itb.calls().get(0);
        assertEquals("localhost:" + Stubs.itb.port(), call.host());
        assertEquals("/callback/notifyForMessage", call.path());
        assertEquals("c1", call.body().get("callId").asText());
    }

    @Test
    void whatIsPassedOnIsNotRedirected() {
        String session = Itb.initiate();
        Itb.send(session, in("simulator", simulatorAt("127.0.0.1")), in("sequenceId", "s"),
                in("baseUrl", "http://127.0.0.1:8649/fhir"));
        StubSimulator.Request request = Stubs.simulator.onlyRequest();
        // the callback URL is the public URL, which the simulator calls from where it runs
        assertEquals("http://127.0.0.1:" + io.restassured.RestAssured.port + "/simulation/v1/report?session=" + session,
                request.query().get("callback"));
        JsonNode parameter = Itb.tree(request.body()).get("simulationParameters").get(0);
        assertEquals("baseUrl", parameter.get("name").asText());
        assertEquals("http://127.0.0.1:8649/fhir", parameter.get("value").asText());
    }

    // --- the outgoing calls of progress-events

    @Test
    void theSequenceLookupGoesToTheConfiguredHost() {
        Itb.send(Itb.initiate(), in("simulator", simulatorAt("127.0.0.1")), in("sequenceId", "s"));
        assertEquals(1, Stubs.simulator.lookups().size());
        StubSimulator.Request lookup = Stubs.simulator.lookups().get(0);
        assertEquals("GET", lookup.method());
        assertEquals("localhost:" + Stubs.simulator.port(), lookup.host());
        assertEquals("/simulation/v1/sequences", lookup.path());
    }

    @Test
    void aProgressEventGoesToItbsLogAtTheConfiguredHost() {
        String session = Itb.initiate(Stubs.itb.replyTo());
        Itb.event(session, Progress.event("m")).then().statusCode(204);
        await().until(() -> !Stubs.itb.calls("/log").isEmpty());
        StubItb.Call call = Stubs.itb.calls("/log").get(0);
        assertEquals("localhost:" + Stubs.itb.port(), call.host());
        assertEquals("/callback/log", call.path());
    }

    @Test
    void theProgressUrlIsPassedOnAsItIs() {
        Progress.declared();
        String session = Itb.initiate();
        Itb.send(session, in("simulator", simulatorAt("127.0.0.1")), in("sequenceId", Progress.SEQUENCE));
        // the public URL, which the simulator calls from where it runs
        assertEquals("http://127.0.0.1:" + io.restassured.RestAssured.port + "/simulation/v1/progress?session=" + session,
                Progress.progressUrl(Stubs.simulator.onlyRequest()));
    }

    // --- the rewrite itself

    private static String redirect(String url, String host) {
        return Http.redirect(URI.create(url), host).toString();
    }

    @Test
    void theThreeLoopbackHostsAreReplacedAndTheRestIsKept() {
        String callback = "?callback=http%3A%2F%2F127.0.0.1%3A8161%2Fsimulation%2Fv1%2Freport%3Fsession%3Ds1";
        assertEquals("http://host.docker.internal:8081/simulation/v1/simulations" + callback,
                redirect("http://127.0.0.1:8081/simulation/v1/simulations" + callback, "host.docker.internal"));
        assertEquals("http://host.docker.internal:8080/itbsrv/api/gitb/notifyForMessage",
                redirect("http://localhost:8080/itbsrv/api/gitb/notifyForMessage", "host.docker.internal"));
        assertEquals("http://host.docker.internal:8081/a%20b", redirect("http://[::1]:8081/a%20b", "host.docker.internal"));
        assertEquals("https://host.docker.internal/x", redirect("https://LOCALHOST/x", "host.docker.internal"));
    }

    @Test
    void anotherHostIsLeftAlone() {
        assertEquals("http://simulator.example.org:8081/simulation/v1/simulations",
                redirect("http://simulator.example.org:8081/simulation/v1/simulations", "host.docker.internal"));
        assertEquals("http://127.0.0.2:8081/x", redirect("http://127.0.0.2:8081/x", "host.docker.internal"));
        assertEquals("http://localhost.example.org/x", redirect("http://localhost.example.org/x", "host.docker.internal"));
    }

    @Test
    void withoutTheSettingNothingIsReplaced() {
        assertEquals("http://127.0.0.1:8081/x", redirect("http://127.0.0.1:8081/x", null));
        assertEquals("http://localhost:8081/x", redirect("http://localhost:8081/x", null));
    }
}
