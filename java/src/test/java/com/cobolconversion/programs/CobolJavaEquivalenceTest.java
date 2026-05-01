package com.cobolconversion.programs;

import com.cobolconversion.platforms.PlatformFactory;
import com.cobolconversion.platforms.unix.UnixPlatformFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Cross-checks the Java translation against the COBOL reference by running
 * both programs against the same inputs and comparing their outputs byte-for-byte.
 *
 * This is the unix-side equivalent of the SUPERC compare step in
 * {@code cbl/jcl/EMP-TAX-PARALLEL.jcl} — the parallel-testing safety net that
 * gates any COBOL-to-Java cutover.
 *
 * The test requires:
 *   - {@code cbl/run.sh} to be present (regenerates input data and runs COBOL)
 *   - {@code cbl/build/emp-tax-proc} to already be compiled (via {@code cbl/build.sh})
 *
 * If the compiled COBOL binary isn't available (e.g. GnuCOBOL not installed on
 * the CI runner), the test is skipped via a JUnit assumption rather than failed.
 */
class CobolJavaEquivalenceTest {

    private static Path repoRoot;
    private static Path cblDir;
    private static Path testdata;

    @BeforeAll
    static void locateRepo() {
        // Maven runs tests with working directory = java/ module. cbl/ is a sibling.
        Path cwd = Paths.get("").toAbsolutePath();
        repoRoot = cwd.getFileName().toString().equals("java") ? cwd.getParent() : cwd;
        cblDir   = repoRoot.resolve("cbl");
        testdata = cblDir.resolve("testdata");
    }

    @Test
    void cobolAndJavaProduceIdenticalOutputs() throws Exception {
        Path cobolBinary = cblDir.resolve("build/emp-tax-proc");
        assumeTrue(Files.isExecutable(cobolBinary),
            "Skipping: " + cobolBinary + " not found. Build GnuCOBOL artifacts with cbl/build.sh first.");

        // 1. Generate fresh input data and run the COBOL reference.
        runCobolViaRunSh();

        // 2. Run the Java translation against the same inputs, writing to a
        //    separate pair of output files so the COBOL outputs remain untouched.
        Path javaRecordsOut = testdata.resolve("EMPTAXO_JAVA.dat");
        Path javaReportOut  = testdata.resolve("taxreport_java.txt");
        Files.deleteIfExists(javaRecordsOut);
        Files.deleteIfExists(javaReportOut);

        PlatformFactory factory = new UnixPlatformFactory();
        new EmployeeTaxProcessor(factory).process(
            testdata.resolve("EMPVSAM.dat").toString(),
            javaRecordsOut.toString(),
            javaReportOut.toString(),
            cblDir.resolve("state_tax_rates.tsv").toString());

        // 3. Outputs must match byte-for-byte, just as SUPERC would require on z/OS.
        assertFilesEqual(testdata.resolve("EMPTAXO.dat"),   javaRecordsOut);
        assertFilesEqual(testdata.resolve("taxreport.txt"), javaReportOut);
    }

    private void runCobolViaRunSh() throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder("./run.sh")
            .directory(cblDir.toFile())
            .redirectErrorStream(true);
        Process proc = pb.start();
        byte[] output = readAll(proc.getInputStream());
        boolean finished = proc.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            proc.destroyForcibly();
            throw new IOException("cbl/run.sh did not finish within 60 seconds");
        }
        assertEquals(0, proc.exitValue(),
            "cbl/run.sh exited non-zero:\n" + new String(output));
    }

    private static byte[] readAll(java.io.InputStream in) throws IOException {
        java.io.ByteArrayOutputStream sink = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) sink.write(buf, 0, n);
        return sink.toByteArray();
    }

    private static void assertFilesEqual(Path cobol, Path java) throws IOException {
        byte[] expected = Files.readAllBytes(cobol);
        byte[] actual   = Files.readAllBytes(java);
        assertArrayEquals(expected, actual,
            () -> "Outputs differ:\n  COBOL: " + cobol + " (" + expected.length + " bytes)\n"
                + "  Java:  " + java  + " (" + actual.length   + " bytes)");
    }
}
