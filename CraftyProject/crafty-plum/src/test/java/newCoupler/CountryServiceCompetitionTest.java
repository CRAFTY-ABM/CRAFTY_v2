package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.cesr.crafty.core.crafty.Aft;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.core.crafty.ManagerTypes;
import de.cesr.crafty.core.crafty.Region;
import de.cesr.crafty.core.crafty.Service;
import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;

class CountryServiceCompetitionTest {
	@Test
	void countryPriceModeUsesLocalPricesWithoutProductionGapFeedback() {
		List<String> previous = new ArrayList<>(ServiceSet.getServicesList());
		try {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().add("Food");
			Aft farmer = new Aft("Farmer");
			farmer.setType(ManagerTypes.AFT);
			farmer.getProductivityLevel().put("Food", 1.0);
			farmer.getSensByService().put("Food", Map.of("Land", 1.0));
			Cell germany = cell(0, "DE", farmer, 10.0);
			Cell france = cell(1, "FR", farmer, 10.0);
			var calibration = ServiceFactorCalibration.calculate(
					Map.of("Germany", Map.of("Food", 10.0), "France", Map.of("Food", 10.0)),
					Map.of("Germany", Map.of("Food", 10.0), "France", Map.of("Food", 10.0)),
					new ServiceFactorCalibration.Thresholds(1e-8, 1e-8, 1e-6, 1e6));
			var settings = new CompetitionSettings(1.0, CompetitionSettings.SignalMode.COUNTRY_PRICE);
			var competition = new CountryServiceCompetition(Map.of("DE", "Germany", "FR", "France"), settings);
			competition.setYearSignals(2021,
					Map.of("Germany", Map.of("Food", 10.0), "France", Map.of("Food", 20.0)),
					Map.of("Food", 1.2), Map.of("Germany", Map.of("Food", 1.1),
							"France", Map.of("Food", 1.5)), calibration);
			competition.refresh(List.of(germany, france));
			assertEquals(11.0, competition.utility(germany, farmer), 1e-9);
			assertEquals(15.0, competition.utility(france, farmer), 1e-9);
			france.getCapitals().put("Land", 20.0);
			competition.refresh(List.of(germany, france));
			assertEquals(30.0, competition.utility(france, farmer), 1e-9);
			assertEquals("1.5", utilityRow(competition.averageOwnerUtilityRows(), "France", "Food").get(5));
			assertEquals("", utilityRow(competition.averageOwnerUtilityRows(), "EU", "Food").get(5));
		} finally {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().addAll(previous);
		}
	}

	@Test
	void countryPriceGapModeRaisesShortagesAndDiscountsSurpluses() {
		List<String> previous = new ArrayList<>(ServiceSet.getServicesList());
		try {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().add("Food");
			Aft farmer = new Aft("Farmer");
			farmer.setType(ManagerTypes.AFT);
			farmer.getProductivityLevel().put("Food", 1.0);
			farmer.getSensByService().put("Food", Map.of("Land", 1.0));
			Cell germany = cell(0, "DE", farmer, 10.0);
			Cell france = cell(1, "FR", farmer, 10.0);
			var baseline = Map.of("Germany", Map.of("Food", 10.0), "France", Map.of("Food", 10.0));
			var calibration = ServiceFactorCalibration.calculate(baseline, baseline,
					new ServiceFactorCalibration.Thresholds(1e-8, 1e-8, 1e-6, 1e6));
			var demand = Map.of("Germany", Map.of("Food", 5.0), "France", Map.of("Food", 20.0));
			var countryPrices = Map.of("Germany", Map.of("Food", 1.1), "France", Map.of("Food", 1.5));
			var competition = new CountryServiceCompetition(Map.of("DE", "Germany", "FR", "France"),
					new CompetitionSettings(1.0, CompetitionSettings.SignalMode.COUNTRY_PRICE_GAP));
			competition.setYearSignals(2021, demand, Map.of("Food", 1.2), countryPrices, calibration);
			competition.refresh(List.of(germany, france));
			assertEquals(1.1 * Math.exp(-0.5), competition.coefficientForCell(germany, "Food"), 1e-9);
			assertEquals(1.5 * Math.exp(0.5), competition.coefficientForCell(france, "Food"), 1e-9);
			assertEquals(10 * 1.5 * Math.exp(0.5), competition.utility(france, farmer), 1e-9);
			List<String> germanyRow = utilityRow(competition.averageOwnerUtilityRows(), "Germany", "Food");
			assertEquals("1.1", germanyRow.get(5));
			assertEquals(1.1 * Math.exp(-0.5), Double.parseDouble(germanyRow.get(6)), 1e-9);
			assertEquals("", utilityRow(competition.averageOwnerUtilityRows(), "EU", "Food").get(5));
			france.getCapitals().put("Land", 20.0);
			competition.refresh(List.of(germany, france));
			assertEquals(1.5, competition.coefficientForCell(france, "Food"), 1e-9);

			var priceOnlyAtZeroSensitivity = new CountryServiceCompetition(
					Map.of("DE", "Germany", "FR", "France"),
					new CompetitionSettings(0.0, CompetitionSettings.SignalMode.COUNTRY_PRICE_GAP));
			priceOnlyAtZeroSensitivity.setYearSignals(2021, demand, Map.of("Food", 1.2),
					countryPrices, calibration);
			priceOnlyAtZeroSensitivity.refresh(List.of(germany, france));
			assertEquals(1.1, priceOnlyAtZeroSensitivity.coefficientForCell(germany, "Food"), 1e-9);
			assertEquals(1.5, priceOnlyAtZeroSensitivity.coefficientForCell(france, "Food"), 1e-9);
		} finally {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().addAll(previous);
		}
	}

