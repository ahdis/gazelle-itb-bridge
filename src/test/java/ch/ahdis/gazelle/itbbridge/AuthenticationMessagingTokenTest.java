package ch.ahdis.gazelle.itbbridge;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.notNullValue;

/**
 * Capability api-authentication, requirement "The two tokens are separate": only the messaging token is set, and
 * the interaction relay is answered as without this capability.
 */
@QuarkusTest
@TestProfile(AuthenticationMessagingTokenTest.MessagingOnly.class)
class AuthenticationMessagingTokenTest {

    public static class MessagingOnly implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("bridge.messaging.token", "m-" + UUID.randomUUID());
        }
    }

    @ConfigProperty(name = "bridge.messaging.token")
    Optional<String> token;

    @Test
    void theRelayNeedsNoHeader() {
        given().get("/interactions").then().statusCode(200);
        given().body("{}").post("/interactions/nope").then().statusCode(404);
    }

    @Test
    void messagingNeedsItsToken() {
        given().contentType("application/json").body("{}").post("/initiate").then().statusCode(401)
                .header("WWW-Authenticate", "Bearer");
        given().header("Authorization", "Bearer " + token.orElseThrow()).contentType("application/json")
                .body("{}").post("/initiate").then().statusCode(200).body("sessionId", notNullValue());
    }
}
