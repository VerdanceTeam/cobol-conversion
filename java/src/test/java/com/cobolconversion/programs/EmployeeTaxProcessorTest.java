package com.cobolconversion.programs;

import com.cobolconversion.interfaces.stores.IterableStore;
import com.cobolconversion.interfaces.stores.KeyedStore;
import com.cobolconversion.interfaces.stores.ReportWriter;
import com.cobolconversion.model.EmployeeRecord;
import com.cobolconversion.model.FlatStateTaxRate;
import com.cobolconversion.model.StateTaxRate;
import com.cobolconversion.platforms.PlatformFactory;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for EmployeeTaxProcessor.
 *
 * All I/O is provided by in-memory fakes injected via the PlatformFactory
 * constructor argument — no file system access is required.
 *
 * Expected withholding values are cross-checked against the COBOL run output
 * in cbl/testdata/ (same values verified by FederalTaxCalculatorTest).
 */
class EmployeeTaxProcessorTest {

    // -------------------------------------------------------------------------
    // Happy path — five COBOL sample employees
    // -------------------------------------------------------------------------

    @Test
    void happyPath_countersInReport() throws IOException {
        Fixture f = new Fixture(cobolSampleEmployees());
        f.run();

        String totals = f.getTotalsLine();
        assertTrue(totals.contains("5"), "should report 5 records read");
        assertTrue(totals.contains("0 ERRORS"), "should report 0 errors");
    }

    @Test
    void happyPath_totalsMatchCobolOutput() throws IOException {
        Fixture f = new Fixture(cobolSampleEmployees());
        f.run();

        // From cbl run output: $475,000.00 salary, $83,848.00 withheld
        String totals = f.getTotalsLine();
        assertTrue(totals.contains("$475,000.00"), "total salary should be $475,000.00");
        assertTrue(totals.contains("$83,848.00"),  "total withholding should be $83,848.00");
    }

    @Test
    void happyPath_allFiveRecordsWritten() throws IOException {
        Fixture f = new Fixture(cobolSampleEmployees());
        f.run();
        assertEquals(5, f.writtenRecords().size());
    }

    @Test
    void outputRecordsHaveCalculatedWithholding() throws IOException {
        Fixture f = new Fixture(cobolSampleEmployees());
        f.run();

        // Verify each written record matches the COBOL run output
        assertWithholding(f, "000000001", "11414.00");  // SMITH      $75k
        assertWithholding(f, "000000002", "22847.50");  // JOHNSON   $125k
        assertWithholding(f, "000000003", "5161.50");   // WILLIAMS   $45k
        assertWithholding(f, "000000004", "41063.50");  // BROWN     $200k
        assertWithholding(f, "000000005", "3361.50");   // JONES      $30k
    }

    @Test
    void outputRecordsHaveLastUpdatedSet() throws IOException {
        Fixture f = new Fixture(cobolSampleEmployees());
        f.run();

        for (EmployeeRecord r : f.writtenRecords()) {
            String date = r.getLastUpdated();
            assertNotNull(date, "lastUpdated should be set for " + r.getEmployeeId());
            assertEquals(8, date.length(), "lastUpdated should be YYYYMMDD for " + r.getEmployeeId());
        }
    }

    // -------------------------------------------------------------------------
    // Error handling
    // -------------------------------------------------------------------------

    @Test
    void invalidSalaryIsCountedAsError() throws IOException {
        Fixture f = new Fixture(Collections.singletonList(
            employee("000000099", "INVALID", 'S', "-1.00")));
        f.run();

        String totals = f.getTotalsLine();
        assertTrue(totals.contains("1 ERRORS"), "negative salary should be counted as an error");
    }

    @Test
    void invalidStatusIsCountedAsError() throws IOException {
        Fixture f = new Fixture(Collections.singletonList(
            employee("000000099", "INVALID", 'X', "50000.00")));
        f.run();

        String totals = f.getTotalsLine();
        assertTrue(totals.contains("1 ERRORS"), "invalid filing status should be counted as an error");
    }

