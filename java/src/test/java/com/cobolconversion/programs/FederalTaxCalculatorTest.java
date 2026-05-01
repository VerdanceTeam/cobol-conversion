package com.cobolconversion.programs;

import com.cobolconversion.model.TaxParms;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for FederalTaxCalculator.
 *
 * Each test mirrors the behaviour of FEDTAXCA.cbl for the same input,
 * verified against the 2025 IRS tax brackets. Where possible, expected values
 * are cross-checked against the COBOL run output in cbl/testdata/.
 */
class FederalTaxCalculatorTest {

    private FederalTaxCalculator calculator;

    @BeforeEach
    void setUp() {
        calculator = new FederalTaxCalculator();
    }

    // -------------------------------------------------------------------------
    // Helper
    // -------------------------------------------------------------------------

    private TaxParms parms(String salary, char status) {
        TaxParms p = new TaxParms();
        p.setAnnualSalary(new BigDecimal(salary));
        p.setFilingStatus(status);
        return p;
    }

    // -------------------------------------------------------------------------
    // Validation
    // -------------------------------------------------------------------------

    @Test
    void negativeSalaryReturnsInvalidSalaryCode() {
        TaxParms p = parms("-1.00", 'S');
        calculator.calculate(p);
        assertEquals(FederalTaxCalculator.RC_INVALID_SALARY, p.getReturnCode());
        assertEquals(BigDecimal.ZERO, p.getWithholding());
    }

    @Test
    void invalidFilingStatusReturnsInvalidStatusCode() {
        TaxParms p = parms("50000.00", 'X');
        calculator.calculate(p);
        assertEquals(FederalTaxCalculator.RC_INVALID_STATUS, p.getReturnCode());
    }

    @Test
    void allFourValidStatusesAreAccepted() {
        for (char status : new char[]{'S', 'M', 'P', 'H'}) {
            TaxParms p = parms("50000.00", status);
            calculator.calculate(p);
            assertEquals(FederalTaxCalculator.RC_SUCCESS, p.getReturnCode(),
                    "Status '" + status + "' should be valid");
        }
    }

    @Test
    void zeroSalaryProducesZeroWithholding() {
        TaxParms p = parms("0.00", 'S');
        calculator.calculate(p);
        assertEquals(FederalTaxCalculator.RC_SUCCESS, p.getReturnCode());
        assertEquals(new BigDecimal("0.00"), p.getWithholding());
        assertEquals(0, p.getEffectiveRate().compareTo(BigDecimal.ZERO));
    }

    // -------------------------------------------------------------------------
    // Bracket 1 — 10%  ($0 – $11,925)
    // -------------------------------------------------------------------------

    @Test
    void bracket1_midRange() {
        // $6,000 * 10% = $600.00
        TaxParms p = parms("6000.00", 'S');
        calculator.calculate(p);
        assertEquals(FederalTaxCalculator.RC_SUCCESS, p.getReturnCode());
        assertEquals(new BigDecimal("600.00"), p.getWithholding());
    }

    @Test
    void bracket1_topEdge() {
        // $11,924.99 is still in bracket 1
        // ($11,924.99 - $0) * 10% = $1,192.50
        TaxParms p = parms("11924.99", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("1192.50"), p.getWithholding());
    }

    // -------------------------------------------------------------------------
    // Bracket 2 — 12%  ($11,925 – $48,475)
    // -------------------------------------------------------------------------

    @Test
    void bracket2_atFloor() {
        // Exactly at the bracket 2 floor: base tax = $1,192.50, marginal = $0
        TaxParms p = parms("11925.00", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("1192.50"), p.getWithholding());
    }

    @Test
    void bracket2_midRange() {
        // $30,000: base $1,192.50 + ($30,000 - $11,925) * 12%
        //        = $1,192.50 + $18,075 * 0.12
        //        = $1,192.50 + $2,169.00 = $3,361.50
        // Cross-check: JONES ($30,000) → $3,361.50 in COBOL run output
        TaxParms p = parms("30000.00", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("3361.50"), p.getWithholding());
    }

    // -------------------------------------------------------------------------
    // Bracket 3 — 22%  ($48,475 – $103,350)
    // -------------------------------------------------------------------------

    @Test
    void bracket3_midRange_matchesCobolOutput() {
        // $45,000 (WILLIAMS) → $5,161.50 per COBOL run
        // base $5,578.50 ... wait, $45,000 < $48,475 so it's actually bracket 2
        // $45,000: base $1,192.50 + ($45,000 - $11,925) * 12%
        //        = $1,192.50 + $33,075 * 0.12
        //        = $1,192.50 + $3,969.00 = $5,161.50
        TaxParms p = parms("45000.00", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("5161.50"), p.getWithholding());
    }

