package aggregator.storage;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;

final class StorageFileLocks {
    private static final ConcurrentMap<Path, ReentrantReadWriteLock> LOCKS = new ConcurrentHashMap<>();

    private StorageFileLocks() {
    }

    /** Возвращает общую блокировку для нормализованного пути файла. */
    static ReentrantReadWriteLock lockFor(Path path) {
        return LOCKS.computeIfAbsent(normalize(path), ignored -> new ReentrantReadWriteLock());
    }

    /** Преобразует путь к файлу в абсолютный нормализованный путь. */
    static Path normalize(Path path) {
        if (path == null) {
            throw new IllegalArgumentException("Путь к файлу не может быть null");
        }
        return path.toAbsolutePath().normalize();
    }

    /** Записывает данные во временный файл и безопасно заменяет целевой файл. */
    static void writeAtomically(Path target, TemporaryFileWriter writer) throws IOException {
        Path absoluteTarget = normalize(target);
        Path parent = absoluteTarget.getParent();
        if (parent == null || absoluteTarget.getFileName() == null) {
            throw new IOException("Некорректный путь к файлу: " + target);
        }
        Files.createDirectories(parent);

        String prefix = "." + absoluteTarget.getFileName();
        if (prefix.length() < 3) {
            prefix = ".data";
        }
        Path temporaryFile = Files.createTempFile(parent, prefix, ".tmp");
        try {
            writer.write(temporaryFile);
            try {
                Files.move(temporaryFile, absoluteTarget,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporaryFile, absoluteTarget, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporaryFile);
        }
    }

    @FunctionalInterface
    interface TemporaryFileWriter {
        /** Записывает содержимое во временный файл. */
        void write(Path temporaryFile) throws IOException;
    }
}
