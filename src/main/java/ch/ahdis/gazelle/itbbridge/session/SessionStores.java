package ch.ahdis.gazelle.itbbridge.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

/**
 * Which session store the application uses, decided once from {@code bridge.store.dir} (add-container, design
 * D5): absent or empty, the sessions are in memory; set, they are also in that directory and loaded from it.
 */
@ApplicationScoped
public class SessionStores {

    private static final Logger LOG = Logger.getLogger(SessionStores.class);

    @Inject
    @ConfigProperty(name = "bridge.store.dir")
    Optional<String> dir;

    @Inject
    @ConfigProperty(name = "bridge.store.max-age")
    Duration maxAge;

    @Inject
    ObjectMapper mapper;

    @Produces
    @ApplicationScoped
    SessionStore store() {
        Optional<String> configured = dir.map(String::trim).filter(value -> !value.isEmpty());
        if (configured.isEmpty()) {
            LOG.info("sessions are in memory (bridge.store.dir is not set)");
            return new InMemorySessionStore();
        }
        return new FileSessionStore(Path.of(configured.get()), maxAge, mapper);
    }

    /** The sessions are loaded before the first request is answered, not by it. */
    void loadAtStart(@Observes StartupEvent event, SessionStore store) {
        store.ready();
    }
}
