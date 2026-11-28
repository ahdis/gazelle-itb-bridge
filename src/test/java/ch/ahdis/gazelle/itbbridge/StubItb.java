package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/** A stub of ITB's callback (rest/gitb_client.json): records every call with its path and JSON body, answers 204. */
public final class StubItb {

    /** @param host the Host header: the authority the caller addressed */
    public record Call(String path, JsonNode body, String host) {
    }

    private final HttpServer server;
    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private final ObjectMapper mapper = new ObjectMapper();

    StubItb() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            calls.add(new Call(exchange.getRequestURI().getPath(),
                    mapper.readTree(exchange.getRequestBody().readAllBytes()), exchange.getRequestHeaders().getFirst("Host")));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
    }

    /** The address ITB would send as Gitb-Reply-To. */
    public String replyTo() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/callback";
    }

    public List<Call> calls() {
        return calls;
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void reset() {
        calls.clear();
    }

    void stop() {
        server.stop(0);
    }
}
