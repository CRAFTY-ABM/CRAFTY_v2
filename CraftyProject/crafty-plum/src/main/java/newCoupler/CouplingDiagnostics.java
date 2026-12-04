package newCoupler;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Writes deterministic, quoted diagnostic CSV rows and reports write failures. */
final class CouplingDiagnostics {
	private CouplingDiagnostics() {
	}

	static void write(Path file, List<String> headers, List<List<String>> rows) {
		try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
			writeRow(writer, headers);
			for (List<String> row : rows) {
				if (row.size() != headers.size()) {
					throw new IllegalArgumentException("Wrong number of diagnostic columns in " + file);
				}
				writeRow(writer, row);
			}
		} catch (IOException error) {
			throw new UncheckedIOException("Cannot write coupling diagnostic " + file, error);
		}
	}

	private static void writeRow(BufferedWriter writer, List<String> values) throws IOException {
		for (int column = 0; column < values.size(); column++) {
			if (column > 0) writer.write(',');
			String value = values.get(column);
			if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0) {
				writer.write('"');
				writer.write(value.replace("\"", "\"\""));
				writer.write('"');
			} else {
				writer.write(value);
			}
		}
		writer.newLine();
	}
}
