package com.cobolconversion.model;

import java.math.BigDecimal;

/**
 * Contract for a state income tax rate lookup result.
 *
 * Returned by a {@link com.cobolconversion.interfaces.stores.KeyedStore} keyed on
 * two-letter state codes. Mirrors the role of a VSAM KSDS reference record
 * read with READ FILE KEY = key in the COBOL equivalent of this program.
 *
 * The rate calculation strategy is intentionally hidden behind
 * {@link #computeWithholding}: a flat-rate implementation and a bracketed
 * implementation both satisfy this contract without the caller needing to
 * know which is in use.
 */
public interface StateTaxRate {

    /** The two-letter state code this rate applies to. */
    String getStateCode();

    /**
     * Computes the annual state income tax withholding for the given salary.
     * The calculation method (flat rate, graduated brackets, etc.) is an
     * implementation detail of the concrete class.
     */
    BigDecimal computeWithholding(BigDecimal annualSalary);
}
