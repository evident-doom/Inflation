package inflation.ecology

import inflation.ecology.trace.*
import inflation.world.runPhases
import inflation.world.Phase
import inflation.world.Hex
import inflation.world.get
import inflation.world.set

import inflation.Books
import kotlin.math.min
import inflation.StockName
import inflation.Stocks
import inflation.Tuning
import inflation.world.Date
import inflation.world.Eruptions
import inflation.world.HexLand
import inflation.world.HexMap
import inflation.world.HexWorld
import inflation.world.StepClock
import inflation.world.Weather
import inflation.world.World
import kotlin.math.exp

/**
 * The whole hex model over a generated [world]: the hexes and their places, the weather on them,
 * water and plants, the soil and small life with the residents, and the packs and bands that
 * live as groups. One [step] is one week, always in the same order.
 */
class HexSim(
    val world: World,
    /** The kinds that live as groups (default: the hunting packs and people). */
    kinds: List<Species>? = null,
    /** Start the groups spread evenly over the land, wherever it suits them or not. */
    uniformStart: Boolean = false,
    /** The run's settings (by default as the config file gives them). */
    tuning: Tuning = Tuning.config,
) {
    val cfg = world.config
    val hex = HexMap(world)
    val hw = HexWorld(world, hex)
    val weather = Weather(hw.weatherPlaces(cfg), cfg, tuning).also { it.begin(tuning.startDay) }
    val land = HexLand(hw, cfg.seed, tuning)
    /** The week's tallies for the reports ([WeekStats]), shared by the residents and the groups like the books; not saved. */
    @Transient val stats = WeekStats()
    /** The length of the step the slow parts take, in ticks of [WorldConfig.daysPerStep] ([inflation.Tuning.stepDays]); not saved. */
    @Transient val clock = StepClock(cfg.daysPerStep)
    /**
     * Days each step covers ([inflation.Tuning.stepDays]; one tick when unset). A training world may set it before each step to
     * draw its steps' lengths ([inflation.learning.HexPpo.Player], `ppo.stepChoices`): a whole number of ticks that divides the year.
     */
    @Transient var stepDays = if (tuning.stepDays == 0) cfg.daysPerStep else tuning.stepDays.also {
        require(it % cfg.daysPerStep == 0) { "t.stepDays is $it: a whole number of ${cfg.daysPerStep}-day ticks" } }
        set(v) { require(v >= cfg.daysPerStep && v % cfg.daysPerStep == 0 && Date.DAYS_PER_YEAR % v == 0) { "a step of $v days: a whole number of ${cfg.daysPerStep}-day ticks that divides the year" }; field = v }
    /** Steps in a year at [stepDays]: what a run of so many years takes. */
    val stepsPerYear: Int get() = Date.stepsPerYear(stepDays)
    val fauna = HexFauna(hw, land, clock, stats)
    val groups = HexGroups(hw, land, fauna, cfg.seed, kinds, uniformStart)
    /** Volcanoes erupting at their own rates; the ash falls downwind on the places. */
    val eruptions = Eruptions(world.grid, world.volcanoes, cfg.seed)
    /** The place each fine cell lies in (-1 for none), for where ash falls: made at the first eruption. */
    private val cellPlace by lazy { IntArray(world.grid.size) { -1 }.also { cp -> for (p in hw.placeCells.indices) for (c in hw.placeCells[p]) cp[c] = p } }
    private val ashKeep = exp(-cfg.daysPerStep / 720.0).toFloat()
    /** The books of water and matter (see [Books]), when kept: set before the first step to keep them. */
    var books: Books? = null
        set(b) { field = b; land.books = b; b?.keep(stocks()) }

    init { if (Books.ON) books = Books() }

    // (Diagnostic, stateHashes=Y.M-Y.M (years and months as the census counts them, both ends kept): after every phase in
    // that span, a line of each saved field's CRC ([HexSnapshot.fingerprints]); two runs that should repeat are compared
    // line by line to find the first phase where they part.)
    init {
        inflation.Config.string(inflation.Config.Key.STATE_HASHES)?.let { span ->
            val (a, b) = span.split('-').map { e -> e.split('.').let { it[0].toLong() * 12 + it[1].toLong() } }
            var n = 0
            PhaseWatch.after = { phase ->
                val d = weather.date; val ym = d.year * 12 + d.month
                // (On for the next step's foraging too, while still in the span: [ForageDigest].)
                ForageDigest.parties = if (ym in a..b) ForageDigest.parties ?: java.util.concurrent.ConcurrentLinkedQueue() else null
                if (ym in a..b) println("state hash ${n++} day ${d.absoluteDay} y${d.year} m${d.month} after '$phase': " +
                    HexSnapshot.fingerprints(this).joinToString(" ") { (k, v) -> "$k=%08x".format(v) })
            }
        }
        // (Diagnostic nanWatch=ID@Y.M: from that month on, after every phase, the fields of group ID and its band that are
        // not finite ([notFinite]), each time they change; to find the phase where a NaN first enters a band.)
        inflation.Config.string(inflation.Config.Key.NAN_WATCH)?.let { spec ->
            val (idText, at) = spec.split('@')
            val id = idText.trim().toInt()
            val from = at.split('.').let { it[0].toLong() * 12 + it[1].toLong() }
            val before = PhaseWatch.after
            var last = ""
            PhaseWatch.after = { phase ->
                before?.invoke(phase)
                val d = weather.date
                if (d.year * 12 + d.month >= from) {
                    val g = groups.groups.firstOrNull { it.id == id }
                    val now = if (g == null) "gone" else "band ${g.band?.let { notFinite(it) } ?: "-"}; group ${notFinite(g)}"
                    if (now != last) { println("nan watch day ${d.absoluteDay} $d after '$phase': group $id $now"); last = now }
                }
            }
        }
    }

    /** Every stock of water and matter in the model, as each part names them (the books start from them as the first step finds them, after a save is loaded). */
    fun stocks(): Stocks = Stocks().also { s ->
        val n = land.n
        s.add(Books.Stuff.WATER, StockName.SNOW, weather.snowpack) { var sum = 0.0; for (p in 0 until n) sum += weather.snowpack[p] / 1000.0 * land.areaM2[p]; sum }
        land.hydro.listStocks(s)
        land.plants.listStocks(s)
        fauna.listStocks(s)
        groups.listStocks(s)
    }

    /** The tick, in order: the weather and what falls from the sky, the water and plants ([HexLand.phases]). */
    @Transient val tickPhases: List<Phase> = PhaseWatch.watched(listOf(
        Phase("weather") { weather.step(); bookSnow() },
        Phase("ash and eruptions") { fallingAsh() },
    ) + land.phases)

    /** The slow parts of a step, in order, once a step whatever its length: the residents and small life ([HexFauna.phases]), and the groups ([HexGroups.phases]). */
    @Transient val slowPhases: List<Phase> = PhaseWatch.watched(listOf(Phase("people: herds for the beasts") { fauna.keptAt = groups.herdsForBeasts(); groups.fillPackGame() })) +
        PhaseWatch.watched(fauna.phases + groups.phases)
    /** [HexGroups.phases], as [slowPhases] has them (watched by the diagnostics, [PhaseWatch]). */
    @Transient private val groupPhases: List<Phase> = slowPhases.takeLast(groups.phases.size)

    /** Of [slowPhases], the residents' and small life's (with the herds they may raid): all but the groups'. */
    @Transient private val residentPhases: List<Phase> = slowPhases.dropLast(groups.phases.size)

    /** The whole step, in order ([tickPhases], then [slowPhases]): at one tick a step, the week. */
    @Transient val phases: List<Phase> = tickPhases + slowPhases

    /**
     * One step: the ticks it covers ([tickPhases] each tick), then the slow parts once ([slowPhases]) over the step's
     * [StepClock.days]. At one tick a step ([inflation.Tuning.stepDays] unset), the week as it always was.
     */
    fun step() {
        // (What changed between steps, as a save loaded into the world or the viewer's hand, is charged to that.)
        books?.check("between steps")
        stats.clear(); fauna.bornThisWeek.fill(0.0); fauna.eggsTakenThisWeek.fill(0.0)
        clock.days = stepDays
        weather.beginStep(); land.fire.beginStep()
        // (Over a step of several ticks the residents and small life take each tick as
        // a week of their own, right after it, as at one tick a step; the groups take the step whole. The land hands each tick
        // over as a step of one ([HexLand.firstTick], [HexLand.lastTick]); so the groups see only the last tick's fires and
        // runoff. At one tick a step, as before.)
        val perTick = clock.ticks > 1
        // (t.residentDays: the residents take that many days at a time, at the first tick of each span, by its weather.)
        val rd = land.tuning.residentDays
        val span = (rd / clock.tickDays).let { m -> if (m > 1 && rd % clock.tickDays == 0) m else 1 }
        // (A span as long as the step or longer: the residents take the step whole, after its ticks, with the groups, by the
        // step's weather settled ([Weather.settleStep]: its mean air, and each tick's for the odds of cold and heat,
        // [Weather.overTicks]). A span inside the ticks sees only its first tick's air: a 60-day span
        // there cut gazelle cold deaths from 1.34M to 0.30M in ten years (span777).)
        val whole = perTick && rd >= clock.days
        repeat(clock.ticks) { i ->
            land.firstTick = perTick || i == 0; land.lastTick = perTick || i == clock.ticks - 1
            runPhases(tickPhases, weather, books)
            if (perTick && !whole) { if (i % span == 0) { val d = clock.days; clock.days = clock.tickDays * min(span, clock.ticks - i)
                try { runPhases(residentPhases, weather, books) } finally { clock.days = d } } }
        }
        land.firstTick = true; land.lastTick = true
        // (And the step's fires whole, all its ticks': [HexFires.settleStep].)
        land.fire.settleStep(clock.ticks)
        // (The slow parts read the step's weather whole: its mean air, all that fell and melted, and the coldest tick.)
        weather.settleStep()
        // (Their date is the step's start and a tick, as at one tick a step, not its end: [Weather.slowParts].)
        weather.slowParts { runPhases(if (perTick && !whole) groupPhases else slowPhases, weather, books) }
        // (The carrion held for the groups and left goes back on the ground: [HexSmallLife.groupCarrion].)
        fauna.small.settleGroupCarrion()
    }

    /** Snow falls in the cold; the melt goes to the soil, booked again there as it comes in. */
    private fun bookSnow() {
        val b = books ?: return
        var fell = 0.0; var melt = 0.0
        for (p in 0 until land.n) {
            fell += weather.snowfall(p) / 1000.0 * land.areaM2[p]
            melt += weather.meltwater[p] / 1000.0 * land.areaM2[p]
        }
        b.flow(Books.Stuff.WATER, "snowfall", fell); b.flow(Books.Stuff.WATER, "snowmelt (to the soil)", -melt)
    }

    /** Ash on the ground weathers into the soil over about two years; eruptions lay fresh ash, and a great one's veil cools the whole region for a couple of years. */
    private fun fallingAsh() {
        for (p in 0 until land.n) if (land.plants.ash[p] > 0f) land.plants.ash[p] = if (land.plants.ash[p] < 0.05f) 0f else land.plants.ash[p] * ashKeep
        val now = eruptions.step(weather.date, cfg.daysPerStep, wind = { c ->
            val p = hw.firstPlaceIn(hex.owner[c])
            if (p.none) 1f to 0f else weather.windEast(p.i) to weather.windSouth(p.i)
        }) { c, mm -> val p = cellPlace[c]; if (p >= 0) land.plants.ash[p] += mm / hw.placeCells[p].size }
        for (e in now) weather.volcanicForcing(e.vei, e.volcano.x, e.volcano.y)
    }
}

/**
 * Diagnostic hook run after every phase of the step: null unless a diagnostic sets it (stateHashes, nanWatch: [HexSim]),
 * and then the phases are built [watched]. (Kept out of the world's own phase runner, whose code keys the saved worlds.)
 */
internal object PhaseWatch {
    @JvmField var after: ((String) -> Unit)? = null
    /** [phases] each followed by [after], when a diagnostic has set it before the step's phases are built; else as they are. */
    fun watched(phases: List<Phase>): List<Phase> =
        if (after == null) phases else phases.map { p -> Phase(p.name) { w -> p.run(w); after?.invoke(p.name) } }
}
