package ch.ahdis.gazelle.itbbridge.progress;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What a simulator posts to the progress endpoint (capability progress-events): a level, a message and three
 * optional fields that only shape the line in ITB's log. Pure functions.
 *
 * @param level       INFO, WARNING or ERROR: a level of ITB's {@code LogLevel} (rest/gitb_client.json)
 * @param step        the simulator's name for what it is doing, or null
 * @param requirement the id of the requirement the event is about, or null
 * @param result      PASS, FAIL, MANUAL, SKIPPED or NOT_GRADED, or null
 */
public record ProgressEvent(String level, String message, String step, String requirement, String result) {

    public static final Set<String> LEVELS = Set.of("INFO", "WARNING", "ERROR");
    public static final Set<String> RESULTS = Set.of("PASS", "FAIL", "MANUAL", "SKIPPED", "NOT_GRADED");

    public static final int MESSAGE_LENGTH = 500;
    public static final int FIELD_LENGTH = 100;

    /** The label of a line when the sequence names no simulated role, and after a restart of the bridge. */
    public static final String DEFAULT_LABEL = "simulator";

    /**
     * The event of a body, or nothing when the body is not one: not a JSON object, a level outside the three, a
     * message that is missing, not a string or blank. An optional field that is not a string, and a result outside
     * the five, is left out: it never costs the event (design D3).
     */
    public static Optional<ProgressEvent> of(JsonNode body) {
        if (body == null || !body.isObject()) {
            return Optional.empty();
        }
        String level = string(body, "level");
        String message = string(body, "message");
        if (level == null || !LEVELS.contains(level) || message == null || message.isBlank()) {
            return Optional.empty();
        }
        String result = string(body, "result");
        return Optional.of(new ProgressEvent(level, message, string(body, "step"), string(body, "requirement"),
                result != null && RESULTS.contains(result) ? result : null));
    }

    private static String string(JsonNode object, String name) {
        JsonNode value = object.get(name);
        return value != null && value.isTextual() ? value.asText() : null;
    }

    /**
     * The one line of ITB's session log (design D6): {@code [<label>] } and the parts that are present, joined by
     * {@code " - "}: the step; the requirement and the result with a space between; the message.
     */
    public String line(String label) {
        List<String> parts = new ArrayList<>();
        add(parts, flat(step, FIELD_LENGTH));
        String graded = (flat(requirement, FIELD_LENGTH) + " " + (result == null ? "" : result)).trim();
        add(parts, graded);
        add(parts, flat(message, MESSAGE_LENGTH));
        return prefix(label) + String.join(" - ", parts);
    }

    /** {@code [<label>] }, with the default label for none. */
    public static String prefix(String label) {
        String flat = flat(label, FIELD_LENGTH);
        return "[" + (flat.isEmpty() ? DEFAULT_LABEL : flat) + "] ";
    }

    private static void add(List<String> parts, String part) {
        if (!part.isEmpty()) {
            parts.add(part);
        }
    }

    /**
     * One line, cut: every run of control characters (line breaks, tabs, the Unicode line and paragraph
     * separators) becomes one space, so that a simulator cannot write a second line into ITB's log.
     */
    static String flat(String text, int length) {
        if (text == null) {
            return "";
        }
        String flat = text.replaceAll("[\\p{Cc}\\u2028\\u2029]+", " ").trim();
        return flat.length() <= length ? flat : flat.substring(0, length).trim();
    }
}
