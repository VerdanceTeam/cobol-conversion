package com.cobolconversion.platforms.file;

import com.cobolconversion.interfaces.codecs.BinaryCodec;
import com.cobolconversion.interfaces.stores.IterableStore;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Generic fixed-length binary record store.
 *
 * Delegates all record encoding to a {@link BinaryCodec}, making this class
 * independent of any specific record type or encoding (EBCDIC, binary, etc.).
 * Records are read and written as contiguous fixed-length byte sequences with
 * no separators — matching the VSAM and z/OS binary file conventions.
 *
 * Open read-only or write-only via the static factory methods. The stream
 * variants allow JZOS ZFile integration on z/OS:
 *
 *   ZFile zfile = new ZFile("//DD:EMPVSAM", "rb,type=record,noseek");
 *   BinaryFlatFileStore<EmployeeRecord> store =
 *       BinaryFlatFileStore.forReading(zfile.getInputStream(), EmployeeRecord.binaryCodec());
 *
 * @param <T> the record type
 */
public class BinaryFlatFileStore<T> implements IterableStore<T> {

    private final BinaryCodec<T> codec;
    private final InputStream    inputStream;  // null when write-only
    private final OutputStream   outputStream; // null when read-only
    private final byte[]         recordBuf;
    private T       pending;
    private boolean endOfFile;

    private BinaryFlatFileStore(InputStream in, OutputStream out, BinaryCodec<T> codec)
            throws IOException {
        this.codec        = codec;
        this.inputStream  = in;
        this.outputStream = out;
        this.recordBuf    = new byte[codec.recordLength()];
        if (in != null) advance();
    }

    /** Opens a file path for sequential reading using the given codec. */
    public static <T> BinaryFlatFileStore<T> forReading(String filePath, BinaryCodec<T> codec)
            throws IOException {
        return new BinaryFlatFileStore<>(new FileInputStream(filePath), null, codec);
    }

    /** Wraps an existing stream for sequential reading (e.g. JZOS ZFile). */
    public static <T> BinaryFlatFileStore<T> forReading(InputStream stream, BinaryCodec<T> codec)
            throws IOException {
        return new BinaryFlatFileStore<>(stream, null, codec);
    }

    /** Opens a file path for sequential writing using the given codec. */
    public static <T> BinaryFlatFileStore<T> forWriting(String filePath, BinaryCodec<T> codec)
            throws IOException {
        return new BinaryFlatFileStore<>(null, new FileOutputStream(filePath), codec);
    }

    /** Wraps an existing stream for sequential writing (e.g. JZOS ZFile). */
    public static <T> BinaryFlatFileStore<T> forWriting(OutputStream stream, BinaryCodec<T> codec)
            throws IOException {
        return new BinaryFlatFileStore<>(null, stream, codec);
    }

    @Override
    public boolean hasNext() {
        if (inputStream == null) throw new UnsupportedOperationException("This store was opened for writing only");
        return !endOfFile;
    }

    @Override
    public T readNext() throws IOException {
        if (inputStream == null) throw new UnsupportedOperationException("This store was opened for writing only");
        if (endOfFile) throw new IOException("No more records");
        T result = pending;
        advance();
        return result;
    }

    @Override
    public void write(T record) throws IOException {
        if (outputStream == null) throw new UnsupportedOperationException("This store was opened for reading only");
        outputStream.write(codec.encode(record));
    }

    @Override
    public void close() throws IOException {
        if (inputStream  != null) inputStream.close();
        if (outputStream != null) outputStream.close();
    }

    private void advance() throws IOException {
        int bytesRead = readFully(inputStream, recordBuf);
        if (bytesRead < codec.recordLength()) {
            endOfFile = true;
            pending   = null;
        } else {
            pending = codec.decode(recordBuf);
        }
    }

    /**
     * Reads exactly {@code buf.length} bytes, blocking until all bytes are
     * available or end-of-stream is reached.
     *
     * @return number of bytes read; less than {@code buf.length} signals EOF
     */
    private static int readFully(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int n = in.read(buf, total, buf.length - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }
}
