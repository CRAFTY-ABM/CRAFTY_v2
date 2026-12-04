# PLUM price and country demand signals in CRAFTY competition

## Select the competition signal

The `coupling.yaml` selected by `coupling_config_path` in the main CRAFTY YAML accepts
`signal_mode: production_gap` (the default), `signal_mode: country_price`, or
`signal_mode: country_price_gap`.
The production-gap mode and its `gap_sensitivity` behavior below are unchanged.

In `country_price` mode, CRAFTY uses a trade-parity price signal without applying
the PLUM-production/CRAFTY-supply gap to competition utility. For each country
and como, it reads `Production`, `Net_imports`, `Import_price`, and
`Export_price` from that year's PLUM `domestic.txt` or `wood.txt`. `Production`
is retained for diagnostics but does not enter the price formula. Let

```
parity_price = Import_price if Net_imports > 0 else Export_price
como_index = parity_price / coupled_start_year_global_Export_price
```

For a net importer, an extra unit of domestic production can avoid an import at
the country import price. For a net exporter, it can be sold at the export price.
At zero net trade, the rule uses export price as the opportunity value of an
additional unit. A como with a zero start-year global export price receives
neutral index `1`, following the existing global price-index rule. The
country-specific service index is the fixed country como-to-service weighted
mean of these como indices, with each como normalized before aggregation. The
country import-cost premium remains visible in the start year. This is a
trade-parity proxy, not a PLUM shadow price or a solved local market equilibrium.
Binding trade constraints or export taxes can make the true marginal value differ
from the prices in PLUM's output CSVs; the current configured PLUM run does not
enable export taxes.
The rule has a price jump when net imports cross zero if the import and export
prices differ. This is the import/export opportunity-cost wedge, but the sign
can change for a small trade quantity. Inspect `PriceBasis` and the yearly
commodity indices before interpreting land-use changes near such a crossing.

The existing global `servicePriceIndices.csv` is still written and used for
unmapped-country fallback. In price mode, `countryComoPriceSignals.csv` records
the input prices, selected price basis, parity price, baseline price, and como index;
`countryServicePriceIndices.csv` records the mapped service indices. The
`ServicePriceIndex` column in `countryServiceCompetition.csv` and the country
rows of `averageOwnerUtility.csv` contain the country price index in this mode.
The EU average-owner rows leave this index blank because countries differ.
Demand and gap diagnostics continue to be written, but the gap is not used in
the `country_price` coefficient. The existing PLUM/CRAFTY quantity mapping and
feedback are unchanged.

`country_price_gap` uses the same country trade-parity service index as
`country_price`, then adjusts it using the bounded country service gap:

```
g[c,s] = (D[c,s] - S[c,s]) / max(D[c,s], S[c,s])  (0 if both are zero)
coefficient[c,s] = country_price_index[c,s] * exp(gap_sensitivity * g[c,s])
```

Positive gaps raise the coefficient; surplus lowers it. A service without a
usable demand conversion has `g = 0`, so it keeps its price coefficient.
`gap_sensitivity: 0` reproduces `country_price`. The gap adjustment is a
quantity-balancing rule, not a PLUM price or shadow value. The diagnostic
`ServicePriceIndex` remains the unadjusted country index; `UtilityCoefficient`
records the adjusted value. Use `signal_mode: country_price_gap` in the selected
coupling YAML to enable it for a new run.

CRAFTY calls the mapped PLUM `domestic.txt` `Production` quantity **demand**, matching CRAFTY's existing terminology. Wood uses `wood.txt` `Production + Net_imports`, as in the established mapping. This is the source of the coupling demand; `countryDemand.txt` is not read for this competition signal.

For year `t`, country `c`, and service `s`, the coupling computes:

- `P[c,s,t]`: PLUM como quantities mapped to the CRAFTY service with the fixed country-specific matrix.
- `f[c,s]`: the selected baseline calibration factor, in CRAFTY supply units per PLUM unit.
- `D[c,s,t] = f[c,s] * P[c,s,t]`: CRAFTY demand. If the local factor is unreliable, the same-service donor reference factor is used. A service without a valid factor has no quantified local gap and is flagged in the diagnostic output.
- `S[c,s,t,b]`: supply from the current land owners, recalculated before competition and after each competition batch `b` using each cell's country code and productivity.
- `I[s,t]`: the global PLUM export-price index already calculated from each como's price relative to its coupled 2020 price.

The bounded relative gap is `g = (D - S) / max(D, S)`, with `g = 0` when both are zero. It lies in `[-1, 1]`; zero demand and positive supply gives `-1`, and positive demand and zero supply gives `+1`. In `production_gap`, the service utility coefficient is `I_global * exp(gap_sensitivity * g)`. In `country_price_gap`, it is `I_country * exp(gap_sensitivity * g)`. The utility of an AFT on a cell is the sum of `coefficient * cell productivity` across services. The same coefficient snapshot is used for the current owner and every candidate in a competition batch. At `gap_sensitivity: 0`, the gap has no effect. The default sensitivity is `1.0`.

The main CRAFTY configuration currently uses one world region. For PLUM-mapped services, the coupling uses each cell's country code rather than the core regional marginal utility. Cells outside the mapped countries retain the global PLUM price coefficient for those services. The generic provider interface and batch refresh call are in `crafty-core`; all PLUM-specific mapping and formula code is in `crafty-plum`.

