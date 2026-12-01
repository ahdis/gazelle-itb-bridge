package ch.ahdis.gazelle.itbbridge.progress;

import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.util.Map;
import java.util.Optional;

/**
 * Where a simulator posts its progress events, {@code POST /simulation/v1/progress?session=<id>} (capability
 * progress-events, design D3). In this order: 404 when progress is switched off or the session is not known
 * (never created, or ended by finalize); 413 for a body over {@link #MAX_BYTES}; 400 for a body that is not an
 * event; else 204, given before the event is forwarded.
 *
 * <p>Open like the report callback, next to which it is served: a simulator has no credential, and the session id
 * in the URL is random and given to that simulator only. An event never touches the session's reports, its waiting
 * receives or a TAR.
 */
@Path(ProgressResource.PATH)
public class ProgressResource {

    public static final String PATH = "/simulation/v1/progress";
    public static final int MAX_BYTES = 8192;

    private static final Logger LOG = Logger.getLogger(ProgressResource.class);

    @Inject
    SessionStore sessions;

    @Inject
    ProgressForwarder forwarder;

    @Inject
    ObjectMapper mapper;

    @ConfigProperty(name = "bridge.progress.enabled")
    boolean enabled;

    @POST
    @Consumes(MediaType.WILDCARD)
    @Produces(MediaType.APPLICATION_JSON)
    public Response event(@QueryParam("session") String session, byte[] body) {
        Optional<SessionStore.Session> known = enabled ? sessions.find(session) : Optional.empty();
        if (known.isEmpty()) {
            return error(Response.Status.NOT_FOUND, enabled ? "unknown session" : "progress is switched off");
        }
        if (body != null && body.length > MAX_BYTES) {
            LOG.warnf("progress %s: %d bytes, over the limit of %d: 413", session, body.length, MAX_BYTES);
            return error(Response.Status.REQUEST_ENTITY_TOO_LARGE, "the body is larger than " + MAX_BYTES + " bytes");
        }
        Optional<ProgressEvent> event = ProgressEvent.of(tree(body));
        if (event.isEmpty()) {
            LOG.warnf("progress %s: the body is not an event: 400", session);
            return error(Response.Status.BAD_REQUEST,
                    "the body is not an event: a JSON object with level (INFO, WARNING or ERROR) and message");
        }
        forwarder.accept(known.get().id(), known.get().replyTo(), event.get());
        return Response.noContent().build();
    }

    private JsonNode tree(byte[] body) {
        try {
            return body == null || body.length == 0 ? null : mapper.readTree(body);
        } catch (JsonProcessingException e) {
            return null;
        } catch (java.io.IOException e) {
            return null;
        }
    }

    private static Response error(Response.Status status, String why) {
        return Response.status(status).entity(Map.of("error", why)).build();
    }
}
