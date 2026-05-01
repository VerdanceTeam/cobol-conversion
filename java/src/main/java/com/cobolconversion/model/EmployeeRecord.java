package com.cobolconversion.model;

import com.cobolconversion.interfaces.codecs.RecordCodec;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Java equivalent of the EMPREC copybook (01 EMPLOYEE-RECORD, 201 bytes).
 *
 * Owns serialization for every supported format. Field encodings (PIC X
 * alphanumeric, PIC 9 DISPLAY) are described by the per-field accessors
 * below — exactly the way a copybook does. Numeric DISPLAY fields encoded
 * via IBM-1047 produce bytes identical to COBOL's EBCDIC zoned decimal,
 * so one encoding path serves both ASCII and EBCDIC.
 *
 * Wire formats (see {@link RecordFormat}):
 *   COBOL_FIXED — 201-character fixed-length record. Default charset is
 *                 IBM-1047 (z/OS EBCDIC, RECFM=F: no separator). Pass
 *                 {@code StandardCharsets.US_ASCII} for GnuCOBOL LINE
 *                 SEQUENTIAL output (LF-terminated, trailing-blank stripped).
 *   JSON        — Flat NDJSON, one JSON object per line, UTF-8.
 *
 * Obtain a codec for stream I/O:
 *
 *   EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED)                  // EBCDIC RECFM=F
 *   EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, US_ASCII)        // Unix LINE SEQUENTIAL
 *   EmployeeRecord.recordCodec(RecordFormat.JSON)
 *
 * Field mapping (EMPREC.cpy, 01 EMPLOYEE-RECORD):
 *   employeeId       ER-EMPLOYEE-ID       PIC X(9)
 *   lastName         ER-LAST-NAME         PIC X(25)
 *   firstName        ER-FIRST-NAME        PIC X(20)
 *   department       ER-DEPARTMENT        PIC X(10)
 *   filingStatus     ER-FILING-STATUS     PIC X       ('S','M','P','H')
 *   annualSalary     ER-ANNUAL-SALARY     PIC 9(9)V99
 *   fedWithholding   ER-FED-WITHHOLDING   PIC 9(9)V99
 *   effectiveRate    ER-EFFECTIVE-RATE    PIC V9(5)
 *   calcReturnCode   ER-CALC-RETURN-CODE  PIC 9(2)
 *   lastUpdated      ER-LAST-UPDATED      PIC X(8)    YYYYMMDD
 *   stateCode        ER-STATE-CODE        PIC X(2)    ISO 3166-1 alpha-2
 *   stateWithholding ER-STATE-WITHHOLDING PIC 9(9)V99
 */
public class EmployeeRecord {

    // =========================================================================
    // Record geometry — one source of truth for both ASCII and EBCDIC
    // =========================================================================

    private static final int RECORD_LEN = 201;

    private static final int O_EMPLOYEE_ID       =   0; private static final int L_EMPLOYEE_ID       =  9;
    private static final int O_LAST_NAME         =   9; private static final int L_LAST_NAME         = 25;
    private static final int O_FIRST_NAME        =  34; private static final int L_FIRST_NAME        = 20;
    private static final int O_DEPARTMENT        =  54; private static final int L_DEPARTMENT        = 10;
    private static final int O_FILING_STATUS     =  64;
    private static final int O_ANNUAL_SALARY     =  65; private static final int L_ANNUAL_SALARY     = 11; // PIC 9(9)V99
    private static final int O_FED_WITHHOLDING   =  76; private static final int L_FED_WITHHOLDING   = 11; // PIC 9(9)V99
    private static final int O_EFFECTIVE_RATE    =  87; private static final int L_EFFECTIVE_RATE    =  5; // PIC V9(5)
    private static final int O_RETURN_CODE       =  92; private static final int L_RETURN_CODE       =  2;
    private static final int O_LAST_UPDATED      =  94; private static final int L_LAST_UPDATED      =  8;
    private static final int O_STATE_CODE        = 102; private static final int L_STATE_CODE        =  2;
    private static final int O_STATE_WITHHOLDING = 104; private static final int L_STATE_WITHHOLDING = 11; // PIC 9(9)V99

    private static final Charset COBOL_DEFAULT_CHARSET = Charset.forName("IBM-1047");

    // =========================================================================
    // Fields
    // =========================================================================

    private String     employeeId;
    private String     lastName;
    private String     firstName;
    private String     department;
    private char       filingStatus;
    private BigDecimal annualSalary;
    private BigDecimal fedWithholding;
    private BigDecimal effectiveRate;
    private int        calcReturnCode;
    private String     lastUpdated;
    private String     stateCode;
    private BigDecimal stateWithholding;

