package ch.ahdis.gazelle.itbbridge;

import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import ch.ahdis.gazelle.itbbridge.session.SessionStore.Interaction;
import com.fasterxml.jackson.databind.JsonNode;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static ch.ahdis.gazelle.itbbridge.Itb.in;
import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Capability interaction-relay: every requirement of its spec, against the stub ITB. The notify delay is 300 ms. */
@QuarkusTest
class InteractionRelayTest {

    /** Longer than the notify delay: what would have been sent by now, has been. */
    static final Duration SETTLE = Duration.ofMillis(900);

    @Inject
    SessionStore sessions;

    @BeforeEach
    void reset() {
        Stubs.simulator.reset();
        Stubs.itb.reset();
        // the application is shared by the test classes: nothing pending from an earlier test
        sessions.interactions(null).forEach(interaction -> sessions.takeInteraction(interaction.id()));
    }

    /** The acknowledgement of iuaHcpTokenPerson, as ITB sends it. */
    private static void acknowledgement(String session, String callId, String itbSession) {
        Itb.receive(session, callId, in("interaction", "acknowledge"), in("itbSession", itbSession),
                in("instruction", "Run your client"));
    }

    private static JsonNode onlyNotification() {
        await().until(() -> !Stubs.itb.calls().isEmpty());
        assertEquals(1, Stubs.itb.calls().size());
        return Stubs.itb.calls().get(0).body();
    }

    private static List<String> contextNames(JsonNode tar) {
        List<String> names = new ArrayList<>();
        tar.path("context").path("item").forEach(item -> names.add(item.path("name").asText()));
        return names;
    }

    // --- A delegated interaction is held

    @Test
    void theAcknowledgementIsHeldAndNothingIsSentToItb() throws InterruptedException {
        String session = Itb.initiate();
        acknowledgement(session, "c2", "itb-1");
        List<Interaction> pending = sessions.interactions(null);
        assertEquals(1, pending.size());
        Interaction held = pending.get(0);
        assertEquals(session, held.sessionId());
        assertEquals("c2", held.callId());
        assertEquals(Stubs.itb.replyTo(), held.replyTo());
        assertEquals(Map.of("interaction", "acknowledge", "itbSession", "itb-1", "instruction", "Run your client"),
                held.inputs());
        assertEquals(List.of("interaction", "itbSession", "instruction"), List.copyOf(held.inputs().keySet()));
        Thread.sleep(SETTLE);
        assertEquals(0, Stubs.itb.calls().size());
    }

    @Test
    void heldWithoutAnInstruction() {
        String session = Itb.initiate();
        Itb.receive(session, "c2", in("interaction", "acknowledge"), in("itbSession", "itb-1"));
        assertEquals(Map.of("interaction", "acknowledge", "itbSession", "itb-1"),
                sessions.interactions(null).get(0).inputs());
    }

    @Test
    void aMapInputContributesItsItems() {
        String session = Itb.initiate();
        Itb.receive(session, "c2", Itb.map("config", in("interaction", "acknowledge"), in("itbSession", "itb-1")),
                in("role", "HCP"));
        Interaction held = sessions.interactions(null).get(0);
        assertEquals(List.of("interaction", "itbSession", "role"), List.copyOf(held.inputs().keySet()));
        assertEquals("itb-1", held.inputs().get("itbSession"));
    }

    @Test
    void anInputWithoutAValueIsHeldAsTheEmptyString() {
        String session = Itb.initiate();
        Itb.receive(session, "c2", in("interaction", "acknowledge"), in("instruction", null));
        assertEquals("", sessions.interactions(null).get(0).inputs().get("instruction"));
    }

    @Test
    void anInteractionForAnUnknownSessionIsNotHeld() {
        Itb.receive("no-such-session", "c2", in("interaction", "acknowledge"), in("itbSession", "itb-1"));
        assertEquals(0, sessions.interactions(null).size());
        assertEquals(0, Itb.interactions().size());
    }

    // --- An interaction next to a simulation wait

