package newCoupler;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.cli.CustomLogger;
import de.cesr.crafty.core.crafty.Competitiveness;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;
import de.cesr.crafty.core.updaters.RegionsModelRunnerUpdater;
import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.core.utils.file.CsvTools;
import de.cesr.crafty.core.utils.file.PathTools;
import de.cesr.crafty.core.utils.general.Utils;

public class Plum_To_Crafty_Mapper {
	private static final CustomLogger LOGGER = new CustomLogger(Plum_To_Crafty_Mapper.class);
	Mapper mapper;
	Plum_Listener pl;
	static Map<String, Map<String, Map<String, Double>>> matrixByCountry = new HashMap<>();// <country,service,como,weight>
	static Map<String, Map<String, Double>> matrixAgg = new HashMap<>();// <service,como,mean country weight> for global price indices

	static Map<String, List<Double>> servicePriceIndexListener = new LinkedHashMap<>();
	static Map<String, List<Double>> serviceDMListener = new LinkedHashMap<>();
	Map<String, Map<String, Double>> serviceDM_ByCountry = new HashMap<>();// <country,service,PLUM mapped demand>
	private CountryServiceCompetition competition;
	private CompetitionSettings competitionSettings;
	private final List<List<String>> competitionRows = new ArrayList<>();
	private final List<List<String>> countryPriceRows = new ArrayList<>();
	private final List<List<String>> countryComoPriceRows = new ArrayList<>();
	private final List<List<String>> averageOwnerUtilityRows = new ArrayList<>();
	private static final List<String> COMPETITION_HEADERS = List.of("Year", "Country", "Service",
			"PLUMMappedDemand", "CRAFTYDemand", "CRAFTYSupply", "ServicePriceIndex",
			"RelativeDemandSupplyGap", "UtilityCoefficient", "FactorSource");
	private static final List<String> AVERAGE_OWNER_UTILITY_HEADERS = List.of("Year", "Region", "Service",
			"ActiveCells", "MeanOwnerProductivity", "ServicePriceIndex", "UtilityCoefficient",
			"UtilitySum", "AverageUtility");

	public Plum_To_Crafty_Mapper(Mapper mapper) {
		this.mapper = mapper;
		this.pl = mapper.plum_listner;
	}

	public void setup() {
		setupMatrixBycountry();
		setupMatrixAgg();
		servicePriceIndexListener.clear();
		serviceDMListener.clear();
		competitionRows.clear();
		countryPriceRows.clear();
		countryComoPriceRows.clear();
		averageOwnerUtilityRows.clear();
		pl.exportBaselineComoAllocation(pl.comoSet);
		exportBaselineServiceMapping();
	}

	void installCompetition() {
		competitionSettings = mapper.couplingConfig == null
				? new CompetitionSettings(1.0) : mapper.couplingConfig.competition();
		competition = new CountryServiceCompetition(mapper.countryShortToLongName,
				competitionSettings);
		Competitiveness.setCoupledUtilityProvider(competition);
	}

	public void step() {
		mapCountryDemands();
		Map<String, Double> prices = injectServicePriceIndices(Timestep.getCurrentYear());
		Map<String, Map<String, Double>> countryPrices = competitionSettings.signalMode()
				.usesCountryPrices()
					? mapCountryPriceIndices(Timestep.getCurrentYear()) : Map.of();
		competition.setYearSignals(Timestep.getCurrentYear(), serviceDM_ByCountry, prices, countryPrices,
				mapper.crafty_listner.factorCalibration);
		exportCSVs();
	}

