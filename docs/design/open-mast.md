# Mast that open-grown trees bear: a proposal

Written 20 Dec 2026 after the seasonal spread (#878, [seasonal-spread.md](seasonal-spread.md)) drew bands from the
woodland and steppe into temperate forest. It is a proposal for Olli to mark up.

**Status (20 Dec 2026):** built on `claude/forest-draw` (local) at `OPEN_CROWN` 2.8, `TREE_BEARING` 13.7. Checked on the
PC from w1218-2 at year 30 against main 0099de6a, nets night1218-kept-last (`runs/mast1220`):

- **Mast, one year, same weather:** temperate forest +6% (6,734 -> 7,163 kg/km²), Mediterranean woodland ×2.1, open
  woodland ×1.6, steppe ×2.7.
- **Boar, ten years, two weathers (heads a km²):** temperate forest 5.0 / 7.7 -> 5.2 / 8.2 (holds); Mediterranean
  woodland 1.0 / 1.4 -> 2.2 / 3.3; open woodland 1.1 / 1.7 -> 1.9 / 2.9; steppe 0.08 / 0.06 -> 0.40 / 0.59. Woodland
  stays well below the forest and within 0.2–15. Bears, roe, aurochs and the big cats unchanged; wolves in the
  Mediterranean woodland +20%.
- **People, ten years:** totals the same (23,736 / 25,629 -> 23,734 / 25,604). Mediterranean woodland 1,263 / 1,405 ->
  2,031 / 1,650 (from 1,526 at the start); temperate forest 20,878 / 22,448 -> 19,874 / 22,185; steppe and open
  woodland within noise.

## Why

The record ([natufian-country.md](natufian-country.md), sections 2 and 4) says closed forest gave foragers less food than
open woodland: a closed canopy puts its crop out of reach and has "fewer, less heavily fruiting nut trees per hectare
than an open parkland where trees get full light and crop heavily". Forager densities are low in closed forest and
highest in oak woodland (Binford 2001, Kelly 2013). In the model it is the other way round. The `country-food` probe on
w1218-2 at year 30 (main with #878):

| Kind of country | Share of land | People per 1,000 km² | Mast, kg/km² a year | Canopy | Catchable game, kg/km² |
|---|---|---|---|---|---|
| Temperate forest | 56% | 58 | 7,139 | 0.84 | 355 |
| Mediterranean woodland | 11% | 24 | 2,995 | 0.36 | 270 |
| Open woodland | 8% | 9 | 2,719 | 0.38 | 194 |
| Steppe | 16% | 13 | 511 | 0.06 | 563 |

Game does not draw people into the forest: the steppe has more. Mast does. Mast is about 27% of what bands eat, and
since #878 it is a large part of the pull on a band's time (a fifth to nearly half at forest homes, by season).

The cause is one line (`HexFood.treeBearing`). Each place bears mast in step with the ground under its tree crowns
(`HexPlants.treeLight`), times its share of food-bearing trees, times `TREE_BEARING` (15):

- The more the crowns close, the more mast. A closed forest bears about 2.4 times what open woodland of a third of the
  cover does.
- `TREE_BEARING`'s own sources say otherwise: managed holm-oak dehesas bore 250–700 kg/ha (Gea-Izquierdo et al. 2006),
  about what closed oak stands in Moravia bore (182–667 kg/ha, Zeman et al. 2016). Per hectare, open woodland bears
  about as much as closed forest, because an open-grown tree's crown is in light all round and crops far more for its
  size.

## The change

Each crown bears more the more open the stand around it: a crown's bearing rises as the canopy opens, and falls as it
closes. In `treeBearing`, with L the crown cover (`treeLight`, at most 1 − `GAP_SHARE` = 0.9):

    bearing = TREE_BEARING × food-tree share × L × (1 + OPEN_CROWN × (1 − L / 0.9))

- **`OPEN_CROWN` = 2.8**, an estimate. It is set so that open woodland of 1.5 kg/m² of trees (L ≈ 0.35) bears about
  what closed forest of 10 kg/m² (L ≈ 0.87) does per area, as the dehesa and Moravian figures say. An open crown then
  bears about 2.5 times what a closed-forest crown does.
- **`TREE_BEARING` from 15 to 13.7**, so that closed forest keeps its sourced level (about 200 kg/ha before the year's
  crop and losses).
- The year's mast crop, the food-tree shares by climate, `mastKept`, and the eating and rotting of mast are unchanged.
  So is the one place that calls `treeBearing`.

This is a new rule for how trees bear (the mast a crown bears depends on the stand around it), so it is a proposal.
No switch.

### What it should do, by the numbers above (place means; real places vary)

| Kind of country | Canopy | Mast now | Mast after |
|---|---|---|---|
| Temperate forest | 0.84 | 7,139 | about 7,700 (+9%) |
| Mediterranean woodland | 0.36 | 2,995 | about 7,400 (×2.5) |
| Open woodland | 0.38 | 2,719 | about 6,600 (×2.4) |
| Steppe | 0.06 | 511 | about 1,700 (×3.3) |

- **Forest loses its lead in mast** without losing mast itself. Woodland draws bands back by the same pull that took
  them.
- **The steppe gains scattered pistachio and almond.** About 17 kg/ha a year is still little, but it falls in autumn,
  when steppe bands now leave for the mast.
- **More mast feeds more boar and bears in the woodland.** Animals take 10–19% of the mast that falls and small life
  25–51%. See "Boar" below.
- The forest keeps what else draws people there: its rivers (67–70% of forest bands live on one and fish is a fifth of
  their food) and its steady lean years.

## Boar

Boar have been balanced around this crop before:

- **#873 (16 Dec):** grubs held to what boar dig, more greens. Forest boar 1.2–4.2 a km² in those runs.
- **c85e8a41 (12 Dec):** the crop by crown cover, not tree mass. Mediterranean woodland boar 0.22 -> 0.55 a km²,
  temperate forest 5.4 -> 5.5.
- **The 10 Dec notes** (`docs/notes/2026-12-10-boar-food-limits.md`): Mediterranean boar collapsed below the field range
  when they had to search for mast, then 0.4 g/m² a year against the forest's 2.3.
- **Olli (20 Dec):** too many boar in open woodland was a problem before. Pushing boar out of the forest was something
  we tried to avoid.

Boar now (w1218-2 at year 30, density report, heads a km² over the country; 90th percentile of places in brackets):
temperate forest 5.6 (15.6), open woodland 1.0 (1.9), Mediterranean woodland 0.8 (2.2), steppe 0.04. The field band is
0.2–15 (European camera-trap counts, #800).

What the change may do to boar:

- **Forest mast stays about where it is (+9%),** so forest boar keep their food. They can still leave: residents move
  toward food a head, and the woodland would offer 2.4–2.5 times its mast today.
- **Open and Mediterranean woodland boar would rise,** perhaps several-fold, on the mast alone.

So the change is acceptable only if:

- **Forest boar hold:** no more than about a fifth below today's 5.6 a km², with forest still where most boar live.
- **Woodland boar stay modest:** within the field band, and well below the forest's density per km².

If woodland boar run too high, the first lever is a smaller `OPEN_CROWN`: at 1.4, open woodland bears about 1.6 times
today's mast, not 2.5. That still halves the forest's lead in mast for people. A second is the share of food-bearing
trees in open woodland (0.3, a guess in `foodTreesOf`).

## Rejected ways

- **Lower the forest's food-tree share.** It would cut forest mast, but by a share the record does not give, and it
  would not make open crowns bear more, which is what the sources measure.
- **Make mast fall with canopy outright** (bear by open ground, not crown cover). That gives a treeless steppe the most
  mast per tree.
- **Lower closed forest below its sourced level.** The Moravian figures are its own measured range.

## Other forest costs in the record, for later

The model has cover slowing walking (`COVER_GOING`), small game hiding in cover (`HIDING_KG`, `HIDING`), and canopy
shading the herbs (forest herb layer 0.012 kg/m², steppe 0.083). Not yet in it, each a mechanism to propose on its own:

- **Big game harder to find in cover.** The record says forest ungulates are solitary and harder to locate; today
  only animals under 70 kg hide.
- **Ambush risk to people rising with cover.** Leopard and lion attack from cover (Treves and Naughton-Treves 1999).

## Checks

1. **`country-food` on w1218-2 at year 30**, a minute on the PC: mast by kind of country against the table above.
2. **Ten years on katastrofialue** from w1218-1/2, two weathers each, against main, with the next nets:
   - people and deaths;
   - `country-flow`: where homes drift;
   - `camp-trace`: settled and mobile shares and time away by country;
   - KindDensity and LimitsCheck, above all boar by kind of country against the bounds in "Boar", and bears and the
     other mast eaters.
   - If boar fail, again with `OPEN_CROWN` 1.4.
3. **A training** after it, if it moves people much.
