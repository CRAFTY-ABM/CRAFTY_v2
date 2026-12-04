package de.cesr.crafty.institution.decision.llm;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;

class LlmVotingOutputTest {
    @TempDir Path output;

    @Test
    void writesCountsSelectedResponseAndArchivesEveryAlternativeIncludingFailures() throws Exception {
        Config original = ConfigLoader.config;
        try {
            ConfigLoader.config = new Config();
            ConfigLoader.config.output_folder_name = output.toString();
            var report = LlmVoteReport.select(List.of(sample(1, Map.of("a", 1.0), "selected response"),
                    sample(2, Map.of("a", 1.0), "same vector different reasoning"),
                    sample(3, Map.of("a", 2.0), "alternative response"),
                    sample(4, Map.of(), "malformed response")));
            var writer = new CsvLlmOutputWriter();
            writer.write(new LlmOutputSnapshot("agriculture", "all", 2021, "full prompt",
                    report.winner().rawOutput(), report.winner().vector(), Map.of("a", 5.0), report));
            Path directory = output.resolve("LLM_outputs/all/agriculture/votes/2020");
            var json = new ObjectMapper();
            var summary = json.readTree(directory.resolve("summary.json").toFile());
            assertEquals(4, summary.get("requestedSamples").asInt());
            assertEquals(3, summary.get("validSamples").asInt());
            assertEquals(1, summary.get("failedSamples").asInt());
            assertEquals(2, summary.get("candidates").get(0).get("votes").asInt());
            assertTrue(summary.get("candidates").get(0).get("selected").asBoolean());
            assertEquals("selected response", json.readTree(directory.resolve("selected.json").toFile())
                    .get("attempts").get(0).get("output").asText());
            try (var files = Files.list(directory.resolve("archive"))) { assertEquals(3, files.count()); }
            assertEquals("malformed response", json.readTree(directory.resolve("archive/sample-004.json").toFile())
                    .get("attempts").get(0).get("output").asText());
            assertTrue(Files.readString(directory.resolve("vectors.csv")).contains("true,2,2,\"[1, 2]\",1.0"));
            assertTrue(Files.readString(output.resolve("LLM_outputs/all/agriculture/2020.txt")).contains("selected response"));
            assertTrue(Files.exists(output.resolve("LLM_outputs/all/agriculture_policy_changes.csv")));

            var failed = LlmVoteReport.select(List.of(sample(1, Map.of(), "invalid")));
            writer.write(new LlmOutputSnapshot("agriculture", "all", 2022, "full prompt", "",
                    Map.of("a", 0.0), Map.of("a", 5.0), failed));
            Path failedDirectory = directory.resolveSibling("2021");
            assertTrue(Files.exists(failedDirectory.resolve("archive/sample-001.json")));
            assertFalse(Files.exists(failedDirectory.resolve("selected.json")));
            assertTrue(json.readTree(failedDirectory.resolve("summary.json").toFile()).get("selectedSample").isNull());
        } finally {
            ConfigLoader.config = original;
        }
    }

    @Test
    void negotiatedLegacyTextPointsToReadableInstitutionFiles() throws Exception {
        Config original = ConfigLoader.config;
        try {
            ConfigLoader.config = new Config();
            ConfigLoader.config.output_folder_name = output.toString();
            new CsvLlmOutputWriter().write(new LlmOutputSnapshot("agriculture", "all", 2021,
                    "full base prompt and observations", "raw negotiation output", Map.of("a", 1.0),
                    Map.of("a", 2.0), null, true));
            String legacy = Files.readString(output.resolve("LLM_outputs/all/agriculture/2020.txt"));
            assertTrue(legacy.contains("communication/2021/agriculture/conversation.md"));
            assertTrue(legacy.contains("communication/2021/agriculture/exchanges.json"));
            assertFalse(legacy.contains("full base prompt and observations"));
        } finally {
            ConfigLoader.config = original;
        }
    }

    private static LlmVoteReport.Sample sample(int number, Map<String, Double> vector, String output) {
        return new LlmVoteReport.Sample(number, vector,
                List.of(new LlmVoteReport.Attempt(1, "full prompt", output, vector.isEmpty() ? "invalid" : "", !vector.isEmpty())));
    }
}
