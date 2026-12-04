package de.cesr.crafty.institution.communication;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** One row per institution, decision year, and policy: independent versus applied change. */
public final class PolicyComparisonCsvWriter {
    private static final String HEADER =
            "decision_year,institution_id,policy_id,round_0_decision,final_applied_decision,delta,changed";

    private PolicyComparisonCsvWriter() { }

    public static void write(Path communicationDirectory, NegotiationManager.Result result) throws IOException {
        Files.createDirectories(communicationDirectory);
        for (String institution : result.institutions()) {
            Path file = communicationDirectory.resolve(institution + "_policy_initial_final.csv");
            Map<Key, String> rows = readExisting(file);
            NegotiationManager.DecisionRecord initial = result.decisions().stream()
                    .filter(record -> record.institutionId().equals(institution) && record.round() == 0)
                    .findFirst().orElseThrow();
            Map<String, Double> finalValues = result.finalPolicyVectors().get(institution);
            if (!initial.policyDecisions().keySet().equals(finalValues.keySet())) {
                throw new IllegalStateException("Initial and final policy IDs differ for " + institution);
            }
            // Reformatting or rerunning the same decision year replaces its rows, without duplicates.
            rows.keySet().removeIf(key -> key.year() == result.year());
            new TreeMap<>(initial.policyDecisions()).forEach((policy, value) -> {
                double start = canonical(value);
                double end = canonical(finalValues.get(policy));
                double delta = canonical(end - start);
                rows.put(new Key(result.year(), policy), result.year() + "," + institution + "," + policy
                        + "," + start + "," + end + "," + delta + "," + (Double.compare(start, end) != 0));
            });
            StringBuilder csv = new StringBuilder(HEADER).append('\n');
            rows.values().forEach(row -> csv.append(row).append('\n'));
            Files.writeString(file, csv, StandardCharsets.UTF_8);
        }
    }

    private static Map<Key, String> readExisting(Path file) throws IOException {
        Map<Key, String> rows = new TreeMap<>();
        if (!Files.exists(file)) return rows;
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !HEADER.equals(lines.get(0))) {
            throw new IOException("Unexpected policy comparison CSV header: " + file);
        }
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).isBlank()) continue;
            String[] fields = lines.get(i).split(",", -1);
            if (fields.length != 7) throw new IOException("Malformed policy comparison row in " + file);
            try {
                rows.put(new Key(Integer.parseInt(fields[0]), fields[2]), lines.get(i));
            } catch (NumberFormatException exception) {
                throw new IOException("Malformed decision year in " + file, exception);
            }
        }
        return rows;
    }

    private static double canonical(double value) { return value == 0.0 ? 0.0 : value; }

    private record Key(int year, String policy) implements Comparable<Key> {
        @Override public int compareTo(Key other) {
            int byYear = Integer.compare(year, other.year);
            return byYear != 0 ? byYear : policy.compareTo(other.policy);
        }
    }
}
