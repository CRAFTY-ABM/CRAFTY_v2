package de.cesr.crafty.institution.decision.llm;

import java.util.Map;

public record LlmOutputSnapshot(String institutionName, String scopeName, int year, String prompt, String rawOutput,
		Map<String, Double> decisions, Map<String, Double> effectiveValues, LlmVoteReport voteReport,
		boolean negotiated) {
	public LlmOutputSnapshot(String institutionName, String scopeName, int year, String prompt, String rawOutput,
			Map<String, Double> decisions, Map<String, Double> effectiveValues, LlmVoteReport voteReport) {
		this(institutionName, scopeName, year, prompt, rawOutput, decisions, effectiveValues, voteReport, false);
	}
	public LlmOutputSnapshot(String institutionName, String scopeName, int year, String prompt, String rawOutput,
			Map<String, Double> decisions, Map<String, Double> effectiveValues) {
		this(institutionName, scopeName, year, prompt, rawOutput, decisions, effectiveValues, null, false);
	}
	public LlmOutputSnapshot {
		prompt = prompt == null ? "" : prompt;
		rawOutput = rawOutput == null ? "" : rawOutput;
		decisions = Map.copyOf(decisions);
		effectiveValues = Map.copyOf(effectiveValues);
	}
}
