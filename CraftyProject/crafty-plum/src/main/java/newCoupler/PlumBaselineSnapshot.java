package newCoupler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import de.cesr.crafty.core.dataLoader.CsvProcessors;

/** Fixed PLUM como-use shares calculated from one baseline year and output directory. */
final class PlumBaselineSnapshot {
	private static final double BALANCE_TOLERANCE = 1e-8;

	final Map<String, Map<String, Double>> feedShareByCountry = new HashMap<>();
	final Map<String, Map<String, Double>> bioenergyShareByCountry = new HashMap<>();
	final Map<String, Map<String, Double>> ruminantShareByCountry = new HashMap<>();
	final Map<String, Map<String, Double>> monogastricShareByCountry = new HashMap<>();
	final Map<String, Map<String, Double>> initialImportsByCountry = new HashMap<>();

	private final Map<String, Map<String, Double>> availabilityByCountry = new HashMap<>();
	private final Map<String, Map<String, Double>> feedAmountByCountry = new HashMap<>();
	private final Map<String, Map<String, Double>> productionByCountry = new HashMap<>();
	private final Map<String, Map<String, Double>> ruminantAmountByCountry = new HashMap<>();
	private final Map<String, Map<String, Double>> monogastricAmountByCountry = new HashMap<>();
	private final Map<String, Map<String, Double>> bioenergyAmountByCountry = new HashMap<>();
	private final Map<String, Map<String, Double>> bioenergyGroupDemandByCountry = new HashMap<>();
	private final Map<String, Map<String, Double>> bioenergyAllocationByCountry = new HashMap<>();
	private final Map<String, Map<String, String>> bioenergyCommodityByCountry = new HashMap<>();

	private PlumBaselineSnapshot() {
	}

	static PlumBaselineSnapshot load(Path baselineDirectory, int baselineYear) {
		Path domesticFile = requiredFile(baselineDirectory.resolve("domestic.txt"));
		Path demandFile = requiredFile(baselineDirectory.resolve("countryDemand.txt"));
		Path allocationFile = requiredFile(baselineDirectory.resolve("static_Files").resolve("bio_fractions_df.csv"));
		PlumBaselineSnapshot snapshot = new PlumBaselineSnapshot();
		snapshot.readDomestic(domesticFile, baselineYear);
		snapshot.readBioenergy(demandFile, allocationFile, baselineYear);
		return snapshot;
	}

	private void readDomestic(Path file, int year) {
		Map<String, List<String>> csv = CsvProcessors.ReadAsaHash(file);
		int matchingRows = 0;
		Set<String> seen = new HashSet<>();
		for (int row = 0; row < column(csv, "Year", file).size(); row++) {
			if (Integer.parseInt(column(csv, "Year", file).get(row).trim()) != year) continue;
			matchingRows++;
			String country = column(csv, "Country", file).get(row).trim();
			String crop = column(csv, "Crop", file).get(row).trim();
			if (!seen.add(country + "\u0000" + crop)) {
				throw new IllegalArgumentException("Duplicate baseline crop: " + country + "/" + crop + " in " + file);
			}
			double production = number(csv, "Production", row, file);
			double imports = number(csv, "Net_imports", row, file);
			double ruminantFeed = number(csv, "Rum_feed_amount", row, file);
			double monogastricFeed = number(csv, "Mon_feed_amount", row, file);
			if (ruminantFeed < 0 || monogastricFeed < 0) {
				throw new IllegalArgumentException("Negative baseline feed for " + country + "/" + crop);
			}
			double availability = production + imports;
			double feed = ruminantFeed + monogastricFeed;
			checkAmounts(country, crop, availability, feed, 0);
			put(availabilityByCountry, country, crop, availability);
			put(feedAmountByCountry, country, crop, feed);
			put(productionByCountry, country, crop, production);
			put(ruminantAmountByCountry, country, crop, ruminantFeed);
			put(monogastricAmountByCountry, country, crop, monogastricFeed);
			put(feedShareByCountry, country, crop, share(feed, availability));
			put(ruminantShareByCountry, country, crop, share(ruminantFeed, availability));
			put(monogastricShareByCountry, country, crop, share(monogastricFeed, availability));
			put(initialImportsByCountry, country, crop, imports);
			put(bioenergyShareByCountry, country, crop, 0);
		}
		if (matchingRows == 0) {
			throw new IllegalArgumentException("No PLUM domestic baseline rows for year " + year + " in " + file);
		}
	}

