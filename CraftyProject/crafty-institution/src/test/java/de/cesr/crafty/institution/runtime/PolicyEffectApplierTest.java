package de.cesr.crafty.institution.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.crafty.Aft;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.institution.model.CraftyElementRef;
import de.cesr.crafty.institution.model.EffectType;
import de.cesr.crafty.institution.model.SpatialScope;

class PolicyEffectApplierTest {
	private static final SpatialScope ALL = new SpatialScope(SpatialScope.Type.ALL_CELLS, "");
	private Config originalConfig;

	@BeforeEach
	void setUpConfig() {
		originalConfig = ConfigLoader.config;
		ConfigLoader.config = new Config();
	}

	@AfterEach
	void restoreConfig() {
		ConfigLoader.config = originalConfig;
	}

	@Test
	void scalesAllEffectTypesForMultipleInstitutionsUsingOneGlobalValue() {
		ConfigLoader.config.institution_policy_multiplier = 0.25;
		Cell land = cell(1, "AF");
		PolicyEffectApplier firstInstitution = new PolicyEffectApplier(scope -> List.of(land));
		PolicyEffectApplier secondInstitution = new PolicyEffectApplier(scope -> List.of(land));
		List<CraftyElementRef> effects = List.of(
				new CraftyElementRef(EffectType.AFT, "AF", 2),
				new CraftyElementRef(EffectType.AFT, "Crop", 1),
				new CraftyElementRef(EffectType.SERVICE, "Food", 0.5),
				new CraftyElementRef(EffectType.CAPITAL, "AF:human", 3));

		firstInstitution.apply(effects, ignored -> 10, ALL);
		secondInstitution.apply(effects, ignored -> -2, ALL);

		assertEquals(4, land.getLandTax().get("AF"));
		assertEquals(2, land.getLandTax().get("Crop"));
		assertEquals(1, land.getServicesTax().get("Food"));
		assertEquals(0.06, land.getCapitalsAdjusment().get("human"), 1e-12);
	}

	@Test
	void combinesGlobalMultiplierWithEachInstitutionsStrength() {
		ConfigLoader.config.institution_policy_multiplier = 0.02;
		Cell land = cell(1, "AF");
		PolicyEffectApplier applier = new PolicyEffectApplier(scope -> List.of(land));
		List<CraftyElementRef> effects = List.of(
				new CraftyElementRef(EffectType.AFT, "AF", 1),
				new CraftyElementRef(EffectType.SERVICE, "Food", 2),
				new CraftyElementRef(EffectType.CAPITAL, "AF:human", 1));

		applier.apply(effects, ignored -> 10, ALL, 0.5);
		applier.apply(effects, ignored -> 10, ALL, 2.0);

		assertEquals(0.5, land.getLandTax().get("AF"), 1e-12);
		assertEquals(1.0, land.getServicesTax().get("Food"), 1e-12);
		assertEquals(0.005, land.getCapitalsAdjusment().get("human"), 1e-12);
	}

