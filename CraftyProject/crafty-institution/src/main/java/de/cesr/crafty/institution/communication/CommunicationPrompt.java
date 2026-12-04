package de.cesr.crafty.institution.communication;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Adds negotiation context without replacing the institution's original prompt. */
public final class CommunicationPrompt {
    private static final ObjectMapper JSON = new ObjectMapper();
    private CommunicationPrompt() { }

    public static String build(String base, int year, int round, NegotiationManager.Decision own,
            Map<String, NegotiationManager.Decision> visible, List<CommunicationMessage> incoming,
            List<CommunicationMessage> previouslySent, List<HistoricalRound> earlierRounds,
            List<String> configuredSenders, List<String> configuredRecipients,
            List<String> recipients, int messageLimit, boolean finalRound) {
        try {
            return base + "\n\nCOMMUNICATION ROUND " + round + " (decision year " + year + ")\n"
                    + "Purpose and rules: Institutions have different objectives. Communication lets you consider "
                    + "other institutions' policy effects and requests before CRAFTY applies this year's decisions. "
                    + "It is for informed autonomous decisions, not mandatory agreement. Keep your own objectives, "
                    + "targets, and allowed policies. You may retain every policy value or revise only your own. "
                    + "A request or ACCEPT message never changes a policy by itself; only your policy_decisions do. "
                    + "Every value must obey the original policy options and constraints.\n"
                    + "Configured institutions allowed to send information to you: "
                    + JSON.writeValueAsString(configuredSenders) + "\n"
                    + "Configured institutions you may send messages to: "
                    + JSON.writeValueAsString(configuredRecipients) + "\n"
                    + "Active recipients available in this decision year: " + JSON.writeValueAsString(recipients) + "\n"
                    + "Earlier completed rounds in this decision year (authorized information only): "
                    + JSON.writeValueAsString(earlierRounds) + "\n"
                    + "Your previous decision and reasoning: " + JSON.writeValueAsString(own) + "\n"
                    + "Authorized incoming institution decisions and reasoning: " + JSON.writeValueAsString(visible) + "\n"
                    + "Messages addressed to you from the previous round: " + JSON.writeValueAsString(views(incoming)) + "\n"
                    + "Messages you sent in the previous round: " + JSON.writeValueAsString(views(previouslySent)) + "\n"
                    + "Explain briefly how relevant received decisions, reasoning, and requests affected your choice. "
                    + "If you keep a value despite a relevant request or concern, explain why. If nothing received "
                    + "justifies a change, say why in reasoning; do not create a separate flag.\n"
                    + (recipients.isEmpty() || messageLimit == 0
                            ? "You cannot send a message this round; communication_messages must be empty.\n"
                            : "Before finalizing, look for a concrete cross-institution concern, useful information, "
                                    + "or policy trade-off affecting your targets. If one of these recipients could act "
                                    + "on it, send a concise INFORM, REQUEST, or PROPOSE message with an actionable "
                                    + "reason, even if you keep your own decision unchanged. Respond to a received "
                                    + "proposal with ACCEPT, REJECT, or COUNTERPROPOSE when appropriate. Do not invent "
                                    + "a reason to communicate or send ceremonial messages.\n")
                    + (finalRound ? "This is the last configured round; messages sent now will be recorded but cannot "
                            + "receive a reply in this decision year.\n" : "")
                    + "Respond with one JSON object containing reasoning, policy_decisions with your complete "
                    + "original policy keys, and optional communication_messages (zero to " + messageLimit + "). "
                    + "Each message has recipient, type (INFORM, REQUEST, PROPOSE, ACCEPT, REJECT, COUNTERPROPOSE), "
                    + "content, optional related_policy_id, and optional in_reply_to. Messages sent now arrive next round. "
                    + "An ACCEPT message does not change your policy unless policy_decisions explicitly does so.";
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize communication context", exception);
        }
    }

    private static List<MessageView> views(List<CommunicationMessage> messages) {
        return messages.stream().map(message -> new MessageView(message.id(), message.sender(),
                message.recipient(), message.type(), message.content(), message.relatedPolicyId(),
                message.inReplyTo())).toList();
    }

    public record HistoricalRound(int round, NegotiationManager.Decision ownDecision,
            Map<String, NegotiationManager.Decision> connectedDecisions,
            List<MessageView> messagesSentToYou, List<MessageView> messagesYouSent) { }

    public record MessageView(String id, String sender, String recipient, MessageType type, String content,
            String relatedPolicyId, String inReplyTo) { }

    public static HistoricalRound history(int round, NegotiationManager.Decision own,
            Map<String, NegotiationManager.Decision> connected, List<CommunicationMessage> received,
            List<CommunicationMessage> sent) {
        return new HistoricalRound(round, own, connected, views(received), views(sent));
    }
}
