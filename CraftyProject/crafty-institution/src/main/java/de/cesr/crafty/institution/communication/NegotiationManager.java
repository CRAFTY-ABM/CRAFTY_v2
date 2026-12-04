package de.cesr.crafty.institution.communication;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Runs complete, synchronous rounds over immutable prior-round decisions. */
public final class NegotiationManager {
    private final CommunicationConfig config;

    public NegotiationManager(CommunicationConfig config) { this.config = config; }

    public Result run(int year, List<? extends Participant> participants, Path outputDirectory) {
        Map<String, Participant> byId = new TreeMap<>();
        for (Participant participant : participants) {
            if (byId.putIfAbsent(participant.id(), participant) != null) {
                throw new IllegalArgumentException("Duplicate active institution ID: " + participant.id());
            }
        }
        Map<String, Decision> current = new TreeMap<>();
        List<DecisionRecord> decisions = new ArrayList<>();
        for (Participant participant : byId.values()) {
            Decision initial = participant.initialDecision();
            current.put(participant.id(), initial);
            decisions.add(new DecisionRecord(participant.id(), 0, initial.vector(), initial.reasoning(),
                    Map.of(), participant.initialFallback(), participant.initialPrompt(),
                    participant.initialRawOutput(), participant.responseAudit(), Map.of(), List.of(),
                    participant.institutionRolePrompt(), participant.sharedDecisionContext()));
        }
        List<CommunicationMessage> messages = new ArrayList<>();
        List<Map<String, Map<String, Double>>> states = new ArrayList<>();
        states.add(policyState(current));
        int completed = 0;
        String termination = "MAX_ROUNDS";
        for (int round = 1; round <= config.maxRounds(); round++) {
            Map<String, Decision> next = new TreeMap<>();
            List<CommunicationMessage> generated = new ArrayList<>();
            Set<String> fallbackRecipients = new java.util.HashSet<>();
            final int previousRound = round - 1;
            for (Participant participant : byId.values()) {
                String id = participant.id();
                List<CommunicationMessage> incoming = messages.stream()
                        .filter(message -> message.status().equals("PENDING") && message.recipient().equals(id))
                        .toList();
                Map<String, Decision> visible = new TreeMap<>();
                current.forEach((sender, decision) -> {
                    if (config.allows(sender, id)) visible.put(sender, decision);
                });
                List<CommunicationPrompt.HistoricalRound> earlier = earlierRounds(round, id, decisions, messages);
                List<CommunicationMessage> previouslySent = messages.stream()
                        .filter(message -> message.sender().equals(id) && message.round() == previousRound).toList();
                List<String> recipients = byId.keySet().stream()
                        .filter(recipient -> config.allows(id, recipient)).toList();
                List<String> configuredSenders = config.connections().stream()
                        .filter(connection -> connection.to().equals(id))
                        .map(CommunicationConfig.Connection::from).sorted().toList();
                List<String> configuredRecipients = config.connections().stream()
                        .filter(connection -> connection.from().equals(id))
                        .map(CommunicationConfig.Connection::to).sorted().toList();
                String prompt = CommunicationPrompt.build(participant.initialPrompt(), year, round,
                        current.get(id), visible, incoming, previouslySent, earlier,
                        configuredSenders, configuredRecipients, recipients,
                        config.maxMessagesPerInstitutionPerRound(), round == config.maxRounds());
                String raw;
                Object audit = null;
                NegotiationResponseParser.Parsed parsed;
                try {
                    raw = participant.respond(prompt);
                    audit = participant.responseAudit();
                    parsed = NegotiationResponseParser.parse(raw, id, year, round, config,
                            current.get(id).vector(), messages.stream()
                                    .filter(message -> message.recipient().equals(id))
                                    .filter(message -> !message.status().equals("UNDELIVERABLE_INACTIVE"))
                                    .map(CommunicationMessage::id)
                                    .collect(java.util.stream.Collectors.toSet()));
                    if (parsed != null && !participant.validPolicyVector(parsed.vector())) parsed = null;
                } catch (Exception exception) {
                    raw = "";
                    parsed = null;
                }
                boolean fallback = parsed == null;
                if (fallback) fallbackRecipients.add(id);
                Decision decision = fallback ? current.get(id)
                        : new Decision(parsed.vector(), parsed.reasoning());
                next.put(id, decision);
                if (!fallback) for (CommunicationMessage message : parsed.messages()) {
                    generated.add(byId.containsKey(message.recipient()) ? message
                            : withStatus(message, "UNDELIVERABLE_INACTIVE"));
                }
                decisions.add(new DecisionRecord(id, round, decision.vector(), decision.reasoning(),
                        changes(current.get(id).vector(), decision.vector()), fallback, prompt, raw,
                        audit, visible, incoming, null, null));
            }
            // Publication happens only after every institution has used the same prior snapshot.
            for (int i = 0; i < messages.size(); i++) {
                CommunicationMessage message = messages.get(i);
                if (message.status().equals("PENDING")) messages.set(i, withStatus(message,
                        fallbackRecipients.contains(message.recipient()) ? "DELIVERED_FALLBACK" : "PROCESSED"));
            }
            messages.addAll(generated);
            completed = round;
            Map<String, Map<String, Double>> state = policyState(next);
            boolean stable = state.equals(states.get(states.size() - 1));
            boolean oscillation = states.subList(0, Math.max(0, states.size() - 1)).contains(state);
            states.add(state);
            current = next;
            boolean actionable = generated.stream().anyMatch(message -> message.status().equals("PENDING"));
            if (!actionable && stable && config.stopIfUnchanged()) {
                termination = "STABLE";
                break;
            }
            if (!actionable && oscillation && config.detectOscillation()) {
                termination = "OSCILLATION";
                break;
            }
        }
        for (int i = 0; i < messages.size(); i++) {
            CommunicationMessage message = messages.get(i);
            if (message.status().equals("PENDING")) messages.set(i, withStatus(message, "UNPROCESSED_MAX_ROUNDS"));
        }
        boolean changed = decisions.stream().anyMatch(record -> record.round() > 0 && !record.changes().isEmpty());
        current.forEach((id, decision) -> byId.get(id).commit(decision));
        Result result = new Result(year, List.copyOf(byId.keySet()), completed, termination, changed,
                policyState(current), List.copyOf(decisions), List.copyOf(messages));
        if (outputDirectory != null) CommunicationAuditWriter.write(outputDirectory.resolve(Integer.toString(year)), result);
        return result;
    }

