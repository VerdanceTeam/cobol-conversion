package com.cobolconversion.platforms.unix;

import com.cobolconversion.interfaces.stores.IterableStore;
import com.cobolconversion.interfaces.stores.KeyedStore;
import com.cobolconversion.interfaces.stores.ReportWriter;
import com.cobolconversion.model.EmployeeRecord;
import com.cobolconversion.model.FlatStateTaxRate;
import com.cobolconversion.model.RecordFormat;
import com.cobolconversion.model.StateTaxRate;
import com.cobolconversion.platforms.PlatformFactory;
import com.cobolconversion.platforms.file.StreamKeyedStore;
import com.cobolconversion.platforms.file.TextFlatFileStore;

import java.io.IOException;

/**
 * Factory for Unix / local-filesystem platform.
 *
 * Uses {@link TextFlatFileStore} with the COBOL_FIXED codec: records are
 * stored as 201-character fixed-width ASCII lines, byte-for-byte compatible
 * with the GnuCOBOL LINE SEQUENTIAL output. Works on any POSIX system
 * (Linux, macOS, z/OS Unix System Services) and WSL.
 *
 * To switch to JSON instead (e.g. for AWS S3 hand-off), change the format
 * argument in openInput / openOutput to RecordFormat.JSON.
 *
 * The "source" / "destination" parameters are plain file-system paths.
 */
public class UnixPlatformFactory extends PlatformFactory {

    @Override
    public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
        return TextFlatFileStore.forReading(source, EmployeeRecord.textCodec(RecordFormat.COBOL_FIXED));
    }

    @Override
    public IterableStore<EmployeeRecord> openOutput(String destination) throws IOException {
        return TextFlatFileStore.forWriting(destination, EmployeeRecord.textCodec(RecordFormat.COBOL_FIXED));
    }

    @Override
    public ReportWriter openReport(String destination) throws IOException {
        return new UnixReportWriter(destination);
    }

    @Override
    public KeyedStore<StateTaxRate> openStateTaxRates(String source) {
        return new StreamKeyedStore<>(source, FlatStateTaxRate.tsvFormat(), StateTaxRate::getStateCode);
    }
}
