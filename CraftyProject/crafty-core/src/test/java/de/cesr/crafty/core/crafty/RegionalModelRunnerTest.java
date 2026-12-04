package de.cesr.crafty.core.crafty;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import de.cesr.crafty.core.ToyData;
import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.cli.CustomLogger;
import de.cesr.crafty.core.dataLoader.afts.AFTsLoader;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;
import de.cesr.crafty.core.output.ListenerByRegion;
import de.cesr.crafty.core.updaters.ServicesUpdater;
import de.cesr.crafty.core.updaters.SeedUpdater;
import de.cesr.crafty.core.updaters.Timestep;

class RegionalModelRunnerTest {

	private Object configBackup;
	private Object cellsLoaderRegionsBackup;
	private boolean cellsLoaderRegionalizationBackup;
	private Object hashAgentNbrRegionsBackup;
	@TempDir
	private Path tempDir;
	@BeforeEach
	void backupStatics() throws Exception {
		
		new ToyData().resetStaticState(tempDir);
		// ConfigLoader.config backup
		Field cfgField = findField(ConfigLoader.class, "config");
		cfgField.setAccessible(true);
		configBackup = cfgField.get(null);

		// CellsLoader.regions backup
		Field regionsField = findField(CellsLoader.class, "regions");
		regionsField.setAccessible(true);
		cellsLoaderRegionsBackup = regionsField.get(null);

		// CellsLoader.regionalisation backup
		Field regField = findField(CellsLoader.class, "regionalisation");
		regField.setAccessible(true);
		cellsLoaderRegionalizationBackup = (boolean) regField.get(null);

		// AFTsLoader.hashAgentNbrRegions backup (used by calculeDistributionMean)
		Field hField = findField(AFTsLoader.class, "hashAgentNbrRegions");
		hField.setAccessible(true);
		hashAgentNbrRegionsBackup = hField.get(null);
	}

	@AfterEach
	void restoreStatics() throws Exception {
		// restore ConfigLoader.config
		Field cfgField = findField(ConfigLoader.class, "config");
		cfgField.setAccessible(true);
		cfgField.set(null, configBackup);

		// restore CellsLoader.regions
		Field regionsField = findField(CellsLoader.class, "regions");
		regionsField.setAccessible(true);
		regionsField.set(null, cellsLoaderRegionsBackup);

		// restore CellsLoader.regionalisation
		Field regField = findField(CellsLoader.class, "regionalisation");
		regField.setAccessible(true);
		regField.set(null, cellsLoaderRegionalizationBackup);

		// restore AFTsLoader.hashAgentNbrRegions
		Field hField = findField(AFTsLoader.class, "hashAgentNbrRegions");
		hField.setAccessible(true);
		hField.set(null, hashAgentNbrRegionsBackup);
	}
	
    @AfterEach
    void tearDown() {
    	CustomLogger.shutdownRunFileLoggers();
    }

	@Test
	void constructor_initialisesDistributionMeanForAllYears() throws Exception {
		try (MockedStatic<Timestep> ts = Mockito.mockStatic(Timestep.class);
				MockedConstruction<ListenerByRegion> lb = Mockito.mockConstruction(ListenerByRegion.class)) {

			ts.when(Timestep::getStartYear).thenReturn(2000);
			ts.when(Timestep::getEndtYear).thenReturn(2002);

			Region region = mockRegion("R1", new ConcurrentHashMap<>(), 0);

			installRegion("R1", region);

			RegionalModelRunner r = new RegionalModelRunner("R1");

			assertNotNull(r.getDistributionMean().get(2000));
			assertNotNull(r.getDistributionMean().get(2001));
			assertNotNull(r.getDistributionMean().get(2002));
		}
	}

