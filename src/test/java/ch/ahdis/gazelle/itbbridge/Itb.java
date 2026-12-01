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

    /** Plays a simulator that reports progress: posts an event to the bridge's progress endpoint. */
    public static Response event(String sessionId, String body) {
        return given().contentType("application/json").queryParam("session", sessionId).body(body)
                .post("/simulation/v1/progress");
    }

    /** The messages of the log entries ITB's callback has received so far, in order of arrival. */
    public static List<String> logged() {
        return Stubs.itb.calls("/log").stream().map(call -> call.body().path("message").asText()).toList();
    }

    /** GET /interactions: the pending interactions of all sessions. */
    public static JsonNode interactions() {
        Response response = given().get("/interactions");
        response.then().statusCode(200).contentType("application/json");
        return tree(response.asString());
    }

    /** GET /interactions?itbSession=: the pending interactions of one ITB session. */
    public static JsonNode interactions(String itbSession) {
        Response response = given().queryParam("itbSession", itbSession).get("/interactions");
        response.then().statusCode(200).contentType("application/json");
        return tree(response.asString());
    }

    /** The id of the one pending interaction of an ITB session. */
    public static String interactionId(String itbSession) {
        JsonNode pending = interactions(itbSession);
        if (pending.size() != 1) {
            throw new AssertionError("expected one pending interaction of " + itbSession + ", got " + pending);
        }
        return pending.get(0).get("id").asText();
    }

    /** POST /interactions/{id} as curl -d does: the body with a form's content type. */
    public static Response complete(String id, String body) {
        return given().contentType("application/x-www-form-urlencoded").body(body).post("/interactions/" + id);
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
