package inflation.tools.fauna

import inflation.ecology.foodScale
import inflation.ecology.hidingShare
import inflation.ecology.huntedOdds
import inflation.ecology.HexGroup
import inflation.ecology.searchedAtLeast
import inflation.ecology.HUNGER_CASES
import inflation.ecology.REGION_CUSTOMS_APART
import inflation.ecology.STYLE_TRAITS
import inflation.ecology.REGION_UNDERSTOOD
import inflation.ecology.cultureRegions
import inflation.ecology.keptDays
import inflation.ecology.customsOff
import inflation.ecology.HexFood.FieldFate
import inflation.ecology.climateSuits
import inflation.ecology.monthFit
import inflation.ecology.set
import inflation.ecology.get
import inflation.ecology.PlantFrom
import inflation.ecology.usualAt
import inflation.ecology.youngKg
import inflation.world.Hex
import inflation.Par
import inflation.StockName
import inflation.Stocks
import inflation.ecology.Activity
import inflation.ecology.trace.SaltCount
import inflation.ecology.trace.SaltFlow
import inflation.ecology.trace.SaltWhere
import inflation.ecology.trace.saltCountKey
import inflation.ecology.GIVEN_OF
import inflation.ecology.GivenCount
import inflation.ecology.givenKey
import inflation.ecology.OrnamentFlow
import inflation.ecology.ornamentFlowKey
import inflation.ecology.LabourCount
import inflation.ecology.labourKey
import inflation.ecology.CeremonyCount
import inflation.ecology.ceremonyKey
import inflation.ecology.trace.saltFlowKey
import inflation.ecology.Catalogue
import inflation.ecology.trace.Met
import inflation.ecology.CustomsPart
import inflation.ecology.RiteWalk
import inflation.ecology.livelihood
import inflation.ecology.Band
import inflation.ecology.withKinds
import inflation.ecology.fuelCover
import inflation.ecology.Livelihood
import inflation.ecology.homesApart
import inflation.ecology.Regard
import inflation.ecology.pressure
import inflation.ecology.livesFixed
import inflation.ecology.hexSuit
import inflation.ecology.bandPeopleByHex
import inflation.ecology.hexFood
import inflation.ecology.FaunaKind
import inflation.ecology.PlaceMemory
import inflation.ecology.FRIEND_TIE
import inflation.ecology.Mind
import inflation.ecology.PlanTier
import inflation.ecology.ForeseenBin
import inflation.ecology.Warn
import inflation.ecology.WarnBin
import inflation.ecology.WarnDeaths
import inflation.ecology.WARN_LAGS
import inflation.ecology.WARN_STATE
import inflation.ecology.warnShare
import inflation.ecology.trace.LarderMove
import inflation.ecology.trace.StoreFlow
import inflation.ecology.trace.MOVE_WEEKS
import inflation.ecology.trace.MOVES_LATELY_WEEKS
import inflation.ecology.trace.HUNGRY_BEFORE
import inflation.world.Season
import inflation.ecology.DeathCause
import inflation.ecology.trace.Tally
import inflation.ecology.VillageFlow
import inflation.ecology.HexGeography
import inflation.ecology.Fed
import inflation.ecology.HexFauna
import inflation.ecology.trace.TallyKey
import inflation.ecology.MoveTerm
import inflation.ecology.MOVE_TRACE_WEEKS
import inflation.ecology.RECKON_JUDGED
import inflation.ecology.RECKON_SUMS
import inflation.ecology.Reckoned
import inflation.ecology.ReckonTerm
import inflation.ecology.MOVE_TRACE_MOVES
import inflation.ecology.MOVE_TRACE_SUMS
import inflation.ecology.MOVE_TRACE_LEADS
import inflation.world.get
import inflation.ecology.HexSim
import inflation.ecology.Skill
import inflation.ecology.Built
import inflation.ecology.Tool
import inflation.ecology.wellReachM
import inflation.ecology.hallAt
import inflation.ecology.Species
import inflation.ecology.Store
import inflation.ecology.Stuck
import inflation.world.Biome
import inflation.world.Date
import kotlin.math.abs
import java.util.Random
import inflation.world.set
import inflation.world.Place
import inflation.ecology.seedCornIn
import inflation.ecology.Thresholds
import inflation.ecology.Food
import inflation.ecology.bandLiving
import inflation.ecology.birthSpacing
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt
import inflation.ecology.GATHER_KM
import inflation.ecology.Language
import inflation.ecology.Tradition
import inflation.ecology.BurialWay
import inflation.ecology.DisputeWay
import inflation.world.Height

