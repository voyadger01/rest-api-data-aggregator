package aggregator.model;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

public record ApiRecord(
        String source,
        Instant fetchedAt,
        Map<String, String> parameters,
        @JsonAlias("node") JsonNode payload
) {
    public ApiRecord {
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("source не может быть пустым");
        }
        fetchedAt = Objects.requireNonNull(fetchedAt, "fetchedAt must not be null");
        parameters = Map.copyOf(Objects.requireNonNull(parameters, "parameters must not be null"));
        payload = Objects.requireNonNull(payload, "payload must not be null").deepCopy();
    }

    /** Возвращает защитную копию JSON-данных записи. */
    @Override
    public JsonNode payload() {
        return payload.deepCopy();
    }
}
