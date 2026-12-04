package newCoupler;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;
import de.cesr.crafty.core.updaters.RegionsModelRunnerUpdater;
import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.core.utils.file.CsvTools;
import de.cesr.crafty.core.utils.file.PathTools;
import de.cesr.crafty.core.utils.general.DeterministicAggregation;

public class CraftyListener {
	Mapper mapper;
	Map<String, Map<String, Double>> serviceSupplyBycountry = new ConcurrentHashMap<>();
	Map<String, Map<String, Double>> factoredServiceSupplyBycountry = new ConcurrentHashMap<>();
	Map<String, Set<String>> anchoredZeroEvidenceByCountry = new HashMap<>();
	Map<String, Map<String, Double>> initialServiceDemandsByCountry = new HashMap<>();
	Map<String, Map<String, Double>> factors = new HashMap<>();
	ServiceFactorCalibration factorCalibration;
	ServiceReferenceTrajectories references;
	FeedbackSettings feedbackSettings;
	Map<String, List<Double>> factoredSuppListener = new LinkedHashMap<>();
	Map<String, List<String>> factorsListener = new LinkedHashMap<>();
	List<List<String>> feedbackRows = new ArrayList<>();

	private static final List<String> FEEDBACK_HEADERS = List.of("Year", "CRAFTYSimulationYear", "Country", "Service",
			"ReferenceMode", "PLUMReferenceQuantity", "CRAFTYReferenceSupply", "CRAFTYActualSupply",
			"CRAFTYDeviation", "SelectedFactor", "FactorSource", "PLUMEquivalentProduction",
			"ClampedToZero");

	public CraftyListener(Mapper mapper) {
		this.mapper = mapper;
	}

	void setup() {
		feedbackSettings = mapper.couplingConfig == null
				? FeedbackSettings.defaults() : mapper.couplingConfig.feedback();
		validateReferencePaths();
		getInitialServiceDemands();
		computeSupplyFactors();
		references = ServiceReferenceTrajectories.load(feedbackSettings, initialServiceDemandsByCountry,
				serviceSupplyBycountry, Timestep.getStartYear(), Timestep.getEndtYear() + 1);
		exportBaselineServiceCalibration();
		feedbackRows.clear();
		getFactoredSupply(Timestep.getStartYear(), Timestep.getStartYear());
		String dir = PathTools.makeDirectory(ConfigLoader.config.output_folder_name + File.separator + "plum");
		CsvTools.writeCSVfileString(factorsListener, Paths.get(dir, "factorsCountries.csv"));
	}

	private void validateReferencePaths() {
		if (feedbackSettings.mode() != FeedbackSettings.Mode.DYNAMIC) return;
		if (feedbackSettings.plumReferenceFile() == null || feedbackSettings.craftyReferenceFile() == null) {
			throw new IllegalArgumentException("Dynamic coupling requires independent PLUM and CRAFTY reference files");
		}
		List<Path> coupledDirectories = new ArrayList<>();
		if (ConfigLoader.config.output_folder_name != null && !ConfigLoader.config.output_folder_name.isBlank()) {
			coupledDirectories.add(Paths.get(ConfigLoader.config.output_folder_name).toAbsolutePath().normalize());
		}
		if (ConfigLoader.config.plum_output_path != null && !ConfigLoader.config.plum_output_path.isBlank()) {
			coupledDirectories.add(Paths.get(ConfigLoader.config.plum_output_path).toAbsolutePath().normalize());
		}
		for (Path reference : List.of(feedbackSettings.plumReferenceFile(), feedbackSettings.craftyReferenceFile())) {
			for (Path coupledDirectory : coupledDirectories) {
				if (reference.startsWith(coupledDirectory)) {
					throw new IllegalArgumentException("Independent reference file is inside a coupled output directory: "
							+ reference);
				}
			}
		}
	}

