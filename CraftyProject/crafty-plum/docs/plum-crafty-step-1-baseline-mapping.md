# PLUM–CRAFTY coupling: step 1 baseline mapping

The calibration described below is historical. Current runs use [reference-factor calibration and anchored feedback](plum-crafty-reference-feedback.md), without changing baseline land use.

## Status and scope

The step 1 implementation is complete and passes the coupling tests and Maven test suite. It fixes the baseline allocation of PLUM comos to CRAFTY services and the zero initial CRAFTY supply scaling factor. A fresh coupled simulation has **not** yet been checked against the new diagnostic outputs. That run is the remaining validation step; the historical output folders are not rewritten.

This step does not resolve the later-year (`Y+1`) timing issue or establish that the full CRAFTY-to-PLUM feedback trajectory converges. The reverse service-to-como reconstruction remains a separate part of the coupling.

## Terms and data sources

- **Como**: a PLUM crop or wood quantity, such as wheat or maize. PLUM source files still call crops `Crop` and its bioenergy demand groups `Commodity`; these are input format names.
- **Service**: a CRAFTY service, such as `C3cereals`, `Foddercrops`, or `BioenergyG1`.
- **Baseline year**: the CRAFTY simulation start year, currently 2020. The allocation shares are calculated once and held fixed during the simulation.

The baseline snapshot reads `domestic.txt`, `countryDemand.txt`, and `static_Files/bio_fractions_df.csv` from the *same* directory named by `plumCalibPath` in the selected `coupling.yaml`. `wood.txt` is loaded separately for wood quantities and factors. A missing required baseline file or an impossible feed/bioenergy balance stops setup.

## Como allocation calculated from the snapshot

For each country and crop como:

```text
availability       = production + net imports
feed amount        = ruminant feed + monogastric feed
bioenergy amount   = PLUM bioenergy demand for the group × BioFraction for this como
food amount        = availability − feed amount − bioenergy amount
feed share         = feed amount / availability
bioenergy share    = bioenergy amount / availability
food share         = food amount / availability
```

`BioFraction` says how a PLUM bioenergy *group demand* is divided among comos. It is not the fraction of a como's availability used for bioenergy. The computed feed, bioenergy, and food shares use the same como availability as their denominator and must sum to one, within tolerance, when availability is positive.

Example from the historical 2020 Austria maize row: availability is 3.1849, feed is 1.9847, and bioenergy is about 0.9577. This gives approximately 62.3% feed, 30.1% bioenergy, and 7.6% food. The historical row is an illustration; a new run will use the current calibration directory.

The country-specific como-to-service matrix uses the feed share for `Foddercrops`, the bioenergy share for `BioenergyG1`, and the residual food share for the relevant food service. Setup checks that each mapped como's service weights sum to one. The baseline PLUM **production** quantity is then multiplied by these weights to form CRAFTY service quantities. Wood uses production plus net imports. Thus the service quantity attributed to feed is a share of domestic production, while the share itself was measured against availability; it is not necessarily identical to the raw PLUM feed amount when imports are nonzero.

## Initial CRAFTY service scaling

For a country and service with positive mapped PLUM baseline quantity and positive initial raw CRAFTY supply:

```text
country factor = initial raw CRAFTY service supply / mapped PLUM service quantity
```

The coupling divides later raw CRAFTY service supply by this factor before reconstructing PLUM como supply. If initial raw CRAFTY supply is zero, it uses a same-service pooled factor from countries with valid positive quantities on both sides:

```text
pooled service factor = sum(donor countries' raw CRAFTY supply)
                        / sum(donor countries' mapped PLUM service quantity)
```

This is a baseline-quantity-weighted pooled factor. It also applies when that country's mapped PLUM baseline quantity is zero, so a service that appears later has a usable conversion factor. A zero initial supply still produces zero scaled initial supply. The factor is used in the CRAFTY-to-PLUM feedback conversion; it is not itself a CRAFTY competition parameter.

If no country has a valid factor for that service, the factor remains zero and the row is flagged `NO_SERVICE_REFERENCE` when there is positive PLUM baseline quantity. The older inspected run had no `C3pulses` donor, but the newer `Default_Run_Output_2026_10_08_16_31` has seven active country factors and 21 pooled fallbacks for `C3pulses`. The no-reference rule still applies to any service that truly has no donor in a given run.

## Diagnostic files in the CRAFTY run output

The files below are written under the run's `plum/` output directory. They document calculations; the coupling does not read them back as inputs.

| File | Meaning |
| --- | --- |
| `baselineComoAllocation.csv` | PLUM baseline production, imports, feed, bioenergy demand/allocation, computed amounts, and fixed use shares for each country/como. Replaces the old diagnostic name `baselineCropAllocation.csv`. |
| `baselineServiceMapping.csv` | Country/como/service matrix weight and its allocated baseline service quantity. |
| `baselineServiceCalibration.csv` | Mapped PLUM service quantity, initial raw CRAFTY supply, country factor, pooled factor, applied `ScalingFactor`, source, and status. |
| `factorsCountries.csv` | Applied factors by country and service, including pooled fallbacks. |

In `baselineServiceCalibration.csv`, `FactorSource=COUNTRY` means a local factor was used; `SERVICE_POOLED` means the same-service fallback was used; `NONE` means no factor was available or applicable. `ScaledInitialSupply` is raw initial CRAFTY supply divided by the applied factor, or zero when the factor is zero.

## Verification and next run

The baseline tests check single-year loading, bioenergy group allocation, feed/bioenergy balance rejection, country-specific mapping, pooled scaling with zero initial supply, and diagnostic statuses. The complete Maven test suite passed after the implementation; focused coupling tests passed after the final naming and fallback edits.

For the next run, inspect these conditions in the new output folder:

1. `baselineComoAllocation.csv` has the intended baseline year and feed + bioenergy + food shares close to one for each mapped crop como with positive availability.
2. `baselineServiceMapping.csv` shows the intended country-specific service weights and baseline quantities.
3. A row with zero initial CRAFTY supply and an available same-service donor has `FactorSource=SERVICE_POOLED` and a positive `ScalingFactor`. Its value matches `factorsCountries.csv`.
4. A service with no same-service donor remains flagged. In the 2026-10-08 run, `C3pulses` has donors and uses pooled factors where needed.
5. Check later-year feedback outputs before treating the full coupled loop as validated.

The old `baselineCropAllocation.csv` and old calibration columns remain in historical runs. Only a new run writes the files and fields described here.
