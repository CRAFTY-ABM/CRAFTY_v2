package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.crafty.Aft;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.core.crafty.RegionalModelRunner;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;
import de.cesr.crafty.core.updaters.RegionsModelRunnerUpdater;
import de.cesr.crafty.core.updaters.Timestep;

class CouplingInitializationTest {
	@TempDir Path folder;

	@Test
	void setupCalibratesWithoutChangingLandOwnerOrAftProductivity() throws IOException {
		Config previousConfig = ConfigLoader.config;
		String previousConfigPath = ConfigLoader.configPath;
		int previousStart = Timestep.getStartYear();
		int previousEnd = Timestep.getEndtYear();
		Map<String, Cell> previousCells = new HashMap<>(CellsLoader.hashCell);
		var previousRunners = RegionsModelRunnerUpdater.regionsModelRunner;
		List<String> previousServices = new ArrayList<>(ServiceSet.getServicesList());
		var previousMatrix = new HashMap<>(Plum_To_Crafty_Mapper.matrixByCountry);
		try {
			ConfigLoader.config = new Config();
			ConfigLoader.config.output_folder_name = folder.toString();
			ConfigLoader.configPath = folder.resolve("configForPlum.yaml").toString();
			Files.writeString(Path.of(ConfigLoader.configPath), "scenario: test\n");
			Timestep.setStartYear(2020);
			Timestep.setEndtYear(2020);
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().add("Food");
			RegionsModelRunnerUpdater.regionsModelRunner = new ConcurrentHashMap<String, RegionalModelRunner>();
			Aft owner = new Aft("Farmer");
			owner.getProductivityLevel().put("Food", 3.0);
			Cell cell = new Cell(0, 0);
			cell.setCurrentRegion("DE");
			cell.setOwner(owner);
			cell.getCurrentProd()[0] = 20.0;
			Aft zeroOwner = new Aft("Zero supplier");
			zeroOwner.getProductivityLevel().put("Food", 0.0);
			Cell zeroCell = new Cell(1, 0);
			zeroCell.setCurrentRegion("FR");
			zeroCell.setOwner(zeroOwner);
			CellsLoader.hashCell.clear();
			CellsLoader.hashCell.put("0,0", cell);
			CellsLoader.hashCell.put("1,0", zeroCell);
			Mapper mapper = new Mapper();
			mapper.countryShortToLongName.put("DE", "Germany");
			mapper.countryShortToLongName.put("FR", "France");
			mapper.plum_listner = new Plum_Listener(mapper);
			mapper.plum_listner.comoDemandsByCountry.put("Germany", Map.of("wheat", 10.0));
			mapper.plum_listner.comoDemandsByCountry.put("France", Map.of("wheat", 5.0));
			Plum_To_Crafty_Mapper.matrixByCountry.clear();
			Plum_To_Crafty_Mapper.matrixByCountry.put("Germany", Map.of("Food", Map.of("wheat", 1.0)));
			Plum_To_Crafty_Mapper.matrixByCountry.put("France", Map.of("Food", Map.of("wheat", 1.0)));
			CraftyListener listener = new CraftyListener(mapper);
			listener.setup();
			assertSame(owner, cell.getOwner());
			assertSame(zeroOwner, zeroCell.getOwner());
			assertEquals(3.0, owner.getProductivityLevel().get("Food"), 1e-12);
			assertEquals(0.0, zeroOwner.getProductivityLevel().get("Food"), 1e-12);
			assertEquals(10.0, listener.factoredServiceSupplyBycountry.get("Germany").get("Food"), 1e-12);
			assertEquals(5.0, listener.factoredServiceSupplyBycountry.get("France").get("Food"), 1e-12);
			assertTrue(Files.isRegularFile(folder.resolve("plum").resolve("anchoredServiceFeedback.csv")));
		} finally {
			Plum_To_Crafty_Mapper.matrixByCountry.clear();
			Plum_To_Crafty_Mapper.matrixByCountry.putAll(previousMatrix);
			CellsLoader.hashCell.clear();
			CellsLoader.hashCell.putAll(previousCells);
			RegionsModelRunnerUpdater.regionsModelRunner = previousRunners;
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().addAll(previousServices);
			Timestep.setStartYear(previousStart);
			Timestep.setEndtYear(previousEnd);
			ConfigLoader.configPath = previousConfigPath;
			ConfigLoader.config = previousConfig;
		}
	}
}
