package newCoupler;

/** PLUM-equivalent service quantity from CRAFTY deviation against an independent reference. */
final class AnchoredServiceFeedback {
	record Result(double craftyDeviation, double plumEquivalent, boolean clamped) {}

	private AnchoredServiceFeedback() {}

	static Result calculate(int year, String country, String service,
			ServiceReferenceTrajectories.Point reference, double actualCrafty,
			ServiceFactorCalibration.Entry factor) {
		if (!Double.isFinite(actualCrafty) || actualCrafty < 0) {
			throw new IllegalArgumentException("Invalid coupled CRAFTY supply for " + country + "/" + service
					+ " in " + year + ": " + actualCrafty);
		}
		double deviation = actualCrafty - reference.craftySupply();
		if (!factor.available()) {
			if (Math.abs(deviation) > 1e-12 * Math.max(1.0, reference.craftySupply())) {
				throw new IllegalStateException("No calibrated CRAFTY/PLUM factor for active feedback "
						+ country + "/" + service + " in " + year + "; CRAFTY deviation=" + deviation);
			}
			return new Result(deviation, reference.plumQuantity(), false);
		}
		double unbounded = reference.plumQuantity() + deviation / factor.selectedFactor();
		if (!Double.isFinite(unbounded)) {
			throw new IllegalStateException("Non-finite anchored feedback for " + country + "/" + service
					+ " in " + year);
		}
		return new Result(deviation, Math.max(0, unbounded), unbounded < 0);
	}
}
