package de.cesr.crafty.core.crafty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.land.MaskLoader;
import de.cesr.crafty.core.dataLoader.land.MaskMetadata;
import de.cesr.crafty.core.modelRunner.ModelRunner;
import de.cesr.crafty.core.output.Tracker;
import de.cesr.crafty.core.updaters.LandMaskUpdater;
import de.cesr.crafty.core.updaters.Timestep;

class OwnerLifeCycleTest {

	@Test
	void ordinaryCompetitionWaitsThirtyCompletedYearsEvenOnForcedMaskedLand() throws Exception {
		Map<String, MaskMetadata> originalMetadata = MaskLoader.mask_metadata;
		var originalRestrictions = LandMaskUpdater.restrictions;
		try {
			MaskLoader.mask_metadata = new LinkedHashMap<>();
			LandMaskUpdater.restrictions = new ConcurrentHashMap<>();
			Aft owner = mock(Aft.class);
			when(owner.getMin_life_cycle()).thenReturn(30);
			when(owner.getLabel()).thenReturn("Farm");
			Aft competitor = mock(Aft.class);
			when(competitor.getLabel()).thenReturn("Forest");
			Cell cell = new Cell(1, 2);
			cell.setOwner(owner);
			Method makeCompetition = Competitiveness.class.getDeclaredMethod("makeCompetition", Cell.class, Aft.class, Aft.class);
			makeCompetition.setAccessible(true);

			cell.setOwnerLifeCounter(29);
			assertFalse((boolean) makeCompetition.invoke(null, cell, owner, competitor));
			cell.setMaskType("Protected");
			MaskLoader.mask_metadata.put("Protected", new MaskMetadata("Protected", false, 1, 0));
			LandMaskUpdater.restrictions.put("Protected", new ConcurrentHashMap<>(Map.of("Farm_Forest", true)));
			assertFalse((boolean) makeCompetition.invoke(null, cell, owner, competitor));

			cell.setOwnerLifeCounter(30);
			assertTrue((boolean) makeCompetition.invoke(null, cell, owner, competitor));
			cell.setOwnerLifeCounter(0);
			MaskLoader.mask_metadata.put("Protected", new MaskMetadata("Protected", true, 1, 0));
			assertFalse((boolean) makeCompetition.invoke(null, cell, owner, competitor));
		} finally {
			MaskLoader.mask_metadata = originalMetadata;
			LandMaskUpdater.restrictions = originalRestrictions;
		}
	}

	@Test
	void abandonmentWaitsForMinimumEvenOnForcedMaskedLand() {
		Config originalConfig = ConfigLoader.config;
		int originalYear = Timestep.getCurrentYear();
		Map<String, MaskMetadata> originalMetadata = MaskLoader.mask_metadata;
		Map<String, Map<Integer, Map<String, Integer>>> originalSankey = Tracker.sankeydata;
		try {
			ConfigLoader.config = new Config();
			Timestep.setCurrentYear(2000);
			MaskLoader.mask_metadata = new LinkedHashMap<>();
			Tracker.sankeydata = new ConcurrentHashMap<>();
			Tracker.sankeydata.put("Abandoned", Map.of(2000, new ConcurrentHashMap<>()));
			Aft owner = mock(Aft.class);
			when(owner.isInteract()).thenReturn(true);
			when(owner.getLabel()).thenReturn("Farm");
			when(owner.getMin_life_cycle()).thenReturn(30);
			when(owner.getGiveUpMean()).thenReturn(1.0);
			when(owner.getGiveUpProbabilty()).thenReturn(1.0);
			Cell cell = new Cell(1, 2);
			cell.setOwner(owner);
			cell.setCurrentUtility(0);
			Region region = mock(Region.class);
			when(region.getUnmanageCellsR()).thenReturn(ConcurrentHashMap.newKeySet());
			RegionalModelRunner runner = mock(RegionalModelRunner.class);
			runner.R = region;
			ConcurrentHashMap<String, Double> means = new ConcurrentHashMap<>(Map.of("Farm", 10.0));

			cell.setOwnerLifeCounter(29);
			cell.giveUp(runner, means);
			assertSame(owner, cell.getOwner());
			cell.setOwnerLifeCounter(30);
			cell.giveUp(runner, means);
			assertNull(cell.getOwner());

			cell.setOwner(owner);
			cell.setOwnerLifeCounter(0);
			cell.setMaskType("Forced");
			MaskLoader.mask_metadata.put("Forced", new MaskMetadata("Forced", true, 1, 0));
			cell.giveUp(runner, means);
			assertSame(owner, cell.getOwner());
		} finally {
			ConfigLoader.config = originalConfig;
			Timestep.setCurrentYear(originalYear);
			MaskLoader.mask_metadata = originalMetadata;
			Tracker.sankeydata = originalSankey;
		}
	}

	@Test
	void elapsedYearsAdvanceOnlyOncePerSimulationStep() {
		Config originalConfig = ConfigLoader.config;
		int originalTick = Timestep.getTick();
		ConcurrentHashMap<String, Cell> originalCells = CellsLoader.hashCell;
		try {
			ConfigLoader.config = new Config();
			Cell cell = new Cell(1, 2);
			CellsLoader.hashCell = new ConcurrentHashMap<>(Map.of("1,2", cell));
			ModelRunner runner = new ModelRunner();
			Timestep.setTick(0);
			runner.step();
			assertEquals(0, cell.getOwnerLifeCounter());
			for (int year = 1; year <= 30; year++) {
				Timestep.setTick(year);
				runner.step();
				assertEquals(year, cell.getOwnerLifeCounter());
			}
		} finally {
			ConfigLoader.config = originalConfig;
			Timestep.setTick(originalTick);
			CellsLoader.hashCell = originalCells;
		}
	}
}
