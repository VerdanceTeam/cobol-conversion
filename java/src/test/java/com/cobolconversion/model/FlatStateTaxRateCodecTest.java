package com.cobolconversion.model;

import com.cobolconversion.interfaces.codecs.RecordCodec;
import com.cobolconversion.platforms.file.StreamKeyedStore;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the three serialization paths FlatStateTaxRate exposes:
 * EBCDIC recordCodec, tsvFormat (Unix), and positionalFormat (z/OS).
 */
class FlatStateTaxRateCodecTest {

    private static final Charset EBCDIC = Charset.forName("IBM-1047");

    private static byte[] encode(RecordCodec<StateTaxRate> codec, StateTaxRate r) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        codec.encode(r, out);
        return out.toByteArray();
    }

    private static StateTaxRate decode(RecordCodec<StateTaxRate> codec, byte[] bytes) throws Exception {
        return codec.decode(new ByteArrayInputStream(bytes));
    }

    // -------------------------------------------------------------------------
    // recordCodec (7-byte EBCDIC fixed record, RECFM=F)
    // -------------------------------------------------------------------------

    @Test
    void recordCodec_roundTrip() throws Exception {
        RecordCodec<StateTaxRate> codec = FlatStateTaxRate.recordCodec();

        FlatStateTaxRate original = new FlatStateTaxRate("CA", new BigDecimal("0.09300"));
        byte[] buf = encode(codec, original);
        assertEquals(7, buf.length);

        StateTaxRate decoded = decode(codec, buf);
        assertEquals("CA", decoded.getStateCode());
        // Verify by applying the rate — shields the test from internal storage choices
        assertEquals(0, decoded.computeWithholding(new BigDecimal("100000"))
                               .compareTo(new BigDecimal("9300.00")));
    }

    @Test
    void recordCodec_zeroRateRoundTrip() throws Exception {
        RecordCodec<StateTaxRate> codec = FlatStateTaxRate.recordCodec();
        FlatStateTaxRate zeroRate = new FlatStateTaxRate("TX", BigDecimal.ZERO);
        StateTaxRate decoded = decode(codec, encode(codec, zeroRate));
        assertEquals("TX", decoded.getStateCode());
        assertEquals(0, decoded.computeWithholding(new BigDecimal("100000")).compareTo(BigDecimal.ZERO));
    }

    @Test
    void recordCodec_partialTrailingRecordTreatedAsEof() throws Exception {
        // Only 4 bytes — less than 7-byte record length; should be treated as EOF
        byte[] partial = "CA12".getBytes(EBCDIC);
        RecordCodec<StateTaxRate> codec = FlatStateTaxRate.recordCodec();
        assertNull(decode(codec, partial));
    }

    // -------------------------------------------------------------------------
    // tsvFormat (Unix — ASCII tab-separated)
    // -------------------------------------------------------------------------

    @Test
    void tsvFormat_readsRecordsAndSkipsCommentsAndBlankLines() throws Exception {
        String tsv =
            "# header comment\n" +
            "\n" +
            "CA\t0.09300\n" +
            "IL\t0.04950\n" +
            "TX\t0.00000\n";

        StreamKeyedStore.Format<StateTaxRate> fmt = FlatStateTaxRate.tsvFormat();
        try (InputStream in = new ByteArrayInputStream(tsv.getBytes(StandardCharsets.UTF_8))) {
            StreamKeyedStore.RecordReader<StateTaxRate> reader = fmt.open(in);

            StateTaxRate r1 = reader.readNext();
            assertEquals("CA", r1.getStateCode());
            assertEquals(0, r1.computeWithholding(new BigDecimal("100000"))
                             .compareTo(new BigDecimal("9300.00")));

            StateTaxRate r2 = reader.readNext();
            assertEquals("IL", r2.getStateCode());

            StateTaxRate r3 = reader.readNext();
            assertEquals("TX", r3.getStateCode());

            assertNull(reader.readNext(), "should return null at EOF");
        }
    }

    // -------------------------------------------------------------------------
    // positionalFormat (z/OS — 7-byte EBCDIC fixed records)
    // -------------------------------------------------------------------------

    @Test
    void positionalFormat_readsConsecutiveRecords() throws Exception {
        RecordCodec<StateTaxRate> codec = FlatStateTaxRate.recordCodec();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        codec.encode(new FlatStateTaxRate("CA", new BigDecimal("0.09300")), buf);
        codec.encode(new FlatStateTaxRate("IL", new BigDecimal("0.04950")), buf);

        StreamKeyedStore.Format<StateTaxRate> fmt = FlatStateTaxRate.positionalFormat();
        try (InputStream in = new ByteArrayInputStream(buf.toByteArray())) {
            StreamKeyedStore.RecordReader<StateTaxRate> reader = fmt.open(in);
            assertEquals("CA", reader.readNext().getStateCode());
            assertEquals("IL", reader.readNext().getStateCode());
            assertNull(reader.readNext());
        }
    }

    @Test
    void positionalFormat_partialTrailingRecordTreatedAsEof() throws Exception {
        byte[] partial = "CA12".getBytes(EBCDIC);
        StreamKeyedStore.Format<StateTaxRate> fmt = FlatStateTaxRate.positionalFormat();
        try (InputStream in = new ByteArrayInputStream(partial)) {
            StreamKeyedStore.RecordReader<StateTaxRate> reader = fmt.open(in);
            assertNull(reader.readNext());
        }
    }

    // -------------------------------------------------------------------------
    // Business behavior: computeWithholding
    // -------------------------------------------------------------------------

    @Test
    void computeWithholding_flatRate() {
        FlatStateTaxRate rate = new FlatStateTaxRate("CA", new BigDecimal("0.09300"));
        assertEquals(0, rate.computeWithholding(new BigDecimal("75000"))
                            .compareTo(new BigDecimal("6975.00")));
    }

    @Test
    void computeWithholding_nullSalaryIsZero() {
        FlatStateTaxRate rate = new FlatStateTaxRate("CA", new BigDecimal("0.09300"));
        assertEquals(0, rate.computeWithholding(null).compareTo(BigDecimal.ZERO));
    }
}
