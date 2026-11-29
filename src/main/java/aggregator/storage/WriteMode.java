package aggregator.storage;

public enum WriteMode {

    OVERWRITE,

    APPEND;

    /** Преобразует флаг дозаписи в типизированный режим сохранения. */
    public static WriteMode fromAppendFlag(boolean append) {
        return append ? APPEND : OVERWRITE;
    }
}
