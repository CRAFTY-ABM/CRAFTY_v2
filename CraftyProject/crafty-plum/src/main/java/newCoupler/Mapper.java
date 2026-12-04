package newCoupler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.main.MainHeadless;
import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.core.utils.file.CsvTools;
import de.cesr.crafty.core.utils.file.DirectoryWatcher;
import de.cesr.crafty.core.utils.file.PathTools;

public class Mapper {
	final CouplingConfig couplingConfig;

	public Mapper() {
		this(null);
	}

	public Mapper(CouplingConfig couplingConfig) {
		this.couplingConfig = couplingConfig;
	}

//	private static final CustomLogger LOGGER = new CustomLogger(Mapper.class);

	static ArrayList<Path> allpaths;
	Plum_Listener plum_listner;
	Plum_To_Crafty_Mapper plum_To_Crafty_Mapper;
	CraftyListener crafty_listner;
	Crafty_To_Plum_Mapper crafty_To_Plum_Mapper;
	ServiceDemandSupplyDiagnostics demandSupplyDiagnostics;
	PlumCountryGroupDiagnostics countryGroupDiagnostics;
	Map<String, String> countryLongToShortName = new HashMap<>();
	Map<String, String> countryShortToLongName = new HashMap<>();

	public void setup() {
		Eu_countries();
		plum_listner = new Plum_Listener(this);
		plum_To_Crafty_Mapper = new Plum_To_Crafty_Mapper(this);
		crafty_listner = new CraftyListener(this);
		crafty_To_Plum_Mapper = new Crafty_To_Plum_Mapper(this);
		allpaths = PathTools.findAllFilePaths(Paths.get(ConfigLoader.config.plum_calibration_path));
		plum_listner.setup();
		plum_To_Crafty_Mapper.setup();
		crafty_listner.setup();
		InputServiceDemandCalibration.apply(Paths.get(ConfigLoader.config.output_folder_name, "plum"));
		demandSupplyDiagnostics = new ServiceDemandSupplyDiagnostics(
				Paths.get(ConfigLoader.config.output_folder_name, "plum"), Timestep.getStartYear(),
				crafty_listner.initialServiceDemandsByCountry);
		countryGroupDiagnostics = new PlumCountryGroupDiagnostics(
				Paths.get(ConfigLoader.config.output_folder_name, "plum"), Timestep.getStartYear(),
				countryLongToShortName.keySet());
		demandSupplyDiagnostics.recordFactoredSupply(Timestep.getStartYear(),
				crafty_listner.factoredServiceSupplyBycountry);
		crafty_To_Plum_Mapper.setup();
		plum_To_Crafty_Mapper.installCompetition();
	}

	public void step() {
//	# 	Plum Calibration should be rann before and domistic + wood should be done.
//		run initial supply based on that
//		genearte crafty2020
//		run plum initial state 2020

//		crafty wait for the flag from Plum
		if (ConfigLoader.config.wait_for_plum_done) {
			Path done = Paths.get(ConfigLoader.config.plum_output_path, String.valueOf(Timestep.getCurrentYear()),
					"done");
			DirectoryWatcher.waitForYearFolder(done);
			if (!Files.isRegularFile(done)) {
				throw new IllegalStateException("PLUM done marker was not found: " + done);
			}
		}
		allpaths.clear();
		allpaths = PathTools.findAllFilePaths(Paths.get(ConfigLoader.config.plum_output_path));
//		import comos price and demands from Plum domistic + wood
		plum_listner.step();
		countryGroupDiagnostics.record(Timestep.getCurrentYear(),
				Paths.get(ConfigLoader.config.plum_output_path, "countryDemand.txt"));
		countryGroupDiagnostics.writeCsv();
//		map comos to services and inject price (+ demands ?)
		plum_To_Crafty_Mapper.step();
		demandSupplyDiagnostics.recordDemand(Timestep.getCurrentYear(),
				plum_To_Crafty_Mapper.serviceDM_ByCountry);

//		run one step of crafty and go to next iteration
		MainHeadless.runner.step();
		plum_To_Crafty_Mapper.exportCompetitionDiagnostics();
//		coumpute supply by contry and generate facroed supply to match with plum 
		crafty_listner.step();
		demandSupplyDiagnostics.recordFactoredSupply(Timestep.getCurrentYear(),
				crafty_listner.factoredServiceSupplyBycountry);
		demandSupplyDiagnostics.writeCsvs();
//		map service supply to comos (production, rum, Mon and inport) and generate .csv file as plum input as (t+1).
		crafty_To_Plum_Mapper.step();
//		wait for plum to generate next iteration
		// add done geneated file in plum output and add flag waiting in crafty
	}

	public void exportDemandSupplyPlots() {
		demandSupplyDiagnostics.writePngs();
		countryGroupDiagnostics.writePngs();
	}

	private void Eu_countries() {
		String[] EuCountries = { "Cyprus", "Czechia", "Portugal", "Greece", "Austria", "Latvia", "Netherlands",
				"Sweden", "Ireland", "Belgium & Luxembourg", "Poland", "Slovakia", "Slovenia", "Bulgaria", "France",
				"Lithuania", "Croatia", "Italy & Malta", "Romania", "Hungary", "United Kingdom", "Switzerland", "Spain",
				"Norway", "Finland", "Denmark", "Germany", "Estonia" };
		String[] shortNames = { "CY", "CZ", "PT", "EL", "AT", "LV", "NL", "SE", "IE", "BE", "PL", "SK", "SI", "BG",
				"FR", "LT", "HR", "MT", "RO", "HU", "UK", "CH", "ES", "NO", "FI", "DK", "DE", "EE" };

		for (int i = 0; i < EuCountries.length; i++) {
			countryLongToShortName.put(EuCountries[i], shortNames[i]);
			countryShortToLongName.put(shortNames[i], EuCountries[i]);
		}
	}

}