	private void readBioenergy(Path demandFile, Path allocationFile, int year) {
		Map<String, List<String>> demands = CsvProcessors.ReadAsaHash(demandFile);
		Map<String, Map<String, Double>> demandByCountry = new HashMap<>();
		int matchingRows = 0;
		for (int row = 0; row < column(demands, "Year", demandFile).size(); row++) {
			if (Integer.parseInt(column(demands, "Year", demandFile).get(row).trim()) != year) continue;
			matchingRows++;
			String country = column(demands, "Country", demandFile).get(row).trim();
			String commodity = column(demands, "Commodity", demandFile).get(row).trim();
			double demand = number(demands, "BioenergyDemand", row, demandFile);
			if (demand < 0) throw new IllegalArgumentException("Negative bioenergy demand for " + country + "/" + commodity);
			Double old = demandByCountry.computeIfAbsent(country, key -> new HashMap<>()).putIfAbsent(commodity, demand);
			if (old != null) throw new IllegalArgumentException("Duplicate bioenergy demand for " + country + "/" + commodity);
		}
		if (matchingRows == 0) {
			throw new IllegalArgumentException("No PLUM bioenergy demand rows for year " + year + " in " + demandFile);
		}

		Map<String, List<String>> allocations = CsvProcessors.ReadAsaHash(allocationFile);
		Set<String> seen = new HashSet<>();
		Map<String, Map<String, Double>> allocationTotals = new HashMap<>();
		for (int row = 0; row < column(allocations, "Country", allocationFile).size(); row++) {
			String country = column(allocations, "Country", allocationFile).get(row).trim();
			String commodity = column(allocations, "Commodity", allocationFile).get(row).trim();
			String crop = column(allocations, "Crop", allocationFile).get(row).trim();
			if (!seen.add(country + "\u0000" + crop)) {
				throw new IllegalArgumentException("Duplicate bioenergy crop allocation: " + country + "/" + crop);
			}
			Double demand = demandByCountry.getOrDefault(country, Map.of()).get(commodity);
			Double availability = availabilityByCountry.getOrDefault(country, Map.of()).get(crop);
			if (demand == null || availability == null) {
				throw new IllegalArgumentException("Missing baseline demand or domestic crop for " + country + "/" + commodity + "/" + crop);
			}
			double allocation = number(allocations, "BioFraction", row, allocationFile);
			if (allocation < 0 || allocation > 1 + BALANCE_TOLERANCE) {
				throw new IllegalArgumentException("Invalid bioenergy allocation for " + country + "/" + crop + ": " + allocation);
			}
			allocationTotals.computeIfAbsent(country, key -> new HashMap<>()).merge(commodity, allocation, Double::sum);
			// BioFraction divides commodity demand among crops; it is not a crop-use share.
			double bioenergyAmount = demand * allocation;
			checkAmounts(country, crop, availability, feedAmountByCountry.get(country).get(crop), bioenergyAmount);
			put(bioenergyShareByCountry, country, crop, share(bioenergyAmount, availability));
			put(bioenergyAmountByCountry, country, crop, bioenergyAmount);
			put(bioenergyGroupDemandByCountry, country, crop, demand);
			put(bioenergyAllocationByCountry, country, crop, allocation);
			bioenergyCommodityByCountry.computeIfAbsent(country, key -> new HashMap<>()).put(crop, commodity);
		}
		demandByCountry.forEach((country, commodities) -> commodities.forEach((commodity, demand) -> {
			if (demand > 0) {
				double total = allocationTotals.getOrDefault(country, Map.of()).getOrDefault(commodity, 0.0);
				if (Math.abs(total - 1.0) > 1e-5) {
					throw new IllegalArgumentException("Baseline bioenergy crop allocations do not sum to one for "
							+ country + "/" + commodity + ": " + total);
				}
			}
		}));
	}