	void step() {
		// Ownership can change during give-up, takeover, and competition after SupplyUpdater ran.
		// Refresh the cell production vector before sending the final country supply to PLUM.
		DeterministicAggregation.cellsInStableOrder(CellsLoader.hashCell.values())
				.forEach(cell -> cell.calculateCurrentProductivity());
		servicesSupplyBycountry();
		getFactoredSupply(Timestep.getCurrentYear(), Timestep.getCurrentYear() - 1);
		exportCSVs();
	}

	private void getFactoredSupply(int year, int craftySimulationYear) {
		factoredServiceSupplyBycountry.clear();
		anchoredZeroEvidenceByCountry.clear();
		Map<String, Double> totals = new HashMap<>();
		for (String country : new TreeSet<>(initialServiceDemandsByCountry.keySet())) {
			Map<String, Double> estimates = new HashMap<>();
			Set<String> observedZeroServices = new HashSet<>();
			for (String service : new TreeSet<>(initialServiceDemandsByCountry.get(country).keySet())) {
				double actual = serviceSupplyBycountry.getOrDefault(country, Map.of()).getOrDefault(service, 0.0);
				ServiceReferenceTrajectories.Point reference = references.at(year, country, service);
				ServiceFactorCalibration.Entry factor = factorCalibration.entriesByCountry.get(country).get(service);
				AnchoredServiceFeedback.Result result = AnchoredServiceFeedback.calculate(year, country, service,
						reference, actual, factor);
				estimates.put(service, result.plumEquivalent());
				if (result.plumEquivalent() == 0.0 && Math.abs(result.craftyDeviation()) > 1e-12) {
					observedZeroServices.add(service);
				}
				totals.merge(service, result.plumEquivalent(), Double::sum);
				feedbackRows.add(List.of(String.valueOf(year), String.valueOf(craftySimulationYear), country,
						service, references.mode().name(),
						String.valueOf(reference.plumQuantity()), String.valueOf(reference.craftySupply()),
						String.valueOf(actual), String.valueOf(result.craftyDeviation()),
						factor.available() ? String.valueOf(factor.selectedFactor()) : "",
						factor.factorSource(), String.valueOf(result.plumEquivalent()),
						String.valueOf(result.clamped())));
			}
			factoredServiceSupplyBycountry.put(country, estimates);
			anchoredZeroEvidenceByCountry.put(country, observedZeroServices);
		}
		factoredSuppListener.computeIfAbsent("Year", ignored -> new ArrayList<>()).add((double) year);
		for (String service : new TreeSet<>(totals.keySet())) {
			factoredSuppListener.computeIfAbsent(service, ignored -> new ArrayList<>()).add(totals.get(service));
		}
		String dir = PathTools.makeDirectory(ConfigLoader.config.output_folder_name + File.separator + "plum");
		CouplingDiagnostics.write(Paths.get(dir, "anchoredServiceFeedback.csv"), FEEDBACK_HEADERS, feedbackRows);
	}

	private void computeSupplyFactors() {
		RegionsModelRunnerUpdater.regionsModelRunner.values().forEach(runner -> runner.regionalSupply());
		servicesSupplyBycountry();
		factorCalibration = ServiceFactorCalibration.calculate(initialServiceDemandsByCountry,
				serviceSupplyBycountry, feedbackSettings.thresholds());
		factors.clear();
		factors.putAll(factorCalibration.effectiveFactorsByCountry);
		factorsListener.clear();
		factorsListener.put("Country", new ArrayList<>());
		TreeSet<String> services = new TreeSet<>();
		initialServiceDemandsByCountry.values().forEach(values -> services.addAll(values.keySet()));
		services.forEach(service -> factorsListener.put(service, new ArrayList<>()));
		for (String country : new TreeSet<>(initialServiceDemandsByCountry.keySet())) {
			factorsListener.get("Country").add(country);
			for (String service : services) {
				factorsListener.get(service).add(String.valueOf(factors.get(country).getOrDefault(service, 0.0)));
			}
		}
	}

