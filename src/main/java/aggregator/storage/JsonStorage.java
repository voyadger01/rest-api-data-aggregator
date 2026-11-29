package aggregator.storage;

import aggregator.model.ApiRecord;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.Lock;

@Component
public class JsonStorage implements DataStorage {
    private final ObjectMapper mapper;

    public JsonStorage(ObjectMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    /** Возвращает ключ формата, по которому регистрируется хранилище. */
    @Override
    public String format() {
        return "json";
    }

    /** Сохраняет записи в файл с учётом выбранного режима записи. */
    @Override
    public void save(List<ApiRecord> records, Path path, WriteMode mode) throws IOException {
        Objects.requireNonNull(records, "records must not be null");
        Objects.requireNonNull(mode, "mode must not be null");

        Lock lock = StorageFileLocks.lockFor(path).writeLock();
        lock.lock();
        try {
            List<ApiRecord> result = new ArrayList<>();
            if (mode == WriteMode.APPEND && Files.exists(StorageFileLocks.normalize(path))
                    && Files.size(StorageFileLocks.normalize(path)) > 0) {
                result.addAll(loadWithoutLock(path));
            }
            result.addAll(records);

            StorageFileLocks.writeAtomically(path, temporaryFile -> mapper
                    .writer(SerializationFeature.INDENT_OUTPUT)
                    .writeValue(temporaryFile.toFile(), result));
        } finally {
            lock.unlock();
        }
    }

    /** Загружает записи из указанного файла. */
    @Override
    public List<ApiRecord> load(Path path) throws IOException {
        Lock lock = StorageFileLocks.lockFor(path).readLock();
        lock.lock();
        try {
            return loadWithoutLock(path);
        } finally {
            lock.unlock();
        }
    }

    /** Загружает данные из файла без повторного захвата блокировки. */
    private List<ApiRecord> loadWithoutLock(Path path) throws IOException {
        Path normalizedPath = StorageFileLocks.normalize(path);
        if (!Files.exists(normalizedPath)) {
            throw new IOException("Файл не найден: " + path);
        }
        if (Files.size(normalizedPath) == 0) {
            return List.of();
        }
        ApiRecord[] records = mapper.readValue(normalizedPath.toFile(), ApiRecord[].class);
        return List.of(records);
    }
}
