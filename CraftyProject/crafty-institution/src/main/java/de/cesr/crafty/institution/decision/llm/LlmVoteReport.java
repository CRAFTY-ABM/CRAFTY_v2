package de.cesr.crafty.institution.decision.llm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Audit trail and deterministic selection of one observed, complete policy vector. */
public record LlmVoteReport(int requestedSamples, int validSamples, String selectionMethod,
        Integer selectedSample, List<Candidate> candidates, List<Sample> samples) {
    public LlmVoteReport {
        candidates = List.copyOf(candidates);
        samples = List.copyOf(samples);
    }

    public record Attempt(int number, String prompt, String output, String error, boolean valid) { }

    public record Sample(int number, Map<String, Double> vector, List<Attempt> attempts) {
        public Sample {
            TreeMap<String, Double> normalized = new TreeMap<>();
            vector.forEach((key, value) -> normalized.put(key, value == 0.0 ? 0.0 : value));
            vector = Collections.unmodifiableMap(normalized);
            attempts = List.copyOf(attempts);
        }

        public boolean valid() { return !vector.isEmpty(); }
        public String rawOutput() { return attempts.isEmpty() ? "" : attempts.get(attempts.size() - 1).output(); }
    }

    public record Candidate(Map<String, Double> vector, int votes, long elementSupport,
            List<Integer> sampleNumbers, boolean selected) {
        public Candidate {
            vector = Collections.unmodifiableMap(new TreeMap<>(vector));
            sampleNumbers = List.copyOf(sampleNumbers);
        }
    }

    public Sample winner() {
        return selectedSample == null ? null
                : samples.stream().filter(sample -> sample.number() == selectedSample).findFirst().orElseThrow();
    }

    public static LlmVoteReport select(List<Sample> input) {
        List<Sample> samples = input.stream().sorted(Comparator.comparingInt(Sample::number)).toList();
        Map<Map<String, Double>, List<Integer>> groups = new LinkedHashMap<>();
        Map<String, Map<Double, Integer>> frequencies = new TreeMap<>();
        int valid = 0;
        for (Sample sample : samples) {
            if (!sample.valid()) continue;
            valid++;
            groups.computeIfAbsent(sample.vector(), key -> new ArrayList<>()).add(sample.number());
            sample.vector().forEach((policy, value) -> frequencies.computeIfAbsent(policy, key -> new TreeMap<>())
                    .merge(value, 1, Integer::sum));
        }
        List<Candidate> candidates = new ArrayList<>();
        groups.forEach((vector, numbers) -> {
            long support = vector.entrySet().stream()
                    .mapToLong(entry -> frequencies.get(entry.getKey()).get(entry.getValue())).sum();
            candidates.add(new Candidate(vector, numbers.size(), support, numbers, false));
        });
        // Exact votes dominate. Component support breaks vote ties (and is decisive if all vectors are unique).
        // Remaining ties use numeric lexicographic order by sorted policy ID, never response arrival time.
        candidates.sort(Comparator.comparingInt(Candidate::votes).reversed()
                .thenComparing(Comparator.comparingLong(Candidate::elementSupport).reversed())
                .thenComparing((left, right) -> compareVectors(left.vector(), right.vector())));
        if (candidates.isEmpty()) {
            return new LlmVoteReport(samples.size(), 0, "no_valid_samples", null, candidates, samples);
        }
        Candidate best = candidates.get(0);
        candidates.set(0, new Candidate(best.vector(), best.votes(), best.elementSupport(), best.sampleNumbers(), true));
        return new LlmVoteReport(samples.size(), valid,
                best.votes() > 1 ? "exact_vector_votes" : "element_support",
                best.sampleNumbers().get(0), candidates, samples);
    }

    private static int compareVectors(Map<String, Double> left, Map<String, Double> right) {
        for (String policy : left.keySet()) {
            int comparison = Double.compare(left.get(policy), right.get(policy));
            if (comparison != 0) return comparison;
        }
        return 0;
    }
}