    // =========================================================================
    // Getters and setters
    // =========================================================================

    public String getEmployeeId()                   { return employeeId; }
    public void   setEmployeeId(String v)           { this.employeeId = v; }

    public String getLastName()                     { return lastName; }
    public void   setLastName(String v)             { this.lastName = v; }

    public String getFirstName()                    { return firstName; }
    public void   setFirstName(String v)            { this.firstName = v; }

    public String getDepartment()                   { return department; }
    public void   setDepartment(String v)           { this.department = v; }

    public char   getFilingStatus()                 { return filingStatus; }
    public void   setFilingStatus(char v)           { this.filingStatus = v; }

    public BigDecimal getAnnualSalary()             { return annualSalary; }
    public void       setAnnualSalary(BigDecimal v) { this.annualSalary = v; }

    public BigDecimal getFedWithholding()               { return fedWithholding; }
    public void       setFedWithholding(BigDecimal v)   { this.fedWithholding = v; }

    public BigDecimal getEffectiveRate()                { return effectiveRate; }
    public void       setEffectiveRate(BigDecimal v)    { this.effectiveRate = v; }

    public int  getCalcReturnCode()                 { return calcReturnCode; }
    public void setCalcReturnCode(int v)            { this.calcReturnCode = v; }

    public String getLastUpdated()                  { return lastUpdated; }
    public void   setLastUpdated(String v)          { this.lastUpdated = v; }

    public String getStateCode()                    { return stateCode; }
    public void   setStateCode(String v)            { this.stateCode = v; }

    public BigDecimal getStateWithholding()             { return stateWithholding; }
    public void       setStateWithholding(BigDecimal v) { this.stateWithholding = v; }

    // =========================================================================
    // Codec factories
    // =========================================================================

    /** Returns a {@link RecordCodec} for the given format using the default charset. */
    public static RecordCodec<EmployeeRecord> recordCodec(RecordFormat format) {
        return recordCodec(format, defaultCharset(format));
    }

    /**
     * Returns a {@link RecordCodec} for the given format and charset.
     *
     * For {@code COBOL_FIXED}, charset selects both encoding and framing:
     *   IBM-1047 (and other EBCDIC variants whose '\n' ≠ 0x0A) → RECFM=F
     *     framing: contiguous fixed-length records, no separator.
     *   ASCII / UTF-8 (charsets whose '\n' encodes to 0x0A)    → LINE
     *     SEQUENTIAL framing: LF-terminated, trailing blanks stripped on
     *     encode, padded to 201 chars on decode (matches GnuCOBOL).
     */
    public static RecordCodec<EmployeeRecord> recordCodec(RecordFormat format, Charset charset) {
        switch (format) {
            case COBOL_FIXED:
                return new CobolFixedCodec(charset);
            case COBOL_VARIABLE:
                throw new UnsupportedOperationException("COBOL_VARIABLE: not yet implemented");
            case JSON:
                return new JsonCodec();
            default:
                throw new IllegalArgumentException(format.toString());
        }
    }

    private static Charset defaultCharset(RecordFormat format) {
        return format == RecordFormat.JSON ? StandardCharsets.UTF_8 : COBOL_DEFAULT_CHARSET;
    }

    // =========================================================================
    // COBOL_FIXED codec
    // =========================================================================

    private static final class CobolFixedCodec implements RecordCodec<EmployeeRecord> {

        private final Charset charset;
        private final boolean lineTerminated;

        CobolFixedCodec(Charset charset) {
            this.charset = charset;
            // Charsets that encode U+000A as byte 0x0A use Unix-style LF
            // separators (LINE SEQUENTIAL). EBCDIC charsets do not — IBM-1047
            // maps U+000A to 0x25 — so they get pure RECFM=F framing.
            this.lineTerminated = charset.encode("\n").get(0) == 0x0A;
        }

        @Override
        public EmployeeRecord decode(InputStream in) throws IOException {
            return lineTerminated ? decodeLine(in) : decodeFixed(in);
        }

        @Override
        public void encode(EmployeeRecord record, OutputStream out) throws IOException {
            String line = buildLine(record);
            if (lineTerminated) {
                out.write(stripTrailingSpaces(line).getBytes(charset));
                out.write(0x0A);
            } else {
                out.write(line.getBytes(charset));
            }
        }

        private EmployeeRecord decodeLine(InputStream in) throws IOException {
            ByteArrayOutputStream buf = new ByteArrayOutputStream(RECORD_LEN + 1);
            int b = -1;
            int read = 0;
            while ((b = in.read()) != -1 && b != 0x0A) { buf.write(b); read++; }
            if (b == -1 && read == 0) return null;
            return parseLine(padTo201(new String(buf.toByteArray(), charset)));
        }

