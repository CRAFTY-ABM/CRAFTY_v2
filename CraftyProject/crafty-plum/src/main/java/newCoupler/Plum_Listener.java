package newCoupler;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.cli.CustomLogger;
import de.cesr.crafty.core.dataLoader.CsvProcessors;
import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.core.utils.file.CsvTools;
import de.cesr.crafty.core.utils.file.PathTools;
import de.cesr.crafty.core.utils.general.Utils;

public class Plum_Listener {
	Mapper mapper;
	private static final CustomLogger LOGGER = new CustomLogger(Plum_Listener.class);

	Set<String> comoSet = new HashSet<>();
//	Set<String> comoFullSet = new HashSet<>();
	Map<String, Map<String, Double>> comoDemandsByCountry = new HashMap<>(); // <country,como,demand_value>
	Map<String, Map<String, Double>> comoLeftDemandsByCountry = new HashMap<>(); // <country,como,demand_value>
	Map<String, Map<String, Double>> comoUseTargetsByCountry = new HashMap<>(); // crop production + imports; wood demand

	Map<String, Map<String, Double>> feedShareByCountry = new HashMap<>();
	Map<String, Map<String, Double>> bioenergyShareByCountry = new HashMap<>();

	Map<String, Map<String, Double>> rumFactor = new HashMap<>();// <contry,como,factor>
	Map<String, Map<String, Double>> monFactor = new HashMap<>();// <contry,como,factor>
	Map<String, Map<String, Double>> initialImport = new HashMap<>();// <contry,como,factor>
	private PlumBaselineSnapshot baselineSnapshot;

	Map<String, Double> woodfuel = new HashMap<>();// <contry,WoodfuelDemand>
	Map<String, Double> roundwood = new HashMap<>();// <contry,RoundwoodDemand>
	Map<String, Double> baselineWoodHarvestByCountry = new HashMap<>();
	Map<String, Double> baselineWoodAvailabilityByCountry = new HashMap<>();

	Map<String, Double> comoDemandsAgg = new HashMap<>(); // <como,demand_value>
	private Map<String, List<Double>> dmListner = new LinkedHashMap<>();

	Map<String, Double> comoPrices = new HashMap<>();
	final Map<String, Double> baselineComoPrices = new HashMap<>();
	private Map<String, List<Double>> comoPriceListner = new LinkedHashMap<>();

	public Plum_Listener(Mapper mapper) {
		this.mapper = mapper;
	}

	public void setup() {
		getInitialFactors();
		getComoDemands(Timestep.getStartYear());
	}

	public void step() {
		LOGGER.info("Plum_Listener step(): Timestep.getCurrentYear():  " + Timestep.getCurrentYear());
		getComoDemands(Timestep.getCurrentYear());
		loadComoPrices(Timestep.getCurrentYear());
		exportCSVs();
	}

	private void loadComoPrices(int year) {
		Path output = Paths.get(ConfigLoader.config.plum_output_path);
		comoPrices.clear();
		comoPrices.putAll(ComoPriceIndex.readExportPrices(
				output.resolve("domestic.txt"), output.resolve("wood.txt"), year));
		if (year == Timestep.getStartYear()) {
			baselineComoPrices.clear();
			baselineComoPrices.putAll(comoPrices);
		} else if (baselineComoPrices.isEmpty()) {
			throw new IllegalStateException("The coupled start-year PLUM prices must be read before year " + year);
		}
		comoPriceListner.computeIfAbsent("Year", key -> new ArrayList<>()).add((double) year);
		comoPrices.forEach((como, value) ->
				comoPriceListner.computeIfAbsent(como, key -> new ArrayList<>()).add(value));
		LOGGER.info("PLUM como export prices loaded for " + year + ": " + comoPrices.keySet());
	}

