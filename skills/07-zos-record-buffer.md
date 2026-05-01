# 07 — z/OS EBCDIC Record Encoding

## When you need this

The Unix and AWS platform implementations work with Java `String` objects and
`BigDecimal` — they read ASCII/UTF-8 text files or cloud APIs. If the Java
program must directly read from or write to a VSAM dataset on z/OS (via JZOS
`ZFile`), the data arrives and must be returned as **raw EBCDIC byte arrays**.
EBCDIC encoding bridges those bytes to the platform-neutral model layer.

IBM Record Generator for Java produces hand-off-style accessor classes
automatically from COBOL ADATA files. The patterns below describe how to
write compatible encoders by hand (when you have a copybook but not an ADATA
file, or when you want to avoid the tool dependency).

## Two ways to attach EBCDIC encoding to a model

There are two reasonable shapes the EBCDIC encoder can take. Pick the one
that fits how the bytes are produced and consumed.

### A. Inline codec on the model (default)

For records that flow through `RecordStore` — i.e., a sequential stream of
fixed-length VSAM/QSAM records — the model exposes its EBCDIC encoding via
the same `recordCodec(RecordFormat.COBOL_FIXED)` factory it uses for ASCII
(see guide 06). The codec is a pure function (no I/O), so it belongs on
the model.

A useful simplification: building a 201-character DISPLAY string of ASCII
digits and then encoding it through the IBM-1047 charset yields the same
bytes COBOL writes natively. ASCII `'0'..'9'` map to IBM-1047 `0xF0..0xF9`,
which is exactly the unsigned EBCDIC zoned-decimal representation of the
same digits; ASCII `' '` maps to IBM-1047 `0x40`. So one encoding path
serves both the Unix LINE SEQUENTIAL ASCII and the z/OS RECFM=F EBCDIC
variants — the only difference is the charset passed to the codec
(`US_ASCII` vs the default `IBM-1047`) and the framing implied by it
(LF-terminated vs no-separator).

```java
public class EmployeeRecord {

    // ... fields, getters, setters ...

    public static RecordCodec<EmployeeRecord> recordCodec(RecordFormat fmt) {
        return recordCodec(fmt, defaultCharset(fmt));        // IBM-1047 for COBOL_*
    }

    public static RecordCodec<EmployeeRecord> recordCodec(RecordFormat fmt, Charset cs) {
        // Builds a 201-char DISPLAY line, then cs.encode(line) → bytes.
        // EBCDIC charset → bytes 0xF0-0xF9 for digits = zoned decimal, no separator.
        // ASCII charset  → bytes 0x30-0x39 for digits, LF-terminated framing.
    }
}
```

`RecordStore` consumes any `RecordCodec` — see guide 06. The platform
factory wires them together:

```java
// ZosPlatformFactory — EBCDIC RECFM=F (default charset is IBM-1047)
return RecordStore.forReading(source, EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED));
```

### B. Separate buffer class with `toModel()` / `fromModel()`

For records that flow as **raw byte buffers in their own right** — a
LINKAGE SECTION block passed via JNI, a CICS COMMAREA payload, an MQ
message body — a separate accessor class is more natural. The class
wraps a `byte[]` and exposes typed getters/setters for each field, with
`toModel()` / `fromModel()` bridges to the platform-neutral model.

```java
TaxParmsBuffer buf = new TaxParmsBuffer(commareaBytes);
TaxParms       p   = buf.toModel();
calculator.calculate(p);
byte[] reply = new TaxParmsBuffer().fromModel(p).getByteBuffer();
```

This is exactly what IBM Record Generator produces. Use this shape when:

- The raw bytes are addressable on their own (you'd want to set/inspect a
  field without first decoding the whole record into a model object), or
- The bytes flow through an interface that takes a `byte[]` directly
  (CICS COMMAREA, MQ message, JNI parameter block).

For batch sequential I/O, prefer shape A — the codec is a thinner adapter
and `RecordStore` already does the framing.

## Field offset constants (applies to both shapes)

