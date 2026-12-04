package de.cesr.crafty.institution.decision.llm;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.cesr.crafty.institution.model.CraftyElementRef;
import de.cesr.crafty.institution.model.EffectType;
import de.cesr.crafty.institution.model.NormalizationType;
import de.cesr.crafty.institution.model.TargetDefinition;
import de.cesr.crafty.institution.decision.llm.runtime.LlmPolicyState;
import de.cesr.crafty.institution.decision.llm.runtime.LlmTargetState;
import de.cesr.crafty.institution.decision.llm.runtime.ParadigmRuntime;

class LlmPromptBuilderTest {
	@Test
	void buildsDeterministicPromptWithStrictKeysTargetsAndPolicyHistory() {
		ParadigmRuntime paradigm = new ParadigmRuntime("EM");
		LlmPolicyState policy = new LlmPolicyState("land_subsidy", paradigm);
		policy.decisionHistory().add(1.5);
		LlmTargetState target = new LlmTargetState(new TargetDefinition("biodiversity", "biodiversity",
				java.util.List.of(new CraftyElementRef(EffectType.EXTERNAL, "msa", 1)),
				NormalizationType.RAW, Map.of()));
		target.getHistory().put(2020, 0.2);
		target.getHistoryInParadigm().put(2020, 0.1);

		String prompt = new LlmPromptBuilder().build("Base", Map.of("land_subsidy", policy),
				new LinkedHashMap<>(Map.of("biodiversity", target)), 4, 2020, 2020);

		assertTrue(prompt.contains("EXACTLY these keys: [land_subsidy]"));
		assertTrue(prompt.contains("Observation summary ( automatically generated; EU_GLOBAL)"));
		assertTrue(prompt.contains("Observation summary ( automatically generated; REGIONAL)"));
		assertTrue(prompt.contains("\"latest_value_observed\": 0.20"));
		assertTrue(prompt.contains("\"previous\": null"));
		assertTrue(prompt.contains("For RAW observations, values are native measurements;"));
		assertTrue(prompt.contains("Never return null."));
	}

	@Test
	void explainsServiceGapSignAndBalanceToLlm() {
		ParadigmRuntime paradigm = new ParadigmRuntime("EM");
		LlmPolicyState policy = new LlmPolicyState("food_support", paradigm);
		LlmTargetState target = new LlmTargetState(new TargetDefinition("food_gap", "Food gap",
				java.util.List.of(new CraftyElementRef(EffectType.SERVICE_GAP, "food", 1)),
				NormalizationType.RAW, Map.of()));
		target.getHistory().put(2020, 0.0);
		target.getHistory().put(2021, -3.0);
		target.getHistoryInParadigm().putAll(target.getHistory());

		String prompt = new LlmPromptBuilder().build("Maintain food supply near demand",
				Map.of("food_support", policy), Map.of("food_gap", target), 4, 2020, 2020);

		assertTrue(prompt.contains("\"type\": \"ServiceGap\""));
		assertTrue(prompt.contains("negative means shortage, zero means balance, and positive means surplus"));
		assertTrue(prompt.contains("Small deviations near zero can justify no policy change"));
		assertTrue(prompt.contains("material surplus for a maintenance objective"));
	}

	@Test
	void separatesRecentDeclineFromImprovementSinceBaseline() {
		ParadigmRuntime paradigm = new ParadigmRuntime("EM");
		LlmPolicyState policy = new LlmPolicyState("forest_support", paradigm);
		LlmTargetState target = new LlmTargetState(new TargetDefinition("forest_area", "Forest area",
				java.util.List.of(new CraftyElementRef(EffectType.AFT, "ExtBF", 1)),
				NormalizationType.BASELINE_RATIO, Map.of()));
		target.getHistory().put(2020, 1.0);
		target.getHistory().put(2021, 1.3);
		target.getHistory().put(2022, 1.2);
		target.getHistory().put(2023, 1.1);
		target.getHistoryInParadigm().putAll(target.getHistory());

		String prompt = new LlmPromptBuilder().build("Protect forests",
				Map.of("forest_support", policy), Map.of("forest_area", target), 4, 2020, 2020);

		assertTrue(prompt.contains("\"direction_since_baseline\": \"increasing\""));
		assertTrue(prompt.contains("\"recent_trend\": \"decreasing\""));
		assertTrue(prompt.contains("recent_trend uses up to the three latest finite observations"));
	}
}
