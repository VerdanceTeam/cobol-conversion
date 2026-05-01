package com.cobolconversion.platforms.aws;

import com.cobolconversion.interfaces.stores.IterableStore;
import com.cobolconversion.interfaces.stores.KeyedStore;
import com.cobolconversion.interfaces.stores.ReportWriter;
import com.cobolconversion.model.EmployeeRecord;
import com.cobolconversion.model.FlatStateTaxRate;
import com.cobolconversion.model.RecordFormat;
import com.cobolconversion.model.StateTaxRate;
import com.cobolconversion.platforms.PlatformFactory;
import com.cobolconversion.platforms.file.RecordStore;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;

/**
 * Factory for the AWS platform.
 *
 * Employee records are exchanged with S3 as NDJSON (one JSON object per line),
 * via {@link RecordFormat#JSON}. Source and destination parameters must be
 * S3 URIs:
 *
 *   s3://my-input-bucket/employees/EMPVSAM.json
 *   s3://my-output-bucket/employees/EMPTAXO.json
 *   s3://my-reports-bucket/reports/emp-tax-proc-20260405.txt
 *
 * Input is streamed directly from S3. Output is buffered in memory and
 * uploaded as a single PutObject on close() — acceptable for the record
 * volumes this program handles.
 */
public class AwsPlatformFactory extends PlatformFactory {

    /** Opens an S3 object for sequential reading as JSON employee records. */
    @Override
    public IterableStore<EmployeeRecord> openInput(String source) throws IOException {
        URI    uri    = URI.create(source);
        String bucket = uri.getHost();
        String key    = uri.getPath().replaceFirst("^/", "");

        S3Client s3 = S3Client.create();
        return RecordStore.forReading(
            s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build()),
            EmployeeRecord.recordCodec(RecordFormat.JSON));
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
     * Opens a keyed lookup backing store for state tax rates. Dispatches by
     * URI scheme to demonstrate that either a NoSQL or relational backend
     * can satisfy the same {@link KeyedStore} interface:
     *
     *   dynamodb://my-rates-table
     *     → {@link DynamoDbKeyedStore} against a table with partition key
     *       {@code state_code} (S) and attribute {@code rate} (N).
     *
     *   jdbc:postgresql://host:5432/db[?params]
     *     → {@link RdsKeyedStore} against a table shaped like:
     *         CREATE TABLE state_tax_rates (
     *             state_code CHAR(2) PRIMARY KEY,
     *             rate       NUMERIC(7,5) NOT NULL
     *         );
     *       Credentials are read from the DB_USER and DB_PASSWORD environment
     *       variables. A real deployment should use IAM DB authentication or
     *       Secrets Manager in place of static env vars.
     */
    @Override
    public KeyedStore<StateTaxRate> openStateTaxRates(String source) throws IOException {
        if (source.startsWith("dynamodb://")) {
            String tableName = source.substring("dynamodb://".length());
            return new DynamoDbKeyedStore<>(
                DynamoDbClient.create(),
                tableName,
                "state_code",
                item -> new FlatStateTaxRate(
                    item.get("state_code").s(),
                    new BigDecimal(item.get("rate").n())));
        }
        if (source.startsWith("jdbc:")) {
            return new RdsKeyedStore<>(
                source,
                System.getenv("DB_USER"),
                System.getenv("DB_PASSWORD"),
                "SELECT state_code, rate FROM state_tax_rates WHERE state_code = ?",
                rs -> new FlatStateTaxRate(
                    rs.getString("state_code"),
                    rs.getBigDecimal("rate")));
        }
        throw new IllegalArgumentException(
            "Unsupported state tax rate source: " + source +
            " (expected dynamodb://<table> or jdbc:postgresql://...)");
    }

    // -------------------------------------------------------------------------
    // S3 output store — buffers JSON records and uploads on close()
    // -------------------------------------------------------------------------

    private static class S3JsonOutputStore implements IterableStore<EmployeeRecord> {

        private final S3Client                     s3;
        private final String                       bucket;
        private final String                       key;
        private final ByteArrayOutputStream        buffer   = new ByteArrayOutputStream();
        private final RecordStore<EmployeeRecord>  delegate;

        S3JsonOutputStore(String bucket, String key) throws IOException {
            this.s3       = S3Client.create();
            this.bucket   = bucket;
            this.key      = key;
            this.delegate = RecordStore.forWriting(buffer,
                EmployeeRecord.recordCodec(RecordFormat.JSON));
        }

        @Override
        public void write(EmployeeRecord record) throws IOException {
            delegate.write(record);
        }

        @Override
        public void close() throws IOException {
            delegate.close(); // flushes BufferedOutputStream into the ByteArrayOutputStream
            try {
                s3.putObject(
                    PutObjectRequest.builder().bucket(bucket).key(key).build(),
                    RequestBody.fromBytes(buffer.toByteArray()));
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