Calculate offsets by summing the byte sizes of all preceding fields.
The byte size of a DISPLAY field equals its total digit/character count
(no decimal point is stored; V does not consume a byte).

```
Field                   PIC          Offset  Length  Scale
ER-EMPLOYEE-ID          X(9)              0       9    —
ER-LAST-NAME            X(25)             9      25    —
ER-FIRST-NAME           X(20)            34      20    —
ER-DEPARTMENT           X(10)            54      10    —
ER-FILING-STATUS        X                64       1    —
ER-ANNUAL-SALARY        9(9)V99          65      11    2
ER-FED-WITHHOLDING      9(9)V99          76      11    2
ER-EFFECTIVE-RATE       V9(5)            87       5    5
ER-CALC-RETURN-CODE     9(2)             92       2    0
ER-LAST-UPDATED         X(8)             94       8    —
ER-STATE-CODE           X(2)            102       2    —
ER-STATE-WITHHOLDING    9(9)V99         104      11    2
FILLER                  X(86)           115      86    —
                        TOTAL:          201
```

Always verify: sum of all lengths must equal `RECORD CONTAINS n CHARACTERS`.

## EBCDIC string fields — PIC X(n)

These byte-level helpers apply to **shape B** (a buffer class addressing
fields in place). Shape A's codec doesn't need them: encoding a 201-char
DISPLAY string through the IBM-1047 charset produces the same alpha bytes,
left-justified and space-padded by the existing string formatters.

Use `Charset.forName("IBM-1047")` (IBM's EBCDIC Latin-1 Open Systems charset,
available on IBM JDK and IBM Semeru on z/OS).

```java
private static final Charset EBCDIC_CHARSET = Charset.forName("IBM-1047");
private static final byte    EBCDIC_SPACE   = 0x40;

// Read: convert EBCDIC bytes to Java String, strip trailing spaces
private static String getAlpha(byte[] buf, int offset, int length) {
    String raw = new String(buf, offset, length, EBCDIC_CHARSET);
    int end = raw.length();
    while (end > 0 && raw.charAt(end - 1) == ' ') end--;
    return raw.substring(0, end);
}

// Write: convert Java String to EBCDIC, left-justify, space-pad
private static void putAlpha(byte[] buf, int offset, int length, String value) {
    Arrays.fill(buf, offset, offset + length, EBCDIC_SPACE);
    if (value != null && !value.isEmpty()) {
        byte[] encoded = value.getBytes(EBCDIC_CHARSET);
        int copyLen = Math.min(encoded.length, length);
        System.arraycopy(encoded, 0, buf, offset, copyLen);
    }
}
```

## EBCDIC zoned decimal — PIC 9(n)V9(m) DISPLAY

These byte-level helpers apply to **shape B**. For shape A, encoding the
DISPLAY digit string through IBM-1047 produces the zoned-decimal bytes
automatically (`'7'` → `0xF7`); no nibble-level code is needed.

Each digit is stored as one byte: the high nibble is the *zone* (0xF for
unsigned), the low nibble is the digit value (0–9). No decimal point byte
is stored; the implied scale is applied at read time.

```
EBCDIC digit encoding (unsigned DISPLAY):
  '0' = 0xF0   '1' = 0xF1   ...   '9' = 0xF9

Byte 0xF7 → high nibble 0xF (unsigned zone), low nibble 7 → digit '7'
```

```java
// Read: extract digit nibbles, assemble number, apply scale
private static BigDecimal getZoned(byte[] buf, int offset, int length, int scale) {
    StringBuilder digits = new StringBuilder(length);
    for (int i = 0; i < length; i++) {
        digits.append((char)('0' + (buf[offset + i] & 0x0F)));
    }
    return new BigDecimal(digits.toString()).movePointLeft(scale);
}

// Write: scale up, zero-pad, encode each digit with 0xF zone
private static void putZoned(byte[] buf, int offset, int length, int scale, BigDecimal value) {
    BigDecimal v = (value == null) ? BigDecimal.ZERO : value.abs();
    long intVal = v.movePointRight(scale)
                   .setScale(0, RoundingMode.HALF_UP)
                   .longValue();
    String digits = String.format("%0" + length + "d", intVal);
    for (int i = 0; i < length; i++) {
        buf[offset + i] = (byte)(0xF0 | (digits.charAt(i) - '0'));
    }
}
```

