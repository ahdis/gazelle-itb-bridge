package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.IntStream;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capability progress-events, from the simulator's event to ITB's log: requirements "An event becomes one entry of
 * ITB's session log", "The line in ITB's log" (the label of the sequence), "Events reach ITB in order", "A forward
 * that fails is dropped", the slow ITB of "The progress endpoint" and "Events never change the result".
 * {@link ProgressCapTest} has the cap.
 */
@QuarkusTest
class ProgressForwardingTest {

    static final Duration SETTLE = Duration.ofMillis(900);

    private final List<String> log = Collections.synchronizedList(new ArrayList<>());
    private final Handler capture = new Handler() {
        @Override
        public void publish(LogRecord record) {
            log.add(record.getLevel() + " " + record.getMessage() + " " + Arrays.toString(record.getParameters()));
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
        Logger.getLogger("ch.ahdis.gazelle.itbbridge").addHandler(capture);
    }

    @AfterEach
    void release() {
        Logger.getLogger("ch.ahdis.gazelle.itbbridge").removeHandler(capture);
    }

    private static String initiateWithoutReplyTo() {
        return given().contentType("application/json").body("{}").post("/initiate").then().statusCode(200)
                .extract().path("sessionId");
    }

    // --- An event becomes one entry of ITB's session log

    @Test
    void aWarningOfASimulatorThatWasOfferedProgress() {
        Progress.declared();
        String session = Itb.initiate();
        String progressUrl = Progress.setup(session);
        assertEquals(204, StubSimulator.postEvent(progressUrl, "{\"level\": \"WARNING\", \"message\": \"aud is missing\"}"));
        await().until(() -> Stubs.itb.calls("/log").size() == 1);
        StubItb.Call call = Stubs.itb.calls("/log").get(0);
        assertEquals("/callback/log", call.path());
        ObjectNode expected = Itb.JSON.createObjectNode();
        expected.put("sessionId", session);
        expected.put("level", "WARNING");
        expected.put("message", "[" + Progress.ROLE + "] aud is missing");
        assertEquals(expected, call.body(), "a LogRequest: the bridge's session id, the level, the line");
    }

    @Test
    void theLineOfAnEventWithAllFields() {
        Progress.declared();
        String progressUrl = Progress.setup(Itb.initiate());
        assertEquals(204, StubSimulator.postEvent(progressUrl, "{\"level\": \"INFO\", \"message\": \"the client assertion "
                + "is signed with a registered key\", \"step\": \"basic token request\", \"requirement\": \"iti71-4\", "
                + "\"result\": \"PASS\"}"));
        await().until(() -> Itb.logged().size() == 1);
        assertEquals("[ch-iua-authorization-server] basic token request - iti71-4 PASS - the client assertion is "
                + "signed with a registered key", Itb.logged().get(0));
    }

    /** Requirement "The interface a simulator implements", scenario "A simulator written against this requirement". */
    @Test
    void aSimulatorWrittenAgainstTheInterface() throws InterruptedException {
        Progress.declared();
        String session = Itb.initiate();
        String progressUrl = Progress.setup(session);
        Itb.receive(session, "c1");
        assertEquals(204, StubSimulator.postEvent(progressUrl,
                "{\"level\": \"INFO\", \"message\": \"token request received\", \"step\": \"token request\"}"));
        Itb.report(session, "{\"result\": \"PASSED\", \"sequenceId\": \"S\"}").then().statusCode(200);
        assertEquals(204, StubSimulator.postEvent(progressUrl, "{\"level\": \"INFO\", \"message\": \"graded\", "
                + "\"requirement\": \"r-1\", \"result\": \"PASS\"}"));
        await().until(() -> Itb.logged().size() == 2 && Stubs.itb.calls("/notifyForMessage").size() == 1);
        assertEquals(List.of("[" + Progress.ROLE + "] token request - token request received",
                "[" + Progress.ROLE + "] r-1 PASS - graded"), Itb.logged());
        JsonNode tar = Stubs.itb.calls("/notifyForMessage").get(0).body().get("report");
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("PASSED", Itb.context(tar, "result"));
        Itb.finalizeSession(session);
        assertEquals(404, StubSimulator.postEvent(progressUrl, Progress.event("after finalize")));
        Thread.sleep(SETTLE);
        assertEquals(2, Itb.logged().size());
    }

    @Test
    void aSessionWithoutAReplyAddress() throws InterruptedException {
        String session = initiateWithoutReplyTo();
        Itb.event(session, Progress.event("m")).then().statusCode(204);
        Thread.sleep(SETTLE);
        assertEquals(List.of(), Stubs.itb.calls());
    }

    // --- Events reach ITB in order

    @Test
    void fiftyEvents() {
        Progress.declared();
        String session = Itb.initiate();
        String progressUrl = Progress.setup(session);
        for (int i = 1; i <= 50; i++) {
            assertEquals(204, StubSimulator.postEvent(progressUrl, Progress.event("event " + i)));
        }
        await().until(() -> Itb.logged().size() == 50);
        assertEquals(IntStream.rangeClosed(1, 50).mapToObj(i -> "[" + Progress.ROLE + "] event " + i).toList(),
                Itb.logged());
        assertTrue(Stubs.itb.calls("/log").stream().allMatch(call -> session.equals(call.body().get("sessionId").asText())));
    }

    @Test
    void anotherSessionIsNotHeldUp() {
        Stubs.itb.answer("/slow/log", 204, Duration.ofSeconds(4));
        String a = Itb.initiate(Stubs.itb.replyTo("slow"));
        String b = Itb.initiate();
        Itb.event(a, Progress.event("a1")).then().statusCode(204);
        Itb.event(a, Progress.event("a2")).then().statusCode(204);
        await().until(() -> Stubs.itb.calls("/slow/log").size() == 1);
        Itb.event(b, Progress.event("b1")).then().statusCode(204);
        await().atMost(Duration.ofSeconds(2)).until(() -> Stubs.itb.calls("/callback/log").size() == 1);
        assertEquals(1, Stubs.itb.calls("/slow/log").size(), "a2 still waits behind a1");
        assertEquals(b, Stubs.itb.calls("/callback/log").get(0).body().get("sessionId").asText());
        Itb.finalizeSession(a);   // drops a2, so that nothing arrives during the next test
    }

    // --- A forward that fails is dropped

    @Test
    void itbAnswers403ToTheSecondOfThree() throws InterruptedException {
        String session = Itb.initiate();
        Itb.event(session, Progress.event("event 1")).then().statusCode(204);
        await().until(() -> Itb.logged().size() == 1);
        Stubs.itb.answer("/log", 403, Duration.ZERO);
        Itb.event(session, Progress.event("event 2 with a word to look for: xylophone")).then().statusCode(204);
        await().until(() -> Itb.logged().size() == 2);
        await().until(() -> log.stream().anyMatch(line -> line.contains("WARN") && line.contains("403")));
        Stubs.itb.answer("/log", 204, Duration.ZERO);
        Itb.event(session, Progress.event("event 3")).then().statusCode(204);
        await().until(() -> Itb.logged().size() == 3);
        Thread.sleep(SETTLE);
        assertEquals(3, Itb.logged().size(), "each once: no retry");
        assertTrue(Itb.logged().get(1).contains("event 2") && Itb.logged().get(2).endsWith("event 3"));
        List<String> lines = List.copyOf(log);
        assertEquals(1, lines.stream().filter(line -> line.startsWith("WARN") && line.contains("progress")).count(),
                "one line for the failure: " + lines);
        assertFalse(lines.stream().anyMatch(line -> line.contains("xylophone")), "the event's text is not logged");
    }

    @Test
    void itbIsUnreachable() {
        String session = Itb.initiate("http://127.0.0.1:1/callback");
        Itb.event(session, Progress.event("event 1")).then().statusCode(204);
        Itb.event(session, Progress.event("event 2")).then().statusCode(204);
        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(200);
        await().until(() -> log.stream().filter(line -> line.startsWith("WARN") && line.contains("not forwarded"))
                .count() == 2);
    }

    // --- ITB is slow

    @Test
    void itbIsSlowAndTheSimulatorIsAnsweredAtOnce() {
        Stubs.itb.answer("/log", 204, Duration.ofSeconds(5));
        String session = Itb.initiate();
        for (int i = 1; i <= 3; i++) {
            long start = System.nanoTime();
            Itb.event(session, Progress.event("event " + i)).then().statusCode(204);
            Duration took = Duration.ofNanos(System.nanoTime() - start);
            assertTrue(took.compareTo(Duration.ofSeconds(1)) < 0, "event " + i + " answered after " + took);
        }
        await().until(() -> Stubs.itb.calls("/log").size() == 1);
        Itb.finalizeSession(session);   // drops the two that wait, so that nothing arrives during the next test
    }

    // --- Events never change the result

    private static String recorded(String name) throws IOException {
        try (InputStream in = ProgressForwardingTest.class.getResourceAsStream("/reports/" + name + ".json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** The report of the one notifyForMessage of a session, without its date. */
    private static JsonNode tarOf(String session) {
        List<StubItb.Call> calls = Stubs.itb.calls("/notifyForMessage").stream()
                .filter(call -> session.equals(call.body().get("sessionId").asText())).toList();
        assertEquals(1, calls.size(), "one notifyForMessage");
        assertEquals("c1", calls.get(0).body().get("callId").asText());
        ObjectNode tar = calls.get(0).body().get("report").deepCopy();
        assertTrue(tar.has("date"));
        tar.remove("date");
        return tar;
    }

    @Test
    void eventsBeforeTheReport() throws Exception {
        String report = recorded("hello-gazelle");

        String quiet = Itb.initiate();
        Itb.receive(quiet, "c1");
        Itb.report(quiet, report).then().statusCode(200);
        await().until(() -> Stubs.itb.calls("/notifyForMessage").size() == 1);
        JsonNode without = tarOf(quiet);

        Progress.declared();
        String session = Itb.initiate();
        String progressUrl = Progress.setup(session);
        Itb.receive(session, "c1");
        for (String level : List.of("INFO", "WARNING", "ERROR", "WARNING", "INFO")) {
            assertEquals(204, StubSimulator.postEvent(progressUrl, "{\"level\": \"" + level + "\", \"message\": \"m\", "
                    + "\"requirement\": \"r-1\", \"result\": \"FAIL\"}"));
        }
        Itb.report(session, report).then().statusCode(200);
        await().until(() -> Stubs.itb.calls("/notifyForMessage").size() == 2);
        await().until(() -> Itb.logged().size() == 5);
        Thread.sleep(SETTLE);

        JsonNode with = tarOf(session);
        assertEquals("SUCCESS", with.get("result").asText());
        assertEquals(without, with, "the TAR is the one of a session without events");
        assertEquals(2, Stubs.itb.calls("/notifyForMessage").size());
    }

    @Test
    void anEventDoesNotAnswerAReceive() throws InterruptedException {
        String session = Itb.initiate();
        Itb.receive(session, "c1");
        Itb.event(session, "{\"level\": \"ERROR\", \"message\": \"m\"}").then().statusCode(204);
        await().until(() -> Itb.logged().size() == 1);
        Thread.sleep(SETTLE);
        assertEquals(List.of(), Stubs.itb.calls("/notifyForMessage"));
        // and the receive still waits for the report
        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(200);
        await().until(() -> Stubs.itb.calls("/notifyForMessage").size() == 1);
    }

    @Test
    void anEventDoesNotTouchAPendingInteraction() {
        String session = Itb.initiate();
        Itb.receive(session, "c2", Itb.in("interaction", "acknowledge"), Itb.in("itbSession", "itb-progress"),
                Itb.in("instruction", "Run your client"));
        JsonNode before = Itb.interactions("itb-progress");
        Itb.event(session, Progress.event("m")).then().statusCode(204);
        await().until(() -> Itb.logged().size() == 1);
        assertEquals(before, Itb.interactions("itb-progress"));
        Itb.finalizeSession(session);
    }
}
