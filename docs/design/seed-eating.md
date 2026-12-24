# Seed on the ground

Status: design, 2026-12-24. Nothing built.

## Why

Gazelle stand at about a fifth of their room in Mediterranean woodland and a third of it on the steppe. Tracing them
(gv1224b, gd1224, world 1 / world 2):

- **Not habitat or reach.** Gazelle live on 83% / 68% of the Mediterranean woodland already, and newcomers to the empty
  rest seldom die there. Halving their dislike of cover (−1 → −0.5) raised their woodland numbers by a tenth at most.
- **Hunger in the dry season.** Where they stand they are fed 0.96 in spring, about 0.8 in summer, 0.68–0.72 in autumn
  and about 0.8 in winter. That holds even where they stand at under half their usual numbers.
- **Not short of forage.** They leave 97–99% of the week's grass and browse. The worth of what they pick falls to
  0.65–0.73 as the grass dries.
- **A fruit share hardly helps.** Giving them fruit 0.12 and mast 0.05 (gd1224) raised woodland gazelle by 26–39%.
  Autumn feeding only went 0.69 → 0.73, and they left 99% of the fruit. Fruit averages at most 0.25 g/m² over the land,
  and only at midsummer. A gazelle searching 162 m² a day needs about 0.7 g/m² to fill a 12% share.
- **Predators take the rest.** Predators cause 57–61% of gazelle deaths. Lynx alone kill about 115,000 a year in world 1.
  Hungry gazelle breed less, so predators hold them low.

What a gazelle lives on in the dry season is mostly seed: grass seed, the shed grain of wild cereals, pods and dry
flowers (from memory, not checked). In the model, seed that falls from the stalk goes straight into the litter, as if it
rotted on the spot. No large animal can eat seed at all.

## What the model does now

- **Seed on the stalk** (`HexFood.seeds`). Grass seed ripens in early summer (`SEED_FROM`–`SEED_TO` of the year's
  warmth) at `SEED_SHARE` 0.01 of the palatable herbs, taken out of the herbs. It is shed over `SEED_DAYS` 40, and what
  is shed goes to the litter. The stalk stock peaks at 73 / 55 kt and is almost gone within four months.
- **Wild cereal grain** (`HexFood.grain`). Grain ripens at `GRAIN_SHARE` 0.25 of the cereal grass. Ears that shatter shed
  it over the same 40 days, and what is shed goes to the litter. It peaks at 279 / 207 kt.
- **Who eats seed now:**
  - **People** gather grass seed off the stalk (`Food.SEED`) and reap wild grain. Both pay poorly at present: in the
    gatherers' pay, grass seed is 19% of the cut-off and grain 28%.
  - **Rodents** eat mast, then fruit, then stalk seed, then dig roots, and graze the rest.
  - **Ground birds** (chukar, quail, sandgrouse, rock dove) live on herbs and insects. They take no seed.
  - **Ostrich** has its seeds and flowers counted as fruit. The ostrich-food-pool note already asks whether that pool is
    too private.
- **Picking.** Fruit and mast are picked where they lie by `pickMost`: a Holling disc searching `pickM2PerDay` (500 m² a
  day at 90 kg), scaled by weight to the ¾ power. A gazelle searches 162 m² a day.

## What the record says (from memory, to be checked before building)

- **Seed banks.** Mediterranean and steppe annual grasslands keep large soil seed banks through the dry summer: thousands
  to tens of thousands of seeds a m². The banks are emptied mostly by the first autumn rains, when the seeds sprout.
- **Who eats the seed.** Harvester ants (*Messor*), rodents, granivorous birds (sandgrouse, larks, finches, doves,
  partridges) and ungulates. Harvester ants are the largest single seed eaters in Levantine steppe.
- **Gazelle diets.** Dorcas and mountain gazelle take seeds, pods and flowers in the dry season. Mountain gazelle in the
  Galilee and Golan browse more in summer.
- **Seed output.** Seed output of annual grasslands is commonly a tenth to a third of their above-ground growth. The model
  makes about 1–2% of the herbs into stalk seed, plus the cereal grain. See question 1 below.

## The design

### A. Fallen seed lies on the ground

- **The new stock.** `HexFood.fallenSeed` (kg/m²) is seed lying on the ground. Seed shed from the stalk and grain shed
  from shattering ears go into it, instead of into the litter.
- **Sprouting.** The seed sprouts when the soil is wet enough to sprout in, by `softness(p)` (the soil water the digging
  already uses). It sprouts at `SEED_SPROUT_DAYS`, about 14 days to lose half, so the first autumn rains empty most of the
  bank in weeks. What sprouts goes to the litter: the herbs regrow by their own rule and need no seed.
