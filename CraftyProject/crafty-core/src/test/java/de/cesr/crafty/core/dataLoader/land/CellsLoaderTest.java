package de.cesr.crafty.core.dataLoader.land;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.cesr.crafty.core.crafty.Aft;
import de.cesr.crafty.core.crafty.Cell;

class CellsLoaderTest {

	@Test
	void initialAgesAreSeededStableAndBelowTheOwnersMinimum() {
		Aft forest = new Aft("Forest");
		forest.setMin_life_cycle(30);
		List<Cell> first = forestCells(forest);
		List<Cell> reversed = forestCells(forest);
		Collections.reverse(reversed);

		CellsLoader.initializeOwnerLifeCounters(first, 1234L, 2020);
		CellsLoader.initializeOwnerLifeCounters(reversed, 1234L, 2020);
		for (int i = 0; i < first.size(); i++) {
			int age = first.get(i).getOwnerLifeCounter();
			assertTrue(age >= 0 && age < 30);
			assertEquals(age, reversed.get(reversed.size() - 1 - i).getOwnerLifeCounter());
		}
		assertTrue(first.stream().map(Cell::getOwnerLifeCounter).distinct().count() > 10);

		CellsLoader.initializeOwnerLifeCounters(reversed, 9876L, 2020);
		assertTrue(first.stream().anyMatch(cell ->
				cell.getOwnerLifeCounter() != reversed.get(reversed.size() - 1 - cell.getX()).getOwnerLifeCounter()));
	}

	@Test
	void ownersWithoutPositiveMinimumKeepZeroInitialAge() {
		Aft noMinimum = new Aft("Crop");
		Aft oneYear = new Aft("Pasture");
		oneYear.setMin_life_cycle(1);
		Cell crop = new Cell(1, 0);
		crop.setOwner(noMinimum);
		Cell pasture = new Cell(2, 0);
		pasture.setOwner(oneYear);
		Cell unowned = new Cell(3, 0);

		CellsLoader.initializeOwnerLifeCounters(List.of(crop, pasture, unowned), 1234L, 2020);

		assertEquals(0, crop.getOwnerLifeCounter());
		assertEquals(0, pasture.getOwnerLifeCounter());
		assertEquals(0, unowned.getOwnerLifeCounter());
	}

	private static List<Cell> forestCells(Aft forest) {
		List<Cell> cells = new ArrayList<>();
		for (int x = 0; x < 64; x++) {
			Cell cell = new Cell(x, 0);
			cell.setOwner(forest);
			cells.add(cell);
		}
		return cells;
	}
}
