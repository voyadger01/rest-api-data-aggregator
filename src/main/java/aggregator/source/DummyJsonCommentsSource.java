package aggregator.source;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class DummyJsonCommentsSource implements ApiSource {
    /** Возвращает уникальное имя источника API. */
    @Override
    public String name() {
        return "comments";
    }

    /** Возвращает базовый URL внешнего API. */
    @Override
    public String baseUrl() {
        return "https://dummyjson.com/comments";
    }

    /** Возвращает параметры запроса источника по умолчанию. */
    @Override
    public Map<String, String> defaultParameters() {
        return Map.of(
                "sortBy", "likes",
                "order", "desc"
        );
    }

    /** Извлекает полезные данные из JSON-ответа внешнего API. */
    @Override
    public JsonNode extractData(JsonNode response) {
        return response;
    }
}
