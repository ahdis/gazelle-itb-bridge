package ch.ahdis.gazelle.itbbridge.progress;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Capability progress-events, requirement "Progress is offered only to a sequence that declares it" and the bodies
 * of "A lookup that fails switches progress off and nothing else", on the decision alone. The answers have the
 * shape of {@code SimulationSequenceDTO[]} as a simulator built on net.ihe.gazelle:simulation writes it.
 */
class ProgressLookupDecideTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Two sequences in the shape of ch-iua's Authorization Server simulator: one declares the parameter. */
    private static String sequences(String progressType) {
        String progress = progressType == null ? ""
                : ", {\"name\": \"progress_url\", \"description\": \"Where progress events are posted\", "
                + "\"type\": \"" + progressType + "\", \"required\": false}";
        return "[{\"id\": \"HCP Token Request\", \"name\": \"HCP Token Request\", \"description\": \"…\", "
                + "\"simulatedRoles\": [{\"name\": \"ch-iua-authorization-server\", \"description\": \"…\"}], "
                + "\"sutRoles\": [{\"name\": \"ch-iua-authorization-client\"}], "
                + "\"supportedParameters\": [{\"name\": \"client_id\", \"type\": \"TEXT\", \"required\": true}, "
                + "{\"name\": \"client_jwks\", \"type\": \"TEXT\", \"required\": true, \"defaultValue\": \"{}\"}"
                + progress + "]}, "
                + "{\"id\": \"TCU Token Request\", \"name\": \"TCU Token Request\", "
                + "\"simulatedRoles\": [{\"name\": \"ch-iua-authorization-server\"}], "
                + "\"supportedParameters\": [{\"name\": \"client_id\", \"type\": \"TEXT\", \"required\": true}]}]";
    }

    private static String label(String body, String sequenceId) {
        ProgressLookup.Decision decision = ProgressLookup.decide(body, sequenceId, JSON);
        assertNotNull(decision.why());
        return decision.label();
    }

    @Test
    void theSequenceDeclaresTheParameter() {
        assertEquals("ch-iua-authorization-server", label(sequences("TEXT"), "HCP Token Request"));
    }

    @Test
    void anotherSequenceOfTheSameSimulatorDeclaresIt() {
        assertNull(label(sequences("TEXT"), "TCU Token Request"));
    }

    @Test
    void noSequenceDeclaresIt() {
        assertNull(label(sequences(null), "HCP Token Request"));
    }

    @Test
    void theParameterIsDeclaredWithAnotherType() {
        assertNull(label(sequences("FILE"), "HCP Token Request"));
        assertNull(label(sequences("BOOLEAN"), "HCP Token Request"));
    }

    @Test
    void noSuchSequence() {
        assertNull(label(sequences("TEXT"), "hcp token request"));
        assertNull(label(sequences("TEXT"), "nope"));
        assertNull(label("[]", "HCP Token Request"));
    }

    @Test
    void anAnswerThatIsNotAList() {
        assertNull(label("{\"id\": \"S\", \"supportedParameters\": [{\"name\": \"progress_url\", \"type\": \"TEXT\"}]}", "S"));
        assertNull(label("\"S\"", "S"));
        assertNull(label("", "S"));
        assertNull(label("<html>Not Found</html>", "S"));
        assertNull(label("[{\"id\": \"S\", ", "S"));
    }

    @Test
    void entriesOfAnotherShapeAreStepedOver() {
        assertEquals("simulator", label("[7, null, {\"id\": 7}, {\"id\": \"S\", \"supportedParameters\": "
                + "[\"x\", {\"name\": \"progress_url\", \"type\": \"TEXT\"}]}]", "S"));
        assertNull(label("[{\"id\": \"S\", \"supportedParameters\": \"progress_url\"}]", "S"));
    }

    @Test
    void withoutASimulatedRoleTheLabelIsSimulator() {
        String declared = "\"supportedParameters\": [{\"name\": \"progress_url\", \"type\": \"TEXT\"}]";
        assertEquals("simulator", label("[{\"id\": \"S\", " + declared + "}]", "S"));
        assertEquals("simulator", label("[{\"id\": \"S\", \"simulatedRoles\": [], " + declared + "}]", "S"));
        assertEquals("simulator", label("[{\"id\": \"S\", \"simulatedRoles\": [{\"name\": \" \"}], " + declared + "}]", "S"));
        assertEquals("first", label("[{\"id\": \"S\", \"simulatedRoles\": [{\"name\": \"first\"}, {\"name\": \"second\"}], "
                + declared + "}]", "S"));
    }
}
