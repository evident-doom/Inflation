package inflation.ecology

import inflation.compound
import inflation.world.Biome
import inflation.world.StepClock
import inflation.drawUnit
import inflation.Par
import inflation.Part
import inflation.enumTables
import inflation.Stream
import inflation.world.Place
import inflation.world.get
import inflation.world.set

import inflation.Kg
import inflation.KgKm2
import inflation.KgM2
import inflation.StockName
import inflation.min
import inflation.world.HexPlants
import inflation.wrapMonth
import inflation.world.Date
import inflation.world.HexLand
import inflation.world.HexWorld
import inflation.world.LifeForm
import inflation.world.Weather
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import java.util.concurrent.atomic.DoubleAdder
import inflation.Books
import inflation.Stocks
import kotlin.math.hypot

/**
 * A wild bird as a density field: when it breeds, how fast it grows and dies back, the months it is
 * here at all (migrants), and [domestication] by the same six criteria as the large animals (diet
 * breadth, growth, captive breeding, temperament, calm, hierarchy).
 */
class BirdKind(
    val name: String,
    val breedMonths: IntRange,
    /** Young raised a year per head; yearly share of the birds dying. */
    val growth: Float,
    val deaths: Float,
    /** Months present; null for residents. Outside them the birds are away. */
    val present: Set<Int>?,
    val domestication: FloatArray,
    /**
     * Share of the food that is insects (for most, what the chicks are raised on). Migrants that
     * live mostly on insects ([followsInsects]) come and go with the insect booms within their months.
     */
    val insectShare: Float = 0f,
    /** Share of the food that is soft fruit where there is any (made up with insects where there is none): thrushes, finches, tits. */
    val fruitShare: Float = 0f,
    /**
     * Share of the food that is seed picked off the ground where there is any ([HexFood.fallenSeed]): partridges, quail,
     * sandgrouse and doves. What they lack of it they make up with greens, not counted, so it does not change how fed they are.
     */
    val seedShare: Float = 0f,
    /**
     * Share of the food that is fallen mast where there is any ([HexFood.mast]): the jays, wood pigeons, nuthatches and tits of
     * the woods, which eat acorns, beech nuts and hazel nuts on the ground through autumn and winter. What they lack of it they make
     * up with other food, not counted, as with [seedShare].
     */
    val mastShare: Float = 0f,
) {
    val followsInsects get() = present != null && insectShare >= 0.3f
}

/**
 * The life in the soil and the small animals of each place (a hex, or its low or high ground), as in the 1 km
 * model's soil life and small fauna:
 *
 * - Soil: dead plant matter falls as litter and rots, faster in warm, moist soil, building organic
 *   matter that enriches the soil; soil animals live on the rotting. Carcasses rot too, half gone in
 *   about ten days in summer heat and far slower in the cold, and scavengers take what they find.
 * - Plant-eating insects (grasshoppers, caterpillars, beetles): boom in warm weeks on green plants,
 *   wait out cold and hot drought as eggs.
 * - Biting insects (mosquitoes, midges): breed in standing water when it is warm.
 * - Rodents and other small mammals: breed fast on seeds and herbs in good years, crash in drought,
 *   cold and deep snow.
 * - Reptiles and amphibians: active and breeding on insects in warm weeks, slow to turn over, torpid in cold
 *   winters and hot, dry summers.
 * - Pollinators: build up on flowers in spring, fewer where grazing is hard; how well the flowers
 *   were visited sets the summer and autumn fruit crop.
 * - Small game, as in the 1 km model's small game: hares on open grass, rock hyrax in broken
 *   country, six wild birds each on its own ground (quail and greylag geese come and go with the
 *   seasons), tortoises in warm scrub, and foxes and wildcats living on the rest.
 * - Vulture colonies on the most broken ground, or in the trees where there are no cliffs, one to a block of [VULTURE_SPACING_KM],
 *   soaring up to [VULTURE_RANGE_KM] for carcasses, nearest first.
 * - Golden eagles nesting on crags, as a share of each place's ground they hunt over (0..1): they
 *   fly over any ground, take hyrax, hares and rock birds, and the young of the smaller hoofed
 *   animals in the open; they thrive where the crags and the game are, and dwindle where food fails.
 * - Fire kills what cannot flee. Every month each kind spreads a little to the places around.
 */