/**
 * The model as it stands, over the whole map: each method prints one or a few lines of a fauna check's
 * report. Some read and clear a ledger the model keeps for checks ([printCoastAndInland] the residents'
 * food sources, [printChoices] the groups' plan counts), so each is called once a year.
 */
class Census(internal val sim: HexSim) {
    init { sim.stats.census = true; sim.stats.bandSplits = true }

    internal val hw = sim.hw
    internal val hex = sim.hex
    internal val land = sim.land
    internal val fauna = sim.fauna
    internal val groups = sim.groups
    internal val weather get() = sim.weather
    /** The named features of the country, told once (they are the land as the world made it). */
    private var featuresTold = false

    /** Each place's main kind of country, as the most of its cells. */
    private val biomeOf: IntArray get() = land.country.kind

    /** Animals of resident kind [k] at place [pl] (adults and young). */
    /**
     * What sets each plant-eating resident's numbers in the kinds of country where most of them live (any with a tenth of
     * them or more): its heads a km² there; the crowding ceiling it is held against ([inflation.ecology.HexFauna.usualAt]:
     * its usual numbers, times the food there ([inflation.ecology.HexFauna.foodScale]) and the cover it hides in
     * ([inflation.ecology.HexFauna.hidingShare])); how many times that ceiling it stands at; how well fed; and the share
     * of its grown the hunters and parties would kill in a year at this week's odds ([inflation.ecology.huntedOdds]).
     * All head-weighted over the country's places. (Olli 2026-11-23: one density by country hides what sets it.)
     */
    private fun printWhatSetsNumbers() {
        val kinds = inflation.world.Biome.entries
        val perYear = groups.stepsPerYear.toDouble()
        println("     what sets the plant-eaters' numbers, by country (heads a km²; ceiling a km² = usual x food x cover; heads against it; fed; hunted a year): " +
            fauna.kinds.indices.filter { !fauna.kinds[it].carnivore }.mapNotNull { k ->
                val nb = kinds.size
                val area = DoubleArray(nb); val heads = DoubleArray(nb); val ceil = DoubleArray(nb); val food = DoubleArray(nb); val cover = DoubleArray(nb)
                val crowd = DoubleArray(nb); val fed = DoubleArray(nb); val hunted = DoubleArray(nb)
                val fk = inflation.ecology.FaunaKind(k)
                for (pl in 0 until land.n) {
                    val b = land.country.kind[pl]; val ar = land.areaKm2[pl].toDouble(); area[b] += ar
                    val r = residents(k, pl); if (r <= 0.0) continue
                    val p = inflation.world.Place(pl); val u = fauna.usualAt(k, p).toDouble()
                    heads[b] += r; ceil[b] += r * u; food[b] += r * fauna.foodScale(k, p); cover[b] += r * fauna.hidingShare(k, p)
                    crowd[b] += r * (if (u > 0.0) r / ar / u else 0.0); fed[b] += r * fauna.fed[k][pl]
                    hunted[b] += r * (1.0 - Math.pow((1.0 - fauna.huntedOdds(fk, p, false).toDouble()).coerceIn(0.0, 1.0), perYear))
                }
                val all = heads.sum(); if (all <= 0.0) return@mapNotNull null
                val parts = (0 until nb).filter { heads[it] >= 0.1 * all }.sortedByDescending { heads[it] }.joinToString("; ") { b ->
                    val h = heads[b]
                    "%s %.2f: ceiling %.2f (food %.2f, cover %.2f), at %.2f, fed %.2f, hunted %.0f%%".format(kinds[b].label, h / area[b].coerceAtLeast(1e-9),
                        ceil[b] / h, food[b] / h, cover[b] / h, crowd[b] / h, fed[b] / h, 100.0 * hunted[b] / h) }
                "${fauna.kinds[k].name} [$parts]"
            }.joinToString(", "))
    }

