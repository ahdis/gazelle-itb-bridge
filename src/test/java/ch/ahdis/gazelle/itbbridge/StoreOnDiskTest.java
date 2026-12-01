package ch.ahdis.gazelle.itbbridge;

import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.arc.Arc;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import java.util.Optional;

import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capability session-persistence over HTTP, with {@code bridge.store.dir} set: a restart in one test. The state
 * is built with requests, then the session store bean is destroyed and made again, which reads the directory as
 * the start of the bridge does, and the test goes on against the new one. Without the directory the new store is
 * empty and {@link #aPendingInteractionSurvivesARestart()} fails at its first step after the restart.
 */
@QuarkusTest
@TestProfile(StoreOnDiskTest.OnDisk.class)
class StoreOnDiskTest {

    public static class OnDisk implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            try {
                return Map.of("bridge.store.dir", Files.createTempDirectory("bridge-sessions").toString());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    @Inject
    SessionStore sessions;

    @ConfigProperty(name = "bridge.store.dir")
    Optional<String> dir;

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
        sessions.interactions(null).forEach(interaction -> sessions.takeInteraction(interaction.id()));
    }

    /** What a restart does to the sessions: the store is gone, and a new one reads the directory. */
    private static void restart() {
        Arc.container().instance(SessionStore.class).destroy();
    }

    @Test
    void aBridgeWithSessionsOnDiskIsReady() {
        given().get("/q/health/ready").then().statusCode(200).body("status", equalTo("UP"));
    }

    @Test
    void aPendingInteractionSurvivesARestart() {
        String session = Itb.initiate();
        Itb.receive(session, "c2", in("interaction", "acknowledge"), in("itbSession", "itb-restart"),
                in("instruction", "Run your client"));
        JsonNode before = Itb.interactions("itb-restart").get(0);

        restart();

        JsonNode after = Itb.interactions("itb-restart");
        assertEquals(1, after.size(), "the interaction is listed after the restart");
        assertEquals(before, after.get(0), "same id, since and inputs");
        Itb.complete(before.get("id").asText(), "{}").then().statusCode(200);
        await().until(() -> !Stubs.itb.calls().isEmpty());
        assertEquals(1, Stubs.itb.calls().size());
        StubItb.Call call = Stubs.itb.calls().get(0);
        assertEquals("/callback/notifyForMessage", call.path());
        assertEquals(session, call.body().get("sessionId").asText());
        assertEquals("c2", call.body().get("callId").asText());
        assertEquals("true", Itb.context(call.body().get("report"), "completed"));

        restart();
        assertEquals(0, Itb.interactions("itb-restart").size(), "a completed interaction is not offered again");
        Itb.complete(before.get("id").asText(), "{}").then().statusCode(404);
    }

    @Test
    void aWaitingReceiveSurvivesARestart() {
        String session = Itb.initiate();
        Itb.receive(session, "c1");

        restart();

        Itb.report(session, "{\"result\": \"PASSED\", \"sequenceId\": \"s\"}").then().statusCode(200);
        await().until(() -> !Stubs.itb.calls().isEmpty());
        assertEquals(1, Stubs.itb.calls().size());
        JsonNode body = Stubs.itb.calls().get(0).body();
        assertEquals(session, body.get("sessionId").asText());
        assertEquals("c1", body.get("callId").asText());
        assertEquals("SUCCESS", body.get("report").get("result").asText());
    }

    @Test
    void aBufferedReportSurvivesARestart() {
        String session = Itb.initiate();
        Itb.report(session, "{\"result\": \"FAILED\", \"sequenceId\": \"s\"}").then().statusCode(200);

        restart();

        Itb.receive(session, "c1");
        await().until(() -> !Stubs.itb.calls().isEmpty());
        JsonNode body = Stubs.itb.calls().get(0).body();
        assertEquals("c1", body.get("callId").asText());
        assertEquals("FAILURE", body.get("report").get("result").asText());
        assertEquals("FAILED", Itb.context(body.get("report"), "result"));
    }

    @Test
    void finalizeIsFinalAlsoAfterARestart() {
        String session = Itb.initiate();
        Itb.receive(session, "c1");
        Itb.finalizeSession(session);

        restart();

        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(404);
        assertFalse(Files.exists(Path.of(dir.orElseThrow(), session + ".json")));
    }

    /**
     * Capability progress-events, requirement "Progress state does not survive a restart": the label and the count
     * are in memory only, a session loaded from disk still takes events, and an event writes nothing to disk.
     */
    @Test
    void anEventAfterARestartIsForwardedWithTheDefaultLabel() throws IOException {
        Progress.declared();
        String session = Itb.initiate();
        String progressUrl = Progress.setup(session);
        Itb.receive(session, "c1");
        assertEquals(204, StubSimulator.postEvent(progressUrl, Progress.event("before")));
        await().until(() -> Itb.logged().size() == 1);
        assertEquals("[" + Progress.ROLE + "] before", Itb.logged().get(0));
        Path file = Path.of(dir.orElseThrow(), session + ".json");
        byte[] before = Files.readAllBytes(file);

        restart();
        Arc.container().instance(ch.ahdis.gazelle.itbbridge.progress.ProgressForwarder.class).destroy();

        assertEquals(204, StubSimulator.postEvent(progressUrl, Progress.event("m")));
        await().until(() -> Itb.logged().size() == 2);
        StubItb.Call call = Stubs.itb.calls("/log").get(1);
        assertEquals("[simulator] m", call.body().get("message").asText());
        assertEquals(session, call.body().get("sessionId").asText());
        assertArrayEquals(before, Files.readAllBytes(file), "the session's file is unchanged");
        // the waiting receive is still served
        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(200);
        await().until(() -> Stubs.itb.calls("/notifyForMessage").size() == 1);
        Itb.finalizeSession(session);
    }

    /** Requirement "What does not survive": the report was posted to nobody; the session is as last written. */
    @Test
    void aReportWhileTheBridgeIsDownIsNotReceivedAndTheSessionIsIntact() throws InterruptedException {
        String session = Itb.initiate();
        Itb.receive(session, "c1");

        restart();

        Thread.sleep(900);
        assertEquals(0, Stubs.itb.calls().size(), "nothing is sent to ITB");
        assertTrue(sessions.find(session).isPresent(), "the session is known with its waiting receive");
        Itb.finalizeSession(session);
        assertTrue(sessions.find(session).isEmpty());
    }

    /** Requirements "A write that fails" and "Readiness", scenario "The store directory cannot be written". */
    @Test
    void aWriteThatFailsIsAnsweredAndTheBridgeIsNotReadyUntilOneSucceeds() throws IOException {
        Assumptions.assumeFalse("root".equals(System.getProperty("user.name")), "root writes everywhere");
        Path directory = Path.of(dir.orElseThrow());
        String session;
        Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("r-x------"));
        try {
            session = Itb.initiate();
            given().get("/q/health/ready").then().statusCode(503).body("status", equalTo("DOWN"));
            given().get("/q/health/live").then().statusCode(200).body("status", equalTo("UP"));
        } finally {
            Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
        }
        given().get("/q/health/ready").then().statusCode(503);
        Itb.receive(session, "c1");
        given().get("/q/health/ready").then().statusCode(200).body("status", equalTo("UP"));
        assertTrue(Files.exists(directory.resolve(session + ".json")));
        Itb.finalizeSession(session);
    }
}
