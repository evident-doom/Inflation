# Step 8: standing, leaders and rank — design draft

Draft of 2026-12-14, for Olli to approve before any code. Step 8 of [neolithic-path.md](neolithic-path.md); the record behind it is in [settling-violence-power.md](settling-violence-power.md) (points 4 and 5). Every mechanism below is new and so is proposed, not decided. Sources are from memory and are to be checked.

**The check (from the plan):** mobile bands stay egalitarian. Big men appear where surplus, storage, rich defensible places and inheritance meet, and not elsewhere.

## What the model already has

Much of step 8's ground is already built. The draft builds on it rather than beside it.

| Piece | Where | What it does now |
|---|---|---|
| Band renown | `Band.renown`; `Ceremony.kt`, `HexMeetings`, `TradeAsking` | Won by ceremonial work and useful gifts, fades 20% a year (`RENOWN_FADE`). Makes a band's ways more copied (`CultureMeetings.doing`). |
| Fame of a home | `Bands.fameOf`, `HexCulture` | How far a housed band is talked of. |
| Favours and debt | `Band.favours`, `CultureMeetings.helpedBy`, `TradeFavours` | Food and goods given make favours owed, on a log scale. |
| Labour called in | `callInLabour` (`TradeLabour.kt`) | Creditors call debtors within two days' walk to build, and feed them: a work feast. |
| Feasts | `feastOnKills`, feasts at meetings, `Tradition.FEASTS`, `BandWay.FEASTING` | Surplus meat and stored food given to guests, making ties. Beer binds guests half as much again. |
| Inequality within a band | `Band.unevenness` (`unevenYear`) | Grows with the food a band keeps back, levelled each year, faster under `Tradition.SHARING`. |
| Splitting by fortune | `splitByFortune` (`PeopleSpread.kt`) | Past `UNEVEN_SPLIT` (0.3), the poorer half becomes a band of its own at the same camp, with the richer keeping 1 + u of the mean. |
| Dispute ways | `DisputeWay`: LEAVING, ELDERS, HEADMAN | Taken up where leaving is dear; a headman holds a band of up to 330. |
| Grave goods | `HexLifeAndDeath` | A share of a band's ornaments goes into each grave. |
| Monuments | `Ceremony.kt` | Settled bands on holy ground raise monuments of surplus stone with debtors' labour; renown goes to the builders. |

The ground rules that shape the draft:
- **The band is the smallest unit** and holds its property alike (Olli, 2026-11-11). There are no persons or households inside it. Inequality within a band is `unevenness`; once it is large enough, the band splits along it, so lasting inequality lies **between bands**, typically a richer and a poorer band sharing a village.
- **There is no property but possession**, and standing is what others remember of a band, not something it holds (trade.md, 2026-11-16).
- **There are no new on/off switches.** Strengths go in `inflation.properties` keys.

## What is missing

Set against the check, four things are missing:
1. **No one to hold prestige.** Renown is the band's, and it is won by acts that do not seek it: no one hosts *in order to* gain standing.
2. **Nothing levels an aggrandiser.** `SHARING` levels food, but nothing caps standing. Boehm's levelling works by mockery and by people leaving, so its force should depend on whether people *can* leave.
3. **Nothing passes down.** Renown fades and is copied on a split, but no one inherits it. Rank (Borgerhoff Mulder, Mattison) is standing that survives a death because the wealth behind it passes to heirs.
4. **Standing has little use.** It steers copying and nothing else, so it does not weigh in a band's choices.

## The draft

### 8a. A leader's standing (`Band.lead`)

