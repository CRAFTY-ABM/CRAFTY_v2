package newCoupler;

import java.nio.file.Path;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.output.Listener;
import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.core.utils.graphics.MapPngExporter;

/** Breaks the coupled owner-utility map into the country signal and cell response. */
final class CoupledCompetitionMaps {
	private CoupledCompetitionMaps() {}

	static void write(CountryServiceCompetition competition) {
		if (ConfigLoader.config == null || ConfigLoader.config.map_png == null
				|| !ConfigLoader.config.map_png.enabled
				|| ConfigLoader.config.map_png.single_value == null
				|| ConfigLoader.config.map_png.single_value.stream()
						.noneMatch(value -> "competitiveness".equalsIgnoreCase(value))
				|| !Listener.yearsMapExporting.contains(Timestep.getCurrentYear())) {
			return;
		}

		Path root = Path.of(ConfigLoader.config.output_folder_name, "MapsPlots", "coupled_competition");
		MapPngExporter.exportNumericCellMapAsPng(root.resolve("owner_total").toFile(),
				CellsLoader.hashCell, "owner_total_utility", competition::ownerUtilityForCell);
		for (String service : competition.mappedServices()) {
			MapPngExporter.exportNumericCellMapAsPng(root.resolve("service_coefficients").toFile(),
					CellsLoader.hashCell, "coefficient_" + service,
					cell -> competition.coefficientForCell(cell, service));
			MapPngExporter.exportNumericCellMapAsPng(root.resolve("owner_service_contributions").toFile(),
					CellsLoader.hashCell, "owner_contribution_" + service,
					cell -> competition.ownerContributionForCell(cell, service));
		}
	}
}
