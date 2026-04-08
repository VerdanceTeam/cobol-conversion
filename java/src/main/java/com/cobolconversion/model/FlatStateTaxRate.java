package com.cobolconversion.model;

import com.cobolconversion.interfaces.codecs.BinaryCodec;
import com.cobolconversion.platforms.file.StreamKeyedStore;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Flat-rate implementation of {@link StateTaxRate}.
 *
 * Applies a single percentage to the entire annual salary with no brackets.
 * Sufficient for states with a flat income tax (e.g. Illinois) and for
 * states with no income tax (rate = 0).
 *
 * For graduated bracket states, a separate implementation would hold a
 * bracket table and apply marginal rates the same way FederalTaxCalculator does.
 *
 * z/OS binary record layout (7 bytes, IBM-1047 EBCDIC):
 *   Offset 0–1  STATE-CODE  PIC X(2)   two-letter state abbreviation
 *   Offset 2–6  STATE-RATE  PIC V9(5)  flat rate (e.g. 09300 = 0.09300)
 *
 * Obtain the codec for z/OS fixed-format file access via {@link #binaryCodec()}.
 */
public class FlatStateTaxRate implements StateTaxRate {

    // -------------------------------------------------------------------------
    // z/OS EBCDIC binary record geometry
    // -------------------------------------------------------------------------

    private static final int     RECORD_LEN  = 7;
    private static final int     E_CODE      = 0;   // PIC X(2)
    private static final int     L_CODE      = 2;
    private static final int     E_RATE      = 2;   // PIC V9(5), scale 5
    private static final int     L_RATE      = 5;
    private static final Charset EBCDIC_CS   = Charset.forName("IBM-1047");
    private static final byte    EBCDIC_SPACE = 0x40;
    private static final int     ZONE_DIGIT  = 0xF0;

    // -------------------------------------------------------------------------
    // Fields
    // -------------------------------------------------------------------------

    private final String     stateCode;
    private final BigDecimal rate;

    public FlatStateTaxRate(String stateCode, BigDecimal rate) {
        this.stateCode = stateCode;
        this.rate      = rate;
    }

    // -------------------------------------------------------------------------
    // StateTaxRate interface
    // -------------------------------------------------------------------------

    @Override
    public String getStateCode() { return stateCode; }

    @Override
    public BigDecimal computeWithholding(BigDecimal annualSalary) {
        if (annualSalary == null) return BigDecimal.ZERO;
        return annualSalary.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    // -------------------------------------------------------------------------
    // z/OS EBCDIC binary codec — used by positionalFormat()
    // -------------------------------------------------------------------------

    /**
     * Returns a {@link BinaryCodec} for the 7-byte EBCDIC fixed-format record.
     * Used by {@link #positionalFormat()} to decode z/OS fixed-format datasets.
     */
    public static BinaryCodec<StateTaxRate> binaryCodec() {
        return new BinaryCodec<StateTaxRate>() {
            @Override public int recordLength() { return RECORD_LEN; }

            @Override
            public StateTaxRate decode(byte[] buf) {
                String code = getAlpha(buf, E_CODE, L_CODE);
                BigDecimal rate = getZoned(buf, E_RATE, L_RATE, 5);
                return new FlatStateTaxRate(code, rate);
            }

            @Override
            public byte[] encode(StateTaxRate r) {
                byte[] buf = new byte[RECORD_LEN];
                java.util.Arrays.fill(buf, EBCDIC_SPACE);
                initZoned(buf, E_RATE, L_RATE);
                putAlpha(buf, E_CODE, L_CODE, r.getStateCode());
                // Rate is not directly accessible via the interface; cast if needed.
                // Encoding is used for test data generation only, not in production reads.
                if (r instanceof FlatStateTaxRate) {
                    putZoned(buf, E_RATE, L_RATE, 5, ((FlatStateTaxRate) r).rate);
                }
                return buf;
            }
        };
    }

    // -------------------------------------------------------------------------
    // StreamKeyedStore format factories
    // -------------------------------------------------------------------------

    /**
     * Returns a {@link StreamKeyedStore.Format} that reads tab-separated records:
     *   stateCode [TAB] rate
     * e.g. "CA\t0.09300"
     * Used by {@link com.cobolconversion.platforms.unix.UnixPlatformFactory}.
     */
    public static StreamKeyedStore.Format<StateTaxRate> tsvFormat() {
        return in -> {
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            return () -> {
                String line;
                do {
                    line = br.readLine();
                    if (line == null) return null;
                } while (line.isEmpty() || line.charAt(0) == '#');
                String[] fields = line.split("\t", -1);
                String code = fields[0].trim();
                BigDecimal rate = new BigDecimal(fields[1].trim());
                return new FlatStateTaxRate(code, rate);
            };
        };
    }

    /**
     * Returns a {@link StreamKeyedStore.Format} that reads 7-byte EBCDIC fixed-format records:
     *   Offset 0–1  STATE-CODE  PIC X(2)
     *   Offset 2–6  STATE-RATE  PIC V9(5)
     * Used by {@link com.cobolconversion.platforms.zos.ZosPlatformFactory}.
     */
    public static StreamKeyedStore.Format<StateTaxRate> positionalFormat() {
        BinaryCodec<StateTaxRate> codec = binaryCodec();
        return in -> {
            byte[] buf = new byte[RECORD_LEN];
            return () -> {
                int total = 0;
                while (total < buf.length) {
                    int n = in.read(buf, total, buf.length - total);
                    if (n < 0) break;
                    total += n;
                }
                return total == RECORD_LEN ? codec.decode(buf) : null;
            };
        };
    }

    // -------------------------------------------------------------------------
    // Low-level EBCDIC helpers (same conventions as EmployeeRecord)
    // -------------------------------------------------------------------------

    private static String getAlpha(byte[] buf, int offset, int length) {
        String raw = new String(buf, offset, length, EBCDIC_CS);
        int end = raw.length();
        while (end > 0 && raw.charAt(end - 1) == ' ') end--;
        return raw.substring(0, end);
    }

    private static void putAlpha(byte[] buf, int offset, int length, String value) {
        java.util.Arrays.fill(buf, offset, offset + length, EBCDIC_SPACE);
        if (value != null && !value.isEmpty()) {
            byte[] encoded = value.getBytes(EBCDIC_CS);
            System.arraycopy(encoded, 0, buf, offset, Math.min(encoded.length, length));
        }
    }

    private static BigDecimal getZoned(byte[] buf, int offset, int length, int scale) {
        StringBuilder digits = new StringBuilder(length);
        for (int i = 0; i < length; i++) digits.append((char) ('0' + (buf[offset + i] & 0x0F)));
        return new BigDecimal(digits.toString()).movePointLeft(scale);
    }

    private static void putZoned(byte[] buf, int offset, int length, int scale, BigDecimal value) {
        BigDecimal v = (value == null) ? BigDecimal.ZERO : value.abs();
        long intVal = v.movePointRight(scale).setScale(0, RoundingMode.HALF_UP).longValue();
        String digits = String.format("%0" + length + "d", intVal);
        for (int i = 0; i < length; i++)
            buf[offset + i] = (byte) (ZONE_DIGIT | (digits.charAt(i) - '0'));
    }

    private static void initZoned(byte[] buf, int offset, int length) {
        java.util.Arrays.fill(buf, offset, offset + length, (byte) ZONE_DIGIT);
    }
}
