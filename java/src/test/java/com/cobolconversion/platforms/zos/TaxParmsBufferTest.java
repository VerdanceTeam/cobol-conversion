package com.cobolconversion.platforms.zos;

import com.cobolconversion.model.TaxParms;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Round-trip tests for the 30-byte EBCDIC TAX-PARMS buffer used as the
 * LINKAGE SECTION image between EMPTAXPR and FEDTAXCA on z/OS.
 */
class TaxParmsBufferTest {

    @Test
    void bufferLengthIs30() {
        assertEquals(30, TaxParmsBuffer.RECORD_LENGTH);
        assertEquals(30, new TaxParmsBuffer().getByteBuffer().length);
    }

    @Test
    void fieldSettersAndGetters_roundTrip() {
        TaxParmsBuffer buf = new TaxParmsBuffer();
        buf.setTpAnnualSalary(new BigDecimal("75000.00"));
        buf.setTpFilingStatus('S');
        buf.setTpWithholding(new BigDecimal("11414.00"));
        buf.setTpEffectiveRate(new BigDecimal("0.15219"));
        buf.setTpReturnCode(0);

        assertEquals(0, buf.getTpAnnualSalary() .compareTo(new BigDecimal("75000.00")));
        assertEquals('S', buf.getTpFilingStatus());
        assertEquals(0, buf.getTpWithholding()  .compareTo(new BigDecimal("11414.00")));
        assertEquals(0, buf.getTpEffectiveRate().compareTo(new BigDecimal("0.15219")));
        assertEquals(0, buf.getTpReturnCode());
    }

    @Test
    void modelBridge_roundTripThroughBytes() {
        TaxParms input = new TaxParms();
        input.setAnnualSalary(new BigDecimal("125000.00"));
        input.setFilingStatus('M');
        input.setWithholding(new BigDecimal("22847.50"));
        input.setEffectiveRate(new BigDecimal("0.18278"));
        input.setReturnCode(0);

        byte[] bytes = new TaxParmsBuffer().fromModel(input).getByteBuffer();
        TaxParms output = new TaxParmsBuffer(bytes).toModel();

        assertEquals(0, input.getAnnualSalary().compareTo(output.getAnnualSalary()));
        assertEquals(input.getFilingStatus(),   output.getFilingStatus());
        assertEquals(0, input.getWithholding().compareTo(output.getWithholding()));
        assertEquals(0, input.getEffectiveRate().compareTo(output.getEffectiveRate()));
        assertEquals(input.getReturnCode(),     output.getReturnCode());
    }

    @Test
    void zonedDecimalBytesHaveFZoneNibble() {
        TaxParmsBuffer buf = new TaxParmsBuffer();
        buf.setTpAnnualSalary(new BigDecimal("75000.00"));
        byte[] bytes = buf.getByteBuffer();
        // Annual salary occupies offsets 0..10 (11 bytes)
        for (int i = 0; i < 11; i++) {
            assertEquals(0xF, (bytes[i] & 0xF0) >> 4,
                "offset " + i + " of zoned-decimal field lost its zone nibble");
        }
    }

    @Test
    void constructor_rejectsBufferShorterThanRecordLength() {
        assertThrows(IllegalArgumentException.class, () -> new TaxParmsBuffer(new byte[10]));
    }

    @Test
    void getByteBuffer_returnsDefensiveCopy() {
        TaxParmsBuffer buf = new TaxParmsBuffer();
        buf.setTpReturnCode(7);
        byte[] copy = buf.getByteBuffer();
        copy[0] = 0x00;  // mutating the copy must not affect the buffer
        assertEquals(7, buf.getTpReturnCode());
    }
}
