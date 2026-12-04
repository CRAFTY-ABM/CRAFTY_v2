package de.cesr.crafty.institution.decision.llm.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import de.cesr.crafty.core.cli.CustomLogger;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.institution.model.ActivationSchedule;
import de.cesr.crafty.institution.orchestration.DecisionMode;
import de.cesr.crafty.institution.orchestration.DecisionSchedule;
import de.cesr.crafty.institution.orchestration.InstitutionContext;
import de.cesr.crafty.institution.orchestration.InstitutionOrchestrator;
import de.cesr.crafty.institution.model.InstitutionDefinition;
import de.cesr.crafty.institution.model.PolicyDefinition;
import de.cesr.crafty.institution.model.TargetDefinition;
import de.cesr.crafty.institution.decision.llm.CsvLlmOutputWriter;
import de.cesr.crafty.institution.decision.llm.LlmClient;
import de.cesr.crafty.institution.decision.llm.LlmClientFactory;
import de.cesr.crafty.institution.decision.llm.LlmDecisionEngine;
import de.cesr.crafty.institution.decision.llm.LlmPromptBuilder;
import de.cesr.crafty.institution.decision.llm.LlmOutputSnapshot;
import de.cesr.crafty.institution.decision.llm.LlmOutputWriter;
import de.cesr.crafty.institution.decision.llm.LlmPolicyParser;
import de.cesr.crafty.institution.communication.NegotiationManager;

/** Executable LLM state for one institution and paradigm. */
public final class LlmInstitutionRuntime implements NegotiationManager.Participant {
	private static final CustomLogger LOGGER = new CustomLogger(LlmInstitutionRuntime.class);
	private final String name;
	private final ParadigmRuntime paradigm;
	private final int timeLag;
	private final int startYear;
	private final int endYear;
	private final Map<String, LlmPolicyState> policies;
	private final Map<String, LlmTargetState> targets;
	private final String basePrompt;
	private String completePrompt;
	private String independentPrompt;
	private String llmOutput = "";
	private final Supplier<LlmClient> llmClientSupplier;
	private final LlmOutputWriter outputWriter;
	private final LlmPromptBuilder promptBuilder = new LlmPromptBuilder();
	private InstitutionOrchestrator orchestrator;
	private LlmDecisionEngine decisionEngine;
	private final int retryCount;
	private boolean decisionRecorded;
	private boolean decisionDue;
	private boolean initialFallback;
	private boolean negotiatedThisPeriod;
	private final Map<String, PolicyDefinition> definitions;

	public LlmInstitutionRuntime(InstitutionDefinition definition,
			Map<String, TargetDefinition> targets, ParadigmRuntime paradigm) {
		this(definition.id(), paradigm, LlmClientFactory::createFromConfig, new CsvLlmOutputWriter(),
				definition.schedule().intervalYears(), definition.schedule().startYear(),
				definition.schedule().endYear(), definition.decisionEngine().llm().retryCount(),
				de.cesr.crafty.core.utils.file.PathTools
						.readFileToString(definition.decisionEngine().llm().promptFile()),
				policyViews(definition, paradigm), targetViews(definition, targets, paradigm), definition.policies());
	}

	private static Map<String, LlmPolicyState> policyViews(InstitutionDefinition definition,
			ParadigmRuntime paradigm) {
		Map<String, LlmPolicyState> policyViews = new LinkedHashMap<>();
		definition.policies().values().forEach(
				policy -> policyViews.put(policy.id(),
						policyView(policy, paradigm, definition.scope(), definition.strength())));
		return policyViews;
	}

	private static Map<String, LlmTargetState> targetViews(InstitutionDefinition definition,
			Map<String, TargetDefinition> targets, ParadigmRuntime paradigm) {
		Map<String, LlmTargetState> targetViews = new LinkedHashMap<>();
		definition.targets().forEach(reference -> {
			var targetDefinition = targets.get(reference.targetId());
			LlmTargetState target = new LlmTargetState(targetDefinition);
			target.setParadigm(paradigm);
			targetViews.put(reference.targetId(), target);
			LlmTargetRuntimeSet.register(definition.id() + "|" + paradigm.getName() + "|" + reference.targetId(),
					target);
		});
		return targetViews;
	}

