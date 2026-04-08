package com.cobolconversion.programs;

import com.cobolconversion.interfaces.stores.IterableStore;
import com.cobolconversion.interfaces.stores.KeyedStore;
import com.cobolconversion.interfaces.stores.ReportWriter;
import com.cobolconversion.model.EmployeeRecord;
import com.cobolconversion.model.StateTaxRate;
import com.cobolconversion.model.TaxParms;
import com.cobolconversion.platforms.PlatformFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Java equivalent of EMPTAXPR.cbl.
 *
 * Reads all employee records from a source, computes federal tax withholding
 * for each by calling FederalTaxCalculator, writes the updated records to a
 * destination, and produces a formatted control report.
 *
 * Paragraph mapping:
 *   0000-MAIN                 → process()
 *   1000-INITIALIZE           → initialise within process()
 *   1100-WRITE-REPORT-HEADERS → writeHeaders()
 *   2000-PROCESS-VSAM         → main read loop in process()
 *   2100-CALL-TAX-CALC        → processRecord()
 *   2200-WRITE-OUTPUT         → writer.write() call in process()
 *   2300-WRITE-DETAIL-LINE    → writeDetailLine()
 *   3000-FINALIZE             → writeTotals()
 *   9100-VSAM-OPEN-ERROR      → IOException propagation from openInput()
 *   9400-CALC-ERROR           → error path inside processRecord()
 *
 * I/O is fully delegated to the platform factory, keeping this class
 * free of any platform-specific code.
 */
public class EmployeeTaxProcessor {

    private static final int    REPORT_WIDTH = 148;
    private static final String DASHES       = repeat('-', REPORT_WIDTH);

    private final PlatformFactory  factory;
    private final FederalTaxCalculator calculator;

    // Counters — mirror WS-COUNTERS in EMPTAXPR.cbl
    private int        recordsRead;
    private int        recordsWritten;
    private int        calcErrors;
    private BigDecimal totalSalary;
    private BigDecimal totalWithholding;
    private BigDecimal totalStateWithholding;

    public EmployeeTaxProcessor(PlatformFactory factory) {
        this.factory    = factory;
        this.calculator = new FederalTaxCalculator();
    }

    /**
     * Runs the batch process end-to-end.
     *
     * @param employeesInFile  platform-specific source descriptor (file path, S3 URI, etc.)
     * @param employeesOutFile   platform-specific output descriptor
     * @param reportFile   platform-specific report descriptor
     * @param stateTaxesFile     platform-specific state tax rate table descriptor
     */
    public void process(String employeesInFile, String employeesOutFile,
                        String reportFile,  String stateTaxesFile)
            throws IOException {

        // 1000-INITIALIZE
        recordsRead           = 0;
        recordsWritten        = 0;
        calcErrors            = 0;
        totalSalary           = BigDecimal.ZERO;
        totalWithholding      = BigDecimal.ZERO;
        totalStateWithholding = BigDecimal.ZERO;

        String today = new SimpleDateFormat("yyyyMMdd").format(new Date());

        try (IterableStore<EmployeeRecord> employeesIn  = factory.openInput(employeesInFile);
             IterableStore<EmployeeRecord> employeesOut = factory.openOutput(employeesOutFile);
             ReportWriter                  report       = factory.openReport(reportFile);
             KeyedStore<StateTaxRate>      stateTaxes   = factory.openStateTaxRates(stateTaxesFile)) {

            // 1100-WRITE-REPORT-HEADERS
            writeHeaders(report, today);

            // 2000-PROCESS-VSAM loop
            while (employeesIn.hasNext()) {
                EmployeeRecord record = employeesIn.readNext();
                recordsRead++;

                // 2100-CALL-TAX-CALC
                processFederalTax(record, today, report);

                // 2110-LOOKUP-STATE-TAX
                processStateTax(record, stateTaxes, report);

                // 2200-WRITE-OUTPUT
                employeesOut.write(record);
                recordsWritten++;

                // 2300-WRITE-DETAIL-LINE
                writeDetailLine(report, record);
            }

            // 3000-FINALIZE
            writeTotals(report);
        }
    }

    // -------------------------------------------------------------------------
    // 2100-CALL-TAX-CALC (federal)
    // -------------------------------------------------------------------------

    private void processFederalTax(EmployeeRecord employee, String today, ReportWriter report)
            throws IOException {

        TaxParms taxParms = new TaxParms();
        taxParms.setAnnualSalary(employee.getAnnualSalary());
        taxParms.setFilingStatus(employee.getFilingStatus());

        calculator.calculate(taxParms);

        employee.setFedWithholding(taxParms.getWithholding());
        employee.setEffectiveRate(taxParms.getEffectiveRate());
        employee.setCalcReturnCode(taxParms.getReturnCode());
        employee.setLastUpdated(today);

        if (taxParms.getReturnCode() != FederalTaxCalculator.RC_SUCCESS) {
            calcErrors++;
            String msg = String.format("** ERROR: %-9s FEDTAXCA RC=%d SALARY=%s STATUS=%c",
                    employee.getEmployeeId(),
                    taxParms.getReturnCode(),
                    employee.getAnnualSalary(),
                    employee.getFilingStatus());
            report.writeLine(msg);
            System.err.println(msg);
        } else {
            totalSalary      = totalSalary.add(employee.getAnnualSalary());
            totalWithholding = totalWithholding.add(employee.getFedWithholding());
        }
    }