	private Map<String, Map<String, Double>> mapCountryPriceIndices(int year) {
		Path output = Paths.get(ConfigLoader.config.plum_output_path);
		Map<String, Map<String, CountryPriceSignal.Prices>> comoPrices = CountryPriceSignal.read(
				output.resolve("domestic.txt"), output.resolve("wood.txt"), year);
		Map<String, Map<String, Double>> indices = new HashMap<>();
		for (String country : new TreeSet<>(matrixByCountry.keySet())) {
			Map<String, CountryPriceSignal.Prices> countryComos = comoPrices.get(country);
			if (countryComos == null) throw new IllegalArgumentException("Missing PLUM country prices for " + country);
			TreeSet<String> mappedComos = new TreeSet<>();
			matrixByCountry.get(country).values().forEach(weights -> weights.forEach((como, weight) -> {
				if (weight > 0) mappedComos.add(como);
			}));
			for (String como : mappedComos) {
				CountryPriceSignal.Prices price = countryComos.get(como);
				Double baseline = pl.baselineComoPrices.get(como);
				if (price == null || baseline == null) {
					throw new IllegalArgumentException("Missing mapped PLUM price for " + country + "/" + como);
				}
				countryComoPriceRows.add(List.of(String.valueOf(year), country, como,
						String.valueOf(price.production()), String.valueOf(price.netImports()),
						String.valueOf(price.importPrice()), String.valueOf(price.exportPrice()),
						price.priceBasis(), String.valueOf(price.parityPrice()),
						String.valueOf(baseline), String.valueOf(baseline == 0 ? 1.0 : price.parityPrice() / baseline)));
			}
			Map<String, Double> services = new HashMap<>();
			for (String service : new TreeSet<>(matrixByCountry.get(country).keySet())) {
				double index = CountryPriceSignal.serviceIndex(country, service,
						matrixByCountry.get(country).get(service), countryComos, pl.baselineComoPrices);
				services.put(service, index);
				countryPriceRows.add(List.of(String.valueOf(year), country, service, String.valueOf(index)));
			}
			indices.put(country, services);
		}
		return indices;
	}

	private Map<String, Double> injectServicePriceIndices(int year) {
		if (pl.baselineComoPrices.isEmpty()) {
			throw new IllegalStateException("No coupled start-year PLUM prices are available for service indices");
		}
		Map<String, Double> indices = new HashMap<>();
		servicePriceIndexListener.computeIfAbsent("Year", key -> new ArrayList<>()).add((double) year);
		// Normalize each como against its own coupled start-year price before aggregation.
		for (String service : new TreeSet<>(matrixAgg.keySet())) {
			boolean mapped = matrixByCountry.values().stream().anyMatch(rows -> rows.containsKey(service));
			double index = mapped ? ComoPriceIndex.serviceIndex(service, matrixAgg.get(service),
					pl.baselineComoPrices, pl.comoPrices)
					: RegionsModelRunnerUpdater.regionsModelRunner.values().stream()
						.mapToDouble(r -> {
							Double weight = r.R.getServicesHash().get(service).getWeights().get(year);
							if (weight == null || !Double.isFinite(weight)) {
								throw new IllegalArgumentException("Missing CRAFTY utility weight for "
										+ r.R.getName() + "/" + service + " in " + year);
							}
							return weight;
						})
						.average().orElseThrow();
			indices.put(service, index);
			servicePriceIndexListener.computeIfAbsent(service, key -> new ArrayList<>()).add(index);
		}
		RegionsModelRunnerUpdater.regionsModelRunner.values().forEach(r ->
				r.R.getServicesHash().forEach((serviceName, service) -> {
					Double index = indices.get(serviceName);
					if (index == null) throw new IllegalArgumentException("No PLUM price index for service " + serviceName);
					if (matrixByCountry.values().stream().anyMatch(rows -> rows.containsKey(serviceName))) {
						service.getWeights().put(year, index);
					}
				}));
		return indices;
	}

	private void mapCountryDemands() {
		serviceDM_ByCountry.clear();
		for (String country : new TreeSet<>(matrixByCountry.keySet())) {
			Map<String, Double> comos = pl.comoDemandsByCountry.get(country);
			if (comos == null) throw new IllegalArgumentException("PLUM output is missing demand for " + country);
			serviceDM_ByCountry.put(country, mapCountryQuantities(matrixByCountry.get(country), comos));
		}
	}

