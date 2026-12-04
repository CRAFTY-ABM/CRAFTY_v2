package de.cesr.crafty.institution.decision.llm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.main.MainHeadless;

/**
 * Replays one already-rendered LLM prompt repeatedly without running CRAFTY.
 * This isolates LLM sampling variability from the CRAFTY observation feedback loop.
 */
public final class FixedPromptReplicateRunner {
    private static final String OUTPUT_MARKER = "######### LLM output #########";
    private static final Pattern POLICY_KEYS_PATTERN = Pattern.compile(
            "(?m)^\\s*\\\"policy_decisions\\\" MUST contain EXACTLY these keys: \\[([^\\]]*)\\]");

    private FixedPromptReplicateRunner() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> options = parse(args);
        Path config = requiredPath(options, "config-file");
        Path promptFile = requiredPath(options, "prompt-file");
        Path output = requiredPath(options, "output");
        int runs = Integer.parseInt(options.getOrDefault("runs", "10"));
        if (runs < 1) throw new IllegalArgumentException("--runs must be >= 1");

        MainHeadless.initializeConfig(new String[] { "--config-file", config.toString() });
        String prompt = extractPrompt(Files.readString(promptFile, StandardCharsets.UTF_8));
        List<String> policyKeys = policyKeys(prompt);
        Files.createDirectories(output.resolve("raw"));

        StringBuilder csv = new StringBuilder("run,status");
        policyKeys.forEach(key -> csv.append(',').append(csv(key)));
        csv.append('\n');
        List<Map<String, Double>> successfulDecisions = new ArrayList<>();
        Map<String, Integer> vectorCounts = new TreeMap<>();
        GptLlmClient client = new GptLlmClient();
        for (int run = 1; run <= runs; run++) {
            String raw;
            HashMap<String, Double> decisions = null;
            String status = "ok";
            try {
                raw = client.askLLM(prompt);
                decisions = LlmPolicyParser.extractPolicyDecisionsOrNull(raw);
                if (decisions == null) status = "unparseable";
                else if (!decisions.keySet().equals(new java.util.HashSet<>(policyKeys))) status = "invalid_keys";
                else successfulDecisions.add(decisions);
            } catch (Exception ex) {
                raw = ex.toString();
                status = "error";
            }
            Files.writeString(output.resolve("raw").resolve(String.format(Locale.ROOT, "run_%02d.txt", run)),
                    raw, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            csv.append(run).append(',').append(status);
            for (String key : policyKeys) {
                csv.append(',');
                if (decisions != null && decisions.containsKey(key)) csv.append(decisions.get(key));
            }
            csv.append('\n');
            if ("ok".equals(status)) {
                HashMap<String, Double> parsedDecisions = decisions;
                String vector = policyKeys.stream().map(key -> parsedDecisions.get(key).toString())
                        .collect(java.util.stream.Collectors.joining("|"));
                vectorCounts.merge(vector, 1, Integer::sum);
            }
            System.out.printf(Locale.ROOT, "fixed-prompt replicate %d/%d: %s%n", run, runs, status);
        }
        Files.writeString(output.resolve("responses.csv"), csv.toString(), StandardCharsets.UTF_8);
        Files.writeString(output.resolve("policy_statistics.csv"), policyStatistics(policyKeys, successfulDecisions),
                StandardCharsets.UTF_8);
        Files.writeString(output.resolve("decision_vector_frequencies.csv"), vectorStatistics(vectorCounts),
                StandardCharsets.UTF_8);
        Files.writeString(output.resolve("SUMMARY.txt"), summary(runs, successfulDecisions.size(), vectorCounts),
                StandardCharsets.UTF_8);
        Files.writeString(output.resolve("prompt.txt"), prompt, StandardCharsets.UTF_8);
        Files.writeString(output.resolve("config-path.txt"), config.toAbsolutePath().toString(), StandardCharsets.UTF_8);
    }

    private static List<String> policyKeys(String prompt) {
        Matcher matcher = POLICY_KEYS_PATTERN.matcher(prompt);
        if (!matcher.find()) throw new IllegalArgumentException("Could not read exact policy keys from the prompt automation notice");
        List<String> keys = new ArrayList<>();
        for (String item : matcher.group(1).split(",")) {
            String key = item.trim().replaceAll("^[\\\"']|[\\\"']$", "");
            if (!key.isBlank()) keys.add(key);
        }
        if (keys.isEmpty() || keys.stream().distinct().count() != keys.size()) {
            throw new IllegalArgumentException("Prompt policy key list is empty or contains duplicates");
        }
        return List.copyOf(keys);
    }

    private static String policyStatistics(List<String> keys, List<Map<String, Double>> decisions) {
        StringBuilder out = new StringBuilder("policy,n,mean,sample_sd,min,max,zero_count,zero_percent,negative_count,positive_count\n");
        for (String key : keys) {
            List<Double> values = decisions.stream().map(row -> row.get(key)).toList();
            double mean = values.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
            double sumSquares = values.stream().mapToDouble(value -> (value - mean) * (value - mean)).sum();
            double sd = values.size() < 2 ? 0 : Math.sqrt(sumSquares / (values.size() - 1));
            long zeros = values.stream().filter(value -> value == 0.0).count();
            long negatives = values.stream().filter(value -> value < 0).count();
            long positives = values.stream().filter(value -> value > 0).count();
            double min = values.stream().mapToDouble(Double::doubleValue).min().orElse(Double.NaN);
            double max = values.stream().mapToDouble(Double::doubleValue).max().orElse(Double.NaN);
            out.append(csv(key)).append(',').append(values.size()).append(',')
                    .append(number(mean)).append(',').append(number(sd)).append(',')
                    .append(number(min)).append(',').append(number(max)).append(',')
                    .append(zeros).append(',').append(number(values.isEmpty() ? Double.NaN : 100.0 * zeros / values.size()))
                    .append(',').append(negatives).append(',').append(positives).append('\n');
        }
        return out.toString();
    }

    private static String vectorStatistics(Map<String, Integer> vectorCounts) {
        StringBuilder out = new StringBuilder("decision_vector,count\n");
        vectorCounts.forEach((vector, count) -> out.append(csv(vector)).append(',').append(count).append('\n'));
        return out.toString();
    }

    private static String summary(int requested, int successful, Map<String, Integer> vectors) {
        int mostCommon = vectors.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        return "Requested calls: " + requested + "\n"
                + "Successful parsed responses with exact policy keys: " + successful + "\n"
                + "Unsuccessful or invalid responses: " + (requested - successful) + "\n"
                + "Distinct policy decision vectors: " + vectors.size() + "\n"
                + "Most common vector frequency: " + mostCommon + "/" + successful + "\n";
    }

    private static String number(double value) {
        return Double.isFinite(value) ? String.format(Locale.ROOT, "%.6f", value) : "";
    }

    private static String csv(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static String extractPrompt(String content) {
        int marker = content.indexOf(OUTPUT_MARKER);
        if (marker >= 0) return content.substring(0, marker).replaceFirst("(?s)^.*?######### Prompt \\(LLM inputs\\) #########\\s*", "").trim();
        return content.trim();
    }

    private static Path requiredPath(Map<String, String> options, String name) {
        String value = options.get(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing --" + name);
        return Path.of(value);
    }

    private static Map<String, String> parse(String[] args) {
        Map<String, String> result = new java.util.LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--") || i + 1 >= args.length) throw new IllegalArgumentException("Expected --key value, got " + arg);
            result.put(arg.substring(2), args[++i]);
        }
        return result;
    }
}
