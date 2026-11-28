package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static ch.ahdis.gazelle.itbbridge.Itb.context;
import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Whole ITB sessions against the stubs, the simulator posting its report to the callback URL it was given. */
@QuarkusTest
class EndToEndTest {

    static final String REPORT = "{\"uuid\": \"r1\", \"dateTime\": \"2026-11-28T10:00:00Z\", \"result\": \"PASSED\", "
            + "\"serviceName\": \"Stub\", \"serviceVersion\": \"1\", \"sequenceId\": \"Hello Gazelle\", "
            + "\"transactionReports\": [{\"transaction\": \"LOG to console.\", \"result\": \"PASSED\", "
            + "\"note\": \"Hello\"}]}";

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    /** Plays the simulator's callback: POSTs the report to the callback URL of the setup, as given. */
    private static int postReport(String callbackUrl) throws Exception {
        // the bridge under test listens on a random port; the callback names the public URL
        String url = callbackUrl.replaceFirst("^http://127\\.0\\.0\\.1:\\d+", "http://127.0.0.1:" + io.restassured.RestAssured.port);
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(url))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(REPORT)).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    @Test
    void aSessionWithAdditionalInstructions() throws Exception {
        Stubs.simulator.behaviour(request -> request.path().endsWith("/resume")
                ? StubSimulator.SWITCH_TO_EXECUTION
                : new StubSimulator.Answer(202, "{\"outcome\": \"additional-instructions\", "
                + "\"simulationId\": \"sim-1\", \"instruction\": \"Start your client\"}"));
        String session = Itb.initiate();
        given().contentType("application/json").body(Map.of("sessionId", session)).post("/beginTransaction")
                .then().statusCode(204);

        JsonNode setup = Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", "Hello Gazelle"),
                in("message", "Hello"));
        assertEquals("SUCCESS", setup.get("result").asText());
        assertEquals("AdditionalInstructions", context(setup, "outcome"));
        assertEquals("Start your client", context(setup, "instruction"));
        String simulationId = context(setup, "simulationId");
        assertEquals("sim-1", simulationId);
        String callback = Stubs.simulator.requests().get(0).query().get("callback");

        JsonNode resume = Itb.send(session, in("simulator", Stubs.simulator.url()), in("operation", "resume"),
                in("simulationId", simulationId));
        assertEquals("SUCCESS", resume.get("result").asText());
        assertEquals("SwitchToExecution", context(resume, "outcome"));
        assertEquals("/simulation/v1/simulations/sim-1/resume", Stubs.simulator.requests().get(1).path());

        Itb.receive(session, "call-1");
        assertEquals(200, postReport(callback));
        await().until(() -> Stubs.itb.calls().size() == 1);
        assertNotification(session, "call-1");

        given().contentType("application/json").body(Map.of("sessionId", session)).post("/endTransaction")
                .then().statusCode(204);
        Itb.finalizeSession(session);
        assertEquals(404, postReport(callback), "the session is gone");
        assertEquals(1, Stubs.itb.calls().size());
    }

    @Test
    void aSessionThatSwitchesToExecution() throws Exception {
        String session = Itb.initiate();
        JsonNode setup = Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", "Hello Gazelle"),
                in("message", "Hello"));
        assertEquals("SUCCESS", setup.get("result").asText());
        assertEquals("201", context(setup, "httpStatus"));
        assertEquals("SwitchToExecution", context(setup, "outcome"));
        String callback = Stubs.simulator.onlyRequest().query().get("callback");

        Itb.receive(session, "call-1");
        assertEquals(200, postReport(callback));
        await().until(() -> Stubs.itb.calls().size() == 1);
        assertNotification(session, "call-1");

        Itb.finalizeSession(session);
        assertEquals(404, postReport(callback), "the session is gone");
    }

    /** Answers a setup with additional instructions, as (B) does, and a resume with the switch to execution. */
    private static void simulatorWithInstructions() {
        Stubs.simulator.behaviour(request -> request.path().endsWith("/resume")
                ? StubSimulator.SWITCH_TO_EXECUTION
                : new StubSimulator.Answer(202, "{\"outcome\": \"additional-instructions\", "
                + "\"simulationId\": \"sim-1\", \"instruction\": \"Run your client (issuer http://x/iua/abc; …)\"}"));
    }

    /** The steps of iuaHcpTokenPerson up to the delegated acknowledgement. @return the instruction */
    private static String setupAndDelegate(String session, String itbSession) {
        given().contentType("application/json").body(Map.of("sessionId", session)).post("/beginTransaction")
                .then().statusCode(204);
        JsonNode setup = Itb.send(session, in("simulator", Stubs.simulator.url()),
                in("sequenceId", "HCP Token Request"), in("client_id", "c"));
        assertEquals("AdditionalInstructions", context(setup, "outcome"));
        String instruction = context(setup, "instruction");
        Itb.receive(session, "call-ack", in("interaction", "acknowledge"), in("itbSession", itbSession),
                in("instruction", instruction));
        return instruction;
    }

    /** iuaHcpTokenPerson with delegateInteractions, as run-iua-person.sh drives it. */
    @Test
    void aSessionWithADelegatedAcknowledgement() throws Exception {
        simulatorWithInstructions();
        String session = Itb.initiate();
        String instruction = setupAndDelegate(session, "itb-e2e");
        String callback = Stubs.simulator.requests().get(0).query().get("callback");

        JsonNode pending = Itb.interactions("itb-e2e");
        assertEquals(1, pending.size());
        assertEquals("acknowledge", pending.get(0).get("interaction").asText());
        assertEquals(instruction, pending.get(0).get("instruction").asText());
        assertEquals(1, Stubs.simulator.requests().size(), "no resume before the acknowledgement");

        Itb.complete(pending.get(0).get("id").asText(), "{}").then().statusCode(200);
        await().until(() -> Stubs.itb.calls().size() == 1);
        JsonNode completion = Stubs.itb.calls().get(0).body();
        assertEquals(session, completion.get("sessionId").asText());
        assertEquals("call-ack", completion.get("callId").asText());
        assertEquals("SUCCESS", completion.get("report").get("result").asText());
        assertEquals("true", context(completion.get("report"), "completed"));
        assertEquals(0, Itb.interactions("itb-e2e").size());

        JsonNode resume = Itb.send(session, in("simulator", Stubs.simulator.url()), in("operation", "resume"),
                in("simulationId", "sim-1"));
        assertEquals("SwitchToExecution", context(resume, "outcome"));
        Itb.receive(session, "call-report");
        assertEquals(200, postReport(callback));
        await().until(() -> Stubs.itb.calls().size() == 2);
        JsonNode report = Stubs.itb.calls().get(1).body();
        assertEquals("call-report", report.get("callId").asText());
        assertEquals("PASSED", context(report.get("report"), "result"));
        assertEquals(Itb.tree(REPORT), Itb.tree(context(report.get("report"), "report")));

        given().contentType("application/json").body(Map.of("sessionId", session)).post("/endTransaction")
                .then().statusCode(204);
        Itb.finalizeSession(session);
        assertEquals(2, Stubs.itb.calls().size());
    }

    /** The timeout run: nobody acknowledges, ITB leaves the step on its own and finalizes. */
    @Test
    void aSessionWhoseAcknowledgementTimesOut() throws Exception {
        simulatorWithInstructions();
        String session = Itb.initiate();
        setupAndDelegate(session, "itb-timeout");
        String id = Itb.interactionId("itb-timeout");

        Itb.finalizeSession(session);
        assertEquals(0, Itb.interactions("itb-timeout").size());
        assertEquals(404, Itb.complete(id, "{}").statusCode());
        Thread.sleep(900);
        assertEquals(0, Stubs.itb.calls().size(), "nothing is sent to ITB");
        assertEquals(1, Stubs.simulator.requests().size(), "only the setup reached the simulator");
        assertEquals("/simulation/v1/simulations", Stubs.simulator.onlyRequest().path());
    }

    private static void assertNotification(String session, String callId) {
        StubItb.Call call = Stubs.itb.calls().get(0);
        assertEquals("/callback/notifyForMessage", call.path());
        assertEquals(session, call.body().get("sessionId").asText());
        assertEquals(callId, call.body().get("callId").asText());
        JsonNode tar = call.body().get("report");
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("PASSED", context(tar, "result"));
        assertEquals("Hello Gazelle", context(tar, "sequenceId"));
        assertEquals(Itb.tree(REPORT), Itb.tree(context(tar, "report")));
        assertEquals(List.of("INFO LOG to console. - PASSED - Hello"), Itb.items(tar));
        assertEquals(1, tar.get("counters").get("nrOfAssertions").asInt());
    }
}
