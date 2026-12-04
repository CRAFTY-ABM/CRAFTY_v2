# Slide: Scaling between PLUM and CRAFTY

## On-slide text

**Title:** Scaling CRAFTY supply to PLUM service quantities

**Core message:** A fixed country–service factor converts units in both directions. Feedback is anchored to a reference, so zero initial CRAFTY supply does not erase PLUM baseline production.

### 1. Calibrate once at the 2020 baseline

For country `c` and mapped service `s`:

`P0` = PLUM baseline commodity production mapped to service `s`  
`S0` = initial raw CRAFTY service supply  
`f = S0 / P0` = CRAFTY supply units per PLUM service unit

Use the local `f` only when both quantities and their ratio pass reliability thresholds. Otherwise use the **median reliable ratio for the same service** from other countries. The selected factor remains fixed during the run.

### 2. Apply the factor in each direction

**PLUM → CRAFTY competition demand:** `D_CRAFTY(t) = f × P_PLUM(t)`

**CRAFTY → PLUM feedback:**  
`P_feedback(t) = max[0, P_ref(t) + (S_actual(t) − S_ref(t)) / f]`

The current `fixed_baseline` mode uses `P_ref(t) = P0` and `S_ref(t) = S0` for every year. `dynamic` mode instead uses independently prepared annual PLUM and CRAFTY reference trajectories.

### Worked example: Austria, BioenergyG1

From the saved 2026-10-27 run: `P0 = 1.8224`, `S0 = 0`, and the same-service donor factor is `f = 0.9012`. With no CRAFTY change, anchored feedback returns **1.8224 PLUM service units**, preserving the mapped baseline. A direct calculation `S_actual / f` would return zero and lose that baseline quantity.

**Suggested visual:** Put the two directional equations around a central `f` arrow. Place the Austria example below as a single row: `P0 1.8224 → S0 0 → donor f 0.9012 → P_feedback 1.8224`.

## Presenter notes

- The factor is a unit conversion, not the competition utility coefficient. Competition separately combines a service price signal with the country demand–supply gap in the default `production_gap` mode.
- `P0` is calculated with the country-specific commodity-to-service matrix. The baseline mapping is based on PLUM calibration data; the factor does not modify land-use cells or AFT productivity to force an initial match.
- Current default reliability thresholds are `P0 >= 1e-8`, `S0 >= 1e-8`, and `1e-6 <= S0/P0 <= 1e6`. Zero, near-zero, or extreme pairs cannot supply a local factor and use a donor reference when available. Negative or non-finite baseline quantities stop calibration with an error. The donor reference is the median of accepted ratios, with each donor country contributing one ratio.
- If no donor exists for a service, its factor is unavailable. With no CRAFTY deviation, feedback passes through the PLUM reference; an active deviation stops the run. Competition cannot quantify a CRAFTY-unit demand gap for that country and service without a factor.
- Feedback is clipped at zero if a negative CRAFTY deviation would imply negative PLUM-equivalent production.
- The output is a **service-level** PLUM-equivalent quantity. A separate constrained inverse maps services back to crop and wood quantities. Overlapping service definitions can prevent exact reconstruction of every service target.
- The current feedback convention labels supply calculated during CRAFTY year `Y` as PLUM feedback year `Y+1`. The diagnostic records both years.
- In the Austria example, the factor and values come from a saved run configured with `wait_for_plum_done: false`; it replays PLUM output. Use this example to explain the calculation, not as evidence of a live two-model response.

### Optional second numerical example if the slide needs a nonzero change

Germany `C3cereals` in the same saved run: `P0 = 10.9073`, `S0 = 102.1281`, and reliable local `f = 9.3633`. In feedback year 2022, actual CRAFTY supply is `102.6264`, a change of `+0.4983`. Fixed-baseline feedback is `10.9073 + 0.4983 / 9.3633 = 10.9605` PLUM service units. This is labelled CRAFTY simulation year 2021 in the diagnostic.

## Evidence and implementation

- `src/main/java/newCoupler/ServiceFactorCalibration.java`: local ratio checks, same-service donor median, and selected factor.
- `src/main/java/newCoupler/CountryServiceCompetition.java`: `D_CRAFTY = f × P_PLUM` for mapped services.
- `src/main/java/newCoupler/AnchoredServiceFeedback.java`: anchored conversion, zero clamp, and unavailable-factor behavior.
- `src/main/java/newCoupler/ServiceReferenceTrajectories.java`: fixed and dynamic reference definitions and baseline consistency checks.
- `src/main/java/newCoupler/CraftyListener.java`: initial country supply aggregation, factor calibration, annual feedback calculation, and year labels.
- Saved data: `C:/Users/byari-m/Desktop/LandSyMM/crafty_data/output/ssp126/Default_Run_Output_2026_10_27_15_02/plum/baselineServiceCalibration.csv` and `anchoredServiceFeedback.csv` in the same directory.
