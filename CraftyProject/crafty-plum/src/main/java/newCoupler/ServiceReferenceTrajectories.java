package newCoupler;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import de.cesr.crafty.core.utils.file.CsvTools;

/** Independent annual reference quantities, or an explicitly fixed baseline. */
final class ServiceReferenceTrajectories {
	record Key(int year, String country, String service) {}
	record Point(double plumQuantity, double craftySupply) {}

	private final FeedbackSettings.Mode mode;
	private final Map<Key, Double> plum;
	private final Map<Key, Double> crafty;
	private final int firstYear;
	private final int lastYear;

	private ServiceReferenceTrajectories(FeedbackSettings.Mode mode, Map<Key, Double> plum,
			Map<Key, Double> crafty, int firstYear, int lastYear) {
		this.mode = mode;
		this.plum = plum;
		this.crafty = crafty;
		this.firstYear = firstYear;
		this.lastYear = lastYear;
	}

	static ServiceReferenceTrajectories load(FeedbackSettings settings,
			Map<String, Map<String, Double>> plumBaseline,
			Map<String, Map<String, Double>> craftyBaseline, int firstYear, int lastYear) {
		if (lastYear < firstYear) throw new IllegalArgumentException("Invalid coupling reference year range");
		Map<Key, Double> plum = settings.mode() == FeedbackSettings.Mode.DYNAMIC
				? read(settings.plumReferenceFile(), "PLUM") : fixed(plumBaseline, firstYear, lastYear);
		Map<Key, Double> crafty = settings.mode() == FeedbackSettings.Mode.DYNAMIC
				? read(settings.craftyReferenceFile(), "CRAFTY")
				: fixedCrafty(plumBaseline, craftyBaseline, firstYear, lastYear);
		for (int year = firstYear; year <= lastYear; year++) {
			for (var country : plumBaseline.entrySet()) {
				for (var service : country.getValue().entrySet()) {
					Key key = new Key(year, country.getKey(), service.getKey());
					if (!plum.containsKey(key) || !crafty.containsKey(key)) {
						throw new IllegalArgumentException("Missing " + settings.mode()
								+ " PLUM/CRAFTY service reference for " + key);
					}
					if (year == firstYear) {
						assertBaseline("PLUM", key, service.getValue(), plum.get(key));
						assertBaseline("CRAFTY", key, craftyBaseline.getOrDefault(country.getKey(), Map.of())
								.getOrDefault(service.getKey(), 0.0), crafty.get(key));
					}
				}
			}
		}
		return new ServiceReferenceTrajectories(settings.mode(), Map.copyOf(plum), Map.copyOf(crafty),
				firstYear, lastYear);
	}

	Point at(int year, String country, String service) {
		Key key = new Key(year, country, service);
		Double p = plum.get(key);
		Double s = crafty.get(key);
		if (p == null || s == null) throw new IllegalStateException("Missing " + mode + " reference for " + key
				+ "; configured years " + firstYear + ".." + lastYear);
		return new Point(p, s);
	}

	FeedbackSettings.Mode mode() { return mode; }

	private static Map<Key, Double> fixed(Map<String, Map<String, Double>> baseline, int first, int last) {
		Map<Key, Double> values = new HashMap<>();
		for (int year = first; year <= last; year++) {
			for (var country : baseline.entrySet()) {
				for (var service : country.getValue().entrySet()) {
					values.put(new Key(year, country.getKey(), service.getKey()), service.getValue());
				}
			}
		}
		return values;
	}

	private static Map<Key, Double> fixedCrafty(Map<String, Map<String, Double>> plumBaseline,
			Map<String, Map<String, Double>> craftyBaseline, int first, int last) {
		Map<Key, Double> values = new HashMap<>();
		for (int year = first; year <= last; year++) {
			for (var country : plumBaseline.entrySet()) {
				for (String service : country.getValue().keySet()) {
					values.put(new Key(year, country.getKey(), service), craftyBaseline
							.getOrDefault(country.getKey(), Map.of()).getOrDefault(service, 0.0));
				}
			}
		}
		return values;
	}

	private static Map<Key, Double> read(Path file, String name) {
		if (file == null || !Files.isRegularFile(file)) {
			throw new IllegalArgumentException("Missing independent " + name + " reference CSV: " + file);
		}
		Map<Key, Double> rows = new HashMap<>();
		try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			String header = reader.readLine();
			if (header == null || !header.replace("\ufeff", "").equals("Year,Country,Service,Quantity")) {
				throw new IllegalArgumentException("Reference CSV must have Year,Country,Service,Quantity header: " + file);
			}
			String line;
			int lineNumber = 1;
			while ((line = reader.readLine()) != null) {
				lineNumber++;
				if (line.isBlank()) continue;
				String[] fields = CsvTools.parseCsvLine(line);
				if (fields.length != 4 || fields[1].isBlank() || fields[2].isBlank()) {
					throw new IllegalArgumentException("Invalid reference row " + file + ":" + lineNumber);
				}
				try {
					Key key = new Key(Integer.parseInt(fields[0].trim()), fields[1].trim(), fields[2].trim());
					double quantity = Double.parseDouble(fields[3].trim());
					if (!Double.isFinite(quantity) || quantity < 0 || rows.putIfAbsent(key, quantity) != null) {
						throw new IllegalArgumentException("Invalid or duplicate reference row " + file + ":" + lineNumber);
					}
				} catch (NumberFormatException error) {
					throw new IllegalArgumentException("Invalid reference number " + file + ":" + lineNumber, error);
				}
			}
		} catch (IOException error) {
			throw new UncheckedIOException("Cannot read reference CSV " + file, error);
		}
		return rows;
	}

	private static void assertBaseline(String name, Key key, double expected, double observed) {
		double tolerance = 1e-8 * Math.max(1.0, Math.abs(expected));
		if (Math.abs(expected - observed) > tolerance) {
			throw new IllegalArgumentException(name + " reference baseline differs from calibration for " + key
					+ ": expected " + expected + ", observed " + observed);
		}
	}
}
