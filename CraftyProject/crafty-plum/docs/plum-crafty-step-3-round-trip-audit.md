# PLUM–CRAFTY coupling: 2020 round-trip audit before inverse changes

## Data checked

This audit uses the CRAFTY run `Default_Run_Output_2026_10_08_16_31` under `LandSyMM/crafty_data/output/ssp126`, its `plum/` diagnostics, the 2020 PLUM calibration output in `LandSyMM/plum-calibration-outputs`, and `PLUM_output/tmp/crafty/2020/production.csv` and `wood.csv` returned by the coupling. The measurements below were made **before** the zero-observation inverse change; they are a snapshot of those files, not a prediction for a new run.

The current inverse is a nonnegative regularized fit. It receives the same country-specific como-to-service matrix used in the forward mapping and the scaled CRAFTY service supply. Its prior and baseline terms allow a reconstructed como to remain positive even when one observed service supply is zero.

## Baseline como reconstruction

| Comparison against 2020 PLUM calibration | Rows | PLUM total | Returned total | Sum of absolute row differences |
| --- | ---: | ---: | ---: | ---: |
| Crop como production | 392 | 1545.7559 | 1543.0144 | 2.8351 |
| Wood production plus net imports | 28 | 522.2946 | 522.2272 | 0.0674 |

The largest crop como difference is approximately 0.2844 for Hungary `oilcropsOther`. Of 91 crop como rows with zero PLUM baseline production, 19 have positive returned production. The existing inverse therefore already permits a previously zero como to appear; a permanent baseline-zero mask would change that behavior.

## Service reconstruction

For each country and service, this audit multiplied the returned como quantities by the **same baseline matrix weights** and compared the result with `ScaledInitialSupply` in `baselineServiceCalibration.csv`.

| Scaled CRAFTY service supply | Country/service rows | Sum of absolute residuals |
| --- | ---: | ---: |
| Zero | 112 | 36.8613 |
| Positive | 224 | 0.5658 |
| **All** | **336** | **37.4272** |

Approximately 98.5% of the total absolute service residual is in rows with zero scaled CRAFTY supply. For example, Hungary `BioenergyG1` has observed scaled supply `0`, but the returned comos reproject to about `4.7169` BioenergyG1 units. These zeros need an explicit interpretation before changing the inverse objective: a strict zero constraint can conflict with the PLUM baseline and with other services that share the same comos.

In this run `C3pulses` is **not** zero everywhere. Seven countries have active country factors and 21 have pooled same-service fallback factors. Positive PLUM pulses quantities occur in many countries. Multiplying all C3pulses-related como output by zero would remove legitimate baseline supply.

## Decision for inverse design

Do not force a como to remain zero solely because its PLUM baseline quantity was zero: a zero como may emerge later. Keep the country-specific matrix and the fixed allocation shares. A zero scaled CRAFTY service supply is treated as **missing service evidence**, not a production constraint. The inverse estimator now fits positive service observations only and lets its prior/baseline terms determine production where the service signal is absent. A new run should be compared with both tables above, reporting positive-service residuals separately from quantities imputed for zero-service rows.
