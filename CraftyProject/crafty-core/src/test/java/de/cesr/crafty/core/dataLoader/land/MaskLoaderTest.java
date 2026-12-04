package de.cesr.crafty.core.dataLoader.land;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.cli.MaskConfig;
import de.cesr.crafty.core.dataLoader.ProjectLoader;

class MaskLoaderTest {
	@TempDir Path tmp;
	private final Config originalConfig = ConfigLoader.config;
	private Path originalProject;
	private String originalScenario;
	private boolean projectChanged;

	private void project(Path root, String scenario) throws Exception {
		Field path = ProjectLoader.class.getDeclaredField("projectPath");
		Field selected = ProjectLoader.class.getDeclaredField("scenario");
		path.setAccessible(true);
		selected.setAccessible(true);
		originalProject = (Path) path.get(null);
		originalScenario = (String) selected.get(null);
		projectChanged = true;
		path.set(null, root);
		selected.set(null, scenario);
	}

	@AfterEach
	void restore() throws Exception {
		ConfigLoader.config = originalConfig;
		if (projectChanged) {
			Field path = ProjectLoader.class.getDeclaredField("projectPath");
			Field selected = ProjectLoader.class.getDeclaredField("scenario");
			path.setAccessible(true);
			selected.setAccessible(true);
			path.set(null, originalProject);
			selected.set(null, originalScenario);
		}
	}

	private static MaskConfig entry(String name, boolean forced, int priority, Path directory) {
		MaskConfig mask = new MaskConfig();
		mask.name = name;
		mask.isforced = forced;
		mask.priority = priority;
		mask.directoryPath = directory.toString();
		return mask;
	}

	@Test
	void missingConfiguredDirectoryStopsTheRun() throws Exception {
		project(tmp, "scenarioA");
		Path missing = tmp.resolve("missing-urban-mask");
		Config cfg = new Config();
		cfg.mask = List.of(entry("Urban", true, 1, missing));
		ConfigLoader.config = cfg;
		IllegalStateException failure = assertThrows(IllegalStateException.class, MaskLoader::initialize);
		assertTrue(failure.getMessage().contains("Urban"));
		assertTrue(failure.getMessage().contains(missing.toString()));
	}

	@Test
	void missingAutomaticallyDiscoveredLandUseControlContinuesWithoutMasks() throws Exception {
		project(tmp, "scenarioA");
		ConfigLoader.config = new Config();
		assertDoesNotThrow(MaskLoader::initialize);
		assertTrue(MaskLoader.orderedMetadata().isEmpty());
	}

	@Test
	void yamlMasksUseDirectDirectoriesAndOwnRestrictions() throws Exception {
		Path urban = Files.createDirectories(tmp.resolve("unrelated-name"));
		Path pa = Files.createDirectories(tmp.resolve("PA"));
		Path urbanMask = Files.writeString(urban.resolve("Mask_Year_2020.csv"), "X,Y,Year_2020\n1,1,1\n");
		Path urbanRestriction = Files.writeString(urban.resolve("Restriction.csv"), "restriction");
		Path yearRestriction = Files.writeString(urban.resolve("Restriction_2030.csv"), "restriction");
		Path paMask = Files.writeString(pa.resolve("Mask_Year_2020.csv"), "X,Y,Year_2020\n");
		Path paRestriction = Files.writeString(pa.resolve("default_Restrictions.csv"), "restriction");
		Config cfg = new Config();
		cfg.mask = List.of(entry("Urban", true, 2, urban), entry("Protected", false, 1, pa));
		ConfigLoader.config = cfg;
		MaskLoader.initialize();
		assertEquals(List.of("Protected", "Urban"), MaskLoader.orderedMetadata().stream().map(MaskMetadata::name).toList());
		assertTrue(MaskLoader.metadata("urban").forced());
		assertEquals(urbanMask, MaskLoader.mask_paths.get("Urban").get(2020));
		assertEquals(paMask, MaskLoader.mask_paths.get("Protected").get(2020));
		assertEquals(yearRestriction, MaskLoader.resolveRestrictionPath("Urban", 2030));
		assertEquals(urbanRestriction, MaskLoader.resolveRestrictionPath("Urban", 2040));
		assertEquals(paRestriction, MaskLoader.resolveRestrictionPath("Protected", 2040));
	}

