package inflation.ecology

import inflation.ecology.trace.*
import inflation.Par
import inflation.Part
import inflation.Profile
import inflation.Stream
import inflation.stream
import inflation.world.Phase
import inflation.world.Hex
import inflation.world.HexArray
import inflation.world.HexList
import inflation.world.hexArray
import inflation.world.toHexArray
import inflation.world.Place
import inflation.world.get
import inflation.world.set

import inflation.gaussianF
import inflation.KindStock
import inflation.StockName
import inflation.ecology.HexSmallLife.DeadPool
import inflation.Books
import inflation.Stocks
import inflation.Kg
import inflation.KgM2
import inflation.Tuning
import inflation.store.MovedInto
import inflation.wrapMonth
import inflation.saturate
import inflation.monthsFrom

import inflation.world.Date
import inflation.world.HexLand
import inflation.world.HexMap
import inflation.world.HexWorld
import inflation.world.Weather
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.min
import kotlin.random.Random
import inflation.ecology.HexFeatures as Feature
import inflation.world.Biome
import inflation.world.placeList
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicIntegerArray
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * People's bands on the hexes (every beast lives as residents, [HexFauna]; the resident hunters meet the bands through their
 * stand-ins, [ResidentParties]). Each week every band weighs its home hex's ground, forages, meets the others about it, and
 * bears and loses its people; bands too big for their food split.
 */
