package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Requirements "Simulator callback", "A report the Gazelle model refuses" and "A callback body that is not a JSON
 * object", through the callback resource and the notifier.
 */
@QuarkusTest
class CallbackTest {

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    /** A session with a waiting receive; posts the body, expects the status, returns the TAR ITB was sent. */
    private static JsonNode delivered(String body, int status) {
        String session = Itb.initiate();
        Itb.receive(session, "c1");
        Itb.report(session, body).then().statusCode(status);
        await().until(() -> Stubs.itb.calls().size() == 1);
        JsonNode notification = Stubs.itb.calls().get(0).body();
        assertEquals(session, notification.get("sessionId").asText());
        assertEquals("c1", notification.get("callId").asText());
        return notification.get("report");
    }

    @Test
    void aReportForAKnownSession() {
        JsonNode tar = delivered("{\"result\": \"PASSED\", \"sequenceId\": \"Hello Gazelle\", \"transactionReports\": "
                + "[{\"transaction\": \"LOG\", \"result\": \"PASSED\", \"note\": \"ok\"}]}", 200);
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("PASSED", Itb.context(tar, "result"));
        assertEquals("Hello Gazelle", Itb.context(tar, "sequenceId"));
        assertEquals(List.of("INFO LOG - PASSED - ok"), Itb.items(tar));
    }

    @Test
    void aReportForAnUnknownSession() throws InterruptedException {
        Itb.report("never-created", "{\"result\": \"PASSED\"}").then().statusCode(404);
        given().contentType("application/json").body("{\"result\": \"PASSED\"}").post("/simulation/v1/report")
                .then().statusCode(404);
        Thread.sleep(Duration.ofMillis(800));
        assertEquals(0, Stubs.itb.calls().size(), "nothing is sent to ITB");
    }

    @Test
    void aResultOutsideTheEnumIsDeliveredWithTheWarning() {
        JsonNode tar = delivered("{\"result\": \"WEIRD\", \"sequenceId\": \"s\"}", 200);
        assertEquals("UNDEFINED", tar.get("result").asText());
        assertEquals("WEIRD", Itb.context(tar, "result"));
        assertEquals("s", Itb.context(tar, "sequenceId"));
        assertEquals(Itb.tree("{\"result\": \"WEIRD\", \"sequenceId\": \"s\"}"), Itb.tree(Itb.context(tar, "report")));
        assertEquals(1, Itb.items(tar).size());
        assertTrue(Itb.items(tar).get(0).startsWith("WARNING report did not bind to SimulationReportDTO"));
    }

    @Test
    void aNullInitiatorIsDeliveredWithTheSimulatorsVerdict() {
        JsonNode tar = delivered("{\"result\": \"PASSED\", \"transactionReports\": [{\"transaction\": \"ITI-130\", "
                + "\"result\": \"PASSED\", \"note\": \"ok\", \"initiator\": null, \"validationReports\": ["
                + "{\"validationProfileId\": \"p1\", \"validationResult\": \"PASSED\"}]}]}", 200);
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals(List.of("INFO ITI-130 - PASSED - ok", "INFO validation p1: PASSED"), Itb.items(tar, "INFO"));
        assertEquals(1, Itb.items(tar, "WARNING").size());
        assertEquals(2, tar.get("counters").get("nrOfAssertions").asInt());
        assertEquals(1, tar.get("counters").get("nrOfWarnings").asInt());
        assertEquals(0, tar.get("counters").get("nrOfErrors").asInt());
    }

    @Test
    void unexpectedErrorsOfARefusedReport() {
        JsonNode tar = delivered("{\"result\": \"WEIRD\", \"unexpectedErrors\": [{\"message\": \"boom\"}]}", 200);
        List<String> errors = Itb.items(tar, "ERROR");
        assertEquals(1, errors.size());
        assertTrue(errors.get(0).startsWith("ERROR unexpected error:") && errors.get(0).contains("boom"));
    }

    @Test
    void aBodyThatIsNotJson() {
        JsonNode tar = delivered("oops", 400);
        assertEquals("UNDEFINED", tar.get("result").asText());
        assertEquals(1, Itb.items(tar, "ERROR").size());
        assertEquals("oops", Itb.context(tar, "report"));
    }

    @Test
    void aJsonArray() {
        JsonNode tar = delivered("[]", 400);
        assertEquals("UNDEFINED", tar.get("result").asText());
        assertEquals("[]", Itb.context(tar, "report"));
        assertEquals(1, Itb.items(tar, "ERROR").size());
    }

    @Test
    void anEmptyBodyAndAnotherContentType() {
        String session = Itb.initiate();
        given().queryParam("session", session).post("/simulation/v1/report").then().statusCode(400);
        given().contentType("text/plain").queryParam("session", session).body("{\"result\": \"DONE\"}")
                .post("/simulation/v1/report").then().statusCode(200);
    }
}
