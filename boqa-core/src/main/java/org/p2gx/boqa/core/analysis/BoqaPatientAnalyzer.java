package org.p2gx.boqa.core.analysis;

import org.p2gx.boqa.core.Counter;
import org.p2gx.boqa.core.PatientData;
import org.p2gx.boqa.core.algorithm.AlgorithmParameters;
import org.p2gx.boqa.core.algorithm.BoqaCounts;
import org.p2gx.boqa.core.algorithm.SetCounter;
import org.p2gx.boqa.core.diseases.CandidateDisease;
import org.p2gx.boqa.core.diseases.TargetDisease;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Performs BOQA analysis for a given query set of HPO terms (patient's data).
 * <p>
 * This class evaluates a single patient's phenotypic profile (HPO terms)
 * against all HPOA-annotated diseases and computes probability scores for
 * diagnostic ranking.
 */
public final class BoqaPatientAnalyzer {

    private static final Logger LOGGER = LoggerFactory.getLogger(BoqaPatientAnalyzer.class);

    /**
     * Computes unnormalized BOQA log scores (log(probabilities))
     * for each HPOA-annotated disease, given a query set of HPO terms (patient's
     * data).
     * This function is also intended to be used in the BoqaPrioritiser of Exomiser.
     *
     * <p>
     * For each HPOA-annotated disease, this method performs the following steps:
     * <ol>
     * <li>Compute {@link BoqaCounts} using the provided
     * {@link SetCounter}</li>
     * <li>Calculate un-normalized log probability using
     * {@link #computeUnnormalizedLogProbability(AlgorithmParameters, BoqaCounts)}</li>
     * </ol>
     *
     * @param counter     The counter object that computes BoqaCounts for each
     *                    HPOA-annotated disease
     * @return A {@link PatientAnalysisResult} containing the patient data along with
     *         counts and raw log scores for each HPOA-annotated disease.
     */
    public static  List<AlgorithmResult> computeBoqaResultsRawLog(
            Counter counter, List<CandidateDisease> diseaseCandidateList) {
        return computeBoqaResultsRawLog(counter, diseaseCandidateList, AlgorithmParameters.defaultParams());
    }

    public static List<AlgorithmResult> computeBoqaResultsRawLog(
            Counter counter, List<CandidateDisease> diseaseCandidateList,
            AlgorithmParameters params) {
        return diseaseCandidateList
                .parallelStream() // fast: computes counts + scores in parallel
                .map( dc-> {
                        BoqaCounts bc = counter.computeBoqaCounts(
                                dc.annotatedHpoTermIds());
                        double rawScore = computeUnnormalizedLogProbability(params, bc);
                        return new AlgorithmResult(rawScore, dc, bc);
                    })
                .collect(Collectors.toCollection(ArrayList::new));
    }



    /**
     * To do, consider making API a little more convenient and reduced code
     * duplication with above
     * 
     * @param
     * @param
     * @return
     */
    public static List<AlgorithmResult> computeBoqaResultsRescaled(
            List<AlgorithmResult> unscaledResults) {
        return Util.reScaledRawLogBoqaExomiserScoresNew(unscaledResults);
    }

    /**
     * Computes normalized BOQA scores (probabilities) for each HPOA-annotated
     * disease,
     * given a query set of HPO terms (patient's data),
     * and sorts the diseases by score.
     *
     * <p>
     * This method performs the complete BOQA analysis pipeline:
     * <ol>
     * <li>Calculate un-normalized probabilities using
     * {@link #computeBoqaResultsRawLog(Counter, List, AlgorithmParameters)
     *  computeBoqaResultsRawLog(Counter, List&lt;CandidateDisease&gt;, AlgorithmParameters)}}</li>
     * <li>Normalize the probabilities so that they sum up to 1.0 across all
     * diseases</li>
     * <li>Sort results by score (descending) and limit to top results</li>
     * </ol>
     *
     * @param patientData  Query data (symptoms/features observed in a patient)
     * @param counter      The counter object that computes BoqaCounts for each
     *                     HPOA-annotated disease
     * @param resultsLimit Maximum number of top-scoring diseases to return
     * @return A {@link PatientAnalysisResult} containing the patient data along with
     *         a list of {@link BoqaResult} sorted by score.
     *         <p>
     */
    public static List<CandidateResult> computeBoqaResults(
            PatientData patientData,
            Counter counter,
            int resultsLimit, 
            AlgorithmParameters params,
            List<CandidateDisease> diseaseCandidateList) {

        // Get AlgorithmResult (which also contain CandidateDisease now) with raw log scores
        List<AlgorithmResult> rawLogBoqaResults =
                computeBoqaResultsRawLog(
                        counter, diseaseCandidateList, params);

        // Sort by raw log score
        rawLogBoqaResults.sort(Comparator.comparingDouble(AlgorithmResult::boqaScore).reversed());

        // Find max log-prob
        double maxLogP = rawLogBoqaResults.stream()
                .mapToDouble(AlgorithmResult::boqaScore)
                .max()
                .orElse(Double.NEGATIVE_INFINITY);

        // Compute sum of exp(logP - maxLogP)
        double sum = rawLogBoqaResults.stream()
                .mapToDouble(r -> Math.exp(r.boqaScore() - maxLogP))
                .sum();

        // Normalize
        List<AlgorithmResult> allResults = new ArrayList<>();
        rawLogBoqaResults.forEach(r -> {
            double normProb = Math.exp(r.boqaScore() - maxLogP) / sum;
            // TODO here (or in computeBoqaResultsRawLog) we can place an interface that allows
            //    us to try different scoring approaches, as long as they don't need blended and
            //    not blended results at the same time
            allResults.add(new AlgorithmResult(normProb, r.candidateDisease(), r.counts()));
        });

        // Use CandidateResult only now. Filter out blended and create map from single diseases to allResults
        Map<TargetDisease.DiseaseGeneKey, AlgorithmResult> singleResultsByKey =
                allResults.stream()
                        .filter(r -> r.candidateDisease() instanceof CandidateDisease.SingleDisease single
                                && single.disease() instanceof TargetDisease.PhenotypeAndGene)
                        .collect(Collectors.toMap(
                                r -> {
                                    var single =
                                            (CandidateDisease.SingleDisease) r.candidateDisease();
                                    var disease =
                                            (TargetDisease.PhenotypeAndGene) single.disease();

                                    return new TargetDisease.DiseaseGeneKey(
                                            disease.diseaseId(),
                                            disease.geneId());
                                },
                                Function.identity()
                        ));

        List<CandidateResult> candidateResults = allResults.stream()
                .map(r -> toCandidateResult(r, singleResultsByKey))
                .toList();

        return candidateResults.stream()
                .filter(r ->
                        !(r instanceof CandidateResult.BlendedResult)
                                // TODO this here is where we can place code that needs both blended
                                //  and non-blended results at the same time
                                || r.improvedComparedToBestSingleDisease())
                .sorted()
                .limit(resultsLimit)
                .toList();
    }


private static CandidateResult toCandidateResult(
        AlgorithmResult result,
        Map<TargetDisease.DiseaseGeneKey, AlgorithmResult> singleResultsByKey) {

    return switch (result.candidateDisease()) {
        case CandidateDisease.SingleDisease ignored ->
                new CandidateResult.SingleResult(result);

        case CandidateDisease.BlendedDisease blended -> {
            List<AlgorithmResult> components =
                    blended.diseaseComponentsOfBlended().stream()
                            .map(disease -> new TargetDisease.DiseaseGeneKey(
                                    disease.diseaseId(),
                                    disease.geneId()))
                            .map(singleResultsByKey::get)
                            .toList();

            yield new CandidateResult.BlendedResult(
                    components,
                    result
            );
        }
    };
}

    /**
     * Computes the un-normalized BOQA log probability for given BoqaCounts and
     * parameters:
     * <p>
     * log(P) = fp × log(α) + fn × log(β) + tn × log(1-α) + tp × log(1-β)
     * </p>
     * 
     * @param params alpha, beta, log(alpha), log(beta) etc.
     * @param counts The {@link BoqaCounts} for a query and a disease.
     * @return The un-normalized BOQA log probability score.
     */
    static double computeUnnormalizedLogProbability(AlgorithmParameters params, BoqaCounts counts) {
        return counts.fpBoqaCount() * params.getLogAlpha() +
                counts.fnBoqaCount() * params.getLogBeta() +
                counts.tnBoqaCount() * params.getLogOneMinusAlpha() +
                counts.tpBoqaCount() * params.getLogOneMinusBeta();
    }

    /**
     * Computes the un-normalized BOQA probability P for a given set of BoqaCounts
     * and parameters
     * <p>
     * P = α<sup>fpBoqaCount</sup> × β<sup>fpBoqaCount</sup> ×
     * (1-α)<sup>fnBoqaCount</sup> × (1-β)<sup>tpBoqaCount</sup>
     * </pre>
     * 
     * @param alpha  False positive rate parameter.
     * @param beta   False negative rate parameter.
     * @param counts The {@link BoqaCounts} for a disease.
     * @return The un-normalized probability score.
     */
    static double computeUnnormalizedProbability(double alpha, double beta, BoqaCounts counts) {
        return Math.pow(alpha, counts.fpBoqaCount()) *
                Math.pow(beta, counts.fnBoqaCount()) *
                Math.pow(1 - alpha, counts.tnBoqaCount()) *
                Math.pow(1 - beta, counts.tpBoqaCount());
    }
}

