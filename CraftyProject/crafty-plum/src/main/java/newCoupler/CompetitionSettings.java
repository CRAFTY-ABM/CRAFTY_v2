package newCoupler;

/** Settings for the alternative coupled competition signals. */
record CompetitionSettings(double gapSensitivity, SignalMode signalMode) {
	enum SignalMode {
		PRODUCTION_GAP, COUNTRY_PRICE, COUNTRY_PRICE_GAP;

		boolean usesCountryPrices() { return this != PRODUCTION_GAP; }
		boolean usesGap() { return this != COUNTRY_PRICE; }
	}

	CompetitionSettings(double gapSensitivity) {
		this(gapSensitivity, SignalMode.PRODUCTION_GAP);
	}

	CompetitionSettings {
		if (!Double.isFinite(gapSensitivity) || gapSensitivity < 0 || gapSensitivity > 5) {
			throw new IllegalArgumentException("competition gap_sensitivity must be between 0 and 5");
		}
		if (signalMode == null) throw new IllegalArgumentException("competition signal_mode is required");
	}

}
