# Body condition: what hunger costs an animal beyond its breeding

Status: step 1 (A) in, with the economy back at 0.4 (bal21_1206: herds 0.26-0.94 of the Coe line under 700 mm, hunters at
their field, cheetah 0.36-0.6 of it from 0.2; dromedary 2-3x and onager up to 4x over, oryx 2-4x under). Step 2 (B, E, F)
in at 0.5, 0.5, 1 (bal22_1206): within noise of step 1 at those and at 1, 0.8, 2, wolf and leopard a little up; few stand
weak past their fat. D, C, G proposed.

## Why

The plant-eaters stand too thick across the drylands. Round 18 ran at economy 0.4, so hunger line 0.6. There the dry
country carried 1.5-2.8 times the live weight the Coe line gives for its rain. Plant-eaters crop only 0.11-0.33 of the
grass and browse their land grows (grazers-by-rain). Economy 0.3 brought them under the line, but 0.3 is a number with
no mechanism behind it. It works by cutting the young: a herd under its hunger line spares nothing for breeding.

fed-and-growing on the round 18 saves shows where hunger stops acting. It gives the young per grown one by how fed the
place is, over a year:

| kind       | heads at fed < 0.5 | young / grown at fed < 0.5 | at fed > 0.9 |
|------------|-------------------:|---------------------------:|-------------:|
| onager     | 31% (s1)           | 0.30                       | 0.38         |
| wild horse | 28% (s1)           | 0.31                       | 0.40         |
| mouflon    | 30-36%             | 0.43-0.49                  | 0.61-0.64    |
| aurochs    | 3-9%               | 0.30-0.35                  | 0.39-0.42    |
| elephant   | 1-3%               | 0.55-0.58                  | 0.63         |

A third of the onagers, horses and mouflon live a year at under half their need. Those places still raise 75-90% of
the young per grown one that well-fed places raise. Breeding stops there, but:

