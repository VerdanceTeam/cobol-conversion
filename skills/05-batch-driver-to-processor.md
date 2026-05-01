# 05 — Batch Driver to Processor

## The COBOL pattern

A COBOL batch driver:
- OPENs files, checks FILE STATUS, sets an ABEND flag on failure
- READs records in a `PERFORM UNTIL END-OF-FILE` loop
- CALLs subprograms per record
- WRITEs output records
- WRITEs report lines
- COSEs files in 3000-FINALIZE

All file handles, counters, and work areas live in WORKING-STORAGE.

## The Java translation

The driver becomes a class whose `process()` method:
- Receives platform-neutral source/destination descriptors (file paths, S3 URIs, etc.)
- Obtains I/O objects from a `PlatformFactory` (see guide 06)
- Uses try-with-resources for all I/O — `OPEN`/`CLOSE` become automatic
- Replaces `PERFORM UNTIL EOF` with `while (reader.hasNext())`
- Replaces FILE STATUS error handling with IOException propagation
- Replaces the ABEND flag with normal Java control flow

## File lifecycle — OPEN/CLOSE → try-with-resources

```cobol
* COBOL
OPEN INPUT  EMPLOYEE-VSAM-FILE
IF NOT VSAM-SUCCESS
    PERFORM 9100-VSAM-OPEN-ERROR
    SET ABEND-REQUESTED TO TRUE
    EXIT PARAGRAPH
END-IF
...
3000-FINALIZE.
    CLOSE EMPLOYEE-VSAM-FILE
    CLOSE EMPLOYEE-OUTPUT-FILE
    CLOSE REPORT-FILE.
```

```java
// Java: open failures throw IOException; close is guaranteed by try-with-resources
try (IterableStore<EmployeeRecord> reader     = factory.openInput(inputSource);
     IterableStore<EmployeeRecord> writer     = factory.openOutput(outputDest);
     ReportWriter                  report     = factory.openReport(reportDest);
     KeyedStore<StateTaxRate>      stateTaxes = factory.openStateTaxRates(ratePath)) {

    writeHeaders(report, today);
    while (reader.hasNext()) {
        EmployeeRecord record = reader.readNext();
        processFederalTax(record, today, report);     // 2100-CALL-TAX-CALC
        processStateTax(record, stateTaxes, report);  // 2110-LOOKUP-STATE-TAX
        writer.write(record);
        writeDetailLine(report, record);
    }
    writeTotals(report);
}   // all four close() calls happen here, even on exception
```

## READ loop — PERFORM UNTIL EOF

```cobol
2000-PROCESS-VSAM.
    READ EMPLOYEE-VSAM-FILE
        AT END
            SET END-OF-VSAM-FILE TO TRUE
        NOT AT END
            PERFORM 2100-CALL-TAX-CALC
            PERFORM 2200-WRITE-OUTPUT
            PERFORM 2300-WRITE-DETAIL-LINE
    END-READ.
```

```java
while (reader.hasNext()) {
    EmployeeRecord record = reader.readNext();
    recordsRead++;
    processRecord(record, today, report);  // 2100-CALL-TAX-CALC
    writer.write(record);                  // 2200-WRITE-OUTPUT
    recordsWritten++;
    writeDetailLine(report, record);       // 2300-WRITE-DETAIL-LINE
}
```

## Counters — WS-COUNTERS

```cobol
01  WS-COUNTERS.
    05  WS-RECORDS-READ      PIC 9(7)   VALUE 0.
    05  WS-RECORDS-WRITTEN   PIC 9(7)   VALUE 0.
    05  WS-CALC-ERRORS       PIC 9(7)   VALUE 0.
    05  WS-TOTAL-SALARY      PIC 9(13)V99 VALUE 0.
    05  WS-TOTAL-WITHHOLDING PIC 9(13)V99 VALUE 0.
```

```java
// Instance fields on the processor class; reset at start of process()
private int        recordsRead;
private int        recordsWritten;
private int        calcErrors;
private BigDecimal totalSalary;
private BigDecimal totalWithholding;
private BigDecimal totalStateWithholding;   // add counters as needed
```

Initialise them explicitly at the top of `process()`, not in a constructor —
the class may be reused across multiple `process()` calls.

## ABEND flag → IOException

COBOL uses an ABEND flag to propagate errors because it cannot throw exceptions.
Java can. Let errors propagate naturally:

```cobol
* COBOL
IF NOT OUT-SUCCESS
    PERFORM 9210-OUT-WRITE-ERROR
    SET ABEND-REQUESTED TO TRUE
END-IF.
```

```java
// Java: writer.write() throws IOException on failure
// EmployeeTaxProcessor does not catch it — it propagates to the caller
writer.write(record);
```

Error paragraphs (9100–9400) translate to `IOException` messages, not separate
methods:

```cobol
9100-VSAM-OPEN-ERROR.
    STRING 'VSAM OPEN FAILED. FILE STATUS=' WS-VSAM-STATUS
           DELIMITED SIZE INTO WS-EL-MESSAGE
    DISPLAY WS-ERROR-LINE.
```

```java
// In openInput():
throw new IOException("VSAM open failed for: " + source);
```

## CALL subprogram → method call

```cobol
2100-CALL-TAX-CALC.
    MOVE ER-ANNUAL-SALARY TO TP-ANNUAL-SALARY
    MOVE ER-FILING-STATUS TO TP-FILING-STATUS
    MOVE 0                TO TP-WITHHOLDING
    MOVE 0                TO TP-EFFECTIVE-RATE
    MOVE 0                TO TP-RETURN-CODE
    CALL 'FEDTAXCA'       USING TAX-PARMS
    MOVE TP-WITHHOLDING   TO ER-FED-WITHHOLDING
    MOVE TP-EFFECTIVE-RATE TO ER-EFFECTIVE-RATE
    MOVE TP-RETURN-CODE   TO ER-CALC-RETURN-CODE
    MOVE WS-DATE-DISPLAY  TO ER-LAST-UPDATED
```

