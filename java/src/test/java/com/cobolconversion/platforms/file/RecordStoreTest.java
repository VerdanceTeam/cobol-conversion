package com.cobolconversion.platforms.file;

import com.cobolconversion.interfaces.codecs.RecordCodec;
import com.cobolconversion.model.EmployeeRecord;
import com.cobolconversion.model.RecordFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RecordStoreTest {

    @TempDir
    Path tmp;

    private static EmployeeRecord emp(String id, String last) {
        return emp(id, last, "75000.00");
    }

    private static EmployeeRecord emp(String id, String last, String salary) {
        EmployeeRecord r = new EmployeeRecord();
        r.setEmployeeId(id);
        r.setLastName(last);
        r.setFirstName("");
        r.setDepartment("");
        r.setFilingStatus('S');
        r.setAnnualSalary    (new BigDecimal(salary));
        r.setFedWithholding  (BigDecimal.ZERO);
        r.setEffectiveRate   (BigDecimal.ZERO);
        r.setCalcReturnCode(0);
        r.setLastUpdated("20260101");
        r.setStateCode("CA");
        r.setStateWithholding(BigDecimal.ZERO);
        return r;
    }

    // -------------------------------------------------------------------------
    // COBOL_FIXED ASCII (Unix LINE SEQUENTIAL)
    // -------------------------------------------------------------------------

    @Test
    void cobolFixedAscii_writeThenRead_roundTrip() throws Exception {
        Path file = tmp.resolve("emp.dat");
        RecordCodec<EmployeeRecord> codec =
            EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, StandardCharsets.US_ASCII);

        List<EmployeeRecord> written = Arrays.asList(
            emp("000000001", "SMITH",   "75000.00"),
            emp("000000002", "JOHNSON", "125000.00"));

        try (RecordStore<EmployeeRecord> out = RecordStore.forWriting(file.toString(), codec)) {
            for (EmployeeRecord r : written) out.write(r);
        }

        // Each record terminated by LF (LINE SEQUENTIAL)
        byte[] bytes = Files.readAllBytes(file);
        assertEquals(2, new String(bytes, StandardCharsets.US_ASCII).chars().filter(c -> c == '\n').count());

        List<EmployeeRecord> read = new ArrayList<>();
        try (RecordStore<EmployeeRecord> in = RecordStore.forReading(file.toString(), codec)) {
            while (in.hasNext()) read.add(in.readNext());
        }

        assertEquals(written.size(), read.size());
        for (int i = 0; i < written.size(); i++) {
            assertEquals(written.get(i).getEmployeeId(), read.get(i).getEmployeeId());
            assertEquals(written.get(i).getLastName(),   read.get(i).getLastName());
            assertEquals(0, written.get(i).getAnnualSalary().compareTo(read.get(i).getAnnualSalary()));
        }
    }

    // -------------------------------------------------------------------------
    // COBOL_FIXED EBCDIC (z/OS RECFM=F)
    // -------------------------------------------------------------------------

    @Test
    void cobolFixedEbcdic_writeThenRead_roundTrip() throws Exception {
        Path file = tmp.resolve("emp.ebc");
        RecordCodec<EmployeeRecord> codec = EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED);
        List<EmployeeRecord> written = Arrays.asList(emp("000000001", "SMITH"),
                                                     emp("000000002", "JONES"));

        try (RecordStore<EmployeeRecord> out = RecordStore.forWriting(file.toString(), codec)) {
            for (EmployeeRecord r : written) out.write(r);
        }

        // RECFM=F: file is exactly N * 201 bytes, no separators
        assertEquals(written.size() * 201L, Files.size(file));

        List<EmployeeRecord> read = new ArrayList<>();
        try (RecordStore<EmployeeRecord> in = RecordStore.forReading(file.toString(), codec)) {
            while (in.hasNext()) read.add(in.readNext());
        }
        assertEquals(written.size(), read.size());
        assertEquals("SMITH", read.get(0).getLastName());
        assertEquals("JONES", read.get(1).getLastName());
    }

    @Test
    void cobolFixedEbcdic_streamVariant_usableWithAnyStream() throws Exception {
        // Mirrors the JZOS ZFile usage pattern — wrap an existing stream
        RecordCodec<EmployeeRecord> codec = EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (RecordStore<EmployeeRecord> out = RecordStore.forWriting(bytes, codec)) {
            out.write(emp("000000001", "SMITH"));
        }

        try (RecordStore<EmployeeRecord> in =
                 RecordStore.forReading(new ByteArrayInputStream(bytes.toByteArray()), codec)) {
            assertTrue(in.hasNext());
            assertEquals("SMITH", in.readNext().getLastName());
            assertFalse(in.hasNext());
        }
    }

    @Test
    void cobolFixedEbcdic_trailingPartialRecordTreatedAsEof() throws Exception {
        RecordCodec<EmployeeRecord> codec = EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (RecordStore<EmployeeRecord> out = RecordStore.forWriting(bytes, codec)) {
            out.write(emp("000000001", "SMITH"));
        }
        bytes.write(new byte[]{1, 2, 3});  // partial trailing junk, less than 201 bytes

        try (RecordStore<EmployeeRecord> in =
                 RecordStore.forReading(new ByteArrayInputStream(bytes.toByteArray()), codec)) {
            assertTrue(in.hasNext());
            assertEquals("SMITH", in.readNext().getLastName());
            assertFalse(in.hasNext());
        }
    }

    // -------------------------------------------------------------------------
    // JSON
    // -------------------------------------------------------------------------

    @Test
    void json_writeThenRead_roundTrip() throws Exception {
        Path file = tmp.resolve("emp.ndjson");
        RecordCodec<EmployeeRecord> codec = EmployeeRecord.recordCodec(RecordFormat.JSON);

        try (RecordStore<EmployeeRecord> out = RecordStore.forWriting(file.toString(), codec)) {
            out.write(emp("000000001", "SMITH"));
        }

        try (RecordStore<EmployeeRecord> in = RecordStore.forReading(file.toString(), codec)) {
            assertTrue(in.hasNext());
            EmployeeRecord r = in.readNext();
            assertEquals("SMITH", r.getLastName());
            assertFalse(in.hasNext());
        }
    }

    // -------------------------------------------------------------------------
    // Direction enforcement
    // -------------------------------------------------------------------------

    @Test
    void writeOnlyStore_rejectsRead() throws Exception {
        Path file = tmp.resolve("emp.dat");
        try (RecordStore<EmployeeRecord> out = RecordStore.forWriting(file.toString(),
                 EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, StandardCharsets.US_ASCII))) {
            assertThrows(UnsupportedOperationException.class, out::hasNext);
            assertThrows(UnsupportedOperationException.class, out::readNext);
        }
    }

    @Test
    void readOnlyStore_rejectsWrite() throws Exception {
        Path file = tmp.resolve("emp.dat");
        Files.write(file, new byte[0]);
        try (RecordStore<EmployeeRecord> in = RecordStore.forReading(file.toString(),
                 EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, StandardCharsets.US_ASCII))) {
            assertThrows(UnsupportedOperationException.class,
                () -> in.write(emp("X", "Y", "0")));
        }
    }

    @Test
    void emptyFile_hasNoRecords() throws Exception {
        Path file = tmp.resolve("empty.dat");
        Files.write(file, new byte[0]);
        try (RecordStore<EmployeeRecord> in = RecordStore.forReading(file.toString(),
                 EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, StandardCharsets.US_ASCII))) {
            assertFalse(in.hasNext());
        }
    }
}
