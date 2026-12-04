# One configuration file for PLUM coupling

The main CRAFTY YAML contains one coupling pointer:

```yaml
coupling_config_path: 'coupling.yaml'
```

The path is relative to the main YAML, or it can be absolute. The selected file
contains every PLUM coupling option. For the current LandSyMM setup, it is
`LandSyMM/configs/coupling.yaml`:

```yaml
plumCalibPath: 'C:\path\to\PLUM-calibration-output'
plumOutPutPath: 'C:\path\to\PLUM-output'
services_commodities_map: 'C:\path\to\services_commodity_map.csv'
wait_for_plum_done: false

signal_mode: production_gap # or country_price, country_price_gap
gap_sensitivity: 1.0

mode: fixed_baseline # or dynamic
plum_reference_file: ''
crafty_reference_file: ''
minimum_crafty_supply: 0.00000001
minimum_plum_quantity: 0.00000001
minimum_factor: 0.000001
maximum_factor: 1000000
```

The three path fields and `wait_for_plum_done` are required. Other fields have
the shown defaults.
Relative paths inside this file are resolved against its own directory.
`wait_for_plum_done: false` replays existing PLUM output; `true` waits for a
live PLUM run each year. `mode: dynamic` requires both independent reference
files. The loader rejects unknown coupling options and rejects the old PLUM
path and wait keys if they remain in the main YAML, so edits cannot silently
affect the wrong file.
Each run saves a copy as `coupling-config.yaml` in its CRAFTY output directory.

The former `couplingCompetition.yaml` and `couplingFeedback.yaml` files are no
longer read. See the [competition signal](plum-crafty-country-competition.md)
and [feedback reference](plum-crafty-reference-feedback.md) notes for the
formulas and output diagnostics.
