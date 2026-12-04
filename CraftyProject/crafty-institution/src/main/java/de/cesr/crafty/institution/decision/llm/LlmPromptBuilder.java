package de.cesr.crafty.institution.decision.llm;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import de.cesr.crafty.institution.decision.llm.runtime.LlmPolicyState;
import de.cesr.crafty.institution.decision.llm.runtime.LlmTargetState;
import de.cesr.crafty.institution.model.NormalizationType;
import de.cesr.crafty.institution.model.EffectType;

/** Builds the structured LLM prompt from common-backed runtime state. */
public final class LlmPromptBuilder {
	public String build(String basePrompt, Map<String, LlmPolicyState> policies,
			Map<String, LlmTargetState> targets, int timeLag,
			int institutionStartYear, int simulationStartYear) {
		return (basePrompt == null ? "" : basePrompt) + "\n" + formatNotice(policies.keySet()) + "\n"
				+ observationSummary("EU_GLOBAL", targets, false)
				+ "\n" + observationSummary("REGIONAL", targets, true) + "\n" + measurementNotice(targets)
				+ "\n" + policyHistory(policies, timeLag, institutionStartYear);
	}

	private static String measurementNotice(Map<String, LlmTargetState> targets) {
		StringBuilder out = new StringBuilder("Target measurement interpretation:\n");
		out.append("The policy objective is defined by the base prompt; do not infer it from the numeric value.\n");
		boolean hasBaselineRatio = targets.values().stream()
				.anyMatch(target -> target.getNormalization() == NormalizationType.BASELINE_RATIO);
		boolean hasRaw = targets.values().stream().anyMatch(target -> target.getNormalization() == NormalizationType.RAW);
		boolean hasServiceGap = targets.values().stream()
				.anyMatch(target -> target.getObservationType() == EffectType.SERVICE_GAP);
		if (hasBaselineRatio && !hasRaw) {
			out.append("For BASELINE_RATIO observations, 100 means equal to the baseline value; values above 100 increased and values below 100 decreased relative to baseline. ");
			out.append("A value of 100 is not target attainment.\n");
		} else if (hasRaw && !hasBaselineRatio) {
			out.append("For RAW observations, values are native measurements; ");
			out.append("Compare values with the objective in the base prompt.\n");
		} else {
			out.append("Targets use more than one normalization mode; use the normalization field shown for each target.\n");
		}
		if (hasServiceGap) {
			out.append("For ServiceGap targets, RAW value = weighted supply minus demand: negative means shortage, zero means balance, and positive means surplus. ");
			out.append("For a maintenance objective, aim near zero: a material shortage may justify increasing a policy that raises supply; a material surplus may justify reducing it. ");
			out.append("Small deviations near zero can justify no policy change. Consider policy delays and other targets before changing a policy.\n");
		}
		out.append(hasServiceGap
				? "If only one observation is available, do not infer a trend from it; a ServiceGap of zero still means current balance.\n"
				: "If only one observation is available, do not infer a trend or target attainment from it.\n");
		out.append("Decision procedure (automatically generated): evaluate target level and recent movement, consider the policy objective and trade-offs in the base prompt, then choose the smallest justified change.\n");
		out.append("direction_since_baseline compares the latest observation with its baseline; recent_trend uses up to the three latest finite observations.\n");
		out.append("Tie-breakers: prefer 0 when evidence is insufficient; prefer the most directly relevant instrument; avoid increasing several instruments for the same target without evidence that one is insufficient; do not use a positive change merely because an indicator equals baseline; use negative changes only when justified by the budget constraint or a clear target conflict");
		if (hasServiceGap) out.append(", including a material surplus for a maintenance objective");
		out.append('.');
		return out.toString();
	}

