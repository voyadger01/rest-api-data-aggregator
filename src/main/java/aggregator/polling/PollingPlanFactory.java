package aggregator.polling;

import aggregator.DataAggregator;
import aggregator.config.PollingProperties;
import aggregator.storage.DataStorage;
import aggregator.storage.WriteMode;
import jakarta.annotation.Nonnull;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Component
public class PollingPlanFactory {
    private final DataAggregator aggregator;
    private final Map<String, DataStorage> storages;
    private final PollingProperties defaults;

    public PollingPlanFactory(
            DataAggregator aggregator,
            @Qualifier("dataStorages") Map<String, DataStorage> storages,
            PollingProperties defaults
    ) {
        this.aggregator = Objects.requireNonNull(aggregator);
        this.storages = Map.copyOf(storages);
        this.defaults = Objects.requireNonNull(defaults);
    }

    /** Проверяет параметры запуска и формирует неизменяемый план опроса. */
    public PollingPlan create(PollingStartRequest request) {
        PollingStartRequest effectiveRequest = request == null
                ? new PollingStartRequest(null, null, null, null, null, null)
                : request;

        int maxConcurrency = effectiveRequest.n() == null ? defaults.getN() : effectiveRequest.n();
        long intervalSeconds = effectiveRequest.t() == null ? defaults.getT() : effectiveRequest.t();
        String requestedFormat = effectiveRequest.format() == null
                ? defaults.getFormat()
                : effectiveRequest.format();
        String requestedFile = effectiveRequest.file() == null
                ? defaults.getFile()
                : effectiveRequest.file();
        boolean append = effectiveRequest.append() == null
                ? defaults.isAppend()
                : effectiveRequest.append();

        if (maxConcurrency < 1) {
            throw new IllegalArgumentException("n должен быть положительным числом");
        }
        if (intervalSeconds < 1) {
            throw new IllegalArgumentException("t должен быть положительным числом секунд");
        }
        if (requestedFile == null || requestedFile.isBlank()) {
            throw new IllegalArgumentException("Путь к файлу не может быть пустым");
        }

        String format = normalizeFormat(requestedFormat);
        if (!storages.containsKey(format)) {
            String availableFormats = storages.keySet().stream().sorted()
                    .collect(java.util.stream.Collectors.joining(", "));
            throw new IllegalArgumentException("Неподдерживаемый формат хранилища '" + format
                    + "'. Доступные форматы: " + availableFormats);
        }

        Map<String, List<Map<String, String>>> configuredSources = mergeSources(effectiveRequest.sources());
        if (configuredSources.isEmpty()) {
            throw new IllegalArgumentException("Не заданы источники API");
        }

        Set<String> supportedSources = aggregator.sourceNames().stream()
                .map(source -> source.toLowerCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        List<PollingTaskSpec> tasks = new ArrayList<>();

        configuredSources.forEach((source, parameterSets) -> {
            if (!supportedSources.contains(source)) {
                throw new IllegalArgumentException("Неизвестный API: " + source);
            }
            if (parameterSets == null || parameterSets.isEmpty()) {
                throw new IllegalArgumentException("Для API " + source + " нужен хотя бы один набор параметров");
            }
            for (Map<String, String> parameters : parameterSets) {
                if (parameters == null || parameters.entrySet().stream().anyMatch(entry ->
                        entry.getKey() == null || entry.getKey().isBlank()
                                || entry.getValue() == null || entry.getValue().isBlank())) {
                    throw new IllegalArgumentException("Параметры API должны иметь непустые ключи и значения");
                }
                tasks.add(new PollingTaskSpec(source, parameters));
            }
        });

        return new PollingPlan(
                maxConcurrency,
                intervalSeconds,
                format,
                Path.of(requestedFile),
                WriteMode.fromAppendFlag(append),
                tasks
        );
    }

    /** Нормализует ключ формата для поиска реализации хранилища. */
    private String normalizeFormat(String format) {
        if (format == null || format.isBlank()) {
            throw new IllegalArgumentException("Формат хранилища не может быть пустым");
        }
        return format.trim().toLowerCase(Locale.ROOT);
    }

    /** Объединяет наборы параметров из конфигурации и REST-запроса. */
    private Map<String, List<Map<String, String>>> mergeSources(
            Map<String, List<Map<String, String>>> overrides
    ) {
        Map<String, List<Map<String, String>>> configured = new LinkedHashMap<>();
        copySources(defaults.getSources(), configured);
        copySources(overrides, configured);
        return configured;
    }

    /** Проверяет и копирует наборы параметров источников в целевую конфигурацию. */
    private void copySources(
            Map<String, List<Map<String, String>>> source,
            Map<String, List<Map<String, String>>> target
    ) {
        if (source == null) {
            return;
        }
        source.forEach((name, parameterSets) -> {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Имя API не может быть пустым");
            }
            String normalizedName = name.trim().toLowerCase(Locale.ROOT);
            List<Map<String, String>> snapshot = null;
            if (parameterSets != null) {
                List<Map<String, String>> copiedSets = new ArrayList<>();
                for (Map<String, String> parameters : parameterSets) {
                    if (parameters == null) {
                        throw new IllegalArgumentException("Набор параметров API не может быть null");
                    }
                    Map<String, String> copiedParameters = createCopiedParameters(parameters);
                    copiedSets.add(Collections.unmodifiableMap(copiedParameters));
                }
                snapshot = List.copyOf(copiedSets);
            }
            target.put(normalizedName, snapshot);
        });
    }

    @Nonnull
    private static Map<String, String> createCopiedParameters(Map<String, String> parameters) {
        Map<String, String> copiedParameters = new LinkedHashMap<>();
        for (Map.Entry<String, String> parameter : parameters.entrySet()) {
            if (parameter.getKey() == null || parameter.getKey().isBlank()
                    || parameter.getValue() == null || parameter.getValue().isBlank()) {
                throw new IllegalArgumentException("Параметры API должны иметь непустые ключи и значения");
            }
            copiedParameters.put(parameter.getKey(), parameter.getValue());
        }
        return copiedParameters;
    }
}
