package newCoupler;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.TreeSet;

import de.cesr.crafty.core.crafty.Aft;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.core.crafty.CompetitionUtilityProvider;
import de.cesr.crafty.core.crafty.Region;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;
import de.cesr.crafty.core.utils.general.DeterministicAggregation;

/**
 * Global service prices combined with country-level calibrated demand and
 * current supply.
 */
final class CountryServiceCompetition implements CompetitionUtilityProvider {
	record State(double plumDemand, double craftyDemand, double craftySupply, double priceIndex, double gap,
			double coefficient, String factorSource, boolean factorAvailable) {
	}

	private record Target(double plumDemand, double craftyDemand, String factorSource, boolean available) {
	}
	private record InputSignal(double demand, double weight, double gap, double coefficient) {
	}

	private final Map<String, String> countryByCode;
	private final double gapSensitivity;
	private final CompetitionSettings.SignalMode signalMode;
	private final List<String> services;
	private Map<String, Map<String, Target>> targets = Map.of();
	private Map<String, Double> prices = Map.of();
	private Map<String, Map<String, Double>> countryPrices = Map.of();
	private Set<String> mappedServices = Set.of();
	private volatile Map<String, Map<String, InputSignal>> inputSignals = Map.of();
	private volatile Map<String, Map<String, State>> states = Map.of();
	private volatile Map<String, Integer> activeCellCounts = Map.of();
	private int year;

	CountryServiceCompetition(Map<String, String> countryByCode, double gapSensitivity) {
		this(countryByCode, new CompetitionSettings(gapSensitivity));
	}

	CountryServiceCompetition(Map<String, String> countryByCode, CompetitionSettings settings) {
		this.countryByCode = Map.copyOf(countryByCode);
		this.gapSensitivity = settings.gapSensitivity();
		this.signalMode = settings.signalMode();
		this.services = List.copyOf(ServiceSet.getServicesList());
	}

	void setYearSignals(int year, Map<String, Map<String, Double>> plumDemandByCountry,
			Map<String, Double> servicePrices, ServiceFactorCalibration calibration) {
		setYearSignals(year, plumDemandByCountry, servicePrices, Map.of(), calibration);
	}

	void setYearSignals(int year, Map<String, Map<String, Double>> plumDemandByCountry,
			Map<String, Double> servicePrices, Map<String, Map<String, Double>> countryServicePrices,
			ServiceFactorCalibration calibration) {
		Set<String> mappedServices = new HashSet<>();
		plumDemandByCountry.values().forEach(countryDemand -> mappedServices.addAll(countryDemand.keySet()));
		Map<String, Map<String, Target>> next = new LinkedHashMap<>();
		for (String country : new TreeSet<>(plumDemandByCountry.keySet())) {
			Map<String, Target> values = new LinkedHashMap<>();
			for (String service : services) {
				if (!mappedServices.contains(service)) {
					values.put(service, new Target(0.0, 0.0, "UNMAPPED", false));
					continue;
				}
				Double plum = plumDemandByCountry.get(country).get(service);
				ServiceFactorCalibration.Entry factor = calibration.entriesByCountry.getOrDefault(country, Map.of())
						.get(service);
				if (plum == null || !Double.isFinite(plum) || plum < 0 || factor == null) {
					throw new IllegalArgumentException(
							"Missing or invalid PLUM demand/factor for " + country + "/" + service);
				}
				double crafty = factor.available() ? plum * factor.selectedFactor() : 0.0;
				if (!Double.isFinite(crafty)) {
					throw new IllegalArgumentException("Converted demand is invalid for " + country + "/" + service);
				}
				values.put(service, new Target(plum, crafty, factor.factorSource(), factor.available()));
			}
			next.put(country, Map.copyOf(values));
		}
		Map<String, Double> normalizedPrices = new HashMap<>();
		for (String service : services) {
			if (!mappedServices.contains(service)) {
				normalizedPrices.put(service, servicePrices.getOrDefault(service, 0.0));
				continue;
			}
			Double price = servicePrices.get(service);
			if (price == null || !Double.isFinite(price) || price < 0) {
				throw new IllegalArgumentException("Missing or invalid service price index for " + service);
			}
			normalizedPrices.put(service, price);
		}
		Map<String, Map<String, Double>> validatedCountryPrices = new HashMap<>();
		if (signalMode.usesCountryPrices()) {
			for (String country : next.keySet()) {
				Map<String, Double> provided = countryServicePrices.get(country);
				if (provided == null) throw new IllegalArgumentException("Missing country prices for " + country);
				Map<String, Double> values = new HashMap<>();
				for (String service : services) {
					if (!mappedServices.contains(service)) {
						values.put(service, 0.0);
						continue;
					}
					Double price = provided.get(service);
					if (price == null || !Double.isFinite(price) || price < 0) {
						throw new IllegalArgumentException("Missing or invalid country price for " + country + "/" + service);
					}
					values.put(service, price);
				}
				validatedCountryPrices.put(country, Map.copyOf(values));
			}
		}
		this.year = year;
		this.targets = Map.copyOf(next);
		this.prices = Map.copyOf(normalizedPrices);
		this.countryPrices = Map.copyOf(validatedCountryPrices);
		this.mappedServices = Set.copyOf(mappedServices);
		this.states = Map.of();
		this.inputSignals = Map.of();
		this.activeCellCounts = Map.of();
	}