class HexSmallLife(private val hw: HexWorld, internal val land: HexLand, @Transient private val clock: StepClock) {
    /** Days the step covers ([StepClock]). */
    internal val days get() = clock.days
    /** The step's ticks ([StepClock.ticks]). */
    internal val ticks get() = clock.ticks
    /** Days a tick ([StepClock.tickDays]): what the rates reckoned a tick are reckoned over. */
    internal val tickDays get() = clock.tickDays
    /** A share [perTick] taken or lost each tick (a week's), over the step's ticks: 1 - (1 - p)^ticks; itself at one tick a step. */
    internal fun overTicks(perTick: Float) = clock.share(perTick)
    internal val tuning get() = land.tuning
    val n = land.n
    /** Soil: litter and organic matter, kg/m²; carrion, kg/m²; soil animals, g/m². */
    val litter = FloatArray(n) { p -> 0.5f * (land.plants.herb[p] + 0.2f * land.plants.shrub[p] + 0.04f * land.plants.tree[p]) + 0.3f }
    val organicMatter = FloatArray(n) { p -> 4f * min(1f, land.plants.biomass(Place(p)) / 5f) }
    val carrion = FloatArray(n)
    /**
     * Carrion the groups found as it lay through the step, kg/m², held for them till they forage at its end ([stepSoil], in
     * closed form over the step's days): they come on the carrion that lies at any time in it, not only on what lies at the
     * step's end (Olli 2026-11-11, "carrion per tick": at 60 days leopard packs found 60% less, pass728). Empty between steps.
     */
    @Transient val groupCarrion = FloatArray(n)
    /**
     * How fast the groups that searched each place in the last step came on its carrion, a day: the share of the place each
     * searched a day, times how well it finds carrion ([CARRION_FOUND], [inflation.ecology.offerFoods]), summed. The step's
     * carrion is shared between them and the rot at these rates ([stepSoil]).
     */
    val groupCarrionRate = FloatArray(n)
    /** Of [groupCarrion] and [groupCarrionRate], as the step's groups set out to forage: each finder takes its rate's share of what was found. */
    @Transient val groupCarrionFound = FloatArray(n); @Transient val groupCarrionRateLast = FloatArray(n)
    /**
     * Carrion the residents found as it lay through the last span, kg/m², held for them till they feed next ([stepSoil]):
     * like [groupCarrion], so over a long step they come on what lies at any time in it, not only on what is left at its end.
     * What they leave of it goes back on the ground as they feed ([HexFauna.feedKinds]).
     */
    val residentCarrion = FloatArray(n)
    /**
     * Trace (census "carrion flow"): kg/m² of carrion by [CarrionFlow] at each place this year, read and cleared at the
     * census. Counts only.
     */
    @Transient val carrionFlow = Array(CarrionFlow.entries.size) { DoubleArray(n) }
    fun flow(f: CarrionFlow, p: Place, kgM2: Float) { carrionFlow[f.ordinal][p.i] += kgM2.toDouble() }
    /** How fast the residents of each place come on its carrion, a day, as they last fed there: summed over the kinds that eat it ([stepSoil]). */
    @Transient val residentCarrionRate = FloatArray(n)
    /**
     * Over a step of several ticks, the carrion the vultures found as it lay through the step, kg/m²: eaten at its end by the
     * colonies whose range holds the place ([stepVultures]), each by its rate's share, what they leave going back on the ground.
     */
    @Transient val vultureCarrion = FloatArray(n)
    /** How fast the vultures come on each place's carrion, a day: summed over the colonies that range over it, as they last fed ([stepVultures]). */
    @Transient val vultureCarrionRate = FloatArray(n)
    /** Each vulture colony's rate at the carrion in its range, a day, for the next step ([stepVultures]); none over a weekly step. */
    @Transient internal var vultureColonyRates = FloatArray(0)
    /** Each place's carrion rot rate this step, a day ([stepSoil]): what the vultures found and left has rotted by as it lay. */
    @Transient val carrionRotRate = FloatArray(n)
    /** Where dead matter went, for the viewer (see [PlaceRecord]); set with [HexFauna.record]. */
    @Transient var record: PlaceRecord? = null
    /**
     * How dry the litter lies this step, 0..1: the share of its hours it is dry enough to burn, as the step's rain wets it
     * ([Air.wet], the rule for clothes out in the weather: surface litter dries in hours to days); 0 under lying snow.
     * Read by people's fuel ([dryLitter]).
     */
    val litterDry = FloatArray(n) { 1f }
    /**
     * The fallen dead wood left within a fetch of the camps in each place, as a share of what lies there untouched (1): the
     * bands' hearths burn it down ([fetchFuel]) and the trees' and scrub's shedding brings it back, at [DEAD_WOOD_ROT] a year
     * of what is missing (the untouched level is where the shedding, [WOOD_FALL], meets the rot). It scales the trees' and
     * scrub's part of the hearth's cover ([fuelCover]). docs/design/dead-wood.md.
     */
    val ringWood = FloatArray(n) { 1f }
    /** The bands (by their share of the week there) that fetched firewood in each place this week, and last week's ([fetchFuel]): how wide an area they share. */
    @Transient internal val ringBands = FloatArray(n)
    @Transient internal val ringBandsLast = FloatArray(n)
    /** Bones left when the meat is gone, kg/m²: slow to weather, food for bone-crackers. */
    val bones = FloatArray(n)
    /**
     * Soil animals (earthworms, beetles, millipedes, spiders, larvae in the litter), kg/km²: they live on
     * the rotting litter, a few in a hundred of what rots becoming their flesh, and turn over about once a
     * year, so they hold some 20 g/m² for each kg/m² rotting a year. Ground feeders reach the share of them
     * at the surface and in the litter ([SOIL_REACH]) while the soil is moist and not frozen; rooters dig
     * them out.
     */
    val soilAnimals = FloatArray(n) { p -> SOIL_YIELD / SOIL_DEATHS * 1e6f * (land.plants.herb[p] + 0.2f * land.plants.shrub[p] + 0.04f * land.plants.tree[p]) }
    /** Small animals, kg/km². */
    val insects = FloatArray(n) { p -> 300f * min(1f, land.plants.herb[p] / 0.4f) }
    /** Plant-eating insects waiting out the cold or the drought as eggs, larvae and pupae, kg/km² (as the active insects they will become). */
    val dormantInsects = FloatArray(n)
    val biting = FloatArray(n)
    /** Biting insects waiting as eggs and larvae in the mud and water, kg/km² (as the adults they will become). */
    val dormantBiting = FloatArray(n)
    val rodents = FloatArray(n) { p -> 150f * min(1f, land.plants.herb[p] / 0.4f) }
    /**
     * The root diggers, kg/km², one label for the slot: blind mole-rats, crested porcupines, and the digging of ground
     * squirrels and water voles, living on the bulbs, roots and tubers they dig ([stepDiggers]).
     */
    val diggers = FloatArray(n) { p -> 50f * min(1f, land.plants.herb[p] / 0.4f) }
    val herps = FloatArray(n) { p -> 20f * min(1f, land.plants.herb[p] / 0.4f) }
    val pollinators = FloatArray(n) { p -> 10f * min(1f, land.plants.herb[p] / 0.4f) }
    /** Pollinators waiting out the cold and the flowerless months as eggs, larvae and pupae, kg/km² (as the active ones they will become). */
    val dormantPollinators = FloatArray(n)
    /** How well this year's flowers were pollinated, 0..1: sets the fruit crop. */
    val pollination = FloatArray(n) { 0.6f }
    /** Small game, kg/km². */
    val hares = FloatArray(n)
    val hyrax = FloatArray(n)
    val tortoises = FloatArray(n)
    /**
     * The small carnivores, kg/km², one label for the slot: red foxes, wildcats, martens, mongooses and genets, on rodents,
     * hares, birds, insects and carrion, and the newborn of the hoofed animals ([HexFauna.foxesOnYoung]).
     */
    val foxes = FloatArray(n)
    /** Owls, kestrels, buzzards and kites hunting rodents, kg/km². */
    val owls = FloatArray(n)
    /** Desert locusts, kg/km²: swarms that rise in the desert after a wet spring, strip the green and move on. */
    val locusts = FloatArray(n)
    /** Each kind of [BIRDS], and all together, kg/km². */
    val bird = Array(BIRDS.size) { FloatArray(n) }
    val birds = FloatArray(n)
    /**
     * Eagles hunting over each place, 0..1 (at most one place's ground hunted over in full, [stepEagles]): any place can
     * hold them, the eagles standing for the family (the steppe, imperial, spotted and white-tailed eagles nesting in trees
     * or on the ground beside the golden of the crags), their food alone holding them (eagleab1128). A new world starts
     * them where the crags are, as many as the crags allow, and they spread from there.
     */
    val eagles = land.overGround { min(1f, 2f * it) }
    /**
     * Rock for the small life of broken ground, the mean over each place's ground (see
     * [HexLand.overGround]): hyrax and rock doves, chukar, and the cracks and screes reptiles and
     * small mammals hide in.
     */
    @Transient private val rockKopje = land.overGround { it.pow(1.5f) }
    @Transient private val rockChukar = land.overGround { min(1f, it / 0.5f) }
    @Transient internal val rockHides = land.overGround { 1f / (1f + min(1f, it)) }
    /** Vulture colonies: nest place, the birds, and the places within reach, nearest first. */
    val vulturePlace = ArrayList<Int>()
    val vultures = ArrayList<Float>()
    internal val vultureReach = ArrayList<IntArray>()
    /** Scratch: litter the runoff washed off each place this week, kg; organic matter floods laid on each, kg/m² (see [HexHydrology.carrySilt]). */
    @Transient internal val washedKg = FloatArray(n)
    @Transient val laidKgM2 = FloatArray(n)
    /** Dung dropped this week by the animals, kg/m²: it goes to the litter. */
    val dung = FloatArray(n)
    /** Small animals that died this week in each place, kg/km²: they go to the litter. */
    internal val smallDead = FloatArray(n)
    /** Migrant birds away beyond the map, kg, per kind; and how much ground each kind finds when it comes back. */
    private val away = DoubleArray(BIRDS.size)
    internal val returning = DoubleArray(BIRDS.size)
    /** Migrants that live on insects, back on the map but not yet settled, kg per kind: they settle where the insects boom. */
    private val waiting = DoubleArray(BIRDS.size)
    /** Migrant birds leaving this week from each place, kg (summed in place order after the parallel loop, so the sum is the same on any number of cores). */
    internal val leaving = Array(BIRDS.size) { FloatArray(n) }
    private var lastMonth = -1
    internal val years get() = clock.years
    /**
     * For the books (see [Books]), this step, kg; null when they are not kept: what the small animals grew (born and
     * grown, from what they ate or from their rates), ate, and dropped as dung and frass.
     */
    @Transient private var grewBook: DoubleAdder? = null
    @Transient internal var ateBook: DoubleAdder? = null
    @Transient private var droppedBook: DoubleAdder? = null
    /** And in the soil: what rotted away to the air, what came in from the plants and the residents' carcasses, and the soil animals' leaks. */
    @Transient internal var rotBook: DoubleAdder? = null
    @Transient internal var litterfallBook: DoubleAdder? = null
    @Transient internal var carcassBook: DoubleAdder? = null
    @Transient internal var soilGrewLeak: DoubleAdder? = null
    @Transient internal var soilDiedLeak: DoubleAdder? = null
    internal fun grew(p: Place, kgKm2: Float) { grewBook?.add(kgKm2 * land.areaKm2[p].toDouble()) }
    internal fun ate(p: Place, kgKm2: Float) { ateBook?.add(-kgKm2 * land.areaKm2[p].toDouble()) }
    internal fun dropped(p: Place, kgM2: Float) { droppedBook?.add(kgM2 * land.areaM2[p].toDouble()) }
    internal fun ateM2(p: Place, kgM2: Float) { ateBook?.add(-kgM2 * land.areaM2[p].toDouble()) }
    @Transient internal var crowdLeak: DoubleAdder? = null
    /** Share of place [p] that is wetland, where biting insects breed: its sodden ground as it is now ([inflation.world.HexCountry.wetland]). */
    fun wetland(p: Place) = land.country.wetland(p)
    /** Marsh, bog and floodplain, where ducks and geese feed. */
    private fun waterfowl(p: Place) = min(1f, wetland(p) + land.floodShare[p])
    /** The year's mean temperature and rain at each place. */
    @Transient private val meanTemp = FloatArray(n) { p -> (0 until 12).map { hw.placeTemp(Place(p), it) }.average().toFloat() }
    @Transient internal val annualRain = FloatArray(n) { p -> (0 until 12).sumOf { hw.precip[it][hw.placeHex[p]].toDouble() }.toFloat() }
    /**
     * The rain and snow of the last months at each place, mm a day, smoothed over [RAIN_MEMORY_DAYS]: how wet the year has been, against
     * the place's usual ([yearGood]). 0 until the first step, taken as the usual.
     */
    internal val rainSeen = FloatArray(n)
    /**
     * How good the year is for the small animals at [p]: the rain of the last months against the place's usual, held to a quarter
     * and four times it, to the power [inflation.Tuning.yearEffect] (1 at the usual, more in a wet year, less in a dry one). It
     * multiplies the animals' breeding and the room their food and ground give them (with breeding alone they stood at the room
     * every year, yearq1218), so they boom and crash with the years and most where the rain swings most (the dry
     * country, [Weather]). Where nothing falls on average it is 1.
     */
    internal fun yearGood(p: Place): Float {
        val usual = annualRain[p] / 360f
        val seen = rainSeen[p]
        if (!(usual > 0f) || !(seen > 0f)) return 1f
        return (seen / usual).coerceIn(0.25f, 4f).pow(tuning.yearEffect)
    }
    /**
     * The warmth, °C, at which the plant-eating insects of each place start to grow: about 10 °C,
     * lower where summers are cool and the insects are adapted to them.
     */
    @Transient internal val insectFrom = FloatArray(n) { p -> ((0 until 12).maxOf { hw.placeTemp(Place(p), it) } - 12f).coerceIn(INSECT_FROM_MIN_C, INSECT_FROM_C) }