`plum/countryServiceCompetition.csv` reports each year's final mapped PLUM demand, CRAFTY demand, final country supply, mode-specific service price index, gap, utility coefficient, and calibration factor source. The final CRAFTY supply vector is refreshed after competition before the existing CRAFTY-to-PLUM feedback calculation. A zero-demand service with an unavailable factor has a blank CRAFTY demand and gap; its coefficient uses price alone until a factor can be established.

CRAFTY services absent from the PLUM service–como matrix, such as Biodiversity, SolarEnergy, and Recreation, use the ordinary CRAFTY input files. Their demand comes from the configured service demand file and their service price comes from `Service_Utility_Weights` (or `service_utility_weights_path`). The coupled entry point does not run CRAFTY's usual initial demand equilibrium step, so coupling calibrates these input-only demand trajectories when `initial_demand_supply_equilibrium` is enabled. For positive baseline demand and supply, every input demand is multiplied by `initial supply / initial input demand`; this makes the baseline demand equal baseline supply while retaining proportional changes. If either baseline is zero, an additive anchor makes the baseline equal supply and retains changes from the input baseline. The calibration is recorded in `plum/inputServiceDemandCalibration.csv`; source files are unchanged.

Input-only services use the same bounded gap and coefficient rule as PLUM-mapped services: `g = (calibrated demand - regional supply) / max(calibrated demand, regional supply)` and, in gap modes, `coefficient = utility weight × exp(gap_sensitivity × g)`. In price-only mode, the coefficient is simply the utility weight. The regional coefficient is shared by all cells in that CRAFTY region. At baseline equilibrium, the gap is zero and the coefficient equals the utility weight. The utility weight is an explicit relative service price, so different weights still express different service priorities. These services appear in `countryServiceCompetition.csv` with `FactorSource=UNMAPPED`, blank PLUM demand, calibrated CRAFTY demand, actual country supply, the input utility weight in `ServicePriceIndex`, and the regional gap and utility coefficient. Their supply is not sent to PLUM. The global `serviceDemands.csv` reports their calibrated demand, and `servicePriceIndices.csv` reports their utility weight (the mean across regions if regionalized). A service present in the matrix but currently at zero remains mapped and retains the established zero-factor behavior; a missing factor or demand for one country of a mapped service still stops the run.


## Average current-owner utility output

Each completed coupled year also writes plum/averageOwnerUtility.csv. The columns are:
Year, Region, Service, ActiveCells, MeanOwnerProductivity, ServicePriceIndex,
UtilityCoefficient, UtilitySum, AverageUtility.

Region=EU is the global result; the other region values are country names. Each
region has a Service=TOTAL row followed by one row per CRAFTY service. Only cells
whose current owner is an interacting AFT and whose country code is mapped are
counted. Abandoned and non-interacting cells are excluded. The snapshot is taken
after the CRAFTY step, using the same refreshed country supply and coefficients
as plum/countryServiceCompetition.csv.

For a service, UtilitySum is the sum across current-owner cells of
utility coefficient times owner productivity. AverageUtility is that sum divided
by ActiveCells. Thus service averages add up to the TOTAL average. The EU
average divides the combined country utility sums by the combined active-cell
count, not by the number of countries. MeanOwnerProductivity uses the same
active-cell denominator. For PLUM-mapped services, ServicePriceIndex is country-specific in
`country_price` mode and global in `production_gap` mode; for unmapped services it is the CRAFTY utility weight. UtilityCoefficient
is country-specific and is left blank on EU rows because no single EU
coefficient exists. The TOTAL row leaves service-specific columns blank.
If a country has no active cells, its averages are blank and its utility sums
are zero. Unmapped services remain in the file with their ordinary CRAFTY
utility contribution, so the decomposition covers every CRAFTY service.

These are realized utilities for the current owners. They are not the
highest potential utility across candidate AFTs or a direct PLUM commodity
price. The country-level decomposition lets you compare demand and supply
gaps, price index, utility coefficient, and actual utility contribution.

## Cell maps generated by CRAFTY

When `map_png.enabled: true`, `map_png.single_value` includes
`competitiveness`, and the year is selected by `map_output_years`, the coupling
also exports cell maps under `MapsPlots/coupled_competition/`:

| Map | File pattern | Meaning |
| --- | --- | --- |
| Country coefficient | `service_coefficients/coefficient_<Service>/coefficient_<Service>_<Year>.png` | The coefficient applied to a mapped service in each cell's country. Within a country it is constant for that service and year. |
| Owner service contribution | `owner_service_contributions/owner_contribution_<Service>/owner_contribution_<Service>_<Year>.png` | That coefficient multiplied by the current owner's productivity for the service on that cell. |
| Owner total | `owner_total/owner_total_utility/owner_total_utility_<Year>.png` | Sum of all service contributions for the current owner on each active, mapped cell. |

The first two maps are written for every PLUM-mapped CRAFTY service. The
existing CRAFTY `competitiveness` PNG plots `Cell.getCurrentUtility()`: a
current-owner total, rather than the country coefficient. A country price
pattern can therefore be hard to see in that map because owner type, service
mix, and cell productivity also vary within and across countries. Compare the
same service's coefficient and contribution maps to see where the country
signal was applied and what it contributed locally. The new maps use the
post-step refreshed competition state, like the CSV diagnostics; the existing
core PNG is exported during the CRAFTY step and may use a different snapshot.

Cells without an interacting owner are transparent in the contribution and
total maps. Cells outside the coupled countries and unmapped services are
transparent in the coefficient maps. Each PNG gets its own minimum and maximum
legend, so compare the printed legend values when comparing services or years.
