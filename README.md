# COBOL to Portable Java Translation

This is an example of **Phase 1 — Rewrite** from [Strike While the (Big) Iron's Hot](https://dev.to/sbwiley/strike-while-the-big-irons-hot-3mj) // [Mainframe Modernization Made Easier](https://verdance.co/insights/3ollkvq4fh92k43eup58vt/): direct COBOL-to-Java translation incorporating portability abstractions, verified by byte-for-byte input/output equivalency testing.

This repo provides:

1. **Portability Abstractions** — the classes and class hierarchy that allows the same set of business rules to run on any platform (for example by making VSAM interchangeable with a text file or Postgres database, and making objects initializable with either JSON or COBOL records).
2. **LLM Skill Documents** — [`skills/`](skills/README.md) intended to drive an LLM (or a human) through the same translation on another codebase.
3. **Project Progress and Impact Metrics** — [`inventory/`](./inventory/README.md) of programs, jobs, and triggers, plus a doc with progress and impact metrics, scalable for a real system of hundreds of jobs and thousands of programs.  

---

## Verification: 2 Methods

- **Input/Output Byte-level Comparison** — same input files run through both COBOL and Java, followed by a byte-level comparison [integrated into the batch job](cbl/jcl/EMP-TAX-PARALLEL.jcl). Input and output files can also be retrieved from the mainframe to run off z/OS, particularly useful if several GDGs of data are available. This is the gold standard.
- **Unit Tests & Coverage Gate** — `mvn verify` runs JaCoCo across the unit tests and the equivalence test, then fails the build if branch coverage on the business-logic package (`com.cobolconversion.programs`) drops below 80%. HTML report lands at `target/site/jacoco/index.html`.


---

## Layout

```
cbl/        COBOL source, copybooks, JCL (incl. parallel-test job), GnuCOBOL scripts
java/       Maven project — translated code, platform impls, tests
skills/     Reusable translation pattern guides for LLMs
inventory/  Project-level progress and impact tracking, technical artifact list
```

## Build & run

```bash
# COBOL reference (GnuCOBOL 3.x)
cd cbl && ./build.sh && ./run.sh

# Java translation (Java 8+, Maven)
cd java && mvn package -q && mvn test
java -jar target/emp-tax-proc-1.0-SNAPSHOT.jar
```