	@Test
	void regionalSupply_sumsCurrentProdAcrossCells_andCallsProductivityCalculation() throws Exception {
		try (MockedStatic<Timestep> ts = Mockito.mockStatic(Timestep.class);
				MockedStatic<ServiceSet> ss = Mockito.mockStatic(ServiceSet.class);
				MockedConstruction<ListenerByRegion> lb = Mockito.mockConstruction(ListenerByRegion.class)) {

			ts.when(Timestep::getStartYear).thenReturn(2000);
			ts.when(Timestep::getEndtYear).thenReturn(2000);

			ss.when(ServiceSet::getServicesList).thenReturn(java.util.List.of("S1", "S2"));

			// force the executor path (doesn't matter much; both call
			// calculateCurrentProductivity)
			setStaticBoolean(CellsLoader.class, "regionalisation", false);

			// Cells
			Cell c1 = mock(Cell.class);
			double[] currentProd= {1,2};
			when(c1.getCurrentProd()).thenReturn(currentProd);
			double[] currentProd2= {3,4};
			Cell c2 = mock(Cell.class);
			when(c2.getCurrentProd()).thenReturn(currentProd2);

			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>();
			cells.put("0,0", c1);
			cells.put("1,1", c2);

			Region region = new Region("R1");
			region.setCells(cells);
			CellsLoader.regions.put("R1",region);
			RegionalModelRunner r = new RegionalModelRunner("R1");
			r.regionalSupply();

			assertEquals(4.0, r.getRegionalSupply().get("S1"), 1e-12);
			assertEquals(6.0, r.getRegionalSupply().get("S2"), 1e-12);

			verify(c1, times(1)).calculateCurrentProductivity();
			verify(c2, times(1)).calculateCurrentProductivity();
		}
	}

	@Test
	void utilitytyForAll_usesOnlyMarginalUtilityWhenCellTaxesAreDisabled() throws Exception {
		try (MockedStatic<Timestep> ts = Mockito.mockStatic(Timestep.class);
				MockedStatic<ServiceSet> ss = Mockito.mockStatic(ServiceSet.class);
				MockedConstruction<ListenerByRegion> lb = Mockito.mockConstruction(ListenerByRegion.class)) {

			ts.when(Timestep::getStartYear).thenReturn(2000);
			ts.when(Timestep::getEndtYear).thenReturn(2000);

			ss.when(ServiceSet::getServicesList).thenReturn(java.util.List.of("S1"));

			Cell c = spy(new Cell(0, 0));
			Cell cNull = new Cell(1, 1);

			Aft owner = mock(Aft.class);
			when(owner.isInteract()).thenReturn(true);

			setField(c, "owner", owner);
			setField(cNull, "owner", null);

			// productivity(owner,"S1") = 10
			doReturn(10.0).when(c).productivity(owner, "S1");

			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>();
			cells.put("0,0", c);
			cells.put("1,1", cNull);

			Region region = mockRegion("R1", cells, cells.size());
			installRegion("R1", region);

			RegionalModelRunner r = new RegionalModelRunner("R1");
			r.getMarginal().put("S1", 0.5);

			invokePrivate(r, "utilitytyForAll");

			// u = marginal * productivity = 0.5 * 10 = 5
			assertEquals(5.0, c.getCurrentUtility(), 1e-12);
			assertEquals(0.0, cNull.getCurrentUtility(), 1e-12);
		}
	}

