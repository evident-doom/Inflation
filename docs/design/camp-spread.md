# The camp where the band is: conditions that follow the spread

Status: built 2026-12-25 on `claude/camp-spread` (uncommitted); checked in cs1225, results at the end. It builds on [band-flow.md](band-flow.md) and
[seasonal-spread.md](seasonal-spread.md), and keeps Olli's decision of 8 Nov 2026
([band-movement-removal.md](band-movement-removal.md)): no hex jumps; the home moves only by drift and budding.

## Why

Before designing a home move, Olli asked what a band would actually gain by changing hexes (2026-12-25). Probes on the
fresh-world saves with the fuel change, one year sampled monthly, world 1 / world 2 (`ReachGain`, `HazardSpread`,
/runs/rg1225):

- **The spread already moves the band's foraging.** Bands spend 37–67% of their time in the six hexes beside their
  home (`Band.spread`), and their foraging and hunting follow that time (`ForageOffers`). Better ground two hexes out
  shows in a quarter to half of band-months in every country alike, mostly because empty hexes look rich a head.
- **The camp itself does not move.** Everything about the camp is reckoned at the home's place, wherever the band's
  time is:
  - the hearth's fuel (`fetchFuel`, `fireOf`, `fuelAsk`, `fuelMost`);
  - the air its people keep warm in, and the food that warmth takes (`airAt(g.place)` in the week's warmth);
  - its water (`thirstWeek`);
  - the week's hazards (`placeHazards`: exposure, heat, thirst, outbreak, fire, flood, snow).

What the band's camps would meet if reckoned where they are, against at home (deaths per 1,000 grown a year):

| Home country | Fuel cover, home → over the spread | Exposure | Thirst | Snow, flood |
|---|---|---|---|---|
| Temperate forest | 1.00 → 0.96 / 1.00 → 0.97 | 0.0 → 4.2 / 0.0 → 4.7 | 0.0 → 0.4 / – | snow 0.0 → 0.8 / flood 0.2 → 0.2 |
| Mediterranean woodland | 0.56 → 0.56 / 0.57 → 0.58 | – / 0.0 → 20.3 | 0.0 → 0.8 / 0.0 → 0.1 | – |
| Steppe | 0.25 → 0.43 / 0.20 → 0.33 | – / 2.5 → 5.5 | 0.0 → 0.5 / 0.0 → 1.1 | flood 0.0 → 0.3 |
| Shrubland | 0.39 → 0.58 / 0.25 → 0.43 | – | 0.0 → 9.2 / – | – |
| Open woodland | 0.65 → 0.69 / 0.58 → 0.63 | – / 0.0 → 2.1 | – | – |

So the home-only reckoning errs both ways:

- **Too poor.** A steppe band burns its home camp's scant fuel, 0.20–0.25, while 40% of its camps lie where there is
  more. That is part of why steppe bands spend 26–30% of their days on fuel.
- **Too safe.** A band away in brush shelters, beyond its houses and further from water, meets the weather and the
  thirst of those camps. Today it meets none of it, so time away looks free. That is also why the spread's pull (food a
  head, less the walk and the stores) never weighs the cold of a winter away from the houses.

A home move would fix both only for the one hex it moved to. Reckoning the camp where the band's time is fixes them
over all its ground, with no jump. It fits the variable step, since the spread flows at a rate set in days, and the
record: foragers move their camps about a home range and keep a base (Kelly 1995; Binford 2001, from memory).

## The change

**A band's camps are its spread.** Each step, the band's camp conditions are its spread's share-weighted mix:

- its home's place, at the share `spread.home`;
- each hex beside, at its first place (its low ground), at `spread[d]`.

The hexes with a share under 0.05 are left out, and the rest scaled up, to keep the cost to 2–4 places a band.

Under that one rule:

1. **Fuel.** The cover a band fetches at is the mix of the places' `fuelCover`. What it burns is taken from each
   place by its share of the fuel (`fetchFuel`), and its fire (`fireOf`) and ask (`fuelAsk`, `fuelMost`) read the same
   mix.
2. **Warmth.** The week's warmth need and the exposure odds are the mix over the camps of `Band.warmth` at each one's
   air. They are not reckoned at the mean air, since cold kills unevenly.
   - At home: its houses, whole (`house`, not `homeShelter`, whose scaling by time at home this replaces).
   - Away: the brush shelters it puts up (`shelter`), no house, and the fire that camp's fuel keeps (`fireAt`).
3. **Water.** The thirst odds are the mix of `thirstOdds` at the camps.
4. **Hazards.** `placeHazards` runs at each camp, and its odds are mixed by share: exposure, heat, thirst, outbreak,
   fire, flood and snow. Hunger and the band's own sickness are the band's and stay as they are.
