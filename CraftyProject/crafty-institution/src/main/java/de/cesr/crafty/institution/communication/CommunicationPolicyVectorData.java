package de.cesr.crafty.institution.communication;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.Set;
import java.util.stream.Stream;

/** Round 0 and final policy decisions, ordered by policy ID for diagram labels. */
public final class CommunicationPolicyVectorData {
    private static final String SUFFIX = "_policy_initial_final.csv";

    private CommunicationPolicyVectorData() { }

    public record Value(String policyId, double initial, double finalDecision, double delta) { }

    public static Set<String> institutions(Path communicationDirectory) throws IOException {
        Set<String> ids = new TreeSet<>();
        if (!Files.isDirectory(communicationDirectory)) return ids;
        try (Stream<Path> files = Files.list(communicationDirectory)) {
            files.filter(Files::isRegularFile).map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(SUFFIX))
                    .forEach(name -> ids.add(name.substring(0, name.length() - SUFFIX.length())));
        }
        return ids;
    }

    public static Map<String, List<Value>> read(Path communicationDirectory, int year,
            Set<String> institutionIds) throws IOException {
        Map<String, List<Value>> vectors = new TreeMap<>();
        for (String institution : institutionIds) {
            Path file = communicationDirectory.resolve(institution + SUFFIX);
            if (!Files.exists(file)) continue;
            List<List<String>> table = CommunicationNetworkData.parse(Files.readString(file, StandardCharsets.UTF_8));
            if (table.isEmpty()) throw new IOException("Empty policy comparison CSV: " + file);
            List<String> header = table.get(0);
            if (!header.isEmpty()) header.set(0, header.get(0).replace("\uFEFF", ""));
            Map<String, Integer> columns = new TreeMap<>();
            for (int i = 0; i < header.size(); i++) columns.put(header.get(i), i);
            for (String required : List.of("decision_year", "institution_id", "policy_id",
                    "round_0_decision", "final_applied_decision", "delta")) {
                if (!columns.containsKey(required)) throw new IOException("Missing " + required + " in " + file);
            }
            List<Value> values = new ArrayList<>();
            for (int row = 1; row < table.size(); row++) {
                List<String> fields = table.get(row);
                if (fields.size() == 1 && fields.get(0).isBlank()) continue;
                if (fields.size() != header.size()) throw new IOException("Malformed policy row " + (row + 1) + " in " + file);
                try {
                    if (Integer.parseInt(fields.get(columns.get("decision_year"))) != year) continue;
                    if (!institution.equals(fields.get(columns.get("institution_id")))) {
                        throw new IOException("Institution mismatch in " + file + " row " + (row + 1));
                    }
                    values.add(new Value(fields.get(columns.get("policy_id")),
                            Double.parseDouble(fields.get(columns.get("round_0_decision"))),
                            Double.parseDouble(fields.get(columns.get("final_applied_decision"))),
                            Double.parseDouble(fields.get(columns.get("delta")))));
                } catch (NumberFormatException exception) {
                    throw new IOException("Invalid policy number in " + file + " row " + (row + 1), exception);
                }
            }
            values.sort(Comparator.comparing(Value::policyId));
            if (!values.isEmpty()) vectors.put(institution, List.copyOf(values));
        }
        return vectors;
    }
}
