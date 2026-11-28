package ch.ahdis.gazelle.itbbridge.gazelle;

import com.gitb.model.core.AnyContent;
import com.gitb.model.core.ValueEmbeddingEnumeration;
import net.ihe.gazelle.simulation.business.setup.Parameter;
import net.ihe.gazelle.simulation.business.setup.ParameterType;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The inputs of a GITB step, read for the Gazelle side: the control inputs, and every other input as a typed
 * simulation parameter, in the order of the inputs. Pure functions.
 */
public record SendInputs(String simulator, String operation, String sequenceId, String simulationId,
                         String timeoutSeconds, List<Parameter> parameters) {

    public static final Set<String> CONTROL = Set.of("simulator", "operation", "sequenceId", "simulationId",
            "timeoutSeconds");

    public static SendInputs of(List<AnyContent> inputs) {
        Map<String, AnyContent> byName = new LinkedHashMap<>();
        for (AnyContent input : flatten(inputs)) {
            byName.put(input.getName(), input);
        }
        List<Parameter> parameters = new ArrayList<>();
        byName.forEach((name, input) -> {
            if (name != null && !CONTROL.contains(name)) {
                // a parameter without a value is sent with an empty string (design D10.8)
                parameters.add(new Parameter().setName(name).setValue(input.getValue() == null ? "" : input.getValue())
                        .setType(typeOf(input)));
            }
        });
        return new SendInputs(value(byName, "simulator"), value(byName, "operation"), value(byName, "sequenceId"),
                value(byName, "simulationId"), value(byName, "timeoutSeconds"), parameters);
    }

    /** An input of type map contributes its items instead of itself. */
    public static List<AnyContent> flatten(List<AnyContent> inputs) {
        List<AnyContent> flat = new ArrayList<>();
        if (inputs != null) {
            for (AnyContent input : inputs) {
                if (input == null) {
                    continue;
                }
                if ("map".equals(input.getType())) {
                    input.getItem().stream().filter(item -> item != null).forEach(flat::add);
                } else {
                    flat.add(input);
                }
            }
        }
        return flat;
    }

    /** FILE for a binary input (its value stays base64 encoded), BOOLEAN for a boolean, TEXT otherwise. */
    public static ParameterType typeOf(AnyContent input) {
        if (input.getEmbeddingMethod() == ValueEmbeddingEnumeration.BASE_64 || "binary".equals(input.getType())) {
            return ParameterType.FILE;
        }
        if ("boolean".equals(input.getType())) {
            return ParameterType.BOOLEAN;
        }
        return ParameterType.TEXT;
    }

    /**
     * The whole number of the input when it is given, the default otherwise.
     *
     * @throws IllegalArgumentException when the input is not a positive number
     */
    public static int timeout(String input, int defaultSeconds) {
        if (input == null || input.isBlank()) {
            return defaultSeconds;
        }
        BigInteger whole;
        try {
            whole = new BigDecimal(input.trim()).toBigInteger();
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("input 'timeoutSeconds' is not a number: " + input);
        }
        if (whole.signum() < 1 || whole.bitLength() > 31) {
            throw new IllegalArgumentException("input 'timeoutSeconds' is not a positive number of seconds: " + input);
        }
        return whole.intValue();
    }
    private static String value(Map<String, AnyContent> byName, String name) {
        AnyContent input = byName.get(name);
        return input == null || input.getValue() == null || input.getValue().isBlank() ? null : input.getValue().trim();
    }
}
