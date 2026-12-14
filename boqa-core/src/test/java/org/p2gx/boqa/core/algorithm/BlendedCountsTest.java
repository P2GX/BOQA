package org.p2gx.boqa.core.algorithm;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.monarchinitiative.phenol.ontology.data.TermId;
import org.p2gx.boqa.core.Counter;
import org.p2gx.boqa.core.DiseaseData;
import org.p2gx.boqa.core.TestBase;
import org.p2gx.boqa.core.analysis.AlgorithmResult;
import org.p2gx.boqa.core.diseases.CandidateDisease;
import org.p2gx.boqa.core.diseases.DiseaseDataPhenolIngest;
import org.p2gx.boqa.core.diseases.TargetDisease;
import org.p2gx.boqa.core.patient.PhenopacketData;
import org.p2gx.boqa.core.patient.PhenopacketReader;
import org.phenopackets.schema.v2.Phenopacket;
import org.phenopackets.schema.v2.core.Diagnosis;
import org.phenopackets.schema.v2.core.Interpretation;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.p2gx.boqa.core.analysis.BoqaPatientAnalyzer.computeBoqaResultsRawLog;

/**
 * Compares the counts for the two diagnoses A and B of a phenopacket and for the blended disease AB
 * with reference counts computed by the code before the refactoring.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BlendedCountsTest {

    private DiseaseData diseaseData;
    private BoqaCounterFactory counterFactory;

    @BeforeAll
    void setup() throws IOException {
        // Read the diseases with phenol, as the CLI and Exomiser do
        this.diseaseData = DiseaseDataPhenolIngest.of(TestBase.hpo(), TestBase.hpoDiseases());
        this.counterFactory = new BoqaCounterFactory(TestBase.hpo());
    }

    @ParameterizedTest(name = "[{index}] {arguments}")
    @CsvFileSource(resources = "boqa_counts_for_blended_diagnoses.csv", numLinesToSkip = 1)
    void testAgainstReference(
            String jsonFile,
            String candidateDiseaseIds,
            int tnExp,
            int fnExp,
            int fpExp,
            int tpExp
    ) throws URISyntaxException {
        Path phenopacketPath = Path.of(Objects.requireNonNull(BlendedCountsTest.class
                .getResource("/org/p2gx/boqa/core/melded-phenopackets/" + jsonFile)).toURI());
        Phenopacket phenopacket = PhenopacketReader.readPhenopacket(phenopacketPath);

        // Diseases A and B from the two diagnoses, each with its gene
        List<TargetDisease.PhenotypeAndGene> diagnosedDiseases = phenopacket.getInterpretationsList().stream()
                .map(Interpretation::getDiagnosis)
                .map(this::toTargetDisease)
                .toList();
        // A, B and the blended disease AB
        List<CandidateDisease> candidates = CandidateDisease.createCandidateDiseases(diagnosedDiseases);
        assertEquals(3, candidates.size());

        Counter counter = counterFactory.createCounter(new PhenopacketData(phenopacket).getObservedTerms());
        Set<String> expectedDiseaseIds = Set.of(candidateDiseaseIds.split("\\+"));
        BoqaCounts counts = computeBoqaResultsRawLog(counter, candidates).stream()
                .filter(result -> result.candidateDisease().diseaseId().equals(expectedDiseaseIds))
                .map(AlgorithmResult::counts)
                .findFirst()
                .orElseThrow();
        assertEquals(new BoqaCounts(tpExp, fpExp, tnExp, fnExp), counts);
    }

    private TargetDisease.PhenotypeAndGene toTargetDisease(Diagnosis diagnosis) {
        String diseaseId = diagnosis.getDisease().getId();
        var gene = diagnosis.getGenomicInterpretations(0).getVariantInterpretation()
                .getVariationDescriptor().getGeneContext();
        Set<TermId> annotatedHpoIds = diseaseData.getObservedDiseaseFeatures(diseaseId).stream()
                .map(TermId::of)
                .collect(Collectors.toSet());
        return new TargetDisease.PhenotypeAndGene(
                diseaseId, diagnosis.getDisease().getLabel(), gene.getValueId(), gene.getSymbol(), annotatedHpoIds);
    }
}