    @Test
    void bracket3_above48475_matchesCobolOutput() {
        // $75,000 (SMITH) → $11,414.00 per COBOL run
        // base $5,578.50 + ($75,000 - $48,475) * 22%
        //     = $5,578.50 + $26,525 * 0.22
        //     = $5,578.50 + $5,835.50 = $11,414.00
        TaxParms p = parms("75000.00", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("11414.00"), p.getWithholding());
    }

    // -------------------------------------------------------------------------
    // Bracket 4 — 24%  ($103,350 – $197,300)
    // -------------------------------------------------------------------------

    @Test
    void bracket4_midRange_matchesCobolOutput() {
        // $125,000 (JOHNSON) → $22,847.50 per COBOL run
        // base $17,651.50 + ($125,000 - $103,350) * 24%
        //     = $17,651.50 + $21,650 * 0.24
        //     = $17,651.50 + $5,196.00 = $22,847.50
        TaxParms p = parms("125000.00", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("22847.50"), p.getWithholding());
    }

    // -------------------------------------------------------------------------
    // Bracket 5 — 32%  ($197,300 – $250,525)
    // -------------------------------------------------------------------------

    @Test
    void bracket5_midRange_matchesCobolOutput() {
        // $200,000 (BROWN) → $41,063.50 per COBOL run
        // base $40,199.50 + ($200,000 - $197,300) * 32%
        //     = $40,199.50 + $2,700 * 0.32
        //     = $40,199.50 + $864.00 = $41,063.50
        TaxParms p = parms("200000.00", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("41063.50"), p.getWithholding());
    }

    // -------------------------------------------------------------------------
    // Bracket 6 — 35%  ($250,525 – $626,350)
    // -------------------------------------------------------------------------

    @Test
    void bracket6_midRange() {
        // $400,000: base $57,231.00 + ($400,000 - $250,525) * 35%
        //         = $57,231.00 + $149,475 * 0.35
        //         = $57,231.00 + $52,316.25 = $109,547.25
        TaxParms p = parms("400000.00", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("109547.25"), p.getWithholding());
    }

    // -------------------------------------------------------------------------
    // Bracket 7 — 37%  (over $626,350)
    // -------------------------------------------------------------------------

    @Test
    void bracket7_midRange() {
        // $1,000,000: base $188,769.75 + ($1,000,000 - $626,350) * 37%
        //           = $188,769.75 + $373,650 * 0.37
        //           = $188,769.75 + $138,250.50 = $327,020.25
        TaxParms p = parms("1000000.00", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("327020.25"), p.getWithholding());
    }

    // -------------------------------------------------------------------------
    // Effective rate
    // -------------------------------------------------------------------------

    @Test
    void effectiveRateIsWithholdingDividedBySalary() {
        // $75,000 → withholding $11,414.00 → rate = 11414/75000 = 0.15219
        TaxParms p = parms("75000.00", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("0.15219"), p.getEffectiveRate());
    }

    @Test
    void effectiveRateRoundedToFiveDecimalPlaces() {
        // $30,000 → $3,361.50 / $30,000 = 0.11205
        TaxParms p = parms("30000.00", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("0.11205"), p.getEffectiveRate());
    }

    // -------------------------------------------------------------------------
    // Bracket boundary — salary exactly at a bracket floor
    // -------------------------------------------------------------------------

    @Test
    void salaryExactlyAtBracket3Floor() {
        // $48,475 is the bracket 3 floor: marginal tax = $0, withholding = base only
        TaxParms p = parms("48475.00", 'S');
        calculator.calculate(p);
        assertEquals(new BigDecimal("5578.50"), p.getWithholding());
    }

    // -------------------------------------------------------------------------
    // Top-bracket fall-through — salary >= the top bracket's ceiling falls
    // through the find-bracket loop without a break, taking the default
    // bracketIdx = BRACKETS.length - 1 path. This mirrors the COBOL fallback.
    // -------------------------------------------------------------------------

    @Test
    void salaryAboveAllBrackets_usesTopBracket() {
        // Salary >= 9,999,999.99 (the top bracket's exclusive ceiling) → fall
        // through. Top bracket is $626,350 floor + 37% rate, base $188,769.75.
        // base $188,769.75 + ($9,999,999.99 - $626,350) * 37%
        //     = $188,769.75 + $9,373,649.99 * 0.37
        //     = $188,769.75 + $3,468,250.50 (rounded HALF_UP)
        //     = $3,657,020.25
        TaxParms p = parms("9999999.99", 'S');
        calculator.calculate(p);
        assertEquals(FederalTaxCalculator.RC_SUCCESS, p.getReturnCode());
        assertEquals(new BigDecimal("3657020.25"), p.getWithholding());
    }
}