    init {
        for (p in land.places) {
            if (land.plants.biomass(p) <= 0f) continue
            hares[p] = 0.5f * hareCapacity(p); hyrax[p] = 0.5f * hyraxCapacity(p)
            for (k in bird.indices) bird[k][p] = 0.5f * birdCapacity(k, p)
            birds[p] = bird.sumOf { it[p].toDouble() }.toFloat()
            tortoises[p] = 0.5f * tortoiseCapacity(p); foxes[p] = 0.3f
            dormantBiting[p] = 50f * waterfowl(p)
        }
        placeColonies()
    }

    /**
     * Places the vulture colonies: the most broken ground with plants in each block, if broken enough for cliffs; else the
     * most wooded place, if it has trees enough to nest in ([nestSite]). A colony at a place that had one keeps its birds,
     * a new one starts with [VULTURE_START]: so a world saved before a change to where they nest takes it up when loaded
     * ([HexSnapshot.load]).
     */
    internal fun placeColonies() {
        val had = HashMap<Int, Float>()
        for (k in vulturePlace.indices) had[vulturePlace[k]] = vultures[k]
        vulturePlace.clear(); vultures.clear(); vultureReach.clear()
        val hex = hw.hex
        val blocks = HashMap<Long, Int>()
        for (p in land.places) {
            if (land.plants.biomass(p) <= 0f || nestSite(p) <= 0f) continue
            val (x, y) = hex.centreKm(hw.placeHex[p])
            val key = (x / VULTURE_SPACING_KM).toLong() * 100000 + (y / VULTURE_SPACING_KM).toLong()
            val best = blocks[key]
            if (best == null || nestSite(p) > nestSite(Place(best))) blocks[key] = p.i
        }
        for (c in blocks.values.sorted()) {
            val (cx, cy) = hex.centreKm(hw.placeHex[c])
            fun dist(q: Place): Double { val (x, y) = hex.centreKm(hw.placeHex[q]); return hypot(x - cx, y - cy) }
            val near = (0 until n).filter { dist(Place(it)) <= VULTURE_RANGE_KM }.sortedBy { dist(Place(it)) }
            vulturePlace += c; vultures += had[c] ?: VULTURE_START; vultureReach += near.toIntArray()
        }
    }
    /**
     * How well place [p] suits a vulture colony, 0 for not at all: cliffs first (broken ground over 0.5, griffons and the
     * lammergeier), above any trees; else trees to nest in (a share of wooded country from [VULTURE_TREES], the black,
     * lappet-faced and white-backed vultures, which build in the crowns of single trees and open woods; from memory). By
     * the land's kinds of country, not the trees standing now, so a loaded world places them as the one that ran on.
     * (Cliffs alone left
     * the plains and woods without vultures, and rot took 53% of the carrion, sr1224.)
     */
    private fun nestSite(p: Place): Float {
        if (land.ruggedness[p] > 0.5f) return 1f + land.ruggedness[p]
        val treed = WOODED.sumOf { hw.biome[it.ordinal][hw.placeHex[p]].toDouble() }.toFloat()
        return if (treed >= VULTURE_TREES) treed else 0f
    }
    internal fun open(p: Place) = 1f - min(1f, land.plants.canopy(p) + 0.5f * min(1f, land.plants.shrub[p] / 1.5f))
    /**
     * The hares a place holds, kg/km²: up to [HARE_MOST] on open ground with herbs, half that at [HARE_HERB_HALF] of them.
     * Brown hares run 3-60 a km² on European farmland, 4-48 in Germany and Poland, 20-50 in autumn in protected ground in
     * northern Italy and 0-5 where hunted (BMC Ecol. 2019, doi:10.1186/s12898-019-0247-7; PMC3536980; Eur. J. Wildl. Res.
     * 2020, doi:10.1007/s10344-020-01405-x), some 3.5 kg each (from memory). A hare eats about a seventh of its weight a day: even 100 kg/km² of them take some 0.015 g/m² of herbs a day,
     * nothing against the standing herbs, so what holds them is open ground with herbs to graze, not how much stands; the half
     * point is where the herbs thin to the patchy cover of dry steppe. (Half at 0.3 kg/m² and 40 kg/km² at most, it held them
     * to 2-4 kg/km² on open land, about one hare a km², with 25-45 g/m² of herbs standing.)
     */
    internal fun hareCapacity(p: Place) = HARE_MOST * land.plants.herb[p] / (land.plants.herb[p] + HARE_HERB_HALF) * open(p)
    internal fun hyraxCapacity(p: Place) = 80f * rockKopje[p] * min(1f, land.plants.shrub[p] / 0.5f + 0.2f)
    internal fun birdCapacity(k: Int, p: Place): Float {
        val grass = land.plants.herb[p] / (land.plants.herb[p] + 0.2f)
        val shrubby = min(1f, land.plants.shrub[p])
        val dry = (1f - annualRain[p] / 500f).coerceIn(0f, 1f)
        return when (BIRDS[k]) {
            // Ground birds, resident, as the four they stand for: the chukar of the rocks and scrub, quail and sandgrouse of the open
            // ground and the dry country, the rock dove of the cliffs, each by its habitat; their capacities added (the quail's halved:
            // it was here half the year, and with it all year the guild stood at 1.3-1.4 times the four, guilds1218).
            GROUND_BIRDS -> 6f * rockChukar[p] * (0.3f + 0.7f * open(p)) * (0.3f + 0.7f * shrubby) * grass +
                2.5f * open(p) * grass + 3f * open(p) * dry + 4f * rockKopje[p] * (0.3f + 0.7f * grass)
            // Waterbirds, the winter flocks of the marshes and fields: mallard, greylag goose, crane and stork, by the wet ground and
            // the open grass they feed on, added.
            WATERBIRDS -> 6f * waterfowl(p) * (0.5f + 0.5f * grass) + 10f * waterfowl(p) * grass +
                8f * waterfowl(p) * (0.5f + 0.5f * grass) + 1f * open(p) * grass + 3f * waterfowl(p) + 2f * open(p) * grass
            // Rich woodland and scrub hold some 40-120 breeding pairs per 10 ha (Bialowieza, Tomialojc &
            // Wesolowski, J. Ornithol. 2004, doi:10.1007/s10336-003-0017-2); at some 20-25 g a bird, up to
            // about 40 kg/km2. Open grass holds a tenth of that (larks, pipits).
            SONGBIRDS -> 40f * (0.1f + 0.9f * (1f - open(p)))
            else -> 0f
        }
    }
    fun tortoiseCapacity(p: Place): Float {
        val warm = ((meanTemp[p] - 12f) / 8f).coerceIn(0f, 1f)
        return TORTOISE_MOST * warm * min(1f, (land.plants.shrub[p] + land.plants.herb[p]) / 0.8f)
    }

