# Body size: should how well fed a population is set how big its animals are?

Status: proposal (Olli asked for it 2026-12-08), not built. Read from code at b883a64. **Revised the same evening (Olli: mass follows fed in months, not generations): the section "Body store" below replaces "Proposal"; the old text is kept as the slow alternative.**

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

## Body store (revised design: mass follows fed within months)

What the code already holds, per kind and place (read at b883a64):
- `reserve[k][p]`: fat, days of need, 0..`maxFatDays` (`ResidentFeeding` draws it for any shortfall below fed 1, lays it on above; `ResidentLives.fatShare`).
- `spent[k][p]`: days of body protein burnt, 0 up (`Hazards.spentAfter`: grows by (1 - economy - fed) x days when fed < `WELL_FED` past the fat, is won back at `REBUILD`; death by `starvedShare` as it nears `starveDays` = 4 x (mass/0.3 kg)^0.25, about 17 days for a boar). This is the wasting range: it already exists, so no change to the reserve's floor is needed.

The probe (bodycondition-1208) measured the reserve only: it is empty for 90-100% of heads of boar, mouflon, onager, gazelle, horse and aurochs all year, while boar is fed under its hunger line 35% of head-weeks. That is the case where `spent`, not the reserve, moves. It was not measured; the first step below does.

Mass, from the two:

    bodyKg(k, p) = massKg x (1 - mostFatShare/2 + mostFatShare x reserve/maxFatDays) x (1 - WASTE x spent/starveDays)

The first factor takes `massKg` as the animal at half-full reserves (what new worlds start at); the second takes the lean body down by WASTE of itself by the time it would die. WASTE 0.3 (starving men and animals lose a quarter to a third of their weight before death: the Minnesota men lost about a quarter and none died, Keys 1950, cited at `Hazards.HUMAN_ECONOMY`; an animal's death figure from memory, not checked). A mass index under 1 means thinner than the species' typical animal, over 1 fatter.

Where mass is used (one accessor, grown animals; young by `youngShare` as now):
1. Kills and carcasses: the kg a hunter or band takes, carrion deposits, and the fat of a kill (consistent with `fatShare`).
2. Hunters' yield: `yearlyYield` and the weighed game at a place use the mean `bodyKg` of the prey there.
3. Intake: `dailyIntakeKg` x (bodyKg/massKg)^0.75, the rule's own exponent. Whether to do this is Olli's call (open question 4 above): without it, thin animals still eat as much and the food stretches no further, and the only mass effect is on what they give hunters.
4. The matter books: stocks use `adults x bodyKg`; the change in body mass in a week is booked as a flow (gained from the food eaten, burnt to the air as respiration), so mass still balances. The books' respiration counterpart must be checked first (`HexFauna.listStocks`, the "eaten" and "dung and frass" adders, "residents born and grew up").

Saves: `reserve` and `spent` are already saved, so mass is derived: no new state, nothing to migrate; only the books' stock figure changes on load (MINOR bump).

Steps:
1. Probe `spent` as well (extend BodyCondition): the monthly mean of `bodyKg/massKg` by kind. If grazers' index stays within a few percent over the year, stop.
2. The accessor, used nowhere: identical output.
3. Books and kills/carcasses/yield on (no intake): books test, 20-year A/B on the round-23 control, per-biome densities against field ranges.
4. Intake on, A/B and press.
