package aggregator.storage;

import aggregator.model.ApiRecord;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import static org.junit.jupiter.api.Assertions.*;

class CsvStorageTest {
    @TempDir
    Path tempDir;

    private final ObjectMapper mapper = new ObjectMapper();

    /** Проверяет сохранение, чтение и дозапись CSV с вложенными JSON-данными. */
    @Test
    void savesLoadsAndAppendsRecordsWithNestedJson() throws Exception {
        CsvStorage storage = new CsvStorage(mapper);
        Path file = tempDir.resolve("records.csv");
        ApiRecord first = record("users", Map.of("username", "Bret"), """
                [{
                  "id": 1,
                  "name": "A, \\"B\\"",
                  "username": "Bret",
                  "email": "a@example.test",
                  "address": {"city": "Gwenborough", "geo": {"lat": "-37.3159", "lng": "81.1496"}},
                  "phone": "1-770-736-8031",
                  "website": "example.test",
                  "company": {"name": "Example Corp"}
                }]
                """);
        ApiRecord second = record("comments", Map.of("sortBy", "likes", "order", "desc"), """
                {
                  "comments": [{"id": 15, "body": "A comment, with comma", "postId": 6,
                    "likes": 2, "user": {"id": 17, "username": "evelyns", "fullName": "Evelyn Sanchez"}}],
                  "total": 1, "skip": 0, "limit": 1
                }
                """);

        storage.save(List.of(first), file, WriteMode.OVERWRITE);
        storage.save(List.of(second), file, WriteMode.APPEND);

        List<ApiRecord> loaded = storage.load(file);
        assertEquals(2, loaded.size());
        assertEquals("A, \"B\"", loaded.getFirst().payload().get(0).path("name").asText());
        assertEquals("comments", loaded.get(1).source());
        assertEquals("desc", loaded.get(1).parameters().get("order"));
        assertEquals("evelyns", loaded.get(1).payload().path("comments").get(0).path("user").path("username").asText());
        assertTrue(Files.readString(file).startsWith("source,timestamp,parameters,payload"));
    }

    /** Проверяет сохранение типов JSON, массивов, null и многострочных строк в CSV. */
    @Test
    void preservesJsonTypesArraysNullsAndMultilineStrings() throws Exception {
        CsvStorage storage = new CsvStorage(mapper);
        Path file = tempDir.resolve("types.csv");
        ApiRecord objectRecord = record("types", Map.of(), """
                {
                  "integer": 12,
                  "decimal": 1.25,
                  "boolean": true,
                  "nothing": null,
                  "textNumber": "12",
                  "emptyText": "",
                  "multiline": "first line\\nsecond, \\"quoted\\" line",
                  "emptyObject": {},
                  "emptyArray": []
                }
                """);
        ApiRecord arrayRecord = record("array", Map.of(), "[1,{\"nested\":[false,\"value\"]},null]");

        storage.save(List.of(objectRecord, arrayRecord), file, WriteMode.OVERWRITE);

        List<ApiRecord> loaded = storage.load(file);
        var object = loaded.getFirst().payload();
        assertTrue(object.path("integer").isIntegralNumber());
        assertTrue(object.path("decimal").isFloatingPointNumber());
        assertTrue(object.path("boolean").isBoolean());
        assertTrue(object.path("nothing").isNull());
        assertTrue(object.path("textNumber").isTextual());
        assertEquals("", object.path("emptyText").asText());
        assertEquals("first line\nsecond, \"quoted\" line", object.path("multiline").asText());
        assertTrue(object.path("emptyObject").isObject());
        assertTrue(object.path("emptyArray").isArray());
        assertTrue(loaded.get(1).payload().isArray());
        assertEquals("value", loaded.get(1).payload().path(1).path("nested").path(1).asText());
        assertTrue(loaded.get(1).payload().path(2).isNull());
    }

    /** Проверяет обработку пустого списка записей и создание каталогов для CSV. */
    @Test
    void handlesEmptyRecordsAndCreatesParentDirectories() throws Exception {
        CsvStorage storage = new CsvStorage(mapper);
        Path file = tempDir.resolve("nested/empty.csv");

        storage.save(List.of(), file, WriteMode.OVERWRITE);

        assertEquals(List.of(), storage.load(file));
        Files.writeString(file, "");
        assertEquals(List.of(), storage.load(file));
    }

