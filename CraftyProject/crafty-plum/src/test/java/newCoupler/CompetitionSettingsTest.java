package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;

class CompetitionSettingsTest {
	@TempDir Path directory;

	@Test
	void mainCraftyLoaderAcceptsTheCouplingPointer() throws IOException {
		Path main = directory.resolve("configForPlum.yaml");
		Files.writeString(main, "coupling_config_path: coupling.yaml\n");
		String previousPath = ConfigLoader.configPath;
		Config previousConfig = ConfigLoader.config;
		try {
			ConfigLoader.configPath = main.toString();
			ConfigLoader.init();
			assertEquals("coupling.yaml", ConfigLoader.config.coupling_config_path);
		} finally {
			ConfigLoader.configPath = previousPath;
			ConfigLoader.config = previousConfig;
		}
	}

	@Test
	void unifiedFileLoadsPathsCompetitionAndFeedback() throws IOException {
		Path main = directory.resolve("configForPlum.yaml");
		Files.writeString(main, "coupling_config_path: coupling.yaml\n");
		Path settings = directory.resolve("coupling.yaml");
		Files.writeString(settings, "plumCalibPath: calibration\nplumOutPutPath: output\n"
				+ "services_commodities_map: mapping.csv\nwait_for_plum_done: true\n"
				+ "signal_mode: country_price\ngap_sensitivity: 2\nmode: dynamic\n"
				+ "plum_reference_file: plum.csv\ncrafty_reference_file: crafty.csv\n"
				+ "minimum_crafty_supply: 0.5\n");
		CouplingConfig selected = CouplingConfig.load(main.toString(), "coupling.yaml");
		assertEquals(settings, selected.file());
		assertEquals(directory.resolve("calibration"), selected.plumCalibrationPath());
		assertEquals(CompetitionSettings.SignalMode.COUNTRY_PRICE, selected.competition().signalMode());
		assertEquals(2.0, selected.competition().gapSensitivity());
		assertEquals(FeedbackSettings.Mode.DYNAMIC, selected.feedback().mode());
		assertEquals(directory.resolve("plum.csv"), selected.feedback().plumReferenceFile());
		assertEquals(0.5, selected.feedback().thresholds().minimumCraftySupply());
		Config config = new Config();
		selected.apply(config);
		assertEquals(directory.resolve("output").toString(), config.plum_output_path);
		assertEquals(directory.resolve("mapping.csv").toString(), config.service_commodity_mapping_path);
		assertEquals(true, config.wait_for_plum_done);
		Files.writeString(settings, "plumCalibPath: calibration\nplumOutPutPath: output\n"
				+ "services_commodities_map: mapping.csv\nwait_for_plum_done: true\n"
				+ "signal_mode: country_price_gap\ngap_sensitivity: 1\n");
		assertEquals(CompetitionSettings.SignalMode.COUNTRY_PRICE_GAP,
				CouplingConfig.load(main.toString(), "coupling.yaml").competition().signalMode());
		Files.writeString(settings, "plumCalibPath: calibration\nplumOutPutPath: output\n"
				+ "services_commodities_map: mapping.csv\nsignal_mode: unknown\n");
		assertThrows(IllegalArgumentException.class, () -> CouplingConfig.load(main.toString(), "coupling.yaml"));
	}

	@Test
	void missingPointerAndOldMainKeysFailClearly() throws IOException {
		Path main = directory.resolve("configForPlum.yaml");
		Files.writeString(main, "scenario: test\n");
		assertThrows(IllegalArgumentException.class, () -> CouplingConfig.load(main.toString(), ""));
		Files.writeString(main, "coupling_config_path: coupling.yaml\nplumCalibPath: old\n");
		assertThrows(IllegalArgumentException.class, () -> CouplingConfig.load(main.toString(), "coupling.yaml"));
	}

	@Test
	void waitModeMustBeExplicit() throws IOException {
		Path main = directory.resolve("configForPlum.yaml");
		Files.writeString(main, "coupling_config_path: coupling.yaml\n");
		Files.writeString(directory.resolve("coupling.yaml"),
				"plumCalibPath: calibration\nplumOutPutPath: output\n"
						+ "services_commodities_map: mapping.csv\n");
		assertThrows(IllegalArgumentException.class, () -> CouplingConfig.load(main.toString(), "coupling.yaml"));
	}

	@Test
	void omittedOptionalFlagsPreserveExistingRules() throws IOException {
		Path main = directory.resolve("configForPlum.yaml");
		Files.writeString(main, "coupling_config_path: coupling.yaml\n");
		Files.writeString(directory.resolve("coupling.yaml"),
				"plumCalibPath: calibration\nplumOutPutPath: output\n"
						+ "services_commodities_map: mapping.csv\nwait_for_plum_done: false\n");
		CouplingConfig selected = CouplingConfig.load(main.toString(), "coupling.yaml");
		assertEquals(CompetitionSettings.SignalMode.PRODUCTION_GAP, selected.competition().signalMode());
		assertEquals(FeedbackSettings.Mode.FIXED_BASELINE, selected.feedback().mode());
		assertFalse(selected.waitForPlumDone());
	}
}
