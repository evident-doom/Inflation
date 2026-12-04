package inflation.ecology

import inflation.ecology.trace.*
import inflation.ecology.GroupPlanner.Scratch
import inflation.world.Hex
import inflation.world.HexArray
import inflation.world.Place
import inflation.world.get
import inflation.world.set
import inflation.world.Date
import kotlin.math.max
import kotlin.math.min

// Choosing: what draws a band beyond what any group weighs, its will to explore, its crop, herds and fish.

/** Whether band [g] has food to spare this week: its stores above its aim ([storeSpare]) and it well fed ([WELL_FED]). */
internal fun hasSurplus(g: HexGroup, b: Band) = g.fed >= WELL_FED && storeSpare(g, b) > 0f

/**
 * Where band [g] goes by its will to explore ([exploreChoice]), of the places weighed in [buf]: scored by its [policy]'s
 * scores (the network's), or without one by the hand-written; [best] where the scores alone would send it.
 */
internal fun GroupPlanner.explored(g: HexGroup, policy: HexPolicy?, buf: Scratch, best: Place, date: Date): Place {
    val n = buf.explPlaces.size
    val b = g.band ?: return best
    if (n == 0) return best
    val scores = if (policy == null) buf.explScores else policy.scores(g, Array(n) { buf.candFeats[it] }, buf.candScores.copyOf(n)) ?: return best
    val stays = (0 until n).firstOrNull { buf.explPlaces[it] == g.place.i } ?: -1
    val gate = b.mind.gate
    val k = if (gate == MoveGate.BEST || (gate == MoveGate.SURPLUS && !hasSurplus(g, b))) exploreBest(n, scores, buf.explDeaths)
        else gs.exploreChoice(g, b.explore, n, scores, buf.explDeaths, stays, if (policy == null) HAND_SCORE_UNIT else 1f, date.absoluteDay)
    return if (k < 0) best else Place(buf.explPlaces[k])
}

/**
 * The fish and shellfish band [b] could take from hex [h] in a week, with its skill and its weirs ([catchWithin]; less
 * plain where it is a stranger), as the game standing on the ground that would yield as much to its hunters: game
 * is met over the ground its party sweeps in a week ([sweptKm2]) and caught at [CATCH].
 */
internal fun GroupPlanner.fishWorth(g: HexGroup, b: Band, h: Hex): Float =
    catchWithin(g, b, h) * (if (b.knows(h)) 1f else 0.5f) / (gs.sweptKm2(g.species) * CATCH)

/** The fish and shellfish band [b] (group [g]) could take from hex [h] in a week ([HexWater.bandCatchWithin]), and from a weir standing there that it may use ([HexWater.weirWithin]). */
internal fun GroupPlanner.catchWithin(g: HexGroup, b: Band, h: Hex): Float =
    gs.fauna.water.bandCatchWithin(h, b.fishing()) + gs.fauna.water.weirWithin(h, gs.weirAt(g, h))

/**
 * What draws band [b] (group [g]) to place [p] in hex [h] or puts it off, beyond what any group weighs: its
 * appointment, its dead, its houses, raids and the homes of others, gatherings, and country it does not know.
 * (Kept apart from [GroupPlanner.plan] so that the planner stays small enough for the JIT to compile.)
 */
internal fun GroupPlanner.bandPull(g: HexGroup, b: Band, month: Int, h: Hex, here: Hex, p: Place, keepOff: HexArray?, sensed: HexArray, reach: Float,
                                   weather: inflation.world.Weather): Float {
    var score = 0f
    // Its appointment draws a band in its month (to the month with sky lore; within a month
    // either way, more weakly, without); its ancestors' places draw it a little always.
    val pull = gs.appointPull(g, b, month, h, weather)
    if (pull != 0f) score += APPOINT_PULL * pull
    val dead = g.memory.deadAt(h)
    if (dead > 0f) score += ANCESTOR_PULL * min(1f, dead / 10f)
    // Houses it may use draw it (its own or any left empty); a camp where someone died lately is shunned by those who leave their dead.
    score += HOME_PULL * gs.housesAt(g, h)
    score += cropPull(g, b, h)
    score -= herdLoss(g, b, p)
    if (h == b.unluckyHex) score -= UNLUCKY
    // It keeps off the known homes of bands it is not close to (unless set on raiding them).
    if (b.raidHex != h && keepOff != null && keepOff.binarySearch(h) >= 0) score -= TRESPASS_AVOID
    // A band set on a raid heads for its target.
    score += RAID_PULL * raidProgress(g, b, here, h, weather)
    // A band short of sodium heads for the nearest salt it knows of, as a hungry animal seeks a lick. What it gets there
    // lasts it years (it keeps [KEEP_YEARS] of [YEAR_NEED]): a year of weeks without the share of its work that salt lack
    // takes ([saltPace]), a year being as far ahead as a band foresees ([foreseenSurvival]), paid for by the weeks the
    // walk there takes, at its reach a week.
    // (Not where it can get salt already: on the shore or a salt pan, as [saltWeeks] has it.)
    val saltWeeks = saltWeeks(g, b, here, reach, weather)
    if (saltWeeks > 0f) score += (1f - saltPace(b.sodiumShort, 1f, gs.tuning.saltLack)) * gs.stepsPerYear / saltWeeks * saltProgress(g, b, here, h, reach, weather)
    // A band with food enough to feast others is drawn to where other bands are (gatherings).
    if (gs.peopleSlot >= 0 && b.feastKeen > 0f)
        gs.dialUse?.choice(DialSite.STORE_FEAST, b.storeShare, g.larder > b.storeAim * g.dailyNeedKg, g.larder > b.storeAimAt1 * g.dailyNeedKg)
    score += GATHER_PULL * feastDraw(g, b, p, h, sensed)
    // Bands keep to country they know; what lies beyond they know only as a sense of better land.
    // Strange country puts a band off, unless it is out to explore (then it draws it on).
    if (!b.knows(h)) score -= UNKNOWN_COUNTRY * (2f - b.explore)
    if (!b.knows(h)) gs.dialUse?.amount(DialSite.EXPLORE_SCORE, b.explore, UNKNOWN_COUNTRY * (2f - b.explore), UNKNOWN_COUNTRY)
    return score
}

