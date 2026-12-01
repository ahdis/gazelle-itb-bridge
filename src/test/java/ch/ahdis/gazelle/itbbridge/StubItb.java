package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * A stub of ITB's callback (rest/gitb_client.json): records every call with its path and JSON body when it arrives,
 * and answers 204 unless a test programmed the answer of an operation ({@link #answer}).
 */
public final class StubItb {

    /** @param host the Host header: the authority the caller addressed */
    public record Call(String path, JsonNode body, String host) {
    }

    private final HttpServer server;
    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private final ObjectMapper mapper = new ObjectMapper();

    private record Programmed(int status, long delayMillis) {
    }

    private final Map<String, Programmed> programmed = new ConcurrentHashMap<>();

    StubItb() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            calls.add(new Call(exchange.getRequestURI().getPath(),
                    mapper.readTree(exchange.getRequestBody().readAllBytes()), exchange.getRequestHeaders().getFirst("Host")));
            String path = exchange.getRequestURI().getPath();
            // the longest programmed suffix decides, so that one reply address can be told from another
            Programmed answer = programmed.entrySet().stream().filter(entry -> path.endsWith(entry.getKey()))
                    .max((a, b) -> Integer.compare(a.getKey().length(), b.getKey().length()))
                    .map(Map.Entry::getValue).orElse(new Programmed(204, 0));
            if (answer.delayMillis() > 0) {
                try {
                    Thread.sleep(answer.delayMillis());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            exchange.sendResponseHeaders(answer.status(), -1);
            exchange.close();
        });
        server.start();
    }

    /** The address ITB would send as Gitb-Reply-To. */
    public String replyTo() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/callback";
    }

    /** The address of another callback of the same stub: {@code <name>} in place of {@code callback}. */
    public String replyTo(String name) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/" + name;
    }

    /** Every call whose path ends with the suffix is answered with this status, after the delay. */
    public void answer(String pathSuffix, int status, java.time.Duration delay) {
        programmed.put(pathSuffix, new Programmed(status, delay.toMillis()));
    }

    public List<Call> calls() {
        return calls;
    }

    /** The recorded calls whose path ends with the suffix, in order of arrival. */
    public List<Call> calls(String pathSuffix) {
        return calls.stream().filter(call -> call.path().endsWith(pathSuffix)).toList();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void reset() {
        programmed.clear();
        calls.clear();
    }

    void stop() {
        server.stop(0);
    }
}
