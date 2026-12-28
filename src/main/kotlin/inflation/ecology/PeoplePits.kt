package inflation.ecology

import inflation.ecology.trace.*
import inflation.Part
import inflation.world.Hex
import inflation.world.Place
import kotlin.math.max
import kotlin.math.min

// Bands' pits and snares at the water ([Built.PITS]): pitfalls dug on the trails where game comes down to drink, staked and
// covered, and snares set on the paths between them. A ring of them costs days and timber, wants checking each day or two,
// and takes game without its seeing a hunter, as many as come to drink there; so it pays where game crowds to few spots
// (a waterhole in dry country, the last pools of a dry season), and little where it drinks anywhere along a river or in a
// wet forest ([inflation.world.HexDrinkingWater.spots]). Pitfalls on game trails are known from the Upper Palaeolithic and
// Jomon Japan (hundreds of pits at a site), and long lines of elk pits in Scandinavia; the San and Hadza dug pits by water.
// (From memory; Olli 2026-12-28: pits and snares first of the built traps, tied to how gathered the drinkers are.)

/** The drinking spots at place [p] a band rings with pits and snares: [PIT_RING_SPOTS], as far as there are so many. */
internal fun GroupWorld.pitRingSpots(p: Place) = min(PIT_RING_SPOTS, land.drink.lastingSpots(p))

/** Whether pits and snares at the water take game of kind [ps]: plant-eaters from a hare's size to an elk's ([PIT_MIN_KG], [PIT_MAX_KG]). */
internal fun pitTakes(ps: Species) = !ps.human && !ps.carnivore && ps.massKg >= PIT_MIN_KG && ps.massKg <= PIT_MAX_KG

/**
 * The drinking spots at hex [h] that [g]'s band would still ring or mend there (see [pitRingSpots]): what the whole rings
 * there lack, and of that what the one not standing whole that stands furthest lacks ([begunAt]).
 */
private fun HexGroups.pitLack(g: HexGroup, h: Hex): Float {
    val lack = max(0f, pitRingSpots(g.place) - pitsAt(g, h))
    val begun = begunAt(bands.built, g, h, Built.PITS) ?: return lack
    return min(lack, (1f - begun.built) * begun.size)
}

/** Person-days a drinking spot ringed with pits and snares takes band [b]: [PIT_DAYS_PER_SPOT], the more the less it is practised at trapping ([Band.lapse]). */
internal fun pitDaysPerSpot(b: Band) = PIT_DAYS_PER_SPOT * b.lapse(Skill.SMALL_GAME)

/**
 * The person-days [g]'s band [b] asks this week for pits and snares at the water by its camp, hex [h]: where game from a whole
 * ring of them would have been worth taking up last week ([Band.pitPull] above 1/2), what it lacks of one, as far as its
 * timber goes.
 */
internal fun HexGroups.pitAsk(g: HexGroup, b: Band, h: Hex): Float {
    if (b.pitPull <= 0.5f) return 0f
    return min(pitLack(g, h), b.goods[Material.WOOD] / PIT_WOOD_KG_PER_SPOT) * pitDaysPerSpot(b)
}

/** Pits and snares at the water by [g]'s band [b]'s camp at hex [h], where they would pay ([pitAsk]), dug or mended as far as the [time] days and its timber go. */
@Part("people: dig pits")
internal fun HexGroups.buildPits(g: HexGroup, b: Band, h: Hex, time: BandTime) {
    val left = time.leftFor(Activity.TRAPS)
    val gd = b.goods
    if (left <= 0f || b.pitPull <= 0.5f || gd[Material.WOOD] <= 0f) return
    val perSpot = pitDaysPerSpot(b)
    val spots = minOf(pitLack(g, h), left / perSpot, gd[Material.WOOD] / PIT_WOOD_KG_PER_SPOT)
    if (spots <= 0f) return
    // (On the ring not standing whole there that stands furthest, or a new one.)
    val s = begunAt(bands.built, g, h, Built.PITS)?.also { it.user = g.id } ?: buildingAt(g, Built.PITS, h, -1, pitRingSpots(g.place))
    val add = min(1f - s.built, spots / s.size)
    if (add <= 0f) return
    gd[Material.WOOD] -= add * s.size * PIT_WOOD_KG_PER_SPOT; buildOn(s, add); time.spend(Activity.TRAPS, add * s.size * perSpot)
    b.practise(Skill.SMALL_GAME)
    stats.meeting(Met.BANDS_DUG_PITS)
}

/** The drinking spots a band rings with pits and snares at most: the few its people can check in a round of a day (an estimate). */
internal const val PIT_RING_SPOTS = 2f

/**
 * Person-days to ring a drinking spot: some 8 pits on the trails down to it, 1-2 m deep, each a few days' digging with sticks
 * and carrying the earth off, and the snares between them (the large Scandinavian elk pits took more; an estimate).
 */
internal const val PIT_DAYS_PER_SPOT = 25f

/** Timber to ring a drinking spot, kg: the stakes in the pits, the poles and brush covering them, the snares' springs and posts (an estimate). */
internal const val PIT_WOOD_KG_PER_SPOT = 100f

/** Person-days a day to check the pits and snares at a spot ringed, take out what they hold and set them again: about an hour's round (an estimate). */
internal const val PIT_TEND_DAYS = 0.1f

/**
 * The share of the trips to water by game of a kind they take ([pitTakes]) to a spot ringed that end in a pit or a snare:
 * game keeps to its trails, but learns the pits and steps round them, and a pit that holds one is shut till it is checked. A
 * waterhole drunk at by 100 gazelle a day so yields some 70 a year (an estimate).
 */
internal const val PIT_TAKE = 0.002f

/** Yearly share of a ring of pits and snares that falls in, silts up, rots or is lost, used or not: they were dug again every few years (an estimate). */
internal const val PIT_WEAR = 0.5f

/** The least and the most weight of game, kg, that pits and snares at the water take ([pitTakes]): from a hare's to an elk's. */
internal const val PIT_MIN_KG = 2f
internal const val PIT_MAX_KG = 700f