    /**
     * The resident hunters against their game, by kind of country, since the last census: the plant-eaters' kg a km² (grown,
     * and young at their weight), each hunter's heads a km² and the kg a km² of game it killed there in the year, and all the
     * kills as the share of the game's weight a year. (Olli 2026-11-24: what the hunters do on the steppe.)
     */
    private fun printKillsByCountry() {
        val biomes = inflation.world.Biome.entries; val nb = biomes.size
        val area = DoubleArray(nb); val game = DoubleArray(nb)
        val hunters = fauna.kinds.indices.filter { fauna.kinds[it].carnivore }
        val heads = Array(fauna.kinds.size) { DoubleArray(nb) }
        for (pl in 0 until land.n) {
            val b = land.country.kind[pl]; val ar = land.areaKm2[pl].toDouble(); area[b] += ar
            for (k in fauna.kinds.indices) {
                val s = fauna.kinds[k]
                if (s.carnivore) heads[k][b] += residents(k, pl)
                else game[b] += ar * (fauna.adults[k][pl] * s.massKg + fauna.young[k][pl] * fauna.youngKg(k)).toDouble()
            }
        }
        val killed = Array(fauna.kinds.size) { k -> DoubleArray(nb) { b -> fauna.killedKgByCountry[k * nb + b].sumThenReset() } }
        println("     hunters and their game, by country (game kg/km²; each hunter heads/km² and kg/km² it killed this year; kills as share of the game a year): " +
            (0 until nb).filter { area[it] >= 0.05 * area.sum() }.joinToString("; ") { b ->
                val all = hunters.sumOf { killed[it][b] }
                "%s game %.0f, %s, all %.0f%%".format(biomes[b].label, game[b] / area[b], hunters.filter { heads[it][b] > 0.0 || killed[it][b] > 0.0 }.joinToString(", ") { k ->
                    "%s %.4f/%.1f".format(fauna.kinds[k].name, heads[k][b] / area[b], killed[k][b] / area[b]) }, 100.0 * all / game[b].coerceAtLeast(1e-9))
            })
    }

    private fun residents(k: Int, pl: Int) = ((fauna.adults[k][pl] + fauna.young[k][pl]) * land.areaKm2[pl]).toDouble()

    /** How well this month's climate suits each kind where its groups are, by head count. */
    fun fit() = groups.kinds.joinToString(", ") { s ->
        val gs = groups.groups.filter { it.alive && it.species == s }
        val heads = gs.sumOf { it.size }.coerceAtLeast(1)
        "%s %.2f".format(s.name, gs.sumOf { it.size * fauna.monthFit(s, it.place, weather.date.month).toDouble() } / heads)
    }

    /** How much of the land each kind's climate suits at all, and how strongly its groups feel drawn elsewhere. */
    fun drawn() = groups.kinds.withIndex().joinToString(", ") { (k, s) ->
        val gs = groups.groups.filter { it.alive && it.species == s }
        val pull = gs.sumOf { groups.bearings.strength(k, hw.placeHex[it.place]).toDouble() } / gs.size.coerceAtLeast(1)
        val good = (0 until fauna.n).sumOf { p -> if (fauna.climateSuits(s, Place(p)) > 0.8f) land.areaKm2[p].toDouble() else 0.0 } / land.areaKm2.sum()
        "%s %.0f%% / %.2f".format(s.name, 100 * good, pull)
    }

    /** The model's stocks, listed once. */
    private val stocks by lazy { sim.stocks() }

    /** Where the matter is: each pool over the whole map, thousand tonnes (as the books count it). */
    fun budget(): String {
        val m = stocks.matter()
        fun v(name: StockName) = m[name.label] ?: 0.0
        return "plants %.0f, litter %.0f, soil organic %.0f, carrion %.2f, small animals %.2f, resident animals %.2f, bands %.2f (thousand t)".format(
            v(StockName.PLANTS), v(StockName.LITTER), v(StockName.SOIL_ORGANIC_MATTER), v(StockName.CARRION), v(StockName.SMALL_ANIMALS), v(StockName.RESIDENT_ANIMALS), v(StockName.GROUPS))
    }

