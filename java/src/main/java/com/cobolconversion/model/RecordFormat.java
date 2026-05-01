package com.cobolconversion.model;

/**
 * Record framing used to serialize/deserialize a record.
 *
 * Framing only — field encodings (PIC X, DISPLAY zoned decimal, COMP-3 packed
 * decimal, COMP binary, …) are determined by the model's per-field accessors,
 * not by the format. Adding a COMP-3 field to a copybook is an internal
 * change to the model class and never adds a new {@code RecordFormat}.
 *
 * Charset is also independent of format: {@code COBOL_FIXED} defaults to
 * IBM-1047 (z/OS EBCDIC, RECFM=F framing) but can be opened with
 * {@code US_ASCII} for GnuCOBOL LINE SEQUENTIAL output, etc. — see
 * {@link com.cobolconversion.model.EmployeeRecord#recordCodec(RecordFormat,
 * java.nio.charset.Charset)}.
 */
public enum RecordFormat {

    /**
     * Fixed-length records.
     * Production: RECFM=F / RECFM=FB on z/OS, contiguous EBCDIC bytes with
     * no separators. Local-test: GnuCOBOL ORGANIZATION IS LINE SEQUENTIAL,
     * ASCII bytes with LF separators and trailing-blank stripping.
     */
    COBOL_FIXED,

    /**
     * Variable-length records with an RDW (record descriptor word) prefix.
     * Mirrors RECFM=V / RECFM=VB on z/OS. Not yet implemented.
     */
    COBOL_VARIABLE,

    /**
     * Line-delimited JSON (NDJSON). One flat JSON object per line, UTF-8.
     * Not COBOL-native — the natural format for cloud / REST handoff.
     */
    JSON
}