	private void mapComoToserviceDM() {
		serviceDMListener.putIfAbsent("Year", new ArrayList<>());
		serviceDMListener.get("Year").add((double) Timestep.getCurrentYear());
		Map<String, Double> totals = new HashMap<>();
		serviceDM_ByCountry.forEach((country, services) -> {
			services.forEach((service, value) ->
					totals.merge(service, value, Double::sum));
		});
		ServiceSet.getServicesList().forEach(service -> {
			serviceDMListener.putIfAbsent(service, new ArrayList<>());
			Double demand = totals.containsKey(service) ? totals.get(service)
					: ServiceSet.worldService.get(service).getDemands().get(Timestep.getCurrentYear());
			if (demand == null || !Double.isFinite(demand)) {
				throw new IllegalArgumentException("Missing CRAFTY demand for " + service
						+ " in " + Timestep.getCurrentYear());
			}
			serviceDMListener.get(service).add(demand);
		});
	}

	static Map<String, Double> mapCountryQuantities(Map<String, Map<String, Double>> matrix,
			Map<String, Double> quantities) {
		Map<String, Double> services = new HashMap<>();
		matrix.forEach((service, comoWeights) -> {
			double amount = comoWeights.entrySet().stream()
					.mapToDouble(entry -> entry.getValue() * quantities.getOrDefault(entry.getKey(), 0.0))
					.sum();
			services.put(service, amount);
		});
		return services;
	}

	private void exportBaselineServiceMapping() {
		List<String> headers = List.of("BaselineYear", "Country", "Como", "Service", "InBaseComoServiceMatrix",
				"MatrixWeight", "BaselineComoQuantity", "AllocatedServiceQuantity", "QuantityBasis");
		List<List<String>> rows = new ArrayList<>();
		for (String country : new TreeSet<>(matrixByCountry.keySet())) {
			Map<String, Double> quantities = pl.comoDemandsByCountry.getOrDefault(country, Map.of());
			for (String service : new TreeSet<>(matrixByCountry.get(country).keySet())) {
				for (String como : new TreeSet<>(matrixByCountry.get(country).get(service).keySet())) {
					double share = matrixByCountry.get(country).get(service).get(como);
					if (share <= 0) continue;
					double quantity = quantities.getOrDefault(como, 0.0);
					rows.add(List.of(String.valueOf(Timestep.getStartYear()), country, como, service,
							String.valueOf(pl.comoSet.contains(como)), String.valueOf(share),
							String.valueOf(quantity), String.valueOf(quantity * share),
							como.equals("wood") ? "PRODUCTION_PLUS_NET_IMPORTS" : "PRODUCTION"));
				}
			}
		}
		String dir = PathTools.makeDirectory(ConfigLoader.config.output_folder_name + File.separator + "plum");
		CouplingDiagnostics.write(Paths.get(dir, "baselineServiceMapping.csv"), headers, rows);
	}

	private void setupMatrixBycountry() {
		Map<String, Map<String, Double>> matrixBase = setupBaseMatrix();
		matrixByCountry.clear();
		mapper.countryLongToShortName.keySet().forEach(country -> {
			if (!pl.feedShareByCountry.containsKey(country) || !pl.bioenergyShareByCountry.containsKey(country)) {
				throw new IllegalArgumentException("PLUM baseline is missing como-use shares for " + country);
			}
			matrixByCountry.put(country, new HashMap<>());
		});

		matrixByCountry.forEach((country, hash) -> {
			matrixBase.forEach((service, h) -> {
				if (service.equals("BioenergyG1")) {
					hash.put(service, new HashMap<>(pl.bioenergyShareByCountry.get(country)));
				} else if (service.equals("Foddercrops")) {
					hash.put(service, new HashMap<>(pl.feedShareByCountry.get(country)));
				} else {
					Map<String, Double> tmp = new HashMap<>();
					h.forEach((como, weight) -> {
						double bio = pl.bioenergyShareByCountry.get(country).getOrDefault(como, 0.0);
						double fo = pl.feedShareByCountry.get(country).getOrDefault(como, 0.0);
						tmp.put(como, Math.max(weight - bio - fo, 0));
					});
					hash.put(service, tmp);
				}
			});
			for (String crop : pl.comoSet) {
				double total = hash.values().stream().mapToDouble(row -> row.getOrDefault(crop, 0.0)).sum();
				if (!Double.isFinite(total) || Math.abs(total - 1.0) > 1e-6) {
					throw new IllegalArgumentException("PLUM-to-CRAFTY baseline shares do not sum to one for "
							+ country + "/" + crop + ": " + total);
				}
			}
		});
	}

