package de.cesr.crafty.core.output;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.modelRunner.ModelRunner;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;
import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.core.utils.graphics.ChartExporter;

class TrackerSupplyHistoryTest {
    @TempDir Path directory;
    private Config previousConfig;
    private List<String> previousServices;
    private int previousStartYear;

    @BeforeEach
    void setUp() {
        previousConfig = ConfigLoader.config;
        previousServices = new ArrayList<>(ServiceSet.getServicesList());
        previousStartYear = Timestep.getStartYear();
        ConfigLoader.config = new Config();
        ConfigLoader.config.track_changes = true;
        ConfigLoader.config.generate_output_files = true;
        ConfigLoader.config.generate_chart_plots_png = true;
        ConfigLoader.config.output_folder_name = directory.toString();
        ServiceSet.getServicesList().clear();
        ServiceSet.getServicesList().addAll(List.of("Food", "Timber"));
        Timestep.setStartYear(2020);
        Tracker.supplyByAftHistory.clear();
    }

    @AfterEach
    void tearDown() {
        ConfigLoader.config = previousConfig;
        ServiceSet.getServicesList().clear();
        ServiceSet.getServicesList().addAll(previousServices);
        Timestep.setStartYear(previousStartYear);
        Tracker.supplyByAftHistory.clear();
    }

    @Test
    void snapshotsPreserveYearsAndZeroProductionWhenAftsAppearOrDisappear() {
        Map<String, Double> first = new HashMap<>(Map.of("Food", 12d, "AggregateAFT", 8d));
        Tracker.recordSupplyHistory(2020, Map.of("Farmer", first));
        first.put("Food", 999d); // The stored history must not alias annual totals.
        Tracker.recordSupplyHistory(2021, Map.of("Forester", Map.of("Timber", 7d)));
        Tracker.recordSupplyHistory(2022, Map.of("Farmer", Map.of("Food", 18d)));
        // Re-recording a year replaces its snapshot rather than adding a fourth year.
        Tracker.recordSupplyHistory(2022, Map.of("Farmer", Map.of("Food", 20d)));

        assertEquals(List.of(12d, 0d, 20d), Tracker.supplyByAftHistory.get("Food").get("Farmer"));
        assertEquals(List.of(0d, 7d, 0d), Tracker.supplyByAftHistory.get("Timber").get("Forester"));
        assertEquals(List.of(0d, 0d, 0d), Tracker.supplyByAftHistory.get("Food").get("Forester"));
        assertFalse(Tracker.supplyByAftHistory.containsKey("AggregateAFT"));
    }

    @Test
    void startingAnotherTrackerClearsPreviousRun() {
        Tracker.recordSupplyHistory(2020, Map.of("Farmer", Map.of("Food", 12d)));
        new Tracker();
        assertTrue(Tracker.supplyByAftHistory.isEmpty());
    }

    @Test
    void exportsReadableServicePngsThroughEndOfRunHookWithoutReadingCsvs() throws Exception {
        Tracker.recordSupplyHistory(2020, Map.of("Farmer", Map.of("Food", 12d, "Timber", 2d)));
        Tracker.recordSupplyHistory(2021, Map.of("Farmer", Map.of("Food", 15d, "Timber", 3d)));
        ModelRunner.exportChartsPlots();
        for (String service : List.of("Food", "Timber")) {
            Path png = directory.resolve("plots/supply_by_aft/" + service + ".PNG");
            var image = ImageIO.read(png.toFile());
            assertNotNull(image);
            assertEquals(800, image.getWidth());
            assertEquals(600, image.getHeight());
        }
        assertFalse(Files.exists(directory.resolve("SupplyTracker_2020.csv")));
        assertFalse(Files.exists(directory.resolve("plots/supply_by_aft/AggregateAFT.PNG")));
    }

