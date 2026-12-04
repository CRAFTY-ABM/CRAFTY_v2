# `cell_selection` sensitivities

## Purpose

`cell_selection` controls which cells participate in land competition during each model step:

- `rank` selects the lowest-utility cells;
- `random` selects a deterministic pseudo-random subset using `random_seed`.

The random mode is reproducible when the seed and other inputs are unchanged. This analysis compares `rank` and
`random` under SSP370 and SSP126 using the settings selected by the preceding sensitivity analyses:

- `marginal_utility_calculations_per_tick: 7`;
- `most_competitive_aft_probability: 0.4`;
- `use_neighbour_priority: true`;
- `neighbour_priority_probability: 0.9`;
- `neighbour_radius: 2`;
- `random_seed: 1`.

Each scenario comparison covers 20 services and the period 2021-2100. The calibrated year 2020 is excluded from the
demand-supply performance summary.

## Measuring performance

Demand-supply convergence uses a model-aligned relative gap:

- for services that penalize oversupply: `abs(supply - demand) / abs(demand)`;
- for services that allow oversupply: `max(demand - supply, 0) / abs(demand)`.

Lower mean gap and RMSE indicate better overall convergence. The attainment rate is the share of service-years
with a model-aligned gap no greater than 5%. Landscape structure is measured with eight-neighbour Moore fragmentation metrics.

![SSP370 demand-supply performance by cell-selection mode](../images/cell-selection/optimality-by-parameter.svg)

## SSP370 result

Neither selection mode dominates every objective. Random selection reduces the largest service errors, while
rank selection keeps a greater share of service-years close to demand:

- random reduces the mean relative gap from 7.31% to 6.54%, an improvement of 10.5%;
- random reduces relative-gap RMSE from 12.18% to 9.51%, an improvement of 21.9%;
- rank achieves 56.38% of service-years within 5% of demand, compared with 51.56% for random;
- random produces 21,182 land-use changes, 3.9% more than rank.

| Selection | Mean gap | Gap RMSE | Within 5% | Land-use changes | Clustering index, 2100 | Patch density, 2100 | Effective mesh, 2100 |
|:---|---:|---:|---:|---:|---:|---:|---:|
| `rank` | 7.31% | 12.18% | 56.38% | 20,381 | 0.3750 | 0.2075 | 0.0154 |
| `random` | 6.54% | 9.51% | 51.56% | 21,182 | 0.2636 | 0.2903 | 0.0166 |

## Why the performance indicators differ

The mean gap and RMSE give relatively high weight to large errors. Random selection substantially improves services with some of the largest rank-mode gaps, particularly Solar Energy and Hardwood. This lowers aggregate error even though several services spend fewer individual years inside the strict 5% threshold.

Rank selection directly targets the cells with the lowest utility. This produces more systematic adjustment and more service years close to their targets, but it does not necessarily minimize the largest remaining errors.
Random selection distributes participation more broadly across the landscape and can expose alternative adjustment pathways.

## Landscape fragmentation
Rank selection produces stronger local clustering in 2100:

- its adjacency clustering index is 0.3750, compared with 0.2636 for random;
- its patch density is 0.2075, compared with 0.2903 for random;
- its same-AFT adjacency is 0.4604, compared with 0.3662 for random.

These measures indicate that random selection creates more numerous patches and weaker local same AFT association. Normalized effective mesh size moves in the opposite direction, from 0.0154 under rank to 0.0166 under random. Effective mesh is influenced by the size distribution of all patches, so it can increase when a few large patches coexist with more small patches. The adjacency and patch metrics therefore provide the clearer evidence for the local fragmentation effect in this comparison.

![Moore fragmentation by cell-selection mode](../images/cell-selection/fragmentation-by-parameter.svg)

## Land-use turnover

Random selection produces 801 more ownership changes during 2021-2099 than rank selection. The difference is moderate relative to the much larger change in demand-supply RMSE, suggesting that the location and type of the selected cells matter more than the total number of changes alone.

![Land-use changes by cell-selection mode](../images/cell-selection/land-use-change-by-parameter.svg)

## Selected services

Each figure shows the fixed demand trajectory and exact line colours for `rank` and `random`.

### Solar energy

Solar Energy shows the largest improvement under random selection. Its mean gap falls from 15.50% under rank to 7.55% under random, while RMSE falls from 23.26% to 11.57%. Years within 5% of demand increase from 17 to 38.

![Solar Energy demand and supply](../images/cell-selection/SolarEnergy-demand-supply.svg)

### Hardwood

Hardwood mean gap falls from 20.17% under rank to 13.41% under random, and RMSE falls from 25.23% to 15.29%.
However, years within 5% decline from 19 to 12. Random selection reduces the large long-term shortfall but does not keep the trajectory inside the strict threshold as consistently.

