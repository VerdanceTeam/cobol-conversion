package com.cobolconversion.platforms.zos;

import com.cobolconversion.interfaces.stores.IterableStore;
import com.cobolconversion.interfaces.stores.KeyedStore;
import com.cobolconversion.interfaces.stores.ReportWriter;
import com.cobolconversion.model.EmployeeRecord;
import com.cobolconversion.model.FlatStateTaxRate;
import com.cobolconversion.model.StateTaxRate;
import com.cobolconversion.platforms.PlatformFactory;
import com.cobolconversion.platforms.file.BinaryFlatFileStore;
import com.cobolconversion.platforms.file.StreamKeyedStore;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Factory for the z/OS platform.
 *
 * Uses {@link BinaryFlatFileStore} with the EBCDIC binary codec: records are
 * stored as contiguous 201-byte IBM-1047 EBCDIC buffers with no separators,
 * matching COBOL VSAM KSDS and z/OS binary file conventions.
 *
 * Source / destination conventions
 * ---------------------------------
 *   openInput / openOutput accept USS file paths.
 *   For JZOS ZFile integration, bypass the factory and use BinaryFlatFileStore
 *   directly with a ZFile stream:
 *
 *     ZFile zfile = new ZFile("//DD:EMPVSAM", "rb,type=record,noseek");
 *     BinaryFlatFileStore<EmployeeRecord> store =
 *         BinaryFlatFileStore.forReading(zfile.getInputStream(), EmployeeRecord.binaryCodec());
 *
 * Activation
 * ----------
 * Register this factory explicitly before calling PlatformFactory.getInstance():
 *
 *   PlatformFactory.setInstance(new ZosPlatformFactory());
 *
 * Or update {@code PlatformFactory.detect()} to return a ZosPlatformFactory
 * when {@code os.name} equals "z/OS".
 */
public class ZosPlatformFactory extends PlatformFactory {

    @Override
    public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
        return BinaryFlatFileStore.forReading(source, EmployeeRecord.binaryCodec());
    }

    @Override
    public IterableStore<EmployeeRecord> openOutput(String destination) throws IOException {
        return BinaryFlatFileStore.forWriting(destination, EmployeeRecord.binaryCodec());
    }

    @Override
    public ReportWriter openReport(String destination) throws IOException {
        return new ZosReportWriter(destination);
    }

    /**
     * Opens an existing InputStream for EBCDIC reading (JZOS ZFile integration).
     */
    public IterableStore<EmployeeRecord> openInput(InputStream stream) throws IOException {
        return BinaryFlatFileStore.forReading(stream, EmployeeRecord.binaryCodec());
    }

    /**
     * Opens an existing OutputStream for EBCDIC writing (JZOS ZFile integration).
     */
    public IterableStore<EmployeeRecord> openOutput(OutputStream stream) throws IOException {
        return BinaryFlatFileStore.forWriting(stream, EmployeeRecord.binaryCodec());
    }

    /**
     * Opens the state tax rate reference file for on-demand keyed lookup.
     *
     * Reads a fixed-format EBCDIC dataset (7 bytes per record):
     *   Offset 0–1  STATE-CODE  PIC X(2)
     *   Offset 2–6  STATE-RATE  PIC V9(5)
     *
     * This mirrors a z/OS sequential fixed-format dataset. Each call to
     * KeyedStore.get() opens the file, scans from the beginning, and closes
     * it — acceptable for a small reference table.
     *
     * For a VSAM KSDS-backed rate table, replace with a JZOS ZFile store
     * opened with ACCESS=KEYED, which provides O(log n) random reads via
     * ZFile.read(key) without scanning the dataset.
     */
    @Override
    public KeyedStore<StateTaxRate> openStateTaxRates(String source) {
        return new StreamKeyedStore<>(source, FlatStateTaxRate.positionalFormat(), StateTaxRate::getStateCode);
    }
}