	private void getInitialFactors() {
		baselineSnapshot = PlumBaselineSnapshot.load(
				Paths.get(ConfigLoader.config.plum_calibration_path), Timestep.getStartYear());
		feedShareByCountry = baselineSnapshot.feedShareByCountry;
		bioenergyShareByCountry = baselineSnapshot.bioenergyShareByCountry;
		rumFactor = baselineSnapshot.ruminantShareByCountry;
		monFactor = baselineSnapshot.monogastricShareByCountry;
		initialImport = baselineSnapshot.initialImportsByCountry;

		dmListner.put("Year", new ArrayList<>());
		rumFactor.values().iterator().next().keySet().forEach(como -> {
			dmListner.put(como, new ArrayList<>());
		});
		dmListner.put("wood", new ArrayList<>());
		// add wood
		Path wood = PathTools.fileFilter(Mapper.allpaths, "wood.txt").get(0);
		Map<String, List<String>> woodCSV = CsvProcessors.ReadAsaHash(wood);
		for (int i = 0; i < woodCSV.get("Country").size(); i++) {
			if (Utils.sToI(woodCSV.get("Year").get(i)) == Timestep.getStartYear()
					&& mapper.countryLongToShortName.containsKey(woodCSV.get("Country").get(i))) {
				String country = woodCSV.get("Country").get(i);
				double pro = Utils.sToD(woodCSV.get("Production").get(i));
				double impo = Utils.sToD(woodCSV.get("Net_imports").get(i));
				double availability = pro + impo;
				if (!Double.isFinite(pro) || pro < 0 || !Double.isFinite(availability) || availability <= 0) {
					throw new IllegalArgumentException("Invalid baseline wood production or availability for " + country);
				}
				baselineWoodHarvestByCountry.put(country, pro);
				baselineWoodAvailabilityByCountry.put(country, availability);
				double round = Utils.sToD(woodCSV.get("RoundwoodDemand").get(i)) / availability;
				round = Double.isInfinite(round) || Double.isNaN(round) ? 0 : round;
				double fuel = Utils.sToD(woodCSV.get("WoodfuelDemand").get(i)) / availability;
				fuel = Double.isInfinite(fuel) || Double.isNaN(fuel) ? 0 : fuel;
				roundwood.put(country, round);
				woodfuel.put(country, fuel);
				initialImport.get(country).put("wood", impo);
			}
		}

	}

	void exportBaselineComoAllocation(Set<String> mappedComos) {
		String dir = PathTools.makeDirectory(ConfigLoader.config.output_folder_name + File.separator + "plum");
		baselineSnapshot.writeComoAllocation(Paths.get(dir, "baselineComoAllocation.csv"),
				Paths.get(ConfigLoader.config.plum_calibration_path), Timestep.getStartYear(),
				mapper.countryLongToShortName.keySet(), mappedComos);
	}

	void getComoDemands(int year) {
		comoDemandsByCountry.clear();
		comoUseTargetsByCountry.clear();
//		comoLeftDemandsByCountry.clear();
		comoDemandsAgg.clear();
		Path path = PathTools.fileFilter(Mapper.allpaths, "domestic.txt").get(0);
		LOGGER.info("Domestic path:  " + path);
		Map<String, List<String>> csv = CsvProcessors.ReadAsaHash(path);
		for (int i = 0; i < csv.get("Country").size(); i++) {
			if (mapper.countryLongToShortName.containsKey(csv.get("Country").get(i))) {
				comoDemandsByCountry.putIfAbsent(csv.get("Country").get(i), new HashMap<>());
				comoLeftDemandsByCountry.putIfAbsent(csv.get("Country").get(i), new HashMap<>());
				comoUseTargetsByCountry.putIfAbsent(csv.get("Country").get(i), new HashMap<>());
			}
		}
		for (int i = 0; i < csv.get("Country").size(); i++) {
			if (mapper.countryLongToShortName.containsKey(csv.get("Country").get(i))
					&& Utils.sToI(csv.get("Year").get(i)) == year) {
				String country = csv.get("Country").get(i);
				String crop = csv.get("Crop").get(i);
				double production = Utils.sToD(csv.get("Production").get(i));
				double imports = Utils.sToD(csv.get("Net_imports").get(i));
				double useTarget = production + imports;
				if (!Double.isFinite(useTarget) || useTarget < 0) {
					throw new IllegalArgumentException("Invalid PLUM crop availability for " + country + "/" + crop);
				}
				comoDemandsByCountry.get(country).put(crop, production);
				comoUseTargetsByCountry.get(country).put(crop, useTarget);
				comoLeftDemandsByCountry.get(csv.get("Country").get(i)).putIfAbsent(csv.get("Crop").get(i),
						production);
			}
		}

		// add wood
		path = PathTools.fileFilter(Mapper.allpaths, "wood.txt").get(0);

		Map<String, List<String>> csvWood = CsvProcessors.ReadAsaHash(path);
		for (int i = 0; i < csvWood.get("Year").size(); i++) {
			if (csvWood.get("Year").get(i).equals(String.valueOf(year))) {
				if (mapper.countryLongToShortName.containsKey(csvWood.get("Country").get(i))) {
					String country = csvWood.get("Country").get(i);
					comoDemandsByCountry.get(country).put("wood",
							Utils.sToD(csvWood.get("Production").get(i))
									+ Utils.sToD(csvWood.get("Net_imports").get(i)));
					double woodDemand = Utils.sToD(csvWood.get("RoundwoodDemand").get(i))
							+ Utils.sToD(csvWood.get("WoodfuelDemand").get(i));
					if (!Double.isFinite(woodDemand) || woodDemand < 0) {
						throw new IllegalArgumentException("Invalid PLUM wood demand for " + country);
					}
					comoUseTargetsByCountry.get(country).put("wood", woodDemand);
				}
			}
		}

		comoDemandsByCountry.forEach((country, hash) -> {
			hash.forEach((como, value) -> {
				comoDemandsAgg.merge(como, value, Double::sum);
			});
		});
		
		LOGGER.info("comoDemandsByCountry.keySet():  " + comoDemandsByCountry.keySet());

	}

