package de.cesr.crafty.core.updaters;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.crafty.Aft;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.core.crafty.Competitiveness;
import de.cesr.crafty.core.crafty.RegionalModelRunner;
import de.cesr.crafty.core.crafty.Region;
import de.cesr.crafty.core.dataLoader.afts.AFTsLoader;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.land.MaskLoader;
import de.cesr.crafty.core.dataLoader.land.MaskMetadata;
import de.cesr.crafty.core.utils.file.CsvTools;

class LandMaskUpdaterTest {

	@TempDir
	Path tmp;
	private double originalMostCompetitiveProbability;
	private long originalRandomSeed;

	@BeforeEach
	void resetState() {
		if (ConfigLoader.config == null) {
			ConfigLoader.config = new Config();
		}
		LandMaskUpdater.restrictions.clear();
		LandMaskUpdater.forcedAllowedAftLabels.clear();
		MaskLoader.mask_paths = new LinkedHashMap<>();
		MaskLoader.restriction_paths = new LinkedHashMap<>();
		MaskLoader.scenario_restriction_paths = new LinkedHashMap<>();
		MaskLoader.default_restriction_paths = new LinkedHashMap<>();
		MaskLoader.mask_metadata = new LinkedHashMap<>();
		if (CellsLoader.hashCell == null) {
			CellsLoader.hashCell = new ConcurrentHashMap<>();
		} else {
			CellsLoader.hashCell.clear();
		}
		originalMostCompetitiveProbability = ConfigLoader.config.most_competitive_aft_probability;
		originalRandomSeed = ConfigLoader.config.random_seed;
	}

	@AfterEach
	void restoreConfig() {
		ConfigLoader.config.most_competitive_aft_probability = originalMostCompetitiveProbability;
		ConfigLoader.config.random_seed = originalRandomSeed;
	}

	@Test
	void nonForcedMaskChangesMaskButNeverChangesOwner() throws Exception {
		String maskType = "Protected";
		int year = 2000;
		MaskLoader.mask_metadata.put(maskType, new MaskMetadata(maskType, false, 1, 0));

		Aft farm = mock(Aft.class);
		when(farm.getLabel()).thenReturn("Farm");
		CellState active = statefulCell(maskType, farm);
		CellState inactive = statefulCell(maskType, farm);
		CellsLoader.hashCell.put("1,2", active.cell);
		CellsLoader.hashCell.put("3,4", inactive.cell);

		Path csv = maskCsv("protected.csv", "1,2,1\n3,4,0\n");
		MaskLoader.mask_paths.put(maskType, new TreeMap<>(Map.of(year, csv)));

		try (MockedStatic<CellsLoader> cells = Mockito.mockStatic(CellsLoader.class)) {
			cells.when(() -> CellsLoader.getCell(1, 2)).thenReturn(active.cell);
			cells.when(() -> CellsLoader.getCell(3, 4)).thenReturn(inactive.cell);
			LandMaskUpdater.cellOneMaskUpdater(maskType, year);
		}

		assertEquals(maskType, active.maskType.get());
		assertSame(farm, active.owner.get());
		assertNull(inactive.maskType.get());
		assertSame(farm, inactive.owner.get(), "removing a mask must not erase land ownership");
	}

