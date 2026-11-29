package aggregator.polling;

import aggregator.config.PollingProperties;
import aggregator.model.ApiRecord;
import aggregator.storage.DataStorage;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Service
public class PollingScheduler {
    private static final Logger logger = LoggerFactory.getLogger(PollingScheduler.class);

    private final PollingPlanFactory planFactory;
    private final PollingTaskRunner taskRunner;
    private final Map<String, DataStorage> storages;
    private final PollingProperties defaults;
    private final ScheduledThreadPoolExecutor executor;
    private final Object lifecycle = new Object();

    private final List<ScheduledFuture<?>> scheduledTasks = new ArrayList<>();
    private boolean running;
    private int activeTasks;
    private int currentConcurrency;
    private long currentIntervalSeconds;
    private long runGeneration;
    private PollingPlan lastPlan;

    public PollingScheduler(
            PollingPlanFactory planFactory,
            PollingTaskRunner taskRunner,
            @Qualifier("dataStorages") Map<String, DataStorage> storages,
            PollingProperties defaults,
            ScheduledThreadPoolExecutor executor
    ) {
        this.planFactory = Objects.requireNonNull(planFactory);
        this.taskRunner = Objects.requireNonNull(taskRunner);
        this.storages = Map.copyOf(storages);
        this.defaults = Objects.requireNonNull(defaults);
        this.executor = Objects.requireNonNull(executor);
        this.currentConcurrency = defaults.getN();
        this.currentIntervalSeconds = defaults.getT();
    }

    /** Проверяет план и запускает периодические задачи опроса. */
    public void start(PollingStartRequest request) {
        synchronized (lifecycle) {
            if (running) {
                throw new IllegalStateException("Опрос уже запущен");
            }
        }
        PollingPlan plan = planFactory.create(request);
        synchronized (lifecycle) {
            if (running) {
                throw new IllegalStateException("Опрос уже запущен");
            }

            executor.setCorePoolSize(plan.maxConcurrency());
            currentConcurrency = plan.maxConcurrency();
            currentIntervalSeconds = plan.intervalSeconds();
            lastPlan = plan;
            running = true;
            long generation = ++runGeneration;
            PollingWriteCoordinator writeCoordinator = taskRunner.createWriteCoordinator(plan);

            try {
                for (PollingTaskSpec task : plan.tasks()) {
                    ScheduledFuture<?> future = executor.scheduleWithFixedDelay(
                            () -> executeIfCurrent(generation, task, writeCoordinator),
                            0,
                            plan.intervalSeconds(),
                            TimeUnit.SECONDS
                    );
                    scheduledTasks.add(future);
                }
            } catch (RuntimeException exception) {
                cancelScheduledTasks();
                awaitActiveTasks();
                running = false;
                runGeneration++;
                throw exception;
            }

            logger.info("Polling started: n={}, t={}, tasks={}, format={}, file={}",
                    plan.maxConcurrency(), plan.intervalSeconds(), plan.tasks().size(),
                    plan.format(), plan.file());
        }
    }

    /** Запускает задачу только для актуального поколения опроса. */
    private void executeIfCurrent(
            long generation,
            PollingTaskSpec task,
            PollingWriteCoordinator writeCoordinator
    ) {
        synchronized (lifecycle) {
            if (!running || generation != runGeneration) {
                return;
            }
            activeTasks++;
        }

        try {
            taskRunner.execute(task, writeCoordinator);
        } finally {
            synchronized (lifecycle) {
                activeTasks--;
                lifecycle.notifyAll();
            }
        }
    }

    /** Останавливает текущий опрос и ожидает завершения активных задач. */
    public void stop() {
        synchronized (lifecycle) {
            if (!running) {
                throw new IllegalStateException("Опрос не запущен");
            }
            stopCurrentRun();
        }
    }

    /** Завершает опрос при закрытии Spring-контекста. */
    @PreDestroy
    public void shutdown() {
        synchronized (lifecycle) {
            if (running) {
                stopCurrentRun();
            }
        }
    }

    /** Отменяет будущие запуски и дожидается завершения выполняющихся задач. */
    private void stopCurrentRun() {

        cancelScheduledTasks();
        awaitActiveTasks();
        running = false;
        runGeneration++;
        logger.info("Polling stopped");
    }

    /** Отменяет все запланированные задачи текущего опроса. */
    private void cancelScheduledTasks() {
        scheduledTasks.forEach(future -> future.cancel(false));
        scheduledTasks.clear();
    }

    /** Ожидает завершения всех активных задач опроса. */
    private void awaitActiveTasks() {
        boolean interrupted = false;
        while (activeTasks > 0) {
            try {
                lifecycle.wait();
            } catch (InterruptedException exception) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Возвращает текущее состояние планировщика и параметры запуска. */
    public PollingStatus status() {
        synchronized (lifecycle) {
            List<String> sources = running && lastPlan != null ? lastPlan.sources() : List.of();
            return new PollingStatus(running, currentConcurrency, currentIntervalSeconds,
                    sources, scheduledTasks.size());
        }
    }

    /** Читает сохранённые записи и при необходимости фильтрует их по источнику. */
    public List<ApiRecord> readData(String source) throws IOException {
        String selectedFormat;
        Path selectedFile;
        synchronized (lifecycle) {
            selectedFormat = lastPlan == null
                    ? normalizeFormat(defaults.getFormat())
                    : lastPlan.format();
            selectedFile = lastPlan == null
                    ? Path.of(defaults.getFile())
                    : lastPlan.file();
        }

        DataStorage storage = storages.get(selectedFormat);
        if (storage == null) {
            throw new IOException("Хранилище не зарегистрировано: " + selectedFormat);
        }
        List<ApiRecord> records = storage.load(selectedFile);
        if (source == null || source.isBlank()) {
            return records;
        }
        return records.stream().filter(record -> record.source().equalsIgnoreCase(source)).toList();
    }

    /** Нормализует ключ формата для поиска реализации хранилища. */
    private String normalizeFormat(String format) {
        if (format == null || format.isBlank()) {
            throw new IllegalStateException("Формат хранилища не задан");
        }
        return format.trim().toLowerCase(java.util.Locale.ROOT);
    }
}
