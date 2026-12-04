package de.cesr.crafty.gui.controller.fxml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.cli.MaskConfig;
import de.cesr.crafty.core.dataLoader.ProjectLoader;
import de.cesr.crafty.core.utils.general.MapPngConfig;

class RunCofigControllerTest {
	@TempDir Path project;

	@Test
	void everyConfigurationFieldHasHoverDescription() {
		for (Field field : Config.class.getFields()) {
			assertTrue(RunConfigHelp.hasDescription(field.getName()), field.getName());
		}
		for (String key : List.of("mask.name", "mask.isforced", "mask.priority", "mask.directoryPath",
				"map_png.enabled", "map_png.owner", "map_png.behaviour", "cell_output_columns.coordinates",
				"cell_output_columns.services", "map_output_years.frequency")) {
			assertTrue(RunConfigHelp.hasDescription(key), key);
		}
	}

	@Test
	void canonicalPathsUseExistingProjectStructureAndLeaveMissingInputsBlank() throws Exception {
		Field rootField = ProjectLoader.class.getDeclaredField("projectPath");
		Field scenarioField = ProjectLoader.class.getDeclaredField("scenario");
		rootField.setAccessible(true);
		scenarioField.setAccessible(true);
		Object previousRoot = rootField.get(null);
		Object previousScenario = scenarioField.get(null);
		try {
			rootField.set(null, project);
			scenarioField.set(null, "ssp370");
			Files.createDirectories(project.resolve("csv"));
			Files.createDirectories(project.resolve("worlds"));
			Files.writeString(project.resolve("worlds/Baseline_map.csv"), "X,Y\n");
			assertEquals(project.resolve("csv").toString(),
					RunCofigController.canonicalPath("metadata_directory", ""));
			assertEquals(project.resolve("worlds/Baseline_map.csv").toString(),
					RunCofigController.canonicalPath("baseline_path", ""));
			assertEquals("", RunCofigController.canonicalPath("capitals_directory", "missing"));
		} finally {
			rootField.set(null, previousRoot);
			scenarioField.set(null, previousScenario);
		}
	}

	@Test
	void canonicalMasksAndScenarioPathsFollowSelectedScenario() throws Exception {
		Field rootField = ProjectLoader.class.getDeclaredField("projectPath");
		Field scenarioField = ProjectLoader.class.getDeclaredField("scenario");
		rootField.setAccessible(true);
		scenarioField.setAccessible(true);
		Object previousRoot = rootField.get(null);
		Object previousScenario = scenarioField.get(null);
		Config previousConfig = ConfigLoader.config;
		try {
			rootField.set(null, project);
			ConfigLoader.config = new Config();
			ConfigLoader.config.mask = null;
			Path first = project.resolve("worlds/LandUseControl/Urban/first");
			Path second = project.resolve("worlds/LandUseControl/Urban/second");
			Path secondCapitals = project.resolve("worlds/capitals/second");
			Files.createDirectories(first);
			Files.createDirectories(second);
			Files.createDirectories(secondCapitals);
			Files.writeString(first.resolve("Mask_Year2040.csv"), "x,y\n");
			Files.writeString(second.resolve("Mask_Year2040.csv"), "x,y\n");
			scenarioField.set(null, "first");
			List<MaskConfig> masks = RunCofigController.availableMasks();
			assertEquals(1, masks.size());
			assertEquals("Urban", masks.getFirst().name);
			assertEquals(true, masks.getFirst().isforced);
			assertEquals(first.toString(), masks.getFirst().directoryPath);
			assertEquals(1, masks.getFirst().priority);

			ConfigLoader.config.capitals_directory = project.resolve("worlds/capitals/first").toString();
			scenarioField.set(null, "second");
			new RunCofigController().selectScenarioPaths("first");
			assertEquals(secondCapitals.toString(), ConfigLoader.config.capitals_directory);
			assertEquals(second.toString(), RunCofigController.availableMasks().getFirst().directoryPath);
			MaskConfig configuredMask = new MaskConfig();
			configuredMask.name = "Urban";
			configuredMask.directoryPath = first.toString();
			configuredMask.priority = 1;
			ConfigLoader.config.mask = List.of(configuredMask);
			new RunCofigController().selectScenarioPaths("first");
			assertEquals(second.toString(), configuredMask.directoryPath);
		} finally {
			ConfigLoader.config = previousConfig;
			rootField.set(null, previousRoot);
			scenarioField.set(null, previousScenario);
		}
	}

	@Test
	void mapFrequencyMustBePositiveWholeNumber() {
		assertEquals(5, RunCofigController.parseFrequency(" 5 "));
		assertThrows(IllegalArgumentException.class, () -> RunCofigController.parseFrequency("0"));
		assertThrows(IllegalArgumentException.class, () -> RunCofigController.parseFrequency("two"));
	}

	@Test
	void nestedMapAndMaskSettingsRoundTripAsEditableYaml() throws Exception {
		Config config = new Config();
		MaskConfig mask = new MaskConfig();
		mask.name = "Urban";
		mask.isforced = true;
		mask.priority = 1;
		mask.directoryPath = "C:\\data\\masks";
		config.mask = List.of(mask);
		config.map_png.enabled = true;
		config.map_png.single_value = List.of("owner", "forced_mask");
		config.map_png.dual_value = List.of(List.of("service:Carbon", "competitiveness"));

		Field masksField = Config.class.getField("mask");
		List<?> masks = (List<?>) RunCofigController.parseYamlField(masksField,
				RunCofigController.yamlValue("mask", config.mask));
		assertEquals("Urban", ((MaskConfig) masks.getFirst()).name);
		assertEquals(mask.directoryPath, ((MaskConfig) masks.getFirst()).directoryPath);

		Field mapField = Config.class.getField("map_png");
		MapPngConfig map = (MapPngConfig) RunCofigController.parseYamlField(mapField,
				RunCofigController.yamlValue("map_png", config.map_png));
		assertEquals(config.map_png.single_value, map.single_value);
		assertEquals(config.map_png.dual_value, map.dual_value);
		assertThrows(IllegalArgumentException.class,
				() -> RunCofigController.parseYamlField(mapField, "- invalid"));

		Field scriptsField = Config.class.getField("r_script_runner");
		RunCofigController.parseYamlField(scriptsField,
				RunCofigController.yamlValue("r_script_runner", config.r_script_runner));
	}
}
