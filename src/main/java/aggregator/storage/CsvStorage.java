package aggregator.storage;

import aggregator.model.ApiRecord;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.Lock;

@Component
public class CsvStorage implements DataStorage {
    private static final List<String> HEADERS = List.of("source", "timestamp", "parameters", "payload");
    private static final CSVFormat CSV_FORMAT = CSVFormat.RFC4180;

    private final ObjectMapper mapper;

    public CsvStorage(ObjectMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    /** Возвращает ключ формата, по которому регистрируется хранилище. */
    @Override
    public String format() {
        return "csv";
    }

    /** Сохраняет записи в файл с учётом выбранного режима записи. */
    @Override
    public void save(List<ApiRecord> records, Path path, WriteMode mode) throws IOException {
        Objects.requireNonNull(records, "records must not be null");
        Objects.requireNonNull(mode, "mode must not be null");

        Lock lock = StorageFileLocks.lockFor(path).writeLock();
        lock.lock();
        try {
            List<ApiRecord> allRecords = new ArrayList<>();
            if (mode == WriteMode.APPEND && Files.exists(StorageFileLocks.normalize(path))
                    && Files.size(StorageFileLocks.normalize(path)) > 0) {
                allRecords.addAll(loadWithoutLock(path));
            }
            allRecords.addAll(records);

            StorageFileLocks.writeAtomically(path, temporaryFile -> writeRecords(temporaryFile, allRecords));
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

    /** Записывает записи в CSV-файл по единой схеме столбцов. */
    private void writeRecords(Path path, List<ApiRecord> records) throws IOException {
        try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, CSV_FORMAT)) {
            printer.printRecord(HEADERS);
            for (ApiRecord record : records) {
                printer.printRecord(
                        record.source(),
                        record.fetchedAt().toString(),
                        mapper.writeValueAsString(record.parameters()),
                        mapper.writeValueAsString(record.payload())
                );
            }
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

        List<ApiRecord> records = new ArrayList<>();
        try (Reader reader = Files.newBufferedReader(normalizedPath, StandardCharsets.UTF_8);
             CSVParser parser = CSV_FORMAT.parse(reader)) {
            var iterator = parser.iterator();
            if (!iterator.hasNext()) {
                return List.of();
            }
            validateHeader(iterator.next(), path);

            while (iterator.hasNext()) {
                CSVRecord row = iterator.next();
                if (row.size() != HEADERS.size()) {
                    throw new IOException("Некорректное количество столбцов CSV в записи " + row.getRecordNumber());
                }
                records.add(toApiRecord(row));
            }
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        } catch (IllegalStateException exception) {
            throw new IOException("Не удалось разобрать CSV-файл: " + path, exception);
        }
        return List.copyOf(records);
    }

    /** Проверяет соответствие заголовка CSV ожидаемой схеме. */
    private void validateHeader(CSVRecord header, Path path) throws IOException {
        if (header.size() != HEADERS.size()) {
            throw new IOException("Некорректный заголовок CSV-файла: " + path);
        }
        for (int i = 0; i < HEADERS.size(); i++) {
            if (!HEADERS.get(i).equals(header.get(i))) {
                throw new IOException("Некорректный заголовок CSV-файла: " + path);
            }
        }
    }

    /** Преобразует строку CSV в единую модель записи API. */
    private ApiRecord toApiRecord(CSVRecord row) throws IOException {
        try {
            String source = row.get(0);
            Instant fetchedAt = Instant.parse(row.get(1));
            Map<String, String> parameters = mapper.readValue(
                    row.get(2), new TypeReference<Map<String, String>>() { }
            );
            JsonNode payload = mapper.readTree(row.get(3));
            if (parameters == null || payload == null) {
                throw new IOException("CSV-запись содержит пустое поле parameters или payload");
            }
            return new ApiRecord(source, fetchedAt, parameters, payload);
        } catch (DateTimeParseException | JsonProcessingException exception) {
            throw new IOException("Некорректные данные CSV в записи " + row.getRecordNumber(), exception);
        }
    }
}
