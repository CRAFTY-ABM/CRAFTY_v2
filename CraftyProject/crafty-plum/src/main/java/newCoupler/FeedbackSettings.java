package newCoupler;

import java.nio.file.Path;

/** Reference trajectories and calibration thresholds for CRAFTY feedback. */
record FeedbackSettings(Mode mode, Path plumReferenceFile, Path craftyReferenceFile,
		ServiceFactorCalibration.Thresholds thresholds) {
	enum Mode { FIXED_BASELINE, DYNAMIC }

	static FeedbackSettings defaults() {
		return new FeedbackSettings(Mode.FIXED_BASELINE, null, null,
				new ServiceFactorCalibration.Thresholds(1e-8, 1e-8, 1e-6, 1e6));
	}

}