    private static Map<String, Double> changes(Map<String, Double> previous, Map<String, Double> current) {
        Map<String, Double> changes = new TreeMap<>();
        current.forEach((id, value) -> {
            if (Double.compare(value, previous.get(id)) != 0) changes.put(id, value - previous.get(id));
        });
        return changes;
    }

    private List<CommunicationPrompt.HistoricalRound> earlierRounds(int currentRound, String institution,
            List<DecisionRecord> decisions, List<CommunicationMessage> messages) {
        List<CommunicationPrompt.HistoricalRound> history = new ArrayList<>();
        for (int round = 0; round < currentRound - 1; round++) {
            final int completedRound = round;
            DecisionRecord own = decisions.stream()
                    .filter(record -> record.round() == completedRound && record.institutionId().equals(institution))
                    .findFirst().orElseThrow();
            Map<String, Decision> connected = new TreeMap<>();
            decisions.stream().filter(record -> record.round() == completedRound)
                    .filter(record -> config.allows(record.institutionId(), institution))
                    .forEach(record -> connected.put(record.institutionId(),
                            new Decision(record.policyDecisions(), record.reasoning())));
            List<CommunicationMessage> received = messages.stream()
                    .filter(message -> message.round() == completedRound)
                    .filter(message -> message.recipient().equals(institution))
                    .filter(message -> !message.status().equals("UNDELIVERABLE_INACTIVE")).toList();
            List<CommunicationMessage> sent = messages.stream()
                    .filter(message -> message.round() == completedRound)
                    .filter(message -> message.sender().equals(institution)).toList();
            history.add(CommunicationPrompt.history(round,
                    new Decision(own.policyDecisions(), own.reasoning()), connected, received, sent));
        }
        return history;
    }

    private static Map<String, Map<String, Double>> policyState(Map<String, Decision> decisions) {
        Map<String, Map<String, Double>> state = new TreeMap<>();
        decisions.forEach((id, decision) -> state.put(id, new TreeMap<>(decision.vector())));
        return state;
    }

    private static CommunicationMessage withStatus(CommunicationMessage message, String status) {
        return new CommunicationMessage(message.id(), message.sender(), message.recipient(), message.type(),
                message.content(), message.year(), message.round(), message.relatedPolicyId(),
                message.inReplyTo(), status);
    }

    public interface Participant {
        String id();
        Decision initialDecision();
        String initialPrompt();
        String initialRawOutput();
        default String institutionRolePrompt() { return initialPrompt(); }
        default String sharedDecisionContext() { return ""; }
        default boolean initialFallback() { return false; }
        default Object responseAudit() { return null; }
        String respond(String prompt);
        boolean validPolicyVector(Map<String, Double> vector);
        void commit(Decision decision);
    }

    public record Decision(Map<String, Double> vector, String reasoning) {
        public Decision {
            vector = Map.copyOf(vector);
            reasoning = reasoning == null ? "" : reasoning;
        }
    }
    public record DecisionRecord(String institutionId, int round, Map<String, Double> policyDecisions,
            String reasoning, Map<String, Double> changes, boolean fallback, String prompt, String rawResponse,
            Object llmAudit, Map<String, Decision> receivedDecisions,
            List<CommunicationMessage> receivedMessages, String institutionRolePrompt,
            String sharedDecisionContext) { }
    public record Result(int year, List<String> institutions, int completedRounds, String termination,
            boolean policyValuesChanged, Map<String, Map<String, Double>> finalPolicyVectors,
            List<DecisionRecord> decisions, List<CommunicationMessage> messages) { }
}