	@Test
	void sameGlobalPriceProducesDifferentCountryUtilitiesAndRefreshesAfterSupplyChange() {
		List<String> previous = new ArrayList<>(ServiceSet.getServicesList());
		try {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().add("Food");
			Aft farmer = new Aft("Farmer");
			farmer.setType(ManagerTypes.AFT);
			farmer.getProductivityLevel().put("Food", 1.0);
			farmer.getSensByService().put("Food", Map.of("Land", 1.0));
			Cell germany = cell(0, "DE", farmer, 10.0);
			Cell france = cell(1, "FR", farmer, 10.0);
			var calibration = ServiceFactorCalibration.calculate(
					Map.of("Germany", Map.of("Food", 10.0), "France", Map.of("Food", 10.0)),
					Map.of("Germany", Map.of("Food", 10.0), "France", Map.of("Food", 10.0)),
					new ServiceFactorCalibration.Thresholds(1e-8, 1e-8, 1e-6, 1e6));
			var competition = new CountryServiceCompetition(Map.of("DE", "Germany", "FR", "France"), 1.0);
			competition.setYearSignals(2021,
					Map.of("Germany", Map.of("Food", 10.0), "France", Map.of("Food", 20.0)),
					Map.of("Food", 1.5), calibration);
			competition.refresh(List.of(germany, france));
			assertEquals(15.0, competition.utility(germany, farmer), 1e-9);
			assertEquals(15.0 * Math.exp(0.5), competition.utility(france, farmer), 1e-9);
			france.getCapitals().put("Land", 20.0);
			competition.refresh(List.of(germany, france));
			assertEquals(30.0, competition.utility(france, farmer), 1e-9);
		} finally {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().addAll(previous);
		}
	}

	@Test
	void donorFactorGivesPositiveDemandPressureWhenBaselineCraftySupplyWasZero() {
		List<String> previous = new ArrayList<>(ServiceSet.getServicesList());
		try {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().add("Food");
			var calibration = ServiceFactorCalibration.calculate(
					Map.of("Germany", Map.of("Food", 10.0), "France", Map.of("Food", 5.0)),
					Map.of("Germany", Map.of("Food", 10.0), "France", Map.of("Food", 0.0)),
					new ServiceFactorCalibration.Thresholds(1e-8, 1e-8, 1e-6, 1e6));
			var competition = new CountryServiceCompetition(Map.of("FR", "France"), 1.0);
			competition.setYearSignals(2020, Map.of("France", Map.of("Food", 5.0)),
					Map.of("Food", 1.0), calibration);
			competition.refresh(List.of());
			assertEquals("2020", competition.diagnosticRows().get(0).get(0));
			assertEquals("5.0", competition.diagnosticRows().get(0).get(4));
			assertEquals("1.0", competition.diagnosticRows().get(0).get(7));
			assertTrue(competition.diagnosticRows().get(0).get(8).startsWith("2.718"));
		} finally {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().addAll(previous);
		}
	}

