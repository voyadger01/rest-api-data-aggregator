package aggregator.polling;

import aggregator.model.ApiRecord;
import aggregator.storage.DataStorage;
import aggregator.storage.WriteMode;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

public class PollingWriteCoordinator {
    private final DataStorage storage;
    private final Path file;
    private final WriteMode initialMode;
    private boolean firstWritePending = true;

    public PollingWriteCoordinator(DataStorage storage, Path file, WriteMode initialMode) {
        this.storage = Objects.requireNonNull(storage);
        this.file = Objects.requireNonNull(file);
        this.initialMode = Objects.requireNonNull(initialMode);
    }

    /** Сохраняет записи в файл с учётом выбранного режима записи. */
    public synchronized void save(List<ApiRecord> records) throws IOException {
        storage.save(records, file, firstWritePending ? initialMode : WriteMode.APPEND);
        firstWritePending = false;
    }
}
