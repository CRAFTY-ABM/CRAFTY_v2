package de.cesr.crafty.institution.communication;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.QuadCurve2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import javax.imageio.ImageIO;

/** Headless Java2D export of one directed communication network per decision year. */
public final class CommunicationNetworkPngWriter {
    private static final Color INK = new Color(25, 47, 66);
    private static final Color MUTED = new Color(99, 115, 128);
    private static final Color REQUEST = new Color(22, 101, 190);
    private static final Color ACCEPT = new Color(20, 139, 75);
    private static final Color INFORM = new Color(105, 119, 129);
    private static final Color PROPOSE = new Color(133, 57, 169);
    private static final Color REJECT = new Color(193, 50, 58);
    private static final Color COUNTER = new Color(178, 94, 29);
    private static final Color FALLBACK = new Color(238, 139, 24);
    private static final Map<String, String> FAMILIAR_CODES = Map.of(
            "em_agriculture_and_rural_development", "AG",
            "em_environment_and_nature_conservation", "EN",
            "em_climate_adaptation_and_mitigation", "CL",
            "em_bioeconomy_innovations", "BI");
    private static final Map<String, Color> FAMILIAR_FILLS = Map.of(
            "em_agriculture_and_rural_development", new Color(222, 239, 201),
            "em_environment_and_nature_conservation", new Color(213, 235, 249),
            "em_climate_adaptation_and_mitigation", new Color(217, 228, 250),
            "em_bioeconomy_innovations", new Color(211, 241, 235));
    private static final Color[] OTHER_FILLS = {
            new Color(236, 226, 249), new Color(250, 235, 211),
            new Color(221, 237, 222), new Color(230, 235, 240)
    };
    private static final Font TITLE = new Font("SansSerif", Font.BOLD, 39);
    private static final Font NODE = new Font("SansSerif", Font.BOLD, 29);
    private static final Font LABEL = new Font("SansSerif", Font.BOLD, 20);
    private static final Font BODY = new Font("SansSerif", Font.PLAIN, 20);
    private static final Font SMALL = new Font("SansSerif", Font.PLAIN, 17);
    private static final int NODE_W = 360;

    private CommunicationNetworkPngWriter() { }

    /** Generate only the current year while keeping node positions stable across years already in the CSV. */
    public static Path writeYear(Path csv, Path outputDirectory, int year, List<String> institutions)
            throws IOException {
        Map<Integer, List<CommunicationNetworkData.Event>> years = CommunicationNetworkData.read(csv);
        List<CommunicationNetworkData.Event> events = years.getOrDefault(year, List.of());
        Set<String> all = institutionsAcrossYears(years);
        all.addAll(CommunicationPolicyVectorData.institutions(csv.getParent()));
        if (institutions != null) all.addAll(institutions);
        return render(outputDirectory, csv.getParent(), year, events, all);
    }

