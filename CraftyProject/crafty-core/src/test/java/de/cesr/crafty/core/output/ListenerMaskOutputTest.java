package de.cesr.crafty.core.output;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.land.MaskLoader;
import de.cesr.crafty.core.dataLoader.land.MaskMetadata;
import de.cesr.crafty.core.updaters.LandMaskUpdater;
import de.cesr.crafty.core.updaters.Timestep;

class ListenerMaskOutputTest {
	@TempDir Path output;

	@Test
	void mapYearFrequencyUsesSimulationYearsAndAllUsesEveryYear() {
		Config previousConfig = ConfigLoader.config;
		int previousStart = Timestep.getStartYear();
		int previousEnd = Timestep.getEndtYear();
		ArrayList<Integer> previousYears = Listener.yearsMapExporting;
		try {
			ConfigLoader.config = new Config();
			ConfigLoader.config.generate_map_output_files = true;
			ConfigLoader.config.map_output_frequency = 2;
			Timestep.setStartYear(2020);
			Timestep.setEndtYear(2024);
			Listener.yearsMapExporting = new ArrayList<>();
			Listener.initializeListExportingYearsMap();
			assertEquals(java.util.List.of(2020, 2022, 2024), Listener.yearsMapExporting);
			ConfigLoader.config.map_output_years = 1;
			Listener.yearsMapExporting.clear();
			Listener.initializeListExportingYearsMap();
			assertEquals(java.util.List.of(2020, 2021, 2022, 2023, 2024), Listener.yearsMapExporting);
		} finally {
			ConfigLoader.config = previousConfig;
			Timestep.setStartYear(previousStart);
			Timestep.setEndtYear(previousEnd);
			Listener.yearsMapExporting = previousYears;
		}
	}

	@Test
	void oneMapShowsEveryEffectiveMaskForEachYearEvenWithoutOwnerChanges() throws Exception {
		Config previousConfig = ConfigLoader.config;
		int previousYear = Timestep.getCurrentYear();
		int previousStartYear = Timestep.getStartYear();
		int previousEndYear = Timestep.getEndtYear();
		int previousMaxX = CellsLoader.maxX;
		int previousMaxY = CellsLoader.maxY;
		ConcurrentHashMap<String, Cell> previousCells = CellsLoader.hashCell;
		Map<String, MaskMetadata> previousMetadata = MaskLoader.mask_metadata;
		Map<String, TreeMap<Integer, Path>> previousPaths = MaskLoader.mask_paths;
		ArrayList<Integer> previousYears = Listener.yearsMapExporting;
		try {
			ConfigLoader.config = new Config();
			ConfigLoader.config.output_folder_name = output.toString();
			ConfigLoader.config.generate_map_output_files = false;
			ConfigLoader.config.map_png.enabled = true;
			ConfigLoader.config.map_png.single_value = java.util.List.of("forced_mask");
			ConfigLoader.config.map_output_years = new ArrayList<>(java.util.List.of(2020, 2021));
			CellsLoader.hashCell = new ConcurrentHashMap<>();
			CellsLoader.maxX = 5;
			CellsLoader.maxY = 5;
			CellsLoader.hashCell.put("1,1", new Cell(1, 1));
			CellsLoader.hashCell.put("2,1", new Cell(2, 1));
			CellsLoader.hashCell.put("3,1", new Cell(3, 1));
			MaskLoader.mask_metadata = new LinkedHashMap<>();
			MaskLoader.mask_metadata.put("Urban", new MaskMetadata("Urban", false, 1, 0));
			MaskLoader.mask_metadata.put("PA", new MaskMetadata("PA", false, 2, 1));
			MaskLoader.mask_paths = new LinkedHashMap<>();
			MaskLoader.mask_paths.put("Urban", new TreeMap<>(Map.of(
					2020, maskFile("urban-2020.csv", 2020, "1,1,1\n"),
					2021, maskFile("urban-2021.csv", 2021, "1,1,0\n"))));
			MaskLoader.mask_paths.put("PA", new TreeMap<>(Map.of(
					2020, maskFile("pa-2020.csv", 2020, "1,1,1\n2,1,1\n"))));
			Timestep.setStartYear(2020);
			Timestep.setEndtYear(2021);
			Listener.yearsMapExporting = new ArrayList<>();
			Listener.initializeListExportingYearsMap();
			assertEquals(java.util.List.of(2020, 2021), Listener.yearsMapExporting);

			Timestep.setCurrentYear(2020);
			LandMaskUpdater.applyMasks(2020);
			ConfigLoader.config.map_png.enabled = false;
			PngGenerator.generatePNGs();
			assertFalse(Files.exists(output.resolve("MapsPlots/masks/all_masks/all_masks_2020.png")));
			ConfigLoader.config.map_png.enabled = true;
			PngGenerator.generatePNGs();
			assertMap(2020, 0xFFE69F00, 0xFF0072B2);
			assertFalse(Files.exists(output.resolve("MapsPlots/singles_value_maps")));

			Timestep.setCurrentYear(2021);
			LandMaskUpdater.applyMasks(2021);
			PngGenerator.generatePNGs();
			assertMap(2021, 0xFF0072B2, 0xFF0072B2);
			assertTrue(Files.exists(output.resolve("MapsPlots/masks/all_masks/all_masks_2020.png")));
		} finally {
			ConfigLoader.config = previousConfig;
			Timestep.setCurrentYear(previousYear);
			Timestep.setStartYear(previousStartYear);
			Timestep.setEndtYear(previousEndYear);
			CellsLoader.maxX = previousMaxX;
			CellsLoader.maxY = previousMaxY;
			CellsLoader.hashCell = previousCells;
			MaskLoader.mask_metadata = previousMetadata;
			MaskLoader.mask_paths = previousPaths;
			Listener.yearsMapExporting = previousYears;
		}
	}

	private Path maskFile(String name, int year, String rows) throws Exception {
		Path path = output.resolve(name);
		Files.writeString(path, "X,Y,Year_" + year + "\n" + rows);
		return path;
	}

	private void assertMap(int year, int firstColor, int secondColor) throws Exception {
		Path path = output.resolve("MapsPlots/masks/all_masks/all_masks_" + year + ".png");
		BufferedImage image = ImageIO.read(path.toFile());
		assertNotNull(image, "Missing mask image: " + path);
		assertTrue(image.getHeight() < 200, "The mask raster should fit its cells");
		int mapRow = -1;
		for (int y = 0; y < image.getHeight(); y++) {
			if (image.getRGB(21, y) == firstColor) {
				mapRow = y;
				break;
			}
		}
		assertTrue(mapRow >= 0);
		assertEquals(secondColor, image.getRGB(22, mapRow));
		assertEquals(0xFFE2E6E9, image.getRGB(23, mapRow));
		assertFalse(Files.exists(output.resolve("MapsPlots/masks/mask_PA/mask_PA_" + year + ".png")));
	}
}
