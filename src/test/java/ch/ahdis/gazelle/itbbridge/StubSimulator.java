package ch.ahdis.gazelle.itbbridge;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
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
    private volatile Function<Request, Answer> behaviour = request -> SWITCH_TO_EXECUTION;

    StubSimulator() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            String rawQuery = exchange.getRequestURI().getRawQuery();
            Request request = new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(), rawQuery,
                    decode(rawQuery), new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
                    exchange.getRequestHeaders().getFirst("Host"));
            requests.add(request);
            Answer answer;
            try {
                answer = behaviour.apply(request);
            } catch (RuntimeException e) {
                answer = new Answer(500, String.valueOf(e));
            }
            byte[] bytes = answer.body() == null ? new byte[0] : answer.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(answer.status(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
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
        behaviour = request -> SWITCH_TO_EXECUTION;
    }

    void stop() {
        server.stop(0);
    }
}
