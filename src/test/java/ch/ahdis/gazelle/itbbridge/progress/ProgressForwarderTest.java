package ch.ahdis.gazelle.itbbridge.progress;

import ch.ahdis.gazelle.itbbridge.Http;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capability progress-events on the forwarder alone, with a fake in place of ITB: "Events reach ITB in order",
 * "A cap on the events of a session", "A forward that fails is dropped" and what finalize drops.
 */
class ProgressForwarderTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private record Post(String url, JsonNode body, Duration timeout) {
        String message() {
            return body.get("message").asText();
        }
    }

    private final List<Post> posts = new CopyOnWriteArrayList<>();
    private final Set<String> known = ConcurrentHashMap.newKeySet();

    private ProgressForwarder forwarder(int cap, ProgressForwarder.Poster poster) {
        return new ProgressForwarder((url, json, timeout) -> {
            posts.add(new Post(url, JSON.readTree(json), timeout));
            return poster.post(url, json, timeout);
        }, JSON, known::contains, cap, TIMEOUT);
    }

    private static ProgressEvent event(String level, String message) {
        return new ProgressEvent(level, message, null, null, null);
    }

    @Test
    void anEntryIsALogRequestWithTheSessionTheLevelAndTheLine() {
        known.add("s1");
        ProgressForwarder forwarder = forwarder(500, (url, json, timeout) -> new Http.Answer(204, ""));
        forwarder.offer("s1", "role");
        forwarder.accept("s1", "http://itb/callback/", event("WARNING", "aud is missing"));
        await().until(() -> posts.size() == 1);
        Post post = posts.get(0);
        assertEquals("http://itb/callback/log", post.url());
        assertEquals(JSON.createObjectNode().put("sessionId", "s1").put("level", "WARNING")
                .put("message", "[role] aud is missing"), post.body());
        assertEquals(TIMEOUT, post.timeout());
    }

    @Test
    void manyEventsReachItbInOrderAlsoWhenItbIsSlowerThanTheSimulator() {
        known.add("s1");
        ProgressForwarder forwarder = forwarder(500, (url, json, timeout) -> {
            Thread.sleep(2);
            return new Http.Answer(204, "");
        });
        for (int i = 1; i <= 200; i++) {
            forwarder.accept("s1", "http://itb/callback", event("INFO", "event " + i));
        }
        await().until(() -> posts.size() == 200);
        for (int i = 1; i <= 200; i++) {
            assertEquals("[simulator] event " + i, posts.get(i - 1).message());
        }
    }

    @Test
    void sessionsDoNotWaitForEachOther() throws InterruptedException {
        known.add("a");
        known.add("b");
        CountDownLatch release = new CountDownLatch(1);
        ProgressForwarder forwarder = forwarder(500, (url, json, timeout) -> {
            if (url.startsWith("http://itb-a/")) {
                release.await();
            }
            return new Http.Answer(204, "");
        });
        forwarder.accept("a", "http://itb-a/callback", event("INFO", "a1"));
        forwarder.accept("a", "http://itb-a/callback", event("INFO", "a2"));
        forwarder.accept("b", "http://itb-b/callback", event("INFO", "b1"));
        await().until(() -> posts.stream().anyMatch(post -> post.message().endsWith("b1")));
        assertEquals(2, posts.size(), "a1 hangs, a2 waits behind it, b1 is through");
        release.countDown();
        await().until(() -> posts.size() == 3);
        assertEquals(List.of("[simulator] a1", "[simulator] a2"), posts.stream()
                .filter(post -> post.url().startsWith("http://itb-a/")).map(Post::message).toList());
    }

    @Test
    void overTheCapOneNoticeAndNothingMore() throws InterruptedException {
        known.add("s1");
        ProgressForwarder forwarder = forwarder(2, (url, json, timeout) -> new Http.Answer(204, ""));
        forwarder.offer("s1", "role");
        for (int i = 1; i <= 5; i++) {
            forwarder.accept("s1", "http://itb/callback", event("INFO", "event " + i));
        }
        await().until(() -> posts.size() == 3);
        Thread.sleep(200);
        assertEquals(List.of("[role] event 1", "[role] event 2",
                        "[role] further progress events are not shown (limit 2)"),
                posts.stream().map(Post::message).toList());
        assertEquals(List.of("INFO", "INFO", "WARNING"),
                posts.stream().map(post -> post.body().get("level").asText()).toList());
    }

    @Test
    void theCapIsPerSession() {
        known.add("a");
        known.add("b");
        ProgressForwarder forwarder = forwarder(1, (url, json, timeout) -> new Http.Answer(204, ""));
        forwarder.accept("a", "http://itb/callback", event("INFO", "a1"));
        forwarder.accept("a", "http://itb/callback", event("INFO", "a2"));
        forwarder.accept("b", "http://itb/callback", event("INFO", "b1"));
        await().until(() -> posts.size() == 3);
        assertTrue(posts.stream().anyMatch(post -> post.message().equals("[simulator] b1")));
    }

    @Test
    void aForwardThatFailsIsDroppedAndTheNextOneIsSent() {
        known.add("s1");
        AtomicInteger calls = new AtomicInteger();
        ProgressForwarder forwarder = forwarder(500, (url, json, timeout) -> switch (calls.incrementAndGet()) {
            case 1 -> throw new IOException("connection refused");
            case 2 -> new Http.Answer(403, "");
            case 3 -> throw new IllegalStateException("anything else");
            default -> new Http.Answer(204, "");
        });
        for (int i = 1; i <= 4; i++) {
            forwarder.accept("s1", "http://itb/callback", event("INFO", "event " + i));
        }
        await().until(() -> posts.size() == 4);
        assertEquals(List.of("[simulator] event 1", "[simulator] event 2", "[simulator] event 3",
                "[simulator] event 4"), posts.stream().map(Post::message).toList(), "each once, in order, no retry");
    }

    @Test
    void endDropsWhatIsNotYetForwardedAndTheState() throws InterruptedException {
        known.add("s1");
        CountDownLatch first = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ProgressForwarder forwarder = forwarder(500, (url, json, timeout) -> {
            first.countDown();
            release.await();
            return new Http.Answer(204, "");
        });
        for (int i = 1; i <= 3; i++) {
            forwarder.accept("s1", "http://itb/callback", event("INFO", "event " + i));
        }
        first.await();
        forwarder.end("s1");
        known.remove("s1");
        release.countDown();
        Thread.sleep(200);
        assertEquals(1, posts.size(), "the one that was being posted; the two behind it are dropped");
        assertEquals(0, forwarder.sessions());
    }

    @Test
    void anEventThatRacesWithFinalizeLeavesNoState() {
        // the endpoint found the session, finalize removed it, then the event is accepted
        ProgressForwarder forwarder = forwarder(500, (url, json, timeout) -> new Http.Answer(403, ""));
        forwarder.accept("gone", "http://itb/callback", event("INFO", "late"));
        await().until(() -> posts.size() == 1);
        await().until(() -> forwarder.sessions() == 0);
    }

    @Test
    void withoutAReplyAddressNothingIsSent() throws InterruptedException {
        known.add("s1");
        ProgressForwarder forwarder = forwarder(500, (url, json, timeout) -> new Http.Answer(204, ""));
        forwarder.accept("s1", null, event("INFO", "m"));
        forwarder.accept("s1", " ", event("INFO", "m"));
        Thread.sleep(200);
        assertEquals(0, posts.size());
    }
}
