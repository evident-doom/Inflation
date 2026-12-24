# Hunting by patch: woodland gazelle and the hunters of the wood

2026-12-24. Status: design, not built.

## What the trace found

Gazelle in a year from the gs1224 end saves, by kind of country (probe `KindBudget`, kb1224). Rates are a head a year, world 1 / world 2:

| country | gazelle/km² | births | other deaths | resident hunters' kills | moved in, net | net |
|---|---|---|---|---|---|---|
| steppe | 2.85 / 2.56 | +0.38 | −0.15 / −0.13 | −0.27 / −0.26 | 0.00 / −0.01 | about 0 |
| Mediterranean woodland | 1.52 / 1.22 | +0.37 / +0.36 | −0.13 | −0.22 / −0.23 | +0.02 / −0.04 | about 0 |
| open woodland | 0.22 / 0.38 | +0.31 / +0.32 | −0.24 / −0.20 | −0.12 / −0.16 | +0.05 / +0.15 | +0.01 / +0.10 |
| temperate forest | 0.01 | +0.12 / +0.19 | −2.26 / −1.06 | −0.09 | +2.05 / +0.90 | about 0 |

- Woodland gazelle breed and die of other causes at the steppe's rates a head. Mothers raise their full number of young (birth-limits, about 1.0).
- They are well fed (0.95) and do not leave in numbers.
- The resident hunters take the surplus (about 0.24 a head a year) at about 1.4 a km², against room for about 6 (range-gaps). So woodland gazelle are held by predators.
- The steppe gazelle are held the same way, at about 2.7 a km² against room for 9–11.

Woodland settles lower because its hunters are fed by other game. Mediterranean woodland, world 1 / world 2, heads a km²:

| gazelle | wild goat | deer | roe | boar |
|---|---|---|---|---|
| 1.48 / 1.24 | 1.80 / 3.56 | 0.53 / 0.67 | 0.46 / 0.37 | 0.27 / 0.74 |

Per gazelle there are about 1.5 times as many lynx and wolves as on the steppe, and twice as many striped hyenas (prey-by-country, sc1224). The odds a meeting ends in a kill are almost the same as on the steppe:

| lynx | kill odds | gazelle saw it first | catchable |
|---|---|---|---|
| steppe | 0.32 | 0.27–0.28 | 0.89 |
| Mediterranean woodland | 0.32 | 0.22–0.23 | 0.89–0.90 |

The hunters' search image of gazelle stays at 0.66–0.68, against 0.70–0.72 on the steppe, so switching barely protects them.

In the Natufian record, gazelle are the main game of the Mediterranean woodland zone. From memory: most of the identified bones at the Natufian sites there (Munro 2004; Bar-Oz). That is the people's take, not the densities, but it points the same way.

## Why the model gets it wrong

Within a place, every hunter meets every kind of game as if all of it were spread evenly over the place. It hunts at the place's mean cover (`land.plants.cover`) and meets game at the place's mean density, times the hours they share (`Niches.meets`).

The plant-eaters are not spread evenly. `splitPatches` already sends each kind's feeding into the glades (OPEN), the wood's floor (WOOD), the wet floor (WET) and the high crowns (CANOPY), by its liking for cover times its food there. A woodland gazelle grazes the glades. Roe, deer and boar feed in the wood.

A lynx or leopard that hunts the thickets for roe should meet gazelle only when it hunts the glades. And a gazelle in a glade should watch and run as it does in the open, while the stalker uses the glade's edge. The model does neither. The woodland's hunters meet gazelle as often as roe for their numbers, and catch them in the wood's cover. That is how roe, boar and goat feed the hunters that hold the gazelle down.

## The mechanism: hunters hunt by patch

One rule for every hunter: residents, packs and people's bands. There is no switch, and no prey kind is named.

1. **Where each kind feeds within a place.** Keep each plant-eater's patch shares from `splitPatches` for the step (`Grazing.patchW`), as a transient table of each kind's share in OPEN, WOOD and WET at each place, with CANOPY folded into WOOD. The patch areas are kept the same way: the glade's share, the wood's, the wet floor's.
2. **Each patch's cover.** OPEN takes the glades' cover and WOOD the wood's (`HexPlants.overCover`'s two parts; `cover` is their mean by area). WET takes the wood's cover.
3. **Where a hunter searches.** It splits its search over the patches by their ground times its liking for it (`Habitat.cover`, by the same `like` rule as `splitPatches`), whatever the game there. *(Built first as liking × the catchable game in the patch: hunters crowded into the few glades where the gazelle fed, and woodland gazelle fell a fifth, hp1224.)*
   - A lynx (cover +0.3) or a leopard (+0.7) puts most of its search in the wood where the roe are. A cheetah (−0.8) puts it in the glades.
   - People search by the game alone (like 1 everywhere). Their choices then follow the game, not a rule about country.
   - Where the place is all open, as on the steppe, there is one patch and nothing changes.