    @Test
    void errorRecordIsStillWrittenToOutput() throws IOException {
        // Mirrors COBOL: even records that fail tax calc are written to the output file
        Fixture f = new Fixture(Collections.singletonList(
            employee("000000099", "INVALID", 'S', "-1.00")));
        f.run();

        assertEquals(1, f.writtenRecords().size(), "error record should still be written to output");
    }

    @Test
    void errorRecordIsExcludedFromSalaryTotals() throws IOException {
        // Valid record ($30k) + invalid record (negative salary)
        // Only the valid record's salary should appear in totals
        Fixture f = new Fixture(Arrays.asList(
            employee("000000001", "JONES", 'S', "30000.00"),
            employee("000000002", "INVALID", 'S', "-1.00")));
        f.run();

        String totals = f.getTotalsLine();
        assertTrue(totals.contains("$30,000.00"), "only valid record salary should be totalled");
        assertTrue(totals.contains("1 ERRORS"),   "error count should be 1");
    }

    @Test
    void errorMessageAppearsInReport() throws IOException {
        Fixture f = new Fixture(Collections.singletonList(
            employee("000000099", "INVALID", 'S', "-1.00")));
        f.run();

        boolean hasError = f.reportLines().stream()
            .anyMatch(line -> line.contains("ERROR") && line.contains("000000099"));
        assertTrue(hasError, "report should contain an error line for the failed record");
    }

    // -------------------------------------------------------------------------
    // State tax lookup via KeyedStore
    // -------------------------------------------------------------------------

    @Test
    void stateWithholdingIsCalculatedFromRateStore() throws IOException {
        // CA: $75,000 * 9.3% = $6,975.00
        Fixture f = new Fixture(
            Collections.singletonList(employeeWithState("000000001", "SMITH", 'S', "75000.00", "CA")),
            sampleRates());
        f.run();

        EmployeeRecord written = f.writtenRecords().get(0);
        assertEquals(new BigDecimal("6975.00"), written.getStateWithholding());
    }

    @Test
    void zeroRateStateProducesZeroWithholding() throws IOException {
        // TX: $125,000 * 0% = $0.00
        Fixture f = new Fixture(
            Collections.singletonList(employeeWithState("000000002", "JOHNSON", 'S', "125000.00", "TX")),
            sampleRates());
        f.run();

        assertEquals(new BigDecimal("0.00"), f.writtenRecords().get(0).getStateWithholding());
    }

    @Test
    void allFiveSampleEmployeesStateTotals() throws IOException {
        // CA $75k*9.3%=$6,975.00  TX $125k*0%=$0.00  NY $45k*6.85%=$3,082.50
        // FL $200k*0%=$0.00        IL $30k*4.95%=$1,485.00
        // Total state withholding = $11,542.50
        Fixture f = new Fixture(cobolSampleEmployeesWithStateCodes(), sampleRates());
        f.run();

        String totals = f.getTotalsLine();
        assertTrue(totals.contains("$11,542.50"), "total state withholding should be $11,542.50");
    }

    @Test
    void unknownStateCodeProducesZeroWithholdingAndWarning() throws IOException {
        Fixture f = new Fixture(
            Collections.singletonList(employeeWithState("000000001", "SMITH", 'S', "75000.00", "ZZ")),
            sampleRates());
        f.run();

        assertEquals(0,
            f.writtenRecords().get(0).getStateWithholding().compareTo(BigDecimal.ZERO),
            "unknown state code should yield zero state withholding");

        boolean hasWarn = f.reportLines().stream()
            .anyMatch(l -> l.contains("WARN") && l.contains("ZZ"));
        assertTrue(hasWarn, "report should warn about unknown state code");
    }