/**
 * What the crop band [b] (group [g]) has sown and not yet reaped draws it to the hex it stands in: leaving it, the band
 * would lose its harvest (others reap a field no one keeps), a loss paid for over the weeks it keeps a camp ([Band.stayWeeks]),
 * as a move's lost days are. The harvest is its share of the field as the sim would ripen it now ([HexFood.fieldExpect]),
 * in weeks of its food.
 */
private fun GroupPlanner.cropPull(g: HexGroup, b: Band, h: Hex): Float = cropHarvestWeeks(g, b, h) / b.stayWeeks

/** The harvest band [b] (group [g]) has sown and not yet reaped in hex [h], in weeks of its food (0 elsewhere): [cropPull] before it is spread over the weeks it keeps a camp. */
internal fun GroupPlanner.cropHarvestWeeks(g: HexGroup, b: Band, h: Hex): Float {
    val f = b.sownPlace
    if (f.none || gs.hw.placeHex[f.i] != h) return 0f
    val food = gs.fauna.food
    val kg = min(b.sownKg, food.field[f] * gs.land.m2(f))
    if (kg <= 0f) return 0f
    return kg * food.fieldExpect(f) * seedValue(b) / (g.dailyNeedKg.coerceAtLeast(1e-3f) * gs.days)
}

/** How far going to hex [h] brings band [b] (group [g]) toward the hex it is set on raiding, from [here], -1 to 1 (0 if it is set on none): by the going ([toward]). */
internal fun GroupPlanner.raidProgress(g: HexGroup, b: Band, here: Hex, h: Hex, weather: inflation.world.Weather): Float =
    if (b.raidHex.none) 0f else gs.toward(g, b.raidHex, here, h, weather)

/** The weeks band [b] (group [g]) would walk from [here] to the salt it knows of, at its [reach] a week, if it is short of sodium and cannot get salt where it is and the salt is a hex off or more; else 0. */
internal fun GroupPlanner.saltWeeks(g: HexGroup, b: Band, here: Hex, reach: Float, weather: inflation.world.Weather): Float {
    if (b.sodiumShort <= 0f || gs.hw.coast[here] || gs.land.salt[g.place] > 0f) return 0f
    val salt = gs.saltKnown(g, b, here, weather)
    val from = if (!salt.none) gs.goalKm(g, salt, here, weather) else 0.0
    return if (from > gs.hex.hexKm) max(1.0, from / reach).toFloat() else 0f
}

/** How far going to hex [h] brings band [b] (group [g]) toward the salt it knows of ([saltWeeks] is above 0), from [here], -1 to 1, against its [reach]: by the going ([toward]). */
internal fun GroupPlanner.saltProgress(g: HexGroup, b: Band, here: Hex, h: Hex, reach: Float, weather: inflation.world.Weather): Float =
    gs.toward(g, gs.saltKnown(g, b, here, weather), here, h, weather, reach.toDouble())

/**
 * How many of the bands about a feasting band [b] (group [g]) would draw it to place [p] (in hex [h]), against [GATHER_HEADS],
 * 0 to 1, by how keenly it feasts ([Band.feastKeen]: 1 at the custom's default, more or less by its will); 0 for a band that
 * does not feast or has not the food to.
 */
internal fun GroupPlanner.feastDraw(g: HexGroup, b: Band, p: Place, h: Hex, sensed: HexArray): Float {
    val keen = b.feastKeen
    if (gs.peopleSlot < 0 || keen <= 0f) return 0f
    if (g.larder <= b.storeAim * g.dailyNeedKg) return 0f
    val others = knownHeads(gs.peopleSlot, p, h, sensed) - (if (p == g.place) g.size else 0)
    return if (others > 0f) keen * min(1f, others / GATHER_HEADS) else 0f
}

/**
 * What a camp at [p] would cost band [b]'s (group [g]'s) kept animals a week, in weeks of its food: as far as they would go
 * short of forage there ([herdForage], the reckoning that feeds them), those that would die of it and the young that
 * would not be born ([keepHerds]' rule, its birth season taken over the year), at their meat.
 */
internal fun GroupPlanner.herdLoss(g: HexGroup, b: Band, p: Place): Float {
    var kg = 0f
    for (k in b.herds.herd.indices) {
        val n = b.herds.herd[k] + 0.5f * b.herds.herdYoung.getOrElse(k) { 0f }
        if (n <= 0f) continue
        val s = gs.fauna.kinds[k]
        val short = 1f - gs.herdForage(p, s, n).fed
        if (short <= 0f) continue
        kg += n * short * (0.5f + s.youngPerFemale * b.herds.bred()[k] * herdMothers(s, b.herds.herdTame[k], b.herds.sows()[k])) * gs.years * s.massKg
    }
    return kg * MEAT_SHARE * Nourishment.MEAT * g.species.needScale / (g.dailyNeedKg.coerceAtLeast(1e-3f) * gs.days)
}
