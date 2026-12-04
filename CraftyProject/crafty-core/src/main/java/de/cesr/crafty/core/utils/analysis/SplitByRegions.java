package de.cesr.crafty.core.utils.analysis;

import java.io.File;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.core.dataLoader.CsvProcessors;
import de.cesr.crafty.core.dataLoader.ProjectLoader;
import de.cesr.crafty.core.dataLoader.land.CellsLoader;
import de.cesr.crafty.core.main.MainHeadless;
import de.cesr.crafty.core.modelRunner.ModelRunner;
import de.cesr.crafty.core.utils.file.PathTools;
import de.cesr.crafty.core.utils.general.Utils;

public class SplitByRegions {

//	1. Initial crafty by region 
//	2. create a hash map country to groups <country,group>
//	3. create a folder for each groups (use group Names)
//		3.1. create the folders structure
//		3.2 copy No-maps data 
//	4. cut map data create the same Name

	static HashMap<String, String> countryToG = new HashMap<>();

	static String[] G = { "OZ" };
	static String[] DataFolderPath = new String[G.length];

	public static void main(String[] args) {
		System.out.println("--Starting CRAFTY GroupSplit --");
		MainHeadless.initializeConfig(args);
		ProjectLoader.pathInitialisation(Paths.get(ConfigLoader.config.project_path));
		MainHeadless.runner = new ModelRunner();
		MainHeadless.runner.start();
		groups();

		for (int i = 0; i < G.length; i++) {
			DataFolderPath[i] = PathTools.makeDirectory(ProjectLoader.getProjectPath().getParent() + File.separator
					+ "CRAFTY-SplitByRegions-" + G[i] + "-Region");
			CraftyDataUpscaler.createDataTemplate(DataFolderPath[i]);
		}
		MapsSpliter(ProjectLoader.getProjectPath() + PathTools.asFolder("worlds"));
		MapsSpliter(ProjectLoader.getProjectPath() + PathTools.asFolder("GIS"));
	}

	private static void groups() {

		String[] g0 = { "Australia",/* "NO", "SE",  "FI" ,"DK","UK", "IE", "EE", "LV", "LT" */};
		initialGroup(G[0], g0);
//		String[] g1 = {"FR",  "DE", "BE", "NL","CH","AT", "LU"};
//		initialGroup(G[1], g1);
//		String[] g2 = { "ES","PT",  "MT",  "HR", "SI", "CY"};
//		initialGroup(G[2], g2);
//		String[] g3 = {"PL","CZ", "SK", "HU", "RO", "BG"};//, "EL"
//		initialGroup(G[3], g3);
	}

