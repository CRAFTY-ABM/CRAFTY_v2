package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.updaters.Timestep;

class FeedbackExportIntegrationTest {
    @TempDir Path folder;

    @Test
    void loadsCurrentPlumAvailabilityAndWoodDemandForTradeBalance() throws IOException {
        Files.writeString(folder.resolve("domestic.txt"),
                "Year,Country,Crop,Production,Net_imports\n"
                + "2020,Germany,wheat,10,1\n"
                + "2021,Germany,wheat,12,-3\n");
        Files.writeString(folder.resolve("wood.txt"),
                "Year,Country,RoundwoodDemand,WoodfuelDemand,Production,Net_imports\n"
                + "2020,Germany,3,4,5,2\n"
                + "2021,Germany,5,3,6,1\n");
        ArrayList<Path> previousPaths = Mapper.allpaths;
        try {
            Mapper.allpaths = new ArrayList<>(List.of(folder.resolve("domestic.txt"), folder.resolve("wood.txt")));
            Mapper mapper = new Mapper();
            mapper.countryLongToShortName.put("Germany", "DE");
            Plum_Listener listener = new Plum_Listener(mapper);
            listener.getComoDemands(2020);
            assertEquals(10.0, listener.comoDemandsByCountry.get("Germany").get("wheat"), 1e-12);
            assertEquals(11.0, listener.comoUseTargetsByCountry.get("Germany").get("wheat"), 1e-12);
            assertEquals(7.0, listener.comoUseTargetsByCountry.get("Germany").get("wood"), 1e-12);
            listener.getComoDemands(2021);
            assertEquals(12.0, listener.comoDemandsByCountry.get("Germany").get("wheat"), 1e-12);
            assertEquals(9.0, listener.comoUseTargetsByCountry.get("Germany").get("wheat"), 1e-12);
            assertEquals(8.0, listener.comoUseTargetsByCountry.get("Germany").get("wood"), 1e-12);
        } finally {
            Mapper.allpaths = previousPaths;
        }
    }

