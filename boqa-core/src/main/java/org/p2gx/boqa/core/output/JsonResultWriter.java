package org.p2gx.boqa.core.output;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.github.luben.zstd.ZstdOutputStream;

import org.p2gx.boqa.core.Writer;
import org.p2gx.boqa.core.algorithm.AlgorithmParameters;
import org.p2gx.boqa.core.analysis.BoqaPatientAnalyzer;
import org.p2gx.boqa.core.analysis.PatientAnalysisResult;
import org.p2gx.boqa.core.analysis.BoqaResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Writes BOQA analysis results to a JSON file.
 * <p>
 * This implementation of {@link Writer} serializes a set of {@link BoqaResult} along with
 * metadata about the HPO ontology, HPOA annotations, algorithm parameters, CLI arguments, and
 * system information into a human-readable JSON file.
 * <p>
 * The JSON output includes:
 * <ul>
 *   <li>Metadata with timestamps, versions, and system details.</li>
 *   <li>The BOQA analysis results.</li>
 * </ul>
 * <p>
 * Version extraction for HPO and HPOA files is handled via {@link #extractHpVersion(String)}
 * and {@link #readHpoaVersion(Path)} (or the InputStream overload for testing).
 *
 * @author
 *   <a href="mailto:leonardo.chimirri@bih-charite.de">Leonardo Chimirri</a>
 * @implNote The JSON is indented down to the list of results, and each result is written on one line,
 * via {@link DepthLimitedPrettyPrinter}.
 * @implNote Future enhancement: Consider parameterizing or customizing JSON output formatting (e.g., compact vs. indented).
 */
public class JsonResultWriter implements Writer {
    private static final Logger LOGGER = LoggerFactory.getLogger(JsonResultWriter.class);

    private static final Pattern DATE_PATTERN = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    static final String ZST_SUFFIX = ".zst";
    // Depth of the list of results: file, results, patient, boqaResults
    static final int RESULT_LIST_DEPTH = 4;

    @Override
    public void writeResults(List<PatientAnalysisResult> patientAnalysisResults,
                             Path hpoPath,
                             Path hpoaPath,
                             String cliArgs,
                             Map<String, Object> algorithmParams,
                             Path outPath,
                             boolean compress
    ) throws IOException {

        ObjectMapper mapper = new ObjectMapper();
        if (hpoPath == null) {
            LOGGER.info("The path to the HPO is null, setting to \"unknown\" in output file.");
            hpoPath = Path.of("unknown");
        }
        String hpoVersion;

        try (InputStream in = Files.newInputStream(hpoPath)) {
            JsonNode root = mapper.readTree(in);
            String versionUrl = root
                    .path("graphs")
                    .get(0)
                    .path("meta")
                    .path("version")
                    .asText();

            hpoVersion = extractHpVersion(versionUrl);
        }
        catch (IOException exception){
            LOGGER.warn("The path to the HPO seems unknwon, unclear what was used! Setting it to \"unknown\" in the output file.");
            hpoVersion = "unknown";
        }

        String hpoaVersion = readHpoaVersion(hpoaPath);
        String boqaVersion = JsonResultWriter.class
                .getPackage()
                .getImplementationVersion();
        if (boqaVersion == null) {
            LOGGER.info("The BOQA version could not be retrieved, setting it to \"unknown\" in output file.");
            boqaVersion = "unknown";
        }
        if (algorithmParams == null) {
            algorithmParams = Map.of("alpha", "unkown", "beta", "unkown");
            LOGGER.info("Algorithm parameters are null, setting them both to \"unknown\" in output file.");
        }
        if (cliArgs == null) {
            LOGGER.info("CLI arguments are null, setting them to \"unknown\" in output file.");
            cliArgs = "unknown";
        }
        Metadata metadata = new Metadata(
                Instant.now().toString(),
                hpoVersion,
                hpoaVersion,
                // TODO fix hardcoded version
                //Map.of("phenopacketStoreVersion", "v0.1.24"),
                algorithmParams,
                cliArgs,
                Map.of(
                        "javaVersion", System.getProperty("java.version"),
                        "os", System.getProperty("os.name"),
                        "arch", System.getProperty("os.arch"),
                        "boqaVersion", boqaVersion
                )
        );

        ResultBundle bundle = new ResultBundle(metadata, patientAnalysisResults);
        // Indent down to the list of results; write each result on one line
        ObjectWriter resultWriter = mapper.writer(new DepthLimitedPrettyPrinter(RESULT_LIST_DEPTH));
        if (compress) {
            Path compressedPath = withZstSuffix(outPath);
            LOGGER.info("Writing zstd-compressed results to {}", compressedPath);
            try (
                    OutputStream fileOut = Files.newOutputStream(compressedPath);
                    ZstdOutputStream zstdOut = new ZstdOutputStream(fileOut)
            ) {
                resultWriter.writeValue(zstdOut, bundle);
            }
        } else {
            LOGGER.info("Writing results to {}", outPath);
            try (OutputStream out = Files.newOutputStream(outPath)) {
                resultWriter.writeValue(out, bundle);
            }
        }
    }

    /**
     * Appends {@code .zst} to the file name, unless it already ends with it.
     */
    static Path withZstSuffix(Path outPath) {
        String fileName = outPath.getFileName().toString();
        if (fileName.endsWith(ZST_SUFFIX)) {
            return outPath;
        }
        return outPath.resolveSibling(fileName + ZST_SUFFIX);
    }

    public static String extractHpVersion(String versionUrl) throws IOException {

        return Arrays.stream(versionUrl.split("/"))
                .filter(part -> DATE_PATTERN.matcher(part).matches())
                .findFirst()
                .orElse("unknown");
    }

    public static String readHpoaVersion(Path hpoaPath) throws IOException {
        if (hpoaPath == null) {
            LOGGER.info("The path to the HPOA is null, setting to \"unknown\" in output file.");
            return "unknown";
        }
        try (BufferedReader reader = Files.newBufferedReader(hpoaPath, StandardCharsets.UTF_8)) {
            return readVersionFromReader(reader);
        }
    }
    // Overload for testing purposes.
    public static String readHpoaVersion(InputStream inputStream) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            return readVersionFromReader(reader);
        }
    }

    private static String readVersionFromReader(BufferedReader reader) throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            line = line.trim();
            if (line.startsWith("#version:")) {
                return line.substring("#version:".length()).trim();
            }
        }
        return "unknown";
    }

}