        private EmployeeRecord decodeFixed(InputStream in) throws IOException {
            byte[] buf = new byte[RECORD_LEN];
            int total = 0;
            while (total < RECORD_LEN) {
                int n = in.read(buf, total, RECORD_LEN - total);
                if (n < 0) break;
                total += n;
            }
            if (total < RECORD_LEN) return null; // partial trailing record → EOF
            return parseLine(new String(buf, charset));
        }
    }

    // =========================================================================
    // JSON codec — line-delimited UTF-8
    // =========================================================================

    private static final class JsonCodec implements RecordCodec<EmployeeRecord> {

        @Override
        public EmployeeRecord decode(InputStream in) throws IOException {
            ByteArrayOutputStream buf = new ByteArrayOutputStream(256);
            int b = -1;
            int read = 0;
            while ((b = in.read()) != -1 && b != 0x0A) { buf.write(b); read++; }
            if (b == -1 && read == 0) return null;
            return parseJson(new String(buf.toByteArray(), StandardCharsets.UTF_8));
        }

        @Override
        public void encode(EmployeeRecord record, OutputStream out) throws IOException {
            out.write(buildJson(record).getBytes(StandardCharsets.UTF_8));
            out.write(0x0A);
        }
    }

    // =========================================================================
    // Internal: COBOL_FIXED 201-character layout (charset-independent)
    // =========================================================================
    //
    // Numeric fields use COBOL DISPLAY (character-form): each digit is a
    // character '0'..'9'. When this 201-char string is encoded via IBM-1047,
    // each digit byte becomes 0xF0..0xF9 — i.e. EBCDIC zoned decimal. When
    // encoded via US-ASCII, each digit byte becomes 0x30..0x39 — i.e. ASCII
    // display. Same source string, charset chooses the byte values.

    private static String buildLine(EmployeeRecord r) {
        StringBuilder sb = new StringBuilder(RECORD_LEN);
        sb.append(fixedAlpha(r.employeeId,    L_EMPLOYEE_ID));
        sb.append(fixedAlpha(r.lastName,      L_LAST_NAME));
        sb.append(fixedAlpha(r.firstName,     L_FIRST_NAME));
        sb.append(fixedAlpha(r.department,    L_DEPARTMENT));
        sb.append(r.filingStatus);
        sb.append(displayDecimal(r.annualSalary,     2, L_ANNUAL_SALARY));
        sb.append(displayDecimal(r.fedWithholding,   2, L_FED_WITHHOLDING));
        sb.append(displayDecimal(r.effectiveRate,    5, L_EFFECTIVE_RATE));
        sb.append(String.format("%0" + L_RETURN_CODE + "d", r.calcReturnCode));
        sb.append(fixedAlpha(r.lastUpdated,   L_LAST_UPDATED));
        sb.append(fixedAlpha(r.stateCode,     L_STATE_CODE));
        sb.append(displayDecimal(r.stateWithholding, 2, L_STATE_WITHHOLDING));
        while (sb.length() < RECORD_LEN) sb.append(' ');
        return sb.toString();
    }

    private static EmployeeRecord parseLine(String s) {
        EmployeeRecord r = new EmployeeRecord();
        r.employeeId       = trimRight(slice(s, O_EMPLOYEE_ID,    L_EMPLOYEE_ID));
        r.lastName         = trimRight(slice(s, O_LAST_NAME,      L_LAST_NAME));
        r.firstName        = trimRight(slice(s, O_FIRST_NAME,     L_FIRST_NAME));
        r.department       = trimRight(slice(s, O_DEPARTMENT,     L_DEPARTMENT));
        r.filingStatus     = s.charAt(O_FILING_STATUS);
        r.annualSalary     = parseDisplayDecimal(slice(s, O_ANNUAL_SALARY,     L_ANNUAL_SALARY),     2);
        r.fedWithholding   = parseDisplayDecimal(slice(s, O_FED_WITHHOLDING,   L_FED_WITHHOLDING),   2);
        r.effectiveRate    = parseDisplayDecimal(slice(s, O_EFFECTIVE_RATE,    L_EFFECTIVE_RATE),    5);
        r.calcReturnCode   = parseIntSafe       (slice(s, O_RETURN_CODE,       L_RETURN_CODE));
        r.lastUpdated      = trimRight(slice(s, O_LAST_UPDATED,    L_LAST_UPDATED));
        r.stateCode        = trimRight(slice(s, O_STATE_CODE,      L_STATE_CODE));
        r.stateWithholding = parseDisplayDecimal(slice(s, O_STATE_WITHHOLDING, L_STATE_WITHHOLDING), 2);
        return r;
    }

