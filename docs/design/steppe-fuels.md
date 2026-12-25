# Steppe fuels

Status: built 2026-12-25 (claude/stored-food-spread); checked (fm1225), see "As built".

## Why

On the steppe and the shrubland, bands empty out from the moment they are placed. Mediterranean woodland bands drift
onto the steppe and die there. Tracing it on fresh worlds of 31 years (fp1225, world 1 / world 2) and on the settled
w1218 worlds (fu1225):

- **Not the cold.** The week's odds of dying of exposure on the steppe are about 0 in every month on both sets of
  worlds, with 1.5 per 1,000 in one month of one world. Steppe bands keep a fire of 0.6–0.9 of a cooking fire, and
  shelters of 1.4–1.6. Even the coldest months average 2–10 °C at their camps. Earlier traces said exposure killed 0.10 of
  steppe people a year, but no longer.
- **Hunger.** In the lean year, steppe bands get 88–89% of the food they want, against 104–115% in the forest and the
  Mediterranean woodland. Hunger kills 51–112 of every 1,000 steppe people a year, against 4–16 in the forest and 1–21 in
  the woodland. All deaths come to 79–194 per 1,000 a year on the steppe, against 31–42 in the forest.
- **Time spent on fuel.** Steppe bands spend 29% of their days fetching firewood. The forest takes 7%, the Mediterranean
  woodland 15% and the shrubland 25%. The days fetching wood are taken from foraging.

So the steppe's fuel costs time rather than lives, and that time costs food.

## What the model does now