    @Test
    void aReportWhileAnInteractionIsPending() throws InterruptedException {
        String session = Itb.initiate();
        acknowledgement(session, "c2", "itb-1");
        Itb.receive(session, "c3");
        Itb.report(session, "{\"result\": \"PASSED\", \"sequenceId\": \"s\"}").then().statusCode(200);
        JsonNode notification = onlyNotification();
        assertEquals("c3", notification.get("callId").asText());
        assertEquals("PASSED", Itb.context(notification.get("report"), "result"));
        Thread.sleep(SETTLE);
        assertEquals(1, Stubs.itb.calls().size());
        assertEquals(1, Itb.interactions("itb-1").size(), "the interaction is still pending");
    }

    @Test
    void aCompletionWhileAReceiveWaits() throws InterruptedException {
        String session = Itb.initiate();
        Itb.receive(session, "c3");
        acknowledgement(session, "c2", "itb-1");
        Itb.complete(Itb.interactionId("itb-1"), "{}").then().statusCode(200);
        JsonNode notification = onlyNotification();
        assertEquals("c2", notification.get("callId").asText());
        assertEquals("true", Itb.context(notification.get("report"), "completed"));
        Thread.sleep(SETTLE);
        assertEquals(1, Stubs.itb.calls().size(), "the waiting receive got nothing");

        Itb.report(session, "{\"result\": \"PASSED\"}").then().statusCode(200);
        await().until(() -> Stubs.itb.calls().size() == 2);
        assertEquals("c3", Stubs.itb.calls().get(1).body().get("callId").asText());
        assertEquals("PASSED", Itb.context(Stubs.itb.calls().get(1).body().get("report"), "result"));
    }

    // --- Listing the pending interactions

    @Test
    void onePendingInteractionIsListed() {
        String session = Itb.initiate();
        String instruction = "Run your client (issuer http://x/iua/abc; user …)";
        Itb.receive(session, "c2", in("interaction", "acknowledge"), in("itbSession", "itb-1"),
                in("instruction", instruction));
        JsonNode list = Itb.interactions();
        assertTrue(list.isArray());
        assertEquals(1, list.size());
        JsonNode listed = list.get(0);
        assertEquals(List.of("id", "since", "interaction", "itbSession", "instruction"),
                List.copyOf(listed.properties().stream().map(Map.Entry::getKey).toList()));
        assertEquals(sessions.interactions(null).get(0).id(), listed.get("id").asText());
        // ISO 8601 with offset
        OffsetDateTime.parse(listed.get("since").asText());
        assertEquals("acknowledge", listed.get("interaction").asText());
        assertEquals("itb-1", listed.get("itbSession").asText());
        assertEquals(instruction, listed.get("instruction").asText());
    }

    @Test
    void nothingPendingIsAnEmptyArray() {
        given().get("/interactions").then().statusCode(200).contentType("application/json").body(equalTo("[]"));
    }

    @Test
    void anotherHandlerConfigInputIsListed() {
        String session = Itb.initiate();
        Itb.receive(session, "c2", in("interaction", "acknowledge"), in("itbSession", "itb-1"), in("role", "HCP"));
        assertEquals("HCP", Itb.interactions().get(0).get("role").asText());
    }

    @Test
    void anInputNamedIdOrSinceDoesNotReplaceTheBridgesOwn() {
        String session = Itb.initiate();
        Itb.receive(session, "c2", in("interaction", "acknowledge"), in("id", "mine"), in("since", "yesterday"),
                in("itbSession", "itb-1"));
        JsonNode listed = Itb.interactions().get(0);
        assertEquals(sessions.interactions(null).get(0).id(), listed.get("id").asText());
        OffsetDateTime.parse(listed.get("since").asText());
        assertEquals(List.of("id", "since", "interaction", "itbSession"),
                listed.properties().stream().map(Map.Entry::getKey).toList());
    }

