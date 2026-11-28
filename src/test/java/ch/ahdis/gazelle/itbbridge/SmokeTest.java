package ch.ahdis.gazelle.itbbridge;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The application starts with both stubs next to it. The test resource applies to every test class. */
@QuarkusTest
@QuarkusTestResource(Stubs.class)
class SmokeTest {

    @Test
    void theApplicationAnswers() {
        given().get("/getModuleDefinition").then().statusCode(200);
    }

    @Test
    void theStubsAnswer() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        Stubs.simulator.reset();
        Stubs.itb.reset();
        HttpResponse<String> simulator = client.send(HttpRequest.newBuilder(
                        URI.create(Stubs.simulator.url() + "/simulation/v1/simulations?callback=x"))
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(201, simulator.statusCode());
        assertEquals("x", Stubs.simulator.onlyRequest().query().get("callback"));

        HttpResponse<String> itb = client.send(HttpRequest.newBuilder(
                        URI.create(Stubs.itb.replyTo() + "/notifyForMessage"))
                .POST(HttpRequest.BodyPublishers.ofString("{\"callId\": \"c\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(204, itb.statusCode());
        assertEquals("/callback/notifyForMessage", Stubs.itb.calls().get(0).path());
        assertEquals("c", Stubs.itb.calls().get(0).body().get("callId").asText());
    }
}
