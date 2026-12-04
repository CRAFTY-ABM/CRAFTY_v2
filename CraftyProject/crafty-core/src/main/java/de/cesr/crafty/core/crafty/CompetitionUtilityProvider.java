package de.cesr.crafty.core.crafty;

import java.util.Collection;

/** Optional external utility for a coupled run. Refresh is called between competition batches. */
public interface CompetitionUtilityProvider {
	void refresh(Collection<Cell> cells);

	double utility(Cell cell, Aft aft);
}
