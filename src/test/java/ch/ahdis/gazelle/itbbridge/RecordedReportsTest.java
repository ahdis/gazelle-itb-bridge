package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The SimulationReports the three simulators of the acceptance net posted to the bridge on 2026-11-28
 * (src/test/resources/reports, as received; see acceptance.md). Each binds to SimulationReportDTO, and the
 * JSON tree gives the same TAR. One more is derived from Hello Gazelle's, with a result outside the enum.
 */
class RecordedReportsTest {

    private static String fixture(String name) throws IOException {
        try (InputStream in = RecordedReportsTest.class.getResourceAsStream("/reports/" + name + ".json")) {
            assertNotNull(in, name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Binds, and maps to the same TAR from the tree. */
    private static JsonNode recorded(String name) throws IOException {
        String body = fixture(name);
        JsonNode tar = ReportMapperTest.both(body);
        assertEquals(Itb.tree(body), Itb.tree(Itb.context(tar, "report")), "the report as the simulator sent it");
        return tar;
    }

    @Test
    void helloGazelle() throws IOException {
        JsonNode tar = recorded("hello-gazelle");
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("PASSED", Itb.context(tar, "result"));
        assertEquals("Hello Gazelle", Itb.context(tar, "sequenceId"));
        assertEquals(List.of("INFO LOG to console. - PASSED - Successfully logged message to console."), Itb.items(tar));
    }

    @Test
    void chIuaAuthorizationServerSimulator() throws IOException {
        JsonNode tar = recorded("ch-iua-hcp-token-request");
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("HCP Token Request", Itb.context(tar, "sequenceId"));
        assertEquals(List.of("INFO ch-iua HCP Token Request - PASSED - coverage 54: graded 21, SKIPPED 0, MANUAL 5, "
                        + "owned by other sequences 28", "INFO validation ch-iua-authorization-client@477fa9f: PASSED"),
                Itb.items(tar));
        assertTrue(tar.get("items").toString().length() < 400, "the validation content stays out of the items");
    }

    @Test
    void mcsdPassed() throws IOException {
        JsonNode tar = recorded("mcsd-passed");
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("EPR mCSD ITI-130 Directory - Add Update and Delete a PractitionerRole",
                Itb.context(tar, "sequenceId"));
        assertEquals(List.of("INFO ITI-130 - PASSED", "INFO ITI-130 - PASSED", "INFO ITI-130 - PASSED"), Itb.items(tar));
    }

    @Test
    void mcsdFailed() throws IOException {
        JsonNode tar = recorded("mcsd-failed");
        assertEquals("FAILURE", tar.get("result").asText());
        assertEquals("FAILED", Itb.context(tar, "result"));
        String line = "ERROR ITI-130 - FAILED - Invalid traceparent: Trace parent must not be null or empty";
        assertEquals(List.of(line, line, line), Itb.items(tar));
        assertEquals(3, tar.get("counters").get("nrOfErrors").asInt());
    }

    @Test
    void aRecordedReportWithAResultOutsideTheEnum() throws IOException {
        JsonNode tar = ReportMapperTest.refused(fixture("hello-gazelle-result-outside-enum"));
        assertEquals("UNDEFINED", tar.get("result").asText());
        assertEquals("WEIRD", Itb.context(tar, "result"));
        assertEquals("Hello Gazelle", Itb.context(tar, "sequenceId"));
        List<String> items = Itb.items(tar);
        assertEquals("INFO LOG to console. - PASSED - Successfully logged message to console.", items.get(0));
        assertTrue(items.get(1).startsWith("WARNING report did not bind to SimulationReportDTO: "), items.get(1));
        assertTrue(items.get(1).contains("WEIRD"), items.get(1));
        assertEquals(2, items.size());
    }
}