```java
private void processFederalTax(EmployeeRecord record, String today, ReportWriter report)
        throws IOException {
    TaxParms parms = new TaxParms();
    parms.setAnnualSalary(record.getAnnualSalary());   // MOVE ER → TP (input)
    parms.setFilingStatus(record.getFilingStatus());

    calculator.calculate(parms);                        // CALL 'FEDTAXCA'

    record.setFedWithholding(parms.getWithholding());   // MOVE TP → ER (output)
    record.setEffectiveRate(parms.getEffectiveRate());
    record.setCalcReturnCode(parms.getReturnCode());
    record.setLastUpdated(today);
    ...
}
```

## Reference file lookup — keyed access → KeyedStore.get()

COBOL batch programs look up a reference record by key in one of two common
shapes:

1. **Keyed VSAM read.** A KSDS reference file with `READ … KEY = key` and
   `INVALID KEY` semantics — true random access.

   ```cobol
   2110-LOOKUP-STATE-TAX.
       MOVE ER-STATE-CODE TO WS-STATE-KEY
       READ STATE-TAX-FILE KEY = WS-STATE-KEY
           INVALID KEY
               PERFORM 2111-UNKNOWN-STATE
           NOT INVALID KEY
               MOVE ST-RATE TO WS-CURRENT-RATE
       END-READ.
   ```

2. **Load-and-scan.** A small reference file is read sequentially into a
   WORKING-STORAGE table at startup (`PERFORM VARYING …` reads), then each
   per-record lookup walks that table to find a matching key.

Both shapes translate to the same `KeyedStore<M>` interface; only the
implementation differs. Choose based on the source platform's strengths —
a `StreamKeyedStore` scans a flat file from the start on every call (good
for small reference tables on Unix and z/OS USS), a JZOS ZFile opened with
`ACCESS=KEYED` provides O(log n) random reads against a real KSDS, and a
`DynamoDbKeyedStore` does the same against a NoSQL table on AWS. The
processor writes the same `rateStore.get(code)` call regardless.

In Java, translate to a `KeyedStore.get()` call. `KeyedStore` opens the
source fresh on every call, decodes records using a format supplied at
construction time, and returns the first record whose key matches:

```java
private void processStateTax(EmployeeRecord record,
                              KeyedStore<StateTaxRate> rateStore,
                              ReportWriter report) throws IOException {
    String code = record.getStateCode();
    if (code == null || code.isEmpty()) {
        record.setStateWithholding(BigDecimal.ZERO);
        return;
    }

    StateTaxRate rate = rateStore.get(code);   // READ STATE-TAX-FILE KEY = code
    if (rate == null) {
        report.writeLine("** WARN: unknown state code '" + code + "'");
        record.setStateWithholding(BigDecimal.ZERO);
        return;
    }

    BigDecimal stateWithholding = rate.computeWithholding(record.getAnnualSalary());
    record.setStateWithholding(stateWithholding);
    totalStateWithholding = totalStateWithholding.add(stateWithholding);
}
```

The `KeyedStore` is format-agnostic. The model class provides the Format
implementation — one per wire format. The platform factory wires them up:

```java
// Unix: tab-separated text file (via StreamKeyedStore + tsvFormat)
factory.openStateTaxRates(path)
// → new StreamKeyedStore<>(path, FlatStateTaxRate.tsvFormat(), StateTaxRate::getStateCode)

// z/OS: 7-byte EBCDIC fixed-format dataset (via StreamKeyedStore + positionalFormat)
factory.openStateTaxRates(path)
// → new StreamKeyedStore<>(path, FlatStateTaxRate.positionalFormat(), StateTaxRate::getStateCode)
```

See guide 06 for the full platform abstraction pattern, including the codec
design that keeps I/O stores format-agnostic.

## Report formatting — PICTURE edit clauses

COBOL uses PICTURE edit clauses ($$$,$$9.99, ZZZ,ZZ9, etc.) to format report
lines. Translate to `String.format()`:

| COBOL picture | Java format |
|---|---|
| `$$$,$$$,$$9.99` | `String.format("$%,.2f", amount)` |
| `ZZZ,ZZ9` (suppress leading zeros) | `String.format("%,d", count)` |
| `Z9.999%%` (percentage) | `String.format("%6.3f%%", pct)` |
| `PIC X(9)` left-justified | `String.format("%-9s", value)` |
| `PIC X(14)` right-justified | `String.format("%14s", value)` |

The `*` REPORT-HEADER prefix and `ALL '-'` separator lines translate directly:

```java
report.writeLine("* EMPLOYEE FEDERAL WITHHOLDING CALCULATION REPORT");
report.writeLine(repeat('-', REPORT_WIDTH));
```

## Platform injection

The processor receives a `PlatformFactory` through its constructor. This means
the same processor class works on Unix, AWS, and z/OS without modification —
only the factory changes:

```java
// Production
PlatformFactory factory = PlatformFactory.getInstance();   // auto-detects platform
new EmployeeTaxProcessor(factory).process(input, output, report, rates);

// Test
PlatformFactory factory = new UnixPlatformFactory();
new EmployeeTaxProcessor(factory).process(testInput, testOutput, testReport, testRates);
```

See guide 06 for the full factory pattern, including the codec design that
keeps I/O stores format-agnostic.