    fun step(weather: Weather, carcassKg: FloatArray) {
        val month = weather.date.month
        val books = land.books
        grewBook = books?.adder(Books.Stuff.MATTER, "small animals grew"); ateBook = books?.adder(Books.Stuff.MATTER, "eaten")
        droppedBook = books?.adder(Books.Stuff.MATTER, "dung and frass")
        rotBook = books?.adder(Books.Stuff.MATTER, "rot, to the air"); litterfallBook = books?.adder(Books.Stuff.MATTER, "litterfall (from the plants)")
        carcassBook = books?.adder(Books.Stuff.MATTER, "carcasses (from the residents)")
        soilGrewLeak = books?.leakAdder(Books.Stuff.MATTER, "soil animals grow from rot already gone to humus and air")
        soilDiedLeak = books?.leakAdder(Books.Stuff.MATTER, "soil animals die without a body")
        crowdLeak = books?.leakAdder(Books.Stuff.MATTER, "rodents crowded out without a body")
        // Migrant birds: those leaving this week go beyond the map; those coming back spread over the
        // ground that draws them, as many as survived the winter away.
        for (k in BIRDS.indices) {
            val b = BIRDS[k]
            val pr = b.present ?: continue
            returning[k] = 0.0
            if (lastMonth >= 0 && month in pr && lastMonth !in pr) {
                var cap = 0.0
                for (p in land.places) cap += (birdCapacity(k, p) * land.areaKm2[p]).toDouble()
                // Kinds that breed far away (winter visitors such as geese, passage migrants) come from a
                // flyway's whole population, held by its breeding grounds, not by the few that wintered here:
                // as many come as the ground draws. Those that breed here come back as many as lived.
                val awayMonths = generateSequence(wrapMonth(month - 1)) { wrapMonth(it - 1) }.takeWhile { it !in pr }.toSet()
                val bredAway = b.breedMonths.any { it in awayMonths }
                val back = if (bredAway) cap else away[k] * MIGRANT_SURVIVAL
                books?.flow(Books.Stuff.MATTER, "migrant birds beyond the map", back - away[k])
                // (Those that live on insects wait to settle where the insects boom, below.)
                if (b.followsInsects) waiting[k] += back else returning[k] = if (cap > 0.0) back / cap else 0.0
                away[k] = 0.0
            }
            if (b.followsInsects) {
                if (month !in pr) { away[k] += waiting[k]; waiting[k] = 0.0 }
                else if (waiting[k] > 0.0) {
                    // Half of those waiting settle each week, over the ground that draws them, as the
                    // insects there are booming; the rest pass on and look again.
                    var draw = 0.0
                    for (p in land.places) draw += (birdCapacity(k, p) * boom(p) * land.areaKm2[p]).toDouble()
                    if (draw > 0.0) { val settle = if (clock.ticks == 1) SETTLE else compound(SETTLE, clock.ticks.toDouble())
                        returning[k] = settle * waiting[k] / draw; waiting[k] *= 1.0 - settle }
                    books?.flow(Books.Stuff.MATTER, "migrant birds beyond the map", -waiting[k] * b.deaths * years)
                    waiting[k] *= 1.0 - b.deaths * years
                }
            }
        }
        val rainStep = 1f - exp(-days.toFloat() / RAIN_MEMORY_DAYS)
        val woodBack = 1f - exp(-DEAD_WOOD_ROT * days.toFloat() / 365f)
        Par.forEachPlace("small life: step", n) { p ->
            val t = weather.temperature[p]
            // (The year's rain so far, [yearGood]: from the usual at the first step.)
            rainSeen[p] = if (rainSeen[p] > 0f) rainSeen[p] + (weather.precipitation[p] / days - rainSeen[p]) * rainStep else annualRain[p] / 360f
            val soilWater = land.hydro.soil[p]
            litterDry[p] = if (weather.snowpack[p] > BodyHeat.SNOW_LIES_MM) 0f else 1f - Air.wet(weather.rain(p.i), days)
            ringWood[p] += (1f - ringWood[p]) * woodBack
            ringBandsLast[p] = ringBands[p]; ringBands[p] = 0f
            stepSoil(p, t, soilWater, carcassKg)
            val food = land.plants.herb[p] + 0.3f * land.plants.shrub[p]
            val snow = weather.snowpack[p]
            val active = stepInsects(p, t)
            stepBiting(p, active, soilWater, weather)
            stepRodents(p, t, food, snow)
            stepDiggers(p)
            stepHerps(p, t, soilWater)
            val b = land.fire.stepBurning[p]
            burnSmallLife(p, b)
            rodentRoom[p] *= 1f - RODENTS_BURNT * b
            // (By the place's own seasons: [inflation.world.HexLand.localMonth].)
            val local = land.localMonth(p, month)
            stepPollinators(p, local, active)
            stepGame(p, t, local, b)
        }
        // What the runoff washed off goes down the rivers; floods lay part of it on the floodplains with their silt.
        land.hydro.carrySilt(washedKg, laidKgM2)
        for (p in land.places) if (laidKgM2[p] > 0f) organicMatter[p] += laidKgM2[p]
        if (books != null) {
            var off = 0.0; for (p in land.places) off += washedKg[p] - laidKgM2[p] * land.areaM2[p].toDouble()
            books.flow(Books.Stuff.MATTER, "litter washed to the sea and closed lakes", -off)
        }
        stepLocusts(weather)
        for (k in BIRDS.indices) {
            val l = leaving[k]; var sum = 0.0; for (p in l.indices) if (l[p] != 0f) { sum += l[p]; l[p] = 0f }
            // (Insect-eaters leaving a place where the insects failed, within their months, look for another.)
            if (BIRDS[k].followsInsects && month in BIRDS[k].present!!) waiting[k] += sum else away[k] += sum
        }
        lastMonth = month
        stepVultures(weather)
        // A little every week, not all at once each month: a monthly lump would show as a pulse at the
        // start of each month where the spreaders arrived and then died back over the weeks.
        spreadToNeighbours()
    }

