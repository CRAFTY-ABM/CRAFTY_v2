package newCoupler;

import java.io.File;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.cli.CustomLogger;
import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.core.utils.file.PathTools;

public class Crafty_To_Plum_Mapper {

	private static final CustomLogger LOGGER = new CustomLogger(Crafty_To_Plum_Mapper.class);

	// Solver tuning:
	// - increase ALPHA_TEMPORAL for smoother year-to-year commodity trajectories
	// - increase BETA_BASELINE for stronger pull toward baseline in ambiguous cases
	private static final double ALPHA_TEMPORAL = 10.0;
	private static final double BETA_BASELINE = 5.0;
	private static final int MAX_ITERS = 4000;
	private static final double TOL = 1e-8;

	Mapper mapper;
	Plum_Listener pl;
	CraftyListener cl;

	// kept same output containers
	Map<String, Map<String, Double>> comoSupply = new HashMap<>(); // <country,commodity,supply>
	Map<String, Map<String, Double>> InitialComoSupply = new HashMap<>(); // <country,commodity,supply>
	
	Map<String, Double> woodSupply = new HashMap<>(); // <country,supply>

	public Crafty_To_Plum_Mapper(Mapper mapper) {
		this.mapper = mapper;
		this.pl = mapper.plum_listner;
		this.cl = mapper.crafty_listner;
	}

	void setup() {

		supplyComoByCountry();
		step();
	}

	void step() {
		LOGGER.info("Step");
		int year = Timestep.getCurrentYear();
		Path outputDir = Paths.get(ConfigLoader.config.plum_output_path, "crafty", String.valueOf(year));
		try {
			Files.deleteIfExists(outputDir.resolve("done"));
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot clear CRAFTY done marker for year " + year, e);
		}
		supplyComoByCountry();
        validateComoSupply();
		exportProductionCSV(year);
		exportWoodCSV(year);
		try {
			if (!Files.isRegularFile(outputDir.resolve("production.csv"))
					|| !Files.isRegularFile(outputDir.resolve("wood_harvest.csv"))) {
				throw new IllegalStateException("CRAFTY outputs are missing for year " + year);
			}
			Files.write(outputDir.resolve("done"), new byte[0]);
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot publish CRAFTY done marker for year " + year, e);
		}
	}

	/**
	 * Replace inverse-based reconstruction by a constrained nonnegative fit:
	 *
	 * min_x ||M x - y||^2 + alpha ||x - x_prev||^2 + beta ||x - x_base||^2 s.t. x
	 * >= 0
	 *
	 * Inputs kept from the existing structure: - M =
	 * Plum_To_Crafty_Mapper.matrixByCountry.get(country) - y =
	 * anchored PLUM-equivalent service quantities from CraftyListener (already
	 * converted once using the selected factor) - xPrev= previous comoSupply
	 * estimate - xBase= pl.comoLeftDemandsByCountry (or current PLUM quantity if
	 * needed)
	 */
	private void supplyComoByCountry() {
		// previous solution is the temporal prior
		Map<String, Map<String, Double>> previousSupply = deepCopy(comoSupply);

		comoSupply.clear();
		woodSupply.clear();

		mapper.countryLongToShortName.keySet().forEach(country -> {

			Map<String, Map<String, Double>> M = Plum_To_Crafty_Mapper.matrixByCountry.getOrDefault(country,
					Collections.emptyMap());
			Map<String, Double> y = cl.factoredServiceSupplyBycountry.getOrDefault(country, Collections.emptyMap());
			Map<String, Double> baseline = pl.comoDemandsByCountry.getOrDefault(country, Collections.emptyMap());

			// Use previous estimated supply if available, otherwise current PLUM
			// quantities, otherwise baseline
			Map<String, Double> prior = previousSupply.get(country);
			if (prior == null || prior.isEmpty()) {
				prior = pl.comoDemandsByCountry.getOrDefault(country, baseline);
			}

			Map<String, Double> solved = ConstrainedCommodityEstimator.solveCountry(M, y, prior, baseline,
					cl.anchoredZeroEvidenceByCountry.getOrDefault(country, java.util.Set.of()),
					ALPHA_TEMPORAL, BETA_BASELINE, MAX_ITERS, TOL);

			// keep all solved values
			comoSupply.put(country, new HashMap<>(solved));

			// preserve baseline-only commodities not touched by the matrix
			baseline.forEach((como, value) -> comoSupply.get(country).putIfAbsent(como, Math.max(0.0, value)));

			// final nonnegativity clamp
			comoSupply.get(country).replaceAll((como, value) -> Math.max(0.0, value));
		});
	}

