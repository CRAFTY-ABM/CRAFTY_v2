package de.cesr.crafty.institution.runtime;

import java.util.List;

import de.cesr.crafty.core.crafty.Cell;

@FunctionalInterface
public interface ServiceDemandProvider {
	double value(List<Cell> cells, String serviceName);
}
