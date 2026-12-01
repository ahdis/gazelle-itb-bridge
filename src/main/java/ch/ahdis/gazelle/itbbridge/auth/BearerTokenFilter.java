package ch.ahdis.gazelle.itbbridge.auth;

import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The two optional bearer tokens (add-container, design D7): {@code bridge.interactions.token} for the
 * interaction relay, {@code bridge.messaging.token} for the seven GITB messaging operations. Each opens its own
 * API only. Absent or empty, which is the default, that API is answered whatever a request carries.
 *
 * <p>Open in every configuration: the simulator callback {@code /simulation/v1/report} and the progress endpoint
 * {@code /simulation/v1/progress} (add-progress-events, design D9), because a simulator has no credentials to send
 * and the session id in the two URLs is random and given to that simulator only; and the health endpoints, which
 * are not served through this filter at all.
 *
 * <p>The filter runs before the request is matched, so a refused request reaches no resource. A refusal is logged
 * with method and path, never with a header value.
 */
@Provider
@PreMatching
public class BearerTokenFilter implements ContainerRequestFilter {

    private static final Logger LOG = Logger.getLogger(BearerTokenFilter.class);

    /** The operations of rest/gitb_ms.json, which the bridge serves at the root path. */
    static final Set<String> MESSAGING = Set.of("getModuleDefinition", "initiate", "beginTransaction", "send",
            "receive", "endTransaction", "finalize");

    private static final String BEARER = "bearer ";

    @Inject
    @ConfigProperty(name = "bridge.interactions.token")
    Optional<String> interactionsToken;

    @Inject
    @ConfigProperty(name = "bridge.messaging.token")
    Optional<String> messagingToken;

    @Override
    public void filter(ContainerRequestContext request) {
        String path = request.getUriInfo().getPath().replaceAll("^/+|/+$", "");
        Optional<String> expected;
        if (path.equals("interactions") || path.startsWith("interactions/")) {
            expected = interactionsToken;
        } else if (MESSAGING.contains(path)) {
            expected = messagingToken;
        } else {
            return;
        }
        expected = expected.filter(token -> !token.isBlank());
        if (expected.isEmpty() || matches(request.getHeaderString(HttpHeaders.AUTHORIZATION), expected.get())) {
            return;
        }
        LOG.warnf("%s /%s refused: 401, no valid bearer token", request.getMethod(), path);
        request.abortWith(Response.status(Response.Status.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .type(MediaType.APPLICATION_JSON)
                .entity(Map.of("error", "a valid bearer token is required")).build());
    }

    /** Compared in constant time, so that an answer's delay tells nothing of the token. */
    private static boolean matches(String authorization, String expected) {
        if (authorization == null || authorization.length() < BEARER.length()
                || !authorization.substring(0, BEARER.length()).equalsIgnoreCase(BEARER)) {
            return false;
        }
        String presented = authorization.substring(BEARER.length()).trim();
        return MessageDigest.isEqual(presented.getBytes(StandardCharsets.UTF_8),
                expected.trim().getBytes(StandardCharsets.UTF_8));
    }
}
