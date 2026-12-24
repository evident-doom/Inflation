# Shellfish within reach

Status: design, 2026-12-24. Nothing built.

## Why

After fallen mast was given its own ground life (#888), forest people did not leave the forest. They moved onto shellfish.
In the 10-year check (mg1224, world 1 / world 2):

- Bands took 2,221 / 2,018 t of shellfish a year, up from 1,409 / 834 t on main.
- That is 0.27-0.30 kg a person a day, against 0.015 kg of river fish.
- Fish is 17% of forest bands' food (census), about 2,200 t a year on their numbers: roughly the whole shellfish catch.
  Not yet measured by country directly.
- The stock sits at about 940,000 t all the while: people take 0.2% of it a year.

Shellfish works as an unlimited food at the best return the model has, for as many hours a day as a band gives it. The
Natufian record does not show this: marine shell in the hamlets is mostly ornament (Dentalium), and marine fishing is new
and minor.

## What the model does now (HexWater, ForageOffers, HexGroupRules)

- **The beds.** Shellfish beds are all sea under 10 m deep within 3 km of land (`shallow`), at up to 20 t/km²
  (`MAX_SHELLFISH`), growing at 0.8 a year on the plankton. On these worlds that comes to about 47,000 km².
- **People's take.** People take from the beds of their hex and the six round it, by a Holling curve with
  `SHELLFISH_SEARCH` 50. With 940,000 t in the beds, the curve never bends.
- **Days a kilo.** A kilo takes 0.12 days (`SHELLFISH_DAYS_PER_KG`). That is fitted to 1,492 kcal/h at
  `Nourishment.FISH` over a 6-hour day, and no skill slows it.
- **Tides.** There are none in the world. `Calendar.tideRange` (spring and neap, 0.7-1.3) exists but nothing reads it.
  Biome has salt marsh and mangrove on low delta coasts, and beach or cliff elsewhere.

Three things are wrong:

1. **Reach.** A gatherer on foot reaches the strip the low tide uncovers and what can be waded or picked off rocks at its
   edge. That is a ribbon tens to a few hundred metres wide, not 3 km of sea down to 10 m. The deep beds are real
   shellfish for the sea's food web, but not for people without diving.
2. **Hours.** High-return gathering needs low spring tides. On the south coast of South Africa it was possible only about
   10 days a month and for 2-3 hours on those days. Experienced foragers there averaged 1,492 kcal/h near low tide, with
   returns varying by tidal level, habitat and weather (De Vynck et al. 2016, J Hum Evol 92:101-115; via the abstract).
   The model pays that rate for a full 6-hour day, every day.
3. **Tidal range.** Enclosed seas such as the Mediterranean, the Black Sea and the Baltic have tides of a few tens of
   centimetres. They barely have an intertidal at all. The model gives them the same beds as an open ocean coast.

Note: the code attributes 1,492 ± 173 kcal/h to Meriam reef-flat collecting (Bliege Bird, Smith & Bird 2001). The same
1,492 is De Vynck et al.'s overall South African rate. One of the two citations is likely mixed up: check before
building. The California mussel figure of over 1,500 kcal/h from one experienced collector is the same order (Diablo
Cove experiments, 2022).

## Design

### A. A shore strip people reach (new state, per sea hex)

- **The strip stock.** Each sea hex with shore gets a second shellfish stock, `shoreShellfish`. It covers the shore's
  length times a strip width. It lives as the beds do: the same capacity a km², the same growth on the plankton, and
  settling spat from the beds behind it. People gather only from the strip. The deep beds stay as they are, for the
  ecosystem's plankton and the dead they make.
- **Shore length.** Measured on the fine grid when the water is measured: sea cells with a land neighbour, times the cell
  size (1 km).
- **Strip width.** It goes with the tidal range (B): `SHORE_STRIP_M` × (range + wading depth) / (mean range + wading depth).
  - 100 m at a mean range of 1.5 m: an estimate. Rocky shores are narrower, flats much wider.
  - Wading depth: 0.5 m.
  - A tideless coast keeps a wading strip of about 25 m.
- **Depletion.** With the strip small, gathering thins it, and the Holling curve and depletion do their work. Midden
  shell sizes falling under heavy gathering are the record of that.

### B. Tidal range by coast (new, world)

Range at a coast = `OPEN_TIDE_M` × the sea's openness × shelf amplification:

- **Openness.** The area of the connected sea it belongs to, against `OPEN_SEA_KM2`, saturating. A sea touching the
  map's edge counts as open ocean.
- **Shelf amplification.** It grows with the shallow shelf in front of the coast. Wide shelves raise tides, as in the
  North Sea.
- **Values.** 1.5 m for open coasts; enclosed seas fall to 0.1-0.4 m. Both are estimates to fit to a few known coasts.

It is fixed by the world, like the beds, so it needs no saving.

### C. Low-water hours (uses `Calendar.tideRange`)

- **The weekly cap.** A gatherer's shellfish hours a week are capped at the low-water hours that week:
  `LOW_WATER_HOURS_A_WEEK` 7 × (`tideRange` − 0.7) / 0.6, about 0 at neaps and 7 at springs.
  - This fits about 10 good days a month at 2-3 hours.
  - It scales with the coast's range: a tideless coast still gives some wading hours, at a quarter of the rate.
  - Gathering past the cap is not offered that week. The rest of the gatherer's day stays free for other work, so this
    is a ceiling on the offer, not more days a kilo.
- **Same reach for every user.** `fishWithin(…, SHELLFISH)` and its users get the same cap:
  - the offer in `offerWater`;
  - `bandCatchWithin`;
  - `PeopleSpread`'s view of the water;
  - camp choice.

  Every site where a band judges the shore then sees what it can reach.
- **The rate.** At the cap, 1,492 kcal/h ≈ 1.36 kg an hour, so about 9.5 kg a gatherer a week at springs. That is about
  10,000 kcal: under a person's week, against up to 58 kg now (7 days at 0.12 days a kilo).

## What I expect

- Shellfish falls to a small, seasonal and very local food on open coasts, and to almost nothing on enclosed seas.
- Coastal forest bands lose most of their winter and spring standby. The forest should lose people to the woodland and
  inland, or bands store more.
- Places with big tides and wide flats can still carry dense shore hamlets, as Mesolithic shell middens show.
- Risks:
  - coastal bands that now depend on shellfish could crash before the nets adapt;
  - the forest may switch again, to river fish or game. River fish is small (2,800 t world stock), so game is the likelier
    next pull.

## Order of building

1. A and C first, with every coast at the open-coast range. This is the larger part of the fault, and it needs no world
   change.
2. B after it, since it needs the sea basins measured and a fit to known ranges.

Each step gets a 10-year check on w1218-1/2 against main, with shellfish taken by country added to the census so the
forest claim is measured.

## Parameters (all estimates unless sourced)

| Name | Value | Basis |
|---|---|---|
| `SHORE_STRIP_M` | 100 m at mean range | estimate |
| wading depth | 0.5 m | estimate |
| `LOW_WATER_HOURS_A_WEEK` | 7 at springs | ~10 days a month × 2-3 h (De Vynck et al. 2016) |
| `OPEN_TIDE_M` | 1.5 m | estimate, to fit |
| `OPEN_SEA_KM2` | to fit | enclosed seas 0.1-0.4 m |
| tideless rate | a quarter | estimate |

## Built: A and C (sr1224)

`HexWater`:
- `shore` holds the strip's stock and `stripKm2` its area: coast cells on the fine grid × 1 km × `SHORE_STRIP_M` 100 m.
- The strip grows on the plankton like the beds, with spat `SHORE_SPAT` 0.05.
- People's `fishFor` and `fishWithin` take shellfish from the strip only.
- `lowWaterHours` is set as the water steps: 2.5 h on each day the tides are at 1.145 of their mean range or more (about
  10 days a month).

The cap applies at every site where a band judges its catch:
- `shellfishWithin(h, hands)` caps it at hands × low-water hours at the 0.12 days-a-kilo rate.
- It is used by the forage offer, `bandCatchWithin` (the bands' fish input and the planner's `catchWithin`, both with
  `forageHands`).

The census line "bands by kind of country" now gives the shellfish share of fish. The history has a "water life/shore
shellfish" column.

`PeopleSpread.hexFish` has no band to count hands for. It sees the strip, but not the hours cap.

10 years on w1218-1 / w1218-2, against main b8a80fa4 (mg1224 src-mast), nets day1220-kept-last:

| | Main | Shore strip + hours |
|---|---|---|
| Shellfish eaten, t a year | 2,221 / 2,018 | 80 / 58 |
| Shore strip stock, t | (none) | 11,992 / 12,825 |
| River fish eaten, t a year | 114 / 115 | 164 / 180 |
| People | 20,660 / 20,598 | 19,302 / 18,595 |
| People a 1000 km²: forest | 53 / 50 | 48 / 45 |
| People a 1000 km²: Mediterranean woodland | 22 / 30 | 19 / 28 |
| People a 1000 km²: steppe | 3.5 / 7.7 | 3.7 / 6.4 |
| Forest bands' food, meat / plants / fish | 32/51/17, 28/56/16 | 40/57/3, 34/62/3 (shellfish 1% and 0%) |
| Forest food got of want, worst year | 112% / 112% | 107% / 108% |
| Births in settled bands | 83% / 85% | 73% / 77% |

Animals are level (roe +8% on world 2).

The forest keeps 81-82% of the band-weeks. What holds people there now is its plants and game, not fish.