    @Test
    void missingStateCodeProducesZeroWithholding() throws IOException {
        // Employee with no stateCode set — no warning, just zero
        Fixture f = new Fixture(
            Collections.singletonList(employee("000000001", "SMITH", 'S', "75000.00")),
            sampleRates());
        f.run();

        assertEquals(0, f.writtenRecords().get(0).getStateWithholding().compareTo(BigDecimal.ZERO));
    }

    @Test
    void emptyStateCodeProducesZeroWithholding() throws IOException {
        // Distinct from null: stateCode is set to "" — code.isEmpty() branch
        Fixture f = new Fixture(
            Collections.singletonList(employeeWithState("000000001", "SMITH", 'S', "75000.00", "")),
            sampleRates());
        f.run();

        assertEquals(0, f.writtenRecords().get(0).getStateWithholding().compareTo(BigDecimal.ZERO));
        // No WARN line for empty code (only unknown codes warn)
        boolean hasWarn = f.reportLines().stream().anyMatch(l -> l.contains("WARN"));
        assertFalse(hasWarn, "empty state code should not produce a warning");
    }

    // -------------------------------------------------------------------------
    // Empty input
    // -------------------------------------------------------------------------

    @Test
    void emptyInputProducesZeroTotals() throws IOException {
        Fixture f = new Fixture(Collections.<EmployeeRecord>emptyList());
        f.run();

        String totals = f.getTotalsLine();
        assertTrue(totals.contains("0 ERRORS"), "should report 0 errors");
        assertTrue(totals.contains("$0.00"),     "totals should be zero with no input");
        assertEquals(0, f.writtenRecords().size());
    }

    // -------------------------------------------------------------------------
    // Report structure
    // -------------------------------------------------------------------------

    @Test
    void reportBeginsWithJobHeader() throws IOException {
        Fixture f = new Fixture(Collections.<EmployeeRecord>emptyList());
        f.run();

        assertFalse(f.reportLines().isEmpty(), "report should not be empty");
        assertTrue(f.reportLines().get(0).contains("EMPTAXPR"),
            "first report line should contain job name");
    }

    @Test
    void reportContainsColumnHeader() throws IOException {
        Fixture f = new Fixture(Collections.<EmployeeRecord>emptyList());
        f.run();

        boolean hasColumnHeader = f.reportLines().stream()
            .anyMatch(line -> line.contains("EMP-ID") && line.contains("FED-TAX") && line.contains("STATE-TAX"));
        assertTrue(hasColumnHeader, "report should contain column header line");
    }

    @Test
    void reportEndsWithTotalsLine() throws IOException {
        Fixture f = new Fixture(cobolSampleEmployees());
        f.run();

        assertNotNull(f.getTotalsLine(), "report should end with a TOTALS line");
        assertTrue(f.getTotalsLine().startsWith("* TOTALS:"));
    }

    // -------------------------------------------------------------------------
    // main() entry point — exercises arg resolution + auto-detected platform
    // -------------------------------------------------------------------------