	@Test
	void automaticDiscoveryChoosesScenarioThenDefaultWithoutMetadataCsv() throws Exception {
		project(tmp, "scenarioA");
		Path root = Files.createDirectories(tmp.resolve("worlds/LandUseControl"));
		Path a = Files.createDirectories(root.resolve("A/default"));
		Path aScenario = Files.createDirectories(root.resolve("A/scenarioA"));
		Path b = Files.createDirectories(root.resolve("B/default"));
		Files.writeString(a.resolve("Mask_Year_2020.csv"), "X,Y,Year_2020\n");
		Path selectedMask = Files.writeString(aScenario.resolve("Mask_Year_2025.csv"), "X,Y,Year_2025\n");
		Path selectedRestriction = Files.writeString(aScenario.resolve("Restrictions.csv"), "restriction");
		Path fallbackMask = Files.writeString(b.resolve("Mask_Year_2020.csv"), "X,Y,Year_2020\n");
		Path fallbackRestriction = Files.writeString(b.resolve("Restrictions.csv"), "restriction");
		ConfigLoader.config = new Config();
		MaskLoader.initialize();
		assertEquals(selectedMask, MaskLoader.mask_paths.get("A").get(2025));
		assertFalse(MaskLoader.mask_paths.get("A").containsKey(2020));
		assertEquals(selectedRestriction, MaskLoader.resolveRestrictionPath("A", 2025));
		assertEquals(fallbackMask, MaskLoader.mask_paths.get("B").get(2020));
		assertEquals(fallbackRestriction, MaskLoader.resolveRestrictionPath("B", 2020));
		assertTrue(MaskLoader.metadata("A").forced());
		assertEquals(List.of("A", "B"), MaskLoader.orderedMetadata().stream().map(MaskMetadata::name).toList());
	}

	@Test
	void relativeYamlDirectoryResolvesAgainstProject() throws Exception {
		project(tmp, "scenarioA");
		Path directory = Files.createDirectories(tmp.resolve("inputs/urban"));
		Path layer = Files.writeString(directory.resolve("Mask_Year_2020.csv"), "X,Y,Year_2020\n");
		Config cfg = new Config();
		cfg.mask = List.of(entry("Urban", true, 1, Path.of("inputs/urban")));
		ConfigLoader.config = cfg;
		MaskLoader.initialize();
		assertEquals(layer, MaskLoader.mask_paths.get("Urban").get(2020));
	}

	@Test
	void automaticDiscoveryAlsoAcceptsSingularWorldFolder() throws Exception {
		project(tmp, "scenarioA");
		Path directory = Files.createDirectories(tmp.resolve("world/LandUseControl/PA/default"));
		Path layer = Files.writeString(directory.resolve("Mask_Year_2020.csv"), "X,Y,Year_2020\n");
		ConfigLoader.config = new Config();
		MaskLoader.initialize();
		assertEquals(layer, MaskLoader.mask_paths.get("PA").get(2020));
	}

	@Test
	void explicitEmptyMaskListDisablesAutomaticDiscovery() throws Exception {
		project(tmp, "scenarioA");
		Path folder = Files.createDirectories(tmp.resolve("world/LandUseControl/A/default"));
		Files.writeString(folder.resolve("Mask_Year_2020.csv"), "X,Y,Year_2020\n");
		Config cfg = new Config();
		cfg.mask = List.of();
		ConfigLoader.config = cfg;
		MaskLoader.initialize();
		assertTrue(MaskLoader.orderedMetadata().isEmpty());
	}
}
