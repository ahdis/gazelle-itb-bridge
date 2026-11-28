package ch.ahdis.gazelle.itbbridge.report;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.ihe.gazelle.simulation.jaxrs.api.technical.dto.callback.SimulationReportDTO;

/**
 * What a simulator posted to the callback: the body as text, and how far it could be read (design D2).
 *
 * @param text    what goes into the TAR's context item {@code report}: the JSON object as sent, re-indented, or
 *                the body as received when it is not a JSON object
 * @param view    the report, bound or from the tree; null when the body is not a JSON object
 * @param refusal why the JSON object did not bind to {@code SimulationReportDTO}; null when it did, or when the
 *                body is not a JSON object
 */
public record ReceivedReport(String text, ReportView view, String refusal) {

    public boolean isJsonObject() {
        return view != null;
    }

    public boolean isBound() {
        return view != null && refusal == null;
    }

    public static ReceivedReport read(String body, ObjectMapper mapper) {
        String received = body == null ? "" : body;
        JsonNode tree;
        try {
            tree = mapper.readTree(received);
        } catch (JsonProcessingException e) {
            return new ReceivedReport(received, null, null);
        }
        if (tree == null || !tree.isObject()) {
            return new ReceivedReport(received, null, null);
        }
        String text = tree.toPrettyString();
        try {
            SimulationReportDTO dto = mapper.treeToValue(tree, SimulationReportDTO.class);
            return new ReceivedReport(text, new BoundReportView(dto.getBusinessObject(), mapper), null);
        } catch (JsonProcessingException | RuntimeException e) {
            return new ReceivedReport(text, new TreeReportView(tree), firstLine(e));
        }
    }

    private static String firstLine(Exception e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return message.lines().findFirst().orElse(e.getClass().getSimpleName());
    }
}
