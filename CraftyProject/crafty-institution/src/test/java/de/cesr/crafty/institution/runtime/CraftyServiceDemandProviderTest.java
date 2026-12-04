package de.cesr.crafty.institution.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.core.crafty.Region;
import de.cesr.crafty.core.crafty.Service;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;
import de.cesr.crafty.core.updaters.Timestep;

class CraftyServiceDemandProviderTest {
	@Test
	void apportionsRegionalDemandToSelectedCellsAndUsesCompletedYear() {
		List<String> services = ServiceSet.getServicesList();
		List<String> previousServices = new ArrayList<>(services);
		Map<String, Region> previousRegions = Map.copyOf(CellsLoader.regions);
		int previousYear = Timestep.getCurrentYear();
		int previousTick = Timestep.getTick();
		try {
			services.clear();
			services.add("food");
			CellsLoader.regions.clear();
			Cell a = new Cell(1, 0);
			Cell b = new Cell(2, 0);
			Cell c = new Cell(3, 0);
			Region north = region("north", 12, 20, a, b);
			Region south = region("south", 6, 9, c);
			CellsLoader.regions.put(north.getName(), north);
			CellsLoader.regions.put(south.getName(), south);
			Timestep.setCurrentYear(2021);
			Timestep.setTick(1);

			CraftyServiceDemandProvider provider = new CraftyServiceDemandProvider();
			assertEquals(12, provider.value(List.of(a, c), "food"));
			assertEquals(18, provider.value(List.of(a, b, c), "food"));
		} finally {
			services.clear();
			services.addAll(previousServices);
			CellsLoader.regions.clear();
			CellsLoader.regions.putAll(previousRegions);
			Timestep.setCurrentYear(previousYear);
			Timestep.setTick(previousTick);
		}
	}

	private static Region region(String name, double demand2020, double demand2021, Cell... cells) {
		Region region = new Region(name);
		for (Cell cell : cells) {
			region.getCells().put(cell.getX() + "," + cell.getY(), cell);
		}
		Service food = new Service("food");
		food.getDemands().put(2020, demand2020);
		food.getDemands().put(2021, demand2021);
		region.getServicesHash().put("food", food);
		return region;
	}
}
