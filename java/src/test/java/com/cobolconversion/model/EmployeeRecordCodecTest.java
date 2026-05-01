package com.cobolconversion.model;

import com.cobolconversion.interfaces.codecs.RecordCodec;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Round-trip tests for EmployeeRecord's record codecs.
 *
 * Covers the codec boundary that parallel testing against COBOL output
 * depends on — a silent encoding bug here would produce byte-identical-but-
 * semantically-wrong records that could evade SUPERC if the COBOL driver
 * is rerun from the Java output.
 */
class EmployeeRecordCodecTest {

    private static final Charset EBCDIC = Charset.forName("IBM-1047");

    private static EmployeeRecord sample() {
        EmployeeRecord r = new EmployeeRecord();
        r.setEmployeeId("000000001");
        r.setLastName("SMITH");
        r.setFirstName("ALICE");
        r.setDepartment("ENGINEER");
        r.setFilingStatus('S');
        r.setAnnualSalary     (new BigDecimal("75000.00"));
        r.setFedWithholding   (new BigDecimal("11414.00"));
        r.setEffectiveRate    (new BigDecimal("0.15219"));
        r.setCalcReturnCode(0);
        r.setLastUpdated("20260105");
        r.setStateCode("CA");
        r.setStateWithholding (new BigDecimal("6975.00"));
        return r;
    }

    private static void assertFieldsEqual(EmployeeRecord a, EmployeeRecord b) {
        assertEquals(a.getEmployeeId(),     b.getEmployeeId());
        assertEquals(a.getLastName(),       b.getLastName());
        assertEquals(a.getFirstName(),      b.getFirstName());
        assertEquals(a.getDepartment(),     b.getDepartment());
        assertEquals(a.getFilingStatus(),   b.getFilingStatus());
        assertEquals(0, a.getAnnualSalary()    .compareTo(b.getAnnualSalary()));
        assertEquals(0, a.getFedWithholding()  .compareTo(b.getFedWithholding()));
        assertEquals(0, a.getEffectiveRate()   .compareTo(b.getEffectiveRate()));
        assertEquals(a.getCalcReturnCode(),      b.getCalcReturnCode());
        assertEquals(a.getLastUpdated(),         b.getLastUpdated());
        assertEquals(a.getStateCode(),           b.getStateCode());
        assertEquals(0, a.getStateWithholding().compareTo(b.getStateWithholding()));
    }

