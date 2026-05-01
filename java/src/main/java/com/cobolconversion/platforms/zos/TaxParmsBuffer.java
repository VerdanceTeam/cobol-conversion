package com.cobolconversion.platforms.zos;

import com.cobolconversion.model.TaxParms;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.util.Arrays;

/**
 * IBM Record Generator-style byte-buffer accessor for TAXPARMS.cpy.
 *
 * Wraps a 30-byte EBCDIC buffer representing the TAX-PARMS linkage section
 * block passed between EMPTAXPR and FEDTAXCA on z/OS.
 *
 * On z/OS the block is typically passed by reference through the LINKAGE
 * SECTION (CALL statement) — the buffer here is its in-memory EBCDIC image.
 * This class is also useful for CICS COMMAREA scenarios where the parameter
 * block is transmitted as raw EBCDIC bytes.
 *
 * TAXPARMS.cpy field layout (TAX-PARMS, 30 bytes)
 * ------------------------------------------------
 *   Offset  Length  COBOL name          COBOL type
 *        0      11  TP-ANNUAL-SALARY    PIC 9(9)V99   (scale 2)
 *       11       1  TP-FILING-STATUS    PIC X
 *       12      11  TP-WITHHOLDING      PIC 9(9)V99   (scale 2)
 *       23       5  TP-EFFECTIVE-RATE   PIC V9(5)     (scale 5, all fractional)
 *       28       2  TP-RETURN-CODE      PIC 9(2)
 *
 * See {@link com.cobolconversion.model.EmployeeRecord#recordCodec(
 * com.cobolconversion.model.RecordFormat)} for the inline-codec equivalent
 * on the EmployeeRecord model.
 */
public class TaxParmsBuffer {

    // -------------------------------------------------------------------------
    // Record geometry
    // -------------------------------------------------------------------------

    public static final int RECORD_LENGTH = 30;

    private static final int OFF_ANNUAL_SALARY  =  0;
    private static final int OFF_FILING_STATUS  = 11;
    private static final int OFF_WITHHOLDING    = 12;
    private static final int OFF_EFFECTIVE_RATE = 23;
    private static final int OFF_RETURN_CODE    = 28;

    private static final int LEN_ANNUAL_SALARY  = 11;
    private static final int LEN_FILING_STATUS  =  1;
    private static final int LEN_WITHHOLDING    = 11;
    private static final int LEN_EFFECTIVE_RATE =  5;
    private static final int LEN_RETURN_CODE    =  2;

    private static final int SCALE_ANNUAL_SALARY  = 2;
    private static final int SCALE_WITHHOLDING    = 2;
    private static final int SCALE_EFFECTIVE_RATE = 5;

    // -------------------------------------------------------------------------
    // EBCDIC encoding
    // -------------------------------------------------------------------------

    private static final Charset EBCDIC_CHARSET = Charset.forName("IBM-1047");
    private static final byte EBCDIC_SPACE = 0x40;
    private static final int  ZONE_UNSIGNED = 0xF0;

    // -------------------------------------------------------------------------
    // Internal state
    // -------------------------------------------------------------------------

    private final byte[] buffer;

    // -------------------------------------------------------------------------
    // Constructors
    // -------------------------------------------------------------------------

    /**
     * Creates an empty TAX-PARMS buffer.
     * Numeric fields are initialised to EBCDIC zeroes; the filing status byte
     * to EBCDIC space.
     */
    public TaxParmsBuffer() {
        this.buffer = new byte[RECORD_LENGTH];
        Arrays.fill(this.buffer, EBCDIC_SPACE);
        initZonedDecimal(OFF_ANNUAL_SALARY,  LEN_ANNUAL_SALARY);
        initZonedDecimal(OFF_WITHHOLDING,    LEN_WITHHOLDING);
        initZonedDecimal(OFF_EFFECTIVE_RATE, LEN_EFFECTIVE_RATE);
        initZonedDecimal(OFF_RETURN_CODE,    LEN_RETURN_CODE);
    }

    /**
     * Creates a TAX-PARMS buffer from an existing EBCDIC byte array.
     * The array must be at least {@link #RECORD_LENGTH} bytes long.
     */
    public TaxParmsBuffer(byte[] src) {
        if (src.length < RECORD_LENGTH) {
            throw new IllegalArgumentException(
                "Buffer too short: expected " + RECORD_LENGTH + ", got " + src.length);
        }
        this.buffer = Arrays.copyOf(src, RECORD_LENGTH);
    }

    // -------------------------------------------------------------------------
    // Raw buffer access
    // -------------------------------------------------------------------------

    /** Returns a copy of the internal EBCDIC byte buffer. */
    public byte[] getByteBuffer() {
        return Arrays.copyOf(buffer, RECORD_LENGTH);
    }

    // -------------------------------------------------------------------------
    // Field getters
    // -------------------------------------------------------------------------

