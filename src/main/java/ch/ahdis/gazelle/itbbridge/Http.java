package ch.ahdis.gazelle.itbbridge;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The one outgoing HTTP client (design D3): POSTs to a URL known only at run time, or GETs it (the sequence lookup
 * of add-progress-events), and returns the raw status and body, whatever the status. HTTP/1.1, so that no clear-text upgrade to HTTP/2 is tried on a simulator.
 *
 * <p>With {@code bridge.loopback-host} set, a URL on the loopback is called at that host instead
 * (add-container, design D3): inside a container the simulators and ITB that are addressed on the host's loopback
 * are at {@code host.docker.internal}. Only what the bridge calls itself goes through here; what it passes on (the
 * callback URL, simulation parameters) is never rewritten.
 *
 * <p>A singleton without a client proxy: the notifier still posts with it while the application stops.
 */
@Singleton
public class Http {

    private static final Logger LOG = Logger.getLogger(Http.class);

    /** The hosts that name the loopback, as {@link URI#getHost()} gives them. */
    private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "localhost", "[::1]");

    public record Answer(int status, String body) {
        public boolean is2xx() {
            return status >= 200 && status < 300;
        }
    }

    @Inject
    @ConfigProperty(name = "bridge.loopback-host")
    Optional<String> loopbackHost;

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
        URI uri = redirected("POST", url);
        HttpRequest request = HttpRequest.newBuilder(uri)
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

    /**
     * A GET that asks for JSON. The timeout bounds the whole exchange, the body included: a peer that sends its
     * headers and then stalls is given up as one that does not answer.
     *
     * @throws IOException              when the peer cannot be reached or does not answer in time
     * @throws IllegalArgumentException when the URL is not one
     */
    public Answer get(String url, Duration timeout) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(redirected("GET", url))
                .timeout(timeout)
                .header("Accept", "application/json")
                .GET()
                .build();
        CompletableFuture<HttpResponse<String>> pending =
                client.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        try {
            HttpResponse<String> response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return new Answer(response.statusCode(), response.body() == null ? "" : response.body());
        } catch (TimeoutException e) {
            pending.cancel(true);
            throw new IOException("no answer within " + timeout);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause());
        } catch (InterruptedException e) {
            pending.cancel(true);
            throw e;
        }
    }

    private URI redirected(String method, String url) {
        URI uri = redirect(URI.create(url), loopbackHost.map(String::trim).filter(host -> !host.isEmpty()).orElse(null));
        if (!uri.toString().equals(url)) {
            LOG.infof("%s %s (bridge.loopback-host, for %s)", method, uri, url);
        }
        return uri;
    }

    /**
     * The URL with its host replaced when that host is the loopback and a loopback host is configured; scheme,
     * port, path and query stay as they are, character for character.
     *
     * @param loopbackHost the configured host, or null for none
     */
    public static URI redirect(URI uri, String loopbackHost) {
        String host = uri.getHost();
        if (loopbackHost == null || host == null || !LOOPBACK.contains(host.toLowerCase())) {
            return uri;
        }
        StringBuilder redirected = new StringBuilder(uri.getScheme()).append("://");
        if (uri.getRawUserInfo() != null) {
            redirected.append(uri.getRawUserInfo()).append('@');
        }
        redirected.append(loopbackHost);
        if (uri.getPort() != -1) {
            redirected.append(':').append(uri.getPort());
        }
        if (uri.getRawPath() != null) {
            redirected.append(uri.getRawPath());
        }
        if (uri.getRawQuery() != null) {
            redirected.append('?').append(uri.getRawQuery());
        }
        if (uri.getRawFragment() != null) {
            redirected.append('#').append(uri.getRawFragment());
        }
        return URI.create(redirected.toString());
    }
}