    /** Rebuild all years from an existing messages.csv without rerunning a simulation. */
    public static List<Path> writeAll(Path csv, Path outputDirectory) throws IOException {
        Map<Integer, List<CommunicationNetworkData.Event>> years = CommunicationNetworkData.read(csv);
        Set<String> all = institutionsAcrossYears(years);
        all.addAll(CommunicationPolicyVectorData.institutions(csv.getParent()));
        List<Path> files = new ArrayList<>();
        for (var entry : years.entrySet()) {
            files.add(render(outputDirectory, csv.getParent(), entry.getKey(), entry.getValue(), all));
        }
        return files;
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 1 || args.length > 2) {
            throw new IllegalArgumentException("Usage: CommunicationNetworkPngWriter <messages.csv> [output-directory]");
        }
        Path csv = Path.of(args[0]).toAbsolutePath().normalize();
        Path output = args.length == 2 ? Path.of(args[1]) : csv.getParent();
        for (Path file : writeAll(csv, output)) System.out.println(file);
    }

    private static Set<String> institutionsAcrossYears(Map<Integer, List<CommunicationNetworkData.Event>> years) {
        Set<String> institutions = new TreeSet<>();
        years.values().forEach(events -> events.forEach(event -> {
            institutions.add(event.sender());
            institutions.add(event.recipient());
        }));
        return institutions;
    }

    private static Path render(Path outputDirectory, Path policyDirectory, int year,
            List<CommunicationNetworkData.Event> events, Set<String> institutions) throws IOException {
        List<String> ids = new ArrayList<>(institutions);
        ids.sort(String::compareTo);
        Map<String, List<CommunicationPolicyVectorData.Value>> policies =
                CommunicationPolicyVectorData.read(policyDirectory, year, institutions);
        Map<String, NodeText> nodeText = new LinkedHashMap<>();
        for (String id : ids) nodeText.put(id, describePolicies(policies.get(id)));
        int nodeHeight = 95 + nodeText.values().stream().mapToInt(text -> text.lines().size()).max().orElse(1) * 22;
        Map<String, Integer> pairCounts = new HashMap<>();
        for (var event : events) pairCounts.merge(pairKey(event), 1, Integer::sum);
        int largestPair = pairCounts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        int extra = Math.max(0, largestPair - 3) * 62;
        int largestBend = 52 + Math.max(0, largestPair - 1) * 61;
        Layout layout = layout(ids, extra, largestBend, nodeHeight, nodeText);
        int legendColumns = ids.stream().anyMatch(id -> id.length() > 55) ? 1 : 2;
        int legendRows = Math.max(1, (ids.size() + legendColumns - 1) / legendColumns);
        int height = layout.graphBottom + 270 + legendRows * 34;
        BufferedImage image = new BufferedImage(layout.width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, layout.width, height);
            drawHeader(g, year, events, layout.width);
            drawEdges(g, events, layout);
            drawNodes(g, layout);
            drawLegend(g, layout, legendColumns);
        } finally {
            g.dispose();
        }
        Path file = outputDirectory.resolve(Integer.toString(year)).resolve("communication_network.png");
        Files.createDirectories(file.getParent());
        if (!ImageIO.write(image, "png", file.toFile())) throw new IOException("No PNG writer available");
        return file;
    }

    private static Layout layout(List<String> ids, int extra, int largestBend, int nodeHeight,
            Map<String, NodeText> nodeText) {
        Map<String, NodePosition> positions = new LinkedHashMap<>();
        int width;
        int graphBottom;
        if (ids.size() == 4 && ids.containsAll(FAMILIAR_CODES.keySet())) {
            width = 1800 + extra * 2;
            int left = 330 + extra;
            int right = width - left;
            int top = 380 + extra;
            int bottom = top + Math.max(490, nodeHeight + 290);
            positions.put("em_agriculture_and_rural_development", new NodePosition(left, top));
            positions.put("em_environment_and_nature_conservation", new NodePosition(right, top));
            positions.put("em_climate_adaptation_and_mitigation", new NodePosition(left, bottom));
            positions.put("em_bioeconomy_innovations", new NodePosition(right, bottom));
            graphBottom = bottom + largestBend + 70;
        } else {
            int radius = Math.max(390, ids.size() * 75) + extra + Math.max(0, nodeHeight - 160);
            width = 2 * (radius + Math.max(260, largestBend + 100));
            int centerX = width / 2;
            int centerY = radius + Math.max(255, largestBend + 150);
            for (int i = 0; i < ids.size(); i++) {
                double angle = -Math.PI / 2 + 2 * Math.PI * i / Math.max(1, ids.size());
                positions.put(ids.get(i), new NodePosition(centerX + radius * Math.cos(angle),
                        centerY + radius * Math.sin(angle)));
            }
            graphBottom = centerY + radius + largestBend + 70;
        }
        return new Layout(width, graphBottom, positions, codes(ids), nodeHeight, nodeText);
    }

    private static Map<String, String> codes(List<String> ids) {
        Map<String, String> codes = new LinkedHashMap<>();
        int next = 1;
        for (String id : ids) {
            String known = FAMILIAR_CODES.get(id);
            codes.put(id, known == null ? "I" + next++ : known);
        }
        return codes;
    }

    private static void drawHeader(Graphics2D g, int year, List<CommunicationNetworkData.Event> events, int width) {
        g.setColor(INK);
        g.setFont(TITLE);
        centered(g, "Institution communication · " + year, width / 2, 65);
        long rounds = events.stream().map(CommunicationNetworkData.Event::round).distinct().count();
        long accepts = events.stream().filter(e -> e.type() == MessageType.ACCEPT).count();
        long fallback = events.stream().filter(e -> "DELIVERED_FALLBACK".equals(e.status())).count();
        long unprocessed = events.stream().filter(e -> e.status().startsWith("UNPROCESSED")
                || e.status().startsWith("UNDELIVERABLE")).count();
        g.setFont(BODY);
        g.setColor(MUTED);
        centered(g, events.size() + " messages  ·  " + rounds + " rounds  ·  " + accepts
                + " ACCEPT messages  ·  " + fallback + " fallback delivered  ·  " + unprocessed
                + " unprocessed", width / 2, 104);
    }

    private static void drawEdges(Graphics2D g, List<CommunicationNetworkData.Event> events, Layout layout) {
        Map<String, List<CommunicationNetworkData.Event>> groups = new LinkedHashMap<>();
        for (var event : events) groups.computeIfAbsent(pairKey(event), ignored -> new ArrayList<>()).add(event);
        Set<String> acceptedRequests = CommunicationNetworkData.explicitlyAcceptedRequests(events);
        for (var group : groups.values()) {
            group.sort(Comparator.comparingInt(CommunicationNetworkData.Event::round)
                    .thenComparing(CommunicationNetworkData.Event::id));
            for (int index = 0; index < group.size(); index++) {
                drawEdge(g, group.get(index), index, layout, acceptedRequests.contains(group.get(index).id()));
            }
        }
    }

    private static void drawEdge(Graphics2D g, CommunicationNetworkData.Event event, int lane,
            Layout layout, boolean accepted) {
        NodePosition from = layout.nodes.get(event.sender());
        NodePosition to = layout.nodes.get(event.recipient());
        if (from == null || to == null || from == to) return;
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double length = Math.hypot(dx, dy);
        double nx = -dy / length;
        double ny = dx / length;
        double midX = (from.x + to.x) / 2;
        double midY = (from.y + to.y) / 2;
        double centerX = layout.width / 2.0;
        double centerY = (layout.graphBottom + 100) / 2.0;
        if (nx * (midX - centerX) + ny * (midY - centerY) < 0) {
            nx = -nx;
            ny = -ny;
        }
        double bend = 52 + lane * 61;
        double controlX = midX + nx * bend * 2;
        double controlY = midY + ny * bend * 2;
        Point2D.Double start = anchor(from, controlX, controlY, layout.nodeHeight);
        Point2D.Double end = anchor(to, controlX, controlY, layout.nodeHeight);
        QuadCurve2D.Double curve = new QuadCurve2D.Double(start.x, start.y, controlX, controlY, end.x, end.y);
        Color typeColor = color(event.type());
        boolean unprocessed = event.status().startsWith("UNPROCESSED")
                || event.status().startsWith("UNDELIVERABLE");
        if ("DELIVERED_FALLBACK".equals(event.status())) {
            g.setColor(FALLBACK);
            g.setStroke(new BasicStroke(8, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                    10, new float[]{13, 8}, 0));
            g.draw(curve);
        }
        g.setColor(unprocessed ? faded(typeColor) : typeColor);
        g.setStroke(stroke(event.type(), unprocessed));
        g.draw(curve);
        arrowHead(g, end.x, end.y, end.x - controlX, end.y - controlY, unprocessed ? faded(typeColor) : typeColor);
        double labelX = .25 * start.x + .5 * controlX + .25 * end.x;
        double labelY = .25 * start.y + .5 * controlY + .25 * end.y;
        String label = "R" + event.round()
                + ("DELIVERED_FALLBACK".equals(event.status()) ? " F" : "")
                + (unprocessed ? " U" : "")
                + (accepted ? " ✓" : "");
        roundLabel(g, label, (int) Math.round(labelX), (int) Math.round(labelY), typeColor);
    }

    private static Point2D.Double anchor(NodePosition node, double towardX, double towardY, int nodeHeight) {
        double dx = towardX - node.x;
        double dy = towardY - node.y;
        double scale = Math.min((NODE_W / 2.0 + 8) / Math.max(.001, Math.abs(dx)),
                (nodeHeight / 2.0 + 8) / Math.max(.001, Math.abs(dy)));
        return new Point2D.Double(node.x + dx * scale, node.y + dy * scale);
    }

    private static void arrowHead(Graphics2D g, double x, double y, double dx, double dy, Color color) {
        double length = Math.hypot(dx, dy);
        if (length < 1) return;
        double ux = dx / length;
        double uy = dy / length;
        Path2D.Double arrow = new Path2D.Double();
        arrow.moveTo(x, y);
        arrow.lineTo(x - 19 * ux - 8 * uy, y - 19 * uy + 8 * ux);
        arrow.lineTo(x - 19 * ux + 8 * uy, y - 19 * uy - 8 * ux);
        arrow.closePath();
        g.setColor(color);
        g.fill(arrow);
    }

    private static void roundLabel(Graphics2D g, String text, int x, int y, Color color) {
        g.setFont(LABEL);
        FontMetrics metrics = g.getFontMetrics();
        int width = metrics.stringWidth(text) + 18;
        g.setColor(Color.WHITE);
        g.fillRoundRect(x - width / 2, y - 17, width, 29, 13, 13);
        g.setColor(color);
        g.setStroke(new BasicStroke(1.5f));
        g.drawRoundRect(x - width / 2, y - 17, width, 29, 13, 13);
        centered(g, text, x, y + 5);
    }

    private static void drawNodes(Graphics2D g, Layout layout) {
        int other = 0;
        for (var entry : layout.nodes.entrySet()) {
            Color fill = FAMILIAR_FILLS.get(entry.getKey());
            if (fill == null) fill = OTHER_FILLS[(other++) % OTHER_FILLS.length];
            NodePosition node = entry.getValue();
            int x = (int) Math.round(node.x - NODE_W / 2.0);
            int y = (int) Math.round(node.y - layout.nodeHeight / 2.0);
            g.setColor(fill);
            g.fillRoundRect(x, y, NODE_W, layout.nodeHeight, 21, 21);
            g.setStroke(new BasicStroke(2.5f));
            g.setColor(INK);
            g.drawRoundRect(x, y, NODE_W, layout.nodeHeight, 21, 21);
            g.setFont(NODE);
            centered(g, layout.codes.get(entry.getKey()), (int) node.x, y + 33);
            NodeText text = layout.nodeText.get(entry.getKey());
            g.setFont(SMALL);
            g.setColor(text.changed() > 0 ? ACCEPT : MUTED);
            centered(g, text.available() ? text.changed() + " / " + text.total() + " policies changed"
                    : "Policy comparison unavailable", (int) node.x, y + 57);
            g.setFont(new Font("Monospaced", Font.PLAIN, 16));
            g.setColor(INK);
            int lineY = y + 81;
            for (String line : text.lines()) {
                g.drawString(line, x + 16, lineY);
                lineY += 22;
            }
        }
    }

    private static NodeText describePolicies(List<CommunicationPolicyVectorData.Value> values) {
        if (values == null || values.isEmpty()) return new NodeText(List.of("R0 / Final / Δ: unavailable"), 0, 0, false);
        List<String> lines = new ArrayList<>();
        addVector(lines, "R0", values.stream().map(value -> number(value.initial(), false)).toList());
        addVector(lines, "Final", values.stream().map(value -> number(value.finalDecision(), false)).toList());
        addVector(lines, "Δ", values.stream().map(value -> number(value.delta(), true)).toList());
        int changed = (int) values.stream().filter(value -> Double.compare(value.delta(), 0.0) != 0).count();
        return new NodeText(List.copyOf(lines), changed, values.size(), true);
    }

    private static void addVector(List<String> lines, String label, List<String> values) {
        StringBuilder line = new StringBuilder(label).append(" [");
        boolean first = true;
        for (String value : values) {
            String part = (first ? "" : ",") + value;
            if (line.length() + part.length() + 1 > 30 && !first) {
                lines.add(line.toString());
                line = new StringBuilder("       ");
            }
            line.append(part);
            first = false;
        }
        lines.add(line.append(']').toString());
    }

    private static String number(double value, boolean signed) {
        if (value == 0.0) return "0";
        String digits = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
        return signed && value > 0 ? "+" + digits : digits;
    }

    private static void drawLegend(Graphics2D g, Layout layout, int legendColumns) {
        int x = 95;
        int y = layout.graphBottom + 20;
        g.setColor(new Color(219, 226, 231));
        g.setStroke(new BasicStroke(1));
        g.drawLine(x, y - 18, layout.width - x, y - 18);
        g.setFont(BODY);
        g.setColor(INK);
        g.drawString("Message type", x, y + 11);
        MessageType[] types = {MessageType.REQUEST, MessageType.ACCEPT, MessageType.INFORM,
                MessageType.PROPOSE, MessageType.REJECT, MessageType.COUNTERPROPOSE};
        int itemWidth = Math.max(220, (layout.width - 2 * x) / Math.max(1, types.length));
        for (int i = 0; i < types.length; i++) {
            int itemX = x + i * itemWidth;
            g.setColor(color(types[i]));
            g.setStroke(stroke(types[i], false));
            g.drawLine(itemX, y + 44, itemX + 46, y + 44);
            arrowHead(g, itemX + 46, y + 44, 1, 0, color(types[i]));
            g.setFont(SMALL);
            g.setColor(INK);
            g.drawString(titleCase(types[i].name()), itemX + 57, y + 50);
        }
        g.setFont(SMALL);
        g.setColor(MUTED);
        g.drawString("R1 / R2 / … = negotiation round    F = delivered through fallback    U = unprocessed    ✓ = request explicitly accepted", x, y + 91);
        g.drawString("Dotted, pale arrows were not processed; orange dashed outline marks fallback delivery. Type color is retained.", x, y + 119);
        g.drawString("Node vectors: R0 = independent decision, Final = applied decision, Δ = Final − R0; values follow policy ID order in the CSV.", x, y + 146);
        g.setFont(BODY);
        g.setColor(INK);
        g.drawString("Institutions", x, y + 187);
        int row = 0;
        int column = 0;
        for (var entry : layout.codes.entrySet()) {
            int itemX = x + column * ((layout.width - 2 * x) / legendColumns);
            int itemY = y + 220 + row * 34;
            g.setFont(LABEL);
            g.setColor(INK);
            g.drawString(entry.getValue(), itemX, itemY);
            g.setFont(SMALL);
            g.setColor(MUTED);
            g.drawString("— " + entry.getKey(), itemX + 45, itemY);
            if (++column == legendColumns) { column = 0; row++; }
        }
    }

    private static String titleCase(String name) {
        String lower = name.toLowerCase().replace('_', ' ');
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static String pairKey(CommunicationNetworkData.Event event) {
        return event.sender().compareTo(event.recipient()) <= 0
                ? event.sender() + "\u0000" + event.recipient()
                : event.recipient() + "\u0000" + event.sender();
    }

    private static Color color(MessageType type) {
        return switch (type) {
            case REQUEST -> REQUEST;
            case ACCEPT -> ACCEPT;
            case INFORM -> INFORM;
            case PROPOSE -> PROPOSE;
            case REJECT -> REJECT;
            case COUNTERPROPOSE -> COUNTER;
        };
    }

    private static Color faded(Color color) {
        return new Color((color.getRed() + 255 * 2) / 3,
                (color.getGreen() + 255 * 2) / 3, (color.getBlue() + 255 * 2) / 3);
    }

    private static BasicStroke stroke(MessageType type, boolean unprocessed) {
        float[] dash = unprocessed ? new float[]{2, 9} : switch (type) {
            case INFORM -> new float[]{12, 8};
            case PROPOSE, COUNTERPROPOSE -> new float[]{13, 6, 3, 6};
            default -> null;
        };
        return dash == null ? new BasicStroke(3.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                : new BasicStroke(3.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10, dash, 0);
    }

    private static void centered(Graphics2D g, String text, int centerX, int baseline) {
        g.drawString(text, centerX - g.getFontMetrics().stringWidth(text) / 2, baseline);
    }

    private record NodePosition(double x, double y) { }
    private record NodeText(List<String> lines, int changed, int total, boolean available) { }
    private record Layout(int width, int graphBottom, Map<String, NodePosition> nodes,
            Map<String, String> codes, int nodeHeight, Map<String, NodeText> nodeText) { }
}