- **One fuel.** A band's hearth burns dead wood only, from the trees and scrub about its camp. `woodCover(p) =
  min(1, (tree + shrub) / 3)`, in kg/m². At cover 1, a person gathers `FUEL_A_DAY` 25 kg a day. At less, they gather
  proportionately less, and the band spends at most `FUEL_MOST` 0.5 of its days on it (`fetchFuel`, `fuelShare`).
- **Who reads the cover.** The same cover sets:
  - the time asked for fuel (`fuelAsk`);
  - the fire the band keeps (`fireOf`) and the fire it expects at other places (`fireAt`);
  - what a camp is worth (`campFactor`);
  - the nets' FIREWOOD input (`HexPeople`).
- **Dung and litter lie unused.** Grazers' and browsers' dung, and dead grass and leaves, join the litter on the ground
  each step (`SmallLifeSoil`). There they rot by warmth and wet. On the dry steppe they rot slowly, so the litter there
  stands at 0.26–0.35 kg/m², two to three times the trees and scrub (0.31–0.40 kg/m²).

Per country, area-weighted, kg/m² (fu1225, world 1 / world 2):

| Country | Trees | Scrub | Litter | Hearth cover now |
|---|---|---|---|---|
| Temperate forest | 10.2 / 10.6 | 0.24 / 0.22 | 0.76 / 0.71 | 1.00 / 1.00 |
| Mediterranean woodland | 1.54 / 1.61 | 0.16 / 0.11 | 0.53 / 0.43 | 0.56 / 0.57 |
| Open woodland | 1.78 / 1.73 | 0.08 / 0.03 | 0.56 / 0.47 | 0.62 / 0.58 |
| Shrubland | 0.08 / 0.10 | 0.77 / 0.63 | 0.52 / 0.44 | 0.28 / 0.24 |
| Steppe | 0.18 / 0.24 | 0.13 / 0.16 | 0.33 / 0.26 | 0.10 / 0.13 |
| Semi-desert | 0.40 / 0.54 | 0.03 / 0.01 | 0.20 / 0.18 | 0.14 / 0.18 |

Bones lie at about 0 everywhere, so they're no fuel here.

## The change

Campfire fuel is everything dry and dead that burns, wherever it lies. It is no new structure and no new choice: one
definition, read the same in every country.

```
fuelCover(p) = min(1, (tree + shrub + GROUND_FUEL × dryLitter) / 3)
dryLitter(p) = litter × litterDry,   litterDry = 1 − Air.wet(the step's rain), 0 under lying snow
```

- **`GROUND_FUEL` 0.5, an estimate.** A kg of dung pats and dry grass is slower to gather than dead branches, burns
  faster and gives somewhat less heat. Dung gives about 15 MJ/kg against wood's 18 (from memory, unchecked), and grass
  less again.
- **Wet litter does not burn.** The litter counts only as far as the step's rain left it dry, by the rule that wets
  clothes out in the weather (`Air.wet`). Surface litter dries in hours to days. Under lying snow, none counts. A first
  version read the soil's water, wet whenever the soil was half full. That left the steppe's litter wet all through its
  rainy winter, when fires are wanted most. Steppe cover rose only from 0.10 to 0.11 then, and fuel days fell only from
  29% to 27% (fl1225).
- **Every reader takes the same cover:** fetching, the fire kept and expected, a camp's worth, and the nets' FIREWOOD
  input.
- **Burning takes from what is there.** What a band burns comes out of the trees, the scrub and the litter, each by its
  share of the cover. The litter taken weighs 1 / `GROUND_FUEL` times its wood's worth. All of it goes to the books'
  "burnt" flow.
- **Realistic before the Neolithic.** Dung eked out wood in an Epipalaeolithic firepit at Abu Hureyra in Syria (Smith et
  al. 2022, PLoS ONE; Dudgeon 2023, Veg. Hist. Archaeobot.). It may have come from wild sheep held near the dwellings. At
  Upper Palaeolithic Abri Pataud only two or three pieces of dung were found (Braadbaart et al. 2020). Dry grass, brush
  and dead shrub were burned widely, from memory.

Expected cover and fuel days, with the ground dry and the same want:

| Country | Cover now | With dry litter | Share of days on fuel now | Expected |
|---|---|---|---|---|
| Steppe | 0.10 / 0.13 | up to 0.16 / 0.17 | 29% | about 18% |
| Shrubland | 0.28 / 0.24 | up to 0.37 / 0.32 | 25% | about 19% |
| Mediterranean woodland | 0.56 / 0.57 | up to 0.65 / 0.64 | 15% | about 13% |
| Temperate forest | 1.00 | 1.00 | 7% | 7% |

The gain falls where wood is thin, without any country named: where trees alone fill the cover, the litter adds
nothing.

## What it touches

- **Fuel:** `PeopleWarmth.kt` (`woodCover` → `fuelCover` and `dryLitter`, and `fetchFuel` takes from the litter too).
- **Its readers:** `GroupWorld.campFactor`, `HexGroups.fireAt`, `HexPeople` (the FIREWOOD input) and `CensusBands`.
  `HexSmallLife.litter` is read and lowered, under the books.
- **Litter and soil.** A band of 20 burns about 20 kg a day, which is small against the steppe's litter. At 0.3 kg/m²,
  a 100 km² hex holds about 30,000 t of litter. Soil animals and decay would hardly notice.
- **The nets' input.** FIREWOOD changes meaning, from wood to all fuel. The ways net learns on it, so tonight's training
  should run on this.

## Checks

1. Fresh worlds, 31 years, both worlds, against fp1225 (the delayed start, with mast and seed counted). Watch:
   - per country: people, the share of days fetching firewood, the fire kept, lean-year food got and hunger deaths;
   - litter and soil organic matter on the steppe;
   - grazers, ground birds and soil animals, which live on the litter or its decay, for any change.
2. Whether the Mediterranean woodland still drifts onto the steppe, and whether those bands now live.

## Not in this

- Bones as fuel: the model's bones stock is about 0.
- A mobile steppe life, which needs bands that choose their home: the next design.
- Steppe game or plant food: if steppe bands still go hungry with their days back, the food comes next.

## As built

Checked on fresh worlds of 31 years, world 1 / world 2 (fm1225), against the delayed start alone (fp1225):

| | Delayed start | With dry litter |
|---|---|---|
| Steppe people, years 6 / 12 / 18 / 24 / 30, world 1 | 3,087 / 2,570 / 2,322 / 1,900 / 1,098 | 3,942 / 3,235 / 2,815 / 2,672 / 1,528 |
| Steppe people, same years, world 2 | 1,141 / 2,084 / 1,804 / 1,458 / 1,080 | 1,692 / 2,422 / 2,433 / 2,000 / 1,437 |
| Steppe lean year, food got of want | 89% / 88% | 97% / 96% |
| Steppe hunger deaths, per 1,000 a year | 74 / 51 | 16 / 47 |
| Steppe deaths of all causes, per 1,000 a year | 194 / 79 | 51 / 68 |
| Steppe hearth fire fed | 84% / 76% | 90% / 87% |
| Steppe share of days fetching fuel | 29% / 33% | 26% / 30% |
| All people, last 5 years | 18,139 / 18,364 | 19,274 / 19,083 |

- Steppe bands keep a bigger fire for about the same days, rather than taking days back.
- They eat better and die less. The steppe holds 25–40% more people through the years, but it still declines over the 30
  years.
- The Mediterranean woodland and the forest hardly change.
- Animals change by 0–3%, with lynx −7% on world 2 and hippo ±7%, the rare kinds most. No knock-on through the litter.