	private void getInitialServiceDemands() {
		initialServiceDemandsByCountry.clear();
		Plum_To_Crafty_Mapper.matrixByCountry.forEach((country, matrix) ->
				initialServiceDemandsByCountry.put(country, Plum_To_Crafty_Mapper.mapCountryQuantities(
						matrix, mapper.plum_listner.comoDemandsByCountry.getOrDefault(country, Map.of()))));
	}

	private void exportBaselineServiceCalibration() {
		String dir = PathTools.makeDirectory(ConfigLoader.config.output_folder_name + File.separator + "plum");
		writeBaselineServiceCalibration(Paths.get(dir, "baselineServiceCalibration.csv"), Timestep.getStartYear(),
				initialServiceDemandsByCountry, serviceSupplyBycountry, factorCalibration);
	}

	static void writeBaselineServiceCalibration(Path file, int baselineYear,
			Map<String, Map<String, Double>> baselineByCountry,
			Map<String, Map<String, Double>> rawByCountry,
			ServiceFactorCalibration calibration) {
		List<String> headers = List.of("BaselineYear", "Country", "Service", "MappedBaselineServiceQuantity",
				"CRAFTYRawInitialSupply", "CountryFactor", "ServiceReferenceFactor", "ScalingFactor",
				"AnchoredInitialPLUMQuantity", "FactorSource", "DonorCount", "ReliabilityReason", "Warning");
		List<List<String>> rows = new ArrayList<>();
		for (String country : new TreeSet<>(baselineByCountry.keySet())) {
			for (String service : new TreeSet<>(baselineByCountry.get(country).keySet())) {
				double baseline = baselineByCountry.get(country).get(service);
				double raw = rawByCountry.getOrDefault(country, Map.of()).getOrDefault(service, 0.0);
				ServiceFactorCalibration.Entry entry = calibration.entriesByCountry.get(country).get(service);
				rows.add(List.of(String.valueOf(baselineYear), country, service,
						String.valueOf(baseline), String.valueOf(raw),
						entry.localFactor() > 0 ? String.valueOf(entry.localFactor()) : "",
						entry.referenceFactor() > 0 ? String.valueOf(entry.referenceFactor()) : "",
						entry.available() ? String.valueOf(entry.selectedFactor()) : "",
						String.valueOf(baseline), entry.factorSource(), String.valueOf(entry.donorCount()),
						entry.reliabilityReason(), entry.factorSource().equals("LOCAL") ? ""
								: entry.available() ? "LOCAL_FACTOR_UNRELIABLE_USING_DONOR_REFERENCE"
								: "NO_VALID_SERVICE_DONOR"));
			}
		}
		CouplingDiagnostics.write(file, headers, rows);
	}

	private void servicesSupplyBycountry() {
		serviceSupplyBycountry.clear();
		mapper.countryShortToLongName.forEach((shortName, country) ->
				serviceSupplyBycountry.put(country, new HashMap<>()));
		DeterministicAggregation.cellsInStableOrder(CellsLoader.hashCell.values()).forEach(cell -> {
			String country = mapper.countryShortToLongName.get(cell.getCurrentRegion());
			if (country == null) return;
			for (int index = 0; index < ServiceSet.getServicesList().size(); index++) {
				serviceSupplyBycountry.get(country).merge(ServiceSet.getServicesList().get(index),
						cell.getCurrentProd()[index], Double::sum);
			}
		});
	}

	private void exportCSVs() {
		String dir = PathTools.makeDirectory(ConfigLoader.config.output_folder_name + File.separator + "plum");
		CsvTools.writeCSVfile(factoredSuppListener, Paths.get(dir, "factoredSupply.csv"));
		CsvTools.writeCSVfile(Plum_To_Crafty_Mapper.serviceDMListener, Paths.get(dir, "serviceDemands.csv"));
	}
}
