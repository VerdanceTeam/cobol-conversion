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
        writer.write(line);
        writer.newLine();
    }

    @Override
    public void close() throws IOException {
        writer.close();
    }
}
