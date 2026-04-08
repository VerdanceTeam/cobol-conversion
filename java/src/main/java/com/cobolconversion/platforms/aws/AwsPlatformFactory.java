package com.cobolconversion.platforms.aws;

import com.cobolconversion.interfaces.stores.IterableStore;
import com.cobolconversion.interfaces.stores.KeyedStore;
import com.cobolconversion.interfaces.stores.ReportWriter;
import com.cobolconversion.model.EmployeeRecord;
import com.cobolconversion.model.RecordFormat;
import com.cobolconversion.model.StateTaxRate;
import com.cobolconversion.platforms.PlatformFactory;
import com.cobolconversion.platforms.file.TextFlatFileStore;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/**
 * Factory for the AWS platform.
 *
 * Employee records are exchanged with S3 as NDJSON (one JSON object per line),
 * using the existing RecordFormat.JSON codec. Source and destination parameters
 * must be S3 URIs:
 *
 *   s3://my-input-bucket/employees/EMPVSAM.json
 *   s3://my-output-bucket/employees/EMPTAXO.json
 *   s3://my-reports-bucket/reports/emp-tax-proc-20260405.txt
 *
 * Input is streamed directly from S3 without buffering the full object in
 * memory. Output is buffered in memory and uploaded as a single PutObject
 * call on close() — acceptable for the record volumes this program handles.
 */
public class AwsPlatformFactory extends PlatformFactory {

    /**
     * Opens an S3 object for sequential reading as JSON employee records.
     * The S3 response stream is read line-by-line; the full object is never
     * held in memory at once.
     */
    @Override
    public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
        URI    uri    = URI.create(source);
        String bucket = uri.getHost();
        String key    = uri.getPath().replaceFirst("^/", "");

        S3Client s3 = S3Client.create();
        BufferedReader reader = new BufferedReader(new InputStreamReader(
            s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build()),
            StandardCharsets.UTF_8));

        return TextFlatFileStore.forReading(reader, EmployeeRecord.textCodec(RecordFormat.JSON));
    }

    /**
     * Opens an S3 destination for sequential writing as JSON employee records.
     * Records are buffered in memory and uploaded as a single PutObject on close().
     */
    @Override
    public IterableStore<EmployeeRecord> openOutput(String destination) throws IOException {
        URI uri = URI.create(destination);
        return new S3JsonOutputStore(uri.getHost(), uri.getPath().replaceFirst("^/", ""));
    }

    @Override
    public ReportWriter openReport(String destination) throws IOException {
        return new AwsReportWriter(destination);
    }

    /**
     * Not yet implemented.
     *
     * To implement: for a small table, load from S3 and wrap in KeyedStore.ofMap().
     * For streaming, pass the S3 InputStream to a StreamKeyedStore with
     * FlatStateTaxRate.tsvFormat(). For low-latency keyed lookup at scale,
     * back this with a DynamoDB-specific KeyedStore implementation.
     */
    @Override
    public KeyedStore<StateTaxRate> openStateTaxRates(String source) {
        throw new UnsupportedOperationException(
            "AWS state tax rate lookup not yet implemented. " +
            "Use DataStore with FlatStateTaxRate.tsvFormat() over an S3 stream, " +
            "or DataStore.ofMap() loaded from S3 for small tables.");
    }

    // -------------------------------------------------------------------------
    // S3 output store — buffers JSON records and uploads on close()
    // -------------------------------------------------------------------------

    private static class S3JsonOutputStore implements IterableStore<EmployeeRecord> {

        private final S3Client   s3;
        private final String     bucket;
        private final String     key;
        private final StringWriter          buffer   = new StringWriter();
        private final TextFlatFileStore<EmployeeRecord> delegate;

        S3JsonOutputStore(String bucket, String key) throws IOException {
            this.s3     = S3Client.create();
            this.bucket = bucket;
            this.key    = key;
            this.delegate = TextFlatFileStore.forWriting(
                new BufferedWriter(buffer),
                EmployeeRecord.textCodec(RecordFormat.JSON));
        }

        @Override
        public void write(EmployeeRecord record) throws IOException {
            delegate.write(record);
        }

        @Override
        public void close() throws IOException {
            delegate.close(); // flushes BufferedWriter into the StringWriter buffer
            byte[] bytes = buffer.toString().getBytes(StandardCharsets.UTF_8);
            try {
                s3.putObject(
                    PutObjectRequest.builder().bucket(bucket).key(key).build(),
                    RequestBody.fromBytes(bytes));
            } catch (Exception e) {
                throw new IOException(
                    "Failed to upload output to s3://" + bucket + "/" + key, e);
            }
        }

        @Override
        public boolean hasNext() {
            throw new UnsupportedOperationException("This store was opened for writing only");
        }

        @Override
        public EmployeeRecord readNext() {
            throw new UnsupportedOperationException("This store was opened for writing only");
        }
    }
}
