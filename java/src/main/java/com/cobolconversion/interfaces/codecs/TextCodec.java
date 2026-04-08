package com.cobolconversion.interfaces.codecs;

/**
 * Codec for text-based record serialization (COBOL fixed-width, JSON, etc.).
 *
 * Implementations are stateless and thread-safe. Obtain instances via the
 * record class's static codec factory, e.g.:
 *
 *   EmployeeRecord.textCodec(RecordFormat.COBOL_FIXED)
 *   EmployeeRecord.textCodec(RecordFormat.JSON)
 *
 * @param <T> the record type
 */
public interface TextCodec<T> {

    /**
     * Deserializes one record from a single text line.
     * The line must not include a trailing newline character.
     */
    T decode(String line);

    /**
     * Serializes one record to a single text line.
     * The returned string must not include a trailing newline character.
     */
    String encode(T record);
}
