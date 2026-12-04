package de.cesr.crafty.gui.controller.fxml;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.Constructor;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.cli.MaskConfig;
import de.cesr.crafty.core.crafty.CellBehaviour;
import de.cesr.crafty.core.dataLoader.ProjectLoader;
import de.cesr.crafty.core.dataLoader.afts.AFTsLoader;
import de.cesr.crafty.core.dataLoader.serivces.ServiceSet;
import de.cesr.crafty.core.updaters.CapitalUpdater;
import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.core.utils.general.MapPngConfig;
import de.cesr.crafty.gui.institutes.GuiInstitutionBootstrap;
import de.cesr.crafty.gui.institutes.Institutes_Set;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** Typed, staged editor for the current run configuration. */
public class RunCofigController {
	private static final Set<String> PATHS = Set.of("project_path", "metadata_directory",
			"baseline_path", "capitals_directory", "gis_path", "mask", "cell_behaviour_parameters_directory",
			"shock_maps_directory", "aft_production_parameters_directory", "aft_behaviour_parameters_directory",
			"service_demands_path", "service_utility_weights_path", "capital_degradation_directory",
			"waiting_flags_path", "aft_capital_adjustments_directory", "category_give_in_distributions_directory");
	private static final Set<String> OUTPUTS = Set.of("output_folder_name", "output_path", "generate_output_files",
			"generate_land_fragmentation_output", "generate_chart_plots_png", "generate_map_output_files",
			"map_output_frequency", "map_output_years", "map_png", "cell_output_columns", "track_changes",
			"export_logger", "logger_info", "logger_warn", "logger_trace",
			"print_regional_model_runner_measures", "print_abstract_model_runner_measures",
			"chart_synchronisation", "chart_synchronisation_gap", "map_synchronisation",
			"map_synchronisation_gap", "comments", "r_script_runner");
	private static final Set<String> ADVANCED = Set.of("institutions_directory", "external_variable_values_directory",
			"institution_policy_multiplier", "llm_decision_samples", "llm_model_name", "llm_temperature",
			"llm_reasoning_effort", "llm_api_key", "llm_provider", "use_cell_level_taxes",
			"coupled_with_plum", "coupling_config_path", "wait_for_plum_done", "plum_calibration_path",
			"plum_output_path", "service_commodity_mapping_path");
	private static final Set<String> MAP_OUTPUT_FIELDS = Set.of("map_output_years", "map_png");
	private static final Set<String> SYNC_FIELDS = Set.of("map_synchronisation", "map_synchronisation_gap",
			"chart_synchronisation", "chart_synchronisation_gap");
	private static final Set<String> SCENARIO_PATHS = Set.of("capitals_directory", "cell_behaviour_parameters_directory",
			"shock_maps_directory", "aft_production_parameters_directory", "aft_behaviour_parameters_directory",
			"service_demands_path", "service_utility_weights_path", "capital_degradation_directory",
			"waiting_flags_path", "aft_capital_adjustments_directory", "category_give_in_distributions_directory");
	private static final Pattern MASK_YEAR = Pattern.compile("(?i)Year[_-]?\\d{4}");

	@FXML private TabPane pages;
	@FXML private Button applyButton;
	@FXML private Label status;
	private final Map<Field, Node> inputs = new LinkedHashMap<>();
	private final Map<Field, String> baselineInputs = new LinkedHashMap<>();
	private final List<MaskRow> maskRows = new ArrayList<>();
	private List<String> baselineMasks = List.of();
	private boolean baselineReady;
	private VBox masksBox;

	@FXML
	public void initialize() {
		if (ConfigLoader.config == null) {
			status.setText("Load a project to edit its configuration.");
			return;
		}
		applyButton.setTooltip(help("apply"));
		GuiInstitutionBootstrap.initialize();
		boolean hasInstitutions = !Institutes_Set.getInstitutes().isEmpty();
		List<String> pageTitles = hasInstitutions
				? List.of("Paths", "Mechanisms", "Outputs", "Institutions and coupling")
				: List.of("Paths", "Mechanisms", "Outputs");
		for (String title : pageTitles) {
			VBox rows = new VBox(10);
			rows.setPadding(new Insets(16));
			ScrollPane scroll = new ScrollPane(rows);
			scroll.setFitToWidth(true);
			pages.getTabs().add(new Tab(title, scroll));
		}
		for (Field field : Config.class.getFields()) {
			if (!Modifier.isPublic(field.getModifiers())) continue;
			String key = field.getName();
			if (key.equals("scenario") || key.equals("r_script_runner") || OUTPUTS.contains(key)
					|| key.equals("averaged_residual_demand_per_cell")
					|| key.equals("cell_behaviour_logistic_steepness")
					|| ADVANCED.contains(key) && !hasInstitutions) continue;
			if (key.equals("mask")) {
				addMaskEditor();
				continue;
			}
			int page = PATHS.contains(key) ? 0 : OUTPUTS.contains(key) ? 2 : ADVANCED.contains(key) ? 3 : 1;
			addField(field, page);
		}
		try {
			addOutputSection();
		} catch (NoSuchFieldException | IllegalAccessException e) {
			throw new IllegalStateException("Cannot display output settings", e);
		}
		captureBaseline();
		status.setText("Apply updates the current session. Input path changes reload the model. The source YAML is unchanged.");
	}

