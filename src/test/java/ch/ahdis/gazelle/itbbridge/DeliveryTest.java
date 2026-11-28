package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.RestAssured;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Requirements "Waiting for the report" and "Delivery of the report to ITB". The notify delay is 300 ms here. */
@QuarkusTest
class DeliveryTest {

    /** Longer than the notify delay: what would have been sent by now, has been. */
    static final Duration SETTLE = Duration.ofMillis(900);

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    @Test
    void aReceiveIsRegisteredAndNothingIsSentUntilAReportArrives() throws InterruptedException {
        String session = Itb.initiate();
        Itb.receive(session, "c1");
        Thread.sleep(SETTLE);
        assertEquals(0, Stubs.itb.calls().size());
    }

    @Test
    void theReportArrivesAfterTheReceive() throws InterruptedException {
        String session = Itb.initiate();
        Itb.receive(session, "c1");
        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(200);
        await().until(() -> Stubs.itb.calls().size() == 1);
        StubItb.Call call = Stubs.itb.calls().get(0);
        assertEquals("/callback/notifyForMessage", call.path());
        assertEquals(session, call.body().get("sessionId").asText());
        assertEquals("c1", call.body().get("callId").asText());
        assertEquals("SUCCESS", call.body().get("report").get("result").asText());
        Thread.sleep(SETTLE);
        assertEquals(1, Stubs.itb.calls().size(), "one notification");
    }

    @Test
    void theReportArrivesWhileTheResumeIsStillOpen() throws InterruptedException {
        String session = Itb.initiate();
        AtomicInteger reportStatus = new AtomicInteger();
        // the stub simulator posts its report to the bridge before it answers the resume, as Hello Gazelle does
        Stubs.simulator.behaviour(request -> {
            if (request.path().endsWith("/resume")) {
                try {
                    HttpResponse<String> answer = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(
                                    "http://127.0.0.1:" + RestAssured.port + "/simulation/v1/report?session=" + session))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"result\": \"PASSED\"}")).build(),
                            HttpResponse.BodyHandlers.ofString());
                    reportStatus.set(answer.statusCode());
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
            return StubSimulator.SWITCH_TO_EXECUTION;
        });
        JsonNode tar = Itb.send(session, in("simulator", Stubs.simulator.url()), in("operation", "resume"),
                in("simulationId", "abc"));
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals(200, reportStatus.get(), "the early report is answered 200");
        Thread.sleep(SETTLE);
        assertEquals(0, Stubs.itb.calls().size(), "nothing is sent to ITB before the receive");

        Itb.receive(session, "c1");
        assertEquals(0, Stubs.itb.calls().size(), "nothing at ITB when the receive has just returned");
        await().until(() -> Stubs.itb.calls().size() == 1);
        assertEquals("c1", Stubs.itb.calls().get(0).body().get("callId").asText());
        Thread.sleep(SETTLE);
        assertEquals(1, Stubs.itb.calls().size(), "one notification");
    }

    @Test
    void twoReceivesAndTwoReportsInOrder() {
        String session = Itb.initiate();
        Itb.receive(session, "c1");
        Itb.receive(session, "c2");
        Itb.report(session, "{\"result\": \"PASSED\", \"sequenceId\": \"first\"}").then().statusCode(200);
        Itb.report(session, "{\"result\": \"FAILED\", \"sequenceId\": \"second\"}").then().statusCode(200);
        await().until(() -> Stubs.itb.calls().size() == 2);
        assertEquals(Map.of("c1", "first", "c2", "second"), sequenceByCall());
    }

    @Test
    void twoBufferedReportsAndTwoReceivesInOrder() {
        String session = Itb.initiate();
        Itb.report(session, "{\"result\": \"PASSED\", \"sequenceId\": \"first\"}").then().statusCode(200);
        Itb.report(session, "{\"result\": \"FAILED\", \"sequenceId\": \"second\"}").then().statusCode(200);
        Itb.receive(session, "c1");
        Itb.receive(session, "c2");
        await().until(() -> Stubs.itb.calls().size() == 2);
        assertEquals(Map.of("c1", "first", "c2", "second"), sequenceByCall());
    }

    @Test
    void reportsOfOtherSessionsAreNotMixedUp() {
        String one = Itb.initiate();
        String two = Itb.initiate();
        Itb.receive(one, "c-one");
        Itb.receive(two, "c-two");
        Itb.report(two, "{\"result\": \"PASSED\", \"sequenceId\": \"for two\"}").then().statusCode(200);
        await().until(() -> Stubs.itb.calls().size() == 1);
        assertEquals(two, Stubs.itb.calls().get(0).body().get("sessionId").asText());
        assertEquals(Map.of("c-two", "for two"), sequenceByCall());
    }

    @Test
    void theCallbackAddressEndsWithASlash() {
        String session = Itb.initiate(Stubs.itb.replyTo() + "/");
        Itb.receive(session, "c1");
        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(200);
        await().until(() -> Stubs.itb.calls().size() == 1);
        assertEquals("/callback/notifyForMessage", Stubs.itb.calls().get(0).path());
    }

    @Test
    void aReceiveOfADelegatedInteractionTakesNoReport() throws InterruptedException {
        String session = Itb.initiate();
        // a buffered report, then the receive of an interact step: it does not take the report
        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(200);
        Itb.receive(session, "interact-1", in("interaction", "acknowledge"), in("itbSession", "x"),
                in("instruction", "Press the button"));
        Thread.sleep(SETTLE);
        assertEquals(0, Stubs.itb.calls().size(), "the report is not delivered for the interaction's callId");
        // nor one that arrives afterwards
        Itb.report(session, "{\"result\": \"FAILED\"}").then().statusCode(200);
        Thread.sleep(SETTLE);
        assertEquals(0, Stubs.itb.calls().size());
        // the next real receive gets the first report
        Itb.receive(session, "c1");
        await().until(() -> Stubs.itb.calls().size() == 1);
        assertEquals("c1", Stubs.itb.calls().get(0).body().get("callId").asText());
        assertEquals("SUCCESS", Stubs.itb.calls().get(0).body().get("report").get("result").asText());
    }

    @Test
    void aReceiveForAnUnknownSessionIsAnswered204() {
        Itb.receive("no-such-session", "c1");
    }

    private static Map<String, String> sequenceByCall() {
        Map<String, String> byCall = new HashMap<>();
        for (StubItb.Call call : Stubs.itb.calls()) {
            byCall.put(call.body().get("callId").asText(), Itb.context(call.body().get("report"), "sequenceId"));
        }
        return byCall;
    }
}