	@Test
	void normalCompetitionRefreshesOwnerUtilitiesAfterEachMarginalUpdate() throws Exception {
		ConfigLoader.config = new Config();
		ConfigLoader.config.coupled_with_plum = false;
		ConfigLoader.config.marginal_utility_calculations_per_tick = 2;
		ConfigLoader.config.use_relative_marginal_utility = false;
		try (MockedStatic<Timestep> time = Mockito.mockStatic(Timestep.class);
				MockedStatic<ServiceSet> services = Mockito.mockStatic(ServiceSet.class);
				MockedStatic<ServicesUpdater> serviceInputs = Mockito.mockStatic(ServicesUpdater.class);
				MockedStatic<SeedUpdater> seeds = Mockito.mockStatic(SeedUpdater.class);
				MockedStatic<AFTsLoader> afts = Mockito.mockStatic(AFTsLoader.class);
				MockedStatic<Competitiveness> competitiveness = Mockito.mockStatic(Competitiveness.class);
				MockedConstruction<ListenerByRegion> listeners = Mockito.mockConstruction(ListenerByRegion.class)) {
			time.when(Timestep::getStartYear).thenReturn(2000);
			time.when(Timestep::getEndtYear).thenReturn(2000);
			time.when(Timestep::getCurrentYear).thenReturn(2000);
			services.when(ServiceSet::getServicesList).thenReturn(java.util.List.of("S1"));
			services.when(ServiceSet::getPenalise_Oversupply).thenReturn(new ConcurrentHashMap<>(Map.of("S1", true)));
			serviceInputs.when(ServicesUpdater::getDemandByRegions).thenReturn(Map.of("R1", Map.of("S1", 10.0)));
			serviceInputs.when(ServicesUpdater::getWeightByRegions).thenReturn(Map.of("R1", Map.of("S1", 1.0)));
			afts.when(AFTsLoader::getActivateAFTsHash).thenReturn(new ConcurrentHashMap<>());

			Aft owner = mock(Aft.class);
			when(owner.isActive()).thenReturn(true);
			when(owner.isInteract()).thenReturn(true);
			Cell first = competitionCell(0, owner);
			Cell second = competitionCell(1, owner);
			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>(Map.of("0,0", first, "1,0", second));
			Region region = new Region("R1");
			region.setCells(cells);
			installRegion("R1", region);
			seeds.when(() -> SeedUpdater.selectSeed(any(), any(), anyDouble(), anyBoolean(), anyInt()))
					.thenReturn(java.util.List.of(first, second));

			RegionalModelRunner runner = new RegionalModelRunner("R1");
			runner.setRegionalSupply(new ConcurrentHashMap<>(Map.of("S1", 2.0)));
			runner.getMarginal().put("S1", 8.0);
			invokePrivate(runner, "competition");

			org.mockito.ArgumentCaptor<Double> firstUtilities = org.mockito.ArgumentCaptor.forClass(Double.class);
			verify(first, times(2)).setCurrentUtility(firstUtilities.capture());
			assertEquals(java.util.List.of(7.0, 6.0), firstUtilities.getAllValues());
			assertEquals(6.0, first.getCurrentUtility(), 1e-12);
			assertEquals(6.0, second.getCurrentUtility(), 1e-12);
			assertEquals(6.0, runner.getMarginal().get("S1"), 1e-12);
		}
	}

	private static Cell competitionCell(int x, Aft owner) {
		Cell base = new Cell(x, 0);
		base.setOwner(owner);
		base.setCurrentUtility(8.0);
		base.getCurrentProd()[0] = 1.0;
		Cell cell = spy(base);
		doReturn(1.0).when(cell).productivity(owner, "S1");
		doAnswer(invocation -> {
			cell.getCurrentProd()[0] = 2.0;
			return null;
		}).when(cell).calculateCurrentProductivity();
		return cell;
	}

	@Test
	void calculeMaxMinUtility_setsMinAndMax() throws Exception {
		try (MockedStatic<Timestep> ts = Mockito.mockStatic(Timestep.class);
				MockedStatic<ServiceSet> ss = Mockito.mockStatic(ServiceSet.class);
				MockedConstruction<ListenerByRegion> lb = Mockito.mockConstruction(ListenerByRegion.class)) {

			ts.when(Timestep::getStartYear).thenReturn(2000);
			ts.when(Timestep::getEndtYear).thenReturn(2000);

			ss.when(ServiceSet::getServicesList).thenReturn(java.util.List.of("S1"));

			Cell c1 = new Cell(0, 0);
			Cell c2 = new Cell(1, 1);
			c1.setCurrentUtility(3.0);
			c2.setCurrentUtility(-1.0);

			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>();
			cells.put("0,0", c1);
			cells.put("1,1", c2);

			Region region = mockRegion("R1", cells, cells.size());
			installRegion("R1", region);

			RegionalModelRunner r = new RegionalModelRunner("R1");
			invokePrivate(r, "computeMaxMinUtility");

			assertEquals(-1.0, r.getMinUtility(), 1e-12);
			assertEquals(3.0, r.getMaxUtility(), 1e-12);
		}
	}

