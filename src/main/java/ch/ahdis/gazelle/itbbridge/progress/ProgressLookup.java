package ch.ahdis.gazelle.itbbridge.progress;

import ch.ahdis.gazelle.itbbridge.Http;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;

/**
 * The opt-in (add-progress-events, design D1): before a setup the bridge reads the simulator's sequences,
 * {@code GET {simulator}/simulation/v1/sequences} ({@code SimulationAPI.getSimulationSequences}), and offers
 * progress only when the sequence of the setup declares a supported parameter {@code progress_url} of type TEXT.
 * The lookup can only add the parameter: every failure is "no progress" and one log line, and the setup that
 * follows decides what ITB sees. Not cached (design D2).
 */
@ApplicationScoped
public class ProgressLookup {

    private static final Logger LOG = Logger.getLogger(ProgressLookup.class);

    public static final String PARAMETER = "progress_url";
    static final String SEQUENCES = "/simulation/v1/sequences";

    @Inject
    Http http;

    @Inject
    ObjectMapper mapper;

    @ConfigProperty(name = "bridge.progress.enabled")
    boolean enabled;

    @ConfigProperty(name = "bridge.progress.lookup-timeout")
    Duration timeout;

    /**
     * @return the label for the lines of this sequence when it declares the parameter; nothing when it does not,
     *         when the lookup failed, and when progress is switched off (then no request is made)
     */
    public Optional<String> label(String simulator, String sequenceId) {
        if (!enabled) {
            return Optional.empty();
        }
        String url = simulator.trim().replaceAll("/+$", "") + SEQUENCES;
        Http.Answer answer;
        try {
            answer = http.get(url, timeout);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (IOException | IllegalArgumentException e) {
            LOG.infof("sequence lookup %s failed, no progress for this setup: %s", url, e);
            return Optional.empty();
        }
        if (answer.status() != 200) {
            LOG.infof("sequence lookup %s -> HTTP %d, no progress for this setup", url, answer.status());
            return Optional.empty();
        }
        Decision decision = decide(answer.body(), sequenceId, mapper);
        LOG.infof("sequence lookup %s -> HTTP 200, %d bytes; sequence '%s': %s", url, answer.body().length(),
                sequenceId, decision.why());
        return Optional.ofNullable(decision.label());
    }

    /**
     * @param label the label when progress is offered, null otherwise
     * @param why   one phrase for the log
     */
    record Decision(String label, String why) {
    }

    /** What the body of a lookup means for one sequence. A pure function. */
    static Decision decide(String body, String sequenceId, ObjectMapper mapper) {
        JsonNode sequences;
        try {
            sequences = mapper.readTree(body);
        } catch (JsonProcessingException e) {
            return new Decision(null, "the answer is not JSON, no progress");
        }
        if (sequences == null || !sequences.isArray()) {
            return new Decision(null, "the answer is not a list, no progress");
        }
        for (JsonNode sequence : sequences) {
            JsonNode id = sequence.get("id");
            if (id == null || !id.isTextual() || !id.asText().equals(sequenceId)) {
                continue;
            }
            for (JsonNode parameter : sequence.path("supportedParameters")) {
                if (PARAMETER.equals(parameter.path("name").asText(null))) {
                    if (!"TEXT".equals(parameter.path("type").asText(null))) {
                        return new Decision(null, PARAMETER + " is declared with type "
                                + parameter.path("type").asText("(none)") + ", not TEXT: no progress");
                    }
                    JsonNode role = sequence.path("simulatedRoles").path(0).path("name");
                    String label = role.isTextual() && !role.asText().isBlank()
                            ? role.asText() : ProgressEvent.DEFAULT_LABEL;
                    return new Decision(label, "declares " + PARAMETER + ", progress offered");
                }
            }
            return new Decision(null, "does not declare " + PARAMETER);
        }
        return new Decision(null, "not listed, no progress");
    }
}
