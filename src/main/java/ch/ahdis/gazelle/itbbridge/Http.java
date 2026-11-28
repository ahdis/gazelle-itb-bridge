package ch.ahdis.gazelle.itbbridge;

import jakarta.enterprise.context.ApplicationScoped;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * The one outgoing HTTP client (design D3): POSTs to a URL known only at run time and returns the raw status and
 * body, whatever the status. HTTP/1.1, so that no clear-text upgrade to HTTP/2 is tried on a simulator.
 */
@ApplicationScoped
public class Http {

    public record Answer(int status, String body) {
        public boolean is2xx() {
            return status >= 200 && status < 300;
        }
    }

    private final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    /**
     * @param json the JSON body, or null for a POST without one
     * @throws IOException              when the peer cannot be reached or does not answer in time
     * @throws IllegalArgumentException when the URL is not one
     */
    public Answer post(String url, String json, Duration timeout) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(json == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new Answer(response.statusCode(), response.body() == null ? "" : response.body());
    }
}