    /** By kind of country: its share of the land, forage, resident animals, hunters and people, per 1000 km². */
    fun printByCountry() {
        val bArea = DoubleArray(Biome.entries.size); val forage = DoubleArray(bArea.size); val res = DoubleArray(bArea.size)
        val huntersB = DoubleArray(bArea.size); val peopleB = DoubleArray(bArea.size)
        for (pl in 0 until land.n) {
            val b = biomeOf[pl]; val a = land.areaKm2[pl].toDouble()
            bArea[b] += a; forage[b] += (land.palatable[pl] * (land.plants.herb[pl] + land.plants.shrub[pl])) * a
            for (k in fauna.kinds.indices) res[b] += residents(k, pl)
        }
        for (gr in groups.groups) if (gr.alive) {
            val b = biomeOf[gr.place]
            if (gr.species.human) peopleB[b] += gr.size.toDouble() else huntersB[b] += gr.size.toDouble()
        }
        val total = bArea.sum()
        println("     by country (share of land: edible forage kg/m², residents / hunters / people per 1000 km²): " +
            Biome.entries.indices.filter { bArea[it] > 0.01 * total }.sortedByDescending { bArea[it] }.joinToString(", ") { b ->
            val k = 1000.0 / bArea[b]
            "%s %.0f%%: %.2f, %.0f / %.1f / %.1f".format(Biome.entries[b].label, 100 * bArea[b] / total,
                forage[b] / bArea[b], res[b] * k, huntersB[b] * k, peopleB[b] * k) })
    }

