# Slide: Competition signals in coupled CRAFTY

## On-slide content

**Title:** Competition signals in coupled CRAFTY

**Common demand–supply signal**

`D[c,s] = f[c,s] × P_PLUM[c,s]`  `g[c,s] = (D − S) / max(D, S)`

`D` is PLUM production mapped to service `s` and converted to CRAFTY units by
baseline factor `f`. `S` is current CRAFTY supply in country `c`. `g` is bounded
from −1 (surplus) to +1 (shortage), and is 0 when both are zero.

| Signal mode | Coefficient `k[c,s]` | What changes the service's weight |
| --- | --- | --- |
| **`production_gap`** | `I_global[s] × exp(λg[c,s])` | Global PLUM export-price index and country service gap |
| **`country_price`** | `I_country[c,s]` | Country trade-parity price index; no gap adjustment |
| **`country_price_gap`** | `I_country[c,s] × exp(λg[c,s])` | Country trade-parity index and country service gap |

`I_country` uses the import price when the country is a net importer of a
commodity, and the export price otherwise. Commodity indices are normalized
against their coupled-start-year global export price, then mapped to services.
`λ = gap_sensitivity` (default `1.0`).

**Shared CRAFTY utility:** `U[AFT, cell] = Σ_s k[c,s] × productivity[AFT, cell, s]`

**Key distinction:** `country_price_gap` keeps the country price signal and adds
a bounded quantity-balance adjustment: shortage raises a service coefficient;
surplus lowers it. This adjustment is a competition rule, not a PLUM price.

## Suggested visual layout

Show the common `D`, `S`, and `g` definitions in a narrow band at the top. Place
the three modes in equal-width columns beneath it, with the coefficient formula
large and the driver in one short line. Join the columns to the shared utility
equation at the bottom. Use a restrained accent on `country_price_gap` to show
the latest mode while keeping all three equally legible.

## Presenter notes

- Explain the columns as alternative ways to set the coefficient used in the
  same multi-service CRAFTY utility calculation. All three modes use the same
  PLUM-to-CRAFTY quantity mapping and baseline conversion factor.
- `production_gap` uses the global service export-price index. The gap raises
  the coefficient when mapped PLUM production demand exceeds CRAFTY supply and
  lowers it when supply exceeds demand.
- `country_price` selects the trade-parity price for each country and mapped
  commodity: import price for positive net imports; export price at zero or
  negative net imports. It does not respond to the CRAFTY supply gap.
- `country_price_gap` multiplies that country index by `exp(λg)`. With
  `λ = 0`, it is identical to `country_price`; increasing `λ` strengthens the
  gap adjustment. Since `g` is bounded, the multiplier is between `exp(−λ)` and
  `exp(λ)`.
- `I_country` is a trade-parity proxy, not PLUM's solved shadow price or a local
  market-clearing price. Trade constraints and the import/export price wedge
  can affect its accuracy. `country_price_gap` adds an explicit balancing rule
  rather than changing that price interpretation.
- The gap compares mapped PLUM production with modeled CRAFTY service supply;
  it does not directly compare against country consumption or imports. In
  `countryServiceCompetition.csv`, `ServicePriceIndex` is the unadjusted price
  index and `UtilityCoefficient` is the coefficient actually used.
- For a map example, use the cell-level coefficient and owner-contribution
  maps documented in `plum-crafty-cell-competition-map-slide.md`. These show
  how a country coefficient enters local owner utility.

## Evidence and implementation

- `src/main/java/newCoupler/CompetitionSettings.java`: three accepted modes
  and which signal components each mode uses.
- `src/main/java/newCoupler/CouplingConfig.java`: parses `signal_mode` and
  `gap_sensitivity` from the selected coupling configuration.
- `src/main/java/newCoupler/CountryServiceCompetition.java`: country supply,
  bounded gap, coefficient equations, and multi-service AFT utility.
- `src/main/java/newCoupler/CountryPriceSignal.java`: country trade-parity
  commodity and service indices.
- `src/main/java/newCoupler/ComoPriceIndex.java`: global export-price indices.
- `docs/plum-crafty-country-competition.md`: detailed formulas and diagnostics.
