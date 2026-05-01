package com.cobolconversion.platforms.file;

import com.cobolconversion.interfaces.codecs.RecordCodec;
import com.cobolconversion.model.FlatStateTaxRate;
import com.cobolconversion.model.StateTaxRate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class StreamKeyedStoreTest {

    @TempDir
    Path tmp;

    // -------------------------------------------------------------------------
    // TSV format (Unix reference file)
    // -------------------------------------------------------------------------

    @Test
    void tsv_lookupByKey() throws Exception {
        Path file = tmp.resolve("rates.tsv");
        Files.write(file, ("# comment\nCA\t0.09300\nIL\t0.04950\nTX\t0.00000\n")
            .getBytes(java.nio.charset.StandardCharsets.UTF_8));

        StreamKeyedStore<StateTaxRate> store = new StreamKeyedStore<>(
            file.toString(), FlatStateTaxRate.tsvFormat(), StateTaxRate::getStateCode);

        assertEquals("CA", store.get("CA").getStateCode());
        assertEquals("IL", store.get("IL").getStateCode());
        assertEquals(0, store.get("TX").computeWithholding(new BigDecimal("100000"))
                              .compareTo(BigDecimal.ZERO));
        assertNull(store.get("ZZ"), "missing key returns null");
    }

    @Test
    void tsv_repeatedGetsReopenStreamCleanly() throws Exception {
        Path file = tmp.resolve("rates.tsv");
        Files.write(file, "CA\t0.09300\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        StreamKeyedStore<StateTaxRate> store = new StreamKeyedStore<>(
            file.toString(), FlatStateTaxRate.tsvFormat(), StateTaxRate::getStateCode);

        for (int i = 0; i < 5; i++) {
            assertEquals("CA", store.get("CA").getStateCode());
        }
    }

    // -------------------------------------------------------------------------
    // Positional EBCDIC format (z/OS reference file)
    // -------------------------------------------------------------------------

    @Test
    void positional_lookupByKey() throws Exception {
        Path file = tmp.resolve("rates.ebc");
        RecordCodec<StateTaxRate> codec = FlatStateTaxRate.recordCodec();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        codec.encode(new FlatStateTaxRate("CA", new BigDecimal("0.09300")), buf);
        codec.encode(new FlatStateTaxRate("IL", new BigDecimal("0.04950")), buf);
        Files.write(file, buf.toByteArray());

        StreamKeyedStore<StateTaxRate> store = new StreamKeyedStore<>(
            file.toString(), FlatStateTaxRate.positionalFormat(), StateTaxRate::getStateCode);

        assertEquals("CA", store.get("CA").getStateCode());
        assertEquals("IL", store.get("IL").getStateCode());
        assertNull(store.get("ZZ"));
    }

    // -------------------------------------------------------------------------
    // KeyedStore.ofMap — in-memory fake for unit tests
    // -------------------------------------------------------------------------

    @Test
    void ofMap_returnsMappedValues() throws Exception {
        java.util.Map<String, StateTaxRate> map = new java.util.HashMap<>();
        map.put("CA", new FlatStateTaxRate("CA", new BigDecimal("0.09300")));

        com.cobolconversion.interfaces.stores.KeyedStore<StateTaxRate> store =
            com.cobolconversion.interfaces.stores.KeyedStore.ofMap(map, StateTaxRate::getStateCode);

        assertEquals("CA", store.get("CA").getStateCode());
        assertNull(store.get("ZZ"));
    }
}
