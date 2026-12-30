package inflation.ecology

import inflation.world.Hex
import inflation.world.HexArray
import inflation.world.Place
import inflation.world.get
import inflation.world.set

import inflation.world.Weather

/*
 * How a band chooses where to go: when it is restless, what a place is worth to it, and how its food there counts in the
 * hand-written score; [GroupPlanner.plan] asks them once per band.
 */

/**
 * Whether band [g] is restless this week: it ranges as far as it can, and weighs its places whether content or not: when
 * hungry, thirsty, astray, due somewhere soon, or ill at ease where it is (in the cold: [coldRestless]; or the heat).
 */
internal fun GroupWorld.restless(g: HexGroup, weather: Weather, thirsty: Boolean, astray: Boolean, dueSoon: Boolean): Boolean =
    g.fed < Thresholds.HUNGRY || thirsty || astray || dueSoon ||
        (g.band?.let { coldRestless(campWarmth(g, it, weather)) } ?: false) ||
        g.species.hotC(weather.temperature[g.place]) / 10f > 0.5f

/**
 * Whether [g] holds its home hex this step: every band does (docs/design/band-movement-removal.md). It never leaves its hex, whatever the
 * step's length; it camps on its low ground ([GroupPlanner.stayPlan]), or, driven by a network, on its low or high ground as
 * the network weighs them; its day-to-day going is within the hex.
 */
internal fun GroupWorld.staysHome(g: HexGroup) = g.band != null

/**
 * Whether band [g] is starving and sees its own deaths coming, so that it weighs moving its home ([GroupPlanner]'s place
 * search over its week's reach, not its own hex alone): hungry last week ([Thresholds.HUNGRY]), its larder under
 * [FLEE_LARDER_DAYS] of its need, and foreseeing [FLEE_FORESEEN] of its people or more dead within the year as it stands
 * ([HexGroup.foreseen]). A starving band is likely to move, above all one that foresees its own deaths; where to is the hard
 * choice (Olli, 2026-12-30): before, its home only drifted to a hex beside as its foragers' time went there
 * ([moveCamps]), and of 189 bands hungry with empty larders in a year on w1202-1 none moved and three in four died
 * within the month (rod1230).
 */
internal fun GroupWorld.flees(g: HexGroup): Boolean =
    g.band != null && g.fed < Thresholds.HUNGRY && g.larderDays() < FLEE_LARDER_DAYS && g.foreseen < 1f - FLEE_FORESEEN
/** The larder, days of need, below which a hungry band foreseeing deaths weighs moving its home ([flees]); an estimate. */
internal const val FLEE_LARDER_DAYS = 3f
/** The share of its people foreseen dead within the year at or past which a starving band weighs moving its home ([flees]); an estimate. */
internal const val FLEE_FORESEEN = 0.05f
/**
 * How much better fed, as a share of its need, a starving band must foresee being at a place in another hex than at home
 * before it moves its home there ([GroupPlanner]): leaving its house, stores and ground is no light thing; an estimate.
 */
internal const val FLEE_GAIN = 0.15f

/**
 * Whether a band's week in the cold, as its clothes, fire, shelter and house leave it ([Band.warmth]), sets it looking for
 * better: when keeping warm takes [COLD_RESTLESS] more food or more, or the cold kills (both estimates).
 */
private fun coldRestless(w: Warmth) = w.extra >= COLD_RESTLESS || w.odds > 0f
internal const val COLD_RESTLESS = 0.25f

/**
 * What place [p] is worth to bands of kind [s] this week, before crowding, hunters and the going: the game they expect, small
 * game and carrion, and the plant food, as good camping ground ([campFactor]). (Where they see or read sign, by what they find:
 * see [knownGame].)
 */
internal fun GroupWorld.bandPlaceValue(s: Species, p: Place): Float = dietValue(s, p, preyHere(s, p)) * campFactor(p) + campPlants(p)

/**
 * The food term of the hand-written score of place [p] (in hex [h]) for [g], with its own kind's crowding there: the
 * game it knows of there ([prey]), less crowding, and less where a much stronger hunter of another kind holds sway (they
 * hear the roars and smell the marks: cheetahs and hyenas keep out of lions' way, jackals out of wolves').
 */
internal fun HexGroups.foodTerm(g: HexGroup, p: Place, h: Hex, sensed: HexArray, prey: Float, crowded: Float): Float {
    val danger = if (h in sensed && planner.topKind[p] >= 0 && planner.topKind[p] != g.species.index && planner.topStrength[p] > 2f * strength(g)) AVOID_STRONGER else 0f
    return prey / (prey + PREY_HALF) - 0.5f * crowded - danger
}
