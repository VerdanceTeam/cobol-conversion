package com.cobolconversion.interfaces.stores;

import java.io.Closeable;
import java.io.IOException;

/**
 * A disk-persisted data store whose records can be accessed sequentially.
 *
 * Models the COBOL sequential-access pattern for both input and output files:
 *
 *   OPEN INPUT  file → openInput()  → hasNext() / readNext() loop
 *   OPEN OUTPUT file → openOutput() → write() loop
 *   OPEN I-O    file → openInput() + openOutput() calls on same instance
 *   CLOSE       file → close()
 *
 * A single physical store may support both reading and writing (e.g. a VSAM
 * KSDS opened I-O). Implementations that were opened for only one direction
 * should throw {@link UnsupportedOperationException} for the unsupported
 * operations, with a message indicating the access mode.
 *
 * @param <T> the record type held in the store
 *
 * @see KeyedStore for on-demand keyed (KSDS-style) lookup
 */
public interface IterableStore<T> extends Closeable {

    /**
     * Returns true if at least one more record is available for reading.
     * Mirrors the COBOL AT END / NOT AT END condition on a sequential READ.
     */
    boolean hasNext() throws IOException;

    /**
     * Returns and advances past the next record.
     * Behaviour is undefined if {@link #hasNext()} returns false.
     */
    T readNext() throws IOException;

    /**
     * Appends or updates one record in the store.
     * Mirrors the COBOL WRITE statement for sequential output files.
     */
    void write(T record) throws IOException;
}
