# `participating_cell_fraction` sensitivities

## Purpose

`participating_cell_fraction` controls the fraction of cells considered by the land-competition process during
each model year. It therefore acts as a model sensitivity or adjustment-rate parameter: small values limit how
much of the landscape can respond through competition, while large values allow widespread simultaneous
adjustment.

This SSP126 analysis tests `0`, `0.01`, `0.02`, `0.03`, `0.05`, `0.07`, `0.10`, and the stress case `1.0`.
The tested values are intentionally concentrated below `0.10`, where useful adjustment was expected. Charts use
equal spacing between these irregular test points so the operational range remains readable; the spacing is not
a proportional numeric axis.

Other settings are fixed:

- `cell_selection: rank`;
- `random_seed: 1`;
- `land_abandonment_fraction: 0.03`;
- `marginal_utility_calculations_per_tick: 7`;
- `most_competitive_aft_probability: 0.4`;
- `use_neighbour_priority: true`;
- `neighbour_priority_probability: 0.9`;
- `neighbour_radius: 2`.

The analysis covers 20 services and 2021-2100. The calibrated year 2020 is excluded from performance summaries.
The land-event output ends in 2099.

The `0` case disables competitive participation, but it does not freeze the model: abandonment and unmanaged-cell
takeover can still change land ownership.

## Performance and stability measures

Demand-supply convergence uses the same model-aligned relative gap as the other sensitivity analyses. Lower mean
gap and RMSE are better; attainment is the share of service-years with a gap no greater than 5%.

Three additional measures describe model sensitivity:

- **supply movement**: mean absolute year-to-year supply change divided by current demand, averaged across
  services and years;
- **gap volatility**: standard deviation of the annual mean model-aligned gap;
- **land-change variability**: coefficient of variation of annual changed-cell counts during 2021-2099.

These measures distinguish useful adjustment from excessive fluctuation.

![Demand-supply performance by participating-cell fraction](../images/participating-cell-fraction/optimality-by-parameter.svg)

## Overall result

The useful range is narrow:

- `0.02` gives the lowest mean gap (3.10%) and RMSE (5.48%);
- `0.03` gives the highest 5%-attainment rate (81.56%);
- `0.01` is calmer and causes fewer land-use changes, but leaves a higher mean gap of 4.49%;
- values above `0.03` progressively increase movement and turnover without improving aggregate convergence;
- `1.0` produces severe oscillation and convergence failure.

| Fraction | Mean gap | Gap RMSE | Within 5% | Supply movement | Gap volatility | Land changes | Change CV | Clustering, 2100 | Patch density, 2100 |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 0 | 17.29% | 30.46% | 44.19% | 1.19% | 3.83% | 3,202 | 0.594 | 0.4067 | 0.2319 |
| 0.01 | 4.49% | 7.28% | 70.56% | 2.47% | 1.76% | 12,457 | 0.203 | 0.3692 | 0.2375 |
| 0.02 | 3.10% | 5.48% | 80.50% | 2.92% | 1.37% | 20,128 | 0.174 | 0.3466 | 0.2469 |
| 0.03 | 3.11% | 5.90% | 81.56% | 3.67% | 1.52% | 27,197 | 0.184 | 0.3430 | 0.2491 |
| 0.05 | 3.33% | 7.65% | 80.62% | 4.60% | 1.68% | 41,146 | 0.195 | 0.3288 | 0.2552 |
| 0.07 | 3.96% | 10.68% | 80.88% | 5.58% | 2.28% | 53,933 | 0.219 | 0.3331 | 0.2547 |
| 0.10 | 4.89% | 14.30% | 76.81% | 7.08% | 2.85% | 72,751 | 0.217 | 0.3230 | 0.2647 |
| 1.0 | 39.11% | 149.72% | 43.19% | 59.12% | 31.18% | 691,353 | 0.307 | 0.1411 | 0.3932 |

## Adjustment versus fluctuation

Moving from `0` to `0.01` activates enough competition to reduce mean gap by 74.0%. Increasing the fraction to
`0.02` reduces mean gap and RMSE further while also producing the lowest annual gap volatility.