	private void exportCSVs() {
		String dir = PathTools.makeDirectory(ConfigLoader.config.output_folder_name + File.separator + "plum");

		dmListner.get("Year").add((double) Timestep.getCurrentYear());
		comoDemandsAgg.forEach((como, value) -> {
			dmListner.get(como).add(value);
		});

		CsvTools.writeCSVfile(dmListner, Paths.get(dir + File.separator + "comoDemands.csv"));
		CsvTools.writeCSVfile(comoPriceListner, Paths.get(dir + File.separator + "comoPrices.csv"));
	}

//	private Map<String, Double> getYearDM_fromDomestic(int year, Map<String, List<String>> csv) {
//		Map<String, Double> out = new HashMap<>();// <year,como,v>
//
//		for (int i = 0; i < csv.values().iterator().next().size(); i++) {
//			if (mapper.countryLongToShortName.containsKey(csv.get("Country").get(i))
//					&& Utils.sToI(csv.get("Year").get(i)) == year) {
//				out.merge(csv.get("Crop").get(i), Utils.sToD(csv.get("Production").get(i)), Double::sum);
//			}
//
//		}
//		return out;
//
//	}

//	private void exportComosFromDomestic() {
//		Map<String, List<String>> csv = CsvProcessors
//				.ReadAsaHash(PathTools.fileFilter(Mapper.allpaths, "domestic.txt").get(0));
//
//		Map<Integer, Map<String, Double>> tmp = new LinkedHashMap<>();
//
//		for (int i = 0; i < csv.get("Country").size(); i++) {
//			if (mapper.countryLongToShortName.containsKey(csv.get("Country").get(i))) {
//				tmp.putIfAbsent(Utils.sToI(csv.get("Year").get(i)), new LinkedHashMap<>());
//				tmp.get(Utils.sToI(csv.get("Year").get(i))).merge(csv.get("Crop").get(i),
//						Utils.sToD(csv.get("Production").get(i)), Double::sum);
//			}
//		}
//
//		Map<String, List<Double>> out = new LinkedHashMap<>();
//		out.put("Year", new ArrayList<>());
//		
//		tmp.values().iterator().next().keySet().forEach(como -> {
//			out.putIfAbsent(como, new ArrayList<>());
//		});
//		tmp.forEach((year, hash) -> {
//			out.get("Year").add((double) year);
//			hash.forEach((como, v) -> {
//				out.get(como).add(v);
//			});
//		});
//
//		String dir = PathTools.makeDirectory(ConfigLoader.config.output_folder_name + File.separator + "plum");
//		CsvTools.writeCSVfile(out, Paths.get(dir + File.separator + "comoDemandsTester.csv"));
//	}

}
