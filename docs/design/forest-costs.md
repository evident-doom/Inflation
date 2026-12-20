# Forest costs: game is harder to find among trees

Olli, 20 Dec 2026: "add forest costs". After open mast (#879) the temperate forest still holds about 58 people per 1,000 km²,
against 24 in the Mediterranean woodland (`country-food`, w1218-2, year 30). The record puts the Natufian core in the open
oak-terebinth woodland, not the closed forest (natufian-country.md).

## A hypothesis, aimed at the record

The record shows the balance, not why it held (Olli, 20 Dec). People and animals reached their densities and habitats over
generations of selection and learning, so the record's numbers are close to the best choices under pressures we can only
guess at. The target is the record: few people in closed forest, boar near none on the open steppe. The cost below is one
plausible pressure toward it, not a known cause. If it falls short, another plausible pressure is fair.

## What the model already charges

- **Beasts of prey:** the loss to them grows with cover (`stalkRate`: `0.5 + cover`, three times as much in full cover as
  in the open). It bites little in the forest, where lions and leopards are few (0.01 and 0.03 a km²).
- **Getting close:** people are part stalkers (`stalking` 0.6). Thick cover takes some of the run from them (`room`) and
  hides small game (`HIDING`).
- **Going:** walking through cover is slower (`COVER_GOING` 0.5).

## What was missing

**Finding the game.** Among trees a hunter who goes by the eye sees game at tens of metres, not hundreds, and walks past most of it.
Nothing in `closingIn` charged that. Now:

    sight = 1 - SIGHT_TREES × canopy × (1 - stalking) × (1 - scent)

- `SIGHT_TREES` is 0.8, an estimate. In distance sampling the strip in which forest ungulates are seen is some 20–40 m,
  against 200 m and more in the open. Spoor, calls and waiting at trails make up much of that gap.
- A hunter that waits in ambush lets the game come to it: leopards and lynx (stalking 1) are untouched.
- A new species field, `scent`, covers hunters that go by the nose: wolves, striped hyenas, jackals and brown bears are at 0.8.
- People, at stalking 0.6, keep about 73% of their chances under a closed canopy (canopy 0.84) for this step. With `room`,
  they keep about 56% in all, against the open.

It is the same rule for every hunter. Nothing in it is for people alone.

## Check

Ten years from w1218-2 at year 30, against main 8f2a604c, nets day1220-kept-last, two weathers (`runs/cost1220`):

- people by country and drift;
- game, lions, wolves and leopards by country;
- what people catch in the forest.

## Results (20 Dec 2026)

People after ten years, main against forest cost, two weathers:

| Kind of country | Main | Forest cost |
|---|---|---|
| Temperate forest | 20,037 / 21,844 | 19,459 / 21,671 |
| Mediterranean woodland | 1,800 / 1,638 | 2,096 / 1,982 |
| Steppe | 958 / 954 | 816 / 789 |
| Open woodland | 338 / 432 | 380 / 493 |
| All | 23,774 / 25,616 | 23,351 / 25,540 |

- New bands started in the forest over the ten years: about 5,500 on main, 4,700 with the cost.
- Forest deer rose about a tenth and forest lions fell a fifth. Wolves, leopards, lynx and boar barely changed.

The cost is in the right direction but too weak to undo the forest's draw. Forest bands live mostly on fish and mast, not
game. A further pressure would have to fall on those foods.
