# 08 — Unit Testing Translated Business Logic

## The opportunity

COBOL business logic has almost always never been unit-tested — it lives
inside a batch program that requires a full job execution to run. The Java
translation is the opportunity to add the tests that should have always existed.

If the business logic class has no I/O and no platform dependencies (which it
won't, if you followed guides 04 and 06), it can be tested with plain JUnit
with zero infrastructure.

## Test at bracket/range boundaries

Most COBOL business logic involves tables, ranges, or brackets (tax rates,
pay grades, discount tiers, etc.). Test every boundary, not just the middle:

| Boundary type | What to test |
|---|---|
| Below first bracket | Zero or minimum input |
| Exactly at a bracket floor | First dollar in the bracket |
| Just below a bracket ceiling | Last dollar in the bracket |
| Exactly at ceiling | First dollar of the next bracket |
| Top bracket | Maximum / very large value |
| Invalid inputs | Negative values, invalid codes |

```java
// FederalTaxCalculatorTest.java — excerpt

@Test void bracket1_midRange() {
    // $6,000 * 10% = $600.00
    TaxParms p = parms("6000.00", 'S');
    calculator.calculate(p);
    assertEquals(new BigDecimal("600.00"), p.getWithholding());
}

@Test void bracket2_atFloor() {
    // $11,925.00 — exactly at the 12% bracket floor
    // base $1,192.50 + ($0.00 * 12%) = $1,192.50
    TaxParms p = parms("11925.00", 'S');
    calculator.calculate(p);
    assertEquals(new BigDecimal("1192.50"), p.getWithholding());
}

@Test void bracket2_justBelowCeiling() {
    // $48,474.99 — last dollar in the 12% bracket
    TaxParms p = parms("48474.99", 'S');
    calculator.calculate(p);
    assertEquals(RC_SUCCESS, p.getReturnCode());
}
```

## Cross-check against known COBOL output

Run the COBOL program against sample data first (use the `cbl/run.sh` script).
Use those exact output values as your expected values in Java tests. This
gives you a regression guarantee: if the Java output ever diverges from the
COBOL output for the same inputs, a test will catch it.

Example: the COBOL run script produces this for Smith ($75,000):
```
000000001 SMITH    $75,000.00    $11,414.00  15.219%  OK
```

The corresponding Java test:
```java
@Test void smithSalary() {
    TaxParms p = parms("75000.00", 'S');
    calculator.calculate(p);
    assertEquals(new BigDecimal("11414.00"), p.getWithholding());
    // effective rate: 11414 / 75000 = 0.15219 (rounded to 5 decimal places)
    assertEquals(0, p.getEffectiveRate().compareTo(new BigDecimal("0.15219")));
}
```

## BigDecimal equality — the scale trap

`BigDecimal.equals()` considers both value and scale. Two BigDecimals with the
same numeric value but different scales are **not** equal by `equals()`:

```java
new BigDecimal("0.00").equals(new BigDecimal("0"))       // false — scale 2 vs 0
new BigDecimal("0.00000").equals(BigDecimal.ZERO)        // false — scale 5 vs 0
new BigDecimal("1192.50").equals(new BigDecimal("1192.5")) // false — scale 2 vs 1
```

**Rule:** Use `assertEquals(expected, actual)` only when you control the scale
of both sides (e.g., both come from `new BigDecimal("1192.50")`).

Use `compareTo` when the scale of the result might differ from the expected:

```java
// When testing a zero result that might be scale 0 or scale 5:
assertEquals(0, result.compareTo(BigDecimal.ZERO));

// When testing a computed result with known scale:
assertEquals(new BigDecimal("11414.00"), p.getWithholding());   // safe — scale 2
```

In this project, all non-zero outputs of `FederalTaxCalculator` have explicit
scale from `setScale(2, HALF_UP)` or `divide(..., 5, HALF_UP)`, so
`assertEquals` with a scale-matched literal is safe. The zero case
(`zeroSalaryProducesZeroWithholding`) uses `compareTo` because the zero
is set as `BigDecimal.ZERO` (scale 0), which would fail `assertEquals` against
`new BigDecimal("0.00000")` (scale 5).

## Test helpers — reduce boilerplate

A private helper that constructs a `TaxParms` from a string salary and char
status eliminates repeated construction noise:

```java
private static TaxParms parms(String salary, char status) {
    TaxParms p = new TaxParms();
    p.setAnnualSalary(new BigDecimal(salary));
    p.setFilingStatus(status);
    return p;
}
```

## What to test — coverage checklist for a tax calculator

- [ ] Zero salary → zero withholding, zero effective rate, RC_SUCCESS
- [ ] One test per bracket: value in the middle of the bracket
- [ ] Boundary: exactly at each bracket floor
- [ ] Boundary: at the ceiling of each bracket (first dollar of next bracket)
- [ ] Top bracket (salary above all ceilings)
- [ ] Each valid filing status (S, M, P, H) — even if all produce the same result
- [ ] Invalid salary (negative) → RC_INVALID_SALARY, no withholding computed
- [ ] Invalid filing status (unrecognised char) → RC_INVALID_STATUS
- [ ] Known COBOL output values: one test per employee in the sample data

## Testing the batch processor — EmployeeTaxProcessor

`EmployeeTaxProcessor` has I/O dependencies (reader, writer, report, rate store)
that it receives through `PlatformFactory`. The test strategy is to inject
in-memory fakes through an anonymous `PlatformFactory` subclass. No file
system access is required.

The `Fixture` inner class wires the processor, runs it, and exposes
the captured output for assertions:

```java
private static class Fixture {

    private final List<EmployeeRecord>              inputRecords;
    private final Map<String, StateTaxRate>         rates;
    private final ListIterableStore<EmployeeRecord> outputStore  = new ListIterableStore<>();
    private final ListReportWriter                  reportWriter = new ListReportWriter();

    Fixture(List<EmployeeRecord> inputRecords) {
        this(inputRecords, Collections.<String, StateTaxRate>emptyMap());
    }

    Fixture(List<EmployeeRecord> inputRecords, Map<String, StateTaxRate> rates) {
        this.inputRecords = inputRecords;
        this.rates        = rates;
    }

    void run() throws IOException {
        PlatformFactory factory = new PlatformFactory() {
            @Override public IterableStore<EmployeeRecord> openInput(String s)   { return new ListIterableStore<>(inputRecords); }
            @Override public IterableStore<EmployeeRecord> openOutput(String s)  { return outputStore; }
            @Override public ReportWriter                  openReport(String s)  { return reportWriter; }
            @Override public KeyedStore<StateTaxRate>      openStateTaxRates(String s) {
                return KeyedStore.ofMap(rates, StateTaxRate::getStateCode);
            }
        };
        new EmployeeTaxProcessor(factory)
            .process("input", "output", "report", "rates");
    }

    List<EmployeeRecord> writtenRecords() { return outputStore.written; }
    List<String>         reportLines()    { return reportWriter.lines; }
}
```

The `KeyedStore.ofMap()` factory wraps a `Map<String, M>` as a `KeyedStore<M>`
with no file I/O — the same interface the production code uses. See guide 06
for the full platform abstraction pattern.

## What to test — coverage checklist for the batch processor

- [ ] Happy path: all records read, all records written, counters match
- [ ] Totals line: salary sum, withholding sum match known COBOL output
- [ ] Output records have `lastUpdated` set to today's date (YYYYMMDD format)
- [ ] Error counting: invalid salary → RC_INVALID_SALARY counted as error
- [ ] Error counting: invalid filing status → RC_INVALID_STATUS counted as error
- [ ] Error records: still written to output (mirroring COBOL behaviour)
- [ ] Error records: excluded from salary totals
- [ ] Error message: appears in the report with the employee ID
- [ ] Empty input: zero totals, zero errors, empty output
- [ ] Report structure: starts with job header (`EMPTAXPR`), ends with TOTALS line
- [ ] State withholding: known rate × salary = expected amount on written record
- [ ] Zero-rate state: withholding is `$0.00` (not null)
- [ ] Unknown state code: zero withholding + WARN line in report
- [ ] Missing state code: zero withholding, no warning

## Test isolation

Because `FederalTaxCalculator` has no static state, simply `new FederalTaxCalculator()`
in a `@BeforeEach` method. No mocks, no setup, no teardown.

```java
class FederalTaxCalculatorTest {
    private FederalTaxCalculator calculator;

    @BeforeEach
    void setUp() {
        calculator = new FederalTaxCalculator();
    }

    @Test void ...
}
```

## Code coverage — make it a standard step

Coverage measurement runs alongside the unit tests on every build. The goal is
not a vanity number; it is to **surface untested business-logic paths** in the
translated programs so they can be remediated before cutover.

### Wiring (Maven + JaCoCo)

Add the JaCoCo plugin to `pom.xml`. Three executions:

| Execution | Phase | Purpose |
|---|---|---|
| `prepare-agent` | (auto) | Attaches the JaCoCo agent to the Surefire JVM |
| `report` | `test` | Writes `target/site/jacoco/index.html` after tests run |
| `check` | `verify` | Fails the build when the business-logic package drops below threshold |

The `check` rule is scoped to `com.cobolconversion.programs` — the package that
holds translated COBOL business rules (the subprogram class and the batch
processor). Coverage in I/O, model, and platform packages is reported but not
gated; gaps there are usually intentional (e.g. AWS SDK glue tested by
integration, not unit).

```xml
<execution>
    <id>check-programs-coverage</id>
    <phase>verify</phase>
    <goals><goal>check</goal></goals>
    <configuration>
        <rules>
            <rule>
                <element>PACKAGE</element>
                <includes>
                    <include>com.cobolconversion.programs</include>
                </includes>
                <limits>
                    <limit>
                        <counter>LINE</counter>
                        <value>COVEREDRATIO</value>
                        <minimum>0.90</minimum>
                    </limit>
                    <limit>
                        <counter>BRANCH</counter>
                        <value>COVEREDRATIO</value>
                        <minimum>0.80</minimum>
                    </limit>
                </limits>
            </rule>
        </rules>
    </configuration>
</execution>
```

Adapt the package include for other codebases — point it at whichever package
holds the translated subprograms and batch drivers.

### Running it

```bash
mvn test                     # runs tests, produces report at target/site/jacoco/index.html
mvn verify                   # additionally runs the coverage check; fails on gap
```

### Reading the report

Open `target/site/jacoco/index.html` and drill into the `programs` package.
Look for:

- **Red lines** — never executed. For translated COBOL, these usually map to
  one of: an unreached error branch (`RC_INVALID_*`), an unreached COBOL
  paragraph fall-through, or dead code that the original program could enter
  but no fixture exercises.
- **Yellow lines (partial branch coverage)** — one direction of a conditional
  not taken. For tax/range logic, this often means a bracket boundary that
  fixtures step over rather than land on.

Each gap is a missing test case in the boundary checklist above. Add the test,
re-run, repeat until the build's `check` goal passes.

### Coverage from the equivalence test

`CobolJavaEquivalenceTest` runs in the Surefire JVM, so its execution is
included in the same `target/jacoco.exec` as the unit tests. Comparing
`programs/` coverage from unit tests alone vs. unit tests + equivalence test
shows which branches the COBOL-derived input fixtures actually exercise — gaps
there indicate input cases the parallel test does not yet cover, which would
weaken its value as a cutover gate.

To split the two: move `CobolJavaEquivalenceTest` to a Failsafe IT phase and
add a second JaCoCo execution writing to a separate `destFile`.

### Ratcheting the threshold

Start at the threshold the current test suite already meets, then raise it as
gaps are remediated. Lowering it should be a deliberate, reviewed decision —
not the path of least resistance when a new test fails.

## What not to test at the unit level

- File I/O (reader/writer implementations): these require integration tests
  against real or temporary files
- Platform detection logic: test by injecting a known factory via
  `PlatformFactory.setInstance()`
- EBCDIC encoding in the z/OS buffer classes: test by round-tripping a
  known value through `TaxParmsBuffer` (set via setter, read via getter)
  and asserting equality — no real VSAM access needed
