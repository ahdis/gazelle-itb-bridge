package ch.ahdis.gazelle.itbbridge;

import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Requirement "Session initiation", and the end of a session. */
@QuarkusTest
class SessionTest {

    @Inject
    SessionStore sessions;

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
    }

    @Test
    void everySessionGetsItsOwnId() {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            assertTrue(ids.add(Itb.initiate()));
        }
    }

    @Test
    void theHeadersOfInitiateAreKept() {
        String session = Itb.initiate("http://itb/callback");
        SessionStore.Session kept = sessions.find(session).orElseThrow();
        assertEquals("http://itb/callback", kept.replyTo());
        assertEquals("itb-session-1", kept.itbSession());
    }

    @Test
    void aLaterReportGoesToTheReplyToOfInitiate() {
        String session = Itb.initiate();
        Itb.receive(session, "c1");
        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(200);
        await().until(() -> Stubs.itb.calls().size() == 1);
        assertEquals("/callback/notifyForMessage", Stubs.itb.calls().get(0).path());
        assertEquals(session, Stubs.itb.calls().get(0).body().get("sessionId").asText());
    }

    @Test
    void aReportAfterFinalizeIsRefused() throws InterruptedException {
        String session = Itb.initiate();
        Itb.receive(session, "c1");
        Itb.finalizeSession(session);
        assertTrue(sessions.find(session).isEmpty());
        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(404);
        Thread.sleep(Duration.ofMillis(800));
        assertEquals(0, Stubs.itb.calls().size(), "nothing is sent to ITB");
    }
}
