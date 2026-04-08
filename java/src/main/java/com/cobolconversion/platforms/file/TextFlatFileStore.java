package com.cobolconversion.platforms.file;

import com.cobolconversion.interfaces.codecs.TextCodec;
import com.cobolconversion.interfaces.stores.IterableStore;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

/**
 * Generic line-oriented flat-file store.
 *
 * Delegates all record formatting to a {@link TextCodec}, making this class
 * independent of any specific record type or wire format. Open read-only or
 * write-only via the static factory methods.
 *
 * Usage (reading):
 *   try (TextFlatFileStore<EmployeeRecord> store =
 *            TextFlatFileStore.forReading(path, EmployeeRecord.textCodec(RecordFormat.COBOL_FIXED))) {
 *       while (store.hasNext()) { EmployeeRecord r = store.readNext(); }
 *   }
 *
 * Usage (writing):
 *   try (TextFlatFileStore<EmployeeRecord> store =
 *            TextFlatFileStore.forWriting(path, EmployeeRecord.textCodec(RecordFormat.JSON))) {
 *       store.write(record);
 *   }
 *
 * @param <T> the record type
 */
public class TextFlatFileStore<T> implements IterableStore<T> {

    private final TextCodec<T>  codec;
    private final BufferedReader reader; // null when write-only
    private final BufferedWriter writer; // null when read-only
    private String  nextLine;
    private boolean endOfFile;

    private TextFlatFileStore(BufferedReader reader, BufferedWriter writer, TextCodec<T> codec)
            throws IOException {
        this.codec  = codec;
        this.reader = reader;
        this.writer = writer;
        if (reader != null) advance();
    }

    /** Opens a file for sequential reading using the given codec. */
    public static <T> TextFlatFileStore<T> forReading(String filePath, TextCodec<T> codec)
            throws IOException {
        return new TextFlatFileStore<>(new BufferedReader(new FileReader(filePath)), null, codec);
    }

    /** Opens an already-constructed reader for sequential reading using the given codec. */
    public static <T> TextFlatFileStore<T> forReading(BufferedReader reader, TextCodec<T> codec)
            throws IOException {
        return new TextFlatFileStore<>(reader, null, codec);
    }

    /** Opens a file for sequential writing using the given codec. */
    public static <T> TextFlatFileStore<T> forWriting(String filePath, TextCodec<T> codec)
            throws IOException {
        return new TextFlatFileStore<>(null, new BufferedWriter(new FileWriter(filePath)), codec);
    }

    /** Opens an already-constructed writer for sequential writing using the given codec. */
    public static <T> TextFlatFileStore<T> forWriting(BufferedWriter writer, TextCodec<T> codec)
            throws IOException {
        return new TextFlatFileStore<>(null, writer, codec);
    }

    @Override
    public boolean hasNext() throws IOException {
        if (reader == null) throw new UnsupportedOperationException("This store was opened for writing only");
        return !endOfFile;
    }

    @Override
    public T readNext() throws IOException {
        if (reader == null) throw new UnsupportedOperationException("This store was opened for writing only");
        if (endOfFile) throw new IOException("No more records");
        T record = codec.decode(nextLine);
        advance();
        return record;
    }

    @Override
    public void write(T record) throws IOException {
        if (writer == null) throw new UnsupportedOperationException("This store was opened for reading only");
        writer.write(codec.encode(record));
        writer.newLine();
    }

    @Override
    public void close() throws IOException {
        if (reader != null) reader.close();
        if (writer != null) writer.close();
    }

    private void advance() throws IOException {
        nextLine  = reader.readLine();
        endOfFile = (nextLine == null);
    }
}
