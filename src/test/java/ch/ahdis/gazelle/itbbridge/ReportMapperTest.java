package ch.ahdis.gazelle.itbbridge;

import ch.ahdis.gazelle.itbbridge.gitb.GitbJackson;
import ch.ahdis.gazelle.itbbridge.report.ReceivedReport;
import ch.ahdis.gazelle.itbbridge.report.ReportMapper;
import ch.ahdis.gazelle.itbbridge.report.TreeReportView;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.gitb.model.tr.TAR;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SimulationReport to TAR. Every case that the Gazelle model accepts runs through both report views from the same
 * JSON: bound to SimulationReportDTO, and read from the JSON tree.
 */
class ReportMapperTest {

    /** As the application's mapper: unknown properties ignored, dates as text, the GITB mix-ins. */
    static final ObjectMapper MAPPER = GitbJackson.configure(new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES));

    /** The TAR of a report that binds, as JSON; asserts that the tree view gives the same context and items. */
    static JsonNode both(String json) {
        ReceivedReport bound = ReceivedReport.read(json, MAPPER);
        assertTrue(bound.isBound(), "binds to SimulationReportDTO: " + bound.refusal());
        JsonNode fromBound = json(ReportMapper.toTar(bound));
        JsonNode fromTree = json(ReportMapper.toTar(new ReceivedReport(bound.text(), new TreeReportView(Itb.tree(json)), null)));
        for (String property : List.of("result", "context", "items", "counters")) {
            assertEquals(fromBound.get(property), fromTree.get(property), property + " from the tree");
        }
        return fromBound;
    }

    /** The TAR of a report the model refuses, read from the tree. */
    static JsonNode refused(String json) {
        ReceivedReport received = ReceivedReport.read(json, MAPPER);
        assertTrue(received.isJsonObject());
        assertFalse(received.isBound(), "does not bind to SimulationReportDTO");
        assertNotNull(received.refusal());
        return json(ReportMapper.toTar(received));
    }

    static JsonNode json(TAR tar) {
        return MAPPER.valueToTree(tar);
    }

    // --- Result of the report

    @Test
    void aPassedSimulation() {
        String report = "{\"result\": \"PASSED\", \"sequenceId\": \"Hello Gazelle\", \"uuid\": \"u1\", \"extra\": {\"kept\": true}}";
        JsonNode tar = both(report);
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("PASSED", Itb.context(tar, "result"));
        assertEquals("Hello Gazelle", Itb.context(tar, "sequenceId"));
        assertEquals(Itb.tree(report), Itb.tree(Itb.context(tar, "report")), "the JSON the simulator sent");
        JsonNode item = tar.get("context").get("item").get(2);
        assertEquals("report", item.get("name").asText());
        assertEquals("application/json", item.get("mimeType").asText());
        assertEquals(3, tar.get("context").get("item").size());
        assertEquals("map", tar.get("context").get("type").asText());
    }

    @Test
    void aCompletedSimulationWithoutAVerdict() {
        JsonNode tar = both("{\"result\": \"DONE\"}");
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("DONE", Itb.context(tar, "result"));
        assertEquals("", Itb.context(tar, "sequenceId"));
    }

    @Test
    void aFailedSimulation() {
        JsonNode tar = both("{\"result\": \"FAILED\"}");
        assertEquals("FAILURE", tar.get("result").asText());
        assertEquals("FAILED", Itb.context(tar, "result"));
    }

    @Test
    void anUndefinedSimulation() {
        for (String report : List.of("{\"result\": \"UNDEFINED\"}", "{\"sequenceId\": \"s\"}", "{}")) {
            JsonNode tar = both(report);
            assertEquals("UNDEFINED", tar.get("result").asText(), report);
            assertEquals("UNDEFINED", Itb.context(tar, "result"), report);
        }
    }

    // --- Items of the report

    @Test
    void aTransactionWithAValidation() {
        JsonNode tar = both("{\"result\": \"PASSED\", \"transactionReports\": [{\"transaction\": \"ITI-130\", "
                + "\"result\": \"PASSED\", \"note\": \"ok\", \"validationReports\": [{\"validationProfileId\": \"p1\", "
                + "\"validationResult\": \"PASSED\"}]}]}");
        assertEquals(List.of("INFO ITI-130 - PASSED - ok", "INFO validation p1: PASSED"), Itb.items(tar));
        assertCounters(tar, 2, 0, 0);
    }

    @Test
    void aFailedTransaction() {
        JsonNode tar = both("{\"result\": \"FAILED\", \"transactionReports\": [{\"transaction\": \"ITI-130\", "
                + "\"result\": \"FAILED\", \"note\": \"Invalid traceparent\"}]}");
        assertEquals(List.of("ERROR ITI-130 - FAILED - Invalid traceparent"), Itb.items(tar));
        assertCounters(tar, 0, 0, 1);
    }

    @Test
    void levelsAndTheJoin() {
        JsonNode tar = both("{\"result\": \"FAILED\", \"transactionReports\": ["
                + "{\"transaction\": \"T1\", \"result\": \"DONE\"},"
                + "{\"transaction\": \"T2\", \"result\": \"UNDEFINED\", \"note\": \"n\", \"validationReports\": ["
                + "  {\"validationProfileId\": \"p1\", \"validationResult\": \"FAILED\"},"
                + "  {\"validationProfileId\": \"p2\", \"validationResult\": \"UNDEFINED\"},"
                + "  {\"validationProfileId\": \"p3\", \"validationResult\": \"DONE\"},"
                + "  {\"validationProfileId\": \"p4\"}]},"
                + "{\"note\": \"only a note\"},"
                + "{}]}");
        assertEquals(List.of("INFO T1 - DONE", "WARNING T2 - UNDEFINED - n", "ERROR validation p1: FAILED",
                "WARNING validation p2: UNDEFINED", "WARNING validation p3: DONE", "WARNING validation p4: ?",
                "WARNING only a note", "WARNING transaction report"), Itb.items(tar));
        assertCounters(tar, 1, 6, 1);
    }

    @Test
    void theValidationContentStaysOutOfTheItems() {
        String content = "QUJD".repeat(5000);
        JsonNode tar = both("{\"result\": \"PASSED\", \"transactionReports\": [{\"transaction\": \"T\", "
                + "\"result\": \"PASSED\", \"validationReports\": [{\"validationProfileId\": \"p1\", "
                + "\"validationResult\": \"PASSED\", \"subject\": \"s\", \"content\": \"" + content + "\"}]}]}");
        assertEquals(List.of("INFO T - PASSED", "INFO validation p1: PASSED"), Itb.items(tar));
        assertFalse(tar.get("items").toString().contains("QUJDQUJD"));
        assertTrue(Itb.context(tar, "report").contains(content), "the content is in the context item report");
    }

    // --- Unexpected errors of the report

    @Test
    void unexpectedErrorsAtBothLevels() {
        String report = "{\"result\": \"FAILED\", \"transactionReports\": [{\"transaction\": \"T\", "
                + "\"result\": \"FAILED\", \"validationReports\": [{\"validationProfileId\": \"p1\", "
                + "\"validationResult\": \"PASSED\"}], \"unexpectedErrors\": [{\"name\": \"E1\", \"message\": \"bang\"}]},"
                + "{\"transaction\": \"U\", \"result\": \"PASSED\"}], "
                + "\"unexpectedErrors\": [{\"name\": \"E2\", \"message\": \"boom\", \"cause\": {\"name\": \"E3\", "
                + "\"message\": \"root\"}}]}";
        for (ReceivedReport received : List.of(ReceivedReport.read(report, MAPPER),
                new ReceivedReport(report, new TreeReportView(Itb.tree(report)), null))) {
            JsonNode tar = json(ReportMapper.toTar(received));
            List<String> items = Itb.items(tar);
            assertEquals(5, items.size(), items.toString());
            assertEquals("ERROR T - FAILED", items.get(0));
            assertEquals("INFO validation p1: PASSED", items.get(1));
            assertTrue(items.get(2).startsWith("ERROR unexpected error:") && items.get(2).contains("bang"), items.get(2));
            assertEquals("INFO U - PASSED", items.get(3));
            assertTrue(items.get(4).startsWith("ERROR unexpected error:") && items.get(4).contains("boom")
                    && items.get(4).contains("root"), items.get(4));
            assertCounters(tar, 2, 0, 3);
        }
        assertTrue(ReceivedReport.read(report, MAPPER).isBound());
    }

    @Test
    void aLongUnexpectedErrorIsCut() {
        JsonNode tar = both("{\"result\": \"FAILED\", \"unexpectedErrors\": [{\"message\": \"" + "x".repeat(1000) + "\"}]}");
        String item = Itb.items(tar).get(0);
        assertEquals("ERROR unexpected error: ".length() + 300, item.length());
    }

    // --- A report the Gazelle model refuses

    @Test
    void aResultOutsideTheEnum() {
        JsonNode tar = refused("{\"result\": \"WEIRD\", \"sequenceId\": \"s\"}");
        assertEquals("UNDEFINED", tar.get("result").asText());
        assertEquals("WEIRD", Itb.context(tar, "result"));
        assertEquals("s", Itb.context(tar, "sequenceId"));
        assertEquals(Itb.tree("{\"result\": \"WEIRD\", \"sequenceId\": \"s\"}"), Itb.tree(Itb.context(tar, "report")));
        List<String> items = Itb.items(tar);
        assertEquals(1, items.size());
        assertTrue(items.get(0).startsWith("WARNING report did not bind to SimulationReportDTO: "), items.get(0));
        assertTrue(items.get(0).contains("WEIRD"), "names the reason: " + items.get(0));
        assertCounters(tar, 0, 1, 0);
    }

    @Test
    void aPassedReportWithANullInitiator() {
        JsonNode tar = refused("{\"result\": \"PASSED\", \"transactionReports\": [{\"transaction\": \"ITI-130\", "
                + "\"result\": \"PASSED\", \"note\": \"ok\", \"initiator\": null, \"validationReports\": ["
                + "{\"validationProfileId\": \"p1\", \"validationResult\": \"PASSED\"}]}]}");
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals(List.of("INFO ITI-130 - PASSED - ok", "INFO validation p1: PASSED"), Itb.items(tar, "INFO"));
        assertEquals(1, Itb.items(tar, "WARNING").size());
        assertEquals(3, Itb.items(tar).size());
        assertCounters(tar, 2, 1, 0);
    }

    @Test
    void unexpectedErrorsInSuchAReport() {
        JsonNode tar = refused("{\"result\": \"WEIRD\", \"unexpectedErrors\": [{\"message\": \"boom\"}]}");
        List<String> errors = Itb.items(tar, "ERROR");
        assertEquals(1, errors.size());
        assertTrue(errors.get(0).startsWith("ERROR unexpected error:") && errors.get(0).contains("boom"), errors.get(0));
        assertCounters(tar, 0, 1, 1);
    }

    @Test
    void whatIsNotOfTheExpectedTypeCountsAsAbsent() {
        JsonNode tar = refused("{\"result\": \"WEIRD\", \"sequenceId\": 7, \"transactionReports\": [\"text\", 3, null, "
                + "{\"transaction\": \"T\", \"result\": \"PASSED\", \"note\": null, \"validationReports\": [\"x\", "
                + "{\"validationProfileId\": \"p1\", \"validationResult\": \"PASSED\"}], \"unexpectedErrors\": \"none\"}], "
                + "\"unexpectedErrors\": [\"text\", {\"message\": \"boom\"}]}");
        assertEquals("", Itb.context(tar, "sequenceId"));
        List<String> items = Itb.items(tar);
        assertEquals("INFO T - PASSED", items.get(0));
        assertEquals("INFO validation p1: PASSED", items.get(1));
        assertTrue(items.get(2).startsWith("ERROR unexpected error:"), items.get(2));
        assertTrue(items.get(3).startsWith("WARNING report did not bind"), items.get(3));
        assertEquals(4, items.size(), "list entries that are not objects are skipped: " + items);
    }

    // --- A callback body that is not a JSON object

    @Test
    void aBodyThatIsNotAJsonObject() {
        for (String body : List.of("oops", "[]", "", "42", "\"text\"", "{\"result\": ")) {
            ReceivedReport received = ReceivedReport.read(body, MAPPER);
            assertFalse(received.isJsonObject(), body);
            assertNull(received.refusal());
            JsonNode tar = json(ReportMapper.toTar(received));
            assertEquals("UNDEFINED", tar.get("result").asText(), body);
            assertEquals(body, Itb.context(tar, "report"), "the body as received");
            assertEquals(1, Itb.items(tar, "ERROR").size());
            assertCounters(tar, 0, 0, 1);
        }
    }

    private static void assertCounters(JsonNode tar, int assertions, int warnings, int errors) {
        assertEquals(assertions, tar.get("counters").get("nrOfAssertions").asInt(), "assertions");
        assertEquals(warnings, tar.get("counters").get("nrOfWarnings").asInt(), "warnings");
        assertEquals(errors, tar.get("counters").get("nrOfErrors").asInt(), "errors");
    }
}
