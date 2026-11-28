package ch.ahdis.gazelle.itbbridge.gitb;

import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import ch.ahdis.gazelle.itbbridge.session.SessionStore.Interaction;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gitb.model.core.AnyContent;
import com.gitb.model.tr.TestResultType;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The interaction relay (capability interaction-relay): the delegated interact steps the bridge holds, listed and
 * completed over the bridge's own API, which ITB's REST API cannot do. Without {@code bridge.interactions.token}
 * there is no authentication: whoever reaches the port can read every pending instruction and complete any pending
 * step (design D9; the token: add-container, design D7).
 */
@Path("/interactions")
@Produces(MediaType.APPLICATION_JSON)
public class InteractionsResource {

    private static final Logger LOG = Logger.getLogger(InteractionsResource.class);

    /** The bridge's own properties of a listed interaction; an input of these names is not listed (design D4). */
    private static final Set<String> OWN = Set.of("id", "since");

    @Inject
    SessionStore sessions;

    @Inject
    Notifier notifier;

    @Inject
    ObjectMapper mapper;

    /** The pending interactions in order of arrival: id, since, then the inputs of the held receive. */
    @GET
    public JsonNode list(@QueryParam("itbSession") String itbSession) {
        ArrayNode list = mapper.createArrayNode();
        for (Interaction interaction : sessions.interactions(itbSession)) {
            ObjectNode listed = list.addObject();
            listed.put("id", interaction.id());
            listed.put("since", interaction.since().toString());
            interaction.inputs().forEach((name, value) -> {
                if (!OWN.contains(name)) {
                    listed.put(name, value);
                }
            });
        }
        return list;
    }

    /**
     * Completes a pending interaction with the answers of the posted JSON object. Any content type: curl -d sends
     * a form's, so the body is read as text and parsed here (design D5). The body is checked before the
     * interaction is taken, so a refused body never uses the completion up.
     */
    @POST
    @Path("{id}")
    @Consumes(MediaType.WILDCARD)
    public Response complete(@PathParam("id") String id, byte[] body) {
        String text = body == null ? "" : new String(body, StandardCharsets.UTF_8);
        JsonNode answers;
        try {
            answers = text.isBlank() ? mapper.createObjectNode()
                    : mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(text);
        } catch (JsonProcessingException e) {
            return error(Response.Status.BAD_REQUEST, "the body is not JSON");
        }
        if (!answers.isObject()) {
            return error(Response.Status.BAD_REQUEST, "the body is not a JSON object");
        }
        Optional<Interaction> taken = sessions.takeInteraction(id);
        if (taken.isEmpty()) {
            return error(Response.Status.NOT_FOUND, "no such pending interaction");
        }
        Interaction interaction = taken.get();
        String name = interaction.inputs().get("interaction");
        List<AnyContent> context = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Map.Entry<String, JsonNode> answer : answers.properties()) {
            // the bridge's own completed is the only one
            if (!"completed".equals(answer.getKey())) {
                context.add(Tars.content(answer.getKey(), text(answer.getValue())));
                names.add(answer.getKey());
            }
        }
        context.add(Tars.content("completed", "true"));
        LOG.infof("interaction %s (%s) of %s completed with %s", interaction.id(), name, interaction.sessionId(),
                names);
        notifier.notify(interaction.replyTo(), interaction.sessionId(), interaction.callId(),
                Tars.tar(TestResultType.SUCCESS, context,
                        List.of(Tars.info("completed through the bridge's /interactions (" + name + ")"))));
        return Response.ok(mapper.createObjectNode()).build();
    }

    /** A string as it is, null as the empty string, anything else as its JSON text. */
    private static String text(JsonNode value) {
        if (value.isNull()) {
            return "";
        }
        return value.isTextual() ? value.asText() : value.toString();
    }

    private Response error(Response.Status status, String message) {
        return Response.status(status).entity(mapper.createObjectNode().put("error", message)).build();
    }
}