    @Test
    void yearlyUpdaterRefreshesAllThreeChartTypesAndHonorsFlags() throws Exception {
        var previousDemand = Listener.servicedemandHash;
        var previousComposition = Listener.compositionAftHash;
        try {
            var supply = new ArrayList<>(List.of(12d));
            var demand = new ArrayList<>(List.of(20d));
            var composition = new ArrayList<>(List.of(5d));
            Listener.servicedemandHash = Map.of("Food", Map.of("Supply", supply, "Demand", demand));
            Listener.compositionAftHash = Map.of("Farmer", composition);
            Tracker.recordSupplyHistory(2020, Map.of("Farmer", Map.of("Food", 12d)));
            ChartPlotUpdater updater = new ChartPlotUpdater();
            Path plots = directory.resolve("plots");
            ConfigLoader.config.generate_chart_plots_png = false;
            updater.step();
            assertFalse(Files.exists(plots));
            ConfigLoader.config.generate_chart_plots_png = true;
            ConfigLoader.config.generate_output_files = false;
            updater.step();
            assertFalse(Files.exists(plots));
            ConfigLoader.config.generate_output_files = true;
            updater.step();

            List<Path> images = List.of(plots.resolve("Food.PNG"), plots.resolve("Land_use_trends.PNG"),
                    plots.resolve("supply_by_aft/Food.PNG"));
            List<byte[]> firstYear = new ArrayList<>();
            for (Path image : images) {
                assertNotNull(ImageIO.read(image.toFile()));
                firstYear.add(Files.readAllBytes(image));
            }
            supply.add(30d);
            demand.add(40d);
            composition.add(10d);
            Tracker.recordSupplyHistory(2021, Map.of("Farmer", Map.of("Food", 30d)));
            updater.step();
            for (int i = 0; i < images.size(); i++) {
                assertNotNull(ImageIO.read(images.get(i).toFile()));
                assertFalse(java.util.Arrays.equals(firstYear.get(i), Files.readAllBytes(images.get(i))));
            }
            // Original charts must keep updating even without detailed AFT tracking.
            byte[] before = Files.readAllBytes(images.get(0));
            ConfigLoader.config.track_changes = false;
            supply.add(45d);
            demand.add(50d);
            composition.add(11d);
            updater.step();
            assertFalse(java.util.Arrays.equals(before, Files.readAllBytes(images.get(0))));
            try (var files = Files.walk(plots)) {
                assertEquals(3L, files.filter(Files::isRegularFile).count());
            }
        } finally {
            Listener.servicedemandHash = previousDemand;
            Listener.compositionAftHash = previousComposition;
        }
    }

    @Test
    void legendFollowsFinalYearValuesWithAlphabeticalTies() throws Exception {
        Tracker.recordSupplyHistory(2020, Map.of(
                "A", Map.of("Food", 100d), "B", Map.of("Food", 0d),
                "C", Map.of("Food", 0d), "Z", Map.of("Food", 1d)));
        Tracker.recordSupplyHistory(2021, Map.of(
                "A", Map.of("Food", 0d), "B", Map.of("Food", 20d),
                "C", Map.of("Food", 20d), "Z", Map.of("Food", 30d)));
        Tracker.exportSupplyCharts(directory.resolve("plots").toString(),
                Map.of("A", "#FF0000", "B", "#00FF00", "C", "#FFFF00", "Z", "#0000FF"));
        var image = ImageIO.read(directory.resolve("plots/supply_by_aft/Food.PNG").toFile());
        // Read the actual rendered legend swatches, top to bottom: Z, B, C, A.
        int[] expectedColors = {0xFF0000FF, 0xFF00FF00, 0xFFFFFF00, 0xFFFF0000};
        for (int row = 0; row < expectedColors.length; row++) {
            assertEquals(expectedColors[row], image.getRGB(620, 66 + 18 * row));
        }
    }

    @Test
    void zeroOnlyAftsAreAbsentFromRenderedChartAndLegend() throws Exception {
        Tracker.recordSupplyHistory(2020, Map.of("Farmer", Map.of("Food", 0d), "Idle", Map.of()));
        Tracker.recordSupplyHistory(2021, Map.of("Farmer", Map.of("Food", 12d), "Idle", Map.of()));
        Tracker.recordSupplyHistory(2022, Map.of("Farmer", Map.of("Food", 0d), "Idle", Map.of()));
        Map<String, String> colors = Map.of("Farmer", "#00AA00", "Idle", "#FF0000");
        Tracker.exportSupplyCharts(directory.resolve("plots").toString(), colors);
        ChartExporter.createAndSaveChartAsPNG(
                Map.of("Farmer", new ArrayList<>(List.of(0d, 12d, 0d))), colors,
                2020, "Food - production by AFT", directory.resolve("expected").toString());
        var actual = ImageIO.read(directory.resolve("plots/supply_by_aft/Food.PNG").toFile());
        var expected = ImageIO.read(directory.resolve("expected.PNG").toFile());
        assertArrayEquals(expected.getRGB(0, 0, 800, 600, null, 0, 800),
                actual.getRGB(0, 0, 800, 600, null, 0, 800));
        assertFalse(Files.exists(directory.resolve("plots/supply_by_aft/Timber.PNG")));
        assertEquals(List.of(0d, 0d, 0d), Tracker.supplyByAftHistory.get("Food").get("Idle"));
    }

    @Test
    void disabledFlagsAndEmptyHistoryDoNotCreateSupplyPlotDirectory() {
        String plots = directory.resolve("plots").toString();
        Tracker.exportSupplyCharts(plots, Map.of());
        Tracker.recordSupplyHistory(2020, Map.of("Farmer", Map.of("Food", 12d)));
        ConfigLoader.config.track_changes = false;
        Tracker.exportSupplyCharts(plots, Map.of());
        ConfigLoader.config.track_changes = true;
        ConfigLoader.config.generate_output_files = false;
        Tracker.exportSupplyCharts(plots, Map.of());
        ConfigLoader.config.generate_output_files = true;
        ConfigLoader.config.generate_chart_plots_png = false;
        Tracker.exportSupplyCharts(plots, Map.of());
        assertFalse(Files.exists(directory.resolve("plots/supply_by_aft")));
    }
}