    /** TP-ANNUAL-SALARY  PIC 9(9)V99  — input */
    public BigDecimal getTpAnnualSalary()   { return getZonedDecimal(OFF_ANNUAL_SALARY,  LEN_ANNUAL_SALARY,  SCALE_ANNUAL_SALARY); }
    /** TP-FILING-STATUS  PIC X          — input  ('S','M','P','H') */
    public char       getTpFilingStatus()   { return getChar(OFF_FILING_STATUS); }
    /** TP-WITHHOLDING    PIC 9(9)V99  — output */
    public BigDecimal getTpWithholding()    { return getZonedDecimal(OFF_WITHHOLDING,    LEN_WITHHOLDING,    SCALE_WITHHOLDING); }
    /** TP-EFFECTIVE-RATE PIC V9(5)    — output */
    public BigDecimal getTpEffectiveRate()  { return getZonedDecimal(OFF_EFFECTIVE_RATE, LEN_EFFECTIVE_RATE, SCALE_EFFECTIVE_RATE); }
    /** TP-RETURN-CODE    PIC 9(2)     — output  (0=OK, 1=bad salary, 2=bad status) */
    public int        getTpReturnCode()     { return getZonedInt(OFF_RETURN_CODE, LEN_RETURN_CODE); }

    // -------------------------------------------------------------------------
    // Field setters
    // -------------------------------------------------------------------------

    /** TP-ANNUAL-SALARY  PIC 9(9)V99 */
    public void setTpAnnualSalary(BigDecimal v)  { setZonedDecimal(OFF_ANNUAL_SALARY,  LEN_ANNUAL_SALARY,  SCALE_ANNUAL_SALARY,  v); }
    /** TP-FILING-STATUS  PIC X */
    public void setTpFilingStatus(char v)        { setChar(OFF_FILING_STATUS, v); }
    /** TP-WITHHOLDING    PIC 9(9)V99 */
    public void setTpWithholding(BigDecimal v)   { setZonedDecimal(OFF_WITHHOLDING,    LEN_WITHHOLDING,    SCALE_WITHHOLDING,    v); }
    /** TP-EFFECTIVE-RATE PIC V9(5) */
    public void setTpEffectiveRate(BigDecimal v) { setZonedDecimal(OFF_EFFECTIVE_RATE, LEN_EFFECTIVE_RATE, SCALE_EFFECTIVE_RATE, v); }
    /** TP-RETURN-CODE    PIC 9(2) */
    public void setTpReturnCode(int v)           { setZonedInt(OFF_RETURN_CODE, LEN_RETURN_CODE, v); }

    // -------------------------------------------------------------------------
    // Model bridge
    // -------------------------------------------------------------------------

    /**
     * Returns a populated {@link TaxParms} decoded from this buffer.
     */
    public TaxParms toModel() {
        TaxParms p = new TaxParms();
        p.setAnnualSalary(getTpAnnualSalary());
        p.setFilingStatus(getTpFilingStatus());
        p.setWithholding(getTpWithholding());
        p.setEffectiveRate(getTpEffectiveRate());
        p.setReturnCode(getTpReturnCode());
        return p;
    }

    /**
     * Populates this buffer from a {@link TaxParms} model object.
     *
     * @param p the source model (not modified)
     * @return this buffer (for chaining)
     */
    public TaxParmsBuffer fromModel(TaxParms p) {
        setTpAnnualSalary(p.getAnnualSalary());
        setTpFilingStatus(p.getFilingStatus());
        setTpWithholding(p.getWithholding());
        setTpEffectiveRate(p.getEffectiveRate());
        setTpReturnCode(p.getReturnCode());
        return this;
    }

    // -------------------------------------------------------------------------
    // Low-level field converters
    // -------------------------------------------------------------------------

    private char getChar(int offset) {
        return new String(buffer, offset, 1, EBCDIC_CHARSET).charAt(0);
    }

    private void setChar(int offset, char value) {
        byte[] encoded = String.valueOf(value).getBytes(EBCDIC_CHARSET);
        buffer[offset] = encoded.length > 0 ? encoded[0] : EBCDIC_SPACE;
    }

    private BigDecimal getZonedDecimal(int offset, int length, int scale) {
        StringBuilder digits = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            digits.append((char) ('0' + (buffer[offset + i] & 0x0F)));
        }
        return new BigDecimal(digits.toString()).movePointLeft(scale);
    }

    private int getZonedInt(int offset, int length) {
        int result = 0;
        for (int i = 0; i < length; i++) {
            result = result * 10 + (buffer[offset + i] & 0x0F);
        }
        return result;
    }

    private void setZonedDecimal(int offset, int length, int scale, BigDecimal value) {
        BigDecimal v = (value == null) ? BigDecimal.ZERO : value.abs();
        long intVal = v.movePointRight(scale)
                       .setScale(0, RoundingMode.HALF_UP)
                       .longValue();
        String digits = String.format("%0" + length + "d", intVal);
        for (int i = 0; i < length; i++) {
            buffer[offset + i] = (byte) (ZONE_UNSIGNED | (digits.charAt(i) - '0'));
        }
    }

    private void setZonedInt(int offset, int length, int value) {
        String digits = String.format("%0" + length + "d", Math.max(0, value));
        for (int i = 0; i < length; i++) {
            buffer[offset + i] = (byte) (ZONE_UNSIGNED | (digits.charAt(i) - '0'));
        }
    }

    private void initZonedDecimal(int offset, int length) {
        Arrays.fill(buffer, offset, offset + length, (byte) ZONE_UNSIGNED);
    }
}
