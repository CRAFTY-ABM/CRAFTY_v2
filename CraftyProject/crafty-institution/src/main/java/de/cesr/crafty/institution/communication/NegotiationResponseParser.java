package de.cesr.crafty.institution.communication;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import de.cesr.crafty.institution.config.Identifiers;
import de.cesr.crafty.institution.decision.llm.LlmPolicyParser;

/** Strict communication envelope around the existing policy vector parser. */
public final class NegotiationResponseParser {
    private static final ObjectMapper JSON = new ObjectMapper();
    private NegotiationResponseParser() { }

    public static Parsed parse(String raw, String sender, int year, int round, CommunicationConfig config,
            Map<String, Double> previous, java.util.Set<String> knownMessages) {
        try {
            JsonNode root = JSON.readTree(raw);
            if (root == null || !root.isObject()) return null;
            JsonNode reasoning = root.get("reasoning");
            if (reasoning == null || !reasoning.isTextual() || reasoning.asText().isBlank()) return null;
            Map<String, Double> vector = LlmPolicyParser.extractPolicyDecisionsOrNull(raw);
            if (vector == null || !vector.keySet().equals(previous.keySet())) return null;
            JsonNode outgoing = root.get("communication_messages");
            if (outgoing != null && !outgoing.isArray()) return null;
            if (outgoing != null && outgoing.size() > config.maxMessagesPerInstitutionPerRound()) return null;
            List<CommunicationMessage> messages = new ArrayList<>();
            if (outgoing != null) for (JsonNode item : outgoing) {
                if (!item.isObject()) return null;
                String recipient = Identifiers.normalize(required(item, "recipient"));
                if (!config.allows(sender, recipient)) return null;
                MessageType type = MessageType.valueOf(required(item, "type"));
                String content = required(item, "content");
                String policy = optional(item, "related_policy_id");
                if (policy != null) {
                    policy = Identifiers.normalize(policy);
                }
                String reply = optional(item, "in_reply_to");
                if (reply != null && !knownMessages.contains(reply)) return null;
                messages.add(new CommunicationMessage(year + "-" + round + "-" + sender + "-" + (messages.size() + 1),
                        sender, recipient, type, content, year, round, policy, reply, "PENDING"));
            }
            return new Parsed(Map.copyOf(vector), reasoning.asText(), List.copyOf(messages));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String required(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing " + field);
        }
        return value.asText();
    }

    private static String optional(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual() || value.asText().isBlank()) throw new IllegalArgumentException("Invalid " + field);
        return value.asText();
    }

    public record Parsed(Map<String, Double> vector, String reasoning, List<CommunicationMessage> messages) { }
}
