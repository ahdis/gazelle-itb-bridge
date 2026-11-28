package ch.ahdis.gazelle.itbbridge.gitb;

import ch.ahdis.gazelle.itbbridge.Http;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gitb.model.ms.NotifyForMessageRequest;
import com.gitb.model.tr.TAR;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Sends a TAR to ITB's callback, {@code POST {Gitb-Reply-To}/notifyForMessage} (rest/gitb_client.json), never on
 * the request thread and only {@code bridge.notify-delay} after it was asked to: ITB expects the notification
 * after the receive call it answers has returned (design D5). A failed notification is logged, not retried.
 */
@ApplicationScoped
public class Notifier {

    private static final Logger LOG = Logger.getLogger(Notifier.class);

    @Inject
    Http http;

    @Inject
    ObjectMapper mapper;

    @ConfigProperty(name = "bridge.notify-delay")
    Duration delay;

    @ConfigProperty(name = "bridge.simulator.request-timeout")
    Duration requestTimeout;

    private final ScheduledExecutorService executor = Executors.newScheduledThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "bridge-notifier");
        thread.setDaemon(true);
        return thread;
    });

    public void notify(String replyTo, String sessionId, String callId, TAR report) {
        if (replyTo == null || replyTo.isBlank()) {
            LOG.warnf("notify %s callId=%s: no Gitb-Reply-To known, report dropped", sessionId, callId);
            return;
        }
        executor.schedule(() -> post(replyTo, sessionId, callId, report), delay.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void post(String replyTo, String sessionId, String callId, TAR report) {
        String url = replyTo.replaceAll("/+$", "") + "/notifyForMessage";
        try {
            NotifyForMessageRequest request = new NotifyForMessageRequest();
            request.setSessionId(sessionId);
            request.setCallId(callId);
            request.setReport(report);
            Http.Answer answer = http.post(url, mapper.writeValueAsString(request), requestTimeout);
            LOG.infof("notifyForMessage %s callId=%s result=%s -> HTTP %d %s", sessionId, callId, report.getResult(),
                    answer.status(), cut(answer.body(), 200));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOG.errorf("notifyForMessage %s failed: %s", url, e);
        }
    }

    private static String cut(String text, int length) {
        return text.length() <= length ? text : text.substring(0, length);
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }
}
