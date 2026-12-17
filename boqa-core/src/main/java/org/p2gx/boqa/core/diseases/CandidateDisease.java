package org.p2gx.boqa.core.diseases;

import com.fasterxml.jackson.annotation.JsonIgnore;
import org.monarchinitiative.phenol.ontology.data.TermId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;


/**
 * The Candidate Disease in the Blended setting is either a single Mendelian disease or a mix of two or more such diseases.
 * 'permits' restricts implementation strictly to these two scenarios. The class can be used like this:
 * <pre>
 * public void processDisease(CandidateDisease candidateDisease) {
 *    switch (candidateDisease) {
 *       case CandidateDisease.Single s -> {
 *          System.out.println("Processing single disease: " + s.disease().diseaseLabel());
 *       }
 *       case CandidateDisease.Blended b -> {
 *         System.out.println("Processing " + b.diseaseComponentsOfBlended().size() + " blended diseases");
 *         List<TargetDisease> list = b.diseaseComponentsOfBlended();
 *      }
 *     }
 *  }
 * </pre>
 */
public sealed interface CandidateDisease permits CandidateDisease.SingleDisease, CandidateDisease.BlendedDisease {
    Logger LOGGER = LoggerFactory.getLogger("org.p2gx.boqa.core.diseases.CandidateDisease");
    // This is the merged disease (or the single Mendelian disease for "Single"), i.e., the disease we will be testing
    Set<String> diseaseId();
    Set<String> diseaseLabel();
    @JsonIgnore
    Set<TermId> annotatedHpoTermIds();
    Set<TargetDisease> diseases();
   /**
     * A single Mendelian disease.
     */
    record SingleDisease(TargetDisease disease) implements CandidateDisease {
        @Override
        public Set<TargetDisease> diseases() {
            return Set.of(disease);
        }

        @Override
        public Set<String> diseaseId(){ return Set.of(disease.diseaseId());}

        @Override
        public Set<String> diseaseLabel(){ return Set.of(disease.diseaseLabel());}

        @Override
        public Set<TermId> annotatedHpoTermIds() {
            return disease.annotatedHpoIds();
        }
    }

    /**
     * A list of two or more Mendelian diseases (related to distinct genes) with a final blended disease.
     */
    record BlendedDisease(Set<TargetDisease.PhenotypeAndGene> diseaseComponentsOfBlended) implements CandidateDisease {
        public BlendedDisease {
            if (diseaseComponentsOfBlended == null || diseaseComponentsOfBlended.size() < 2) {
                throw new IllegalArgumentException("Blended diseases must contain at least 2 diseaseComponentsOfBlended");
            }
        }
        @Override
        public Set<String> diseaseId() {
            return diseaseComponentsOfBlended.stream().map(TargetDisease.PhenotypeAndGene::diseaseId).collect(Collectors.toSet());
        }
        @Override
        public Set<String> diseaseLabel() {
            return diseaseComponentsOfBlended.stream().map(TargetDisease.PhenotypeAndGene::diseaseLabel).collect(Collectors.toSet());
        }
        Set<String> geneId() {
            return diseaseComponentsOfBlended.stream().map(TargetDisease.PhenotypeAndGene::geneId).collect(Collectors.toSet());
        }
        Set<String> geneSymbol() {
            return diseaseComponentsOfBlended.stream().map(TargetDisease.PhenotypeAndGene::geneSymbol).collect(Collectors.toSet());
        }
        @Override
        public Set<TargetDisease> diseases() {
            return diseaseComponentsOfBlended.stream()
                    .map(g -> (TargetDisease) g)
                    .collect(Collectors.toSet());
        }

        @Override
        public Set<TermId> annotatedHpoTermIds() {
            return diseaseComponentsOfBlended.stream().flatMap(
                    d->d.annotatedHpoIds().stream()).collect(Collectors.toSet());
        }
    }

    static List<CandidateDisease> createSingleDiseaseCandidates(List<? extends TargetDisease> targetDiseases) {
        return targetDiseases.stream()
                .map(SingleDisease::new)
                .map(candidate -> (CandidateDisease) candidate)
                .toList();
    }

    static List<CandidateDisease> createCandidateDiseases(List<TargetDisease.PhenotypeAndGene> targetDiseases) {
        List<CandidateDisease> candidates = new ArrayList<>(createSingleDiseaseCandidates(targetDiseases));

        List<Set<TargetDisease.PhenotypeAndGene>> diseaseNplet = makeAllowedCombinations(targetDiseases);
        // Create candidateDisease disease pairs except if a disease pair has the same gene
        diseaseNplet.forEach(pair -> candidates.add(new BlendedDisease(pair)));
        return candidates;
    }

    static List<Set<TargetDisease.PhenotypeAndGene>> makeAllowedCombinations(List<TargetDisease.PhenotypeAndGene> targetDiseases){
        // Only paired combinations supported for now

        List<Set<TargetDisease.PhenotypeAndGene>> diseasePairs = IntStream.range(0, targetDiseases.size())
                .boxed()
                .flatMap(i -> IntStream.range(i + 1, targetDiseases.size())
                        // ensure a disease is not paired with itself AND the genes differ
                        .filter(j -> {
                            var first = targetDiseases.get(i);
                            var second = targetDiseases.get(j);

                            return !first.diseaseId().equals(second.diseaseId())
                                    && !first.geneId().equals(second.geneId());
                        })
                        .mapToObj(j -> Set.of(
                                targetDiseases.get(i),
                                targetDiseases.get(j))))
                .toList();
        return diseasePairs;
    }

}