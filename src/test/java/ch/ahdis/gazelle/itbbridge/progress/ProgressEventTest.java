package ch.ahdis.gazelle.itbbridge.progress;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capability progress-events, requirements "The line in ITB's log", "A body that is not an event" and the long
 * message of "The size limit", on the pure functions.
 */
class ProgressEventTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String LABEL = "ch-iua-authorization-server";

    private static Optional<ProgressEvent> event(String json) throws Exception {
        return ProgressEvent.of(JSON.readTree(json));
    }

    private static String line(String json) throws Exception {
        return event(json).orElseThrow().line(LABEL);
    }

    @Test
    void allFields() throws Exception {
        assertEquals("[ch-iua-authorization-server] basic token request - iti71-4 PASS - the client assertion is "
                        + "signed with a registered key",
                line("{\"level\": \"INFO\", \"message\": \"the client assertion is signed with a registered key\", "
                        + "\"step\": \"basic token request\", \"requirement\": \"iti71-4\", \"result\": \"PASS\"}"));
    }

    @Test
    void levelAndMessageOnly() throws Exception {
        assertEquals("[ch-iua-authorization-server] GET /.well-known/oauth-authorization-server",
                line("{\"level\": \"INFO\", \"message\": \"GET /.well-known/oauth-authorization-server\"}"));
    }

    @Test
    void aRequirementWithoutAResult() throws Exception {
        assertEquals("[ch-iua-authorization-server] iua-2 - the id_token is in its own parameter",
                line("{\"level\": \"INFO\", \"message\": \"the id_token is in its own parameter\", "
                        + "\"requirement\": \"iua-2\"}"));
    }

    @Test
    void aLineBreakInTheMessage() throws Exception {
        String line = line("{\"level\": \"INFO\", \"message\": \"first\\n[other] second\"}");
        assertEquals("[ch-iua-authorization-server] first [other] second", line);
    }

    @Test
    void everyControlCharacterInEveryPartBecomesOneSpace() throws Exception {
        String line = line("{\"level\": \"INFO\", \"message\": \"a\\r\\n\\tb\\u2028c\\u0085d\", \"step\": \"s\\n1\", "
                + "\"requirement\": \"r\\u0000x\"}");
        assertEquals("[ch-iua-authorization-server] s 1 - r x - a b c d", line);
        assertEquals("[a b] ", ProgressEvent.prefix("a\nb"));
    }

    @Test
    void withoutARoleTheLabelIsSimulator() throws Exception {
        ProgressEvent event = event("{\"level\": \"INFO\", \"message\": \"m\"}").orElseThrow();
        assertEquals("[simulator] m", event.line(ProgressEvent.DEFAULT_LABEL));
        assertEquals("[simulator] m", event.line(null));
        assertEquals("[simulator] m", event.line(" "));
    }

    @Test
    void aLongMessageIsCutTo500AndStepAndRequirementTo100() throws Exception {
        String message = "0123456789".repeat(60);
        String line = line("{\"level\": \"INFO\", \"message\": \"" + message + "\", \"step\": \"" + "s".repeat(150)
                + "\", \"requirement\": \"" + "r".repeat(150) + "\"}");
        assertEquals("[" + LABEL + "] " + "s".repeat(100) + " - " + "r".repeat(100) + " - " + message.substring(0, 500),
                line);
    }

    @Test
    void whatIsNotAnEvent() throws Exception {
        assertTrue(ProgressEvent.of(null).isEmpty());
        for (String body : new String[]{"[]", "\"text\"", "7", "null", "{}", "{\"level\": \"DEBUG\", \"message\": \"m\"}",
                "{\"level\": \"info\", \"message\": \"m\"}", "{\"level\": \"INFO\"}",
                "{\"level\": \"INFO\", \"message\": \"  \"}", "{\"level\": \"INFO\", \"message\": 7}",
                "{\"level\": 1, \"message\": \"m\"}", "{\"message\": \"m\"}"}) {
            assertTrue(event(body).isEmpty(), body);
        }
        for (String level : ProgressEvent.LEVELS) {
            assertTrue(event("{\"level\": \"" + level + "\", \"message\": \"m\"}").isPresent(), level);
        }
    }

    @Test
    void aWrongOptionalFieldIsLeftOutAndTheEventKept() throws Exception {
        ProgressEvent event = event("{\"level\": \"INFO\", \"message\": \"m\", \"result\": \"MAYBE\", \"step\": 7, "
                + "\"requirement\": [\"x\"], \"more\": true}").orElseThrow();
        assertNull(event.result());
        assertNull(event.step());
        assertNull(event.requirement());
        assertEquals("[simulator] m", event.line("simulator"));
        for (String result : ProgressEvent.RESULTS) {
            assertFalse(event("{\"level\": \"INFO\", \"message\": \"m\", \"result\": \"" + result + "\"}")
                    .orElseThrow().line("x").isEmpty());
            assertEquals("[x] " + result + " - m", event("{\"level\": \"INFO\", \"message\": \"m\", \"result\": \""
                    + result + "\"}").orElseThrow().line("x"));
        }
    }
}
