package ch.ahdis.gazelle.itbbridge.gazelle;

import ch.ahdis.gazelle.itbbridge.Http;
import ch.ahdis.gazelle.itbbridge.gitb.Tars;
import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gitb.model.core.AnyContent;
import com.gitb.model.tr.TAR;
import com.gitb.model.tr.TestResultType;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import net.ihe.gazelle.simulation.business.setup.SimulationRequest;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.util.List;

/**
 * A GITB send step: set up or resume a simulation and report how the simulator answered. A send that cannot
 * work is refused before the simulator is called (design D10.2); every TAR has the four context items.
 */
@ApplicationScoped
public class SendHandler {

    private static final Logger LOG = Logger.getLogger(SendHandler.class);

    @Inject
    SimulationClient client;

    @Inject
    SessionStore sessions;

    @Inject
    ObjectMapper mapper;

    @ConfigProperty(name = "bridge.default-timeout-seconds")
    int defaultTimeoutSeconds;

    public TAR send(String sessionId, List<AnyContent> input) {
        SendInputs inputs = SendInputs.of(input);
        String operation = inputs.operation() == null ? "setup" : inputs.operation();
        boolean resume = "resume".equals(operation);

        if (sessions.find(sessionId).isEmpty()) {
            return refused(inputs, "unknown session: " + sessionId);
        }
        if (inputs.simulator() == null) {
            return refused(inputs, "input 'simulator' is missing");
        }
        if (!resume && !"setup".equals(operation)) {
            return refused(inputs, "input 'operation' is neither setup nor resume: " + operation);
        }

        Http.Answer answer;
        String url;
        try {
            if (resume) {
                if (inputs.simulationId() == null) {
                    return refused(inputs, "input 'simulationId' is missing (resume)");
                }
                url = client.resumeUrl(inputs.simulator(), inputs.simulationId());
                answer = client.resume(inputs.simulator(), inputs.simulationId());
            } else {
                if (inputs.sequenceId() == null) {
                    return refused(inputs, "input 'sequenceId' is missing (setup)");
                }
                int timeout;
                try {
                    timeout = SendInputs.timeout(inputs.timeoutSeconds(), defaultTimeoutSeconds);
                } catch (IllegalArgumentException e) {
                    return refused(inputs, e.getMessage());
                }
                SimulationRequest request = new SimulationRequest().setSequenceId(inputs.sequenceId())
                        .setTimeoutSeconds(timeout).setSimulationParameters(inputs.parameters());
                url = client.setupUrl(inputs.simulator(), sessionId);
                answer = client.setup(inputs.simulator(), sessionId, request);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return failed(inputs, "", "simulator unreachable: interrupted");
        } catch (IOException | IllegalArgumentException e) {
            LOG.warnf("send %s: simulator unreachable: %s", operation, e);
            return failed(inputs, "", "simulator unreachable: " + e);
        }
        LOG.infof("send %s -> %s : HTTP %d %s", operation, url, answer.status(), cut(answer.body(), 200));

        JsonNode body = object(answer.body());
        String instruction = text(body, "instruction");
        String simulationId = text(body, "simulationId");
        if (simulationId == null) {
            simulationId = inputs.simulationId();
        }
        String outcome = switch (answer.status()) {
            case 201 -> "SwitchToExecution";
            case 202 -> "AdditionalInstructions";
            default -> !answer.is2xx() ? "" : instruction != null && !instruction.isEmpty()
                    ? "AdditionalInstructions" : "SwitchToExecution";
        };
        List<AnyContent> context = context(String.valueOf(answer.status()), outcome, simulationId, instruction);
        if (answer.is2xx()) {
            return Tars.tar(TestResultType.SUCCESS, context, List.of());
        }
        return Tars.tar(TestResultType.FAILURE, context,
                List.of(Tars.error(operation + ": HTTP " + answer.status() + " " + cut(answer.body(), 500))));
    }

    private static TAR refused(SendInputs inputs, String why) {
        LOG.warnf("send refused: %s", why);
        return failed(inputs, "", why);
    }

    private static TAR failed(SendInputs inputs, String httpStatus, String why) {
        return Tars.tar(TestResultType.FAILURE, context(httpStatus, "", inputs.simulationId(), ""),
                List.of(Tars.error(why)));
    }

    private static List<AnyContent> context(String httpStatus, String outcome, String simulationId,
                                            String instruction) {
        return List.of(Tars.content("httpStatus", httpStatus), Tars.content("outcome", outcome),
                Tars.content("simulationId", simulationId), Tars.content("instruction", instruction));
    }

    /** The answer as a JSON object, or null: {@code SetupOutcomeDTO} needs Gazelle's sub-type registration. */
    private JsonNode object(String body) {
        try {
            JsonNode tree = body.isBlank() ? null : mapper.readTree(body);
            return tree != null && tree.isObject() ? tree : null;
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static String text(JsonNode object, String name) {
        JsonNode value = object == null ? null : object.get(name);
        return value != null && value.isValueNode() && !value.isNull() ? value.asText() : null;
    }

    private static String cut(String text, int length) {
        return text.length() <= length ? text : text.substring(0, length);
    }
}