	private static String observationSummary(String scope, Map<String, LlmTargetState> targets, boolean regional) {
		StringBuilder out = new StringBuilder("Observation summary ( automatically generated; ").append(scope).append("):\n{");
		List<String> names = new ArrayList<>(targets.keySet());
		names.sort(String::compareTo);
		for (int i = 0; i < names.size(); i++) {
			String name = names.get(i);
			LlmTargetState target = Objects.requireNonNull(targets.get(name));
			Map<Integer, Double> history = regional ? target.getHistoryInParadigm() : target.getHistory();
			List<Map.Entry<Integer, Double>> observations = history.entrySet().stream()
					.filter(entry -> entry.getValue() != null && Double.isFinite(entry.getValue()))
					.sorted(Map.Entry.comparingByKey()).toList();
			out.append("\n  \"").append(jsonEscape(name)).append("\": {");
			out.append("\"type\": \"").append(target.getType()).append("\", ");
			out.append("\"normalization\": \"").append(target.getNormalization()).append("\"");
			if (!observations.isEmpty()) {
				Map.Entry<Integer, Double> first = observations.get(0);
				Map.Entry<Integer, Double> latest = observations.get(observations.size() - 1);
				Double previous = observations.size() > 1 ? observations.get(observations.size() - 2).getValue() : null;
				double baseline = target.getNormalization() == NormalizationType.BASELINE_RATIO
					? 1.0 : target.getBaselineValue(regional);
				if (!Double.isFinite(baseline)) baseline = first.getValue();
				out.append(", \"baseline\": ").append(displayValue(baseline, target.getNormalization()));
				out.append(", \"latest_year\": ").append(latest.getKey());
				out.append(", \"latest_value_observed\": ").append(displayValue(latest.getValue(), target.getNormalization()));
				out.append(", \"change_from_baseline\": ")
						.append(displayValue(latest.getValue() - baseline, target.getNormalization()));
				out.append(", \"direction_since_baseline\": \"")
						.append(direction(baseline, latest.getValue())).append('"');
				if (previous == null) {
					out.append(", \"previous\": null, \"change_since_previous\": null, \"recent_trend\": \"insufficient_history\"");
				} else {
					out.append(", \"previous_value_observed\": ").append(displayValue(previous, target.getNormalization()));
					out.append(", \"change_since_previous_value_observed\": ")
							.append(displayValue(latest.getValue() - previous, target.getNormalization()));
					out.append(", \"recent_trend\": \"").append(recentTrend(observations)).append("\"");
				}
			} else {
				out.append(", \"baseline\": null, \"latest_year\": null, \"latest\": null, \"change_from_baseline\": null, \"direction_since_baseline\": \"no_observation\", \"previous\": null, \"change_since_previous\": null, \"recent_trend\": \"no_observation\"");
			}
			out.append(", \"observation_count\": ").append(observations.size()).append('}');
			if (i < names.size() - 1) out.append(',');
		}
		return out.append("\n}").toString();
	}

	private static String direction(double first, double latest) {
		double delta = latest - first;
		if (Math.abs(delta) < 1e-9) return "stable";
		return delta > 0 ? "increasing" : "decreasing";
	}

	private static String recentTrend(List<Map.Entry<Integer, Double>> observations) {
		int start = Math.max(0, observations.size() - 3);
		double meanYear = 0;
		double meanValue = 0;
		for (int i = start; i < observations.size(); i++) {
			meanYear += observations.get(i).getKey();
			meanValue += observations.get(i).getValue();
		}
		int count = observations.size() - start;
		meanYear /= count;
		meanValue /= count;
		double numerator = 0;
		double denominator = 0;
		for (int i = start; i < observations.size(); i++) {
			double yearOffset = observations.get(i).getKey() - meanYear;
			numerator += yearOffset * (observations.get(i).getValue() - meanValue);
			denominator += yearOffset * yearOffset;
		}
		if (denominator == 0) return "insufficient_history";
		double slope = numerator / denominator;
		if (Math.abs(slope) < 1e-9) return "stable";
		return slope > 0 ? "increasing" : "decreasing";
	}

	private static String formatNotice(java.util.Collection<String> keys) {
		return "AUTOMATION NOTICE (Java JSON parser; no human supervision):\n"
				+ "Reply with exactly one valid JSON object. Never return null.\n"
				+ "Required top-level keys: \"reasoning\", \"policy_decisions\".\n"
				+ "Do not use markdown, code fences, extra text, or quoted numeric values.\n"
				+ "Every policy decision must be an integer from -5 to 5.\n"
				+ "\"policy_decisions\" MUST contain EXACTLY these keys: " + keys;
	}

	private static String policyHistory(Map<String, LlmPolicyState> policies, int timeLag, int startYear) {
		StringBuilder out = new StringBuilder("Historical policy decisions (changes, not absolute levels):\n{");
		List<LlmPolicyState> sorted = new ArrayList<>(policies.values());
		sorted.sort(Comparator.comparing(LlmPolicyState::getName));
		for (int i = 0; i < sorted.size(); i++) {
			LlmPolicyState policy = sorted.get(i);
			out.append("\n  \"").append(jsonEscape(policy.getName())).append("\": {")
					.append("\"changes_by_decision_year\": {");
			double cumulative = 0;
			for (int k = 0; k < policy.decisionHistory().size(); k++) {
				if (k > 0) {
					out.append(", ");
				}
				Double value = policy.decisionHistory().get(k);
				out.append("\"").append(startYear + k * timeLag).append("\": ").append(numberOrNull(value));
				if (value != null && Double.isFinite(value)) {
					cumulative += value;
				}
			}
			out.append("}, \"latest_cumulative_change\": ").append(number(cumulative)).append('}');
			if (i < sorted.size() - 1) {
				out.append(',');
			}
		}
		return out.append("\n}\nNegative cumulative subsidy values turn subsidies into taxes and should be avoided.")
				.toString();
	}

	private static String displayValue(double value, NormalizationType normalization) {
		if (!Double.isFinite(value)) return "null";
		return number(normalization == NormalizationType.BASELINE_RATIO ? value * 100 : value);
	}

	private static String numberOrNull(Double value) {
		return value == null || !Double.isFinite(value) ? "null" : number(value);
	}

	private static String number(double value) {
		return String.format(Locale.US, "%.2f", value == -0.0 ? 0.0 : value);
	}

	private static String jsonEscape(String value) {
		if (value == null) {
			return "";
		}
		return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
				.replace("\r", "\\r").replace("\t", "\\t");
	}
}