Each band has one leader. Since the band has no persons, the leader is a band quantity: the standing of whoever leads it now, in units of renown.
- **It grows by what a leader does for others:** food given at feasts (kill feasts and feasts at meetings, by its worth in the guests' days, on the log scale as favours are); goods given; debtors' labour called in and fed; raids led that win (as `PeopleRaids` already scores them). Each act also adds to the band's renown, as now.
- **It fades** as renown does, slower if the band keeps it (see 8c).
- **The leader dies** at the band's own adult death rate, as drawn each week. On a death, `lead` passes to a successor in the share that 8c allows, and the rest is lost.
- **It replaces nothing.** Renown stays what others think of the band; `lead` is what one person inside it has won, and it ends with that person unless something carries it on.

### 8b. Levelling by leaving (`Tradition.LEVELLING`)

A new custom: "the boastful are mocked, a good hunter plays down his kill, and an overbearing man is left." It is a mark (conformist), as `SHARING` is not. It is taken up and dropped as customs are.
- **Its force is the band's ease of leaving.** Each year it takes a share of `lead` above a small floor (respected, not obeyed), scaled by how cheaply the band's people could leave: no house, little kept back, open land with bands about. Where people are tied by houses, stores, herds or fields, or hemmed in by others' claims, leaving costs more and levelling weakens. The draft reads the existing quantities for this: `homeTime`, `keptDays`, herds, and the crowding `DisputeWay` already reads.
- **Without the custom**, standing still fades as renown does, but nothing pulls it down.
- **"Mobile bands stay egalitarian" then follows from cheap leaving.** It is not scripted.

### 8c. Inheritance makes rank

On a leader's death, the share of `lead` the successor keeps is the share of the band's wealth that is held unevenly: `unevenness`, the part a leader's kin hold beyond the others.
- Among foragers who share and keep little, `unevenness` is near 0, so standing dies with the person. This is achieved status.
- Where much is kept and not shared (stores, herds, sown fields, houses, ornaments), `unevenness` is higher, so standing passes down and compounds. This is inherited rank.
- **This links to splitting by fortune:** when a band splits along its fortunes, the richer half keeps the leader and `lead`, and the poorer half starts at 0. A village of a ranked band beside its poorer offshoots is the model's form of a chief's lineage among commoners.
- **The trace it leaves:** a leader's death puts a larger share of the band's ornaments in the grave, by `lead`. A child who dies in a band whose standing has passed down twice or more gets grave goods as an heir. Rich child graves are the archaeologists' sign of inherited rank, so the census can read rank from graves as the record does.

### 8d. Standing in choices

Standing weighs in a band's choices in three ways, all through mechanisms already there:
- **Holding together.** `HEADMAN` holds a band of up to three times its kind's split size only while its leader's `lead` is above a threshold; below it, the band falls back to `ELDERS`. A big man keeps a big village together, and when he dies with no heir it splits. This is the Melanesian pattern.
- **Calling in labour.** A leader with standing calls debtors from further: two days' walk times `1 + lead / scale`. Monuments and big houses become a leader's projects.
- **The learned ways see it.** Inputs for the ways (`BandInputs`): the band's `lead`, whether it was inherited, and the standing of the nearest rival leader. Hosting, raiding and building can then be learned as ways to gain standing where it pays. **Open question:** should a leader's gain in standing also enter the ways' reward, as a motive (Hayden's aggrandiser), or only as an input? My recommendation is an input only at first: a reward term would teach every band to seek standing, which is the opposite of the check.

### 8e. Ritual centres (later)

Monuments now rise only on a band's own holy home ground. The record's ritual centres (Göbekli Tepe) were built by many bands gathered at a meeting place.
- **The proposal:** a monument may also rise at a gathering place held by appointments (step 1), with the labour of the bands that keep the appointment, fed by the leader who calls the work. The standing goes to that leader, ties form among all the builders, and the place's holiness and claims are shared.
- **The order:** this waits until 8a–8c pass their check, because it needs leaders to call the work.

## Check and census

