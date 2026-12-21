# Guarding costs more in thick cover

Olli, 20 Dec 2026: "yes design it". This follows the forest cost (#880), which moved people the right way but only a little,
because forest bands live mostly on fish and mast, not game.

**Status (20 Dec 2026):** built on `claude/cover-guard` (Olli: "yes build it"), `DAY_OPEN` 0.2, `DAY_COVER` 2, `STALKED`
unchanged. Checked on the PC from w1218-2 at year 30 against main baffeaf6, nets day1220-kept-last, ten years, two weathers
(`runs/guard1220`):

- **Loss to beasts:** 0.77 / 0.63 per 1,000 a year on main, 0.94 / 0.85 with the guard. Still under
  `BEASTS_TAKE_PEOPLE_MAX` (1.0), so `STALKED` needs no refit.
- **People:** temperate forest 19,459 / 21,671 -> 19,822 / 21,353; Mediterranean woodland 2,096 / 1,982 -> 2,003 / 1,778;
  totals 23,351 / 25,540 -> 23,674 / 25,261. No shift yet: the nets were not trained on it, as expected.

## A hypothesis, aimed at the record

The target is the record's balance: few people in closed forest, the Natufian core in the open oak-terebinth woodland
(natufian-country.md). This is one plausible pressure toward it (historical-balance-targets). Foragers lose few people to
beasts of prey, so the pressure is taken to be what it costs to keep the loss that low, not the deaths themselves.

## What foragers do

- **Ache (Paraguayan forest):** infants are kept in contact with their mothers, or within a metre, almost all day until
  about three, and walk late; children forage little until about ten. Jaguars and snakes were among the causes of death in
  the forest years (Hill and Hurtado 1996, *Ache Life History*; from memory, figures not checked).
- **Hadza (open savanna woodland):** children forage from about five, near camp, in small groups, and in some seasons
  feed themselves in good part (Hawkes, O'Connell and Blurton Jones 1995, *Current Anthropology*).
- **!Kung (dry, open):** children did not forage. The risks of getting lost and of thirst, not beasts, kept them in camp
  (Blurton Jones, Hawkes and Draper 1994).
- **Twelve forager societies, 690 children** (Lew-Levy et al. 2022, *Scientific Reports* 12:8054): a higher risk from
  dangerous animals went with less time in childcare and chores, but not less in getting food.
- **Batek (Malaysian forest):** women forage together, more so than among horticulturalists (Kraft et al. 2022, *Phil.
  Trans. R. Soc. B*).

The forest pattern is children kept close and people going out together. Both cost the band time and reach.

## What the model has

The model already lets bands guard themselves, and makes them pay for it, by choice (people-by-choices):

- `Band.childWatch` (way "watching children") cuts the young's loss (`YOUNG_STALKED / childWatch`). The watchers' hands
  come off foraging (`forageHands`).
- `Band.gatherRange` (way "gathering range") widens reach, and the loss grows with its square (`stalkRate`'s `spread`).
- Company, dogs, fire, the night watch, houses and palisades are also counted.

But cover barely changes the danger. `stalkRate` multiplies by `0.5 + cover`, so full cover is three times the open, and
day and night are alike. At the fitted rate (`STALKED` 0.0015, about a death per 1,000 a year) the learned ways have
little reason to guard more in the forest than on the steppe.

## Proposal

1. **By day the danger follows the sight lines.** A camp at night is a cleared place by the fire wherever it stands, but
   gatherers by day are as far from sight as the cover makes them. Split `stalkRate`'s cover term:
   - night (`NIGHT_STALKED`, 0.6 of the loss): keep `0.5 + cover`;
   - day: `DAY_OPEN + DAY_COVER × cover`, with `DAY_OPEN` 0.2 and `DAY_COVER` 2 (estimates). The open is 0.2 and closed
     forest (cover 0.84) about 1.9, nine times as much.
2. **Refit `STALKED`** so that the median loss stays at the record's, under `BEASTS_TAKE_PEOPLE_MAX` (0.001), as bands
   now guard themselves. Unguarded bands in closed forest would face several times that. Guarded ones would pay for it in
   hands kept back with the children and in a narrower range.
3. **No new way, no people rule:** the response comes from the learned ways (`childWatch`, `gatherRange`) and needs a
   training to show. Tonight's overnight run would be the first to train on it.

## Check

- Ten years on the PC from w1218-2 at year 30 against main baffeaf6, nets day1220-kept-last, two weathers:
  - beasts' loss by kind of country (the deaths must stay at the record's);
  - `childWatch` and `gatherRange` by country;
  - people by country and drift.
- Untrained nets will under-guard, so deaths may rise at first. The real test is after a training.

## Open

- **The sizes:** `DAY_OPEN` and `DAY_COVER` are guesses. The Ache contact figures, if found, would bound how much
  the forest asks.
- **Other forest dangers:** snakes, falls and getting lost could join the same day term later. They are left out here.
