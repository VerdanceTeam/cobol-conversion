package com.cobolconversion.model;

import com.cobolconversion.interfaces.codecs.BinaryCodec;
import com.cobolconversion.interfaces.codecs.TextCodec;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Java equivalent of the EMPREC copybook (01 EMPLOYEE-RECORD).
 *
 * Owns all serialization and deserialization logic for every supported format:
 *
 *   COBOL_FIXED — 201-character fixed-width ASCII text, one record per line.
 *                 Byte offsets mirror the EMPREC.cpy field layout exactly.
 *   JSON        — Flat JSON object, one record per line (NDJSON).
 *   EBCDIC      — 201-byte EBCDIC zoned-decimal binary; same field geometry
 *                 as COBOL_FIXED but encoded for z/OS (IBM-1047 charset).
 *
 * To use with TextFlatFileStore or BinaryFlatFileStore, obtain a codec:
 *
 *   EmployeeRecord.textCodec(RecordFormat.COBOL_FIXED)
 *   EmployeeRecord.textCodec(RecordFormat.JSON)
 *   EmployeeRecord.binaryCodec()                         // EBCDIC
 *
 * To convert a single record directly:
 *
 *   record.serialize(RecordFormat.COBOL_FIXED)            // → String
 *   EmployeeRecord.parse(line, RecordFormat.JSON)         // → EmployeeRecord
 *   record.toEbcdic()                                     // → byte[]
 *   EmployeeRecord.fromEbcdic(bytes)                      // → EmployeeRecord
 *
 * Field mapping (EMPREC.cpy, 01 EMPLOYEE-RECORD, 201 bytes):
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
    // Public serialization API
    // =========================================================================

    /**
     * Serializes this record to a single-line string in the requested format.
     * COBOL_FIXED produces a 201-character line; JSON produces a flat object.
     * For EBCDIC (binary) use {@link #toEbcdic()} or {@link #binaryCodec()}.
     */
    public String serialize(RecordFormat format) {
        switch (format) {
            case COBOL_FIXED: return toCobolFixed();
            case JSON:        return toJson();
            default:          throw new IllegalArgumentException(
                                  "EBCDIC is a binary format; use toEbcdic() or binaryCodec()");
        }
    }

    /**
     * Serializes this record to a 201-byte EBCDIC binary buffer.
     * Field geometry matches the COBOL_FIXED layout; encoding is IBM-1047.
     */
    public byte[] toEbcdic() {
        return encodeEbcdic(this);
    }

    /**
     * Deserializes a record from a single text line in the requested format.
     * For EBCDIC (binary) use {@link #fromEbcdic(byte[])} or {@link #binaryCodec()}.
     */
    public static EmployeeRecord parse(String line, RecordFormat format) {
        switch (format) {
            case COBOL_FIXED: return fromCobolFixed(line);
            case JSON:        return fromJson(line);
            default:          throw new IllegalArgumentException(
                                  "EBCDIC is a binary format; use fromEbcdic(byte[]) or binaryCodec()");
        }
    }

    /**
     * Deserializes a record from a 201-byte EBCDIC binary buffer.
     */
    public static EmployeeRecord fromEbcdic(byte[] data) {
        return decodeEbcdic(data);
    }

    /**
     * Returns a {@link TextCodec} for use with
     * {@link com.cobolconversion.platforms.TextFlatFileStore}.
     * Supports COBOL_FIXED and JSON; throws for EBCDIC.
     */
    public static TextCodec<EmployeeRecord> textCodec(final RecordFormat format) {
        if (format == RecordFormat.EBCDIC) {
            throw new IllegalArgumentException("EBCDIC is a binary format; use binaryCodec()");
        }
        return new TextCodec<EmployeeRecord>() {
            @Override public EmployeeRecord decode(String line)      { return parse(line, format); }
            @Override public String         encode(EmployeeRecord r) { return r.serialize(format); }
        };
    }

    /**
     * Returns a {@link BinaryCodec} for 201-byte EBCDIC encoding, for use
     * with {@link com.cobolconversion.platforms.BinaryFlatFileStore}.
     */
    public static BinaryCodec<EmployeeRecord> binaryCodec() {
        return new BinaryCodec<EmployeeRecord>() {
            @Override public int            recordLength()           { return EBCDIC_RECORD_LEN; }
            @Override public EmployeeRecord decode(byte[] data)      { return decodeEbcdic(data); }
            @Override public byte[]         encode(EmployeeRecord r) { return encodeEbcdic(r); }
        };
    }

    // =========================================================================
    // COBOL fixed-width format
    // =========================================================================
    //
    // Offset map (0-based within the 201-char line, matching EMPREC.cpy):
    //    0–  8  ER-EMPLOYEE-ID       PIC X(9)
    //    9– 33  ER-LAST-NAME         PIC X(25)
    //   34– 53  ER-FIRST-NAME        PIC X(20)
    //   54– 63  ER-DEPARTMENT        PIC X(10)
    //   64       ER-FILING-STATUS    PIC X
    //   65– 75  ER-ANNUAL-SALARY     PIC 9(9)V99  (11 digits, 2 implied decimals)
    //   76– 86  ER-FED-WITHHOLDING   PIC 9(9)V99  (11 digits, 2 implied decimals)
    //   87– 91  ER-EFFECTIVE-RATE    PIC V9(5)    (5 digits, 5 implied decimals)
    //   92– 93  ER-CALC-RETURN-CODE  PIC 9(2)
    //   94–101  ER-LAST-UPDATED      PIC X(8)
    //  102–103  ER-STATE-CODE        PIC X(2)
    //  104–114  ER-STATE-WITHHOLDING PIC 9(9)V99  (11 digits, 2 implied decimals)
    //  115–200  FILLER               PIC X(86)

    private String toCobolFixed() {
        StringBuilder sb = new StringBuilder(201);
        sb.append(fixedAlpha(employeeId,    9));
        sb.append(fixedAlpha(lastName,     25));
        sb.append(fixedAlpha(firstName,    20));
        sb.append(fixedAlpha(department,   10));
        sb.append(filingStatus);
        sb.append(displayDecimal(annualSalary,   2, 11));
        sb.append(displayDecimal(fedWithholding, 2, 11));
        sb.append(displayDecimal(effectiveRate,  5,  5));
        sb.append(String.format("%02d", calcReturnCode));
        sb.append(fixedAlpha(lastUpdated,   8));
        sb.append(fixedAlpha(stateCode,     2));
        sb.append(displayDecimal(stateWithholding, 2, 11));
        while (sb.length() < 201) sb.append(' ');
        return sb.toString();
    }

    private static EmployeeRecord fromCobolFixed(String line) {
        // Pad to 201 chars in case trailing spaces were stripped by the OS
        String s = String.format("%-201s", line);
        EmployeeRecord r = new EmployeeRecord();
        r.setEmployeeId(s.substring(0, 9).trim());
        r.setLastName(s.substring(9, 34).trim());
        r.setFirstName(s.substring(34, 54).trim());
        r.setDepartment(s.substring(54, 64).trim());
        r.setFilingStatus(s.charAt(64));
        r.setAnnualSalary(parseDisplayDecimal(s.substring(65, 76), 2));
        r.setFedWithholding(parseDisplayDecimal(s.substring(76, 87), 2));
        r.setEffectiveRate(parseDisplayDecimal(s.substring(87, 92), 5));
        r.setCalcReturnCode(parseIntSafe(s.substring(92, 94)));
        r.setLastUpdated(s.substring(94, 102).trim());
        r.setStateCode(s.substring(102, 104).trim());
        r.setStateWithholding(parseDisplayDecimal(s.substring(104, 115), 2));
        return r;
    }

    /** Left-justified, space-padded alpha field. */
    private static String fixedAlpha(String value, int width) {
        return String.format("%-" + width + "s", value == null ? "" : value);
    }

    /**
     * Encodes a BigDecimal as a COBOL DISPLAY numeric string.
     * Multiplies by 10^scale, then zero-pads to totalWidth digits.
     * e.g. 75000.00, scale=2, width=11 → "00007500000"
     */
    private static String displayDecimal(BigDecimal value, int scale, int totalWidth) {
        BigDecimal v = (value == null) ? BigDecimal.ZERO : value;
        long intVal = v.movePointRight(scale)
                       .setScale(0, RoundingMode.HALF_UP)
                       .longValue();
        return String.format("%0" + totalWidth + "d", intVal);
    }

    /**
     * Parses a COBOL DISPLAY numeric string with an implied decimal point.
     * e.g. "00007500000", scale=2 → 75000.00
     */
    private static BigDecimal parseDisplayDecimal(String digits, int scale) {
        String trimmed = digits.trim();
        if (trimmed.isEmpty()) return BigDecimal.ZERO;
        try {
            return new BigDecimal(trimmed).movePointLeft(scale);
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private static int parseIntSafe(String s) {
        try { return Integer.parseInt(s.trim()); }
        catch (NumberFormatException e) { return 0; }
    }

    // =========================================================================
    // JSON format (flat NDJSON — one record per line, no pretty-printing)
    // =========================================================================
    //
    // BigDecimal fields are stored as quoted strings to preserve precision.
    // calcReturnCode is stored as an unquoted integer.

    private String toJson() {
        return "{"
            + jsonStr("employeeId",     employeeId)    + ","
            + jsonStr("lastName",       lastName)       + ","
            + jsonStr("firstName",      firstName)      + ","
            + jsonStr("department",     department)     + ","
            + jsonStr("filingStatus",   String.valueOf(filingStatus)) + ","
            + jsonStr("annualSalary",   bdStr(annualSalary))   + ","
            + jsonStr("fedWithholding", bdStr(fedWithholding)) + ","
            + jsonStr("effectiveRate",  bdStr(effectiveRate))  + ","
            + "\"calcReturnCode\":" + calcReturnCode + ","
            + jsonStr("lastUpdated",       lastUpdated)       + ","
            + jsonStr("stateCode",         stateCode)         + ","
            + jsonStr("stateWithholding",  bdStr(stateWithholding))
            + "}";
    }

    private static String jsonStr(String key, String value) {
        String safe = (value == null) ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + key + "\":\"" + safe + "\"";
    }

    private static String bdStr(BigDecimal value) {
        return (value == null) ? "0" : value.toPlainString();
    }

    // Matches "key":"value" pairs (BigDecimal and String fields stored as quoted strings)
    private static final Pattern JSON_STR = Pattern.compile("\"(\\w+)\":\"([^\"]*)\"");
    // Matches "key":digits pairs (integer fields stored as unquoted numbers)
    private static final Pattern JSON_NUM = Pattern.compile("\"(\\w+)\":(\\d+)(?:[,}])");

    private static EmployeeRecord fromJson(String line) {
        EmployeeRecord r = new EmployeeRecord();
        Matcher sm = JSON_STR.matcher(line);
        while (sm.find()) {
            String key = sm.group(1);
            String val = sm.group(2);
            if      ("employeeId"    .equals(key)) r.setEmployeeId(val);
            else if ("lastName"      .equals(key)) r.setLastName(val);
            else if ("firstName"     .equals(key)) r.setFirstName(val);
            else if ("department"    .equals(key)) r.setDepartment(val);
            else if ("filingStatus"  .equals(key)) r.setFilingStatus(val.isEmpty() ? ' ' : val.charAt(0));
            else if ("annualSalary"  .equals(key)) r.setAnnualSalary(parseBigDecimal(val));
            else if ("fedWithholding".equals(key)) r.setFedWithholding(parseBigDecimal(val));
            else if ("effectiveRate" .equals(key)) r.setEffectiveRate(parseBigDecimal(val));
            else if ("lastUpdated"      .equals(key)) r.setLastUpdated(val);
            else if ("stateCode"        .equals(key)) r.setStateCode(val);
            else if ("stateWithholding" .equals(key)) r.setStateWithholding(parseBigDecimal(val));
        }
        Matcher nm = JSON_NUM.matcher(line);
        while (nm.find()) {
            if ("calcReturnCode".equals(nm.group(1))) {
                r.setCalcReturnCode(parseIntSafe(nm.group(2)));
            }
        }
        return r;
    }

    private static BigDecimal parseBigDecimal(String s) {
        if (s == null || s.isEmpty()) return BigDecimal.ZERO;
        try { return new BigDecimal(s); }
        catch (NumberFormatException e) { return BigDecimal.ZERO; }
    }

    // =========================================================================
    // EBCDIC binary format — formerly EmployeeRecordBuffer
    // =========================================================================
    //
    // 201-byte IBM-1047 EBCDIC buffer. Field geometry is identical to
    // COBOL_FIXED (same byte offsets and lengths); only the encoding differs.
    //
    // PIC X(n)      ↔ EBCDIC alphanumeric string, trailing-space-padded
    // PIC 9(n)V9(m) ↔ EBCDIC unsigned zoned decimal (zone nibble = 0xF)
    // PIC V9(n)     ↔ EBCDIC unsigned zoned decimal, all digits fractional
    // PIC 9(n)      ↔ EBCDIC unsigned zoned decimal integer
    //
    // On z/OS, IBM-1047 (EBCDIC Latin-1 Open Systems) is the standard
    // charset for IBM SDK for Java and IBM Semeru. On non-IBM JDKs, add
    // the IBM charset provider or replace EBCDIC_CS for local testing.

    private static final int EBCDIC_RECORD_LEN = 201;

    // Field byte offsets within the 201-byte EBCDIC buffer
    private static final int E_EMPLOYEE_ID    =   0;
    private static final int E_LAST_NAME      =   9;
    private static final int E_FIRST_NAME     =  34;
    private static final int E_DEPARTMENT     =  54;
    private static final int E_FILING_STATUS  =  64;
    private static final int E_ANNUAL_SALARY  =  65;
    private static final int E_FED_WITHHELD   =  76;
    private static final int E_EFFECTIVE_RATE =  87;
    private static final int E_RETURN_CODE    =  92;
    private static final int E_LAST_UPDATED   =  94;
    private static final int E_STATE_CODE     = 102;
    private static final int E_STATE_WITHHELD = 104;

    // Field byte lengths
    private static final int L_EMPLOYEE_ID    =  9;
    private static final int L_LAST_NAME      = 25;
    private static final int L_FIRST_NAME     = 20;
    private static final int L_DEPARTMENT     = 10;
    private static final int L_ANNUAL_SALARY  = 11;  // PIC 9(9)V99
    private static final int L_FED_WITHHELD   = 11;  // PIC 9(9)V99
    private static final int L_EFFECTIVE_RATE =  5;  // PIC V9(5)
    private static final int L_RETURN_CODE    =  2;
    private static final int L_LAST_UPDATED   =  8;
    private static final int L_STATE_CODE     =  2;
    private static final int L_STATE_WITHHELD = 11;  // PIC 9(9)V99

    private static final Charset EBCDIC_CS    = Charset.forName("IBM-1047");
    private static final byte    EBCDIC_SPACE = 0x40;
    private static final int     ZONE_DIGIT   = 0xF0; // unsigned zone nibble

    private static byte[] encodeEbcdic(EmployeeRecord r) {
        byte[] buf = new byte[EBCDIC_RECORD_LEN];
        Arrays.fill(buf, EBCDIC_SPACE);
        initZoned(buf, E_ANNUAL_SALARY,  L_ANNUAL_SALARY);
        initZoned(buf, E_FED_WITHHELD,   L_FED_WITHHELD);
        initZoned(buf, E_EFFECTIVE_RATE, L_EFFECTIVE_RATE);
        initZoned(buf, E_RETURN_CODE,    L_RETURN_CODE);
        initZoned(buf, E_STATE_WITHHELD, L_STATE_WITHHELD);

        putAlpha (buf, E_EMPLOYEE_ID,    L_EMPLOYEE_ID,    r.getEmployeeId());
        putAlpha (buf, E_LAST_NAME,      L_LAST_NAME,      r.getLastName());
        putAlpha (buf, E_FIRST_NAME,     L_FIRST_NAME,     r.getFirstName());
        putAlpha (buf, E_DEPARTMENT,     L_DEPARTMENT,     r.getDepartment());
        putChar  (buf, E_FILING_STATUS,                    r.getFilingStatus());
        putZoned (buf, E_ANNUAL_SALARY,  L_ANNUAL_SALARY,  2, r.getAnnualSalary());
        putZoned (buf, E_FED_WITHHELD,   L_FED_WITHHELD,   2, r.getFedWithholding());
        putZoned (buf, E_EFFECTIVE_RATE, L_EFFECTIVE_RATE, 5, r.getEffectiveRate());
        putZonedI(buf, E_RETURN_CODE,    L_RETURN_CODE,       r.getCalcReturnCode());
        putAlpha (buf, E_LAST_UPDATED,   L_LAST_UPDATED,   r.getLastUpdated());
        putAlpha (buf, E_STATE_CODE,     L_STATE_CODE,     r.getStateCode());
        putZoned (buf, E_STATE_WITHHELD, L_STATE_WITHHELD, 2, r.getStateWithholding());
        return buf;
    }

    private static EmployeeRecord decodeEbcdic(byte[] src) {
        if (src.length < EBCDIC_RECORD_LEN) {
            throw new IllegalArgumentException(
                "Buffer too short: expected " + EBCDIC_RECORD_LEN + ", got " + src.length);
        }
        EmployeeRecord r = new EmployeeRecord();
        r.setEmployeeId    (getAlpha (src, E_EMPLOYEE_ID,   L_EMPLOYEE_ID));
        r.setLastName      (getAlpha (src, E_LAST_NAME,     L_LAST_NAME));
        r.setFirstName     (getAlpha (src, E_FIRST_NAME,    L_FIRST_NAME));
        r.setDepartment    (getAlpha (src, E_DEPARTMENT,    L_DEPARTMENT));
        r.setFilingStatus  (getChar  (src, E_FILING_STATUS));
        r.setAnnualSalary  (getZoned (src, E_ANNUAL_SALARY,  L_ANNUAL_SALARY,  2));
        r.setFedWithholding(getZoned (src, E_FED_WITHHELD,   L_FED_WITHHELD,   2));
        r.setEffectiveRate (getZoned (src, E_EFFECTIVE_RATE, L_EFFECTIVE_RATE, 5));
        r.setCalcReturnCode  (getZonedI(src, E_RETURN_CODE,    L_RETURN_CODE));
        r.setLastUpdated     (getAlpha (src, E_LAST_UPDATED,   L_LAST_UPDATED));
        r.setStateCode       (getAlpha (src, E_STATE_CODE,     L_STATE_CODE));
        r.setStateWithholding(getZoned (src, E_STATE_WITHHELD, L_STATE_WITHHELD, 2));
        return r;
    }

    // --- Low-level EBCDIC field converters ---

    private static String getAlpha(byte[] buf, int offset, int length) {
        String raw = new String(buf, offset, length, EBCDIC_CS);
        int end = raw.length();
        while (end > 0 && raw.charAt(end - 1) == ' ') end--;
        return raw.substring(0, end);
    }

    private static void putAlpha(byte[] buf, int offset, int length, String value) {
        Arrays.fill(buf, offset, offset + length, EBCDIC_SPACE);
        if (value != null && !value.isEmpty()) {
            byte[] encoded = value.getBytes(EBCDIC_CS);
            System.arraycopy(encoded, 0, buf, offset, Math.min(encoded.length, length));
        }
    }

    private static char getChar(byte[] buf, int offset) {
        return new String(buf, offset, 1, EBCDIC_CS).charAt(0);
    }

    private static void putChar(byte[] buf, int offset, char value) {
        byte[] encoded = String.valueOf(value).getBytes(EBCDIC_CS);
        buf[offset] = (encoded.length > 0) ? encoded[0] : EBCDIC_SPACE;
    }

    /**
     * Reads an unsigned EBCDIC zoned decimal field.
     * Each byte: high nibble = zone (0xF), low nibble = digit (0–9).
     * Scale is applied as an implied decimal point.
     */
    private static BigDecimal getZoned(byte[] buf, int offset, int length, int scale) {
        StringBuilder digits = new StringBuilder(length);
        for (int i = 0; i < length; i++) digits.append((char) ('0' + (buf[offset + i] & 0x0F)));
        return new BigDecimal(digits.toString()).movePointLeft(scale);
    }

    /** Writes a BigDecimal as an unsigned EBCDIC zoned decimal field. */
    private static void putZoned(byte[] buf, int offset, int length, int scale, BigDecimal value) {
        BigDecimal v = (value == null) ? BigDecimal.ZERO : value.abs();
        long intVal  = v.movePointRight(scale).setScale(0, RoundingMode.HALF_UP).longValue();
        String digits = String.format("%0" + length + "d", intVal);
        for (int i = 0; i < length; i++) buf[offset + i] = (byte) (ZONE_DIGIT | (digits.charAt(i) - '0'));
    }

    /** Reads an unsigned EBCDIC zoned decimal field as a plain int. */
    private static int getZonedI(byte[] buf, int offset, int length) {
        int result = 0;
        for (int i = 0; i < length; i++) result = result * 10 + (buf[offset + i] & 0x0F);
        return result;
    }

    /** Writes a non-negative int as an unsigned EBCDIC zoned decimal field. */
    private static void putZonedI(byte[] buf, int offset, int length, int value) {
        String digits = String.format("%0" + length + "d", Math.max(0, value));
        for (int i = 0; i < length; i++) buf[offset + i] = (byte) (ZONE_DIGIT | (digits.charAt(i) - '0'));
    }

    /** Initialises a numeric field to EBCDIC zeroes (0xF0 per byte). */
    private static void initZoned(byte[] buf, int offset, int length) {
        Arrays.fill(buf, offset, offset + length, (byte) ZONE_DIGIT);
    }
}
