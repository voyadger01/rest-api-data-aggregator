package aggregator.http;

import java.io.IOException;
import java.net.URI;

public interface HttpTransport {
    /** Выполняет HTTP GET-запрос и возвращает тело успешного ответа. */
    String get(URI uri) throws IOException, InterruptedException;
}
