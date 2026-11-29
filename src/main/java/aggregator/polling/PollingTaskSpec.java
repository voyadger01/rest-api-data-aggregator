package aggregator.polling;

import java.util.Map;
import java.util.Objects;

public record PollingTaskSpec(String source, Map<String, String> parameters) {
    public PollingTaskSpec {
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("Имя API не может быть пустым");
        }
        parameters = Map.copyOf(Objects.requireNonNull(parameters, "parameters must not be null"));
    }
}
