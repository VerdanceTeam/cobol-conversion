# 07 — z/OS Record Buffer (IBM Record Generator style)

## When you need this

The Unix and AWS platform implementations work with Java `String` objects and
`BigDecimal` — they read ASCII/UTF-8 text files or cloud APIs. If the Java
program must directly read from or write to a VSAM KSDS on z/OS (via JZOS
`ZFile`), the data arrives and must be returned as **raw EBCDIC byte arrays**.
The byte-buffer class provides typed access to those arrays.

IBM Record Generator for Java produces these classes automatically from COBOL
ADATA files. This guide describes the pattern so you can write compatible
classes by hand (when you have a copybook but not an ADATA file, or when you
want to avoid the tool dependency).

## The generated class structure

```
EmployeeRecordBuffer
├── RECORD_LENGTH = 201                       (FD RECORD CONTAINS 201 CHARACTERS)
├── OFF_* constants  (byte offset per field)  (computed from copybook layout)
├── LEN_* constants  (byte length per field)  (from PIC clause)
├── SCALE_* constants (implied decimal places) (from V9 clause)
├── byte[] buffer (201 EBCDIC bytes)          (the raw VSAM record)
│
├── EmployeeRecordBuffer()                    (creates empty EBCDIC record)
├── EmployeeRecordBuffer(byte[] src)          (wraps existing VSAM bytes)
├── byte[] getByteBuffer()                    (returns EBCDIC bytes for VSAM write)
│
├── getErEmployeeId()    → String             (EBCDIC → UTF-16, trimmed)
├── setErEmployeeId(String)                   (UTF-16 → EBCDIC, space-padded)
├── getErAnnualSalary()  → BigDecimal         (zoned decimal → BigDecimal)
├── setErAnnualSalary(BigDecimal)             (BigDecimal → zoned decimal)
│   ...one pair per copybook field...
│
├── toModel()   → EmployeeRecord              (EBCDIC buffer → model object)
└── fromModel(EmployeeRecord) → this          (model object → EBCDIC buffer)
```

## Field offset constants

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

Use `Charset.forName("IBM-1047")` (IBM's EBCDIC Latin-1 Open Systems charset,
available on IBM JDK and IBM Semeru on z/OS).

```java
private static final Charset EBCDIC_CHARSET = Charset.forName("IBM-1047");
private static final byte    EBCDIC_SPACE   = 0x40;

// Read: convert EBCDIC bytes to Java String, strip trailing spaces
private String getAlpha(int offset, int length) {
    String raw = new String(buffer, offset, length, EBCDIC_CHARSET);
    int end = raw.length();
    while (end > 0 && raw.charAt(end - 1) == ' ') end--;
    return raw.substring(0, end);
}

// Write: convert Java String to EBCDIC, left-justify, space-pad
private void setAlpha(int offset, int length, String value) {
    Arrays.fill(buffer, offset, offset + length, EBCDIC_SPACE);
    if (value != null && !value.isEmpty()) {
        byte[] encoded = value.getBytes(EBCDIC_CHARSET);
        int copyLen = Math.min(encoded.length, length);
        System.arraycopy(encoded, 0, buffer, offset, copyLen);
    }
}
```

## EBCDIC zoned decimal — PIC 9(n)V9(m) DISPLAY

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
private BigDecimal getZonedDecimal(int offset, int length, int scale) {
    StringBuilder digits = new StringBuilder(length);
    for (int i = 0; i < length; i++) {
        digits.append((char)('0' + (buffer[offset + i] & 0x0F)));
    }
    return new BigDecimal(digits.toString()).movePointLeft(scale);
}

// Write: scale up, zero-pad, encode each digit with 0xF zone
private void setZonedDecimal(int offset, int length, int scale, BigDecimal value) {
    long intVal = value.abs()
                       .movePointRight(scale)
                       .setScale(0, RoundingMode.HALF_UP)
                       .longValue();
    String digits = String.format("%0" + length + "d", intVal);
    for (int i = 0; i < length; i++) {
        buffer[offset + i] = (byte)(0xF0 | (digits.charAt(i) - '0'));
    }
}
```

For **signed** PIC S9(n) fields: the zone nibble of the *last* byte encodes
the sign — `0xC` or `0xF` = positive, `0xD` = negative. This project only
has unsigned fields.

## JZOS ZFile integration

The buffer class itself has no JZOS dependency — it only requires a `byte[]`.
The reader/writer classes accept either a file path or a raw `InputStream` /
`OutputStream`, so JZOS can be injected without a compile-time dependency:

```java
// With JZOS ZFile (add ibm-jzos.jar to the classpath on z/OS):
ZFile zfile = new ZFile("//DD:EMPVSAM", "rb,type=record,noseek");
try (IterableStore<EmployeeRecord> reader =
        BinaryFlatFileStore.forReading(zfile.getInputStream(), EmployeeRecord.binaryCodec())) {
    while (reader.hasNext()) {
        EmployeeRecord record = reader.readNext();
        // ...
    }
} finally {
    zfile.close();
}

// Without JZOS (USS binary file):
try (IterableStore<EmployeeRecord> reader =
        BinaryFlatFileStore.forReading("/u/batch/EMPVSAM.dat", EmployeeRecord.binaryCodec())) {
    // same loop
}
```

## Reading fixed-length binary records

Unlike the Unix reader which uses `BufferedReader.readLine()`, the z/OS reader
reads exactly `RECORD_LENGTH` bytes at a time with no separator:

```java
private void advance() throws IOException {
    int bytesRead = readFully(stream, recordBuf);
    if (bytesRead < EmployeeRecordBuffer.RECORD_LENGTH) {
        endOfFile = true;
    } else {
        pending = new EmployeeRecordBuffer(recordBuf).toModel();
    }
}

private int readFully(InputStream in, byte[] buf) throws IOException {
    int total = 0;
    while (total < buf.length) {
        int n = in.read(buf, total, buf.length - total);
        if (n < 0) break;
        total += n;
    }
    return total;
}
```

`read()` is not guaranteed to return all bytes in one call; `readFully` retries
until the full record length is satisfied or EOF is reached.

## toModel() / fromModel() — the bridge

The buffer class bridges between the EBCDIC byte world and the
platform-neutral model layer:

```java
// After reading 201 bytes from VSAM:
EmployeeRecord record = new EmployeeRecordBuffer(rawBytes).toModel();

// Before writing 201 bytes back to VSAM:
byte[] rawBytes = new EmployeeRecordBuffer().fromModel(record).getByteBuffer();
```

This keeps the model class (`EmployeeRecord`) unaware of EBCDIC encoding,
and keeps the business logic (`EmployeeTaxProcessor`) unaware of VSAM.

## COMP-3 in records (not in this project)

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
