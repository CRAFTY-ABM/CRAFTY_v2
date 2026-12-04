package de.cesr.crafty.institution.decision.llm.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.cesr.crafty.core.updaters.Timestep;
import de.cesr.crafty.core.utils.non_java_code_controller.External_variables_Manager_manager;
import de.cesr.crafty.institution.model.CraftyElementRef;
import de.cesr.crafty.institution.model.EffectType;
import de.cesr.crafty.institution.model.NormalizationType;
import de.cesr.crafty.institution.model.TargetDefinition;

class LlmExternalTargetBaselineTest {
	@Test
	void externalTargetRecoversAfterSetupWithoutAnnualValues() {
		Map<String, Double> values = External_variables_Manager_manager.getExternal_variables();
		Map<String, Double> previousValues = Map.copyOf(values);
		int previousYear = Timestep.getCurrentYear();
		try {
			values.clear();
			LlmTargetState target = new LlmTargetState(new TargetDefinition("external", "external",
					List.of(new CraftyElementRef(EffectType.EXTERNAL, "signal", 1)),
					NormalizationType.BASELINE_RATIO, Map.of()));
			target.setParadigm(new ParadigmRuntime("EM"));
			target.initializeObservationBaselines();
			assertTrue(Double.isNaN(target.getBaselineValue(false)));

			Timestep.setCurrentYear(2021);
			target.prepareModelOutput();
			assertTrue(Double.isNaN(target.getAnnualValue()));

			values.put("signal", 2.0);
			Timestep.setCurrentYear(2022);
			target.prepareModelOutput();
			assertEquals(2.0, target.getBaselineValue(false));
			assertEquals(1.0, target.getAnnualValue());

			values.put("signal", 3.0);
			Timestep.setCurrentYear(2023);
			target.prepareModelOutput();
			assertEquals(1.5, target.getAnnualValue());
		} finally {
			values.clear();
			values.putAll(previousValues);
			Timestep.setCurrentYear(previousYear);
		}
	}
}
