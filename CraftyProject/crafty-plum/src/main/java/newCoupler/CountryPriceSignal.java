package newCoupler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.cesr.crafty.core.dataLoader.CsvProcessors;

/** Trade-parity proxy for the value of an additional unit of domestic production. */
final class CountryPriceSignal {
	record Prices(double production, double netImports, double importPrice, double exportPrice) {
		Prices {
			if (!Double.isFinite(production) || production < 0 || !Double.isFinite(netImports)
					|| !Double.isFinite(importPrice) || importPrice < 0
					|| !Double.isFinite(exportPrice) || exportPrice < 0) {
				throw new IllegalArgumentException("Invalid PLUM country price row");
			}
		}

		double parityPrice() {
			// An additional domestic unit avoids an import or can be exported.
			// Export_price in PLUM output is gross; taxed runs need a net producer price.
			return netImports > 0 ? importPrice : exportPrice;
		}

		String priceBasis() {
			return netImports > 0 ? "IMPORT_PARITY"
					: netImports < 0 ? "EXPORT_PARITY" : "NO_TRADE_EXPORT_PARITY";
		}
	}

	private CountryPriceSignal() {
	}

	static Map<String, Map<String, Prices>> read(Path domestic, Path wood, int year) {
		Map<String, Map<String, Prices>> rows = new HashMap<>();
		readFile(domestic, year, false, rows);
		readFile(wood, year, true, rows);
		if (rows.isEmpty()) throw new IllegalArgumentException("No PLUM country prices for " + year);
		return rows;
	}

	private static void readFile(Path file, int year, boolean wood,
			Map<String, Map<String, Prices>> rows) {
		if (!Files.isRegularFile(file)) throw new IllegalArgumentException("PLUM price file is missing: " + file);
		Map<String, List<String>> csv = CsvProcessors.ReadAsaHash(file);
		List<String> years = column(csv, "Year", file);
		List<String> countries = column(csv, "Country", file);
		List<String> comos = wood ? null : column(csv, "Crop", file);
		for (int row = 0; row < years.size(); row++) {
			if (Integer.parseInt(years.get(row).trim()) != year) continue;
			String country = countries.get(row).trim();
			String como = wood ? "wood" : comos.get(row).trim();
			if (country.isEmpty() || como.isEmpty()) throw new IllegalArgumentException("Empty country or como in " + file);
			double export = number(csv, "Export_price", row, file);
			Prices price = new Prices(number(csv, "Production", row, file),
					number(csv, "Net_imports", row, file), number(csv, "Import_price", row, file),
					export);
			Prices old = rows.computeIfAbsent(country, ignored -> new HashMap<>()).putIfAbsent(como, price);
			if (old != null) throw new IllegalArgumentException("Duplicate PLUM price for " + country + "/" + como);
		}
	}

	private static List<String> column(Map<String, List<String>> csv, String name, Path file) {
		if (csv == null || !csv.containsKey(name)) throw new IllegalArgumentException("Missing " + name + " in " + file);
		return csv.get(name);
	}

	private static double number(Map<String, List<String>> csv, String name, int row, Path file) {
		return Double.parseDouble(column(csv, name, file).get(row).trim());
	}

	static double serviceIndex(String country, String service, Map<String, Double> comoWeights,
			Map<String, Prices> countryPrices, Map<String, Double> baselineGlobalExportPrices) {
		double weightedValue = 0;
		double totalWeight = 0;
		for (var part : comoWeights.entrySet()) {
			double weight = part.getValue();
			if (!Double.isFinite(weight) || weight < 0) {
				throw new IllegalArgumentException("Invalid mapping weight for " + country + "/" + service);
			}
			if (weight == 0) continue;
			String como = part.getKey();
			Prices current = countryPrices.get(como);
			Double baseline = baselineGlobalExportPrices.get(como);
			if (current == null || baseline == null || !Double.isFinite(baseline) || baseline < 0) {
				throw new IllegalArgumentException("Missing mapped price for " + country + "/" + service + "/" + como);
			}
			weightedValue += weight * (baseline == 0 ? 1.0 : current.parityPrice() / baseline);
			totalWeight += weight;
		}
		double index = totalWeight == 0 ? 1.0 : weightedValue / totalWeight;
		if (!Double.isFinite(index) || index < 0) {
			throw new IllegalArgumentException("Invalid country price index for " + country + "/" + service);
		}
		return index;
	}
}
