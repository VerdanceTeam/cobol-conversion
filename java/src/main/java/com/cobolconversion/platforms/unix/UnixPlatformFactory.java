package com.cobolconversion.platforms.unix;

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
import java.nio.charset.StandardCharsets;

/**
 * Factory for Unix / local-filesystem platform.
 *
 * Uses {@link RecordStore} with {@code COBOL_FIXED} + US-ASCII: records are
 * 201-character fixed-width ASCII lines with LINE SEQUENTIAL framing
 * (LF-terminated, trailing-blank stripped) — byte-for-byte compatible with
 * GnuCOBOL's LINE SEQUENTIAL output. Works on any POSIX system.
 *
 * To switch to JSON instead (e.g. for AWS S3 hand-off), pass
 * {@link RecordFormat#JSON} to {@link EmployeeRecord#recordCodec}.
 */
public class UnixPlatformFactory extends PlatformFactory {

    @Override
    public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
        return RecordStore.forReading(source,
            EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, StandardCharsets.US_ASCII));
    }

    @Override
    public IterableStore<EmployeeRecord> openOutput(String destination) throws IOException {
        return RecordStore.forWriting(destination,
            EmployeeRecord.recordCodec(RecordFormat.COBOL_FIXED, StandardCharsets.US_ASCII));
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
