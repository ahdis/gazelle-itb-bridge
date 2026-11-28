package ch.ahdis.gazelle.itbbridge.gazelle;

import ch.ahdis.gazelle.itbbridge.gitb.Notifier;
import ch.ahdis.gazelle.itbbridge.report.ReceivedReport;
import ch.ahdis.gazelle.itbbridge.report.ReportMapper;
import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import net.ihe.gazelle.simulation.jaxrs.api.technical.ws.SimulationCallbackAPI;
import org.jboss.logging.Logger;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Where a simulator posts its SimulationReport ({@code SimulationCallbackAPI}). The body is kept as text and read
 * as far as it goes: bound to {@code SimulationReportDTO}, else as a JSON tree, else not at all. A report is
 * delivered for the next waiting receive in every case; only a body that is not a JSON object is answered 400.
 */
@Path(SimulationCallbackAPI.PATH)
public class SimulationCallbackResource {

    private static final Logger LOG = Logger.getLogger(SimulationCallbackResource.class);
    /** At DEBUG the whole body is logged: {@code quarkus.log.category."ch.ahdis.gazelle.itbbridge.reports".level}. */
    private static final Logger REPORTS = Logger.getLogger("ch.ahdis.gazelle.itbbridge.reports");

    @Inject
    SessionStore sessions;

    @Inject
    Notifier notifier;

    @Inject
    ObjectMapper mapper;

    @POST
    @Consumes(MediaType.WILDCARD)
    @Produces(MediaType.APPLICATION_JSON)
    public Response report(@QueryParam("session") String session, byte[] body) {
        String text = body == null ? "" : new String(body, StandardCharsets.UTF_8);
        if (sessions.find(session).isEmpty()) {
            LOG.warnf("callback %s: unknown session", session);
            return unknownSession();
        }
        ReceivedReport report = ReceivedReport.read(text, mapper);
        REPORTS.debugf("callback %s body: %s", session, text);
        Optional<List<SessionStore.Delivery>> deliveries = sessions.addReport(session, report);
        if (deliveries.isEmpty()) {
            return unknownSession();
        }
        LOG.infof("callback %s: %d bytes, result=%s%s", session, body == null ? 0 : body.length,
                report.isJsonObject() ? report.view().result() : "(not a JSON object)",
                report.isJsonObject() && !report.isBound() ? " (did not bind: " + report.refusal() + ")" : "");
        deliveries.get().forEach(d ->
                notifier.notify(d.replyTo(), d.sessionId(), d.callId(), ReportMapper.toTar(d.report())));
        if (!report.isJsonObject()) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("error", "the body is not a JSON object")).build();
        }
        return Response.ok(Map.of()).build();
    }

    private static Response unknownSession() {
        return Response.status(Response.Status.NOT_FOUND).entity(Map.of("error", "unknown session")).build();
    }
}