	@Test
	void calculeMarginal_computesExpectedMarginal_withAveraging() throws Exception {
		try (MockedStatic<Timestep> ts = Mockito.mockStatic(Timestep.class);
				MockedStatic<ServiceSet> ss = Mockito.mockStatic(ServiceSet.class);
				MockedStatic<ServicesUpdater> su = Mockito.mockStatic(ServicesUpdater.class);
				MockedConstruction<ListenerByRegion> lb = Mockito.mockConstruction(ListenerByRegion.class)) {

			ts.when(Timestep::getStartYear).thenReturn(2000);
			ts.when(Timestep::getEndtYear).thenReturn(2000);

			ss.when(ServiceSet::getServicesList).thenReturn(java.util.List.of("S1"));
			ss.when(ServiceSet::getPenalise_Oversupply).thenReturn(new ConcurrentHashMap<>(Map.of("S1", false)));

			// demand & weight by region
			Map<String, Map<String, Double>> demandByRegions = Map.of("R1", Map.of("S1", 100.0));
			Map<String, Map<String, Double>> weightByRegions = Map.of("R1", Map.of("S1", 0.5));
			su.when(ServicesUpdater::getDemandByRegions).thenReturn(demandByRegions);
			su.when(ServicesUpdater::getWeightByRegions).thenReturn(weightByRegions);

			// config flag
			Object cfg = ensureConfigInstance();
			setField(cfg, "averaged_residual_demand_per_cell", true);

			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>();
			// Only need size
			Region region = mockRegion("R1", cells, 10);
			installRegion("R1", region);

			RegionalModelRunner r = new RegionalModelRunner("R1");
			r.setRegionalSupply(new ConcurrentHashMap<>(Map.of("S1", 80.0))); // supply=80

			invokePrivate(r, "computeMarginal");

			// residual = 100-80=20
			// averaged per cell (10): 2
			// * weight 0.5 => 1
			// / demand 100 => 0.01
			assertEquals(0.01, r.getMarginal().get("S1"), 1e-12);
		}
	}

	@Test
	void calculeDistributionMean_sumsUtilityDividedByAgentCount_andAddsZerosForMissingAfts() throws Exception {
		try (MockedStatic<Timestep> ts = Mockito.mockStatic(Timestep.class);
				MockedStatic<ServiceSet> ss = Mockito.mockStatic(ServiceSet.class);
				MockedStatic<AFTsLoader> al = Mockito.mockStatic(AFTsLoader.class);
				MockedConstruction<ListenerByRegion> lb = Mockito.mockConstruction(ListenerByRegion.class)) {

			ts.when(Timestep::getStartYear).thenReturn(2000);
			ts.when(Timestep::getEndtYear).thenReturn(2001);
			ts.when(Timestep::getCurrentYear).thenReturn(2001);

			ss.when(ServiceSet::getServicesList).thenReturn(java.util.List.of("S1"));

			// owner AFT
			Aft owner = mock(Aft.class);
			when(owner.getLabel()).thenReturn("A1");

			// other active AFT (to check computeIfAbsent -> 0)
			Aft other = mock(Aft.class);
			when(other.getLabel()).thenReturn("A2");

			// region cells
			Cell c1 = new Cell(0, 0);
			Cell c2 = new Cell(1, 1);
			setField(c1, "owner", owner);
			setField(c2, "owner", owner);
			c1.setCurrentUtility(10.0);
			c2.setCurrentUtility(6.0);

			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>();
			cells.put("0,0", c1);
			cells.put("1,1", c2);

			Region region = mockRegion("R1", cells, cells.size());
			installRegion("R1", region);

			// hashAgentNbrRegions: for region R1, label A1 -> 2 (so each utility divided by
			// 2)
			ConcurrentHashMap<String, ConcurrentHashMap<String, Integer>> hashNbr = new ConcurrentHashMap<>();
			hashNbr.put("R1", new ConcurrentHashMap<>(Map.of("A1", 2)));
			setStaticField(AFTsLoader.class, "hashAgentNbrRegions", hashNbr);

			// active AFTs
			ConcurrentHashMap<String, Aft> active = new ConcurrentHashMap<>();
			active.put("A1", owner);
			active.put("A2", other);
			al.when(AFTsLoader::getActivateAFTsHash).thenReturn(active);

			RegionalModelRunner r = new RegionalModelRunner("R1");

			invokePrivate(r, "computeDistributionMean");

			double meanOwner = r.getDistributionMean().get(2001).get(owner.getLabel());
			double meanOther = r.getDistributionMean().get(2001).get(other.getLabel());

			// 10/2 + 6/2 = 8
			assertEquals(8.0, meanOwner, 1e-12);
			assertEquals(0.0, meanOther, 1e-12);
		}
	}

