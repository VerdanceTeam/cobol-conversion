package com.cobolconversion.programs;

import com.cobolconversion.model.TaxParms;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Java equivalent of FEDTAXCA.cbl.
 *
 * Computes annual federal income tax withholding using the 2025 IRS
 * single-filer brackets. Logic mirrors the COBOL paragraph-for-paragraph:
 *
 *   1000-INITIALIZE        → initialise() (called at start of calculate)
 *   2000-VALIDATE-INPUT    → validateInput()
 *   3000-LOAD-BRACKETS     → static bracket table (constant, not loaded each call)
 *   4000-FIND-BRACKET      → findBracket()
 *   5000-COMPUTE-TAX       → computeTax()
 *   6000-COMPUTE-EFFECTIVE-RATE → computeEffectiveRate()
 *
 * This class has no I/O and no platform dependencies. It can be used
 * identically on z/OS, Unix, AWS, or anywhere else.
 */
public class FederalTaxCalculator {

    /** Return codes — mirror TP-RETURN-CODE 88-level values in TAXPARMS.cpy */
    public static final int RC_SUCCESS        = 0;
    public static final int RC_INVALID_SALARY = 1;
    public static final int RC_INVALID_STATUS = 2;

    /** Valid filing status characters — mirror 88-levels on TP-FILING-STATUS */
    private static final String VALID_STATUSES = "SMPH";

    /**
     * 2025 IRS single-filer bracket table.
     * Columns: { floor, ceiling, baseTaxAtFloor, marginalRate }
     * Mirrors the MOVE statements in 3000-LOAD-BRACKETS.
     *
     * NOTE: Only single-filer brackets are implemented. Other statuses
     * currently fall through to single-filer rates, matching the COBOL.
     */
    private static final BigDecimal[][] BRACKETS = {
        { bd("0"),         bd("11925"),     bd("0"),          bd("0.100") },
        { bd("11925"),     bd("48475"),     bd("1192.50"),    bd("0.120") },
        { bd("48475"),     bd("103350"),    bd("5578.50"),    bd("0.220") },
        { bd("103350"),    bd("197300"),    bd("17651.50"),   bd("0.240") },
        { bd("197300"),    bd("250525"),    bd("40199.50"),   bd("0.320") },
        { bd("250525"),    bd("626350"),    bd("57231.00"),   bd("0.350") },
        { bd("626350"),    bd("9999999.99"), bd("188769.75"), bd("0.370") }
    };

    private static BigDecimal bd(String val) {
        return new BigDecimal(val);
    }

    /**
     * Computes federal tax withholding for the given parameters.
     *
     * The parms object is modified in place — input fields are read,
     * output fields (withholding, effectiveRate, returnCode) are written.
     * This mirrors how the COBOL LINKAGE SECTION works: the caller passes
     * a single block that is both input and output.
     *
     * @param parms the tax parameter block (modified in place)
     */
    public void calculate(TaxParms parms) {

        // 1000-INITIALIZE
        parms.setWithholding(BigDecimal.ZERO);
        parms.setEffectiveRate(BigDecimal.ZERO);
        parms.setReturnCode(RC_SUCCESS);

        // 2000-VALIDATE-INPUT
        if (parms.getAnnualSalary().compareTo(BigDecimal.ZERO) < 0) {
            parms.setReturnCode(RC_INVALID_SALARY);
            return;
        }
        if (VALID_STATUSES.indexOf(parms.getFilingStatus()) < 0) {
            parms.setReturnCode(RC_INVALID_STATUS);
            return;
        }

        // 4000-FIND-BRACKET
        int bracketIdx = BRACKETS.length - 1; // default to top bracket (mirrors COBOL fallback)
        BigDecimal salary = parms.getAnnualSalary();
        for (int i = 0; i < BRACKETS.length; i++) {
            if (salary.compareTo(BRACKETS[i][0]) >= 0
                    && salary.compareTo(BRACKETS[i][1]) < 0) {
                bracketIdx = i;
                break;
            }
        }

        // 5000-COMPUTE-TAX
        BigDecimal floor        = BRACKETS[bracketIdx][0];
        BigDecimal baseTax      = BRACKETS[bracketIdx][2];
        BigDecimal rate         = BRACKETS[bracketIdx][3];

        BigDecimal bracketIncome = salary.subtract(floor);
        BigDecimal marginalTax   = bracketIncome.multiply(rate)
                                                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal withholding   = baseTax.add(marginalTax)
                                          .setScale(2, RoundingMode.HALF_UP);
        parms.setWithholding(withholding);

        // 6000-COMPUTE-EFFECTIVE-RATE
        if (salary.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal effectiveRate = withholding.divide(salary, 5, RoundingMode.HALF_UP);
            parms.setEffectiveRate(effectiveRate);
        }
    }
}
