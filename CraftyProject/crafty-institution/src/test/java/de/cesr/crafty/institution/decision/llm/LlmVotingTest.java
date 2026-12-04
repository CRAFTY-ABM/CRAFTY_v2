package de.cesr.crafty.institution.decision.llm;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import de.cesr.crafty.institution.orchestration.InstitutionContext;

class LlmVotingTest {
    private static final InstitutionContext CONTEXT = new InstitutionContext("agriculture", 2021, true,
            Map.of(), Map.of(), 0, "Complete prompt with identical model data");

    private static LlmVoteReport.Sample sample(int number, double a, double b, double c) {
        return new LlmVoteReport.Sample(number, Map.of("a", a, "b", b, "c", c),
                List.of(new LlmVoteReport.Attempt(1, "prompt", "response-" + number, "", true)));
    }

    @Test
    void repeatedWholeVectorWinsEvenIfAnotherVectorHasMoreComponentSupport() {
        var report = LlmVoteReport.select(List.of(sample(1, 9, 9, 9), sample(2, 9, 9, 9),
                sample(3, 0, 0, 0), sample(4, 0, 0, 1), sample(5, 0, 1, 0), sample(6, 1, 0, 0)));
        assertEquals(Map.of("a", 9.0, "b", 9.0, "c", 9.0), report.winner().vector());
        assertEquals("exact_vector_votes", report.selectionMethod());
        assertEquals(2, report.candidates().get(0).votes());
        assertEquals(6, report.candidates().get(0).elementSupport());
        assertEquals(9, report.candidates().get(1).elementSupport());
        assertEquals("response-1", report.winner().rawOutput());
    }

    @Test
    void uniqueVectorsUseSupportButNeverSynthesizeAnUnobservedVector() {
        // The marginal mode (0,0,0) is absent. The leading vectors have equal support 7.
        var report = LlmVoteReport.select(List.of(sample(1, 0, 0, 1), sample(2, 0, 1, 0),
                sample(3, 1, 0, 0), sample(4, 0, 2, 2), sample(5, 2, 0, 2), sample(6, 2, 2, 0)));
        assertEquals("element_support", report.selectionMethod());
        assertEquals(Map.of("a", 0.0, "b", 0.0, "c", 1.0), report.winner().vector());
        assertEquals(7, report.candidates().get(0).elementSupport());
        assertTrue(report.samples().contains(report.winner()));
    }

    @Test
    void remainingTiesAreIndependentOfSampleArrivalOrder() {
        var samples = new ArrayList<>(List.of(sample(1, 2, 0, 0), sample(2, 1, 0, 0),
                sample(3, 2, 0, 0), sample(4, 1, 0, 0)));
        var first = LlmVoteReport.select(samples);
        Collections.reverse(samples);
        var second = LlmVoteReport.select(samples);
        assertEquals(first, second);
        assertEquals(2, first.selectedSample());
    }

    @Test
    void zeroSignAndJsonKeyOrderDoNotSplitVotes() {
        var first = new LlmVoteReport.Sample(1,
                LlmPolicyParser.extractPolicyDecisionsOrNull("{\"policy_decisions\":{\"a\":-0.0,\"b\":1}}"), List.of());
        var second = new LlmVoteReport.Sample(2,
                LlmPolicyParser.extractPolicyDecisionsOrNull("{\"policy_decisions\":{\"b\":\"1.0\",\"a\":0}}"), List.of());
        assertEquals(2, LlmVoteReport.select(List.of(first, second)).candidates().get(0).votes());
    }

    @Test
    @Timeout(15)
    void tenCallsActuallyOverlapAndAllReceiveIdenticalFullPrompt() {
        CountDownLatch started = new CountDownLatch(10);
        AtomicInteger calls = new AtomicInteger();
        List<String> prompts = Collections.synchronizedList(new ArrayList<>());
        var engine = new LlmDecisionEngine(() -> prompt -> {
            prompts.add(prompt);
            int number = calls.incrementAndGet();
            started.countDown();
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS), "All ten calls must overlap");
            } catch (InterruptedException exception) {
                throw new IllegalStateException(exception);
            }
            return "{\"policy_decisions\":{\"a\":" + (number <= 6 ? 1 : 2) + "}}";
        }, Set.of("a"), 1, 10);
        var result = engine.decide(CONTEXT);
        assertEquals(10, calls.get());
        assertEquals(Collections.nCopies(10, CONTEXT.engineInput()), prompts);
        assertEquals(Map.of("a", 1.0), result.policyValues());
        assertEquals(6, engine.lastVoteReport().candidates().get(0).votes());
        assertEquals(result.rawOutput(), engine.lastVoteReport().winner().rawOutput());
        assertFalse(engine.decide(CONTEXT.withDecisionDue(false)).accepted());
        assertNull(engine.lastVoteReport());
        assertEquals(10, calls.get());
    }

    @Test
    void retriesCountAsOneVoteAndFailedSamplesAreExcluded() {
        AtomicInteger clients = new AtomicInteger();
        var engine = new LlmDecisionEngine(() -> {
            int client = clients.incrementAndGet();
            AtomicInteger attempts = new AtomicInteger();
            return prompt -> {
                int attempt = attempts.incrementAndGet();
                if (client == 3) throw new IllegalStateException("Do not archive this provider detail");
                if (attempt == 1) return "{\"policy_decisions\":{\"wrong_policy\":1}}";
                return "{\"policy_decisions\":{\"a\":2}}";
            };
        }, Set.of("a"), 2, 3);
        assertEquals(Map.of("a", 2.0), engine.decide(CONTEXT).policyValues());
        var report = engine.lastVoteReport();
        assertEquals(3, report.requestedSamples());
        assertEquals(2, report.validSamples());
        assertEquals(2, report.candidates().get(0).votes());
        assertTrue(report.samples().stream().allMatch(sample -> sample.attempts().size() == 2));
        assertFalse(report.toString().contains("Do not archive"));
    }

    @Test
    void allFailedSamplesReturnNoDecisionButRetainAudit() {
        var engine = new LlmDecisionEngine(() -> prompt -> null, Set.of("a"), 2, 3);
        var result = engine.decide(CONTEXT);
        assertFalse(result.accepted());
        assertTrue(result.policyValues().isEmpty());
        assertEquals("", result.rawOutput());
        assertEquals(3, engine.lastVoteReport().samples().size());
        assertEquals("no_valid_samples", engine.lastVoteReport().selectionMethod());
        assertNull(engine.lastVoteReport().winner());
    }
}