    /** Проверяет отклонение отсутствующих файлов и некорректных CSV-данных. */
    @Test
    void rejectsMissingFilesInvalidHeadersInvalidRowsAndMalformedJsonCells() throws Exception {
        CsvStorage storage = new CsvStorage(mapper);
        Path missing = tempDir.resolve("missing.csv");
        Path invalidHeader = tempDir.resolve("header.csv");
        Path invalidRow = tempDir.resolve("row.csv");
        Path invalidPayload = tempDir.resolve("payload.csv");
        Files.writeString(invalidHeader, "source,timestamp,data\r\nweather,2026-01-01T00:00:00Z,1\r\n");
        Files.writeString(invalidRow, "source,timestamp,parameters,payload\r\nweather,2026-01-01T00:00:00Z,{}\r\n");
        Files.writeString(invalidPayload, "source,timestamp,parameters,payload\r\nweather,2026-01-01T00:00:00Z,{},not-json\r\n");

        assertThrows(IOException.class, () -> storage.load(missing));
        assertThrows(IOException.class, () -> storage.load(invalidHeader));
        assertThrows(IOException.class, () -> storage.load(invalidRow));
        assertThrows(IOException.class, () -> storage.load(invalidPayload));
    }

    /** Проверяет отклонение некорректной временной метки в CSV. */
    @Test
    void rejectsInvalidTimestamp() throws Exception {
        CsvStorage storage = new CsvStorage(mapper);
        Path file = tempDir.resolve("invalid-time.csv");
        Files.writeString(file, "source,timestamp,parameters,payload\r\nweather,not-an-instant,{},{}\r\n");

        assertThrows(IOException.class, () -> storage.load(file));
    }

    /** Проверяет потокобезопасную дозапись CSV через разные экземпляры хранилища. */
    @Test
    void serializesConcurrentAppendsAcrossStorageInstancesWithoutLosingRecords() throws Exception {
        Path file = tempDir.resolve("concurrent.csv");
        CsvStorage firstStorage = new CsvStorage(mapper);
        CsvStorage secondStorage = new CsvStorage(mapper);
        firstStorage.save(List.of(record("initial", Map.of(), "{}")), file, WriteMode.OVERWRITE);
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
                            CsvStorage storage = index % 2 == 0 ? firstStorage : secondStorage;
                            storage.save(List.of(record("source-" + index, Map.of(), "{\"index\":" + index + "}")),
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
        List<ApiRecord> loaded = secondStorage.load(file);
        assertEquals(writers + 1, loaded.size());
        assertEquals(writers + 1, loaded.stream().map(ApiRecord::source).distinct().count());
    }

    /** Проверяет, что читатели не видят частично записанный CSV-файл. */
    @Test
    void concurrentReadersNeverObservePartiallyWrittenCsv() throws Exception {
        Path file = tempDir.resolve("readers.csv");
        CsvStorage storage = new CsvStorage(mapper);
        storage.save(List.of(record("initial", Map.of(), "{}")), file, WriteMode.OVERWRITE);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {

            try {
                executor.execute(() -> {
                    try {
                        start.await();
                        for (int i = 0; i < 15; i++) {
                            storage.save(List.of(record("writer-" + i, Map.of(), "{\"value\":" + i + "}")),
                                    file, WriteMode.APPEND);
                        }
                    } catch (Throwable exception) {
                        failure.compareAndSet(null, exception);
                    } finally {
                        finished.countDown();
                    }
                });
                executor.execute(() -> {
                    try {
                        start.await();
                        while (finished.getCount() > 0) {
                            assertFalse(storage.load(file).isEmpty());
                        }
                    } catch (Throwable exception) {
                        failure.compareAndSet(null, exception);
                    }
                });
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
        assertEquals(16, storage.load(file).size());
    }

    /** Создаёт тестовую запись агрегированных данных. */
    private ApiRecord record(String source, Map<String, String> parameters, String json) throws IOException {
        return new ApiRecord(source, Instant.parse("2026-01-01T10:00:00Z"), parameters, mapper.readTree(json));
    }
}