    /**
     * The plant food stocks the rodents eat from besides the herbs: the fallen mast, the ripe grass seed and the roots and
     * bulbs ([HexFood]): set by [HexFauna], which holds them.
     */
    @Transient var food: HexFood? = null

    /** The rate in the breeding months that gives [perYear] young a head a year when they last [months] months. */
    internal fun inSeason(perYear: Float, months: Int) = perYear * 12f / months

    /**
     * Logistic growth with deaths, kg/km²: what dies (and what crowding beyond [k] takes back) goes to
     * the dead; a kind that [grazes] grows only by the plants it eats, at [SMALL_EFFICIENCY]. [counted]
     * false for an index that is not kg. Growth is at [r] a year in season, deaths at [d] a year, toward
     * [k], in place [p]. An empty place stays empty until animals spread in from around it.
     */
    internal fun logistic(p: Place, x: Float, r: Float, d: Float, k: Float, grazes: Boolean = false, counted: Boolean = true,
        grown: FloatArray? = null, died: FloatArray? = null, crowdedTo: FloatArray? = null, born: Nest? = null): Float {
        val kk = max(k, 0.01f)
        val dead = min(x, x * d * years * if (x > kk) 2f else 1f)
        var change = x * r * years * (1f - x / kk)
        if (change > 0f && grazes) {
            val taken = land.plants.consume(p, LifeForm.HERB, KgKm2(change / SMALL_EFFICIENCY).perM2)
            change = (taken * SMALL_EFFICIENCY).perKm2.v
            ateM2(p, taken.v)
        }
        if (counted && change > 0f) grew(p, change)
        val crowded = if (change < 0f) min(x - dead, -change) else 0f
        if (counted) smallDead[p] += dead + crowded
        if (grown != null) grown[p] += max(0f, change)
        if (died != null) died[p] += dead
        if (crowdedTo != null) crowdedTo[p] += crowded
        if (born != null) newborn[born][p] += max(0f, change)
        return max(0f, x - dead + max(0f, change) - crowded)
    }

    /** [x] held to [most], what is beyond it dying. */
    internal fun capped(p: Place, x: Float, most: Float): Float {
        if (x > most) { smallDead[p] += x - most; return most }
        return max(0f, x)
    }

    /**
     * The young of the small vertebrates still in the nest or hiding where they were born, kg/km², of
     * rodents, hares, hyrax, birds, and reptiles and amphibians ([Nest]): what this week's
     * births add, held [Nest.days] days, never more than the kind's stock. They cannot run, fly or
     * hide, so any hunter that finds them can take them; see [reach].
     */
    val young = Array(Nest.entries.size) { FloatArray(n) }
    /** Births of the kinds bred by [logistic] this week, for [nest]. */
    internal val newborn = Array(Nest.entries.size) { FloatArray(n) }

    /**
     * Each kind of [BIRDS] since cleared, kg/km² (for checks): 0 grown, 1 died (more when short of
     * insects), 2 died of crowding, 3 left (migrants, and insect-eaters leaving a failed place), 4 came
     * back, 5 burnt; 6 days fed (weighted by how well), 7 days out eating insects.
     */
    val birdLedger = Array(BIRDS.size) { enumTables<BirdLedger>(n) }
    fun birdCapacityAt(k: Int, p: Place) = birdCapacity(k, p)
    /**
     * [eggs] kg/m² of the birds' eggs at [p] taken ([HexFood.takeFinds]): the young they would have raised, [EGG_YOUNG] kg
     * a kg, come off the birds there, each kind in its share of them. Egg gathering at the colonies and nesting grounds
     * emptied them where it went on year after year.
     */
    fun eggsTaken(p: Place, eggs: KgM2) {
        val all = birds[p]; if (all <= 0f || eggs.v <= 0f) return
        val lost = min(all, eggs.v * 1e6f * EGG_YOUNG)
        for (k in bird.indices) bird[k][p] = max(0f, bird[k][p] - lost * bird[k][p] / all)
        birds[p] = bird.sumOf { it[p].toDouble() }.toFloat()
        land.books?.leak(Books.Stuff.MATTER, "the birds' young, for the eggs taken", -((all - birds[p]) / 1e6f * land.areaM2[p]).toDouble())
    }
    /** Grubs dug since cleared, kg/km² (for checks). */
    val grubsDug = FloatArray(n)

    /**
     * What happened to the reptiles and amphibians of each place since the ledger was last cleared,
     * kg/km² (for checks): 0 born, 1 died out, 2 died of hunger, 3 died lying up, 4 taken by hunters,
     * 5 insects they ate, 6 insects they needed, 7 insects the birds ate. (Hunters at the same place
     * in parallel may undercount 4 a little.)
     */
    val herpLedger = enumTables<HerpLedger>(n)
    /**
     * Reptiles and amphibians taken by hunters since the ledger was cleared, kg/km², by who took
     * them: the resident kind of that index, or (at [Taker.GROUPS]) the
     * people.
     */
    val herpTakenBy = Array(Taker.KINDS_AND_GROUPS) { FloatArray(n) }
    /**
     * The same for tortoises (for checks), kg/km² unless said: 0 grown, 1 died, 2 died of crowding, 3 taken by
     * hunters, 4 burnt; 5 days out in the breeding months, 6 days out; and taken by who, as [herpTakenBy].
     */
    val tortLedger = enumTables<TortLedger>(n)
    val tortTakenBy = Array(Taker.KINDS_AND_GROUPS) { FloatArray(n) }
    /**
     * Rodents, hares, hyrax and birds (0..3) taken since cleared, kg/km², by who took them: as [herpTakenBy],
     * and foxes and wildcats ([Taker.FOXES]), eagles ([Taker.EAGLES]), owls ([Taker.OWLS]). For checks.
     */
    val preyTakenBy = Array(Prey.entries.size) { Array(Taker.ALL) { FloatArray(n) } }
    @delegate:Transient internal val huntedAll by lazy { (listOf(rodents, hares, hyrax, locusts, herps, tortoises, insects, pollinators) + bird).toTypedArray() }
    @delegate:Transient internal val foxPrey by lazy { (listOf(rodents, hares, locusts, insects, pollinators) + bird).toTypedArray() }
    /** What reptiles, amphibians and insect-eating birds eat: the insects that are out. */
    @delegate:Transient internal val insectFood by lazy { arrayOf(insects, pollinators, locusts, biting, soilAnimals) }
    /** How much of the soil animals ground feeders reach this week, by place (see [soilAnimals]). */
    internal val soilReach = FloatArray(n)
    internal val insectEase = ThreadLocal.withInitial { floatArrayOf(1f, 1f, 1f, 1f, 0f) }
    /** [harassment] this week, worked out once a step for all who ask. */
    internal val harass = FloatArray(n)
    @delegate:Transient internal val eaglePrey by lazy { arrayOf(hyrax, hares, bird[GROUND_BIRDS_AT]) }

    /** The pools of dead matter on the ground: what dies, drops or falls anywhere in the model comes to them through [deposit]. */
    enum class DeadPool { CARRION, LITTER, DUNG }
    /** Lays [kgM2] of dead matter into [pool] at place [p]. */
    fun deposit(pool: DeadPool, p: Place, kgM2: KgM2) {
        GroundCheck.place(p, 1)
        when (pool) { DeadPool.CARRION -> { carrion[p] += kgM2.v; flow(CarrionFlow.DIRECT_IN, p, kgM2.v) }; DeadPool.LITTER -> litter[p] += kgM2.v; DeadPool.DUNG -> dung[p] += kgM2.v }
    }
    /** Lays [kg] of the buried dead into the ground at place [p]: they rot into the soil's organic matter, out of the scavengers' reach. */
    fun bury(p: Place, kg: Kg) { organicMatter[p] += land.spread(p, kg).v }
    /** Lays [kg] of dead matter into [pool] at place [p], spread over the place. */
    fun deposit(pool: DeadPool, p: Place, kg: Kg) = deposit(pool, p, land.spread(p, kg))

