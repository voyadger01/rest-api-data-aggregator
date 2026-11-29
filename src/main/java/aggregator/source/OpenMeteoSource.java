package aggregator.source;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class OpenMeteoSource implements ApiSource {
    /** Возвращает уникальное имя источника API. */
    @Override
    public String name() {
        return "weather";
    }

    /** Возвращает базовый URL внешнего API. */
    @Override
    public String baseUrl() {
        return "https://api.open-meteo.com/v1/forecast";
    }

    /** Возвращает параметры запроса источника по умолчанию. */
    @Override
    public Map<String, String> defaultParameters() {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("latitude", "41.3275");
        parameters.put("longitude", "19.8187");
        parameters.put("current", "temperature_2m,relative_humidity_2m,apparent_temperature,wind_speed_10m");
        parameters.put("timezone", "auto");
        return parameters;
    }

    /** Извлекает полезные данные из JSON-ответа внешнего API. */
    @Override
    public JsonNode extractData(JsonNode response) {
        return response;
    }
}