4. **Meetings by patch.** A hunter meets kind j in patch q at its search there times j's density there: (its share of search in q) × swept × d_j × (j's share in q) / (q's share of the area). With game spread evenly and search split by area, this gives back today's d_j.
   - The search image counts the meetings summed over the patches. A hunter that searches the wood meets fewer gazelle, and its image of them falls. That is switching from where it hunts, with no label.
5. **The odds by patch.** `catchable`, `seenFirst`, `stalkFromCover` and `closingIn` take the patch's cover in place of the place's.
   - A stalker comes on game in a patch from that patch's own cover. A kind feeds where it is strongest, so no stalker does better in the glades than in a dense wood (Olli 2026-12-24). *(Built first with an `EDGE` of 0.3, lending a stalker in a glade part of the wood's cover; dropped.)*
   - A glade is a gap in its wood: for the dash and the look out of it, its crowns are the place's mean crowns. The model knows the glades' share of the ground, not their size. *(Built first treeless: a woodland glade was open steppe to a cheetah, gazelle caught there at 0.93 as on the steppe at 0.92, and a tenth of all cheetahs lived in the forest's glades, cd1224.)*
   - A gazelle in a glade sees a courser, and runs from it, as in the open.

**No new parameter.** The search split reuses the plant-eaters' likings and `tuning.patches`.

## Sites to change (fix every site)

- **Resident hunts** (`huntResidents`): offers by patch, with meetings, odds and image as above. Kills come out of the place's heads as now: the patch shares only say where they are met.
- **The prey's fear of the hunters** (`ResidentPredation` lines 60–70: `catchable` with the place's cover in the danger a kind weighs). It goes by the cover of the patch the prey feeds in, and the hunters' search there.
- **The hunters' room** (`coverLeaves` in the game the territories hold, lines 368–440). The game they can take, by patch, at their search split. A lynx's room then follows the roe of the wood, not the woodland's gazelle.
- **Packs and bands** (`Kills.kt`: `openness`, `catchable`, the meeting count). These run in the groups' phases, after grazing. They read the transient table from step 1, kept to the end of the step.
- **The census and probes:** prey-by-country gets the patch split of the kills and the hunters' search split by country.

## What it should do, population by population

- **Gazelle:** woodland gazelle rise, as lynx, leopard and wolf meet them less in the glades. The steppe is unchanged (one patch). Shrubland gains a little where it has thickets. Target: the woodland at a good share of its room (about 6), not the same as now.
- **Roe, deer, boar, wild goat in woodland:** the woodland stalkers search the wood the more and meet them more. They may fall. Watch the boar, which Olli has kept out of the open before, and the roe.
- **Lynx and leopard:** their room in woodland follows the wood's game. They may drop on the steppe edge and in woodland where the gazelle fed them. Watch that they keep their field densities.
- **Wolf and striped hyena** (cover 0): they split their search by the game alone, so they keep to the gazelle glades more than now. That partly undoes the gain. If it undoes too much, the wolves' liking for the open is the thing to look at, not a new rule.
- **Cheetah:** hunts the woodland's glades, where gazelle are exposed. Few cheetahs live there, so the effect is small.
- **People:** they meet woodland gazelle in the glades at the glades' cover. Gazelle see them first more often (fear of people 0.4), but there are more gazelle. The Natufian take of gazelle in the woodland should rise.
- **Forest:** few glades, so little change. The boar and roe of the wood stay the forest's game.

## Checks

- **Runs:** 10 years on w1218-1/2, nets day1220-kept-last, against gs1224 (or main once the seed census lands).
- **KindBudget** for gazelle, roe and boar by country. The woodland gazelle's kills a head should fall, its numbers rise, and the steppe stay put.
- **PreyByCountry** for gazelle and roe: the kills by hunter and patch.
- **Densities:** wild goat, roe, boar and deer in woodland and forest, against their field ranges.
- **Hunters:** lynx, leopard, wolf and hyena numbers by country, against their field ranges.
- **People:** numbers, and their kills by prey kind and country.
- **Step time:** offers by patch multiply the offers by up to three where a place has glades and wood. The resident hunt is on the hot path (pod serial-bound), so measure the step.

## Alternatives weighed

- **A search image by the share of meetings,** relative switching (Murdoch): the image of a kind falls as it becomes a small share of what the hunter meets. It needs no space, but it is blind to where the game is. A woodland lynx would pass up gazelle it meets in the open as readily as in the thicket. Kept as a second step if patch hunting is not enough.
- **A larger `SEARCH_HALF`:** a tuning that would free the steppe gazelle as well, and the roe. Rejected.
- **A lower kill rate in cover for runners of the open:** that labels the gazelle. Rejected: the patch rule gets there from where each kind feeds.

## Open questions

1. **Glade size.** The model knows the glades' share of a place, not their size. The place's mean crowns stand in for how close the wood is around a glade.
2. **Search by learned return.** Should a hunter's split follow its returns per patch over the weeks (as the diet memory does), rather than this week's game? Start with this week's. A memory can come later if the split swings week to week.
3. **Herds in the open.** Gazelle herds in glades are smaller than on the steppe (`preyWatch` by heads). The group size is the kind's, whatever the patch.

## As built: 10 years on both worlds (hg1224, against the seed-eating run gs1224)

| | World 1 | World 2 |
|---|---|---|
| Gazelle, all | 929k → 1011k (+9%) | 412k → 455k (+10%) |
| Gazelle, Mediterranean woodland, /km² | 1.48 → 1.84 | 1.24 → 1.51 |
| Gazelle, steppe, /km² | 3.03 → 3.23 | 2.63 → 2.85 |
| Woodland gazelle killed a head a year (steppe) | 0.18 (0.26) | 0.21 (0.25) |
| Cheetah | 692 → 1967 | 847 → 2541 |
| Cheetah share in temperate forest | 2% | 5% |
| Leopard | −16% | −16% |
| Ostrich | −7% | −10% |
| Roe, boar, red deer | +4%, +1%, +4% | +1%, +4%, +3% |
| Wild goat, onager | +10%, +5% | +13%, +8% |
| People | +1% | −3% |

The step is no slower (7–8 minutes for 10 years). Cheetahs still make over 90% of their kills in glades, and catch woodland gazelle there at 0.82–0.84 against 0.91 on the steppe. The leopards' fall is not traced.