    @Test
    void theListIsInOrderOfArrival() {
        String one = Itb.initiate();
        String two = Itb.initiate();
        acknowledgement(one, "c1", "itb-a");
        acknowledgement(two, "c2", "itb-b");
        acknowledgement(one, "c3", "itb-c");
        JsonNode list = Itb.interactions();
        assertEquals(List.of("itb-a", "itb-b", "itb-c"), List.of(list.get(0).get("itbSession").asText(),
                list.get(1).get("itbSession").asText(), list.get(2).get("itbSession").asText()));
    }

    /** What run-iua-person.sh does with the listing: its expression for the issuer, on the instruction as listed. */
    @Test
    void theListingIsWhatTheScriptParses() {
        String session = Itb.initiate();
        String instruction = "Point your client at the simulator\n"
                + "(issuer http://127.0.0.1:8102/s/abc; take every other URL from the metadata) and log in as \"hcp\".";
        Itb.receive(session, "c2", in("interaction", "acknowledge"), in("itbSession", "itb-script"),
                in("instruction", instruction));
        String issuer = null;
        String id = null;
        for (JsonNode it : Itb.interactions("itb-script")) {
            if ("acknowledge".equals(it.path("interaction").asText())) {
                Matcher matcher = Pattern.compile("\\(issuer (\\S+);").matcher(it.path("instruction").asText(""));
                issuer = matcher.find() ? matcher.group(1) : "";
                id = it.get("id").asText();
                break;
            }
        }
        assertEquals("http://127.0.0.1:8102/s/abc", issuer);
        assertEquals(sessions.interactions(null).get(0).id(), id);
    }

    // --- Listing by ITB session

    @Test
    void twoItbSessions() {
        String one = Itb.initiate();
        String two = Itb.initiate();
        acknowledgement(one, "c1", "itb-1");
        acknowledgement(two, "c2", "itb-2");
        JsonNode first = Itb.interactions("itb-1");
        assertEquals(1, first.size());
        assertEquals("itb-1", first.get(0).get("itbSession").asText());
        assertEquals(2, Itb.interactions().size());
        assertEquals(2, Itb.interactions("").size(), "an empty itbSession= lists all");
    }

    @Test
    void anItbSessionWithoutInteractions() {
        acknowledgement(Itb.initiate(), "c1", "itb-1");
        given().queryParam("itbSession", "itb-9").get("/interactions").then().statusCode(200)
                .contentType("application/json").body(equalTo("[]"));
    }

    // --- Completing an interaction, and the reply address of a completion

    @Test
    void theAcknowledgementIsCompleted() throws InterruptedException {
        String session = Itb.initiate();
        acknowledgement(session, "c2", "itb-1");
        String id = Itb.interactionId("itb-1");
        given().contentType("application/json").body("{}").post("/interactions/" + id).then().statusCode(200)
                .contentType("application/json").body(equalTo("{}"));
        assertEquals(0, Itb.interactions().size(), "no longer listed");
        assertEquals(0, Stubs.itb.calls().size(), "the answer comes before the notification");
        JsonNode notification = onlyNotification();
        assertEquals("/callback/notifyForMessage", Stubs.itb.calls().get(0).path());
        assertEquals(session, notification.get("sessionId").asText());
        assertEquals("c2", notification.get("callId").asText());
        assertTrue(notification.get("report").isObject());
        Thread.sleep(SETTLE);
        assertEquals(1, Stubs.itb.calls().size(), "one notification");
    }

    @Test
    void theReceiveHadNoReplyAddress() {
        String session = Itb.initiate(Stubs.itb.replyTo() + "/of-initiate");
        acknowledgement(session, "c2", "itb-1");
        Itb.complete(Itb.interactionId("itb-1"), "{}").then().statusCode(200);
        onlyNotification();
        assertEquals("/callback/of-initiate/notifyForMessage", Stubs.itb.calls().get(0).path());
    }

    @Test
    void theReplyAddressOfTheReceiveIsUsed() {
        String session = Itb.initiate("http://127.0.0.1:1/another-address");
        given().contentType("application/json").header("Gitb-Reply-To", Stubs.itb.replyTo() + "/of-receive")
                .body(Map.of("sessionId", session, "callId", "c2", "input",
                        List.of(in("interaction", "acknowledge"), in("itbSession", "itb-1"))))
                .post("/receive").then().statusCode(204);
        Itb.complete(Itb.interactionId("itb-1"), "{}").then().statusCode(200);
        onlyNotification();
        assertEquals("/callback/of-receive/notifyForMessage", Stubs.itb.calls().get(0).path());
    }