	private void setupMatrixAgg() {
		matrixAgg.clear();
		ServiceSet.getServicesList().forEach(service -> {
			matrixAgg.put(service, new HashMap<>());
		});
		matrixByCountry.forEach((country, hash) -> {
			hash.forEach((service, ha) -> {
				ha.forEach((como, weight) -> {
					if (pl.comoSet.contains(como)) {
						matrixAgg.get(service).merge(como, weight / matrixByCountry.size(), Double::sum);
					}
				});
			});
		});
	}

	private Map<String, Map<String, Double>> setupBaseMatrix() {
		Map<String, Map<String, Double>> matrixBase = new HashMap<>();// <service,comodity,weight>
		Path path = Paths.get(ConfigLoader.config.service_commodity_mapping_path);
		if (!path.toFile().isFile()) {
			LOGGER.fatal("ConfigLoader.config.service_commodity_mapping_path is not a file");
		}
		String[][] csv = CsvTools.csvReader(path);
		for (int i = 1; i < csv.length; i++) {
			matrixBase.put(csv[i][0], new HashMap<>());
			for (int j = 1; j < csv[0].length; j++) {
				pl.comoSet.add(csv[0][j]);
				matrixBase.get(csv[i][0]).put(csv[0][j], Utils.sToD(csv[i][j]));
			}
		}
		return matrixBase;
	}

	private void exportCSVs() {
		String dir = PathTools.makeDirectory(ConfigLoader.config.output_folder_name + File.separator + "plum");
		if (competitionSettings.signalMode().usesCountryPrices()) {
			CouplingDiagnostics.write(Paths.get(dir, "countryComoPriceSignals.csv"),
					List.of("Year", "Country", "Como", "Production", "NetImports", "ImportPrice",
							"ExportPrice", "PriceBasis", "ParityPrice",
							"BaselineGlobalExportPrice", "ComoIndex"), countryComoPriceRows);
			CouplingDiagnostics.write(Paths.get(dir, "countryServicePriceIndices.csv"),
					List.of("Year", "Country", "Service", "CountryPriceIndex"), countryPriceRows);
		}
		CsvTools.writeCSVfile(servicePriceIndexListener, Paths.get(dir + File.separator + "servicePriceIndices.csv"));
		mapComoToserviceDM();
		CsvTools.writeCSVfile(serviceDMListener, Paths.get(dir + File.separator + "serviceDemands.csv"));
	}

	void exportCompetitionDiagnostics() {
		competition.refresh(CellsLoader.hashCell.values());
		competitionRows.addAll(competition.diagnosticRows());
		averageOwnerUtilityRows.addAll(competition.averageOwnerUtilityRows());
		String dir = PathTools.makeDirectory(ConfigLoader.config.output_folder_name + File.separator + "plum");
		CouplingDiagnostics.write(Paths.get(dir, "countryServiceCompetition.csv"),
				COMPETITION_HEADERS, competitionRows);
		CouplingDiagnostics.write(Paths.get(dir, "averageOwnerUtility.csv"),
				AVERAGE_OWNER_UTILITY_HEADERS, averageOwnerUtilityRows);
		CoupledCompetitionMaps.write(competition);
	}
}
