package de.cesr.crafty.institution.decision.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import de.cesr.crafty.core.cli.CustomLogger;
import de.cesr.crafty.institution.orchestration.DecisionMode;
import de.cesr.crafty.institution.orchestration.InstitutionContext;
import de.cesr.crafty.institution.orchestration.InstitutionDecision;
import de.cesr.crafty.institution.orchestration.InstitutionDecisionEngine;

/** Parallel independent samples, each with its own parse/retry cycle, followed by whole-vector voting. */
public final class LlmDecisionEngine implements InstitutionDecisionEngine {
    private static final CustomLogger LOGGER = new CustomLogger(LlmDecisionEngine.class);
    private final Supplier<LlmClient> clientSupplier;
    private final Set<String> expectedPolicies;
    private final int retryCount;
    private final int sampleCount;
    private LlmVoteReport lastVoteReport;

    public LlmDecisionEngine(Supplier<LlmClient> clientSupplier, Set<String> expectedPolicies, int retryCount) {
        this(clientSupplier, expectedPolicies, retryCount, 1);
    }

    public LlmDecisionEngine(Supplier<LlmClient> clientSupplier, Set<String> expectedPolicies, int retryCount,
            int sampleCount) {
        this.clientSupplier = java.util.Objects.requireNonNull(clientSupplier, "clientSupplier");
        this.expectedPolicies = Set.copyOf(expectedPolicies);
        if (expectedPolicies.isEmpty()) throw new IllegalArgumentException("LLM engine requires at least one policy");
        if (retryCount < 1) throw new IllegalArgumentException("LLM retry count must be at least one");
        if (sampleCount < 1) throw new IllegalArgumentException("LLM sample count must be at least one");
        this.retryCount = retryCount;
        this.sampleCount = sampleCount;
    }

    public LlmVoteReport lastVoteReport() { return lastVoteReport; }

    @Override
    public InstitutionDecision decide(InstitutionContext context) {
        lastVoteReport = null;
        if (!context.decisionDue()) return InstitutionDecision.noDecision(DecisionMode.CHANGE);
        if (context.engineInput().isBlank()) {
            LOGGER.error("LLM input is blank: institution=" + context.institutionId() + " year=" + context.year());
            return InstitutionDecision.noDecision(DecisionMode.CHANGE);
        }
        List<LlmVoteReport.Sample> samples = new ArrayList<>();
        if (sampleCount == 1) {
            samples.add(sample(context, 1));
        } else {
            var executor = Executors.newFixedThreadPool(sampleCount);
            List<Future<LlmVoteReport.Sample>> futures = new ArrayList<>();
            try {
                for (int number = 1; number <= sampleCount; number++) {
                    final int sampleNumber = number;
                    futures.add(executor.submit(() -> sample(context, sampleNumber)));
                }
                for (var future : futures) samples.add(future.get());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while collecting LLM votes", exception);
            } catch (ExecutionException exception) {
                throw new IllegalStateException("Unexpected failure while collecting LLM votes", exception.getCause());
            } finally {
                futures.forEach(future -> { if (!future.isDone()) future.cancel(true); });
                executor.shutdownNow();
            }
        }
        lastVoteReport = LlmVoteReport.select(samples);
        var winner = lastVoteReport.winner();
        if (winner == null) {
            LOGGER.error("All LLM samples failed; using zero change. institution=" + context.institutionId()
                    + " year=" + context.year());
            return new InstitutionDecision(Map.of(), DecisionMode.CHANGE, false, "");
        }
        if (lastVoteReport.validSamples() < sampleCount) {
            LOGGER.warn("LLM vote uses " + lastVoteReport.validSamples() + "/" + sampleCount
                    + " valid samples. institution=" + context.institutionId() + " year=" + context.year());
        }
        return new InstitutionDecision(winner.vector(), DecisionMode.CHANGE, true, winner.rawOutput());
    }

    private LlmVoteReport.Sample sample(InstitutionContext context, int number) {
        List<LlmVoteReport.Attempt> attempts = new ArrayList<>();
        String originalPrompt = context.engineInput();
        String prompt = originalPrompt;
        LlmClient client = null;
        for (int attempt = 1; attempt <= retryCount; attempt++) {
            String output = "";
            String error = "";
            Map<String, Double> values = null;
            try {
                if (client == null) client = clientSupplier.get();
                output = java.util.Objects.requireNonNullElse(client.askLLM(prompt), "");
                values = output.isEmpty() ? null : LlmPolicyParser.extractPolicyDecisionsOrNull(output);
            } catch (Exception exception) {
                // Provider exception messages can contain credentials or request headers.
                error = exception.getClass().getSimpleName();
                LOGGER.warn("LLM call failed. institution=" + context.institutionId() + " year=" + context.year()
                        + " sample=" + number + " attempt=" + attempt + " error=" + error);
            }
            boolean valid = values != null && values.keySet().equals(expectedPolicies)
                    && values.values().stream().allMatch(value -> value != null && Double.isFinite(value));
            attempts.add(new LlmVoteReport.Attempt(attempt, prompt, output,
                    valid ? "" : (error.isEmpty() ? "invalid_or_incomplete_vector" : error), valid));
            if (valid) return new LlmVoteReport.Sample(number, values, attempts);
            LOGGER.warn("Invalid or incomplete LLM output. institution=" + context.institutionId() + " year="
                    + context.year() + " sample=" + number + " attempt=" + attempt);
            prompt = attempt == 1 && !output.isEmpty()
                    ? LlmPolicyParser.onlyWhenUnparseableOutput(output, expectedPolicies)
                    : LlmPolicyParser.promptModifierToForceFormat(originalPrompt, expectedPolicies);
        }
        return new LlmVoteReport.Sample(number, Map.of(), attempts);
    }
}