	@Test
	void forcedMaskUsesUniqueAllowedTargetFromRestrictionMap() throws Exception {
		String maskType = "UrbanControl";
		int year = 2000;
		MaskLoader.mask_metadata.put(maskType, new MaskMetadata(maskType, true, 1, 0));

		Path restriction = tmp.resolve("restriction.csv");
		MaskLoader.restriction_paths.put(maskType, new TreeMap<>(Map.of(year, restriction)));
		String[][] matrix = { { "", "Farm", "Urban" }, { "Farm", "0", "1" }, { "Urban", "0", "1" } };

		Aft farm = mock(Aft.class);
		when(farm.getLabel()).thenReturn("Farm");
		Aft urban = mock(Aft.class);
		when(urban.getLabel()).thenReturn("Urban");
		Map<String, Aft> afts = new ConcurrentHashMap<>(Map.of("Farm", farm, "Urban", urban));
		CellState cell = statefulCell(null, farm);
		CellsLoader.hashCell.put("1,2", cell.cell);
		Path csv = maskCsv("urban.csv", "1,2,1\n");
		MaskLoader.mask_paths.put(maskType, new TreeMap<>(Map.of(year, csv)));

		try (MockedStatic<Timestep> timestep = Mockito.mockStatic(Timestep.class);
				MockedStatic<CsvTools> csvTools = Mockito.mockStatic(CsvTools.class)) {
			timestep.when(Timestep::getCurrentYear).thenReturn(year);
			csvTools.when(() -> CsvTools.csvReader(restriction)).thenReturn(matrix);
			LandMaskUpdater.updateRestrections(maskType);
		}
		try (MockedStatic<Timestep> timestep = Mockito.mockStatic(Timestep.class);
				MockedStatic<CellsLoader> cells = Mockito.mockStatic(CellsLoader.class);
				MockedStatic<AFTsLoader> aftsLoader = Mockito.mockStatic(AFTsLoader.class)) {
			timestep.when(Timestep::getCurrentYear).thenReturn(year);
			cells.when(() -> CellsLoader.getCell(1, 2)).thenReturn(cell.cell);
			aftsLoader.when(AFTsLoader::getAftHash).thenReturn(afts);
			LandMaskUpdater.cellOneMaskUpdater(maskType, year);
		}

		assertEquals(List.of("Urban"), LandMaskUpdater.forcedAllowedAftLabels.get(maskType));
		assertEquals(maskType, cell.maskType.get());
		assertSame(urban, cell.owner.get());
		Mockito.verify(cell.cell).setOwnerLifeCounter(0);
	}

	@Test
	void singleTargetForcedMaskKeepsAnAlreadyAllowedOwner() throws Exception {
		String maskType = "Single";
		int year = 2000;
		MaskLoader.mask_metadata.put(maskType, new MaskMetadata(maskType, true, 1, 0));
		LandMaskUpdater.forcedAllowedAftLabels.put(maskType, List.of("Forest"));
		LandMaskUpdater.restrictions.put(maskType, new ConcurrentHashMap<>(Map.of("Forest_Forest", true)));
		Aft forest = mock(Aft.class);
		when(forest.getLabel()).thenReturn("Forest");
		CellState cell = statefulCell(null, forest);
		CellsLoader.hashCell.put("1,2", cell.cell);
		MaskLoader.mask_paths.put(maskType, new TreeMap<>(Map.of(year, maskCsv("single.csv", "1,2,1\n"))));

		try (MockedStatic<CellsLoader> cells = Mockito.mockStatic(CellsLoader.class)) {
			cells.when(() -> CellsLoader.getCell(1, 2)).thenReturn(cell.cell);
			LandMaskUpdater.cellOneMaskUpdater(maskType, year);
		}

		assertEquals(maskType, cell.maskType.get());
		assertSame(forest, cell.owner.get());
		Mockito.verify(cell.cell, Mockito.never()).setOwnerLifeCounter(anyInt());
	}

	@Test
	void multipleForcedTargetsAreRetainedForConfiguredSelection() {
		String maskType = "Ambiguous";
		int year = 2000;
		MaskLoader.mask_metadata.put(maskType, new MaskMetadata(maskType, true, 1, 0));
		Path restriction = tmp.resolve("ambiguous.csv");
		MaskLoader.restriction_paths.put(maskType, new TreeMap<>(Map.of(year, restriction)));
		String[][] matrix = { { "", "A", "B" }, { "A", "1", "0" }, { "B", "0", "1" } };

		try (MockedStatic<Timestep> timestep = Mockito.mockStatic(Timestep.class);
				MockedStatic<CsvTools> csvTools = Mockito.mockStatic(CsvTools.class)) {
			timestep.when(Timestep::getCurrentYear).thenReturn(year);
			csvTools.when(() -> CsvTools.csvReader(restriction)).thenReturn(matrix);
			LandMaskUpdater.updateRestrections(maskType);
		}

		assertEquals(List.of("A", "B"), LandMaskUpdater.forcedAllowedAftLabels.get(maskType));
	}