    private static byte[] encode(RecordCodec<EmployeeRecord> codec, EmployeeRecord r) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        codec.encode(r, out);
        return out.toByteArray();
    }

    private static EmployeeRecord decode(RecordCodec<EmployeeRecord> codec, byte[] bytes) throws Exception {
        return codec.decode(new ByteArrayInputStream(bytes));
    }

    // -------------------------------------------------------------------------
    // COBOL_FIXED — ASCII (Unix LINE SEQUENTIAL)
    // -------------------------------------------------------------------------

    @Test
    void cobolFixed_ascii_roundTrip() throws Exception {
        RecordCodec<EmployeeRecord> codec =
            EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, StandardCharsets.US_ASCII);
        byte[] bytes = encode(codec, sample());
        // ASCII LINE SEQUENTIAL: trailing blanks stripped, plus a single LF terminator.
        assertEquals((byte) '\n', bytes[bytes.length - 1]);
        assertFieldsEqual(sample(), decode(codec, bytes));
    }

    @Test
    void cobolFixed_ascii_fieldPositions() throws Exception {
        RecordCodec<EmployeeRecord> codec =
            EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, StandardCharsets.US_ASCII);
        byte[] bytes = encode(codec, sample());
        // Strip the trailing LF (and any stripped trailing blanks would have been on the right).
        String line = new String(bytes, 0, bytes.length - 1, StandardCharsets.US_ASCII);
        // Field positions per the EMPREC.cpy layout
        assertEquals("000000001",   line.substring(0,   9));
        assertTrue(line.substring(9, 34).startsWith("SMITH"));
        assertEquals('S',           line.charAt(64));
        assertEquals("00007500000", line.substring(65,  76));  // 75000.00 scale 2, width 11
        assertEquals("00001141400", line.substring(76,  87));  // 11414.00
        assertEquals("15219",       line.substring(87,  92));  // 0.15219 scale 5, width 5
        assertEquals("00",          line.substring(92,  94));
        assertEquals("20260105",    line.substring(94, 102));
        assertEquals("CA",          line.substring(102,104));
        assertEquals("00000697500", line.substring(104,115));  // 6975.00
    }

    @Test
    void cobolFixed_ascii_parseTolerantOfStrippedTrailingSpaces() throws Exception {
        RecordCodec<EmployeeRecord> codec =
            EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, StandardCharsets.US_ASCII);
        // Encode (which strips trailing blanks) then decode — round-trips correctly
        // even though the on-wire line is shorter than 201 chars.
        byte[] bytes = encode(codec, sample());
        assertTrue(bytes.length < 202, "trailing blanks should have been stripped");
        assertFieldsEqual(sample(), decode(codec, bytes));
    }

    // -------------------------------------------------------------------------
    // COBOL_FIXED — EBCDIC (z/OS RECFM=F)
    // -------------------------------------------------------------------------

    @Test
    void cobolFixed_ebcdic_roundTrip() throws Exception {
        RecordCodec<EmployeeRecord> codec = EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED);
        byte[] bytes = encode(codec, sample());
        assertEquals(201, bytes.length, "EBCDIC RECFM=F: exactly 201 bytes, no separator");
        assertFieldsEqual(sample(), decode(codec, bytes));
    }

    @Test
    void cobolFixed_ebcdic_zonedDecimalHighNibbleIsF() throws Exception {
        RecordCodec<EmployeeRecord> codec = EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED);
        byte[] bytes = encode(codec, sample());
        // Annual salary starts at offset 65, 11 bytes of zoned decimal.
        // Every byte must have high nibble 0xF — that's the EBCDIC zone digit
        // (which falls out automatically when ASCII '0'..'9' is encoded via IBM-1047).
        for (int i = 65; i < 65 + 11; i++) {
            int hi = (bytes[i] & 0xF0) >> 4;
            assertEquals(0xF, hi, "zoned-decimal byte at offset " + i + " lost its zone nibble");
        }
    }

    @Test
    void cobolFixed_ebcdic_explicitCharsetEqualsDefault() throws Exception {
        // Passing IBM-1047 explicitly should produce identical bytes to the default.
        RecordCodec<EmployeeRecord> defaulted = EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED);
        RecordCodec<EmployeeRecord> explicit  = EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, EBCDIC);
        assertArrayEquals(encode(defaulted, sample()), encode(explicit, sample()));
    }

    // -------------------------------------------------------------------------
    // JSON — line-delimited NDJSON, UTF-8
    // -------------------------------------------------------------------------

    @Test
    void json_roundTrip() throws Exception {
        RecordCodec<EmployeeRecord> codec = EmployeeRecord.recordCodec(RecordFormat.JSON);
        byte[] bytes = encode(codec, sample());
        String line = new String(bytes, StandardCharsets.UTF_8);
        assertTrue(line.startsWith("{"));
        assertTrue(line.endsWith("\n"));
        assertEquals(1, line.chars().filter(c -> c == '\n').count(), "NDJSON: single LF terminator");
        assertFieldsEqual(sample(), decode(codec, bytes));
    }

    @Test
    void json_preservesDecimalPrecision() throws Exception {
        RecordCodec<EmployeeRecord> codec = EmployeeRecord.recordCodec(RecordFormat.JSON);
        String line = new String(encode(codec, sample()), StandardCharsets.UTF_8);
        // BigDecimals stored as strings to preserve scale
        assertTrue(line.contains("\"annualSalary\":\"75000.00\""));
        assertTrue(line.contains("\"effectiveRate\":\"0.15219\""));
        // calcReturnCode stored unquoted as integer
        assertTrue(line.contains("\"calcReturnCode\":0"));
    }

    // -------------------------------------------------------------------------
    // COBOL_VARIABLE — explicitly not yet implemented
    // -------------------------------------------------------------------------

    @Test
    void cobolVariable_throwsNotYetImplemented() {
        assertThrows(UnsupportedOperationException.class,
            () -> EmployeeRecord.recordCodec(RecordFormat.COBOL_VARIABLE));
    }
}
