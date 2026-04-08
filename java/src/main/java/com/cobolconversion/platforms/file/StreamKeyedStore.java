package com.cobolconversion.platforms.file;

import com.cobolconversion.interfaces.stores.KeyedStore;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.Function;

/**
 * {@link KeyedStore} implementation that scans an {@link InputStream} from the
 * beginning on every {@link #get} call.
 *
 * The stream source and record format are both pluggable, making this class
 * independent of any specific file type or encoding. The model class provides
 * the {@link Format} implementation — one per wire format it supports
 * (positional EBCDIC, tab-separated text, etc.).
 *
 * This "scan from start" strategy is appropriate for small reference tables
 * (state tax rates, pay grade tables, etc.) where the entire dataset fits
 * comfortably in a single sequential pass. For large tables requiring O(log n)
 * access, use a platform-specific implementation (e.g. a JZOS ZFile with
 * ACCESS=KEYED, or a DynamoDB-backed store on AWS).
 *
 * Mirrors the COBOL pattern for a VSAM KSDS reference file:
 *   READ file KEY = ws-key
 *
 * @param <M> the model type returned by this store
 */
public class StreamKeyedStore<M> implements KeyedStore<M> {

    // -------------------------------------------------------------------------
    // Inner interfaces
    // -------------------------------------------------------------------------

    /**
     * Opens an InputStream and returns a stateful reader for it.
     * A fresh reader is created for every {@link StreamKeyedStore#get} call, so
     * implementations may safely wrap the stream (e.g. in a BufferedReader)
     * without sharing state across calls.
     */
    @FunctionalInterface
    public interface Format<M> {
        RecordReader<M> open(InputStream in) throws IOException;
    }

    /**
     * Reads one decoded record per call from a previously opened stream.
     * Returns {@code null} when the stream is exhausted.
     */
    @FunctionalInterface
    public interface RecordReader<M> {
        M readNext() throws IOException;
    }

    // Internal: avoids RuntimeException wrapping when opening a FileInputStream.
    @FunctionalInterface
    interface StreamSource {
        InputStream open() throws IOException;
    }

    // -------------------------------------------------------------------------
    // State
    // -------------------------------------------------------------------------

    private final StreamSource        source;
    private final Format<M>           format;
    private final Function<M, String> keyOf;

    // -------------------------------------------------------------------------
    // Constructors
    // -------------------------------------------------------------------------

    /** Opens records from a file-system path on every {@link #get} call. */
    public StreamKeyedStore(String path, Format<M> format, Function<M, String> keyOf) {
        this(() -> new FileInputStream(path), format, keyOf);
    }

    StreamKeyedStore(StreamSource source, Format<M> format, Function<M, String> keyOf) {
        this.source = source;
        this.format = format;
        this.keyOf  = keyOf;
    }

    // -------------------------------------------------------------------------
    // KeyedStore implementation
    // -------------------------------------------------------------------------

    /**
     * Scans the data source for a record whose key matches {@code key}.
     * Opens a fresh stream for each call; the stream is closed before returning.
     * Returns {@code null} if no matching record is found.
     */
    @Override
    public M get(String key) throws IOException {
        try (InputStream in = source.open()) {
            RecordReader<M> reader = format.open(in);
            M record;
            while ((record = reader.readNext()) != null) {
                if (key.equals(keyOf.apply(record))) return record;
            }
        }
        return null;
    }

    @Override
    public void close() { }
}
