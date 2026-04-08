package com.cobolconversion.interfaces.stores;

import java.io.Closeable;
import java.io.IOException;

/**
 * Writes lines to the control report (SYSOUT / REPORT-FILE in COBOL).
 *
 * On Unix this writes to a text file.
 * On z/OS this would write to a SYSOUT DD.
 * On AWS this might write to CloudWatch Logs or S3.
 */
public interface ReportWriter extends Closeable {

    /** Writes one line to the report. */
    void writeLine(String line) throws IOException;
}
