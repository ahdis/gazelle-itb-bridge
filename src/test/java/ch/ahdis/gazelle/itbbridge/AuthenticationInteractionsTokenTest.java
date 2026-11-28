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
 * Capability api-authentication, requirement "The two tokens are separate", scenario "Only the interactions token
 * is set": the messaging API is answered as without this capability.
 */
@QuarkusTest
@TestProfile(AuthenticationInteractionsTokenTest.InteractionsOnly.class)
class AuthenticationInteractionsTokenTest {

    public static class InteractionsOnly implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("bridge.interactions.token", "i-" + UUID.randomUUID());
        }
    }

    @ConfigProperty(name = "bridge.interactions.token")
    Optional<String> token;

    @Test
    void initiateNeedsNoHeader() {
        given().contentType("application/json").body("{}").post("/initiate").then().statusCode(200)
                .body("sessionId", notNullValue());
        given().get("/getModuleDefinition").then().statusCode(200);
    }

    @Test
    void theRelayNeedsItsToken() {
        given().get("/interactions").then().statusCode(401).header("WWW-Authenticate", "Bearer");
        given().header("Authorization", "Bearer " + token.orElseThrow()).get("/interactions").then().statusCode(200);
    }
}