    @org.junit.jupiter.api.Test
    void main_endToEnd_withProvidedArgs(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) throws Exception {
        java.nio.file.Path inFile     = tmp.resolve("emp.dat");
        java.nio.file.Path outFile    = tmp.resolve("out.dat");
        java.nio.file.Path reportFile = tmp.resolve("report.txt");
        java.nio.file.Path ratesFile  = tmp.resolve("rates.tsv");

        // Write one input record using the Unix codec (matches what UnixPlatformFactory expects)
        com.cobolconversion.interfaces.codecs.RecordCodec<EmployeeRecord> codec =
            EmployeeRecord.recordCodec(com.cobolconversion.model.RecordFormat.COBOL_FIXED,
                                       java.nio.charset.StandardCharsets.US_ASCII);
        try (java.io.OutputStream os = java.nio.file.Files.newOutputStream(inFile)) {
            codec.encode(employeeWithState("000000001", "SMITH", 'S', "75000.00", "CA"), os);
        }
        java.nio.file.Files.write(ratesFile,
            "CA\t0.09300\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        com.cobolconversion.platforms.PlatformFactory.reset();
        try {
            EmployeeTaxProcessor.main(new String[]{
                inFile.toString(), outFile.toString(),
                reportFile.toString(), ratesFile.toString()
            });
        } finally {
            com.cobolconversion.platforms.PlatformFactory.reset();
        }

        assertTrue(java.nio.file.Files.exists(outFile),    "main() should have written output file");
        assertTrue(java.nio.file.Files.exists(reportFile), "main() should have written report file");
        assertTrue(java.nio.file.Files.size(reportFile) > 0, "report should not be empty");
    }

    // -------------------------------------------------------------------------
    // resolve() — private path-resolution helper (args > env var > default)
    // Covered via reflection. Env-var-set scenarios require process-level env
    // manipulation and are intentionally not tested here.
    // -------------------------------------------------------------------------

    private static String invokeResolve(String[] args, int index, String envVar, String defaultPath)
            throws Exception {
        java.lang.reflect.Method m = EmployeeTaxProcessor.class.getDeclaredMethod(
            "resolve", String[].class, int.class, String.class, String.class);
        m.setAccessible(true);
        return (String) m.invoke(null, args, index, envVar, defaultPath);
    }

    /** Env var name guaranteed not to be set in the test JVM. */
    private static final String UNSET_ENV = "EMP_TAX_TEST_NEVER_SET_12345";

    @org.junit.jupiter.api.Test
    void resolve_returnsArgWhenPresent() throws Exception {
        assertEquals("x.dat", invokeResolve(new String[]{"x.dat"}, 0, UNSET_ENV, "default"));
    }

    @org.junit.jupiter.api.Test
    void resolve_fallsThroughWhenArgIsEmpty() throws Exception {
        assertEquals("default", invokeResolve(new String[]{""}, 0, UNSET_ENV, "default"));
    }

    @org.junit.jupiter.api.Test
    void resolve_fallsThroughWhenArgIsNull() throws Exception {
        assertEquals("default", invokeResolve(new String[]{null}, 0, UNSET_ENV, "default"));
    }

    @org.junit.jupiter.api.Test
    void resolve_returnsDefaultWhenArgsTooShort() throws Exception {
        assertEquals("default", invokeResolve(new String[]{}, 0, UNSET_ENV, "default"));
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    /** Returns the five employees from the COBOL sample run (no state codes). */
    private static List<EmployeeRecord> cobolSampleEmployees() {
        return Arrays.asList(
            employee("000000001", "SMITH",    'S', "75000.00"),
            employee("000000002", "JOHNSON",  'S', "125000.00"),
            employee("000000003", "WILLIAMS", 'S', "45000.00"),
            employee("000000004", "BROWN",    'S', "200000.00"),
            employee("000000005", "JONES",    'S', "30000.00")
        );
    }

    /**
     * Returns the five COBOL sample employees with state codes matching
     * the cbl/state_tax_rates.tsv fixture.
     */
    private static List<EmployeeRecord> cobolSampleEmployeesWithStateCodes() {
        return Arrays.asList(
            employeeWithState("000000001", "SMITH",    'S', "75000.00",  "CA"),
            employeeWithState("000000002", "JOHNSON",  'S', "125000.00", "TX"),
            employeeWithState("000000003", "WILLIAMS", 'S', "45000.00",  "NY"),
            employeeWithState("000000004", "BROWN",    'S', "200000.00", "FL"),
            employeeWithState("000000005", "JONES",    'S', "30000.00",  "IL")
        );
    }

    /** State tax rates matching cbl/state_tax_rates.tsv. */
    private static Map<String, StateTaxRate> sampleRates() {
        Map<String, StateTaxRate> m = new HashMap<>();
        m.put("CA", new FlatStateTaxRate("CA", new BigDecimal("0.09300")));
        m.put("TX", new FlatStateTaxRate("TX", new BigDecimal("0.00000")));
        m.put("NY", new FlatStateTaxRate("NY", new BigDecimal("0.06850")));
        m.put("FL", new FlatStateTaxRate("FL", new BigDecimal("0.00000")));
        m.put("IL", new FlatStateTaxRate("IL", new BigDecimal("0.04950")));
        return m;
    }

    private static EmployeeRecord employee(String id, String lastName,
                                           char filingStatus, String salary) {
        EmployeeRecord r = new EmployeeRecord();
        r.setEmployeeId(id);
        r.setLastName(lastName);
        r.setFilingStatus(filingStatus);
        r.setAnnualSalary(new BigDecimal(salary));
        return r;
    }

    private static EmployeeRecord employeeWithState(String id, String lastName,
                                                    char filingStatus, String salary,
                                                    String stateCode) {
        EmployeeRecord r = employee(id, lastName, filingStatus, salary);
        r.setStateCode(stateCode);
        return r;
    }

    private static void assertWithholding(Fixture f, String empId, String expected) {
        EmployeeRecord r = f.writtenRecords().stream()
            .filter(rec -> empId.equals(rec.getEmployeeId()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No written record for " + empId));
        assertEquals(new BigDecimal(expected), r.getFedWithholding(),
            "withholding mismatch for " + empId);
    }

    // =========================================================================
    // Test fixture — wires the processor with in-memory fakes
    // =========================================================================

    private static class Fixture {

        private final List<EmployeeRecord>              inputRecords;
        private final Map<String, StateTaxRate>         rates;
        private final ListIterableStore<EmployeeRecord> outputStore  = new ListIterableStore<>();
        private final ListReportWriter                  reportWriter = new ListReportWriter();

        Fixture(List<EmployeeRecord> inputRecords) {
            this(inputRecords, Collections.<String, StateTaxRate>emptyMap());
        }

        Fixture(List<EmployeeRecord> inputRecords, Map<String, StateTaxRate> rates) {
            this.inputRecords = inputRecords;
            this.rates        = rates;
        }

        void run() throws IOException {
            PlatformFactory factory = new PlatformFactory() {
                @Override
                public IterableStore<EmployeeRecord> openInput(String source) {
                    return new ListIterableStore<>(inputRecords);
                }
                @Override
                public IterableStore<EmployeeRecord> openOutput(String destination) {
                    return outputStore;
                }
                @Override
                public ReportWriter openReport(String destination) {
                    return reportWriter;
                }
                @Override
                public KeyedStore<StateTaxRate> openStateTaxRates(String source) {
                    return KeyedStore.ofMap(rates, StateTaxRate::getStateCode);
                }
            };
            new EmployeeTaxProcessor(factory).process("input", "output", "report", "rates");
        }

        List<EmployeeRecord> writtenRecords() { return outputStore.written; }
        List<String>         reportLines()    { return reportWriter.lines; }

        /** Returns the TOTALS line, or null if none found. */
        String getTotalsLine() {
            for (int i = reportLines().size() - 1; i >= 0; i--) {
                String line = reportLines().get(i);
                if (line.startsWith("* TOTALS:")) return line;
            }
            return null;
        }
    }

    // =========================================================================
    // In-memory fakes
    // =========================================================================

    private static class ListIterableStore<T> implements IterableStore<T> {
        private final List<T> source;
        private int index = 0;
        final List<T> written = new ArrayList<>();

        ListIterableStore()            { this.source = Collections.emptyList(); }
        ListIterableStore(List<T> src) { this.source = src; }

        @Override public boolean hasNext()    { return index < source.size(); }
        @Override public T       readNext()   { return source.get(index++); }
        @Override public void    write(T rec) { written.add(rec); }
        @Override public void    close()      { }
    }

    private static class ListReportWriter implements ReportWriter {
        final List<String> lines = new ArrayList<>();
        @Override public void writeLine(String line) { lines.add(line); }
        @Override public void close()                { }
    }
}
