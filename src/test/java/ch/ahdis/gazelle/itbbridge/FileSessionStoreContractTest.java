package ch.ahdis.gazelle.itbbridge;

import ch.ahdis.gazelle.itbbridge.session.FileSessionStore;
import ch.ahdis.gazelle.itbbridge.session.SessionStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every test of {@link InMemorySessionStoreTest} against the store on disk (add-container, design D5 and D9),
 * the two races included: the store on disk behaves as the one in memory, and after each test a store opened on
 * the same directory has the pending interactions the first one has.
 */
class FileSessionStoreContractTest extends InMemorySessionStoreTest {

    @TempDir
    Path dir;

    @Override
    SessionStore newStore() {
        return new FileSessionStore(dir, Duration.ofHours(24), new ObjectMapper());
    }

    @AfterEach
    void whatIsOnDiskIsWhatIsInMemory() throws IOException {
        assertTrue(store.ready());
        assertEquals(store.interactions(null), newStore().interactions(null));
        try (Stream<Path> files = Files.list(dir)) {
            assertEquals(List.of(), files.filter(file -> !file.getFileName().toString().endsWith(".json")).toList(),
                    "no temporary file is left");
        }
    }
}