![Hardwood demand and supply](../images/cell-selection/Hardwood-demand-supply.svg)

### C3 starchy roots

C3 starchy roots illustrates the advantage of rank selection for threshold attainment. Mean gaps are relatively similar: 6.56% for rank and 7.15% for random, but rank reaches the 5% objective in 41 years compared with 25 years for random.

![C3 starchy-root demand and supply](../images/cell-selection/C3starchyroots-demand-supply.svg)

## SSP126 result

SSP126 reverses the aggregate SSP370 result. Rank selection performs better for all three demand-supply
indicators:

- mean relative gap is 3.11% for rank and 3.57% for random;
- relative-gap RMSE is 5.90% for rank and 6.96% for random;
- the 5%-attainment rate is 81.56% for rank and 78.81% for random.

Random selection increases mean gap by 14.8% and RMSE by 18.0% relative to rank. It also produces 3,605 fewer
land-use changes, showing that less turnover does not necessarily imply better demand-supply convergence.

![SSP126 demand-supply performance by cell-selection mode](../images/cell-selection-ssp126/optimality-by-parameter.svg)

| Selection | Mean gap | Gap RMSE | Within 5% | Land-use changes | Clustering index, 2100 | Patch density, 2100 | Effective mesh, 2100 |
|:---|---:|---:|---:|---:|---:|---:|---:|
| `rank` | 3.11% | 5.90% | 81.56% | 27,197 | 0.3430 | 0.2491 | 0.0141 |
| `random` | 3.57% | 6.96% | 78.81% | 23,592 | 0.1577 | 0.4084 | 0.0058 |

### SSP126 landscape fragmentation

The spatial difference is stronger than under SSP370. Compared with rank selection in 2100, random selection:

- reduces adjacency clustering by 54.0%, from 0.3430 to 0.1577;
- increases patch density by 64.0%, from 0.2491 to 0.4084;
- reduces normalized effective mesh size by 58.9%, from 0.0141 to 0.0058;
- reduces same-AFT adjacency from 0.4165 to 0.2478.

All four measures agree that the SSP126 random-mode landscape is more fragmented. Unlike the SSP370 result,
there is no effective-mesh countertrend in this scenario.

![SSP126 Moore fragmentation by cell-selection mode](../images/cell-selection-ssp126/fragmentation-by-parameter.svg)

### SSP126 land-use turnover

Rank produces 27,197 ownership changes during 2021-2099, compared with 23,592 for random. Rank therefore creates
15.3% more changes than random, while also providing better convergence and clustering. Under SSP126, the
utility-based selection of participating cells appears more important than minimizing the number of changes.

![SSP126 land-use changes by cell-selection mode](../images/cell-selection-ssp126/land-use-change-by-parameter.svg)

### SSP126 selected services

Solar Energy remains an exception to the aggregate result. Random selection reduces its mean gap from 9.16% to
6.37%, reduces RMSE from 14.68% to 10.05%, and increases years within 5% from 43 to 51.

![SSP126 Solar Energy demand and supply](../images/cell-selection-ssp126/SolarEnergy-demand-supply.svg)

C4 crops favour rank selection. Mean gap increases from 6.17% under rank to 12.26% under random, while RMSE
increases from 7.89% to 17.00%.

![SSP126 C4-crop demand and supply](../images/cell-selection-ssp126/C4crops-demand-supply.svg)

Fodder crops show the clearest rank advantage. Mean gap is 2.39% under rank and 7.54% under random. Rank reaches
the 5% objective in 74 years, compared with 48 years for random.

![SSP126 fodder-crop demand and supply](../images/cell-selection-ssp126/Foddercrops-demand-supply.svg)

## Cross-scenario interpretation

The effect of `cell_selection` depends on the scenario demand trajectories and the cells that become useful for
closing their service gaps:

- under SSP370, random selection reduces mean gap and RMSE, while rank improves threshold attainment and local
  clustering;
- under SSP126, rank improves mean gap, RMSE, threshold attainment, and all reported fragmentation measures;
- Solar Energy benefits from random selection in both scenarios, but other service responses differ.

Absolute error levels should not be used to rank the scenarios because their demand trajectories differ. The
relevant comparison is between rank and random within each scenario.

## Recommendation

Use `cell_selection: rank` as the common setting when one configuration must be applied across SSP126 and
SSP370. It is the better SSP126 option and provides stronger local clustering and higher 5%-attainment under
both scenarios. A scenario-specific SSP370 configuration may use `random` when reducing its largest service gaps
and aggregate RMSE is the primary objective.

Both comparisons use seed 1. Before finalizing a scenario-specific choice, repeat both modes across several
seeds; the same seeds should be applied to rank and random because `random_seed` also controls other stochastic
model decisions.
