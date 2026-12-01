package ch.ahdis.gazelle.itbbridge.gitb;

import ch.ahdis.gazelle.itbbridge.gazelle.SendHandler;
import ch.ahdis.gazelle.itbbridge.gazelle.SendInputs;
import ch.ahdis.gazelle.itbbridge.progress.ProgressForwarder;
import ch.ahdis.gazelle.itbbridge.report.ReportMapper;
import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import com.gitb.model.core.AnyContent;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    @Inject
    ProgressForwarder progress;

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
        List<AnyContent> inputs = SendInputs.flatten(request.getInput());
        String ownReplyTo = headers.getHeaderString(REPLY_TO);
        if (inputs.stream().anyMatch(input -> "interaction".equals(input.getName()))) {
            // a delegated interact step: held until it is completed over /interactions, and not queued, or it
            // would take the next simulation report (add-interaction-relay, design D3)
            hold(sessionId, request.getCallId(), ownReplyTo, inputs);
            return;
        }
        if (sessions.find(sessionId).isEmpty()) {
            LOG.warnf("receive %s callId=%s: unknown session", sessionId, request.getCallId());
            return;
        }
        LOG.infof("receive %s callId=%s", sessionId, request.getCallId());
        sessions.addReceive(sessionId, request.getCallId()).forEach(d ->
                notifier.notify(d.replyTo() != null ? d.replyTo() : ownReplyTo, d.sessionId(), d.callId(),
                        ReportMapper.toTar(d.report())));
    }

    /** The instruction is not logged: it is long, and what a simulator puts in it is not known. */
    private void hold(String sessionId, String callId, String replyTo, List<AnyContent> inputs) {
        Map<String, String> byName = new LinkedHashMap<>();
        for (AnyContent input : inputs) {
            if (input.getName() != null) {
                byName.put(input.getName(), input.getValue() == null ? "" : input.getValue());
            }
        }
        sessions.addInteraction(sessionId, callId, replyTo, byName).ifPresentOrElse(
                held -> LOG.infof("receive (interaction) %s callId=%s: interaction %s (%s) pending for ITB session %s",
                        sessionId, callId, held.id(), byName.get("interaction"), byName.get("itbSession")),
                () -> LOG.warnf("receive (interaction) %s callId=%s: unknown session, not held", sessionId, callId));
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
            // from here on an event for this session is answered 404; what is not yet forwarded is dropped
            progress.end(request.getSessionId());
            LOG.infof("finalize %s", request.getSessionId());
        }
    }
}
