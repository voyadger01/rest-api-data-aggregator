package aggregator.polling;

import aggregator.DataAggregator;
import aggregator.model.ApiRecord;
import aggregator.storage.DataStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public class PollingTaskRunner {
    private static final Logger logger = LoggerFactory.getLogger(PollingTaskRunner.class);
    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private final DataAggregator aggregator;
    private final Map<String, DataStorage> storages;

    public PollingTaskRunner(
            DataAggregator aggregator,
            @Qualifier("dataStorages") Map<String, DataStorage> storages
    ) {
        this.aggregator = Objects.requireNonNull(aggregator);
        this.storages = Map.copyOf(storages);
    }

    /** Создаёт координатор, который выбирает режим первой и последующих записей. */
    public PollingWriteCoordinator createWriteCoordinator(PollingPlan plan) {
        return new PollingWriteCoordinator(storageFor(plan.format()), plan.file(), plan.initialWriteMode());
    }

    /** Выполняет одну задачу опроса и записывает результат в хранилище. */
    public void execute(PollingTaskSpec task, PollingWriteCoordinator writeCoordinator) {
        logger.info("{} [START] {} parameters={}", timestamp(), task.source(), task.parameters());
        String result = "OK";
        try {
            List<ApiRecord> records = aggregator.collect(
                    List.of(task.source()),
                    Map.of(task.source(), task.parameters())
            );
            writeCoordinator.save(records);
        } catch (Exception exception) {
            result = "ERROR: " + String.valueOf(exception.getMessage()).replaceAll("[\\r\\n]+", " ");
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        } finally {
            logger.info("{} [END] {} parameters={} result={}", timestamp(), task.source(), task.parameters(), result);
        }
    }

    /** Возвращает хранилище, зарегистрированное под указанным форматом. */
    private DataStorage storageFor(String format) {
        DataStorage storage = storages.get(format);
        if (storage == null) {
            throw new IllegalStateException("Хранилище не зарегистрировано: " + format);
        }
        return storage;
    }

    /** Возвращает текущее время для записи события опроса в лог. */
    private String timestamp() {
        return LocalTime.now().format(LOG_TIME);
    }
}