	@Test
	void multipleForcedTargetsUseReproducibleRandomSelectionWithoutNeighbors() {
		String maskType = "Multi";
		LandMaskUpdater.forcedAllowedAftLabels.put(maskType, List.of("A", "B"));
		LandMaskUpdater.restrictions.put(maskType, new ConcurrentHashMap<>(Map.of("A_A", true, "B_B", true)));
		ConfigLoader.config.most_competitive_aft_probability = 0.0;
		ConfigLoader.config.random_seed = 12345L;

		Aft a = mock(Aft.class);
		when(a.getLabel()).thenReturn("A");
		when(a.isInteract()).thenReturn(true);
		Aft b = mock(Aft.class);
		when(b.getLabel()).thenReturn("B");
		when(b.isInteract()).thenReturn(true);
		Map<String, Aft> afts = new ConcurrentHashMap<>(Map.of("A", a, "B", b));
		Cell cell = mock(Cell.class);

		try (MockedStatic<Timestep> timestep = Mockito.mockStatic(Timestep.class);
				MockedStatic<AFTsLoader> aftsLoader = Mockito.mockStatic(AFTsLoader.class, Mockito.CALLS_REAL_METHODS)) {
			timestep.when(Timestep::getCurrentYear).thenReturn(2000);
			aftsLoader.when(AFTsLoader::getAftHash).thenReturn(afts);
			Aft first = LandMaskUpdater.selectForcedOwner(cell, maskType, null);
			Aft second = LandMaskUpdater.selectForcedOwner(cell, maskType, null);
			assertSame(first, second);
			assertTrue(first == a || first == b);
		}
	}

	@Test
	void multipleForcedTargetsUseMostCompetitiveSelectionWhenConfigured() {
		String maskType = "Multi";
		LandMaskUpdater.forcedAllowedAftLabels.put(maskType, List.of("A", "B"));
		LandMaskUpdater.restrictions.put(maskType, new ConcurrentHashMap<>(Map.of("A_A", true, "B_B", true)));
		ConfigLoader.config.most_competitive_aft_probability = 1.0;

		Aft a = mock(Aft.class);
		when(a.getLabel()).thenReturn("A");
		when(a.isInteract()).thenReturn(true);
		Aft b = mock(Aft.class);
		when(b.getLabel()).thenReturn("B");
		when(b.isInteract()).thenReturn(true);
		Map<String, Aft> afts = new ConcurrentHashMap<>(Map.of("A", a, "B", b));
		Cell cell = mock(Cell.class);
		RegionalModelRunner runner = mock(RegionalModelRunner.class);

		try (MockedStatic<Timestep> timestep = Mockito.mockStatic(Timestep.class);
				MockedStatic<AFTsLoader> aftsLoader = Mockito.mockStatic(AFTsLoader.class);
				MockedStatic<Competitiveness> competitiveness = Mockito.mockStatic(Competitiveness.class)) {
			timestep.when(Timestep::getCurrentYear).thenReturn(2000);
			aftsLoader.when(AFTsLoader::getAftHash).thenReturn(afts);
			competitiveness.when(() -> Competitiveness.mostCompetitiveAgent(cell, List.of(a, b), runner)).thenReturn(b);

			assertSame(b, LandMaskUpdater.selectForcedOwner(cell, maskType, runner));
			competitiveness.verify(() -> Competitiveness.mostCompetitiveAgent(cell, List.of(a, b), runner));
		}
	}

	@Test
	void forcedSelectionKeepsAllowedOwnerAndUsesOnlyLegalRowTargets() {
		String maskType = "PA2";
		LandMaskUpdater.forcedAllowedAftLabels.put(maskType, List.of("Crop", "Forest", "Pasture"));
		LandMaskUpdater.restrictions.put(maskType, new ConcurrentHashMap<>(Map.of(
				"Crop_Crop", false, "Crop_Forest", true, "Crop_Pasture", false,
				"Forest_Forest", true, "Forest_Pasture", true, "Pasture_Pasture", true)));
		ConfigLoader.config.most_competitive_aft_probability = 1.0;

		Aft crop = mock(Aft.class);
		when(crop.getLabel()).thenReturn("Crop");
		Aft forest = mock(Aft.class);
		when(forest.getLabel()).thenReturn("Forest");
		when(forest.isInteract()).thenReturn(true);
		Aft pasture = mock(Aft.class);
		when(pasture.getLabel()).thenReturn("Pasture");
		when(pasture.isInteract()).thenReturn(true);
		Map<String, Aft> afts = new ConcurrentHashMap<>(Map.of("Crop", crop, "Forest", forest, "Pasture", pasture));
		CellState valid = statefulCell(maskType, forest);
		CellState invalid = statefulCell(maskType, crop);
		RegionalModelRunner runner = mock(RegionalModelRunner.class);

		try (MockedStatic<Timestep> timestep = Mockito.mockStatic(Timestep.class);
				MockedStatic<AFTsLoader> aftsLoader = Mockito.mockStatic(AFTsLoader.class);
				MockedStatic<Competitiveness> competitiveness = Mockito.mockStatic(Competitiveness.class)) {
			timestep.when(Timestep::getCurrentYear).thenReturn(2000);
			aftsLoader.when(AFTsLoader::getAftHash).thenReturn(afts);
			assertNull(LandMaskUpdater.selectForcedOwner(valid.cell, maskType, runner));
			competitiveness.verifyNoInteractions();
			competitiveness.when(() -> Competitiveness.mostCompetitiveAgent(invalid.cell, List.of(forest), runner))
					.thenReturn(forest);
			assertSame(forest, LandMaskUpdater.selectForcedOwner(invalid.cell, maskType, runner));
		}
	}