    /**
     * Residents by the sea against inland (a kind crowding the coast shows here), where their food came from this
     * year (clearing that ledger), and what they find there.
     */
    fun printCoastAndInland() {
        var coastA = 0.0; var inA = 0.0
        val coastN = DoubleArray(fauna.kinds.size); val inN = DoubleArray(fauna.kinds.size)
        for (pl in 0 until land.n) {
            val c = hw.coast[hw.placeHex[pl]]; val a = land.areaKm2[pl].toDouble()
            if (c) coastA += a else inA += a
            for (k in fauna.kinds.indices) { val v = residents(k, pl); if (c) coastN[k] += v else inN[k] += v }
        }
        println("     residents by the sea / inland, per km² (coast %.0f%% of land): ".format(100 * coastA / (coastA + inA)) +
            fauna.kinds.indices.joinToString(", ") { k -> "%s %.2f / %.2f".format(fauna.kinds[k].name, coastN[k] / coastA.coerceAtLeast(1.0),
                inN[k] / inA.coerceAtLeast(1.0)) })
        // (The hunters that hold ground by their game: the game they can catch lately and the heads it holds, the land's mean
        // and as their animals find it, against those there: [HexFauna.usualAt].)
        val byPrey = fauna.kinds.indices.filter { fauna.gameMean[it].isNotEmpty() }
        if (byPrey.isNotEmpty()) println("     ground by prey (prey of its size kg/km², heads it holds, heads there, per km²; land / where they are): " + byPrey.joinToString(", ") { k ->
            var a = 0.0; var g = 0.0; var u = 0.0; var h = 0.0; var gh = 0.0; var uh = 0.0
            for (pl in 0 until land.n) { val ar = land.areaKm2[pl].toDouble(); val m = fauna.gameMean[k][pl].toDouble().takeIf { !it.isNaN() } ?: 0.0
                val us = fauna.usualAt(k, inflation.world.Place(pl)).toDouble(); val r = residents(k, pl)
                a += ar; g += m * ar; u += us * ar; h += r; gh += m * r; uh += us * r }
            "%s %.0f / %.0f, %.4f / %.4f, %.4f".format(fauna.kinds[k].name, g / a, gh / h.coerceAtLeast(1e-9), u / a, uh / h.coerceAtLeast(1e-9), h / a) })
        printWhatSetsNumbers()
        printKillsByCountry()
        println("     residents fed from (fresh plants / prey and carrion / reserves, shares of need per animal this year): " +
            fauna.kinds.indices.joinToString(", ") { k ->
            val ff = fauna.fedFrom[k]; val h = ff[Fed.HEADS].sum().coerceAtLeast(1e-9)
            "%s %.2f/%.2f/%.2f".format(fauna.kinds[k].name, ff[Fed.PLANTS].sum() / h, ff[Fed.ANIMAL].sum() / h, ff[Fed.RESERVES].sum() / h)
        })
        // (Plant-eaters only: a hunter's few berries are told in the line before.)
        println("     residents' plants by food (forage / fruit / fallen seed / roots and fallen mast, shares of need per animal this year): " +
            fauna.kinds.indices.filter { !fauna.kinds[it].carnivore }.joinToString(", ") { k ->
            val ff = fauna.fedFrom[k]; val h = ff[Fed.HEADS].sum().coerceAtLeast(1e-9)
            val fruit = ff[Fed.FRUIT].sum() / h; val under = ff[Fed.UNDERGROUND].sum() / h; val seed = ff[Fed.SEED].sum() / h
            "%s %.2f/%.2f/%.2f/%.2f".format(fauna.kinds[k].name, max(0.0, ff[Fed.PLANTS].sum() / h - fruit - seed - under), fruit, seed, under)
        })
        println("     residents' animal food (game killed / small prey / carrion and bones, shares of need per animal this year, before any surplus laid on): " +
            fauna.kinds.indices.filter { fauna.kinds[it].diet.let { d -> d.meat + d.smallPrey + d.carrion > 0f } }.joinToString(", ") { k ->
            val ff = fauna.fedFrom[k]; val h = ff[Fed.HEADS].sum().coerceAtLeast(1e-9)
            "%s %.2f/%.2f/%.2f".format(fauna.kinds[k].name, ff[Fed.MEAT].sum() / h, ff[Fed.SMALL_PREY].sum() / h, ff[Fed.CARRION].sum() / h)
        })
        println("     residents' carrion eaten / need (thousand t this year): " +
            fauna.kinds.indices.filter { fauna.kinds[it].diet.carrion > 0f }.joinToString(", ") { k ->
            val ff = fauna.fedFrom[k]; "%s %.1f / %.1f".format(fauna.kinds[k].name, ff[Fed.CARRION_KG].sum(), ff[Fed.NEED_KG].sum()) })
        // (The fallen seed each kind ate, kept for [printFallenSeed], which comes after the tallies are cleared.)
        seedKgByKind = fauna.kinds.indices.associateWith { fauna.fedFrom[it][Fed.SEED_KG].sum() }.filterValues { it > 0.0 }
        for (ff in fauna.fedFrom) for (a in ff) a.reset()
        // (Trace: where the carrion came from and went this year, thousand t: [inflation.ecology.CarrionFlow].)
        val cf = fauna.small.carrionFlow
        println("     carrion flow (thousand t this year): " + inflation.ecology.CarrionFlow.entries.joinToString(", ") { f ->
            var t = 0.0; val a = cf[f.ordinal]; for (pl in 0 until land.n) t += a[pl] * land.areaKm2[pl]
            "%s %.1f".format(f.label, t) })
        for (a in cf) a.fill(0.0)
        println("     residents held hungry with no better place next door (share of head-weeks this year / of those at a closed border / most in one week): " +
            fauna.kinds.indices.filter { fauna.stuck[it][Stuck.HEADS.ordinal] > 0.0 }.joinToString(", ") { k ->
            val st = fauna.stuck[k]; val h = st[Stuck.HEADS.ordinal]
            "%s %.0f%% / %.0f%% / %.0f%%".format(fauna.kinds[k].name, 100 * st[Stuck.STUCK.ordinal] / h,
                100 * st[Stuck.AT_EDGE.ordinal] / st[Stuck.STUCK.ordinal].coerceAtLeast(1e-9), 100 * st[Stuck.PEAK.ordinal])
        })
        for (st in fauna.stuck) st.fill(0.0)
        // What they find there: edible forage, how green, how well the deer fed, how far water is.
        fun mean(f: (Int) -> Double, c: Boolean) = (0 until land.n).filter { hw.coast[hw.placeHex[it]] == c }.let { ps ->
            ps.sumOf { f(it) * land.areaKm2[it] } / ps.sumOf { land.areaKm2[it].toDouble() }.coerceAtLeast(1.0) }
        fun both(f: (Int) -> Double) = arrayOf(mean(f, true), mean(f, false))
        val roe = fauna.kinds.indexOf(Catalogue.DEER)
        val forage = both { (land.palatable[it] * (land.plants.herb[it] + land.plants.shrub[it])).toDouble() }
        val green = both { land.plants.green[it].toDouble() }
        val roeFed = if (roe >= 0) both { fauna.fed[roe][it].toDouble() } else arrayOf(0.0, 0.0)
        val water = both { land.drink.waterKm[it].toDouble() }
        val temperature = both { weather.temperature[it].toDouble() }
        println("     the sea / inland: edible forage %.3f / %.3f kg/m², green %.2f / %.2f, deer fed %.2f / %.2f, water %.1f / %.1f km, temperature %.1f / %.1f °C".format(
            forage[0], forage[1], green[0], green[1], roeFed[0], roeFed[1], water[0], water[1], temperature[0], temperature[1]))
    }