	private void addOutputSection() throws NoSuchFieldException, IllegalAccessException {
		addSynchronizationRow("map_synchronisation", "map_synchronisation_gap", "Map synchronization");
		addSynchronizationRow("chart_synchronisation", "chart_synchronisation_gap", "Chart synchronization");
		VBox rows = (VBox) ((ScrollPane) pages.getTabs().get(2).getContent()).getContent();
		rows.getChildren().add(new Separator());
		Label heading = new Label("Output generation");
		heading.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");
		Tooltip.install(heading, help("generate_output_files"));
		rows.getChildren().add(heading);
		for (String key : List.of("generate_output_files", "generate_map_output_files", "map_output_years")) {
			addField(Config.class.getField(key), 2);
		}
		rows.getChildren().add(new Separator());
		addField(Config.class.getField("map_png"), 2);
		rows.getChildren().add(new Separator());
		addField(Config.class.getField("cell_output_columns"), 2);
		for (String key : List.of("generate_land_fragmentation_output", "track_changes")) {
			addField(Config.class.getField(key), 2);
		}
		addBooleanGroup("Loggers", List.of("export_logger", "logger_info", "logger_warn", "logger_trace"),
				List.of("Export", "Info", "Warnings", "Trace"));
		addBooleanGroup("Measures", List.of("print_regional_model_runner_measures",
				"print_abstract_model_runner_measures"), List.of("Regional runner", "Model runner"));
		addField(Config.class.getField("comments"), 2);
		CheckBox outputFiles = (CheckBox) inputs.get(Config.class.getField("generate_output_files"));
		CheckBox mapOutputs = (CheckBox) inputs.get(Config.class.getField("generate_map_output_files"));
		outputFiles.selectedProperty().addListener((_, _, _) -> updateOutputAvailability());
		mapOutputs.selectedProperty().addListener((_, _, _) -> updateOutputAvailability());
		updateOutputAvailability();
	}

	private void addSynchronizationRow(String switchKey, String gapKey, String label)
			throws NoSuchFieldException, IllegalAccessException {
		Field switchField = Config.class.getField(switchKey);
		Field gapField = Config.class.getField(gapKey);
		CheckBox enabled = new CheckBox(label);
		enabled.setSelected(switchField.getBoolean(null));
		Tooltip.install(enabled, help(switchKey));
		TextField gap = new TextField(String.valueOf(gapField.getInt(null)));
		Tooltip.install(gap, help(gapKey));
		gap.setPrefWidth(75);
		gap.setMaxWidth(75);
		gap.setDisable(!enabled.isSelected());
		enabled.selectedProperty().addListener((_, _, selected) -> {
			gap.setDisable(!selected);
			updateApplyState();
		});
		gap.textProperty().addListener((_, _, _) -> updateApplyState());
		inputs.put(switchField, enabled);
		inputs.put(gapField, gap);
		Label every = new Label("Every");
		Tooltip.install(every, help(gapKey));
		HBox row = new HBox(12, enabled, every, gap);
		row.setAlignment(Pos.CENTER_LEFT);
		((VBox) ((ScrollPane) pages.getTabs().get(2).getContent()).getContent()).getChildren().add(row);
	}

	private void updateOutputAvailability() {
		try {
			boolean outputEnabled = ((CheckBox) inputs.get(Config.class.getField("generate_output_files"))).isSelected();
			boolean mapEnabled = ((CheckBox) inputs.get(Config.class.getField("generate_map_output_files"))).isSelected();
			for (var entry : inputs.entrySet()) {
				String key = entry.getKey().getName();
				if (!OUTPUTS.contains(key) || key.equals("generate_output_files") || SYNC_FIELDS.contains(key)) continue;
				Node row = entry.getValue().getParent();
				if (row != null) row.setDisable(!outputEnabled || MAP_OUTPUT_FIELDS.contains(key) && !mapEnabled);
			}
		} catch (NoSuchFieldException e) {
			throw new IllegalStateException("Missing output switch", e);
		}
	}

	@SuppressWarnings("unchecked")
	private void addField(Field field, int page) {
		try {
			Object value = field.get(Modifier.isStatic(field.getModifiers()) ? null : ConfigLoader.config);
			Node input;
			if (field.getName().equals("map_png")) {
				input = new MapPngEditor((MapPngConfig) value);
			} else if (field.getName().equals("cell_output_columns")) {
				input = new CellColumnsEditor((List<Object>) value);
			} else if (field.getName().equals("map_output_years")) {
				input = new MapYearsEditor(value);
			} else if (field.getName().equals("comments")) {
				TextArea area = new TextArea(value == null ? "" : String.valueOf(value));
				area.setWrapText(true);
				area.setPrefRowCount(5);
				area.setPrefWidth(420);
				input = area;
			} else if (field.getName().equals("cell_selection")) {
				ChoiceBox<String> choice = new ChoiceBox<>();
				choice.getItems().addAll("Rank", "Random");
				choice.setValue("random".equalsIgnoreCase(String.valueOf(value)) ? "Random" : "Rank");
				choice.setPrefWidth(150);
				input = choice;
			} else if (field.getType() == boolean.class) {
				CheckBox box = new CheckBox();
				box.setSelected((boolean) value);
				input = box;
			} else {
				TextField text = field.getName().contains("api_key") ? new PasswordField() : new TextField();
				text.setText(PATHS.contains(field.getName()) && !field.getName().equals("scenario")
						? canonicalPath(field.getName(), value == null ? "" : String.valueOf(value))
						: value == null ? "" : String.valueOf(value));
				text.setPrefWidth(420);
				text.setMinWidth(100);
				if (field.getName().equals("project_path") || field.getName().equals("scenario"))
					text.setEditable(false);
				input = text;
			}
			inputs.put(field, input);
			if (!(input instanceof OutputEditor)) Tooltip.install(input, help(field.getName()));
			if (input instanceof CheckBox box) box.selectedProperty().addListener((_, _, _) -> updateApplyState());
			else if (input instanceof ChoiceBox<?> choice) choice.valueProperty().addListener((_, _, _) -> updateApplyState());
			else if (input instanceof TextArea area) area.textProperty().addListener((_, _, _) -> updateApplyState());
			else if (input instanceof TextField text) text.textProperty().addListener((_, _, _) -> updateApplyState());
			boolean fullWidth = field.getName().equals("map_png") || field.getName().equals("cell_output_columns");
			HBox row;
			if (fullWidth) {
				row = new HBox(input);
				row.setAlignment(Pos.TOP_LEFT);
			} else {
				Label label = new Label(displayLabel(field.getName()));
				label.setMinWidth(180);
				label.setPrefWidth(230);
				label.setTooltip(help(field.getName()));
				row = new HBox(12, label, input);
				row.setAlignment(Pos.CENTER_LEFT);
			}
			HBox.setHgrow(input, Priority.ALWAYS);
			((VBox) ((ScrollPane) pages.getTabs().get(page).getContent()).getContent()).getChildren().add(row);
		} catch (IllegalAccessException e) {
			throw new IllegalStateException("Cannot display " + field.getName(), e);
		}
	}

