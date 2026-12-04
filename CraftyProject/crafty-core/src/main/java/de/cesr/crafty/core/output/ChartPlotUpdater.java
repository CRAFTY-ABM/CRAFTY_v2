package de.cesr.crafty.core.output;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.modelRunner.ModelRunner;
import de.cesr.crafty.core.updaters.AbstractUpdater;

/** Refreshes cumulative charts after the year's listener and tracker snapshots. */
public class ChartPlotUpdater extends AbstractUpdater {
    @Override
    public void toSchedule() {
        modelRunner.scheduleRepeating(this);
    }

    @Override
    public void step() {
        if (ConfigLoader.config.generate_output_files && ConfigLoader.config.generate_chart_plots_png) {
            ModelRunner.exportChartsPlots();
        }
    }
}
