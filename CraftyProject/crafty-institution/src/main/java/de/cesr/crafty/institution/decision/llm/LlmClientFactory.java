package de.cesr.crafty.institution.decision.llm;

import de.cesr.crafty.core.cli.ConfigLoader;

public final class LlmClientFactory {

	private LlmClientFactory() {
		// Utility class
	}

	public static LlmClient createFromConfig() {
		if (ConfigLoader.config == null) {
			throw new IllegalStateException("ConfigLoader.config is null. Cannot create LLM client.");
		}

		String provider = readProvider();
		String modelName = ConfigLoader.config.llm_model_name;

		if (provider == null || provider.isBlank()) {
			provider = guessProviderFromModelName(modelName);
		}

		switch (provider.trim().toLowerCase()) {
		case "openai":
		case "gpt":
			return new GptLlmClient();

		case "gemini":
		case "google":
			return new GeminiLlmClient();

		case "via_kit":
		case "kit":
		case "kit-toolbox":
			return new KitLlmClient();

		case "kit_litellm":
		case "litellm":
			return KitLlmClient.forLiteLlm();

		default:
			throw new IllegalArgumentException(
					"Unsupported LLM provider: " + provider
							+ ". Supported values are: openai, gpt, gemini, google, via_KIT, kit, kit_litellm, litellm.");
		}
	}

	private static String readProvider() {
		try {
			String provider = ConfigLoader.config.llm_provider;

			if (provider == null || provider.isBlank()) {
				return null;
			}

			return provider;
		} catch (Exception e) {
			return null;
		}
	}

	private static String guessProviderFromModelName(String modelName) {
		if (modelName == null || modelName.isBlank()) {
			throw new IllegalArgumentException("llm_model_name is missing.");
		}

		String lower = modelName.trim().toLowerCase();

		if (lower.startsWith("gemini")) {
			return "gemini";
		}

		if (lower.startsWith("gpt") || lower.startsWith("o")) {
			return "openai";
		}

		if (lower.startsWith("azure.") || lower.startsWith("kit.")) {
			return "via_kit";
		}

		throw new IllegalArgumentException("Cannot guess LLM provider from model name: " + modelName
				+ ". Please add llm_provider: \"openai\", \"gemini\", or \"via_KIT\" to the YAML config.");
	}
}