    /** Paths: how many ways are worn, and whether they gather where the going is hard (broken ground, rivers). */
    fun printPaths() {
        val worn = hex.all.filter { groups.wear.at(it) > 0.3f }
        val rug = { h: Hex -> hw.firstPlaceIn(h).takeIf { !it.none }?.let { land.ruggedness[it] } ?: 0f }
        val landHexes = hex.all.filter { hw.land[it] > 0.5f }
        println("     paths: %d hexes with a worn path (%.1f%% of land); ruggedness where worn %.2f against %.2f overall; mean wear %.3f".format(
            worn.size, 100.0 * worn.size / landHexes.size.coerceAtLeast(1), worn.map { rug(it).toDouble() }.average().takeIf { !it.isNaN() } ?: 0.0,
            landHexes.map { rug(it).toDouble() }.average(), groups.wear.paths.average()))
        val (fw, fa) = groups.routes.fordShare()
        println("     routes: %s; worn ways crossing rivers %.1f%% against %.1f%% of all borders".format(groups.routes.summary(), 100 * fw, 100 * fa))
        if (!featuresTold) { featuresTold = true; println("     features: " + HexGeography(hw).summary()) }
    }

    /**
     * What became of the mast since the last census, over all the land: what fell, and of it, shares eaten by people, by
     * the resident and roaming animals, by the small life (rodents, jays), and rotted or sprouted ([HexFood.mastLedger]);
     * with people's take a person-day. (Zeman et al. 2016: wild boar ate over 90% of a Moravian oak stand's acorns.)
     */
    fun printMast() {
        val l = groups.fauna.food.mastLedger.map { it.sumThenReset() }
        val fell = l[inflation.ecology.HexFood.MastFate.FELL.ordinal]
        if (fell <= 0.0) return
        val people = groups.groups.filter { it.alive && it.band != null }.sumOf { it.size }.coerceAtLeast(1)
        fun pc(f: inflation.ecology.HexFood.MastFate) = 100.0 * l[f.ordinal] / fell
        println("     mast since the last census: fell %.0f t; eaten by people %.1f%%, animals %.1f%%, small life %.1f%%, birds %.1f%%; rotted %.1f%%; people's take %.3f kg a person-day".format(
            fell / 1000, pc(inflation.ecology.HexFood.MastFate.PEOPLE), pc(inflation.ecology.HexFood.MastFate.ANIMALS),
            pc(inflation.ecology.HexFood.MastFate.SMALL_LIFE), pc(inflation.ecology.HexFood.MastFate.BIRDS), pc(inflation.ecology.HexFood.MastFate.ROTTED),
            l[inflation.ecology.HexFood.MastFate.PEOPLE.ordinal] / people / inflation.DAYS_PER_YEAR))
        // (How far the places' crops this year differ by their weather ([inflation.ecology.HexFood.mastWeather]): the spread of its log.)
        val food = groups.fauna.food
        var w = 0.0; var m = 0.0; var m2 = 0.0
        for (i in 0 until food.n) { val a = groups.fauna.land.areaKm2[i].toDouble(); val x = kotlin.math.ln(food.mastWeather[i].coerceAtLeast(1e-6f).toDouble()); w += a; m += a * x; m2 += a * x * x }
        if (w > 0.0) { val mean = m / w; println("     mast by the weather this year: the places' crops spread %.2f in their log (sd), from %.2f to %.2f times the mean".format(
            kotlin.math.sqrt(kotlin.math.max(0.0, m2 / w - mean * mean)), food.mastWeather.minOrNull() ?: 1f, food.mastWeather.maxOrNull() ?: 1f)) }
    }

