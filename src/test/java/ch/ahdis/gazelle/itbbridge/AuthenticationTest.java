package ch.ahdis.gazelle.itbbridge;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capability api-authentication with both tokens set: every requirement but "No authentication by default" and
 * the scenario with one token, which {@link AuthenticationDefaultTest} and {@link AuthenticationOneTokenTest}
 * cover. The tokens are made for this run by the profile and read here from the configuration.
 */
@QuarkusTest
@TestProfile(AuthenticationTest.BothTokens.class)
class AuthenticationTest {

    public static class BothTokens implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("bridge.interactions.token", "i-" + UUID.randomUUID(),
                    "bridge.messaging.token", "m-" + UUID.randomUUID());
        }
    }

    @ConfigProperty(name = "bridge.interactions.token")
    Optional<String> interactionsToken;

    @ConfigProperty(name = "bridge.messaging.token")
    Optional<String> messagingToken;

    private final List<String> log = Collections.synchronizedList(new ArrayList<>());
    private final Handler capture = new Handler() {
        @Override
        public void publish(LogRecord record) {
            log.add(record.getLevel() + " " + record.getMessage() + " " + java.util.Arrays.toString(record.getParameters()));
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
        Logger.getLogger("ch.ahdis.gazelle.itbbridge").addHandler(capture);
    }

    @AfterEach
    void release() {
        Logger.getLogger("ch.ahdis.gazelle.itbbridge").removeHandler(capture);
    }

    private RequestSpecification asItb() {
        return given().header("Authorization", "Bearer " + messagingToken.orElseThrow()).contentType("application/json");
    }

    private RequestSpecification asPerson() {
        return given().header("Authorization", "Bearer " + interactionsToken.orElseThrow());
    }

    private String initiate() {
        return asItb().header("Gitb-Reply-To", Stubs.itb.replyTo()).body("{}").post("/initiate")
                .then().statusCode(200).extract().path("sessionId");
    }

    /** A session with one pending interaction; its id. */
    private String pending(String session, String itbSession) {
        asItb().body(Map.of("sessionId", session, "callId", "c2", "input", List.of(in("interaction", "acknowledge"),
                in("itbSession", itbSession), in("instruction", "Run your client")))).post("/receive")
                .then().statusCode(204);
        return asPerson().queryParam("itbSession", itbSession).get("/interactions").then().statusCode(200)
                .extract().path("[0].id");
    }

    private static void refused(Response response) {
        response.then().statusCode(401).header("WWW-Authenticate", "Bearer").contentType("application/json")
                .body("error", notNullValue()).body("size()", equalTo(1));
    }

    // --- The token of the interaction relay

    @Test
    void theRightTokenListsThePendingInteractions() {
        String itbSession = "itb-" + UUID.randomUUID();
        String id = pending(initiate(), itbSession);
        asPerson().queryParam("itbSession", itbSession).get("/interactions").then().statusCode(200)
                .body("size()", equalTo(1)).body("[0].id", equalTo(id));
    }

    @Test
    void noHeaderListsNothing() {
        pending(initiate(), "itb-" + UUID.randomUUID());
        Response response = given().get("/interactions");
        refused(response);
        assertFalse(response.asString().contains("acknowledge"), "no interaction in the body");
    }

    @Test
    void aWrongTokenCompletesNothing() throws InterruptedException {
        String itbSession = "itb-" + UUID.randomUUID();
        String id = pending(initiate(), itbSession);
        refused(given().header("Authorization", "Bearer t2-" + UUID.randomUUID()).body("{}").post("/interactions/" + id));
        Thread.sleep(900);
        assertEquals(0, Stubs.itb.calls().size(), "ITB's callback receives nothing");
        asPerson().queryParam("itbSession", itbSession).get("/interactions").then().body("[0].id", equalTo(id));
        asPerson().body("{}").post("/interactions/" + id).then().statusCode(200);
        await().until(() -> Stubs.itb.calls().size() == 1);
    }

    @Test
    void otherSchemesAndShapesAreRefused() {
        String token = interactionsToken.orElseThrow();
        refused(given().header("Authorization", token).get("/interactions"));
        refused(given().header("Authorization", "Basic " + token).get("/interactions"));
        refused(given().header("Authorization", "Bearer").get("/interactions"));
        refused(given().header("Authorization", "Bearer " + token + "x").get("/interactions"));
        refused(given().header("Authorization", "Bearer " + token.substring(1)).get("/interactions"));
        refused(given().get("/interactions/"));
        given().header("Authorization", "bearer " + token).get("/interactions").then().statusCode(200);
    }

    // --- The token of the messaging API

    @Test
    void itbWithTheTokenInitiates() {
        asItb().body("{}").post("/initiate").then().statusCode(200).body("sessionId", notNullValue());
    }

    @Test
    void aSendWithoutTheTokenReachesNoSimulator() {
        String session = initiate();
        refused(given().contentType("application/json").body(Map.of("sessionId", session, "input",
                List.of(in("simulator", Stubs.simulator.url()), in("sequenceId", "s")))).post("/send"));
        assertEquals(0, Stubs.simulator.requests().size());
    }

    @Test
    void everyMessagingOperationNeedsTheToken() {
        refused(given().get("/getModuleDefinition"));
        for (String operation : List.of("initiate", "beginTransaction", "send", "receive", "endTransaction", "finalize")) {
            refused(given().contentType("application/json").body("{}").post("/" + operation));
        }
        asItb().get("/getModuleDefinition").then().statusCode(200);
        asItb().body("{}").post("/beginTransaction").then().statusCode(204);
        asItb().body("{}").post("/endTransaction").then().statusCode(204);
    }

    @Test
    void aRefusedInitiateCreatesNoSession() {
        refused(given().contentType("application/json").header("Gitb-Reply-To", Stubs.itb.replyTo()).body("{}")
                .post("/initiate"));
        assertFalse(log.stream().anyMatch(line -> line.contains("initiate -> session")));
    }

    // --- The two tokens are separate

    @Test
    void eachTokenOpensItsOwnApiOnly() {
        refused(given().header("Authorization", "Bearer " + interactionsToken.orElseThrow())
                .contentType("application/json").body("{}").post("/initiate"));
        refused(given().header("Authorization", "Bearer " + messagingToken.orElseThrow()).get("/interactions"));
    }

    // --- What stays open

    @Test
    void aReportIsTakenWithoutAToken() {
        String session = initiate();
        asItb().body(Map.of("sessionId", session, "callId", "c1", "input", List.of())).post("/receive")
                .then().statusCode(204);
        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(200);
        await().until(() -> Stubs.itb.calls().size() == 1);
        assertEquals("c1", Stubs.itb.calls().get(0).body().get("callId").asText());
    }

    @Test
    void aProgressEventIsTakenWithoutAToken() {
        String session = initiate();
        Itb.event(session, Progress.event("m")).then().statusCode(204);
        await().until(() -> Itb.logged().size() == 1);
        assertEquals("[simulator] m", Itb.logged().get(0));
    }

    @Test
    void aProgressEventWithoutTheSessionIsRefusedWithOrWithoutAToken() throws InterruptedException {
        String unknown = "no-such-" + UUID.randomUUID();
        Itb.event(unknown, Progress.event("m")).then().statusCode(404);
        for (String token : List.of(messagingToken.orElseThrow(), interactionsToken.orElseThrow())) {
            given().header("Authorization", "Bearer " + token).contentType("application/json")
                    .queryParam("session", unknown).body(Progress.event("m")).post("/simulation/v1/progress")
                    .then().statusCode(404);
        }
        Thread.sleep(900);
        assertEquals(0, Stubs.itb.calls().size(), "nothing is forwarded");
    }

    @Test
    void healthIsAnsweredWithoutAToken() {
        given().get("/q/health/ready").then().statusCode(200).body("status", equalTo("UP"));
        given().get("/q/health/live").then().statusCode(200).body("status", equalTo("UP"));
    }

    // --- Tokens are not disclosed

    @Test
    void aRefusalIsLoggedWithItsPathAndWithoutAToken() {
        String wrong = "t2-" + UUID.randomUUID();
        Response response = given().header("Authorization", "Bearer " + wrong).get("/interactions");
        refused(response);
        List<String> lines = List.copyOf(log);
        assertTrue(lines.stream().anyMatch(line -> line.contains("refused") && line.contains("interactions")
                && line.contains("GET")), "a line that names the path and that it was refused: " + lines);
        for (String secret : List.of(wrong, interactionsToken.orElseThrow(), messagingToken.orElseThrow())) {
            assertFalse(lines.stream().anyMatch(line -> line.contains(secret)), "a token in the log");
            assertFalse(response.asString().contains(secret), "a token in the answer");
            assertFalse(response.getHeaders().toString().contains(secret), "a token in the answer's headers");
        }
    }
}
