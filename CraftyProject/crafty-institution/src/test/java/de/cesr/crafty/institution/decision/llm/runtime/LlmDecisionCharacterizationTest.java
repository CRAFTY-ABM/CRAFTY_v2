package de.cesr.crafty.institution.decision.llm.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.institution.decision.llm.LlmClient;
import de.cesr.crafty.institution.decision.llm.LlmPolicyParser;
import de.cesr.crafty.institution.decision.llm.runtime.LlmInstitutionRuntime;
import de.cesr.crafty.institution.decision.llm.runtime.LlmPolicyState;
import de.cesr.crafty.institution.decision.llm.runtime.ParadigmRuntime;
import de.cesr.crafty.institution.decision.llm.LlmOutputSnapshot;
import de.cesr.crafty.institution.decision.llm.LlmOutputWriter;
import de.cesr.crafty.institution.communication.CommunicationConfig;
import de.cesr.crafty.institution.communication.NegotiationManager;

class LlmDecisionCharacterizationTest {

	private int originalStartYear;
	private int originalEndYear;
	private int originalCurrentYear;
	private Config originalConfig;

	@BeforeEach
	void setSimulationYears() {
		originalConfig = ConfigLoader.config;
		ConfigLoader.config = new Config();
		originalStartYear = Timestep.getStartYear();
		originalEndYear = Timestep.getEndtYear();
		originalCurrentYear = Timestep.getCurrentYear();
		Timestep.setStartYear(2020);
		Timestep.setEndtYear(2100);
	}

	@AfterEach
	void restoreSimulationYears() {
		ConfigLoader.config = originalConfig;
		Timestep.setStartYear(originalStartYear);
		Timestep.setEndtYear(originalEndYear);
		Timestep.setCurrentYear(originalCurrentYear);
	}

	@Test
	void callsLlmAtFirstDecisionYearAndAccumulatesValidPolicyChange() {
		FakeLlmClient client = new FakeLlmClient(validResponse(2.0));
		LlmInstitutionRuntime institute = institute(client, "biodiversity_land_subsidy");
		Timestep.setCurrentYear(2021);

		institute.preparePrompt();
		institute.connectLlm();

		LlmPolicyState policy = institute.policies().get("biodiversity_land_subsidy");
		assertEquals(1, client.callCount());
		assertEquals(2.0, policy.getValue());
		assertEquals(2.0, policy.getAccumulatedValue());
		assertEquals(List.of(2.0), policy.decisionHistory());
		assertEquals(List.of(2.0), policy.effectiveHistory());
	}

	@Test
	void doesNotCallLlmOutsideDecisionIntervalAndCarriesRecordedAbsoluteValueForward() {
		FakeLlmClient client = new FakeLlmClient(validResponse(3.0));
		LlmInstitutionRuntime institute = institute(client, "biodiversity_land_subsidy");

		Timestep.setCurrentYear(2021);
		institute.preparePrompt();
		institute.connectLlm();

		Timestep.setCurrentYear(2022);
		institute.preparePrompt();
		institute.connectLlm();

		LlmPolicyState policy = institute.policies().get("biodiversity_land_subsidy");
		assertEquals(1, client.callCount());
		assertEquals(0.0, policy.getValue());
		assertEquals(3.0, policy.getAccumulatedValue());
		assertEquals(List.of(3.0), policy.decisionHistory());
		assertEquals(List.of(3.0, 3.0), policy.effectiveHistory());
	}

	@Test
	void retriesMalformedResponseAndUsesSecondValidResponse() {
		FakeLlmClient client = new FakeLlmClient("not json", validResponse(-1.0));
		LlmInstitutionRuntime institute = institute(client, "biodiversity_land_subsidy");
		Timestep.setCurrentYear(2021);

		institute.preparePrompt();
		institute.connectLlm();

		LlmPolicyState policy = institute.policies().get("biodiversity_land_subsidy");
		assertEquals(2, client.callCount());
		assertTrue(client.prompts().get(1).contains("AUTOMATIC PARSER ERROR"));
		assertEquals(-1.0, policy.getValue());
		assertEquals(-1.0, policy.getAccumulatedValue());
	}