    // --- The TAR of a completed interaction

    @Test
    void theTarWithoutAnswers() {
        acknowledgement(Itb.initiate(), "c2", "itb-1");
        Itb.complete(Itb.interactionId("itb-1"), "{}").then().statusCode(200);
        JsonNode tar = onlyNotification().get("report");
        assertEquals("SUCCESS", tar.get("result").asText());
        assertEquals(List.of("completed"), contextNames(tar));
        assertEquals("true", Itb.context(tar, "completed"));
        assertEquals(List.of("INFO completed through the bridge's /interactions (acknowledge)"), Itb.items(tar));
        assertEquals(1, tar.get("counters").get("nrOfAssertions").asInt());
        assertEquals(0, tar.get("counters").get("nrOfWarnings").asInt());
        assertEquals(0, tar.get("counters").get("nrOfErrors").asInt());
    }

    @Test
    void theTarWithAnswersForTheStepsRequests() {
        acknowledgement(Itb.initiate(), "c2", "itb-1");
        Itb.complete(Itb.interactionId("itb-1"),
                "{\"comment\": \"done\", \"count\": 2, \"ok\": true, \"note\": null, \"more\": {\"a\": [1, \"b\"]}}")
                .then().statusCode(200);
        JsonNode tar = onlyNotification().get("report");
        assertEquals(List.of("comment", "count", "ok", "note", "more", "completed"), contextNames(tar));
        assertEquals("done", Itb.context(tar, "comment"));
        assertEquals("2", Itb.context(tar, "count"));
        assertEquals("true", Itb.context(tar, "ok"));
        assertEquals("", Itb.context(tar, "note"));
        assertEquals("{\"a\":[1,\"b\"]}", Itb.context(tar, "more"));
        assertEquals("true", Itb.context(tar, "completed"));
    }

    @Test
    void aPostedCompletedIsLeftOut() {
        acknowledgement(Itb.initiate(), "c2", "itb-1");
        Itb.complete(Itb.interactionId("itb-1"), "{\"completed\": \"false\"}").then().statusCode(200);
        JsonNode tar = onlyNotification().get("report");
        assertEquals(List.of("completed"), contextNames(tar));
        assertEquals("true", Itb.context(tar, "completed"));
    }

    // --- The body of a completion

    @Test
    void curlWithoutAContentTypeHeader() {
        acknowledgement(Itb.initiate(), "c2", "itb-1");
        given().header("Content-Type", "application/x-www-form-urlencoded").body("{}")
                .post("/interactions/" + Itb.interactionId("itb-1")).then().statusCode(200).body(equalTo("{}"));
        assertEquals("true", Itb.context(onlyNotification().get("report"), "completed"));
        assertEquals(0, Itb.interactions().size());
    }

    @Test
    void anEmptyBody() {
        acknowledgement(Itb.initiate(), "c2", "itb-1");
        given().post("/interactions/" + Itb.interactionId("itb-1")).then().statusCode(200);
        assertEquals(List.of("completed"), contextNames(onlyNotification().get("report")));
    }

    @Test
    void aBodyOfWhitespaceCountsAsEmpty() {
        acknowledgement(Itb.initiate(), "c2", "itb-1");
        Itb.complete(Itb.interactionId("itb-1"), " \n").then().statusCode(200);
        assertEquals(List.of("completed"), contextNames(onlyNotification().get("report")));
    }

