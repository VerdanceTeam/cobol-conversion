package com.cobolconversion.platforms.unix;

import com.cobolconversion.interfaces.stores.IterableStore;
import com.cobolconversion.interfaces.stores.KeyedStore;
import com.cobolconversion.interfaces.stores.ReportWriter;
import com.cobolconversion.model.EmployeeRecord;
import com.cobolconversion.model.StateTaxRate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end smoke test for UnixPlatformFactory against a temp directory.
 * Exercises the full wire-up (factory → store → codec → disk) for each of
 * the three abstract methods the factory implements.
 */
class UnixPlatformFactoryTest {

    @TempDir
    Path tmp;

    private final UnixPlatformFactory factory = new UnixPlatformFactory();

    private static EmployeeRecord sampleEmployee() {
        EmployeeRecord r = new EmployeeRecord();
        r.setEmployeeId("000000001");
        r.setLastName("SMITH");
        r.setFirstName("ALICE");
        r.setDepartment("ENGINEER");
        r.setFilingStatus('S');
        r.setAnnualSalary    (new BigDecimal("75000.00"));
        r.setFedWithholding  (new BigDecimal("11414.00"));
        r.setEffectiveRate   (new BigDecimal("0.15219"));
        r.setCalcReturnCode(0);
        r.setLastUpdated("20260105");
        r.setStateCode("CA");
        r.setStateWithholding(new BigDecimal("6975.00"));
        return r;
    }

    @Test
    void openOutput_thenOpenInput_roundTrip() throws Exception {
        Path file = tmp.resolve("emp.dat");

        try (IterableStore<EmployeeRecord> out = factory.openOutput(file.toString())) {
            out.write(sampleEmployee());
        }

        try (IterableStore<EmployeeRecord> in = factory.openInput(file.toString())) {
            assertTrue(in.hasNext());
            EmployeeRecord r = in.readNext();
            assertEquals("SMITH", r.getLastName());
            assertEquals(0, r.getAnnualSalary().compareTo(new BigDecimal("75000.00")));
            assertFalse(in.hasNext());
        }
    }

    @Test
    void openReport_writesLinesToPath() throws Exception {
        Path file = tmp.resolve("report.txt");

        try (ReportWriter rw = factory.openReport(file.toString())) {
            rw.writeLine("HEADER");
            rw.writeLine("DETAIL 1");
            rw.writeLine("DETAIL 2");
        }

        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(List.of("HEADER", "DETAIL 1", "DETAIL 2"), lines);
    }

    @Test
    void openStateTaxRates_lookupByStateCode() throws Exception {
        Path file = tmp.resolve("rates.tsv");
        Files.write(file, ("CA\t0.09300\nIL\t0.04950\n").getBytes(StandardCharsets.UTF_8));

        try (KeyedStore<StateTaxRate> rates = factory.openStateTaxRates(file.toString())) {
            assertEquals("CA", rates.get("CA").getStateCode());
            assertEquals("IL", rates.get("IL").getStateCode());
            assertNull(rates.get("ZZ"));
        }
    }
}