    /** Totals over the land, tonnes, and vultures in all colonies. */
    fun summary(): String {
        fun t(a: FloatArray) = a.indices.sumOf { (a[it] * land.areaKm2[it]).toDouble() } / 1000
        return "rodents %.0f t, hares %.0f t, hyrax %.0f t, birds %.0f t (%s), tortoises %.0f t, foxes %.0f t, owls %.0f t, eagles %.0f pairs, %d vulture colonies %.0f birds".format(
            t(rodents), t(hares), t(hyrax), t(birds), bird.indices.joinToString(", ") { "%s %.0f".format(BIRDS[it].name, t(bird[it])) },
            t(tortoises), t(foxes), t(owls), eagles.indices.sumOf { (eagles[it] * land.areaKm2[it]).toDouble() } / EAGLE_KM2, vultures.size, vultures.sum())
    }

    /** Names the soil's and the small animals' stocks. */
    internal fun listStocks(stocks: Stocks) {
        fun perM2(name: StockName, a: FloatArray) = stocks.perM2(name, a, land.areaM2)
        fun perKm2(name: StockName, a: FloatArray) = stocks.perKm2(name, a, land.areaKm2)
        perM2(StockName.LITTER, litter); perM2(StockName.SOIL_ORGANIC_MATTER, organicMatter); perM2(StockName.CARRION, carrion); perM2(StockName.CARRION_FOUND_BY_GROUPS, groupCarrion); perM2(StockName.CARRION_FOUND_BY_RESIDENTS, residentCarrion); perM2(StockName.CARRION_FOUND_BY_VULTURES, vultureCarrion); perM2(StockName.BONES, bones); perM2(StockName.DUNG, dung)
        perKm2(StockName.SMALL_DEAD, smallDead); perKm2(StockName.SOIL_ANIMALS, soilAnimals)
        // (The small animals on the land, as against those in the soil and the migrants away.)
        stocks.within(StockName.SMALL_ANIMALS) {
            perKm2(StockName.INSECTS, insects); perKm2(StockName.INSECTS_WAITING, dormantInsects)
            perKm2(StockName.BITING_INSECTS, biting); perKm2(StockName.BITING_INSECTS_WAITING, dormantBiting); perKm2(StockName.RODENTS, rodents); perKm2(StockName.ROOT_DIGGERS, diggers); perKm2(StockName.REPTILES_AND_AMPHIBIANS, herps)
            perKm2(StockName.POLLINATORS, pollinators); perKm2(StockName.POLLINATORS_WAITING, dormantPollinators); perKm2(StockName.HARES, hares); perKm2(StockName.HYRAX, hyrax)
            perKm2(StockName.TORTOISES, tortoises); perKm2(StockName.FOXES, foxes); perKm2(StockName.OWLS, owls); perKm2(StockName.LOCUSTS, locusts)
            for (k in BIRDS.indices) stocks.perKm2(BIRDS[k].name, bird[k], land.areaKm2)
        }
        stocks.add(Books.Stuff.MATTER, StockName.MIGRANT_BIRDS_AWAY, away, waiting) { away.sum() + waiting.sum() }
    }

    @delegate:Transient internal val spreaders by lazy {
        (listOf(insects, herps, pollinators, biting, hyrax, tortoises, foxes) + bird).toTypedArray()
    }

    /**
     * What each place holds for rodents and for hares wandering in, heads per km²: the room its food gives them, less the
     * share the week's cold, deep snow and fire kill there ([spreadToward]).
     */
    @delegate:Transient internal val rodentRoom by lazy { FloatArray(n) }
    @delegate:Transient internal val hareRoom by lazy { FloatArray(n) }
    /** What became of the rodents of each place and what they ate since the ledger was last cleared, kg/km² ([RodentLedger]): for checks, not saved. */
    @delegate:Transient val rodentLedger by lazy { enumTables<RodentLedger>(n) }

    /**
     * The share of the difference with each neighbour that crosses in a step: [SPREAD] a month, over
     * the larger place's count of neighbours and scaled to the smaller place's area. (The same flow
     * both ways between two places, so what one gains the other loses.)
     */
    @Transient internal val spreadWeight = Array(n) { p ->
        val nb = land.neighbours[p]
        val rate = SPREAD * days / Date.DAYS_PER_MONTH
        FloatArray(nb.size) { i -> val q = nb[i]; rate / max(nb.size, land.neighbours[q].size) * min(land.areaKm2[p], land.areaKm2[q]) / land.areaKm2[p] }
    }

