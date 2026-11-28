package ch.ahdis.gazelle.itbbridge;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;

import java.util.Map;

/**
 * Capability api-authentication, requirement "No authentication by default", scenario "An empty variable": what
 * {@code BRIDGE_INTERACTIONS_TOKEN=} and {@code BRIDGE_MESSAGING_TOKEN=} in the environment give, which is how
 * the compose file passes tokens that are not set.
 */
@QuarkusTest
@TestProfile(AuthenticationEmptyTokensTest.EmptyTokens.class)
class AuthenticationEmptyTokensTest {

    public static class EmptyTokens implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("bridge.interactions.token", "", "bridge.messaging.token", "");
        }
    }

    @Test
    void anEmptyValueIsNoToken() {
        AuthenticationDefaultTest.everythingIsOpen();
    }
}
