# Consolidation review: what still runs on more than one rule

A follow-up to [coherence-review.md](coherence-review.md), whose items are all done. The same kinds of problems:

- a rule decided in more than one place;
- the same quantity reckoned several ways;
- state passed through globals or loose parallel fields;
- going reckoned as the crow flies where the ground matters.

Ranked by how much each one can make the model disagree with itself.

## 1. Who is present forgets who is away

`presentAt` counts a band met at its camp as all its able grown, and as a party of `BAND_PARTY` anywhere else. Several mechanisms send people away for days or weeks, and none of them tells presence:

- scouting parties (`ScoutingParty`) do split off as groups of their own, so they are counted right;
- task trips (`taskTrips`) send three people for one to four days;
- raiders (`raidParty`, half the able) are away for the raid's walk;
- visitors (`VISITORS`) go to the host's camp;
- bearers (`BEARERS`) carry the dead;
- herders stay at a summer pasture all season (`placeHerd`).

So a band whose herders are 60 km off still defends its camp with everyone, and the herders at the pasture are met by nobody: a beast at the pasture meets the herd but no people.

**Fix, kept at band level** (Olli, 14 Nov 2026: the model keeps no exact count of a band's members; below the band, approximate):
- a band met at its camp is its able grown times its home share ([BAND_MOBILE_HOME], [BAND_FIXED_HOME]), the share of its time its ground already gives the camp. That stands for its usual parties out, with no record of who went where;
- where people should be met apart for weeks, as herders at a summer camp, the band splits in two and joins up again, as scouting parties do, rather than keeping track of the ones away.

**Done, the first half (069f7bbb, 14 Nov 2026):** `presentAt` at the camp's hex is the able grown times `homeShare`. **Postponed (Olli, 5 Dec 2026):** herders at a summer pasture split off as a group of their own and join up again, once herding takes off. Now it barely runs: in a run of 23 Nov, herding bands were 3% of people-weeks, every herd under a tenth of its band's days, and about two drives to or from a summer pasture a week among some 930 bands.

## 2. Walking: one quantity, eight formulas and two models

The person-days of walking `km` there and back, `2 × km / (WALK_KM_PER_HOUR × WORK_HOURS)`, is written out on its own in eight places:

- `visitDays`;
- `walkOver`;
- the burial's carry (`mournDead`);
- `riteDays`;
- gathering's carrying (`GroupFood`);
- carrion fetching;
- firewood (`WornGround`);
- the forage offers' day's walk.

Some divide by a load and some don't.

Beside that is a second model of how far people go: the species' `dailyTravelKm` / `maxDailyTravelKm × SHIFT_DAYS`. The planner's reach and the scouts' range use it.

The walk's days are paid into separate ledgers:

- `raidWalkOwed`, also used now for herders driving their herd, though named for raids;
- `visitOwed`;
- `burialOwed` and `riteOwed`;
- `WalkPaid.BY_CALLER`, where each caller does its own spending.

**Fix:**
- one `walkDays(people, km, loadKg?)`;
- people's reach in a step from the same walking speed;
- one owed-days ledger keyed by purpose (raid, visit, rite, burial, herding, task), which the week's plan reads as it reads the others.

**Done, first part (identical output):**
- `walkDays(people, km, back)` (`Movement.kt`) is the one reckoning of a walk's days, there and back or one way. Trips (`tripAlong`), a band's move (`walkOver`), herders driving their herd, burial bearers, rites, task trips, carriers of goods and labour all use it; `visitDays` is gone.
- The ledgers are kept apart: on reading, they are one per way of paying, not per purpose. `walkOwed` is paid from the next step's days before other work, `visitOwed` from the customs' time left, `burialOwed` and `riteOwed` as customs, and `labourOwed` from the rest after every chore. The fault was the name: `raidWalkOwed` also held herding, camp moves and carriers. It is now `walkOwed`, and older saves fill it from the old name (`WasNamed`).

**Left (changes results, its own A/B):** carrying a load home a kilo at a time is still written out five ways: gathering (`walkDaysPerKm`), meat, carrion, budding's carrying (`Spread`) and fetching traded goods (`TradeWorth`). They group their products differently, and gathering and carrion count their walking differently: carrion walks half the kind's daily travel. One `carryDaysPerKg(km, loadKg, carriers)` would unify them. The planner's reach (`dailyTravelKm × SHIFT_DAYS`) is still a second model of the going.

**Done, second part (in the item 2/3/6 bundle's A/B):** `carryDaysPerKg(km, loadKg, carriers)` (`Movement.kt`, on `walkDays`) is the one reckoning of carrying home a kilo at a time: gathering, its day's walk in the forage offers, a kill and carrion, stores fetched to a camp beside, and traded goods. A kill and carrion lie `KILL_CARRY_KM` (5 km) out, where they read half of each kind's daily travel; only bands carry, so the values are the same. Still left: the planner's reach.

## 3. Distance scales chosen one by one

The people's distances are separate constants, some km of going, some rings, some straight. A day's walk is 24 km by `WALK_KM_PER_HOUR × WORK_HOURS`, and the constants sit at:

- about 24–25 km: `BODY_CARRY_KM`, `kinReachKm` (2.5 hexes);
- 40–60 km:
  - `TASK_KM` 40;
  - `toldKm` 45;
  - `CONTACT_KM` 50;
  - `MATE_SEARCH_KM` 50;
  - `RAID_RANGE_KM` 60;
  - `SUMMER_PASTURE_KM` 60;
- 100 km: `HOMES_KM`, `REMEMBERED_KM`;
- 150 km: `ROUTE_TOLD_KM`, `GOAL_GOING_KM`;
- 400 km: `RITE_SEARCH_KM`;
- in rings: `SPREAD_RINGS` 3, `VISIT_RINGS` 2.

None is wrong by itself, but nothing keeps them in step: a band tells of country 45 km about, knows homes 100 km off, and visits within 50.

**Fix:** a few named scales from the walking speed (a day out and back, two days, a week, a season's round), each constant written as one of them with its reason, the rings converted to km of going.

**Done (in the item 2/3/6 bundle's A/B):** the walks are written in days of `DAY_WALK_KM`: also `SEASON_RANGE_KM` (8 days, 192 km, was 200) and `RITE_SEARCH_KM` (16 days, 384 km, was 400). Budding's rings are days of going (`SPREAD_KM`, 3 days). `LINEAGE_KM`, `SOURCE_KM` and `RANGE_KM` stay in km: they are sizes of blocks of country, not walks.

## 4. Who is where: seven indexes, built at different times

- `bandIndex` and `herdIndex` in `indexBands`;
- `bandHex`, `groupById`, `followersByHex` at the end of the step (`HexLifeAndDeath`);
- `packsAt` in `PackGame`;
- `homePeople` in `Structures`;
- the meetings' own `byHex`.

Each is right at a different moment, and a mechanism that reads one after groups have moved sees them where they were. `bandHex` is also saved, though rebuilt each step.

**Fix:** one step index of groups by hex and by id, rebuilt at named points (start of step, after moves), the rest as views of it; the saved copy dropped.

**Done:** `WhoIsWhere` (on `HexGroups.where`) holds the bands, the herds kept away, the followers of people by hex, each band's hex and every group by id, built together at three named moments: as the week begins, after the moves, and as demography begins. It is not rebuilt as groups go, because a group dies wherever its last grown one does, on any core, and an index that followed that would differ with the cores' timing. `StaleCheck` counts any read after groups moved or were made since a build; a year on m5-1 shows none, and the run is the same as before line for line. `packsAt` stays the pack game's own record of where the game stood, `homePeople` counts heads, not places, and the meetings' `byHex` follows each tick. The saved `bandHex` and `followersByHex` are gone (an older save notes them as dropped).

## 5. What a band knows of another: nine maps by id

A band keeps nine maps keyed by the other band's id, each pruned by its own rule or not at all:

- `ties`, `lastMet`;
- `seenStrength`, `seenDay`;
- `knownHomes`, `knownLineage`, `homeSeen`, `homeOff`;
- `favours`.

Two of them have problems:
- **`lastMet` is never pruned:** it grows with every band ever met, dead ones too, and is saved.
- **The homes' four maps:** they must be removed together, which is written out twice by hand.

**Fix:** one `Acquaintance` per known band (tie, last met, last seen and strength, home and how sure, lineage, favours), forgotten as a whole when nothing in it is worth keeping. The saved maps can be read into it for old saves.

**Done (in part, by another road):** `lastMet` is pruned of bands no longer alive (`forgetGone`, 6604b3ee). The maps that live and die together are one record each: `Band.homes` holds a `KnownHome` (where, whose, when last seen, how sure) and `Band.sightings` a `SeenBand` (strength, day), so a home is learnt and forgotten whole. Ties, favours and the last meeting stay maps of their own, as each has its own lifetime and its own rule on splitting and joining (copied and the better kept; fresh and summed; copied and lost): one record for all would mix those rules. Line for line the same as before (faunacmp); older saves are read through `FromOlderSave`.

## 6. Where straight distance still steers

Left after the coherence review, each about where a group goes or what it counts as its own:

- **Pack ground:** whether a pack is "beyond its ground" (`GroupPlanner`, `beyond`) and which hexes a pack on the move marks (`mark`) are by a radius from home, though its ground is laid by the going (`layGround`). Being on its ground should mean being in its footprint, or within its going.
- **Going home:** a pack goes home within a long step if home is within its travel as the crow flies (`PackGround`).
- **Salt:** the nearest salt a band knows (`Bands.saltKnown`) is chosen as the crow flies, then walked by the ground: the one across a strait can win.
- **Budding:** a budding band looks for its new home by rings (`SPREAD_RINGS`), and a beaten band scatters "farthest from the raiders" as the crow flies (`scatterBeaten`).
- **Telling and burying:**
  - routes are told within `ROUTE_TOLD_KM` straight, beside country told by the going (`toldKm`);
  - two homes are "apart" for the burial customs beyond `BODY_CARRY_KM` straight (`homesApart`).

**And make it hard to do again, at the code level** (Olli, 5 Dec 2026). Fixing these sites one by one leaves the next rule free to reach for `hex.distanceKm` (35 calls today) as the easy way. Straight distance should be the awkward choice:
- give it a name that says what it is (for example `crowFliesKm`), with the going (`goingKm`, `findWay`, `reachOf`) the obvious default beside it;
- and a guard test that counts its uses outside the places that need it: the geometry, the weather, drawing and reports, and the searches' own bounds (as `NarrowReceiversTest` and `StringKeysTest` count theirs). A new use fails the test until it is listed with its reason.

**Done (the guard):** `HexMap.distanceKm` is `crowFliesKm`, and the `GroupWorld.hexKm` wrapper is gone. `CrowFliesTest` counts `crowFliesKm` and `centreKm` (distances made by hand from hexes' centres) file by file in the model, outside reports, pictures and the map's own geometry. A new use fails until it is listed with its reason. The uses that steer and should go by the going are marked "item 6" there: culture regions, homes apart, routes told, the raids' tie-break, scattering, salt, asking for goods, labour, and the inherited season places.

**Done (the sites, in the item 2/3/6 bundle's A/B):**
- homes apart: by the ground as it lies (`HexMap.groundKm`, no week's weather), within `BODY_CARRY_KM`;
- the raids' tie-break and a beaten band's scattering: by `goalKm`;
- routes told: landmarks within `ROUTE_TOLD_KM` by the teller's going (`searchedAtLeast`);
- budding: a day's walk of going at a time, not rings of hexes;
- the inherited season places: by the ground as it lies (`HexMap.groundWithin`) as the kind travels.

Read again and left: culture regions are a census of who is near whom, not a going; salt, asking for goods and labour use the straight line only as a floor or pre-filter, with the going checked after against the same km. The pack-ground items went with the pack lifeway.

## 7. Seasons by the calendar

Seasons are fixed months, everywhere at once:
- births, honey, eggs and snails;
- the shoals;
- hares and owls;
- the hibernators' autumn;
- the new summer pasture (`SUMMER_MONTHS`).

A place's own weather and height do not move them. Elsewhere the model reads the weather: `dryMonth` for salt, snow, the growing grass. Memory's seasons are quarters (`seasonOf`), and `world.Season` is a third reckoning.

**Fix:** a place's season from its weather (warmth for growth and births, dryness for salt and pasture), with the calendar months as the fallback for things with no weather of their own.

**Done, the warmth half (in the item 2/3/6/7 bundle's A/B):** the land already worked out each place's spring and autumn from its climate (`HexLand.seasonLag`, `autumnLag`, read by `localMonth`); honey, truffles, eggs, snails, the small game, birds' breeding, foxes, owls, eagles, pollinators, the hibernators' autumn, the salmon run, sowing and the summer pasture went by it. Now also: the groups' births (a group's `birthMonth` is a month as the land's usual seasons go, brought round by its place, `HexLand.calendarMonth`), herds' births and milk, the residents' first birth month in each place (`birthStart`, then learnt as before), hidden and lying-out young, the planner's months to births, vultures' fledging and the locusts' season. Left on the calendar: the sea's animals (no land place), the migrant birds' arrival and leaving (one flyway for the map), and the kinds' map-wide young-weight book. Not done: dryness as a season for salt and pasture (a new mechanism; `dryMonth` already serves salt).

## 8. The stand-ins' meetings keep their own copy of the clash

The resident stand-ins' bulk draw (`standInsMeetDraw`) settles many meetings at once by its own lines:

- a slip chance drawn whatever the weaker would choose;
- kills only past twice the strength;
- no will to fight;
- the stronger eats half of what it kills.

The same meeting by the kinds' own rules (`plainOutcome`, `enemiesClash`) gives way by the will to fight and leaves the dead as carrion. A beast meets a stand-in by one rule and a group of the same kind by another.

**Fix:** the bulk draw as `plainOutcome`'s numbers drawn `times` over (binomial by outcome), with the kill left as the plain path leaves it.

**Done (069f7bbb, 14 Nov 2026):** `standInsMeetDraw` gives way by the will to fight (`FIGHT_RATIO`), gets away by `escapes`' odds (the slip chance from one much the stronger), and kills past twice the strength by `enemiesClash`'s odds, the dead left as carrion. Its tallies now count as the plain path does: every meeting, those that gave way, those that slipped.

## 9. Small ones

- **`meetMonth`** is set by the meetings and read by `youngHidden`, the last of the meeting globals: it belongs with `asMeetings` or on the `Encounter`.
- **Party sizes:** a raid half its able, task parties 3, visitors 4, bearers 4, a band met out 4, scouts 15%. Each is sourced alone; they could sit together, as estimates of one kind, without tracking anyone.

## Order proposed

1. Item 8, then item 1: they change who fights and who is met, so each is its own A/B.
2. Items 2 and 3 together: one walking model and its scales; results change where the constants move.
3. Items 4 and 5 together: indexes and acquaintances, which should not change results (checked line for line), except that pruning `lastMet` shrinks saves.
4. Item 6 as one bundle; item 7 on its own: seasons by the weather moves breeding.
5. Item 9 as it is touched.
