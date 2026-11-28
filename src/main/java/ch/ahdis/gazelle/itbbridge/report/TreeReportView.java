package ch.ahdis.gazelle.itbbridge.report;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * A report read from its JSON properties, for one {@code SimulationReportDTO} refuses. A property that is absent,
 * null or of another JSON type than expected counts as absent; an entry of a list that is not an object is
 * skipped (design D7).
 */
public final class TreeReportView implements ReportView {

    private final JsonNode report;

    public TreeReportView(JsonNode report) {
        this.report = report;
    }

    @Override
    public String result() {
        return text(report, "result");
    }

    @Override
    public String sequenceId() {
        return text(report, "sequenceId");
    }

    @Override
    public List<Transaction> transactions() {
        return objects(report, "transactionReports").stream().<Transaction>map(TreeTransaction::new).toList();
    }

    @Override
    public List<String> unexpectedErrors() {
        return errors(report);
    }

    private record TreeTransaction(JsonNode node) implements Transaction {

        @Override
        public String transaction() {
            return text(node, "transaction");
        }

        @Override
        public String result() {
            return text(node, "result");
        }

        @Override
        public String note() {
            return text(node, "note");
        }

        @Override
        public List<Validation> validations() {
            return objects(node, "validationReports").stream()
                    .map(v -> new Validation(text(v, "validationProfileId"), text(v, "validationResult"))).toList();
        }

        @Override
        public List<String> unexpectedErrors() {
            return errors(node);
        }
    }

    /** The entries as sent. */
    private static List<String> errors(JsonNode parent) {
        return objects(parent, "unexpectedErrors").stream().map(JsonNode::toString).toList();
    }

    private static String text(JsonNode parent, String name) {
        JsonNode value = parent.get(name);
        return value != null && value.isTextual() ? value.textValue() : null;
    }

    private static List<JsonNode> objects(JsonNode parent, String name) {
        List<JsonNode> objects = new ArrayList<>();
        JsonNode list = parent.get(name);
        if (list != null && list.isArray()) {
            for (JsonNode entry : list) {
                if (entry.isObject()) {
                    objects.add(entry);
                }
            }
        }
        return objects;
    }
}
