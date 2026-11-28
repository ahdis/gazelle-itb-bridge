package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gitb.model.core.AnyContent;
import com.gitb.model.core.ValueEmbeddingEnumeration;
import com.gitb.model.ms.SendRequest;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bridge against ITB's own OpenAPI documents, rest/gitb_ms.json and rest/gitb_client.json from
 * eu.europa.ec.itb:gitb-types-specs: paths, methods, success statuses, and that the JSON the bridge writes uses
 * only properties the schemas declare.
 */
@QuarkusTest
class ContractTest {

    @Inject
    ObjectMapper mapper;

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    @Test
    void everyPathAnswersWithTheDeclaredMethodAndStatus() throws IOException {
        JsonNode paths = spec("gitb_ms.json").get("paths");
        List<String> seen = new ArrayList<>();
        for (Map.Entry<String, JsonNode> path : paths.properties()) {
            for (Map.Entry<String, JsonNode> operation : path.getValue().properties()) {
                List<String> statuses = new ArrayList<>();
                operation.getValue().get("responses").fieldNames().forEachRemaining(statuses::add);
                assertEquals(1, statuses.size(), path.getKey());
                int declared = Integer.parseInt(statuses.get(0));
                String session = Itb.initiate();
                Response response = switch (operation.getKey()) {
                    case "get" -> given().get(path.getKey());
                    case "post" -> given().contentType("application/json").body(Map.of("sessionId", session,
                                    "input", List.of(Itb.in("simulator", Stubs.simulator.url()),
                                            Itb.in("sequenceId", "s"))))
                            .post(path.getKey());
                    default -> throw new AssertionError("unexpected method " + operation.getKey());
                };
                assertEquals(declared, response.statusCode(), operation.getKey() + " " + path.getKey());
                if (declared == 204) {
                    assertEquals("", response.asString(), path.getKey());
                }
                seen.add(operation.getKey() + " " + path.getKey());
            }
        }
        assertEquals(List.of("post /beginTransaction", "post /endTransaction", "post /finalize",
                "get /getModuleDefinition", "post /initiate", "post /receive", "post /send"), seen);
    }

    @Test
    void theModuleDefinitionUsesDeclaredPropertiesOnly() throws IOException {
        JsonNode definition = Itb.tree(given().get("/getModuleDefinition").asString());
        assertDeclared(spec("gitb_ms.json"), "GetModuleDefinitionResponse", definition, "$");
        assertFalse(definition.toString().contains("null"), definition.toString());
    }

    @Test
    void theInitiateAnswerUsesDeclaredPropertiesOnly() throws IOException {
        JsonNode answer = Itb.tree(given().contentType("application/json").body("{}").post("/initiate").asString());
        assertDeclared(spec("gitb_ms.json"), "InitiateResponse", answer, "$");
        assertNotNull(answer.get("sessionId"));
    }

    @Test
    void theTarOfASendUsesDeclaredPropertiesOnly() throws IOException {
        JsonNode answer = Itb.tree(given().contentType("application/json")
                .body(Map.of("sessionId", Itb.initiate(), "input",
                        List.of(Itb.in("simulator", Stubs.simulator.url()), Itb.in("sequenceId", "s"))))
                .post("/send").asString());
        assertDeclared(spec("gitb_ms.json"), "SendResponse", answer, "$");
        JsonNode tar = answer.get("report");
        assertEquals("SUCCESS", tar.get("result").asText());
        assertNoEmptyItem(tar, "$.report");
        // "value": "" stays: the instruction of a simulator that switched to execution
        JsonNode instruction = tar.get("context").get("item").get(3);
        assertEquals("instruction", instruction.get("name").asText());
        assertTrue(instruction.has("value"));
        assertEquals("", instruction.get("value").asText());
        assertEquals("STRING", instruction.get("embeddingMethod").asText());
        // an ISO date-time with an offset
        assertTrue(tar.get("date").isTextual(), tar.get("date").toString());
        OffsetDateTime.parse(tar.get("date").asText());
        assertEquals(0, tar.get("counters").get("nrOfErrors").asInt());
    }

    @Test
    void theNotificationUsesDeclaredPropertiesOnly() throws IOException {
        String session = Itb.initiate();
        Itb.receive(session, "c1");
        Itb.report(session, "{\"result\": \"PASSED\", \"transactionReports\": [{\"transaction\": \"T\", "
                + "\"result\": \"PASSED\"}]}").then().statusCode(200);
        await().until(() -> Stubs.itb.calls().size() == 1);
        JsonNode notification = Stubs.itb.calls().get(0).body();
        assertDeclared(spec("gitb_client.json"), "NotifyForMessageRequest", notification, "$");
        assertNoEmptyItem(notification, "$");
        assertEquals("INFO", notification.get("report").get("items").get(0).get("level").asText());
    }