5. **The spread's pull sees it.** A hex beside draws the band by its food a head, less what a stay there costs
   (`spreadCost`). It now also weighs what a camp there takes against one at home (`stayDrain`), both in food:
   - the food keeping warm takes in that camp's air, under brush shelters (`warmthNeed`);
   - the share of its hands' days its hearth would take there (`fuelShare` at the hex's cover), days not foraging.

   Houses stay with `spreadCost`, so they are not counted twice. The deaths a stay would bring are not priced: the model
   has no food-worth of a life, and inventing one would be a new parameter. The cold's deaths go with its extra need.

**No new choice, switch or parameter.** The spread, its flow rate and its softness are as now. What changes is where
its consequences are reckoned. The 0.05 cut is a cost limit, not a model term.

**Not in this:**

- The band's own illnesses (marsh fever, the cough, camp fouling) stay at home. Marsh fever by camp would be the next
  step if the fresh check points at it.
- Houses, stores and caches stay at home, as `spreadCost` and `storesFetched` already price.
- The low or high ground choice in the home hex (the planner) is unchanged.
- The planners' foresight of deaths at places (`deathsAt`, `DeathWarning`) is unchanged.

## What it touches

| Part | Now | Then |
|---|---|---|
| `PeopleWarmth`: `fetchFuel`, `fireOf`, `fuelAsk`, `fuelMost` | `fuelCover(g.place)` | the camps' mix; burning split by share |
| `HexGroups` week's warmth (`g.warmth`), `GroupFood` warmth ask | `airAt(g.place)` | the mix of each camp's need |
| `HexLifeAndDeath.liveWeek`: `placeHazards`, `thirstWeek` | at `g.place` | at each camp, mixed by share |
| `Spread.spreadCost`, `flowSpreads` | walk, stores, houses | plus a stay's fuel days and its lives |
| `HexPeople` inputs: FIREWOOD, the cold | at home | the camps' mix |
| `Band.homeShelter` | house × time at home | the house, at the home share of the mix |
| `Lifeways.restless`, `BandSqueeze` and census tallies | at home | the mix (report lines follow the model) |

**Cost.** `placeHazards`, warmth and thirst run 2–4 times a band a step instead of once, on top of a step whose people
part is small beside the residents. To be timed in the check.

**The nets.** The FIREWOOD and cold inputs change meaning, from home to camps. The ways net should train on it.

## Checks

1. Fresh worlds, 31 years, both worlds, against fm1225 (the fuel change). Per country:
   - people;
   - time away, by month;
   - fuel days and fire;
   - deaths by cause (exposure, thirst, hunger);
   - houses, and the settled share.

   Expected: steppe and shrubland fuel days fall; time away falls in winter where houses are, and rises in the dry
   mild season. Whether the steppe holds more people, and whether woodland bands still drift onto it.
2. The step's time, against fm1225.
3. HazardSpread again: home and mix should agree by construction, and the census's exposure should now show the
   away camps' cold.

## As built: cs1225 against fm1225

Fresh worlds 1 and 2, 31 years, nets night1225-kept-last, pod (`/runs/cs1225`). Means over the last 5 years unless said.

| | World 1, fm → cs | World 2, fm → cs |
|---|---|---|
| All people | 19,274 → 25,119 (+30%) | 19,083 → 20,230 (+6%) |
| Temperate forest, people (a 1,000 km²) | 14,573 (46) → 18,178 (58) | 14,720 (44) → 15,000 (45) |
| Mediterranean woodland | 1,187 (19) → 2,483 (40) | 1,682 (32) → 2,473 (46) |
| Steppe | 1,570 (7.4) → 2,189 (10.4) | 1,646 (14.0) → 1,485 (12.7) |
| Shrubland | 399 → 632 | 106 → 192 |
| Open woodland | 941 → 985 | 331 → 379 |
| Forest's share of people | 76% → 72% | 77% → 74% |
| Steppe: fire fed / days on firewood (last year) | 90% / 26% → 94% / 17% | 87% / 30% → 91% / 18% |
| Steppe: food got of want | 97% → 106% | 96% → 99% |
| Steppe: deaths a person a year | 0.051 → 0.032 | 0.068 → 0.060 |
| Steppe: time away from home (a year from the end) | 46% → 44% | 37% → 47% |
| Mediterranean woodland: time away | 55% → 49% | 42% → 45% |
| Step, sum of parts | 617 → 721 ms (+17%) | 539 → 553 ms (+3%) |

- Firewood on thin-wooded ground falls to the levels of the woodland, as expected.
- The Mediterranean woodland gains most: +109% and +47%, now the densest country after the forest on both worlds.
- The forest still holds three quarters of the people; on world 1 it grows by a quarter with the rest.
- The steppe gains on world 1 and loses 10% on world 2, within what the two weathers have differed by before.
- Animals move 2–9% (lynx −4% / −9%, hippo −9% on world 2, wild boar +6% on both).
- The step's cost follows the people (world 1 has 30% more).
