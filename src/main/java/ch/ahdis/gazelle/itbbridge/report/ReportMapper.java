package ch.ahdis.gazelle.itbbridge.report;

import ch.ahdis.gazelle.itbbridge.gitb.Tars;
import com.gitb.model.core.AnyContent;
import com.gitb.model.tr.ReportItem;
import com.gitb.model.tr.SeverityLevel;
import com.gitb.model.tr.TAR;
import com.gitb.model.tr.TestResultType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** SimulationReport to TAR (design D7): pure functions, the same rules for a bound report and one from the tree. */
public final class ReportMapper {

    static final String UNDEFINED = "UNDEFINED";
    static final int ERROR_LENGTH = 300;

    private ReportMapper() {
    }

    public static TAR toTar(ReceivedReport received) {
        if (!received.isJsonObject()) {
            return Tars.tar(TestResultType.UNDEFINED,
                    List.of(Tars.content("result", UNDEFINED), Tars.content("sequenceId", ""),
                            Tars.content("report", received.text())),
                    List.of(Tars.error("the simulator's callback body is not a SimulationReport (not a JSON object)")));
        }
        ReportView report = received.view();
        String result = report.result() == null ? UNDEFINED : report.result();
        List<ReportItem> items = new ArrayList<>();
        for (ReportView.Transaction transaction : report.transactions()) {
            items.add(Tars.item(transactionLevel(transaction.result()), transactionLine(transaction)));
            for (ReportView.Validation validation : transaction.validations()) {
                String verdict = validation.result() == null ? "?" : validation.result();
                String profile = validation.profileId() == null ? "" : validation.profileId();
                items.add(Tars.item(validationLevel(verdict), "validation " + profile + ": " + verdict));
            }
            transaction.unexpectedErrors().forEach(error -> items.add(unexpected(error)));
        }
        report.unexpectedErrors().forEach(error -> items.add(unexpected(error)));
        if (received.refusal() != null) {
            items.add(Tars.warning("report did not bind to SimulationReportDTO: " + received.refusal()));
        }
        List<AnyContent> context = List.of(Tars.content("result", result),
                Tars.content("sequenceId", report.sequenceId()),
                Tars.content("report", received.text(), "application/json"));
        return Tars.tar(tarResult(result), context, items);
    }

    static TestResultType tarResult(String result) {
        return switch (result) {
            case "PASSED", "DONE" -> TestResultType.SUCCESS;
            case "FAILED" -> TestResultType.FAILURE;
            default -> TestResultType.UNDEFINED;
        };
    }

    private static SeverityLevel transactionLevel(String result) {
        return switch (result == null ? "" : result) {
            case "PASSED", "DONE" -> SeverityLevel.INFO;
            case "FAILED" -> SeverityLevel.ERROR;
            default -> SeverityLevel.WARNING;
        };
    }

    private static SeverityLevel validationLevel(String verdict) {
        return switch (verdict) {
            case "PASSED" -> SeverityLevel.INFO;
            case "FAILED" -> SeverityLevel.ERROR;
            default -> SeverityLevel.WARNING;
        };
    }

    private static String transactionLine(ReportView.Transaction transaction) {
        String line = Stream.of(transaction.transaction(), transaction.result(), transaction.note())
                .filter(Objects::nonNull).filter(part -> !part.isEmpty()).collect(Collectors.joining(" - "));
        return line.isEmpty() ? "transaction report" : line;
    }

    private static ReportItem unexpected(String error) {
        return Tars.error("unexpected error: " + (error.length() <= ERROR_LENGTH ? error : error.substring(0, ERROR_LENGTH)));
    }
}