	private static LlmPolicyState policyView(PolicyDefinition definition, ParadigmRuntime paradigm,
			de.cesr.crafty.institution.model.SpatialScope scope, double institutionStrength) {
		return new LlmPolicyState(definition, paradigm, scope, institutionStrength);
	}

	LlmInstitutionRuntime(String name, ParadigmRuntime paradigm, Supplier<LlmClient> llmClientSupplier,
			LlmOutputWriter outputWriter, int timeLag, int startYear, int endYear, int retryCount,
			String basePrompt, Map<String, LlmPolicyState> policies, Map<String, LlmTargetState> targets) {
		this(name, paradigm, llmClientSupplier, outputWriter, timeLag, startYear, endYear, retryCount,
				basePrompt, policies, targets, Map.of());
	}

	private LlmInstitutionRuntime(String name, ParadigmRuntime paradigm, Supplier<LlmClient> llmClientSupplier,
			LlmOutputWriter outputWriter, int timeLag, int startYear, int endYear, int retryCount,
			String basePrompt, Map<String, LlmPolicyState> policies, Map<String, LlmTargetState> targets,
			Map<String, PolicyDefinition> definitions) {
		this.name = java.util.Objects.requireNonNull(name, "name");
		this.paradigm = java.util.Objects.requireNonNull(paradigm, "paradigm");
		this.llmClientSupplier = java.util.Objects.requireNonNull(llmClientSupplier, "llmClientSupplier");
		this.outputWriter = java.util.Objects.requireNonNull(outputWriter, "outputWriter");
		this.timeLag = timeLag;
		this.startYear = startYear;
		this.endYear = endYear;
		this.retryCount = retryCount;
		this.basePrompt = java.util.Objects.requireNonNull(basePrompt, "basePrompt");
		this.policies = new LinkedHashMap<>(policies);
		this.targets = new LinkedHashMap<>(targets);
		this.definitions = Map.copyOf(definitions);
	}

	public void preparePrompt() {
		llmOutput = "";
		initialFallback = false;
		negotiatedThisPeriod = false;
		completePrompt = promptBuilder.build(basePrompt, policies, targets, timeLag, startYear,
				Timestep.getStartYear());
		independentPrompt = completePrompt;
	}

	public void connectLlm() {
		if (orchestrator == null) {
			initializeDecisionRuntime();
		}
		Map<String, List<Double>> targetHistories = new LinkedHashMap<>();
		targets.forEach(
				(targetName, target) -> targetHistories.put(targetName, new ArrayList<>(target.getHistory().values())));
		var result = orchestrator.step(
				new InstitutionContext(name, Timestep.getCurrentYear(), false, targetHistories, Map.of(), 0,
						completePrompt));
		llmOutput = result.rawOutput();
		decisionRecorded = result.decisionRecorded();
		decisionDue = orchestrator.lastStepDue();
		policies.forEach((policyName, policy) -> {
			policy.setValue(result.decisionValues().get(policyName));
			policy.replaceAccumulatedValue(result.effectiveValues().get(policyName));
			if (result.decisionRecorded()) {
				policy.decisionHistory().add(result.decisionValues().get(policyName));
			}
			policy.effectiveHistory().add(result.effectiveValues().get(policyName));
		});
	}

	public boolean decisionRecorded() { return decisionRecorded; }
	public boolean decisionDue() { return decisionDue; }