	@Test
	void forcedSelectionDoesNotUseAProhibitedTransition() {
		String maskType = "PA2";
		LandMaskUpdater.forcedAllowedAftLabels.put(maskType, List.of("Forest"));
		LandMaskUpdater.restrictions.put(maskType, new ConcurrentHashMap<>(Map.of(
				"Crop_Crop", false, "Crop_Forest", false, "Forest_Forest", true)));
		Aft crop = mock(Aft.class);
		when(crop.getLabel()).thenReturn("Crop");
		CellState cell = statefulCell(maskType, crop);
		assertNull(LandMaskUpdater.selectForcedOwner(cell.cell, maskType, null));
		assertSame(crop, cell.owner.get());
	}

	@Test
	void forcedPassChangesOnlyInvalidOrUnownedCellsAndLeavesAllowedOwnersInLaterYears() {
		String maskType = "PA2";
		MaskLoader.mask_metadata.put(maskType, new MaskMetadata(maskType, true, 1, 0));
		LandMaskUpdater.forcedAllowedAftLabels.put(maskType, List.of("Forest", "Pasture"));
		LandMaskUpdater.restrictions.put(maskType, new ConcurrentHashMap<>(Map.of(
				"Crop_Crop", false, "Crop_Forest", true, "Crop_Pasture", false,
				"Forest_Forest", true, "Pasture_Pasture", true)));
		ConfigLoader.config.most_competitive_aft_probability = 1.0;
		Aft crop = mock(Aft.class);
		when(crop.getLabel()).thenReturn("Crop");
		Aft forest = mock(Aft.class);
		when(forest.getLabel()).thenReturn("Forest");
		when(forest.isInteract()).thenReturn(true);
		Aft pasture = mock(Aft.class);
		when(pasture.getLabel()).thenReturn("Pasture");
		when(pasture.isInteract()).thenReturn(true);
		CellState allowed = statefulCell(maskType, forest);
		CellState invalid = statefulCell(maskType, crop);
		CellState unowned = statefulCell(maskType, null);
		Region region = mock(Region.class);
		when(region.getCells()).thenReturn(new ConcurrentHashMap<>(Map.of(
				"allowed", allowed.cell, "invalid", invalid.cell, "unowned", unowned.cell)));
		RegionalModelRunner runner = mock(RegionalModelRunner.class);
		runner.R = region;
		Map<String, Aft> afts = new ConcurrentHashMap<>(Map.of("Crop", crop, "Forest", forest, "Pasture", pasture));

		try (MockedStatic<Timestep> timestep = Mockito.mockStatic(Timestep.class);
				MockedStatic<AFTsLoader> aftsLoader = Mockito.mockStatic(AFTsLoader.class);
				MockedStatic<Competitiveness> competitiveness = Mockito.mockStatic(Competitiveness.class)) {
			timestep.when(Timestep::getCurrentYear).thenReturn(2000);
			aftsLoader.when(AFTsLoader::getAftHash).thenReturn(afts);
			competitiveness.when(() -> Competitiveness.mostCompetitiveAgent(invalid.cell, List.of(forest), runner))
					.thenReturn(forest);
			competitiveness.when(() -> Competitiveness.mostCompetitiveAgent(unowned.cell, List.of(forest, pasture), runner))
					.thenReturn(forest);

			assertEquals(2, LandMaskUpdater.applyForcedMasks(runner));
			assertSame(forest, allowed.owner.get());
			assertSame(forest, invalid.owner.get());
			assertSame(forest, unowned.owner.get());
			Mockito.verify(invalid.cell).setOwnerLifeCounter(0);
			Mockito.verify(unowned.cell).setOwnerLifeCounter(0);
			Mockito.verify(allowed.cell, Mockito.never()).setOwnerLifeCounter(anyInt());
			assertEquals(0, LandMaskUpdater.applyForcedMasks(runner));

			unowned.owner.set(null); // a later giveUp leaves the cell available for forcing next year
			timestep.when(Timestep::getCurrentYear).thenReturn(2001);
			assertEquals(1, LandMaskUpdater.applyForcedMasks(runner));
			assertSame(forest, unowned.owner.get());
		}
	}

