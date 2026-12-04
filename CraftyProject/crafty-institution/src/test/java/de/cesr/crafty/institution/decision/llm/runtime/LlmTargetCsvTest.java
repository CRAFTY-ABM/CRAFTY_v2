package de.cesr.crafty.institution.decision.llm.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.institution.model.CraftyElementRef;
import de.cesr.crafty.institution.model.EffectType;
import de.cesr.crafty.institution.model.NormalizationType;
import de.cesr.crafty.institution.model.TargetDefinition;

class LlmTargetCsvTest {
	@Test
	void sharedTargetsProduceExactlyOneValuePerYear(@TempDir Path directory) throws Exception {
		Config oldConfig = ConfigLoader.config;
		int oldYear = Timestep.getCurrentYear();
		LlmTargetRuntimeSet runtime = new LlmTargetRuntimeSet();
		try {
			ConfigLoader.config = new Config();
			ConfigLoader.config.output_folder_name = directory.toString();
			ConfigLoader.config.institutions_directory = directory.toString();
			runtime.reset();
			// Forest is observed by two institutions in each of three paradigms.
			// Timber is observed by one institution in each paradigm.
			for (String paradigm : List.of("EM", "MF", "STB")) {
				LlmTargetRuntimeSet.register(paradigm + "|climate|forest", target("forest_area"));
				LlmTargetRuntimeSet.register(paradigm + "|environment|forest", target("forest_area"));
				LlmTargetRuntimeSet.register(paradigm + "|bioeconomy|timber", target("timber_supply"));
			}
			for (int year = 2020; year <= 2022; year++) {
				Timestep.setCurrentYear(year + 1);
				runtime.writeOutput();
			}
			Path output = directory.resolve("LLM_outputs");
			List<String> summary = Files.readAllLines(output.resolve("targets.csv"));
			assertEquals("Year,forest_area,timber_supply", summary.get(0));
			assertEquals(4, summary.size(), "Header plus exactly three annual rows");
			for (int row = 1; row < summary.size(); row++) {
				String[] values = summary.get(row).split(",", -1);
				assertEquals(3, values.length);
				assertEquals(Double.toString(2019.0 + row), values[0]);
				for (String value : values) assertFalse(value.isBlank());
			}
			for (String name : List.of("forest_area", "timber_supply")) {
				List<String> lines = Files.readAllLines(output.resolve(name + ".csv"));
				assertEquals(4, lines.size(), "Individual target file must also have one row per year");
				for (int row = 1; row < lines.size(); row++) {
					assertEquals(Double.toString(2019.0 + row), lines.get(row).split(",")[0]);
				}
			}
		} finally {
			runtime.reset();
			ConfigLoader.config = oldConfig;
			Timestep.setCurrentYear(oldYear);
		}
	}

	private static LlmTargetState target(String name) {
		return new LlmTargetState(new TargetDefinition(name, name,
				List.of(new CraftyElementRef(EffectType.AFT, "CW", 1.0)),
				NormalizationType.RAW, Map.of()));
	}
}