	private void validateComoSupply() {
		if (!comoSupply.keySet().equals(mapper.countryLongToShortName.keySet())) {
			throw new IllegalStateException("CRAFTY feedback countries do not match the coupled countries");
		}
		for (String country : mapper.countryLongToShortName.keySet()) {
			Map<String, Double> baseline = pl.comoDemandsByCountry.get(country);
			Map<String, Double> feedback = comoSupply.get(country);
			if (baseline == null || feedback == null || !feedback.keySet().containsAll(baseline.keySet())
					|| !feedback.containsKey("wood")) {
				throw new IllegalStateException("CRAFTY feedback is missing PLUM comos for " + country);
			}
			feedback.forEach((como, quantity) -> {
				if (quantity == null || !Double.isFinite(quantity) || quantity < 0.0) {
					throw new IllegalStateException("Invalid CRAFTY feedback for " + country + "/" + como);
				}
			});
		}
	}
	private void exportProductionCSV(int year) {
		Map<String, List<String>> dataInput = new LinkedHashMap<>();
		dataInput.put("Country", new ArrayList<>());
		dataInput.put("Crop", new ArrayList<>());
		dataInput.put("Production", new ArrayList<>());
		dataInput.put("NetImportsExpected", new ArrayList<>());
		dataInput.put("MonogastricFeed", new ArrayList<>());
		dataInput.put("RuminantFeed", new ArrayList<>());
        dataInput.put("FishFeed", new ArrayList<>());

		woodSupply.clear();

		comoSupply.forEach((country, hash) -> {
			hash.forEach((como, supply) -> {
				if (!"wood".equals(como)) {
					double target = requiredUseTarget(country, como);
					// PLUM convention: positive net imports fill a shortfall; negative values are exports.
					double imp = target - supply;

					dataInput.get("NetImportsExpected").add(String.valueOf(imp));
					dataInput.get("Country").add(country);
					dataInput.get("Crop").add(como);
					dataInput.get("Production").add(String.valueOf(supply));

					double monoFactor = pl.monFactor.getOrDefault(country, Collections.emptyMap()).getOrDefault(como,
							0.0);

					double rumFactor = pl.rumFactor.getOrDefault(country, Collections.emptyMap()).getOrDefault(como,
							0.0);

					double mono = target * monoFactor;
					double rum = target * rumFactor;

					// keep your same style, but with safer renormalization if feed exceeds total
					double total = target;
					if (mono + rum > total && (mono + rum) > 0.0) {
						double scale = total / (mono + rum);
						mono *= scale;
						rum *= scale;
					}

					dataInput.get("MonogastricFeed").add(String.valueOf(mono));
					dataInput.get("RuminantFeed").add(String.valueOf(rum));
                    // The baseline domestic output has no fish-feed field; PLUM requires this column.
                    dataInput.get("FishFeed").add("0.0");

				} else {
					woodSupply.put(country, supply);
				}
			});
		});

		String dir = PathTools.makeDirectory(ConfigLoader.config.plum_output_path + File.separator + "crafty");
		dir = PathTools.makeDirectory(dir + File.separator + year);
		writeCsv(dataInput, Paths.get(dir + File.separator + "production.csv"));
	}

	private void exportWoodCSV(int year) {
		Map<String, List<String>> dataInput = new LinkedHashMap<>();
		dataInput.put("Country", new ArrayList<>());
		dataInput.put("Harvest", new ArrayList<>());
		dataInput.put("NetImportsExpected", new ArrayList<>());

		woodSupply.forEach((country, supply) -> {
            if (!Double.isFinite(supply) || supply < 0.0) {
                throw new IllegalArgumentException("Invalid PLUM-equivalent wood supply for " + country + ": " + supply);
            }
            Double baselineHarvest = pl.baselineWoodHarvestByCountry.get(country);
            Double baselineAvailability = pl.baselineWoodAvailabilityByCountry.get(country);
            if (baselineHarvest == null || baselineAvailability == null || !Double.isFinite(baselineHarvest)
                    || !Double.isFinite(baselineAvailability) || baselineHarvest < 0 || baselineAvailability <= 0) {
                throw new IllegalArgumentException("Invalid baseline wood harvest or availability for " + country);
            }
            // The mapped wood quantity is availability. Recover harvest with the fixed
            // baseline production share, then let current PLUM demand set trade.
            double harvest = supply * baselineHarvest / baselineAvailability;
            double netImports = requiredUseTarget(country, "wood") - harvest;
            if (!Double.isFinite(harvest) || !Double.isFinite(netImports)) {
                throw new IllegalArgumentException("Invalid CRAFTY wood feedback for " + country);
            }
            dataInput.get("Country").add(country);
            dataInput.get("Harvest").add(String.valueOf(harvest));
            dataInput.get("NetImportsExpected").add(String.valueOf(netImports));
        });

		writeCsv(dataInput, Paths.get(ConfigLoader.config.plum_output_path
				+ PathTools.asFolder("crafty") + year + File.separator + "wood_harvest.csv"));
	}

	private double requiredUseTarget(String country, String como) {
		Double target = pl.comoUseTargetsByCountry.getOrDefault(country, Collections.emptyMap()).get(como);
		if (target == null || !Double.isFinite(target) || target < 0.0) {
			throw new IllegalStateException("Missing or invalid PLUM use target for " + country + "/" + como);
		}
		return target;
	}

	private static void writeCsv(Map<String, List<String>> columns, Path output) {
		List<String> headers = new ArrayList<>(columns.keySet());
		int rows = columns.values().iterator().next().size();
		if (columns.values().stream().anyMatch(values -> values.size() != rows)) {
			throw new IllegalStateException("Unequal CSV column lengths for " + output);
		}
		try (BufferedWriter writer = Files.newBufferedWriter(output)) {
			writer.write(String.join(",", headers));
			writer.newLine();
			for (int row = 0; row < rows; row++) {
				for (int column = 0; column < headers.size(); column++) {
					if (column > 0) writer.write(',');
					writer.write(columns.get(headers.get(column)).get(row));
				}
				writer.newLine();
			}
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot write CRAFTY output " + output, e);
		}
	}

	private static Map<String, Map<String, Double>> deepCopy(Map<String, Map<String, Double>> in) {
		Map<String, Map<String, Double>> out = new HashMap<>();
		if (in == null) {
			return out;
		}
		in.forEach((k, v) -> out.put(k, v == null ? new HashMap<>() : new HashMap<>(v)));
		return out;
	}
}
