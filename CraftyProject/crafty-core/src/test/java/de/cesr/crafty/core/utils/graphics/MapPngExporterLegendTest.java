package de.cesr.crafty.core.utils.graphics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.crafty.Aft;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.core.output.Listener;
import de.cesr.crafty.core.updaters.Timestep;

class MapPngExporterLegendTest {
	@TempDir Path output;

	@Test
	void ownerLegendRanksAftsAndScalesBarsByMappedCellCount() throws Exception {
		Config previousConfig = ConfigLoader.config;
		int previousYear = Timestep.getCurrentYear();
		ArrayList<Integer> previousYears = Listener.yearsMapExporting;
		try {
			ConfigLoader.config = new Config();
			Timestep.setCurrentYear(2100);
			Listener.yearsMapExporting = new ArrayList<>(java.util.List.of(2100));

			Aft largest = aft("Largest", "#cc3300");
			Aft middle = aft("Middle", "#0066cc");
			Aft smallest = aft("Smallest", "#339933");
			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>();
			for (int x = 0; x < 10; x++) {
				Cell cell = x == 9 ? new Cell(499, 1159) : new Cell(400 + x, 1000 + x);
				cell.setOwner(x < 6 ? largest : x < 9 ? middle : smallest);
				cells.put(Integer.toString(x), cell);
			}

			MapPngExporter.exportOwnerMapAsPng(output.toFile(), cells, "owner");
			BufferedImage image = ImageIO.read(output.resolve("owner/owner_2100.png").toFile());
			assertNotNull(image);
			assertTrue(image.getHeight() < 300, "The raster should start at the first loaded row");
			assertEquals(0xFFCC3300, image.getRGB(22, 47));

			int firstBar = coloredPixels(image, 96, 0xFFCC3300);
			int secondBar = coloredPixels(image, 122, 0xFF0066CC);
			int thirdBar = coloredPixels(image, 148, 0xFF339933);
			assertTrue(firstBar > secondBar && secondBar > thirdBar);
			assertEquals(2, firstBar / secondBar);
			assertEquals(3, secondBar / thirdBar);
		} finally {
			ConfigLoader.config = previousConfig;
			Timestep.setCurrentYear(previousYear);
			Listener.yearsMapExporting = previousYears;
		}
	}

	@Test
	void shortSplitMapIsCenteredBesideTheCompleteLegend() throws Exception {
		Config previousConfig = ConfigLoader.config;
		int previousYear = Timestep.getCurrentYear();
		ArrayList<Integer> previousYears = Listener.yearsMapExporting;
		try {
			ConfigLoader.config = new Config();
			Timestep.setCurrentYear(2040);
			Listener.yearsMapExporting = new ArrayList<>(java.util.List.of(2040));

			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>();
			for (int i = 0; i < 28; i++) {
				Cell cell = new Cell(400 + i, 1000 + i * 3);
				cell.setOwner(aft(String.format("AFT%02d", i), String.format("#%06x", 0x400000 + i)));
				cells.put(Integer.toString(i), cell);
			}
			MapPngExporter.exportOwnerMapAsPng(output.toFile(), cells, "split");
			BufferedImage image = ImageIO.read(output.resolve("split/split_2040.png").toFile());
			assertNotNull(image);
			assertTrue(image.getHeight() > 800, "All 28 legend rows should fit");
			assertTrue(firstPixelY(image, 0xFF400001, 0, 55) > 200,
					"The short map should be centered beside the legend");
			assertTrue(firstPixelY(image, 0xFF40001B, 83, image.getWidth()) > 0,
					"The final AFT bar should remain visible");
		} finally {
			ConfigLoader.config = previousConfig;
			Timestep.setCurrentYear(previousYear);
			Listener.yearsMapExporting = previousYears;
		}
	}

	private static Aft aft(String label, String color) {
		Aft aft = new Aft(label);
		aft.setColor(color);
		return aft;
	}

	private static int coloredPixels(BufferedImage image, int y, int color) {
		int count = 0;
		for (int x = 155; x < image.getWidth(); x++) {
			if (image.getRGB(x, y) == color) {
				count++;
			}
		}
		return count;
	}

	private static int firstPixelY(BufferedImage image, int color, int fromX, int toX) {
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = fromX; x < toX; x++) {
				if (image.getRGB(x, y) == color) {
					return y;
				}
			}
		}
		return -1;
	}
}
