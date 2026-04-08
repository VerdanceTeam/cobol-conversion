# COBOL to Java Translation Example

This project is a worked example of translating legacy COBOL code into portable,
unit-tested Java code. The domain is federal and state income tax withholding
calculation: a batch program reads employee records from a VSAM file, calls a
subprogram to compute each employee's annual federal withholding using 2025 IRS
tax brackets, looks up each employee's state tax rate from a reference file,
computes state withholding, and writes the updated records to an output file
along with a control report.

The project is intentionally simple so the focus stays on the translation process
rather than the business logic.

---

## Methodology

This translation follows the strategy described in the blog post
[Strike While the (Big) Iron's Hot](https://dev.to/sbwiley/strike-while-the-big-irons-hot-3mj),
which proposes a three-phase approach to mainframe modernization:

1. **Rewrite:** Translate COBOL programs into portable, unit-tested Java
2. **Replatform:** Move Java code from z/OS to the cloud
3. **Rearchitect:** Refactor and reshape for improved maintainability

This repository demonstrates **Phase 1**. The key design principles are:

- **Function and interface equivalence:** The Java programs produce identical
  outputs to the COBOL when given the same inputs. This enables parallel
  testing (see below) and protects against scope creep.
- **Platform abstraction:** All I/O is behind interfaces, so the same business
  logic runs on z/OS, Unix, or AWS without modification.
- **Unit test coverage:** Business logic is isolated from I/O and thoroughly
  tested with JUnit, providing a safety net that never existed for the COBOL.

### Three-layer model

COBOL programs conflate business logic, orchestration, and I/O in a single
source file. The Java translation separates them into three layers:

```
┌─────────────────────────────────────────────────┐
│  Business logic  (FederalTaxCalculator)         │  ← no I/O, no platform
│  Model objects   (EmployeeRecord, TaxParms)     │  ← plain data, no I/O
├─────────────────────────────────────────────────┤
│  Orchestration   (EmployeeTaxProcessor)         │  ← coordinates the above
├─────────────────────────────────────────────────┤
│  Platform I/O    (PlatformFactory + impls)      │  ← all file / network I/O
└─────────────────────────────────────────────────┘
```

### Codec pattern

Record serialization is owned by the model class, not the I/O layer. Each model
class (e.g., `EmployeeRecord`) provides static factory methods that return a
`TextCodec<T>` (for ASCII fixed-width or JSON) or `BinaryCodec<T>` (for EBCDIC
binary). The I/O stores (`TextFlatFileStore`, `BinaryFlatFileStore`) are generic
and format-agnostic — they accept any codec and simply delegate encoding and
decoding.

```java
// The model owns its own serialization formats:
TextCodec<EmployeeRecord>   ascii  = EmployeeRecord.textCodec(COBOL_FIXED);
TextCodec<EmployeeRecord>   json   = EmployeeRecord.textCodec(JSON);
BinaryCodec<EmployeeRecord> ebcdic = EmployeeRecord.binaryCodec();

// I/O stores are generic — the codec is injected:
IterableStore<EmployeeRecord> reader =
    TextFlatFileStore.forReading("input.dat", ascii);
```

This keeps I/O plumbing format-agnostic and lets you add a new wire format (e.g.,
Avro, Protobuf) by adding a codec method to the model class — no changes to the
stores or platform factories.

### Parallel testing

For batch-cycle programs like this one, parallel testing means running the Java
translation as an additional step whenever the COBOL runs, using the same inputs.
The COBOL output remains the system of record. After both programs have run, a
comparison job verifies that the Java output is byte-for-byte identical to the
COBOL output.

See `cbl/jcl/EMP-TAX-PARALLEL.jcl` for a sample z/OS JCL job that demonstrates
this pattern:

1. **COBOL step** — runs the COBOL program, producing the authoritative output
2. **JAVA step** — runs the Java translation against the same VSAM input
3. **COMPARE step** — uses SUPERC (ISRSUPC) to diff the two output datasets

Any mismatch means a translation defect exists and must be resolved before the
Java program can replace the COBOL. This provides a repeatable safety net that
avoids accidental production changes.

### Translation skills for LLMs

The `skills/` directory contains pattern guides for using LLMs (like Claude) to
perform COBOL-to-Java translations. Each guide covers a specific translation
pattern derived from the actual translation in this repository. See
[skills/README.md](skills/README.md) for the full index.

---

## Repository Structure

```
cobol-conversion/
├── cbl/                        # COBOL source and tooling
│   ├── copy/                   # Copybooks (shared record/parm layouts)
│   │   ├── EMPREC.cpy          # Employee record layout (201 bytes)
│   │   └── TAXPARMS.cpy        # Tax calculation parameter block
│   ├── src/                    # COBOL programs
│   │   ├── EMPTAXPR.cbl        # Main batch driver  (PROGRAM-ID: EMPTAXPR)
│   │   └── FEDTAXCA.cbl        # Tax calculation subprogram  (PROGRAM-ID: FEDTAXCA)
│   ├── jcl/                    # z/OS JCL
│   │   ├── EMP-TAX-PROC.jcl    # Production job
│   │   └── EMP-TAX-PARALLEL.jcl  # Parallel testing job (COBOL vs Java)
│   ├── state_tax_rates.tsv     # State tax reference data (tab-separated)
│   ├── build/                  # Compiled output (generated, not committed)
│   ├── testdata/               # Generated test input/output (not committed)
│   ├── build.sh                # Compile with GnuCOBOL
│   └── run.sh                  # Generate test data and run
├── java/                       # Java translation (Maven; see Java section below)
└── skills/                     # LLM translation pattern guides
```

---

## COBOL Programs

### `EMPTAXPR.cbl` — Batch Driver

Reads all records from a KSDS VSAM employee file sequentially (start browse),
calls `FEDTAXCA` for each record to compute federal withholding, looks up the
employee's state tax rate from a reference file and computes state withholding,
writes the updated record to a sequential output file, and produces a formatted
control report with totals.

**Key design points:**
- VSAM KSDS sequential browse (`ACCESS MODE DYNAMIC`, `START KEY >= LOW-VALUES`,
  `READ NEXT`) — adapted to `LINE SEQUENTIAL` for GnuCOBOL
- Employee record layout is shared via the `EMPREC` copybook
- Tax parameter block is shared via the `TAXPARMS` copybook
- State tax rates loaded from a reference file into a WORKING-STORAGE table at
  initialization, then looked up by state code during processing
- Abend-flag pattern for clean error handling without exceptions

### `FEDTAXCA.cbl` — Tax Calculation Subprogram

Accepts a single `TAX-PARMS` block via the `LINKAGE SECTION`, computes annual
federal income tax withholding using the 2025 IRS single-filer brackets (10%–37%),
and returns the withholding amount, effective rate, and a return code.

**2025 tax brackets used (single filer):**

| Rate | Income range |
|------|-------------|
| 10% | $0 – $11,925 |
| 12% | $11,925 – $48,475 |
| 22% | $48,475 – $103,350 |
| 24% | $103,350 – $197,300 |
| 32% | $197,300 – $250,525 |
| 35% | $250,525 – $626,350 |
| 37% | Over $626,350 |

---

## COBOL — Prerequisites

Install [GnuCOBOL](https://gnucobol.sourceforge.io/) (tested with 3.x):

```bash
# Debian / Ubuntu / WSL
sudo apt install gnucobol

# macOS (Homebrew)
brew install gnu-cobol
```

Verify:

```bash
cobc --version
```

---

## COBOL — Build

```bash
cd cbl
./build.sh
```

This compiles `FEDTAXCA` as a relocatable object, then compiles and
statically links `EMPTAXPR` against it, producing `cbl/build/emp-tax-proc`.

---

## COBOL — Run

```bash
cd cbl
./run.sh
```

`run.sh` does four things:

1. **Generates** state tax rate reference records into
   `cbl/testdata/STATE_TAX_RATES.dat` (7-byte fixed-width records)
2. **Generates** five sample employee records into `cbl/testdata/EMPVSAM.dat`
   (fixed-width, 201 bytes per record, matching `EMPREC.cpy`)
3. **Runs** `./build/emp-tax-proc` from the `cbl/` directory
   (the program resolves `testdata/` paths relative to the working directory)
4. **Displays** the updated output records and the control report

### Expected output

```
* JOB:    EMPTAXPR      DATE: YYYYMMDD
* EMPLOYEE FEDERAL AND STATE WITHHOLDING CALCULATION REPORT
EMP-ID    NAME                              SALARY        FED-TAX      STATE-TAX EFF-RATE  STATUS
---------------------------------------------------------------------------...
000000001 SMITH                         $75,000.00     $11,414.00      $6,975.00 15.219% OK
000000002 JOHNSON                      $125,000.00     $22,847.50          $0.00 18.278% OK
000000003 WILLIAMS                      $45,000.00      $5,161.50      $3,082.50 11.470% OK
000000004 BROWN                        $200,000.00     $41,063.50          $0.00 20.532% OK
000000005 JONES                         $30,000.00      $3,361.50      $1,485.00 11.205% OK
---------------------------------------------------------------------------...
* TOTALS:       5 READ       5 WRITTEN       0 ERRORS   $475,000.00 SALARY   $83,848.00 FED-WHLD   $11,542.50 ST-WHLD
```

---

## z/OS / Mainframe Notes

The COBOL source is written for IBM Enterprise COBOL on z/OS. The GnuCOBOL
build makes two portability adaptations:

| z/OS original | GnuCOBOL adaptation |
|---|---|
| `ORGANIZATION IS INDEXED` (VSAM KSDS) | `ORGANIZATION IS LINE SEQUENTIAL` |
| `START KEY >= LOW-VALUES` / `READ NEXT` | Plain `READ` (sequential from top) |
| DD-name `ASSIGN TO EMPVSAM` | Literal path `ASSIGN TO "testdata/EMPVSAM.dat"` |

To run on a real mainframe, revert those three points and submit
`cbl/jcl/EMP-TAX-PROC.jcl` after updating the DSN values to match your
environment.

---

## Java

A Maven project under `java/` containing a complete Java translation of both COBOL programs,
with a platform abstraction layer that supports Unix/local, z/OS, and AWS runtimes.

### Build & Run (Java)

```bash
cd java
mvn package -q
java -jar target/emp-tax-proc-1.0-SNAPSHOT.jar [inputFile [outputFile [reportFile [ratesFile]]]]
```

Defaults point at `../cbl/testdata/EMPVSAM.dat` for input and
`../cbl/state_tax_rates.tsv` for state tax rates (run `cbl/run.sh` first to
generate the employee input data).

### Java Directory Structure

```
java/
├── pom.xml                                 # Maven build; Java 8; JUnit Jupiter 5; AWS SDK v2
└── src/
    ├── main/java/com/cobolconversion/
    │   ├── interfaces/
    │   │   ├── codecs/
    │   │   │   ├── BinaryCodec.java        # Codec for fixed-length binary (EBCDIC) records
    │   │   │   └── TextCodec.java          # Codec for text-based records (COBOL fixed-width, JSON)
    │   │   └── stores/
    │   │       ├── IterableStore.java       # Sequential read/write store (models COBOL file I/O)
    │   │       ├── KeyedStore.java          # On-demand keyed lookup (models VSAM KSDS READ KEY=)
    │   │       └── ReportWriter.java        # Line-oriented report writer (models COBOL SYSOUT)
    │   ├── model/
    │   │   ├── EmployeeRecord.java         # Java equivalent of EMPREC.cpy (201-byte record)
    │   │   │                               #   Supports COBOL_FIXED, JSON, and EBCDIC formats
    │   │   ├── TaxParms.java               # Java equivalent of TAXPARMS.cpy (input/output parms)
    │   │   ├── StateTaxRate.java           # Interface: state tax rate lookup result
    │   │   ├── FlatStateTaxRate.java       # Flat-rate implementation; provides tsvFormat/positionalFormat
    │   │   └── RecordFormat.java           # Enum: COBOL_FIXED | JSON | EBCDIC
    │   ├── platforms/
    │   │   ├── PlatformFactory.java        # Abstract singleton factory; auto-detects unix/aws/zos
    │   │   ├── file/                       # Format-agnostic file I/O (shared across platforms)
    │   │   │   ├── TextFlatFileStore.java   # IterableStore backed by a text file + TextCodec
    │   │   │   ├── BinaryFlatFileStore.java # IterableStore backed by a binary file + BinaryCodec
    │   │   │   └── StreamKeyedStore.java    # KeyedStore backed by a file stream + pluggable format
    │   │   ├── unix/
    │   │   │   ├── UnixPlatformFactory.java  # Uses COBOL_FIXED text files; default platform
    │   │   │   └── UnixReportWriter.java     # Writes report to a plain text file
    │   │   ├── aws/
    │   │   │   ├── AwsPlatformFactory.java   # S3 input/output; report uploaded on close()
    │   │   │   └── AwsReportWriter.java      # Buffers report in memory; uploads to S3 on close()
    │   │   └── zos/
    │   │       ├── ZosPlatformFactory.java   # Uses EBCDIC binary files; supports JZOS ZFile DDs
    │   │       ├── ZosReportWriter.java      # Routes to stdout, USS file, or JZOS SYSOUT
    │   │       └── TaxParmsBuffer.java       # 30-byte EBCDIC buffer for TAX-PARMS linkage block
    │   └── programs/
    │       ├── FederalTaxCalculator.java   # Translation of FEDTAXCA.cbl; pure calculation, no I/O
    │       └── EmployeeTaxProcessor.java   # Translation of EMPTAXPR.cbl; main batch entry point
    └── test/java/com/cobolconversion/programs/
        ├── FederalTaxCalculatorTest.java   # 17 unit tests; verifies bracket math against COBOL output
        └── EmployeeTaxProcessorTest.java   # 19 unit tests; uses in-memory fakes for all I/O
```

### Translation Status

| Component | COBOL source | Java class | Status |
|---|---|---|---|
| Tax calculation | `FEDTAXCA.cbl` | `FederalTaxCalculator` | Complete — 17 tests passing |
| Batch driver | `EMPTAXPR.cbl` | `EmployeeTaxProcessor` | Complete — 19 tests passing |
| Employee record | `EMPREC.cpy` | `EmployeeRecord` | Complete — COBOL_FIXED, JSON, EBCDIC |
| Tax parm block | `TAXPARMS.cpy` | `TaxParms` + `TaxParmsBuffer` | Complete |
| State tax rates | `state_tax_rates.tsv` | `StateTaxRate` / `FlatStateTaxRate` | Complete |
| Unix I/O | — | `UnixPlatformFactory` | Complete |
| z/OS I/O | — | `ZosPlatformFactory` | Complete |
| AWS I/O | — | `AwsPlatformFactory` | Partial — S3 employee I/O and report complete; `openStateTaxRates` not yet implemented |

### Outstanding Work

- **AWS state tax rates**: `AwsPlatformFactory.openStateTaxRates()` throws `UnsupportedOperationException`.
  Options: stream the TSV from S3 using `FlatStateTaxRate.tsvFormat()`, or use DynamoDB for keyed lookup.
