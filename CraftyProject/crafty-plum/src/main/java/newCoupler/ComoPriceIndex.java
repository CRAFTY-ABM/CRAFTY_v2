package newCoupler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.cesr.crafty.core.dataLoader.CsvProcessors;

/** Converts global PLUM export prices to relative CRAFTY service price signals. */
final class ComoPriceIndex {
	private ComoPriceIndex() {
	}

	/** Average repeated country rows because the PLUM export price is global for each como. */
	static Map<String, Double> readExportPrices(Path domesticFile, Path woodFile, int year) {
		Map<String, Double> sums = new HashMap<>();
		Map<String, Integer> counts = new HashMap<>();
		readRows(domesticFile, year, false, sums, counts);
		readRows(woodFile, year, true, sums, counts);
		if (sums.isEmpty()) {
			throw new IllegalArgumentException("No PLUM export prices for year " + year);
		}
		Map<String, Double> prices = new HashMap<>();
		sums.forEach((como, sum) -> prices.put(como, sum / counts.get(como)));
		return prices;
	}

	private static void readRows(Path file, int year, boolean wood,
			Map<String, Double> sums, Map<String, Integer> counts) {
		if (!Files.isRegularFile(file)) {
			throw new IllegalArgumentException("PLUM export price file is missing: " + file);
		}
		Map<String, List<String>> csv = CsvProcessors.ReadAsaHash(file);
		List<String> years = requiredColumn(csv, "Year", file);
		List<String> values = requiredColumn(csv, "Export_price", file);
		List<String> comos = wood ? null : requiredColumn(csv, "Crop", file);
		for (int row = 0; row < years.size(); row++) {
			if (Integer.parseInt(years.get(row).trim()) != year) continue;
			String como = wood ? "wood" : comos.get(row).trim();
			double price = Double.parseDouble(values.get(row).trim());
			if (como.isEmpty() || !Double.isFinite(price) || price < 0) {
				throw new IllegalArgumentException("Invalid PLUM export price for " + como + " in " + file);
			}
			sums.merge(como, price, Double::sum);
			counts.merge(como, 1, Integer::sum);
		}
	}

	private static List<String> requiredColumn(Map<String, List<String>> csv, String name, Path file) {
		if (csv == null || !csv.containsKey(name)) {
			throw new IllegalArgumentException("Missing " + name + " in PLUM export price file " + file);
		}
		return csv.get(name);
	}

	/** Each priced como contributes its own current/base ratio, using fixed mapping weights. */
	static double serviceIndex(String service, Map<String, Double> comoWeights,
			Map<String, Double> baselinePrices, Map<String, Double> currentPrices) {
		double weightedChanges = 0;
		double pricedWeight = 0;
		for (Map.Entry<String, Double> part : comoWeights.entrySet()) {
			double weight = part.getValue();
			if (!Double.isFinite(weight) || weight < 0) {
				throw new IllegalArgumentException("Invalid como weight for " + service + "/" + part.getKey());
			}
			if (weight == 0) continue;
			String como = part.getKey();
			Double baseline = baselinePrices.get(como);
			Double current = currentPrices.get(como);
			if (baseline == null || current == null || !Double.isFinite(baseline)
					|| !Double.isFinite(current) || baseline < 0 || current < 0) {
				throw new IllegalArgumentException("Missing or invalid PLUM export price for " + como
						+ " mapped to " + service);
			}
			if (baseline == 0) {
				weightedChanges += weight; // No relative price signal is defined; keep this como neutral.
				pricedWeight += weight;
				continue;
			}
			weightedChanges += weight * current / baseline;
			pricedWeight += weight;
		}
		double index = pricedWeight > 0 ? weightedChanges / pricedWeight : 1.0;
		if (!Double.isFinite(index) || index < 0) {
			throw new IllegalArgumentException("Invalid service price index for " + service);
		}
		return index;
	}
}
