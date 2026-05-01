# 01 — Translation Approach

## Goal

Produce Java that is correct, readable, testable, and deployable to multiple
targets (z/OS USS, Linux, AWS) — not a line-by-line mechanical transliteration
of COBOL syntax.

## The three-layer model

Every COBOL batch program mixes three concerns that Java should separate:

```
┌─────────────────────────────────────────────────┐
│  Business logic  (FederalTaxCalculator)          │  ← no I/O, no platform
│  Model objects   (EmployeeRecord, TaxParms)     │  ← plain data, no I/O
├─────────────────────────────────────────────────┤
│  Orchestration   (EmployeeTaxProcessor)         │  ← coordinates the above
├─────────────────────────────────────────────────┤
│  Platform I/O    (PlatformFactory + impls)       │  ← all file / network I/O
└─────────────────────────────────────────────────┘
```

COBOL conflates all three in WORKING-STORAGE, FILE SECTION, and PROCEDURE
DIVISION paragraphs. Separating them makes each layer independently testable.

## What to preserve exactly

| COBOL construct | Preservation rule |
|---|---|
| Business rules (tax brackets, rates) | Exact values, exact rounding mode |
| Record layout (field names, offsets, sizes) | Exact — document the offset map |
| Return / error code values | Exact numeric values as named constants |
| Paragraph sequence | Reflected in method call order with comments |

## What to modernise

| COBOL pattern | Java modernisation |
|---|---|
| ABEND flag + PERFORM guards | `IOException` propagation; try-with-resources |
| FILE STATUS codes | Mapped to IOException messages; not re-exposed |
| WS-SWITCHES (`PIC X VALUE 'N'`) | Replaced by Java boolean fields |
| MOVE … TO report template lines | `String.format()` |
| GOBACK / STOP RUN | Method return / normal exit |

## Naming conventions

| COBOL | Java |
|---|---|
| `EMP-TAX-PROC` (program) | `EmployeeTaxProcessor` (class) |
| `FED-TAX-CALC` (subprogram) | `FederalTaxCalculator` (class) |
| `ER-ANNUAL-SALARY` (field) | `annualSalary` (field) |
| `TP-RETURN-CODE` (field) | `returnCode` (field) |
| `WS-RECORDS-READ` (counter) | `recordsRead` (instance field) |
| `2100-CALL-TAX-CALC` (paragraph) | `processRecord()` (private method) |
| `TP-SUCCESS` (88-level) | `RC_SUCCESS = 0` (int constant) |

Strip the two-character prefix (`ER-`, `TP-`, `WS-`) used in COBOL for
namespace disambiguation; Java packages and classes provide that separation.

## Paragraph → method mapping

Every paragraph that has meaningful behaviour becomes a private method.
Document the mapping in the class Javadoc so a future reader can cross-reference
the COBOL source. Example from `EmployeeTaxProcessor`:

```
 *   0000-MAIN                 → process()
 *   1000-INITIALIZE           → inline in process()
 *   1100-WRITE-REPORT-HEADERS → writeHeaders()
 *   2000-PROCESS-VSAM         → main read loop in process()
 *   2100-CALL-TAX-CALC        → processRecord()
 *   2300-WRITE-DETAIL-LINE    → writeDetailLine()
 *   3000-FINALIZE             → writeTotals()
 *   9100-VSAM-OPEN-ERROR      → IOException from openInput()
```

Paragraphs that exist only to open/close files, or that just set a flag and
exit, do not need their own methods — fold them into the relevant Java control
flow.

## Step-by-step translation sequence

1. **Read the copybooks first.** They define the record layouts and shared
   data structures that everything else depends on.
2. **Translate copybooks to model classes** (see guide 03). No logic yet.
3. **Translate the subprogram(s)** (see guide 04). Write unit tests
   immediately — the subprogram has no I/O, so it is easy to test in
   isolation.
4. **Translate the batch driver** (see guide 05). Stub the I/O interfaces.
5. **Implement platform I/O** (see guide 06). The interfaces from step 4
   drive what you need to implement.
6. **Add the z/OS EBCDIC buffer classes** if the translation must
   round-trip through real VSAM (see guide 07).
7. **Wire in coverage measurement and ratchet up to the threshold** (see
   guide 08). Coverage on the business-logic package surfaces untested
   COBOL paths — bracket boundaries, error returns, fall-through defaults
   — that the existing fixture set never exercised. Add tests until the
   `mvn verify` coverage gate passes; do not lower the threshold to
   accommodate gaps.
