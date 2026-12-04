package newCoupler;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.crafty.Service;
import de.cesr.crafty.core.dataLoader.serivces.ServiceDemandLoader;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;
import de.cesr.crafty.core.updaters.RegionsModelRunnerUpdater;
import de.cesr.crafty.core.updaters.Timestep;

/** Align input-only service demand with initial CRAFTY supply without changing input files. */
final class InputServiceDemandCalibration {
	private static final List<String> HEADERS = List.of("Region", "Service", "BaselineYear",
			"InputDemand", "InitialSupply", "CalibratedDemand", "Method", "ScaleFactor");

	private InputServiceDemandCalibration() {}

	static void apply(Path plumDirectory) {
		if (!ConfigLoader.config.initial_demand_supply_equilibrium) return;
		Set<String> mapped = new HashSet<>();
		Plum_To_Crafty_Mapper.matrixByCountry.values().forEach(country -> mapped.addAll(country.keySet()));
		List<List<String>> rows = new ArrayList<>();
		int startYear = Timestep.getStartYear();
		for (String regionName : new java.util.TreeSet<>(RegionsModelRunnerUpdater.regionsModelRunner.keySet())) {
			var runner = RegionsModelRunnerUpdater.regionsModelRunner.get(regionName);
			for (String serviceName : ServiceSet.getServicesList()) {
				if (mapped.contains(serviceName)) continue;
				Service service = runner.R.getServicesHash().get(serviceName);
				Double supply = runner.getRegionalSupply().get(serviceName);
				if (supply == null) throw new IllegalStateException("Missing initial supply for "
						+ regionName + "/" + serviceName);
				Calibration calibration = calculate(service.getDemands(), startYear, supply);
				calibration.demands().forEach(service.getDemands()::put);
				rows.add(List.of(regionName, serviceName, String.valueOf(startYear),
						String.valueOf(calibration.inputBaseline()), String.valueOf(supply),
						String.valueOf(calibration.demands().get(startYear)), calibration.method(),
						calibration.scaleFactor() == null ? "" : String.valueOf(calibration.scaleFactor())));
			}
		}
		// Rebuild world demand from the calibrated regional trajectories.
		ServiceSet.worldService.values().forEach(service -> service.getWeights().clear());
		ServiceDemandLoader.aggregateRegionalToWorldServiceDemand();
		CouplingDiagnostics.write(plumDirectory.resolve("inputServiceDemandCalibration.csv"), HEADERS, rows);
	}

	record Calibration(double inputBaseline, String method, Double scaleFactor, Map<Integer, Double> demands) {}

	static Calibration calculate(Map<Integer, Double> input, int startYear, double initialSupply) {
		Double baseline = input.get(startYear);
		if (baseline == null || !Double.isFinite(baseline) || baseline < 0
				|| !Double.isFinite(initialSupply) || initialSupply < 0) {
			throw new IllegalArgumentException("Invalid initial CRAFTY demand or supply in " + startYear);
		}
		boolean proportional = baseline > 0 && initialSupply > 0;
		double factor = proportional ? initialSupply / baseline : 0.0;
		Map<Integer, Double> calibrated = new TreeMap<>();
		for (var entry : input.entrySet()) {
			double raw = entry.getValue();
			if (!Double.isFinite(raw) || raw < 0) {
				throw new IllegalArgumentException("Invalid CRAFTY input demand in " + entry.getKey());
			}
			double value = proportional ? raw * factor
					: baseline == 0 && initialSupply == 0 ? raw
					: Math.max(0.0, initialSupply + raw - baseline);
			if (!Double.isFinite(value)) throw new IllegalArgumentException("Invalid calibrated demand");
			calibrated.put(entry.getKey(), value);
		}
		String method = proportional ? "PROPORTIONAL" : baseline == 0 && initialSupply == 0
				? "BOTH_ZERO" : "ADDITIVE_ZERO_BASELINE";
		return new Calibration(baseline, method, proportional ? factor : null, Map.copyOf(calibrated));
	}
}
