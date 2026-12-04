package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import org.junit.jupiter.api.Test;

class InputServiceDemandCalibrationTest {
	@Test
	void scalesPositiveDemandTrajectoryToInitialSupply() {
		var result = InputServiceDemandCalibration.calculate(Map.of(2020, 100.0, 2021, 110.0), 2020, 500.0);
		assertEquals("PROPORTIONAL", result.method());
		assertEquals(5.0, result.scaleFactor());
		assertEquals(500.0, result.demands().get(2020));
		assertEquals(550.0, result.demands().get(2021));
	}

	@Test
	void zeroInitialSupplyKeepsOnlyChangeFromInputBaseline() {
		var result = InputServiceDemandCalibration.calculate(Map.of(2020, 100.0, 2021, 110.0), 2020, 0.0);
		assertEquals("ADDITIVE_ZERO_BASELINE", result.method());
		assertEquals(0.0, result.demands().get(2020));
		assertEquals(10.0, result.demands().get(2021));
	}
}