    // -------------------------------------------------------------------------
    // 2110-LOOKUP-STATE-TAX
    // Mirrors: READ STATE-TAX-FILE KEY = ER-STATE-CODE
    // -------------------------------------------------------------------------

    private void processStateTax(EmployeeRecord employee,
                                 KeyedStore<StateTaxRate> stateTaxes,
                                 ReportWriter report) throws IOException {

        String code = employee.getStateCode();
        if (code == null || code.isEmpty()) {
            employee.setStateWithholding(BigDecimal.ZERO);
            return;
        }

        StateTaxRate rate = stateTaxes.get(code);
        if (rate == null) {
            String msg = String.format("** WARN:  %-9s unknown state code '%s', state tax skipped",
                    employee.getEmployeeId(), code);
            report.writeLine(msg);
            System.err.println(msg);
            employee.setStateWithholding(BigDecimal.ZERO);
            return;
        }

        BigDecimal stateWithholding = rate.computeWithholding(employee.getAnnualSalary());
        employee.setStateWithholding(stateWithholding);
        totalStateWithholding = totalStateWithholding.add(stateWithholding);
    }

    // -------------------------------------------------------------------------
    // Report formatting — mirrors WS-HDR1/2/3, WS-DETAIL-LINE, WS-TOTAL-LINE
    // -------------------------------------------------------------------------

    private void writeHeaders(ReportWriter report, String today) throws IOException {
        report.writeLine(String.format("* JOB:    %-8s  DATE: %s", "EMPTAXPR", today));
        report.writeLine("* EMPLOYEE FEDERAL AND STATE WITHHOLDING CALCULATION REPORT");
        report.writeLine(String.format("%-9s %-25s %14s %14s %14s %8s %s",
                "EMP-ID", "NAME", "SALARY", "FED-TAX", "STATE-TAX", "EFF-RATE", "STATUS"));
        report.writeLine(DASHES);
    }

    private void writeDetailLine(ReportWriter report, EmployeeRecord record) throws IOException {
        // Effective rate: multiply by 100 to get percentage, display as Z9.999
        // mirrors: MULTIPLY ER-EFFECTIVE-RATE BY 100 GIVING WS-DL-EFF-RATE
        BigDecimal effPct = record.getEffectiveRate()
                .multiply(new BigDecimal("100"))
                .setScale(3, RoundingMode.HALF_UP);

        String status = (record.getCalcReturnCode() == FederalTaxCalculator.RC_SUCCESS) ? "OK" : "ER";

        report.writeLine(String.format("%-9s %-25s %14s %14s %14s %6.3f%% %s",
                record.getEmployeeId(),
                record.getLastName(),
                formatMoney(record.getAnnualSalary()),
                formatMoney(record.getFedWithholding()),
                formatMoney(record.getStateWithholding()),
                effPct,
                status));
    }

    private void writeTotals(ReportWriter report) throws IOException {
        report.writeLine(DASHES);
        report.writeLine(String.format(
                "* TOTALS: %,7d READ  %,7d WRITTEN  %,7d ERRORS" +
                "  %16s SALARY  %16s FED-WITHHELD  %16s STATE-WITHHELD",
                recordsRead,
                recordsWritten,
                calcErrors,
                formatMoney(totalSalary),
                formatMoney(totalWithholding),
                formatMoney(totalStateWithholding)));
    }

    /** Formats a BigDecimal as a right-justified $X,XXX,XXX.XX string in 14 chars. */
    private static String formatMoney(BigDecimal amount) {
        if (amount == null) amount = BigDecimal.ZERO;
        return String.format("%14s", String.format("$%,.2f", amount));
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // Entry point
    // -------------------------------------------------------------------------

    /**
     * Runs the processor using auto-detected platform and default file paths.
     *
     * Usage:
     *   java -jar emp-tax-proc.jar [inputSource [outputDest [reportDest [ratePath]]]]
     *
     * Defaults (relative to working directory, matching cbl/ layout):
     *   inputSource  ../cbl/testdata/EMPVSAM.dat
     *   outputDest   ../cbl/testdata/EMPTAXO_JAVA.dat
     *   reportDest   ../cbl/testdata/taxreport_java.txt
     *   ratePath     ../cbl/state_tax_rates.tsv
     */
    public static void main(String[] args) throws IOException {
        String inputSource = args.length > 0 ? args[0] : "../cbl/testdata/EMPVSAM.dat";
        String outputDest  = args.length > 1 ? args[1] : "../cbl/testdata/EMPTAXO_JAVA.dat";
        String reportDest  = args.length > 2 ? args[2] : "../cbl/testdata/taxreport_java.txt";
        String ratePath    = args.length > 3 ? args[3] : "../cbl/state_tax_rates.tsv";

        PlatformFactory factory = PlatformFactory.getInstance();
        System.out.println("Platform: " + factory.getClass().getSimpleName());

        new EmployeeTaxProcessor(factory).process(inputSource, outputDest, reportDest, ratePath);

        System.out.println("Done. Report: " + reportDest);
    }
}