	@Test
	void retriesClientFailureAndUsesNextValidResponse() {
		FakeLlmClient client = new FakeLlmClient(new IllegalStateException("temporary failure"), validResponse(1.0));
		LlmInstitutionRuntime institute = institute(client, "biodiversity_land_subsidy");
		Timestep.setCurrentYear(2021);

		institute.preparePrompt();
		institute.connectLlm();

		assertEquals(2, client.callCount());
		assertEquals(1.0, institute.policies().get("biodiversity_land_subsidy").getValue());
	}

	@Test
	void fallsBackToZeroChangeAfterFourInvalidResponses() {
		FakeLlmClient client = new FakeLlmClient("bad one", "bad two", "bad three", "bad four");
		LlmInstitutionRuntime institute = institute(client, "biodiversity_land_subsidy");
		Timestep.setCurrentYear(2021);

		institute.preparePrompt();
		institute.connectLlm();

		LlmPolicyState policy = institute.policies().get("biodiversity_land_subsidy");
		assertEquals(4, client.callCount());
		assertEquals(0.0, policy.getValue());
		assertEquals(0.0, policy.getAccumulatedValue());
		assertTrue(policy.decisionHistory().isEmpty());
		assertEquals(List.of(0.0), policy.effectiveHistory());
	}

	@Test
	void treatsResponseWithMissingPolicyAsInvalidAndRetries() {
		FakeLlmClient client = new FakeLlmClient(
				"{\"reasoning\":\"x\",\"policy_decisions\":{\"first_policy\":1}}",
				"{\"reasoning\":\"x\",\"policy_decisions\":{\"first_policy\":1,\"second_policy\":2}}");
		LlmInstitutionRuntime institute = institute(client, "first_policy", "second_policy");
		Timestep.setCurrentYear(2021);

		institute.preparePrompt();
		institute.connectLlm();

		assertEquals(2, client.callCount());
		assertEquals(1.0, institute.policies().get("first_policy").getValue());
		assertEquals(2.0, institute.policies().get("second_policy").getValue());
	}

	@Test
	void parserNormalizesPolicyNamesAndAcceptsNumericStrings() {
		Map<String, Double> decisions = LlmPolicyParser.extractPolicyDecisionsOrNull(
				"{\"reasoning\":\"x\",\"policy_decisions\":{\"Biodiversity Land Subsidy\":\"2.5\"}}");

		assertEquals(Map.of("biodiversity_land_subsidy", 2.5), decisions);
	}

	@Test
	void writesThroughInjectedOutputPort() {
		FakeLlmClient client = new FakeLlmClient(validResponse(2.0));
		AtomicReference<LlmOutputSnapshot> written = new AtomicReference<>();
		ParadigmRuntime paradigm = new ParadigmRuntime("EM");
		LlmInstitutionRuntime institute = new LlmInstitutionRuntime("environment", paradigm, () -> client,
				written::set, 4, 2020, 2100, 4, "Test policy prompt",
				Map.of("biodiversity_land_subsidy",
						new LlmPolicyState("biodiversity_land_subsidy", paradigm)), Map.of());
		Timestep.setCurrentYear(2021);

		institute.preparePrompt();
		institute.connectLlm();
		institute.applyPolicies();

		assertEquals(2.0, written.get().effectiveValues().get("biodiversity_land_subsidy"));
		assertEquals("EM", written.get().scopeName());
	}

	@Test
	void globalSampleCountSelectsOneVectorAndDoesNotRepeatAuditBetweenDecisionYears() {
		ConfigLoader.config.llm_decision_samples = 10;
		AtomicInteger calls = new AtomicInteger();
		AtomicReference<LlmOutputSnapshot> written = new AtomicReference<>();
		ParadigmRuntime paradigm = new ParadigmRuntime("EM");
		LlmInstitutionRuntime institute = new LlmInstitutionRuntime("environment", paradigm,
				() -> prompt -> validResponse(calls.incrementAndGet() <= 7 ? 2.0 : 3.0), written::set,
				4, 2020, 2100, 1, "Test policy prompt",
				Map.of("biodiversity_land_subsidy", new LlmPolicyState("biodiversity_land_subsidy", paradigm)), Map.of());
		Timestep.setCurrentYear(2021);
		institute.preparePrompt();
		institute.connectLlm();
		institute.applyPolicies();
		assertEquals(10, calls.get());
		assertEquals(2.0, written.get().effectiveValues().get("biodiversity_land_subsidy"));
		assertEquals(7, written.get().voteReport().candidates().get(0).votes());
		Timestep.setCurrentYear(2022);
		institute.preparePrompt();
		institute.connectLlm();
		institute.applyPolicies();
		assertEquals(10, calls.get());
		assertEquals(2.0, written.get().effectiveValues().get("biodiversity_land_subsidy"));
		org.junit.jupiter.api.Assertions.assertNull(written.get().voteReport());
	}

