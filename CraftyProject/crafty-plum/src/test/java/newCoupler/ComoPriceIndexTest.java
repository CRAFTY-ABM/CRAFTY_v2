package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ComoPriceIndexTest {
	@TempDir Path directory;

	@Test
	void averagesGlobalComoPricesAcrossCountryRows() throws IOException {
		Path domestic = directory.resolve("domestic.txt");
		Path wood = directory.resolve("wood.txt");
		Files.writeString(domestic, "Year,Country,Crop,Export_price\n"
				+ "2020,Germany,wheat,2\n2020,France,wheat,4\n"
				+ "2020,Germany,maize,1\n2021,Germany,wheat,9\n");
		Files.writeString(wood, "Year,Country,Export_price\n"
				+ "2020,Germany,5\n2020,France,7\n");
		Map<String, Double> prices = ComoPriceIndex.readExportPrices(domestic, wood, 2020);
		assertEquals(3.0, prices.get("wheat"));
		assertEquals(1.0, prices.get("maize"));
		assertEquals(6.0, prices.get("wood"));
	}

	@Test
	void averagesRelativeChangesRatherThanAbsolutePrices() {
		Map<String, Double> weights = Map.of("wheat", 0.5, "maize", 0.5);
		Map<String, Double> baseline = Map.of("wheat", 100.0, "maize", 10.0);
		Map<String, Double> current = Map.of("wheat", 110.0, "maize", 9.0);
		assertEquals(1.0, ComoPriceIndex.serviceIndex("C3cereals", weights, baseline, current), 1e-12);
		assertEquals(1.0, ComoPriceIndex.serviceIndex("C3cereals", weights, baseline, baseline), 1e-12);
		assertEquals(1.1, ComoPriceIndex.serviceIndex("C3cereals", Map.of("wheat", 1.0), baseline, current), 1e-12);
	}

	@Test
	void treatsZeroBaselinePriceComoAsNeutral() {
		Map<String, Double> weights = Map.of("pasture", 0.8, "ruminants", 0.2);
		Map<String, Double> baseline = Map.of("pasture", 0.0, "ruminants", 2.0);
		Map<String, Double> current = Map.of("pasture", 0.0, "ruminants", 3.0);
		assertEquals(1.1, ComoPriceIndex.serviceIndex("Pasture", weights, baseline, current), 1e-12);
		assertEquals(1.1, ComoPriceIndex.serviceIndex("Pasture", weights, baseline,
				Map.of("pasture", 1.0, "ruminants", 3.0)), 1e-12);
		assertEquals(1.0, ComoPriceIndex.serviceIndex("Pasture", Map.of("pasture", 1.0), baseline, current), 1e-12);
	}

	@Test
	void rejectsMissingMappedComoPrice() {
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> ComoPriceIndex.serviceIndex("C3cereals", Map.of("wheat", 1.0),
						Map.of("wheat", 2.0), Map.of()));
		assertTrue(error.getMessage().contains("wheat"));
	}
}
