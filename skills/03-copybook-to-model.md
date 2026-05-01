# 03 — Copybook to Model Class

## Pattern

A COBOL 01-level copybook group becomes a plain Java class with:
- One private field per elementary item (05-level and below)
- One getter/setter pair per field
- No file I/O and no platform dependencies — the class never opens a file or
  calls a cloud SDK

The class lives in the `model` package, separate from all platform-specific
code. This lets business logic (subprograms) and I/O implementations share the
same model objects without coupling to each other.

The model class **may** own its own serialization — stream-based codecs
that read/write the record from/to an `InputStream`/`OutputStream`. See
guide 06 for the codec pattern: a model class typically exposes a
`recordCodec(format[, charset])` static factory that the generic
`RecordStore` consumes. The codec owns its own framing (RECFM=F, LINE
SEQUENTIAL, line-delimited JSON), so one store class handles every wire
format. Codec construction is pure (no I/O), so it belongs on the model
rather than in the platform layer.

## Worked example — EMPREC.cpy → EmployeeRecord.java

**Input (EMPREC.cpy):**
```cobol
 01  EMPLOYEE-RECORD.
     05  ER-EMPLOYEE-ID       PIC X(9).
     05  ER-LAST-NAME         PIC X(25).
     05  ER-FIRST-NAME        PIC X(20).
     05  ER-DEPARTMENT        PIC X(10).
     05  ER-FILING-STATUS     PIC X.
     05  ER-ANNUAL-SALARY     PIC 9(9)V99.
     05  ER-FED-WITHHOLDING   PIC 9(9)V99.
     05  ER-EFFECTIVE-RATE    PIC V9(5).
     05  ER-CALC-RETURN-CODE  PIC 9(2).
     05  ER-LAST-UPDATED      PIC X(8).
     05  ER-STATE-CODE        PIC X(2).
     05  ER-STATE-WITHHOLDING PIC 9(9)V99.
     05  FILLER               PIC X(86).
```

**Output (EmployeeRecord.java):**
```java
package com.cobolconversion.model;

import java.math.BigDecimal;

public class EmployeeRecord {

    private String     employeeId;
    private String     lastName;
    private String     firstName;
    private String     department;
    private char       filingStatus;
    private BigDecimal annualSalary;
    private BigDecimal fedWithholding;
    private BigDecimal effectiveRate;
    private int        calcReturnCode;
    private String     lastUpdated;
    private String     stateCode;
    private BigDecimal stateWithholding;

    public String getEmployeeId()               { return employeeId; }
    public void   setEmployeeId(String v)       { this.employeeId = v; }
    // ... one pair per field
}
```

## Field-by-field decisions

| Copybook field | Java field | Rationale |
|---|---|---|
| `ER-EMPLOYEE-ID PIC X(9)` | `String employeeId` | Alpha; trim on read |
| `ER-FILING-STATUS PIC X` | `char filingStatus` | Single character |
| `ER-ANNUAL-SALARY PIC 9(9)V99` | `BigDecimal annualSalary` | Decimal; scale 2 |
| `ER-EFFECTIVE-RATE PIC V9(5)` | `BigDecimal effectiveRate` | All fractional; scale 5 |
| `ER-CALC-RETURN-CODE PIC 9(2)` | `int calcReturnCode` | Small integer |
| `ER-STATE-CODE PIC X(2)` | `String stateCode` | ISO 3166-1 alpha-2 state abbreviation |
| `ER-STATE-WITHHOLDING PIC 9(9)V99` | `BigDecimal stateWithholding` | Decimal; scale 2 |
| `FILLER PIC X(86)` | *(omitted)* | Padding; no semantic content |

## Naming

Strip the two-character field prefix (`ER-`, `TP-`) that COBOL uses for
namespacing. Convert `KEBAB-CASE` to `camelCase`.

| COBOL | Java |
|---|---|
| `ER-EMPLOYEE-ID` | `employeeId` |
| `ER-LAST-NAME` | `lastName` |
| `ER-ANNUAL-SALARY` | `annualSalary` |
| `ER-CALC-RETURN-CODE` | `calcReturnCode` |

## Byte-offset documentation

Include the offset table from the copybook as a comment on the class or on the
platform I/O class that reads/writes the raw bytes. This is the single source
of truth for field positions and is easy to verify against the COBOL FD:

```java
 * Offset map (0-based, matches EMPREC.cpy):
 *   0–8    ER-EMPLOYEE-ID       PIC X(9)
 *   9–33   ER-LAST-NAME         PIC X(25)
 *   34–53  ER-FIRST-NAME        PIC X(20)
 *   54–63  ER-DEPARTMENT        PIC X(10)
 *   64     ER-FILING-STATUS     PIC X
 *   65–75  ER-ANNUAL-SALARY     PIC 9(9)V99  (11 digits, scale 2)
 *   76–86  ER-FED-WITHHOLDING   PIC 9(9)V99  (11 digits, scale 2)
 *   87–91  ER-EFFECTIVE-RATE    PIC V9(5)    (5 digits, scale 5)
 *   92–93  ER-CALC-RETURN-CODE  PIC 9(2)
 *   94–101 ER-LAST-UPDATED      PIC X(8)
 *  102–103 ER-STATE-CODE        PIC X(2)
 *  104–114 ER-STATE-WITHHOLDING PIC 9(9)V99  (11 digits, scale 2)
 *  115–200 FILLER               PIC X(86)
```

Verify the total: 9+25+20+10+1+11+11+5+2+8+2+11+86 = 201. Always cross-check
against `RECORD CONTAINS n CHARACTERS` in the FD.

## What about REDEFINES?

REDEFINES produces two or more alternative interpretations of the same bytes.
Translate as:
- Two separate fields (both present in the Java class) if both are in active use
- A single field of the "primary" type if the REDEFINES is only used for
  temporary formatting or clearing

## What about OCCURS?

`OCCURS n TIMES` translates to a `List<T>` or array. If the occurrences form
a lookup table (like the bracket table in `FEDTAXCA`), translate to a
`static final` constant array rather than an instance field.

## What about nested groups?

COBOL groups (05 levels containing 10-levels, etc.) can be flattened into
the model class if there are only a few levels and no REDEFINES. For deeply
nested or REDEFINEd structures, consider a nested Java class per COBOL group.
