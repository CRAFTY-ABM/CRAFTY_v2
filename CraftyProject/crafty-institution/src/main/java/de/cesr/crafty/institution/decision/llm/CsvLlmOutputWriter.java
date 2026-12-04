package de.cesr.crafty.institution.decision.llm;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.utils.file.CsvTools;
import de.cesr.crafty.core.utils.file.PathTools;

public final class CsvLlmOutputWriter implements LlmOutputWriter {
	private static final ObjectMapper JSON = new ObjectMapper();
	private final Map<String, List<Double>> decisions = new LinkedHashMap<>();
	private final Map<String, List<Double>> effective = new LinkedHashMap<>();

	@Override
	public void write(LlmOutputSnapshot snapshot) {
		decisions.computeIfAbsent("Year", key -> new ArrayList<>()).add((double) snapshot.year());
		effective.computeIfAbsent("Year", key -> new ArrayList<>()).add((double) snapshot.year());
		snapshot.decisions().forEach((name, value) -> decisions.computeIfAbsent(name, key -> new ArrayList<>()).add(value));
		snapshot.effectiveValues().forEach(
				(name, value) -> effective.computeIfAbsent(name, key -> new ArrayList<>()).add(value));
		String dir = PathTools.makeDirectory(ConfigLoader.config.output_folder_name + File.separator + "LLM_outputs"
				+ File.separator + snapshot.scopeName());
		CsvTools.writeCSVfile(decisions,
				Paths.get(dir + File.separator + snapshot.institutionName() + "_policy_changes.csv"));
		CsvTools.writeCSVfile(effective,
				Paths.get(dir + File.separator + snapshot.institutionName() + "_policies_accumulation.csv"));
		if (snapshot.voteReport() != null) {
			writeVotes(Paths.get(dir, snapshot.institutionName(), "votes", Integer.toString(snapshot.year() - 1)), snapshot);
		}
		if (snapshot.negotiated()) {
			dir = PathTools.makeDirectory(dir + File.separator + snapshot.institutionName());
			String location = "LLM_outputs/communication/" + snapshot.year() + "/" + snapshot.institutionName();
			PathTools.writeFile(dir + File.separator + (snapshot.year() - 1) + ".txt",
					"Structured negotiation for decision year " + snapshot.year() + "\n"
							+ "Readable conversation: " + location + "/conversation.md\n"
							+ "Complete LLM exchanges: " + location + "/exchanges.json\n"
							+ "Final decision vector: " + snapshot.decisions() + "\n"
							+ "Effective policies: " + snapshot.effectiveValues() + "\n", false);
		} else if (!snapshot.rawOutput().isEmpty()) {
			dir = PathTools.makeDirectory(dir + File.separator + snapshot.institutionName());
			PathTools.writeFile(dir + File.separator + (snapshot.year() - 1) + ".txt",
					"######### Prompt (LLM inputs) #########\n" + snapshot.prompt()
							+ "\n\n######### LLM output #########\n" + snapshot.rawOutput()
							+ "\n\n######### Effective policies #########\n" + snapshot.effectiveValues(),
					false);
		}
	}

	private void writeVotes(Path directory, LlmOutputSnapshot snapshot) {
		LlmVoteReport report = snapshot.voteReport();
		try {
			Files.createDirectories(directory.resolve("archive"));
			Map<String, Object> summary = new LinkedHashMap<>();
			summary.put("institution", snapshot.institutionName());
			summary.put("scope", snapshot.scopeName());
			summary.put("outputYear", snapshot.year());
			summary.put("prompt", snapshot.prompt());
			summary.put("model", ConfigLoader.config.llm_model_name);
			summary.put("provider", ConfigLoader.config.llm_provider);
			summary.put("requestedSamples", report.requestedSamples());
			summary.put("validSamples", report.validSamples());
			summary.put("failedSamples", report.requestedSamples() - report.validSamples());
			summary.put("selectionMethod", report.selectionMethod());
			summary.put("tieBreak", "exact votes descending; element support descending; numeric vector ascending by sorted policy ID; lowest sample number for the selected response");
			summary.put("selectedSample", report.selectedSample());
			summary.put("candidates", report.candidates());
			JSON.writerWithDefaultPrettyPrinter().writeValue(directory.resolve("summary.json").toFile(), summary);
			List<String> policies = snapshot.decisions().keySet().stream().sorted().toList();
			StringBuilder csv = new StringBuilder("selected,votes,element_support,sample_numbers");
			for (String policy : policies) csv.append(',').append(csvField(policy));
			csv.append('\n');
			for (var candidate : report.candidates()) {
				csv.append(candidate.selected()).append(',').append(candidate.votes()).append(',')
						.append(candidate.elementSupport()).append(',').append(csvField(candidate.sampleNumbers().toString()));
				for (String policy : policies) csv.append(',').append(candidate.vector().get(policy));
				csv.append('\n');
			}
			Files.writeString(directory.resolve("vectors.csv"), csv);
			for (var sample : report.samples()) {
				Path file = report.selectedSample() != null && sample.number() == report.selectedSample()
						? directory.resolve("selected.json")
						: directory.resolve("archive").resolve(String.format("sample-%03d.json", sample.number()));
				JSON.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), sample);
			}
		} catch (IOException exception) {
			throw new UncheckedIOException("Cannot write LLM voting audit: " + directory, exception);
		}
	}

	private static String csvField(String value) {
		return "\"" + value.replace("\"", "\"\"") + "\"";
	}
}