New census lines:
- **`lead` by way of life:** mobile, housed, farming, herding, storing. For each, the mean, the Gini across bands, and the share of bands whose leader's standing has passed down at least once and at least twice.
- **What goes with rank:** `lead` against food kept back (`keptDays`), housing, the richness of the home ground (the resource value from step 2c), and whether the band holds `LEVELLING`.
- **Grave goods:** for leaders, other adults and children, the share of graves with any goods, and the richest tenth's share, by way of life.

The check passes when:
- among mobile bands without houses, `lead` stays low and seldom survives a death (passed down in under 1 in 10 successions);
- standing that passes down twice or more is found only where stores or herds are kept, the band is housed, and the home ground is in the richest fifth — and not on poor land;
- rich child graves appear only there.

Against the record:
- Natufian bands should show only hints of standing (rich burials of a few). Lasting inherited rank should appear after farming and herding, or among rich storing foragers (the Northwest Coast case).
- On wealth passing down, from memory and to check: Borgerhoff Mulder et al. (2009, Science) found material wealth passed down weakly among foragers and horticulturalists, and strongly among pastoralists and farmers.

## Increments

1. **8a with its census.** Standing only, no effects yet: confirm it grows where hosting happens and fades.
2. **8b and 8c.** Levelling and inheritance, with the grave-goods trace. This is where the check is first read.
3. **8d.** Standing in choices: headman, labour reach, inputs for the ways. The new inputs need a training before the nets use them, so this goes into a planned overnight run, bundled with other changes.
4. **8e.** Ritual centres, after the check passes.

The first two increments are rules alone, with no new inputs for the nets, and can be checked in 30-year runs on the server.

## Decisions (approved by Olli 2026-12-14)

1. **A leader as a band quantity** (`lead`), with no persons inside bands.
2. **Inheritance by `unevenness`:** the share held unevenly is the share that passes down.
3. **`LEVELLING` as a new custom** whose force is the cost of leaving, rather than folding it into `SHARING`.
4. **Standing as an input to the ways, not a reward,** at first.
5. **8e waits** until the check passes.

## 8a result (2026-12-14)

Six 30-year server runs (`/runs/lead1214`): three on a new 1000×2000 km world, three continuing the oryx1212 saves to year 60.

- **No side effects.** People ended at 26,114 / 26,914 / 26,178 against 25,510 / 26,601 / 26,144 in the control (oryx1212 new11, the same code without 8a). Every species is within a few percent of its control.
- **Standing settles where it should.** It is won at about 0.3 a band a year and fades at 0.2 a year, so the mean settles near 1.2–1.5 by year 30. 35–50% of bands reach 1 or more, and the top tenth holds 34–52% of all standing.
- **Little difference by way of life.** Mobile, settled foraging and herding bands differ little. Bands that keep the least food a head sit lower (0.8–1.2) than the middle and top thirds (1.2–1.8), most clearly in the older worlds.
- **Only gifts and help pay.** Nearly all standing comes from gifts and help. Feasts, work feasts and raids give 0.00 a band. Feasts almost never happen in the current model: in a year, across about 1,300 bands, there was one feast at a meeting and two on kills. Raids are rare too, and larders are seldom raided. Those routes are wired but idle until feasting and raiding happen more often.
- **Leaders die often enough to matter.** 25–42 leaders die a run a year, each losing their band's standing (no inheritance until 8c).

## 8b–8c result (2026-12-15)

As built:
- **Levelling:** `Tradition.LEVELLING` is a mark held by every founding lineage (Boehm), drifting as customs do. Each year it takes `1 − exp(−LEVEL_RATE · ease)` of the standing above `LEAD_FLOOR` (0.25), with `LEVEL_RATE` 1. The ease of leaving is `(1 − homeTime while housed) · (1 − kept/(kept + 90 days)) · (½ with fields sown)`.
- **Inheritance:** at a leader's death, the heir keeps `lead · unevenness`. If that is `LEAD_FLOOR` or more, the standing has passed down (`Band.leadHeirs` counts the leaders in a row).
- **Graves:** a leader's grave gets an adult's share of ornaments times `1 + lead`. A child's grave gets goods only where standing has come down two leaders or more (`HEIR_GRAVES`). Before this, every child's grave had goods.