	@Test
	void servicePolicyUsesOnePercentOfCurrentDemandInBothUtilityPaths() throws Exception {
		ConfigLoader.config = new Config();
		ConfigLoader.config.use_cell_level_taxes = true;
		try (MockedStatic<Timestep> ts = Mockito.mockStatic(Timestep.class);
				MockedStatic<ServiceSet> services = Mockito.mockStatic(ServiceSet.class);
				MockedStatic<ServicesUpdater> inputs = Mockito.mockStatic(ServicesUpdater.class);
				MockedConstruction<ListenerByRegion> listeners = Mockito.mockConstruction(ListenerByRegion.class)) {
			ts.when(Timestep::getStartYear).thenReturn(2000);
			ts.when(Timestep::getEndtYear).thenReturn(2001);
			services.when(ServiceSet::getServicesList).thenReturn(java.util.List.of("Solar"));
			ConcurrentHashMap<String, Boolean> penaliseOversupply = new ConcurrentHashMap<>(Map.of("Solar", true));
			services.when(ServiceSet::getPenalise_Oversupply).thenReturn(penaliseOversupply);
			Map<String, Double> demand = new java.util.HashMap<>(Map.of("Solar", 100.0));
			inputs.when(ServicesUpdater::getDemandByRegions).thenReturn(Map.of("R1", demand));
			inputs.when(ServicesUpdater::getWeightByRegions).thenReturn(Map.of("R1", Map.of("Solar", 2.0)));

			Aft owner = mock(Aft.class);
			when(owner.isInteract()).thenReturn(true);
			when(owner.getLabel()).thenReturn("producer");
			Cell cell = spy(new Cell(0, 0));
			setField(cell, "owner", owner);
			doReturn(3.0).when(cell).productivity(owner, "Solar");
			cell.getServicesTax().put("Solar", 2.0);
			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>(Map.of("0,0", cell));
			installRegion("R1", mockRegion("R1", cells, 2));
			RegionalModelRunner runner = new RegionalModelRunner("R1");
			runner.setRegionalSupply(new ConcurrentHashMap<>(Map.of("Solar", 110.0)));

			for (boolean relative : new boolean[] {false, true}) {
				for (boolean averaged : new boolean[] {false, true}) {
					ConfigLoader.config.use_relative_marginal_utility = relative;
					ConfigLoader.config.averaged_residual_demand_per_cell = averaged;
					invokePrivate(runner, "computeMarginal");
					// 10% oversupply and two policy units: -10 + 2% of 100 = -8.
					double expected = -8.0 * 2.0 * 3.0 / (relative ? 100.0 : 1.0)
							/ (averaged ? 2.0 : 1.0);
					invokePrivate(runner, "utilitytyForAll");
					assertEquals(expected, cell.getCurrentUtility(), 1e-12);
					assertEquals(expected, Competitiveness.utility(cell, owner, runner), 1e-12);
				}
			}

			ConfigLoader.config.use_relative_marginal_utility = true;
			ConfigLoader.config.averaged_residual_demand_per_cell = false;
			cell.getServicesTax().put("Solar", -1.0);
			runner.getRegionalSupply().put("Solar", 100.0);
			invokePrivate(runner, "computeMarginal");
			assertEquals(-0.06, Competitiveness.utility(cell, owner, runner), 1e-12);
			// The policy remains in force even when oversupply is not penalised.
			penaliseOversupply.put("Solar", false);
			cell.getServicesTax().put("Solar", 1.0);
			runner.getRegionalSupply().put("Solar", 110.0);
			invokePrivate(runner, "computeMarginal");
			assertEquals(0.06, Competitiveness.utility(cell, owner, runner), 1e-12);
			// Absolute utility scales the policy with this year's demand.
			ConfigLoader.config.use_relative_marginal_utility = false;
			demand.put("Solar", 50.0);
			runner.getRegionalSupply().put("Solar", 50.0);
			invokePrivate(runner, "computeMarginal");
			assertEquals(3.0, Competitiveness.utility(cell, owner, runner), 1e-12);
			// Demand is current, not the initial gap; no percentage unit exists at zero demand.
			demand.put("Solar", 0.0);
			runner.getRegionalSupply().put("Solar", 0.0);
			invokePrivate(runner, "computeMarginal");
			assertEquals(0.0, Competitiveness.utility(cell, owner, runner), 1e-12);
		}
	}

