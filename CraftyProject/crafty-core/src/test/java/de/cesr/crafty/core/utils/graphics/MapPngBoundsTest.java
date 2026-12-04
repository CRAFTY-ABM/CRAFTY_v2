package de.cesr.crafty.core.utils.graphics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.core.output.Listener;
import de.cesr.crafty.core.updaters.Timestep;

class MapPngBoundsTest {
	@TempDir Path output;

	@Test
	void shiftedCellsProduceCompactSingleDualAndTripleMaps() throws Exception {
		Config previousConfig = ConfigLoader.config;
		int previousYear = Timestep.getCurrentYear();
		ArrayList<Integer> previousYears = Listener.yearsMapExporting;
		try {
			ConfigLoader.config = new Config();
			Timestep.setCurrentYear(2040);
			Listener.yearsMapExporting = new ArrayList<>(java.util.List.of(2040));
			ConcurrentHashMap<String, Cell> cells = new ConcurrentHashMap<>();
			cells.put("low", new Cell(400, 1000));
			cells.put("high", new Cell(404, 1004));

			MapPngExporter.exportNumericCellMapAsPng(output.toFile(), cells, "single", c -> c.getX() - 400);
			BufferedImage single = ImageIO.read(output.resolve("single/single_2040.png").toFile());
			assertCompact(single);
			assertTrue(hasPixelAtX(single, 25, MapPngExporter.getColorForValue("Viridis", 4, 0, 4)));

			Path dualOutput = Files.createDirectory(output.resolve("dual"));
			Dual_value_PNG.exportBivariateMapAsPng(dualOutput.toFile(), cells, "dual",
					c -> c.getX() - 400, c -> c.getY() - 1000, "X", "Y");
			BufferedImage dual = ImageIO.read(dualOutput.resolve("dual_2040.png").toFile());
			assertCompact(dual);
			assertTrue(hasPixelAtX(dual, 25, 0xFF434F8D));

			Path tripleOutput = Files.createDirectory(output.resolve("triple"));
			Triple_value_PNG.exportRgbMapAsPng(tripleOutput.toFile(), cells, "triple",
					c -> c.getX() - 400, c -> c.getX() - 400, c -> c.getX() - 400,
					"Red", "Green", "Blue");
			BufferedImage triple = ImageIO.read(tripleOutput.resolve("triple_2040.png").toFile());
			assertCompact(triple);
			assertTrue(hasPixelAtX(triple, 25, 0xFF000000));
		} finally {
			ConfigLoader.config = previousConfig;
			Timestep.setCurrentYear(previousYear);
			Listener.yearsMapExporting = previousYears;
		}
	}

	private static void assertCompact(BufferedImage image) {
		assertTrue(image.getWidth() < 600, "Raster width should follow the loaded cells");
		assertTrue(image.getHeight() < 400, "Raster height should follow the loaded cells");
	}

	private static boolean hasPixelAtX(BufferedImage image, int x, int argb) {
		for (int y = 0; y < image.getHeight(); y++) {
			if (image.getRGB(x, y) == argb)
				return true;
		}
		return false;
	}
}
