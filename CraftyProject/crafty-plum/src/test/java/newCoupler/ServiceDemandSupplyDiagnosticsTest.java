package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;

class ServiceDemandSupplyDiagnosticsTest {
	@TempDir Path directory;

	@Test
	void globalAndCountryOutputsAlignYearsAndExposeBaselineSourceDifference() throws IOException {
		Config previous = ConfigLoader.config;
		try {
			ConfigLoader.config = new Config();
			ConfigLoader.config.generate_chart_plots_png = true;
			var diagnostics = new ServiceDemandSupplyDiagnostics(directory.resolve("plum"), 2020,
					Map.of("Austria", Map.of("Food", 10.0, "Wood", 5.0),
							"Germany", Map.of("Food", 20.0, "Wood", 7.0)));
			diagnostics.recordFactoredSupply(2020,
					Map.of("Austria", Map.of("Food", 10.0, "Wood", 5.0),
							"Germany", Map.of("Food", 20.0, "Wood", 7.0)));
			diagnostics.recordDemand(2020,
					Map.of("Austria", Map.of("Food", 9.0, "Wood", 5.0),
							"Germany", Map.of("Food", 18.0, "Wood", 7.0)));
			diagnostics.recordFactoredSupply(2021,
					Map.of("Austria", Map.of("Food", 11.0, "Wood", 5.0),
							"Germany", Map.of("Food", 19.0, "Wood", 7.0)));
			diagnostics.writeCsvs();
			List<String> global = Files.readAllLines(directory.resolve("plum/globalServiceDemandSupply.csv"));
			assertEquals("2020,EU,Food,27.0,30.0,3.0,0.1,30.0,DIFFERENT", global.get(1));
			assertEquals("2021,EU,Food,,30.0,,,,DEMAND_PENDING", global.get(3));
			List<String> austria = Files.readAllLines(
					directory.resolve("plum/byRegion/Austria/serviceDemandSupply.csv"));
			assertEquals("2020,Austria,Food,9.0,10.0,1.0,0.1,10.0,DIFFERENT", austria.get(1));
			diagnostics.recordDemand(2021,
					Map.of("Austria", Map.of("Food", 11.0, "Wood", 5.0),
							"Germany", Map.of("Food", 19.0, "Wood", 7.0)));
			diagnostics.writeCsvs();
			global = Files.readAllLines(directory.resolve("plum/globalServiceDemandSupply.csv"));
			assertEquals("2021,EU,Food,30.0,30.0,0.0,0.0,,MATCH", global.get(3));
			diagnostics.writePngs();
			Path euPlot = directory.resolve("plum/plots/Food.PNG");
			Path countryPlot = directory.resolve("plum/byRegion/Austria/plots/Food.PNG");
			assertTrue(Files.isRegularFile(euPlot));
			assertTrue(Files.isRegularFile(countryPlot));
			assertNotNull(ImageIO.read(euPlot.toFile()));
			assertNotNull(ImageIO.read(countryPlot.toFile()));
		} finally {
			ConfigLoader.config = previous;
		}
	}

	@Test
	void backfillReadsExistingCouplingDiagnostics() throws IOException {
		Path plum = directory.resolve("plum");
		Files.createDirectories(plum);
		CouplingDiagnostics.write(plum.resolve("baselineServiceCalibration.csv"),
				List.of("BaselineYear", "Country", "Service", "MappedBaselineServiceQuantity"),
				List.of(List.of("2020", "Austria", "Food", "10.0")));
		CouplingDiagnostics.write(plum.resolve("countryServiceCompetition.csv"),
				List.of("Year", "Country", "Service", "PLUMMappedDemand", "FactorSource"),
				List.of(List.of("2020", "Austria", "Food", "9.0", "LOCAL"),
						List.of("2020", "Austria", "Biodiversity", "", "UNMAPPED")));
		CouplingDiagnostics.write(plum.resolve("anchoredServiceFeedback.csv"),
				List.of("Year", "Country", "Service", "PLUMEquivalentProduction"),
				List.of(List.of("2020", "Austria", "Food", "10.0"),
						List.of("2021", "Austria", "Food", "11.0")));
		ServiceDemandSupplyBackfill.backfill(directory);
		List<String> rows = Files.readAllLines(plum.resolve("globalServiceDemandSupply.csv"));
		assertEquals("2020,EU,Food,9.0,10.0,1.0,0.1,10.0,DIFFERENT", rows.get(1));
		assertEquals("2021,EU,Food,,11.0,,,,DEMAND_PENDING", rows.get(2));
		assertTrue(Files.isRegularFile(plum.resolve("plots/Food.PNG")));
	}
}
