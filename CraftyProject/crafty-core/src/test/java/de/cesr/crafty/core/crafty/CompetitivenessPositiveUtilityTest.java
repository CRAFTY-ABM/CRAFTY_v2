package de.cesr.crafty.core.crafty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.dataLoader.afts.AftCategorised;

class CompetitivenessPositiveUtilityTest {
	@Test
	void positiveUtilityFlagAppliesToUnmanagedAndOwnedCellsInBothModes() throws Exception {
		Config previousConfig = ConfigLoader.config;
		CompetitionUtilityProvider previousProvider = Competitiveness.getCoupledUtilityProvider();
		boolean previousCategoryGiveIn = AftCategorised.useCategorisationGivIn;
		try {
			ConfigLoader.config = new Config();
			ConfigLoader.config.coupled_with_plum = true;
			AftCategorised.useCategorisationGivIn = false;
			Cell cell = mock(Cell.class);
			Aft competitor = mock(Aft.class);
			when(competitor.getLabel()).thenReturn("competitor");
			Aft activeOwner = mock(Aft.class);
			when(activeOwner.getLabel()).thenReturn("owner");
			AftCategory category = new AftCategory("test");
			activeOwner.category = category;
			competitor.category = category;
			Aft abandonedOwner = mock(Aft.class);
			when(abandonedOwner.isAbandoned()).thenReturn(true);
			RegionalModelRunner runner = mock(RegionalModelRunner.class);
			when(runner.getDistributionMeanY()).thenReturn(new ConcurrentHashMap<>(Map.of(
					"competitor", -2.0, "owner", 0.0)));
			when(runner.getMinUtility()).thenReturn(-10.0);
			when(runner.getMaxUtility()).thenReturn(10.0);
			when(cell.getCurrentUtility()).thenReturn(-2.0);

			for (String method : new String[] {"landUsechange", "landUsechangeNormalisedUtility"}) {
				for (Aft owner : new Aft[] {null, abandonedOwner, activeOwner}) {
					for (double utility : new double[] {-1.0, 0.0, 1.0}) {
						double candidateUtility = utility;
						Competitiveness.setCoupledUtilityProvider(new CompetitionUtilityProvider() {
							@Override public void refresh(java.util.Collection<Cell> cells) { }
							@Override public double utility(Cell c, Aft a) { return candidateUtility; }
						});
						for (boolean requirePositive : new boolean[] {false, true}) {
							ConfigLoader.config.require_positive_competitor_utility = requirePositive;
							boolean expected = !requirePositive || utility > 0;
							assertEquals(expected, changeAllowed(method, cell, owner, competitor, runner),
									method + ", owner=" + owner + ", utility=" + utility
											+ ", requirePositive=" + requirePositive);
						}
					}
				}
			}
		} finally {
			AftCategorised.useCategorisationGivIn = previousCategoryGiveIn;
			Competitiveness.setCoupledUtilityProvider(previousProvider);
			ConfigLoader.config = previousConfig;
		}
	}

	@Test
	void disablingFlagAlsoRemovesNormalisedUnmanagedZeroCutoff() throws Exception {
		Config previousConfig = ConfigLoader.config;
		CompetitionUtilityProvider previousProvider = Competitiveness.getCoupledUtilityProvider();
		try {
			ConfigLoader.config = new Config();
			ConfigLoader.config.coupled_with_plum = true;
			ConfigLoader.config.require_positive_competitor_utility = false;
			Competitiveness.setCoupledUtilityProvider(new CompetitionUtilityProvider() {
				@Override public void refresh(java.util.Collection<Cell> cells) { }
				@Override public double utility(Cell c, Aft a) { return -10.0; }
			});
			RegionalModelRunner runner = mock(RegionalModelRunner.class);
			when(runner.getMinUtility()).thenReturn(-10.0);
			when(runner.getMaxUtility()).thenReturn(10.0);
			assertTrue(changeAllowed("landUsechangeNormalisedUtility",
					mock(Cell.class), null, mock(Aft.class), runner));
		} finally {
			Competitiveness.setCoupledUtilityProvider(previousProvider);
			ConfigLoader.config = previousConfig;
		}
	}

	private boolean changeAllowed(String method, Cell cell, Aft owner, Aft competitor,
			RegionalModelRunner runner) throws Exception {
		Method change = Competitiveness.class.getDeclaredMethod(method,
				Cell.class, Aft.class, Aft.class, RegionalModelRunner.class);
		change.setAccessible(true);
		return (boolean) change.invoke(null, cell, owner, competitor, runner);
	}
}
