package com.cobolconversion.model;

/**
 * Wire format used to serialize and deserialize a record.
 *
 * Pass to {@link com.cobolconversion.model.EmployeeRecord#textCodec(RecordFormat)}
 * or {@link com.cobolconversion.model.EmployeeRecord#serialize(RecordFormat)} to
 * select the representation. EBCDIC is binary-only; use
 * {@link com.cobolconversion.model.EmployeeRecord#binaryCodec()} for that format.
 */
public enum RecordFormat {

    /**
     * Fixed-width ASCII/UTF-8 text, one record per line.
     * Byte offsets mirror the EMPREC.cpy COBOL copybook layout.
     * Compatible with GnuCOBOL LINE SEQUENTIAL files.
     */
    COBOL_FIXED,

    /**
     * Flat JSON object, one record per line (NDJSON).
     * Suitable for AWS S3 event files, REST APIs, and local debugging.
     */
    JSON,

    /**
     * Fixed-length EBCDIC binary, no record separators.
     * Mirrors COBOL VSAM KSDS / z/OS binary file format.
     * Use {@link com.cobolconversion.model.EmployeeRecord#binaryCodec()} for this format.
     */
    EBCDIC
}