    /**
     * What became of the fallen seed since the last census, over all the land: what fell from the stalk and the ears, and of
     * it, shares eaten by the resident animals and by the small life (rodents, ground birds), sprouted and rotted, and what
     * lies now ([HexFood.seedLedger], [HexFood.fallenSeed]).
     */
    /** The fallen seed each resident kind ate since the census last read the residents' food, kg ([Fed.SEED_KG]). */
    private var seedKgByKind: Map<Int, Double> = emptyMap()

    fun printFallenSeed() {
        val food = groups.fauna.food
        val biomes = inflation.world.Biome.entries; val nb = biomes.size
        val fates = inflation.ecology.HexFood.SeedFate.entries
        val l = Array(fates.size) { f -> DoubleArray(nb) { b -> food.seedLedger[f * nb + b].sumThenReset() } }
        val byKind = seedKgByKind.also { seedKgByKind = emptyMap() }
        val fellAt = l[inflation.ecology.HexFood.SeedFate.FELL.ordinal]; val fell = fellAt.sum()
        if (fell <= 0.0) return
        val area = DoubleArray(nb); val lyingAt = DoubleArray(nb)
        for (p in 0 until land.n) { val b = land.country.kind[p]; area[b] += land.areaKm2[p]; lyingAt[b] += food.fallenSeed[p].toDouble() * land.areaM2[p] }
        fun pc(f: inflation.ecology.HexFood.SeedFate, b: Int? = null) =
            if (b == null) 100.0 * l[f.ordinal].sum() / fell else 100.0 * l[f.ordinal][b] / fellAt[b].coerceAtLeast(1e-9)
        println("     fallen seed since the last census: fell %.0f t; eaten by residents %.1f%% (%s), rodents %.1f%%, ground birds %.1f%%; sprouted %.1f%%, rotted %.1f%%; lying now %.0f t".format(
            fell / 1000, pc(inflation.ecology.HexFood.SeedFate.ANIMALS), byKind.entries.joinToString(", ") { (k, kg) -> "%s %.1f%%".format(fauna.kinds[k].name, 100.0 * kg / fell) },
            pc(inflation.ecology.HexFood.SeedFate.RODENTS), pc(inflation.ecology.HexFood.SeedFate.BIRDS), pc(inflation.ecology.HexFood.SeedFate.SPROUTED), pc(inflation.ecology.HexFood.SeedFate.ROTTED), lyingAt.sum() / 1000))
        // (By kind of country, those of a twentieth of the seed or more: kg/km² fallen, then the shares as above.)
        println("     fallen seed by country (fell kg/km²; eaten by residents, rodents, ground birds; sprouted, rotted %; lying now kg/km²): " +
            (0 until nb).filter { fellAt[it] >= 0.05 * fell }.sortedByDescending { fellAt[it] }.joinToString("; ") { b ->
                "%s %.0f; %.1f, %.1f, %.1f; %.0f, %.0f; %.0f".format(biomes[b].label, fellAt[b] / area[b], pc(inflation.ecology.HexFood.SeedFate.ANIMALS, b), pc(inflation.ecology.HexFood.SeedFate.RODENTS, b), pc(inflation.ecology.HexFood.SeedFate.BIRDS, b),
                    pc(inflation.ecology.HexFood.SeedFate.SPROUTED, b), pc(inflation.ecology.HexFood.SeedFate.ROTTED, b), lyingAt[b] / area[b]) })
    }

