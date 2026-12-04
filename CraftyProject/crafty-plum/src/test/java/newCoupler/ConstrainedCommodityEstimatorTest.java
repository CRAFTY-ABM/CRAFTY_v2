package newCoupler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class ConstrainedCommodityEstimatorTest {
	private static final Map<String, Map<String, Double>> MATRIX = Map.of(
			"C3cereals", Map.of("wheat", 1.0),
			"C3pulses", Map.of("pulses", 1.0));

	@Test
	void zeroServiceSupplyDoesNotErasePositivePlumPrior() {
		Map<String, Double> prior = Map.of("wheat", 10.0, "pulses", 5.0);
		Map<String, Double> solved = ConstrainedCommodityEstimator.solveCountry(MATRIX,
				Map.of("C3cereals", 10.0, "C3pulses", 0.0), prior, prior,
				10.0, 5.0, 4000, 1e-8);
		assertEquals(10.0, solved.get("wheat"), 1e-9);
		assertEquals(5.0, solved.get("pulses"), 1e-9);
	}

	@Test
	void zeroBaselineComoMayEmergeWithPositiveServiceEvidence() {
		Map<String, Double> prior = Map.of("wheat", 10.0, "pulses", 0.0);
		Map<String, Double> solved = ConstrainedCommodityEstimator.solveCountry(MATRIX,
				Map.of("C3cereals", 10.0, "C3pulses", 4.0), prior, prior,
				10.0, 5.0, 4000, 1e-8);
		assertTrue(solved.get("pulses") > 0.0);
	}

	@Test
	void allZeroServiceSuppliesRetainPrior() {
		Map<String, Double> prior = Map.of("wheat", 10.0, "pulses", 5.0);
		Map<String, Double> solved = ConstrainedCommodityEstimator.solveCountry(MATRIX,
				Map.of("C3cereals", 0.0, "C3pulses", 0.0), prior, prior,
				10.0, 5.0, 4000, 1e-8);
		assertEquals(prior, solved);
	}

	@Test
	void clampedAnchoredZeroIsIncludedAsServiceEvidence() {
		Map<String, Double> prior = Map.of("wheat", 10.0, "pulses", 5.0);
		Map<String, Double> solved = ConstrainedCommodityEstimator.solveCountry(MATRIX,
				Map.of("C3cereals", 10.0, "C3pulses", 0.0), prior, prior,
				Set.of("C3pulses"), 10.0, 5.0, 4000, 1e-8);
		assertTrue(solved.get("pulses") < 5.0);
	}

	@Test
	void rejectsPositiveServiceWithoutComoMapping() {
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> ConstrainedCommodityEstimator.solveCountry(MATRIX,
						Map.of("Unknown", 1.0), Map.of(), Map.of(), 10.0, 5.0, 4000, 1e-8));
		assertTrue(error.getMessage().contains("Unknown"));
	}
}
