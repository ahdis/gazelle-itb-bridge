package ch.ahdis.gazelle.itbbridge;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Capability progress-events, the endpoint's answers: requirements "The progress endpoint", "Events for an unknown
 * or ended session are dropped", "A body that is not an event" and "The size limit".
 */
@QuarkusTest
class ProgressEndpointTest {

    /** Longer than a forward takes: what would have been sent by now, has been. */
    static final Duration SETTLE = Duration.ofMillis(500);

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    private static void nothingForwarded() throws InterruptedException {
        Thread.sleep(SETTLE);
        assertEquals(List.of(), Stubs.itb.calls(), "ITB's callback receives nothing");
    }

    // --- The progress endpoint

    @Test
    void anEventForAKnownSession() {
        String session = Itb.initiate();
        Itb.event(session, "{\"level\": \"INFO\", \"message\": \"token request received\"}")
                .then().statusCode(204).body(emptyString());
        await().until(() -> Itb.logged().size() == 1);
        assertEquals(List.of("[simulator] token request received"), Itb.logged());
    }

    @Test
    void theBodyIsReadWhateverItsContentType() {
        String session = Itb.initiate();
        given().contentType("text/plain").queryParam("session", session).body(Progress.event("as text"))
                .post("/simulation/v1/progress").then().statusCode(204);
        given().queryParam("session", session).body(Progress.event("no content type").getBytes())
                .post("/simulation/v1/progress").then().statusCode(204);
        await().until(() -> Itb.logged().size() == 2);
    }

    // --- Events for an unknown or ended session are dropped

    @Test
    void anUnknownSession() throws InterruptedException {
        Itb.event("no-such-session", Progress.event("m")).then().statusCode(404).body("error", notNullValue());
        given().contentType("application/json").body(Progress.event("m")).post("/simulation/v1/progress")
                .then().statusCode(404);
        nothingForwarded();
    }

    @Test
    void anUnknownSessionLearnsNothingOfTheLimits() throws InterruptedException {
        Itb.event("no-such-session", "x".repeat(9000)).then().statusCode(404);
        Itb.event("no-such-session", "oops").then().statusCode(404);
        nothingForwarded();
    }

    @Test
    void afterFinalize() throws InterruptedException {
        String session = Itb.initiate();
        Itb.event(session, Progress.event("before")).then().statusCode(204);
        await().until(() -> Itb.logged().size() == 1);
        Itb.finalizeSession(session);
        Itb.event(session, Progress.event("after")).then().statusCode(404);
        Thread.sleep(SETTLE);
        assertEquals(List.of("[simulator] before"), Itb.logged(), "no /log after finalize");
    }

    /** A simulator may send its last events right after its report: the session ends with finalize, not before. */
    @Test
    void afterTheReportAndBeforeFinalizeAnEventIsStillTaken() {
        String session = Itb.initiate();
        Itb.receive(session, "c1");
        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(200);
        Itb.event(session, Progress.event("graded right after the report")).then().statusCode(204);
        await().until(() -> Stubs.itb.calls("/notifyForMessage").size() == 1);
        Itb.event(session, Progress.event("graded after the notification")).then().statusCode(204);
        await().until(() -> Itb.logged().size() == 2);
        assertEquals(List.of("[simulator] graded right after the report", "[simulator] graded after the notification"),
                Itb.logged());
        Itb.finalizeSession(session);
        Itb.event(session, Progress.event("too late")).then().statusCode(404);
    }

    // --- A body that is not an event

    @Test
    void notJson() throws InterruptedException {
        String session = Itb.initiate();
        Itb.event(session, "oops").then().statusCode(400).body("error", notNullValue());
        given().queryParam("session", session).post("/simulation/v1/progress").then().statusCode(400);
        Itb.event(session, "[" + Progress.event("m") + "]").then().statusCode(400);
        nothingForwarded();
    }

    @Test
    void aLevelOutsideTheThree() throws InterruptedException {
        String session = Itb.initiate();
        Itb.event(session, "{\"level\": \"DEBUG\", \"message\": \"m\"}").then().statusCode(400);
        Itb.event(session, "{\"level\": \"info\", \"message\": \"m\"}").then().statusCode(400);
        Itb.event(session, "{\"message\": \"m\"}").then().statusCode(400);
        nothingForwarded();
    }

    @Test
    void noMessage() throws InterruptedException {
        String session = Itb.initiate();
        Itb.event(session, "{\"level\": \"INFO\"}").then().statusCode(400);
        Itb.event(session, "{\"level\": \"INFO\", \"message\": \"  \"}").then().statusCode(400);
        Itb.event(session, "{\"level\": \"INFO\", \"message\": 7}").then().statusCode(400);
        nothingForwarded();
    }

    @Test
    void aResultOutsideTheList() {
        String session = Itb.initiate();
        Itb.event(session, "{\"level\": \"INFO\", \"message\": \"m\", \"result\": \"MAYBE\", \"step\": 7}")
                .then().statusCode(204);
        await().until(() -> Itb.logged().size() == 1);
        assertEquals(List.of("[simulator] m"), Itb.logged());
    }

    // --- The size limit

    @Test
    void aBodyOverTheLimit() throws InterruptedException {
        String session = Itb.initiate();
        String body = "{\"level\": \"INFO\", \"message\": \"" + "x".repeat(9000 - 32) + "\"}";
        assertEquals(9000, body.length());
        Itb.event(session, body).then().statusCode(413).body("error", notNullValue());
        nothingForwarded();
    }

    @Test
    void theLimitItself() {
        String session = Itb.initiate();
        String body = "{\"level\": \"INFO\", \"message\": \"" + "x".repeat(8192 - 32) + "\"}";
        assertEquals(8192, body.length());
        Itb.event(session, body).then().statusCode(204);
        Itb.event(session, body + " ").then().statusCode(413);
    }

    @Test
    void aLongMessage() {
        String session = Itb.initiate();
        String message = "0123456789".repeat(60);
        Itb.event(session, Progress.event(message)).then().statusCode(204);
        await().until(() -> Itb.logged().size() == 1);
        assertEquals("[simulator] " + message.substring(0, 500), Itb.logged().get(0));
    }
}
