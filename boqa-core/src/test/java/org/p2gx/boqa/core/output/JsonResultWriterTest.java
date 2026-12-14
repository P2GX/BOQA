package org.p2gx.boqa.core.output;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPInputStream;
import static org.junit.jupiter.api.Assertions.*;

class JsonResultWriterTest {

    static JsonResultWriter writer;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeAll
    static void setUp() {
        writer = new JsonResultWriter();
    }

    @Test
    void testWriteResults(){
        //TODO add integration test if needed
    }

    @Test
    void testWithZstSuffix() {
        assertEquals(Path.of("results", "out.json.zst"),
                JsonResultWriter.withZstSuffix(Path.of("results", "out.json")));
        assertEquals(Path.of("results", "out.json.zst"),
                JsonResultWriter.withZstSuffix(Path.of("results", "out.json.zst")));
    }

    @Test
    void testCompressedResultsGetZstSuffix(@TempDir Path tempDir) throws IOException {
        Path outPath = tempDir.resolve("out.json");
        writer.writeResults(List.of(), null, null, null, null, outPath, true);

        Path compressedPath = tempDir.resolve("out.json.zst");
        assertFalse(Files.exists(outPath));
        assertTrue(Files.exists(compressedPath));
        // Every zstd file starts with these four bytes
        byte[] zstdMagicBytes = {(byte) 0x28, (byte) 0xB5, (byte) 0x2F, (byte) 0xFD};
        byte[] firstBytes = Arrays.copyOf(Files.readAllBytes(compressedPath), 4);
        assertArrayEquals(zstdMagicBytes, firstBytes);
    }

    @Test
    void testUncompressedResultsKeepFileName(@TempDir Path tempDir) throws IOException {
        Path outPath = tempDir.resolve("out.json");
        writer.writeResults(List.of(), null, null, null, null, outPath, false);

        assertTrue(Files.exists(outPath));
        assertFalse(Files.exists(tempDir.resolve("out.json.zst")));
        assertTrue(mapper.readTree(outPath.toFile()).has("results"));
    }

    @Test
    void testExtractHpVersion() throws IOException {
        assertEquals("2025-05-06", JsonResultWriter.extractHpVersion(
                "http://purl.obolibrary.org/obo/hp/releases/2025-05-06/hp.json"));
        assertEquals("unknown", JsonResultWriter.extractHpVersion(
                "http://purl.obolibrary.org/obo/hp/releases/225-05-06/hp.json"));
        assertEquals("unknown", JsonResultWriter.extractHpVersion(
                "http://purl.obolion"));
    }

    @Test
    void testReadHpoaVersion() throws IOException {
        // HPOA from resources
        String extractedHpoaVersion;
        try (InputStream annotationStream = new GZIPInputStream(JsonResultWriterTest.class
                .getResourceAsStream("/org/p2gx/boqa/core/phenotype.v2025-05-06.hpoa.gz"))) {
            extractedHpoaVersion = JsonResultWriter.readHpoaVersion(annotationStream);
        }
        assertEquals("2025-05-06", extractedHpoaVersion);

        // File without a line starting with #version, such as this phenopacket.
        String invalidFile = JsonResultWriter.readHpoaVersion(JsonResultWriterTest.class
                .getResourceAsStream("/org/p2gx/boqa/core/phenopackets/PMID_10077612_FamilyB.json"));
        assertEquals("unknown", invalidFile);
    }
}