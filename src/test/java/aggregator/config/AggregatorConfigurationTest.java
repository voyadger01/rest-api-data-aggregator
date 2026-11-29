package aggregator.config;

import aggregator.source.ApiSource;
import aggregator.source.DummyJsonCommentsSource;
import aggregator.source.JsonPlaceholderUsersSource;
import aggregator.source.OpenMeteoSource;
import aggregator.storage.CsvStorage;
import aggregator.storage.DataStorage;
import aggregator.storage.JsonStorage;
import aggregator.model.ApiRecord;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledThreadPoolExecutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AggregatorConfigurationTest {
    private final AggregatorConfiguration configuration = new AggregatorConfiguration();

    /** Проверяет автоматическую регистрацию обнаруженных источников API. */
    @Test
    void registersAllDiscoveredApiSourcesWithoutHardCodedSourceList() {
        ApiSource weather = new OpenMeteoSource();
        ApiSource users = new JsonPlaceholderUsersSource();
        ApiSource comments = new DummyJsonCommentsSource();
        ApiSource additional = new ApiSource() {
            /** Возвращает уникальное имя источника API. */
            @Override
            public String name() {
                return " EXTRA ".trim();
            }

            /** Возвращает базовый URL внешнего API. */
            @Override
            public String baseUrl() {
                return "https://example.test";
            }

            /** Возвращает параметры запроса источника по умолчанию. */
            @Override
            public Map<String, String> defaultParameters() {
                return Map.of();
            }

            /** Извлекает полезные данные из JSON-ответа внешнего API. */
            @Override
            public com.fasterxml.jackson.databind.JsonNode extractData(com.fasterxml.jackson.databind.JsonNode response) {
                return response;
            }
        };

        Map<String, ApiSource> sources = configuration.apiSources(List.of(weather, users, comments, additional));

        assertEquals(4, sources.size());
        assertTrue(sources.containsKey("weather"));
        assertTrue(sources.containsKey("users"));
        assertTrue(sources.containsKey("comments"));
        assertTrue(sources.containsKey("extra"));
    }

    /** Проверяет отклонение источников с повторяющимися именами. */
    @Test
    void rejectsDuplicateApiSourceNames() {
        assertThrows(IllegalStateException.class, () -> configuration.apiSources(List.of(
                new OpenMeteoSource(),
                new OpenMeteoSource()
        )));
    }

    /** Проверяет отклонение источников с пустыми именами. */
    @Test
    void rejectsApiSourcesWithBlankNames() {
        ApiSource blank = new ApiSource() {
            /** Возвращает уникальное имя источника API. */
            @Override
            public String name() {
                return " ";
            }

            /** Возвращает базовый URL внешнего API. */
            @Override
            public String baseUrl() {
                return "https://example.test";
            }

            /** Возвращает параметры запроса источника по умолчанию. */
            @Override
            public Map<String, String> defaultParameters() {
                return Map.of();
            }

            /** Извлекает полезные данные из JSON-ответа внешнего API. */
            @Override
            public com.fasterxml.jackson.databind.JsonNode extractData(com.fasterxml.jackson.databind.JsonNode response) {
                return response;
            }
        };

        assertThrows(IllegalStateException.class, () -> configuration.apiSources(List.of(blank)));
    }

    /** Проверяет настройку Jackson для сериализации дат в ISO-формате. */
    @Test
    void createsJsonMapperWithIsoDateSupport() throws Exception {
        var mapper = configuration.objectMapper();

        assertFalse(mapper.isEnabled(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS));
        assertTrue(mapper.readTree("{\"value\":1}").path("value").isInt());
    }

    /** Проверяет автоматическую регистрацию хранилищ по объявленным ими ключам формата. */
    @Test
    void discoversStorageImplementationsByTheirOwnFormatKeys() {
        var mapper = configuration.objectMapper();
        DataStorage json = new JsonStorage(mapper);
        DataStorage csv = new CsvStorage(mapper);
        DataStorage yaml = new DataStorage() {
            /** Возвращает ключ формата, по которому регистрируется хранилище. */
            @Override
            public String format() {
                return "yaml";
            }

            /** Сохраняет записи в файл с учётом выбранного режима записи. */
            @Override
            public void save(List<ApiRecord> records, Path path, aggregator.storage.WriteMode mode) throws IOException {
            }

            /** Загружает записи из указанного файла. */
            @Override
            public List<ApiRecord> load(Path path) throws IOException {
                return List.of();
            }
        };

        Map<String, DataStorage> storages = configuration.dataStorages(List.of(json, csv, yaml));

        assertEquals(3, storages.size());
        assertTrue(storages.containsKey("json"));
        assertTrue(storages.containsKey("csv"));
        assertTrue(storages.containsKey("yaml"));
    }

    /** Проверяет отклонение хранилищ с одинаковым ключом формата. */
    @Test
    void rejectsDuplicateStorageFormatKeys() {
        var mapper = configuration.objectMapper();

        assertThrows(IllegalStateException.class, () -> configuration.dataStorages(List.of(
                new JsonStorage(mapper),
                new JsonStorage(mapper)
        )));
    }

    /** Проверяет настройки пула потоков и его завершения. */
    @Test
    void createsExecutorWithShutdownPolicies() {
        PollingProperties properties = new PollingProperties();
        properties.setN(4);

        ScheduledThreadPoolExecutor executor = configuration.pollingExecutor(properties);

        assertEquals(4, executor.getCorePoolSize());
        assertTrue(executor.getRemoveOnCancelPolicy());
        assertFalse(executor.getExecuteExistingDelayedTasksAfterShutdownPolicy());
        assertFalse(executor.getContinueExistingPeriodicTasksAfterShutdownPolicy());
        executor.shutdownNow();
    }
}
