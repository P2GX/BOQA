package org.p2gx.boqa.core.algorithm;

import org.monarchinitiative.phenol.ontology.data.TermId;
import org.p2gx.boqa.core.Counter;
import org.p2gx.boqa.core.DiseaseData;
import org.p2gx.boqa.core.TestBase;
import org.p2gx.boqa.core.analysis.CandidateResult;
import org.p2gx.boqa.core.diseases.CandidateDisease;
import org.p2gx.boqa.core.diseases.DiseaseDataPhenolIngest;
import org.p2gx.boqa.core.diseases.TargetDisease;
import org.p2gx.boqa.core.patient.PhenopacketData;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.monarchinitiative.phenol.ontology.data.Ontology;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.p2gx.boqa.core.analysis.BoqaPatientAnalyzer.computeBoqaResults;
import static org.junit.jupiter.api.Assertions.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SetCounterTest {

    private static final String REFERENCE_FILE = "boqa_counts_for_diagnosed_diseases.csv";

    private DiseaseData diseaseData;
    private List<CandidateDisease> diseaseCandidateList;
    private Ontology hpo;

    @BeforeAll
    void setup() throws IOException {
        this.hpo = TestBase.hpo();
        // Read the diseases with phenol, as the CLI and Exomiser do
        this.diseaseData = DiseaseDataPhenolIngest.of(hpo, TestBase.hpoDiseases());
        List<TargetDisease.PhenotypeOnly> targetDiseaseList = diseaseData.getDiseaseIds().stream()
                .map(d -> new TargetDisease.PhenotypeOnly(d,"LABEL",
                        diseaseData.getObservedDiseaseFeatures(d).stream()
                                .map(TermId::of).collect(Collectors.toSet())
                )).toList();
        // TODO only single diseases ok?
        this.diseaseCandidateList = CandidateDisease.createSingleDiseaseCandidates(targetDiseaseList);
    }

    @ParameterizedTest(name = "[{index}] {arguments}")
    @DisabledIfSystemProperty(named = ReferenceCountsFile.REGENERATE_PROPERTY, matches = "true")
    @CsvFileSource(
            resources = REFERENCE_FILE,
            delimiter = ',',
            numLinesToSkip = 1
            // useHeadersInDisplayName = true // does not work, don't use it
    )
    void testAgainstReference(
            String jsonFile,
            String diagnosedDiseaseId,
            int tnExp,
            int fnExp,
            int fpExp,
            int tpExp
    ) throws URISyntaxException, IOException {
        BoqaCounts referenceBoqaCounts = new BoqaCounts(
                tpExp,
                fpExp,
                tnExp,
                fnExp
        );
        assertEquals(referenceBoqaCounts, computeCounts(jsonFile, diagnosedDiseaseId),
                ReferenceCountsFile.failureMessage(REFERENCE_FILE));
    }

    /**
     * Rewrites the reference file with the counts of the current code. Runs only with
     * {@code -DregenerateReferenceCounts=true}; see the header of the reference file.
     */
    @Test
    @EnabledIfSystemProperty(named = ReferenceCountsFile.REGENERATE_PROPERTY, matches = "true")
    void regenerateReferenceCounts() throws URISyntaxException, IOException {
        List<ReferenceCountsFile.Row> rows = new ArrayList<>();
        for (ReferenceCountsFile.Row row : ReferenceCountsFile.readRows(REFERENCE_FILE)) {
            rows.add(row.withCounts(computeCounts(row.phenopacketFile(), row.diseaseIds())));
        }
        ReferenceCountsFile.write(REFERENCE_FILE, SetCounterTest.class, "each phenopacket with its diagnosis",
                TestBase.PHENOPACKETS_SOURCE, "DIAGNOSED_DISEASE_ID", rows);
    }

    private BoqaCounts computeCounts(String jsonFile, String diagnosedDiseaseId)
            throws URISyntaxException, IOException {
        URL resourceUrl = SetCounterTest.class
                .getResource("/org/p2gx/boqa/core/phenopackets/" + jsonFile);
        if (resourceUrl == null) {
            throw new IOException("Resource not found: " + jsonFile);
        }
        Path ppkt = Path.of(resourceUrl.toURI());
        int limit =  Integer.MAX_VALUE;
        AlgorithmParameters params = AlgorithmParameters.create(0.2,0.3); // numbers don't matter
        List<CandidateDisease> diagnosedCandidate = diseaseCandidateList.stream()
                .filter(d -> Objects.equals(d.diseaseId(), Set.of(diagnosedDiseaseId)))
                .toList();
        if (diagnosedCandidate.isEmpty()) {
            throw new IllegalArgumentException(
                    "Disease " + diagnosedDiseaseId + " of " + jsonFile + " is not in the HPOA");
        }
        PhenopacketData patient = new PhenopacketData(ppkt);
        BoqaCounterFactory context = new BoqaCounterFactory(hpo);
        Counter counter = context.createCounter(patient.getObservedTerms());

        List<CandidateResult> candidateResults = computeBoqaResults(patient, counter, limit, params, diagnosedCandidate);
        return candidateResults.getFirst().counts();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queriesWithoutPhenotypicAbnormality")
    void queryWithoutPhenotypicAbnormality_throws(String testName, Set<TermId> patientTerms) {
        BoqaCounterFactory counterFactory = new BoqaCounterFactory(hpo);
        assertThrows(EmptyQueryException.class, () -> counterFactory.createCounter(patientTerms));
    }

    private static Stream<Arguments> queriesWithoutPhenotypicAbnormality() {
        return Stream.of(
                Arguments.of("No terms", Set.of()),
                // HP:0000005 Mode of inheritance is not below Phenotypic abnormality
                Arguments.of("Only Mode of inheritance", Set.of(TermId.of("HP:0000005")))
        );
    }
}
