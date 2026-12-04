package de.cesr.crafty.institution.decision.llm;

import java.util.stream.Collectors;
import java.util.Locale;
import java.util.Set;

import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.models.Reasoning;
import com.openai.models.ReasoningEffort;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.cli.Config;

public class GptLlmClient implements LlmClient {

	private final OpenAIClient client = OpenAIOkHttpClient.builder().apiKey(ConfigLoader.config.llm_api_key)
			.build();

	@Override
	public String askLLM(String prompt) {

		ResponseCreateParams params = requestParams(prompt, ConfigLoader.config);

		Response response = client.responses().create(params);

		return textOnly(response);
	}

	/** Build without network access; unsupported model options remain API errors. */
	static ResponseCreateParams requestParams(String prompt, Config config) {
		var builder = ResponseCreateParams.builder().model(config.llm_model_name).input(prompt);
		String effort = config.llm_reasoning_effort;
		if (effort != null && !effort.isBlank()) {
			effort = effort.trim().toLowerCase(Locale.ROOT);
			if (!Set.of("none", "minimal", "low", "medium", "high", "xhigh").contains(effort)) {
				throw new IllegalArgumentException("Invalid llm_reasoning_effort: " + effort);
			}
			builder.reasoning(Reasoning.builder().effort(ReasoningEffort.of(effort)).build());
		}
		Double temperature = config.llm_temperature;
		if (temperature != null) {
			if (!Double.isFinite(temperature) || temperature < 0 || temperature > 2) {
				throw new IllegalArgumentException("llm_temperature must be finite and between 0 and 2, or null");
			}
			if (config.llm_model_name.startsWith("gpt-5") && effort != null && !effort.isBlank()
					&& !effort.equals("none")) {
				throw new IllegalArgumentException("GPT-5 reasoning with non-none effort cannot be combined with "
						+ "llm_temperature; set llm_temperature: null");
			}
			builder.temperature(temperature);
		}
		return builder.build();
	}

	private static String textOnly(Response r) {
		return r.output().stream().flatMap(item -> item.message().stream()).flatMap(msg -> msg.content().stream())
				.flatMap(c -> c.outputText().stream()).map(t -> t.text()).collect(Collectors.joining());
	}
}
