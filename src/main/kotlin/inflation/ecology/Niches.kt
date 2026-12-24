package inflation.ecology

import inflation.world.Place
import inflation.world.get
import inflation.world.set

import inflation.EnumFloats
import inflation.world.HexLand
import kotlin.math.min

/**
 * How animals sharing a hex keep out of each other's way: when they are about, and where they can
 * shelter. Together with how much of a place each searches in a week (see [HexGroups.encounters]),
 * these set how often two groups in the same hex actually meet.
 */
object Niches {
    /** The parts of the day a kind is about in ([activity]). */
    enum class DayPart { DAWN, DAY, DUSK, NIGHT }

    /** A kind's share of its active hours in each part of the day ([Species.activity]); they sum to 1. */
    fun hours(dawn: Float, day: Float, dusk: Float, night: Float): EnumFloats<DayPart> {
        val h = EnumFloats<DayPart>(FloatArray(DayPart.entries.size))
        h[DayPart.DAWN] = dawn; h[DayPart.DAY] = day; h[DayPart.DUSK] = dusk; h[DayPart.NIGHT] = night
        return h
    }

    private val ALL_HOURS = hours(dawn = 0.25f, day = 0.25f, dusk = 0.25f, night = 0.25f)

    /** Share of its active hours kind [s] spends in each part of the day ([Species.activity]). */
    fun activity(s: Species): EnumFloats<DayPart> = s.activity ?: ALL_HOURS

    /**
     * How often a hunter [a] comes on game [b] by the hours they are both about, as a share of the most: half of the
     * meetings come whatever the hours, the other half as their hours overlap ([overlap]).
     * Kills and the fear of them go by it alike.
     */
    fun meets(a: Species, b: Species): Float = 0.5f + 0.5f * overlap(a, b)

    /** How much two kinds are about at the same hours, 0..1 (1 for two kinds about at all hours alike). */
    fun overlap(a: Species, b: Species): Float {
        val x = activity(a); val y = activity(b)
        var s = 0f
        for (t in DayPart.entries) s += min(x[t], y[t])
        return s
    }

    /** Kinds of shelter: crags and screes, caves and burrows, thickets and forest, trees to climb. */
    enum class Shelter { CRAG, DEN, THICKET, TREE, WATER }

    /** The shelters kind [s] uses. */
    fun shelters(s: Species): Set<Shelter> = s.shelters

    /**
     * How well kind [s] can shelter in place [p], 0..1: from the crags (ruggedness), the caves and
     * burrows of broken ground, the thickets and forest (cover), the trees (canopy), the reeds and water
 * it can take to, as it uses them.
     */
    fun shelter(s: Species, p: Place, land: HexLand): Float = shelter(s, p, land, groundShelter(s, p, land))

    /** [shelter], given [ground], the kind's [groundShelter] there: the plants' part is added as they stand now. */
    fun shelter(s: Species, p: Place, land: HexLand, ground: Float): Float {
        var best = ground
        for (u in s.shelterArray) best = maxOf(best, when (u) {
            Shelter.THICKET -> land.plants.cover(p)
            Shelter.TREE -> land.plants.canopy(p)
            else -> 0f
        })
        return best
    }

    /** [shelter], given [ground] and the [cover] and [trees] where it is (a patch of the place: [inflation.ecology.shelterIn]). */
    fun shelterAt(s: Species, ground: Float, cover: Float, trees: Float): Float {
        var best = ground
        for (u in s.shelterArray) best = maxOf(best, when (u) { Shelter.THICKET -> cover; Shelter.TREE -> trees; else -> 0f })
        return best
    }

    /** The part of [shelter] from the ground and the water, which stays as it is for the whole run: crags, dens and caves, reeds and water. */
    fun groundShelter(s: Species, p: Place, land: HexLand): Float {
        var best = 0f
        for (u in s.shelterArray) best = maxOf(best, when (u) {
            Shelter.CRAG -> land.cragShelter[p]
            // Dens: burrows in broken ground, and best of all caves.
            Shelter.DEN -> maxOf(land.denShelter[p], land.caves[p])
            // Reed beds, marsh and deep water: those that swim or wade take to it.
            Shelter.WATER -> min(1f, land.floodShare[p] + 0.5f * (land.drink.nearRiver[p] + land.drink.nearLake[p]))
            Shelter.THICKET, Shelter.TREE -> 0f
        })
        return best
    }

    /** The share of its kills kind [s] can haul up a tree at place [p], out of reach of thieves: the canopy there, for a kind that climbs ([Shelter.TREE]). */
    fun killCached(s: Species, p: Place, land: HexLand): Float = if (Shelter.TREE in s.shelters) land.plants.canopy(p) else 0f

    /** Kinds that crack bones and live on what others leave long after the meat is gone. */
    fun cracksBones(s: Species) = s.cracksBones
}