    @Test
    void aBodyThatIsNotAJsonObjectIsRefusedAndTheInteractionKept() throws InterruptedException {
        acknowledgement(Itb.initiate(), "c2", "itb-1");
        String id = Itb.interactionId("itb-1");
        for (String body : List.of("oops", "[]", "\"text\"", "3", "null", "{} {}", "{\"a\": ")) {
            Response response = Itb.complete(id, body);
            assertEquals(400, response.statusCode(), body);
            assertTrue(response.contentType().startsWith("application/json"), body);
            assertFalse(Itb.tree(response.asString()).path("error").asText().isEmpty(), body);
        }
        Thread.sleep(SETTLE);
        assertEquals(0, Stubs.itb.calls().size(), "nothing is sent to ITB");
        assertEquals(id, Itb.interactionId("itb-1"), "still listed");
        Itb.complete(id, "{}").then().statusCode(200);
        // not left in flight for the next test
        onlyNotification();
    }

    // --- An interaction that is not pending

    @Test
    void anUnknownId() throws InterruptedException {
        acknowledgement(Itb.initiate(), "c2", "itb-1");
        Response response = Itb.complete("nope", "{}");
        assertEquals(404, response.statusCode());
        assertEquals(Itb.tree("{\"error\": \"no such pending interaction\"}"), Itb.tree(response.asString()));
        Thread.sleep(SETTLE);
        assertEquals(0, Stubs.itb.calls().size());
        assertEquals(1, Itb.interactions().size());
    }

    @Test
    void anUnknownIdWithABadBodyIsABadBody() {
        assertEquals(400, Itb.complete("nope", "oops").statusCode());
    }

    @RepeatedTest(20)
    void completedTwiceOneAfterTheOther() throws InterruptedException {
        acknowledgement(Itb.initiate(), "c2", "itb-1");
        String id = Itb.interactionId("itb-1");
        assertEquals(200, Itb.complete(id, "{}").statusCode());
        assertEquals(404, Itb.complete(id, "{}").statusCode());
        onlyNotification();
        Thread.sleep(Duration.ofMillis(500));
        assertEquals(1, Stubs.itb.calls().size(), "exactly one notification");
    }

    @RepeatedTest(20)
    void completedTwiceAtTheSameTime() throws Exception {
        acknowledgement(Itb.initiate(), "c2", "itb-1");
        String id = Itb.interactionId("itb-1");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> answers = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                answers.add(pool.submit(() -> {
                    go.await();
                    return Itb.complete(id, "{}").statusCode();
                }));
            }
            go.countDown();
            List<Integer> statuses = new ArrayList<>(List.of(answers.get(0).get(), answers.get(1).get()));
            statuses.sort(null);
            assertEquals(List.of(200, 404), statuses);
        } finally {
            pool.shutdownNow();
        }
        onlyNotification();
        Thread.sleep(Duration.ofMillis(500));
        assertEquals(1, Stubs.itb.calls().size(), "exactly one notification");
    }

    // --- The end of the session drops its interactions

    @Test
    void theAcknowledgementTimesOut() throws InterruptedException {
        String session = Itb.initiate();
        acknowledgement(session, "c2", "itb-1");
        Itb.finalizeSession(session);
        assertEquals(0, Itb.interactions().size());
        Thread.sleep(SETTLE);
        assertEquals(0, Stubs.itb.calls().size());
    }

    @Test
    void aCompletionAfterTheEndOfTheSession() throws InterruptedException {
        String session = Itb.initiate();
        acknowledgement(session, "c2", "itb-1");
        String id = Itb.interactionId("itb-1");
        Itb.finalizeSession(session);
        assertEquals(404, Itb.complete(id, "{}").statusCode());
        Thread.sleep(SETTLE);
        assertEquals(0, Stubs.itb.calls().size());
    }

    @Test
    void anotherSessionsInteractionStays() {
        String one = Itb.initiate();
        String two = Itb.initiate();
        acknowledgement(one, "c1", "itb-1");
        acknowledgement(two, "c2", "itb-2");
        Itb.finalizeSession(one);
        JsonNode list = Itb.interactions();
        assertEquals(1, list.size());
        assertEquals("itb-2", list.get(0).get("itbSession").asText());
        Itb.complete(list.get(0).get("id").asText(), "{}").then().statusCode(200);
        JsonNode notification = onlyNotification();
        assertEquals(two, notification.get("sessionId").asText());
        assertEquals("c2", notification.get("callId").asText());
    }
}
