package ch.ahdis.gazelle.itbbridge.report;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.ihe.gazelle.errorhandling.business.UnexpectedError;
import net.ihe.gazelle.errorhandling.technical.UnexpectedErrorDTO;
import net.ihe.gazelle.simulation.business.callback.SimulationReport;
import net.ihe.gazelle.simulation.business.callback.TransactionReport;

import java.util.List;
import java.util.Objects;

/**
 * A report that bound to {@code SimulationReportDTO}, read through its business objects with null checks. The
 * DTO getters are not used: they call {@code name()} on a result that may be absent.
 */
public final class BoundReportView implements ReportView {

    private final SimulationReport report;
    private final ObjectMapper mapper;

    public BoundReportView(SimulationReport report, ObjectMapper mapper) {
        this.report = report;
        this.mapper = mapper;
    }

    @Override
    public String result() {
        return name(report.getResult());
    }

    @Override
    public String sequenceId() {
        return report.getSequenceId();
    }

    @Override
    public List<Transaction> transactions() {
        return orEmpty(report.getTransactionReports()).stream().filter(Objects::nonNull)
                .<Transaction>map(BoundTransaction::new).toList();
    }

    @Override
    public List<String> unexpectedErrors() {
        return errors(report.getUnexpectedErrors());
    }

    private final class BoundTransaction implements Transaction {

        private final TransactionReport transaction;

        BoundTransaction(TransactionReport transaction) {
            this.transaction = transaction;
        }

        @Override
        public String transaction() {
            return transaction.getTransaction();
        }

        @Override
        public String result() {
            return name(transaction.getResult());
        }

        @Override
        public String note() {
            return transaction.getNote();
        }

        @Override
        public List<Validation> validations() {
            return orEmpty(transaction.getValidationReports()).stream().filter(Objects::nonNull)
                    .map(v -> new Validation(v.getValidationProfileId(), name(v.getValidationResult()))).toList();
        }

        @Override
        public List<String> unexpectedErrors() {
            return errors(transaction.getUnexpectedErrors());
        }
    }

    /** The JSON of the typed error: name, message, cause. */
    private List<String> errors(List<UnexpectedError> errors) {
        return orEmpty(errors).stream().filter(Objects::nonNull).map(error -> {
            try {
                return mapper.writeValueAsString(new UnexpectedErrorDTO(error));
            } catch (JsonProcessingException | RuntimeException e) {
                return String.valueOf(error.getMessage());
            }
        }).toList();
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
