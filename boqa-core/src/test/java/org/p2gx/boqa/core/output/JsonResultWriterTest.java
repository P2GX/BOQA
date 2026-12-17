package org.p2gx.boqa.core.output;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.monarchinitiative.phenol.ontology.data.TermId;
import org.p2gx.boqa.core.PatientData;
import org.p2gx.boqa.core.algorithm.BoqaCounts;
import org.p2gx.boqa.core.analysis.AlgorithmResult;
import org.p2gx.boqa.core.analysis.CandidateResult;
import org.p2gx.boqa.core.analysis.PatientAnalysisResult;
import org.p2gx.boqa.core.diseases.CandidateDisease;
import org.p2gx.boqa.core.diseases.TargetDisease;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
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
    void testEachResultOnOneLine(@TempDir Path tempDir) throws IOException {
        // One patient with a blended result (A and B) and a single result (A)
        TargetDisease.PhenotypeAndGene diseaseA = new TargetDisease.PhenotypeAndGene(
                "OMIM:100001", "Disease A", "NCBIGene:1", "GENEA", Set.of(TermId.of("HP:0001250")));
        TargetDisease.PhenotypeAndGene diseaseB = new TargetDisease.PhenotypeAndGene(
                "OMIM:100002", "Disease B", "NCBIGene:2", "GENEB", Set.of(TermId.of("HP:0001263")));
        AlgorithmResult resultA = new AlgorithmResult(
                0.2, new CandidateDisease.SingleDisease(diseaseA), new BoqaCounts(1, 2, 3, 4));
        AlgorithmResult resultB = new AlgorithmResult(
                0.1, new CandidateDisease.SingleDisease(diseaseB), new BoqaCounts(1, 2, 3, 4));
        AlgorithmResult resultAB = new AlgorithmResult(
                0.7, new CandidateDisease.BlendedDisease(Set.of(diseaseA, diseaseB)), new BoqaCounts(2, 1, 3, 4));
        List<CandidateResult> results = List.of(
                new CandidateResult.BlendedResult(List.of(resultA, resultB), resultAB),
                new CandidateResult.SingleResult(resultA));
        PatientAnalysisResult patientResult = new PatientAnalysisResult(
                PatientData.fromObservedHpoTermList("patient_1", List.of("HP:0001250", "HP:0001263")), results);

        Path outPath = tempDir.resolve("out.json");
        writer.writeResults(List.of(patientResult), null, null, null, null, outPath, false);
        List<String> lines = Files.readAllLines(outPath);

        // Find the line that opens the list of results
        int listLine = 0;
        while (!lines.get(listLine).contains("\"boqaResults\"")) {
            listLine++;
        }
        // Two lines with one complete result each, then the list closes
        List<String> resultLines = lines.subList(listLine + 1, listLine + 3);
        assertTrue(resultLines.get(0).trim().startsWith("{\"componentOfBlendedResult\""));
        assertTrue(resultLines.get(1).trim().startsWith("{\"singleDiseaseResult\""));
        assertEquals("]", lines.get(listLine + 3).trim());
        for (String resultLine : resultLines) {
            String resultJson = resultLine.trim().replaceAll(",$", "");
            assertTrue(mapper.readTree(resultJson).isObject());
        }
        // Same content as Jackson's default serialization
        assertEquals(mapper.valueToTree(List.of(patientResult)), mapper.readTree(outPath.toFile()).get("results"));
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