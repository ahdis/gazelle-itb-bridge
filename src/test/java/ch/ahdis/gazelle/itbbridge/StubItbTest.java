package ch.ahdis.gazelle.itbbridge;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The stub of ITB's callback itself: one operation can be made to fail or to be slow while the others work. */
class StubItbTest {

    private static int post(String url) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(url))
                .POST(HttpRequest.BodyPublishers.ofString("{\"sessionId\": \"s\"}")).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void oneOperationIsRefusedWhileAnotherIsAnswered() throws Exception {
        StubItb itb = new StubItb();
        try {
            itb.answer("/log", 403, Duration.ZERO);
            assertEquals(403, post(itb.replyTo() + "/log"));
            assertEquals(204, post(itb.replyTo() + "/notifyForMessage"));
            assertEquals(1, itb.calls("/log").size());
            assertEquals(1, itb.calls("/notifyForMessage").size());
            assertEquals(2, itb.calls().size());

            itb.reset();
            assertEquals(204, post(itb.replyTo() + "/log"), "reset restores the default");
        } finally {
            itb.stop();
        }
    }

    @Test
    void theLongestSuffixDecidesAndADelayIsKept() throws Exception {
        StubItb itb = new StubItb();
        try {
            itb.answer("/log", 403, Duration.ZERO);
            itb.answer("/slow/log", 204, Duration.ofMillis(400));
            long start = System.nanoTime();
            assertEquals(204, post(itb.replyTo("slow") + "/log"));
            assertTrue(Duration.ofNanos(System.nanoTime() - start).toMillis() >= 400);
            assertEquals(403, post(itb.replyTo() + "/log"));
        } finally {
            itb.stop();
        }
    }
}