For **signed** PIC S9(n) fields: the zone nibble of the *last* byte encodes
the sign — `0xC` or `0xF` = positive, `0xD` = negative. Adjust the encoder
to mask in the sign nibble on the final byte.

## JZOS ZFile integration

The codec / buffer class itself has no JZOS dependency — it only requires a
byte stream. `RecordStore` accepts either a file path or a raw
`InputStream` / `OutputStream`, so JZOS can be injected without a
compile-time dependency:

```java
// With JZOS ZFile (add ibm-jzos.jar to the classpath on z/OS):
ZFile zfile = new ZFile("//DD:EMPVSAM", "rb,type=record,noseek");
try (IterableStore<EmployeeRecord> reader =
        RecordStore.forReading(zfile.getInputStream(),
                               EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED))) {
    while (reader.hasNext()) {
        EmployeeRecord record = reader.readNext();
        // ...
    }
} finally {
    zfile.close();
}

// Without JZOS (USS binary file):
try (IterableStore<EmployeeRecord> reader =
        RecordStore.forReading("/u/batch/EMPVSAM.dat",
                               EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED))) {
    // same loop
}
```

## Reading fixed-length binary records

`RecordCodec` owns its framing. The EBCDIC variant reads exactly the
record's byte length per call with no separator (unlike the LINE
SEQUENTIAL variant, which reads one LF-terminated line at a time):

```java
// Inside the COBOL_FIXED codec for an EBCDIC charset
private EmployeeRecord decodeFixed(InputStream in) throws IOException {
    byte[] buf = new byte[RECORD_LEN];
    int total = 0;
    while (total < RECORD_LEN) {
        int n = in.read(buf, total, RECORD_LEN - total);
        if (n < 0) break;
        total += n;
    }
    if (total < RECORD_LEN) return null;     // partial trailing record → EOF
    return parseLine(new String(buf, charset));
}
```

`InputStream.read()` is not guaranteed to return all bytes in one call;
the read loop retries until the full record length is satisfied or EOF.

## Test by round-tripping

Encoding correctness is easy to verify without any z/OS access — set every
field via setters, encode to a `ByteArrayOutputStream`, decode from a
`ByteArrayInputStream`, and assert the round-trip matches:

```java
RecordCodec<EmployeeRecord> codec = EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED);

EmployeeRecord original = new EmployeeRecord();
original.setEmployeeId("000000001");
original.setAnnualSalary(new BigDecimal("75000.00"));
// ... set every field ...

ByteArrayOutputStream out = new ByteArrayOutputStream();
codec.encode(original, out);
EmployeeRecord roundTripped = codec.decode(new ByteArrayInputStream(out.toByteArray()));

assertEquals(original.getEmployeeId(), roundTripped.getEmployeeId());
assertEquals(0, original.getAnnualSalary().compareTo(roundTripped.getAnnualSalary()));
```

Spot-check at least one zoned-decimal byte to confirm the 0xF zone nibble is
emitted correctly — that is the encoding's most common defect.

## COMP-3 in records

If the copybook has COMP-3 fields in the record layout (not just in
WORKING-STORAGE), they must be encoded as packed decimal in the byte buffer.
JZOS provides `PackedDecimalAsIntField` and `PackedDecimalAsLongField`. For a
hand-coded implementation:

```
Packed decimal encoding of n digits:
  - Byte count: (n + 1) / 2  (rounding up)
  - Each byte holds two digits (high nibble first)
  - Last nibble: 0xC or 0xF = positive, 0xD = negative

Example: value 1234, PIC 9(4) COMP-3 → 2 bytes: 0x12 0x3C
```
