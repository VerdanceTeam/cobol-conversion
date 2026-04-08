# 04 — Subprogram to Class

## The COBOL pattern

A COBOL subprogram receives data via the LINKAGE SECTION, modifies it in
place, and returns to the caller. The caller and callee share the same memory
block — COBOL's equivalent of a C pointer.

```cobol
* Caller (EMP-TAX-PROC):
CALL 'FEDTAXCA' USING TAX-PARMS

* Callee (FEDTAXCA):
LINKAGE SECTION.
COPY TAXPARMS.
PROCEDURE DIVISION USING TAX-PARMS.
    MOVE 0 TO TP-RETURN-CODE
    ... compute ...
    MOVE result TO TP-WITHHOLDING
    GOBACK.
```

## The Java translation

The subprogram becomes a Java class with a single public method. The LINKAGE
SECTION block (the copybook struct) becomes a Java model object passed by
reference. Because Java objects are passed by reference, modifying the object's
fields inside the method is visible to the caller — directly mirroring the
COBOL USING semantics.

```java
// FederalTaxCalculator.java — translated from FEDTAXCA.cbl
public class FederalTaxCalculator {

    public void calculate(TaxParms parms) {   // TAX-PARMS passed by ref
        // 1000-INITIALIZE
        parms.setWithholding(BigDecimal.ZERO);
        parms.setEffectiveRate(BigDecimal.ZERO);
        parms.setReturnCode(RC_SUCCESS);

        // 2000-VALIDATE-INPUT
        if (parms.getAnnualSalary().compareTo(BigDecimal.ZERO) < 0) {
            parms.setReturnCode(RC_INVALID_SALARY);
            return;                            // EXIT PARAGRAPH equivalent
        }
        // ... compute ...
        parms.setWithholding(withholding);     // caller sees this immediately
    }
}

// Caller (EmployeeTaxProcessor):
TaxParms parms = new TaxParms();
parms.setAnnualSalary(record.getAnnualSalary());
parms.setFilingStatus(record.getFilingStatus());
calculator.calculate(parms);                   // CALL 'FEDTAXCA' USING TAX-PARMS
int rc = parms.getReturnCode();                // read output fields after the call
```

## Paragraph → private method mapping

Each meaningful COBOL paragraph becomes a private method. Document the
mapping in the class Javadoc.

```
 * 1000-INITIALIZE           → initialise at the top of calculate()
 * 2000-VALIDATE-INPUT       → validateInput()  (folded inline)
 * 3000-LOAD-BRACKETS        → static BRACKETS constant (loaded once, not per call)
 * 4000-FIND-BRACKET         → loop inside calculate()
 * 5000-COMPUTE-TAX          → inline in calculate()
 * 6000-COMPUTE-EFFECTIVE-RATE → inline in calculate()
```

## Working storage → class fields and constants

| COBOL WS field | Java translation | Why |
|---|---|---|
| `WS-BRACKET-TABLE OCCURS 7` | `static final BigDecimal[][] BRACKETS` | Static data; initialised once |
| `WS-TAXABLE-INCOME COMP-3` | local variable `BigDecimal salary` | Ephemeral per-call scratch |
| `WS-MATCHED-IDX COMP` | local variable `int bracketIdx` | Ephemeral per-call index |
| `WS-BRACKET-FOUND PIC X` | local variable `int bracketIdx` (loop finds it) | Replaced by loop logic |

COBOL WORKING-STORAGE that survives between calls (i.e., is initialised once
and reused) maps to an instance or static field. WORKING-STORAGE that is
re-initialised in `1000-INITIALIZE` every call maps to a local variable.

## Static lookup tables (OCCURS + MOVE chains)

The `3000-LOAD-BRACKETS` paragraph re-MOVEs bracket values every call.
In Java, translate to a `static final` array — no need to re-initialise
on every invocation:

```cobol
* COBOL: re-initialised every call in 3000-LOAD-BRACKETS
05  WS-BRACKET OCCURS 7 TIMES.
    10  WS-BRK-FLOOR    PIC 9(9)V99 COMP-3.
    10  WS-BRK-CEILING  PIC 9(9)V99 COMP-3.
    10  WS-BRK-BASE-TAX PIC 9(9)V99 COMP-3.
    10  WS-BRK-RATE     PIC V999    COMP-3.
```

```java
// Java: loaded at class-load time, shared across all calls
private static final BigDecimal[][] BRACKETS = {
    // { floor,       ceiling,       baseTaxAtFloor, marginalRate }
    { bd("0"),       bd("11925"),   bd("0"),         bd("0.100") },
    { bd("11925"),   bd("48475"),   bd("1192.50"),   bd("0.120") },
    // ...
};
```

## Return codes and 88-levels

88-level conditions on the return code field become int constants on the class:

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

Callers compare using the constants: `if (parms.getReturnCode() != FederalTaxCalculator.RC_SUCCESS)`.

## EXIT PARAGRAPH → early return

COBOL's `EXIT PARAGRAPH` (or `GO TO` out of a paragraph) translates to an
early `return` in the Java method:

```cobol
2000-VALIDATE-INPUT.
    IF TP-ANNUAL-SALARY < 0
        MOVE 1 TO TP-RETURN-CODE
        EXIT PARAGRAPH      ← skip remainder of paragraph
    END-IF
    IF TP-FILING-STATUS NOT = 'S' ...
        MOVE 2 TO TP-RETURN-CODE
    END-IF.
```

```java
if (parms.getAnnualSalary().compareTo(BigDecimal.ZERO) < 0) {
    parms.setReturnCode(RC_INVALID_SALARY);
    return;                // EXIT PARAGRAPH
}
if (VALID_STATUSES.indexOf(parms.getFilingStatus()) < 0) {
    parms.setReturnCode(RC_INVALID_STATUS);
    return;
}
```

## PERFORM VARYING (indexed loop) → for loop

```cobol
PERFORM VARYING WS-BRK-IDX FROM 1 BY 1
        UNTIL WS-BRK-IDX > 7 OR BRACKET-FOUND
    IF salary >= WS-BRK-FLOOR(WS-BRK-IDX)
    AND salary <  WS-BRK-CEILING(WS-BRK-IDX)
        SET BRACKET-FOUND TO TRUE
        MOVE WS-BRK-IDX TO WS-MATCHED-IDX
    END-IF
END-PERFORM.
```

```java
int bracketIdx = BRACKETS.length - 1;   // default: top bracket (COBOL fallback)
for (int i = 0; i < BRACKETS.length; i++) {
    if (salary.compareTo(BRACKETS[i][0]) >= 0    // >= floor
            && salary.compareTo(BRACKETS[i][1]) < 0) {  // < ceiling
        bracketIdx = i;
        break;
    }
}
```

Note: COBOL OCCURS is 1-based; Java arrays are 0-based. Adjust all index
arithmetic by −1 when porting PERFORM VARYING loops.
