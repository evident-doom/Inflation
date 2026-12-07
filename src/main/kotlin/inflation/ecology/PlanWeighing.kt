package inflation.ecology

import inflation.ecology.GroupPlanner.PlaceTerms
import inflation.ecology.GroupPlanner.PlanContext
import inflation.ecology.trace.deathsWhy
import inflation.ecology.trace.tellNotANumber
import inflation.ecology.GroupPlanner.Scratch
import inflation.world.Hex
import inflation.world.Place
import inflation.world.get
import kotlin.math.max
import kotlin.math.min
import inflation.ecology.HexFeatures as Feature

/**
 * One group's weighing of the places in its reach this week ([GroupPlanner.plan]): the group and what it knows ([c]); how it
 * weighs them: by a network ([policy]), followed ([seen], [capture]), its moves booked ([traced]), drawing by its will to
 * explore ([explores]); and the best place by the hand-written score so far ([best], [bestScore]).
 */
internal class Choosing(
    val c: PlanContext,
    val policy: HexPolicy?,
    /** moveTrace: it books what moved it ([GroupPlanner.bookMove]). */
    val traced: Boolean,
    /** For a followed group or planDiag: every place it weighed, and how it scored. */
    val seen: ArrayList<Pair<Int, Float>>?,
    /** Its choice is asked of the control window ([HexGroups.askControl]). */
    val capture: Boolean,
    /** The hex of its camp ([Band.campPlace]), else [Hex.NONE]; and the lives leaving it costs ([GroupPlanner.leavingCost]). */
    val campHex: Hex, val leaving: Float,
) {
    val g get() = c.g
    /** A band draws its place by its will to explore, from every place it weighs ([GroupPlanner.explored]). */
    val explores = g.band != null
    /** Every place's whole score is wanted for a network, for capture, for a followed group and for exploring; else only the best. */
    val wantAll = seen != null || policy != null || capture || explores
    /**
     * A network that reads no hand-written score, for a group that does not explore and is not followed: the score and the
     * deaths it weighs are not worked out at all, only what the network reads.
     */
    val handless = policy != null && seen == null && !capture && !explores && !traced && !policy.readsBaseline(g)
    var best = g.place
    var bestScore = Float.NEGATIVE_INFINITY
    /** The share of it the crossings and perils on the way to the hex being weighed drown or kill; below 0 until first wanted. */
    var drowning = -1f

    /** What leaving its camp costs where [h] is not the camp's hex. */
    fun leavingAt(h: Hex) = if (leaving > 0f && h != campHex) leaving else 0f
}

/**
 * The week's food it foresees at [h], [fed], less the days a camp move there takes from its work where its larder cannot cover
 * them ([moveShort]). A band whose gate reckons its moves ([MoveGate.RECKONED]) pays for the walk in its reckoning instead, as
 * for what it leaves ([reckonedWalk]): keyed on the gate, as the leaving is ([GroupPlanner.leavingCost]), so that a slot
 * setting ([Slots]) never counts the walk twice or not at all.
 */
private fun GroupPlanner.fedThere(w: Choosing, h: Hex, fed: Float, km: Float) =
    if (w.g.band?.mind?.gate == MoveGate.RECKONED) fed else max(0f, fed - moveShort(w.g, h, w.campHex, km))

/** [Choosing.drowning] for [h], worked out when first wanted. */
private fun GroupPlanner.drowningAt(w: Choosing, h: Hex): Float {
    if (w.drowning < 0f) w.drowning = crossingDeaths(w.g.species, h, w.c.here, w.c.buf.via) + perilDeaths(h, w.c.here, w.c.buf.via, w.c.buf)
    return w.drowning
}

/** Adds place [p] in [h] to the candidates a network chooses from, with its features and hand-written [score]. */
private fun GroupPlanner.addCandidate(buf: Scratch, c: PlanContext, t: PlaceTerms, p: Place, h: Hex, score: Float) {
    val nc = buf.candPlaces.size
    if (nc == buf.candFeats.size) buf.candFeats += FloatArray(Feature.size)
    fillFeatures(buf.candFeats[nc].also { it.fill(0f) }, c, t, p, h)
    if (nc == buf.candScores.size) buf.candScores = buf.candScores.copyOf(2 * nc)
    buf.candPlaces += p.i; buf.candScores[nc] = score
}

/** Weighs every place in each hex its search reached ([searchReach]), hex by hex. */
internal fun GroupPlanner.weighReached(w: Choosing) {
    val c = w.c; val g = c.g; val buf = c.buf; val at = c.at; val reached = buf.reached
    if (gs.hurricanes != null) { var least = Float.POSITIVE_INFINITY
        for (ri in 0 until reached.size) least = min(least, gs.perilAhead(reached[ri]))
        if (least.isFinite()) g.safestPeril = least }
    // (Better country further off: the way the kind's sense of the land points, over at least a hex.)
    val pullKm = c.reach.toDouble().coerceAtLeast(gs.hex.hexKm)
    for (ri in 0 until reached.size) {
        val h = reached[ri]
        val d = buf.dist[h]
        at.d = d
        at.toGoal = if (c.goal >= 0) gs.goalKm(g, c.goalHex, h, c.weather) else 0.0
        // The open water on the way there, as the share of it a crossing drowns (see [move]): worked out when first wanted.
        w.drowning = -1f
        at.pull = gs.bearings.along(c.kind, c.here, h, pullKm)
        // (Its own kind about there, as it knows it.)
        val kin = kinAround(g, c.kind, h, c.sensed)
        val crowded = gs.crowdedBy(g.species, kin)
        at.crowded = crowded
        for (pi in gs.hw.placesOf(h)) weighPlace(w, Place(pi), h, d, kin, crowded)
    }
}