	void writeComoAllocation(Path file, Path sourceDirectory, int year,
			Collection<String> countries, Set<String> mappedComos) {
		List<String> headers = List.of("BaselineYear", "Country", "Como", "InBaseComoServiceMatrix",
				"Production", "NetImports", "Availability", "RuminantFeed", "MonogastricFeed", "TotalFeed",
				"PLUMDemandGroup", "GroupBioenergyDemand", "BioAllocationWithinGroup",
				"ComoBioenergyAmount", "ResidualFoodAvailability", "FoodShareOfAvailability",
				"FeedShareOfAvailability", "BioenergyShareOfAvailability");
		List<List<String>> rows = new ArrayList<>();
		for (String country : new TreeSet<>(countries)) {
			for (String como : new TreeSet<>(productionByCountry.getOrDefault(country, Map.of()).keySet())) {
				double availability = availabilityByCountry.get(country).get(como);
				double feed = feedAmountByCountry.get(country).get(como);
				double bioenergy = bioenergyAmountByCountry.getOrDefault(country, Map.of()).getOrDefault(como, 0.0);
				double food = Math.max(0.0, availability - feed - bioenergy);
				rows.add(List.of(String.valueOf(year), country, como,
						String.valueOf(mappedComos.contains(como)),
						String.valueOf(productionByCountry.get(country).get(como)),
						String.valueOf(initialImportsByCountry.get(country).get(como)),
						String.valueOf(availability),
						String.valueOf(ruminantAmountByCountry.get(country).get(como)),
						String.valueOf(monogastricAmountByCountry.get(country).get(como)),
						String.valueOf(feed),
						bioenergyCommodityByCountry.getOrDefault(country, Map.of()).getOrDefault(como, ""),
						String.valueOf(bioenergyGroupDemandByCountry.getOrDefault(country, Map.of()).getOrDefault(como, 0.0)),
						String.valueOf(bioenergyAllocationByCountry.getOrDefault(country, Map.of()).getOrDefault(como, 0.0)),
						String.valueOf(bioenergy), String.valueOf(food), String.valueOf(share(food, availability)),
						String.valueOf(feedShareByCountry.get(country).get(como)),
						String.valueOf(bioenergyShareByCountry.get(country).get(como))));
			}
		}
		CouplingDiagnostics.write(file, headers, rows);
	}

	private static void checkAmounts(String country, String crop, double availability, double feed, double bioenergy) {
		if (!Double.isFinite(availability) || !Double.isFinite(feed) || !Double.isFinite(bioenergy)
				|| availability < -BALANCE_TOLERANCE || feed < -BALANCE_TOLERANCE
				|| bioenergy < -BALANCE_TOLERANCE
				|| feed + bioenergy > availability + BALANCE_TOLERANCE) {
			throw new IllegalArgumentException("Invalid baseline crop balance for " + country + "/" + crop
					+ ": availability=" + availability + ", feed=" + feed + ", bioenergy=" + bioenergy);
		}
	}

	private static double share(double amount, double availability) {
		return availability > 0 ? amount / availability : 0;
	}

	private static void put(Map<String, Map<String, Double>> values, String country, String crop, double value) {
		values.computeIfAbsent(country, key -> new HashMap<>()).put(crop, value);
	}

	private static Path requiredFile(Path file) {
		if (!Files.isRegularFile(file)) {
			throw new IllegalArgumentException("PLUM baseline requires " + file
					+ " from the same calibration output directory; do not mix files from different runs");
		}
		return file;
	}

	private static List<String> column(Map<String, List<String>> csv, String name, Path file) {
		if (csv == null || !csv.containsKey(name)) {
			throw new IllegalArgumentException("Missing column " + name + " in " + file);
		}
		return csv.get(name);
	}

	private static double number(Map<String, List<String>> csv, String name, int row, Path file) {
		double value = Double.parseDouble(column(csv, name, file).get(row).trim());
		if (!Double.isFinite(value)) throw new IllegalArgumentException("Nonfinite " + name + " in " + file + " row " + (row + 2));
		return value;
	}
}
