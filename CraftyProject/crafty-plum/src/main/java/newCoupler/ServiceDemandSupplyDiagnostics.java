package newCoupler;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import de.cesr.crafty.core.utils.graphics.ChartExporter;

/** Year-aligned comparison of mapped PLUM demand and anchored CRAFTY service supply. */
final class ServiceDemandSupplyDiagnostics {
	private static final List<String> HEADERS = List.of("Year", "Region", "Service", "PLUMDemand",
			"FactoredCRAFTYSupply", "SupplyMinusDemand", "RelativeDifference",
			"CalibrationBaselineDemand", "Status");
	private static final Map<String, String> COLORS = Map.of(
			"PLUM demand", "#1f77b4", "Factored CRAFTY supply", "#d95f02");

	private final Path plumDirectory;
	private final int startYear;
	private final List<String> countries;
	private final List<String> services;
	private final Map<String, Map<String, Double>> baselineDemand;
	private final NavigableMap<Integer, Map<String, Map<String, Double>>> demands = new TreeMap<>();
	private final NavigableMap<Integer, Map<String, Map<String, Double>>> supplies = new TreeMap<>();

	ServiceDemandSupplyDiagnostics(Path plumDirectory, int startYear,
			Map<String, Map<String, Double>> baselineDemand) {
		this.plumDirectory = plumDirectory;
		this.startYear = startYear;
		this.countries = List.copyOf(new TreeSet<>(baselineDemand.keySet()));
		Set<String> names = new TreeSet<>();
		baselineDemand.values().forEach(values -> names.addAll(values.keySet()));
		this.services = List.copyOf(names);
		if (countries.isEmpty() || services.isEmpty()) {
			throw new IllegalArgumentException("No mapped PLUM services available for demand/supply diagnostics");
		}
		this.baselineDemand = validatedCopy(baselineDemand);
	}

	void recordDemand(int year, Map<String, Map<String, Double>> values) {
		putSnapshot(demands, year, values);
	}

	void recordFactoredSupply(int year, Map<String, Map<String, Double>> values) {
		putSnapshot(supplies, year, values);
	}

	private void putSnapshot(NavigableMap<Integer, Map<String, Map<String, Double>>> destination,
			int year, Map<String, Map<String, Double>> values) {
		if (year < startYear) throw new IllegalArgumentException("Diagnostic year precedes start year: " + year);
		if (destination.putIfAbsent(year, validatedCopy(values)) != null) {
			throw new IllegalArgumentException("Duplicate demand/supply diagnostic year: " + year);
		}
	}

	private Map<String, Map<String, Double>> validatedCopy(Map<String, Map<String, Double>> values) {
		if (!values.keySet().equals(Set.copyOf(countries))) {
			throw new IllegalArgumentException("Demand/supply diagnostic countries do not match baseline");
		}
		Map<String, Map<String, Double>> copy = new HashMap<>();
		for (String country : countries) {
			Map<String, Double> row = values.get(country);
			if (row == null || !row.keySet().equals(Set.copyOf(services))) {
				throw new IllegalArgumentException("Demand/supply diagnostic services are missing for " + country);
			}
			Map<String, Double> numbers = new HashMap<>();
			for (String service : services) {
				Double value = row.get(service);
				if (value == null || !Double.isFinite(value) || value < 0) {
					throw new IllegalArgumentException("Invalid demand/supply diagnostic value for "
							+ country + "/" + service);
				}
				numbers.put(service, value);
			}
			copy.put(country, Map.copyOf(numbers));
		}
		return Map.copyOf(copy);
	}

	void writeCsvs() {
		createDirectory(plumDirectory);
		CouplingDiagnostics.write(plumDirectory.resolve("globalServiceDemandSupply.csv"),
				HEADERS, rowsFor(null));
		Path byRegion = plumDirectory.resolve("byRegion");
		for (String country : countries) {
			Path countryDirectory = byRegion.resolve(safeDirectoryName(country));
			createDirectory(countryDirectory);
			CouplingDiagnostics.write(countryDirectory.resolve("serviceDemandSupply.csv"),
					HEADERS, rowsFor(country));
		}
	}

	void writePngs() {
		if (demands.isEmpty() && supplies.isEmpty()) return;
		Path globalPlots = plumDirectory.resolve("plots");
		createDirectory(globalPlots);
		for (String service : services) {
			ChartExporter.createAndSaveChartAsPNG(seriesFor(null, service), COLORS, startYear,
					"EU: " + service, globalPlots.resolve(service).toString());
		}
		for (String country : countries) {
			Path plots = plumDirectory.resolve("byRegion").resolve(safeDirectoryName(country)).resolve("plots");
			createDirectory(plots);
			for (String service : services) {
				ChartExporter.createAndSaveChartAsPNG(seriesFor(country, service), COLORS, startYear,
					country + ": " + service, plots.resolve(service).toString());
			}
		}
	}

	private List<List<String>> rowsFor(String country) {
		List<List<String>> rows = new ArrayList<>();
		for (int year : years()) {
			for (String service : services) {
				Double demand = amount(demands.get(year), country, service);
				Double supply = amount(supplies.get(year), country, service);
				Double difference = demand != null && supply != null ? supply - demand : null;
				Double scale = demand != null && supply != null ? Math.max(demand, supply) : null;
				Double relative = difference == null ? null : scale == 0 ? 0.0 : difference / scale;
				Double baseline = year == startYear ? amount(baselineDemand, country, service) : null;
				String status = demand == null ? "DEMAND_PENDING" : supply == null ? "SUPPLY_PENDING"
						: Math.abs(difference) <= 1e-8 * Math.max(1.0, scale) ? "MATCH" : "DIFFERENT";
				rows.add(List.of(String.valueOf(year), country == null ? "EU" : country, service,
						format(demand), format(supply), format(difference), format(relative),
						format(baseline), status));
			}
		}
		return rows;
	}

	private Map<String, ArrayList<Double>> seriesFor(String country, String service) {
		ArrayList<Double> demand = new ArrayList<>();
		ArrayList<Double> supply = new ArrayList<>();
		int lastYear = years().last();
		for (int year = startYear; year <= lastYear; year++) {
			demand.add(amount(demands.get(year), country, service));
			supply.add(amount(supplies.get(year), country, service));
		}
		Map<String, ArrayList<Double>> data = new LinkedHashMap<>();
		data.put("PLUM demand", demand);
		data.put("Factored CRAFTY supply", supply);
		return data;
	}

	private TreeSet<Integer> years() {
		TreeSet<Integer> years = new TreeSet<>(demands.keySet());
		years.addAll(supplies.keySet());
		return years;
	}

	private Double amount(Map<String, Map<String, Double>> snapshot, String country, String service) {
		if (snapshot == null) return null;
		if (country != null) return snapshot.get(country).get(service);
		double total = 0.0;
		for (String name : countries) total += snapshot.get(name).get(service);
		return total;
	}

	private static String format(Double value) {
		return value == null ? "" : Double.toString(value);
	}

	private static String safeDirectoryName(String country) {
		if (country.isBlank() || country.contains("/") || country.contains("\\")
				|| country.contains(":") || country.equals(".") || country.equals("..")) {
			throw new IllegalArgumentException("Invalid country directory name: " + country);
		}
		return country;
	}

	private static void createDirectory(Path directory) {
		try {
			Files.createDirectories(directory);
		} catch (IOException error) {
			throw new UncheckedIOException("Cannot create demand/supply diagnostic directory " + directory, error);
		}
	}
}
