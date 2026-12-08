package net.clementlevallois.io.io_json.tests;

import jakarta.json.Json;
import jakarta.json.JsonArray;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import net.clementlevallois.io.io_json.JsonImporter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class JsonAppendTest {
    @TempDir Path directory;

    @Test
    void concurrentImportersPreserveEveryValueAndTheExistingRecord() throws Exception {
        Path target = directory.resolve("job.json");
        Files.writeString(target, "[-1]");
        var workers = Executors.newFixedThreadPool(8);
        var start = new CyclicBarrier(8);
        List<Future<?>> tasks = new ArrayList<>();
        try {
            for (int i = 0; i < 8; i++) {
                int id = i;
                tasks.add(workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    new JsonImporter().appendToPersistedJsonArray(
                            Integer.toString(id).getBytes(StandardCharsets.UTF_8), target);
                    return null;
                }));
            }
            for (Future<?> task : tasks) {
                task.get(10, TimeUnit.SECONDS);
            }
        } finally {
            workers.shutdownNow();
        }
        try (var reader = Json.createReader(Files.newInputStream(target))) {
            JsonArray result = reader.readArray();
            assertEquals(9, result.size());
            Set<Integer> values = new HashSet<>();
            for (int i = 0; i < result.size(); i++) {
                values.add(result.getInt(i));
            }
            assertEquals(Set.of(-1, 0, 1, 2, 3, 4, 5, 6, 7), values);
        }
    }

    @Test
    void invalidExistingDataIsPreserved() throws IOException {
        Path target = directory.resolve("job.json");
        for (String content : List.of("[broken", "{\"existing\":1}", "[1] trailing")) {
            Files.writeString(target, content);
            assertThrows(IOException.class, () -> new JsonImporter()
                    .appendToPersistedJsonArray("{}".getBytes(StandardCharsets.UTF_8), target));
            assertEquals(content, Files.readString(target));
        }
    }
}
