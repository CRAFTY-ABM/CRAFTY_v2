package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CountryPriceSignalTest {
	@TempDir Path directory;

	@Test
	void mapsTradeParityPricesWithFixedComoWeightsAndGlobalBaseline() throws IOException {
		Path domestic = directory.resolve("domestic.txt");
		Path wood = directory.resolve("wood.txt");
		Files.writeString(domestic, "Year,Country,Crop,Production,Net_imports,Import_price,Export_price\n"
				+ "2020,Germany,wheat,10,10,4,2\n"
				+ "2020,France,wheat,10,-10,4,2\n"
				+ "2020,Germany,maize,10,0,4,2\n"
				+ "2020,Germany,pasture,1,0,0,0\n");
		Files.writeString(wood, "Year,Country,Production,Net_imports,Import_price,Export_price\n"
				+ "2020,Germany,10,10,6,4\n");
		var rows = CountryPriceSignal.read(domestic, wood, 2020);
		assertEquals(4.0, rows.get("Germany").get("wheat").parityPrice(), 1e-12);
		assertEquals("IMPORT_PARITY", rows.get("Germany").get("wheat").priceBasis());
		assertEquals(2.0, rows.get("France").get("wheat").parityPrice(), 1e-12);
		assertEquals("EXPORT_PARITY", rows.get("France").get("wheat").priceBasis());
		assertEquals(2.0, rows.get("Germany").get("maize").parityPrice(), 1e-12);
		assertEquals("NO_TRADE_EXPORT_PARITY", rows.get("Germany").get("maize").priceBasis());
		assertEquals(6.0, rows.get("Germany").get("wood").parityPrice(), 1e-12);
		assertEquals(1.5, CountryPriceSignal.serviceIndex("Germany", "Food",
				Map.of("wheat", 0.5, "pasture", 0.5), rows.get("Germany"),
				Map.of("wheat", 2.0, "pasture", 0.0)), 1e-12);
		assertEquals(1.5, CountryPriceSignal.serviceIndex("Germany", "Wood",
				Map.of("wood", 1.0), rows.get("Germany"), Map.of("wood", 4.0)), 1e-12);
		assertThrows(IllegalArgumentException.class, () -> CountryPriceSignal.serviceIndex("France", "Wood",
				Map.of("wood", 1.0), rows.get("France"), Map.of("wood", 4.0)));
	}
}
