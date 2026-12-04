# PLUM–CRAFTY coupling: step 2 price variation

## Purpose

The coupled CRAFTY competition uses a change in service price as a signal. PLUM provides one export price per como, shared across countries. This step produces one price index per CRAFTY service and year, shared across CRAFTY regions. It does not change service demand, the country-specific quantity matrix, or the initial service scaling factors.

## Calculation

The coupled PLUM output for the simulation start year (currently 2020) supplies each como's fixed baseline export price. When `domestic.txt` or `wood.txt` repeats a global export price across country rows, the reader takes their arithmetic mean for that como and year. The start-year prices are held in memory throughout the run.

For como `c` and year `t`:

```text
como price change(c,t) = PLUM export price(c,t) / PLUM export price(c,2020)
```

The fixed weight for como `c` in service `s` is the arithmetic mean of the existing country-specific matrix weights for that service and como. The service signal is:

```text
service price index(s,t) = sum_c[mean mapping weight(s,c) × como price change(c,t)]
                           / sum_c[mean mapping weight(s,c)]
```

The weights are not recalculated from later PLUM production. Each como is normalized **before** service aggregation. For a one-to-one service, the result is exactly its como's price ratio. The start-year index is `1` for each service. The same service index is written to every CRAFTY region's service weight for that year. CRAFTY's existing `current weight / start-year weight` calculation therefore uses the index as the relative price signal.

PLUM's `pasture` export price is zero in the available 2020 output. A como with zero baseline price is assigned a neutral price change of `1`, as agreed. Its mapping weight remains in the service average. Missing, negative, or non-finite mapped prices cause an error rather than silently removing a service's signal. A service with no positive como weights receives the neutral index `1`.

## Outputs and checks

- `plum/comoPrices.csv` contains the averaged global PLUM export prices. Its first row for 2020 is the price baseline used by the run.
- `plum/servicePriceIndices.csv` contains the service indices actually injected into CRAFTY. It replaces the earlier `servicePrices.csv` diagnostic, which held aggregated absolute prices.
- Check that the first index row is `1` for every service and that each later service index matches the fixed-weight average of its mapped como price ratios.

The coupled start-year PLUM output must be processed before later years. In `Default_Run_Output_2026_10_08_16_31`, the 2020 `servicePriceIndices.csv` row is `1` for every service, and the 2021 row contains price changes for mapped services. Earlier historical run folders are unchanged.