	@Test
	void unexpectedCollectionFailureStopsPolicyApplication() {
		var previous = new LinkedHashMap<>(ParadigmRuntimeSet.paradigms);
		try (var runtimeSet = new ParadigmRuntimeSet()) {
			runtimeSet.setup(new de.cesr.crafty.institution.model.InstitutionConfiguration(1, Map.of(), Map.of()));
			ParadigmRuntime paradigm = new ParadigmRuntime("EM");
			AtomicInteger writes = new AtomicInteger();
			LlmInstitutionRuntime institute = new LlmInstitutionRuntime("environment", paradigm,
					() -> prompt -> { throw new AssertionError("unexpected worker failure"); }, snapshot -> writes.incrementAndGet(),
					4, 2020, 2100, 1, "prompt",
					Map.of("biodiversity_land_subsidy", new LlmPolicyState("biodiversity_land_subsidy", paradigm)), Map.of());
			paradigm.getInstitutes().put("environment", institute);
			ParadigmRuntimeSet.paradigms.put("EM", paradigm);
			Timestep.setCurrentYear(2021);
			org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, runtimeSet::step);
			assertEquals(0, writes.get());
		} finally {
			ParadigmRuntimeSet.paradigms.clear();
			ParadigmRuntimeSet.paradigms.putAll(previous);
		}
	}

	@Test
	void negotiatedDecisionReplacesInitialChangeBeforeOnePolicyApplication() {
		FakeLlmClient client = new FakeLlmClient(validResponse(2.0), validResponse(-1.0));
		AtomicInteger writes = new AtomicInteger();
		AtomicReference<LlmOutputSnapshot> output = new AtomicReference<>();
		ParadigmRuntime paradigm = new ParadigmRuntime("EM");
		LlmInstitutionRuntime institute = new LlmInstitutionRuntime("environment", paradigm, () -> client,
				snapshot -> { writes.incrementAndGet(); output.set(snapshot); }, 4, 2020, 2100, 1,
				"Test policy prompt", Map.of("biodiversity_land_subsidy",
						new LlmPolicyState("biodiversity_land_subsidy", paradigm)), Map.of());
		Timestep.setCurrentYear(2021);
		institute.preparePrompt();
		institute.connectLlm();
		assertEquals(0, writes.get());
		new NegotiationManager(new CommunicationConfig(true, 1, true, true, 0, List.of()))
				.run(2021, List.of(institute), null);
		assertEquals(-1.0, institute.policies().get("biodiversity_land_subsidy").getValue());
		assertEquals(-1.0, institute.policies().get("biodiversity_land_subsidy").getAccumulatedValue());
		institute.applyPolicies();
		assertEquals(1, writes.get());
		assertEquals(-1.0, output.get().effectiveValues().get("biodiversity_land_subsidy"));
		assertEquals(List.of(-1.0), institute.policies().get("biodiversity_land_subsidy").decisionHistory());
	}

	@Test
	void communicationRejectsOutOfRangeIndependentVectorBeforeApplication() {
		FakeLlmClient client = new FakeLlmClient(validResponse(7.0), validResponse(0.0));
		LlmInstitutionRuntime institute = institute(client, "biodiversity_land_subsidy");
		Timestep.setCurrentYear(2021);
		institute.preparePrompt();
		institute.connectLlm();
		var result = new NegotiationManager(new CommunicationConfig(true, 1, true, true, 0, List.of()))
				.run(2021, List.of(institute), null);
		assertTrue(result.decisions().get(0).fallback());
		assertEquals(0.0, institute.policies().get("biodiversity_land_subsidy").getAccumulatedValue());
	}

	@Test
	void failedIndependentCallCanRecoverDuringNegotiation() {
		FakeLlmClient client = new FakeLlmClient("bad", "bad", "bad", "bad", validResponse(1.0));
		LlmInstitutionRuntime institute = institute(client, "biodiversity_land_subsidy");
		Timestep.setCurrentYear(2021);
		institute.preparePrompt();
		institute.connectLlm();
		assertTrue(institute.decisionDue());
		assertTrue(institute.policies().get("biodiversity_land_subsidy").decisionHistory().isEmpty());
		var result = new NegotiationManager(new CommunicationConfig(true, 1, true, true, 0, List.of()))
				.run(2021, List.of(institute), null);
		assertTrue(result.decisions().get(0).fallback());
		assertEquals(1.0, institute.policies().get("biodiversity_land_subsidy").getAccumulatedValue());
		assertEquals(List.of(1.0), institute.policies().get("biodiversity_land_subsidy").decisionHistory());
	}

	@Test
	void schedulerAppliesOnlyAfterNegotiation(@TempDir Path directory) throws Exception {
		var previous = new LinkedHashMap<>(ParadigmRuntimeSet.paradigms);
		var communication = new CommunicationConfig(true, 1, true, true, 0, List.of());
		ConfigLoader.config.output_folder_name = directory.toString();
		try (var runtimeSet = new ParadigmRuntimeSet()) {
			runtimeSet.setup(new de.cesr.crafty.institution.model.InstitutionConfiguration(
					1, Map.of(), Map.of(), communication));
			FakeLlmClient client = new FakeLlmClient(validResponse(2.0), validResponse(-1.0));
			AtomicInteger writes = new AtomicInteger();
			AtomicReference<LlmOutputSnapshot> output = new AtomicReference<>();
			ParadigmRuntime paradigm = new ParadigmRuntime("EM");
			LlmInstitutionRuntime institute = new LlmInstitutionRuntime("environment", paradigm, () -> client,
					snapshot -> { writes.incrementAndGet(); output.set(snapshot); }, 4, 2020, 2100, 1,
					"Test policy prompt", Map.of("biodiversity_land_subsidy",
							new LlmPolicyState("biodiversity_land_subsidy", paradigm)), Map.of());
			paradigm.getInstitutes().put("environment", institute);
			ParadigmRuntimeSet.paradigms.put("EM", paradigm);
			Timestep.setCurrentYear(2021);
			runtimeSet.step();
			assertEquals(1, writes.get());
			assertEquals(-1.0, output.get().effectiveValues().get("biodiversity_land_subsidy"));
			assertTrue(java.nio.file.Files.exists(directory.resolve("LLM_outputs/communication/2021/negotiation.json")));
			var transcript = new com.fasterxml.jackson.databind.ObjectMapper().readTree(directory.resolve(
					"LLM_outputs/communication/2021/environment/exchanges.json").toFile());
			String shared = transcript.get("institutionRole").asText()
					+ transcript.get("sharedDecisionContext").asText();
			assertEquals(client.prompts().get(0), shared);
			assertEquals(client.prompts().get(1), shared
					+ transcript.get("rounds").get(1).get("conversationInput").asText());
			assertFalse(transcript.get("rounds").get(1).has("llmAudit"));
		} finally {
			ParadigmRuntimeSet.paradigms.clear();
			ParadigmRuntimeSet.paradigms.putAll(previous);
		}
	}

	private static LlmInstitutionRuntime institute(LlmClient client, String... policyNames) {
		ParadigmRuntime paradigm = new ParadigmRuntime("EM");
		Map<String, LlmPolicyState> policies = new LinkedHashMap<>();
		for (String policyName : policyNames) {
			policies.put(policyName, new LlmPolicyState(policyName, paradigm));
		}
		return new LlmInstitutionRuntime("environment", paradigm, () -> client, LlmOutputWriter.noOp(), 4, 2020,
				2100, 4, "Test policy prompt", policies, Map.of());
	}

	private static String validResponse(double decision) {
		return "{\"reasoning\":\"test\",\"policy_decisions\":{\"biodiversity_land_subsidy\":" + decision
				+ "}}";
	}

	private static final class FakeLlmClient implements LlmClient {
		private final Queue<Object> responses = new ArrayDeque<>();
		private final List<String> prompts = new ArrayList<>();

		private FakeLlmClient(Object... responses) {
			this.responses.addAll(List.of(responses));
		}

		@Override
		public String askLLM(String prompt) {
			prompts.add(prompt);
			Object response = responses.remove();
			if (response instanceof RuntimeException failure) {
				throw failure;
			}
			return (String) response;
		}

		private int callCount() {
			return prompts.size();
		}

		private List<String> prompts() {
			return prompts;
		}
	}
}
