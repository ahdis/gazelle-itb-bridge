package ch.ahdis.gazelle.itbbridge.gitb;

import ch.ahdis.gazelle.itbbridge.gazelle.SendHandler;
import ch.ahdis.gazelle.itbbridge.gazelle.SendInputs;
import ch.ahdis.gazelle.itbbridge.report.ReportMapper;
import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import com.gitb.model.core.BasicRequest;
import com.gitb.model.ms.BeginTransactionRequest;
import com.gitb.model.ms.FinalizeRequest;
import com.gitb.model.ms.GetModuleDefinitionResponse;
import com.gitb.model.ms.InitiateRequest;
import com.gitb.model.ms.InitiateResponse;
import com.gitb.model.ms.MessagingService;
import com.gitb.model.ms.ReceiveRequest;
import com.gitb.model.ms.SendRequest;
import com.gitb.model.ms.SendResponse;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.util.ArrayList;

/**
 * The GITB REST messaging service of rest/gitb_ms.json, served at the root path. The seven operations are those
 * of {@link MessagingService}; a void operation answers 204.
 */
@Path("/")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class MessagingResource implements MessagingService {

    private static final Logger LOG = Logger.getLogger(MessagingResource.class);

    static final String REPLY_TO = "Gitb-Reply-To";
    static final String TEST_SESSION = "Gitb-Test-Session-Identifier";

    @Inject
    SessionStore sessions;

    @Inject
    SendHandler sendHandler;

    @Inject
    Notifier notifier;

    @Context
    HttpHeaders headers;

    @ConfigProperty(name = "quarkus.application.version", defaultValue = "unknown")
    String version;

    @GET
    @Path("getModuleDefinition")
    @Override
    public GetModuleDefinitionResponse getModuleDefinition() {
        return ModuleDefinition.of(version);
    }

    @POST
    @Path("initiate")
    @Override
    public InitiateResponse initiate(InitiateRequest request) {
        String replyTo = headers.getHeaderString(REPLY_TO);
        String itbSession = headers.getHeaderString(TEST_SESSION);
        String sessionId = sessions.create(replyTo, itbSession);
        LOG.infof("initiate -> session %s, %s %s, ITB session %s", sessionId, REPLY_TO, replyTo, itbSession);
        InitiateResponse response = new InitiateResponse();
        response.setSessionId(sessionId);
        // written as "actorConfiguration": [], as the Python adapter answers
        response.getActorConfiguration();
        return response;
    }

    @POST
    @Path("send")
    @Override
    public SendResponse send(SendRequest request) {
        SendResponse response = new SendResponse();
        response.setReport(sendHandler.send(request == null ? null : request.getSessionId(),
                request == null ? new ArrayList<>() : request.getInput()));
        return response;
    }

    @POST
    @Path("receive")
    @Override
    public void receive(ReceiveRequest request) {
        if (request == null) {
            return;
        }
        String sessionId = request.getSessionId();
        boolean interaction = SendInputs.flatten(request.getInput()).stream()
                .anyMatch(input -> "interaction".equals(input.getName()));
        if (interaction) {
            // a delegated interact step (design D6): not queued, or it would take the next simulation report
            LOG.infof("receive (interaction) %s callId=%s: acknowledged, never completed (interaction relay: phase 2)",
                    sessionId, request.getCallId());
            return;
        }
        if (sessions.find(sessionId).isEmpty()) {
            LOG.warnf("receive %s callId=%s: unknown session", sessionId, request.getCallId());
            return;
        }
        LOG.infof("receive %s callId=%s", sessionId, request.getCallId());
        String ownReplyTo = headers.getHeaderString(REPLY_TO);
        sessions.addReceive(sessionId, request.getCallId()).forEach(d ->
                notifier.notify(d.replyTo() != null ? d.replyTo() : ownReplyTo, d.sessionId(), d.callId(),
                        ReportMapper.toTar(d.report())));
    }

    @POST
    @Path("beginTransaction")
    @Override
    public void beginTransaction(BeginTransactionRequest request) {
    }

    @POST
    @Path("endTransaction")
    @Override
    public void endTransaction(BasicRequest request) {
    }

    @POST
    @Path("finalize")
    @Override
    public void finalize(FinalizeRequest request) {
        if (request != null) {
            sessions.remove(request.getSessionId());
            LOG.infof("finalize %s", request.getSessionId());
        }
    }
}