	@Test
	void servicesWithoutPlumMappingUseCraftyDemandAndUtilityWeight() {
		List<String> previous = new ArrayList<>(ServiceSet.getServicesList());
		Map<String, Region> previousRegions = Map.copyOf(CellsLoader.regions);
		Config previousConfig = ConfigLoader.config;
		try {
			ConfigLoader.config = new Config();
			ConfigLoader.config.use_relative_marginal_utility = true;
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().addAll(List.of("Food", "Biodiversity", "SolarEnergy", "Recreation"));
			Aft farmer = new Aft("Farmer");
			farmer.setType(ManagerTypes.AFT);
			for (String service : ServiceSet.getServicesList()) {
				farmer.getProductivityLevel().put(service, 1.0);
				farmer.getSensByService().put(service, Map.of("Land", 1.0));
			}
			Cell cell = cell(0, "AT", farmer, 10.0);
			Region region = new Region("EU");
			region.getCells().put("0,0", cell);
			for (String service : List.of("Biodiversity", "SolarEnergy", "Recreation")) {
				Service input = new Service(service);
				input.getDemands().put(2020, 10.0);
				input.getWeights().put(2020, 0.25);
				region.getServicesHash().put(service, input);
			}
			CellsLoader.regions.clear();
			CellsLoader.regions.put("EU", region);
			var calibration = ServiceFactorCalibration.calculate(
					Map.of("Austria", Map.of("Food", 10.0)), Map.of("Austria", Map.of("Food", 10.0)),
					new ServiceFactorCalibration.Thresholds(1e-8, 1e-8, 1e-6, 1e6));
			var competition = new CountryServiceCompetition(Map.of("AT", "Austria"), 1.0);
			competition.setYearSignals(2020, Map.of("Austria", Map.of("Food", 10.0)),
					Map.of("Food", 1.5), calibration);
			competition.refresh(List.of(cell));
			assertEquals(22.5, competition.utility(cell, farmer), 1e-9);
			for (List<String> row : competition.diagnosticRows()) {
				if (!row.get(2).equals("Food")) {
					assertEquals("UNMAPPED", row.get(9));
					assertEquals("", row.get(3));
					assertEquals("10.0", row.get(4));
					assertEquals("10.0", row.get(5));
					assertEquals("0.25", row.get(6));
					assertEquals("0.0", row.get(7));
					assertEquals("0.25", row.get(8));
				}
			}
			region.getServicesHash().get("SolarEnergy").getDemands().put(2021, 40.0);
			region.getServicesHash().get("SolarEnergy").getWeights().put(2021, 0.5);
			for (String service : List.of("Biodiversity", "Recreation")) {
				region.getServicesHash().get(service).getDemands().put(2021, 20.0);
				region.getServicesHash().get(service).getWeights().put(2021, 0.25);
			}
			competition.setYearSignals(2021, Map.of("Austria", Map.of("Food", 10.0)),
					Map.of("Food", 1.5), calibration);
			competition.refresh(List.of(cell));
			assertEquals(0.5 * Math.exp(0.75), Double.parseDouble(competition.diagnosticRows().stream()
					.filter(row -> row.get(2).equals("SolarEnergy")).findFirst().orElseThrow().get(8)), 1e-9);
		} finally {
			CellsLoader.regions.clear();
			CellsLoader.regions.putAll(previousRegions);
			ConfigLoader.config = previousConfig;
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().addAll(previous);
		}
	}

	@Test
	void mappedServiceMissingFromOneCountryStillFailsValidation() {
		List<String> previous = new ArrayList<>(ServiceSet.getServicesList());
		try {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().add("Food");
			var calibration = ServiceFactorCalibration.calculate(
					Map.of("Austria", Map.of("Food", 10.0), "France", Map.of("Food", 10.0)),
					Map.of("Austria", Map.of("Food", 10.0), "France", Map.of("Food", 10.0)),
					new ServiceFactorCalibration.Thresholds(1e-8, 1e-8, 1e-6, 1e6));
			var competition = new CountryServiceCompetition(Map.of("AT", "Austria", "FR", "France"), 1.0);
			assertThrows(IllegalArgumentException.class, () -> competition.setYearSignals(2020,
					Map.of("Austria", Map.of("Food", 10.0), "France", Map.of()),
					Map.of("Food", 1.0), calibration));
		} finally {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().addAll(previous);
		}
	}