    @Test
    void theNotificationOfACompletedInteractionUsesDeclaredPropertiesOnly() throws IOException {
        String session = Itb.initiate();
        Itb.receive(session, "c2", Itb.in("interaction", "acknowledge"), Itb.in("itbSession", "itb-contract"),
                Itb.in("instruction", "Run your client"));
        Itb.complete(Itb.interactionId("itb-contract"), "{\"comment\": \"done\", \"note\": null}")
                .then().statusCode(200);
        await().until(() -> Stubs.itb.calls().size() == 1);
        JsonNode notification = Stubs.itb.calls().get(0).body();
        assertDeclared(spec("gitb_client.json"), "NotifyForMessageRequest", notification, "$");
        assertNoEmptyItem(notification, "$");
        assertEquals(session, notification.get("sessionId").asText());
        assertEquals("c2", notification.get("callId").asText());
        JsonNode tar = notification.get("report");
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals("INFO", tar.get("items").get(0).get("level").asText());
        // "value": "" stays, for an answer that was null
        assertTrue(tar.get("context").get("item").get(1).has("value"));
        OffsetDateTime.parse(tar.get("date").asText());
    }

    @Test
    void base64IsWrittenAndReadByItsName() throws IOException {
        AnyContent content = new AnyContent();
        content.setName("file");
        content.setValue("QUJD");
        content.setEmbeddingMethod(ValueEmbeddingEnumeration.BASE_64);
        JsonNode written = mapper.readTree(mapper.writeValueAsString(content));
        assertEquals("BASE_64", written.get("embeddingMethod").asText());
        assertFalse(written.has("item"), "an empty item list is not written: " + written);
        assertFalse(written.has("type"), "a null property is not written: " + written);

        SendRequest read = mapper.readValue("{\"sessionId\": \"s\", \"unknown\": 1, \"input\": [{\"name\": \"m\", "
                + "\"type\": \"map\", \"item\": [{\"name\": \"f\", \"value\": \"QUJD\", "
                + "\"embeddingMethod\": \"BASE_64\"}]}]}", SendRequest.class);
        assertEquals(ValueEmbeddingEnumeration.BASE_64, read.getInput().get(0).getItem().get(0).getEmbeddingMethod());
    }

    private JsonNode spec(String name) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/rest/" + name)) {
            assertNotNull(in, "rest/" + name + " of gitb-types-specs is on the test classpath");
            return Itb.JSON.readTree(in);
        }
    }

    /** Every property of the JSON is declared by the schema, recursively through $ref and array items. */
    private static void assertDeclared(JsonNode spec, String schemaName, JsonNode json, String at) {
        JsonNode schema = spec.get("components").get("schemas").get(schemaName);
        assertNotNull(schema, "schema " + schemaName);
        if (!"object".equals(schema.path("type").asText())) {
            JsonNode allowed = schema.get("enum");
            if (allowed != null) {
                List<String> values = new ArrayList<>();
                allowed.forEach(value -> values.add(value.asText()));
                assertTrue(values.contains(json.asText()), at + ": " + json + " is not one of " + values);
            }
            return;
        }
        assertTrue(json.isObject(), at + " is an object");
        for (Map.Entry<String, JsonNode> property : json.properties()) {
            JsonNode declared = schema.get("properties").get(property.getKey());
            String here = at + "." + property.getKey();
            assertNotNull(declared, here + " is not a property of " + schemaName);
            if (declared.has("$ref")) {
                assertDeclared(spec, refName(declared), property.getValue(), here);
            } else if ("array".equals(declared.path("type").asText())) {
                assertTrue(property.getValue().isArray(), here + " is an array");
                if (declared.get("items").has("$ref")) {
                    int i = 0;
                    for (JsonNode entry : property.getValue()) {
                        assertDeclared(spec, refName(declared.get("items")), entry, here + "[" + i++ + "]");
                    }
                }
            } else {
                assertTrue(property.getValue().isValueNode(), here + " is a value");
            }
        }
    }

    private static String refName(JsonNode schema) {
        String ref = schema.get("$ref").asText();
        return ref.substring(ref.lastIndexOf('/') + 1);
    }

    private static void assertNoEmptyItem(JsonNode json, String at) {
        if (json.isObject()) {
            for (Map.Entry<String, JsonNode> property : json.properties()) {
                if ("item".equals(property.getKey())) {
                    assertTrue(property.getValue().size() > 0, at + ".item is empty");
                }
                assertNoEmptyItem(property.getValue(), at + "." + property.getKey());
            }
        } else if (json.isArray()) {
            json.forEach(entry -> assertNoEmptyItem(entry, at + "[]"));
        }
    }
}
