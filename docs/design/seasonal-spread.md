# A band's spread that follows food in season: a proposal

Written 20 Dec 2026 after the camp probe (`src/probes/kotlin/inflation/tools/CampTrace.kt`, `runs/camp1219/season.txt`,
world w1218-2 at year 30, nets night1218-kept-last). It builds on [band-flow.md](band-flow.md) and keeps Olli's
decisions of 8 Nov ([band-movement-removal.md](band-movement-removal.md)): the band's home moves only by drift and
budding, and its day-to-day movement stays invisible to the home. It is a proposal for Olli to mark up.

**Status (20 Dec 2026):** built on `claude/camp-probe` (local): `hexFoodNow` counts every food as a stay takes it
(`GAME_TAKEN_STAY` … `FISH_TAKEN_STAY`, replacing `GAME_TAKE`, by energy), roots only as they can be dug. The take
shares are fitted on w1218-2 so that in temperate forest the pull at loose bands' homes splits as they eat: game 0.47
(eaten 0.46), fish 0.21 (0.19), plants 0.32 (0.31). One year (`runs/camp1219/seasonal2.txt`, against `season.txt`):

- Time away now follows the year; months from the winter solstice, lowest about May–July, highest October–February.
  Bands not living fixed, against before: steppe 0.31–0.72 (was 0.30–0.36), open woodland 0.46–0.75 (0.26–0.47),
  Mediterranean woodland 0.47–0.61 (0.45–0.59), temperate forest 0.55–0.66 (0.52–0.60). Living fixed, Mediterranean
  woodland 0.17 in summer to 0.53 in winter.
- Steppe bands stay on the steppe in spring and early summer (seed and finds are a third of the pull there then) and go
  out in autumn and winter, to the mast. Not living fixed, they are now away more than fixed ones (0.56 / 0.50; before
  0.33 / 0.34).
- Fixed bands are away more in general (temperate forest 0.35, was 0.26), which may lower what houses are worth to them.
- People, bands, settled and fixed shares within one year are as before.

Ten years from year 30 on w1218-1/2, two weathers each, against main (`/runs/seas1220`, `/runs/flow1220` on the pod):
people within 0.2% of main, children reaching 15, years left at 15 and hunger deaths within weather noise; camp moves
2.73 -> 2.90 a year, ground 640 -> 660 km². Homes drift from Mediterranean woodland, open woodland and steppe to
temperate forest (net, people over the four runs: -2,695, -530, -97 and +3,506, against main's -297, +271, +1,702 and
-1,922); bands there do not die out more (fewer cease than on main). Steppe loses people within bands and by bands
dying out in both arms; on main drift refilled it. Fresh worlds at 1x people, 30 years (`/runs/sweep1220`): people
+29% (seed 1) and +7% (seed 2), the extra all in temperate forest; outside it +5% and -5%. Olli (20 Dec): better
estimates let people find the best spots; with few people the forest fills first and livable but poorer country stays
empty. Merged; a training on it follows.

## Why

For the Natufian balance (Olli 2026-12-19: first the settled and mobile shares and camp moves; [natufian-country.md](natufian-country.md)
is the record), mobile bands should follow foods that come in season, while bands where food lasts all year stay put.
In the model, mobility shows as a band's time spread over its home hex and the six beside it (`Band.spread`). The
probe found:

- **The spread does not follow the seasons.** The time away of bands not living fixed is flat through the year:
  temperate forest 0.52–0.60, Mediterranean woodland 0.45–0.59, steppe 0.30–0.36, open woodland 0.26–0.47.
- **Steppe bands range least, the reverse of the record.** Their home hex is richer a head than almost every hex
  beside (5.0 of 5.9 poorer; best beside 0.93× home). The costs of a stay are lower there than in the forest.
- **Woodland bands are away half the time** because hexes beside have about 1.5× the food a head, not because of the
  season.

The cause is what the pull counts. `flowSpreads` compares food a head in each hex beside with home's, from
`hexFoodNow` (PeopleSpread.kt). That counts only:

- game that can be caught (`preyHere × GAME_TAKE`, since removed);
- the whole standing root stock (`fauna.food.roots × ROOTS_TAKEN`), even when the ground is frozen or baked and the
  gatherers cannot dig;
