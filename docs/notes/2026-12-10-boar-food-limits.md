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
