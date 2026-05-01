package com.cobolconversion.platforms.file;

import com.cobolconversion.interfaces.codecs.RecordCodec;
import com.cobolconversion.interfaces.stores.IterableStore;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Generic record store. Reads or writes records from any byte stream using
 * a {@link RecordCodec}; the codec owns framing, so this class handles
 * COBOL fixed records (RECFM=F or LINE SEQUENTIAL), JSON, and any future
 * format without modification.
 *
 * Open read-only or write-only via the static factory methods. The stream
 * variants allow JZOS ZFile integration on z/OS:
 *
 *   ZFile zfile = new ZFile("//DD:EMPVSAM", "rb,type=record,noseek");
 *   RecordStore<EmployeeRecord> store =
 *       RecordStore.forReading(zfile.getInputStream(),
 *                              EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED));
 *
 * @param <T> the record type
 */
public class RecordStore<T> implements IterableStore<T> {

    private final RecordCodec<T> codec;
    private final InputStream    in;   // null when write-only
    private final OutputStream   out;  // null when read-only

    private T       pending;
    private boolean exhausted;

    private RecordStore(InputStream in, OutputStream out, RecordCodec<T> codec) throws IOException {
        this.codec = codec;
        this.in    = in;
        this.out   = out;
        if (in != null) advance();
    }

    /** Opens a file path for sequential reading using the given codec. */
    public static <T> RecordStore<T> forReading(String path, RecordCodec<T> codec) throws IOException {
        return new RecordStore<>(
            new BufferedInputStream(Files.newInputStream(Paths.get(path))), null, codec);
    }

    /** Wraps an existing stream for sequential reading (e.g. JZOS ZFile, S3). */
    public static <T> RecordStore<T> forReading(InputStream stream, RecordCodec<T> codec) throws IOException {
        InputStream buffered = (stream instanceof BufferedInputStream) ? stream : new BufferedInputStream(stream);
        return new RecordStore<>(buffered, null, codec);
    }

    /** Opens a file path for sequential writing using the given codec. */
    public static <T> RecordStore<T> forWriting(String path, RecordCodec<T> codec) throws IOException {
        return new RecordStore<>(null,
            new BufferedOutputStream(Files.newOutputStream(Paths.get(path))), codec);
    }

    /** Wraps an existing stream for sequential writing (e.g. JZOS ZFile, S3). */
    public static <T> RecordStore<T> forWriting(OutputStream stream, RecordCodec<T> codec) throws IOException {
        OutputStream buffered = (stream instanceof BufferedOutputStream) ? stream : new BufferedOutputStream(stream);
        return new RecordStore<>(null, buffered, codec);
    }

    @Override
    public boolean hasNext() {
        if (in == null) throw new UnsupportedOperationException("This store was opened for writing only");
        return !exhausted;
    }

    @Override
    public T readNext() throws IOException {
        if (in == null) throw new UnsupportedOperationException("This store was opened for writing only");
        if (exhausted) throw new IOException("No more records");
        T result = pending;
        advance();
        return result;
    }

    @Override
    public void write(T record) throws IOException {
        if (out == null) throw new UnsupportedOperationException("This store was opened for reading only");
        codec.encode(record, out);
    }

    @Override
    public void close() throws IOException {
        if (in  != null) in.close();
        if (out != null) out.close();
    }

    private void advance() throws IOException {
        pending   = codec.decode(in);
        exhausted = (pending == null);
    }
}
