package aggregator.source;

import com.fasterxml.jackson.databind.JsonNode;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public interface ApiSource {
    /** Возвращает уникальное имя источника API. */
    String name();

    /** Возвращает базовый URL внешнего API. */
    String baseUrl();

    /** Возвращает параметры запроса источника по умолчанию. */
    Map<String, String> defaultParameters();

    /** Извлекает полезные данные из JSON-ответа внешнего API. */
    JsonNode extractData(JsonNode response);

    /** Строит URL запроса с указанными query-параметрами. */
    default String buildUrl(Map<String, String> parameters) {
        String query = parameters.entrySet().stream()
                .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(java.util.stream.Collectors.joining("&"));
        return baseUrl() + (query.isEmpty() ? "" : "?" + query);
    }

    /** Кодирует значение query-параметра для безопасной передачи в URL. */
    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
