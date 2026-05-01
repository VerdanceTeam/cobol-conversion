# 06 — Platform Abstraction

## The problem

COBOL programs reference files by DD name (`EMPVSAM`, `EMPTAXO`, `SYSOUT`).
The JCL maps DD names to physical data sets. This is a form of dependency
injection: the program code does not know or care whether the data set is a
VSAM cluster, a sequential file, or a tape.

The Java translation needs the same separation. The business logic must not
contain `new FileInputStream(...)` or AWS SDK calls — it should receive I/O
objects through an interface, just as COBOL receives them through DD names.

## The interface layer

### Sequential I/O — IterableStore

Models COBOL `OPEN INPUT`/`OPEN OUTPUT` followed by sequential
`READ`/`WRITE` operations.

```java
// interfaces/stores/IterableStore.java
public interface IterableStore<T> extends Closeable {
    boolean hasNext() throws IOException;   // OPEN INPUT → sequential read
    T       readNext() throws IOException;
    void    write(T record) throws IOException; // OPEN OUTPUT → sequential write
}
```

### Report output — ReportWriter

Models COBOL `WRITE REPORT-RECORD` (line-oriented, write-only output).

```java
// interfaces/stores/ReportWriter.java
public interface ReportWriter extends Closeable {
    void writeLine(String line) throws IOException;
}
```

### Keyed lookup — KeyedStore

Models COBOL `READ FILE KEY = key` for VSAM KSDS reference files. Used for
reference data lookups during processing (e.g., a state tax rate table).

```java
// interfaces/stores/KeyedStore.java
public interface KeyedStore<M> extends AutoCloseable {
    M get(String key) throws IOException;   // READ FILE KEY = key

    // For unit tests — no file I/O
    static <M> KeyedStore<M> ofMap(Map<String, M> map, Function<M, String> keyOf) { ... }
}
```

Implementations opened for only one direction throw
`UnsupportedOperationException` for the unsupported methods. The factory
method name (`openInput` vs `openOutput`) is the primary signal of access mode.

## The codec pattern

Record serialization is owned by the **model class**, not the I/O layer. The
codec API is a single stream-based interface — the codec owns its own
framing (fixed-length, RDW-prefixed, line-terminated), so one store class
handles every format.

```java
// interfaces/codecs/RecordCodec.java
public interface RecordCodec<T> {
    T    decode(InputStream in) throws IOException;     // null at EOF
    void encode(T record, OutputStream out) throws IOException;
}
```

The model class exposes a single codec factory parameterised by `RecordFormat`
and (optionally) `Charset`. The format selects framing only — field encodings
(PIC X, DISPLAY zoned, COMP-3 packed, COMP binary) live in the model's
per-field accessors, exactly the way a COBOL copybook describes a record.
Adding a COMP-3 field is a per-field change to the model and never adds a
new `RecordFormat` value.

```java
public enum RecordFormat {
    COBOL_FIXED,      // RECFM=F / FB; or LINE SEQUENTIAL with non-EBCDIC charset
    COBOL_VARIABLE,   // RECFM=V / VB with RDW prefix
    JSON              // line-delimited NDJSON, UTF-8
}

public class EmployeeRecord {
    public static RecordCodec<EmployeeRecord> recordCodec(RecordFormat fmt)              { ... }
    public static RecordCodec<EmployeeRecord> recordCodec(RecordFormat fmt, Charset cs)  { ... }
}
```

For `COBOL_FIXED`, charset selects framing automatically: a charset whose
`'\n'` encodes to byte `0x0A` (US-ASCII, UTF-8) gets LINE SEQUENTIAL framing
(LF-terminated, trailing-blank stripped on encode, padded on decode); a
charset whose `'\n'` encodes to anything else (IBM-1047 EBCDIC maps `'\n'`
to `0x25`) gets RECFM=F framing (contiguous fixed-length records, no
separator). One factory call, one codec, two real-world conventions.

This keeps the I/O store format-agnostic. A single `RecordStore` accepts
any codec and handles both reading and writing:

```java
// platforms/file/RecordStore.java — format-agnostic record I/O
RecordStore.forReading ("EMPVSAM.dat", EmployeeRecord.recordCodec(COBOL_FIXED));        // EBCDIC RECFM=F
RecordStore.forReading (s3InputStream, EmployeeRecord.recordCodec(JSON));               // NDJSON over S3
RecordStore.forWriting ("EMPTAXO.dat", EmployeeRecord.recordCodec(COBOL_FIXED, US_ASCII)); // Unix LINE SEQUENTIAL
RecordStore.forWriting (zfile.getOutputStream(), EmployeeRecord.recordCodec(COBOL_FIXED));  // JZOS ZFile
```

For reference-file lookups, `StreamKeyedStore` uses a `Format<M>` interface
that encapsulates how to open and iterate records from a stream:

```java
// platforms/file/StreamKeyedStore.java
new StreamKeyedStore<>(path, FlatStateTaxRate.tsvFormat(),        StateTaxRate::getStateCode); // Unix TSV
new StreamKeyedStore<>(path, FlatStateTaxRate.positionalFormat(), StateTaxRate::getStateCode); // z/OS EBCDIC
```

## The abstract factory

A single abstract factory provides all I/O interfaces. Each platform
subclasses it and wires up the appropriate codecs and stores:

```java
public abstract class PlatformFactory {

    public abstract IterableStore<EmployeeRecord> openInput(String source)       throws IOException;
    public abstract IterableStore<EmployeeRecord> openOutput(String destination) throws IOException;
    public abstract ReportWriter                  openReport(String destination) throws IOException;
    public abstract KeyedStore<StateTaxRate>       openStateTaxRates(String source) throws IOException;

    // Singleton with auto-detection and test override
    public static PlatformFactory getInstance() { ... }
    public static void setInstance(PlatformFactory f) { ... }  // for tests
}
```

## Platform implementations

| Platform | Package | Codec call | Source/dest convention |
|---|---|---|---|
| Unix / USS flat file | `platforms/unix/` | `recordCodec(COBOL_FIXED, US_ASCII)` | File-system path |
| AWS | `platforms/aws/` | `recordCodec(JSON)`                  | S3 URI |
| z/OS VSAM / sequential | `platforms/zos/` | `recordCodec(COBOL_FIXED)` (EBCDIC default) | USS path or JZOS ZFile |

Each platform factory wires `RecordStore` with the appropriate codec:

```java
// UnixPlatformFactory — ASCII LINE SEQUENTIAL (matches GnuCOBOL output)
public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
    return RecordStore.forReading(source,
        EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, StandardCharsets.US_ASCII));
}

// ZosPlatformFactory — EBCDIC RECFM=F (default charset is IBM-1047)
public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
    return RecordStore.forReading(source,
        EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED));
}

// AwsPlatformFactory — line-delimited NDJSON over S3
public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
    InputStream s3Stream = s3Client.getObject(...);
    return RecordStore.forReading(s3Stream,
        EmployeeRecord.recordCodec(RecordFormat.JSON));
}
```

## Auto-detection in PlatformFactory.detect()

```java
private static PlatformFactory detect() {

    // 1. Explicit override — useful for testing, scripted deploys, or forcing
    //    a non-default flow on any platform. APP_PLATFORM = "unix" | "aws" | "zos"
    String override = System.getenv("APP_PLATFORM");
    if ("aws".equalsIgnoreCase(override))  return new AwsPlatformFactory();
    if ("unix".equalsIgnoreCase(override)) return new UnixPlatformFactory();
    if ("zos".equalsIgnoreCase(override))  return new ZosPlatformFactory();

    // 2. z/OS os.name — pick the EBCDIC binary / JZOS implementation by default.
    //    To run with USS flat-file (text) I/O on z/OS, set APP_PLATFORM=unix.
    if ("z/OS".equalsIgnoreCase(System.getProperty("os.name")))
        return new ZosPlatformFactory();

    // 3. AWS detection (EC2, Lambda, ECS, Fargate)
    if (System.getenv("AWS_EXECUTION_ENV") != null
            || System.getenv("AWS_LAMBDA_FUNCTION_NAME") != null
            || System.getenv("ECS_CONTAINER_METADATA_URI") != null
            || System.getenv("ECS_CONTAINER_METADATA_URI_V4") != null)
        return new AwsPlatformFactory();

    // 4. Default
    return new UnixPlatformFactory();
}
```

To add a new platform: create a subpackage under `platforms/`, implement the
four I/O methods (wiring generic stores with appropriate codecs), create a
factory, and add a detection branch above.

## The "source" / "destination" string

The string passed to `openInput(source)` is interpreted differently by each
platform:

| Platform | Meaning of `source` |
|---|---|
| Unix | File-system path (`../cbl/testdata/EMPVSAM.dat`) |
| z/OS | USS path or JZOS ZFile path (`//DD:EMPVSAM`) |
| AWS S3 | S3 URI (`s3://my-bucket/EMPVSAM.dat`) |

The processor does not know which interpretation applies — it just passes the
string through. The string is typically sourced from a command-line argument,
environment variable, or configuration file.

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

## Stub implementations for unbuilt platforms

If a platform is planned but not yet implemented, provide stub factory methods
that throw `UnsupportedOperationException` with an explanatory message:

```java
public class NewPlatformFactory extends PlatformFactory {
    @Override
    public KeyedStore<StateTaxRate> openStateTaxRates(String source) {
        throw new UnsupportedOperationException(
            "Reference table lookup not yet implemented for this platform. " +
            "Options: stream a TSV from object storage, or use a NoSQL table.");
    }
    // ... other methods implemented ...
}
```

This lets the factory wire up correctly and the platform be auto-detected
without surprising the caller with a `NullPointerException`. Once the method
has a real implementation, replace the stub — do not leave a permanent
`throw new UnsupportedOperationException` for paths that should work on the
target platform.
