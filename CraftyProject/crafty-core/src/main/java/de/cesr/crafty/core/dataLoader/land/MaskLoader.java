package de.cesr.crafty.core.dataLoader.land;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.cli.CustomLogger;
import de.cesr.crafty.core.cli.MaskConfig;
import de.cesr.crafty.core.dataLoader.ProjectLoader;

/** Discovers YAML-configured or canonical land-use masks and restrictions. */
public final class MaskLoader {

	private static final CustomLogger LOGGER = new CustomLogger(MaskLoader.class);
	private static final Pattern MASK_YEAR = Pattern.compile("(?i)Year[_-]?(\\d{4})");
	private static final Pattern ANY_YEAR = Pattern.compile("(?<!\\d)(\\d{4})(?!\\d)");

	public static Map<String, TreeMap<Integer, Path>> mask_paths = new LinkedHashMap<>();
	public static Map<String, TreeMap<Integer, Path>> restriction_paths = new LinkedHashMap<>();
	public static Map<String, Path> scenario_restriction_paths = new LinkedHashMap<>();
	public static Map<String, Path> default_restriction_paths = new LinkedHashMap<>();
	public static Map<String, MaskMetadata> mask_metadata = new LinkedHashMap<>();

	private MaskLoader() {
	}

	public static void initialize() {
		mask_paths = new LinkedHashMap<>();
		restriction_paths = new LinkedHashMap<>();
		scenario_restriction_paths = new LinkedHashMap<>();
		default_restriction_paths = new LinkedHashMap<>();
		mask_metadata = new LinkedHashMap<>();

		List<MaskConfig> configured = ConfigLoader.config == null ? null : ConfigLoader.config.mask;
		if (configured == null) {
			discoverAutomatically();
		} else {
			discoverConfigured(configured);
		}
		for (MaskMetadata metadata : orderedMetadata()) {
			String name = metadata.name();
			LOGGER.info("Land control " + name + " forced=" + metadata.forced() + " priority="
					+ metadata.priority() + " mask years=" + mask_paths.get(name).keySet()
					+ " restriction years=" + restriction_paths.get(name).keySet());
		}
	}

	public static List<MaskMetadata> orderedMetadata() {
		return mask_metadata.values().stream().sorted(MaskMetadata.PRIORITY_ORDER).toList();
	}

	public static MaskMetadata metadata(String maskName) {
		if (maskName == null) {
			return null;
		}
		return mask_metadata.values().stream().filter(item -> item.name().equalsIgnoreCase(maskName))
				.findFirst().orElse(null);
	}

	private static void discoverConfigured(List<MaskConfig> configured) {
		int order = 0;
		for (MaskConfig entry : configured) {
			int position = order++;
			if (entry == null || entry.name == null || entry.name.isBlank() || entry.directoryPath == null
					|| entry.directoryPath.isBlank() || entry.priority == null) {
				throw LOGGER.fatalException("Incomplete YAML mask entry at position " + (position + 1)
						+ "; name, priority and directoryPath are required");
			}
			String name = entry.name.trim();
			if (metadata(name) != null) {
				LOGGER.warn("Ignoring duplicate YAML mask name: " + name);
				continue;
			}
			Path directory;
			try {
				directory = Path.of(entry.directoryPath.trim());
			} catch (InvalidPathException e) {
				throw LOGGER.fatalException("Configured mask '" + name + "' has an invalid directoryPath: "
						+ entry.directoryPath);
			}
			if (!directory.isAbsolute()) {
				Path project = ProjectLoader.getProjectPath();
				if (project == null && ConfigLoader.config != null && ConfigLoader.config.project_path != null
						&& !ConfigLoader.config.project_path.isBlank()) {
					project = Path.of(ConfigLoader.config.project_path);
				}
				if (project != null) {
					directory = project.resolve(directory);
				}
			}
			directory = directory.normalize();
			if (!Files.isDirectory(directory)) {
				throw LOGGER.fatalException("Configured mask '" + name + "' directory does not exist: " + directory);
			}
			register(name, entry.isforced, entry.priority, position, directory);
		}
	}