/** Weighs place [p] in hex [h], [d] km off by the going, with [kin] of its own kind about and [crowded] by them. */
private fun GroupPlanner.weighPlace(w: Choosing, p: Place, h: Hex, d: Float, kin: Float, crowded: Float) {
    val c = w.c; val g = c.g; val buf = c.buf; val at = c.at
    val prey = knownGame(g, c.kind, p, h)
    val fed = foreseenFed(g, prey, kin, crowded)
    val hunters = huntersKm2(c, p, h)
    at.prey = prey; at.fed = fed; at.hunters = hunters
    val t = buf.terms.also { fillTerms(it, g, p, c.weather, c.date) }
    if (w.handless) {
        // (A network sees the deaths it foresees there, as the hand-written score weighs them: see [Feature.DEATHS_FORESEEN].)
        val drowning = drowningAt(w, h)
        at.dying = deathsAt(c, p, h, fedThere(w, h, fed, d), d) + drowning
        addCandidate(buf, c, t, p, h, 0f)
        return
    }
    val tp = if (w.traced) buf.moveParts.also { it.fill(0f) } else null
    var score = scorePlace(c, t, p, h, tp)
    // (Above all, it keeps alive: see [weighLater].)
    val beside = 0.02f * (gs.hashNoise(g.id, p) - 0.5f) + gs.temperPull(g, p, h, hunters, crowded)
    // (Where only the best place is wanted, its deaths are worked out after, best first, [weighLater].)
    if (!w.wantAll) { buf.later(p, d, prey, fed, score, beside); return }
    val drowning = drowningAt(w, h)
    val alive = score
    val why = if (g.id == gs.watched) deathsWhy(c, p) else null
    val fedT = fedThere(w, h, fed, d)
    at.dying = deathsAt(c, p, h, fedT, d, why?.sink) + drowning
    val steps = gs.survivalSteps(g, at.dying + w.leavingAt(h))
    why?.log(fed, drowning, w.leavingAt(h), steps)
    score -= steps
    if (tp != null) { tp[MoveTerm.DEATHS.ordinal] = -steps; tp[MoveTerm.BESIDE.ordinal] = beside
        if (p == g.place) tp.copyInto(buf.stayParts) }
    if (!score.isFinite()) tellNotANumber(c, t, p, h, drowning, alive)
    if (w.explores) buf.explore(p, score + beside, alive - score, at.dying, fedT)
    w.seen?.add(p.i to score)
    if (w.policy != null || w.capture) {
        addCandidate(buf, c, t, p, h, score)
        if (w.policy != null) return
    }
    score += beside
    if (w.capture) buf.candScores[buf.candPlaces.size - 1] = score
    if (score > w.bestScore) { w.bestScore = score; w.best = p; tp?.copyInto(buf.bestParts) }
}

/**
 * Above all, it keeps alive: the share of it that would die at a place this week weighs against all the rest
 * ([survivalSteps]). Its deaths only take away, so where only the best place is wanted ([Choosing.wantAll]) they are worked
 * out after the rest, best place first, and only while a place could still beat the best so far: the same place is chosen as
 * if every place's were (the first weighed, of equals).
 */
internal fun GroupPlanner.weighLater(w: Choosing) {
    val c = w.c; val g = c.g; val buf = c.buf; val at = c.at; val s = g.species; val here = c.here; val via = buf.via
    val nl = buf.laterPlace.size
    if (nl == 0) return
    val up = buf.laterUpper
    val order = (0 until nl).sortedWith { a, b -> if (up[a] != up[b]) up[b].compareTo(up[a]) else a.compareTo(b) }
    var bestK = Int.MAX_VALUE
    for (k in order) {
        if (up[k] < w.bestScore) break
        val p = Place(buf.laterPlace[k]); val h = gs.hw.placeHex[p]
        val total = buf.laterScore[k] - gs.survivalSteps(g, deathsAt(c, p, h, fedThere(w, h, buf.laterFed[k], buf.laterD[k]), buf.laterD[k]) +
            crossingDeaths(s, h, here, via) + perilDeaths(h, here, via, buf) + w.leavingAt(h)) + buf.laterBeside[k]
        if (!total.isFinite()) {
            at.d = buf.laterD[k]; at.prey = buf.laterPrey[k]; at.crowded = Float.NaN; at.fed = buf.laterFed[k]
            tellNotANumber(c, null, p, h, crossingDeaths(s, h, here, via), buf.laterScore[k])
        }
        if (total > w.bestScore || (total == w.bestScore && k < bestK)) { w.bestScore = total; w.best = p; bestK = k }
    }
}