    @Test
    void anchoredServiceEstimateReachesPlumFeedbackFiles() throws IOException {
        Config previousConfig = ConfigLoader.config;
        int previousYear = Timestep.getCurrentYear();
        Map<String, Map<String, Map<String, Double>>> previousMatrix =
                new HashMap<>(Plum_To_Crafty_Mapper.matrixByCountry);
        try {
            ConfigLoader.config = new Config();
            ConfigLoader.config.plum_output_path = folder.toString();
            Timestep.setCurrentYear(2020);
            Mapper mapper = new Mapper();
            mapper.countryLongToShortName.put("Germany", "DE");
            mapper.plum_listner = new Plum_Listener(mapper);
            mapper.plum_listner.comoDemandsByCountry.put("Germany", Map.of("wheat", 10.0, "wood", 7.0));
            mapper.plum_listner.comoUseTargetsByCountry.put("Germany", Map.of("wheat", 11.0, "wood", 7.0));
            mapper.plum_listner.initialImport.put("Germany", Map.of("wheat", 1.0, "wood", 2.0));
            mapper.plum_listner.baselineWoodHarvestByCountry.put("Germany", 5.0);
            mapper.plum_listner.baselineWoodAvailabilityByCountry.put("Germany", 7.0);
            mapper.crafty_listner = new CraftyListener(mapper);
            mapper.crafty_listner.factoredServiceSupplyBycountry.put("Germany",
                    Map.of("C3cereals", 12.0, "Softwood", 7.0));
            Plum_To_Crafty_Mapper.matrixByCountry.clear();
            Plum_To_Crafty_Mapper.matrixByCountry.put("Germany",
                    Map.of("C3cereals", Map.of("wheat", 1.0),
                            "Softwood", Map.of("wood", 1.0)));

            Crafty_To_Plum_Mapper exporter = new Crafty_To_Plum_Mapper(mapper);
            exporter.setup();

            Path yearDirectory = folder.resolve("crafty").resolve("2020");
            List<String> production = Files.readAllLines(yearDirectory.resolve("production.csv"));
            assertEquals("Country,Crop,Production,NetImportsExpected,MonogastricFeed,RuminantFeed,FishFeed",
                    production.get(0));
            String[] crop = production.get(1).split(",");
            assertEquals("Germany", crop[0]);
            assertEquals("wheat", crop[1]);
            double productionValue = Double.parseDouble(crop[2]);
            assertTrue(productionValue > 10.0 && productionValue < 12.0);
            assertEquals(11.0 - productionValue, Double.parseDouble(crop[3]), 1e-12);
            assertEquals(0.0, Double.parseDouble(crop[6]), 1e-12);

            List<String> wood = Files.readAllLines(yearDirectory.resolve("wood_harvest.csv"));
            assertEquals("Country,Harvest,NetImportsExpected", wood.get(0));
            String[] woodRow = wood.get(1).split(",");
            assertEquals("Germany", woodRow[0]);
            assertEquals(5.0, Double.parseDouble(woodRow[1]), 1e-10);
            assertEquals(2.0, Double.parseDouble(woodRow[2]), 1e-10);
            assertEquals(7.0, Double.parseDouble(woodRow[1]) + Double.parseDouble(woodRow[2]), 1e-10);
            assertTrue(Files.isRegularFile(yearDirectory.resolve("done")));

            // A stronger CRAFTY supply and changed PLUM target can make crops exports
            // while a higher wood demand makes wood imports rise.
            Timestep.setCurrentYear(2021);
            mapper.plum_listner.comoUseTargetsByCountry.put("Germany", Map.of("wheat", 9.0, "wood", 8.0));
            mapper.crafty_listner.factoredServiceSupplyBycountry.put("Germany",
                    Map.of("C3cereals", 16.0, "Softwood", 9.0));
            exporter.step();
            Path nextYear = folder.resolve("crafty").resolve("2021");
            String[] nextCrop = Files.readAllLines(nextYear.resolve("production.csv")).get(1).split(",");
            double nextProduction = Double.parseDouble(nextCrop[2]);
            double nextCropImports = Double.parseDouble(nextCrop[3]);
            assertEquals(9.0, nextProduction + nextCropImports, 1e-10);
            assertTrue(nextCropImports < 0.0);
            String[] nextWood = Files.readAllLines(nextYear.resolve("wood_harvest.csv")).get(1).split(",");
            double nextHarvest = Double.parseDouble(nextWood[1]);
            double nextWoodImports = Double.parseDouble(nextWood[2]);
            assertTrue(nextHarvest > 5.0);
            assertTrue(nextWoodImports > 2.0);
            assertEquals(8.0, nextHarvest + nextWoodImports, 1e-10);
            assertTrue(Files.isRegularFile(nextYear.resolve("done")));
        } finally {
            Plum_To_Crafty_Mapper.matrixByCountry.clear();
            Plum_To_Crafty_Mapper.matrixByCountry.putAll(previousMatrix);
            Timestep.setCurrentYear(previousYear);
            ConfigLoader.config = previousConfig;
        }
    }

    @Test
    void missingWoodFeedbackDoesNotPublishDone() throws IOException {
        Config previousConfig = ConfigLoader.config;
        int previousYear = Timestep.getCurrentYear();
        Map<String, Map<String, Map<String, Double>>> previousMatrix =
                new HashMap<>(Plum_To_Crafty_Mapper.matrixByCountry);
        try {
            ConfigLoader.config = new Config();
            ConfigLoader.config.plum_output_path = folder.toString();
            Timestep.setCurrentYear(2020);
            Mapper mapper = new Mapper();
            mapper.countryLongToShortName.put("Germany", "DE");
            mapper.plum_listner = new Plum_Listener(mapper);
            mapper.plum_listner.comoDemandsByCountry.put("Germany", Map.of("wheat", 10.0));
            mapper.plum_listner.comoUseTargetsByCountry.put("Germany", Map.of("wheat", 10.0));
            mapper.crafty_listner = new CraftyListener(mapper);
            mapper.crafty_listner.factoredServiceSupplyBycountry.put("Germany", Map.of("C3cereals", 10.0));
            Plum_To_Crafty_Mapper.matrixByCountry.clear();
            Plum_To_Crafty_Mapper.matrixByCountry.put("Germany",
                    Map.of("C3cereals", Map.of("wheat", 1.0)));
            Path done = folder.resolve("crafty/2020/done");
            Files.createDirectories(done.getParent());
            Files.writeString(done, "stale");

            assertThrows(IllegalStateException.class, () -> new Crafty_To_Plum_Mapper(mapper).setup());
            assertFalse(Files.exists(done));
        } finally {
            Plum_To_Crafty_Mapper.matrixByCountry.clear();
            Plum_To_Crafty_Mapper.matrixByCountry.putAll(previousMatrix);
            Timestep.setCurrentYear(previousYear);
            ConfigLoader.config = previousConfig;
        }
    }}
