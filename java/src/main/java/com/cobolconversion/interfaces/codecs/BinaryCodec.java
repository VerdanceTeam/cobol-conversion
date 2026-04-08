package com.cobolconversion.interfaces.codecs;

/**
 * Codec for fixed-length binary record serialization (EBCDIC, etc.).
 *
 * Implementations are stateless and thread-safe. Obtain instances via the
 * record class's static codec factory, e.g.:
 *
 *   EmployeeRecord.binaryCodec()   // 201-byte EBCDIC
 *
 * @param <T> the record type
 */
public interface BinaryCodec<T> {

    /**
     * Fixed byte length of one serialized record.
     * Used by {@link com.cobolconversion.platforms.file.BinaryFlatFileStore} to
     * frame reads from a stream with no record separators.
     */
    int recordLength();

    /**
     * Deserializes one record from a fixed-length byte array.
     * The array must be at least {@link #recordLength()} bytes long.
     */
    T decode(byte[] data);

    /**
     * Serializes one record to a byte array of exactly {@link #recordLength()} bytes.
     */
    byte[] encode(T record);
}