	private static String displayLabel(String raw) {
		String label = raw.replace('_', ' ');
		return label.isEmpty() ? label : Character.toUpperCase(label.charAt(0)) + label.substring(1);
	}

	private static Tooltip help(String key) {
		Tooltip tooltip = new Tooltip(RunConfigHelp.description(key));
		tooltip.setWrapText(true);
		tooltip.setMaxWidth(380);
		tooltip.setShowDelay(Duration.millis(400));
		return tooltip;
	}

	private void addBooleanGroup(String title, List<String> keys, List<String> labels)
			throws NoSuchFieldException, IllegalAccessException {
		HBox row = new HBox(16);
		row.setAlignment(Pos.CENTER_LEFT);
		Label heading = new Label(title);
		heading.setMinWidth(180);
		heading.setPrefWidth(230);
		Tooltip.install(heading, help(title.equals("Loggers") ? "loggers" : "measures"));
		row.getChildren().add(heading);
		for (int i = 0; i < keys.size(); i++) {
			Field field = Config.class.getField(keys.get(i));
			CheckBox box = new CheckBox(labels.get(i));
			box.setSelected(field.getBoolean(Modifier.isStatic(field.getModifiers()) ? null : ConfigLoader.config));
			box.setTooltip(help(keys.get(i)));
			box.selectedProperty().addListener((_, _, _) -> updateApplyState());
			inputs.put(field, box);
			row.getChildren().add(box);
		}
		((VBox) ((ScrollPane) pages.getTabs().get(2).getContent()).getContent()).getChildren().add(row);
	}

	private void addMaskEditor() {
		masksBox = new VBox(8);
		Label title = new Label("Land control masks");
		title.setStyle("-fx-font-weight: bold;");
		Tooltip.install(title, help("mask"));
		Button add = new Button("+ Add mask");
		add.setTooltip(help("mask"));
		add.setOnAction(_ -> addMaskRow(null));
		VBox section = new VBox(8, title, masksBox, add);
		((VBox) ((ScrollPane) pages.getTabs().getFirst().getContent()).getContent()).getChildren().add(section);
		availableMasks().forEach(this::addMaskRow);
	}

	private void addMaskRow(MaskConfig mask) {
		TextField name = new TextField(mask == null || mask.name == null ? "" : mask.name);
		name.setTooltip(help("mask.name"));
		name.setPromptText("Mask name");
		name.setPrefWidth(120);
		CheckBox forced = new CheckBox("Forced");
		forced.setTooltip(help("mask.isforced"));
		forced.setSelected(mask == null || mask.isforced);
		TextField priority = new TextField(mask == null || mask.priority == null ? "" : mask.priority.toString());
		priority.setTooltip(help("mask.priority"));
		priority.setPromptText("Priority");
		priority.setPrefWidth(80);
		TextField directory = new TextField(mask == null ? "" : maskDirectory(mask));
		directory.setTooltip(help("mask.directoryPath"));
		directory.setPromptText("Directory path (optional)");
		HBox.setHgrow(directory, Priority.ALWAYS);
		Button remove = new Button("Remove");
		remove.setTooltip(help("mask"));
		HBox row = new HBox(8, name, forced, priority, directory, remove);
		row.setAlignment(Pos.CENTER_LEFT);
		MaskRow entry = new MaskRow(name, forced, priority, directory);
		maskRows.add(entry);
		masksBox.getChildren().add(row);
		name.textProperty().addListener((_, _, _) -> updateApplyState());
		forced.selectedProperty().addListener((_, _, _) -> updateApplyState());
		priority.textProperty().addListener((_, _, _) -> updateApplyState());
		directory.textProperty().addListener((_, _, _) -> updateApplyState());
		updateApplyState();
		remove.setOnAction(_ -> {
			maskRows.remove(entry);
			masksBox.getChildren().remove(row);
			updateApplyState();
		});
	}

