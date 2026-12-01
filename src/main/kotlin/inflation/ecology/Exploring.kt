package inflation.ecology

import inflation.ecology.trace.*
import inflation.drawUnit
import inflation.Stream
import inflation.world.Hex
import kotlin.math.exp

/**
 * How a band's will to explore ([BandWay.EXPLORING], 0..2, 1 the scaffold's) loosens its choice of place: it goes where a draw
 * over its places sends it, each weighted `exp((score - best) / (will × unit))`. The unit is that of the scores: for a
 * network's, 1, the temperature it learns at (its recorded choices are drawn by the softmax of its scores), so at the scaffold's
 * 1 a band chooses as its network does while learning; for the hand-written score, this, the temperature the networks imitate
 * it at (`HexPpo.IMITATE_SHARPNESS`, 10). At 0 it takes the best.
 */
internal const val HAND_SCORE_UNIT = 0.1f
/**
 * How strongly a band's will to explore draws it away from where it is: the place it is at scores this many units lower for
 * each step of the will above the scaffold's 1 (below 1, higher by as much). (A choice of the band's: no source sets it.)
 */
internal const val EXPLORE_STAY = 1f

/**
 * How much deadlier than the safest place weighed, in survival steps ([survivalSteps]), a place may be and still be chosen:
 * the one survival filter every way of choosing keeps, the draw ([exploreChoice]), and the best ([exploreBest]).
 * Above all a band keeps alive.
 */
internal const val SAFE_STEPS = 1f

/** The fewest survival steps of the [n] places weighed whose [scores] (unless null) and [deaths] are numbers; +∞ if none. */
internal fun safestSteps(n: Int, scores: FloatArray?, deaths: FloatArray): Float {
    var safest = Float.POSITIVE_INFINITY
    for (k in 0 until n) if ((scores == null || scores[k].isFinite()) && deaths[k].isFinite() && deaths[k] < safest) safest = deaths[k]
    return safest
}

/** Whether place [k] may be chosen: weighable ([scores] unless null, and [deaths], numbers) and no deadlier than [safest] by more than [SAFE_STEPS]. */
internal fun inSafeSet(k: Int, scores: FloatArray?, deaths: FloatArray, safest: Float) =
    (scores == null || scores[k].isFinite()) && deaths[k].isFinite() && deaths[k] - safest <= SAFE_STEPS

/**
 * The candidate a band of group [g] goes to, of the [n] places weighed this week, by its will to explore [will] (see
 * [HAND_SCORE_UNIT]): [scores] how it scores each (the network's or the hand-written), in [unit]s, [deaths] the survival steps
 * each would cost it ([survivalSteps]), [stays] the candidate where it is now (-1 if none). Above all it keeps alive: a place
 * more than one survival step deadlier than the safest is never drawn, however keen it is. Returns -1 if no place can be weighed.
 */
internal fun HexGroups.exploreChoice(g: HexGroup, will: Float, n: Int, scores: FloatArray, deaths: FloatArray, stays: Int, unit: Float, day: Long): Int {
    val u = drawUnit(seedBase, Stream.EXPLORE, g.id.toLong(), day)
    val taken = exploreDraw(will, n, scores, deaths, stays, unit, u)
    dialUse?.choice(DialSite.EXPLORE_MOVE, will, taken != exploreDraw(1f, n, scores, deaths, stays, unit, u), false)
    return taken
}

/**
 * The best by [scores] of the [n] places weighed, of those no deadlier than the safest by a survival step (as [exploreChoice],
 * but with no draw and nothing for staying): where a band of [MoveGate.BEST] goes. Returns -1 if no place can be weighed.
 */
internal fun exploreBest(n: Int, scores: FloatArray, deaths: FloatArray): Int {
    val safest = safestSteps(n, scores, deaths)
    if (!safest.isFinite()) return -1
    var best = -1
    for (k in 0 until n) if (inSafeSet(k, scores, deaths, safest) && (best < 0 || scores[k] > scores[best])) best = k
    return best
}

/** [exploreChoice]'s draw at [will] for the draw [u]. */
private fun exploreDraw(will: Float, n: Int, scores: FloatArray, deaths: FloatArray, stays: Int, unit: Float, u: Float): Int {
    val safest = safestSteps(n, scores, deaths)
    if (!safest.isFinite()) return -1
    fun open(k: Int) = inSafeSet(k, scores, deaths, safest)
    fun score(k: Int) = scores[k] - (if (k == stays) EXPLORE_STAY * (will - 1f) * unit else 0f)
    var best = -1
    for (k in 0 until n) if (open(k) && (best < 0 || score(k) > score(best))) best = k
    val t = will * unit
    if (t <= 1e-9f) return best
    var sum = 0.0
    for (k in 0 until n) if (open(k)) sum += exp(((score(k) - score(best)) / t).toDouble())
    var left = u * sum
    for (k in 0 until n) if (open(k)) { left -= exp(((score(k) - score(best)) / t).toDouble()); if (left <= 0.0) return k }
    return best
}

/**
 * What leaving its camp in [campHex] costs band [b] with each place it would move camp to, as the share of it dying through the
 * year ahead ([Band.leavingDying]): none for one warned of a deadly peril where it is, in [here]: facing sure death it drops everything
 * (Olli 2026-11-07, stacked minds). The one rule the choice ([GroupPlanner.plan]) and perilTrace both read.
 */
internal fun GroupPlanner.leavingCost(b: Band?, campHex: Hex, here: Hex): Float =
    if (b == null || campHex.none || gs.perilAhead(here) > 0f) 0f else b.leavingDying
