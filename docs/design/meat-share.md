# Meat in people's diets

Status: proposal, 2026-12-31. Nothing built yet.

## The gap

On main after #904, measured by month on w1202-1..3 (dm1231, 3 years each):

- **Open countries** (steppe, Mediterranean woodland, shrubland, open woodland): meat gives 10–25% of the need all year.
  Bulbs give 70–100% from November to May and wild grain 60–100% in June–July. Fish is near zero.
- **Temperate forest:** meat 17–27%, fish 7–18% in the spring runs, fruit 65–96% in September.
- **Conifer forest and alpine meadow:** meat 40–100%, but only a few dozen people live there.

The record for foragers at 30–50° latitude is roughly 30–60% of energy from animals. Cordain et al. 2000 put most
foragers' protein at 19–35% of energy, which plant foods at 6–15% protein cannot reach. Levantine Epipalaeolithic sites
are dominated by gazelle.

## Why: hunting pays half the record, and game is not the limit

From the same runs:

- **Hunting parties bring 444 kcal an hour of a 6-hour day; gathering parties bring 788.**
- **The record for hunting:**
  - Hadza, all hunting days including the failures: about 830 kcal/h (Hawkes et al. 2010, revised).
  - Aché: about 1,100–1,300 kcal/h (Hill et al. 1987).
- **The record for gathering:** tubers and palm starch bring 650–1,200 kcal/h (Mikea tubers 656, Aché palm starch
  850–1,200).

Gathering sits inside the record. Hunting, over the whole map, sits at a half to a third of the open-country record (but see the forest below). Since bands choose work by what a day brings,
starch wins nearly everywhere.

**Reconciling with earlier measures (forest).** The 444 kcal/h is for the whole map: food from hunting over the
hunting people-days (search and handling), at 2,250 kcal a day's need. On 27–28 Dec, forest big game was 2.0–3.0 kg of
meat a hunter-day, against 0.5 for the Baka. At about 1,200 kcal a kg of lean game, that is 400–600 kcal/h, the same
order as the 444, and #897 then made forest hunting harsher on purpose. The record itself splits by country. Forest
hunters such as the Baka get little (about 100 kcal/h), while open-country hunters such as the Hadza get far more
(about 830), from large animals with fat on them. So the whole-map 444 can hide a forest that is still generous
and open country that pays too little. An older note of 1,550–1,630 kcal/h I can't reconcile without the census
it came from: it may have counted handling hours only, or come from before #897.

Any fix must therefore be split by country and prey. The probe reports by kind of country, the A/B checks that
forest kg a hunter-day stays at its post-#897 level, and a fix aimed at open-country large game must not touch the
forest rules from #897.

Game is not scarce. People cause 1–2% of the big game's deaths ("hunted" in the deaths by cause), against 13–43% for
the resident predators and 20–49% for hunger. So the low return lies in the hunter-day itself: search, encounters,
the stalk, the kill and the carry. It does not lie in how much game there is.

## Proposal

### 1. Measure the hunter-day (probe, no change)

Add a probe, `hunt-day`. For each kind of country, and for each prey kind, it reports per hunting party-day:

- hours searched;
- encounters;
- stalks and pursuits;
- kills (against `PURSUIT_KILLS` 0.33 and `STALK_UNSEEN` 0.65);
- carcass kg;
- kg carried home (`KILL_CARRY_KM`, `CARRY_KG`);
- kg lost to spoiling, scavengers or the party's own meals.

Each step goes against the record:

| Step | Record |
|---|---|
| Encounters | Hadza and Aché encounter rates by size class (Hawkes, Hill) |
| Pursuit success | 20–50% for bow hunters on medium game |
| Large carcasses | about 1 hunter-day in 30 for a Hadza man |
| Butchery and carry loads | 20–30 kg a carrier |

The step that is several times off is the one to fix, as a parameter. That follows the rule that parameters may be
tuned freely, and it leaves people's choices alone.

### 2. A protein floor for people (small new mechanism)

People now have a protein ceiling (`Nourishment.PROTEIN_MOST`, rabbit starvation), but no floor. Animals already
have a floor (`HexFauna.PROTEIN_NEED`, death cause `SHORT_OF_PROTEIN`). The proposal mirrors it:

- A band's people need about 10% of their energy as protein. That is the WHO safe level of 0.8 g/kg against about
  2,250 kcal.
- Below the floor, the shortfall slows the young's growth and raises illness. It works through the same body-condition
  path as weakness (#860), not through instant death.
- Bands feel the shortfall the way they feel the ceiling today (`Band` keeps the share of protein wasted). The planner
  then values lean food more when the band is short of it.

On its own this is a small lever. Bulbs are 8% protein and grain 15%, so a bulb month needs only 5–10% of its energy
from meat to clear the floor. It matters for the one-sided months, and it gives meat a value that starch cannot
replace, but it won't lift meat to 30–60% by itself. **Step 1 is the main lever.**

### 3. Not proposed

- **A fat need.** People need only a few grams of essential fatty acids a day. Diets of 10% fat are recorded among
  farmers, so there is no hard floor to model. The pull to fat in the lean season is real, but it is a preference.
- **A fixed share of labour that always hunts** (men hunting for show or sharing). That would be an outside limit on
  people's choices, against the standing rule.

## Order

1. The `hunt-day` probe on w1202-1..3. It is report-only and takes about 10 minutes on the pod.
2. Fix whichever hunting step is out of line with the record. A/B for 20 years against main.
3. The protein floor, if the open countries still have months of 90% starch after step 2.

## Sources

- Hawkes, O'Connell & Blurton Jones 2010, reply on Hadza acquisition rates:
  https://content.csbs.utah.edu/~hawkes/Hawkes_al10notJustprovisioningG&Hcorrec.pdf
- Hill, Kaplan, Hawkes & Hurtado 1987, foraging decisions among Aché hunter-gatherers:
  https://content.csbs.utah.edu/~hawkes/Hill_al87ForagingAcheOFT.pdf
- Cordain et al. 2000, plant–animal subsistence ratios in hunter-gatherer diets (cited in `Nourishment.kt`).
