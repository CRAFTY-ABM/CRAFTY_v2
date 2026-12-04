package de.cesr.crafty.institution.decision.llm.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.cesr.crafty.core.cli.Config;
import de.cesr.crafty.core.cli.ConfigLoader;
import de.cesr.crafty.core.crafty.Cell;
import de.cesr.crafty.institution.model.CraftyElementRef;
import de.cesr.crafty.institution.model.EffectType;
import de.cesr.crafty.institution.model.PolicyDefinition;
import de.cesr.crafty.institution.model.SpatialScope;

class LlmPolicyStrengthTest {
	@Test
	void scalesDelayedPolicyEffectWithoutChangingRecordedLevel() {
		Config original = ConfigLoader.config;
		try {
			ConfigLoader.config = new Config();
			ConfigLoader.config.institution_policy_multiplier = 0.02;
			ParadigmRuntime paradigm = new ParadigmRuntime("EM");
			Cell cell = new Cell(1, 0);
			cell.setCurrentRegion("north");
			paradigm.getCells().add(cell);
			PolicyDefinition definition = new PolicyDefinition("food", "Food",
					List.of(new CraftyElementRef(EffectType.SERVICE, "Food", 2)), null, null);
			LlmPolicyState policy = new LlmPolicyState(definition, paradigm,
					new SpatialScope(SpatialScope.Type.PARADIGM, "EM"), 0.5);
			policy.replaceAccumulatedValue(10);
			policy.effectiveHistory().add(10.0);

			policy.step();

			assertEquals(0.2, cell.getServicesTax().get("Food"), 1e-12);
			assertEquals(10, policy.getAccumulatedValue());
		} finally {
			ConfigLoader.config = original;
		}
	}
}