- **Rotting and ants.** In dry soil the seed is lost slowly, at `SEED_LIE_DAYS` of about 180. This stands in for ants and
  rot together. It also goes to the litter.
- **Fire.** A fire burns the fallen seed as it burns the litter.
- **Mass and saves.** The mass balance does not change. Seed reaches the litter weeks or months later than now, and never
  more of it. A save without the field loads with none on the ground.

### B. Plant-eaters eat seed

- **A new diet share.** `Diet.seed` is picked where it lies by the same `pickMost` as fruit and mast, with
  `PlantFood.SEED` getting its own patch spread and wear.
- **What they pick from.** Large animals pick from the fallen seed only. The stalk stays as it is, gathered by people and
  shed, so animals do not take people's standing harvest.
- **How it enters feeding.** In `forage` it is taken as fruit and mast are: first its share of the want, then to fill
  the gap.
- **Its worth.** Its nourishment is the grain's (about 3,300 kcal/kg). It is also counted as seed-quality forage for
  [leanDiet] and `forageQuality`, so a seed share lifts the worth of a dry-season diet.

### C. Who eats seed, and how much

| Eater | Now | Proposed |
|---|---|---|
| Gazelle | grass 0.5, browse 0.33, fruit 0.12, mast 0.05 | grass 0.5, browse 0.3, seed 0.12, fruit 0.05, mast 0.03 |
| Ostrich | grass 0.2, browse 0.4, fruit 0.4 (seeds counted as fruit) | grass 0.2, browse 0.4, seed 0.2, fruit 0.2 |
| Ground birds | herbs and insects | plant food from fallen seed first, then herbs |
| Rodents | mast, fruit, stalk seed, roots, herbs | add fallen seed after stalk seed |
| Wild boar | no seed | none for now (see question 3) |

- **Grazers and browsers** (onager, horse, aurochs, deer, roe, wild goat, mouflon, elk) get no share. They are bulk
  feeders, and the seed heads they crop come with the grass.
- **People** are unchanged: they gather from the stalk and reap the ears. See question 2.

### D. What to count

- **History:** a `biomass/fallen seed` column. Also fallen seed eaten, by kind, and how much sprouted and how much rotted.
- **Census:** a line on fallen seed: made, eaten by each kind, sprouted, rotted.
- **Probe:** fed-limits gets a "left of the fallen seed" column.

## What it should do to every population

| Population | Expected | Watch |
|---|---|---|
| Gazelle | fed better in summer and autumn, so more births; more of them on the steppe, in shrubland and in Mediterranean woodland | densities against 0.5–5 a km² on the steppe and up to 10–30 in good woodland; whether they overshoot |
| Lynx, wolf, cheetah, leopard, hyena | more gazelle prey, so more of them, as the predator-response principle wants | kills per predator; whether roe and boar get relief |
| People | more gazelle within reach in steppe and Mediterranean woodland | gazelle share of bands' kills (now under 1% of big-game meat; the record has 60–80% of Natufian fauna); steppe lean-year hunger (92–103 a thousand); settled share; forest share of people (now about 84%) |
| Rodents | food through the dry season after the stalk seed is gone | rodent numbers and crashes; foxes, jackals and eagles on them; people's small game |
| Ground birds | seed eaters, as they are | numbers; people's small game and eggs; eagles |
| Ostrich | its seed out of the fruit pool | numbers; whether people's fruit gathering eases |
| Wild boar | no change | boar on the steppe and in open woodland (they are already too many there) |
| Litter and soil | the same mass, later | soil organic matter over 10 years |
| Wild cereals | no change: the stand does not depend on its seed in the model | see question 4 |

## Order of work and checks

1. Build A and B with gazelle, rodents and ground birds. Run 10 years on both worlds against gd1224.
2. Move the ostrich's seed out of fruit. This can go in the same run, since its country barely overlaps the gazelle's.
3. Read the census against the table above. Gazelle feeding by season (fed-limits); gazelle density by country;
   predators; people's kills, hunger by country and the settled share.

## Questions for Olli

1. **Seed output.** The model makes about 1–2% of the herbs into grass seed. Field figures for annual grassland are about
   ten times that (from memory). Should seed output be checked and tuned as a separate step after this? Raising it would
   also make grass seed pay more to people, which would change their choices.
2. **People and fallen seed.** People could also sweep or pick up fallen seed and grain. Ohalo II has many small-seeded
   grasses. Leave people to the stalk for now?
3. **Boar and grain.** Wild boar eat shed grain and are known pests of grain crops. Leave them out for now, since boar in
   the open country are already too many?
4. **Seed and next year's stand.** In the model, seed eaten by animals cannot thin next year's wild cereal or grass stand.
   Seed eaters in nature do shape annual stands. Leave that for now?
