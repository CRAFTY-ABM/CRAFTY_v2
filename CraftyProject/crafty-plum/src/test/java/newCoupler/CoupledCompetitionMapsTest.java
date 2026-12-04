package newCoupler;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.crafty.Aft;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.core.crafty.ManagerTypes;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;
import de.cesr.crafty.core.output.Listener;
import de.cesr.crafty.core.updaters.Timestep;

class CoupledCompetitionMapsTest {
	@TempDir Path output;

	@Test
	void writesCountryCoefficientAndOwnerContributionMapsAtSelectedYear() {
		Config previousConfig = ConfigLoader.config;
		int previousYear = Timestep.getCurrentYear();
		int previousMaxX = CellsLoader.maxX;
		int previousMaxY = CellsLoader.maxY;
		ConcurrentHashMap<String, Cell> previousCells = CellsLoader.hashCell;
		ArrayList<Integer> previousYears = Listener.yearsMapExporting;
		List<String> previousServices = new ArrayList<>(ServiceSet.getServicesList());
		try {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().add("Food");
			Aft owner = new Aft("Farmer");
			owner.setType(ManagerTypes.AFT);
			owner.getProductivityLevel().put("Food", 1.0);
			owner.getSensByService().put("Food", Map.of("Land", 1.0));
			Cell cell = new Cell(0, 0);
			cell.setCurrentRegion("DE");
			cell.setOwner(owner);
			cell.getCapitals().put("Land", 10.0);
			CellsLoader.hashCell = new ConcurrentHashMap<>();
			CellsLoader.hashCell.put("0,0", cell);
			CellsLoader.maxX = 100;
			CellsLoader.maxY = 100;

			var baseline = Map.of("Germany", Map.of("Food", 10.0));
			var calibration = ServiceFactorCalibration.calculate(baseline, baseline,
					new ServiceFactorCalibration.Thresholds(1e-8, 1e-8, 1e-6, 1e6));
			var competition = new CountryServiceCompetition(Map.of("DE", "Germany"), 1.0);
			competition.setYearSignals(2100, baseline, Map.of("Food", 2.0), calibration);
			competition.refresh(CellsLoader.hashCell.values());

			ConfigLoader.config = new Config();
			ConfigLoader.config.output_folder_name = output.toString();
			ConfigLoader.config.map_png.enabled = true;
			ConfigLoader.config.map_png.single_value = List.of("competitiveness");
			Timestep.setCurrentYear(2100);
			Listener.yearsMapExporting = new ArrayList<>(List.of(2100));
			CoupledCompetitionMaps.write(competition);

			Path root = output.resolve("MapsPlots/coupled_competition");
			assertTrue(root.resolve("owner_total/owner_total_utility/owner_total_utility_2100.png").toFile().isFile());
			assertTrue(root.resolve("service_coefficients/coefficient_Food/coefficient_Food_2100.png").toFile().isFile());
			assertTrue(root.resolve("owner_service_contributions/owner_contribution_Food/owner_contribution_Food_2100.png").toFile().isFile());
		} finally {
			ConfigLoader.config = previousConfig;
			Timestep.setCurrentYear(previousYear);
			CellsLoader.maxX = previousMaxX;
			CellsLoader.maxY = previousMaxY;
			CellsLoader.hashCell = previousCells;
			Listener.yearsMapExporting = previousYears;
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().addAll(previousServices);
		}
	}
}