	private static void discoverAutomatically() {
		Path project = ProjectLoader.getProjectPath();
		if (project == null) {
			LOGGER.warn("Cannot automatically discover land-use masks: project path is unavailable");
			return;
		}
		Path root = project.resolve("worlds").resolve("LandUseControl");
		if (!Files.isDirectory(root)) {
			root = project.resolve("world").resolve("LandUseControl");
		}
		if (!Files.isDirectory(root)) {
			LOGGER.warn("No LandUseControl directory found under " + project.resolve("worlds") + " or "
					+ project.resolve("world") + "; continuing without land-use masks");
			return;
		}
		String scenario = ProjectLoader.getScenario();
		try (Stream<Path> folders = Files.list(root)) {
			List<Path> maskFolders = folders.filter(Files::isDirectory)
					.sorted((a, b) -> a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString()))
					.toList();
			int order = 0;
			for (Path maskFolder : maskFolders) {
				Path selected = scenario == null || scenario.isBlank() ? null : maskFolder.resolve(scenario);
				if (selected == null || !Files.isDirectory(selected)) {
					selected = maskFolder.resolve("default");
				}
				if (!Files.isDirectory(selected)) {
					LOGGER.warn("No scenario or default folder for mask " + maskFolder.getFileName());
					continue;
				}
				register(maskFolder.getFileName().toString(), true, order + 1, order, selected);
				order++;
			}
		} catch (IOException e) {
			LOGGER.warn("Cannot scan LandUseControl directory " + root + ": " + e.getMessage());
		}
	}

	private static void register(String name, boolean forced, int priority, int order, Path directory) {
		if (!Files.isDirectory(directory)) {
			LOGGER.warn("Mask directory does not exist: " + directory);
			return;
		}
		TreeMap<Integer, Path> masks = new TreeMap<>();
		TreeMap<Integer, Path> yearly = new TreeMap<>();
		Path generalRestriction = null;
		Path defaultRestriction = null;
		try (Stream<Path> files = Files.list(directory)) {
			for (Path path : files.filter(Files::isRegularFile)
					.filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv"))
					.sorted().toList()) {
				String fileName = path.getFileName().toString();
				if (fileName.toLowerCase(Locale.ROOT).contains("restriction")) {
					Matcher year = ANY_YEAR.matcher(fileName);
					if (year.find()) {
						yearly.put(Integer.parseInt(year.group(1)), path);
					} else if (fileName.toLowerCase(Locale.ROOT).contains("default")) {
						defaultRestriction = path;
					} else {
						generalRestriction = path;
					}
				} else {
					Matcher year = MASK_YEAR.matcher(fileName);
					if (year.find()) {
						masks.put(Integer.parseInt(year.group(1)), path);
					}
				}
			}
		} catch (IOException e) {
			LOGGER.warn("Cannot scan mask directory " + directory + ": " + e.getMessage());
			return;
		}
		if (masks.isEmpty()) {
			LOGGER.warn("No mask files found in " + directory);
			return;
		}
		mask_metadata.put(name, new MaskMetadata(name, forced, priority, order));
		mask_paths.put(name, masks);
		restriction_paths.put(name, yearly);
		if (generalRestriction != null) {
			scenario_restriction_paths.put(name, generalRestriction);
		}
		if (defaultRestriction != null) {
			default_restriction_paths.put(name, defaultRestriction);
		}
	}

	/** Resolves exact-year restrictions before the general or default file. */
	public static Path resolveRestrictionPath(String maskName, int year) {
		TreeMap<Integer, Path> yearly = restriction_paths.get(maskName);
		Path exact = yearly == null ? null : yearly.get(year);
		if (exact != null) {
			return exact;
		}
		Path general = scenario_restriction_paths.get(maskName);
		return general != null ? general : default_restriction_paths.get(maskName);
	}
}
