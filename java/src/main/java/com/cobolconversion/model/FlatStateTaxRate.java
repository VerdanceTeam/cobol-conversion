package com.cobolconversion.model;

import com.cobolconversion.interfaces.codecs.RecordCodec;
import com.cobolconversion.platforms.file.StreamKeyedStore;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Flat-rate implementation of {@link StateTaxRate}.
 *
 * Applies a single percentage to the entire annual salary with no brackets.
 * Sufficient for states with a flat income tax (e.g. Illinois) and for
 * states with no income tax (rate = 0). Graduated bracket states would use
 * a separate implementation behind the same {@link StateTaxRate} interface.
 *
 * z/OS fixed record layout (7 bytes, IBM-1047 EBCDIC):
 *   Offset 0–1  STATE-CODE  PIC X(2)   two-letter state abbreviation
 *   Offset 2–6  STATE-RATE  PIC V9(5)  flat rate (e.g. 09300 = 0.09300)
 *
 * Obtain the codec for that record via {@link #recordCodec()}.
 */
public class FlatStateTaxRate implements StateTaxRate {

    // =========================================================================
    // z/OS fixed record geometry
    // =========================================================================

    private static final int RECORD_LEN = 7;
    private static final int O_CODE     = 0;  private static final int L_CODE = 2;  // PIC X(2)
    private static final int O_RATE     = 2;  private static final int L_RATE = 5;  // PIC V9(5), scale 5

    private static final Charset COBOL_DEFAULT_CHARSET = Charset.forName("IBM-1047");

    // =========================================================================
    // Fields
    // =========================================================================

    private final String     stateCode;
    private final BigDecimal rate;

    public FlatStateTaxRate(String stateCode, BigDecimal rate) {
        this.stateCode = stateCode;
        this.rate      = rate;
    }

    // =========================================================================
    // StateTaxRate
    // =========================================================================

    @Override
    public String getStateCode() { return stateCode; }

    @Override
    public BigDecimal computeWithholding(BigDecimal annualSalary) {
        if (annualSalary == null) return BigDecimal.ZERO;
        return annualSalary.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    // =========================================================================
    // Record codec — 7-byte IBM-1047 EBCDIC fixed record (RECFM=F)
    // =========================================================================

    /** Returns a {@link RecordCodec} for the 7-byte EBCDIC fixed-format record. */
    public static RecordCodec<StateTaxRate> recordCodec() {
        return new RecordCodec<StateTaxRate>() {
            @Override
            public StateTaxRate decode(InputStream in) throws IOException {
                byte[] buf = new byte[RECORD_LEN];
                int total = 0;
                while (total < RECORD_LEN) {
                    int n = in.read(buf, total, RECORD_LEN - total);
                    if (n < 0) break;
                    total += n;
                }
                if (total < RECORD_LEN) return null;
                String s = new String(buf, COBOL_DEFAULT_CHARSET);
                String code = s.substring(O_CODE, O_CODE + L_CODE).trim();
                BigDecimal rate = new BigDecimal(s.substring(O_RATE, O_RATE + L_RATE)).movePointLeft(5);
                return new FlatStateTaxRate(code, rate);
            }

            @Override
            public void encode(StateTaxRate r, OutputStream out) throws IOException {
                StringBuilder sb = new StringBuilder(RECORD_LEN);
                sb.append(String.format("%-" + L_CODE + "s",
                    r.getStateCode() == null ? "" : r.getStateCode()));
                BigDecimal rate = (r instanceof FlatStateTaxRate)
                    ? ((FlatStateTaxRate) r).rate.abs() : BigDecimal.ZERO;
                long intVal = rate.movePointRight(5).setScale(0, RoundingMode.HALF_UP).longValue();
                sb.append(String.format("%0" + L_RATE + "d", intVal));
                out.write(sb.toString().getBytes(COBOL_DEFAULT_CHARSET));
            }
        };
    }

    // =========================================================================
    // StreamKeyedStore.Format factories
    // =========================================================================

    /**
     * Returns a {@link StreamKeyedStore.Format} that reads tab-separated records:
     *   stateCode [TAB] rate         e.g. "CA\t0.09300"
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
     * Returns a {@link StreamKeyedStore.Format} that reads 7-byte EBCDIC fixed
     * records via {@link #recordCodec()}.
     * Used by {@link com.cobolconversion.platforms.zos.ZosPlatformFactory}.
     */
    public static StreamKeyedStore.Format<StateTaxRate> positionalFormat() {
        RecordCodec<StateTaxRate> codec = recordCodec();
        return in -> () -> codec.decode(in);
    }
}
