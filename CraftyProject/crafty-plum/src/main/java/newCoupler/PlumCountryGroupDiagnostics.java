package newCoupler;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import de.cesr.crafty.core.dataLoader.CsvProcessors;
import de.cesr.crafty.core.utils.graphics.ChartExporter;

/** Unscaled PLUM demand and consumer price means inside and outside the CRAFTY region. */
final class PlumCountryGroupDiagnostics {
	private static final String CRAFTY = "CRAFTY";
	private static final String NON_CRAFTY = "NON_CRAFTY";
	private static final List<String> GROUPS = List.of(CRAFTY, NON_CRAFTY);
	private static final List<String> HEADERS = List.of("Year", "Commodity", "Group", "CountryCount",
			"TotalPLUMDemand", "MeanPLUMDemand", "MeanPLUMConsumerPrice");
	private static final Map<String, String> COLORS = Map.of(
			CRAFTY, "#1f77b4", NON_CRAFTY, "#d95f02");

	private final Path plumDirectory;
	private final int startYear;
	private final Set<String> craftyCountries;
	private final NavigableMap<Integer, Map<String, Map<String, Summary>>> years = new TreeMap<>();

	private record Summary(int countryCount, double totalDemand, double meanDemand, double meanPrice) {
	}

	private static final class Accumulator {
		int count;
		double demand;
		double price;

		Summary summary() {
			return new Summary(count, demand, demand / count, price / count);
		}
	}

	PlumCountryGroupDiagnostics(Path plumDirectory, int startYear, Set<String> craftyCountries) {
		if (craftyCountries.isEmpty()) throw new IllegalArgumentException("No CRAFTY countries for PLUM comparison");
		this.plumDirectory = plumDirectory;
		this.startYear = startYear;
		this.craftyCountries = Set.copyOf(craftyCountries);
	}

	void record(int year, Path countryDemandFile) {
		if (year < startYear || years.containsKey(year)) {
			throw new IllegalArgumentException("Invalid or duplicate PLUM comparison year: " + year);
		}
		if (!Files.isRegularFile(countryDemandFile)) {
			throw new IllegalArgumentException("PLUM country demand file is missing: " + countryDemandFile);
		}
		Map<String, List<String>> csv = CsvProcessors.ReadAsaHash(countryDemandFile);
		List<String> rowYears = column(csv, "Year", countryDemandFile);
		List<String> countries = column(csv, "Country", countryDemandFile);
		List<String> commodities = column(csv, "Commodity", countryDemandFile);
		List<String> demands = column(csv, "Demand", countryDemandFile);
		List<String> prices = column(csv, "ConsumerPrice", countryDemandFile);
		Map<String, Map<String, Accumulator>> totals = new TreeMap<>();
		Set<String> seen = new HashSet<>();
		for (int row = 0; row < rowYears.size(); row++) {
			if (Integer.parseInt(rowYears.get(row).trim()) != year) continue;
			String country = countries.get(row).trim();
			String commodity = commodities.get(row).trim();
			if (country.isEmpty() || commodity.isEmpty() || !seen.add(country + "\u0000" + commodity)) {
				throw new IllegalArgumentException("Missing or duplicate PLUM country/commodity in "
						+ countryDemandFile + " row " + (row + 2));
			}
			double demand = nonnegative(demands.get(row), "Demand", countryDemandFile, row);
			double price = nonnegative(prices.get(row), "ConsumerPrice", countryDemandFile, row);
			String group = craftyCountries.contains(country) ? CRAFTY : NON_CRAFTY;
			Accumulator sum = totals.computeIfAbsent(commodity, ignored -> new HashMap<>())
					.computeIfAbsent(group, ignored -> new Accumulator());
			sum.count++;
			sum.demand += demand;
			sum.price += price;
		}
		if (totals.isEmpty()) throw new IllegalArgumentException("No PLUM country demand for " + year);
		Map<String, Map<String, Summary>> snapshot = new TreeMap<>();
		for (var entry : totals.entrySet()) {
			if (!entry.getValue().keySet().containsAll(GROUPS)) {
				throw new IllegalArgumentException("Both country groups need PLUM data for "
						+ year + "/" + entry.getKey());
			}
			Map<String, Summary> groups = new HashMap<>();
			for (String group : GROUPS) groups.put(group, entry.getValue().get(group).summary());
			snapshot.put(entry.getKey(), Map.copyOf(groups));
		}
		years.put(year, Map.copyOf(snapshot));
	}

	void writeCsv() {
		createDirectory(plumDirectory);
		List<List<String>> rows = new ArrayList<>();
		for (var year : years.entrySet()) {
			for (String commodity : new TreeSet<>(year.getValue().keySet())) {
				for (String group : GROUPS) {
					Summary value = year.getValue().get(commodity).get(group);
					rows.add(List.of(String.valueOf(year.getKey()), commodity, group,
							String.valueOf(value.countryCount()), Double.toString(value.totalDemand()),
							Double.toString(value.meanDemand()), Double.toString(value.meanPrice())));
				}
			}
		}
		CouplingDiagnostics.write(plumDirectory.resolve("plumCountryGroupDemandPrices.csv"), HEADERS, rows);
	}

	void writePngs() {
		if (years.isEmpty()) return;
		Path plots = plumDirectory.resolve("countryGroupPlots");
		createDirectory(plots);
		Set<String> commodities = new TreeSet<>();
		years.values().forEach(snapshot -> commodities.addAll(snapshot.keySet()));
		for (String commodity : commodities) {
			String stem = commodity.replaceAll("[^A-Za-z0-9._-]", "_");
			if (stem.isBlank() || stem.equals(".") || stem.equals("..")) {
				throw new IllegalArgumentException("Invalid PLUM commodity plot name: " + commodity);
			}
			ChartExporter.createAndSaveChartAsPNG(series(commodity, false), COLORS, startYear,
					commodity + ": mean PLUM demand per country", plots.resolve(stem + "_demand").toString());
			ChartExporter.createAndSaveChartAsPNG(series(commodity, true), COLORS, startYear,
					commodity + ": mean PLUM consumer price", plots.resolve(stem + "_price").toString());
		}
	}

	private Map<String, ArrayList<Double>> series(String commodity, boolean price) {
		Map<String, ArrayList<Double>> result = new LinkedHashMap<>();
		for (String group : GROUPS) result.put(group, new ArrayList<>());
		for (int year = startYear; year <= years.lastKey(); year++) {
			Map<String, Summary> groups = years.getOrDefault(year, Map.of()).get(commodity);
			for (String group : GROUPS) {
				Summary value = groups == null ? null : groups.get(group);
				result.get(group).add(value == null ? null : price ? value.meanPrice() : value.meanDemand());
			}
		}
		return result;
	}

	private static List<String> column(Map<String, List<String>> csv, String name, Path file) {
		if (csv == null || !csv.containsKey(name)) throw new IllegalArgumentException("Missing " + name + " in " + file);
		return csv.get(name);
	}

	private static double nonnegative(String text, String name, Path file, int row) {
		double value = Double.parseDouble(text.trim());
		if (!Double.isFinite(value) || value < 0) {
			throw new IllegalArgumentException("Invalid " + name + " in " + file + " row " + (row + 2));
		}
		return value;
	}

	private static void createDirectory(Path directory) {
		try {
			Files.createDirectories(directory);
		} catch (IOException error) {
			throw new UncheckedIOException("Cannot create PLUM country group plot directory " + directory, error);
		}
	}
}