	@Test
	void landPoliciesUseSharedRegionalUnitAndZeroPoliciesMatchReference() throws Exception {
		ConfigLoader.config = new Config();
		ConfigLoader.config.use_relative_marginal_utility = true;
		try (MockedStatic<Timestep> ts = Mockito.mockStatic(Timestep.class);
				MockedStatic<ServiceSet> services = Mockito.mockStatic(ServiceSet.class);
				MockedStatic<ServicesUpdater> inputs = Mockito.mockStatic(ServicesUpdater.class);
				MockedConstruction<ListenerByRegion> lb = Mockito.mockConstruction(ListenerByRegion.class)) {
			ts.when(Timestep::getStartYear).thenReturn(2000);
			ts.when(Timestep::getEndtYear).thenReturn(2002);
			services.when(ServiceSet::getServicesList).thenReturn(java.util.List.of("Solar"));
			services.when(ServiceSet::getPenalise_Oversupply)
					.thenReturn(new ConcurrentHashMap<>(Map.of("Solar", true)));
			Map<String, Double> demand = new java.util.HashMap<>(Map.of("Solar", 100.0));
			Map<String, Double> weight = new java.util.HashMap<>(Map.of("Solar", 2.0));
			inputs.when(ServicesUpdater::getDemandByRegions).thenReturn(Map.of("R1", demand));
			inputs.when(ServicesUpdater::getWeightByRegions).thenReturn(Map.of("R1", weight));
			Aft owner = mock(Aft.class);
			Aft absent = mock(Aft.class);
			when(owner.getLabel()).thenReturn("owner");
			when(owner.isInteract()).thenReturn(true);
			when(absent.getLabel()).thenReturn("absent");
			when(absent.isInteract()).thenReturn(true);
			Cell first = spy(new Cell(0, 0));
			Cell second = spy(new Cell(1, 1));
			Cell unowned = new Cell(2, 2);
			setField(first, "owner", owner);
			setField(second, "owner", owner);
			doReturn(2.0).when(first).productivity(owner, "Solar");
			doReturn(4.0).when(second).productivity(owner, "Solar");
			doReturn(5.0).when(first).productivity(absent, "Solar");
			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>(Map.of(
					"0,0", first, "1,1", second, "2,2", unowned));
			installRegion("R1", mockRegion("R1", cells, 3));
			RegionalModelRunner runner = new RegionalModelRunner("R1");
			runner.setRegionalSupply(new ConcurrentHashMap<>(Map.of("Solar", 110.0)));
			invokePrivate(runner, "computeMarginal");
			invokePrivate(runner, "computeLandPolicyUnit");
			// Mean of 0.02*2 and 0.02*4 is 0.06. Unowned cells are excluded.
			first.getLandTax().put("owner", 2.0);
			first.getLandTax().put("absent", 2.0);
			assertEquals(0.12, runner.landPolicyAdjustment(first, owner), 1e-12);
			assertEquals(0.12, runner.landPolicyAdjustment(first, absent), 1e-12);
			ConfigLoader.config.use_cell_level_taxes = true;
			invokePrivate(runner, "utilitytyForAll");
			assertEquals(-0.28, first.getCurrentUtility(), 1e-12);
			assertEquals(-0.88, Competitiveness.utility(first, absent, runner), 1e-12);
			first.getLandTax().put("owner", -1.0);
			assertEquals(-0.06, runner.landPolicyAdjustment(first, owner), 1e-12);

			first.getLandTax().clear();
			ConfigLoader.config.use_cell_level_taxes = false;
			invokePrivate(runner, "utilitytyForAll");
			double referenceOwner = first.getCurrentUtility();
			double referenceCandidate = Competitiveness.utility(first, absent, runner);
			ConfigLoader.config.use_cell_level_taxes = true;
			invokePrivate(runner, "utilitytyForAll");
			assertEquals(referenceOwner, first.getCurrentUtility());
			assertEquals(referenceCandidate, Competitiveness.utility(first, absent, runner));
			assertEquals(0.0, unowned.getCurrentUtility());
			first.getLandTax().put("owner", 0.0);
			first.getLandTax().put("absent", 0.0);
			invokePrivate(runner, "utilitytyForAll");
			assertEquals(referenceOwner, first.getCurrentUtility());
			assertEquals(referenceCandidate, Competitiveness.utility(first, absent, runner));

			// Recalculation uses current weights, and a zero reference gives no bonus.
			weight.put("Solar", 4.0);
			invokePrivate(runner, "computeMarginal");
			invokePrivate(runner, "computeLandPolicyUnit");
			first.getLandTax().put("owner", 1.0);
			assertEquals(0.12, runner.landPolicyAdjustment(first, owner), 1e-12);
			demand.put("Solar", 0.0);
			invokePrivate(runner, "computeMarginal");
			invokePrivate(runner, "computeLandPolicyUnit");
			assertEquals(0.0, runner.landPolicyAdjustment(first, owner));
		}
	}

