package ch.ahdis.gazelle.itbbridge;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

/** Starts the stub simulator and the stub ITB callback next to the application under test (design D9). */
public class Stubs implements QuarkusTestResourceLifecycleManager {

    public static volatile StubSimulator simulator;
    public static volatile StubItb itb;

    @Override
    public Map<String, String> start() {
        try {
            simulator = new StubSimulator();
            itb = new StubItb();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.of();
    }

    @Override
    public void stop() {
        if (simulator != null) {
            simulator.stop();
        }
        if (itb != null) {
            itb.stop();
        }
    }
}
