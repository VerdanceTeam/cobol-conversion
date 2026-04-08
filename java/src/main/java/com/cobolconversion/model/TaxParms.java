package com.cobolconversion.model;

import java.math.BigDecimal;

/**
 * Java equivalent of the TAXPARMS copybook (01 TAX-PARMS).
 *
 * Passed to FederalTaxCalculator in the same way TAX-PARMS is passed via the
 * LINKAGE SECTION in FEDTAXCA.cbl. The caller populates the input fields,
 * calls FederalTaxCalculator.calculate(), then reads back the output fields.
 *
 * Field mapping:
 *   annualSalary   TP-ANNUAL-SALARY   PIC 9(9)V99   input
 *   filingStatus   TP-FILING-STATUS   PIC X         input   ('S','M','P','H')
 *   withholding    TP-WITHHOLDING     PIC 9(9)V99   output
 *   effectiveRate  TP-EFFECTIVE-RATE  PIC V9(5)     output
 *   returnCode     TP-RETURN-CODE     PIC 9(2)      output  (0=OK, 1=bad salary, 2=bad status)
 */
public class TaxParms {

    private BigDecimal annualSalary;
    private char       filingStatus;
    private BigDecimal withholding;
    private BigDecimal effectiveRate;
    private int        returnCode;

    public BigDecimal getAnnualSalary()             { return annualSalary; }
    public void       setAnnualSalary(BigDecimal v) { this.annualSalary = v; }

    public char   getFilingStatus()             { return filingStatus; }
    public void   setFilingStatus(char v)       { this.filingStatus = v; }

    public BigDecimal getWithholding()              { return withholding; }
    public void       setWithholding(BigDecimal v)  { this.withholding = v; }

    public BigDecimal getEffectiveRate()             { return effectiveRate; }
    public void       setEffectiveRate(BigDecimal v) { this.effectiveRate = v; }

    public int  getReturnCode()             { return returnCode; }
    public void setReturnCode(int v)        { this.returnCode = v; }
}
