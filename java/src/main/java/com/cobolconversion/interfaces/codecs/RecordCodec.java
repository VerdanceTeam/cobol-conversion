package com.cobolconversion.interfaces.codecs;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Codec for one logical record on a stream.
 *
 * The codec owns its own framing — fixed length, length-prefixed (RDW), or
 * delimiter-terminated — so a single store class can read or write records
 * of any format without knowing their on-wire shape. Field-level encodings
 * (PIC X alphanumeric, DISPLAY zoned decimal, COMP-3 packed decimal, COMP
 * binary, …) are determined by the model's per-field accessors, exactly the
 * way a copybook describes a record.
 *
 * Implementations are stateless and thread-safe. Obtain instances via the
 * record class's static factory:
 *
 *   EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED)               // EBCDIC, RECFM=F
 *   EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, US_ASCII)     // ASCII LINE SEQUENTIAL
 *   EmployeeRecord.recordCodec(RecordFormat.JSON)                      // line-delimited JSON
 *
 * @param <T> the record type
 */
public interface RecordCodec<T> {

    /**
     * Reads exactly one record's worth of bytes from the stream and decodes it.
     * Returns {@code null} at end of stream (or when a partial trailing record
     * is encountered, which is treated as EOF).
     */
    T decode(InputStream in) throws IOException;

    /** Encodes one record (including any framing) to the stream. */
    void encode(T record, OutputStream out) throws IOException;
}