	@Test
	void lowerPriorityNumberWinsWhenMasksOverlap() throws Exception {
		int year = 2000;
		MaskMetadata weak = new MaskMetadata("Weak", false, 5, 0);
		MaskMetadata strong = new MaskMetadata("Strong", false, 1, 1);
		MaskLoader.mask_metadata.put(weak.name(), weak);
		MaskLoader.mask_metadata.put(strong.name(), strong);
		MaskLoader.mask_paths.put(weak.name(), new TreeMap<>(Map.of(year, maskCsv("weak.csv", "1,2,1\n"))));
		MaskLoader.mask_paths.put(strong.name(), new TreeMap<>(Map.of(year, maskCsv("strong.csv", "1,2,1\n"))));

		CellState cell = statefulCell(null, null);
		CellsLoader.hashCell.put("1,2", cell.cell);
		try (MockedStatic<CellsLoader> cells = Mockito.mockStatic(CellsLoader.class)) {
			cells.when(() -> CellsLoader.getCell(anyInt(), anyInt())).thenReturn(cell.cell);
			LandMaskUpdater.applyMasks(year);
		}

		assertEquals("Strong", cell.maskType.get());
	}

	@Test
	void yearlyFilesReplaceEachMaskAndRetainedMasksStillCompeteByPriority() throws Exception {
		MaskMetadata urban = new MaskMetadata("Urban", false, 1, 0);
		MaskMetadata protectedArea = new MaskMetadata("PA", false, 2, 1);
		MaskLoader.mask_metadata.put(urban.name(), urban);
		MaskLoader.mask_metadata.put(protectedArea.name(), protectedArea);
		MaskLoader.mask_paths.put("Urban", new TreeMap<>(Map.of(
				2020, maskCsv("urban-2020.csv", 2020, "1,1,1\n2,2,1\n"),
				2021, maskCsv("urban-2021.csv", 2021, "2,2,1\n3,3,1\n"))));
		MaskLoader.mask_paths.put("PA", new TreeMap<>(Map.of(
				2020, maskCsv("pa-2020.csv", 2020, "1,1,1\n2,2,1\n3,3,1\n"))));

		CellState first = statefulCell(null, null);
		CellState second = statefulCell(null, null);
		CellState third = statefulCell(null, null);
		CellsLoader.hashCell.put("1,1", first.cell);
		CellsLoader.hashCell.put("2,2", second.cell);
		CellsLoader.hashCell.put("3,3", third.cell);
		try (MockedStatic<CellsLoader> cells = Mockito.mockStatic(CellsLoader.class)) {
			cells.when(() -> CellsLoader.getCell(1, 1)).thenReturn(first.cell);
			cells.when(() -> CellsLoader.getCell(2, 2)).thenReturn(second.cell);
			cells.when(() -> CellsLoader.getCell(3, 3)).thenReturn(third.cell);

			LandMaskUpdater.applyMasks(2020);
			assertEquals("Urban", first.maskType.get());
			assertEquals("Urban", second.maskType.get());
			assertEquals("PA", third.maskType.get());

			LandMaskUpdater.applyMasks(2021);
			assertEquals("PA", first.maskType.get(), "the retained PA mask wins when Urban drops the cell");
			assertEquals("Urban", second.maskType.get());
			assertEquals("Urban", third.maskType.get(), "Urban overrides the retained PA mask");

			LandMaskUpdater.applyMasks(2022);
			assertEquals("PA", first.maskType.get());
			assertEquals("Urban", second.maskType.get());
			assertEquals("Urban", third.maskType.get());
		}
	}

