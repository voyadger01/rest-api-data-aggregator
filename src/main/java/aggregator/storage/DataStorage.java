package aggregator.storage;

import aggregator.model.ApiRecord;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public interface DataStorage {

    /** Возвращает ключ формата, по которому регистрируется хранилище. */
    String format();

    /** Сохраняет записи в файл с учётом выбранного режима записи. */
    void save(List<ApiRecord> records, Path path, WriteMode mode) throws IOException;

    /** Загружает записи из указанного файла. */
    List<ApiRecord> load(Path path) throws IOException;
}
