# CRAFTY feedback to PLUM: 10 October 2026 audit

The checked saved run is Default_Run_Output_2026_10_10_13_17. Its PLUM input files are in LandSyMM/plum-calibration-outputs/crafty/<year>/. The saved files were produced before the writer changes below; they have not been rewritten.

## File contract and baseline

| Check | Saved output |
| --- | --- |
| Years with feedback | 2020, 2021, 2022 |
| Crop rows per year | 392: 28 countries × 14 PLUM comos |
| Wood rows per year | 28: one per country |
| Duplicate country/como crop rows | 0 |
| Crop feed exceeding production plus net imports | 0 |
| 2020 crop production, imports, and ruminant/monogastric feed versus PLUM calibration | All 392 rows match within 0.00001 |
| 2020 wood total availability | Matches PLUM production plus net imports |

The saved production.csv files omit FishFeed. The newer `plumv2-master` reader requires it, so the writer now emits FishFeed=0.0; the PLUM domestic.txt used for calibration has no fish-feed quantity. This is an explicit assumption, not a recovered PLUM baseline amount. The intended stable `plumv2-code` reader accepts both versions of the file and ignores the extra FishFeed column.

The saved wood_harvest.csv files set NetImportsExpected=0 and place total wood availability in Harvest. The calibration has nonzero wood net imports in 25 of the 28 coupled countries. Those saved files are historical and have not been regenerated.

The writer now computes net imports from the current PLUM quantity target and CRAFTY feedback, using PLUM's sign convention (positive means imports; negative means exports). For crops, the target is current `domestic.txt` Production + Net_imports, and exported NetImportsExpected = target - CRAFTY-reconstructed Production. For wood, the target is current `wood.txt` RoundwoodDemand + WoodfuelDemand. The service matrix represents wood availability rather than harvest, so the writer converts CRAFTY-reconstructed wood availability to Harvest using the fixed 2020 PLUM harvest/availability ratio; wood NetImportsExpected = demand - Harvest. This preserves the 2020 harvest/import split while allowing both production and trade to vary in later years.

The yearly done marker is written only after both CSV writers finish. CRAFTY now checks country, como, and quantity completeness before writing those files. A failed check leaves no new done marker.

## Reverse-mapping reconciliation

The inverse mapper sends PLUM como quantities that approximate the anchored service targets. It cannot always reproduce every service target because multiple services share one como. Reapplying the saved country-specific matrix to the saved feedback files gives:

| Year | Country-service pairs | Largest absolute difference | Sum of absolute differences |
| --- | ---: | ---: | ---: |
| 2020 | 336 | < 0.000000000001 | < 0.000000000001 |
| 2021 | 336 | 10.2146 | 110.3961 |
| 2022 | 336 | 18.5655 | 175.2022 |

For the United Kingdom in 2021, wood maps 65% to Hardwood and 35% to Softwood. The anchored targets are Hardwood 19.6775 and Softwood 0.4439. The sent wood quantity reconstructs Softwood 10.6585. One wood quantity cannot meet both targets while the 65/35 split stays fixed. The regularized inverse therefore sends a feasible compromise. This is a model-representation limit, not a CSV arithmetic error.

## PLUM source version compatibility

The intended stable `LandSyMM/plumv2-code` source recognizes all 14 comos in every saved CRAFTY country file. Its CRAFTY production reader accepts the saved six-column file and the updated seven-column file. It previously ignored `wood_harvest.csv`; the stable reader has now been updated to load each country's Harvest and NetImportsExpected before recalculating wood prices and demand. The newer `LandSyMM/plumv2-master` source is a different schema: its CropType enum does not recognize oilcropsNFix, starchyRoots, fruitveg, and sugar, and it contains more detailed types instead. That incompatibility applies only if coupling is switched to the newer version.

The currently configured CRAFTY run uses wait_for_plum_done: false and replays existing PLUM output. Its successful completion does not establish that PLUM consumed the feedback files.
