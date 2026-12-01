package ch.ahdis.gazelle.itbbridge.gazelle;

import ch.ahdis.gazelle.itbbridge.Http;
import ch.ahdis.gazelle.itbbridge.progress.ProgressResource;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import net.ihe.gazelle.simulation.business.setup.SimulationRequest;
import net.ihe.gazelle.simulation.jaxrs.api.technical.dto.setup.SimulationRequestDTO;
import net.ihe.gazelle.simulation.jaxrs.api.technical.ws.SimulationCallbackAPI;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * The client side of the Gazelle Simulation Service API ({@code SimulationAPI}): setup and resume, returning the
 * simulator's status and body as they came (design D2, D3).
 */
@ApplicationScoped
public class SimulationClient {

    static final String SIMULATIONS = "/simulation/v1/simulations";

    @Inject
    Http http;

    @Inject
    ObjectMapper mapper;

    @ConfigProperty(name = "bridge.public-url")
    String publicUrl;

    @ConfigProperty(name = "bridge.simulator.request-timeout")
    Duration requestTimeout;

    /**
     * The one shape {@code SimulationCallbackImpl} parses: the base URL, the callback API's path, then
     * {@code ?session=<id>}.
     */
    public String callbackUrl(String sessionId) {
        return stripSlashes(publicUrl) + SimulationCallbackAPI.PATH + "?session=" + sessionId;
    }

    /** Where a simulator that declares {@code progress_url} posts its events (capability progress-events). */
    public String progressUrl(String sessionId) {
        return stripSlashes(publicUrl) + ProgressResource.PATH + "?session=" + sessionId;
    }

    public String setupUrl(String simulator, String sessionId) {
        return stripSlashes(simulator) + SIMULATIONS + "?callback="
                + URLEncoder.encode(callbackUrl(sessionId), StandardCharsets.UTF_8);
    }

    public String resumeUrl(String simulator, String simulationId) {
        return stripSlashes(simulator) + SIMULATIONS + "/"
                + URLEncoder.encode(simulationId, StandardCharsets.UTF_8).replace("+", "%20") + "/resume";
    }

    public Http.Answer setup(String simulator, String sessionId, SimulationRequest request)
            throws IOException, InterruptedException {
        return http.post(setupUrl(simulator, sessionId), mapper.writeValueAsString(new SimulationRequestDTO(request)),
                requestTimeout);
    }

    public Http.Answer resume(String simulator, String simulationId) throws IOException, InterruptedException {
        return http.post(resumeUrl(simulator, simulationId), null, requestTimeout);
    }

    static String stripSlashes(String url) {
        return url.trim().replaceAll("/+$", "");
    }
}
