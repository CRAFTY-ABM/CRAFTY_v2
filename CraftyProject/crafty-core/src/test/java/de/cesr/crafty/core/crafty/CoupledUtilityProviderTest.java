package de.cesr.crafty.core.crafty;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyCollection;

import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.output.ListenerByRegion;
import de.cesr.crafty.core.updaters.Timestep;

class CoupledUtilityProviderTest {
	@Test
	void ownerUtilityUsesTheSameProviderAsCandidateUtility() throws Exception {
		Config previousConfig = ConfigLoader.config;
		var previousRegions = CellsLoader.regions;
		try (MockedStatic<Timestep> time = Mockito.mockStatic(Timestep.class);
				MockedConstruction<ListenerByRegion> listeners = mockConstruction(ListenerByRegion.class)) {
			time.when(Timestep::getStartYear).thenReturn(2020);
			time.when(Timestep::getEndtYear).thenReturn(2020);
			ConfigLoader.config = new Config();
			ConfigLoader.config.coupled_with_plum = true;
			Cell cell = mock(Cell.class);
			Aft owner = mock(Aft.class);
			when(cell.getOwner()).thenReturn(owner);
			CompetitionUtilityProvider provider = mock(CompetitionUtilityProvider.class);
			when(provider.utility(cell, owner)).thenReturn(7.0);
			Competitiveness.setCoupledUtilityProvider(provider);
			Region region = new Region("world");
			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>();
			cells.put("0,0", cell);
			region.setCells(cells);
			CellsLoader.regions = new ConcurrentHashMap<>();
			CellsLoader.regions.put("world", region);
			RegionalModelRunner runner = new RegionalModelRunner("world");
			Method update = RegionalModelRunner.class.getDeclaredMethod("utilitytyForAll");
			update.setAccessible(true);
			update.invoke(runner);
			verify(provider).refresh(anyCollection());
			verify(cell).setCurrentUtility(7.0);
			Competitiveness.utility(cell, owner, runner);
			verify(provider, Mockito.times(2)).utility(cell, owner);
		} finally {
			Competitiveness.setCoupledUtilityProvider(null);
			CellsLoader.regions = previousRegions;
			ConfigLoader.config = previousConfig;
		}
	}
}
