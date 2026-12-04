package de.cesr.crafty.institution.communication;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** The message events needed by a network diagram, independent of its rendering. */
public final class CommunicationNetworkData {
    private CommunicationNetworkData() { }

    public record Event(int year, int round, String id, String sender, String recipient,
            MessageType type, String inReplyTo, String status) { }

    public static Map<Integer, List<Event>> read(Path csv) throws IOException {
        List<List<String>> table = parse(Files.readString(csv, StandardCharsets.UTF_8));
        if (table.isEmpty()) throw new IOException("Empty communication CSV: " + csv);
        List<String> header = table.get(0);
        if (!header.isEmpty()) header.set(0, header.get(0).replace("\uFEFF", ""));
        Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < header.size(); i++) columns.put(header.get(i), i);
        for (String required : List.of("decision_year", "round", "message_id", "sender", "recipient",
                "type", "in_reply_to", "status")) {
            if (!columns.containsKey(required)) throw new IOException("Missing " + required + " in " + csv);
        }
        Map<Integer, List<Event>> years = new TreeMap<>();
        for (int row = 1; row < table.size(); row++) {
            List<String> values = table.get(row);
            if (values.size() == 1 && values.get(0).isBlank()) continue;
            if (values.size() != header.size()) throw new IOException("Malformed CSV record " + (row + 1) + " in " + csv);
            try {
                int year = Integer.parseInt(value(values, columns, "decision_year"));
                Event event = new Event(year, Integer.parseInt(value(values, columns, "round")),
                        value(values, columns, "message_id"), value(values, columns, "sender"),
                        value(values, columns, "recipient"),
                        MessageType.valueOf(value(values, columns, "type")),
                        value(values, columns, "in_reply_to"), value(values, columns, "status"));
                years.computeIfAbsent(year, ignored -> new ArrayList<>()).add(event);
            } catch (IllegalArgumentException exception) {
                throw new IOException("Invalid communication CSV record " + (row + 1) + " in " + csv, exception);
            }
        }
        years.values().forEach(events -> events.sort(Comparator.comparingInt(Event::round).thenComparing(Event::id)));
        return years;
    }

    /** An explicit ACCEPT from the request recipient back to its sender. */
    public static Set<String> explicitlyAcceptedRequests(List<Event> events) {
        Map<String, Event> byId = new HashMap<>();
        events.forEach(event -> byId.put(event.id(), event));
        Set<String> accepted = new HashSet<>();
        for (Event event : events) {
            Event request = byId.get(event.inReplyTo());
            if (event.type() == MessageType.ACCEPT && request != null && request.type() == MessageType.REQUEST
                    && event.sender().equals(request.recipient()) && event.recipient().equals(request.sender())) {
                accepted.add(request.id());
            }
        }
        return accepted;
    }

    private static String value(List<String> row, Map<String, Integer> columns, String column) {
        return row.get(columns.get(column));
    }

    /** RFC 4180 quoting, including quoted newlines and doubled quotes. */
    static List<List<String>> parse(String text) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '"') {
                if (quoted && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else quoted = !quoted;
            } else if (ch == ',' && !quoted) {
                row.add(field.toString());
                field.setLength(0);
            } else if ((ch == '\n' || ch == '\r') && !quoted) {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(field.toString());
                rows.add(row);
                row = new ArrayList<>();
                field.setLength(0);
            } else field.append(ch);
        }
        if (quoted) throw new IOException("Unclosed quoted field in communication CSV");
        if (!row.isEmpty() || field.length() > 0) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }
}
