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
    // Report formatting
    //
    // Each line below mirrors one 01 group in EMPTAXPR.cbl; each `pic(w, v)`
    // call corresponds to a single `05 FILLER PIC X(w) VALUE v` (or the
    // equivalent signed/zero-suppressed numeric PIC). The widths are laid out
    // exactly so they sum to REPORT_WIDTH (148), matching the COBOL
    // REPORT-RECORD PIC X(148). The ReportWriter strips trailing blanks on
    // write, giving the same LINE SEQUENTIAL output the COBOL program produces.
    //
    // Numeric field helpers produce right-justified strings of the exact width
    // of the COBOL PIC:
    //   picInt()    ZZZ,ZZ9                  → 7 chars
    //   picMoney()  $,$$$,$$$,$$$,$$9.99     → 20 chars
    // Each is then placed in a left-justified slot of the same width, so the
    // overall layout reads the same way the copybook does.
    // -------------------------------------------------------------------------

    private void writeHeaders(ReportWriter report, String today) throws IOException {
        // WS-HDR1
        report.writeLine(picLine(
            10, "* JOB:",
             8, "EMPTAXPR",
             4, "",
             8, "  DATE:",
            10, today,
           108, ""));
        // WS-HDR2
        report.writeLine(picLine(
            40, "* EMPLOYEE FEDERAL AND STATE WITHHOLDING",
            19, " CALCULATION REPORT",
            89, ""));
        // WS-HDR3
        report.writeLine(picLine(
            10, "EMP-ID    ",
            26, "NAME                      ",
            15, "        SALARY ",
            15, "       FED-TAX ",
            15, "     STATE-TAX ",
            10, "EFF-RATE  ",
             6, "STATUS",
            51, ""));
        report.writeLine(DASHES);
    }

    private void writeDetailLine(ReportWriter report, EmployeeRecord record) throws IOException {
        // Effective rate: multiply by 100 to get percentage, display as Z9.999.
        // Mirrors: MULTIPLY ER-EFFECTIVE-RATE BY 100 GIVING WS-DL-EFF-RATE.
        BigDecimal effPct = record.getEffectiveRate()
                .multiply(new BigDecimal("100"))
                .setScale(3, RoundingMode.HALF_UP);

        String status = (record.getCalcReturnCode() == FederalTaxCalculator.RC_SUCCESS) ? "OK" : "ER";

        // WS-DETAIL-LINE
        report.writeLine(picLine(
             9, record.getEmployeeId(),
             1, " ",
            25, record.getLastName(),
             1, " ",
            14, picMoney14(record.getAnnualSalary()),     // PIC $$$,$$$,$$9.99
             1, " ",
            14, picMoney14(record.getFedWithholding()),
             1, " ",
            14, picMoney14(record.getStateWithholding()),
             1, " ",
             6, String.format("%6.3f", effPct),           // PIC Z9.999
             2, "% ",
             2, status,
            57, ""));
    }

    private void writeTotals(ReportWriter report) throws IOException {
        report.writeLine(DASHES);
        // WS-TOTAL-LINE
        report.writeLine(picLine(
            10, "* TOTALS:",
             7, picInt(recordsRead),                // PIC ZZZ,ZZ9
             6, " READ ",
             7, picInt(recordsWritten),
             9, " WRITTEN ",
             7, picInt(calcErrors),
             8, " ERRORS ",
            20, picMoney20(totalSalary),            // PIC $,$$$,$$$,$$$,$$9.99
             8, " SALARY ",
            20, picMoney20(totalWithholding),
             9, " FED-WHLD",
            20, picMoney20(totalStateWithholding),
             8, " ST-WHLD",
             9, ""));
    }

    /**
     * Builds a fixed-width line from a sequence of (width, value) pairs,
     * one per COBOL {@code 05 FILLER PIC X(width) VALUE '...'} declaration.
     *
     * Values are left-justified and space-padded to {@code width}, so values
     * already formatted as right-justified numeric fields (e.g. from
     * {@link #picMoney20}) pass through unchanged. Values longer than
     * {@code width} are truncated — the caller is responsible for picking a
     * width that matches the corresponding COBOL PIC.
     *
     * Widths must sum to {@link #REPORT_WIDTH}; an assertion fires otherwise.
     */
    private static String picLine(Object... fields) {
        if ((fields.length & 1) != 0) {
            throw new IllegalArgumentException("picLine requires (width, value) pairs");
        }
        StringBuilder sb = new StringBuilder(REPORT_WIDTH);
        int totalWidth = 0;
        for (int i = 0; i < fields.length; i += 2) {
            int    width = (Integer) fields[i];
            String value = fields[i + 1] == null ? "" : fields[i + 1].toString();
            if (value.length() > width) value = value.substring(0, width);
            sb.append(value);
            for (int pad = value.length(); pad < width; pad++) sb.append(' ');
            totalWidth += width;
        }
        assert totalWidth == REPORT_WIDTH
            : "Report line widths sum to " + totalWidth + ", expected " + REPORT_WIDTH;
        return sb.toString();
    }

    /** PIC ZZZ,ZZ9 — 7-char zero-suppressed thousands-separated integer. */
    private static String picInt(int v) {
        return String.format("%7s", String.format("%,d", v));
    }

    /** PIC $$$,$$$,$$9.99 — 14-char floating-dollar money field. */
    private static String picMoney14(BigDecimal amount) {
        if (amount == null) amount = BigDecimal.ZERO;
        return String.format("%14s", String.format("$%,.2f", amount));
    }

    /** PIC $,$$$,$$$,$$$,$$9.99 — 20-char floating-dollar money field. */
    private static String picMoney20(BigDecimal amount) {
        if (amount == null) amount = BigDecimal.ZERO;
        return String.format("%20s", String.format("$%,.2f", amount));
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
     * Each source/destination is resolved in this order:
     *   1. positional command-line argument (args[0..3])
     *   2. environment variable (INPUT_PATH, OUTPUT_PATH, REPORT_PATH, RATES_PATH)
     *   3. built-in default, relative to working directory, matching cbl/ layout
     *
     * The env-var fallbacks let a JCL STDENV block drive the Java step without
     * having to squeeze paths into the PARM string.
     *
     * Usage:
     *   java -jar emp-tax-proc.jar [inputSource [outputDest [reportDest [ratePath]]]]
     */
    public static void main(String[] args) throws IOException {
        String inputSource = resolve(args, 0, "INPUT_PATH",  "../cbl/testdata/EMPVSAM.dat");
        String outputDest  = resolve(args, 1, "OUTPUT_PATH", "../cbl/testdata/EMPTAXO_JAVA.dat");
        String reportDest  = resolve(args, 2, "REPORT_PATH", "../cbl/testdata/taxreport_java.txt");
        String ratePath    = resolve(args, 3, "RATES_PATH",  "../cbl/state_tax_rates.tsv");

        PlatformFactory factory = PlatformFactory.getInstance();
        System.out.println("Platform: " + factory.getClass().getSimpleName());

        new EmployeeTaxProcessor(factory).process(inputSource, outputDest, reportDest, ratePath);

        System.out.println("Done. Report: " + reportDest);
    }

    private static String resolve(String[] args, int index, String envVar, String defaultPath) {
        if (args.length > index && args[index] != null && !args[index].isEmpty()) return args[index];
        String fromEnv = System.getenv(envVar);
        if (fromEnv != null && !fromEnv.isEmpty()) return fromEnv;
        return defaultPath;
    }
}