	@Test
	void ownerUtilityAveragesUseActiveCellsAndServiceContributionsReconcile() {
		List<String> previous = new ArrayList<>(ServiceSet.getServicesList());
		try {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().addAll(List.of("Food", "Wood"));
			Aft farmer = new Aft("Farmer");
			farmer.setType(ManagerTypes.AFT);
			farmer.getProductivityLevel().put("Food", 1.0);
			farmer.getProductivityLevel().put("Wood", 2.0);
			farmer.getSensByService().put("Food", Map.of("Land", 1.0));
			farmer.getSensByService().put("Wood", Map.of("Land", 1.0));
			Cell germanyOne = cell(0, "DE", farmer, 10.0);
			Cell germanyTwo = cell(1, "DE", farmer, 20.0);
			Cell france = cell(2, "FR", farmer, 10.0);
			Cell abandoned = cell(3, "FR", null, 10.0);
			Map<String, Map<String, Double>> baseline = Map.of(
					"Germany", Map.of("Food", 30.0, "Wood", 60.0),
					"France", Map.of("Food", 10.0, "Wood", 20.0));
			var calibration = ServiceFactorCalibration.calculate(baseline, baseline,
					new ServiceFactorCalibration.Thresholds(1e-8, 1e-8, 1e-6, 1e6));
			var competition = new CountryServiceCompetition(Map.of("DE", "Germany", "FR", "France"), 1.0);
			competition.setYearSignals(2030,
					Map.of("Germany", Map.of("Food", 30.0, "Wood", 60.0),
							"France", Map.of("Food", 20.0, "Wood", 20.0)),
					Map.of("Food", 2.0, "Wood", 3.0), calibration);
			competition.refresh(List.of(germanyOne, germanyTwo, france, abandoned));
			assertEquals(List.of("Food", "Wood"), competition.mappedServices());
			assertEquals(2.0, competition.coefficientForCell(germanyOne, "Food"), 1e-9);
			assertEquals(3.0, competition.coefficientForCell(germanyOne, "Wood"), 1e-9);
			assertEquals(20.0, competition.ownerContributionForCell(germanyOne, "Food"), 1e-9);
			assertEquals(60.0, competition.ownerContributionForCell(germanyOne, "Wood"), 1e-9);
			assertEquals(competition.ownerContributionForCell(germanyOne, "Food")
					+ competition.ownerContributionForCell(germanyOne, "Wood"),
					competition.ownerUtilityForCell(germanyOne), 1e-9);
			assertTrue(competition.coefficientForCell(france, "Food")
					> competition.coefficientForCell(germanyOne, "Food"));
			assertTrue(Double.isNaN(competition.ownerContributionForCell(abandoned, "Food")));
			List<List<String>> rows = competition.averageOwnerUtilityRows();

			List<String> germanyTotal = utilityRow(rows, "Germany", "TOTAL");
			List<String> germanyFood = utilityRow(rows, "Germany", "Food");
			List<String> germanyWood = utilityRow(rows, "Germany", "Wood");
			List<String> euTotal = utilityRow(rows, "EU", "TOTAL");
			List<String> euFood = utilityRow(rows, "EU", "Food");
			List<String> euWood = utilityRow(rows, "EU", "Wood");
			assertEquals("2", germanyTotal.get(3));
			assertEquals("3", euTotal.get(3));
			assertEquals(15.0, Double.parseDouble(germanyFood.get(4)), 1e-9);
			assertEquals(2.0, Double.parseDouble(germanyFood.get(6)), 1e-9);
			assertEquals(30.0, Double.parseDouble(germanyFood.get(8)), 1e-9);
			assertEquals(90.0, Double.parseDouble(germanyWood.get(8)), 1e-9);
			assertEquals(120.0, Double.parseDouble(germanyTotal.get(8)), 1e-9);
			assertEquals(Double.parseDouble(euFood.get(8)) + Double.parseDouble(euWood.get(8)),
					Double.parseDouble(euTotal.get(8)), 1e-9);
			double directMean = (competition.utility(germanyOne, farmer)
					+ competition.utility(germanyTwo, farmer) + competition.utility(france, farmer)) / 3.0;
			assertEquals(directMean, Double.parseDouble(euTotal.get(8)), 1e-9);
			assertEquals("", euFood.get(6)); // no single country gap coefficient exists for EU
		} finally {
			ServiceSet.getServicesList().clear();
			ServiceSet.getServicesList().addAll(previous);
		}
	}

	private static List<String> utilityRow(List<List<String>> rows, String region, String service) {
		return rows.stream().filter(row -> row.get(1).equals(region) && row.get(2).equals(service))
				.findFirst().orElseThrow();
	}

	private static Cell cell(int x, String countryCode, Aft owner, double capital) {
		Cell cell = new Cell(x, 0);
		cell.setCurrentRegion(countryCode);
		cell.setOwner(owner);
		cell.getCapitals().put("Land", capital);
		return cell;
	}
}
