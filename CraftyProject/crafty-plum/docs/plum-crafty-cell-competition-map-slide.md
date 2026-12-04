# Slide: Why the country price signal is subtle in the cell map

## On-slide text

**Title:** From country price to cell-level competitiveness

For one mapped service and one saved year, place three CRAFTY-generated maps
side by side, using the same geographic extent:

1. **Country coefficient `k[c,s]`:** The price signal supplied to every cell in
   country `c` for service `s`. This map should show country patterns when the
   service indices differ between countries.
2. **Owner service contribution `k[c,s] × q[cell,owner,s]`:** What that service
   adds to the current owner's utility on each cell. Its variation within a
   country comes from owner productivity `q`.
3. **Owner total `Σ_s k[c,s] × q[cell,owner,s]`:** The sum across services. This
   is the quantity most closely related to CRAFTY's existing
   `competitiveness` PNG.

**Takeaway:** A country price signal can be present even when boundaries are
hard to see in the total map, because the total combines multiple services,
owners, and local productivity.

## Presenter notes

- Use a service whose `countryServiceCompetition.csv` coefficients actually
  differ across countries. If the coefficient map is nearly uniform, the
  country price indices themselves have little contrast for that service and
  year; do not attribute the flat map to cell effects alone.
- The coefficient map has no owner-productivity variation. The contribution
  map isolates one service but still reflects the current owner's type and
  local capitals. The total combines all mapped services.
- Compare legend numbers. Each PNG has its own color scale, so similar colors
  across panels or years do not imply equal values.
- These maps show current-owner utility, not the utility of all candidate AFTs
  or the probability of land-use change. Competition compares candidate and
  current owners and can involve additional decision rules.
- CRAFTY's existing `competitiveness` map reads `Cell.getCurrentUtility()`.
  The new maps recompute the decomposition after the CRAFTY step with the
  refreshed country coefficients; do not expect exact pixel equality with
  the earlier core PNG snapshot.
- A new coupled run with the updated code creates the maps when
  `map_png.enabled` is true, `map_png.single_value` contains
  `competitiveness`, and the year is listed by `map_output_years`. This cannot
  add new cell maps retroactively to an already completed HPC run.

## Output files

Under `<output_folder_name>/MapsPlots/coupled_competition/`:

- `service_coefficients/coefficient_<Service>/coefficient_<Service>_<Year>.png`
- `owner_service_contributions/owner_contribution_<Service>/owner_contribution_<Service>_<Year>.png`
- `owner_total/owner_total_utility/owner_total_utility_<Year>.png`

Implementation: `src/main/java/newCoupler/CoupledCompetitionMaps.java`.
