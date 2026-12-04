package de.cesr.crafty.core.utils.graphics;

import java.util.Map;

import de.cesr.crafty.core.crafty.Cell;

/** Raster bounds for the cells supplied to a PNG exporter, with a one-pixel inset. */
final class CellMapBounds {
	final int originX;
	final int originY;
	final int width;
	final int height;

	private CellMapBounds(int originX, int originY, int width, int height) {
		this.originX = originX;
		this.originY = originY;
		this.width = width;
		this.height = height;
	}

	static CellMapBounds fromCells(Map<String, Cell> cells) {
		int minX = Integer.MAX_VALUE;
		int minY = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxY = Integer.MIN_VALUE;
		for (Cell cell : cells.values()) {
			if (cell == null)
				continue;
			minX = Math.min(minX, cell.getX());
			minY = Math.min(minY, cell.getY());
			maxX = Math.max(maxX, cell.getX());
			maxY = Math.max(maxY, cell.getY());
		}
		if (minX == Integer.MAX_VALUE)
			return null;
		return new CellMapBounds(minX - 1, minY - 1, maxX - minX + 3, maxY - minY + 3);
	}

	int x(Cell cell) {
		return cell.getX() - originX;
	}

	int y(Cell cell) {
		return cell.getY() - originY;
	}
}
