package ch.ahdis.gazelle.itbbridge;

import com.fasterxml.jackson.databind.JsonNode;

import static ch.ahdis.gazelle.itbbridge.Itb.in;

/** What the progress tests share: a stub simulator whose sequence declares the parameter, and a setup for it. */
final class Progress {

    static final String ROLE = "ch-iua-authorization-server";
    static final String SEQUENCE = "S";

    /**
     * The body of the setup of simulation-messaging's scenario "Setup reaches the simulator" as the bridge writes
     * it without this capability. {@link ProgressOptInTest} (progress enabled, a sequence that does not declare
     * the parameter) and {@link ProgressDisabledTest} (progress switched off) both compare the bytes the simulator
     * received with it, so the two bodies are equal to each other byte for byte.
     */
    static final String HELLO_GAZELLE_SETUP = "{\"sequenceId\":\"Hello Gazelle\",\"timeoutSeconds\":120,"
            + "\"simulationParameters\":[{\"name\":\"message\",\"value\":\"Hello\",\"type\":\"TEXT\"}]}";

    private Progress() {
    }

    /** The stub simulator lists S, which declares progress_url, and T, which does not. */
    static void declared() {
        Stubs.simulator.sequences("[" + StubSimulator.sequence(SEQUENCE, ROLE, "client_id:TEXT", "progress_url:TEXT")
                + ", " + StubSimulator.sequence("T", ROLE, "client_id:TEXT") + "]");
    }

    /** Sets S up in the session and returns the progress_url the simulator was given. */
    static String setup(String session) {
        int before = Stubs.simulator.requests().size();
        Itb.send(session, in("simulator", Stubs.simulator.url()), in("sequenceId", SEQUENCE));
        return progressUrl(Stubs.simulator.requests().get(before));
    }

    /** The value of the parameter progress_url of a setup, or null when it has none. */
    static String progressUrl(StubSimulator.Request setup) {
        for (JsonNode parameter : Itb.tree(setup.body()).path("simulationParameters")) {
            if ("progress_url".equals(parameter.path("name").asText())) {
                return parameter.path("value").asText();
            }
        }
        return null;
    }

    static String event(String message) {
        return "{\"level\": \"INFO\", \"message\": \"" + message + "\"}";
    }
}
