package de.cesr.crafty.institution.runtime;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToDoubleFunction;

import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.institution.model.CraftyElementRef;
import de.cesr.crafty.institution.model.EffectType;
import de.cesr.crafty.institution.model.PolicyDefinition;
import de.cesr.crafty.institution.model.SpatialScope;

public final class PolicyEffectApplier {
	public static final double CAPITAL_PERCENT_SCALE = 0.01;
	private final CellScopeResolver scopeResolver;

	public PolicyEffectApplier(CellScopeResolver scopeResolver) {
		this.scopeResolver = Objects.requireNonNull(scopeResolver, "scopeResolver");
	}

	public PolicyApplicationResult apply(PolicyDefinition policy, double policyValue, SpatialScope scope) {
		return apply(policy.effects(), ignored -> policyValue, scope);
	}

	public PolicyApplicationResult apply(PolicyDefinition policy, double policyValue, SpatialScope scope,
			double institutionStrength) {
		return apply(policy.effects(), ignored -> policyValue, scope, institutionStrength);
	}

	public PolicyApplicationResult apply(List<CraftyElementRef> effects, ToDoubleFunction<Cell> policyValueProvider,
			SpatialScope scope) {
		return apply(effects, policyValueProvider, scope, 1.0);
	}

	public PolicyApplicationResult apply(List<CraftyElementRef> effects, ToDoubleFunction<Cell> policyValueProvider,
			SpatialScope scope, double institutionStrength) {
		if (!Double.isFinite(institutionStrength) || institutionStrength < 0) {
			throw new IllegalArgumentException("Institution strength must be finite and non-negative");
		}
		// Shared by all institutions and decision engines. Standalone use retains the default.
		double multiplier = (ConfigLoader.config == null ? 1.0 : ConfigLoader.config.institutionPolicyMultiplier())
				* institutionStrength;
		if (!Double.isFinite(multiplier)) {
			throw new IllegalArgumentException("Combined institution policy multiplier must be finite");
		}
		List<Cell> cells = new ArrayList<>(scopeResolver.resolve(scope));
		Map<EffectType, Long> counts = new EnumMap<>(EffectType.class);
		long applications = 0;
		for (CraftyElementRef effect : effects) {
			if (effect.type() == EffectType.EXTERNAL || effect.type() == EffectType.SERVICE_GAP) {
				throw new IllegalArgumentException(
						"Policy effect '" + effect.name() + "' of type " + effect.type()
								+ " is not cell-level and cannot be applied");
			}
			for (Cell cell : cells) {
				double policyValue = policyValueProvider.applyAsDouble(cell);
				if (!Double.isFinite(policyValue)) {
					throw new IllegalArgumentException("Policy value must be finite");
				}
				double adjustment = policyValue * effect.weight() * multiplier;
				if (!Double.isFinite(adjustment)) {
					throw new IllegalArgumentException("Scaled policy adjustment must be finite");
				}
				if (adjustment == 0 || !appliesToCell(effect, cell)) {
					continue;
				}
				switch (effect.type()) {
				case AFT -> cell.getLandTax().merge(effect.name(), adjustment, Double::sum);
				case SERVICE -> cell.getServicesTax().merge(effect.name(), adjustment, Double::sum);
				case SERVICE_GAP -> throw new IllegalStateException("Service gap effect should have been rejected");
				case CAPITAL -> cell.getCapitalsAdjusment().merge(capitalName(effect.name()),
						adjustment * CAPITAL_PERCENT_SCALE, Double::sum);
				case EXTERNAL -> throw new IllegalStateException("External effect should have been rejected");
				}
				applications++;
				counts.merge(effect.type(), 1L, Long::sum);
			}
		}
		return new PolicyApplicationResult(cells.size(), applications, counts);
	}

	private static boolean appliesToCell(CraftyElementRef effect, Cell cell) {
		return switch (effect.type()) {
		// Competition looks up each candidate AFT's subsidy on the contested cell.
		// Populate it throughout the scope, including cells with another owner or no owner.
		case AFT -> true;
		case SERVICE -> true;
		case SERVICE_GAP -> false;
		case CAPITAL -> cell.getOwner() != null && capitalAft(effect.name()).equals(cell.getOwnerName());
		case EXTERNAL -> false;
		};
	}

	private static String capitalAft(String value) {
		return capitalParts(value)[0];
	}

	private static String capitalName(String value) {
		return capitalParts(value)[1];
	}

	private static String[] capitalParts(String value) {
		String[] parts = value.split(":", -1);
		if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
			throw new IllegalArgumentException("Capital effect must use AFT:capital format: " + value);
		}
		return parts;
	}
}
