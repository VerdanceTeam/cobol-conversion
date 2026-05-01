package com.cobolconversion.platforms.zos;

import com.cobolconversion.interfaces.stores.IterableStore;
import com.cobolconversion.interfaces.stores.KeyedStore;
import com.cobolconversion.interfaces.stores.ReportWriter;
import com.cobolconversion.model.EmployeeRecord;
import com.cobolconversion.model.FlatStateTaxRate;
import com.cobolconversion.model.RecordFormat;
import com.cobolconversion.model.StateTaxRate;
import com.cobolconversion.platforms.PlatformFactory;
import com.cobolconversion.platforms.file.RecordStore;
import com.cobolconversion.platforms.file.StreamKeyedStore;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Factory for the z/OS platform.
 *
 * Uses {@link RecordStore} with {@code COBOL_FIXED} + IBM-1047 EBCDIC:
 * records are contiguous 201-byte EBCDIC buffers with no separators
 * (RECFM=F framing), matching COBOL VSAM KSDS and z/OS sequential file
 * conventions.
 *
 * Source / destination conventions
 * ---------------------------------
 *   openInput / openOutput accept USS file paths.
 *   For JZOS ZFile integration, bypass the factory and use RecordStore
 *   directly with a ZFile stream:
 *
 *     ZFile zfile = new ZFile("//DD:EMPVSAM", "rb,type=record,noseek");
 *     RecordStore<EmployeeRecord> store =
 *         RecordStore.forReading(zfile.getInputStream(),
 *                                EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED));
 *
 * Activation
 * ----------
 * Selected automatically by {@link PlatformFactory#detect} when {@code os.name}
 * is "z/OS", or when the {@code APP_PLATFORM=zos} environment variable is set.
 * Tests can inject explicitly with
 * {@link PlatformFactory#setInstance(PlatformFactory)}.
 */
public class ZosPlatformFactory extends PlatformFactory {

    @Override
    public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
        return RecordStore.forReading(source,
            EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED));
    }

    @Override
    public IterableStore<EmployeeRecord> openOutput(String destination) throws IOException {
        return RecordStore.forWriting(destination,
            EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED));
    }

    @Override
    public ReportWriter openReport(String destination) throws IOException {
        return new ZosReportWriter(destination);
    }

    /** Opens an existing InputStream for EBCDIC reading (JZOS ZFile integration). */
    public IterableStore<EmployeeRecord> openInput(InputStream stream) throws IOException {
        return RecordStore.forReading(stream,
            EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED));
    }

    /** Opens an existing OutputStream for EBCDIC writing (JZOS ZFile integration). */
    public IterableStore<EmployeeRecord> openOutput(OutputStream stream) throws IOException {
        return RecordStore.forWriting(stream,
            EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED));
    }

    /**
     * Opens the state tax rate reference file for on-demand keyed lookup.
     *
     * Reads a fixed-format EBCDIC dataset (7 bytes per record, RECFM=F):
     *   Offset 0–1  STATE-CODE  PIC X(2)
     *   Offset 2–6  STATE-RATE  PIC V9(5)
     *
     * Each call to {@link KeyedStore#get} opens the file, scans from the
     * beginning, and closes it — acceptable for a small reference table.
     * For a VSAM KSDS rate table, replace with a JZOS ZFile store opened
     * with ACCESS=KEYED for O(log n) random reads.
     */
    @Override
    public KeyedStore<StateTaxRate> openStateTaxRates(String source) {
        return new StreamKeyedStore<>(source, FlatStateTaxRate.positionalFormat(), StateTaxRate::getStateCode);
    }
}
