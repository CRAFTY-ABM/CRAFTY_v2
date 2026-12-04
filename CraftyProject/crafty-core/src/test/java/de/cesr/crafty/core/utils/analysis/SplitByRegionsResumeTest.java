package de.cesr.crafty.core.utils.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.dataLoader.ProjectLoader;

class SplitByRegionsResumeTest {
	@TempDir Path temporaryDirectory;
	private Field projectPathField;
	private Object previousProjectPath;
	private String[] previousGroups;
	private String[] previousDestinations;
	private Path source;
	private Path destination;

	@BeforeEach
	void setUp() throws Exception {
		projectPathField = ProjectLoader.class.getDeclaredField("projectPath");
		projectPathField.setAccessible(true);
		previousProjectPath = projectPathField.get(null);
		previousGroups = SplitByRegions.G;
		previousDestinations = SplitByRegions.DataFolderPath;
		source = temporaryDirectory.resolve("source");
		destination = temporaryDirectory.resolve("split");
		Files.createDirectories(source);
		projectPathField.set(null, source);
		SplitByRegions.G = new String[] { "A" };
		SplitByRegions.DataFolderPath = new String[] { destination.toString() };
	}

	@AfterEach
	void tearDown() throws Exception {
		projectPathField.set(null, previousProjectPath);
		SplitByRegions.G = previousGroups;
		SplitByRegions.DataFolderPath = previousDestinations;
	}

	@Test
	void skipsCsvWithoutMapCoordinates() throws Exception {
		Path input = source.resolve("landusecontrol.csv");
		Files.writeString(input, "Name,Value\nA,1\n");
		SplitByRegions.cutByregion(input);
		assertFalse(Files.exists(destination.resolve(input.getFileName())));
	}

	@Test
	void completedOutputSkipsEvenWhenSourceCannotBeRead() throws Exception {
		Path input = source.resolve("large-map.csv");
		Files.createDirectories(destination);
		Path output = destination.resolve(input.getFileName());
		Files.writeString(output, "X,Y\n");
		SplitByRegions.cutByregion(input);
		assertEquals("X,Y\n", Files.readString(output));
	}

	@Test
	void resumesOnlyMissingGroupAndWritesHeaderForEmptyRegion() throws Exception {
		SplitByRegions.G = new String[] { "A", "B" };
		Path secondDestination = temporaryDirectory.resolve("split-b");
		SplitByRegions.DataFolderPath = new String[] { destination.toString(), secondDestination.toString() };
		Path input = source.resolve("map.csv");
		Files.writeString(input, "X,Y,Value\n1,2,3\n");
		Files.createDirectories(destination);
		Path completed = destination.resolve(input.getFileName());
		Files.writeString(completed, "already complete\n");
		SplitByRegions.cutByregion(input);
		assertEquals("already complete\n", Files.readString(completed));
		assertEquals("X,Y,Value", Files.readString(secondDestination.resolve(input.getFileName())).trim());
	}

	@Test
	void skipsInvalidCoordinatesWithoutCreatingOutput() throws Exception {
		Path input = source.resolve("bad-map.csv");
		Files.writeString(input, "X,Y\ninvalid,2\n");
		SplitByRegions.cutByregion(input);
		assertFalse(Files.exists(destination.resolve(input.getFileName())));
		assertTrue(Files.exists(input));
	}
}