The same six 30-year runs as 8a (`/runs/level1214`), against 8a's runs (`/runs/lead1214`) as the control:
- **Levelling orders standing by the ease of leaving.** On the new worlds every band holds it:
  - Mobile bands: ease 0.94–0.97, mean standing 0.36–0.46, 3–9% at 1 or more.
  - Settled foragers: ease 0.69–0.76, mean 0.54–0.60.
  - Herders: ease 0.56–0.60, mean 0.60–0.64, 18–19% at 1 or more.
  - The third keeping the most food sits at 0.55–0.66, and the third keeping the least at 0.40–0.46. Without levelling (8a), all groups sat at 1.3–2.0.
  - On the continued worlds, restored bands start without the custom and only 2–15% have taken it up by drift, so standing stays near 8a's (about 1.2).
- **Standing seldom passes down.** 0–2 of 25–47 leaders' deaths a year pass it down, and 0–3% of bands hold standing that came down once, at most 1% twice. Unevenness stays under 0.3, because a split by fortune resets it, and levelled standing is about 0.6, so an heir keeps less than the floor. The first check passes: among mobile bands, under 1 in 10 successions pass standing down. Inherited rank has not formed anywhere yet; these worlds have no farming. That fits the record for the Natufian, which shows only hints of standing.
- **The graves show it.** Leaders' graves are richer where standing is high: 15–17 ornaments against 6 for other adults on the continued worlds, and about the same as other adults on the levelled new worlds. Children's graves are bare, except 0.04 a grave in one run's richest bands.
- **Side effects:** people on the new worlds ended 2.8–3.2% below 8a, but the gap wanders from year to year and changes sign by replicate in the early years. On the continued worlds they ended 1% below. Raids and larders taken are unchanged. This is read as within noise, to watch.

## 8d as built (2026-12-15)

- **Holding together:** a band keeping `HEADMAN` is held by its headman only while `lead` is `HEADMAN_LEAD` (1) or more; below it, its elders hold it (`heldBy`). The band keeps the custom, so a new leader who wins the standing holds it again.
- **Calling in labour:** a leader's call reaches `CONTACT_KM · (1 + lead / LEAD_REACH)`, with `LEAD_REACH` 2: two days' walk without standing, three at standing 1. Debtors are called nearest first (before, by id), and pay the longer walk as they paid the shorter.
- **Inputs for the nets** (`BandInputs`): `leader's standing`, `leader's standing inherited` (0, ½, or 1 at two leaders or more) and `highest standing of leaders about`, the highest among the bands in its hex and the six around it, where the draft said the nearest rival. They are appended, so today's nets give them no weight until a training. Standing is not in the reward.

Twelve 30-year server runs (`/runs/choice1215`), all with the day1215-kept-last nets: three on new 1000×2000 km worlds and three continuing the oryx1212 saves, each against main 5c2bc7af:
- **No side effects seen.** Over the last ten years people are +1.5%, +2.2% and −2.6% against the control on the new worlds (mean +0.3%), and −0.5%, 0.0% and −0.6% on the continued ones. Every species is within 2.5% on the new worlds; on the continued ones the largest are oryx +5.6%, lynx −4.9% and gazelle +3.7%, from three runs each.
- **Standing calls labour from farther.** 12–24% of the days given come from beyond two days' walk. All the days given are no more than in the control on the new worlds (0.27 a person a year in both) and 0.43 against 0.37 on the continued ones, within the spread between runs. About four fifths are built with, as in the control.
- **The headman rule has not been tried.** No run had a band with a headman at the end: 94–99% settle quarrels by leaving, the rest by elders. Bands average about 20 people, so few quarrel where leaving is dear, and fewer twice. Only the unit test shows that rule at work.
- **The nets do not use the inputs yet:** that needs a training.