	@Override
	public void refresh(Collection<Cell> cells) {
		if (targets.isEmpty())
			throw new IllegalStateException("Competition signals were not set for this year");
		Map<String, Map<String, Double>> supplies = new HashMap<>();
		Map<String, Map<String, Double>> regionalSupplies = new HashMap<>();
		Map<String, String> regionByCountry = new HashMap<>();
		Map<String, Integer> counts = new HashMap<>();
		for (String country : targets.keySet()) {
			supplies.put(country, new HashMap<>());
			counts.put(country, 0);
		}
		Collection<Cell> allCells = CellsLoader.regions.size() > 1 ? CellsLoader.hashCell.values() : cells;
		for (Cell cell : DeterministicAggregation.cellsInStableOrder(allCells)) {
			String region = regionForCell(cell);
			if (region != null) {
				String country = countryByCode.get(cell.getCurrentRegion());
				if (country != null) regionByCountry.put(country, region);
				Aft owner = cell.getOwner();
				if (owner != null && owner.isInteract()) {
					for (String service : services) {
						if (!mappedServices.contains(service)) {
							double amount = cell.productivity(owner, service);
							if (!Double.isFinite(amount) || amount < 0) {
								throw new IllegalStateException("Invalid CRAFTY supply for " + region + "/" + service);
							}
							regionalSupplies.computeIfAbsent(region, ignored -> new HashMap<>())
								.merge(service, amount, Double::sum);
						}
					}
				}
			}
			String country = countryByCode.get(cell.getCurrentRegion());
			if (country == null || !supplies.containsKey(country))
				continue;
			Aft owner = cell.getOwner();
			if (owner == null || !owner.isInteract())
				continue;
			counts.merge(country, 1, Integer::sum);
			for (String service : services) {
				double amount = cell.productivity(owner, service);
				if (!Double.isFinite(amount) || amount < 0) {
					throw new IllegalStateException("Invalid CRAFTY supply for " + country + "/" + service);
				}
				supplies.get(country).merge(service, amount, Double::sum);
			}
		}
		Map<String, Map<String, InputSignal>> nextInputSignals = new HashMap<>();
		for (Region region : CellsLoader.regions.values()) {
			Map<String, InputSignal> signals = new HashMap<>();
			for (String service : services) {
				if (mappedServices.contains(service)) continue;
				Double demand = region.getServicesHash().get(service).getDemands().get(year);
				Double weight = region.getServicesHash().get(service).getWeights().get(year);
				if (demand == null || weight == null || !Double.isFinite(demand)
						|| !Double.isFinite(weight) || demand < 0 || weight < 0) {
					throw new IllegalArgumentException("Missing or invalid CRAFTY input for "
							+ region.getName() + "/" + service + " in " + year);
				}
				double supply = regionalSupplies.getOrDefault(region.getName(), Map.of()).getOrDefault(service, 0.0);
				double gap = relativeGap(demand, supply);
				double utilityCoefficient = signalMode.usesGap()
						? coefficient(weight, gap, gapSensitivity) : weight;
				signals.put(service, new InputSignal(demand, weight, gap, utilityCoefficient));
			}
			nextInputSignals.put(region.getName(), Map.copyOf(signals));
		}
		Map<String, Map<String, State>> next = new HashMap<>();
		for (String country : targets.keySet()) {
			Map<String, State> countryStates = new HashMap<>();
			for (String service : services) {
				Target target = targets.get(country).get(service);
				double supply = supplies.get(country).getOrDefault(service, 0.0);
				if (!mappedServices.contains(service)) {
					String region = regionByCountry.getOrDefault(country, soleRegion());
					if (region == null || !nextInputSignals.containsKey(region)) {
						throw new IllegalStateException("No CRAFTY input region for " + country);
					}
					InputSignal signal = nextInputSignals.get(region).get(service);
					countryStates.put(service, new State(0.0, signal.demand(), supply, signal.weight(), signal.gap(),
							signal.coefficient(), "UNMAPPED", false));
					continue;
				}
				double price = signalMode.usesCountryPrices()
						? countryPrices.get(country).get(service) : prices.get(service);
				double gap = target.available ? relativeGap(target.craftyDemand, supply) : 0.0;
				double coefficient = signalMode.usesGap()
						? coefficient(price, gap, gapSensitivity) : price;
				countryStates.put(service, new State(target.plumDemand, target.craftyDemand, supply, price, gap,
						coefficient, target.factorSource, target.available));
			}
			next.put(country, Map.copyOf(countryStates));
		}
		activeCellCounts = Map.copyOf(counts);
		inputSignals = Map.copyOf(nextInputSignals);
		states = Map.copyOf(next);
	}

