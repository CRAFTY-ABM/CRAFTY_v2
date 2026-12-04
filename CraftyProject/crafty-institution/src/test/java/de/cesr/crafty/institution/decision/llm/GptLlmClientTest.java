package de.cesr.crafty.institution.decision.llm;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import de.cesr.crafty.core.cli.Config;

class GptLlmClientTest {
	@Test
	void defaultsOmitSamplingAndReasoningParameters() {
		var params = GptLlmClient.requestParams("test", new Config());
		assertTrue(params.temperature().isEmpty());
		assertTrue(params.reasoning().isEmpty());
	}

	@Test
	void sendsExplicitTemperatureAndReasoningEffort() {
		Config config = new Config();
		config.llm_model_name = "gpt-5.4-nano";
		config.llm_reasoning_effort = "none";
		for (double temperature : new double[] {0, 0.5, 1, 2}) {
			config.llm_temperature = temperature;
			var params = GptLlmClient.requestParams("test", config);
			assertEquals(temperature, params.temperature().orElseThrow());
			assertEquals("none", params.reasoning().orElseThrow().effort().orElseThrow().toString());
		}
	}

	@Test
	void rejectsInvalidTemperaturesAndConflictingReasoning() {
		Config config = new Config();
		for (double value : new double[] {-0.1, 2.1, Double.NaN, Double.POSITIVE_INFINITY}) {
			config.llm_temperature = value;
			assertThrows(IllegalArgumentException.class, () -> GptLlmClient.requestParams("test", config));
		}
		config.llm_model_name = "gpt-5.4-nano";
		config.llm_temperature = 0.0;
		config.llm_reasoning_effort = "high";
		assertThrows(IllegalArgumentException.class, () -> GptLlmClient.requestParams("test", config));
		config.llm_temperature = null;
		assertTrue(GptLlmClient.requestParams("test", config).temperature().isEmpty());
	}
}
