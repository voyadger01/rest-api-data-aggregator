package aggregator.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@ConfigurationProperties(prefix = "aggregator.polling")
public class PollingProperties {
    private int n = 3;
    private long t = 30;
    private String format = "json";
    private String file = "data/results.json";
    private boolean append = true;
    private Map<String, List<Map<String, String>>> sources = new LinkedHashMap<>();

    /** Возвращает максимальное число одновременно выполняемых задач. */
    public int getN() { return n; }
    /** Задаёт максимальное число одновременно выполняемых задач. */
    public void setN(int n) { this.n = n; }
    /** Возвращает интервал между повторными запусками одной задачи в секундах. */
    public long getT() { return t; }
    /** Задаёт интервал между повторными запусками одной задачи в секундах. */
    public void setT(long t) { this.t = t; }
    /** Возвращает ключ формата используемого хранилища. */
    public String getFormat() { return format; }
    /** Задаёт ключ формата используемого хранилища. */
    public void setFormat(String format) { this.format = format; }
    /** Возвращает путь к файлу с результатами опроса. */
    public String getFile() { return file; }
    /** Задаёт путь к файлу с результатами опроса. */
    public void setFile(String file) { this.file = file; }
    /** Возвращает признак дозаписи в файл. */
    public boolean isAppend() { return append; }
    /** Задаёт режим дозаписи в файл. */
    public void setAppend(boolean append) { this.append = append; }
    /** Возвращает наборы query-параметров для источников API. */
    public Map<String, List<Map<String, String>>> getSources() { return sources; }
    /** Задаёт наборы query-параметров для источников API. */
    public void setSources(Map<String, List<Map<String, String>>> sources) { this.sources = sources; }
}
