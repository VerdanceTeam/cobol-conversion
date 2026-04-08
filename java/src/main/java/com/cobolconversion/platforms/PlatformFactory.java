package com.cobolconversion.platforms;

import com.cobolconversion.interfaces.stores.IterableStore;
import com.cobolconversion.interfaces.stores.KeyedStore;
import com.cobolconversion.interfaces.stores.ReportWriter;
import com.cobolconversion.model.EmployeeRecord;
import com.cobolconversion.model.StateTaxRate;
import com.cobolconversion.platforms.aws.AwsPlatformFactory;
import com.cobolconversion.platforms.unix.UnixPlatformFactory;

import java.io.IOException;

/**
 * Abstract factory that provides platform-appropriate implementations of
 * IterableStore (for employee records) and ReportWriter (for SYSOUT).
 *
 * Platform detection order:
 *   1. APP_PLATFORM environment variable ("unix" | "aws" | "zos") — explicit override;
 *      required when running on z/OS with EBCDIC binary I/O (set APP_PLATFORM=zos)
 *   2. os.name system property — "z/OS" falls back to UnixPlatformFactory (USS flat files);
 *      use APP_PLATFORM=zos to select the EBCDIC binary / JZOS implementation instead
 *   3. AWS environment variables (AWS_EXECUTION_ENV, AWS_LAMBDA_FUNCTION_NAME,
 *      ECS_CONTAINER_METADATA_URI) — EC2 / Lambda / ECS detected automatically
 *   4. UnixPlatformFactory — default fallback
 *
 * To add a new platform:
 *   1. Create a subpackage under platforms/ (e.g. platforms/zos/)
 *   2. Implement IterableStore<EmployeeRecord> for input and output
 *   3. Implement ReportWriter
 *   4. Create a factory extending this class
 *   5. Add detection logic to the detect() method below
 */
public abstract class PlatformFactory {

    private static volatile PlatformFactory instance;

    /**
     * Returns the singleton factory for the current platform.
     * Thread-safe via double-checked locking.
     */
    public static PlatformFactory getInstance() {
        if (instance == null) {
            synchronized (PlatformFactory.class) {
                if (instance == null) {
                    instance = detect();
                }
            }
        }
        return instance;
    }

    /**
     * Overrides the detected platform factory.
     * Intended for integration testing — inject a known factory rather than
     * relying on environment detection.
     */
    public static void setInstance(PlatformFactory factory) {
        instance = factory;
    }

    /** Resets the singleton so the next call to getInstance() re-detects. */
    public static void reset() {
        instance = null;
    }

    private static PlatformFactory detect() {

        // 1. Explicit override via environment variable
        String override = System.getenv("APP_PLATFORM");
        if (override != null) {
            switch (override.trim().toLowerCase()) {
                case "aws":  return new AwsPlatformFactory();
                case "unix": return new UnixPlatformFactory();
                default:
                    System.err.println("WARNING: Unknown APP_PLATFORM value '"
                            + override + "'. Falling back to auto-detection.");
            }
        }

        // 2. z/OS detection
        String osName = System.getProperty("os.name", "");
        if ("z/OS".equalsIgnoreCase(osName)) {
            System.err.println("INFO: z/OS detected. Using UnixPlatformFactory " +
                    "(flat-file I/O via USS). Set APP_PLATFORM to override.");
            return new UnixPlatformFactory();
        }

        // 3. AWS environment detection
        if (System.getenv("AWS_EXECUTION_ENV") != null
                || System.getenv("AWS_LAMBDA_FUNCTION_NAME") != null
                || System.getenv("ECS_CONTAINER_METADATA_URI") != null
                || System.getenv("ECS_CONTAINER_METADATA_URI_V4") != null) {
            return new AwsPlatformFactory();
        }

        // 4. Default: Unix flat-file I/O
        return new UnixPlatformFactory();
    }

    // -------------------------------------------------------------------------
    // Abstract factory methods — implemented by each platform subclass
    // -------------------------------------------------------------------------

    /**
     * Opens the employee store for sequential reading.
     * The meaning of "source" is platform-specific:
     *   Unix → file-system path
     *   z/OS → USS path or DD name (e.g. "//DD:EMPVSAM")
     *   AWS  → S3 URI, DynamoDB table name, etc.
     * Mirrors COBOL: OPEN INPUT EMPLOYEE-VSAM-FILE
     */
    public abstract IterableStore<EmployeeRecord> openInput(String source) throws IOException;

    /**
     * Opens the employee store for sequential writing.
     * The meaning of "destination" is platform-specific.
     * Mirrors COBOL: OPEN OUTPUT EMPLOYEE-OUTPUT-FILE
     */
    public abstract IterableStore<EmployeeRecord> openOutput(String destination) throws IOException;

    /**
     * Opens the report destination for line-oriented writing.
     * The meaning of "destination" is platform-specific:
     *   Unix → file-system path
     *   z/OS → USS path, DD name, or "-" for stdout
     *   AWS  → CloudWatch log group, S3 key, etc.
     * Mirrors COBOL: OPEN OUTPUT REPORT-FILE (DD:SYSOUT)
     */
    public abstract ReportWriter openReport(String destination) throws IOException;

    /**
     * Opens the state tax rate reference table for on-demand keyed lookup by state code.
     * The returned {@link KeyedStore} scans from the beginning of the source on each
     * {@link KeyedStore#get} call — appropriate for small reference tables.
     *
     * The meaning of "source" is platform-specific:
     *   Unix  → file-system path to a TSV file (stateCode[TAB]rate)
     *   z/OS  → USS path to a 7-byte EBCDIC fixed-format dataset
     *   AWS   → S3 URI of a TSV object (or DynamoDB table name)
     *
     * Mirrors the COBOL pattern of a VSAM KSDS reference file:
     *   READ STATE-TAX-FILE KEY = WS-STATE-CODE
     */
    public abstract KeyedStore<StateTaxRate> openStateTaxRates(String source)
            throws IOException;
}
