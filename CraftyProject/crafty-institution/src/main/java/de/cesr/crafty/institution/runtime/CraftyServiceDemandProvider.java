package de.cesr.crafty.institution.runtime;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.core.crafty.Region;
import de.cesr.crafty.core.crafty.Service;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;
import de.cesr.crafty.core.updaters.Timestep;

/** Allocates each region's service demand to the observed share of its cells. */
public final class CraftyServiceDemandProvider implements ServiceDemandProvider {
	@Override
	public double value(List<Cell> cells, String serviceName) {
		if (!ServiceSet.getServicesList().contains(serviceName)) {
			throw new IllegalArgumentException("Unknown CRAFTY service '" + serviceName + "'");
		}
		Set<Cell> selected = new HashSet<>(cells);
		int year = Timestep.getCurrentYear() - (Timestep.getTick() > 0 ? 1 : 0);
		double demand = 0;
		for (Region region : CellsLoader.regions.values()) {
			int regionSize = region.getCells().size();
			if (regionSize == 0) {
				continue;
			}
			long selectedCount = region.getCells().values().stream().filter(selected::contains).count();
			if (selectedCount == 0) {
				continue;
			}
			Service service = region.getServicesHash().get(serviceName);
			if (service == null || service.getDemands().get(year) == null) {
				throw new IllegalStateException("Missing demand for service '" + serviceName
						+ "' in region '" + region.getName() + "' and year " + year);
			}
			demand += service.getDemands().get(year) * selectedCount / regionSize;
		}
		return demand;
	}
}
