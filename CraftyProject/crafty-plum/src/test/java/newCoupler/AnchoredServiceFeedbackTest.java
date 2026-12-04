package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnchoredServiceFeedbackTest {
	@TempDir Path folder;
	private static final ServiceFactorCalibration.Thresholds THRESHOLDS =
			new ServiceFactorCalibration.Thresholds(0.01, 0.01, 0.1, 100);

	@Test
	void medianReferenceExcludesNearZeroAndExtremeRatiosRegardlessOfOrder() {
		Map<String, Map<String, Double>> plum = Map.of(
				"A", Map.of("Food", 10.0), "B", Map.of("Food", 10.0),
				"C", Map.of("Food", 10.0), "D", Map.of("Food", 10.0),
				"E", Map.of("Food", 10.0), "F", Map.of("Food", 10.0));
		Map<String, Map<String, Double>> crafty = Map.of(
				"A", Map.of("Food", 20.0), "B", Map.of("Food", 30.0),
				"C", Map.of("Food", 50.0), "D", Map.of("Food", 0.0),
				"E", Map.of("Food", 0.001), "F", Map.of("Food", 2000.0));
		ServiceFactorCalibration calibration = ServiceFactorCalibration.calculate(plum, crafty, THRESHOLDS);
		assertEquals(3.0, calibration.entriesByCountry.get("D").get("Food").referenceFactor(), 1e-12);
		assertEquals(3, calibration.entriesByCountry.get("D").get("Food").donorCount());
		assertEquals("LOCAL", calibration.entriesByCountry.get("A").get("Food").factorSource());
		assertEquals(2.0, calibration.entriesByCountry.get("A").get("Food").selectedFactor(), 1e-12);
		assertEquals("DONOR_REFERENCE", calibration.entriesByCountry.get("E").get("Food").factorSource());
		assertEquals("CRAFTY_BELOW_MINIMUM", calibration.entriesByCountry.get("E").get("Food").reliabilityReason());
		assertEquals("FACTOR_OUTSIDE_RANGE", calibration.entriesByCountry.get("F").get("Food").reliabilityReason());
		assertEquals(3.0, ServiceFactorCalibration.calculate(Map.copyOf(plum), Map.copyOf(crafty), THRESHOLDS)
				.entriesByCountry.get("D").get("Food").referenceFactor(), 1e-12);
	}

	@Test
	void zeroCasesRemainAnchoredAndCanEmergeWithoutChangingLand() {
		ServiceFactorCalibration calibration = ServiceFactorCalibration.calculate(
				Map.of("Donor", Map.of("Pulse", 10.0), "ZeroCrafty", Map.of("Pulse", 5.0),
						"ZeroPlum", Map.of("Pulse", 0.0), "BothZero", Map.of("Pulse", 0.0)),
				Map.of("Donor", Map.of("Pulse", 20.0), "ZeroCrafty", Map.of("Pulse", 0.0),
						"ZeroPlum", Map.of("Pulse", 4.0), "BothZero", Map.of("Pulse", 0.0)), THRESHOLDS);
		var zeroCrafty = calibration.entriesByCountry.get("ZeroCrafty").get("Pulse");
		var zeroPlum = calibration.entriesByCountry.get("ZeroPlum").get("Pulse");
		var bothZero = calibration.entriesByCountry.get("BothZero").get("Pulse");
		assertEquals(5.0, AnchoredServiceFeedback.calculate(2020, "ZeroCrafty", "Pulse",
				new ServiceReferenceTrajectories.Point(5, 0), 0, zeroCrafty).plumEquivalent(), 1e-12);
		assertEquals(7.0, AnchoredServiceFeedback.calculate(2021, "ZeroCrafty", "Pulse",
				new ServiceReferenceTrajectories.Point(6, 1), 3, zeroCrafty).plumEquivalent(), 1e-12);
		assertEquals(0.0, AnchoredServiceFeedback.calculate(2020, "ZeroPlum", "Pulse",
				new ServiceReferenceTrajectories.Point(0, 4), 4, zeroPlum).plumEquivalent(), 1e-12);
		assertEquals(1.0, AnchoredServiceFeedback.calculate(2021, "BothZero", "Pulse",
				new ServiceReferenceTrajectories.Point(0, 0), 2, bothZero).plumEquivalent(), 1e-12);
	}

	@Test
	void tinyPlumQuantityUsesReferenceEvenWithPositiveCraftySupply() {
		var calibration = ServiceFactorCalibration.calculate(
				Map.of("Donor", Map.of("Food", 10.0), "Tiny", Map.of("Food", 0.001)),
				Map.of("Donor", Map.of("Food", 20.0), "Tiny", Map.of("Food", 1.0)), THRESHOLDS);
		var tiny = calibration.entriesByCountry.get("Tiny").get("Food");
		assertEquals("PLUM_BELOW_MINIMUM", tiny.reliabilityReason());
		assertEquals("DONOR_REFERENCE", tiny.factorSource());
		assertEquals(2.0, tiny.selectedFactor(), 1e-12);
	}

	@Test
	void dynamicReferencesEvolveWithoutSpuriousFeedbackAndClampNegativeDeviations() throws IOException {
		Path plumFile = folder.resolve("plum.csv");
		Path craftyFile = folder.resolve("crafty.csv");
		Files.writeString(plumFile, "Year,Country,Service,Quantity\n2020,Germany,Food,10\n2021,Germany,Food,12\n2022,Germany,Food,15\n");
		Files.writeString(craftyFile, "Year,Country,Service,Quantity\n2020,Germany,Food,20\n2021,Germany,Food,24\n2022,Germany,Food,30\n");
		var settings = new FeedbackSettings(FeedbackSettings.Mode.DYNAMIC, plumFile, craftyFile, THRESHOLDS);
		var trajectory = ServiceReferenceTrajectories.load(settings,
				Map.of("Germany", Map.of("Food", 10.0)), Map.of("Germany", Map.of("Food", 20.0)), 2020, 2022);
		var factor = ServiceFactorCalibration.calculate(Map.of("Germany", Map.of("Food", 10.0)),
				Map.of("Germany", Map.of("Food", 20.0)), THRESHOLDS)
				.entriesByCountry.get("Germany").get("Food");
		for (int year = 2020; year <= 2022; year++) {
			var reference = trajectory.at(year, "Germany", "Food");
			assertEquals(reference.plumQuantity(), AnchoredServiceFeedback.calculate(year, "Germany", "Food",
					reference, reference.craftySupply(), factor).plumEquivalent(), 1e-12);
		}
		var above = AnchoredServiceFeedback.calculate(2021, "Germany", "Food", trajectory.at(2021, "Germany", "Food"), 28, factor);
		assertEquals(14.0, above.plumEquivalent(), 1e-12);
		var below = AnchoredServiceFeedback.calculate(2021, "Germany", "Food", trajectory.at(2021, "Germany", "Food"), 0, factor);
		assertEquals(0.0, below.plumEquivalent(), 1e-12);
		assertFalse(below.clamped());
		var clamped = AnchoredServiceFeedback.calculate(2022, "Germany", "Food",
				new ServiceReferenceTrajectories.Point(2, 30), 0, factor);
		assertEquals(0.0, clamped.plumEquivalent(), 1e-12);
		assertTrue(clamped.clamped());
	}

	@Test
	void missingReferencesAndActiveDeviationWithoutDonorFailClearly() throws IOException {
		Path plumFile = folder.resolve("plum.csv");
		Path craftyFile = folder.resolve("crafty.csv");
		Files.writeString(plumFile, "Year,Country,Service,Quantity\n2020,Germany,Food,10\n");
		Files.writeString(craftyFile, "Year,Country,Service,Quantity\n2020,Germany,Food,0\n");
		var settings = new FeedbackSettings(FeedbackSettings.Mode.DYNAMIC, plumFile, craftyFile, THRESHOLDS);
		assertThrows(IllegalArgumentException.class, () -> ServiceReferenceTrajectories.load(settings,
				Map.of("Germany", Map.of("Food", 10.0)), Map.of("Germany", Map.of("Food", 0.0)), 2020, 2021));
		var unavailable = ServiceFactorCalibration.calculate(Map.of("Germany", Map.of("Food", 10.0)),
				Map.of("Germany", Map.of("Food", 0.0)), THRESHOLDS)
				.entriesByCountry.get("Germany").get("Food");
		assertEquals("UNAVAILABLE", unavailable.factorSource());
		assertEquals(10.0, AnchoredServiceFeedback.calculate(2020, "Germany", "Food",
				new ServiceReferenceTrajectories.Point(10, 0), 0, unavailable).plumEquivalent(), 1e-12);
		IllegalStateException error = assertThrows(IllegalStateException.class,
				() -> AnchoredServiceFeedback.calculate(2021, "Germany", "Food",
						new ServiceReferenceTrajectories.Point(10, 0), 1, unavailable));
		assertTrue(error.getMessage().contains("Germany/Food"));
	}

	@Test
	void rejectsReferenceThatDoesNotMatchCalibrationAndLoadsSeparateYaml() throws IOException {
		Path mainYaml = folder.resolve("configForPlum.yaml");
		Files.writeString(mainYaml, "scenario: test\ncoupling_config_path: coupling.yaml\n");
		Path plumFile = folder.resolve("plum.csv");
		Path craftyFile = folder.resolve("crafty.csv");
		Files.writeString(plumFile, "Year,Country,Service,Quantity\n2020,Germany,Food,11\n");
		Files.writeString(craftyFile, "Year,Country,Service,Quantity\n2020,Germany,Food,20\n");
		Files.writeString(folder.resolve("coupling.yaml"),
				"plumCalibPath: calibration\nplumOutPutPath: output\n"
						+ "services_commodities_map: mapping.csv\nwait_for_plum_done: false\n"
						+ "mode: dynamic\nplum_reference_file: plum.csv\ncrafty_reference_file: crafty.csv\n"
						+ "minimum_crafty_supply: 0.5\n");
		FeedbackSettings settings = CouplingConfig.load(mainYaml.toString(), "coupling.yaml").feedback();
		assertEquals(FeedbackSettings.Mode.DYNAMIC, settings.mode());
		assertEquals(plumFile, settings.plumReferenceFile());
		assertEquals(0.5, settings.thresholds().minimumCraftySupply(), 1e-12);
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> ServiceReferenceTrajectories.load(settings, Map.of("Germany", Map.of("Food", 10.0)),
						Map.of("Germany", Map.of("Food", 20.0)), 2020, 2020));
		assertTrue(error.getMessage().contains("differs from calibration"));
	}
}