1. The young already born grow up at the full rate, 1 / yearsToMaturity a year (`ResidentLives.kt:54`, groups at
   `HexLifeAndDeath.kt:742`), whatever they eat. Field herds go the other way. Under density, young grow slowly and
   first breed late: Rum red deer hinds first calve at 2 at low density and at 3-4 at high density (Clutton-Brock).
   The young are also the first to die. Recruitment is the vital rate that moves; adult survival holds (Gaillard et al.
   1998, Eberhardt's sequence).
2. Grazing pressure does reach the food: onager fed falls from 0.75 on lightly grazed ground to 0.38 at need/made 1-2.
   It does not reach recruitment.
3. Open-country grazers on lightly grazed ground stand at fed 0.75-0.80 over the year (onager, horse, gazelle, ostrich,
   oryx, aurochs). Forest browsers stand at 0.96-0.99. That ceiling is the dry season and the winter, which fat
   carries.

The user also asked for a second change: how well an animal eats should reach its other properties too. A weak group
is slower, less alert, fights worse and moves less. Today hunger reaches only a few places:

- breeding;
- starvation;
- crowd sickness;
- prey defence (`ResidentPredation.condition`, fed only);
- hunters' territories (`hungryYield`);
- residents' leaving (`STUCK_FED`).

It does not reach growing up, speed, range, fighting, a hunter's own success or cold. Groups slow down only for
people's elders, sick and lame (`weakShare`, `WEAK_SLOW` 0.6). Herds and packs never slow down.

## One measure of condition

`Hazards.condition(fed, fatDays, maxFatDays, line)` already exists. It is 1 at or above the hunger line, and 1 for a
fat animal eating less this week. Below the line, the food it is short of and the fat it has lost multiply. Call
**weakness w = 1 - condition**. Residents get it per kind and place from `fed` and `reserve`. Groups get it from
`g.fed` and `g.fat`. Every effect below reads w, so residents and groups share one rule.

Weakness is not hunger. A lean-season animal on its fat is not weak, so the 0.75-0.8 ceiling on open ground costs
nothing until the fat is gone. One effect reads fed itself, not w: see Alertness below.

## The effects

Each effect is a tuning key (`t.`), with no switch. The defaults are starting points to tune.

### A. Growing up on food (the main change for the herd excess)

The young grow up on what they eat beyond their upkeep, as a mother nurses from what she eats beyond hers
(`nursingSpare`):

```
grow = years / yearsToMaturity × clamp((fed - b) / (full - b), 0, 1)
b    = 1 / Allometry.FIELD_OVER_BASAL   (0.4: the resting need, as a share of intake)
full = t.youngGrowthFull                (default 1: fed in full, they grow at the kind's rate)
```

At fed 0.65 (the line) they grow at 0.42 of the rate, and at fed 0.5 at 0.17. Weekly fed is used, so the young stall in
the winter or dry season and catch up in the growing season, as wild young do.

Slow young stay young longer, and the hazards already in the model take them:

- `youngMortality`;
- `YOUNG_HARDER` on hunger, cold and thirst;
- foxes and eagles;
- the hunters' `youngDefence`.

They also eat for longer before they breed. Age at first breeding and recruitment then fall with density, with no new
death.

The same rule applies to residents and groups. For bands' children, see Open questions.

### B. Alertness and escape (prey)

Two separate causes (Illius & FitzGibbon 1994; Sinclair & Arcese 1995):

- **Alertness from hunger.** A hungry animal feeds head-down longer and watches less. This is today's fed-only factor,
  so it stays: the defence kept is `1 - weakCatch × (1 - fed)`.
- **Escape from weakness.** A thin animal runs worse: the defence kept is a further `× (1 - t.weakEscape × w)`.
  The Serengeti wildebeest the lions killed were mostly in poor marrow.

Default `t.weakEscape` 0.5. Groups' prey (herds hunted by packs) take the same factor from the herd's w.

### C. Hunters' own success

A weak hunter closes in worse: its catch is `× (1 - t.weakHunt × w)`. This applies to resident hunters through their
kills, and to packs through their hunt success.

Default `t.weakHunt` 0.3, kept small. It is a positive feedback (a starving pack catches less and starves faster). It
sharpens the hunters' crash after the prey crash, which is what Isle Royale shows. It would hurt kinds already low,
such as the cheetah on the steppe, so it is the last to switch on (default 0, raised once B lands).

### D. Fighting

Where two sides fight, the weaker side's odds go down by its w:

- prey that fight back (`Kills.kt`, "game that fought back"): the prey's defence in the fight `× (1 - weakEscape × w)`,
  and the hunters' losses `× (1 + t.weakFight × w_hunter)`;
- meetings between groups (`HexMeetings` strong and weak): strength `× (1 - t.weakFight × w)`;
- strife between floaters and holders within a kind (`strife`). One field per place carries one fed, so the two sides
  cannot differ there. It stays as it is.

Default `t.weakFight` 0.5.

### E. Moving

- Groups: `reach × (1 - WEAK_SLOW × weak')`, where `weak' = 1 - (1 - weakShare)(1 - t.weakSlow × w)`. This covers herds
  and packs, and bands too, through the same formula. Default `t.weakSlow` 0.5.
- Residents: the reason to leave stays hunger (`roomFor`, `STUCK_FED`). The weak get less far: the share of leavers that
  reach the further rings is `× (1 - t.weakSlow × w)`. A starving herd that could reach better ground no longer gets
  there freely.

### F. Cold

Cold deaths are `× (1 + t.weakCold × w)`. A thin animal has neither the fat to burn nor the coat and fat to hold it.
Winter kill falls on those in poor condition (red deer, Soay). Default `t.weakCold` 1. This applies to residents and
groups, in `Hazards.cold`.

### G. Young of thin mothers (optional)

Young born to a mother with weakness w die more in their first year: `youngMortality × (1 + t.weakBirth × w)`. A follows
from the young's own food. This one follows from the mother's, through birth weight. Default 0 at first.

## What not to do now

**Uneven shares.** The mean fed hides a tail below the line (Łomnicki). It would mean carrying a spread of fed per place
through breeding and death. A and the weakness effects act on the mean, and these probes cannot yet show how big the
tail is. This waits until A is measured.

## Order and test

1. **Step 1: A alone, and A with the economy back at 0.4.** The aim is that the mechanism does what 0.3 did, so that
   economy can return to its physiological figure (maintenance some 0.55-0.7 of field intake). Measure with:
   - the round metrics: limits-check, kind-density, grazers-by-rain, hunter-deaths;
   - fed-and-growing: young per grown one should now fall with fed.
2. **Step 2: B, E, F.** These are small, and residents and groups get them together.
3. **Step 3: D, then C, then G.** Each is measured for the hunters and the cheetah.

## Open questions

- **Bands' children.** Hunger slowing children's growth is real (later menarche). It changes people, whom we do not
  tune, and the nets trained on them. The proposal leaves bands out of A at first.
- **Weakness of the young.** Should A read the young's own fed, or the place's? There is one fed per place, so it is the
  place's.