	@Test
	void invalidYearFileKeepsPreviousMaskUntilAValidUpdate() throws Exception {
		MaskLoader.mask_metadata.put("Urban", new MaskMetadata("Urban", false, 1, 0));
		MaskLoader.mask_paths.put("Urban", new TreeMap<>(Map.of(
				2020, maskCsv("urban-valid.csv", 2020, "1,1,1\n"),
				2021, maskCsv("urban-wrong-header.csv", 2020, "2,2,1\n"))));
		CellState first = statefulCell(null, null);
		CellState second = statefulCell(null, null);
		CellsLoader.hashCell.put("1,1", first.cell);
		CellsLoader.hashCell.put("2,2", second.cell);
		try (MockedStatic<CellsLoader> cells = Mockito.mockStatic(CellsLoader.class)) {
			cells.when(() -> CellsLoader.getCell(1, 1)).thenReturn(first.cell);
			cells.when(() -> CellsLoader.getCell(2, 2)).thenReturn(second.cell);
			LandMaskUpdater.applyMasks(2020);
			LandMaskUpdater.applyMasks(2021);
		}
		assertEquals("Urban", first.maskType.get());
		assertNull(second.maskType.get());
	}

	@Test
	void genericYearColumnIsAcceptedInYearlyMaskFile() throws Exception {
		MaskLoader.mask_metadata.put("PA", new MaskMetadata("PA", false, 1, 0));
		Path csv = tmp.resolve("PA_Mask_Year_2021.csv");
		Files.writeString(csv, "ID,X,Y,Year_\n0,1,1,1\n");
		MaskLoader.mask_paths.put("PA", new TreeMap<>(Map.of(2021, csv)));
		CellState cell = statefulCell(null, null);
		CellsLoader.hashCell.put("1,1", cell.cell);
		try (MockedStatic<CellsLoader> cells = Mockito.mockStatic(CellsLoader.class)) {
			cells.when(() -> CellsLoader.getCell(1, 1)).thenReturn(cell.cell);
			LandMaskUpdater.applyMasks(2021);
		}
		assertEquals("PA", cell.maskType.get());
	}

	@Test
	void maskAbsentFromMetadataIsIgnored() throws Exception {
		String maskType = "Unregistered";
		int year = 2000;
		CellState cell = statefulCell(null, null);
		Path csv = maskCsv("unregistered.csv", "1,2,1\n");
		MaskLoader.mask_paths.put(maskType, new TreeMap<>(Map.of(year, csv)));

		LandMaskUpdater.cellOneMaskUpdater(maskType, year);

		assertNull(cell.maskType.get());
	}

	@Test
	void missingRestrictionEntryDoesNotThrow() {
		assertDoesNotThrow(() -> LandMaskUpdater.updateRestrections("NoSuchMask"));
	}

	private Path maskCsv(String name, String rows) throws Exception {
		return maskCsv(name, 2000, rows);
	}

	private Path maskCsv(String name, int year, String rows) throws Exception {
		Path path = tmp.resolve(name);
		Files.writeString(path, "X,Y,Year_" + year + "\n" + rows);
		return path;
	}

	private static final class CellState {
		final Cell cell;
		final AtomicReference<String> maskType;
		final AtomicReference<Aft> owner;

		CellState(Cell cell, AtomicReference<String> maskType, AtomicReference<Aft> owner) {
			this.cell = cell;
			this.maskType = maskType;
			this.owner = owner;
		}
	}

	private static CellState statefulCell(String initialMaskType, Aft initialOwner) {
		AtomicReference<String> maskRef = new AtomicReference<>(initialMaskType);
		AtomicReference<Aft> ownerRef = new AtomicReference<>(initialOwner);
		Answer<Object> answer = invocation -> switch (invocation.getMethod().getName()) {
		case "getMaskType" -> maskRef.get();
		case "setMaskType" -> {
			maskRef.set(invocation.getArgument(0));
			yield null;
		}
		case "getOwner" -> ownerRef.get();
		case "setOwner" -> {
			ownerRef.set(invocation.getArgument(0));
			yield null;
		}
		default -> Mockito.RETURNS_DEFAULTS.answer(invocation);
		};
		Cell cell = mock(Cell.class, withSettings().defaultAnswer(answer));
		return new CellState(cell, maskRef, ownerRef);
	}
}
