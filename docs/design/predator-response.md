# Predators that answer their prey

Status: B built and merged 2026-12-22 (#885). A and C built 2026-12-22 on claude/predator-numbers, checked once
(pn1222), not merged. See "As built" below.

## The problem

Kill rates and densities in the record come from systems that have settled. They aren't targets in themselves. What the
model needs is the response: when a prey grows common, its hunters should rise in number (the numerical response) and
each should take more of it (the functional response). Together the predators' share of that prey's deaths should rise
with its density. That is what holds roe at 1-5 a km² in Białowieża while the woods could feed 20-50.

The response probe (rr1221: roe ×0.3, ×1 and ×3 from year 40, 5 years, main f0ab949a) shows none of this. World 1 at
year 5:

| Roe at the start | Roe a km² of forest | Lynx | Leopards | Wolves | Roe deaths by predators | by hunger | Roe killed a lynx | a leopard | a wolf |
|---|---|---|---|---|---|---|---|---|---|
| ×0.3 | 6.1 | 9,795 | 4,869 | 31,874 | 27% | 9% | 7.2 | 13.6 | 0.5 |
| ×1 | 14.9 | 10,909 | 7,657 | 34,607 | 22% | 18% | 10.6 | 20.6 | 1.2 |
| ×3 | 18.2 | 11,141 | 8,477 | 35,063 | 21% | 21% | 11.1 | 22.0 | 1.7 |

Kills a head count all heads, young among them. World 2 is alike.

- **Food holds the roe.** Tripled roe fell back within a year; roe cut to 0.3 grew back from 3.7 to 6.1 in 5 years.
- **Lynx numbers barely follow roe:** three times the roe gives 13% more lynx.
- **Kills a lynx makes level off** at its need: up by half from roe 6 to 15, then flat.
- **The predators' share of roe deaths falls** as roe rise. Hunger takes over.

## What the model has now, and where the response is lost

1. **Breeding goes by food, any food.** A resident mother bears what her food and fat can build
   (`breeding`, `nursingSpare`, `dueLaid`; ResidentLives.kt, HexGroupRules.kt). Her young's protein is met in full by any
   animal food (`proteinMet`, ResidentFeeding.kt). A lynx fed on voles breeds as well as one fed on roe.
2. **Each kill is eaten to the gut's fill, whatever the next kill costs.** In `huntResidents` (ResidentPredation.kt) a
   kill gives `meat1 = min(kg × (1 − lost), most)`. Here `most` is the larger of the party's need over the step and what
   its gut takes over the step, so it includes gorging: party kg × `EATING_RATE` 0.15 a day. The best parts are worth
   more (`bestFirst`: the organs, gut fat and marrow, `BEST_SHARE` 0.15 of the carcass at `BEST_WORTH` 2.5 times muscle).
   But that only counts when a kill is bigger than the gut, as a red deer is to a wolf. A roe is smaller than a lynx's
   or a wolf's step of gorging, so it is always eaten whole. How much of a kill is eaten never depends on how easy the
   next kill is, so kills a head level off at need ÷ meat a kill, whatever the prey density.
3. **Room goes by fixed diet shares.** A hunter's territories (`holdersAt`) hold `securedShare` × its foods' yield ÷ its
   need. The yield (`foodYield`) and the food it lives on (`huntersFood`) weigh game, small prey and carrion by the
   catalogue's diet shares (`Diet(meat, smallPrey, carrion)`). The first feeding round also asks each food for its
   catalogue share (`animalFood`). Small prey yields about 300 kg a km² a year almost everywhere
   (`SMALL_PREY_YIELD` 1.5 × reached), and at the lynx's 0.25 share it outweighs its roe. So its room hardly moves with
   the roe. This is the fixed main-prey classification: the catalogue, not the simulation, says what each hunter lives on.

## The design

None of the three names a main prey. Each works from rates and sizes the simulation already reckons, so a hunter's main
prey is whatever pays it best where it lives.

### A. Young fed by what can be brought to them

The record (from memory, not checked): in Canada lynx, kitten survival collapses when hares crash, while the grown live
through on squirrels and grouse (O'Donoghue et al. 1997). Felids and canids raise young on kills they can share at the
carcass or carry to the den. A vole feeds the hunter that caught it; a litter needs food brought in loads.

Rule: a mother's spare for her young (`nursingSpare`) counts each food by how much of it can reach the litter. A kill big
enough for the litter feeds it at the carcass (or carried back by a canid), so game counts in full. Small prey caught one
at a time costs a trip per catch, so it counts at the days its provisioning takes: its handling time
(`BEAST_SMALL_HANDLING_DAYS_PER_KG`) plus a carrying time per kg. The mother's days left after her own feeding set how
much of that she manages. Fed on small prey, a mother keeps herself but raises fewer young; fed on game, she raises them.
Recruitment then follows the game's density through the rates, with no kind named.

- New: a carrying time per kg of small prey brought to the young (one constant, from the field: a fox carries a few
  voles a trip).
- It needs the food split of the mother's week (`gotMeat`, `gotSmall`, `gotCarrion`) at breeding, kept per place as a
  short memory, as `protein` is kept now.
- People are untouched: their children are fed by the bands' choices.

### B. Less of each kill eaten when kills come easily

The record (from memory, not checked): kill rates of lynx on roe rise with roe density in Scandinavia (Nilsen et al.
2009). Wolves and big cats eat less of each carcass when prey is plentiful and leave more to scavengers. This is the
marginal-value rule: leave a carcass once the next bite of it pays less than going on to a fresh kill.

Rule: in `huntResidents`, the eaten share is chosen, not fixed, using the curve `bestFirst` already has. A kg of the best
parts is worth `BEST_WORTH` times a kg of muscle and is eaten as fast (`EATING_RATE`). The hunter eats into the muscle
only while a day of eating it pays more than its average rate of hunting there, `gain / spentRate`, which the function
already reckons. A kg of muscle pays the same whatever the kill, so the choice is the same for all of a step's kills.
The function ranks the offers both ways, eaten whole (to the gut's fill, as before) and the best parts alone, and the
hunter takes the way that gives the higher rate. Where game is easy it eats the best of each kill, leaves the muscle
and kills more: the kills it makes rise with the prey's density, which is the functional response. Where game is hard
it eats each kill through, as before.

- No new constant: it uses `BEST_SHARE`, `BEST_WORTH` and `EATING_RATE`. Roughly, a party leaves the muscle once a kill
  of `kg` costs it less than about 1.5 × `kg` ÷ party kg days of search, stalk and handling: under about 1.8 days a roe
  for a lone lynx.
- What is left lies as carrion, as the uneaten parts do now. Scavengers (hyenas, jackals, wolves, bears) gain from rich
  game, which the record also shows.
- Every beast lives as a resident, so this serves them all. Bands (`offerGame`) are untouched: people's butchery and
  drying are their own.

### C. Room and first asks by what the hunter actually lives on

Rule: replace the catalogue diet shares in `huntersFood`, `foodYield` and `animalFood`'s first round with each kind's
realized diet at the place. That is a slow memory of the shares of game, small prey and carrion it actually got, as
`fedByMonth` keeps its feeding now. The catalogue diet stays only as the start, before anything has been eaten.

- With A, a lynx on roe-rich ground lives on roe, its room follows the roe yield and its young are raised there. On
  roe-less ground it lives on voles, keeps itself and raises few. So the numerical response comes from what pays, and no
  kind is named.
- Risk: a feedback. A kind that eats out its game turns to small prey, its room follows the small prey, and it never
  comes back to the game. The memory's length (a year or so) and A's lower recruitment on small prey should guard
  against that. The check below watches for it.

## As built: A and C (2026-12-22)

- **C.** `HexFauna.dietMean` holds a season's memory (`DIET_MEMORY` 1/13 a week) of each kind's shares of game, small
  prey and carrion at each place. `foodYield` and `huntersFood` weigh the foods by it (`ateShare`), not by the catalogue.
  It is saved; in older saves it starts from the catalogue. The first feeding round differs from the rule above. It
  hunts game for as much of the need as game pays more than small prey (`minRate`), up to the `SWITCH` guard
  (`(1 + SWITCH)` × the catalogue share, which keeps bears and jackals from turning wolf), then small prey for the rest.
  Asking for the remembered shares instead would have kept each kind on whatever it ate first.
  `holdsByPrey` and `fareFor` still go by the catalogue.
- **A.** `broughtShare`: of a hunting mother's spare food, small prey reaches the young at a catch's days over the
  catch's and a trip home's, taken as long again as handling it (`smallHandlingDaysPerKg`). Game and carrion count in
  full. No new constant.

pn1222, single replicates, against B alone (rb1222, bg1222):
- Lynx diet now follows the roe. In the roe probe, world 1 at year 5, game was 0.55 / 0.73 / 0.76 of their food at
  roe ×0.3 / ×1 / ×3, against 0.57 / 0.62 / 0.64 with B. Lynx numbers rise with roe, but only 14% from ×0.3 to ×3.
- 10-year check: forest roe 5.4 and 7.0 a km², against 9.0 and 12.7 with B. Forest lynx 0.016 / 0.020, against
  0.028 / 0.030. Wolves 10-20% fewer, jackals about 40% more. People are unchanged.
- Roe still falling at year 10, by 5-13% a year.
- Steppe gazelle 2.0 / 1.7 a km², against 3.9 / 4.3 with B and 8.0 / 10.5 on main before B (wg1221). Cheetahs
  2,000 → under 900 in world 1; hunger is 56% of their deaths in both B and A+C. B started the gazelle's fall and A+C
  deepens it. That wants a trace before A+C is merged.

## Graded eating, and why the gazelle's kills do not ease (2026-12-22)

Graded eating (a8125abc here, b08504cf alone on main) replaced B's all-or-nothing choice. The hunter now eats the best
of each kill first, then muscle worth less a kg down to `MUSCLE_TAIL` 0.25. It leaves the carcass where the next kg
pays less a day than its hunting does (the marginal-value rule). It did not stop the gazelle's fall (ge1222, world 1,
millions on the map at years 1 / 4 / 7 / 10):

| | y1 | y4 | y7 | y10 |
|---|---|---|---|---|
| main before B | 2.37 | 2.25 | 2.33 | 2.31 |
| B | 2.33 | 1.91 | 1.65 | 1.30 |
| graded | 2.30 | 1.66 | 1.27 | 0.95 |
| graded + A + C | 2.22 | 1.25 | 0.84 | 0.58 |

The extra kills spread from lynx and leopards to wolves and cheetahs (gazelle probe, year 3).

The hunt-offers trace (ho1222: year 10, world 1, main against graded, at the four places thickest with gazelle)
shows why:
- **The hunters hardly search.** Gazelle stand at 60-230 a km² in their best places. Every hunter meets 40-200 of
  them a party-day, and spends 1-3% of its hunting days searching; the rest goes on stalking, killing and eating.
- **The search image never bites.** It halves at 3 meetings in 180 days, one in 60 days. Gazelle were at 1.000
  everywhere, and even roe at 0.04 a km² were at 0.73-0.96. It bites only near extinction.
- **So a hunter's kills are set by its need and what it eats of each kill, not by the gazelle's numbers.** A fed
  hunter that is not searching kills its need over the kg it eats a kill, however many gazelle there are. As they
  thin, each gazelle's risk rises: a predator pit. Before B, eating every kill whole capped kills at need over whole
  kills. B and grading let the hunter eat less a kill, so it kills more for the same need.
- **The hunters are not short of food.** Every hunter at those places was fed 1.00, at densities well above field
  ranges: wolves 0.2-0.25, leopards 0.13, lynx 0.09 and striped hyenas 0.2-0.33 a km² on the steppe.
- **Kills start to ease only where gazelle are down to about 1-2 a km² locally.** There the hunters must search, and
  their game rate falls under small prey's (cheetah at about 1.7 a km², lynx 1.9, leopard 0.8). Hunting days and
  eating more of each kill keep them fed until then, so their numbers do not answer.

### The hunters' ledger (hl1222)

A new probe, `HunterLedger`, sets each hunter's numbers by biome over a year against three things: its room
(`holdersAt`), the meat it eats (heads × need × the catalogue's meat share) and the game it kills (kg). It also gives
what the game bears in a year. World 1, from year 40:

| steppe | main before B | graded | graded + A + C |
|---|---|---|---|
| game bears, kg a km² a year | 101 | 71 | 61 |
| gazelle a km² | 8.0 | 2.7 | 1.7 |
| beasts' kills, share of what game bears | 0.56 | 0.62 | 0.60 |
| leopard: killed per kg eaten | 1.62 | 2.24 | 3.06 |
| lynx: killed per kg eaten | 1.53 | 2.17 | 2.03 |
| cheetah: killed per kg eaten | 1.83 | 2.06 | 2.33 |
| wolf: killed per kg eaten | 1.94 | 1.79 | 1.82 |

This corrects the hotspot reading above:
- **On average the steppe's hunters are not far over the field.** Wolves stand at 0.03-0.06 a km², leopards at
  0.006 and cheetahs at 0.002-0.01. The hotspots of the hunt-offers trace are not the mean.
- **Leopards, lynx and cheetahs stand under their room.** Only wolves, striped hyenas and jackals fill theirs. Rivals,
  their young killed and age hold the cats, not their food: hunger was a tenth of the lynx's deaths.
- **So their numbers cannot answer their prey either way.** What rose is their kills per kg eaten, by 40-100% for the
  cats. The beasts take a steady 0.6 of what the steppe's game bears while it falls, and with people's kills and the
  other deaths that is more than the gazelle can bear.
- In the temperate forest the same holds: leopards and lynx kill 2.8-3.6 kg a kg eaten, against 1.6-1.7 on main.

### The search image's half-point (sh1222)

`SEARCH_HALF` 3 halves the image at one meeting in 60 days, so it never bites. It was tested at 60 (one meeting in
3 days) and 180 (one a day), on graded + A + C, 10 years from year 30. Its value is shared with the bands' hunting;
Olli 2026-12-22: people may well spend more time hunting, so no value of its own for residents. Map totals at year
10:

| | gazelle w1 | gazelle w2 | roe w1 | roe w2 | deer w1 | boar w1 | people w1 |
|---|---|---|---|---|---|---|---|
| main before B | 2.43M | 1.41M | 7.06M | 9.31M | 0.94M | 1.61M | 22,928 |
| graded + A + C, half 3 | 0.58M | 0.28M | 2.32M | 2.92M | 0.76M | 1.37M | 22,722 |
| half 60 | 0.66M | 0.26M | 2.49M | 3.19M | 0.93M | 1.64M | 22,765 |
| half 180 | 0.79M | 0.35M | 2.74M | 3.39M | 1.10M | 1.79M | 22,780 |

At 180 the image fades as it should, and deer and boar gain from it. It slows the gazelle's fall only a little,
because a hunter that is not short of food still hunts until fed. A fainter image moves its kills to other game but
does not cut them. Gazelle still fall 25-35% a year. The lever is the kills per kg eaten, which B and grading raised.

### Eating tuned, with the search image at 180 (et1222)

These runs use graded + A + C with `SEARCH_HALF` 180, 10 years from year 30. The settings vary `BEST_WORTH` (what
the best parts are worth against muscle) and `MUSCLE_TAIL` (the last scraps' worth). Olli 2026-12-22: main's kills
per kg eaten are no target, only what eating every kill whole gave. The test is the prey's numbers and the hunters'
against the field.

Map totals, years 1 / 4 / 7 / 10:

| | gazelle w1 | gazelle w2 | roe w1 | roe w2 |
|---|---|---|---|---|
| main before B | 2.19 / 2.40 / 2.49 / 2.43M | 1.56 / 1.54 / 1.47 / 1.41M | 4.97 → 7.06M | 6.37 → 9.31M |
| 2.5 / 0.25 (half 180 alone) | 1.92 / 1.37 / 1.05 / 0.79M | 1.32 / 0.75 / 0.52 / 0.35M | 4.57 → 2.74M | 5.89 → 3.39M |
| a: 2.5 / 0.6 | 1.94 / 1.40 / 1.06 / 0.79M | 1.32 / 0.77 / 0.53 / 0.34M | 4.52 → 2.52M | 5.80 → 2.97M |
| b: 1.5 / 0.5 | 2.03 / 1.67 / 1.40 / 1.17M | 1.41 / 0.96 / 0.71 / 0.50M | 4.71 → 4.01M | 6.13 → 5.67M |
| c: 1.25 / 0.75 | 2.08 / 1.83 / 1.66 / 1.43M | 1.44 / 1.06 / 0.84 / 0.65M | 4.82 → 5.52M | 6.25 → 7.03M |

Year 10 under c, a km²:

| | steppe w1 | steppe w2 | temperate forest w1 | temperate forest w2 |
|---|---|---|---|---|
| gazelle | 4.5 | 4.3 | | |
| roe | | | 14.9 | 20.3 |
| leopard | 0.011 | 0.024 | 0.032 | 0.047 |
| cheetah | 0.007 | 0.012 | | |
| lynx | | | 0.025 | 0.030 |
| wolf | 0.048 | 0.081 | 0.063 | 0.082 |

People are unchanged in every setting.
- **What matters is the best parts' premium.** At 2.5, raising the muscle's tail changed nothing.
- **c is the best of the three.** Roe hold in w1 and rise a little in w2.
- **Gazelle still fall under c:** 5% a year in w1 and 8% in w2 over the last three years.
- **The nearer to whole eating, the better the gazelle do.** So the eating that kills more where kills come easily
  is what pulls them down, at any premium for the best parts tested yet.

### Nearer whole eating (ew1222), and what is set

The same runs at three more settings: d 1.0 / 0.75, e 1.0 / 0.9 and f 1.25 / 0.9. All three land within a few
percent of c. At year 10, gazelle are at 1.50-1.53M in w1 and 0.66-0.68M in w2, and roe and the hunters are as
under c. Leopards and cheetahs still kill 2.5-2.7 kg a kg eaten on the steppe even at 1.0 / 0.9. That is the floor:
the parts left (`MEAT_SHARE`) and the scavengers' take (`scavengedShare`), not the choice of what to eat. The eating
is no longer the lever past c.

Set on claude/predator-numbers: `BEST_WORTH` 1.25, `MUSCLE_TAIL` 0.75 and `SEARCH_HALF` 180.

What is left: gazelle still fall 5% a year in w1 and 8% in w2. Main itself loses 10% in w2 over the 10 years. Against
main, w2's leopards stand at 20.6k against 13.4k, and on the steppe at 0.024 a km², past their room. Cheetahs stand at
2.2-2.7k against 2.9-4.2k. The leopards' rise came with A + C. That wants a trace of the steppe's leopards next.

### The steppe's leopards (lt1222)

World 2 at year 10, main before B (wg1221) against c (et1222). The ledger now also gives, by heads, the shares of game,
small prey and carrion each hunter has lately lived on (`ateShare`) and the share of its room's yield that is game.

| steppe, w2 | main before B | c |
|---|---|---|
| gazelle a km² | 10.5 | 4.3 |
| leopards a km² | 0.0098 | 0.0236 |
| leopards' room a km² | 0.028 | 0.017 |
| game the leopards kill, kg a km² a year | 6.6 | 25.6 |
| leopards' deaths from hunger (whole map) | 34% | 2% |
| leopards' deaths from rivals and their young killed (whole map) | 19% | 51% |

- **A correction.** The ledger's "meat eaten" took the catalogue's meat share, 0.6 of a leopard's animal food. Under C
  they live on game for 0.92-0.96 of it, the cheetahs for 0.96-0.99 and the lynx for 0.5-0.86. Counted on what they
  really eat, a steppe leopard kills about 1.7 kg a kg of game eaten (2.65 × 0.6 / 0.96), as on main. So the "floor"
  of 2.5-2.7 in ew1222 was the probe's error, not the hunt. The same holds for gn's and c's figures in hl1222.
- **What changed is how they are held.** On main the leopards stood at a third of their room and died of hunger: asked
  first for the catalogue's 0.35 of small prey, they went short. With C they hunt the game as far as it pays, live on it
  almost wholly, and stop going hungry. Hunger fell from 32-48% of their deaths with graded eating alone, to 11-19%
  with A + C, 4-14% at search half 180 and 2-8% under c. They now stand at strife's level, 1.4 times their room, as the
  wolves do. Their numbers follow their room, which is the response we wanted. But on the steppe that is 2.4 times
  main's leopards, and they kill 4 times the game, more by themselves than the gazelle bears there in a year (15 kg a
  km²; they take other game too). The cheetahs, on the same gazelle, are fewer.
- **Why the steppe feeds a leopard so well.** It hunts by stalking (`stalking` 1), and in `closingIn` a stalker "gets
  close unseen and needs no speed" whatever the ground. So a bare plain gives it the catch a wood gives. Its liking
  for cover and broken ground (`habitat` cover 0.7, rugged 0.6) steers only where it settles, not what it catches or
  its room. The record (from memory, not checked) has leopards scarce on open plains, which they cross rather than
  hold, while cheetahs and lions own them.

Proposal, a new mechanism: **a stalker that hunts from cover closes in less on open ground.** In `closingIn`, a
hunter's stalk is cut on open ground by how much it hunts from cover (its `habitat` cover, where above 0) and how open
the place is (its cover, or broken ground as `preyShelter` counts it). One new constant: the share of its stalk a
wholly cover-bound stalker loses on bare open ground. Cheetahs (habitat cover -0.8), lions (-0.2), people (0) and
striped hyenas are untouched; the lynx (0.3) loses a little; the leopard most. `coverLeaves` must then measure against
the best ground, not the open, or the room would not follow.

### Built: a stalker from cover on open ground (so1222)

`stalkFromCover`: a stalker's catch, and what its room counts of the game (`coverLeaves`), are cut on open, flat ground
by `STALK_OPEN` × its `habitat` cover (where above 0) × its `stalking` × (1 − max(cover, ruggedness)). Set at 0.6, an
estimate; 0.9 tried beside it. Ten years from year 30 on c, single replicates. Year-10 map totals:

| | gazelle w1 | gazelle w2 | leopards w1 | leopards w2 | cheetahs w1 | cheetahs w2 | roe w2 |
|---|---|---|---|---|---|---|---|
| main before B | 2.43M | 1.41M | 9.5k | 13.4k | 4.2k | 2.9k | 9.3M |
| c | 1.43M | 0.65M | 14.0k | 20.6k | 2.8k | 2.4k | 7.0M |
| c + 0.6 | 1.61M | 0.73M | 12.8k | 19.8k | 3.5k | 2.8k | 7.1M |
| c + 0.9 | 1.67M | 0.77M | 12.2k | 19.0k | 4.1k | 3.2k | 7.2M |

Deer, boar, wolves, lynx and people are as under c.

- **It bites little, because the steppe is not bare in the model.** By heads, the steppe's leopards stand where
  1 − max(cover, ruggedness) is 0.34, against 0.50 for the biome's mean and 0.49 for its cheetahs. That is mostly broken
  ground: the leopards keep to the rough parts of the steppe, as their `habitat` rugged 0.6 asks. There they stand at
  0.018 a km² at 0.9, inside the field's 0.003-0.05, and at 1.2 times their room.
- **The cheetahs gain most.** They are back to main's numbers at 0.9, by having the open gazelle more to themselves.
- **The gazelle's fall is not the leopards'.** At 0.9, world 2's gazelle still go from 1.46M to 0.77M in 10 years.
  On the steppe the hunters kill 0.53 of what the game bears, against 0.47 on main, from about the same total. Yet the
  gazelle there bear half what they did. Resident hunters cause 54-56% of the gazelle's deaths. (Traced below: in
  part it is the leopards after all.)

Kept at 0.6: a leopard on bare ground still hunts by night, and 0.9 gains little more.

### Who kills the gazelle (gk1222)

`FaunaCheck`'s yearly kills by hunter and prey, world 2. Gazelle killed in the year, thousands, and at year 10 as a
share of the gazelle standing (the risk a gazelle runs from each hunter):

| | main y1 | c y1 | c + 0.9 y1 | main y10 | c y10 | c + 0.9 y10 |
|---|---|---|---|---|---|---|
| cheetah | 87 | 124 | 124 | 57 (4.0%) | 31 (4.7%) | 46 (5.9%) |
| wolf | 52 | 66 | 67 | 71 (5.1%) | 41 (6.3%) | 51 (6.6%) |
| leopard | 46 | 85 | 72 | 25 (1.8%) | 43 (6.6%) | 28 (3.6%) |
| lynx | 10 | 14 | 13 | 31 (2.2%) | 27 (4.1%) | 26 (3.3%) |
| striped hyena | 15 | 22 | 22 | 14 (1.0%) | 13 (2.0%) | 16 (2.1%) |
| all | 216 | 317 | 305 | 199 (14%) | 159 (24%) | 166 (22%) |
| gazelle standing | 1.56M | 1.44M | 1.46M | 1.41M | 0.65M | 0.77M |

- **In the first year, before any hunter's numbers change, the hunters kill 41-47% more gazelle.** That is the
  functional response we built: graded eating (B) has the cats eat the best of each kill and kill again, and C has the
  leopards live on game instead of small prey. Each cheetah kills a quarter more gazelle, each leopard two thirds more.
- **The gazelle then slide 6-8% a year in w2, steadily, with no sign of settling by year 10.** Main holds level.
- **Their hunters do not follow them down.** Wolves, leopards, lynx and hyenas live mostly on roe, boar and wild goat,
  which hold their numbers. To them the gazelle is a side prey, taken as met. So the risk a gazelle runs from them
  rises as the gazelle thin: from the leopards 1.8% → 6.6%, the lynx 2.2% → 4.1%, the hyenas 1.0% → 2.0%. This is
  apparent competition. The record has it too (from memory: lynx held by roe hitting chamois), but here it runs on.
- **What should ease it is the search image, and it never does.** The image is m / (m + `SEARCH_HALF`), with m the
  meetings of the kind in the last `SEARCH_DAYS`. That is an absolute count. Gazelle live in herds and are met 40-200
  times a party-day where they stand, so the image stays near 1 at 4 a km² as at 10. Prey switching in the field goes
  by how common a prey is among what the hunter meets, not by the count (Murdoch 1969, from memory).
- **The cover-bound stalker rule** took a third off the leopards' share at year 10, but wolves and cheetahs took up
  most of it.

Proposal, a change to a mechanism: **the search image goes by the kind's share of the hunter's meetings.** The image of
kind j is s / (s + an image half-share), where s is j's share of the hunter's faded meetings of all game. A hunter
meeting mostly roe holds a weak image of the gazelle it meets now and then, and takes fewer than it meets; where the
gazelle are its main meetings, it holds them in full. The cheetah, meeting mostly gazelle, keeps its image. The same
rule serves the bands, since they share it (`HexGroup.metLately`, the image in `Kills.kt`). `SEARCH_HALF` becomes a
half-share (an estimate near 0.1-0.2), and `SEARCH_DAYS` stays.

### Tried: the search image by share of meetings (si1222), reverted

Built as proposed, for residents and bands: image = s(1 + h) / (s + h), s the kind's share of the meetings, h the
half-share (`SEARCH_HALF`), tried at 0.15 and 0.4, on c with the stalker rule at 0.6. Ten years, single replicates:

| year 10 | gazelle w1 | gazelle w2 | roe w1 | roe w2 | boar w2 | cheetahs w2 | people w1 |
|---|---|---|---|---|---|---|---|
| main before B | 2.43M | 1.41M | 7.06M | 9.31M | 2.29M | 2.9k | 22.9k |
| c + stalker 0.6 (image by count) | 1.61M | 0.73M | 5.46M | 7.11M | 2.33M | 2.8k | 23.2k |
| + image by share, 0.15 | 1.29M | 0.59M | 4.34M | 5.64M | 2.08M | 2.6k | 23.2k |
| + image by share, 0.4 | 1.36M | 0.61M | 4.38M | 5.54M | 2.16M | 2.4k | 22.6k |

Worse on every prey. Hunters kill as many gazelle at year 10 as with the count, but from a smaller stock. By share, a
kind that stands thin but is most of what a hunter meets there is held in full: the roe of the leopards and lynx, the
gazelle of the cheetahs and wolves. By the count, m / (m + 180) with m the meetings over 180 days, a kind met under once
a party-day had a weak image. That was the refuge at low density, and the share rule took it away. What it gave, a
weaker image of side prey, came to less. Reverted.

What it shows: the count rule's refuge works where a prey is thin, and the gazelle's trouble is that they are not
thin where they stand. They are herds met 40-200 times a party-day, side prey to hunters held up by roe, boar and
goats. Both effects would come from the image as the product of the two, the count's m / (m + 180) times the share's
(a change to propose before building).

### Tried: the search image as count × share (sp1222), reverted

The count's m / (m + 180) times the share's s (1 + h) / (s + h), h (`SEARCH_SHARE`) at 0.15 and 0.05, on c with the
stalker rule at 0.6. Ten years, single replicates:

| year 10 | gazelle w1 | gazelle w2 | roe w1 | roe w2 | deer w1 | deer w2 | boar w2 | people w1 | people w2 |
|---|---|---|---|---|---|---|---|---|---|
| main before B | 2.43M | 1.41M | 7.06M | 9.31M | 0.94M | 1.08M | 2.29M | 22.9k | 23.6k |
| c + stalker 0.6 (count alone) | 1.61M | 0.73M | 5.46M | 7.11M | 1.14M | 1.22M | 2.33M | 23.2k | 23.6k |
| × share, 0.15 | 1.66M | 0.72M | 4.99M | 6.55M | 1.39M | 1.53M | 2.52M | 22.6k | 23.1k |
| × share, 0.05 | 1.58M | 0.73M | 5.27M | 6.78M | 1.29M | 1.39M | 2.31M | 23.2k | 23.4k |

- **It does nothing for the gazelle.** They slide as before in both worlds. Where gazelle stand, they are most of what
  the hunters there meet, so the share leaves their image near full. The side-prey hunters that kill them, wolves,
  leopards, lynx and hyenas, take them in the gazelle's own ground, not where roe or boar are their main meetings.
- **It shifts the hunting among the others.** Deer rise by a fifth to a quarter and boar a little; roe fall 5-9% and
  the people 2% at 0.15.
- Reverted: the code is back to the count alone (`SEARCH_HALF` 180).

So the search image is not the gazelle's lever, by count or by share. What sets their fall is the first year's jump
in kills, 41-47% more with the same hunters (graded eating and C), on a prey whose hunters' numbers are held by other
game. What remains to weigh is how many kills a hunter makes for its food on game that is easy to kill, and whether
the gazelle bear what the record has them bear.

### What the gazelle bear (gy1222)

`KindBooks` over 60 weeks from year 10, per head standing, a year:

| | births | killed by beasts | other deaths | change |
|---|---|---|---|---|
| main w1 | 0.29 | 0.13 | 0.16 | -0.01 |
| main w2 | 0.29 | 0.12 | 0.16 | +0.00 |
| c w1 | 0.28 | 0.17 | 0.16 | -0.04 |
| c w2 | 0.28 | 0.19 | 0.15 | -0.06 |
| c + stalker 0.6 w2 | 0.28 | 0.18 | 0.15 | -0.05 |

The other deaths are age (14-17% of all deaths), causes not modelled (12-15%), foxes taking fawns (11-15%), then hunger,
eagles and cold.

- **The gazelle's own yield is unchanged.** They bear 0.28-0.29 young a head a year on main and on the branch alike,
  some 0.78 a grown female. They lose 0.15-0.16 a head a year to all but the beasts. So they have about 0.13 a head a
  year to spare for the beasts, and main's beasts take just that. The branch's take 0.04-0.06 more, which is the fall.
  The steppe's game "bearing half" (hl1222) was kg a km²: the gazelle stand half as thick, not breeding worse.
- **Against the record** (from memory, not checked): mountain gazelle bear one fawn a year, twins rare, first at about
  a year and a half, so 0.78 a grown female is about right for them. Goitered gazelle, whom the steppe's counts stand
  for (`fieldKm2`'s 0.5-5), bear twins in half or more of births. One kind stands for both, at the mountain gazelle's
  rate. A goitered gazelle's 1.3-1.6 young a female would give the steppe's gazelle some 0.1 a head a year more,
  about what the branch's beasts take over main's.
- **What meetings count** (Olli asked): density in herds (heads over group size), the area the hunter sweeps (its
  travel, senses, the weather's sight), the hours both are about, and the chance the game sees the hunter first. That
  chance goes by cover, weather and the hunter's stalking, not by the prey: its `senseKm` and a herd's many eyes are
  not used. A gazelle is seen first as seldom as a boar.

## Design: prey that watch (proposal, 2026-12-22)

### What there is now

`seenFirst` (Kills.kt) gives the odds that game sees a hunter first and keeps out of its way. Both the residents'
hunt (`huntResidents`) and the bands' (`huntingOdds`) use it:

    seenFirst = min(0.95, VIGILANCE × (1 − cover) × (1 − hunter's stalking) × clear × fear)

`fear` is 0.5 + the game's `fearOfPeople` against bands, 1 against beasts. Nothing in it is the prey's own:

- a gazelle is seen first as seldom as a boar;
- a herd of 12 watches no better than one animal;
- a stalker (`stalking` 1: leopard, lynx) is never seen first at all.

The prey's watchfulness enters only in the chase, where the runners of the open (`runsInOpen`) see a courser coming
from afar.

What is already there to build on:
- **Senses.** Every kind has `senseKm`. The meeting of two groups (`HexMeetings`) already decides who sees whom first
  by `senseKm / (senseKm + the other's)`.
- **Watchful runners.** `runsInOpen` marks the kinds that live by watching.

### The rule

The record (from memory, not checked):
- **Many eyes.** Herds detect a coming predator sooner than lone animals, while each animal watches less (Pulliam 1973;
  Elgar 1989 reviews it). Detection rises with the herd's size, but less than in proportion.
- **Prey are no match for a stalker at first.** Gazelle, impala and deer spot most stalking cats before the rush
  (FitzGibbon 1989 on cheetahs and Thomson's gazelle: a cheetah seen early gives up). Stalkers succeed mostly where they
  get close unseen.

`seenFirst` becomes:

    seenFirst = min(0.95, VIGILANCE × (1 − cover) × clear × fear × watch × (1 − STALK_UNSEEN × hunter's stalking))

    watch = 2 × prey's senseKm / (prey's senseKm + hunter's senseKm) × (heads come on together)^EYES

1. **Senses against senses.** The game watches as its senses stand against the hunter's, by the rule two groups'
   meetings use now. Equal senses give today's value. Against a wolf (8 km), gazelle and onager (4) give 0.67, boar
   (1.5) 0.32 and roe (1) 0.22.
2. **Many eyes.** It watches the better, the more come on together: the herd's heads, as `groupHeads` in the hunt, to
   the power `EYES`. One new constant, an estimate near 0.25, so that 12 together watch 1.9 times as well as one. Young
   that lie out (`liesOut`) are alone and watch as one.
3. **Stalkers can be seen.** A stalker now goes unseen for `STALK_UNSEEN` of its approach, not all of it. A second new
   constant, an estimate near 0.7. This lets the gazelle's watch tell against the leopard and the lynx, which took a
   third of the gazelle killed by beasts at year 10 (gk1222). `stalkFromCover` stays as it is: it is the catch once
   seen or not, and this is whether the game slips away first.

`VIGILANCE` stays as the open ground's share. If kills of all game together move far, it is retuned, not removed.

### What it should do, and what to watch

- **Gazelle, onager, oryx and ostrich** (senses 4-5, herds of 10-40) slip away from beasts more often. Their side-prey
  hunters take fewer, and so do the cheetahs (6 km) a little.
- **Boar and roe** (1-1.5 km, small groups) are seen first less than now, so more are killed. Boar have stood above
  their field numbers (pig-problem), so that is welcome. Roe have been falling on the branch, so that needs watching.
  Roe live by hiding, not watching; their 1 km sense is their range for moving, and may be too short to be their
  watch. If they fall, the fix is a roe sense nearer 2 km, a tune, not a new rule.
- **People.** Bands meet game by the same rule, with their sense 10 km. Gazelle would see bands first about as now:
  watch 2 × 4 / 14 = 0.57, times 12^0.25 = 1.86, comes to 1.06. Boar and roe would be seen first less. Bands' kills of
  gazelle, boar and roe are read in the check, and people may hunt longer for them (Olli 2026-12-22).
- **Wolves on boar** gain most. Wolves' numbers follow their room, so their numbers are read in the check.

### Check

On c + the stalker rule, 10 years from year 30, both worlds, with `EYES` 0.25 and `STALK_UNSEEN` 0.7, and a second
pair at 0.15 and 0.85. Read against main and c:
- gazelle, roe, boar and deer numbers and their slope by year 10;
- each hunter's kills of gazelle (`FaunaCheck`'s pairs) and its numbers against its field range;
- the bands' kills by prey, and people's numbers.

### Built: prey that watch (pv1222)

As designed: `preyWatch` in `seenFirst`, and `openTo` in place of (1 − stalking), tried at `EYES` / `STALK_UNSEEN`
0.25 / 0.7 and 0.15 / 0.85, on c + the stalker rule at 0.6. Ten years from year 30, single replicates:

| year 10 | gazelle w1 | gazelle w2 | roe w1 | roe w2 | boar w2 | deer w2 | cheetahs w1 | cheetahs w2 | people w1 | people w2 |
|---|---|---|---|---|---|---|---|---|---|---|
| main before B | 2.43M | 1.41M | 7.06M | 9.31M | 2.29M | 1.08M | 4.2k | 2.9k | 22.9k | 23.6k |
| c + stalker 0.6 | 1.61M | 0.73M | 5.46M | 7.11M | 2.33M | 1.22M | 3.5k | 2.8k | 23.2k | 23.6k |
| + watch 0.25 / 0.7 | 2.44M | 1.03M | 5.68M | 7.15M | 2.28M | 1.24M | 3.6k | 2.4k | 22.9k | 23.8k |
| + watch 0.15 / 0.85 | 1.76M | 0.81M | 5.40M | 7.14M | 2.24M | 1.22M | 2.9k | 2.4k | 23.0k | 23.5k |

- **At 0.25 / 0.7, world 1's gazelle stand level at main's numbers.** World 2's end 40% above c's but still fall
  3-4% a year, against 1-2% on main.
- **The beasts take less of the gazelle.** At year 10 they kill more in all, from a larger stock: 17% of the gazelle
  in w1 against 19%, and 20% in w2 against 22%. Leopards and lynx now go unseen for only part of their approach, and
  they lose most there.
- **Roe, boar, deer and people barely move.** Roe are a few percent up. Bands still kill few gazelle (1.4-1.7k a
  year) and as many boar and roe as before. Boar and roe watch less than before against beasts, but small groups
  and the short count of their meetings keep that small.
- **The cheetahs pay.** In w2 they are 2.4k against main's 2.9k, and hunger is half their deaths as before. The
  gazelle now see them first more often (senses 4 against 6, herds of 12). Their numbers want watching.

Pushed further (px1222, pm1222):

| year 10 | gazelle w1 | gazelle w2 | cheetahs w1 | cheetahs w2 | roe w2 | boar w2 | people w2 |
|---|---|---|---|---|---|---|---|
| main before B | 2.43M | 1.41M | 4.2k | 2.9k | 9.31M | 2.29M | 23.6k |
| watch 0.25 / 0.7 | 2.44M | 1.03M | 3.6k | 2.4k | 7.15M | 2.28M | 23.8k |
| watch 0.3 / 0.65 | 3.13M | 1.29M | 3.4k | 2.6k | 7.23M | 2.34M | 23.9k |
| watch 0.35 / 0.6 | 4.16M | 1.93M | 1.3k | 2.5k | 7.48M | 2.29M | 23.7k |
| watch 0.45 / 0.5 | 6.15M | 3.80M | 0.2k | 0.6k | 8.01M | 2.39M | 23.7k |

- **The response is steep.** From 0.3 / 0.65 on, the gazelle outgrow main and the cheetahs, which live almost wholly on
  them and half-stalk them, starve. Being seen first counts as a clean escape, though a cheetah that is seen often
  still wins the sprint.
- **At 0.3 / 0.65,** world 2's gazelle slide 1.5% a year, as main's do. World 1's rise to 3.1M, 29% past main, and
  level off at years 9-10. The cheetahs fall to 1.8k in world 1 by year 4 and come back to 3.4k as the gazelle grow:
  the numerical response we set out to get. Other prey and people are as at 0.25 / 0.7.

Set on claude/predator-numbers: `EYES` 0.3, `STALK_UNSEEN` 0.65.

## Order and checks

Build B first: it is the most contained, and the functional response is measurable on its own. Then A, then C.

After each, rerun the response probe (KindCut, roe ×0.3, ×1, ×3, 5 years, both worlds). It should show:
- kills of roe a lynx (and a leopard) rising with roe density, past their need's flat line;
- lynx numbers rising with roe (A, C);
- the predators' share of roe deaths rising with roe density, and hunger's falling;
- roe at ×1 ending below where they start, without the lynx collapsing at ×0.3.

Then a 10-year check of both worlds against wg1221. It should check:
- forest roe (now 19-27 a km²) and the hunters' densities against their field ranges;
- carrion and the scavengers;
- people's use of the forest.

## Separately: why wolves pass up roe

Wolves kill about one roe a year (rr1221). Their catch of roe in forest is 0.2, against the lynx's 0.86, because cover
strips a courser's catch (`coverLeaves`, `closingIn`). In Białowieża wolves kill red deer most and roe less, but not
almost never (from memory). This is a parameter question in the cover rules, apart from A-C, and wants its own trace.

## What holds the forest roe now (rt1223, rl1223, 2026-12-23)

On main 3357ace3 (#886), year-10 saves of pm1222, one replicate a world.

- **Food holds them.** In a press from the save (roe ×0.3 and ×3, 60 weeks), hunger held them: 127% of the holding in
  w1, 145% in w2. The beasts pushed the other way, −41% and −58%. A roe's yearly odds of being killed by them fell from
  0.27-0.32 at ×0.3 to about 0.06 at ×3. Their kills barely rose, from about 0.65M a year to 1.2M.
- **Roe are fed in full.** Their food score is 0.94-0.99 the year round. They eat 44% of the browse the residents take.
  Plant-eaters in temperate forest weigh 1,370 kg a km², roe alone some 520.
- **Cut to the record's numbers, roe stay low in w2.** Over 10 years at ×0.15 (about 2.4 a km² of forest), they fell to
  1.7. Beasts caused 52% of their deaths and hunger 8%. In w1 they climbed back 4-9% a year, and at ×0.05 in w2 2.5% a
  year.
- **Worlds start at the record's roe, but the hunters start far lower.** Settled-start gives roe 3 a km² of land, but
  leopards only 0.0017 and wolves 0.023. In the settle runs (guilds1218), forest roe stood at 14 a km² by year 10, and
  the hunters have never caught up.
- **The hunters' numbers don't follow the roe.** At year 10, at full roe and at roe ×0.15:

  | | roe | lynx | leopards | wolves |
  |---|---|---|---|---|
  | w1 full | 5.8M | 14.7k | 14.5k | 42.8k |
  | w1 ×0.15 | 1.2M | 17.4k | 11.2k | 51.3k |
  | w2 full | 7.2M | 13.4k | 20.3k | 50.4k |
  | w2 ×0.15 | 0.6M | 10.9k | 9.4k | 42.4k |

- **Rivals hold the hunters, not hunger.** In w2 forest, leopards stand at 0.046 a km² against a room of 0.033, wolves
  at 0.080 against 0.070, and hyenas at 0.108 against 0.073. Rivals, young killed by rivals and homeless dispersers cause
  63% of leopard deaths and 33% of wolf deaths. Hunger causes 4% and 7%. Lynx stand at 0.030 against 0.057, but rivals
  still cause 27% of their deaths where they crowd, and leopards another 10%.
- **Room hardly follows roe, because boar make most of it.** The forest's game bears 384 kg a km² a year in w2, of which
  roe give 85.
- **At the record's lines.** Wolves stand on Fuller's line for the forest's plant-eater weight (about 0.08 a km²), and lynx
  at Białowieża's 0.02-0.03. But those lines were measured where prey and hunters are in balance. Where prey stand ten
  times over, hunters must stand over their lines to bring them down (Olli 2026-12-23).
- **A lynx's kills rise with the roe.** A grown lynx kills 8 roe a year at ×0.15 and 25 at full roe, but 26-31 game in
  all at any level. It hunts 0.82-0.97 of its party-days whatever the roe, and is fed 0.93-0.99.

## Design: rivals fight when food is short (proposal, 2026-12-23)

**What it is now.** Past the room (`holdersAt` = `securedShare` 0.19 × the yearly yield of what the hunter lives on ÷
its need), the grown at a place die at `floaterDeaths` 0.6 a year for each floater to a holder (`strife`), their young
`STRIFE_YOUNG` times as often. Dispersers settle only where there is room, and die homeless on the way. The deaths fall on
holders and floaters alike, so a fight costs both sides. But the rate goes by the room formula alone: hunters fed in
full, 1.4 times past their room, still kill each other as if starving.

**The record** (from memory, not checked):
- Wolves' killing of wolves rises with wolf numbers against their prey, not with wolf numbers alone (Cubaynes et al.
  2014, Yellowstone).
- Territories shrink and overlap where prey is rich: wolves (Fuller 1989), lynx (Herfindal et al. 2005).
- A fight to the death costs the winner too. Animals avoid it when the ground feeds them both.

**The rule.** A hunter's room at a place becomes the greater of two things:
- the yield room it has now (`holdersAt`), which still decides where there is room on ground no hunter holds yet;
- what the hunters standing there show it holds: their heads × their year's mean of being fed ÷ `FED_ROOM`.

```
room = max(holdersAt, heads × fedYear / FED_ROOM)
```

- `fedYear` is the mean over the months of `fedByMonth`, which is kept already and saved, so no new memory is needed.
- `FED_ROOM` is about 0.95, a constant. While those there eat 95% of their need or more, the place holds more than stand
  there. No one fights, and the dispersers settle in.
- Once they go short, room falls below heads. Strife rises with the hunger, as in Yellowstone. The prey they share sets
  how many there are.
- The same room serves strife, settling and moving (`roomAt`), so the deaths don't just move from rivals to homeless.

**What it should do.** Hunters' numbers follow what actually feeds them. Where roe stand at 20 a km², lynx, leopards and
wolves should rise past their lines until they go short, which brings the roe down. Where the boar and small prey keep
them up, the roe may be held low, as in w2 at ×0.15. This is apparent competition, which Białowieża has too.

**Risks:**
- **Overshoot and swings.** Hunters can rise on prey that stands but can't bear the take. A year's mean of being fed slows
  it, and so does breeding once a year.
- **Side prey.** Gazelle and wild goat may be eaten harder by hunters fed on roe and boar. Cheetahs, lions and hyenas
  may rise on small prey (terp1203: by the week's food alone, cats lived on rodents and ate the roe to a tenth).
- **People.** More forest beasts make the forest more dangerous to people. That may move them out of it, which the
  Natufian balance wants, but it needs reading.

**Check** (10 years, both worlds, from the pm1222 saves, then the same with roe cut to ×0.15):
- forest roe heading for 1-5 a km², with the beasts' share of their deaths rising;
- lynx, leopards and wolves with their room, rivals' and homeless shares, and fed;
- gazelle, wild goat, deer, boar and cheetahs;
- people by biome, houses and camp moves.

`FED_ROOM` may be tuned from the check. Holding hunters at their lines with roe still high would mean the rule is too
weak.

## Built: rivals fight when food is short (fr1223, 2026-12-23)

Built on claude/rivals-by-want (b5bbdbd5) as designed, `FED_ROOM` 0.95. The room is the greater of the yield room and the
grown hunters there × their year's mean of being fed (`fedYear`, from `fedByMonth`) ÷ 0.95. It serves strife, moving,
settling and the hunters' crowding alike. The check ran 10 years from year 30 on both worlds, one replicate a world,
against pm1222 (main 3357ace3).

| year 10 | roe | forest roe a km² | lynx | leopards | wolves | cheetahs | gazelle | deer | boar | people |
|---|---|---|---|---|---|---|---|---|---|---|
| w1 main | 5.81M | | 14.7k | 14.5k | 42.8k | 3.4k | 3.13M | 1.18M | 1.81M | 22,930 |
| w1 built | 3.45M | 8.6 | 17.0k | 20.6k | 36.8k | 0.7k | 2.33M | 1.04M | 1.88M | 23,312 |
| w2 main | 7.23M | 20.7 | 13.4k | 20.3k | 50.4k | 2.6k | 1.29M | 1.27M | 2.34M | 23,947 |
| w2 built | 4.20M | 10.9 | 14.1k | 35.6k | 47.6k | 0.6k | 0.99M | 1.06M | 2.39M | 23,588 |

- **Roe fall by two-fifths, and are still falling.** In w2 they peaked at 6.8M in year 4, then fell 15-25% a year. The
  beasts now cause 56% of roe deaths, against 33% on main, and hunger 15%, against 23%.
- **Hunger now holds the hunters, not rivals.** Deaths in w2:
  - leopards: hunger 42%, homeless 23%, rivals none (main: rivals and their young 49%, hunger 4%);
  - wolves: hunger 28%, homeless 14% (main: rivals 22%, hunger 7%).

  No place stands past its room.
- **Leopards gain most.** Forest leopards stand at 0.078 a km² in w2, and steppe leopards at 0.047, twice main's.
  Hunters on the steppe kill 0.61 of what the game there bears.
- **Cheetahs crash, by about four-fifths.** Hunger causes 73% of their deaths. They stand at 0.003 a km² on the steppe
  against a room of 0.014: the leopards eat their gazelle. Gazelle fall a quarter.
- **Lynx barely move,** and lose young to leopards (9% of their deaths).
- **People are unchanged:** temperate forest 0.058-0.063 a km², houses at 32-35% of bands, camp moves 0.7 a year with
  houses and 3.9-4.0 without.
- **The low-roe start stays lower.** Roe cut to ×0.15 stood at 0.92M (w1) and 0.42M (w2) by year 10, against 1.17M and
  0.59M on main. The beasts caused 41% and 59% of their deaths. Lynx in w2 fell to 5.1k, against 10.9k on main.

**Open:** cheetahs and gazelle, against leopards on the steppe; forest leopards possibly too many for the region's record
(from memory: Persian leopards stand at 0.5-2 a 100 km², not 8); where the roe settle.

## The cheetahs under rivals by want (ct1223), and seen hunters (fs1223, fv1223, 2026-12-23)

**Why the cheetahs fell** (ct1223, a year from the year-10 saves, w2 steppe, main against rivals by want):
- They are held by hunger, not by room: 0.0034 a km² against a room of 0.014. Hunger causes 73% of their deaths
  (main 48%).
- Their kills don't change: a grown cheetah kills 90-105 game a year in both, is fed 0.93-0.96, and hunts 0.91-0.94 of
  its party-days.
- The steppe's other hunters grew round them:

  | w2 steppe | leopards | striped hyenas | cheetahs | lions |
  |---|---|---|---|---|
  | main | 0.027 | 0.084 | 0.015 | 0.0047 |
  | rivals by want | 0.047 | 0.138 | 0.0034 | 0.0029 |

- The gazelle bear less (33.6 → 24.6 kg a km² a year), and the hunters kill 0.61 of what the game bears, against 0.49.
- A cheetah loses more of each kill to scavengers: 0.27-0.32, against 0.23-0.29.
- The generalists live on boar, goats, roe, small prey and carrion. The cheetah lives on gazelle alone, and loses the
  contest for them.

**Seen hunters hunt on** (Olli 2026-12-23: a stalker seen should not fail outright). Before, a meeting the game saw first
was a clean escape. Two forms were tried, with rivals by want, 10 years from year 30:

| year 10 | gazelle w1 | gazelle w2 | cheetahs w1 | cheetahs w2 | roe w1 | roe w2 | wolves w2 | people w2 |
|---|---|---|---|---|---|---|---|---|
| main | 3.13M | 1.29M | 3.4k | 2.6k | 5.81M | 7.23M | 50.4k | 23,947 |
| rivals by want | 2.33M | 0.99M | 0.7k | 0.6k | 3.45M | 4.20M | 47.6k | 23,588 |
| + by stalking (fs) | 1.36M | 0.63M | 0.2k | 0.4k | 3.32M | 4.10M | 53.3k | 23,552 |
| + by speed (fv, kept) | 1.97M | 0.84M | 2.0k | 1.8k | 3.19M | 4.08M | 49.1k | 23,389 |

- **By stalking** (seen, it keeps the run part of its hunt, 1 − `stalking`) was worse for everyone. Wolves (stalking
  0.3) kept 70% of the gazelle that saw them, stood at 0.096 a km² on the steppe, and halved the gazelle there.
- **By speed** (`goesOn`, `runEdge`): seen, a hunter runs down as many as its speed edge makes up, 1 − prey's speed ÷
  its own, none if the prey is as fast.
  - A cheetah keeps 0.24 of the gazelle and 0.33 of the roe that see it. Wolves, leopards, lynx and people keep none
    of the gazelle or roe.
  - Cheetahs are three times rivals by want alone, but are falling from 4.7-5.2k at year 2.
  - Gazelle fall 6-14% a year at year 10. Steppe gazelle stand at 5.7-6.5 a km² (main 9.55). Steppe cheetahs stand at
    0.005-0.011.
  - Houses and camp moves are as main.
- **Striped hyenas grow most of all:** 0.13-0.20 a km² in forest and 0.08-0.12 on the steppe. They live on carrion and
  small prey.

**Open:** the gazelle and cheetahs are still falling at year 10, so where they settle needs a longer run. Hyenas may be
too many (from memory: striped hyenas stand at about 0.01-0.1 a km²).

## Twenty years under rivals by want and the speed edge (f20-1223, 2026-12-23)

The fv1223 build (FED_ROOM 0.95, seen hunters run down by their speed edge) run 20 years from the year-30 start on both
worlds, one replicate each. Heads on the map, years 10 and 20:

| | roe | gazelle | cheetahs | lynx | leopards | wolves | striped hyenas | people |
|---|---|---|---|---|---|---|---|---|
| w1 y10 | 3.19M | 1.97M | 2.0k | 16.9k | 18.2k | 36.9k | 310k | 23,190 |
| w1 y20 | 1.44M | 1.30M | 0.38k | 17.9k | 11.1k | 42.8k | 369k | 25,984 |
| w2 y10 | 4.08M | 0.84M | 1.8k | 14.3k | 34.5k | 49.1k | 204k | 23,389 |
| w2 y20 | 0.76M | 0.46M | 0.59k | 5.8k | 11.2k | 33.5k | 172k | 25,919 |

By year 20 the prey level off: over the last year roe -8% / +2%, gazelle -1% / +3%, cheetahs +3% / +16%. The hunters
overshot the falling prey and are now held by hunger (leopards 56-64% of deaths, lynx 46-51%, wolves 36-44%, cheetahs
52-64%, rivals none); w2's lynx crashed from 18.8k at year 14 to 5.8k.

Densities at year 20, per km² of each country (w1 / w2):
- temperate forest: roe 3.2 / 2.0 (record some 2-10, from memory), wolves 0.057 / 0.049, leopards 0.022 / 0.019,
  lynx 0.017 / 0.009, striped hyenas 0.14 / 0.12 (still above the record's 0.01-0.1, from memory);
- steppe: gazelle 4.5 / 3.2 (main 9.55 at year 10), cheetahs 0.001 / 0.005 (field 0.005-0.02), wolves 0.054 / 0.057.
- Roe die of hunger 32% and hunters 30% in w1; hunters 54% in w2. Gazelle die of hunters 51-53%.
- People rise to some 26,000 on both (main some 24,000 at year 10).

What a cheetah kills (cp1223, w2 year-10 save, a grown head a year, of 82.7 game): gazelle some 54, wild goat 17.4,
roe 8.0, boar 2.9 (mostly young), onager 0.4; small prey 0.01 of its food. Nothing ties it to gazelle: it takes game
of 0.25-3 times its weight on open flat ground, and cover, trees and crags keep it off the rest. A lead, not checked:
where gazelle are under 0.5 a km² the small prey "could feed" some 0.7 of a cheetah, yet those cheetahs ate 0.25-0.75
of their need while hunting game 0.96 of their party-days.

## Why hungry cheetahs do not turn to small prey (sp1223, 2026-12-23)

A trace of every resident hunt and small-prey meal of the cheetahs over a year (SmallPreyTrace, probe hooks
`huntTrace` / `smallTrace` on HexFauna, null in runs), on the fv1223 world-2 save at year 10 and the f20-1223 saves at
year 20, by the gazelle heads a km² where the cheetahs were:
- The game hunt pays what it promises, everywhere: expected 1.66-2.23 times a party's need for each day hunted, got
  1.60-2.23, even under 0.5 gazelle a km² (the goats, roe and young boar make it up). Hardly any hunt (0-3%) is given
  up for small prey, which would pay 0.54-0.78 of their need a day.
- They hunt 0.37-0.65 of the week's party-days; small-prey meals find days left in about half the cases.
- When there are days left, they ask small prey for 0-2% of the week's need, and catch 96-100% of what they ask, in
  every month (no summer sleep of the rodents to speak of). (Counted with the no-days asks, got/asked read 0.02-0.19:
  the probe's first count, wrong.)
- So the small prey is not failing them, and on the average they are not short of game either. The earlier "could
  feed 0.7" was right and beside the point: the rule ranks foods correctly.
- Not traced yet: what keeps them at fed 0.93-0.96 against a game rate that would feed them in 0.6 of the week. Every
  animal-food ask is scaled by `avail` ([reachOf]: crags, the water tether and biting insects), and the ask cut by it
  is not asked again; and the hunger deaths fall in the few weeks fed 0.5-0.75 (5% of head-weeks, 55% of the hunger
  deaths, ct1223).

## The cheetahs' hungry weeks (hw1223, 2026-12-23)

HungryWeeks (probe hook `feedTrace` on HexFauna, null in runs): each week of a cheetah's animal food at each place over a
year, binned by how fed it left them, weighted by feeding heads (grown and half the young); fv1223 w2 at year 10 and the
f20-1223 saves at year 20 alike:
- 36-45% of their head-weeks end under 0.99 fed: 13-16% at 0.75-0.9, 3-7% at 0.5-0.75, 1% or less under 0.5.
- In every one of those weeks they hunted the whole week (1.00 of the party-days), on game paying 0.64, 0.85 and 0.96
  of the family's need a party-day in those bins; in the fed weeks it pays 1.12-1.16 and they hunt 0.91-0.93.
- Their reach is no part of it: reach 0.98-1.00, the water tether, biting insects and crags 1.00.
- Nor the season or thin game: winter 0.16-0.35 of the hungry weeks against 0.37-0.39 of the fed; gazelle 2.7-6.3 a km²
  there against 3.3-11.3. They have a few more young a grown head (1.38-1.55 against 1.27-1.36).
- Small prey would pay some 0.7 of a grown party's need a day, less than the game, and the week is spent: so none.
- So the cheetahs are held by time: what a party's kills a day bring against a family's need (the 1.7 times a party's
  need, sp1223, is without the young, who make the family's need some 1.7 times the party's). The days a kill takes
  (meeting, the odds of a kill, stalks, handling, eating) are what to read next against the field.

## A cheetah's days a kill (kd1223)

KillDays probe (src/probes/.../KillDays.kt, hook `offerTrace` in `huntResidents`, idle unless set), one year each on the
fv build's w2 year-10 save and the f20 year-20 saves of w1 and w2. Weighted by kills.

| save | kills a party-day hunting | days a kill | searching | stalks | handling | danger | eating |
|---|---|---|---|---|---|---|---|
| w2 y10 | 0.49 | 2.02 | 0.53 | 0.22 | 0.17 | 0.07 | 1.03 |
| w1 y20 | 0.38 | 2.63 | 0.68 | 0.22 | 0.20 | 0.18 | 1.36 |
| w2 y20 | 0.38 | 2.64 | 0.74 | 0.20 | 0.19 | 0.16 | 1.35 |

- **Eating is half of every kill: 1.0-1.4 of 2.0-2.6 days.** A grown gazelle eaten (16.8 kg) takes the family 0.73-0.77
  days at `EATING_RATE` 0.15 kg a kg of hunter a day, counted on the party and half its young. Searching is a quarter,
  stalks, handling and danger the rest.
- **Gazelle: kill odds 0.32 a try** (from memory, not checked: field gazelle hunts succeed about half the time for fawns,
  a third for grown). **Grown gazelle are seen first 0.64-0.69** of meetings and the cheetah goes on with 0.04 of each
  herd's meetings (one head of the herd). Fawns: seen first 0.08-0.18, 0.67-0.82 gone on.
- **Image 0.70-0.86** for gazelle, catchable 0.90-0.92.
- **Boar are 3-21% of the kills** (w2 y10, w1 y20): grown boar of 90 kg at kill odds 0.07-0.08, with 0.6 days of danger
  and 3 days of eating each. Ostrich are 4-20%. From memory, not checked: cheetahs seldom take boar or grown ostrich.
- **From memory, not checked:** a Serengeti female with large cubs kills about once a day. A family eats a gazelle in
  under an hour, and lies up to digest afterwards. Here it kills every 2.0-2.6 days of hunting, and the eating takes
  about a day of hunting time each time.

What this means: `EATING_RATE` is both the meal's clock and the gut's weekly ceiling (`most`, the packs' `gutKg`), for
every hunter. A day of eating here is a day not hunting. For a real hunter the meal is short and the digesting lies in
the hours it does not hunt anyway (night for a cheetah). So the clock charges the cheetah's hunting time twice: once by the
ceiling, once by the days. It binds most on a family with cubs, because the cubs add mouths but not hunters.

## Design: the meal's time apart from the gut's room, and the cost of a try (proposed 2026-12-23)

### A. Meal time apart from the gut

**Now.** `EATING_RATE` (0.15 kg a kg of the eater a day) does two jobs at every site:
- the gut's weekly room (`most` in `huntResidents`, the packs' and bands' `gutKg`);
- the days a kg of a meal takes, charged against the week's days. This is `eats` in `huntResidents`, `ForageWeek.eats`
  (added to every food's days a kg: small game, picking, fruit, seed), and `smallDaysPerKg`'s `SMALL_EATING`.

So the meal takes days the hunter could have hunted: a cheetah family spends 0.73-0.77 days on each grown gazelle
(kd1223). From memory, not checked:
- a beast of prey gorges a fifth or so of its weight at a sitting, within about an hour;
- a cheetah family eats a gazelle in under an hour, hurried by the hyenas and lions about;
- the digesting lies in hours it does not hunt anyway.

**Proposal.**
1. A beast of prey ([Catalogue.beastOfPrey]) eats meat at a kill at `MEAL_RATE` kg a kg of it a day: **2**, an estimate
   (a fifth of its weight in about 2.4 hours, the meal and a rest by the kill). That is 13 times `EATING_RATE`. It applies
   to its kills (`time[m]`) and its small prey (`SMALL_EATING`'s site).
2. `EATING_RATE` stays as the gut's room, untouched at every site. The leaving rule (`shareAtWorth`, the marginal value of
   the next kg) stays on the gut's clock too. What a kg of muscle costs a hunter that kills easily is the room it takes
   in the gut, which a kg of the next kill's best could fill; it is not the minutes of eating. So the lynx among many roe
   still eat the best and leave the rest: the killing past need just tuned is kept.
3. People keep `EATING_RATE` for their meals at every site: they butcher, carry, cook and chew. Their days are not touched,
   so this does not tune people.

**Expected.** A cheetah kill takes 2.0-2.6 days now and would take about 1.0-1.4, so kills a day hunting about double.
The same goes for wolves, lynx, leopards and hyenas wherever time binds them. Hunger holds 36-64% of their deaths now
(f20-1223). So they should rise until their game thins: the numerical response asked for. That needs a 10-year check
on the year-10 and year-20 saves, against roe, gazelle, boar and deer at field densities.

### B. Boar and ostrich against the cheetah: would a hungry cheetah take one given the chance?

Yes. A hungry cheetah takes an ostrich chick readily, and a half-grown boar or a sow, or a grown ostrich, now and then.
The model lets it: they are offered, ranked by what they pay a day, and taken when they raise the rate. Taking them is
not the fault. Checking the terms of the interaction:
- **Kill odds** 0.07-0.08 a try for a grown boar or ostrich (size two to two and a half times the cat's, `catchable`
  0.21-0.23). Plausible: a 45 kg cat cannot easily throttle a thick-necked sow or bring down a kicking ostrich.
- **Danger is charged per kill, but a try is where the tusks and kicks are met.** A cheetah that fails 92 of 100 tries
  at grown boar meets the tusks in all 100. It pays the risk on the 8 kills only, as if failing were safe. This is the
  fault, and it is at every site of `foughtBack` (`dangerDays`, the residents' `fought`, the packs' and bands'
  `preyFoughtBack`): odds for hard game are counted as low as for easy game.
- **Fix.** `foughtBack` becomes the risk of a try (closing in on the game). The kill's risk is that over the kill odds,
  both in its danger days and in the hunters actually lost. `FOUGHT_BACK` is rescaled so bands lose to their game as
  many a year as now (about 1 a thousand), measured in the same run. Bands are not tuned: their losses stay where the
  record puts them.
- **Expected for the cheetah.** At the same per-year losses the per-try risk is lower for easy game and higher for
  hard game. A grown boar's danger rises from 0.6 days a kill to a few days, and a grown ostrich's likewise; gazelle
  and fawns barely move. The cheetah then takes boar and ostrich only where its other game pays less than they do even
  with the risk: when it is hungry and they are near. That matches the question. The same goes for wolves on boar and
  lions on buffalo, which become dearer to try and are taken more selectively.
- **Left for later** (not proposed now): beasts have no wounds, only deaths. For a sprinter a torn leg means starving,
  but beasts have no hurt state to carry it.

Order: build A and B together on this branch, then one 10-year check of three saves on katastrofialue (about 2 hours
for 10 years, in parallel), reading hunters, prey, the cheetah's days a kill (KillDays) and bands' losses to their game.

## Built: meal time apart from the gut, danger per try (pt1223)

Commit 1b55efd2 on this branch:
- `MEAL_RATE` 2 for a beast at its kills, its carrion and its small prey; `EATING_RATE` stays as the gut's room and the
  leaving rule's clock. People are unchanged.
- `foughtBack` is the risk of a try. Danger days and hunters lost are counted over the tries a kill takes, in the
  residents' hunts, the bands' game offers and `huntGame`.
- `FOUGHT_BACK` 0.00125 → 0.000085. One year from the fv1223 year-10 saves: bands lost 130-134 a year counted a try at
  the old constant, against 9 before. Scaled by 9/132.

10 years, both worlds, from the start, against fv1223 (same build without these changes). Single replicates.

| year 10, heads | fv w1 | pt w1 | fv w2 | pt w2 |
|---|---|---|---|---|
| roe | 3.47M | 1.62M | 4.52M | 1.79M |
| gazelle | 1.90M | 0.96M | 0.82M | 0.35M |
| wild goat | 1.71M | 1.22M | 1.93M | 1.34M |
| boar | 2.10M | 1.80M | 2.51M | 2.13M |
| deer | 1.05M | 0.90M | 1.05M | 0.85M |
| wolves | 33.1k | 48.9k | 48.0k | 47.3k |
| leopards | 18.6k | 12.6k | 36.4k | 27.5k |
| lynx | 15.0k | 14.9k | 12.9k | 11.8k |
| cheetahs | 1,975 | 915 | 1,917 | 1,412 |
| lions | 1,059 | 1,207 | 2,940 | 3,299 |
| striped hyenas | 73.7k | 71.6k | 97.8k | 90.7k |
| people | 23,180 | 23,546 | 23,213 | 23,959 |

A km², year 10:
- **Temperate forest:**
  - roe 8.0 / 10.7 → 2.9 / 3.3;
  - boar 6.2 / 7.5 → 5.1 / 6.1;
  - deer 2.2 / 2.3 → 1.7 / 1.8;
  - wolves 0.052 / 0.080 → 0.068 / 0.080;
  - leopards 0.037 / 0.079 → 0.025 / 0.056;
  - lynx 0.021 / 0.030 → 0.020 / 0.024;
  - striped hyenas 0.13 / 0.20 → 0.14 / 0.18.
- **Steppe:**
  - gazelle 6.5 / 5.7 → 3.2 / 2.4;
  - wild goat 3.5 / 7.8 → 2.2 / 4.9;
  - cheetahs 0.005 / 0.011 → 0.002 / 0.006.

From memory, not checked: roe in predator-rich European forest (Białowieża) about 2-5 a km², goitered gazelle 0.5-5 a
km², Asiatic cheetahs 0.002-0.01 a km².

- **Prey fall where game was easy to kill.** Roe fall to about 40% of the baseline, gazelle to about half, wild goat to
  70%, boar and deer about 85%. Roe in forest are now in the predator-held range.
- **Hunters:** wolves +48% in w1, flat in w2. Leopards -25% to -33%, cheetahs -54% / -26%. Lions +10%, lynx flat.
- **Hunger still leads deaths:** leopards 0.53-0.54 (was 0.39-0.45), cheetahs 0.66-0.72, lions 0.45-0.66, wolves
  0.25-0.31 (was 0.35-0.37).
- **The cheetah's days a kill:** 1.50 / 2.03.
  - Eating 0.07-0.10 (was 1.0-1.4), but searching 1.05-1.29 (was 0.53-0.74): its game is thinner.
  - Boar and ostrich are no longer among its main kills.
  - Hungry head-weeks 30-33% (was 36-45%).
- **People lost to their game: 24-26 a year (about 1 a thousand), against 8-10 in fv1223.** The calibration from the
  saves predicted the old level. Over ten years bands meet thinner easy game and try harder game more. 1 a thousand is
  the level this constant's note aimed at before (about the Hiwi's accidents); 0.4 is where it had drifted.
- The limit checks are as in fv1223 (lynx growth from year 1, people taken by beasts), plus one hex over 50 t/km² of
  residents in w1.
