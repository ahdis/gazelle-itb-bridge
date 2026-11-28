package ch.ahdis.gazelle.itbbridge;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Requirement "Addresses", scenario "A public URL": a configured public base URL that ends in a slash. */
@QuarkusTest
@TestProfile(PublicUrlTest.PublicUrl.class)
class PublicUrlTest {

    public static class PublicUrl implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("bridge.public-url", "https://bridge.example.org/");
        }
    }

    @Test
    void aPublicUrl() {
        Stubs.simulator.reset();
        String session = Itb.initiate();
        Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", "s"));
        assertEquals("https://bridge.example.org/simulation/v1/report?session=" + session,
                Stubs.simulator.onlyRequest().query().get("callback"));
    }
}
