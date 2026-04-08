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

Record serialization is owned by the **model class**, not the I/O layer.
Each model class provides static factory methods that return codecs:

```java
// interfaces/codecs/TextCodec.java — for text-based formats (ASCII, JSON)
public interface TextCodec<T> {
    T      decode(String line);
    String encode(T record);
}

// interfaces/codecs/BinaryCodec.java — for binary formats (EBCDIC)
public interface BinaryCodec<T> {
    int    recordLength();
    T      decode(byte[] data);
    byte[] encode(T record);
}
```

The model class owns its serialization:

```java
// Model class provides codec factories:
public class EmployeeRecord {
    // Text formats (COBOL_FIXED = 201-char ASCII, JSON = NDJSON)
    public static TextCodec<EmployeeRecord> textCodec(RecordFormat fmt) { ... }

    // Binary format (201-byte IBM-1047 EBCDIC for z/OS VSAM)
    public static BinaryCodec<EmployeeRecord> binaryCodec() { ... }
}
```

This keeps the I/O stores format-agnostic. `TextFlatFileStore` and
`BinaryFlatFileStore` are generic — they accept any codec:

```java
// platforms/file/TextFlatFileStore.java — format-agnostic text file I/O
TextFlatFileStore.forReading("EMPVSAM.dat", EmployeeRecord.textCodec(COBOL_FIXED));
TextFlatFileStore.forWriting("EMPTAXO.dat", EmployeeRecord.textCodec(JSON));

// platforms/file/BinaryFlatFileStore.java — format-agnostic binary I/O
BinaryFlatFileStore.forReading(inputStream, EmployeeRecord.binaryCodec());
```

For reference-file lookups, `StreamKeyedStore` uses a `Format<M>` interface
that encapsulates how to open and decode records from a stream:

```java
// platforms/file/StreamKeyedStore.java
new StreamKeyedStore<>(path, FlatStateTaxRate.tsvFormat(), StateTaxRate::getStateCode);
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

| Platform | Package | Wire format | Source/dest convention |
|---|---|---|---|
| Unix / USS flat file | `platforms/unix/` | ASCII fixed-width (via `TextCodec`) | File-system path |
| AWS | `platforms/aws/` | JSON NDJSON (via `TextCodec`) | S3 URI |
| z/OS VSAM binary | `platforms/zos/` | EBCDIC (via `BinaryCodec`) | USS path or JZOS ZFile |

Each platform factory wires the generic stores with the appropriate codec:

```java
// UnixPlatformFactory
public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
    return TextFlatFileStore.forReading(source, EmployeeRecord.textCodec(COBOL_FIXED));
}

// ZosPlatformFactory
public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
    return BinaryFlatFileStore.forReading(source, EmployeeRecord.binaryCodec());
}

// AwsPlatformFactory
public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
    InputStream s3Stream = s3Client.getObject(...);
    BufferedReader br = new BufferedReader(new InputStreamReader(s3Stream));
    return TextFlatFileStore.forReading(br, EmployeeRecord.textCodec(JSON));
}
```

## Auto-detection in PlatformFactory.detect()

```java
private static PlatformFactory detect() {

    // 1. Explicit override — required for z/OS; useful for testing and scripted deploys
    //    APP_PLATFORM = "unix" | "aws" | "zos"
    String override = System.getenv("APP_PLATFORM");
    if ("aws".equalsIgnoreCase(override))  return new AwsPlatformFactory();
    if ("unix".equalsIgnoreCase(override)) return new UnixPlatformFactory();
    if ("zos".equalsIgnoreCase(override))  return new ZosPlatformFactory();

    // 2. z/OS os.name — falls back to UnixPlatformFactory (USS flat-file I/O)
    //    Set APP_PLATFORM=zos to use the EBCDIC binary / JZOS implementation.
    if ("z/OS".equalsIgnoreCase(System.getProperty("os.name")))
        return new UnixPlatformFactory();   // USS flat files; override with APP_PLATFORM=zos

    // 3. AWS detection (EC2, Lambda, ECS)
    if (System.getenv("AWS_EXECUTION_ENV") != null
            || System.getenv("AWS_LAMBDA_FUNCTION_NAME") != null)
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
public class AwsPlatformFactory extends PlatformFactory {
    @Override
    public KeyedStore<StateTaxRate> openStateTaxRates(String source) {
        throw new UnsupportedOperationException(
            "AWS state tax rates not yet implemented. " +
            "Options: stream TSV from S3, or use DynamoDB for keyed lookup.");
    }
    // ... other methods implemented ...
}
```

This lets the factory wire up correctly and the platform be auto-detected
without surprising the caller with a `NullPointerException`.
