package de.cesr.crafty.institution.communication;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

class NegotiationManagerTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test void missingConfigurationIsDisabled(@TempDir Path dir) throws Exception {
        assertFalse(CommunicationConfigLoader.load(dir.resolve("communication.yaml"), Set.of("a")).enabled());
    }

    @Test void validatesDirectedConnectionsAndLimits(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("communication.yaml");
        Files.writeString(file, "communication:\n  enabled: true\n  negotiation:\n    max_rounds: 2\n"
                + "    convergence: {compare: policy_values_only, stop_if_unchanged: true, detect_oscillation: true}\n"
                + "    on_nonconvergence: last_completed_round\n    max_messages_per_institution_per_round: 1\n"
                + "  connections:\n    - {from: a, to: b}\n");
        var config = CommunicationConfigLoader.load(file, Set.of("a", "b"));
        assertTrue(config.allows("a", "b"));
        assertFalse(config.allows("b", "a"));
        assertThrows(IllegalArgumentException.class, () -> CommunicationConfigLoader.load(file, Set.of("a")));
        Files.writeString(file, Files.readString(file).replace("max_rounds: 2", "max_rounds: 0"));
        assertThrows(IllegalArgumentException.class, () -> CommunicationConfigLoader.load(file, Set.of("a", "b")));
    }

    @Test void roundZeroIsIndependentAndOneNegotiationRoundCommitsOnce(@TempDir Path dir) throws Exception {
        Fake a = new Fake("a", 0, response(1));
        Fake b = new Fake("b", 0, response(0));
        var result = new NegotiationManager(config(1, List.of(new CommunicationConfig.Connection("a", "b"))))
                .run(2020, List.of(a, b), dir);
        assertEquals(1, result.completedRounds());
        assertEquals("MAX_ROUNDS", result.termination());
        assertEquals(4, result.decisions().size());
        assertEquals(0, result.decisions().get(0).round());
        assertEquals(1, a.commitCount);
        assertEquals(Map.of("p", 1.0), a.finalDecision.vector());
        assertTrue(b.prompts.get(0).contains("\"a\""));
        assertTrue(a.prompts.get(0).contains("Authorized incoming institution decisions and reasoning: {}"));
        assertTrue(Files.exists(dir.resolve("2020/negotiation.json")));
        assertTrue(Files.exists(dir.resolve("2020/communication_network.png")));
    }

    @Test void stablePoliciesStopWithoutMessages() {
        Fake a = new Fake("a", 0, response(0));
        var result = new NegotiationManager(config(3, List.of())).run(2020, List.of(a), null);
        assertEquals("STABLE", result.termination());
        assertEquals(1, result.completedRounds());
        assertFalse(result.policyValuesChanged());
    }

    @Test void oscillationUsesCompleteState() {
        Fake a = new Fake("a", 0, response(1), response(0));
        var result = new NegotiationManager(config(4, List.of())).run(2020, List.of(a), null);
        assertEquals("OSCILLATION", result.termination());
        assertEquals(2, result.completedRounds());
        assertTrue(result.policyValuesChanged());
    }

    @Test void messageArrivesNextRoundAndIsRetainedAtLimit() {
        String proposal = "{\"recipient\":\"b\",\"type\":\"PROPOSE\",\"content\":\"try p\"}";
        Fake a = new Fake("a", 0, response(0, proposal), response(0));
        Fake b = new Fake("b", 0, response(0), response(0));
        var connection = new CommunicationConfig.Connection("a", "b");
        var result = new NegotiationManager(config(2, List.of(connection))).run(2020, List.of(a, b), null);
        assertEquals(2, result.completedRounds());
        assertEquals("PROCESSED", result.messages().get(0).status());
        assertTrue(b.prompts.get(1).contains("try p"));
        assertFalse(b.prompts.get(0).contains("try p"));

        Fake sender = new Fake("a", 0, response(0, proposal));
        Fake recipient = new Fake("b", 0, response(0));
        var limited = new NegotiationManager(config(1, List.of(connection)))
                .run(2020, List.of(sender, recipient), null);
        assertEquals("UNPROCESSED_MAX_ROUNDS", limited.messages().get(0).status());
    }

    @Test void recipientCanRejectProposalAndRetainOwnPolicy(@TempDir Path dir) throws Exception {
        String proposal = "{\"recipient\":\"b\",\"type\":\"PROPOSE\",\"content\":\"change p\"}";
        String rejection = "{\"recipient\":\"a\",\"type\":\"REJECT\",\"content\":\"retain p\","
                + "\"in_reply_to\":\"2020-1-a-1\"}";
        Fake a = new Fake("a", 0, response(0, proposal), response(0));
        Fake b = new Fake("b", 2, response(2), response(2, rejection));
        var result = new NegotiationManager(config(2, List.of(
                new CommunicationConfig.Connection("a", "b"),
                new CommunicationConfig.Connection("b", "a")))).run(2020, List.of(a, b), dir);
        assertEquals(Map.of("p", 2.0), result.finalPolicyVectors().get("b"));
        assertEquals(MessageType.REJECT, result.messages().get(1).type());
        assertEquals("2020-1-a-1", result.messages().get(1).inReplyTo());
        assertEquals("PROCESSED", result.messages().get(0).status());
        assertEquals("UNPROCESSED_MAX_ROUNDS", result.messages().get(1).status());
        List<String> messageRows = Files.readAllLines(dir.resolve("messages.csv"));
        assertEquals(3, messageRows.size());
        assertTrue(messageRows.get(1).contains(",\"PROCESSED\",1,\"change p\""));
        assertTrue(messageRows.get(2).contains(",\"2020-1-a-1\",\"UNPROCESSED_MAX_ROUNDS\",0,\"retain p\""));
    }

    @Test void messageCsvReplacesYearsAndEscapesText(@TempDir Path dir) throws Exception {
        var first = new CommunicationMessage("2020-1-a-1", "a", "b", MessageType.REQUEST,
                "Please change \"p\", then report\nwhy", 2020, 1, "p", null, "PROCESSED");
        var second = new CommunicationMessage("2024-1-b-1", "b", "a", MessageType.INFORM,
                "No change", 2024, 1, null, null, "UNPROCESSED_MAX_ROUNDS");
        CommunicationMessageCsvWriter.write(dir, new NegotiationManager.Result(2020, List.of(), 1, "STABLE",
                false, Map.of(), List.of(), List.of(first)));
        CommunicationMessageCsvWriter.write(dir, new NegotiationManager.Result(2024, List.of(), 1, "STABLE",
                false, Map.of(), List.of(), List.of(second)));
        Path csv = dir.resolve("messages.csv");
        List<String> rows = Files.readAllLines(csv);
        assertEquals(3, rows.size());
        assertEquals("decision_year,round,message_id,sender,recipient,type,related_policy_id,in_reply_to,status,reply_count,message",
                rows.get(0));
        assertTrue(rows.get(1).contains("\"Please change \"\"p\"\", then report\\nwhy\""));
        assertTrue(rows.get(2).startsWith("2024,1,"));
        CommunicationMessageCsvWriter.write(dir, new NegotiationManager.Result(2020, List.of(), 1, "STABLE",
                false, Map.of(), List.of(), List.of(first)));
        assertEquals(rows, Files.readAllLines(csv));
        CommunicationMessageCsvWriter.write(dir, new NegotiationManager.Result(2020, List.of(), 1, "STABLE",
                false, Map.of(), List.of(), List.of()));
        assertEquals(2, Files.readAllLines(csv).size());
    }

    @Test void allInstitutionsSeeOnlyThePreviousCompletedRound() {
        Fake a = new Fake("a", 0, response(1));
        Fake b = new Fake("b", 0, response(0));
        new NegotiationManager(config(1, List.of(new CommunicationConfig.Connection("a", "b"))))
                .run(2020, List.of(a, b), null);
        assertTrue(b.prompts.get(0).contains("\"vector\":{\"p\":0.0}"));
        assertFalse(b.prompts.get(0).contains("\"vector\":{\"p\":1.0}"));
    }

    @Test void auditContainsRoundProgressionAndTermination(@TempDir Path dir) throws Exception {
        Fake a = new Fake("a", 0, response(1), response(1));
        new NegotiationManager(config(3, List.of())).run(2020, List.of(a), dir);
        var audit = JSON.readTree(dir.resolve("2020/negotiation.json").toFile());
        assertEquals("STABLE", audit.get("termination").asText());
        assertEquals(3, audit.get("decisions").size());
        assertEquals("initial a", audit.get("decisions").get(0).get("reasoning").asText());
        assertEquals(1.0, audit.get("decisions").get(1).get("changes").get("p").asDouble());
        assertEquals(1.0, audit.get("finalPolicyVectors").get("a").get("p").asDouble());
    }

    @Test void perInstitutionFilesSeparateFullLlmExchangesFromReadableRounds(@TempDir Path dir) throws Exception {
        String proposal = "{\"recipient\":\"b\",\"type\":\"REQUEST\",\"content\":\"Please reconsider p\"}";
        Fake a = new Fake("a", 0, response(1, proposal), response(1));
        Fake b = new Fake("b", 2, response(2), response(2));
        new NegotiationManager(config(2, List.of(new CommunicationConfig.Connection("a", "b"))))
                .run(2020, List.of(a, b), dir);

        Path aDirectory = dir.resolve("2020/a");
        Path bDirectory = dir.resolve("2020/b");
        var aExchanges = JSON.readTree(aDirectory.resolve("exchanges.json").toFile());
        var bExchanges = JSON.readTree(bDirectory.resolve("exchanges.json").toFile());
        assertEquals("a", aExchanges.get("institutionId").asText());
        assertEquals(3, aExchanges.get("rounds").size());
        assertEquals("base a", aExchanges.get("institutionRole").asText());
        assertEquals("", aExchanges.get("rounds").get(0).get("conversationInput").asText());
        assertTrue(aExchanges.get("rounds").get(1).get("conversationInput").asText()
                .contains("COMMUNICATION ROUND 1"));
        assertTrue(aExchanges.get("rounds").get(1).get("llmOutput").asText().contains("Please reconsider p"));
        assertFalse(aExchanges.get("rounds").get(1).has("llmAudit"));
        assertEquals(0, aExchanges.get("rounds").get(1).get("receivedDecisions").size());
        assertEquals(1, bExchanges.get("rounds").get(2).get("receivedMessages").size());
        assertEquals("PROCESSED", bExchanges.get("rounds").get(2).get("receivedMessages").get(0)
                .get("status").asText());
        String conversation = Files.readString(bDirectory.resolve("conversation.md"));
        assertTrue(conversation.contains("Round 0 — independent decision"));
        assertTrue(conversation.contains("Round 1"));
        assertTrue(conversation.contains("Round 2"));
        assertTrue(conversation.contains("Please reconsider p"));
        assertTrue(conversation.contains("### Received institution decisions and reasoning"));
        assertFalse(conversation.contains("base b"));
        assertTrue(Files.exists(bDirectory.resolve("round-00.md")));
        assertTrue(Files.exists(bDirectory.resolve("round-01.md")));
        assertTrue(Files.exists(bDirectory.resolve("round-02.md")));
    }

    @Test void laterPromptIncludesAuthorizedYearHistoryAndMessageMotivation() {
        String request = "{\"recipient\":\"b\",\"type\":\"REQUEST\",\"content\":\"Check the spillover\"}";
        Fake a = new Fake("a", 0, response(1, request), response(2), response(2));
        Fake b = new Fake("b", 0, response(0), response(0), response(0));
        new NegotiationManager(config(3, List.of(new CommunicationConfig.Connection("a", "b"))))
                .run(2020, List.of(a, b), null);
        String roundThree = b.prompts.get(2);
        assertTrue(roundThree.startsWith("base b"));
        assertTrue(roundThree.contains("Earlier completed rounds in this decision year"));
        assertTrue(roundThree.contains("Check the spillover"));
        assertTrue(roundThree.contains("2020-1-a-1"));
        assertTrue(a.prompts.get(0).contains("Do not invent a reason to communicate"));
        assertTrue(a.prompts.get(0).contains("Configured institutions you may send messages to: [\"b\"]"));
        assertTrue(b.prompts.get(0).contains("Configured institutions allowed to send information to you: [\"a\"]"));
        assertTrue(b.prompts.get(0).contains("Active recipients available in this decision year: []"));
        assertTrue(b.prompts.get(0).contains("If nothing received justifies a change"));
        assertTrue(b.prompts.get(0).contains("communication_messages must be empty"));
    }

    @Test void comparisonCsvKeepsOnlyInitialAndFinalValuesAcrossYears(@TempDir Path dir) throws Exception {
        var manager = new NegotiationManager(config(2, List.of()));
        manager.run(2020, List.of(new Fake("a", 0, response(1), response(2))), dir);
        manager.run(2024, List.of(new Fake("a", 3, response(3))), dir);
        Path csv = dir.resolve("a_policy_initial_final.csv");
        List<String> lines = Files.readAllLines(csv);
        assertEquals("decision_year,institution_id,policy_id,round_0_decision,final_applied_decision,delta,changed",
                lines.get(0));
        assertEquals("2020,a,p,0.0,2.0,2.0,true", lines.get(1));
        assertEquals("2024,a,p,3.0,3.0,0.0,false", lines.get(2));
        assertEquals(3, lines.size());
        CommunicationAuditWriter.reformatExisting(dir.resolve("2020/negotiation.json"));
        assertEquals(lines, Files.readAllLines(csv));
    }

    @Test void comparisonCsvHasOneRowForEveryPolicy(@TempDir Path dir) throws Exception {
        NegotiationManager.Participant participant = new NegotiationManager.Participant() {
            @Override public String id() { return "a"; }
            @Override public NegotiationManager.Decision initialDecision() {
                return new NegotiationManager.Decision(Map.of("first", 1.0, "second", 2.0), "initial");
            }
            @Override public String initialPrompt() { return "role"; }
            @Override public String initialRawOutput() { return "initial raw"; }
            @Override public String respond(String prompt) {
                return "{\"reasoning\":\"updated\",\"policy_decisions\":{\"first\":3,\"second\":2}}";
            }
            @Override public boolean validPolicyVector(Map<String, Double> vector) { return true; }
            @Override public void commit(NegotiationManager.Decision decision) { }
        };
        new NegotiationManager(config(1, List.of())).run(2020, List.of(participant), dir);
        List<String> lines = Files.readAllLines(dir.resolve("a_policy_initial_final.csv"));
        assertEquals(3, lines.size());
        assertEquals("2020,a,first,1.0,3.0,2.0,true", lines.get(1));
        assertEquals("2020,a,second,2.0,2.0,0.0,false", lines.get(2));
    }

    @Test void oldAggregateAuditCanBeReformattedWithoutRerunningNegotiation(@TempDir Path dir) throws Exception {
        Fake a = new Fake("a", 0, response(1));
        Fake b = new Fake("b", 0, response(0));
        new NegotiationManager(config(1, List.of(new CommunicationConfig.Connection("a", "b"))))
                .run(2020, List.of(a, b), dir);
        Path previousAudit = dir.resolve("old/negotiation.json");
        Files.createDirectories(previousAudit.getParent());
        ObjectNode old = (ObjectNode) JSON.readTree(dir.resolve("2020/negotiation.json").toFile());
        for (var decision : old.withArray("decisions")) {
            ((ObjectNode) decision).remove("receivedDecisions");
            ((ObjectNode) decision).remove("receivedMessages");
        }
        Files.writeString(previousAudit, JSON.writeValueAsString(old));
        CommunicationAuditWriter.reformatExisting(previousAudit);
        var bExchanges = JSON.readTree(dir.resolve("old/b/exchanges.json").toFile());
        assertEquals(1, bExchanges.get("rounds").get(1).get("receivedDecisions").size());
        assertTrue(Files.readString(dir.resolve("old/b/conversation.md")).contains("initial a"));
        assertEquals(1, a.prompts.size());
    }

    @Test void invalidResponsesKeepLastValidVectorAndReasoning() {
        Fake a = new Fake("a", 2, "{\"reasoning\":\"bad\",\"policy_decisions\":{\"other\":9}}", "garbage");
        var result = new NegotiationManager(config(2, List.of())).run(2020, List.of(a), null);
        assertEquals(Map.of("p", 2.0), result.finalPolicyVectors().get("a"));
        assertTrue(result.decisions().get(1).fallback());
        assertEquals("initial a", result.decisions().get(1).reasoning());
    }

    @Test void parserAcceptsSixTypesAndRejectsUnauthorizedOrMalformed() {
        var connections = List.of(new CommunicationConfig.Connection("a", "b"));
        var config = config(2, connections);
        for (MessageType type : MessageType.values()) {
            String message = "{\"recipient\":\"b\",\"type\":\"" + type + "\",\"content\":\"hi\"}";
            var parsed = NegotiationResponseParser.parse(response(0, message), "a", 2020, 1,
                    config, Map.of("p", 0.0), Set.of());
            assertNotNull(parsed);
            assertEquals(type, parsed.messages().get(0).type());
        }
        assertNull(NegotiationResponseParser.parse(response(0,
                "{\"recipient\":\"a\",\"type\":\"INFORM\",\"content\":\"hi\"}"),
                "a", 2020, 1, config, Map.of("p", 0.0), Set.of()));
        assertNull(NegotiationResponseParser.parse(response(0,
                "{\"recipient\":\"b\",\"type\":\"OTHER\",\"content\":\"hi\"}"),
                "a", 2020, 1, config, Map.of("p", 0.0), Set.of()));
    }

    private static CommunicationConfig config(int rounds, List<CommunicationConfig.Connection> connections) {
        return new CommunicationConfig(true, rounds, true, true, 1, connections);
    }

    private static String response(double value, String... messages) {
        return "{\"reasoning\":\"my choice\",\"policy_decisions\":{\"p\":" + value
                + "},\"communication_messages\":[" + String.join(",", messages) + "]}";
    }

    private static final class Fake implements NegotiationManager.Participant {
        private final String id;
        private final double initial;
        private final List<String> responses;
        private final List<String> prompts = new ArrayList<>();
        private int commitCount;
        private NegotiationManager.Decision finalDecision;

        Fake(String id, double initial, String... responses) {
            this.id = id;
            this.initial = initial;
            this.responses = List.of(responses);
        }
        @Override public String id() { return id; }
        @Override public NegotiationManager.Decision initialDecision() {
            return new NegotiationManager.Decision(Map.of("p", initial), "initial " + id);
        }
        @Override public String initialPrompt() { return "base " + id; }
        @Override public String initialRawOutput() { return "initial raw"; }
        @Override public String respond(String prompt) {
            prompts.add(prompt);
            return responses.get(prompts.size() - 1);
        }
        @Override public boolean validPolicyVector(Map<String, Double> vector) {
            return vector.keySet().equals(Set.of("p")) && Math.abs(vector.get("p")) <= 5;
        }
        @Override public void commit(NegotiationManager.Decision decision) {
            finalDecision = decision;
            commitCount++;
        }
    }
}