	@Override public String id() { return name; }
	@Override public String initialPrompt() { return independentPrompt; }
	@Override public String institutionRolePrompt() { return basePrompt; }
	@Override public String sharedDecisionContext() {
		return independentPrompt.substring(basePrompt.length());
	}
	@Override public String initialRawOutput() { return llmOutput; }
	@Override public Object responseAudit() { return decisionEngine == null ? null : decisionEngine.lastVoteReport(); }
	@Override public boolean initialFallback() { return initialFallback; }
	@Override public NegotiationManager.Decision initialDecision() {
		Map<String, Double> vector = new LinkedHashMap<>();
		policies.forEach((id, policy) -> vector.put(id, policy.getValue()));
		if (!validPolicyVector(vector)) {
			initialFallback = true;
			vector.replaceAll((id, value) -> 0.0);
			commit(new NegotiationManager.Decision(vector, "Invalid independent vector; safe zero change used."));
			return new NegotiationManager.Decision(vector, "Invalid independent vector; safe zero change used.");
		}
		var parsed = LlmPolicyParser.extractReasoningOrNull(llmOutput);
		if (parsed == null) initialFallback = true;
		return new NegotiationManager.Decision(vector, parsed == null
				? "Independent decision used the existing LLM fallback or omitted reasoning."
				: parsed.get("reasoning"));
	}
	@Override public String respond(String prompt) {
		if (decisionEngine == null) initializeDecisionRuntime();
		String raw = decisionEngine.decide(new InstitutionContext(name, Timestep.getCurrentYear(), true,
				Map.of(), Map.of(), 0, prompt)).rawOutput();
		completePrompt = prompt;
		llmOutput = raw;
		return raw;
	}
	@Override public boolean validPolicyVector(Map<String, Double> vector) {
		if (!vector.keySet().equals(policies.keySet())) return false;
		for (var entry : vector.entrySet()) {
			double value = entry.getValue();
			if (!Double.isFinite(value) || value < -5 || value > 5 || value != Math.rint(value)) return false;
			PolicyDefinition definition = definitions.get(entry.getKey());
			if (definition != null && definition.constraints() != null && definition.constraints().value() != null) {
				var range = definition.constraints().value();
				if (value < range.min() || value > range.max()) return false;
			}
		}
		return true;
	}
	@Override public void commit(NegotiationManager.Decision decision) {
		orchestrator.replaceLastDecision(decision.vector());
		policies.forEach((id, policy) -> {
			policy.replaceAccumulatedValue(policy.getAccumulatedValue() + decision.vector().get(id) - policy.getValue());
			policy.setValue(decision.vector().get(id));
			if (decisionRecorded) policy.decisionHistory().set(policy.decisionHistory().size() - 1, policy.getValue());
			else policy.decisionHistory().add(policy.getValue());
			policy.effectiveHistory().set(policy.effectiveHistory().size() - 1, policy.getAccumulatedValue());
		});
		decisionRecorded = true;
		negotiatedThisPeriod = true;
	}

	public void applyPolicies() {
		LOGGER.info("Institute (applied policies)= " + name);
		policies.values().forEach(LlmPolicyState::step);
		Map<String, Double> decisions = new LinkedHashMap<>();
		Map<String, Double> effective = new LinkedHashMap<>();
		policies.forEach((policyName, policy) -> {
			decisions.put(policyName, policy.getValue());
			effective.put(policyName, policy.getAccumulatedValue());
		});
		outputWriter.write(new LlmOutputSnapshot(name, paradigm.getName(), Timestep.getCurrentYear(), completePrompt,
				llmOutput, decisions, effective, decisionEngine == null ? null : decisionEngine.lastVoteReport(),
				negotiatedThisPeriod));
	}

	private void initializeDecisionRuntime() {
		Map<String, Double> initialValues = new LinkedHashMap<>();
		policies.forEach((policyName, policy) -> initialValues.put(policyName, policy.getAccumulatedValue()));
		decisionEngine = new LlmDecisionEngine(llmClientSupplier, policies.keySet(), retryCount,
				ConfigLoader.config == null ? 1 : ConfigLoader.config.llmDecisionSamples());
		orchestrator = new InstitutionOrchestrator(decisionEngine,
				new DecisionSchedule(new ActivationSchedule(startYear, endYear, timeLag), 1), DecisionMode.CHANGE,
				initialValues);
	}

	Map<String, LlmPolicyState> policies() {
		return policies;
	}
}
