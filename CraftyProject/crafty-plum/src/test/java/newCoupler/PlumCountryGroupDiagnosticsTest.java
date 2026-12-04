package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;

class PlumCountryGroupDiagnosticsTest {
	@TempDir Path directory;

	@Test
	void averagesRawPlumDemandAndPriceByCountryGroupAndPlotsBoth() throws IOException {
		Path input = directory.resolve("countryDemand.txt");
		Files.write(input, List.of(
				"Year, Country, Commodity, Demand, BioenergyDemand, ConsumerPrice",
				"2020,Austria,Cereals,10,0,2",
				"2020,Germany,Cereals,30,0,4",
				"2020,Argentina,Cereals,60,0,8",
				"2021,Austria,Cereals,20,0,3",
				"2021,Germany,Cereals,40,0,5",
				"2021,Argentina,Cereals,70,0,9"));
		var diagnostics = new PlumCountryGroupDiagnostics(directory.resolve("plum"), 2020,
				Set.of("Austria", "Germany"));
		diagnostics.record(2020, input);
		diagnostics.record(2021, input);
		diagnostics.writeCsv();
		List<String> csv = Files.readAllLines(directory.resolve("plum/plumCountryGroupDemandPrices.csv"));
		assertEquals("Year,Commodity,Group,CountryCount,TotalPLUMDemand,MeanPLUMDemand,MeanPLUMConsumerPrice",
				csv.get(0));
		assertEquals("2020,Cereals,CRAFTY,2,40.0,20.0,3.0", csv.get(1));
		assertEquals("2020,Cereals,NON_CRAFTY,1,60.0,60.0,8.0", csv.get(2));
		assertEquals("2021,Cereals,CRAFTY,2,60.0,30.0,4.0", csv.get(3));
		Config previous = ConfigLoader.config;
		try {
			ConfigLoader.config = new Config();
			ConfigLoader.config.generate_chart_plots_png = true;
			diagnostics.writePngs();
			Path demand = directory.resolve("plum/countryGroupPlots/Cereals_demand.PNG");
			Path price = directory.resolve("plum/countryGroupPlots/Cereals_price.PNG");
			assertTrue(Files.isRegularFile(demand));
			assertTrue(Files.isRegularFile(price));
			assertNotNull(ImageIO.read(demand.toFile()));
			assertNotNull(ImageIO.read(price.toFile()));
		} finally {
			ConfigLoader.config = previous;
		}
	}

	@Test
	void duplicateCountryCommodityIsRejected() throws IOException {
		Path input = directory.resolve("countryDemand.txt");
		Files.write(input, List.of(
				"Year, Country, Commodity, Demand, BioenergyDemand, ConsumerPrice",
				"2020,Austria,Cereals,10,0,2",
				"2020,Austria,Cereals,12,0,3",
				"2020,Argentina,Cereals,60,0,8"));
		var diagnostics = new PlumCountryGroupDiagnostics(directory.resolve("plum"), 2020,
				Set.of("Austria"));
		assertThrows(IllegalArgumentException.class, () -> diagnostics.record(2020, input));
	}
}
