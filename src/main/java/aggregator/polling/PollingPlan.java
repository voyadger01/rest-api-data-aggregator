package aggregator.polling;

import aggregator.storage.WriteMode;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

public record PollingPlan(
        int maxConcurrency,
        long intervalSeconds,
        String format,
        Path file,
        WriteMode initialWriteMode,
        List<PollingTaskSpec> tasks
) {
    public PollingPlan {
        if (maxConcurrency < 1 || intervalSeconds < 1) {
            throw new IllegalArgumentException("Параметры планировщика должны быть положительными");
        }
        format = Objects.requireNonNull(format, "format must not be null").trim();
        if (format.isBlank()) {
            throw new IllegalArgumentException("Формат хранилища не может быть пустым");
        }
        file = Objects.requireNonNull(file, "file must not be null");
        initialWriteMode = Objects.requireNonNull(initialWriteMode, "initialWriteMode must not be null");
        tasks = List.copyOf(Objects.requireNonNull(tasks, "tasks must not be null"));
        if (tasks.isEmpty()) {
            throw new IllegalArgumentException("Не задано ни одной задачи опроса");
        }
    }

    /** Возвращает уникальный отсортированный список источников плана опроса. */
    public List<String> sources() {
        return tasks.stream()
                .map(PollingTaskSpec::source)
                .distinct()
                .sorted()
                .toList();
    }
}
