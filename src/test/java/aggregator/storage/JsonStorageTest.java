package aggregator.storage;

import aggregator.model.ApiRecord;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonStorageTest {
    @TempDir
    Path tempDir;

    private final ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /** Проверяет создание JSON-файла, чтение и дозапись записей. */
    @Test
    void savesLoadsAndAppendsRecords() throws Exception {
        JsonStorage storage = new JsonStorage(mapper);
        Path file = tempDir.resolve("records.json");
        ApiRecord first = record("weather", "{\"current\":{\"temperature\":20}}");
        ApiRecord second = record("comments", """
                {
                  "comments": [{"id": 1, "body": "Text", "postId": 1, "likes": 3,
                    "user": {"id": 2, "username": "user", "fullName": "Test User"}}],
                  "total": 1,
                  "skip": 0,
                  "limit": 1
                }
                """);

        storage.save(List.of(first), file, WriteMode.OVERWRITE);
        storage.save(List.of(second), file, WriteMode.APPEND);

        List<ApiRecord> loaded = storage.load(file);
        assertEquals(2, loaded.size());
        assertEquals("weather", loaded.getFirst().source());
        assertEquals("comments", loaded.get(1).source());
        assertEquals("user", loaded.get(1).payload().path("comments").get(0).path("user").path("username").asText());
    }

    /** Проверяет чтение старых JSON-записей с полем node. */
    @Test
    void readsPreviouslySavedRecordsUsingLegacyNodeProperty() throws Exception {
        JsonStorage storage = new JsonStorage(mapper);
        Path file = tempDir.resolve("legacy.json");
        Files.writeString(file, """
                [{
                  "source": "weather",
                  "fetchedAt": "2026-01-01T10:00:00Z",
                  "parameters": {"city": "Berlin"},
                  "node": {"temperature": 18}
                }]
                """);

        List<ApiRecord> loaded = storage.load(file);

        assertEquals(1, loaded.size());
        assertEquals(18, loaded.getFirst().payload().path("temperature").asInt());
    }

    /** Проверяет перезапись файла при отключённой дозаписи. */
    @Test
    void overwritesExistingRecordsWhenAppendIsDisabled() throws Exception {
        JsonStorage storage = new JsonStorage(mapper);
        Path file = tempDir.resolve("overwrite.json");
        storage.save(List.of(record("weather", "{}")), file, WriteMode.OVERWRITE);

        storage.save(List.of(record("users", "[]")), file, WriteMode.OVERWRITE);

        List<ApiRecord> loaded = storage.load(file);
        assertEquals(1, loaded.size());
        assertEquals("users", loaded.getFirst().source());
        assertTrue(loaded.getFirst().payload().isArray());
    }

    /** Проверяет создание родительских каталогов и чтение пустого файла. */
    @Test
    void createsParentDirectoriesAndLoadsEmptyFiles() throws Exception {
        JsonStorage storage = new JsonStorage(mapper);
        Path file = tempDir.resolve("nested/path/empty.json");

        storage.save(List.of(), file, WriteMode.OVERWRITE);

        assertEquals(List.of(), storage.load(file));
        Files.writeString(file, "");
        assertEquals(List.of(), storage.load(file));
    }

    /** Проверяет ошибки при отсутствии файла и некорректном JSON. */
    @Test
    void throwsWhenFileDoesNotExistOrContainsInvalidJson() throws Exception {
        JsonStorage storage = new JsonStorage(mapper);
        Path missing = tempDir.resolve("missing.json");
        Path invalid = tempDir.resolve("invalid.json");
        Files.writeString(invalid, "not-json");

        assertThrows(IOException.class, () -> storage.load(missing));
        assertThrows(IOException.class, () -> storage.load(invalid));
    }

    /** Проверяет отсутствие потери записей при параллельной дозаписи. */
    @Test
    void serializesConcurrentAppendsWithoutLosingRecords() throws Exception {
        JsonStorage storage = new JsonStorage(mapper);
        Path file = tempDir.resolve("concurrent.json");
        storage.save(List.of(record("initial", "{}")), file, WriteMode.OVERWRITE);
        int writers = 8;
        CountDownLatch ready = new CountDownLatch(writers);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(writers);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(writers)) {

            try {
                for (int i = 0; i < writers; i++) {
                    int index = i;
                    executor.execute(() -> {
                        ready.countDown();
                        try {
                            if (!start.await(3, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("Timed out waiting for writers");
                            }
                            storage.save(List.of(record("source-" + index, "{\"index\":" + index + "}")), file, WriteMode.APPEND);
                        } catch (Throwable exception) {
                            failure.compareAndSet(null, exception);
                        } finally {
                            finished.countDown();
                        }
                    });
                }

                assertTrue(ready.await(3, TimeUnit.SECONDS));
                start.countDown();
                assertTrue(finished.await(5, TimeUnit.SECONDS));
            } finally {
                start.countDown();
                executor.shutdownNow();
            }
        }

        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        List<ApiRecord> loaded = storage.load(file);
        assertEquals(writers + 1, loaded.size());
        assertEquals(writers + 1, loaded.stream().map(ApiRecord::source).distinct().count());
    }

    /** Проверяет защиту JSON-payload от внешней модификации. */
    @Test
    void protectsStoredPayloadFromExternalMutation() throws Exception {
        JsonStorage storage = new JsonStorage(mapper);
        Path file = tempDir.resolve("defensive.json");
        var payload = mapper.createObjectNode().put("value", "before");
        ApiRecord record = new ApiRecord("sample", Instant.now(), Map.of(), payload);
        payload.put("value", "mutated-after-construction");

        storage.save(List.of(record), file, WriteMode.OVERWRITE);

        ObjectNode exposedPayload = (ObjectNode) record.payload();
        exposedPayload.put("value", "mutated-after-access");
        assertEquals("before", storage.load(file).getFirst().payload().path("value").asText());
    }

    /** Проверяет согласованную дозапись через разные экземпляры JSON-хранилища. */
    @Test
    void serializesConcurrentAppendsAcrossDifferentStorageInstances() throws Exception {
        Path file = tempDir.resolve("cross-instance.json");
        JsonStorage firstStorage = new JsonStorage(mapper);
        JsonStorage secondStorage = new JsonStorage(mapper);
        firstStorage.save(List.of(record("initial", "{}")), file, WriteMode.OVERWRITE);
        int writers = 6;
        CountDownLatch ready = new CountDownLatch(writers);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(writers);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(writers)) {

            try {
                for (int i = 0; i < writers; i++) {
                    int index = i;
                    executor.execute(() -> {
                        ready.countDown();
                        try {
                            if (!start.await(3, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("Timed out waiting for writers");
                            }
                            JsonStorage storage = index % 2 == 0 ? firstStorage : secondStorage;
                            storage.save(List.of(record("cross-" + index, "{\"index\":" + index + "}")),
                                    file, WriteMode.APPEND);
                        } catch (Throwable exception) {
                            failure.compareAndSet(null, exception);
                        } finally {
                            finished.countDown();
                        }
                    });
                }
                assertTrue(ready.await(3, TimeUnit.SECONDS));
                start.countDown();
                assertTrue(finished.await(5, TimeUnit.SECONDS));
            } finally {
                start.countDown();
                executor.shutdownNow();
            }
        }

        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        assertEquals(writers + 1, secondStorage.load(file).size());
    }

    /** Создаёт тестовую запись агрегированных данных. */
    private ApiRecord record(String source, String json) throws IOException {
        return new ApiRecord(
                source,
                Instant.parse("2026-01-01T10:00:00Z"),
                Map.of("source", source),
                mapper.readTree(json)
        );
    }
}
