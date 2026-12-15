package org.p2gx.boqa.core.algorithm;

import org.monarchinitiative.phenol.annotations.formats.hpo.HpoDiseases;
import org.p2gx.boqa.core.TestBase;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * Reads and writes the CSV files with reference counts that {@link SetCounterTest} and {@link BlendedCountsTest}
 * compare against. Writing creates the whole header: what the rows are, the data versions, what is counted, how to
 * regenerate the counts and how to see their history.
 */
final class ReferenceCountsFile {

    /** System property that switches the tests from comparing the counts to regenerating the reference files. */
    static final String REGENERATE_PROPERTY = "regenerateReferenceCounts";

    // Relative to the boqa-core module, which is the working directory of the tests
    private static final Path RESOURCE_DIR = Path.of("src/test/resources/org/p2gx/boqa/core/algorithm");
    // The same directory relative to the repository root, for the git log command in the header
    private static final Path REPOSITORY_PATH = Path.of("boqa-core").resolve(RESOURCE_DIR);
    private static final String REGENERATE_COMMAND = "./mvnw -pl boqa-core test"
            + " -Dtest='SetCounterTest,BlendedCountsTest' -D" + REGENERATE_PROPERTY + "=true";

    /** One row: a phenopacket, the IDs of one candidate disease (joined by "+") and its counts. */
    record Row(String phenopacketFile, String diseaseIds, BoqaCounts counts) {

        Row withCounts(BoqaCounts newCounts) {
            return new Row(phenopacketFile, diseaseIds, newCounts);
        }

        // Column order: tn, fn, fp, tp
        String toCsvLine() {
            return String.join(",", phenopacketFile, diseaseIds,
                    String.valueOf(counts.tnBoqaCount()), String.valueOf(counts.fnBoqaCount()),
                    String.valueOf(counts.fpBoqaCount()), String.valueOf(counts.tpBoqaCount()));
        }

        static Row fromCsvLine(String line) {
            String[] fields = line.split(",");
            BoqaCounts counts = new BoqaCounts(
                    Integer.parseInt(fields[5]),
                    Integer.parseInt(fields[4]),
                    Integer.parseInt(fields[2]),
                    Integer.parseInt(fields[3]));
            return new Row(fields[0], fields[1], counts);
        }
    }

    private ReferenceCountsFile() {
    }

    /** Message for a failing comparison, pointing to the header of the reference file. */
    static String failureMessage(String fileName) {
        return "Counts differ from " + fileName + ". If the change is intended, "
                + "see the header of that file for how to regenerate the counts.";
    }

    /** Reads the rows of a reference file from the test resources in the source tree. */
    static List<Row> readRows(String fileName) throws IOException {
        return Files.readAllLines(RESOURCE_DIR.resolve(fileName)).stream()
                .filter(line -> !line.startsWith("#") && !line.isBlank())
                .skip(1) // column names
                .map(Row::fromCsvLine)
                .toList();
    }

    /**
     * Writes a reference file with a newly created header.
     *
     * @param fileName           name of the file in the test resources
     * @param testClass          the test that compares against the file
     * @param rowDescription     what each row holds, e.g. "each phenopacket with its diagnosis"
     * @param phenopacketSource  where the phenopackets come from, e.g. "phenopacket-store 0.1.24"
     * @param diseaseColumn      name of the column with the disease IDs
     * @param rows               the rows with their counts
     */
    static void write(String fileName, Class<?> testClass, String rowDescription, String phenopacketSource,
                      String diseaseColumn, List<Row> rows) throws IOException {
        long phenopacketCount = rows.stream().map(Row::phenopacketFile).distinct().count();
        String diseaseDatabases = TestBase.DISEASE_DATABASES.stream()
                .map(Enum::name).sorted().collect(Collectors.joining(", "));
        HpoDiseases hpoDiseases = TestBase.hpoDiseases();

        List<String> lines = new ArrayList<>(List.of(
                "# Reference counts for " + testClass.getSimpleName() + ": " + rowDescription,
                "# " + phenopacketCount + " phenopackets from " + phenopacketSource
                        + "; HPO " + TestBase.hpo().version().orElse("unknown")
                        + ", HPOA " + hpoDiseases.version().orElse("unknown")
                        + " (" + diseaseDatabases + ", cohort size " + TestBase.COHORT_SIZE + ")"
                        + ", phenol " + phenolVersion(),
                "# Only terms below HP:0000118 are counted, without the root",
                "# Regenerate only after an intended change, check git diff and commit with that change:",
                "# " + REGENERATE_COMMAND,
                "# History: git log -- " + REPOSITORY_PATH.resolve(fileName),
                "PHENOPACKET_ID," + diseaseColumn + ",TN,FN,FP,TP"));
        rows.forEach(row -> lines.add(row.toCsvLine()));
        Files.write(RESOURCE_DIR.resolve(fileName), lines);
    }

    // Version from the Maven metadata that every phenol JAR contains
    private static String phenolVersion() throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Objects.requireNonNull(HpoDiseases.class.getResourceAsStream(
                "/META-INF/maven/org.monarchinitiative.phenol/phenol-annotations/pom.properties"))) {
            properties.load(in);
        }
        return properties.getProperty("version");
    }
}
