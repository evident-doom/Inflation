# Session report 2026-12-09/10: what limits boar, and food that does not bind

Branch `claude/hunger-by-country-1796830988`, PR #867 (draft, head 38edb8e7, base main d6eef06 = #865). Nothing merged. All runs on the pod (two replicates, 10 y from settled year-150 boar1209 ctl saves); I wrote code and specs only.

## Questions from Olli, in order
1. Big picture: why is boar the staple prey, who competes with it in real life?
2. Which parts of boar's diet actually limit it?
3. Taking away 90% of any food changes nothing: what is missing (unmodelled eaters, no cost of searching as stocks thin)?
4. Build patchy-food intake curves, general for all collected foods; add fruit eaters; fix roots.
5. Hard caps on small life are bad: populations should fluctuate (agreed; parked until #867 is done).

## Findings (outputs in /mnt/project-files/: boardiet1209, hungercountry1209, boaryoung1209, boarbooks1209, boarsettled1209, mastkept1209, foodsweep1209, foodfates1210, fruitguild1210, saturation1210-*, patchy1210, roots1210, roots2_1210, medboar1210)
- Settled saves: boar rise 12-25%/y, hunger 29-38% of deaths, mostly Jan-Mar; temperate forest 6.6-8.3/km2 (field 0.2-15). The old ctl0.sav crash (hunger 70%) was a non-settled save. Books close within ~1%. Modelled hunger odds stay 9-30% above the ledger, cause untraced.
- mastKept 0.7/0.5: boar -8/-13%. Mast alone does not regulate boar.
- Food sweep (foodAccess): grass=0 removes open grazers, browse=0 removes elk/roe and cuts boar ~30%, mast=0 boar x0.63, fruit=0 only ostrich, roots=0 nothing. Any food at 0.1 changes nothing: eaters use under a tenth of each stock.
- Food fates: herbs 43-50 Mt/y (residents 5%), browse 9.5-10 (residents ~29%), fruit 0.13 (residents 54-59%), mast 3.3-4.6 (small life 34-38%, residents 15-16%), roots 0.7-1.0 (small life 52-64%, residents 2-3%).
- Intake saturation: grazers sit on the flat top of the curve (standing 3-6 half-saturations); roots stock 0.2-0.8 g/m2 vs digging half-saturation ~100 g/m2, so boar roots intake ~1% of need.
- Fruit guild (tree fruit share 0.15, rodents and songbirds eat fruit): big kinds within 3%, no density left its field range. Null for regulation.
- Patchy food (patchy1210): pick (fruit/mast search) boar x0.69-0.72, bear/wolf/lion/ostrich down; patch (grass/browse) grazers -13-19%, boar unchanged. Grazers did not leave the flat top (probe may not show the averaged curve). Caveat: patchy `off` arm does not reproduce the fruit-guild `new` arm (boar 1629/2299k vs 1853/2560k), cause not found.
- Roots (roots1210): rootsShare x3/x10 gives boar +4-20% but standing roots stay far below 5-50 g/m2; diggerMost null. roots2_1210: rootsPick/rootsGiveUp (new keys, default 0) boar 0.97-1.09 of ctl: null. Soil and small life take 63-72% of roots in every arm.
- Mediterranean woodland boar (medboar1210): pick drops it 0.7-1.0 -> 0.07-0.11/km2 (below 0.2) in the first autumn. Mast crop there is 0.4 g/m2/y vs 2.3 temperate; boar fed Q3 0.71 -> 0.56, hunger deaths x2.8, births x0.29. Standing mast is higher with pick: boar just do not find it (take 1% vs 12-15%). Patchiness and roots irrelevant.
- Code reading: search for roots, mast and fruit is independent per food (own caps digMost/pickMast/pickFruit), not divided; this matches Olli's view that searching overlaps. Handling time (digging 0.2 d/kg, picking 0.05) is not shared either. Search areas (roots 50 m2/d, pick 500 m2/d) are small next to a boar's daily walk.

## In PR #867 (all keys config-only)
mastKept (1), foodAccess, treeFruitShare 0.15, patchSpread 0.6, rootsSpread 2, patchWear 1, pickM2PerDay 500, rootsShare 0.03, diggerMost 300, rootsPick 0, rootsGiveUp 0; patch-averaged intake (Patchiness.kt); fruit/mast pick curves; rodents and songbirds eat fruit; probes HungerByCountry, KindBooks, FoodFates, IntakeSaturation. Tests that needed edits: SavedStateTest (fruit still), StocksTest (patchWorn memory). Not run by me on the final head; pod ran StocksTest, HexSnapshotTest, SavedStateTest on 38edb8e7 (pass); CI clean.

## Open / next (not started)
1. Check the tree crop per m2 against field data (oak mast 182-667 kg/ha/y is 18-67 g/m2; model 0.4 Mediterranean, 2.3 temperate). Likely root cause of the Mediterranean collapse and the thin supply (inferred).
2. Rework search as one covered ground per animal shared by all foods; handling stays per food. Raises pick/root search areas.
3. Before merging #867 pick/patch must not push Mediterranean boar below range; do not default-on until then.
4. Soft limits for small life (Olli 12-10 "all at once", then "finish 867 first"): replace capped() 3000 on rodents/diggers/insects, 100 pollinators, HERP_MOST, HARE_MOST/hyrax and fixed birdCapacity with food- and density-dependent death so stocks fluctuate.
5. Trace roots sink in small life (63-72%); trace modelled-vs-ledger hunger gap; songbird fruit take not shown by any probe.

## 2026-12-12: the tree crop checked, and pollination taken off it

- Field: mature European oak stands very roughly 100-300 kg/ha of acorns a year (several studies), Spanish holm oak dehesas 250-700 (Gea-Izquierdo et al. 2006). The model's Mediterranean woodland bore some 11 kg/ha in an average year: trees of 1.3-1.5 kg/m2 against 10.7 in temperate forest, and the crop goes by biomass.
- Changed: the trees' crop no longer goes by insect pollination (oak, beech and hazel are wind-pollinated); the shrubs' fruit still does. Also the two layering failures of LayersTest (ROOTS_SHARE and DIGGER_MOST moved into Tuning's defaults).
- Run: boar1209 ctl saves (year 150), 10 years, two replicates, old against new. Tree crop over 11 further years: temperate forest 7.5 -> 11.7 g/m2, Mediterranean woodland 1.3 -> 2.9. Boar +33% over the map; Mediterranean woodland 0.09 -> 0.22/km2, temperate forest 4.1 -> 5.4; roe +2%, wolf +10%, lion +11%, people +5%.
- Tried and dropped: 5x the crop of the dry-group trees (MastTrees.DRY). Mediterranean reached 14 g/m2 and boar 1.44/km2, but about half of "temperate forest" trees are in that group too, so its crop rose 5x (38 g/m2) and boar 120% over the map.
- Then, agreed: the nut crop follows crown cover (HexPlants.treeLight), not tree biomass; TREE_BEARING 15 kg/m2 of fruit-bearing weight per share of ground under crowns (was 1.25 per kg/m2 of trees). Same run: average-year tree crop temperate forest 164 kg/ha (pollination change alone 167), Mediterranean woodland 66 (24; 11 before both). Boar/km2 Mediterranean 0.55 (0.22; 0.09), temperate 5.5 (5.4; 4.1); whole map +38% (+33%); roe +5%, wolf +15%, lion +16%, people +6%, wild goat -5%. Nominal limits out as before.
- Open: the Mediterranean crop is still under the managed dehesas (250-700 kg/ha); temperate boar 5.5/km2 is high against Bialowieza's 2.2-4.3.
