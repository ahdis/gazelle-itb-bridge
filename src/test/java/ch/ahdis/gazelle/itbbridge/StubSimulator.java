package ch.ahdis.gazelle.itbbridge;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * A stub Gazelle simulator: records what it is sent and answers what the test programmed. The answer is computed
 * by a function that runs before the response is written, so a test can post a report to the bridge while the
 * bridge's setup or resume call is still open.
 *
 * <p>The sequence lookup, {@code GET /simulation/v1/sequences} (add-progress-events), is answered and recorded
 * apart: {@link #requests()} is what the simulator was asked to do, {@link #lookups()} what it was asked about
 * itself. By default it lists no sequence, so that no setup is offered progress.
 */
public final class StubSimulator {

    /** @param host the Host header: the authority the caller addressed */
    public record Request(String method, String path, String rawQuery, Map<String, String> query, String body,
                          String host) {
    }

    public record Answer(int status, String body) {
    }

    public static final Answer SWITCH_TO_EXECUTION = new Answer(201, "{\"outcome\": \"switch-to-execution\"}");

    private final HttpServer server;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    public static final String SEQUENCES = "/simulation/v1/sequences";

    private record Sequences(int status, String body, Duration delay) {
    }

    private static final Sequences NO_SEQUENCES = new Sequences(200, "[]", Duration.ZERO);

    private final List<Request> lookups = new CopyOnWriteArrayList<>();
    private volatile Sequences sequences = NO_SEQUENCES;
    private volatile Function<Request, Answer> behaviour = request -> SWITCH_TO_EXECUTION;

    StubSimulator() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            String rawQuery = exchange.getRequestURI().getRawQuery();
            Request request = new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(), rawQuery,
                    decode(rawQuery), new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
                    exchange.getRequestHeaders().getFirst("Host"));
            Answer answer;
            if ("GET".equals(request.method()) && SEQUENCES.equals(request.path())) {
                lookups.add(request);
                Sequences programmed = sequences;
                if (!programmed.delay().isZero()) {
                    try {
                        Thread.sleep(programmed.delay());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                answer = new Answer(programmed.status(), programmed.body());
            } else {
                requests.add(request);
                try {
                    answer = behaviour.apply(request);
                } catch (RuntimeException e) {
                    answer = new Answer(500, String.valueOf(e));
                }
            }
            byte[] bytes = answer.body() == null ? new byte[0] : answer.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            try {
                exchange.sendResponseHeaders(answer.status(), bytes.length == 0 ? -1 : bytes.length);
                if (bytes.length > 0) {
                    exchange.getResponseBody().write(bytes);
                }
            } catch (IOException e) {
                // the caller gave up on a delayed answer
            }
            exchange.close();
        });
        server.start();
    }

    private static Map<String, String> decode(String rawQuery) {
        Map<String, String> query = new LinkedHashMap<>();
        if (rawQuery != null) {
            for (String pair : rawQuery.split("&")) {
                int eq = pair.indexOf('=');
                query.put(URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8),
                        eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
        }
        return query;
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void answer(int status, String body) {
        behaviour = request -> new Answer(status, body);
    }

    public void behaviour(Function<Request, Answer> behaviour) {
        this.behaviour = behaviour;
    }

    /** The answer to the sequence lookup: 200 with this JSON. */
    public void sequences(String json) {
        sequencesAnswer(200, json, Duration.ZERO);
    }

    public void sequencesAnswer(int status, String body, Duration delay) {
        sequences = new Sequences(status, body, delay);
    }

    /**
     * One {@code SimulationSequenceDTO} as a simulator lists it: the id, one simulated role (none for null) and
     * the supported parameters, each given as {@code name:TYPE}.
     */
    public static String sequence(String id, String role, String... parameters) {
        StringBuilder json = new StringBuilder("{\"id\": \"" + id + "\", \"name\": \"" + id + "\", \"simulatedRoles\": [");
        if (role != null) {
            json.append("{\"name\": \"").append(role).append("\", \"description\": \"a role\"}");
        }
        json.append("], \"supportedParameters\": [");
        for (int i = 0; i < parameters.length; i++) {
            String[] parts = parameters[i].split(":");
            json.append(i == 0 ? "" : ", ").append("{\"name\": \"").append(parts[0]).append("\", \"type\": \"")
                    .append(parts[1]).append("\", \"required\": false}");
        }
        return json.append("]}").toString();
    }

    /** The sequence lookups, apart from {@link #requests()}. */
    public List<Request> lookups() {
        return lookups;
    }

    /** Plays a simulator that reports progress: posts one event to the URL it was given; the status. */
    public static int postEvent(String progressUrl, String json) {
        try {
            return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(progressUrl))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public List<Request> requests() {
        return requests;
    }

    public Request onlyRequest() {
        if (requests.size() != 1) {
            throw new AssertionError("expected one request at the stub simulator, got " + requests);
        }
        return requests.get(0);
    }

    public void reset() {
        requests.clear();
        lookups.clear();
        sequences = NO_SEQUENCES;
        behaviour = request -> SWITCH_TO_EXECUTION;
    }

    void stop() {
        server.stop(0);
    }
}
