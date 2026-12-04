package newCoupler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.dataLoader.CsvProcessors;

/** Recreate the new demand/supply diagnostics for an existing coupled run. */
public final class ServiceDemandSupplyBackfill {
	private ServiceDemandSupplyBackfill() {
	}

	public static void main(String[] args) {
		if (args.length != 1) {
			throw new IllegalArgumentException("Expected one CRAFTY run output directory");
		}
		backfill(Path.of(args[0]));
	}

	static void backfill(Path runDirectory) {
		Path plum = runDirectory.toAbsolutePath().normalize().resolve("plum");
		Path calibration = required(plum.resolve("baselineServiceCalibration.csv"));
		Path competition = required(plum.resolve("countryServiceCompetition.csv"));
		Path feedback = required(plum.resolve("anchoredServiceFeedback.csv"));
		Map<String, List<String>> baselineColumns = read(calibration);
		Map<String, Map<String, Double>> baseline = new HashMap<>();
		Integer startYear = null;
		for (int row = 0; row < baselineColumns.get("Country").size(); row++) {
			int year = year(value(baselineColumns, "BaselineYear", row));
			if (startYear == null) startYear = year;
			if (startYear != year) throw new IllegalArgumentException("Mixed baseline years in " + calibration);
			put(baseline, value(baselineColumns, "Country", row),
					value(baselineColumns, "Service", row),
					quantity(value(baselineColumns, "MappedBaselineServiceQuantity", row)), calibration);
		}
		if (startYear == null) throw new IllegalArgumentException("Empty baseline calibration " + calibration);
		ServiceDemandSupplyDiagnostics diagnostics = new ServiceDemandSupplyDiagnostics(plum, startYear, baseline);
		Map<Integer, Map<String, Map<String, Double>>> demandByYear = rowsByYear(competition,
				"PLUMMappedDemand", true);
		Map<Integer, Map<String, Map<String, Double>>> supplyByYear = rowsByYear(feedback,
				"PLUMEquivalentProduction", false);
		for (var entry : demandByYear.entrySet()) diagnostics.recordDemand(entry.getKey(), entry.getValue());
		for (var entry : supplyByYear.entrySet()) diagnostics.recordFactoredSupply(entry.getKey(), entry.getValue());
		diagnostics.writeCsvs();
		Config previous = ConfigLoader.config;
		try {
			ConfigLoader.config = new Config();
			ConfigLoader.config.generate_chart_plots_png = true;
			diagnostics.writePngs();
		} finally {
			ConfigLoader.config = previous;
		}
	}

	private static Map<Integer, Map<String, Map<String, Double>>> rowsByYear(Path file,
			String quantityColumn, boolean skipUnmapped) {
		Map<String, List<String>> columns = read(file);
		Map<Integer, Map<String, Map<String, Double>>> byYear = new TreeMap<>();
		for (int row = 0; row < columns.get("Year").size(); row++) {
			if (skipUnmapped && "UNMAPPED".equals(value(columns, "FactorSource", row))) continue;
			int year = year(value(columns, "Year", row));
			Map<String, Map<String, Double>> snapshot = byYear.computeIfAbsent(year, ignored -> new HashMap<>());
			put(snapshot, value(columns, "Country", row), value(columns, "Service", row),
					quantity(value(columns, quantityColumn, row)), file);
		}
		return byYear;
	}

	private static void put(Map<String, Map<String, Double>> snapshot, String country,
			String service, double value, Path source) {
		Double previous = snapshot.computeIfAbsent(country, ignored -> new HashMap<>()).putIfAbsent(service, value);
		if (previous != null) throw new IllegalArgumentException("Duplicate " + country + "/" + service + " in " + source);
	}

	private static int year(String text) {
		double value = Double.parseDouble(text);
		if (!Double.isFinite(value) || value != Math.rint(value)) {
			throw new IllegalArgumentException("Invalid diagnostic year: " + text);
		}
		return (int) value;
	}

	private static double quantity(String text) {
		double value = Double.parseDouble(text);
		if (!Double.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid quantity: " + text);
		return value;
	}

	private static String value(Map<String, List<String>> columns, String header, int row) {
		List<String> values = columns.get(header);
		if (values == null) throw new IllegalArgumentException("Missing diagnostic column " + header);
		return values.get(row).trim();
	}

	private static Map<String, List<String>> read(Path file) {
		Map<String, List<String>> columns = CsvProcessors.ReadAsaHash(file);
		if (columns == null) throw new IllegalArgumentException("Cannot read diagnostic CSV " + file);
		return columns;
	}

	private static Path required(Path file) {
		if (!Files.isRegularFile(file)) throw new IllegalArgumentException("Missing diagnostic CSV " + file);
		return file;
	}
}
