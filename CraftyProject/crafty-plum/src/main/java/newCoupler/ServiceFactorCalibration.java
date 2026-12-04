package newCoupler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Fixed CRAFTY-supply units per PLUM unit, with a robust same-service reference. */
final class ServiceFactorCalibration {
	record Thresholds(double minimumCraftySupply, double minimumPlumQuantity,
			double minimumFactor, double maximumFactor) {
		Thresholds {
			if (!Double.isFinite(minimumCraftySupply) || minimumCraftySupply < 0
					|| !Double.isFinite(minimumPlumQuantity) || minimumPlumQuantity < 0
					|| !Double.isFinite(minimumFactor) || minimumFactor <= 0
					|| !Double.isFinite(maximumFactor) || maximumFactor < minimumFactor) {
				throw new IllegalArgumentException("Invalid CRAFTY/PLUM factor reliability thresholds");
			}
		}
	}

	record Entry(double localFactor, double referenceFactor, double selectedFactor, int donorCount,
			String factorSource, String reliabilityReason) {
		boolean available() {
			return Double.isFinite(selectedFactor) && selectedFactor > 0;
		}
	}

	final Map<String, Map<String, Entry>> entriesByCountry = new HashMap<>();
	final Map<String, Map<String, Double>> effectiveFactorsByCountry = new HashMap<>();

	private ServiceFactorCalibration() {
	}

	static ServiceFactorCalibration calculate(Map<String, Map<String, Double>> plumBaseline,
			Map<String, Map<String, Double>> craftyBaseline, Thresholds thresholds) {
		Map<String, List<Double>> donorRatios = new HashMap<>();
		plumBaseline.forEach((country, services) -> services.forEach((service, plum) -> {
			double crafty = craftyBaseline.getOrDefault(country, Map.of()).getOrDefault(service, 0.0);
			String reason = reason(plum, crafty, thresholds);
			if ("RELIABLE_LOCAL".equals(reason)) {
				donorRatios.computeIfAbsent(service, ignored -> new ArrayList<>()).add(crafty / plum);
			}
		}));
		Map<String, Double> referenceFactors = new HashMap<>();
		donorRatios.forEach((service, ratios) -> {
			Collections.sort(ratios);
			int n = ratios.size();
			referenceFactors.put(service, n % 2 == 1 ? ratios.get(n / 2)
					: (ratios.get(n / 2 - 1) / 2.0 + ratios.get(n / 2) / 2.0));
		});

		ServiceFactorCalibration result = new ServiceFactorCalibration();
		for (String country : new TreeSet<>(plumBaseline.keySet())) {
			Map<String, Entry> entries = new HashMap<>();
			Map<String, Double> selected = new HashMap<>();
			for (String service : new TreeSet<>(plumBaseline.get(country).keySet())) {
				double plum = plumBaseline.get(country).get(service);
				double crafty = craftyBaseline.getOrDefault(country, Map.of()).getOrDefault(service, 0.0);
				String reason = reason(plum, crafty, thresholds);
				double local = plum > 0 && crafty > 0 && Double.isFinite(crafty / plum) ? crafty / plum : 0.0;
				double reference = referenceFactors.getOrDefault(service, 0.0);
				int donors = donorRatios.getOrDefault(service, List.of()).size();
				boolean localReliable = "RELIABLE_LOCAL".equals(reason);
				double factor = localReliable ? local : reference;
				String source = localReliable ? "LOCAL" : donors > 0 ? "DONOR_REFERENCE" : "UNAVAILABLE";
				Entry entry = new Entry(local, reference, factor, donors, source, reason);
				entries.put(service, entry);
				selected.put(service, factor);
			}
			result.entriesByCountry.put(country, entries);
			result.effectiveFactorsByCountry.put(country, selected);
		}
		return result;
	}

	private static String reason(double plum, double crafty, Thresholds thresholds) {
		if (!Double.isFinite(plum) || !Double.isFinite(crafty) || plum < 0 || crafty < 0) {
			throw new IllegalArgumentException("Invalid PLUM/CRAFTY baseline pair: PLUM=" + plum + ", CRAFTY=" + crafty);
		}
		if (plum == 0 && crafty == 0) return "BOTH_ZERO";
		if (plum == 0) return "ZERO_PLUM_BASELINE";
		if (crafty == 0) return "ZERO_CRAFTY_SUPPLY";
		if (plum < thresholds.minimumPlumQuantity()) return "PLUM_BELOW_MINIMUM";
		if (crafty < thresholds.minimumCraftySupply()) return "CRAFTY_BELOW_MINIMUM";
		double ratio = crafty / plum;
		if (!Double.isFinite(ratio) || ratio < thresholds.minimumFactor()
				|| ratio > thresholds.maximumFactor()) return "FACTOR_OUTSIDE_RANGE";
		return "RELIABLE_LOCAL";
	}
}
