package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlumBaselineSnapshotTest {
	@TempDir Path baselineDirectory;

	@Test
	void usesOneBaselineYearForFeedAndComoBioenergyShares() throws IOException {
		writeBaseline("2020,Germany,wheat,8,2,1,2\n"
				+ "2020,Germany,maize,6,0,0,0\n"
				+ "2100,Germany,wheat,100,0,0,0\n",
				"2020,Germany,CerealsStarchyRoots,4\n"
				+ "2100,Germany,CerealsStarchyRoots,100\n",
				"Germany,CerealsStarchyRoots,wheat,0.5\n"
				+ "Germany,CerealsStarchyRoots,maize,0.5\n");

		PlumBaselineSnapshot snapshot = PlumBaselineSnapshot.load(baselineDirectory, 2020);
		assertEquals(0.3, snapshot.feedShareByCountry.get("Germany").get("wheat"), 1e-12);
		assertEquals(0.2, snapshot.bioenergyShareByCountry.get("Germany").get("wheat"), 1e-12);
		assertEquals(0.1, snapshot.ruminantShareByCountry.get("Germany").get("wheat"), 1e-12);
		assertEquals(0.2, snapshot.monogastricShareByCountry.get("Germany").get("wheat"), 1e-12);
		assertEquals(2.0, snapshot.initialImportsByCountry.get("Germany").get("wheat"), 1e-12);
		assertEquals(1.0 / 3.0, snapshot.bioenergyShareByCountry.get("Germany").get("maize"), 1e-12);
		Path report = baselineDirectory.resolve("baselineComoAllocation.csv");
		snapshot.writeComoAllocation(report, baselineDirectory, 2020, Set.of("Germany"), Set.of("wheat"));
		List<String> lines = Files.readAllLines(report);
		assertTrue(lines.get(0).contains(",Como,"));
		String wheat = lines.stream().filter(line -> line.contains(",Germany,wheat,")).findFirst().orElseThrow();
		assertTrue(wheat.contains(",true,8.0,2.0,10.0,1.0,2.0,3.0,"));
		assertTrue(wheat.endsWith(",5.0,0.5,0.3,0.2"));
	}

	@Test
	void mapsEachCountryBeforeAggregatingServiceQuantities() {
		Map<String, Map<String, Double>> first = Map.of("Foddercrops", Map.of("wheat", 0.2));
		Map<String, Map<String, Double>> second = Map.of("Foddercrops", Map.of("wheat", 0.8));
		double total = Plum_To_Crafty_Mapper.mapCountryQuantities(first, Map.of("wheat", 10.0)).get("Foddercrops")
				+ Plum_To_Crafty_Mapper.mapCountryQuantities(second, Map.of("wheat", 100.0)).get("Foddercrops");
		assertEquals(82.0, total, 1e-12);
	}

	@Test
	void usesPooledSameServiceFactorWhenCountryCraftySupplyIsZero() {
		ServiceFactorCalibration calibration = ServiceFactorCalibration.calculate(
				Map.of("Germany", Map.of("Foddercrops", 10.0),
						"France", Map.of("Foddercrops", 30.0),
						"Austria", Map.of("Foddercrops", 5.0),
						"Belgium", Map.of("Foddercrops", 0.0)),
				Map.of("Germany", Map.of("Foddercrops", 20.0),
						"France", Map.of("Foddercrops", 90.0),
						"Austria", Map.of("Foddercrops", 0.0),
						"Belgium", Map.of("Foddercrops", 0.0)),
				new ServiceFactorCalibration.Thresholds(0, 0, 1e-6, 1e6));
		assertEquals(2.0, calibration.effectiveFactorsByCountry.get("Germany").get("Foddercrops"), 1e-12);
		assertEquals(3.0, calibration.effectiveFactorsByCountry.get("France").get("Foddercrops"), 1e-12);
		assertEquals(2.5, calibration.effectiveFactorsByCountry.get("Austria").get("Foddercrops"), 1e-12);
		assertEquals(2.5, calibration.effectiveFactorsByCountry.get("Belgium").get("Foddercrops"), 1e-12);
		assertEquals("DONOR_REFERENCE", calibration.entriesByCountry.get("Austria").get("Foddercrops").factorSource());
	}

	@Test
	void usesPooledFactorWhenPlumBaselineIsZeroButCraftySupplyCanEmerge() {
		ServiceFactorCalibration calibration = ServiceFactorCalibration.calculate(
				Map.of("Germany", Map.of("C3oilcrops", 10.0),
						"Finland", Map.of("C3oilcrops", 0.0),
						"Sweden", Map.of("C3oilcrops", 0.0)),
				Map.of("Germany", Map.of("C3oilcrops", 20.0),
						"Finland", Map.of("C3oilcrops", 4.0),
						"Sweden", Map.of("C3oilcrops", 0.0)),
				new ServiceFactorCalibration.Thresholds(0, 0, 1e-6, 1e6));
		assertEquals(2.0, calibration.effectiveFactorsByCountry.get("Finland").get("C3oilcrops"), 1e-12);
		assertEquals(2.0, calibration.effectiveFactorsByCountry.get("Sweden").get("C3oilcrops"), 1e-12);
		assertEquals("ZERO_PLUM_BASELINE",
				calibration.entriesByCountry.get("Finland").get("C3oilcrops").reliabilityReason());
	}

	@Test
	void reportsFactorFallbackAndMissingServiceReference() throws IOException {
		Path report = baselineDirectory.resolve("baselineServiceCalibration.csv");
		Map<String, Map<String, Double>> baseline = Map.of(
				"Germany", Map.of("Foddercrops", 10.0, "C3pulses", 2.0, "BioenergyG2", 0.0),
				"Austria", Map.of("Foddercrops", 5.0, "C3pulses", 1.0));
		Map<String, Map<String, Double>> raw = Map.of(
				"Germany", Map.of("Foddercrops", 5.0, "C3pulses", 0.0, "BioenergyG2", 3.0),
				"Austria", Map.of("Foddercrops", 0.0, "C3pulses", 0.0));
		ServiceFactorCalibration calibration = ServiceFactorCalibration.calculate(baseline, raw,
				new ServiceFactorCalibration.Thresholds(0, 0, 1e-6, 1e6));
		CraftyListener.writeBaselineServiceCalibration(report, 2020,
				baseline, raw, calibration);
		List<String> rows = Files.readAllLines(report);
		assertTrue(rows.stream().anyMatch(row -> row.contains("Germany,Foddercrops,10.0,5.0,0.5,0.5,0.5,10.0,LOCAL,1,RELIABLE_LOCAL")));
		assertTrue(rows.stream().anyMatch(row -> row.contains("Austria,Foddercrops,5.0,0.0,,0.5,0.5,5.0,DONOR_REFERENCE,1,ZERO_CRAFTY_SUPPLY")));
		assertTrue(rows.stream().anyMatch(row -> row.contains("Germany,C3pulses,2.0,0.0,,,,2.0,UNAVAILABLE,0,ZERO_CRAFTY_SUPPLY,NO_VALID_SERVICE_DONOR")));
		assertTrue(rows.stream().anyMatch(row -> row.contains("Germany,BioenergyG2,0.0,3.0,,,,0.0,UNAVAILABLE,0,ZERO_PLUM_BASELINE,NO_VALID_SERVICE_DONOR")));
	}

	@Test
	void requiresDemandFromTheSameBaselineDirectory() throws IOException {
		Files.writeString(baselineDirectory.resolve("domestic.txt"), "Year,Country,Crop,Production,Net_imports,Rum_feed_amount,Mon_feed_amount\n");
		Path staticFiles = Files.createDirectories(baselineDirectory.resolve("static_Files"));
		Files.writeString(staticFiles.resolve("bio_fractions_df.csv"), "Country,Commodity,Crop,BioFraction\n");

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> PlumBaselineSnapshot.load(baselineDirectory, 2020));
		assertTrue(error.getMessage().contains("countryDemand.txt"));
	}

	@Test
	void rejectsFeedAndBioenergyExceedingCropAvailability() throws IOException {
		writeBaseline("2020,Germany,wheat,8,2,1,8\n",
				"2020,Germany,CerealsStarchyRoots,4\n",
				"Germany,CerealsStarchyRoots,wheat,0.5\n");

		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> PlumBaselineSnapshot.load(baselineDirectory, 2020));
		assertTrue(error.getMessage().contains("Germany/wheat"));
	}

	private void writeBaseline(String domesticRows, String demandRows, String allocationRows) throws IOException {
		Files.writeString(baselineDirectory.resolve("domestic.txt"),
				"Year,Country,Crop,Production,Net_imports,Rum_feed_amount,Mon_feed_amount\n" + domesticRows);
		Files.writeString(baselineDirectory.resolve("countryDemand.txt"),
				"Year,Country,Commodity,BioenergyDemand\n" + demandRows);
		Path staticFiles = Files.createDirectories(baselineDirectory.resolve("static_Files"));
		Files.writeString(staticFiles.resolve("bio_fractions_df.csv"),
				"Country,Commodity,Crop,BioFraction\n" + allocationRows);
	}
}