	/** Show the YAML mask list, or the same scenario/default folders used by automatic mask discovery. */
	static List<MaskConfig> availableMasks() {
		if (ConfigLoader.config != null && ConfigLoader.config.mask != null) return ConfigLoader.config.mask;
		Path project = ProjectLoader.getProjectPath();
		if (project == null) return List.of();
		Path root = project.resolve("worlds/LandUseControl");
		if (!Files.isDirectory(root)) root = project.resolve("world/LandUseControl");
		if (!Files.isDirectory(root)) return List.of();
		String scenario = ProjectLoader.getScenario();
		List<MaskConfig> result = new ArrayList<>();
		try (Stream<Path> folders = Files.list(root)) {
			for (Path folder : folders.filter(Files::isDirectory).sorted((a, b) ->
					a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString())).toList()) {
				Path selected = scenario == null || scenario.isBlank() ? null : folder.resolve(scenario);
				if (selected == null || !Files.isDirectory(selected)) selected = folder.resolve("default");
				if (!Files.isDirectory(selected)) continue;
				try (Stream<Path> files = Files.list(selected)) {
					if (files.noneMatch(file -> Files.isRegularFile(file)
							&& file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".csv")
							&& !file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).contains("restriction")
							&& MASK_YEAR.matcher(file.getFileName().toString()).find())) continue;
				}
				MaskConfig mask = new MaskConfig();
				mask.name = folder.getFileName().toString();
				mask.isforced = true;
				mask.priority = result.size() + 1;
				mask.directoryPath = selected.toString();
				result.add(mask);
			}
		} catch (java.io.IOException e) {
			return result;
		}
		return result;
	}

	private List<MaskConfig> readMasks() {
		if (maskRows.isEmpty()) return null;
		List<MaskConfig> result = new ArrayList<>();
		Set<String> names = new HashSet<>();
		for (MaskRow row : maskRows) {
			MaskConfig mask = new MaskConfig();
			mask.name = row.name.getText().trim();
			if (mask.name.isEmpty() || !names.add(mask.name.toLowerCase()))
				throw new IllegalArgumentException("Mask names must be non-empty and unique");
			mask.isforced = row.forced.isSelected();
			String rank = row.priority.getText().trim();
			try {
				mask.priority = rank.isEmpty() ? null : Integer.valueOf(rank);
			} catch (NumberFormatException e) {
				throw new IllegalArgumentException("Invalid priority for mask " + mask.name, e);
			}
			mask.directoryPath = row.directory.getText().trim();
			result.add(mask);
		}
		return result;
	}

	private record MaskRow(TextField name, CheckBox forced, TextField priority, TextField directory) { }

	private static String maskDirectory(MaskConfig mask) {
		String configured = mask.directoryPath == null ? "" : mask.directoryPath;
		if (exists(configured)) return configured;
		Path root = ProjectLoader.getProjectPath();
		if (root == null || mask.name == null) return "";
		String scenario = ProjectLoader.getScenario();
		return firstExisting(root.resolve("worlds").resolve("LandUseControl").resolve(mask.name)
				.resolve(scenario == null ? "" : scenario),
				root.resolve("worlds/LandUseControl").resolve(mask.name).resolve("default"),
				root.resolve("world/LandUseControl").resolve(mask.name).resolve(scenario == null ? "" : scenario),
				root.resolve("world/LandUseControl").resolve(mask.name).resolve("default"));
	}

	/** Replace scenario paths before the runner loads the newly selected scenario. */
	void selectScenarioPaths(String previousScenario) {
		for (String key : SCENARIO_PATHS) {
			try {
				Field field = Config.class.getField(key);
				String configured = (String) field.get(ConfigLoader.config);
				String canonical = canonicalPath(key, "");
				if (!canonical.isEmpty()) field.set(ConfigLoader.config, canonical);
				else if (containsPathSegment(configured, previousScenario)) field.set(ConfigLoader.config, "");
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException("Cannot update scenario path " + key, e);
			}
		}
		if (ConfigLoader.config.mask != null) {
			for (MaskConfig mask : ConfigLoader.config.mask) {
				if (mask == null || mask.name == null || !containsPathSegment(mask.directoryPath, previousScenario)) continue;
				String selected = canonicalMaskDirectory(mask.name);
				if (!selected.isEmpty()) mask.directoryPath = selected;
			}
		}
	}

	private static String canonicalMaskDirectory(String name) {
		Path project = ProjectLoader.getProjectPath();
		if (project == null || name == null) return "";
		String scenario = ProjectLoader.getScenario();
		if (scenario == null || scenario.isBlank()) return "";
		return firstExisting(project.resolve("worlds/LandUseControl").resolve(name).resolve(scenario),
				project.resolve("worlds/LandUseControl").resolve(name).resolve("default"),
				project.resolve("world/LandUseControl").resolve(name).resolve(scenario),
				project.resolve("world/LandUseControl").resolve(name).resolve("default"));
	}

	private static boolean containsPathSegment(String path, String segment) {
		if (path == null || segment == null || segment.isBlank()) return false;
		try {
			for (Path part : Path.of(path)) if (part.toString().equalsIgnoreCase(segment)) return true;
		} catch (java.nio.file.InvalidPathException e) {
			return false;
		}
		return false;
	}

	void refreshForScenario() {
		for (var entry : inputs.entrySet()) {
			String key = entry.getKey().getName();
			if (key.equals("map_output_years") && entry.getValue() instanceof MapYearsEditor oldEditor) {
				MapYearsEditor updated = new MapYearsEditor(ConfigLoader.config.map_output_years);
				HBox row = (HBox) oldEditor.getParent();
				row.getChildren().set(row.getChildren().indexOf(oldEditor), updated);
				entry.setValue(updated);
				baselineInputs.put(entry.getKey(), controlValue(updated));
				continue;
			}
			if (!PATHS.contains(key) || !(entry.getValue() instanceof TextField text)) continue;
			try {
				Object value = entry.getKey().get(ConfigLoader.config);
				text.setText(canonicalPath(key, value == null ? "" : String.valueOf(value)));
				baselineInputs.put(entry.getKey(), controlValue(text));
			} catch (IllegalAccessException e) {
				throw new IllegalStateException("Cannot refresh " + key, e);
			}
		}
		maskRows.clear();
		masksBox.getChildren().clear();
		availableMasks().forEach(this::addMaskRow);
		baselineMasks = maskValues();
		updateApplyState();
	}

	private void captureBaseline() {
		baselineInputs.clear();
		inputs.forEach((field, control) -> baselineInputs.put(field, controlValue(control)));
		baselineMasks = maskValues();
		baselineReady = true;
		updateApplyState();
	}

	private void updateApplyState() {
		if (applyButton == null || !baselineReady) return;
		applyButton.setDisable(!hasPendingChanges());
	}

	private boolean hasPendingChanges() {
		return baselineReady && (inputs.entrySet().stream()
				.anyMatch(entry -> !controlValue(entry.getValue()).equals(baselineInputs.get(entry.getKey())))
				|| !maskValues().equals(baselineMasks));
	}

	boolean confirmPendingChangesBeforeRun() {
		if (!hasPendingChanges()) return true;
		ButtonType applyAndRun = new ButtonType("Apply and run", ButtonBar.ButtonData.OK_DONE);
		ButtonType runWithoutApplying = new ButtonType("Run without applying", ButtonBar.ButtonData.NO);
		Alert prompt = new Alert(Alert.AlertType.CONFIRMATION);
		prompt.setTitle("Pending configuration changes");
		prompt.setHeaderText("Apply configuration changes before running?");
		prompt.setContentText("Your edits have not yet been applied to the current session.");
		prompt.getButtonTypes().setAll(applyAndRun, runWithoutApplying, ButtonType.CANCEL);
		ButtonType choice = prompt.showAndWait().orElse(ButtonType.CANCEL);
		if (choice == applyAndRun) return applyChanges();
		return choice == runWithoutApplying;
	}

	void showPathReloadedStatus() {
		status.setText("Input paths applied; model and workspace reloaded.");
	}

	private static String controlValue(Node control) {
		if (control instanceof OutputEditor editor) return editor.snapshot();
		if (control instanceof ChoiceBox<?> choice) return String.valueOf(choice.getValue());
		if (control instanceof CheckBox box) return Boolean.toString(box.isSelected());
		if (control instanceof TextArea area) return area.getText();
		return ((TextField) control).getText();
	}

	private List<String> maskValues() {
		return maskRows.stream().map(row -> String.join("\u0000", row.name.getText(),
				Boolean.toString(row.forced.isSelected()), row.priority.getText(), row.directory.getText())).toList();
	}

	private abstract class OutputEditor extends VBox {
		OutputEditor() { super(7); }
		abstract String snapshot();
		abstract Object value();

		CheckBox option(VBox container, String label, boolean selected, String helpKey) {
			CheckBox box = new CheckBox(displayLabel(label));
			box.setSelected(selected);
			box.setTooltip(help(helpKey));
			box.selectedProperty().addListener((_, _, _) -> updateApplyState());
			container.getChildren().add(box);
			return box;
		}
	}

	private final class OptionGroup {
		private final CheckMenuItem all;
		private final Map<String, CheckMenuItem> choices = new LinkedHashMap<>();
		private final MenuButton button;
		private final String label;

		OptionGroup(VBox container, String label, String helpKey, List<String> names, boolean allSelected,
				List<String> selectedNames) {
			this.label = label;
			button = new MenuButton();
			button.setPrefWidth(260);
			button.setTooltip(help(helpKey));
			all = new CheckMenuItem("All");
			all.setSelected(allSelected);
			button.getItems().add(all);
			Menu section = null;
			int index = 0;
			for (String name : names) {
				if (names.size() > 14 && index % 12 == 0) {
					section = new Menu("Options " + (index + 1) + "–" + Math.min(index + 12, names.size()));
					button.getItems().add(section);
				}
				CheckMenuItem choice = new CheckMenuItem(displayLabel(name));
				choice.setSelected(selectedNames.contains(name) && !allSelected);
				choices.put(name, choice);
				if (section == null) button.getItems().add(choice);
				else section.getItems().add(choice);
				choice.selectedProperty().addListener((_, _, selected) -> {
					if (selected) all.setSelected(false);
					refreshLabel();
					updateApplyState();
				});
				index++;
			}
			all.selectedProperty().addListener((_, _, selected) -> {
				if (selected) choices.values().forEach(choice -> choice.setSelected(false));
				refreshLabel();
				updateApplyState();
			});
			refreshLabel();
			container.getChildren().add(button);
		}

		private void refreshLabel() {
			List<String> selected = selected();
			button.setText(label + ": " + (selected.equals(List.of("ALL")) ? "All"
					: selected.isEmpty() ? "None" : selected.size() + " selected"));
		}

		List<String> selected() {
			if (all.isSelected()) return List.of("ALL");
			return choices.entrySet().stream().filter(entry -> entry.getValue().isSelected())
					.map(Map.Entry::getKey).toList();
		}
	}

	private static List<String> optionNames(List<String> available, List<String> configured) {
		Set<String> names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		if (available != null) available.stream().filter(name -> name != null && !name.isBlank()).forEach(names::add);
		if (configured != null) configured.stream().filter(name -> name != null && !name.isBlank()).forEach(names::add);
		return List.copyOf(names);
	}

	private static List<String> configuredNames(List<String> tokens, String prefix) {
		if (tokens == null) return List.of();
		return tokens.stream().filter(token -> token != null && token.startsWith(prefix))
				.map(token -> token.substring(prefix.length())).filter(name -> !name.equalsIgnoreCase("ALL"))
				.toList();
	}

	private static GridPane twoColumnChoices(VBox checkboxes, VBox menus) {
		GridPane grid = new GridPane();
		grid.setHgap(24);
		grid.setMaxWidth(Double.MAX_VALUE);
		ColumnConstraints left = new ColumnConstraints();
		left.setPercentWidth(50);
		ColumnConstraints right = new ColumnConstraints();
		right.setPercentWidth(50);
		grid.getColumnConstraints().addAll(left, right);
		grid.add(checkboxes, 0, 0);
		grid.add(menus, 1, 0);
		return grid;
	}

	private final class MapPngEditor extends OutputEditor {
		private final MapPngConfig original;
		private final CheckBox enabled;
		private final VBox details = new VBox(7);
		private final VBox menuColumn = new VBox(10);
		private final Map<String, CheckBox> simple = new LinkedHashMap<>();
		private final Map<String, OptionGroup> groups = new LinkedHashMap<>();
		private final List<String> otherTokens;
		private final String initialSnapshot;

		MapPngEditor(MapPngConfig configured) {
			setAlignment(Pos.TOP_LEFT);
			setMaxWidth(Double.MAX_VALUE);
			original = configured;
			MapPngConfig current = configured == null ? new MapPngConfig() : configured;
			List<String> selected = current.single_value == null ? List.of()
					: current.single_value.stream().filter(token -> token != null && !token.isBlank()).toList();
			Label title = new Label("Map PNG");
			title.setStyle("-fx-font-weight: bold;");
			Tooltip.install(title, help("map_png"));
			getChildren().add(title);
			enabled = option(this, "Enabled", current.enabled, "map_png.enabled");
			details.setPadding(new Insets(0, 0, 0, 16));
			VBox checkboxColumn = new VBox(6);
			Label singleMaps = new Label("Single maps");
			Tooltip.install(singleMaps, help("map_png"));
			checkboxColumn.getChildren().add(singleMaps);
			VBox simpleBox = new VBox(4);
			simpleBox.setPadding(new Insets(0, 0, 0, 12));
			for (String token : List.of("owner", "land_taxes_subsidies", "forced_mask",
					"owners_life_counter", "competitiveness")) {
				simple.put(token, option(simpleBox, token, selected.contains(token), "map_png." + token));
			}
			checkboxColumn.getChildren().add(simpleBox);
			addGroup("service_taxes_subsidies:", "Service taxes and subsidies", ServiceSet.getServicesList(), selected);
			addGroup("behaviour:", "Behaviour", CellBehaviour.parameterNames(), selected);
			addGroup("capital:", "Capital", CapitalUpdater.getCapitalsList(), selected);
			addGroup("service:", "Service", ServiceSet.getServicesList(), selected);
			details.getChildren().add(twoColumnChoices(checkboxColumn, menuColumn));
			details.setDisable(!enabled.isSelected());
			enabled.selectedProperty().addListener((_, _, selectedEnabled) -> details.setDisable(!selectedEnabled));
			getChildren().add(details);
			otherTokens = selected.stream().filter(token -> !simple.containsKey(token)
					&& groups.keySet().stream().noneMatch(token::startsWith)).toList();
			initialSnapshot = snapshot();
		}

		private void addGroup(String prefix, String label, List<String> available, List<String> selected) {
			groups.put(prefix, new OptionGroup(menuColumn, label,
					"map_png." + prefix.substring(0, prefix.length() - 1),
					optionNames(available, configuredNames(selected, prefix)),
					selected.contains(prefix + "ALL"), configuredNames(selected, prefix)));
		}

		private List<String> selections() {
			List<String> result = new ArrayList<>();
			simple.forEach((token, box) -> { if (box.isSelected()) result.add(token); });
			groups.forEach((prefix, group) -> group.selected().forEach(name -> result.add(prefix + name)));
			result.addAll(otherTokens);
			return result;
		}

		@Override String snapshot() { return enabled.isSelected() + "\u0000" + selections(); }

		@Override Object value() {
			if (snapshot().equals(initialSnapshot)) return original;
			MapPngConfig map = new MapPngConfig();
			map.enabled = enabled.isSelected();
			map.single_value = selections();
			map.dual_value = original == null ? List.of() : original.dual_value;
			map.triple_value = original == null ? List.of() : original.triple_value;
			return map;
		}
	}

	private final class CellColumnsEditor extends OutputEditor {
		private final List<Object> original;
		private final VBox menuColumn = new VBox(10);
		private final Map<String, CheckBox> simple = new LinkedHashMap<>();
		private final Map<String, OptionGroup> groups = new LinkedHashMap<>();
		private final String initialSnapshot;

		CellColumnsEditor(List<Object> configured) {
			setAlignment(Pos.TOP_LEFT);
			setMaxWidth(Double.MAX_VALUE);
			original = configured;
			List<Object> selected = configured == null
					? List.of("cell_id", "coordinates", "aft_name", Map.of("services", "ALL")) : configured;
			Label title = new Label("Cell CSV columns");
			title.setStyle("-fx-font-weight: bold;");
			Tooltip.install(title, help("cell_output_columns"));
			getChildren().add(title);
			VBox simpleBox = new VBox(4);
			for (String token : List.of("cell_id", "coordinates", "aft_id", "aft_name",
					"utility", "owner_life_counter")) {
				simple.put(token, option(simpleBox, token, selected.contains(token),
						"cell_output_columns." + token));
			}
			addGroup("services", "Services", ServiceSet.getServicesList(), selected);
			addGroup("capitals", "Capitals", CapitalUpdater.getCapitalsList(), selected);
			addGroup("service_taxes", "Service taxes", ServiceSet.getServicesList(), selected);
			addGroup("aft_taxes", "AFT taxes", new ArrayList<>(AFTsLoader.getAftHash().keySet()), selected);
			getChildren().add(twoColumnChoices(simpleBox, menuColumn));
			initialSnapshot = snapshot();
		}

		private void addGroup(String key, String label, List<String> available, List<Object> selected) {
			Object selection = selected.stream().filter(item -> item instanceof Map<?, ?> map && map.containsKey(key))
					.map(item -> ((Map<?, ?>) item).get(key)).findFirst().orElse(null);
			List<String> names = selection instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of();
			groups.put(key, new OptionGroup(menuColumn, label, "cell_output_columns." + key,
					optionNames(available, names),
					"ALL".equalsIgnoreCase(String.valueOf(selection)), names));
		}

		private List<Object> selections() {
			List<Object> result = new ArrayList<>();
			simple.forEach((token, box) -> { if (box.isSelected()) result.add(token); });
			groups.forEach((key, group) -> {
				List<String> names = group.selected();
				if (!names.isEmpty()) result.add(Map.of(key, names.equals(List.of("ALL")) ? "ALL" : names));
			});
			return result;
		}

		@Override String snapshot() { return selections().toString(); }

		@Override Object value() {
			if (snapshot().equals(initialSnapshot)) return original;
			List<Object> selected = selections();
			de.cesr.crafty.core.utils.graphics.CellCsvOutputCli.parse(selected);
			return selected;
		}
	}

	private final class MapYearsEditor extends OutputEditor {
		private enum Mode { ALL, FREQUENCY, SELECTED }
		private final Object original;
		private final MenuButton button = new MenuButton();
		private final TextField frequency = new TextField();
		private final HBox frequencyRow;
		private final Map<Integer, CheckMenuItem> years = new LinkedHashMap<>();
		private Mode mode;
		private final String initialSnapshot;

		MapYearsEditor(Object configured) {
			original = configured;
			mode = configured instanceof Number number && number.intValue() == 1 ? Mode.ALL
					: configured instanceof List<?> ? Mode.SELECTED : Mode.FREQUENCY;
			button.setPrefWidth(260);
			button.setTooltip(help("map_output_years"));
			MenuItem all = new MenuItem("All years");
			all.setOnAction(_ -> changeMode(Mode.ALL));
			button.getItems().add(all);
			MenuItem interval = new MenuItem("Every N years");
			interval.setOnAction(_ -> changeMode(Mode.FREQUENCY));
			button.getItems().add(interval);
			int initialFrequency = configured instanceof Number number && number.intValue() > 0
					? number.intValue() : Math.max(1, ConfigLoader.config.map_output_frequency);
			frequency.setText(String.valueOf(initialFrequency));
			frequency.setTooltip(help("map_output_years.frequency"));
			frequency.setPrefWidth(65);
			frequency.setMaxWidth(65);
			frequency.textProperty().addListener((_, _, _) -> {
				refreshLabel();
				updateApplyState();
			});
			Label every = new Label("Every");
			Tooltip.install(every, help("map_output_years.frequency"));
			frequencyRow = new HBox(8, every, frequency, new Label("Years"));
			frequencyRow.setAlignment(Pos.CENTER_LEFT);
			Set<Integer> choices = new java.util.TreeSet<>();
			if (Timestep.getStartYear() > 0 && Timestep.getEndtYear() >= Timestep.getStartYear()) {
				for (int year = Timestep.getStartYear(); year <= Timestep.getEndtYear(); year++) choices.add(year);
			}
			if (configured instanceof List<?> list) {
				for (Object item : list) if (item instanceof Number number) choices.add(number.intValue());
			}
			Map<Integer, Menu> decades = new LinkedHashMap<>();
			for (int year : choices) {
				int decade = Math.floorDiv(year, 10) * 10;
				Menu decadeMenu = decades.computeIfAbsent(decade, key -> {
					Menu menu = new Menu(key + "–" + (key + 9));
					button.getItems().add(menu);
					return menu;
				});
				CheckMenuItem item = new CheckMenuItem(String.valueOf(year));
				item.setSelected(configured instanceof List<?> list && list.contains(year));
				item.selectedProperty().addListener((_, _, selected) -> {
					if (selected) mode = Mode.SELECTED;
					else if (selectedYears().isEmpty() && mode == Mode.SELECTED) mode = Mode.ALL;
					refreshLabel();
					updateApplyState();
				});
				years.put(year, item);
				decadeMenu.getItems().add(item);
			}
			getChildren().addAll(button, frequencyRow);
			refreshLabel();
			initialSnapshot = snapshot();
		}

		private void changeMode(Mode next) {
			if (next != Mode.SELECTED) years.values().forEach(item -> item.setSelected(false));
			mode = next;
			refreshLabel();
			updateApplyState();
		}

		private List<Integer> selectedYears() {
			return years.entrySet().stream().filter(entry -> entry.getValue().isSelected())
					.map(Map.Entry::getKey).toList();
		}

		private void refreshLabel() {
			frequencyRow.setVisible(mode == Mode.FREQUENCY);
			frequencyRow.setManaged(mode == Mode.FREQUENCY);
			button.setText(switch (mode) {
				case ALL -> "All years";
				case FREQUENCY -> "Every " + frequency.getText().trim() + " years";
				case SELECTED -> selectedYears().size() + " years selected";
			});
		}

		@Override String snapshot() {
			return mode + "\u0000" + (mode == Mode.FREQUENCY ? frequency.getText() : "")
					+ "\u0000" + (mode == Mode.SELECTED ? selectedYears() : "");
		}

		@Override Object value() {
			if (snapshot().equals(initialSnapshot)) return original;
			return switch (mode) {
				case ALL -> 1;
				case FREQUENCY -> parseFrequency(frequency.getText());
				case SELECTED -> {
					List<Integer> chosen = selectedYears();
					if (chosen.isEmpty()) throw new IllegalArgumentException("Select at least one map year");
					yield new ArrayList<>(chosen);
				}
			};
		}
	}

	static int parseFrequency(String text) {
		try {
			int interval = Integer.parseInt(text.trim());
			if (interval > 0) return interval;
		} catch (NumberFormatException e) {
			// The same message covers non-numeric and non-positive values.
		}
		throw new IllegalArgumentException("Map output frequency must be a positive whole number");
	}

	static String canonicalPath(String key, String configured) {
		if (key.equals("project_path")) {
			Path root = ProjectLoader.getProjectPath();
			return root == null ? "" : root.toString();
		}
		if (exists(configured)) return configured;
		Path root = ProjectLoader.getProjectPath();
		if (root == null) return "";
		String scenario = ProjectLoader.getScenario();
		String selected = scenario == null ? "" : scenario;
		return switch (key) {
			case "metadata_directory" -> firstExisting(root.resolve("csv"), root.resolve("metaData"));
			case "baseline_path" -> firstMatchingFile(root.resolve("worlds"), "baseline_map");
			case "capitals_directory" -> firstExisting(root.resolve("worlds/capitals").resolve(selected));
			case "gis_path" -> firstFile(root.resolve("GIS"));
			case "service_demands_path" -> firstExisting(root.resolve("services/demand").resolve(selected));
			case "service_utility_weights_path" -> firstExisting(root.resolve("services/Service_Utility_Weights").resolve(selected));
			case "aft_production_parameters_directory" -> firstExisting(root.resolve("AFTs/production").resolve(selected),
					root.resolve("AFTs/production/default_production"));
			case "aft_behaviour_parameters_directory", "category_give_in_distributions_directory" ->
					firstExisting(root.resolve("AFTs/behaviour").resolve(selected));
			case "cell_behaviour_parameters_directory" -> firstExisting(root.resolve("worlds/behaviour").resolve(selected));
			case "capital_degradation_directory" -> firstExisting(root.resolve("worlds/capitals_degradation").resolve(selected),
					root.resolve("worlds/capitals_degradation/default_capitals_degradation"));
			case "shock_maps_directory" -> firstExisting(root.resolve("worlds/shocks").resolve(selected));
			case "aft_capital_adjustments_directory" -> firstExisting(root.resolve("AFTs/capital_adjustments").resolve(selected));
			case "waiting_flags_path" -> firstExisting(root.resolve("worlds/waiting_flags").resolve(selected));
			default -> "";
		};
	}

	private static boolean exists(String path) {
		if (path == null || path.isBlank()) return false;
		try {
			return Files.exists(Path.of(path));
		} catch (java.nio.file.InvalidPathException e) {
			return false;
		}
	}

	private static String firstExisting(Path... candidates) {
		for (Path candidate : candidates) if (Files.exists(candidate)) return candidate.toString();
		return "";
	}

	private static String firstFile(Path directory) {
		return firstMatchingFile(directory, ".csv");
	}

	private static String firstMatchingFile(Path directory, String namePart) {
		if (!Files.isDirectory(directory)) return "";
		try (var files = Files.list(directory)) {
			return files.filter(Files::isRegularFile)
					.filter(p -> p.getFileName().toString().toLowerCase().contains(namePart))
					.sorted().map(Path::toString).findFirst().orElse("");
		} catch (java.io.IOException e) {
			return "";
		}
	}

	@FXML
	private void apply() {
		applyChanges();
	}

	private boolean applyChanges() {
		try {
			TabPaneController tabs = TabPaneController.getInstance();
			if (tabs != null && tabs.isSimulationRunning()) {
				throw new IllegalStateException("Stop or finish the simulation before applying configuration changes");
			}
			Map<Field, Object> changes = new LinkedHashMap<>();
			for (var entry : inputs.entrySet()) {
				String key = entry.getKey().getName();
				if (key.equals("project_path") || key.equals("scenario")) continue;
				changes.put(entry.getKey(), parse(entry.getKey(), entry.getValue()));
			}
			changes.put(Config.class.getField("mask"), readMasks());
			validate(changes);
			boolean reloadInputs = !maskValues().equals(baselineMasks);
			for (var entry : changes.entrySet()) {
				String key = entry.getKey().getName();
				if ((key.endsWith("_path") || key.endsWith("_directory"))
						&& !java.util.Objects.equals(entry.getKey().get(ConfigLoader.config), entry.getValue())) {
					reloadInputs = true;
				}
			}
			Map<Field, Object> previous = new LinkedHashMap<>();
			for (Field field : changes.keySet()) {
				previous.put(field, field.get(Modifier.isStatic(field.getModifiers()) ? null : ConfigLoader.config));
			}
			try {
				for (var entry : changes.entrySet())
					entry.getKey().set(Modifier.isStatic(entry.getKey().getModifiers()) ? null : ConfigLoader.config,
							entry.getValue());
				if (reloadInputs && tabs != null) tabs.reloadAfterPathChange();
			} catch (Exception applyFailure) {
				for (var entry : previous.entrySet()) {
					entry.getKey().set(Modifier.isStatic(entry.getKey().getModifiers()) ? null : ConfigLoader.config,
							entry.getValue());
				}
				if (reloadInputs && tabs != null) {
					try {
						tabs.reloadAfterPathChange();
					} catch (Exception restoreFailure) {
						applyFailure.addSuppressed(restoreFailure);
					}
				}
				throw applyFailure;
			}
			status.setText("Configuration applied to the current session.");
			captureBaseline();
			return true;
		} catch (Exception e) {
			status.setText("Configuration not applied: " + e.getMessage());
			new Alert(Alert.AlertType.ERROR, "Configuration not applied: " + e.getMessage()).showAndWait();
			return false;
		}
	}

	private static Object parse(Field field, Node input) throws IllegalAccessException {
		if (input instanceof OutputEditor editor) return editor.value();
		if (input instanceof ChoiceBox<?> choice) return String.valueOf(choice.getValue()).toLowerCase(java.util.Locale.ROOT);
		if (input instanceof CheckBox box) return box.isSelected();
		String text = input instanceof TextArea area ? area.getText().trim() : ((TextField) input).getText().trim();
		Class<?> type = field.getType();
		String key = field.getName();
		try {
			if (type == String.class) return text;
			if (type == int.class) return Integer.parseInt(text);
			if (type == long.class) return Long.parseLong(text);
			if (type == double.class) return Double.parseDouble(text);
			if (type == Double.class) return text.isEmpty() ? null : Double.valueOf(text);
			return parseYamlField(field, text);
		} catch (RuntimeException e) {
			throw new IllegalArgumentException(key + ": " + e.getMessage(), e);
		}
	}

	static Object parseYamlField(Field field, String text) throws IllegalAccessException {
		String key = field.getName();
		Object raw = text.isEmpty() ? null : new Yaml(new SafeConstructor(new LoaderOptions())).load(text);
			if (raw == null) {
				if (key.equals("map_png")) return new de.cesr.crafty.core.utils.general.MapPngConfig();
				if (key.equals("r_script_runner"))
					return new de.cesr.crafty.core.utils.non_java_code_controller.RScriptRunnerConfig();
				return null;
			}
			if (key.equals("mask") && !(raw instanceof List<?>)) throw new IllegalArgumentException("expected a list");
			if (key.equals("map_png") && !(raw instanceof Map<?, ?>)) throw new IllegalArgumentException("expected a mapping");
			if (key.equals("cell_output_columns") && !(raw instanceof List<?>))
				throw new IllegalArgumentException("expected a list");
			if (key.equals("map_output_years") && !(raw instanceof Number) && !(raw instanceof List<?>))
				throw new IllegalArgumentException("expected a number or list");
			Yaml safe = new Yaml(new SafeConstructor(new LoaderOptions()));
			Config typed = new Yaml(new Constructor(Config.class, new LoaderOptions()))
					.load(safe.dump(Map.of(key, raw)));
			return field.get(typed);
	}

	static String yamlValue(String key, Object value) {
		if (value == null) return "";
		Yaml yaml = new Yaml();
		if (key.equals("mask")) {
			List<Map<String, Object>> masks = new java.util.ArrayList<>();
			for (Object item : (List<?>) value) {
				de.cesr.crafty.core.cli.MaskConfig mask = (de.cesr.crafty.core.cli.MaskConfig) item;
				Map<String, Object> row = new LinkedHashMap<>();
				row.put("name", mask.name);
				row.put("isforced", mask.isforced);
				row.put("priority", mask.priority);
				row.put("directoryPath", mask.directoryPath);
				masks.add(row);
			}
			return yaml.dump(masks);
		}
		if (key.equals("map_png")) {
			de.cesr.crafty.core.utils.general.MapPngConfig map =
					(de.cesr.crafty.core.utils.general.MapPngConfig) value;
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("enabled", map.enabled);
			row.put("single_value", map.single_value);
			row.put("dual_value", map.dual_value);
			row.put("triple_value", map.triple_value);
			return yaml.dump(row);
		}
		return key.equals("r_script_runner") ? yaml.dumpAsMap(value) : yaml.dump(value);
	}

	private static void validate(Map<Field, Object> changes) {
		for (var entry : changes.entrySet()) {
			String key = entry.getKey().getName();
			Object value = entry.getValue();
			if (value instanceof Double number && (!Double.isFinite(number)
					|| ((key.contains("probability") || key.endsWith("_fraction")) && (number < 0 || number > 1))))
				throw new IllegalArgumentException(key + " must be finite; probabilities and fractions must be 0–1");
			if (value instanceof Integer number && (key.contains("radius") || key.contains("gap")
					|| key.contains("samples") || key.contains("calculations")) && number < 1)
				throw new IllegalArgumentException(key + " must be at least 1");
			if (key.equals("institution_policy_multiplier") && (double) value < 0)
				throw new IllegalArgumentException(key + " must be non-negative");
			if (key.equals("cell_selection") && !Set.of("rank", "random")
					.contains(((String) value).toLowerCase()))
				throw new IllegalArgumentException("cell_selection must be rank or random");
		}
	}
}
