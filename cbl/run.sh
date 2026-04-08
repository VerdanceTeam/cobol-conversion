#!/usr/bin/env bash
# Generate test data, run EMPTAXPR, and display results.
# Must be run from the cbl/ directory (program resolves paths from CWD).
set -euo pipefail

CBL="$(cd "$(dirname "$0")" && pwd)"

mkdir -p "$CBL/testdata"

# ---------------------------------------------------------------------------
# Generate state tax rates reference file (7 bytes per line).
#
# Field layout (matches STATE-TAX-FILE FD in EMPTAXPR.cbl):
#   %-2s   ST-STATE-CODE     PIC X(2)
#   %05d   ST-STATE-RATE     PIC V9(5)  (rate * 100000 as integer)
# ---------------------------------------------------------------------------
{
    printf "CA09300\n"    # California  9.30%
    printf "FL00000\n"    # Florida     0.00% (no state income tax)
    printf "IL04950\n"    # Illinois    4.95%
    printf "NY06850\n"    # New York    6.85%
    printf "TX00000\n"    # Texas       0.00% (no state income tax)
} > "$CBL/testdata/STATE_TAX_RATES.dat"

echo "Generated testdata/STATE_TAX_RATES.dat ($(wc -l < "$CBL/testdata/STATE_TAX_RATES.dat") rates)"

# ---------------------------------------------------------------------------
# Generate fixed-width employee input records (201 bytes per line).
#
# Field layout (matches EMPREC.cpy / ASSIGN TO "testdata/EMPVSAM.dat"):
#   %-9s   ER-EMPLOYEE-ID
#   %-25s  ER-LAST-NAME
#   %-20s  ER-FIRST-NAME
#   %-10s  ER-DEPARTMENT
#   %1s    ER-FILING-STATUS
#   %011d  ER-ANNUAL-SALARY     (PIC 9(9)V99: store value * 100 as integer)
#   %011d  ER-FED-WITHHOLDING   (zeros; filled in by program)
#   %05d   ER-EFFECTIVE-RATE    (zeros; filled in by program)
#   %02d   ER-CALC-RETURN-CODE
#   %-8s   ER-LAST-UPDATED
#   %-2s   ER-STATE-CODE        (two-letter state abbreviation)
#   %011d  ER-STATE-WITHHOLDING (zeros; filled in by program)
#   %-86s  FILLER
# ---------------------------------------------------------------------------
write_record() {
    printf "%-9s%-25s%-20s%-10s%1s%011d%011d%05d%02d%-8s%-2s%011d%-86s\n" \
        "$1" "$2" "$3" "$4" "$5" "$6" 0 0 0 "" "$7" 0 ""
}

{
    # ID          LAST-NAME            FIRST-NAME           DEPT          ST  SALARY*100   STATE
    write_record "000000001" "SMITH"               "JOHN"               "ACCOUNTING" "S" 7500000  "CA"
    write_record "000000002" "JOHNSON"             "MARY"               "HR"         "M" 12500000 "TX"
    write_record "000000003" "WILLIAMS"            "BOB"                "ENGINEERNG" "S" 4500000  "NY"
    write_record "000000004" "BROWN"               "SARAH"              "FINANCE"    "H" 20000000 "FL"
    write_record "000000005" "JONES"               "MIKE"               "MARKETING"  "M" 3000000  "IL"
} > "$CBL/testdata/EMPVSAM.dat"

echo "Generated testdata/EMPVSAM.dat ($(wc -l < "$CBL/testdata/EMPVSAM.dat") records)"
echo ""

# Program resolves "testdata/..." relative to CWD, so run from cbl/
cd "$CBL"
./build/emp-tax-proc

echo ""
echo "=== Output Records (testdata/EMPTAXO.dat) ==="
awk '{
    printf "ID:%-9s  Salary:%s  FedTax:%s  Rate:%s  RC:%s  St:%s  StTax:%s\n",
        substr($0,1,9),
        substr($0,66,11),
        substr($0,77,11),
        substr($0,88,5),
        substr($0,93,2),
        substr($0,103,2),
        substr($0,105,11)
}' "$CBL/testdata/EMPTAXO.dat"

echo ""
echo "=== Control Report (testdata/taxreport.txt) ==="
cat "$CBL/testdata/taxreport.txt"
