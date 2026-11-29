package aggregator.source;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class JsonPlaceholderUsersSource implements ApiSource {
    /** Возвращает уникальное имя источника API. */
    @Override
    public String name() {
        return "users";
    }

    /** Возвращает базовый URL внешнего API. */
    @Override
    public String baseUrl() {
        return "https://jsonplaceholder.typicode.com/users";
    }

    /** Возвращает параметры запроса источника по умолчанию. */
    @Override
    public Map<String, String> defaultParameters() {
        return Map.of("username", "Bret");
    }

    /** Извлекает полезные данные из JSON-ответа внешнего API. */
    @Override
    public JsonNode extractData(JsonNode response) {
        return response;
    }
}
