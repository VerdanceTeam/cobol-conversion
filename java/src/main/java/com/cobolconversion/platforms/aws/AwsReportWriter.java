package com.cobolconversion.platforms.aws;

import com.cobolconversion.interfaces.stores.ReportWriter;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/**
 * AWS implementation of ReportWriter.
 *
 * Buffers all report lines in memory and uploads them as a single S3 object
 * when close() is called. S3 does not support append writes, so the full
 * content must be assembled before the PutObject request is issued.
 *
 * The destination must be an S3 URI:
 *   s3://my-reports-bucket/reports/emp-tax-proc-20260405.txt
 */
public class AwsReportWriter implements ReportWriter {

    private final S3Client     s3;
    private final String       bucket;
    private final String       key;
    private final StringBuilder buffer = new StringBuilder();

    public AwsReportWriter(String destination) {
        URI uri    = URI.create(destination);
        this.bucket = uri.getHost();
        this.key    = uri.getPath().replaceFirst("^/", "");
        this.s3     = S3Client.create();
    }

    @Override
    public void writeLine(String line) {
        buffer.append(line).append('\n');
    }

    /**
     * Uploads the buffered report to S3.
     *
     * If the job failed mid-run, this will upload a partial report containing
     * only the records processed before the error. That is intentional: a
     * truncated report is more useful for diagnosing what went wrong and at
     * which record than no report at all.
     */
    @Override
    public void close() throws IOException {
        byte[] bytes = buffer.toString().getBytes(StandardCharsets.UTF_8);
        try {
            s3.putObject(
                PutObjectRequest.builder().bucket(bucket).key(key).build(),
                RequestBody.fromBytes(bytes));
        } catch (Exception e) {
            throw new IOException(
                "Failed to upload report to s3://" + bucket + "/" + key, e);
        }
    }
}
