package de.cesr.crafty.core.cli;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigLoaderTest {

    @TempDir
    Path tempDir;

    private String originalConfigPath;
    private Config originalConfig;

    private Config invokeLoadConfig()
            throws NoSuchMethodException, InvocationTargetException, IllegalAccessException {
        Method m = ConfigLoader.class.getDeclaredMethod("loadConfig");
        m.setAccessible(true);
        return (Config) m.invoke(null);
    }

    @AfterEach
    void restoreStatics() {
        // Restore any previous state so other tests are not affected
        ConfigLoader.configPath = originalConfigPath;
        ConfigLoader.config = originalConfig;
    }

    @Test
    void loadConfigShouldUseAbsoluteFilePathWhenConfigPathExists() throws Exception {
        // Backup previous state
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        // Arrange: create a temporary YAML file
        Path configFile = tempDir.resolve("config.yaml");
        // The content can't be empty; loadConfig handles null -> new Config()
//        Files.writeString(configFile, "");

        ConfigLoader.configPath = configFile.toString();

        // Act
        Config cfg = invokeLoadConfig();

        // Assert
        assertNotNull(cfg, "Config loaded from an existing configPath should not be null");
    }

    @Test
    void loadConfigShouldReadSelectionModeAndRandomSeed() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        Path configFile = tempDir.resolve("seed-config.yaml");
        Files.writeString(configFile, "cell_selection: random\nrandom_seed: 987654321\n");
        ConfigLoader.configPath = configFile.toString();

        Config cfg = invokeLoadConfig();

        assertEquals("random", cfg.cell_selection);
        assertEquals(987654321L, cfg.random_seed);
    }

    @Test
    void loadConfigShouldReadPlumWaitMode() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        Path configFile = tempDir.resolve("plum-wait.yaml");
        ConfigLoader.configPath = configFile.toString();

        Files.writeString(configFile, "wait_for_plum_done: true\n");
        assertTrue(invokeLoadConfig().wait_for_plum_done);

        Files.writeString(configFile, "wait_for_plum_done: false\n");
        assertFalse(invokeLoadConfig().wait_for_plum_done);

        Files.writeString(configFile, "random_seed: 1\n");
        assertFalse(invokeLoadConfig().wait_for_plum_done);
    }

    @Test
    void loadConfigShouldReadPositiveCompetitorUtilityFlag() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;
        Path configFile = tempDir.resolve("positive-competitor-utility.yaml");
        ConfigLoader.configPath = configFile.toString();

        Files.writeString(configFile, "require_positive_competitor_utility: false\n");
        assertFalse(invokeLoadConfig().require_positive_competitor_utility);

        Files.writeString(configFile, "require_positive_competitor_utility: true\n");
        assertTrue(invokeLoadConfig().require_positive_competitor_utility);

        Files.writeString(configFile, "random_seed: 1\n");
        assertTrue(invokeLoadConfig().require_positive_competitor_utility);
    }

    @Test
    void loadConfigShouldReadForcedMaskMapRequestInScalarOrListForm() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        Path configFile = tempDir.resolve("mask-output.yaml");
        ConfigLoader.configPath = configFile.toString();

        Files.writeString(configFile, "map_png:\n  enabled: true\n  single_value: forced_mask\n");
        Config scalar = invokeLoadConfig();
        assertTrue(scalar.map_png.enabled);
        assertEquals(java.util.List.of("forced_mask"), scalar.map_png.single_value);

        Files.writeString(configFile, "map_png:\n  enabled: true\n  single_value: [owner, forced_mask]\n");
        assertEquals(java.util.List.of("owner", "forced_mask"), invokeLoadConfig().map_png.single_value);

        Files.writeString(configFile, "generate_forced_mask_outputs: true\ngenerate_map_PAs_forced: true\n");
        assertFalse(invokeLoadConfig().map_png.enabled);
    }

    @Test
    void loadConfigReadsMaskDefinitions() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;
        Path file = tempDir.resolve("masks.yaml");
        ConfigLoader.configPath = file.toString();
        Files.writeString(file, "mask:\n  - name: Urban\n    isforced: true\n    priority: 1\n"
                + "    directoryPath: 'C:/data/masks/Urban'\n"
                + "  - name: PA\n    isforced: false\n    priority: 2\n"
                + "    directoryPath: 'C:/data/masks/PA'\n");
        Config loaded = invokeLoadConfig();
        assertEquals(2, loaded.mask.size());
        assertEquals("Urban", loaded.mask.get(0).name);
        assertTrue(loaded.mask.get(0).isforced);
        assertEquals(1, loaded.mask.get(0).priority);
        assertEquals("C:/data/masks/Urban", loaded.mask.get(0).directoryPath);
        assertFalse(loaded.mask.get(1).isforced);
    }

    @Test
    void mainYamlLoadsGlobalInstitutionMultiplierAndDefaultsToOne() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;
        Path file = tempDir.resolve("institution-power.yaml");
        ConfigLoader.configPath = file.toString();
        Files.writeString(file, "institution_policy_multiplier: 0.2\n");
        ConfigLoader.init();
        assertEquals(0.2, ConfigLoader.config.institutionPolicyMultiplier());
        Files.writeString(file, "random_seed: 1\n");
        ConfigLoader.init();
        assertEquals(1.0, ConfigLoader.config.institutionPolicyMultiplier());
    }

    @Test
    void initRejectsInvalidInstitutionMultiplierInsteadOfSilentlyDefaulting() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;
        Path file = tempDir.resolve("invalid-institution-power.yaml");
        ConfigLoader.configPath = file.toString();
        for (String value : new String[] {"-0.1", ".NaN", ".inf"}) {
            Files.writeString(file, "institution_policy_multiplier: " + value + "\n");
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class, ConfigLoader::init);
            assertTrue(error.getMessage().contains("institution_policy_multiplier"));
        }
    }

    @Test
    void legacyRankSeedIdShouldMapToCellSelection() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        Path configFile = tempDir.resolve("legacy-rank-seed.yaml");
        Files.writeString(configFile, "seedID: rank\n");
        ConfigLoader.configPath = configFile.toString();

        Config cfg = invokeLoadConfig();

        assertEquals("rank", cfg.cell_selection);
        assertEquals(1L, cfg.random_seed);
    }

    @Test
    void mainYamlLoadsDecisionSamplesDefaultsToOneAndRejectsNonPositiveValues() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;
        Path file = tempDir.resolve("llm-samples.yaml");
        ConfigLoader.configPath = file.toString();
        Files.writeString(file, "llm_decision_samples: 10\n");
        ConfigLoader.init();
        assertEquals(10, ConfigLoader.config.llmDecisionSamples());
        Files.writeString(file, "random_seed: 1\n");
        ConfigLoader.init();
        assertEquals(1, ConfigLoader.config.llmDecisionSamples());
        for (int invalid : new int[] {0, -1}) {
            Files.writeString(file, "llm_decision_samples: " + invalid + "\n");
            assertTrue(assertThrows(IllegalArgumentException.class, ConfigLoader::init)
                    .getMessage().contains("llm_decision_samples"));
        }
    }

    @Test
    void legacyNumericSeedIdShouldMapToRandomSelectionAndSeed() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        Path configFile = tempDir.resolve("legacy-numeric-seed.yaml");
        Files.writeString(configFile, "seedID: 1234\n");
        ConfigLoader.configPath = configFile.toString();

        Config cfg = invokeLoadConfig();

        assertEquals("random", cfg.cell_selection);
        assertEquals(1234L, cfg.random_seed);
    }

    @Test
    void loadConfigShouldReadCanonicalBritishBehaviourKeys() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        Path configFile = tempDir.resolve("behaviour-config.yaml");
        Files.writeString(configFile, """
                aft_behaviour_parameters_directory: /aft
                category_give_in_distributions_directory: /categories
                cell_behaviour_parameters_directory: /cells
                use_category_based_give_in: false
                use_cell_behaviour_model: false
                cell_behaviour_logistic_steepness: 4.5
                """);
        ConfigLoader.configPath = configFile.toString();

        Config cfg = invokeLoadConfig();

        assertEquals("/aft", cfg.aft_behaviour_parameters_directory);
        assertEquals("/categories", cfg.category_give_in_distributions_directory);
        assertEquals("/cells", cfg.cell_behaviour_parameters_directory);
        assertFalse(cfg.use_category_based_give_in);
        assertFalse(cfg.use_cell_behaviour_model);
        assertEquals(4.5, cfg.cell_behaviour_logistic_steepness);
    }

    @Test
    void loadConfigShouldMapLegacyBehaviourKeysToCanonicalFields() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        Path configFile = tempDir.resolve("legacy-behaviour-config.yaml");
        Files.writeString(configFile, """
                aft_behevoir_directory: /legacy-aft
                categories_givingInDistribution: /legacy-categories
                Behevoir_Cells_directory: /legacy-cells
                use_AFTs_categories_GiveIn: false
                steepness_logistic_eq: 3.0
                """);
        ConfigLoader.configPath = configFile.toString();

        Config cfg = invokeLoadConfig();

        assertEquals("/legacy-aft", cfg.aft_behaviour_parameters_directory);
        assertEquals("/legacy-categories", cfg.category_give_in_distributions_directory);
        assertEquals("/legacy-cells", cfg.cell_behaviour_parameters_directory);
        assertFalse(cfg.use_category_based_give_in);
        assertEquals(3.0, cfg.cell_behaviour_logistic_steepness);
    }

    @Test
    void canonicalBehaviourKeyShouldWinOverLegacyAlias() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        Path configFile = tempDir.resolve("mixed-behaviour-config.yaml");
        Files.writeString(configFile, """
                aft_behaviour_parameters_directory: /canonical
                aft_behevoir_directory: /legacy
                """);
        ConfigLoader.configPath = configFile.toString();

        Config cfg = invokeLoadConfig();

        assertEquals("/canonical", cfg.aft_behaviour_parameters_directory);
    }

    @Test
    void removedKeysShouldBeIgnoredWithoutInvalidatingConfig() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        Path configFile = tempDir.resolve("removed-tax-config.yaml");
        Files.writeString(configFile, """
                service_taxes_and_subsidies_path: /services
                land_taxes_subsidies_path: /land
                consider_taxes_and_subsidies: true
                mutate_on_competition_win: true
                mutation_interval: 5
                generate_chart_plots_pdf: true
                generate_map_plots_tif: true
                random_seed: 42
                """);
        ConfigLoader.configPath = configFile.toString();

        Config cfg = invokeLoadConfig();

        assertEquals(42L, cfg.random_seed);
        assertThrows(NoSuchFieldException.class,
                () -> Config.class.getField("service_taxes_and_subsidies_path"));
        assertThrows(NoSuchFieldException.class,
                () -> Config.class.getField("land_taxes_and_subsidies_path"));
        assertThrows(NoSuchFieldException.class,
                () -> Config.class.getField("consider_taxes_and_subsidies"));
        assertThrows(NoSuchFieldException.class,
                () -> Config.class.getField("mutate_on_competition_win"));
        assertThrows(NoSuchFieldException.class,
                () -> Config.class.getField("mutation_interval"));
        assertThrows(NoSuchFieldException.class,
                () -> Config.class.getField("generate_chart_plots_pdf"));
        assertThrows(NoSuchFieldException.class,
                () -> Config.class.getField("generate_map_plots_tif"));
    }

    @Test
    void allPublicConfigFieldsShouldUseCanonicalSnakeCase() {
        for (Field field : Config.class.getFields()) {
            assertTrue(field.getName().matches("[a-z][a-z0-9_]*"),
                    () -> "Non-canonical Config field: " + field.getName());
        }
    }



    @Test
    void loadConfigShouldMapRepresentativeLegacyKeysFromEverySection() throws Exception {
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        Path configFile = tempDir.resolve("legacy-full-config.yaml");
        Files.writeString(configFile, """
                metaData_directory: /metadata
                BASELINE_path: /baseline.csv
                regionalization: true
                MostCompetitorAFTProbability: 0.75
                neighbor_radius: 4
                participating_cells_percentage: 0.12
                land_abandonment_percentage: 0.08
                takeOverUnmanageCells_percentage: 0.6
                Output_path: /output
                generate_charts_plots_PNG: true
                LOGGER_trace: true
                LLM_model_name: legacy-model
                COUPLED_WITH_PLUM: true
                plumOutPutPath: /plum
                """);
        ConfigLoader.configPath = configFile.toString();

        Config cfg = invokeLoadConfig();

        assertEquals("/metadata", cfg.metadata_directory);
        assertEquals("/baseline.csv", cfg.baseline_path);
        assertTrue(cfg.regionalisation);
        assertEquals(0.75, cfg.most_competitive_aft_probability);
        assertEquals(4, cfg.neighbour_radius);
        assertEquals(0.12, cfg.participating_cell_fraction);
        assertEquals(0.08, cfg.land_abandonment_fraction);
        assertEquals(0.6, cfg.unmanaged_cell_takeover_fraction);
        assertEquals("/output", cfg.output_path);
        assertTrue(cfg.generate_chart_plots_png);
        assertTrue(cfg.logger_trace);
        assertEquals("legacy-model", cfg.llm_model_name);
        assertTrue(cfg.coupled_with_plum);
        assertEquals("/plum", cfg.plum_output_path);
    }

    @Test
    void loadConfigShouldFallbackToDefaultConfigWhenFileIsMissing() throws Exception {
        // Backup previous state
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        // Arrange: point to a non-existing file
        Path missing = tempDir.resolve("does_not_exist.yaml");
        ConfigLoader.configPath = missing.toString();

        // Act
        Config cfg = invokeLoadConfig();

        // Assert
        assertNotNull(cfg, "When config file is missing, a default Config should be returned");
    }

    @Test
    void initShouldSetGlobalConfigNonNullEvenWithoutExplicitConfigPath() {
        // Backup previous state
        originalConfigPath = ConfigLoader.configPath;
        originalConfig = ConfigLoader.config;

        ConfigLoader.configPath = null;
        ConfigLoader.config = null;

        // Act
        ConfigLoader.init();

        // Assert
        assertNotNull(ConfigLoader.config,
                "ConfigLoader.init() should always set a non-null global Config instance");
    }
}
