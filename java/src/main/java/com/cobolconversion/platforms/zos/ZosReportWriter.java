package com.cobolconversion.platforms.zos;

import com.cobolconversion.interfaces.stores.ReportWriter;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintStream;

/**
 * Writes the control report to a z/OS SYSOUT destination.
 *
 * On z/OS the report DD (SYSPRINT) is a sequential output data set managed by
 * JES. Depending on how the application is launched:
 *
 *   - Batch job:  pass "//DD:SYSPRINT" as the destination; the JCL DD
 *     statement routes output to JES SYSOUT.
 *   - USS process: pass a USS file path; or pass the literal "-" to write
 *     to stdout (System.out), which is common for USS interactive testing.
 *
 * The report content is ASCII/EBCDIC-neutral plain text; the JVM's default
 * encoding (IBM-1047 on z/OS) ensures the output is correctly encoded for
 * the destination.
 */
public class ZosReportWriter implements ReportWriter {

    private final BufferedWriter writer;

    /**
     * Opens the given destination for writing.
     *
     * @param destination a USS file path, a DD name (e.g. "//DD:SYSPRINT"),
     *                    or "-" to write to stdout
     */
    public ZosReportWriter(String destination) throws IOException {
        if ("-".equals(destination)) {
            this.writer = new BufferedWriter(new OutputStreamWriter(System.out));
        } else {
            this.writer = new BufferedWriter(new FileWriter(destination));
        }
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