	// =========================================================
	// Helpers
	// =========================================================

	private static Region mockRegion(String name, ConcurrentHashMap<String, Cell> cells, int sizeOverride) {
		Region r = mock(Region.class);

		ConcurrentHashMap<String, Cell> cellsSpy = spy(cells);
		doReturn(sizeOverride).when(cellsSpy).size(); // <-- stub size on the map, not on Region

		when(r.getName()).thenReturn(name);
		when(r.getCells()).thenReturn(cellsSpy);

		return r;
	}

	@SuppressWarnings("unchecked")
	private static void installRegion(String regionName, Region region) throws Exception {
		Field regionsField = findField(CellsLoader.class, "regions");
		regionsField.setAccessible(true);

		Object regionsObj = regionsField.get(null);
		ConcurrentHashMap<String, Region> regions;
		if (regionsObj == null) {
			regions = new ConcurrentHashMap<>();
			regionsField.set(null, regions);
		} else {
			regions = (ConcurrentHashMap<String, Region>) regionsObj;
		}
		regions.put(regionName, region);
	}

	private static Object ensureConfigInstance() throws Exception {
		Field cfgField = findField(ConfigLoader.class, "config");
		cfgField.setAccessible(true);
		Object cfg = cfgField.get(null);
		if (cfg == null) {
			cfg = cfgField.getType().getDeclaredConstructor().newInstance();
			cfgField.set(null, cfg);
		}
		return cfg;
	}

	private static void invokePrivate(Object target, String methodName) throws Exception {
		Method m = target.getClass().getDeclaredMethod(methodName);
		m.setAccessible(true);
		m.invoke(target);
	}

	private static void setStaticBoolean(Class<?> cls, String fieldName, boolean value) throws Exception {
		Field f = findField(cls, fieldName);
		f.setAccessible(true);
		f.set(null, value);
	}

	private static void setStaticField(Class<?> cls, String fieldName, Object value) throws Exception {
		Field f = findField(cls, fieldName);
		f.setAccessible(true);
		f.set(null, value);
	}

	private static void setField(Object target, String fieldName, Object value) {
		try {
			Field f = findField(target.getClass(), fieldName);
			f.setAccessible(true);
			f.set(target, value);
		} catch (Exception e) {
			throw new RuntimeException("Failed to set field '" + fieldName + "'", e);
		}
	}

	private static Field findField(Class<?> type, String fieldName) throws NoSuchFieldException {
		Class<?> c = type;
		while (c != null) {
			try {
				return c.getDeclaredField(fieldName);
			} catch (NoSuchFieldException ignored) {
				c = c.getSuperclass();
			}
		}
		throw new NoSuchFieldException(fieldName);
	}
}
