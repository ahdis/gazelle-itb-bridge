package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.response.Response;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;

/** Plays ITB towards the bridge, and reads TARs. */
public final class Itb {

    public static final ObjectMapper JSON = new ObjectMapper();

    private Itb() {
    }

    public static Map<String, Object> in(String name, String value) {
        return in(name, value, "string", "STRING");
    }

    public static Map<String, Object> in(String name, String value, String type, String embeddingMethod) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("name", name);
        if (value != null) {
            input.put("value", value);
        }
        if (type != null) {
            input.put("type", type);
        }
        if (embeddingMethod != null) {
            input.put("embeddingMethod", embeddingMethod);
        }
        return input;
    }

    @SafeVarargs
    public static Map<String, Object> map(String name, Map<String, Object>... items) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("name", name);
        input.put("type", "map");
        input.put("item", List.of(items));
        return input;
    }

    public static String initiate() {
        return initiate(Stubs.itb.replyTo());
    }

    public static String initiate(String replyTo) {
        return given().contentType("application/json").header("Gitb-Reply-To", replyTo)
                .header("Gitb-Test-Session-Identifier", "itb-session-1").body("{\"actorConfiguration\": []}")
                .post("/initiate").then().statusCode(200).contentType("application/json")
                .extract().path("sessionId");
    }

    /** @return the TAR of the send */
    @SafeVarargs
    public static JsonNode send(String sessionId, Map<String, Object>... inputs) {
        Response response = given().contentType("application/json").body(request(sessionId, null, inputs))
                .post("/send");
        response.then().statusCode(200).contentType("application/json");
        return tree(response.asString()).get("report");
    }

    @SafeVarargs
    public static void receive(String sessionId, String callId, Map<String, Object>... inputs) {
        given().contentType("application/json").body(request(sessionId, callId, inputs))
                .post("/receive").then().statusCode(204);
    }

    public static void finalizeSession(String sessionId) {
        given().contentType("application/json").body(Map.of("sessionId", sessionId))
                .post("/finalize").then().statusCode(204);
    }

    /** Plays the simulator: posts a report to the bridge's callback. */
    public static Response report(String sessionId, String body) {
        return given().contentType("application/json").queryParam("session", sessionId).body(body)
                .post("/simulation/v1/report");
    }

    @SafeVarargs
    private static Map<String, Object> request(String sessionId, String callId, Map<String, Object>... inputs) {
        Map<String, Object> request = new LinkedHashMap<>();
        if (sessionId != null) {
            request.put("sessionId", sessionId);
        }
        if (callId != null) {
            request.put("callId", callId);
        }
        request.put("input", List.of(inputs));
        return request;
    }

    public static JsonNode tree(String json) {
        try {
            return JSON.readTree(json);
        } catch (JsonProcessingException e) {
            throw new AssertionError("not JSON: " + json, e);
        }
    }

    /** The value of a context item of a TAR, or null when there is none of that name. */
    public static String context(JsonNode tar, String name) {
        for (JsonNode item : tar.path("context").path("item")) {
            if (name.equals(item.path("name").asText())) {
                return item.path("value").asText(null);
            }
        }
        return null;
    }

    /** The report items of a TAR as "LEVEL description". */
    public static List<String> items(JsonNode tar) {
        List<String> items = new ArrayList<>();
        for (JsonNode item : tar.path("items")) {
            items.add(item.path("level").asText() + " " + item.path("description").asText());
        }
        return items;
    }

    public static List<String> items(JsonNode tar, String level) {
        return items(tar).stream().filter(item -> item.startsWith(level + " ")).toList();
    }
}