    /**
     * Kind by kind: where it lives (its three main kinds of country, against the land's), how well fed,
     * and how far groups went ([movedKm] this year).
     */
    fun printKindByKind(movedKm: Map<Species, Double>) {
        val landB = DoubleArray(Biome.entries.size); for (pl in 0 until land.n) landB[biomeOf[pl]] += land.areaKm2[pl].toDouble()
        fun top(byB: DoubleArray): String {
            val tot = byB.sum().coerceAtLeast(1e-9)
            return byB.indices.sortedByDescending { byB[it] }.take(3).filter { byB[it] > 0 }.joinToString(", ") {
                "%s %.0f%% (land %.0f%%)".format(Biome.entries[it].label, 100 * byB[it] / tot, 100 * landB[it] / landB.sum())
            }
        }
        println("kind by kind, at the end:")
        for (k in fauna.kinds.indices) {
            val s = fauna.kinds[k]; val byB = DoubleArray(landB.size); var fedW = 0.0; var n = 0.0
            for (pl in 0 until land.n) { val c = residents(k, pl); byB[biomeOf[pl]] += c; fedW += c * fauna.fed[k][pl]; n += c }
            println("  %-14s %8.0f | lives in: %s | fed %.2f | habitat wanted: cover %+.1f, rugged %+.1f, wet %+.1f".format(s.name, n, top(byB),
                fedW / n.coerceAtLeast(1.0), s.habitat.cover, s.habitat.rugged, s.habitat.wet))
        }
        for (s in groups.kinds) {
            val gs = groups.groups.filter { it.alive && it.species == s }
            val byB = DoubleArray(landB.size); for (gr in gs) byB[biomeOf[gr.place]] += gr.size.toDouble()
            val heads = gs.sumOf { it.size }.toDouble()
            println("  %-14s %8.0f in %d groups | lives in: %s | fed %.2f | moved %.0f km a year".format(s.name, heads, gs.size, top(byB),
                gs.sumOf { it.fed.toDouble() * it.size } / heads.coerceAtLeast(1.0), (movedKm[s] ?: 0.0) / gs.size.coerceAtLeast(1)))
        }
    }

    /** One band's pairs with the bands after it, for [printIdentity]: its sums by distance class and by wariness, and its neighbours. */
    internal class IdentityRow(classes: Int, understoodKinds: Int, wariKinds: Int) {
        val pairs = LongArray(classes); val understood = DoubleArray(classes); val apart = DoubleArray(classes)
        val sameLineage = LongArray(classes); val sameTotem = LongArray(classes); val sameRite = LongArray(classes)
        val sameLiving = LongArray(classes); val oneGround = LongArray(classes)
        val nearU = LongArray(understoodKinds); val nearW = LongArray(wariKinds)
        val nearKeptOff = LongArray(wariKinds); val nearHome = LongArray(wariKinds); val nearNeverMet = LongArray(wariKinds)
        val nearKm = DoubleArray(wariKinds); val nearSharedPlace = LongArray(wariKinds)
        /** The neighbours within [GATHER_KM] (in order), and of those the ones of its region (understood and of like customs). */
        val near = ArrayList<Int>(); val region = ArrayList<Int>()
    }

    /** Where each kind lives at the end: share on low ground (and in unsplit hexes) and on high ground. */
    fun printHeights() {
        println("share of each kind on low ground (and in unsplit hexes), and on high ground:")
        for ((i, s) in fauna.kinds.withIndex()) {
            val on = Height.entries.associateWith { 0.0 }.toMutableMap()
            for (p in 0 until fauna.n) on.merge(hw.placeHeight[p], residents(i, p), Double::plus)
            val tot = on.values.sum().coerceAtLeast(1.0)
            println("  %-12s ".format(s.name) + Height.entries.joinToString(" ") { "%3.0f%%".format(100 * on.getValue(it) / tot) })
        }
    }
}

/**
 * The identity census's distance classes, km (a band's gathering ground, the 150 km blocks founders' words and descent come from, a 450 km
 * region's words, and the 600 km after which founders' lineages repeat).
 */
/** How many regions the cultures line names, and how far a region's share of bands holding a way must be from the map's to be named. */
internal const val CULTURES_SHOWN = 8
internal const val CULTURE_APART = 0.3

internal val IDENTITY_KM = doubleArrayOf(50.0, 150.0, 450.0, 600.0)
