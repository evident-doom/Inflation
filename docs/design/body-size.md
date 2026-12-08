# Body size: should how well fed a population is set how big its animals are?

Status: proposal (Olli asked for it 2026-12-08), not built. Read from code at b883a64, nothing run for it.

## What the model does now

Fed acts on fat and condition, not on size.

- Fat: `reserve[k][p]` (days of need) rises above fed 1, falls below it. `fatShare` = `mostFatShare` x reserve/`maxFatDays` is what a band's kill gives as fat (`Kills.kt` `fatOfKill`).
- Condition: `Hazards.weakness` from fed and fat; it cuts escape (`t.weakEscape`), going (`t.weakSlow`), and raises cold deaths (`t.weakCold`).
- Breeding follows fed through `breeding` (reserves and food above the hunger line); young grow up at a rate by their fed (`growingShare`, `t.youngGrowthFull`).
- Not size: `Species.massKg` is one constant, used in 43 main files (188 uses): intake (`dailyIntakeKg`, 36 uses), carcass and kill kg, carrion pools, the biomass books, predator preferred prey size (`preySize`), strength, territory and yield rules. A grown animal weighs `massKg` whatever it ate and wherever it lives. Young weigh `youngShare` x `massKg` by season only.

So a crowded, lean population has the same biomass per head as a fat one. Only its fat, its survival and its birth rate differ.

## Why it matters here

1. Regulation. The 5-year presses (regulation5y-1208, gutref-1208) show the open grazers held at net -0.01 to -0.07 a year whatever their feed, with fed staying 0.7 to 0.97. In the field, density acts largely through body size: crowded Soay sheep and Rum red deer are lighter, mature later and bear fewer young (Clutton-Brock and others; from memory, not checked here). A lighter animal also eats less (intake goes as mass^0.75), so food stretches over more heads, and gives hunters and people less meat a kill.
2. Biomass comparisons. Coe's line and the guild totals are in kg/km2. Counting every adult at full species weight overstates grazers on poor ground and understates them on good.
3. People. Meat per kill from a lean herd would fall; today only its fat does.

## Proposal

One slow state per kind and place: `size[k][p]`, the mean adult body mass as a share of `massKg`, between a floor (say 0.7) and 1. (Field range in the same species is more like 0.7-1.0 of the best-fed populations' mass; from memory.)

- Set by growing up. Young that grow up add to `size` by their growing condition (the `growingShare` of the week, already computed) and the grown they join are averaged in by head: size' = (a x size + up x grownAs)/(a + up), with grownAs = floor + (1 - floor) x (the cohort's mean growingShare over its years). A cohort's mean needs one running mean per kind and place (a `youngFed` like `fedByFood`).
- Adults keep theirs; it changes only as the grown are replaced (turnover of deaths and young maturing), so it lags by about a generation. No effect within a year; that is the point and the cost.
- Moves with the heads: when residents move or disperse, `size` mixes by head weight, as `reserve` does now.
- Used where mass counts, through one accessor `bodyKg(k, p)` = `massKg` x size (grown animals only):
  - intake: `dailyIntakeKg` x size^0.75 (a lighter animal needs less; the forage rule already takes the mass);
  - kills and carcass kg, carrion deposits and the matter books (mass must balance, so the books take the same kg);
  - hunters' game yield and prey weighing (`yearlyYield`, `catchable`, `preySize`).
  - Not at first: strength and fighting, `massKg`-based territory sizes (they follow yield already).

Typed as a field on the residents' state, not an index: a `Map`-like typed holder per kind, as the typed-indices rule (2026-12-01) asks. Saves: new state begins at 1 on old saves; MODEL_MINOR bump (it loads with a warning).

## Cost and risk

- Touches intake and the biomass books, so a conservation test is needed first (matter must balance as the size changes): `Books` accounting for residents' stocks uses `massKg` in `HexFauna.kt` (stocks) and the births and growing-up adders in `ResidentLives.kt`.
- Slow feedback: tests need 20+ years from a settled save; the one-year press cannot show it. The 5-year press will show only part.
- Unknown size of effect: if fed stays 0.7-0.97, the growing share (fed - upkeep)/(full - upkeep) is 0.7-1 at full 1, so size would sit at 0.9-1 for most kinds and move only on really lean ground. That may be too weak to regulate anything; the first measurement should be a read-only probe, not code:
  - Probe: for each open grazer, the distribution of `growingShare` of its young over a year by place, and the implied cohort mean, so as to see whether any size spread appears at all. If it is within a few percent, stop here: the proposal would not bite and the cause lies elsewhere (the plagues, the hunters).

## Open questions for Olli

1. A floor of 0.7 is a guess. Should it be per kind (small kinds vary less)?
2. Should hunters' own size follow their feed? They are fed about 1, so it would change nothing; leaving them out keeps it smaller.
3. People: bands' children are left out of `growingShare`; keep people out here too?
4. Is "the same mass^0.75 intake rule for a lighter animal" what you want, or should intake stay fixed (a lean animal still eats as much, is thinner)?

## Order

1. Read-only probe of the growing-condition spread (above). Pod, minutes.
2. If it shows spread: the state and accessor with all uses at size 1 (identical output), then the books test.
3. Switch the uses on one at a time (intake first), 20-year A/B on the round-23 control, per-biome densities against field ranges, and the 5-year press.
