package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Requirements "Module definition" and "Transactions and end of session". */
@QuarkusTest
class ModuleAndTransactionsTest {

    @Test
    void theDefinitionIsServed() {
        Response response = given().get("/getModuleDefinition");
        response.then().statusCode(200).contentType("application/json");
        JsonNode module = Itb.tree(response.asString()).get("module");
        assertEquals("GazelleSimulationAdapter", module.get("id").asText());
        assertEquals(List.of("simulator", "operation", "sequenceId", "simulationId", "timeoutSeconds", "interaction",
                "itbSession", "instruction"), names(module.get("inputs")));
        assertEquals(List.of("httpStatus", "outcome", "simulationId", "instruction", "result", "report", "completed"),
                names(module.get("outputs")));
    }

    @Test
    void noInputIsRequired() {
        JsonNode inputs = Itb.tree(given().get("/getModuleDefinition").asString()).get("module").get("inputs");
        assertEquals(8, inputs.size());
        inputs.forEach(input -> assertEquals("O", input.get("use").asText(), input.toString()));
    }

    @Test
    void transactionCallsAreAccepted() {
        String session = Itb.initiate();
        for (String operation : List.of("beginTransaction", "endTransaction")) {
            Response response = given().contentType("application/json").body(Map.of("sessionId", session))
                    .post("/" + operation);
            response.then().statusCode(204);
            assertEquals("", response.asString(), operation);
        }
    }

    @Test
    void finalizeIsAnswered204WithoutBody() {
        Response response = given().contentType("application/json").body(Map.of("sessionId", Itb.initiate()))
                .post("/finalize");
        response.then().statusCode(204);
        assertEquals("", response.asString());
    }

    private static List<String> names(JsonNode parameters) {
        List<String> names = new ArrayList<>();
        parameters.forEach(parameter -> names.add(parameter.get("name").asText()));
        return names;
    }
}