    companion object {
        /**
         * Kg of fledged young the birds lose for each kg of their eggs taken ([eggsTaken]): they lay about their own
         * weight a year in eggs ([HexFood.EGGS]) and replace about half of it in young, so half; an estimate.
         */
        const val EGG_YOUNG = 0.5f
        /** Share of rodents and of hares a fire kills where it burns all of a place (the rest bolt). Not measured. */
        const val RODENTS_BURNT = 0.5f
        /**
         * The root diggers ([stepDiggers]): the most a place holds ([inflation.Tuning.diggerMost], 300), kg/km², where the ground is open and its roots stand
         * thick (blind mole-rats some 1-15 a hectare of 150 g on good ground, crested porcupines 0.5-2 a km² of 13 kg: from
         * memory, not checked); the roots standing, kg/m², at which they hold half of it; what they eat a day for their weight
         * (a mole-rat's few tens of grams of bulbs, less than a mouse's for its size: it lives slow underground); their young
         * a year per head; and their deaths a year, of age and, wholly unfed, of hunger.
         */
        const val DIGGER_HALF = 0.002f
        const val DIGGER_INTAKE = 0.05f
        const val DIGGER_YOUNG = 1.2f
        const val DIGGER_DEATH = 0.4f
        const val DIGGER_HUNGER = 3f
        /** Hares on open ground with herbs aplenty, kg/km² ([hareCapacity]): some thirty hares a km², the top of good farmland. */
        const val HARE_MOST = 100f
        /** Standing herbs, kg/m², at which open ground holds half [HARE_MOST] ([hareCapacity]). */
        const val HARE_HERB_HALF = 0.05f
        const val HARES_BURNT = 0.3f
        /** Share of what small plant-eaters eat that becomes their own growth (about a tenth for warm-blooded animals, Lindeman's rule). */
        const val SMALL_EFFICIENCY = 0.1f
        // Ground birds as one guild, resident: chukar, quail, sandgrouse and rock dove (the pigeon's wild kind). Some 4 young a year
        // for each, about 0.9 of them dying a year (chukar 4 and 0.9, quail 6 and 1.2, sandgrouse 1.5 and 0.7, rock dove 5 and 0.8,
        // from the kinds this replaces); a fifth of the food insects.
        // (Seed the most of the rest: sandgrouse live on it, doves and partridges on it and greens; from memory.)
        val GROUND_BIRDS = BirdKind("ground birds", 4..7, 4f, 0.9f, null,
            floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f), insectShare = 0.2f, seedShare = 0.5f)
        // Waterbirds as one guild: the geese, cranes, ducks and storks that winter or pass through, breeding far away, as many as
        // the wet ground and the grass draw (the mallard that breed here are no longer told apart: some 85 t of the 180 t they were).
        val WATERBIRDS = BirdKind("waterbirds", 5..6, 2.3f, 0.5f, setOf(10, 11, 0, 1, 2, 3),
            floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f), insectShare = 0.2f)
        // Songbirds (larks, warblers, tits, finches, thrushes) as one guild: small, many, short-lived,
        // raising their broods on insects. About half the adults die each year; the hunters here take
        // some 10-15% of them, so the rest (cold, hunger, sickness, old age) is about 0.45.
        val SONGBIRDS = BirdKind("songbirds", 4..7, 3f, 0.45f, null,
            floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f), insectShare = 0.5f, fruitShare = 0.2f, mastShare = SONGBIRD_MAST)
        /**
         * The wild birds. Months count from the winter solstice (0 about January): quail are here
         * from spring to early autumn, greylag geese from autumn to early spring.
         */
        val BIRDS = listOf(GROUND_BIRDS, WATERBIRDS, SONGBIRDS)
        /**
         * The share of the woodland birds' food that is fallen mast where there is any ([BirdKind.mastShare]): the guild stands for
         * the jays, wood pigeons, nuthatches and tits that live on acorns and nuts from autumn to spring as well as the insect-eaters
         * that do not; until 2026-12-30 no bird ate mast, and rot or sprouting took three quarters of the forest's crop. An estimate.
         */
        const val SONGBIRD_MAST = 0.2f
        /**
         * How far vultures soar from the colony for carcasses, km; land per colony at most, km (colonies on the cliffs some
         * 20-40 km apart where there are cliffs, the vultures of several kinds: griffon, black, lappet-faced and Egyptian
         * vultures and the lammergeier; from memory). Birds a colony starts with, and the most it holds: food, not the cliff,
         * sets their numbers. (One colony to 80 km, started at 40 and held to 2000, the vultures were still growing half again a
         * year after 8 years and could have eaten at most a sixth of the carcasses: steppe1124.)
         */
        const val VULTURE_RANGE_KM = 80.0
        const val VULTURE_SPACING_KM = 40.0
        const val VULTURE_START = 1000f
        /** The share of wooded country ([WOODED]) at which a place has trees enough for vultures to nest in, where there are no cliffs ([nestSite]); an estimate. */
        const val VULTURE_TREES = 0.1f
        /** The kinds of country with trees for vultures to nest in. */
        val WOODED = listOf(Biome.CONIFER_FOREST, Biome.TEMPERATE_FOREST, Biome.OPEN_WOODLAND, Biome.MEDITERRANEAN_WOODLAND,
            Biome.SWAMP_FOREST, Biome.FLOODPLAIN_FOREST, Biome.MANGROVE)
        const val VULTURE_MOST = 50000f
        /**
         * The most of the carrion lying in open ground the vultures find and strip in a week: soaring, they see a carcass on
         * open ground from afar within hours of its death, and a flock strips one in an hour; under trees they find little
         * ([open]). (At most half everywhere, the ground scavengers came first.) An estimate.
         */
        const val VULTURE_FIND = 0.9f
        /**
         * Young fledged a year for each vulture of a colony, well fed: a pair lays one egg a year and fledges some 0.6 of them,
         * and some 0.6 of the birds are old enough to breed (from five years): 0.5 x 0.6 x 0.6. With 8% dying a year, a colony
         * grows a tenth a year at most (griffon vultures, from memory, not checked). (At 0.5, half again a year, they ran to 1.4
         * birds a km² and starved back down: steppe1124.)
         */
        const val VULTURE_YOUNG = 0.18f
        /**
         * Eagles: what the eagles over a place eat at full strength (a pair to [EAGLE_KM2]), kg/km²
         * a day; yearly share of young taken in open crag country.
         */
        const val EAGLE_NEED = 0.01f
        /** Ground a pair hunts over where the eagles are at full strength, km². */
        const val EAGLE_KM2 = 100.0
        const val EAGLE_RATE = 0.15f
        /** Share of what small plant-eaters eat that comes back as frass and droppings. */
        const val FRASS = 0.5f
        /**
         * Reptiles and amphibians: what they eat a day out, as a share of their weight (cold-blooded,
         * some 1-3%); young raised a year per head while out and fed (a clutch or spawn a year, few of
         * which live); yearly share dying while out, more when hungry, and while lying up (most adults
         * live some years, and most come through a winter).
         */
        const val HERP_INTAKE = 0.02f
        const val HERP_YOUNG = 2f
        const val HERP_DEATHS = 0.4f
        const val HERP_HUNGER = 1f
        const val HERP_DORMANT_DEATHS = 0.15f
        const val HERP_COVER_KG = 1f
        /**
         * Reptiles and amphibians where every bit of the ground is breeding site, kg/km²: some 10 kg a hectare,
         * as woodland salamanders alone reach in moist eastern North American forest (median some 10,000 a
         * hectare at about a gram each, range 2,000-34,000; Biol. Lett. 2024, doi:10.1098/rsbl.2024.0033).
         */
        const val HERP_MOST = 1000f
        /**
         * Tortoises in warm scrub at its best, kg/km²: some 11-13 Hermann's tortoises a hectare in good
         * Spanish sites (Mascort 1997; Garraf 2010) at about a kilo each.
         */
        const val TORTOISE_MOST = 1000f
        /**
         * Share of grown birds a stalking beast can catch: those it surprises on the ground, at roost or
         * on the nest; the rest fly. An estimate.
         */
        const val FLIGHT_REACH = 0.2f
        /**
         * Plant-eating insects: the warmth at which they start to grow (the usual lower threshold for
         * development, about 10 °C, down to about 5 °C in cool-summer insects), and the warmth above it
         * at which they grow fastest, °C; their fastest growth, a day (larvae and nymphs gain some 10-20%
         * of their weight a day); the yearly share of the dormant ones dying (some half to two thirds
         * live through a winter); and the share of the spent adults' weight left as the next generation.
         */
        const val INSECT_FROM_C = 10f
        const val INSECT_FROM_MIN_C = 5f
        const val INSECT_SPAN_C = 15f
        const val INSECT_GROWTH = 0.15f
        /**
         * Canopy insects: the share of the leaves woody plants put out each year that insects eat (about 7%
         * worldwide, less toward the poles: Kozlov et al. 2015, "Global patterns in background losses of woody plant foliage to insects");
         * what they eat a day, as a share of their weight; and how long the leaves are out, days (about half
         * a year where they fall in winter).
         */
        const val CANOPY_HERBIVORY = 0.07f
        const val INSECT_INTAKE = 0.25f
        const val LEAF_DAYS = 180f
        const val DORMANT_DEATHS = 1f
        const val EGG_SHARE = 0.5f
        /** Share of a rotting carcass left as bones. */
        const val BONE_SHARE = 0.2f
        const val MIGRANT_SURVIVAL = 0.7f
        /**
         * Birds: what they eat a day, as a share of their weight (small birds a tenth to a quarter);
         * the share of the insect-eating migrants waiting on the map that settle in a week; and the
         * insects out, kg/km², at which a place draws them half as strongly as a booming one.
         */
        const val BIRD_INTAKE = 0.1f
        /** Days the small animals' sense of the year's rain ([rainSeen]) reaches back: about a growing season. An estimate. */
        const val RAIN_MEMORY_DAYS = 150f
        const val SETTLE = 0.5
        const val BOOM_HALF = 200f
        /**
         * Harassment by biting insects: the biting insects out, kg/km², at which it is half its worst;
         * the wind, m/s, that cuts it to about a third; the share of their feeding time harassed
         * animals lose at its worst (reindeer under mosquitoes and warble flies stand, run and bunch
         * instead of grazing for much of the day); and how much longer people take at what they do
         * outdoors at its worst.
         */
        const val HARASS_HALF = 100f
        const val WIND_CALM = 3f
        const val HARASS_FEED = 0.4f
        const val HARASS_TIME = 0.5f
        /** Plant food small plant-eaters (hares, hyrax, game birds, tortoises) eat, kg a day per kg of them. */
        const val SMALL_INTAKE = 0.08f
        /** Foxes and wildcats eat about a fourteenth of their weight a day; prey on the ground (kg/km²) at which they get half of it. */
        const val FOX_INTAKE = 0.07f
        const val FOX_HALF = 3f
        /**
         * Yearly share of the newborn hoofed young ([FOX_PREY_KG], their first month or two) the foxes and small carnivores take, for
         * each kg/km² of them: where red foxes ran about one a km² (6 kg/km²) they were the main killer of roe fawns, taking some
         * two fifths of them in their first weeks (Aanes and Andersen 1996, Norway; from memory, not checked): two fifths in a
         * sixth of a year at 6 kg/km².
         */
        const val FOX_YOUNG_RATE = 0.4f
        /**
         * Locusts: where they swarm (rain under this, mm a year); yearly chance a greened place
         * raises a swarm; a swarm, kg/km²; share dying a week in season.
         */
        const val LOCUST_RAIN_MM = 250f
        const val LOCUST_START = 0.0005f
        const val LOCUST_SWARM = 5000f
        const val LOCUST_DEATHS = 0.15f
        /** Desert rodents (where rain is under this, mm a year) sleep through hot, dry weeks. */
        const val DORMANT_RAIN_MM = 300f
        /**
         * Owls and small hawks: food a day per kg of them; rodents (kg/km²) at which they get half
         * of it; their share of the rodents where they first appear.
         */
        const val OWL_INTAKE = 0.2f
        const val OWL_HALF = 3f
        /**
         * Share of a carcass gone a day at 15 °C (maggots, beetles, bacteria, and the crows and
         * ravens not counted here; foxes, wildcats and eagles are counted, below): half in three or
         * four days.
         */
        const val CARRION_ROT = 0.2f
        /** Small prey of one kind, kg/km², at which hunters find it half as readily as a common kind. */
        const val SMALL_FIND_HALF = 2f
        /**
         * Soil animals: the share of the litter rotting that becomes their flesh, kg fresh per kg; their
         * yearly deaths (most live about a year); and the share of them at the surface and in the litter
         * where birds, toads, lizards and shrews find them. Soil fauna eat 15-100% of the litter that
         * falls (Hedenec et al., Sci. Rep. 2022, doi:10.1038/s41598-022-21563-z). Most earthworms keep to
         * the top 5 cm, and on moist nights only some 0.04-4 a m² come up where birds can see them (Onrust
         * et al., J. Appl. Ecol. 2019, doi:10.1111/1365-2664.13356): a few in a hundred of them at most.
         */
        const val SOIL_YIELD = 0.02f
        /**
         * Soil life in sodden soil, without air: rot runs at this share of its rate in drained soil (anaerobic
         * decomposition is some 2-3 times slower, from memory; the CENTURY model's drainage factor is of that order).
         */
        const val ANAEROBIC = 0.4f
        /**
         * Share of the litter lying on the ground that each mm of water running off over it washes into the
         * streams. Rivers carry off some 1-5 g of organic carbon a m² of their catchment a year (from memory),
         * about 1% of what falls as litter, with a few hundred mm of runoff: about 5e-5 a mm.
         */
        const val WASH_PER_MM = 5e-5f
        const val SOIL_DEATHS = 1f
        const val SOIL_REACH = 0.02f
        /**
         * Share of the scattered insects that are out (plant-eaters and pollinators) a vertebrate
         * hunting small prey (foxes, jackals, badgers, bears, people) can pick up and count on: beetles,
         * grasshoppers and bees are many but each is a few hundred milligrams, found one at a time.
         * Locust swarms and the reptiles' own hunting are not limited by it.
         */
        const val INSECT_CATCH = 0.03f
        const val OWL_SEED = 0.002f
        /** Small prey out in the open (kg/km²) at which eagles get half of what they need. */
        const val EAGLE_HALF = 1f
        /** Share of the difference with its neighbours a small animal population evens out in a month. */
        const val SPREAD = 0.2f
        /** Share of what animals eat that comes back as dung. */
        const val DUNG = 0.5f
        internal val GROUND_BIRDS_AT = BIRDS.indexOf(GROUND_BIRDS)
    }
}

