# Dead wood around camps

Status: proposed 2027-01-01, not built. Olli asked for it as the third way to give people's numbers a signal from crowding
(the long-pop sweep lp0101 runs meanwhile).

## Why

Nothing people use runs short as they crowd (pg0101, fresh worlds, 40 years, x1 against x8):

- **Plants:** roots are about 30 times what people eat. What digging pays, month by month, is the same at x0.25, x1 and x8.
- **Game:** camps at x8 sit on ground with 2.4–2.7 times their country's mean game, against 1.1–1.4 at x1. Mediterranean
  game is 530 kg/km² at x8, against 440 at x1.
- **Firewood:** the hearth's cover is read from the living trees and scrub and the litter of the whole hex
  (`fuelCover`). Burning takes from the trees' biomass (`fetchFuel`), which is never short.

So a world started at 8 times the people holds 2.5–3 times the x1 numbers after 40 years, and the starting size sticks.

## What the model does now

- `fuelCover(p) = min(1, (tree + shrub + GROUND_FUEL × dryLitter) / 3)`, kg/m². At cover 1 a person fetches
  `FUEL_A_DAY` 25 kg a day. A band gives at most `FUEL_MOST` half its days to it (`fetchFuel`, `fuelShare`).
- The same cover sets the time asked for fuel, the fire kept and expected (`fireOf`, `fireAt`), a camp's worth
  (`campFactor`) and the nets' FIREWOOD input.
- What is burnt comes off the hex's trees, scrub and litter, each by its share of the cover.
- A band burns about 1 kg a person a day at the hearth plus 3 kg a week at night (`HEARTH_WOOD`, `NIGHT_WOOD`). That is
  about 0.5 t a person a year, or 13 t a year for a band of 25.

## The change

Bands burn dead wood, not the living trees, and they fetch it from a ring round their camp. That ring's dead wood runs
down as they stay and comes back as trees shed branches.

- **New state: `deadWood[p]`, kg/m², the fallen dead wood within a fetch of the camps in hex p.** It takes one value per
  hex.
  - **Input:** `WOOD_FALL` × (tree + shrub) a year. Twigs and branches shed and die at about 2–5% of woody biomass a year
    (an estimate, to check). I'd take 0.03 as a start.
  - **Rot:** `DEAD_WOOD_ROT` a year. Small dead wood decays with a mean life of about 5–15 years in temperate country,
    and longer in dry country (an estimate, to check). I'd start at 0.1 a year, faster where warm and wet, with the litter's
    own rot rule.
  - **Steady level with no people:** input / rot, about 0.3 × woody biomass. That is about 3 kg/m² in temperate forest,
    0.5 in Mediterranean woodland and 0.1 on the steppe.
- **The ring.** Each band fetches from `RING_KM2` round its camp, about 10 km² (1.5–2 km out and back in a morning).
  That is about an eighth of a hex. The bands in a hex share its rings: the area they draw from is
  min(hex, bands × `RING_KM2`). The depletion is held as the share of the steady level left in that area. So one band
  runs down its own ring, several bands in a hex run down a wider area, and the rest of the hex stays full.
- **Cover.** In `fuelCover`, the trees' and scrub's part becomes the dead wood left in the ring, scaled so that the steady
  level reads as today's cover. Nothing changes where no one has camped. The litter's part (dung, dry grass) stays as
  it is. It is already taken from a real pool.
- **Burning** takes from the ring's dead wood, not from the trees' biomass.
- **Seeding, partly active** (Olli's rule of 2027-01-01). Hexes where bands are placed at the start begin with their ring
  drawn down as far as a band's stay there would leave it (about half its steady level), and the rest begins full.
- **No new choice.** Bands already weigh firewood when they choose camps: the nets read the FIREWOOD input and
  `campFactor` reads the cover. A ring run down costs days, then food, and makes another camp look better.

## What it would and would not do (estimate)

A band of 25 takes about 13 t a year from a 10 km² ring. Against the ring's yearly fall:

| Country | Woody kg/m² | Fall into the ring, t a year | A band's take against it |
|---|---|---|---|
| Temperate forest | 10.4 | about 3100 | under 1% |
| Mediterranean woodland | 1.7 | about 500 | about 3% |
| Open woodland | 1.8 | about 540 | about 2% |
| Shrubland | 0.8 | about 240 | about 5% |
| Steppe | 0.35 | about 100 | about 13% |
| Semi-desert | 0.5 | about 150 | about 9% |

- **Steppe, semi-desert and shrubland:** a long camp would run its ring down by a tenth to a half over some years, so
  fuel days rise and camps move more. Several bands in one hex would feel it sooner.
- **Mediterranean woodland and forest:** almost no effect. Dead wood falls far faster than any band can burn it.
- **So this would not regulate the Mediterranean densities**, where x8 holds 390–545 people per 1000 km². It is a
  realistic reason to move camp in thin-wooded country, and it gives the steppe a cost of staying, which it lacks now.

The figures above are rough. If a band in fact uses only the easy fraction (dry, fallen and of a size to carry), the
effect grows by that fraction's inverse: at a fifth, steppe rings would be used up and Mediterranean ones would feel it
at about 15%. That fraction is the number to find in the record before building.

## Settings

`WOOD_FALL`, `DEAD_WOOD_ROT` and `RING_KM2` would be constants with their sources. This needs no new switch. It replaces
the old way (burning the living trees), with no toggle for it.

## Checks, if built

1. Local build and tests, with `deadWood` in the saved state (StocksTest, SavedStateTest).
2. Fresh x1 and x8 worlds, 40 years, against main: people by country, fuel days, camp weeks, and steppe hunger.
3. Settled w1202-1..3, r0 and r1, 20 years, against main.