	static void MapsSpliter(String folderPath) {
		for (int i = 0; i < G.length; i++) {
			int ii = i;
			PathTools.makeDirectory(CraftyDataUpscaler.switchPaths(folderPath.toString(), DataFolderPath[ii]));
			List<Path> listSubFolders = PathTools.getAllFolders(folderPath);
			listSubFolders.forEach(l -> {
				String outPutPath = CraftyDataUpscaler.switchPaths(l.toString(), DataFolderPath[ii]);
				System.out.println("Make Directory: " + outPutPath);
				PathTools.makeDirectory(outPutPath);
			});
		}

		ArrayList<Path> foldersinCapitals = PathTools.fileFilter(folderPath);
		if (foldersinCapitals == null) {
			return;
		}
		foldersinCapitals.forEach(path -> {
			if (path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".csv")) {
				if (!path.toString().contains("Restrictions")) {
					cutByregion(path);
				} else {
					try {
						for (int i = 0; i < G.length; i++) {
							Path output = outputPath(path, i);
							if (!isComplete(output)) {
								Files.copy(path, output, StandardCopyOption.REPLACE_EXISTING);
							}
						}
					} catch (IOException e) {
						throw new IllegalStateException("Unable to copy " + path, e);
					}
				}
			}
		});
	}

	static void cutByregion(Path pathInput) {
		Path[] outputs = new Path[G.length];
		boolean[] pending = new boolean[G.length];
		boolean needsWork = false;
		for (int i = 0; i < G.length; i++) {
			outputs[i] = outputPath(pathInput, i);
			pending[i] = !isComplete(outputs[i]);
			needsWork |= pending[i];
		}
		if (!needsWork) {
			System.out.println("Already split: " + pathInput);
			return;
		}
		try {
			if (!CraftyDataUpscaler.isMapCsv(pathInput)) {
				System.out.println("Skipping non-map CSV: " + pathInput);
				return;
			}
		} catch (IOException e) {
			System.out.println("Skipping unreadable map CSV: " + pathInput + " (" + e.getMessage() + ")");
			return;
		}
		Map<String, List<String>> reader = CsvProcessors.ReadAsaHash(pathInput);
		if (!isValidMap(reader)) {
			System.out.println("Skipping malformed map CSV: " + pathInput);
			return;
		}

		List<List<HashMap<String, String>>> newMapList = new ArrayList<>();
		String[][][] csv = new String[G.length][][];

		for (int i = 0; i < G.length; i++) {
			newMapList.add(new ArrayList<>());
		}
		for (int i = 0; i < reader.get("X").size(); i++) {
			int x;
			int y;
			try {
				x = parseCoordinate(reader.get("X").get(i));
				y = parseCoordinate(reader.get("Y").get(i));
			} catch (NumberFormatException e) {
				System.out.println("Skipping malformed map CSV: " + pathInput + " (invalid coordinate at row " + (i + 2) + ")");
				return;
			}
			Cell c = CellsLoader.getCell(x, y);
			if (c == null) {
				System.out.println("Cell not found for X: " + x + " Y: " + y);
				continue;
			}
			String country = c.getCurrentRegion();
//			find the country in which group
			int index = Utils.indexof(countryToG.get(country), G);
			if (index != -1 && pending[index]) {
				HashMap<String, String> line = new HashMap<>();
				for (String colmunName : reader.keySet()) {
					line.putIfAbsent(colmunName, reader.get(colmunName).get(i));
				}
				newMapList.get(index).add(line);
			}
		}

		for (int I = 0; I < G.length; I++) {
			int ii = I;
			if (!pending[ii]) {
				continue;
			}
			csv[ii] = new String[newMapList.get(ii).size() + 1][reader.size()];
			ArrayList<String> ky = new ArrayList<>(reader.keySet());

			int k = 0;
			if (ky.contains("ID")) {
				csv[ii][0][k] = "ID";
				k++;
			}

			csv[ii][0][k++] = "X";
			csv[ii][0][k++] = "Y";
			for (String s : ky) {
				if (!s.equals("X") && !s.equals("Y") && !s.equals("ID")) {
					csv[ii][0][k++] = s;
				}
			}
			AtomicInteger lineIndex = new AtomicInteger(1);
			newMapList.get(ii).forEach(line -> {
				line.forEach((kye, value) -> {
					int index = Utils.indexof(kye, csv[ii][0]);
					if (index != -1) {
						csv[ii][lineIndex.get()][index] = value;
					}
				});
				lineIndex.getAndIncrement();
			});
			Path pathOutput = outputs[ii];
			System.out.println("Generate " + pathOutput + "  from  " + pathInput.getFileName());
			writeAtomically(csv[ii], pathOutput);
		}

	}

	private static Path outputPath(Path input, int groupIndex) {
		return Paths.get(CraftyDataUpscaler.switchPaths(input.toString(), DataFolderPath[groupIndex]));
	}

	private static boolean isComplete(Path output) {
		try {
			return Files.isRegularFile(output) && Files.size(output) > 0;
		} catch (IOException e) {
			return false;
		}
	}

	private static boolean isValidMap(Map<String, List<String>> reader) {
		if (reader == null || reader.get("X") == null || reader.get("Y") == null) {
			return false;
		}
		int rows = reader.get("X").size();
		return reader.values().stream().allMatch(column -> column != null && column.size() == rows);
	}

	private static int parseCoordinate(String value) {
		if (value == null) {
			throw new NumberFormatException("Missing coordinate");
		}
		double coordinate = Double.parseDouble(value.trim());
		if (!Double.isFinite(coordinate)) {
			throw new NumberFormatException("Non-finite coordinate");
		}
		return (int) coordinate;
	}

	private static void writeAtomically(String[][] rows, Path output) {
		Path temporary = null;
		try {
			Files.createDirectories(output.getParent());
			temporary = Files.createTempFile(output.getParent(), output.getFileName().toString(), ".part");
			try (BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
				for (String[] row : rows) {
					for (int column = 0; column < row.length; column++) {
						if (column > 0) writer.write(',');
						if (row[column] != null) writer.write(row[column]);
					}
					writer.newLine();
				}
			}
			try {
				Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			throw new IllegalStateException("Unable to write split map " + output, e);
		} finally {
			if (temporary != null) {
				try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
			}
		}
	}

	private static void initialGroup(String groupName, String... countries) {
		for (int i = 0; i < countries.length; i++) {
			countryToG.put(countries[i], groupName);
		}
	}

}
