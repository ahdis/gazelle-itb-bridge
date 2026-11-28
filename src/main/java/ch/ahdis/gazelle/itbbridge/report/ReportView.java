package ch.ahdis.gazelle.itbbridge.report;

import java.util.List;

/**
 * What the report mapping reads of a SimulationReport (design D2). Two implementations: {@link BoundReportView}
 * over the Gazelle business objects when the JSON binds to {@code SimulationReportDTO}, {@link TreeReportView}
 * over the JSON tree when it does not. A value that is absent is null; a list is never null.
 */
public interface ReportView {

    /** As the simulator reported it; may be a value outside the enum {@code Result} in a tree. */
    String result();

    String sequenceId();

    List<Transaction> transactions();

    /** Each unexpected error as JSON text. */
    List<String> unexpectedErrors();

    interface Transaction {

        String transaction();

        String result();

        String note();

        List<Validation> validations();

        List<String> unexpectedErrors();
    }

    record Validation(String profileId, String result) {
    }
}
