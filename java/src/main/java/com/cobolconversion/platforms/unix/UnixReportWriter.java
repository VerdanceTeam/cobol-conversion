package com.cobolconversion.platforms.unix;

import com.cobolconversion.interfaces.stores.ReportWriter;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;

/**
 * Writes report lines to a plain text file.
 * Mirrors the COBOL REPORT-FILE (SYSOUT DD on z/OS).
 */
public class UnixReportWriter implements ReportWriter {

    private final BufferedWriter writer;

    public UnixReportWriter(String filePath) throws IOException {
        this.writer = new BufferedWriter(new FileWriter(filePath));
    }

    @Override
    public void writeLine(String line) throws IOException {
        // Strip trailing blanks so padded fixed-width lines come out matching
        // GnuCOBOL LINE SEQUENTIAL / z/OS QSAM variable-length line output
        // byte-for-byte. Callers are free to pad up to the full COBOL record
        // width (e.g. REPORT-RECORD PIC X(148)); padding does not appear on disk.
        int end = line.length();
        while (end > 0 && line.charAt(end - 1) == ' ') end--;
        writer.write(line, 0, end);
        writer.newLine();
    }

    @Override
    public void close() throws IOException {
        writer.close();
    }
}