/** Slots of [HexSmallLife.herpLedger]. */
enum class HerpLedger { BORN, DIED_OUT, HUNGER, LYING_UP, HUNTED, ATE, NEEDED, EATEN_BY_BIRDS }

/** Slots of [HexSmallLife.rodentLedger]: born, died of age and the rest, of cold and deep snow, of hunger; what they needed and ate, of it mast, grass seed and roots. */
enum class RodentLedger { BORN, DIED, COLD, STARVED, NEEDED, ATE, MAST, SEED, ROOTS, FRUIT }

/** Slots of [HexSmallLife.tortLedger]. */
enum class TortLedger { GROWN, DIED, CROWDED, HUNTED, BURNT, BREEDING_DAYS, DAYS_OUT }

/** Slots of each kind's [HexSmallLife.birdLedger]. */
enum class BirdLedger { GROWN, DIED, CROWDED, LEFT, BACK, BURNT, FED_DAYS, INSECT_DAYS }

/** The small prey of [HexSmallLife.preyTakenBy]. */
enum class Prey { RODENTS, HARES, HYRAX, BIRDS }

/** Prey [p]'s entry of a table kept per [Prey]. */
@Suppress("NOTHING_TO_INLINE") inline operator fun <T> Array<T>.get(p: Prey) = this[p.ordinal]

/** Ways of hunting small prey, for [HexSmallLife.reach]: stalking and pouncing beasts, rooting beasts, people. */
enum class SmallHunt { STALK, ROOT, PEOPLE }

/** The small prey a hunter meets, as [HexSmallLife.reach] and [HexSmallLife.catchSmall] take them (in the order of their huntedAll; birds all as one). */
enum class SmallPrey { RODENTS, HARES, HYRAX, LOCUSTS, HERPS, TORTOISES, INSECTS, POLLINATORS, BIRDS }

/**
 * The kinds whose [HexSmallLife.young] are kept: rodents, hares, hyrax, birds, reptiles and amphibians, tortoises;
 * each with the [days] its young stay where they were born, unable to flee: mouse and vole pups some three weeks in
 * the nest, leverets four lying up in their forms, hyrax young a month by the rocks, chicks a month from laying to
 * fledging, the eggs and hatchlings of reptiles and amphibians some two months, and young tortoises their first
 * year, while the shell is soft (grown ones beasts rarely kill: Sci. Rep. 2022, doi:10.1038/s41598-022-22288-9).
 */
enum class Nest(val days: Float) { RODENTS(21f), HARES(28f), HYRAX(30f), BIRDS(30f), HERPS(60f), TORTOISES(360f) }

/** Nest kind [n]'s row of a table kept per [Nest]. */
@Suppress("NOTHING_TO_INLINE") inline operator fun Array<FloatArray>.get(n: Nest) = this[n.ordinal]

/** Where carrion came from and went, for the census trace ([HexSmallLife.carrionFlow]). */
enum class CarrionFlow(val label: String) {
    DIRECT_IN("laid straight down (residents' leftovers, meetings)"), SOIL_IN("carcasses over the step"), ROT("rotted"),
    GROUPS_FOUND("found as it lay by groups"), RESIDENTS_FOUND("found as it lay by residents"),
    RESIDENTS_HELD("residents ate of what they found"), RESIDENTS_LYING("residents ate of what lay"), HELD_BACK("residents' finds left back on the ground"),
    GROUPS_ATE("groups ate"), VULTURES("vultures ate"), TAKEN("taken from the ground by anyone")
}