	private String soleRegion() {
		return CellsLoader.regions.size() == 1 ? CellsLoader.regions.keySet().iterator().next() : null;
	}

	private String regionForCell(Cell cell) {
		String sole = soleRegion();
		return sole != null ? sole : CellsLoader.regions.containsKey(cell.getCurrentRegion())
				? cell.getCurrentRegion() : null;
	}

	@Override
	public double utility(Cell cell, Aft aft) {
		if (aft == null || !aft.isInteract())
			return 0.0;
		if (states.isEmpty())
			throw new IllegalStateException("Competition utility was not refreshed");
		String country = countryByCode.get(cell.getCurrentRegion());
		Map<String, State> countryStates = country == null ? null : states.get(country);
		String region = regionForCell(cell);
		double utility = 0.0;
		for (String service : services) {
			double coefficient = mappedServices.contains(service)
					? countryStates == null ? prices.get(service) : countryStates.get(service).coefficient()
					: inputSignals.get(region).get(service).coefficient();
			utility += coefficient * cell.productivity(aft, service);
		}
		return utility;
	}

	/** Mapped services shown in the coupled competition diagnostics and maps. */
	List<String> mappedServices() {
		if (states.isEmpty()) throw new IllegalStateException("Competition utility was not refreshed");
		return services.stream().filter(service -> states.values().stream().anyMatch(country ->
				!"UNMAPPED".equals(country.get(service).factorSource()))).toList();
	}

	/** Country coefficient applied to a cell; absent outside the coupled countries. */
	double coefficientForCell(Cell cell, String service) {
		State state = stateForCell(cell, service);
		return state == null || "UNMAPPED".equals(state.factorSource()) ? Double.NaN : state.coefficient();
	}

	/** One service's contribution to the current owner's utility on this cell. */
	double ownerContributionForCell(Cell cell, String service) {
		Aft owner = cell.getOwner();
		if (owner == null || !owner.isInteract()) return Double.NaN;
		double coefficient = coefficientForCell(cell, service);
		return Double.isNaN(coefficient) ? Double.NaN : coefficient * cell.productivity(owner, service);
	}

	double ownerUtilityForCell(Cell cell) {
		Aft owner = cell.getOwner();
		String country = countryByCode.get(cell.getCurrentRegion());
		if (owner == null || !owner.isInteract() || country == null || !states.containsKey(country)) {
			return Double.NaN;
		}
		return utility(cell, owner);
	}

	private State stateForCell(Cell cell, String service) {
		if (states.isEmpty()) throw new IllegalStateException("Competition utility was not refreshed");
		String country = countryByCode.get(cell.getCurrentRegion());
		Map<String, State> countryStates = country == null ? null : states.get(country);
		return countryStates == null ? null : countryStates.get(service);
	}

	static double relativeGap(double demand, double supply) {
		if (!Double.isFinite(demand) || !Double.isFinite(supply) || demand < 0 || supply < 0) {
			throw new IllegalArgumentException("Demand and supply must be finite and nonnegative");
		}
		double scale = Math.max(demand, supply);
		return scale == 0 ? 0.0 : (demand - supply) / scale;
	}

