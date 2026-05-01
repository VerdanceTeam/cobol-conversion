package com.cobolconversion.interfaces.stores;

import java.io.IOException;
import java.util.Map;
import java.util.function.Function;

/**
 * A data store that supports on-demand keyed lookup by a String key.
 *
 * Mirrors the COBOL pattern for a VSAM KSDS reference file:
 *   READ file KEY = ws-key
 *
 * Implementations are free to use any backing store (flat file stream scan,
 * DynamoDB, in-memory map, etc.). The concrete stream-scanning implementation
 * for flat files is {@link com.cobolconversion.platforms.file.StreamKeyedStore}.
 *
 * For sequential / ESDS-style access, use {@link IterableStore}.
 *
 * @param <M> the model type returned by this store
 */
public interface KeyedStore<M> extends AutoCloseable {

    /**
     * Returns the record matching {@code key}, or {@code null} if not found.
     * Mirrors: READ file KEY = key
     */
    M get(String key) throws IOException;

    /**
     * Releases any resources held by this store.
     * Implementations that hold no resources may leave this as the default no-op.
     */
    @Override
    default void close() throws IOException { }

    /**
     * Creates an in-memory KeyedStore backed by a pre-populated map.
     * Intended for unit tests — no I/O is performed.
     */
    static <M> KeyedStore<M> ofMap(Map<String, M> map, Function<M, String> keyOf) {
        return key -> map.get(key);
    }
}
