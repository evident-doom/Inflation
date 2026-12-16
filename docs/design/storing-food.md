# Laying food by: a proposal

Written 16 Dec 2026. Olli said to go on the same day; A and B are built and
tested; C was built, tested and taken out again (Results, below).

## What is wrong

People starve in late winter: 3-16 hunger deaths per 1000 a year, nearly all in bands with under a day of food left.
Foragers hold 2-6 days of food and farmers 13-17, against an aim of 34-57 days for most settled bands (30 days, plus
the lean days they foresee).

Planning bands want to lay food by, and have the time. Two rules stop them. Both were checked with a counting probe that
changes nothing (`/runs/storeprobe1216`: three settled worlds, 3 years; one fresh world, years 3-6).

**1. A worn tool stops all storing.** While any tool a band knows is below half a kit, `storeWork` cuts its storing, to
nothing at the hand-set way and to a small part by the nets, so that it mends first (`MEND_BELOW`, Olli's choice, from before the planner). Under the planner this holds in
93-94% of settled band-weeks and all fresh ones. In about half of them (37-67% by month) every worn tool is one the
planner was not making, because it does not pay or is never weighed (the pick). Those kits never mend, so the bands never store.

**2. The planner sees almost no worth in stores.** It scores them in lives, from a forecast that rarely foresees hunger:
filling the stores was worth something in 0.1-1.6% of 2,400 sampled weeks. Stores get 0-1% of the few days they ask.

Removing either rule alone would change little: without the first they ask for days and are refused, without the second
they do not ask.

Drying is a smaller matter than first thought. Bands have only 7-18 days' worth of fresh meat and fish left over a
person a year, and already dry about half of it. Scoring drying in lives was tried on 31 Oct and dropped: it got 0-1% of
its days, for the same reason as rule 2.

## The proposal

**A. A worn kit no longer stops a planning band from storing.** The planner already weighs tools against other work, so
the older rule does the same job twice. Clothes still come first, as now.

**B. Stores are weighed in days saved**, as sown grain, herds, houses and tools already are:

> worth of a day = share that keeps x food a day's foraging brings now / food it brings in the leanest month

The band stores when this is above 1, and weighs it against houses, tools and sowing, best first. If the forecast does
foresee deaths, stores still come first, as today. The band's own records supply both returns (`Band.forageReturn`), and
the store aim stays as it is, so it stops once it has enough.

**C. For the stores, it picks food that keeps.** Each food counts for the share that would last: grain and nuts nearly
all, fruit little, fresh meat as far as the band can dry it. Drying is weighed in days the same way. This uses the
weights already in `ForageWeek` (`storeWill`), now fixed at 1.

No new setting and no limit from outside: bands still choose, by what they have lived.

## What it should do

A day's foraging brings about 6 kg of need in late summer and autumn in settled worlds, and about 3 in late winter.
By the probe, per band-week, in the settled worlds:

| | Late summer and autumn (month index 7-10) | Late winter and spring (1-4) |
|---|---|---|
| Storing pays (B) | 86-98% of band-weeks | 34-39% |
| Time left after essentials and customs | 38-48% of the week | 9-13% |
| Time storing would take | 20-27% of the week | 2-4% |

So bands would store in autumn and hardly at all in spring, with no season written into the rule. Those days could lay by
more than the aim asks, so the aim would be the limit. This is an upper bound: it assumes one kind of keeping for all
food, and that more gathering does not thin out what is there.

Not known until tested:

- whether the bands that starve are ones that could have stored, or ones on land too poor all year;
- whether it helps farming. Farmers lack seed corn and eat it when hungry, so it may, but autumn storing also competes
  with sowing for the same days.

## Risks to watch

- More autumn hunting, so fewer deer and boar. C should turn the extra work toward nuts and grain.
- Less leisure, and fewer days for materials, training and skins.
- More people, if fewer starve, and so more pressure on game.

## Test

Build A and B together, then C. For each, 3 fresh and 3 settled worlds for 20 years against the same code without it
(about the size of the boar runs). Read: hunger deaths by month, days of food held in November and in March, people,
farming's share and seed corn, big game, and how the week is spent.

## Results (16 Dec 2026)

Three fresh and three settled worlds, 20 years, against main 8fa86dc2, all on day1215's nets (`/runs/store1216`,
`/runs/store1216c`). Last five years, mean of the three pairs and their range:

| | A+B, fresh | A+B, settled | A+B+C, fresh | A+B+C, settled |
|---|---|---|---|---|
| People | +2% (-1 to +4) | +4% (+3 to +5) | -5% (-6 to -4) | -4% (-5 to -2) |
| Hunger deaths a head | -16% (-28 to +6) | -12% (-24 to +2) | -22% (-35 to +1) | +10% (+5 to +12) |
| Food held a head, by weight | +70% | +130% | +49% | +102% |
| Farming's share of band time, last year | 48 to 55% | - | 48 to 53% | - |

Game and hunters moved by 3% or less under A+B, but for oryx in the settled worlds, which are few and swing either way.

**A and B stay.** Most of what they lay by is fruit (9 to 47 days of need a person a year), which spoils within weeks.

**C is out.** Bands stopped taking the fruit, as meant, and laid by more nuts and grain (seed kept 13 to 22 days). But all
they laid by fell from 85 to 49 days a person a year, and people fell in all six pairs. The likely reason, not tested:
the weights act on the whole week's gathering, not only on the part laid by, so bands passed over quick fruit for slower food;
and fruit eaten over the next weeks, which spares those weeks' foraging, counted for nothing. Drying weighed in days was
in the same runs, so its own effect is not known.
