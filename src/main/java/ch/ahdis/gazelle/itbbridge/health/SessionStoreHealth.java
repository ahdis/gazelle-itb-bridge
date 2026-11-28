package ch.ahdis.gazelle.itbbridge.health;

import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;

/**
 * Readiness, {@code GET /q/health/ready} (add-container, design D2): the bridge can take a session and keep it.
 * ITB and the simulators are not asked: the bridge learns their addresses per request, and one that is down fails
 * that request only.
 */
@Readiness
@ApplicationScoped
public class SessionStoreHealth implements HealthCheck {

    static final String NAME = "session-store";

    @Inject
    SessionStore sessions;

    @Override
    public HealthCheckResponse call() {
        return sessions.ready() ? HealthCheckResponse.up(NAME) : HealthCheckResponse.down(NAME);
    }
}