	static double coefficient(double priceIndex, double gap, double sensitivity) {
		if (!Double.isFinite(priceIndex) || priceIndex < 0 || !Double.isFinite(gap) || gap < -1 || gap > 1) {
			throw new IllegalArgumentException("Invalid service competition signal");
		}
		return priceIndex * Math.exp(sensitivity * gap);
	}


	/**
	 * End-of-step utility of the current interacting owners. Service rows are
	 * additive contributions to the TOTAL row; EU means are weighted by active
	 * cell count rather than by country count.
	 */
	List<List<String>> averageOwnerUtilityRows() {
		if (states.isEmpty())
			throw new IllegalStateException("Competition utility was not refreshed");
		List<String> countries = new ArrayList<>(new TreeSet<>(states.keySet()));
		Map<String, Double> euSupply = new LinkedHashMap<>();
		Map<String, Double> euUtility = new LinkedHashMap<>();
		for (String service : services) {
			euSupply.put(service, 0.0);
			euUtility.put(service, 0.0);
		}
		int euCount = 0;
		for (String country : countries) {
			euCount += activeCellCounts.getOrDefault(country, 0);
			for (String service : services) {
				State state = states.get(country).get(service);
				euSupply.merge(service, state.craftySupply(), Double::sum);
				euUtility.merge(service, state.coefficient() * state.craftySupply(), Double::sum);
			}
		}

		List<List<String>> rows = new ArrayList<>();
		appendAverageRows(rows, "EU", euCount, euSupply, euUtility, null, null);
		for (String country : countries) {
			Map<String, Double> supply = new LinkedHashMap<>();
			Map<String, Double> utility = new LinkedHashMap<>();
			Map<String, Double> coefficients = new LinkedHashMap<>();
			Map<String, Double> priceIndices = new LinkedHashMap<>();
			for (String service : services) {
				State state = states.get(country).get(service);
				supply.put(service, state.craftySupply());
				utility.put(service, state.coefficient() * state.craftySupply());
				coefficients.put(service, state.coefficient());
				priceIndices.put(service, state.priceIndex());
			}
			appendAverageRows(rows, country, activeCellCounts.getOrDefault(country, 0),
					supply, utility, coefficients, priceIndices);
		}
		return rows;
	}

	private void appendAverageRows(List<List<String>> rows, String region, int count,
			Map<String, Double> supply, Map<String, Double> utility,
			Map<String, Double> coefficients, Map<String, Double> priceIndices) {
		double total = 0.0;
		for (String service : services) total += utility.get(service);
		if (!Double.isFinite(total))
			throw new IllegalStateException("Invalid owner utility for " + region);
		rows.add(List.of(String.valueOf(year), region, "TOTAL", String.valueOf(count),
				"", "", "", String.valueOf(total), mean(total, count)));
		for (String service : services) {
			double sum = utility.get(service);
			if (!Double.isFinite(sum))
				throw new IllegalStateException("Invalid owner utility for " + region + "/" + service);
			rows.add(List.of(String.valueOf(year), region, service, String.valueOf(count),
					mean(supply.get(service), count), priceIndices == null
						? signalMode.usesCountryPrices() ? "" : String.valueOf(prices.get(service))
							: String.valueOf(priceIndices.get(service)),
				coefficients == null ? "" : String.valueOf(coefficients.get(service)),
				String.valueOf(sum), mean(sum, count)));
		}
	}

	private static String mean(double sum, int count) {
		return count == 0 ? "" : String.valueOf(sum / count);
	}

	List<List<String>> diagnosticRows() {
		List<List<String>> rows = new ArrayList<>();
		for (String country : new TreeSet<>(states.keySet())) {
			for (String service : services) {
				State state = states.get(country).get(service);
				boolean mapped = !"UNMAPPED".equals(state.factorSource());
				rows.add(List.of(String.valueOf(year), country, service,
						mapped ? String.valueOf(state.plumDemand()) : "",
						state.factorAvailable() || !mapped ? String.valueOf(state.craftyDemand()) : "",
						String.valueOf(state.craftySupply()), String.valueOf(state.priceIndex()),
						state.factorAvailable() || !mapped ? String.valueOf(state.gap()) : "",
						String.valueOf(state.coefficient()),
						state.factorSource()));
			}
		}
		return rows;
	}
}