The difference between `0.02` and `0.03` is a practical trade-off. The `0.03` case gains 1.06 percentage points
of 5%-attainment, but causes 35.1% more land-use changes, 25.7% more normalized supply movement, and 10.9% more
gap volatility. The higher fraction is therefore only preferable when strict threshold attainment matters more
than adjustment efficiency and stability.

![Supply and land-change stability](../images/participating-cell-fraction/stability-by-parameter.svg)

The annual trajectories show the same pattern. Fractions `0.02` and `0.03` maintain low gaps after the early
adjustment period. Larger operational fractions create more frequent gap spikes and approximately proportional
increases in annual changed-cell counts.

![Annual convergence and land-use changes in the operational range](../images/participating-cell-fraction/annual-dynamics-operational-range.svg)

## Stress case

At `1.0`, every eligible cell participates in competition each year. This does not make the model converge
faster. Instead:

- mean annual supply movement reaches 59.12% of demand;
- peak annual land-use change reaches 13,949 cells;
- cumulative changes reach 691,353 during 2021-2099;
- gap RMSE reaches 149.72%.

The stress case demonstrates that the parameter is an adjustment-rate control rather than an optimization
accuracy control. Allowing more simultaneous decisions can overshoot service targets and reverse previous
adjustments.

![Cumulative land-use changes](../images/participating-cell-fraction/land-use-change-by-parameter.svg)

## Landscape fragmentation

Fragmentation is retained as a secondary diagnostic. From `0` to `0.10`, adjacency clustering decreases and
patch density increases, indicating weaker local aggregation, while effective mesh size increases from 0.0104
to 0.0168. The operational-range metrics are therefore mixed rather than a single monotonic fragmentation
response.

At `1.0`, the signal is unambiguous: clustering falls to 0.1411, patch density rises to 0.3932, and effective
mesh falls to 0.0100. Excessive competitive participation creates both temporal instability and a spatially
fragmented landscape.

![Secondary fragmentation diagnostics](../images/participating-cell-fraction/fragmentation-by-parameter.svg)

## Selected services

Each chart shows the fixed demand trajectory and exact line colours for all eight tested fractions.

### Solar energy

Solar Energy requires some competitive participation: mean gap falls from 72.39% at `0` to its minimum of 6.74%
at `0.02`. It then rises to 9.16% at `0.03`, 25.84% at `0.10`, and 230.64% at `1.0`. The stress case visibly
oscillates around demand rather than tracking it.

![Solar Energy demand and supply](../images/participating-cell-fraction/SolarEnergy-demand-supply.svg)

### C3 oil crops

C3 oil crops also favour `0.02`, where mean gap is 4.19% and 55 years meet the 5% objective. Mean gap rises to
5.51% at `0.03`, 13.35% at `0.10`, and 140.19% at `1.0`.

![C3 oil-crop demand and supply](../images/participating-cell-fraction/C3oilcrops-demand-supply.svg)

### Carbon

Carbon responds differently. Its mean gap improves continuously across the operational range, from 29.01% at
`0` to 0.75% at `0.10`. This service-specific benefit does not offset the worsening aggregate error and
volatility at high fractions, illustrating why the setting should not be selected from one service alone.

![Carbon demand and supply](../images/participating-cell-fraction/Carbon-demand-supply.svg)

## Recommendation

Use `participating_cell_fraction: 0.02` as the SSP126 default when aggregate convergence, stability, and land-use
efficiency are considered together. Retain `0.03` when maximizing the number of service-years within 5% is the
primary objective. Use `0.01` for a deliberately slower, lower-turnover model response.

Values above `0.03` are not supported by this experiment as general settings, and `1.0` should be treated only
as a stress test. Because `participating_cell_fraction` and `land_abandonment_fraction` jointly control the pace
of landscape adjustment, the next sensitivity analysis should fix the participating fraction at `0.02` and vary
the abandonment fraction over a similarly concentrated low range.

The experiment uses one run per value with seed 1. Repeating `0.01`, `0.02`, and `0.03` across several seeds
would quantify uncertainty around the recommended operating range.
