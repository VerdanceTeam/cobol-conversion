# COBOL-to-Java Translation Skills

This directory contains pattern guides for translating IBM Enterprise COBOL
batch programs to portable, unit-tested Java. Every guide is derived from the
actual translation performed in this repository (`cbl/` → `java/`), so the
examples are real and the pitfalls are observed, not hypothetical.

## How to use these guides

Read them in order for a new translation project, or jump to the relevant
guide when you encounter a specific COBOL construct.

| Guide | What it covers |
|---|---|
| [01-translation-approach.md](01-translation-approach.md) | Overall strategy, layer model, what to preserve vs. modernize |
| [02-data-type-mapping.md](02-data-type-mapping.md) | COBOL PIC clause → Java type, including all numeric variants |
| [03-copybook-to-model.md](03-copybook-to-model.md) | 01-level copybook group → plain Java model class |
| [04-subprogram-to-class.md](04-subprogram-to-class.md) | CALL/LINKAGE subprogram → Java class with in-place parameter block |
| [05-batch-driver-to-processor.md](05-batch-driver-to-processor.md) | Main batch driver → Java processor with try-with-resources I/O |
| [06-platform-abstraction.md](06-platform-abstraction.md) | Abstract factory pattern for portable I/O (Unix, AWS, z/OS, …) |
| [07-zos-record-buffer.md](07-zos-record-buffer.md) | IBM Record Generator-style EBCDIC byte-buffer accessors for z/OS |
| [08-unit-testing.md](08-unit-testing.md) | Testing translated business logic; coverage gating; BigDecimal pitfalls |

## Scope of the worked example

| COBOL artifact | Java translation |
|---|---|
| `EMPREC.cpy` | `model/EmployeeRecord.java` |
| `TAXPARMS.cpy` | `model/TaxParms.java` |
| `FEDTAXCA.cbl` (subprogram) | `programs/FederalTaxCalculator.java` |
| `EMPTAXPR.cbl` (batch driver) | `programs/EmployeeTaxProcessor.java` |
| Record serialization | `interfaces/codecs/RecordCodec.java` |
| Codec factory on model | `model/EmployeeRecord.java#recordCodec(RecordFormat[, Charset])` |
| Sequential record I/O | `platforms/file/RecordStore.java` |
| Keyed reference lookup | `interfaces/stores/KeyedStore.java`, `platforms/file/StreamKeyedStore.java` |
| Report output | `interfaces/stores/ReportWriter.java` |
| Unix platform | `platforms/unix/UnixPlatformFactory.java`, `UnixReportWriter.java` |
| z/OS platform | `platforms/zos/ZosPlatformFactory.java`, `ZosReportWriter.java` |
| Separate buffer class (CICS COMMAREA / IBM RecGen style) | `platforms/zos/TaxParmsBuffer.java` |
| State tax reference file | `model/StateTaxRate.java`, `model/FlatStateTaxRate.java` |
