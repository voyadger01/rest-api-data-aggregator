package aggregator.config;

import aggregator.DataAggregator;
import aggregator.http.HttpClientService;
import aggregator.http.HttpTransport;
import aggregator.source.ApiSource;
import aggregator.storage.DataStorage;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ScheduledThreadPoolExecutor;

@Configuration
public class AggregatorConfiguration {
    /** Создаёт и настраивает Jackson ObjectMapper для приложения. */
    @Bean
    ObjectMapper objectMapper() {
        return new ObjectMapper().registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    /** Формирует реестр обнаруженных источников API и проверяет уникальность их имён. */
    @Bean
    Map<String, ApiSource> apiSources(List<ApiSource> sources) {
        Map<String, ApiSource> registry = new LinkedHashMap<>();
        for (ApiSource source : sources) {
            String name = source.name().toLowerCase(Locale.ROOT);
            if (name.isBlank()) {
                throw new IllegalStateException("Имя API не может быть пустым");
            }
            if (registry.putIfAbsent(name, source) != null) {
                throw new IllegalStateException("Повторяющееся имя API: " + name);
            }
        }
        return Map.copyOf(registry);
    }

    /** Создаёт реализацию HTTP-транспорта на базе JDK HttpClient. */
    @Bean
    HttpClientService httpClientService() {
        return new HttpClientService();
    }

    /** Создаёт агрегатор и передаёт ему необходимые зависимости. */
    @Bean
    DataAggregator dataAggregator(
            @Qualifier("apiSources") Map<String, ApiSource> apiSources,
            HttpTransport client,
            ObjectMapper mapper
    ) {
        return new DataAggregator(apiSources, client, mapper);
    }

    /** Формирует реестр обнаруженных хранилищ по их ключам формата. */
    @Bean
    Map<String, DataStorage> dataStorages(List<DataStorage> implementations) {
        Map<String, DataStorage> registry = new LinkedHashMap<>();
        for (DataStorage storage : implementations) {
            String declaredFormat = storage.format();
            if (declaredFormat == null || declaredFormat.isBlank()) {
                throw new IllegalStateException("Ключ формата хранилища не может быть пустым");
            }
            String format = declaredFormat.trim().toLowerCase(Locale.ROOT);
            if (registry.putIfAbsent(format, storage) != null) {
                throw new IllegalStateException("Повторяющийся формат хранилища: " + format);
            }
        }
        return Map.copyOf(registry);
    }

    /** Создаёт пул потоков и настраивает его завершение. */
    @Bean(destroyMethod = "shutdown")
    ScheduledThreadPoolExecutor pollingExecutor(PollingProperties properties) {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(Math.max(1, properties.getN()));
        executor.setRemoveOnCancelPolicy(true);
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        executor.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
        return executor;
    }
}