class HexGroups(
    hw: HexWorld, land: HexLand, fauna: HexFauna, seed: Long,
    /** The kinds that live as groups here (default: people, unless [inflation.Tuning.people] is off); only people do. */
    kindsHere: List<Species>? = null,
    /** Start every kind spread evenly over the land, wherever it suits it or not (to see them find their country). */
    private val uniformStart: Boolean = false,
) : GroupWorld(hw, land, fauna, seed) {
    val groups = ArrayList<HexGroup>()
    /**
     * The lore of the land's months: for each place and month of the year, the forage yield bands camped there found in that
     * month over the years ([Band.yieldNow]: days of need a day of all hands' foraging brings), a running mean ([YIELD_LORE_RATE]
     * a band-week); NaN where no band has camped in that month. What the people of a country know of its lean months, open
     * to any band there as hearsay ([usualYield]).
     */
    val yieldLore = FloatArray(land.n * Date.MONTHS_PER_YEAR) { Float.NaN }
    /** The storms of the hurricane test, made at the first week when `t.hurricane` asks for any (not saved: a run from a save sets them down afresh). */
    @Transient internal var hurricanes: HexHurricane? = null
    /** For the census: the first [HUNGER_CASES] band-steps of the year with a death of hunger, each as a line of its state ([bookOutcome]); the census empties it. */
    @Transient internal val hungerCases = ArrayList<String>()
    /** The recruiters of the same test, which roam as the storms do but give: made at the first week when `t.recruiters` asks for any. */
    @Transient internal var recruiters: HexHurricane? = null
    /** The step each band last took recruits (not saved: a band that splits, or a run from a save, may take them again sooner). */
    @Transient internal val recruitedAt = HashMap<Int, Int>()
    /** The step now, for the recruiters' pull. */
    @Transient internal var stepNow = 0
    /** Trace: each band's camp moved whole to another hex ([moveCamp]): the band, the hex it left and the hex it went to. */
    @Transient internal var homeTrace: ((HexGroup, Hex, Hex) -> Unit)? = null
    /** Bands driven from their homes this step ([driveOff]), with the raiders' home hex: they scatter after the step's raids ([scatterBeaten]). */
    @Transient internal val beaten = ArrayList<Pair<HexGroup, Hex>>()
    internal var nextId = 0
    /**
     * The kinds that live as groups: people only (every beast lives as residents, the beasts of prey too since 2026-11-12/#822).
     * For comparison runs, people=false ([inflation.Tuning.people]) leaves them out.
     */
    @Transient val kinds = (kindsHere ?: listOf(Catalogue.HUMAN).filter { tuning.people })
        .also { k -> require(k.all { it.human }) { "only people live as groups, the rest as residents: ${k.filter { !it.human }.joinToString { it.name }}" } }
    /** Each kind's sense of where better country lies: prey, its ground, water, and the climate this month. */
    val bearings by lazy {
        HexBearings(hw, kinds, { s, p, m ->
            val fit = fauna.monthFit(s, Place(p), m)
            // The game it can catch there, by weight.
            val prey = huntable[kindSlot[s.index]][p] +
                if (s.human) KgM2(fauna.food.fruit[p] + rootsFound(Place(p)) + fauna.food.seeds[p]).perKm2.v * PLANT_FOOD_WEIGHT else 0f
            // Hunters that live on the water in their prey (cheetahs, leopards) care less how far it is.
            val w = land.drink.waterKm[p] / (2f * s.dailyTravelKm) * (if (s.waterFromFood >= 0.8f) 0.3f else 1f)
            prey / (prey + PREY_HALF) * fit / (1f + w * w)
        // (People hold their home hex and have no sense of better country to work out: they never trek.)
        }, { s -> !s.human && groups.any { it.alive && it.species == s } }, tuning)
    }
    /** Game each hunting kind can catch in each place, kg/km² weighed by catchability, worked out once a month for the bearings. */
    internal val huntable by lazy { Array(kinds.size) { FloatArray(n) } }
    /**
     * The danger of the beasts of prey in each place this month, kg weighed by how readily they take people ([beastsKg]):
     * what a band reads as danger in their sign (made afresh after a load).
     */
    @delegate:Transient internal val monthBeastKg by lazy { FloatArray(n).also { beastsKg(it, people = false) } }
    /** [monthBeastKg] by [BeastClass], for the bands' view of the beasts about. */
    @delegate:Transient internal val monthBeastClassKg by lazy { Array(BeastClass.entries.size) { FloatArray(n) }.also { beastClassKg(it) } }
    /** What the people kind's [huntable] was a month ago, and whether it is known (not after a load, until the next month). */
    @delegate:Transient private val peopleGameBefore by lazy { FloatArray(n) }
    @Transient private var gameBeforeKnown = false
    @Transient private var huntableFilled = false
    /** People sick of each catching illness in each place as the week's choosing begins (heads × share sick). */
    /** This world's check of reads of who is where made after groups moved (staleCheck, [StaleCheck]). Not saved. */
    @Transient internal val staleCheck = StaleCheck(diagnostics.staleCheck)
    /** Who is where, built at the step's named moments ([WhoIsWhere]). */
    @Transient internal val where = WhoIsWhere(staleCheck)
    @delegate:Transient internal val sickPeople by lazy { Array(Illness.entries.size) { FloatArray(n) } }
    /** The danger of the beasts of prey in each place as the week's choosing begins, kg weighed by how readily they take people ([beastsKg]). */
    @delegate:Transient internal val beastKg by lazy { FloatArray(n) }
    /** What the bands share ([Bands]; saves from before it was split out kept its tables here). */
    @field:MovedInto("built", "houseOf", "materialSources\$delegate", "saltSources\$delegate")
    val bands = Bands(this)
    /**
     * How each group chooses where to go ([GroupPlanner]; saves from before it was split out kept its tables and its usual densities here).
     */
    @field:MovedInto("placeValue\$delegate", "expectHeads\$delegate", "expectMonth", "usualDensity", "usualHuntersKm2", "topStrength", "topKind", "planCounts", "scratch")
    internal val planner = GroupPlanner(this)
    /** Learned choosers by kind; kinds without one use the hand-written score. */
    val policies = HashMap<Species, HexPolicy>()
    /**
     * Learned choosers for the bands of one mind ([Band.mind]) where it has its own network, by kind; bands of a mind
     * without one choose by their kind's ([policies]). See [policyFor]. Not saved: the config sets what drives a run.
     */
    @Transient val mindPolicies = HashMap<Mind, HashMap<Species, HexPolicy>>()
    /** How bands set their ways each week; null for the scaffold's. Not saved: what drives a run is set by the config (ways=), not carried in a save. */
    @Transient var ways: BandWays? = null
    /** Counts how the bands' ways act (dialUse=FILE, see [DialUse]); null: not counted. Not saved. */
    @Transient var dialUse: DialUse? = null
    /** This world's watch of the groups ([inflation.ecology.trace.GroupWatch]); null: no trace asked for. Not saved. */
    @Transient internal val groupWatch = inflation.ecology.trace.newGroupWatch(diagnostics)
    /**
     * While stateHashes covers the month ([inflation.Diagnostics.stateHashes], set by [HexSim]): what each party got from its
     * foraging, bit for bit, gathered over a wave and printed after it ([forageDigest]); null when off. Not saved.
     */
    @Transient @Volatile internal var forageDigest: java.util.concurrent.ConcurrentLinkedQueue<LongArray>? = null
    /**
     * The bands that held a rite at each site this month and last ([gatherAtRite]), keyed by the rite's month (counted from
     * the world's start) and its site. Saved, so that a gathering under way when a save is taken goes on after a load: those
     * coming later still meet those already there. (It was not, and a loaded world parted from the one that ran on whenever a
     * save fell in a rite's month: HexSnapshotTest, 2026-11-20.)
     */
    internal val riteGatherings = HashMap<Long, MutableList<HexGroup>>()
    /** The food ([hexFood]) cutting the land hexes into quarters, for the census ([foodQuarterOf]); reckoned once a year. Not saved. */
    @Transient internal var foodCuts: FloatArray? = null
    /** How people have fared in each kind of hex ([FareLore]: booked as bands live, faded once a year). */
    @field:MovedInto("farePeopleYears", "fareNet") internal val fare = FareLore()

    /**
     * People are yet to come to this world: a fresh world runs without them until what its land makes a year is known
     * ([HexFauna.madeKnown]: the mast, seed, fruit and grass made over a year), and then they come ([startPeople]), placed by
     * the food the land gives them a year ([startFood], which counts the mast and seed laid up, [STORED_TAKEN]). Placed at
     * once, before the land had made anything, they were placed by game and roots alone, and the Mediterranean woodland, the
     * richest in mast, drew half the forest's people a hex (ho1224). Saved; a save that carries bands has its people come
     * already ([HexSnapshot.load]).
     */
    internal var peopleDue = true

    /** Starts this world's people once the land's year is known ([peopleDue]); at every step's start ([HexSim.step]). */
    internal fun peopleCome() { if (peopleDue && fauna.madeKnown()) startPeople(); if (!woodSeeded && groups.isNotEmpty()) seedRingWood() }

    /** Whether the dead wood round the bands' camps has been drawn down for the bands already there ([seedRingWood]). */
    internal var woodSeeded = false

    /**
     * Draws the dead wood round each place where bands camp ([HexSmallLife.ringWood]) down to where their hearths would
     * have left it by now, had they camped there a long time: where the ring's shedding ([DEAD_WOOD_ROT] of what is missing)
     * makes up their yearly burning ([HEARTH_WOOD], [NIGHT_WOOD]), its wood's share of the cover. So a world begun, or a
     * save made before the dead wood was kept, starts with it partly used, not untouched.
     */
    internal fun seedRingWood() {
        woodSeeded = true
        val people = FloatArray(n); val bands = FloatArray(n)
        for (g in groups) if (g.size > 0) { people[g.place.i] += g.size.toFloat(); bands[g.place.i] += 1f }
        val perPerson = HEARTH_WOOD * 365f + NIGHT_WOOD * ticksPerYear
        for (p in 0 until n) {
            if (bands[p] <= 0f) continue
            val woody = land.plants.tree[p] + land.plants.shrub[p]
            val all = woody + GROUND_FUEL * fauna.small.litter[p]
            if (woody <= 0f) continue
            val area = min(land.areaKm2[p], RING_KM2 * bands[p]) * 1e6f
            val burnt = people[p] * perPerson * woody / all
            fauna.small.ringWood[p] = max(0f, 1f - burnt / (DEAD_WOOD_ROT * DEAD_WOOD_SHARE * woody * area))
        }
    }

    init {
        // The residents swim the same straits.
        fauna.seaLinks = lazy { seaLinks }; fauna.seaGaps = lazy { seaGaps }
    }

    /** Places this world's people ([peopleDue]): at their usual density, in bands of their usual size, where the food is. */
    internal fun startPeople() {
        peopleDue = false
        // Start people at their usual density, in bands of their usual size.
        val area = land.areaKm2.sum()
        for (s in kinds) {
            val per = if (s.startKm2PerAnimal > 0f) s.startKm2PerAnimal else 50f
            // At the density it settles at over a long run, where one is known.
            val settled = Catalogue.settledPer1000Km2(s)
            // (People's bands can start larger, the same people in fewer of them: t.peopleBand.)
            val unit = max(1, (unitSize(s) * tuning.peopleBand).toInt())
            // (Where a long run showed how many settle in each kind of country, each kind of country starts with that many,
            // spread over it as its food draws them: [byCountry].)
            val countries = if (uniformStart) null else byCountry(s, settled)
            val usual = when {
                countries != null -> max(1, (countries.sum() / 1000f / unit).toInt())
                settled != null -> max(if (settled > 0f) 1 else 0, (settled * area / 1000f / unit).toInt())
                else -> (area / per / unit).toInt()
            }
            // (People's start can be a multiple of the usual, to find what the land would carry: t.peopleStart.)
            val count = (usual * tuning.peopleStart).toInt()
            // (Bands that hold their home hex start where the food is, as many to a hex as its food draws, rich and poor
            // ground alike held in proportion: [startFood].)
            val weights = countries ?: if (uniformStart) FloatArray(n) { p -> land.areaKm2[p] } else startFood()
            val total = weights.sum()
            // (A world without places has none at all.)
            if (total <= 0f) continue
            // (Groups start of all sizes about the usual, the same heads in all: [startSizes].)
            val sizes = startSizes(s, unit, count)
            for (size in sizes) {
                val p = inflation.drawWeighted(weights, total, rnd)
                val g = spawn(s, Place(p), size)
                g.larder = START_LARDER_DAYS * g.dailyNeedKg
                val (x, y) = hex.centreKm(hw.placeHex[p])
                g.band = Band.start(fauna.kinds.size, fauna.totemKinds, land.drink.waterKm[p] < 3f, x, y, tuning, seedBase).also { b ->
                    b.sisu = Sisu.founder(g.id, seedBase)
                    dressForCountry(b, Place(p))
                    b.elders = g.adults / 6
                    // The rest of the adults spread over the three spans of adult life.
                    b.ageStage.second = (g.adults - b.elders) / 3; b.ageStage.third = (g.adults - b.elders) / 3
                    // It knows the country within a few hexes of its first camp.
                    var ring = listOf(hw.placeHex[p]); val seen = hashSetOf(ring[0])
                    repeat(KNOWN_AT_START) { ring = hex.nextRing(ring, seen) }
                    for (h in seen) b.learn(h, hex.size)
                    // And the plants of the country round it.
                    for (h in seen) for (q in hw.placeList(h)) b.plants[Biome.entries[land.country.kind[q]]] = 0.9f
                    // And knives where stone and wood are to be had in it.
                    knivesForCountry(b, seen)
                }
                inheritSeasons(g)
                groups += g
            }
        }
        // (A world begun once farming is known starts some bands as villages, t.startSettled; once herding is known, some
        // bands with herds, t.startHerders.)
        // (A world begun in a later era starts its bands knowing that era's ways and tools, t.startSkills, t.startTools.)
        startKnowledge()
        if (tuning.startSettled > 0f) startVillages()
        if (tuning.startHerders > 0f) startHerders()
        // (Some founding bands start with the planning kind's mind, t.planners.)
        foundMinds()
    }

    /**
     * The adults of each of [s]'s bands at the start: [count] bands' worth of [unit] adults, shared out in bands whose sizes
     * spread about [unit] as bands' camps do (lognormal, [START_BAND_SPREAD]), each of at least a pair and at most what a band
     * holds before it splits ([Species.maxGroupSize]). Its own stream of chance for each kind, from the world's seed.
     */
    private fun startSizes(s: Species, unit: Int, count: Int): IntArray {
        val r = stream(seedBase, Stream.START_SIZES, s.name.hashCode().toLong(), 0L)
        val spread = START_BAND_SPREAD
        val least = min(2, unit)
        var left = count * unit
        val sizes = ArrayList<Int>()
        while (left > 0) {
            val drawn = (unit * exp(spread * gaussianF(r))).roundToInt().coerceIn(least, max(least, s.maxGroupSize))
            val size = if (left - drawn < least) left else drawn
            sizes += size; left -= size
        }
        return sizes.toIntArray()
    }



    /**
     * Where people's bands start when they hold their home hex: each place weighted by its area and the food it gives people
     * a year a km² ([placeFood]) to the power [START_FOOD_POWER], its hex's fish on its first place ([hexFood]). Drawn band by
     * band, rich ground gets more bands than poor, but less than in proportion to its food: forager density rises with the
     * land's productivity about log-linearly, from about 0.04 a km² where it is low to 0.1-0.2 in temperate forest, with
     * wide scatter (Zhu et al. 2021, Nat. Ecol. Evol. 5: 1536-1545, Binford's 357 groups: log10 density = 9.6e-4 NPP - 1.53).
     * In proportion to food (before 12 Nov 2026), forest started with 3 times steppe's people and 13 times semi-desert's,
     * against about 2 and 3 times from that relation (country741).
     */
    /**
     * Where [s]'s bands start when a long run showed how many of them settle in each kind of country
     * (settled-start.properties, "kind@COUNTRY", [Catalogue.settledPer1000Km2]): each place weighted so that its kind of
     * country holds that many per 1000 km² in all, shared out among its places by [startFood]; a kind of country with no
     * line of its own at [whole], the run's density over all the land. Null when the run left no such lines. Seeded as the
     * land's food drew them alone, the Mediterranean started with 1.6 times the forest's people and ended 150 years on
     * with 2.5-7.5 times, shrubland and open woodland started two to four times fuller than they ended, and every start
     * lost 40-55% of its people to hunger in its first five years (mp0101).
     */
    private fun byCountry(s: Species, whole: Float?): FloatArray? {
        val per = Biome.entries.map { Catalogue.settledPer1000Km2(s, it) }
        if (per.all { it == null }) return null
        val food = startFood()
        val kinds = Biome.entries.size
        val foodIn = DoubleArray(kinds); val areaIn = DoubleArray(kinds)
        for (p in 0 until n) { val c = land.country.kind[p]; foodIn[c] += food[p].toDouble(); areaIn[c] += land.areaKm2[p].toDouble() }
        return FloatArray(n) { p ->
            val c = land.country.kind[p]; val dens = per[c] ?: whole ?: 0f
            if (foodIn[c] > 0.0) (food[p] / foodIn[c] * dens * areaIn[c]).toFloat() else 0f
        }
    }

    private fun startFood(): FloatArray {
        fun weigh(kg: Float, km2: Float) = if (kg > 0f && km2 > 0f) km2 * (kg / km2).pow(START_FOOD_POWER) else 0f
        val w = FloatArray(n) { p -> weigh(placeFood(Place(p)), land.areaKm2[p]) }
        for (h in hex.all) { val first = hw.firstPlaceIn(h); if (first.none) continue
            val places = hw.placesOf(h); val km2 = places.sumOf { land.areaKm2[it].toDouble() }.toFloat()
            w[first.i] += max(0f, weigh(hexFood(h), km2) - places.sumOf { w[it].toDouble() }.toFloat()) }
        // (No band lives the year round above the trees, where no month is warm enough for them: such ground was a summer's.)
        for (p in 0 until n) if ((0 until Date.MONTHS_PER_YEAR).maxOf { hw.placeTemp(Place(p), it) } < FOUNDER_TREELINE_C) w[p] = 0f
        return w
    }

    /**
     * Founding band [b], starting at [p], is dressed for its country's winter, as a band that has always lived there would
     * be: the colder its coldest month, the fuller its kit of clothes and the better they are sewn ([FOUNDER_WARM_C],
     * [FOUNDER_COLD_C], [FOUNDER_COLD_SEWING]).
     */
    private fun dressForCountry(b: Band, p: Place) {
        val coldest = (0 until Date.MONTHS_PER_YEAR).minOf { hw.placeTemp(p, it) }
        val cold = ((FOUNDER_WARM_C - coldest) / (FOUNDER_WARM_C - FOUNDER_COLD_C)).coerceIn(0f, 1f)
        b.kit[Tool.CLOTHES] = min(1f, b.kit[Tool.CLOTHES] * (1f + cold))
        b.skills[Skill.SEWING] += (1f - b.skills[Skill.SEWING]) * FOUNDER_COLD_SEWING * cold
    }

    /**
     * A founding band's knives: as many as the stone of the country it knows ([hexes]) gives, the best place's, as
     * [PeopleCrafts]' gathering takes it (5 x [land]'s stone a whole kit), where any tree or scrub gives the handles.
     */
    private fun knivesForCountry(b: Band, hexes: Collection<Hex>) {
        var stone = 0f; var wood = false
        for (h in hexes) for (q in hw.placeList(h)) {
            stone = max(stone, land.stone[q]); if (land.plants.tree[q] + land.plants.shrub[q] > 0f) wood = true
        }
        if (wood) b.kit[Tool.KNIFE] = max(b.kit[Tool.KNIFE], min(1f, 5f * stone))
    }

    /** A new group of [s] at place [p], [unit] adults and a third as many young, half-fat. */
    internal fun spawn(s: Species, p: Place, unit: Int): HexGroup {
        val g = HexGroup(nextId++, s, p, unit, max(0, unit / 3)); staleCheck.made()
        g.temper = Temperament.founder(g.id, seedBase)
        g.fat = 0.5f * s.maxFatDays
        return g
    }

    fun count(s: Species) = groups.filter { it.species == s && it.alive }.sumOf { it.size }

    /** The group being followed (in the viewer), -1 for none; what happened to it this week, in words. */
    @Volatile var watched = -1
    val watchLog = ConcurrentLinkedQueue<String>()
    internal inline fun note(g: HexGroup, msg: () -> String) { if (g.id == watched) watchLog += msg() }
    /**
     * For the viewer only, nothing in the model reads them: while [keepDealings] is on, what passed between two bands, [dealt]
     * from the one that acted to the other; the viewer takes them away each week. Not saved.
     */
    @Transient @Volatile var keepDealings = false
    @Transient val dealings = ConcurrentLinkedQueue<Dealing>()
    internal fun dealt(kind: Dealing.Kind, from: HexGroup, to: HexGroup) { if (keepDealings) dealings += Dealing(kind, from.id, to.id) }
    /** The player's hand on the followed group (the viewer's group controls), null for none: see [GroupControl]. */
    @Transient @Volatile var control: GroupControl? = null
    /** The followed planning band's latest reckonings, for the viewer's Plan tab ([looked]): where to camp, and its week's days. */
    @Transient @Volatile var moveLook: MoveLook? = null
    @Transient @Volatile var daysLook: DaysLook? = null

    /**
     * Names the groups' stocks in [books]: the people in bands (the young at a
     * resident's [HexFauna.YOUNG_WEIGHT]), the meat hunters hold from the week's kills, and bands' food, caches, kept
     * animals and the goods that come from living things (wood, fibre, resin, hide, bone, sinew).
     */
    internal fun listStocks(stocks: Stocks) {
        stocks.within(StockName.GROUPS) { for (s in kinds) stocks.ofKind(KindStock.GROUP, s.name) {
            var sum = 0.0; for (g in groups) if (g.alive && g.species == s) sum += (g.adults + HexFauna.YOUNG_WEIGHT * g.young) * s.massKg.toDouble(); sum } }
        stocks.add(Books.Stuff.MATTER, StockName.HUNTERS_MEAT_IN_HAND) {
            var sum = 0.0; for (g in groups) { if (g.meatMet > 0f && !g.meatSpent) sum += g.meatMet * meatShare(g.band) / creditShare(g.band).toDouble() }; sum }
        fun bands(f: (Band) -> Double) = run { var sum = 0.0; for (g in groups) if (g.alive) g.band?.let { sum += f(it) }; sum }
        stocks.add(Books.Stuff.MATTER, StockName.BANDS_FOOD) { var sum = 0.0; for (g in groups) if (g.alive && g.band != null) sum += massOf(g.stores, g.storeKgPer); sum }
        stocks.add(Books.Stuff.MATTER, StockName.BANDS_CACHES) { bands { it.cacheMass().toDouble() } }
        stocks.add(Books.Stuff.MATTER, StockName.BANDS_KEPT_ANIMALS) { bands { b -> var sum = 0.0; val y = b.herds.herdYoung
            for (k in b.herds.herd.indices) sum += (b.herds.herd[k] + HexFauna.YOUNG_WEIGHT * y.getOrElse(k) { 0f }) * fauna.kinds[k].massKg; sum } }
        stocks.add(Books.Stuff.MATTER, StockName.BANDS_GOODS) { bands { it.livingGoods().toDouble() } }
    }

    /** The bands with kept herds, by the place they are camped in (null where none), for the resident hunters' week ([HexFauna.keptAt]). */
    internal fun herdsForBeasts(): Array<out List<Band>?> {
        // (An array by place, not a map: it is asked for at every place of every kind the residents weigh, many times a week.)
        val at = arrayOfNulls<ArrayList<Band>>(land.n)
        for (g in groups) if (g.alive) g.band?.let { b -> if (b.herds.herd.indices.any { k -> b.herds.herd[k] + b.herds.herdYoung.getOrElse(k) { 0f } >= 1f }) (at[g.place.i] ?: ArrayList<Band>().also { at[g.place.i] = it }) += b }
        if (diagnostics.huntSteps) {
            // (Last week's take at the camps, then what is held there as this week starts: [HuntStep.KEPT_YOUNG_HELD] and on.)
            for ((k, s) in fauna.kinds.withIndex()) { val t = fauna.campTaken[k]
                diag(s, HuntStep.KEPT_YOUNG_TAKEN, t[0].sumThenReset().toFloat()); diag(s, HuntStep.KEPT_GROWN_TAKEN, t[1].sumThenReset().toFloat())
                diag(s, HuntStep.WILD_YOUNG_TAKEN_AT_CAMPS, t[2].sumThenReset().toFloat()); diag(s, HuntStep.WILD_GROWN_TAKEN_AT_CAMPS, t[3].sumThenReset().toFloat()) }
            for ((p, bs) in at.withIndex()) { if (bs == null) continue; val area = land.areaKm2[p]
                // (The wild at every camp with a herd, as the take is counted there.)
                for ((k, s) in fauna.kinds.withIndex()) {
                    diag(s, HuntStep.KEPT_YOUNG_HELD, bs.sumOf { it.herds.herdYoung.getOrElse(k) { 0f }.toDouble() }.toFloat())
                    diag(s, HuntStep.KEPT_GROWN_HELD, bs.sumOf { it.herds.herd.getOrElse(k) { 0f }.toDouble() }.toFloat())
                    diag(s, HuntStep.WILD_YOUNG_AT_CAMPS, fauna.young[k][p] * area); diag(s, HuntStep.WILD_GROWN_AT_CAMPS, fauna.adults[k][p] * area)
                } }
        }
        return at
    }

    /** The groups' part of the week, in order. */
    @Transient val phases = listOf(
        Phase("groups: choosing and moving") { chooseAndMove(it, it.date) },
        // The week, meeting by meeting: where two groups' timetables put them in the same hex on the
        // same days, the earlier meetings are settled first, by each side's standing orders.
        Phase("groups: meetings") { val t0 = System.nanoTime(); meet(it); meetNs += System.nanoTime() - t0 },
        // (Bands that hold their home hex wear the ways about it toward the neighbours they deal with, [wearToward].)
        Phase("groups: wearing paths") {
            val toward = groups.filter { it.alive }.associateBy { it.id }.let { byId -> { g: HexGroup -> wearToward(g, byId, it) } }
            wear.week(groups, hw, land, days, toward); routes.week() },
        Phase("groups: hunting and foraging") { hunt(it) },
        Phase("people: feasting on kills") { feastOnKills(it) },
        Phase("people: burning off") { burnOff(it) },
        Phase("people: robbing caches") { robCaches(it) },
        Phase("people: visiting kin") { visitKin(it) },
        Phase("people: asking for goods") { askForGoods(it) },
        Phase("people: labour for favours") { callInLabour(it) },
        Phase("groups: births, deaths") {
            demography(it, it.date)
            youngDisperse(it)
        },
        Phase("groups: the dead") {
            // (Groups that merged into another this week, kept for following what became of their choices.)
            merged.clear(); for (g in groups) if (!g.alive && g.mergedSize >= 0) merged += g
            // (A band followed for the forecast trace that died out or joined another: what came till then.)
            if (FORECAST_TRACE.on) for (g in groups) if (!g.alive) g.band?.let { b -> b.forecastTrace?.let { t -> b.forecastTrace = null
                System.err.print(t.report(if (g.mergedSize < 0) "died out" else "joined another band")) } }
            groupWatch?.weekEnd(this@HexGroups, it.date)
            // (A band that died out leaves what it had; one that joined another took it along.)
            for (g in groups) if (!g.alive && g.mergedSize < 0) g.band?.let { b -> leaveDead(g, b) }
            groups.removeIf { !it.alive }
        },
        Phase("groups: remembering places") { remember(it.date) },
        Phase("groups: foreseeing") { foresee(it) },
    )

    /**
     * The week's start: each group's warmth, the month's sense of where game is, the bands'
     * view of themselves; then each group plans and moves, in parallel, each by last week's world.
     */
    private fun chooseAndMove(weather: Weather, date: Date) {
        watchLog.clear()
        fauna.moon = date.meanMoonlight(days).toFloat()
        // Keeping warm costs food: each group's need this week, against the cold it feels (people
        // by their body heat, through their clothes, fire, shelters and, at home, their houses).
        // (Raw meals give less: a band without fire needs more food for the same strength.)
        // (And a band's people work the less, the colder and hungrier they are, as far as they do not persevere: see [Sisu].)
        for (g in groups) if (g.alive) {
            val b = g.band
            if (b == null) { g.warmth = warmthNeed(g.species, null, g.place, weather, 0f, 0f); continue }
            // (Over its camps, each at its own air: its houses at home, brush shelters away ([campWarmth]).)
            val c = camps(g)
            val w = campWarmth(g, b, weather, c = c)
            b.sweatLitres = campSweat(g, weather, c)
            g.warmth = warmthNeed(w, b.fire)
            b.coldPace = w.pace; b.campPace = w.campPace
            b.hungerPace = Sisu.hungerPace(g.species, g.spent, b.sisu)
            b.sleepPace = watchPace(b.watchHours, g.adults)
            b.saltPace = saltPace(b.sodiumShort, 1f, tuning.saltLack)
        }
        if (bearings.month != date.month) {
            beastsKg(monthBeastKg, people = false)
            beastClassKg(monthBeastClassKg)
            val people = kindSlot[Catalogue.HUMAN.index]
            if (people >= 0) { huntable[people].copyInto(peopleGameBefore); gameBeforeKnown = huntableFilled }
            Par.forEach("groups: game each kind can take", n) { p -> for ((k, s) in kinds.withIndex()) huntable[k][p] = dietValue(s, Place(p), preyHere(s, Place(p))) }
            huntableFilled = true
            Profile.time("sense of direction") { bearings.update(date.month) }
        }
        val predatorKg = FloatArray(n).also { beastsKg(it, people = true) }
        beastsKg(beastKg, people = false)
        for (a in sickPeople) a.fill(0f)
        for (g in groups) if (g.alive) g.band?.let { b -> for (d in Illness.entries) if (d.contagion > 0f) sickPeople[d.ordinal][g.place] += g.size * b.sick[d] }
        planner.takeStock()
        stepNow = stepOf(date)
        if (tuning.hurricanes > 0 || tuning.recruiters > 0) moveHurricanes(weather)
        // Bands take stock of themselves and of the bands about them, for the people networks.
        fillBandStates(weather)
        // Plan and move, in parallel: each group's choice depends only on last week's world.
        planner.beginChoosing(predatorKg, date.month, weather)
        val choice = IntArray(groups.size); val paths = arrayOfNulls<HexArray>(groups.size); val times = arrayOfNulls<FloatArray>(groups.size)
        Par.forEach("choosing: groups", groups.size) { k ->
            val g = groups[k]
            if (!g.alive) return@forEach
            // (With profile=jfr, the choosing is timed by kind, bands apart.)
            val t0 = Profile.mark()
            // (A band that holds its home hex chooses nothing: it camps on its hex's low ground, [GroupPlanner.stayPlan]. One whose
            // ways a network sets goes through the planner, held to the hex, and camps there too, so that its camp's terms, its
            // standing and its ways' draws are there to learn from: [GroupPlanner.plan], [inflation.learning.CampPolicy].)
            val plan = Profile.kind("choosing", if (g.band != null) "bands" else g.species.name) {
                if (staysHome(g) && policyFor(g) == null) planner.stayPlan(g)
                else planner.plan(g, weather, date, predatorKg) }
            if (g.band != null) Profile.slow("plan: band", t0, date.absoluteDay) { g.probe(date.absoluteDay) }
            // (A band that holds its home hex is about the hexes round it as its foragers go: its ground for the meetings, [bandGround].)
            if (staysHome(g)) bandGround(g, date.absoluteDay, weather)
            choice[k] = plan.place.i; paths[k] = plan.path
            times[k] = timetable(g.species, plan.path)
        }
        for ((k, g) in groups.withIndex()) if (g.alive) {
            if (g.band != null && g.fed < Thresholds.HUNGRY)
                stats.meeting(if (paths[k]!!.size <= 1) Met.HUNGRY_BANDS_CHOSE_TO_STAY else Met.HUNGRY_BANDS_CHOSE_TO_MOVE)
            if (hurricanes != null && g.band != null) notePeril(g, Place(choice[k]))
            g.climbedM = max(0f, hw.placeElevationM[choice[k]] - hw.placeElevationM[g.place.i])
            run { val was = hw.placeHex[g.place]; g.place = Place(choice[k]); if (hw.placeHex[g.place] != was) staleCheck.moved() }; g.path = paths[k]!!; g.days = times[k]!!; g.meatMet = 0f; g.meatSpent = false
            // (For the census: what it had to live on as it chose, and whether it moves camp, [noteReserves].)
            if (stats.bandSplits) g.band?.let { noteReserves(g, it) }
            crossWater(g, g.path)
        }
        hurricanes?.let { storms -> if (storms.kills) for (g in groups) if (g.alive) hurricaneKill(g, storms, date) }
        recruiters?.let { sites -> for (g in groups) if (g.alive && g.band != null && sites.struck(hw.placeHex[g.place])) { stats.meeting(Met.BANDS_AT_A_RECRUITER); if (mayRecruit(g)) recruit(g) } }
    }

    /** For the census: the peril band [g] foresaw at its camp, at the place [to] it chose and at the safest place it weighed. */
    private fun notePeril(g: HexGroup, to: Place) {
        // (The week before's: [HexGroup.safestPeril] is already this week's, as the planner left it.)
        g.campPerilBefore = g.campPeril; g.safestPerilBefore = g.safestPerilNoted; g.safestPerilNoted = g.safestPeril
        g.campPeril = perilAhead(hw.placeHex[g.place]); g.chosenPeril = perilAhead(hw.placeHex[to])
        if (g.campPeril > 0f && g.campPeril < 1f) {
            stats.meeting(Met.BANDS_WARNED_OF_PERIL)
            if (g.chosenPeril == 0f) stats.meeting(Met.BANDS_WARNED_REACHED_SAFETY)
            if (g.safestPeril > 0f) stats.meeting(Met.BANDS_WARNED_NO_SAFE_PLACE)
        }
    }

    /** Sets the storms of the hurricane test down in the first week, and moves them on in every week after. */
    private fun moveHurricanes(weather: Weather) {
        if (tuning.hurricanes > 0) {
            val storms = hurricanes ?: HexHurricane(hex, hw, seedBase, tuning.hurricanes, tuning.hurricaneSpeed, tuning.hurricaneRadius, tuning.hurricaneWarn,
                tuning.hurricaneSeen != 0, tuning.hurricaneKills != 0).also { hurricanes = it }
            storms.advance(weather)
        }
        if (tuning.recruiters > 0) {
            // (Its own draws: the seed shifted, so that its start hexes and turns are not the storms'.)
            val sites = recruiters ?: HexHurricane(hex, hw, seedBase + 1L, tuning.recruiters, tuning.recruiterSpeed, 0, 1, told = false, kills = false).also { recruiters = it }
            sites.advance(weather)
        }
    }

    /** Whether band group [g] may take recruits now: it has not for a year. */
    internal fun mayRecruit(g: HexGroup): Boolean = recruitedAt[g.id]?.let { stepNow - it >= ticksPerYear } ?: true

    /**
     * Band [g] ends its move where a recruiter stands: it gains a share of its grown people (at least two) as first-span adults, and
     * its food stores are filled up to [Tuning.recruiterFood] days of its need. Both come from nowhere, which is booked as such
     * (a test artifact, like the storms).
     */
    private fun recruit(g: HexGroup) {
        if (g.band == null) return
        val n = max(2, (g.adults * tuning.recruiterShare).roundToInt())
        g.adults += n
        recruitedAt[g.id] = stepNow
        land.books?.flow(Books.Stuff.MATTER, "recruits from beyond the map", (n * g.species.massKg).toDouble())
        val fill = tuning.recruiterFood * g.dailyNeedKg - g.larder
        if (fill > 0f) {
            addFood(g.stores, g.storeKgPer, Store.DRIED, fill, fill)
            land.books?.flow(Books.Stuff.MATTER, "recruiters' food from beyond the map", fill.toDouble())
        }
        stats.meeting(Met.BANDS_RECRUITED); stats.meeting(Met.PEOPLE_RECRUITED, n)
    }

    /** A group that ended its move where a storm strikes this week, or passed through its reach, dies whole (its herds and goods are left in the hex, as at any band's end). */
    private fun hurricaneKill(g: HexGroup, storms: HexHurricane, date: Date) {
        val arrived = storms.struck(hw.placeHex[g.place])
        var crossed = false
        if (!arrived) for (i in 0 until g.path.size - 1) if (storms.struck(g.path[i])) { crossed = true; break }
        if (!arrived && !crossed) return
        val adults = g.adults; val young = g.young
        adultsDied(g, adults, stream(seedBase, Stream.HURRICANE, g.id.toLong(), date.absoluteDay))
        g.young = 0
        val cause = if (arrived) DeathCause.HURRICANE else DeathCause.HURRICANE_CROSSING
        small.deposit(DeadPool.CARRION, g.place, Kg((adults + HexFauna.YOUNG_WEIGHT * young) * g.species.massKg))
        stats.deaths.merge(Tally.of(g.species, cause), adults + young, Int::plus)
        if (g.species.human) {
            stats.adultDeaths.merge(Tally.of(g.species, cause), adults, Int::plus)
            if (young > 0) stats.youngDeaths.merge(Tally.of(g.species, cause), young, Int::plus)
        }
        fauna.record?.group(g.species, g.place, cause, adults + young)
        if (g.band != null) {
            stats.meeting(if (arrived) Met.BANDS_STRUCK_ARRIVING else Met.BANDS_STRUCK_CROSSING); stats.meeting(Met.PEOPLE_KILLED_BY_STORMS, adults + young)
            if (g.campPeril >= 1f) {
                stats.meeting(Met.STORM_DEAD_CAMP_STRUCK)
                if (g.campPerilBefore > 0f) stats.meeting(Met.STORM_DEAD_WARNED_BEFORE)
                if (g.safestPerilBefore == 0f) stats.meeting(Met.STORM_DEAD_SAFE_BEFORE)
            } else if (g.chosenPeril >= 1f) stats.meeting(Met.STORM_DEAD_WALKED_IN)
        }
    }

    /** A crossing of open water on [path] drowns some of [g], the more the nearer the strait is to all they can swim. */
    private fun crossWater(g: HexGroup, path: HexArray) {
        for (i in 0 until path.size - 1) {
            val gapKm = seaGap(path[i], path[i + 1]); if (!gapKm.isFinite()) continue
            val risk = Hazards.drowning(g.species, gapKm)
            val lostA = binomial(g.adults, risk, rnd); val lostY = binomial(g.young, 2f * risk, rnd)
            adultsDied(g, lostA, rnd); g.young -= lostY
            // (The drowned wash up on the far shore.)
            small.deposit(DeadPool.CARRION, g.place, Kg((lostA + HexFauna.YOUNG_WEIGHT * lostY) * g.species.massKg))
            if (lostA + lostY > 0) stats.deaths.merge(Tally.of(g.species, DeathCause.DROWNED_CROSSING), lostA + lostY, Int::plus)
            stats.meeting(Met.Of.SEA_CROSSINGS, g.species.name)
        }
    }


    /** The groups that merged into another in the last step (gone from [groups]), with their numbers when they did ([HexGroup.mergedSize]). */
    @Transient val merged = ArrayList<HexGroup>()
    /** The worn ways between hexes ([PathWear]; saves from before it was split out kept them here as paths). */
    @field:MovedInto("paths") val wear = PathWear(hex)
    /**
     * Sea crossings: for each coastal land hex, the land hexes across a strait (one or two hexes of
     * sea) and the open water between, km. Swimmers that can cover it may cross, at a great effort
     * and a risk of drowning; for the rest the sea is a wall.
     */
    @delegate:Transient val seaLinks: Array<HexArray> by lazy { links().to }
    @delegate:Transient val seaGaps: Array<FloatArray> by lazy { links().gapKm }
    /** For each hex, the hexes whose main river flows into it: the ways up a river that boats travel ([boatEdges]). */
    @delegate:Transient val upstream: Array<HexArray> by lazy { upstreamOf(land.hydro.down, hex) }
    /** Each core's working arrays for the searches of the ground ([reachOf]). */
    /** For each hex, the hexes across the sea from it ([to]) and the open water to each ([gapKm]). */
    class SeaCrossings(val to: Array<HexArray>, val gapKm: Array<FloatArray>)
    @Transient private var linksMade: SeaCrossings? = null
    private fun links(): SeaCrossings = linksMade ?: run {
        val to = Array(hex.size) { HexArray.EMPTY }; val gap = Array(hex.size) { FloatArray(0) }
        for (a in hex.all) {
            if (hex.heart[a] < 0 || (0 until 6).none { d -> val b = hex.neighbour(a, d); !b.none && hex.heart[b] < 0 }) continue
            val found = LinkedHashMap<Hex, Float>()
            var ring = (0 until 6).mapNotNull { d -> hex.neighbour(a, d).takeIf { !it.none && hex.heart[it] < 0 } }; val seen = HashSet(ring + a)
            repeat(SEA_HEXES) {
                val next = ArrayList<Hex>()
                for (w in ring) for (d in 0 until 6) {
                    val b = hex.neighbour(w, d); if (b.none || !seen.add(b)) continue
                    if (hex.heart[b] < 0) next += b
                    else if ((0 until 6).none { e -> hex.neighbour(a, e) == b }) found[b] = (hex.crowFliesKm(a, b) - hex.hexKm).toFloat().coerceAtLeast(1f)
                }
                ring = next
            }
            to[a] = found.keys.toHexArray(); gap[a] = found.values.toFloatArray()
        }
        SeaCrossings(to, gap).also { linksMade = it }
    }
    /** The open water between hexes [a] and [b], km, if a swimmer can cross from one to the other; else infinite. */
    fun seaGap(a: Hex, b: Hex): Float { val l = seaLinks[a]; for (i in l.indices) if (l[i] == b) return seaGaps[a][i]; return Float.POSITIVE_INFINITY }

    /** The worn paths read as a graph of landmarks and the legs between them. */
    val routes = HexRoutes(this)




    /** Head count of each kind in each place this week, and each species' slot in [kinds]. */
    internal val headsHere by lazy { Array(kinds.size) { IntArray(n) } }
    internal val peopleSlot by lazy { kinds.indexOfFirst { it.human } }
    /**
     * Resident kinds that dig up a band's cache where they are about: those strong enough to break into it (50 kg and
     * more) that root for a fifth or more of their food.
     */
    internal val cacheDiggers by lazy { fauna.kinds.indices.filter { fauna.kinds[it].massKg >= 50f && fauna.kinds[it].diet.roots >= 0.2f } }
    /** Each catalogue kind's slot among the group [kinds], -1 for a kind that keeps no groups (so a wrong lookup fails, not reads kind 0); worked out afresh, not saved. */
    /**
     * Fills [into] with the danger the beasts of prey at each place are to people, kg: each kind's kg ([eachBeastOfPrey])
     * weighed by how readily it takes people ([Species.takesPeople]: a lion or a leopard in full, a wolf or a hyena in part,
     * a bear hardly, jackals and lynx not at all, as a band's stalking reckons them: [residentManEaters]); and with [people] the
     * bands' people too. (Olli 2026-12-05: all beasts of prey in full, jackals and bears two-thirds of them, read near 0.8
     * everywhere at the bands' x / (x + 3). Every beast lives as a resident since #822: until 2026-12-05 this summed only the
     * groups, so people read no beasts at all.)
     */
    private fun beastsKg(into: FloatArray, people: Boolean) {
        into.fill(0f)
        eachBeastOfPrey { s, p, kg -> into[p] += s.takesPeople * kg }
        if (people) for (g in groups) if (g.alive) into[g.place] += g.size * g.species.massKg
    }

    /** The beasts of prey's kg at each place by [BeastClass], each in full: those that take people and those that do not. */
    private fun beastClassKg(into: Array<FloatArray>) {
        for (a in into) a.fill(0f)
        eachBeastOfPrey { s, p, kg -> into[BeastClass.of(s).ordinal][p] += kg }
    }

    /** Calls [each] with every resident beast of prey, each place, and its kg there, the young at [HexFauna.YOUNG_WEIGHT] (none where there are none). */
    private inline fun eachBeastOfPrey(each: (Species, Int, Float) -> Unit) {
        for ((ki, s) in fauna.kinds.withIndex()) {
            if (!Catalogue.beastOfPrey(s)) continue
            val a = fauna.adults[ki]; val y = fauna.young[ki]
            for (p in 0 until n) { val d = a[p] + HexFauna.YOUNG_WEIGHT * y[p]; if (d > 0f) each(s, p, d * s.massKg * land.areaKm2[p]) }
        }
    }

    /** How the game people can take at [p] has changed over the last month, -1 (all gone) to 1 (all new): their [huntable] against a month ago. */
    internal fun gameTrend(p: Place): Float {
        val people = kindSlot[Catalogue.HUMAN.index]
        if (!gameBeforeKnown || people < 0) return 0f
        val now = huntable[people][p]; val before = peopleGameBefore[p]
        return if (now + before > 0f) (now - before) / (now + before) else 0f
    }

    /** Each kind's slot in [kinds], by its [Species.index]; -1 for a kind not kept in groups. */
    @delegate:Transient internal val kindSlot by lazy { IntArray(Catalogue.all.size) { i -> kinds.indexOfFirst { it.index == i } } }










    /**
     * Bands burn off the dry grass around their camps in the dry season: the burn greens up and draws
     * game (and the fire may spread with the wind).
     */
    @Part("people: burn off")
    private fun burnOff(weather: Weather) {
        for (g in groups) {
            if (!g.alive || !g.species.human) continue
            val p = g.place
            // (Dry enough by the same test that lets any fire take: a gate of its own, stricter, had kept bands from ever burning.)
            // (A week's chance; over a longer step, the chance it comes up in one of the step's ticks.)
            if (land.fire.canBurn(p, weather) && land.fire.burnt[p] < 0.1f &&
                drawn(DialSite.BURNING_OFF, g.band?.burnWill ?: 1f, rnd.nextFloat(), overTicks(BURN_OFF * (g.band?.burnWill ?: 1f))) { overTicks(BURN_OFF) }) {
                land.fire.ignite(p)
                stats.meeting(Met.BANDS_BURNED_OFF_GRASS)
            }
        }
    }



    /**
     * How big a group of [g]'s kind grows before it splits: a roaming band as its
     * ways of settling quarrels and its feasts hold it together ([mobileMost]); a band at home in its houses as far as the way it
     * settles quarrels lets a settled people decide together ([settledMost]). A strained belief is one more quarrel ([strained]).
     */
    internal fun maxSize(g: HexGroup): Int {
        val b = g.band ?: return g.species.maxGroupSize
        return strained(b, if (b.atHome) settledMost(g.species, b) else mobileMost(g.species, b))
    }

    /** The most a roaming band of kind [s] holds: its kind's most, by how its quarrels are settled ([heldBy]) and [Tradition.FEASTS] (held, not how keenly: [Band.feastKeen]), at most [BAND_MOST]. */
    private fun mobileMost(s: Species, b: Band): Int {
        val held = (s.maxGroupSize * heldBy(b).sizeTimes).toInt()
        return min(BAND_MOST, if (b.holds(Tradition.FEASTS)) (held * FEAST_SIZE).toInt() else held)
    }

    /**
     * The most a band at home in its houses holds: what its way of settling quarrels lets a settled people decide together
     * ([DisputeWay.settledMost]: leaving holds no more than a roaming band; elders and a headman more, Bandy 2004, Alberti 2014,
     * Johnson 1982), never less than it would hold roaming.
     */
    private fun settledMost(s: Species, b: Band) = max(mobileMost(s, b), heldBy(b).settledMost)

    /** A strained belief is one more quarrel: strained as far as it bears, a band holds together at half the size. */
    private fun strained(b: Band, size: Int) = if (tuning.rounds && b.strain > 0f) (size / (1f + b.strain / b.strainBorne())).toInt() else size

    /**
     * The size [g] holds without discord. A band past it begins to quarrel, and its households leave as forager households do,
     * for another camp or a camp of their own ([discord]); one past [maxSize] splits outright. Forager camps hold about 25-30
     * people and change members every few weeks, and they settle quarrels by leaving (Marlowe 2005, Woodburn 1982, Lee 1979;
     * consensus breaks down past about six households, Johnson 1982): a roaming band is easy at half its most. A band at home in
     * its houses is easier with what roaming foragers lack ([settledEase]): from its roaming easy size up to [SETTLED_EASY] of the
     * most its way of settling quarrels holds. All from memory, to check.
     */
    internal fun easySize(g: HexGroup): Int {
        val b = g.band ?: return g.species.maxGroupSize / 2
        if (!b.atHome) return maxSize(g) / 2
        val roaming = mobileMost(g.species, b) / 2f
        val settled = settledMost(g.species, b) * SETTLED_EASY
        return strained(b, (roaming + (settled - roaming) * settledEase(b)).toInt())
    }

    /**
     * How far band [b] at home has what lets a settled people live together without parting, 0..1 (Olli, 12 Nov 2026: settled
     * bands grow larger by their ways, buildings and things, not by dividing): houses, where people keep apart without leaving
     * (Wilson 1988); stores sealed away out of sight, with fewer quarrels over sharing (Woodburn 1982, Flannery 2002); a hall
     * the village built and gathers in (Adler and Wilshusen 1990); its rites held at its home, its dead buried there (Kuijt
     * 1996); feasts; and a raid lately, a reason to keep together (Roscoe). Each as [EASE_HOUSES] and the rest; estimates.
     */
    internal fun settledEase(b: Band): Float {
        if (!b.atHome) return 0f
        val h = b.houseHex
        var ease = EASE_HOUSES * min(1f, b.house)
        if (b.knowsSkill[Skill.SEALING]) ease += EASE_STORES
        ease += EASE_HALL * hallAt(h)
        if (b.rite.any { it >= 0 && hw.placeHex[it] == h }) ease += EASE_ANCESTORS
        if (b.holds(Tradition.FEASTS)) ease += EASE_FEASTS
        if (b.sinceRaided < ticksPerYear) ease += EASE_THREAT
        return min(1f, ease)
    }

    /** How far going to hex [h] brings band [g] toward its appointment, -1..1, in its month (0 otherwise). */
    internal fun appointPull(g: HexGroup, b: Band, month: Int, h: Hex, weather: Weather): Float {
        val own = ownAppointPull(g, b, month, h, weather)
        val sites = recruiters ?: return own
        if (tuning.recruiterSeen == 0 || !mayRecruit(g)) return own
        // The recruiters draw as an appointment does, all year, as strongly as [Tuning.recruiterPull] has it: the nearest site, how far going to [h] brings it there.
        val here = hw.placeHex[g.place]
        val site = sites.nearest(here); if (site.none || site == here) return own
        val pull = tuning.recruiterPull * toward(g, site, here, h, weather)
        return if (kotlin.math.abs(pull) > kotlin.math.abs(own)) pull else own
    }

    private fun ownAppointPull(g: HexGroup, b: Band, month: Int, h: Hex, weather: Weather): Float {
        val ap = b.appointment ?: return 0f
        val off = minOf(monthsFrom(ap.month, month), monthsFrom(month, ap.month))
        // The month before, it is on its way; without sky lore it also lingers a month after, the count being loose.
        val before = monthsFrom(month, ap.month) == 1
        val weight = when { off == 0 -> 1f; before -> 0.7f; off == 1 && !b.holds(Tradition.SKY_LORE) -> 0.5f; else -> return 0f }
        val here = hw.placeHex[g.place]
        // (By the going near it: [toward].)
        if (hex.crowFliesKm(here, ap.hex) <= hex.hexKm) return if (h == here) weight else 0f
        return weight * toward(g, ap.hex, here, h, weather)
    }

    /** The main kind of country of each place, as it is now ([inflation.world.HexCountry.kind]). */
    internal val biomeOfPlace: IntArray get() = land.country.kind
    /** A kind's usual group as an agent. */
    internal fun unitSize(s: Species) = s.groupSize





    /** A hunting party's fighting strength: weight, ferocity. */
    internal fun strength(g: HexGroup) = foragers(g) * g.species.massKg * ferocity(g)
    /** Those of [g]'s grown that go about together ([Species.foragingParty]). */
    internal fun foragers(g: HexGroup) = g.species.foragingParty.let { if (it > 0) min(it, g.adults) else g.adults }
    internal fun ferocity(g: HexGroup) = g.band?.ferocity(g.species) ?: g.species.ferocity




















    /**
     * Deaths [dying] (a share of [g] this week) in steps of the chance in a week's deaths: the spread of the share that dies
     * of a group of [g]'s size at the odds it lives under now (at least its kind's background). A difference within a step
     * is no more than chance and weighs as one unit of the rest of the score; one of many steps outweighs all of it.
     */
    internal fun survivalSteps(g: HexGroup, dying: Float) =
        Hazards.survivalSteps(dying, g.deathOdds, g.species.backgroundMortality * years, g.size.toFloat())



    /**
     * What place [p] drains from group [g] this week, as a share of its week's need (the unit the going
     * is reckoned in): the extra food it burns keeping warm in the cold its coat (or clothes, fire and
     * shelter) does not keep off ([coldNeed]), and what the biting insects cost it ([bitten]).
     */
    internal fun drain(g: HexGroup, p: Place, weather: Weather): Float {
        val s = g.species; val t = weather.temperature[p]
        val b = g.band
        return warmthNeed(s, b, p, weather, b?.let { fireAt(g, it, p) } ?: 0f, if (b != null) houseAt(g, p) else 0f, t) - 1f + bitten(s, p)
    }


    /**
     * The fire band [b] (group [g]) would keep camped at place [p]: its fire now; elsewhere the fire it keeps lit, as big
     * as the days it gives firewood now fetch there, and at least a cooking fire as far as the wood its hands can fetch
     * there feeds it ([hearthShare], as [fetchFuel] fetches it). (A band that had no wood at all this week counts on
     * keeping a fire lit where there is wood.)
     */
    internal fun fireAt(g: HexGroup, b: Band, p: Place): Float {
        if (p == g.place) return b.fire
        val lit = if (b.hearthWood > 0f) min(1f, b.fire / b.hearthWood) else 1f
        val here = campFuel(g); val there = fuelCover(p)
        val same = if (here > 0f) b.hearthWood * there / here else 0f
        return lit * max(same, hearthShare(there, g.size.toFloat() / forageHands(g)))
    }

    /**
     * The brush shelters band [b] (group [g]) would have camped at place [p], [km] off: its shelters now; elsewhere what it
     * puts up there in the days it had to spare, less the walk's days, as far as it aims to ([shelterReach]). (A band whose
     * walk takes its spare days sleeps in the open where it comes to: what being caught on the move in the cold costs.)
     * (Last week's spare days stand for this week's: an estimate.)
     */
    internal fun shelterAt(g: HexGroup, b: Band, p: Place, km: Float): Float {
        if (p == g.place) return b.shelter
        val people = g.adults.toFloat()
        if (people <= 0f) return 0f
        val left = max(0f, b.spareDays - moveDays(g, km) * forageHands(g))
        return shelterReach(b, people, 0f, b.shelterWill, left)
    }

    /** How far [g] camped at place [p] would be sheltered by houses there it may use (0 for none worth the name). */
    internal fun houseAt(g: HexGroup, p: Place) = housesAt(g, hw.placeHex[p]).takeIf { it > 0.05f } ?: 0f








    /** Time spent settling meetings, ns, over the run (for measuring the cost). */
    @Transient var meetNs = 0L
    /** The tick of the step a meeting now being held falls on ([neighboursMeet]; 0 for the rest): how fresh it is ([meetingFresh]). */
    /** How many meetings of the two bands the meeting now being held stands for ([neighboursMeet]; 1 for the rest): [meetChance]. */
    @Transient internal var meetTimes = 1
    /**
     * How many of the step's ticks the meeting now being held met in ([neighboursMeet]; 1 for the rest): the weekly model
     * folds a pair's meetings within a week into one, so what passes once a meeting week, as sickness ([passIllness]), passes this often.
     */
    @Transient internal var meetTicks = 1
    @Transient internal var meetTick = 0




}

/** How well band [b] knows the plants of hex [h]'s country (its places' kinds as they are now, by area): [PLANT_FLOOR] for a stranger to 1. */
internal fun GroupWorld.plantKnow(b: Band, h: Hex): Float {
    var s = 0f; var w = 0f
    for (p in hw.placeList(h)) { val a = land.areaKm2[p]; s += a * b.plants[Biome.entries[land.country.kind[p]]]; w += a }
    return PLANT_FLOOR + (1f - PLANT_FLOOR) * (if (w > 0f) s / w else 0f)
}

/** A week's gathering in hex [h] teaches band [b] its country's plants (its places' kinds as they are now, by area). */
internal fun GroupWorld.learnPlants(b: Band, h: Hex) {
    var w = 0f
    for (p in hw.placeList(h)) w += land.areaKm2[p]
    if (w <= 0f) return
    for (p in hw.placeList(h)) { val k = Biome.entries[land.country.kind[p]]; b.plants[k] += overTicks(PLANT_LEARN * land.areaKm2[p] / w) * (1f - b.plants[k]) }
}