    private static String slice(String s, int offset, int length) {
        return s.substring(offset, offset + length);
    }

    private static String fixedAlpha(String value, int width) {
        return String.format("%-" + width + "s", value == null ? "" : value);
    }

    /** Encodes a BigDecimal as a fixed-width COBOL DISPLAY digit string. */
    private static String displayDecimal(BigDecimal value, int scale, int totalWidth) {
        BigDecimal v = (value == null) ? BigDecimal.ZERO : value;
        long intVal = v.movePointRight(scale).setScale(0, RoundingMode.HALF_UP).longValue();
        return String.format("%0" + totalWidth + "d", intVal);
    }

    private static BigDecimal parseDisplayDecimal(String digits, int scale) {
        String trimmed = digits.trim();
        if (trimmed.isEmpty()) return BigDecimal.ZERO;
        try { return new BigDecimal(trimmed).movePointLeft(scale); }
        catch (NumberFormatException e) { return BigDecimal.ZERO; }
    }

    private static int parseIntSafe(String s) {
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return 0; }
    }

    private static String trimRight(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == ' ') end--;
        return s.substring(0, end);
    }

    private static String stripTrailingSpaces(String s) { return trimRight(s); }

    private static String padTo201(String s) {
        if (s.length() >= RECORD_LEN) return s.substring(0, RECORD_LEN);
        return String.format("%-" + RECORD_LEN + "s", s);
    }

    // =========================================================================
    // Internal: JSON (NDJSON, one record per line, no pretty-printing)
    // =========================================================================

    private static String buildJson(EmployeeRecord r) {
        return "{"
            + jsonStr("employeeId",     r.employeeId)    + ","
            + jsonStr("lastName",       r.lastName)       + ","
            + jsonStr("firstName",      r.firstName)      + ","
            + jsonStr("department",     r.department)     + ","
            + jsonStr("filingStatus",   String.valueOf(r.filingStatus)) + ","
            + jsonStr("annualSalary",   bdStr(r.annualSalary))   + ","
            + jsonStr("fedWithholding", bdStr(r.fedWithholding)) + ","
            + jsonStr("effectiveRate",  bdStr(r.effectiveRate))  + ","
            + "\"calcReturnCode\":" + r.calcReturnCode + ","
            + jsonStr("lastUpdated",       r.lastUpdated)       + ","
            + jsonStr("stateCode",         r.stateCode)         + ","
            + jsonStr("stateWithholding",  bdStr(r.stateWithholding))
            + "}";
    }

    private static String jsonStr(String key, String value) {
        String safe = (value == null) ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + key + "\":\"" + safe + "\"";
    }

    private static String bdStr(BigDecimal value) {
        return (value == null) ? "0" : value.toPlainString();
    }

    private static final Pattern JSON_STR = Pattern.compile("\"(\\w+)\":\"([^\"]*)\"");
    private static final Pattern JSON_NUM = Pattern.compile("\"(\\w+)\":(\\d+)(?:[,}])");

    private static EmployeeRecord parseJson(String line) {
        EmployeeRecord r = new EmployeeRecord();
        Matcher sm = JSON_STR.matcher(line);
        while (sm.find()) {
            String key = sm.group(1);
            String val = sm.group(2);
            if      ("employeeId"    .equals(key)) r.employeeId     = val;
            else if ("lastName"      .equals(key)) r.lastName       = val;
            else if ("firstName"     .equals(key)) r.firstName      = val;
            else if ("department"    .equals(key)) r.department     = val;
            else if ("filingStatus"  .equals(key)) r.filingStatus   = val.isEmpty() ? ' ' : val.charAt(0);
            else if ("annualSalary"  .equals(key)) r.annualSalary   = parseBigDecimal(val);
            else if ("fedWithholding".equals(key)) r.fedWithholding = parseBigDecimal(val);
            else if ("effectiveRate" .equals(key)) r.effectiveRate  = parseBigDecimal(val);
            else if ("lastUpdated"      .equals(key)) r.lastUpdated      = val;
            else if ("stateCode"        .equals(key)) r.stateCode        = val;
            else if ("stateWithholding" .equals(key)) r.stateWithholding = parseBigDecimal(val);
        }
        Matcher nm = JSON_NUM.matcher(line);
        while (nm.find()) {
            if ("calcReturnCode".equals(nm.group(1))) r.calcReturnCode = parseIntSafe(nm.group(2));
        }
        return r;
    }

    private static BigDecimal parseBigDecimal(String s) {
        if (s == null || s.isEmpty()) return BigDecimal.ZERO;
        try { return new BigDecimal(s); }
        catch (NumberFormatException e) { return BigDecimal.ZERO; }
    }
}
