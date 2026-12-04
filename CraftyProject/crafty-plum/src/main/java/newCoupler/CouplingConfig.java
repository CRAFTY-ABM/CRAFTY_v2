package newCoupler;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import de.cesr.crafty.core.cli.Config;

/** The single configuration file for PLUM coupling, selected by the main YAML. */
public record CouplingConfig(Path file, Path plumCalibrationPath, Path plumOutputPath,
		Path serviceCommodityMappingPath, boolean waitForPlumDone,
		CompetitionSettings competition, FeedbackSettings feedback) {
	private static final Set<String> OPTIONS = Set.of("plumCalibPath", "plumOutPutPath",
			"services_commodities_map", "wait_for_plum_done", "signal_mode", "gap_sensitivity",
			"mode", "plum_reference_file", "crafty_reference_file", "minimum_crafty_supply",
			"minimum_plum_quantity", "minimum_factor", "maximum_factor");
	private static final Set<String> OLD_MAIN_OPTIONS = Set.of("plumCalibPath", "plumOutPutPath",
			"services_commodities_map", "wait_for_plum_done", "plum_calibration_path",
			"plum_output_path", "service_commodity_mapping_path");

	public static CouplingConfig load(String mainConfigPath, String couplingConfigPath) {
		if (mainConfigPath == null || mainConfigPath.isBlank()) {
			throw new IllegalArgumentException("A main CRAFTY config file is required for coupling");
		}
		Path main = Path.of(mainConfigPath).toAbsolutePath().normalize();
		if (couplingConfigPath == null || couplingConfigPath.isBlank()) {
			throw new IllegalArgumentException("Set coupling_config_path in " + main);
		}
		Map<?, ?> mainValues = yamlMap(main);
		for (String oldKey : OLD_MAIN_OPTIONS) {
			if (mainValues.containsKey(oldKey)) {
				throw new IllegalArgumentException("Move " + oldKey + " from " + main
						+ " into the coupling YAML selected by coupling_config_path");
			}
		}
		Path file = resolve(main.getParent(), couplingConfigPath);
		Map<?, ?> values = yamlMap(file);
		for (Object key : values.keySet()) {
			if (!OPTIONS.contains(String.valueOf(key))) {
				throw new IllegalArgumentException("Unknown coupling option " + key + " in " + file);
			}
		}
		Path calibration = requiredPath(file, values, "plumCalibPath");
		Path output = requiredPath(file, values, "plumOutPutPath");
		Path mapping = requiredPath(file, values, "services_commodities_map");
		boolean wait = requiredBool(values, "wait_for_plum_done", file);
		String signal = string(values, "signal_mode", "production_gap");
		CompetitionSettings.SignalMode signalMode = switch (signal) {
			case "production_gap" -> CompetitionSettings.SignalMode.PRODUCTION_GAP;
			case "country_price" -> CompetitionSettings.SignalMode.COUNTRY_PRICE;
			case "country_price_gap" -> CompetitionSettings.SignalMode.COUNTRY_PRICE_GAP;
			default -> throw new IllegalArgumentException("Unknown signal_mode " + signal + " in " + file);
		};
		CompetitionSettings competition = new CompetitionSettings(number(values, "gap_sensitivity", 1.0), signalMode);
		String modeText = string(values, "mode", "fixed_baseline");
		FeedbackSettings.Mode mode = switch (modeText) {
			case "fixed_baseline" -> FeedbackSettings.Mode.FIXED_BASELINE;
			case "dynamic" -> FeedbackSettings.Mode.DYNAMIC;
			default -> throw new IllegalArgumentException("Unknown feedback mode " + modeText + " in " + file);
		};
		Path plumReference = optionalPath(file, values.get("plum_reference_file"));
		Path craftyReference = optionalPath(file, values.get("crafty_reference_file"));
		if (mode == FeedbackSettings.Mode.DYNAMIC && (plumReference == null || craftyReference == null)) {
			throw new IllegalArgumentException("Dynamic coupling requires both reference files in " + file);
		}
		ServiceFactorCalibration.Thresholds thresholds = new ServiceFactorCalibration.Thresholds(
				number(values, "minimum_crafty_supply", 1e-8),
				number(values, "minimum_plum_quantity", 1e-8),
				number(values, "minimum_factor", 1e-6),
				number(values, "maximum_factor", 1e6));
		return new CouplingConfig(file, calibration, output, mapping, wait,
				competition, new FeedbackSettings(mode, plumReference, craftyReference, thresholds));
	}

	public void apply(Config config) {
		config.plum_calibration_path = plumCalibrationPath.toString();
		config.plum_output_path = plumOutputPath.toString();
		config.service_commodity_mapping_path = serviceCommodityMappingPath.toString();
		config.wait_for_plum_done = waitForPlumDone;
	}

	private static Map<?, ?> yamlMap(Path path) {
		if (!Files.isRegularFile(path)) throw new IllegalArgumentException("Configuration file is missing: " + path);
		try (Reader reader = Files.newBufferedReader(path)) {
			Object parsed = new Yaml(new SafeConstructor(new LoaderOptions())).load(reader);
			if (!(parsed instanceof Map<?, ?> values)) {
				throw new IllegalArgumentException("Expected YAML map in " + path);
			}
			return values;
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot read configuration " + path, e);
		}
	}

	private static Path requiredPath(Path file, Map<?, ?> values, String key) {
		Path path = optionalPath(file, values.get(key));
		if (path == null) throw new IllegalArgumentException("Missing " + key + " in " + file);
		return path;
	}

	private static Path optionalPath(Path file, Object value) {
		if (value == null || String.valueOf(value).isBlank()) return null;
		return resolve(file.getParent(), String.valueOf(value));
	}

	private static Path resolve(Path parent, String value) {
		Path path = Path.of(value);
		return (path.isAbsolute() ? path : parent.resolve(path)).toAbsolutePath().normalize();
	}

	private static String string(Map<?, ?> values, String key, String fallback) {
		Object value = values.get(key);
		return value == null ? fallback : String.valueOf(value).trim();
	}

	private static double number(Map<?, ?> values, String key, double fallback) {
		Object value = values.get(key);
		if (value == null) return fallback;
		try {
			return value instanceof Number number ? number.doubleValue() : Double.parseDouble(String.valueOf(value));
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("Invalid " + key + " in coupling config", e);
		}
	}

	private static boolean requiredBool(Map<?, ?> values, String key, Path file) {
		Object value = values.get(key);
		if (value == null) throw new IllegalArgumentException("Missing " + key + " in " + file);
		if (value instanceof Boolean bool) return bool;
		throw new IllegalArgumentException("Expected true or false for " + key + " in " + file);
	}
}
