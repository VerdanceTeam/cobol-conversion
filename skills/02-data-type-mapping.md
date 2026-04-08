# 02 — Data Type Mapping

## Quick reference table

| COBOL PIC / USAGE | Storage | Java type | Notes |
|---|---|---|---|
| `PIC X(n)` | DISPLAY | `String` | Trim trailing spaces on read |
| `PIC X` (single char) | DISPLAY | `char` | Use `char`, not `String` |
| `PIC 9(n)` | DISPLAY | `int` / `long` | Use `long` if n > 9 |
| `PIC S9(n)` | DISPLAY | `int` / `long` | Signed; same size rules |
| `PIC 9(n)V9(m)` | DISPLAY | `BigDecimal` | Scale = m; **never use double** |
| `PIC V9(n)` | DISPLAY | `BigDecimal` | Scale = n; all digits are fractional |
| `PIC S9(n)V9(m)` | DISPLAY | `BigDecimal` | Signed; scale = m |
| `PIC 9(n)` COMP-3 | Packed decimal | `BigDecimal` / `int` | See packed decimal note |
| `PIC 9(n)V9(m)` COMP-3 | Packed decimal | `BigDecimal` | Scale = m |
| `PIC 9(n)` COMP / COMP-5 | Binary | `int` / `long` | See binary note |
| `PIC 9(n)V9(m)` COMP | Binary | `BigDecimal` | Divide by 10^m after reading |
| `PIC V999` COMP-3 | Packed decimal | `BigDecimal` | Scale = 3 (e.g. tax rate 0.100) |
| 88-level condition | (flag) | `int` constant | See conditions note |

---

## Alphanumeric fields — PIC X(n)

```cobol
05  ER-LAST-NAME    PIC X(25).
05  ER-FILING-STATUS PIC X.
```

```java
private String lastName;      // trim trailing spaces on read
private char   filingStatus;  // single character; use char, not String
```

COBOL right-pads alpha fields with spaces. Always trim on read:

```java
r.setLastName(s.substring(9, 34).trim());
r.setFilingStatus(s.charAt(64));           // no trim needed for single char
```

---

## Implied-decimal numerics — PIC 9(n)V9(m)

The `V` marks an *implied* decimal point — no decimal character is stored.
`PIC 9(9)V99` means 11 digit positions (9 before the point, 2 after), stored
as an 11-digit integer. The scale is applied when reading.

**Always use `BigDecimal`.** Float and double cannot represent most monetary
values exactly. The COBOL ROUNDED clause maps to `RoundingMode.HALF_UP`.

```cobol
05  ER-ANNUAL-SALARY    PIC 9(9)V99.   * 11 bytes, scale 2
05  ER-EFFECTIVE-RATE   PIC V9(5).     * 5 bytes, scale 5 (all fractional)
```

```java
private BigDecimal annualSalary;    // e.g. new BigDecimal("75000.00")
private BigDecimal effectiveRate;   // e.g. new BigDecimal("0.15219")
```

**Reading from a DISPLAY (text) file:**

```java
// "00007500000" with scale 2 → 75000.00
private BigDecimal parseDecimal(String digits, int scale) {
    return new BigDecimal(digits.trim()).movePointLeft(scale);
}
```

**Writing to a DISPLAY (text) file:**

```java
// 75000.00 with scale 2, width 11 → "00007500000"
private String formatDecimal(BigDecimal value, int scale, int width) {
    long intVal = value.movePointRight(scale)
                       .setScale(0, RoundingMode.HALF_UP)
                       .longValue();
    return String.format("%0" + width + "d", intVal);
}
```

**PIC V9(n)** (all digits are fractional — zero digits before the decimal
point): field length equals n, scale equals n.

```cobol
05  ER-EFFECTIVE-RATE   PIC V9(5).   * stored as "15219", means 0.15219
```

```java
parseDecimal("15219", 5)   // → new BigDecimal("0.15219")
```

---

## BigDecimal arithmetic — matching COBOL rounding

COBOL's `ROUNDED` clause rounds half-up (positive) or half-down (negative).
Use `RoundingMode.HALF_UP` for unsigned fields. Preserve the scale of COBOL
fields:

```java
// COBOL: MULTIPLY WS-BRACKET-INCOME BY WS-BRK-RATE GIVING WS-MARGINAL-TAX ROUNDED
BigDecimal marginalTax = bracketIncome
        .multiply(rate)
        .setScale(2, RoundingMode.HALF_UP);   // scale matches PIC 9(9)V99

// COBOL: DIVIDE TP-WITHHOLDING BY TP-ANNUAL-SALARY GIVING TP-EFFECTIVE-RATE ROUNDED
BigDecimal effectiveRate = withholding
        .divide(salary, 5, RoundingMode.HALF_UP);  // scale matches PIC V9(5)
```

---

## BigDecimal equality in tests

`BigDecimal.equals()` checks both value **and scale**. `0` and `0.00` are
not equal by `assertEquals`, even though `compareTo` returns 0.

Use `compareTo` in tests whenever the scale of a zero result might differ:

```java
// Wrong — fails when result is BigDecimal.ZERO (scale 0) vs "0.00000" (scale 5)
assertEquals(new BigDecimal("0.00000"), result);

// Correct — compares value only
assertEquals(0, result.compareTo(BigDecimal.ZERO));
```

---

## COMP-3 (Packed Decimal)

COMP-3 is an internal COBOL storage optimisation: two decimal digits per byte,
with the last nibble holding the sign. It is **not** stored in DISPLAY files.
When translating business logic:

- If COMP-3 fields only appear in WORKING-STORAGE, treat them as `BigDecimal`
  or `int` with the same scale as their PIC clause.
- If COMP-3 fields appear in a record that must round-trip through z/OS VSAM
  in packed format, use `PackedDecimalAsIntField` / `PackedDecimalAsLongField`
  from JZOS, or implement the nibble encoding manually. See guide 07.

In this project all COMP-3 fields are WORKING-STORAGE (the bracket table in
`FED-TAX-CALC`). They translate to a static `BigDecimal[][]` constant:

```java
private static final BigDecimal[][] BRACKETS = {
    { bd("0"), bd("11925"), bd("0"), bd("0.100") },
    ...
};
```

---

## COMP / COMP-5 (Binary)

Map to `int` (4 bytes) or `long` (8 bytes) based on the number of digits:

| PIC | Bytes | Java type |
|---|---|---|
| `PIC 9(1)`–`PIC 9(4)` COMP | 2 | `int` (short would also work) |
| `PIC 9(5)`–`PIC 9(9)` COMP | 4 | `int` |
| `PIC 9(10)`–`PIC 9(18)` COMP | 8 | `long` |

In this project `WS-MATCHED-IDX PIC 9(2) COMP` → `int bracketIdx`.

---

## 88-level conditions

88-levels are named boolean predicates on a parent field. Translate to:

- **Named constants** on the class, if the values have semantic meaning
  (return codes, status flags):

  ```cobol
  05  TP-RETURN-CODE  PIC 9(2).
      88  TP-SUCCESS           VALUE 0.
      88  TP-INVALID-SALARY    VALUE 1.
      88  TP-INVALID-STATUS    VALUE 2.
  ```

  ```java
  public static final int RC_SUCCESS        = 0;
  public static final int RC_INVALID_SALARY = 1;
  public static final int RC_INVALID_STATUS = 2;
  ```

- **Boolean fields**, if the 88 is a simple switch:

  ```cobol
  05  WS-EOF-SW  PIC X VALUE 'N'.
      88  END-OF-VSAM-FILE  VALUE 'Y'.
  ```

  ```java
  private boolean endOfFile = false;
  ```
