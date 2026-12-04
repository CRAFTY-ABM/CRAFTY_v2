package de.cesr.crafty.institution.communication;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Writes a complete per-institution LLM record and a prompt-free conversation view. */
public final class CommunicationAuditWriter {
    private static final ObjectMapper JSON = new ObjectMapper();
    private CommunicationAuditWriter() { }

    public static void write(Path directory, NegotiationManager.Result result) {
        try {
            Files.createDirectories(directory);
            // Retain the complete period-level audit for analysis scripts.
            JSON.writerWithDefaultPrettyPrinter().writeValue(directory.resolve("negotiation.json").toFile(), result);
            writeInstitutionViews(directory, result);
            PolicyComparisonCsvWriter.write(directory.getParent(), result);
            CommunicationMessageCsvWriter.write(directory.getParent(), result);
            CommunicationNetworkPngWriter.writeYear(directory.getParent().resolve("messages.csv"),
                    directory.getParent(), result.year(), result.institutions());
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot write communication audit: " + directory, exception);
        }
    }

    /** Reformat an audit from an earlier run without making LLM calls or advancing CRAFTY. */
    public static void reformatExisting(Path negotiationJson) throws IOException {
        Path audit = negotiationJson.toAbsolutePath().normalize();
        NegotiationManager.Result result = JSON.readValue(audit.toFile(), NegotiationManager.Result.class);
        writeInstitutionViews(audit.getParent(), result);
        PolicyComparisonCsvWriter.write(audit.getParent().getParent(), result);
        CommunicationMessageCsvWriter.write(audit.getParent().getParent(), result);
        CommunicationNetworkPngWriter.writeYear(audit.getParent().getParent().resolve("messages.csv"),
                audit.getParent().getParent(), result.year(), result.institutions());
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Usage: CommunicationAuditWriter <negotiation.json>");
        reformatExisting(Path.of(args[0]));
    }