- fish.

It leaves out fruit, mast, grass seed and small finds, which are most of what bands eat (plants are 62–71% of the
diet). The root stock barely changes over the year. So the pull sees no seasons, apart from herds passing through.

## The change

`hexFoodNow` becomes **the food a band could take in a hex over a stay** (`t.bandFlowWeeks`, 4 weeks), from what
stands there this week. It counts every food the gatherers and hunters take, each weighed by its energy
(`Nourishment`), so that a kilo of acorns and a kilo of meat are counted as the food they are:

| Food | Counted now | Proposed |
|---|---|---|
| Big game | catchable stock × `GAME_TAKE`, a year | the same, over a stay |
| Roots and bulbs | whole stock × `ROOTS_TAKEN` | what can be dug this week (`HexFood.diggable`: none frozen, less baked) × `ROOTS_TAKEN`, over a stay |
| Fruit | not counted | ripe fruit standing × a take share for a stay |
| Mast | not counted | fallen mast standing × a take share for a stay |
| Grass seed | not counted | ripe seed standing × a take share for a stay |
| Small finds | not counted | finds standing × a take share for a stay |
| Fish | `hexFish` | the same, over a stay |

Each is weighed by the place's suitability for people (`startWeight`), as now.

- **Fruit, seed and finds** ripen and spoil within weeks, so what stands this week is about what a stay can take.
- **Mast** lies for months, so its share is smaller.
- **The take shares are new estimates, to tune**, one constant per food beside `GAME_TAKE` and `ROOTS_TAKEN`. No new
  switch.

Nothing else changes:

- the cost of a stay (`spreadCost`: the walk, the stores, the houses);
- the softness (`SPREAD_SOFTNESS`);
- the pace (`bandFlowWeeks`);
- the half-year lasting spread (`LASTING_DAYS`).

Since the home drifts by the lasting spread, a band that spends autumn among the oaks and spring on the steppe keeps
its home. Its time swings over the year but its home does not chase the seasons. That is the seasonal round inside
one hex and its ring that we agreed is enough.

Part of this is a fix, not a new mechanism: counting roots the gatherers cannot dig is a fault. Counting the plant
foods they do take is the new part, and it is why this is a proposal.

## Rejected ways

- **Each band remembers which hex is good in which month** (as `monthSupply`, but per hex). This needs more state on
  every band and a remembering rule. The "my places" planner code went this way and does nothing. It may be worth a
  try later if foresight is wanted, for example walking to the oaks before the mast falls.
- **Read the band's own foraging returns per hex** from `ForageOffers`. These follow the band's own split of effort,
  so the spread would feed on itself: more time in a hex, more food taken there, more pull.

## What it should do, and how to check

Expected, if it works:

- **Time away swings with the year:** out to the mast and fruit in autumn, to the seed stands in early summer, to the
  steppe after the winter rains (finds, game).
- **Bands with houses** are drawn out in the rich season but stay mostly at home.
- **Steppe bands** range more where seasonal foods lie beside them. This is not certain: if their home hex is simply
  richest in every month, they still stay. The probe would then show it.
- **Whether houses still pay.** Houses count time at home (`homeTime`), so a band out more of the year builds less.
  For the Natufian pattern, that is right on poor, swinging ground and wrong in the rich woodland. The check must
  look at it.

Checks, cheapest first:

1. **One year on w1218-2 with the camp probe**, about a minute on the PC. Look at time away by month and country, the
   pull's terms, and settled and fixed shares. Also the cost of a step (one more pass over the places of each band's
   ring, as `hexFoodNow` already makes).
2. **Ten years on the PC** (under 30 minutes) from the same world, against main on the same world:
   - people and deaths, by cause;
   - camp moves and ground ranged;
   - houses;
   - settled against mobile, by country;
   - plant share.

   No A/B gate on the fix part, but the numbers are read before a PR.
3. A training is for Olli to call, if it shifts people much.

## Open questions for Olli

- **Fix part apart?** Should the fix (roots that can be dug) go in on its own first?
- **Herds:** is counting herds as they stand now enough (they already make the pull seasonal where they pass), or
  should a band also be drawn to where a herd is coming?
