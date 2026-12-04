package de.cesr.crafty.institution.communication;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** One row per sent message, across all decision years in a run. */
public final class CommunicationMessageCsvWriter {
    private static final String HEADER = "decision_year,round,message_id,sender,recipient,type,"
            + "related_policy_id,in_reply_to,status,reply_count,message";

    private CommunicationMessageCsvWriter() { }

    public static void write(Path communicationDirectory, NegotiationManager.Result result) throws IOException {
        Files.createDirectories(communicationDirectory);
        Path file = communicationDirectory.resolve("messages.csv");
        Map<Integer, List<String>> rowsByYear = readExisting(file);
        Map<String, Integer> replyCounts = new HashMap<>();
        for (CommunicationMessage message : result.messages()) {
            if (message.inReplyTo() != null) replyCounts.merge(message.inReplyTo(), 1, Integer::sum);
        }
        List<String> currentRows = new ArrayList<>();
        result.messages().stream()
                .sorted(Comparator.comparingInt(CommunicationMessage::round).thenComparing(CommunicationMessage::id))
                .forEach(message -> currentRows.add(String.join(",",
                        Integer.toString(result.year()),
                        Integer.toString(message.round()),
                        csv(message.id()), csv(message.sender()), csv(message.recipient()),
                        csv(message.type().name()), csv(message.relatedPolicyId()), csv(message.inReplyTo()),
                        csv(message.status()), Integer.toString(replyCounts.getOrDefault(message.id(), 0)),
                        csv(message.content()))));
        // Reformatting or rerunning a year replaces its rows, including when it now has no messages.
        rowsByYear.put(result.year(), currentRows);
        StringBuilder output = new StringBuilder(HEADER).append('\n');
        rowsByYear.values().forEach(rows -> rows.forEach(row -> output.append(row).append('\n')));
        Files.writeString(file, output, StandardCharsets.UTF_8);
    }

    private static Map<Integer, List<String>> readExisting(Path file) throws IOException {
        Map<Integer, List<String>> rows = new TreeMap<>();
        if (!Files.exists(file)) return rows;
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !HEADER.equals(lines.get(0))) {
            throw new IOException("Unexpected communication messages CSV header: " + file);
        }
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank()) continue;
            int separator = line.indexOf(',');
            try {
                if (separator < 0) throw new NumberFormatException("Missing decision year separator");
                rows.computeIfAbsent(Integer.parseInt(line.substring(0, separator)), key -> new ArrayList<>())
                        .add(line);
            } catch (NumberFormatException exception) {
                throw new IOException("Malformed communication messages row in " + file, exception);
            }
        }
        return rows;
    }

    private static String csv(String value) {
        if (value == null) return "";
        // Keep one physical line per message for easy incremental updates and spreadsheet import.
        String oneLine = value.replace("\r\n", "\\n").replace("\r", "\\n").replace("\n", "\\n");
        return '"' + oneLine.replace("\"", "\"\"") + '"';
    }
}