    private static void writeInstitutionViews(Path directory, NegotiationManager.Result result) throws IOException {
        try {
            Map<String, CommunicationMessage> finalMessages = new TreeMap<>();
            result.messages().forEach(message -> finalMessages.put(message.id(), message));
            for (String institution : result.institutions()) {
                Path institutionDirectory = directory.resolve(institution);
                Files.createDirectories(institutionDirectory);
                NegotiationManager.DecisionRecord initial = result.decisions().stream()
                        .filter(decision -> decision.institutionId().equals(institution) && decision.round() == 0)
                        .findFirst().orElseThrow();
                String sharedPrompt = initial.prompt();
                String role = initial.institutionRolePrompt();
                String context = initial.sharedDecisionContext();
                if (role == null || context == null) {
                    int split = sharedPrompt.indexOf("\nAUTOMATION NOTICE");
                    role = split < 0 ? sharedPrompt : sharedPrompt.substring(0, split);
                    context = split < 0 ? "" : sharedPrompt.substring(split);
                }
                List<RoundExchange> rounds = new ArrayList<>();
                for (NegotiationManager.DecisionRecord decision : result.decisions()) {
                    if (!decision.institutionId().equals(institution)) continue;
                    List<CommunicationMessage> received = receivedMessages(decision, result.messages()).stream()
                            .map(message -> finalMessages.get(message.id())).toList();
                    List<CommunicationMessage> sent = result.messages().stream()
                            .filter(message -> message.sender().equals(institution) && message.round() == decision.round())
                            .toList();
                    String conversationInput = decision.round() == 0 ? "" :
                            decision.prompt().startsWith(sharedPrompt)
                                    ? decision.prompt().substring(sharedPrompt.length()) : decision.prompt();
                    rounds.add(new RoundExchange(decision.round(), conversationInput, decision.rawResponse(),
                            decision.policyDecisions(), decision.reasoning(), decision.changes(), decision.fallback(),
                            receivedDecisions(decision), received, sent, decision.llmAudit()));
                }
                InstitutionTranscript transcript = new InstitutionTranscript(role, context,
                        "The first request of each round is institutionRole + sharedDecisionContext + that round's conversationInput; retry requests are in negotiation.json.",
                        institution, result.year(),
                        result.termination(), result.completedRounds(), result.finalPolicyVectors().get(institution),
                        List.copyOf(rounds));
                JSON.writerWithDefaultPrettyPrinter().writeValue(institutionDirectory.resolve("exchanges.json").toFile(),
                        transcript);
                StringBuilder conversation = new StringBuilder("# Institution ").append(institution)
                        .append(" — decision year ").append(result.year()).append("\n\n")
                        .append("Termination: **").append(result.termination()).append("** after ")
                        .append(result.completedRounds()).append(" negotiation round(s).\n\n")
                        .append("Final decision vector (policy changes): ")
                        .append(vector(transcript.finalPolicyDecisions())).append("\n\n")
                        .append("Full LLM inputs, outputs, and retries: `exchanges.json`.\n");
                for (RoundExchange round : rounds) {
                    String roundText = renderRound(round);
                    conversation.append("\n").append(roundText);
                    Files.writeString(institutionDirectory.resolve(String.format("round-%02d.md", round.round())),
                            "# " + institution + " — decision year " + result.year() + "\n\n" + roundText,
                            StandardCharsets.UTF_8);
                }
                Files.writeString(institutionDirectory.resolve("conversation.md"), conversation.toString(),
                        StandardCharsets.UTF_8);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot write communication audit: " + directory, exception);
        }
    }

    private static Map<String, NegotiationManager.Decision> receivedDecisions(
            NegotiationManager.DecisionRecord decision) {
        if (decision.receivedDecisions() != null) return decision.receivedDecisions();
        if (decision.round() == 0 || decision.prompt() == null) return Map.of();
        String marker = "Authorized incoming institution decisions and reasoning: ";
        int start = decision.prompt().lastIndexOf(marker);
        if (start < 0) return Map.of();
        start += marker.length();
        int end = decision.prompt().indexOf('\n', start);
        if (end < 0) end = decision.prompt().length();
        try {
            return JSON.readValue(decision.prompt().substring(start, end), new TypeReference<>() { });
        } catch (IOException exception) {
            return Map.of();
        }
    }

    private static List<CommunicationMessage> receivedMessages(NegotiationManager.DecisionRecord decision,
            List<CommunicationMessage> messages) {
        if (decision.receivedMessages() != null) return decision.receivedMessages();
        return messages.stream().filter(message -> message.recipient().equals(decision.institutionId()))
                .filter(message -> message.round() == decision.round() - 1)
                .filter(message -> !message.status().equals("UNDELIVERABLE_INACTIVE")).toList();
    }

    private static String renderRound(RoundExchange round) {
        StringBuilder text = new StringBuilder("## Round ").append(round.round());
        if (round.round() == 0) text.append(" — independent decision");
        text.append("\n\n");
        if (round.round() > 0) {
            text.append("### Received institution decisions and reasoning\n\n");
            if (round.receivedDecisions().isEmpty()) text.append("None.\n\n");
            round.receivedDecisions().forEach((id, decision) -> {
                text.append("**").append(id).append("** — ").append(vector(decision.vector())).append("\n\n");
                appendQuote(text, decision.reasoning());
            });
            text.append("### Received messages\n\n");
            appendMessages(text, round.receivedMessages());
        }
        text.append("### Decision vector (policy changes)\n\n")
                .append(vector(round.policyDecisions())).append("\n\n");
        if (round.round() > 0) {
            text.append("Changes from previous round: ")
                    .append(round.changes().isEmpty() ? "none" : vector(round.changes())).append("\n\n");
        }
        text.append("### Reasoning\n\n");
        appendQuote(text, round.reasoning());
        if (round.fallback()) text.append("**Fallback:** previous valid decision retained.\n\n");
        text.append("### Sent messages\n\n");
        appendMessages(text, round.sentMessages());
        return text.toString();
    }

    private static void appendMessages(StringBuilder text, List<CommunicationMessage> messages) {
        if (messages.isEmpty()) {
            text.append("None.\n\n");
            return;
        }
        for (CommunicationMessage message : messages) {
            text.append("**").append(message.type()).append("** ")
                    .append(message.sender()).append(" → ").append(message.recipient())
                    .append(" (`").append(message.id()).append("`, ").append(message.status()).append(")\n\n");
            appendQuote(text, message.content());
            if (message.relatedPolicyId() != null) text.append("Related policy: `")
                    .append(message.relatedPolicyId()).append("`  \n");
            if (message.inReplyTo() != null) text.append("In reply to: `")
                    .append(message.inReplyTo()).append("`  \n");
            text.append("\n");
        }
    }

    private static void appendQuote(StringBuilder text, String value) {
        String content = value == null || value.isBlank() ? "(none recorded)" : value;
        for (String line : content.split("\\R", -1)) text.append("> ").append(line).append("\n");
        text.append("\n");
    }

    private static String vector(Map<String, Double> values) {
        if (values == null || values.isEmpty()) return "none";
        List<String> entries = new ArrayList<>();
        new TreeMap<>(values).forEach((id, value) -> entries.add("`" + id + "`: " + value));
        return String.join(", ", entries);
    }

    public record InstitutionTranscript(String institutionRole, String sharedDecisionContext,
            String howToRead, String institutionId, int decisionYear, String termination,
            int completedRounds, Map<String, Double> finalPolicyDecisions, List<RoundExchange> rounds) { }

    public record RoundExchange(int round, String conversationInput, String llmOutput,
            Map<String, Double> policyDecisions, String reasoning, @JsonIgnore Map<String, Double> changes,
            @JsonIgnore boolean fallback, Map<String, NegotiationManager.Decision> receivedDecisions,
            List<CommunicationMessage> receivedMessages, List<CommunicationMessage> sentMessages,
            @JsonIgnore Object llmAudit) { }
}