	@Test
	void rejectsInvalidInstitutionStrengthBeforeApplyingEffects() {
		Cell land = cell(1, "AF");
		PolicyEffectApplier applier = new PolicyEffectApplier(scope -> List.of(land));
		for (double strength : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY}) {
			assertThrows(IllegalArgumentException.class, () -> applier.apply(
					List.of(new CraftyElementRef(EffectType.AFT, "AF", 1)), ignored -> 3, ALL, strength));
		}
		assertEquals(0, land.getLandTax().size());
	}

	@Test
	void zeroMultiplierSuppressesAdjustmentsAndLargerValueAmplifiesThem() {
		Cell land = cell(1, "AF");
		PolicyEffectApplier applier = new PolicyEffectApplier(scope -> List.of(land));
		List<CraftyElementRef> effects = List.of(
				new CraftyElementRef(EffectType.AFT, "Crop", 1),
				new CraftyElementRef(EffectType.SERVICE, "Food", 1),
				new CraftyElementRef(EffectType.CAPITAL, "AF:human", 1));
		ConfigLoader.config.institution_policy_multiplier = 0;
		assertEquals(0, applier.apply(effects, ignored -> 3, ALL).applicationCount());
		assertEquals(0, land.getLandTax().size());
		assertEquals(0, land.getServicesTax().size());
		assertEquals(0, land.getCapitalsAdjusment().size());
		ConfigLoader.config.institution_policy_multiplier = 2;
		applier.apply(effects, ignored -> 3, ALL);
		assertEquals(6, land.getLandTax().get("Crop"));
		assertEquals(6, land.getServicesTax().get("Food"));
		assertEquals(0.06, land.getCapitalsAdjusment().get("human"), 1e-12);
	}

	@Test
	void rejectsInvalidMultiplierBeforeApplyingEffects() {
		Cell land = cell(1, "AF");
		PolicyEffectApplier applier = new PolicyEffectApplier(scope -> List.of(land));
		for (double value : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY}) {
			ConfigLoader.config.institution_policy_multiplier = value;
			assertThrows(IllegalArgumentException.class, () -> applier.apply(
					List.of(new CraftyElementRef(EffectType.AFT, "AF", 1)), ignored -> 3, ALL));
		}
		assertEquals(0, land.getLandTax().size());
	}

	@Test
	void appliesAftServiceAndCapitalEffectsOnlyToSelectedCells() {
		Cell af1 = cell(1, "AF");
		Cell af2 = cell(2, "AF");
		Cell woodland = cell(3, "CW");
		PolicyEffectApplier applier = new PolicyEffectApplier(scope -> List.of(af1, af2, woodland));

		PolicyApplicationResult result = applier.apply(List.of(
				new CraftyElementRef(EffectType.AFT, "AF", 2),
				new CraftyElementRef(EffectType.SERVICE, "Food", 0.5),
				new CraftyElementRef(EffectType.CAPITAL, "AF:human", 3)), ignored -> 10, ALL);

		assertEquals(3, result.selectedCellCount());
		assertEquals(8, result.applicationCount());
		assertEquals(3, result.applicationsByType().get(EffectType.AFT));
		assertEquals(3, result.applicationsByType().get(EffectType.SERVICE));
		assertEquals(2, result.applicationsByType().get(EffectType.CAPITAL));
		assertEquals(20, af1.getLandTax().get("AF"));
		assertEquals(20, woodland.getLandTax().get("AF"));
		assertEquals(5, woodland.getServicesTax().get("Food"));
		assertEquals(0.3, af2.getCapitalsAdjusment().get("human"), 1.0e-12);
		assertFalse(woodland.getCapitalsAdjusment().containsKey("human"));
	}

	@Test
	void makesOwnerAndCompetitorSubsidiesAvailableThroughoutScope() {
		Cell cropland = cell(1, "Crop");
		Cell agroforestry = cell(2, "AF");
		Cell unowned = new Cell(3, 0);
		Cell outsideScope = cell(4, "Crop");
		List<Cell> selected = List.of(cropland, agroforestry, unowned);
		PolicyEffectApplier applier = new PolicyEffectApplier(scope -> selected);

		applier.apply(List.of(new CraftyElementRef(EffectType.AFT, "Crop", 1)), ignored -> 2, ALL);
		applier.apply(List.of(new CraftyElementRef(EffectType.AFT, "AF", 0.5)), ignored -> 10, ALL);
		applier.apply(List.of(new CraftyElementRef(EffectType.AFT, "AF", 1)), ignored -> -1, ALL);

		for (Cell cell : selected) {
			assertEquals(2, cell.getLandTax().getOrDefault("Crop", 0d));
			assertEquals(4, cell.getLandTax().getOrDefault("AF", 0d));
		}
		// A takeover must not lose the subsidies available to either AFT.
		cropland.setOwner(new Aft("AF"));
		assertEquals(4, cropland.getLandTax().getOrDefault(cropland.getOwnerName(), 0d));
		assertEquals(2, cropland.getLandTax().getOrDefault("Crop", 0d));
		assertEquals(0, outsideScope.getLandTax().size());
	}

	@Test
	void supportsPerCellPolicyValuesForRegionalDelay() {
		Cell first = cell(1, "AF");
		Cell second = cell(2, "AF");
		PolicyEffectApplier applier = new PolicyEffectApplier(scope -> List.of(first, second));

		applier.apply(List.of(new CraftyElementRef(EffectType.SERVICE, "Food", 2)),
				cell -> cell.getX() == 1 ? 3 : 4, ALL);

		assertEquals(6, first.getServicesTax().get("Food"));
		assertEquals(8, second.getServicesTax().get("Food"));
	}

	@Test
	void rejectsNonCellExternalEffects() {
		PolicyEffectApplier applier = new PolicyEffectApplier(scope -> List.of(cell(1, "AF")));

		assertThrows(IllegalArgumentException.class, () -> applier.apply(
				List.of(new CraftyElementRef(EffectType.EXTERNAL, "signal", 1)), ignored -> 1, ALL));
	}

	@Test
	void accumulatesSignedAdjustmentsAndDoesNotCountZeroWeightEffects() {
		Cell cell = cell(1, "AF");
		PolicyEffectApplier applier = new PolicyEffectApplier(scope -> List.of(cell));
		List<CraftyElementRef> effects = List.of(
				new CraftyElementRef(EffectType.SERVICE, "Food", 1),
				new CraftyElementRef(EffectType.SERVICE, "Zero", 0));

		applier.apply(effects, ignored -> 4, ALL);
		PolicyApplicationResult result = applier.apply(effects, ignored -> -1.5, ALL);

		assertEquals(2.5, cell.getServicesTax().get("Food"));
		assertFalse(cell.getServicesTax().containsKey("Zero"));
		assertEquals(1, result.applicationCount());
	}

	private static Cell cell(int x, String owner) {
		Cell cell = new Cell(x, 0);
		cell.setOwner(new Aft(owner));
		return cell;
	}
}
