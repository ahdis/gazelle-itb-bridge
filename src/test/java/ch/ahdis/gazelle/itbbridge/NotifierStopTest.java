package ch.ahdis.gazelle.itbbridge;

import ch.ahdis.gazelle.itbbridge.gitb.Notifier;
import ch.ahdis.gazelle.itbbridge.gitb.Tars;
import com.gitb.model.tr.TestResultType;
import io.quarkus.arc.Arc;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Capability session-persistence, requirement "Scheduled notifications are sent before a regular stop". The
 * notifier is destroyed as the application's stop destroys it, 300 ms before the notification is due.
 */
@QuarkusTest
class NotifierStopTest {

    @Inject
    Notifier notifier;

    @BeforeEach
    void reset() {
        Stubs.itb.reset();
    }

    @Test
    void whatIsScheduledIsSentBeforeTheNotifierStops() {
        notifier.notify(Stubs.itb.replyTo(), "s1", "c1", Tars.tar(TestResultType.SUCCESS, List.of(), List.of()));
        notifier.notify(Stubs.itb.replyTo(), "s1", "c2", Tars.tar(TestResultType.SUCCESS, List.of(), List.of()));
        assertEquals(0, Stubs.itb.calls().size(), "not sent yet: the notify delay has not passed");

        Arc.container().instance(Notifier.class).destroy();

        // no waiting here: the stop returned, so both were sent
        assertEquals(2, Stubs.itb.calls().size());
        assertEquals(List.of("c1", "c2"), Stubs.itb.calls().stream().map(c -> c.body().get("callId").asText()).sorted().toList());
        assertEquals("/callback/notifyForMessage", Stubs.itb.calls().get(0).path());
    }

    @Test
    void theNextNotifierWorksAsBefore() {
        Arc.container().instance(Notifier.class).destroy();
        notifier.notify(Stubs.itb.replyTo(), "s1", "c3", Tars.tar(TestResultType.SUCCESS, List.of(), List.of()));
        org.awaitility.Awaitility.await().until(() -> Stubs.itb.calls().size() == 1);
    }
}
