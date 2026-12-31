package inflation.tools.fauna

import inflation.ecology.PlanTier
import inflation.ecology.HUNGER_CASES
import inflation.ecology.set
import inflation.ecology.get
import inflation.ecology.PlantFrom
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
import inflation.ecology.livelihood
import inflation.ecology.Band
import inflation.ecology.Livelihood
import inflation.ecology.Mind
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
import inflation.ecology.Fed
import inflation.ecology.trace.TallyKey
import inflation.world.get
import inflation.ecology.Skill
import inflation.ecology.Built
import inflation.ecology.Tool
import inflation.ecology.wellReachM
import inflation.ecology.hallAt
import inflation.ecology.Store
import inflation.world.Biome
import inflation.world.Date
import inflation.world.set
import inflation.ecology.Thresholds
import inflation.ecology.Food
import kotlin.math.roundToInt
import inflation.ecology.Tradition
import inflation.ecology.DisputeWay

// The census of the bands by kind of country: how they live there, and the weeks that squeeze them.

/** Bands by kind of country over the last year ([lastYear]'s tallies): how many, how they fed and on what, how they lived and died. */
fun Census.printBandsByCountry(lastYear: Map<TallyKey, Int>, stepsPerYear: Int) {
    // (The kinds of country bands lived in last year, most band-weeks first: what the tables by country go over.)
    val cs = lastYear.keys.mapNotNull { Tally.bandsCountry(it, Tally.Bands.BAND_WEEKS) }.sortedByDescending { lastYear[Tally.bandsIn(it, Tally.Bands.BAND_WEEKS)] ?: 0 }
    printCountryFoodAndDeaths(lastYear, stepsPerYear, cs)
    printBandsWays(lastYear, stepsPerYear)
    printBandsStores(lastYear, stepsPerYear)
    printBandsMoves(lastYear, stepsPerYear)
    printBandsWarnings(lastYear, stepsPerYear)
    printBandsSettled()
    printBandsHerdsAndFed(lastYear, stepsPerYear)
    printBandsGoods(lastYear, stepsPerYear)
    printBandsFood(lastYear, stepsPerYear, cs)
    printCountryHearthAndCold(lastYear, cs)
}

/** [printBandsByCountry]: Camp moves by the way of life lived; bands by kind of country: their food, births and deaths. [cs] the kinds of country, most band-weeks first. */
private fun Census.printCountryFoodAndDeaths(lastYear: Map<TallyKey, Int>, stepsPerYear: Int, cs: List<Biome>) {
    // (Camp moves by the way of life lived ([livelihood]), to set against the record: mobile foragers some 5-15 a year, farmers
    // seldom (Kelly, The Foraging Spectrum, from memory; review/2026-11-06-why-people-moved.md).)
    println("camp moves by the way of life lived, last year (share of band-weeks; camp moves a band a year): " + Livelihood.entries.joinToString(", ") { l ->
        val bw = (lastYear[Tally.bandsLivelihood(l, Tally.Bands.BAND_WEEKS)] ?: 0).toDouble()
        val all = Livelihood.entries.sumOf { (lastYear[Tally.bandsLivelihood(it, Tally.Bands.BAND_WEEKS)] ?: 0).toDouble() }.coerceAtLeast(1.0)
        "%s %.0f%%: %.2f".format(l.name.lowercase(), 100 * bw / all, stepsPerYear * (lastYear[Tally.bandsLivelihood(l, Tally.Bands.MOVES)] ?: 0) / bw.coerceAtLeast(1.0))
    })
    fun weeks(c: Biome) = lastYear[Tally.bandsIn(c, Tally.Bands.BAND_WEEKS)] ?: 0
    val allWeeks = cs.sumOf { weeks(it).toDouble() }.coerceAtLeast(1.0)
    println("bands by kind of country, last year (share of band-weeks; food got of food wanted; meat / plants / fish, of it shellfish): " + cs.joinToString(", ") { c ->
        fun v(k: Tally.Bands) = (lastYear[Tally.bandsIn(c, k)] ?: 0).toDouble()
        val got = v(Tally.Bands.MEAT) + v(Tally.Bands.PLANTS) + v(Tally.Bands.FISH)
        "%s %.0f%%: %.0f%%, %.0f/%.0f/%.0f%% (%.0f%%)".format(c.label, 100 * v(Tally.Bands.BAND_WEEKS) / allWeeks, 100 * got / v(Tally.Bands.ASKED).coerceAtLeast(1.0),
            100 * v(Tally.Bands.MEAT) / got.coerceAtLeast(1.0), 100 * v(Tally.Bands.PLANTS) / got.coerceAtLeast(1.0), 100 * v(Tally.Bands.FISH) / got.coerceAtLeast(1.0), 100 * v(Tally.Bands.SHELLFISH) / got.coerceAtLeast(1.0)) })
    println("bands by kind of country, last year (births / deaths per person a year, foreseen deaths a year ahead as the weeks went (of them of hunger / of exposure), mean perseverance; main causes): " + cs.joinToString(", ") { c ->
        val years = (lastYear[Tally.bandsIn(c, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble() / stepsPerYear
        val died = lastYear.filterKeys { it.startsWith(Tally.bandsDied(c)) }.mapKeys { Tally.diedOf(it.key) }
        val foreseen = (lastYear[Tally.bandsIn(c, Tally.Bands.FORESEEN)] ?: 0) / 1000.0 / (lastYear[Tally.bandsIn(c, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble().coerceAtLeast(1.0)
        val sisu = (lastYear[Tally.bandsIn(c, Tally.Bands.SISU)] ?: 0) / 1000.0 / (lastYear[Tally.bandsIn(c, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble().coerceAtLeast(1.0)
        fun per(k: Tally.Bands) = (lastYear[Tally.bandsIn(c, k)] ?: 0) / 1000.0 / (lastYear[Tally.bandsIn(c, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble().coerceAtLeast(1.0)
        "%s %.3f / %.3f, foreseen %.3f (%.3f / %.3f), perseverance %.2f (%s)".format(c.label, (lastYear[Tally.bandsIn(c, Tally.Bands.BORN)] ?: 0) / years.coerceAtLeast(1e-9), died.values.sum() / years.coerceAtLeast(1e-9), foreseen,
            per(Tally.Bands.FORESEEN_HUNGER), per(Tally.Bands.FORESEEN_EXPOSURE), sisu,
            died.entries.sortedByDescending { it.value }.take(3).joinToString(" ") { "%s %.3f".format(it.key, it.value / years.coerceAtLeast(1e-9)) }) })
}

/** [printBandsByCountry]: Bands' time, clothing, how they live and their mind. */
private fun Census.printBandsWays(lastYear: Map<TallyKey, Int>, stepsPerYear: Int) {
    run {
        val all = (lastYear[Tally.bandTime(Tally.TimeTotal.ALL)] ?: 0).toDouble().coerceAtLeast(1.0)
        println("bands' time, last year (share of their hands' days): " + (Activity.entries.map { it.label to Tally.bandTime(it) } +
            (Tally.TimeTotal.LEFT.label to Tally.bandTime(Tally.TimeTotal.LEFT)) + (Tally.TimeTotal.LOST.label to Tally.bandTime(Tally.TimeTotal.LOST))).joinToString(", ") { (label, key) -> "%s %.0f%%".format(label, 100 * (lastYear[key] ?: 0).toDouble() / all) })
    }
    println("bands by clothing, last year (clad: a kit of at least half; share of people-weeks; deaths per person a year, of them of exposure): " + Tally.Clad.entries.joinToString(", ") { c ->
        val years = (lastYear[Tally.bandsClad(c, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble() / stepsPerYear
        val all = Tally.Clad.entries.sumOf { lastYear[Tally.bandsClad(it, Tally.Bands.PEOPLE_WEEKS)] ?: 0 }
        val died = lastYear.filterKeys { it.startsWith(Tally.bandsCladDied(c)) }
        "%s %.0f%%: %.3f, %.3f".format(c.label, 100.0 * (lastYear[Tally.bandsClad(c, Tally.Bands.PEOPLE_WEEKS)] ?: 0) / all.coerceAtLeast(1),
            died.values.sum() / years.coerceAtLeast(1e-9), (died[Tally.bandsCladDied(c, DeathCause.EXPOSURE)] ?: 0) / years.coerceAtLeast(1e-9)) })
    println("bands by how they live, last year (settled: at home in their houses or at a camp kept half a year or more; share of people-weeks; people a band; births / deaths per 1000 people a year; deaths per 1000 a year by cause, largest first): " + Tally.Living.entries.joinToString(", ") { w ->
        val pw = (lastYear[Tally.bandsLiving(w, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble()
        val all = Tally.Living.entries.sumOf { (lastYear[Tally.bandsLiving(it, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble() }.coerceAtLeast(1.0)
        val years = (pw / stepsPerYear).coerceAtLeast(1e-9)
        val died = lastYear.filterKeys { it.startsWith(Tally.bandsLivingDied(w)) }.mapKeys { Tally.diedOf(it.key) }
        "%s %.0f%%, %.1f a band: %.1f / %.1f (%s)".format(w.label, 100 * pw / all, pw / (lastYear[Tally.bandsLiving(w, Tally.Bands.BAND_WEEKS)] ?: 0).toDouble().coerceAtLeast(1.0),
            1000 * (lastYear[Tally.bandsLiving(w, Tally.Bands.BORN)] ?: 0) / years, 1000 * died.values.sum() / years,
            died.entries.sortedByDescending { it.value }.joinToString(" ") { "%s %.1f".format(it.key, 1000 * it.value / years) }) })
    println("bands by mind, last year (nets: today's choosing; plans: the planning kind, t.planners; share of people-weeks and of band-weeks; people a band; share of band-weeks at a new camp; births / deaths per 1000 people a year; deaths per 1000 a year by cause, largest first): " + Mind.entries.joinToString(", ") { m ->
        val pw = (lastYear[Tally.bandsMind(m, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble()
        val all = Mind.entries.sumOf { (lastYear[Tally.bandsMind(it, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble() }.coerceAtLeast(1.0)
        val bw = (lastYear[Tally.bandsMind(m, Tally.Bands.BAND_WEEKS)] ?: 0).toDouble().coerceAtLeast(1.0)
        val years = (pw / stepsPerYear).coerceAtLeast(1e-9)
        val died = lastYear.filterKeys { it.startsWith(Tally.bandsMindDied(m)) }.mapKeys { Tally.diedOf(it.key) }
        val bwAll = Mind.entries.sumOf { (lastYear[Tally.bandsMind(it, Tally.Bands.BAND_WEEKS)] ?: 0).toDouble() }.coerceAtLeast(1.0)
        "%s %.0f%% (of band-weeks %.0f%%), %.1f a band, moved %.0f%%: %.1f / %.1f (%s)".format(m.label, 100 * pw / all, 100 * (lastYear[Tally.bandsMind(m, Tally.Bands.BAND_WEEKS)] ?: 0) / bwAll,
            pw / bw, 100 * (lastYear[Tally.bandsMind(m, Tally.Bands.MOVES)] ?: 0) / bw,
            1000 * (lastYear[Tally.bandsMind(m, Tally.Bands.BORN)] ?: 0) / years, 1000 * died.values.sum() / years,
            died.entries.sortedByDescending { it.value }.joinToString(" ") { "%s %.1f".format(it.key, 1000 * it.value / years) }) })
    run {
        // A planning band's days beyond its essentials, by tier ([planDays]).
        val pw = (lastYear[Tally.bandsMind(Mind.PLANS, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble()
        if (pw > 0.0) {
            fun v(t: PlanTier) = (lastYear[Tally.planTier(t)] ?: 0).toDouble()
            val all = listOf(PlanTier.OBLIGED, PlanTier.SCORED, PlanTier.GENERATIONS, PlanTier.UNRECKONED, PlanTier.LEISURE).sumOf { v(it) }.coerceAtLeast(1.0)
            println("planning bands' days beyond their essentials, last year (share of those days by tier; unreckoned asks not given, as a share of those days; lives the days held by lives were reckoned to save, per 1000 people a year; the stores', houses', weirs' and tools' days held as a share of their asks, and their asks as a share of those days): " +
                listOf(PlanTier.OBLIGED, PlanTier.SCORED, PlanTier.GENERATIONS, PlanTier.UNRECKONED, PlanTier.LEISURE).joinToString(", ") { "%s %.0f%%".format(it.label, 100 * v(it) / all) } +
                "; %s %.0f%%; %.1f".format(PlanTier.ASKED_BEYOND.label, 100 * v(PlanTier.ASKED_BEYOND) / all, 1000 * v(PlanTier.LIVES) / 1e4 / (pw / stepsPerYear).coerceAtLeast(1e-9)) +
                "; stores held %.0f%% of asked (asked %.0f%% of those days), houses %.0f%% (%.0f%%), weirs %.0f%% (%.0f%%), tools %.0f%% (%.0f%%), sowing %.0f%% (%.0f%%); reaping %.1f%% of those days".format(
                    100 * v(PlanTier.STORES_HELD) / v(PlanTier.STORES_ASKED).coerceAtLeast(1.0), 100 * v(PlanTier.STORES_ASKED) / all,
                    100 * v(PlanTier.HOUSES_HELD) / v(PlanTier.HOUSES_ASKED).coerceAtLeast(1.0), 100 * v(PlanTier.HOUSES_ASKED) / all,
                    100 * v(PlanTier.WEIRS_HELD) / v(PlanTier.WEIRS_ASKED).coerceAtLeast(1.0), 100 * v(PlanTier.WEIRS_ASKED) / all,
                    100 * v(PlanTier.TOOLS_HELD) / v(PlanTier.TOOLS_ASKED).coerceAtLeast(1.0), 100 * v(PlanTier.TOOLS_ASKED) / all,
                    100 * v(PlanTier.SOWING_HELD) / v(PlanTier.SOWING_ASKED).coerceAtLeast(1.0), 100 * v(PlanTier.SOWING_ASKED) / all, 100 * v(PlanTier.REAPING_HELD) / all))
        }
    }
}

/** [printBandsByCountry]: Bands' forecasts against what came, their larders, their stores by kind and their drying. */
private fun Census.printBandsStores(lastYear: Map<TallyKey, Int>, stepsPerYear: Int) {
    // How bands' forecasts of the year ahead held: in each band of foreseen deaths, the share of people-weeks, the deaths
    // foreseen, and those that came in the year after (all, and of hunger), per person ([bookCalibration]).
    println("bands' forecasts against what came, last year (by mind, then by the share foreseen dead a year ahead: share of people-weeks; foreseen dead / died in the year after / of hunger, per person): " + Mind.entries.joinToString("; ") { m ->
        fun v(b: ForeseenBin, k: Tally.Calib) = (lastYear[Tally.calibration(m, b, k)] ?: 0).toDouble()
        val all = ForeseenBin.entries.sumOf { v(it, Tally.Calib.PEOPLE_WEEKS) }.coerceAtLeast(1.0)
        m.label + ": " + ForeseenBin.entries.joinToString(", ") { b ->
            val pw = v(b, Tally.Calib.PEOPLE_WEEKS).coerceAtLeast(1.0)
            "%s %.0f%%: %.3f / %.3f / %.3f".format(b.label, 100 * v(b, Tally.Calib.PEOPLE_WEEKS) / all, v(b, Tally.Calib.FORESEEN) / 1000 / pw, v(b, Tally.Calib.DIED) / 1000 / pw, v(b, Tally.Calib.HUNGER) / 1000 / pw)
        }
    })
    // Where bands' stores went: what moved their larders, days a person a year by season, and their hunger deaths by what the
    // larder held then and whether they had moved camp in the month before ([Band.larderFlow], [Tally.starvedAt]).
    println("bands' larders, last year (by mind: what moved food in or out, days of a person's need a person a year, the year's net and spring/summer/autumn/winter; hunger deaths per 1000 a year and their share by the larder then, and after a move in the month before, against the share of people-weeks within a month of one): " + Mind.entries.joinToString("; ") { m ->
        val years = ((lastYear[Tally.bandsMind(m, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble() / stepsPerYear).coerceAtLeast(1e-9)
        fun f(why: LarderMove, season: Season) = (lastYear[Tally.larderFlow(m, season, why)] ?: 0).toDouble() / years
        val starved = Tally.LarderAt.entries.sumOf { (lastYear[Tally.starvedAt(m, it)] ?: 0).toDouble() }
        m.label + ": " + LarderMove.entries.joinToString(", ") { why ->
            "%s %.1f (%s)".format(why.label, Season.entries.sumOf { f(why, it) }, Season.entries.joinToString("/") { "%.1f".format(f(why, it)) })
        } + "; hunger %.1f: ".format(1000 * starved / years) +
            Tally.LarderAt.entries.joinToString(", ") { "%s %.0f%%".format(it.label, 100 * (lastYear[Tally.starvedAt(m, it)] ?: 0) / starved.coerceAtLeast(1.0)) } +
            ", after a move %.0f%% (of people-weeks %.0f%%)".format(100 * (lastYear[Tally.starvedMoved(m)] ?: 0) / starved.coerceAtLeast(1.0),
                100 * (lastYear[Tally.movedWeeks(m)] ?: 0) / (years * stepsPerYear).coerceAtLeast(1.0)) +
            ", of those short of food before the move %.0f%%".format(100 * (lastYear[Tally.starvedMovedHungry(m)] ?: 0).toDouble() / (lastYear[Tally.starvedMoved(m)] ?: 0).coerceAtLeast(1))
    })
    // And by the kind of store: what each kept, dried, ate and lost to spoiling, over all bands ([Band.storeFlow]).
    run {
        val years = (Mind.entries.sumOf { (lastYear[Tally.bandsMind(it, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble() } / stepsPerYear).coerceAtLeast(1e-9)
        fun f(st: Store, why: StoreFlow, season: Season) = (lastYear[Tally.storeFlow(st, season, why)] ?: 0).toDouble() / years
        println("bands' stores by kind, last year (days of a person's need a person a year, the year's and spring/summer/autumn/winter: " +
            StoreFlow.entries.joinToString(", ") { it.label } + "): " + Store.entries.joinToString("; ") { st ->
                st.name.lowercase() + ": " + StoreFlow.entries.joinToString(", ") { why ->
                    "%s %.1f (%s)".format(why.label, Season.entries.sumOf { f(st, why, it) }, Season.entries.joinToString("/") { "%.1f".format(f(st, why, it)) })
                }
            })
    }
    // And what held bands' drying back: their way of drying or the days and drying rate ([Tally.Drying]).
    run {
        val years = (Mind.entries.sumOf { (lastYear[Tally.bandsMind(it, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble() } / stepsPerYear).coerceAtLeast(1e-9)
        fun v(k: Tally.Drying) = (lastYear[Tally.drying(k)] ?: 0).toDouble()
        val fresh = v(Tally.Drying.FRESH).coerceAtLeast(1.0); val weeks = v(Tally.Drying.WEEKS).coerceAtLeast(1.0)
        println("bands' drying, last year (weeks with fresh meat or fish left; days of a person's need a person a year: fresh left, what their way would dry, what their days and rate let them, dried; way and rate weighed by the fresh left; share of the weeks held back by days): " +
            "fresh left %.1f, by its way %.1f, by its days %.1f, dried %.1f; way %.2f, rate %.2f; held back by days %.0f%% of %.0f weeks".format(
                v(Tally.Drying.FRESH) / years, v(Tally.Drying.BY_WAY) / years, v(Tally.Drying.BY_DAYS) / years, v(Tally.Drying.DRIED) / years,
                v(Tally.Drying.WAY) / 10 / fresh, v(Tally.Drying.RATE) / 10 / fresh, 100 * v(Tally.Drying.DAYS_BOUND) / weeks, weeks))
    }
}

/** [printBandsByCountry]: Bands around their camp moves and by how often they moved lately; unlucky camps. */
private fun Census.printBandsMoves(lastYear: Map<TallyKey, Int>, stepsPerYear: Int) {
    // Whether bands starve for moving camp or move for starving: how fed they were and what their larders held in the weeks
    // around a move ([moveCensus]).
    println("bands around camp moves, last year (by mind, weeks from the move, -$MOVE_WEEKS to $MOVE_WEEKS: share of the need eaten / larder days / forage yield, days of the need a day of all hands' foraging brings; and the moves counted): " + Mind.entries.joinToString("; ") { m ->
        fun v(o: Int, w: Tally.AroundMove) = (lastYear[Tally.aroundMove(m, o, w)] ?: 0).toDouble()
        m.label + ": " + (-MOVE_WEEKS..MOVE_WEEKS).joinToString(", ") { o ->
            val n = v(o, Tally.AroundMove.WEEKS).coerceAtLeast(1.0); val ny = v(o, Tally.AroundMove.YIELD_WEEKS)
            "%+d %.2f/%.1f/%s".format(o, v(o, Tally.AroundMove.FED) / 1000 / n, v(o, Tally.AroundMove.LARDER) / 10 / n,
                if (ny > 0.0) "%.2f".format(v(o, Tally.AroundMove.YIELD) / 1000 / ny) else "-")
        } + " (moves %.0f)".format(v(0, Tally.AroundMove.WEEKS))
    })
    // Bands by how often they moved camp lately, season by season: what their larders and fat held, and their deaths ([moveCensus]).
    run {
        fun v(m: Tally.MovedLately, s: inflation.world.Season, w: Tally.Lately) = (lastYear[Tally.movedLately(m, s, w)] ?: 0).toDouble()
        val all = Tally.MovedLately.entries.sumOf { m -> inflation.world.Season.entries.sumOf { v(m, it, Tally.Lately.PEOPLE_WEEKS) } }.coerceAtLeast(1.0)
        println("bands by their camp moves lately (over about ${MOVES_LATELY_WEEKS.roundToInt()} weeks), last year (by season, spring/summer/autumn/winter: share of people-weeks %; larder days; fat days; hunger and all deaths per 1000 a year): " +
            Tally.MovedLately.entries.joinToString("; ") { m ->
                m.label + ": " + inflation.world.Season.entries.joinToString(" / ") { s ->
                    val pw = v(m, s, Tally.Lately.PEOPLE_WEEKS)
                    if (pw <= 0.0) "-" else {
                        val years = pw / stepsPerYear
                        "%.0f%%, %.1f, %.1f, %.1f, %.1f".format(100 * pw / all, v(m, s, Tally.Lately.LARDER) / 10 / pw, v(m, s, Tally.Lately.FAT) / 10 / pw,
                            1000 * v(m, s, Tally.Lately.STARVED) / years, 1000 * v(m, s, Tally.Lately.DIED) / years)
                    }
                }
            })
    }
    // What moved the larders of bands by how often they moved camp lately, and the store aim they held ([moveCensus]).
    run {
        fun pw(m: Tally.MovedLately) = inflation.world.Season.entries.sumOf { (lastYear[Tally.movedLately(m, it, Tally.Lately.PEOPLE_WEEKS)] ?: 0).toDouble() }
        println("larders of bands by their camp moves lately, last year (store aim, days; then what moved the larder, days of the need per person-week): " +
            Tally.MovedLately.entries.joinToString("; ") { m ->
                val n = pw(m)
                if (n <= 0.0) "${m.label}: -" else m.label + ": aim %.1f; ".format(inflation.world.Season.entries.sumOf { (lastYear[Tally.movedLately(m, it, Tally.Lately.STORE_AIM)] ?: 0).toDouble() } / 10 / n) +
                    LarderMove.entries.joinToString(", ") { w -> "%s %.2f".format(w.label, (lastYear[Tally.movedLatelyFlow(m, w)] ?: 0).toDouble() / n) }
            })
    }
    // Where the hands' days of bands went, by how often they moved camp lately ([bandWeek], [foresee]).
    println("days of bands by their camp moves lately, last year (share of their hands' days %, by activity; unspent is what no activity took): " +
        Tally.MovedLately.entries.joinToString("; ") { m ->
            val all = (lastYear[Tally.movedLatelyDays(m, null)] ?: 0).toDouble()
            if (all <= 0.0) "${m.label}: -" else {
                val used = Activity.entries.map { a -> a to (lastYear[Tally.movedLatelyDays(m, a)] ?: 0).toDouble() }
                m.label + ": " + used.filter { 100 * it.second / all >= 0.5 }.joinToString(", ") { (a, d) -> "%s %.1f".format(a.label, 100 * d / all) } +
                    ", unspent %.1f".format(100 * (all - used.sumOf { it.second }) / all)
            }
        })
    // What a day's work brought bands, and why, by how often they moved camp lately ([bandWeek], [foresee]).
    println("work of bands by their camp moves lately, last year (people-weighted: forage yield, days of need a day of all hands' foraging brings; hunger pace; cold pace; plants known at camp, 0.x to 1): " +
        Tally.MovedLately.entries.joinToString("; ") { m ->
            val n = (lastYear[Tally.movedLatelyRate(m, null)] ?: 0).toDouble()
            if (n <= 0.0) "${m.label}: -" else m.label + ": " + Tally.WorkRate.entries.joinToString(", ") { r -> "%s %.3f".format(r.label, (lastYear[Tally.movedLatelyRate(m, r)] ?: 0).toDouble() / 100 / n) }
        })
    // Whether bands leave camps they have built up after a death: by how they live and hold their dead ([bookUnlucky]).
    println("unlucky camps, last year (by how bands live and hold their dead: " + Tally.Unluck.entries.joinToString(", ") { it.label } + "): " +
        Tally.Living.entries.flatMap { l -> Tally.DeadWay.entries.map { d -> l to d } }.joinToString("; ") { (l, d) ->
            "${l.label}, ${d.label}: " + Tally.Unluck.entries.joinToString(" ") { u -> "${lastYear[Tally.unlucky(l, d, u)] ?: 0}" }
        })
}

/** [printBandsByCountry]: Bands' hunger and thirst deaths against what they foresaw; the year's first hunger deaths; hungry bands that moved or stayed. */
private fun Census.printBandsWarnings(lastYear: Map<TallyKey, Int>, stepsPerYear: Int) {
    // Whether bands saw their hunger and thirst deaths coming: what they foresaw for the week as they chose their place,
    // the week they died and the weeks before ([bookWarning]), and the people-weeks by what they foresaw ([weekWarning]).
    for (d in WarnDeaths.entries) {
        val all = (lastYear[Tally.warnDied(d, 0, Warn.CHOSEN, WarnBin.NOT_WEIGHED)] ?: 0) +
            WarnBin.entries.filter { it != WarnBin.NOT_WEIGHED }.sumOf { lastYear[Tally.warnDied(d, 0, Warn.CHOSEN, it)] ?: 0 }
        println("${d.label} deaths of bands against what they foresaw for the week as they chose their place, last year ($all deaths; lag 0 the week they died, " +
            "1, 2, 4 weeks before; shares of the deaths by the share of the band foreseen dead in that week: of hunger and thirst at the place chosen, " +
            "the least of hunger and thirst at any place weighed, all causes at the place chosen as the networks read it; then means over the deaths: the band's fat, protein burnt, days dry, " +
            "larder (all, dried, seed, roots, the rest) as the week began and larder as it ended, days of need; moved camp that week (share); fed last week, sodium short last week, lean protein wasted; " +
            "fed foreseen at the place chosen and at the best fed place weighed): " +
            WARN_LAGS.joinToString(" | ") { lag ->
                fun bins(what: Warn) = WarnBin.entries.joinToString(", ") { b -> "${b.label} " + warnShare(lastYear[Tally.warnDied(d, lag, what, b)] ?: 0, all) }
                val kept = WARN_STATE.joinToString(", ") { w ->
                    val n = (lastYear[Tally.warnReserves(d, lag, w, true)] ?: 0).toDouble()
                    if (n <= 0.0) "${w.name.lowercase()} -" else "%s %.2f".format(w.name.lowercase(), (lastYear[Tally.warnReserves(d, lag, w, false)] ?: 0) / 100.0 / n) }
                "lag $lag: chosen [${bins(Warn.CHOSEN)}]; least [${bins(Warn.LEAST)}]; seen [${bins(Warn.SEEN)}]; $kept"
            })
    }
    for (what in arrayOf(Warn.CHOSEN, Warn.SEEN)) {
        val weeks = WarnBin.entries.sumOf { lastYear[Tally.warnPeopleWeeks(what, it)] ?: 0 }
        println("people-weeks of bands by what they foresaw for the week at the place they chose (${if (what == Warn.CHOSEN) "hunger and thirst" else "all causes, as the networks read it"}), last year " +
            "(share of people-weeks; that week's deaths of hunger, of thirst and of all else per 1000 people-weeks): " +
            WarnBin.entries.joinToString("; ") { b ->
                val pw = (lastYear[Tally.warnPeopleWeeks(what, b)] ?: 0).toDouble()
                "${b.label}: " + (if (pw <= 0.0) "-" else "%.1f%%, ".format(100 * pw / weeks.coerceAtLeast(1)) +
                    WarnDeaths.entries.joinToString(", ") { dd -> "%.2f".format(1000 * (lastYear[Tally.warnDied(dd, 0, what, b)] ?: 0) / pw) })
            })
    }
    // The year's first deaths of hunger, case by case ([HexGroups.hungerCases]).
    println("hunger deaths of bands, the year's first $HUNGER_CASES band-steps with one (the band as it starved, after the step's deaths): " +
        groups.hungerCases.joinToString(" | ").ifEmpty { "none" })
    groups.hungerCases.clear()
    // Hungry bands that moved camp against hungry bands that stayed, by what their larders held then ([moveCensus]).
    println("hungry bands that moved camp against those that stayed, last year (fed under ${(100 * HUNGRY_BEFORE).roundToInt()}% of the need over the $MOVE_WEEKS weeks before, by the larder then; followed $MOVE_WEEKS weeks: bands entering; share of the need eaten; hunger and all deaths per 1000 a year): " +
        Tally.HungryCohort.entries.joinToString(", ") { c ->
            fun v(w: Tally.HungryFollowed) = (lastYear[Tally.hungryCohort(c, w)] ?: 0).toDouble()
            val pw = v(Tally.HungryFollowed.PEOPLE_WEEKS); val years = (pw / stepsPerYear).coerceAtLeast(1e-9)
            if (pw <= 0.0) "%s %.0f: -".format(c.label, v(Tally.HungryFollowed.ENTERED)) else "%s %.0f: %.2f; %.1f, %.1f".format(c.label, v(Tally.HungryFollowed.ENTERED), v(Tally.HungryFollowed.FED) / 1000 / pw.coerceAtLeast(1.0),
                1000 * v(Tally.HungryFollowed.STARVED) / years, 1000 * v(Tally.HungryFollowed.DIED) / years)
        })
}

/** [printBandsByCountry]: Villages, wells and bands at home in their houses, as they stand now. */
private fun Census.printBandsSettled() {
    run {
        // Villages: hexes where two or more bands live settled, or one band at home larger than a camp ([villages]).
        val f = groups.bands.villageFlows
        val weeks = f[VillageFlow.WEEKS].toDouble().coerceAtLeast(1.0); val vw = f[VillageFlow.VILLAGE_WEEKS].toDouble()
        val now = groups.bands.villageAge
        println("villages since the census last read them (two or more bands living settled in one hex, or one band at home larger than a camp; nothing chooses by it): standing now %d, the oldest %d weeks; in a week %.1f villages, %.1f bands and %.0f people a village, most bands in one %.0f; people in villages %.0f%% of those settled, %.0f%% of all, %.0f%% of them at home in houses (the rest camped half a year or more); with a palisade standing %.0f%% of village-weeks; %.0f ended, after %.1f weeks on average".format(
            now.size, now.values.maxOrNull() ?: 0, vw / weeks, f[VillageFlow.BANDS] / vw.coerceAtLeast(1.0), f[VillageFlow.PEOPLE] / vw.coerceAtLeast(1.0), f[VillageFlow.MOST_BANDS].toDouble(),
            100 * f[VillageFlow.PEOPLE] / f[VillageFlow.SETTLED_PEOPLE].toDouble().coerceAtLeast(1.0), 100 * f[VillageFlow.PEOPLE] / f[VillageFlow.ALL_PEOPLE].toDouble().coerceAtLeast(1.0), 100 * f[VillageFlow.PEOPLE_AT_HOME] / f[VillageFlow.PEOPLE].toDouble().coerceAtLeast(1.0),
            100 * f[VillageFlow.PALISADED] / vw.coerceAtLeast(1.0), f[VillageFlow.ENDED].toDouble(), f[VillageFlow.ENDED_WEEKS] / f[VillageFlow.ENDED].toDouble().coerceAtLeast(1.0)))
        f.fill(0f)
    }
    run {
        // Wells ([Built.WELL]), as they stand now, and the bands that know them and draw from them.
        val wells = groups.bands.built.filter { it.kind == Built.WELL }
        val whole = wells.filter { it.done }
        val wet = whole.count { s -> hw.placesOf(s.hex).any { land.drink.well[it] >= 0.5f } }
        val bs = groups.groups.filter { it.alive }.mapNotNull { g -> g.band?.let { g to it } }
        println("wells now (nothing chooses by it): %d whole, %d of them reaching water this week, %.1f m deep on average as they stand; %d begun; bands knowing wells %d of %d, with picks %d; bands drawing water from one this week %d, at home with water only from under the ground over the year %.0f%% of bands at home".format(
            whole.size, wet, whole.map { wellReachM(it).toDouble() }.average().takeIf { it.isFinite() } ?: 0.0, wells.size - whole.size,
            bs.count { it.second.knowsSkill[Skill.WELLS] }, bs.size, bs.count { it.second.knows[Tool.PICK] },
            bs.count { land.drink.drawsFromWell(it.first.place, it.first.species.dailyTravelKm) },
            100.0 * bs.filter { it.second.atHome }.let { h -> h.sumOf { it.second.waterShort.toDouble() } / h.size.coerceAtLeast(1) }))
    }
    run {
        // Bands at home in their houses, as they stand now: the most their ways of settling quarrels hold, the size they hold
        // without discord, and what eases it ([HexGroups.settledEase]); and the halls standing ([Built.HALL]).
        val homeBands = groups.groups.filter { it.alive }.mapNotNull { g -> g.band?.takeIf { it.atHome }?.let { g to it } }
        val home = homeBands.map { it.first }
        val n = home.size.coerceAtLeast(1).toDouble()
        fun share(f: (Band) -> Boolean) = 100.0 * homeBands.count { f(it.second) } / n
        val halls = groups.bands.built.filter { it.kind == Built.HALL }
        println("bands at home in their houses now (nothing chooses by it): %d bands, %.1f people a band, the largest %d; by how they settle quarrels %s; most they hold %.0f, easy %.0f, a band on average; past their easy size %.0f%%; ease %.2f (houses whole %.0f%%, sealed stores %.0f%%, a hall %.0f%%, rites at home %.0f%%, feasts %.0f%%, raided within the year %.0f%%); halls %d whole, %d begun, gathering %.0f people on average".format(
            home.size, home.sumOf { it.size } / n, home.maxOfOrNull { it.size } ?: 0,
            DisputeWay.entries.joinToString(" / ") { w -> "%s %.0f%%".format(w.name.lowercase(), share { it.disputeWay == w }) },
            home.sumOf { groups.maxSize(it) } / n, home.sumOf { groups.easySize(it) } / n, 100.0 * home.count { it.size > groups.easySize(it) } / n,
            homeBands.sumOf { groups.settledEase(it.second).toDouble() } / n,
            share { it.house >= 1f - 1e-3f }, share { it.knowsSkill[Skill.SEALING] }, share { groups.hallAt(it.houseHex) > 0f },
            share { b -> b.rite.any { it >= 0 && hw.placeHex[it] == b.houseHex } }, share { it.holds(Tradition.FEASTS) }, share { it.sinceRaided < groups.ticksPerYear },
            halls.count { it.done }, halls.count { !it.done }, halls.filter { it.done }.map { it.size.toDouble() }.average().takeIf { it.isFinite() } ?: 0.0))
    }
}

/** [printBandsByCountry]: Bands by whether they keep a herd, and by how well fed they were. */
private fun Census.printBandsHerdsAndFed(lastYear: Map<TallyKey, Int>, stepsPerYear: Int) {
    println("bands by whether they keep a herd and how much of their hands' days it asks, last year (share of people-weeks; people a band; clad, mobile; children a person; fed; air where they stood, °C; births per 1000 people a year; grown deaths per 1000 grown a year, children's per 1000 children, by cause, largest first): " + Tally.Herding.entries.joinToString(", ") { h ->
        fun v(k: Tally.Bands) = (lastYear[Tally.bandsHerding(h, k)] ?: 0).toDouble()
        val pw = v(Tally.Bands.PEOPLE_WEEKS); val cw = v(Tally.Bands.CHILD_WEEKS); val bw = v(Tally.Bands.BAND_WEEKS).coerceAtLeast(1.0)
        val all = Tally.Herding.entries.sumOf { (lastYear[Tally.bandsHerding(it, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble() }.coerceAtLeast(1.0)
        val grownYears = ((pw - cw) / stepsPerYear).coerceAtLeast(1e-9); val childYears = (cw / stepsPerYear).coerceAtLeast(1e-9)
        fun died(young: Boolean) = lastYear.filterKeys { it.startsWith(Tally.bandsHerdingDied(h, young)) }.mapKeys { Tally.diedOf(it.key) }
        fun causes(young: Boolean, years: Double) = died(young).entries.sortedByDescending { it.value }.joinToString(" ") { "%s %.1f".format(it.key, 1000 * it.value / years) }
        "%s %.0f%%, %.1f a band; %.0f%%, %.0f%%; %.2f; %.2f; %.1f; %.1f; grown %.1f (%s); children %.1f (%s)".format(h.label, 100 * pw / all, pw / bw,
            100 * v(Tally.Bands.CLAD_WEEKS) / pw.coerceAtLeast(1.0), 100 * v(Tally.Bands.MOBILE_WEEKS) / bw, cw / pw.coerceAtLeast(1.0),
            v(Tally.Bands.FED) / 1000 / pw.coerceAtLeast(1.0),
            v(Tally.Bands.AIR) / 10 / pw.coerceAtLeast(1.0), 1000 * v(Tally.Bands.BORN) / (pw / stepsPerYear).coerceAtLeast(1e-9),
            1000 * died(false).values.sum() / grownYears, causes(false, grownYears), 1000 * died(true).values.sum() / childYears, causes(true, childYears)) })
    println("bands by whether they keep a herd and how much of their hands' days it asks, last year (foraged of food wanted; hearth fire, share of days fetching firewood; share of their days on each work and lost to cold and hunger; in weeks of heat debt, share of band-weeks: worst debt Wh/m², night air °C, clothes clo, fire, shelter or house, share at a new camp, share of days spare): " + Tally.Herding.entries.joinToString(" | ") { h ->
        fun v(k: Tally.Bands) = (lastYear[Tally.bandsHerding(h, k)] ?: 0).toDouble()
        fun c(k: Tally.Cold) = (lastYear[Tally.bandsHerding(h, k)] ?: 0).toDouble()
        fun t(a: Activity) = (lastYear[Tally.bandsHerdingTime(h, a)] ?: 0).toDouble()
        val bw = v(Tally.Bands.BAND_WEEKS).coerceAtLeast(1.0); val n = c(Tally.Cold.WEEKS).coerceAtLeast(1.0)
        val days = Activity.entries.sumOf { t(it) }.coerceAtLeast(1.0)
        "%s: %.0f%%; %.0f%%, %.0f%%; %s, lost %.0f%%; heat debt %.0f%%: %.0f, %.1f, %.1f, %.2f, %.2f, %.0f%%, %.0f%%".format(h.label,
            100 * (v(Tally.Bands.MEAT) + v(Tally.Bands.PLANTS)) / v(Tally.Bands.ASKED).coerceAtLeast(1.0),
            v(Tally.Bands.HEARTH) / bw, v(Tally.Bands.FUEL_DAYS) / bw,
            Activity.entries.filter { t(it) > 0.0 }.joinToString(" ") { "%s %.0f%%".format(it.label, 100 * t(it) / days) },
            100 * (lastYear[Tally.bandsHerdingTime(h, Tally.TimeTotal.LOST)] ?: 0) / days,
            100 * c(Tally.Cold.WEEKS) / 10 / bw, c(Tally.Cold.SHORT) / n, c(Tally.Cold.AIR) / n, c(Tally.Cold.CLOTHES) / n,
            c(Tally.Cold.FIRE) / n, c(Tally.Cold.SHELTER) / n, 100 * c(Tally.Cold.MOVED) / n, 100 * c(Tally.Cold.SPARE) / n) })
    println("bands by how well fed through the week, their fat drawn on, last year (share of people-weeks; deaths per person a year of hunger, of exposure, of all; larder, of it meat, and fat at the week's end, days; share of the protein eaten that went to waste; salt held, g a person, sodium short, salt here; share that know of salt, km to the nearest known): " + Tally.Fed.entries.joinToString(", ") { f ->
        val pw = (lastYear[Tally.bandsFed(f, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble()
        val all = Tally.Fed.entries.sumOf { (lastYear[Tally.bandsFed(it, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble() }.coerceAtLeast(1.0)
        val years = (pw / stepsPerYear).coerceAtLeast(1e-9); val bw = (lastYear[Tally.bandsFed(f, Tally.Bands.BAND_WEEKS)] ?: 0).toDouble().coerceAtLeast(1.0)
        val died = lastYear.filterKeys { it.startsWith(Tally.bandsFedDied(f)) }
        "%s %.1f%%: %.3f, %.3f, %.3f; %.1f, %.1f, %.1f; %.0f%%; %.0f, %.0f%%, %.0f%%; %.0f%%, %.0f".format(f.label, 100 * pw / all, (died[Tally.bandsFedDied(f, DeathCause.HUNGER)] ?: 0) / years,
            (died[Tally.bandsFedDied(f, DeathCause.EXPOSURE)] ?: 0) / years, died.values.sum() / years,
            (lastYear[Tally.bandsFed(f, Tally.Bands.LARDER)] ?: 0) / 10.0 / bw, (lastYear[Tally.bandsFed(f, Tally.Bands.LARDER_MEAT)] ?: 0) / 10.0 / bw,
            (lastYear[Tally.bandsFed(f, Tally.Bands.FAT)] ?: 0) / 10.0 / bw, (lastYear[Tally.bandsFed(f, Tally.Bands.LEAN_LOST)] ?: 0).toDouble() / bw,
            (lastYear[Tally.bandsFed(f, Tally.Bands.SALT_HELD)] ?: 0).toDouble() / bw, (lastYear[Tally.bandsFed(f, Tally.Bands.SODIUM_SHORT)] ?: 0).toDouble() / bw,
            (lastYear[Tally.bandsFed(f, Tally.Bands.SALT_HERE)] ?: 0).toDouble() / bw,
            100.0 * (lastYear[Tally.bandsFed(f, Tally.Bands.SALT_KNOWN)] ?: 0) / bw,
            (lastYear[Tally.bandsFed(f, Tally.Bands.SALT_KM)] ?: 0).toDouble() / (lastYear[Tally.bandsFed(f, Tally.Bands.SALT_KNOWN)] ?: 0).coerceAtLeast(1)) })
}

/** [printBandsByCountry]: Salt, ornaments, ceremonial work, labour for favours and goods given. */
private fun Census.printBandsGoods(lastYear: Map<TallyKey, Int>, stepsPerYear: Int) {
    // Where bands' salt came from and went, by where they stood: what makes salt cheap or dear ([bookSalt]).
    println("salt by where bands stood, last year (share of people-weeks; held, g a person; then kg a person a year: " +
        SaltFlow.entries.joinToString(", ") { it.label } + "; days a person a year gathering it): " + SaltWhere.entries.joinToString(" | ") { w ->
        fun c(k: SaltCount) = (lastYear[saltCountKey(w, k)] ?: 0).toDouble()
        val all = SaltWhere.entries.sumOf { (lastYear[saltCountKey(it, SaltCount.PEOPLE_WEEKS)] ?: 0).toDouble() }.coerceAtLeast(1.0)
        val personYears = (c(SaltCount.PEOPLE_WEEKS) / stepsPerYear).coerceAtLeast(1e-9)
        "%s %.1f%%: held %.0f; %s; days %.2f".format(w.label, 100 * c(SaltCount.PEOPLE_WEEKS) / all,
            c(SaltCount.HELD) / c(SaltCount.BAND_WEEKS).coerceAtLeast(1.0),
            SaltFlow.entries.joinToString(", ") { f -> "%.3f".format((lastYear[saltFlowKey(w, f)] ?: 0) / 1000.0 / personYears) },
            c(SaltCount.DAYS) / 10.0 / personYears) })
    // What bands gave each other at meetings and what it was worth, each reckoning from where it stood ([worthDaysPerKg]):
    // the taker's days against the giver's are what a gift gained, and its days a kg the good's price there.
    // Ornaments' worth: what was made, and where it went (the sinks: worn out and broken, buried; given only moves it).
    run {
        val people = (sim.groups.groups.filter { it.alive && it.band != null }.sumOf { it.size }).toDouble().coerceAtLeast(1.0)
        val held = sim.groups.groups.mapNotNull { it.band?.takeIf { _ -> it.alive } }.sumOf { it.ornamentWorth.toDouble() }
        println("ornaments' worth, last year (person-days a person; held now, then made, worn out and broken, buried, given): held %.2f; ".format(held / people) +
            OrnamentFlow.entries.joinToString(", ") { f -> "%s %.3f".format(f.label, (lastYear[ornamentFlowKey(f)] ?: 0) / 10.0 / people) })
    }
    run {
        val people = (sim.groups.groups.filter { it.alive && it.band != null }.sumOf { it.size }).toDouble().coerceAtLeast(1.0)
        fun c(k: LabourCount) = (lastYear[labourKey(k)] ?: 0) / 10.0
        val monuments = sim.groups.bands.built.filter { it.kind == Built.MONUMENT && it.size >= 1f }
        println("ceremonial work, last year (person-days a person to monuments, to adorning houses; monuments standing, person-days in them, the largest; houses adorned): %.3f, %.3f; %d, %.0f, %.0f; %d".format(
            (lastYear[ceremonyKey(CeremonyCount.MONUMENT)] ?: 0) / 10.0 / people, (lastYear[ceremonyKey(CeremonyCount.ADORNED)] ?: 0) / 10.0 / people,
            monuments.size, monuments.sumOf { it.size.toDouble() }, monuments.maxOfOrNull { it.size.toDouble() } ?: 0.0,
            sim.groups.bands.built.count { it.kind == Built.HOUSES && it.adorned >= 1f }))
        println("labour for favours, last year (person-days a person given, of them from beyond two days' walk, built with; kg of food a person set before the workers): %.3f, %.4f, %.3f; %.3f".format(
            c(LabourCount.GIVEN) / people, c(LabourCount.FAR) / people, c(LabourCount.USED) / people, c(LabourCount.FED) / people))
    }
    println("goods given at meetings, last year (kg or a person's sets of tools; days a kg or set to the taker, to the giver; favours owed for a day): " +
        GIVEN_OF.joinToString(", ") { of ->
            fun c(k: GivenCount) = (lastYear[givenKey(of, k)] ?: 0).toDouble()
            val kg = c(GivenCount.KG) / 10.0
            "%s %.0f: %.2f, %.2f; %.3f".format(of, kg, c(GivenCount.TAKER_DAYS) / 10.0 / kg.coerceAtLeast(1e-9),
                c(GivenCount.GIVER_DAYS) / 10.0 / kg.coerceAtLeast(1e-9), c(GivenCount.FAVOURS) / 100.0 / (c(GivenCount.TAKER_DAYS) / 10.0).coerceAtLeast(1e-9))
        })
}

/** [printBandsByCountry]: Bands' food: meat against what was eaten, plants, grain, sowing, and kills of big game. [cs] the kinds of country, most band-weeks first. */
private fun Census.printBandsFood(lastYear: Map<TallyKey, Int>, stepsPerYear: Int, cs: List<Biome>) {
    run {
        // Meat brought in against meat eaten (each at what it feeds): what a kill beyond the band's hunger leaves to spoil.
        val h = Catalogue.HUMAN
        fun v(k: TallyKey) = (lastYear[k] ?: 0).toDouble()
        val brought = cs.sumOf { v(Tally.bandsIn(it, Tally.Bands.MEAT)) + v(Tally.bandsIn(it, Tally.Bands.FISH)) }
        val eaten = v(Tally.diet(h, Tally.DietPart.MEAT)) + v(Tally.diet(h, Tally.DietPart.SMALL_PREY)) + v(Tally.diet(h, Tally.DietPart.CARRION))
        val asked = cs.sumOf { v(Tally.bandsIn(it, Tally.Bands.ASKED)) }.coerceAtLeast(1.0)
        println("bands' food, last year (of food wanted: meat and fish brought in, of it eaten, plants got): %.0f%%, %.0f%%, %.0f%%".format(
            100 * brought / asked, 100 * eaten / brought.coerceAtLeast(1.0), 100 * cs.sumOf { v(Tally.bandsIn(it, Tally.Bands.PLANTS)) } / asked))
        println("bands' plant food, last year (of food wanted, by what it feeds): " + PlantFrom.entries.joinToString(", ") { f ->
            "%s %.1f%%".format(f.label, 100 * v(Tally.plantsFrom(f)) / asked) })
        // (Grain by where it was reaped, by weight, and the people-days it took: foraging's include finding and walking to it;
        // grinding, at the quern's rate, is within them.)
        fun gr(k: Tally.Grain) = v(Tally.grain(k))
        val personYears = cs.sumOf { v(Tally.bandsIn(it, Tally.Bands.PEOPLE_WEEKS)) } / stepsPerYear
        val grainKg = gr(Tally.Grain.WILD_KG) + gr(Tally.Grain.FIELD_KG) + gr(Tally.Grain.CROP_KG)
        val grainDays = (gr(Tally.Grain.WILD_DAYS) + gr(Tally.Grain.FIELD_DAYS) + gr(Tally.Grain.CROP_DAYS)) / 10
        println(("bands' grain, last year (by weight; people-days): wild stands %.0f t, %.0f d; sown fields while foraging %.0f t, %.0f d; " +
            "crop brought in %.0f t, %.0f d; of all the days grinding %.0f d; a person-year %.1f kg, %.2f d; a kg %.2f d").format(
            gr(Tally.Grain.WILD_KG) / 1000, gr(Tally.Grain.WILD_DAYS) / 10, gr(Tally.Grain.FIELD_KG) / 1000, gr(Tally.Grain.FIELD_DAYS) / 10,
            gr(Tally.Grain.CROP_KG) / 1000, gr(Tally.Grain.CROP_DAYS) / 10, gr(Tally.Grain.GRIND_DAYS) / 10,
            grainKg / personYears.coerceAtLeast(1e-9), grainDays / personYears.coerceAtLeast(1e-9), grainDays / grainKg.coerceAtLeast(1e-9)))
        // (What of their year's sowing target farming bands had sown by their window's last month, and what held the rest back.)
        fun sw(k: Tally.Sowing) = v(Tally.sowing(k))
        val target = (sw(Tally.Sowing.SOWN) + sw(Tally.Sowing.WAYS) + sw(Tally.Sowing.SEED) + sw(Tally.Sowing.DAYS)).coerceAtLeast(1.0)
        println("bands' sowing against the year's target, last year (band-weeks in the window's last month; of the target at ways' full: sown, held back by ways, short of seed corn, short of days; target a band-week, kg): %.0f; %.0f%%, %.0f%%, %.0f%%, %.0f%%; %.0f".format(
            sw(Tally.Sowing.WEEKS), 100 * sw(Tally.Sowing.SOWN) / target, 100 * sw(Tally.Sowing.WAYS) / target, 100 * sw(Tally.Sowing.SEED) / target,
            100 * sw(Tally.Sowing.DAYS) / target, target / sw(Tally.Sowing.WEEKS).coerceAtLeast(1.0)))
        // (Where farming bands' days went in their sowing window: the work the sowing competes with.)
        val swWeeks = v(Tally.sowingTime(null)).coerceAtLeast(1.0)
        println("bands' days in their sowing window, last year (band-weeks; person-days a band-week on each work, largest first; lost to cold and hunger): %.0f; ".format(v(Tally.sowingTime(null))) +
            Activity.entries.map { it to v(Tally.sowingTime(it)) / 10 / swWeeks }.filter { it.second >= 0.05 }.sortedByDescending { it.second }
                .joinToString(", ") { "%s %.1f".format(it.first.label, it.second) } + "; lost %.1f".format(v(Tally.sowingLost) / 10 / swWeeks) +
            "; a day of own crop against a day's foraging in the leanest month, band-weeks that have seen both %.0f%%, mean %.2f, over 1 %.0f%%".format(
                100 * v(Tally.sowingRatioWeeks) / swWeeks, v(Tally.sowingRatio) / 100 / v(Tally.sowingRatioWeeks).coerceAtLeast(1.0),
                100 * v(Tally.sowingRatioOver) / v(Tally.sowingRatioWeeks).coerceAtLeast(1.0)))
        // (A fat kill is worth more than a lean one: when in the year bands kill, and how fat what they bring in is.)
        println("bands' kills of big game by month, last year (kills; fat in the meat brought in, by weight): " + (0 until Date.MONTHS_PER_YEAR).joinToString(", ") { m ->
            val lean = v(Tally.bandKills(m, Tally.KillPart.LEAN_KG)); val fat = v(Tally.bandKills(m, Tally.KillPart.FAT_KG))
            "%d: %.0f; %.1f%%".format(m + 1, v(Tally.bandKills(m, Tally.KillPart.KILLS)), 100 * fat / (lean + fat).coerceAtLeast(1.0)) })
        println("bands' kills of big game by prey kind, last year (kills; meat brought in, kg; fat in it, by weight): " + fauna.kinds
            .map { s -> s.name to Tally.KillPart.entries.map { v(Tally.bandKillsOf(s.name, it)) } }
            .filter { it.second[0] > 0.0 }.sortedByDescending { it.second[1] + it.second[2] }
            .joinToString(", ") { (name, n) -> "%s %.0f; %.0f; %.1f%%".format(name, n[0], n[1] + n[2], 100 * n[2] / (n[1] + n[2]).coerceAtLeast(1.0)) })
    }
}

/** [printBandsByCountry]: Bands by kind of country: their hearth fires and their weeks of heat debt. [cs] the kinds of country, most band-weeks first. */
private fun Census.printCountryHearthAndCold(lastYear: Map<TallyKey, Int>, cs: List<Biome>) {
    fun weeks(c: Biome) = lastYear[Tally.bandsIn(c, Tally.Bands.BAND_WEEKS)] ?: 0
    println("bands by kind of country, last year (hearth fire fed by the firewood got, share of the days spent fetching it): " + cs.joinToString(", ") { c ->
        val w = weeks(c).toDouble().coerceAtLeast(1.0)
        "%s %.0f%% / %.0f%%".format(c.label, (lastYear[Tally.bandsIn(c, Tally.Bands.HEARTH)] ?: 0) / w, (lastYear[Tally.bandsIn(c, Tally.Bands.FUEL_DAYS)] ?: 0) / w) })
    println("bands by kind of country, last year, in weeks the cold ran them into heat debt through their cover (share of band-weeks: worst debt Wh/m² beyond the bearable; night air °C, clothes clo, fire, shelter or house; share at a new camp, shelter aimed at, share of days spare): " +
        cs.filter { (lastYear[Tally.bandsIn(it, Tally.Cold.WEEKS)] ?: 0) > 0 }.joinToString(", ") { c ->
            fun v(k: Tally.Cold) = (lastYear[Tally.bandsIn(c, k)] ?: 0).toDouble()
            val n = v(Tally.Cold.WEEKS).coerceAtLeast(1.0)
            "%s %.0f%%: %.0f; %.1f, %.1f, %.1f, %.1f; %.0f%%, %.1f, %.0f%%".format(c.label, 10 * 100 * v(Tally.Cold.WEEKS) / (10 * weeks(c)).coerceAtLeast(1) / 10,
                v(Tally.Cold.SHORT) / n, v(Tally.Cold.AIR) / n, v(Tally.Cold.CLOTHES) / n, v(Tally.Cold.FIRE) / n, v(Tally.Cold.SHELTER) / n,
                100 * v(Tally.Cold.MOVED) / n, v(Tally.Cold.AIM) / n, 100 * v(Tally.Cold.SPARE) / n) })
}

/** Islands: land cut off from the largest land by sea; which kinds live there now. */
/**
 * Bands' weeks against what their chores asked (stage 0 of the band-choices review, report only): each chore's share of
 * band-weeks it asked days, of them the share it got less than [inflation.ecology.SQUEEZED] of its ask in a week that ran
 * out of days, and the share of its asked days not got; then bands by their spare days over the last season and by
 * whether they keep a herd, with their clothes and deaths by cause; and what stopped their clothes making.
 */
fun Census.printSqueeze(lastYear: Map<TallyKey, Int>, stepsPerYear: Int) {
    fun v(k: TallyKey) = (lastYear[k] ?: 0).toDouble()
    val weeks = Tally.Spare.entries.sumOf { v(Tally.bandsSpare(it, Tally.Bands.BAND_WEEKS)) }.coerceAtLeast(1.0)
    println("bands' chores against their asks, last year (share of band-weeks it asked days; of them, share it got under 90% of its ask in a week that ran out of days; share of the days asked not got): " +
        Activity.entries.filter { v(Tally.squeeze(it, Tally.Squeeze.ASKED_WEEKS)) > 0 }.joinToString(", ") { a ->
            val asked = v(Tally.squeeze(a, Tally.Squeeze.ASKED_WEEKS))
            "%s %.0f%%, %.1f%%, %.1f%%".format(a.label, 100 * asked / weeks, 100 * v(Tally.squeeze(a, Tally.Squeeze.SHORT_WEEKS)) / asked,
                100 * v(Tally.squeeze(a, Tally.Squeeze.MISSING_DAYS)) / v(Tally.squeeze(a, Tally.Squeeze.ASKED_DAYS)).coerceAtLeast(1.0))
        })
    fun group(pw: Double, all: Double, bw: Double, clo: Double, died: Map<TallyKey, Int>) = run {
        val years = (pw / stepsPerYear).coerceAtLeast(1e-9)
        "%.0f%%, %.1f a band; %.2f clo; %.1f (%s)".format(100 * pw / all.coerceAtLeast(1.0), pw / bw.coerceAtLeast(1.0), clo / 10 / bw.coerceAtLeast(1.0),
            1000 * died.values.sum() / years, died.entries.sortedByDescending { it.value }.take(6).joinToString(" ") { "%s %.1f".format(Tally.diedOf(it.key), 1000 * it.value / years) })
    }
    val spareAll = Tally.Spare.entries.sumOf { v(Tally.bandsSpare(it, Tally.Bands.PEOPLE_WEEKS)) }
    println("bands by spare days over the last season, last year (share of people-weeks, people a band; clothes; deaths per 1000 people a year, by cause, largest first): " +
        Tally.Spare.entries.joinToString(", ") { sp ->
            sp.label + " " + group(v(Tally.bandsSpare(sp, Tally.Bands.PEOPLE_WEEKS)), spareAll, v(Tally.bandsSpare(sp, Tally.Bands.BAND_WEEKS)),
                v(Tally.bandsSpare(sp, Tally.Bands.CLOTHES)), lastYear.filterKeys { it.startsWith(Tally.bandsSpareDied(sp)) })
        })
    val herdAll = Tally.HerdKept.entries.sumOf { v(Tally.bandsHerdKept(it, Tally.Bands.PEOPLE_WEEKS)) }
    println("bands by whether they keep a herd, squeeze census, last year (share of people-weeks, people a band; clothes; deaths per 1000 people a year, by cause; mean spare days over the last season): " +
        Tally.HerdKept.entries.joinToString(", ") { h ->
            val bw = v(Tally.bandsHerdKept(h, Tally.Bands.BAND_WEEKS))
            h.label + " " + group(v(Tally.bandsHerdKept(h, Tally.Bands.PEOPLE_WEEKS)), herdAll, bw, v(Tally.bandsHerdKept(h, Tally.Bands.CLOTHES)),
                lastYear.filterKeys { it.startsWith(Tally.bandsHerdKeptDied(h)) }) + "; spare %.0f%%".format(100 * v(Tally.bandsHerdKept(h, Tally.Bands.SPARE)) / 1000 / bw.coerceAtLeast(1.0))
        })
    println("warmth's days the survival pass asked first, last year (share of all the days each asked): " +
        listOf(Activity.FIREWOOD, Activity.SHELTER).joinToString(", ") { a ->
            "%s %.1f%%".format(a.label, 100 * v(Tally.squeeze(a, Tally.Squeeze.FIRST_DAYS)) / v(Tally.squeeze(a, Tally.Squeeze.ASKED_DAYS)).coerceAtLeast(1.0))
        })
    println("bands by spare days over the last season and how they were kept warm at the week's end, last year (share of the spare bin's people-weeks; mean air °C; share of band-weeks at a new camp; exposure, hunger and all deaths per 1000 people a year): " +
        Tally.Spare.entries.joinToString("; ") { sp ->
            val all = Tally.Warmed.entries.sumOf { v(Tally.bandsWarmed(sp, it, Tally.Bands.PEOPLE_WEEKS)) }
            sp.label + ": " + Tally.Warmed.entries.joinToString(", ") { w ->
                val pw = v(Tally.bandsWarmed(sp, w, Tally.Bands.PEOPLE_WEEKS)); val bw = v(Tally.bandsWarmed(sp, w, Tally.Bands.BAND_WEEKS)).coerceAtLeast(1.0)
                val years = (pw / stepsPerYear).coerceAtLeast(1e-9)
                val died = lastYear.filterKeys { it.startsWith(Tally.bandsWarmedDied(sp, w)) }
                fun of(c: DeathCause) = died[Tally.bandsWarmedDied(sp, w, c)] ?: 0
                "%s %.0f%% %.1f °C new %.0f%% exp %.1f hun %.1f all %.1f".format(w.label, 100 * pw / all.coerceAtLeast(1.0),
                    v(Tally.bandsWarmed(sp, w, Tally.Bands.CAMP_AIR)) / 10 / bw, 100 * v(Tally.bandsWarmed(sp, w, Tally.Bands.MOVED)) / bw,
                    1000 * of(DeathCause.EXPOSURE) / years, 1000 * of(DeathCause.HUNGER) / years, 1000 * died.values.sum() / years)
            }
        })
    println("bands' survival pass against their week, by spare days and how they were kept warm, last year (fire planned / got / lit, %; exposure odds planned / got, 1/10000; days left after the walk, %; shelter asked in % of band-weeks, held first % of its ask): " +
        Tally.Spare.entries.joinToString("; ") { sp ->
            sp.label + ": " + Tally.Warmed.entries.filter { v(Tally.bandsWarmed(sp, it, Tally.Bands.BAND_WEEKS)) > 0 }.joinToString(", ") { w ->
                fun m(what: Tally.Bands, per: Double) = v(Tally.bandsWarmed(sp, w, what)) / per.coerceAtLeast(1.0)
                val bw = v(Tally.bandsWarmed(sp, w, Tally.Bands.BAND_WEEKS)); val asked = v(Tally.bandsWarmed(sp, w, Tally.Bands.SHELTER_ASKED))
                "%s fire %.0f/%.0f/%.0f odds %.1f/%.1f left %.0f shelter %.0f%% first %.0f%%".format(w.label,
                    m(Tally.Bands.PLAN_FIRE, bw), m(Tally.Bands.FIRE_GOT, bw), m(Tally.Bands.LIT, bw), m(Tally.Bands.PLAN_ODDS, bw), m(Tally.Bands.ODDS, bw),
                    m(Tally.Bands.LEFT, bw), 100 * asked / bw.coerceAtLeast(1.0), m(Tally.Bands.SHELTER_FIRST, asked))
            }
        })
    println("bands by how far their shelters stood at the week's end, last year (share of people-weeks; mean air °C; share of band-weeks at a new camp; fed %%; keeping warm adds %%; survival pass aimed at; exposure, hunger and all deaths per 1000 people a year): " +
        Tally.Hut.entries.joinToString(", ") { h ->
            val all = Tally.Hut.entries.sumOf { v(Tally.bandsHut(it, Tally.Bands.PEOPLE_WEEKS)) }
            val pw = v(Tally.bandsHut(h, Tally.Bands.PEOPLE_WEEKS)); val bw = v(Tally.bandsHut(h, Tally.Bands.BAND_WEEKS)).coerceAtLeast(1.0)
            val years = (pw / stepsPerYear).coerceAtLeast(1e-9)
            val died = lastYear.filterKeys { it.startsWith(Tally.bandsHutDied(h)) }
            fun of(c: DeathCause) = died[Tally.bandsHutDied(h, c)] ?: 0
            "%s %.0f%% %.1f °C new %.0f%% fed %.0f%% warm +%.1f%% aim %.2f exp %.1f hun %.1f all %.1f".format(h.label, 100 * pw / all.coerceAtLeast(1.0),
                v(Tally.bandsHut(h, Tally.Bands.CAMP_AIR)) / 10 / bw, 100 * v(Tally.bandsHut(h, Tally.Bands.MOVED)) / bw,
                100 * v(Tally.bandsHut(h, Tally.Bands.FED)) / 1000 / pw.coerceAtLeast(1.0), 100 * v(Tally.bandsHut(h, Tally.Bands.WARM_EXTRA)) / 1000 / bw,
                v(Tally.bandsHut(h, Tally.Bands.AIM)) / 100 / bw,
                1000 * of(DeathCause.EXPOSURE) / years, 1000 * of(DeathCause.HUNGER) / years, 1000 * died.values.sum() / years)
        })
    // (thatchTrace=true only: [bookThatchTrace].)
    if (Tally.Hut.entries.any { v(Tally.thatchTrace(it, Tally.Thatch.WEEKS)) > 0 })
        println("bands' survival pass short of a thatched hut, by how far its shelters reached, last year (band-weeks; what thatching on would have done by the pass's own reckoning, its fire as planned: " +
            "deaths averted per 1000 band-weeks this week of exposure / hunger / through the year after, a negative brings deaths; person-days it would take / the pass left, a band-week; " +
            "weeks expected to stay on; share of band-weeks it would avert deaths and fit, avert them but not fit, avert none): " +
            Tally.Hut.entries.filter { v(Tally.thatchTrace(it, Tally.Thatch.WEEKS)) > 0 }.joinToString(", ") { h ->
                fun t(k: Tally.Thatch) = v(Tally.thatchTrace(h, k))
                val bw = t(Tally.Thatch.WEEKS)
                "%s %.0f exp %.2f hun %.2f year %.2f days %.1f/%.1f stay %.1f worth %.0f%% short %.0f%% not %.0f%%".format(h.label, bw,
                    1000 * t(Tally.Thatch.EXPOSURE) / 1e4 / bw, 1000 * t(Tally.Thatch.HUNGER) / 1e4 / bw, 1000 * t(Tally.Thatch.YEAR) / 1e4 / bw,
                    t(Tally.Thatch.DAYS) / 10 / bw, t(Tally.Thatch.LEFT) / 10 / bw, t(Tally.Thatch.STAY) / 10 / bw,
                    100 * t(Tally.Thatch.WORTH_FITS) / bw, 100 * t(Tally.Thatch.WORTH_SHORT) / bw, 100 * t(Tally.Thatch.NOT_WORTH) / bw)
            })
    fun ft(k: Tally.FoodTime) = v(Tally.foodTime(k))
    val ftWeeks = ft(Tally.FoodTime.WEEKS).coerceAtLeast(1.0)
    println(("bands' foraging against the days its week's plan left it, last year (people-days a band-week): left %.1f, spent %.1f, past what was left %.2f; " +
        "weeks more than 5%% past %.1f%%; kills beyond those expected took %.2f, kills short of them saved %.2f, extra hauling %.2f, water (digging soaks, drawing from wells, carrying it home) %.2f").format(
        ft(Tally.FoodTime.ROOM) / 10 / ftWeeks, ft(Tally.FoodTime.SPENT) / 10 / ftWeeks, ft(Tally.FoodTime.OVER) / 10 / ftWeeks, 100 * ft(Tally.FoodTime.OVER_WEEKS) / ftWeeks,
        ft(Tally.FoodTime.KILLS_OVER) / 10 / ftWeeks, ft(Tally.FoodTime.KILLS_UNDER) / 10 / ftWeeks, ft(Tally.FoodTime.HAUL) / 10 / ftWeeks, ft(Tally.FoodTime.DIG) / 10 / ftWeeks))
    val foodDays = (ft(Tally.FoodTime.HUNT_SEARCH) + ft(Tally.FoodTime.HUNT_HANDLE) + ft(Tally.FoodTime.GATHER_SEARCH) + ft(Tally.FoodTime.GATHER_HANDLE)) / 10
    fun share(k: Tally.FoodTime) = 100 * ft(k) / 10 / foodDays.coerceAtLeast(1e-9)
    println(("bands' foraging days by what they went on, last year (share of foraging's people-days; food got a people-day of it, kg of need): " +
        "hunters searching %.0f%%, handling %.0f%%; gatherers searching %.0f%%, handling %.0f%% (of it finding plant food %.0f%%, walking to it %.0f%%); %.2f kg").format(
        share(Tally.FoodTime.HUNT_SEARCH), share(Tally.FoodTime.HUNT_HANDLE), share(Tally.FoodTime.GATHER_SEARCH), share(Tally.FoodTime.GATHER_HANDLE),
        share(Tally.FoodTime.PLANT_SEEK), share(Tally.FoodTime.PLANT_WALK), ft(Tally.FoodTime.FED) / 10 / foodDays.coerceAtLeast(1e-9)))
    run {
        // (Each party's return a day of its own foraging, in kg of need and in kcal an hour of a 6-hour day: a kg of people's
        // need is PEOPLE_NEED's 2,250 kcal over a grown person's daily kg of need; against the record's 729 kcal/h, Kraft 2021.)
        val huntDays = (ft(Tally.FoodTime.HUNT_SEARCH) + ft(Tally.FoodTime.HUNT_HANDLE)) / 10
        val gatherDays = (ft(Tally.FoodTime.GATHER_SEARCH) + ft(Tally.FoodTime.GATHER_HANDLE)) / 10
        val kcal = 2250.0 / Catalogue.HUMAN.dailyIntakeKg
        val hunt = ft(Tally.FoodTime.HUNT_FED) / 10 / huntDays.coerceAtLeast(1e-9); val gather = ft(Tally.FoodTime.GATHER_FED) / 10 / gatherDays.coerceAtLeast(1e-9)
        println(("bands' returns by party, last year (kg of need a party-day of foraging; kcal an hour of a 6-hour day): hunters %.2f kg, %.0f kcal/h; " +
            "gatherers %.2f kg, %.0f kcal/h; children's take %.0f%% of all").format(hunt, hunt * kcal / 6, gather, gather * kcal / 6,
            100 * ft(Tally.FoodTime.CHILD_FED) / ft(Tally.FoodTime.FED).coerceAtLeast(1.0)))
    }
    run {
        // (The hunter-day by kind of country, as the bands' foraging reckons it: for setting each country's hunting against the
        // field's (Hadza about 830 kcal/h, Aché 1,100-1,300; Baka forest about 0.5 kg of meat a hunter-day).)
        val kcal = 2250.0 / Catalogue.HUMAN.dailyIntakeKg
        fun hd(c: inflation.world.Biome, d: Tally.HuntDay) = v(Tally.huntDay(c, d))
        val cs = inflation.world.Biome.entries.filter { hd(it, Tally.HuntDay.HUNTERS) > 0.0 }.sortedByDescending { hd(it, Tally.HuntDay.HUNTERS) }
        println("bands' hunter-day by kind of country, last year (weighed by hunters, as their foraging reckons a whole day of hunting: share searching; " +
            "bands of game come on; kills; meat kg; food kg of need and kcal an hour of a 6-hour day; then the prey giving most meat: come on / kills / kills a band come on / meat kg, a hunter-day): " +
            cs.joinToString("; ") { c ->
                val w = hd(c, Tally.HuntDay.HUNTERS) / 10
                val food = hd(c, Tally.HuntDay.FOOD) / 10 / w
                val pre = "hunt day ${c.name} prey "
                val prey = lastYear.keys.map { it.text }.filter { it.startsWith(pre) && it.endsWith(":" + Tally.HuntDay.MEAT.label) }
                    .map { it.removePrefix(pre).substringBeforeLast(":") }.sortedByDescending { v(Tally.huntDayPrey(c, it, Tally.HuntDay.MEAT)) }.take(5)
                "%s (%.0f hunters): %.0f%%, %.3f, %.4f, %.2f kg, %.2f kg %.0f kcal/h [%s]".format(c.name.lowercase(), w / (stepsPerYear.toDouble()),
                    hd(c, Tally.HuntDay.SEARCH) / w, hd(c, Tally.HuntDay.MET) / 1000 / w, hd(c, Tally.HuntDay.KILLS) / 1000 / w, hd(c, Tally.HuntDay.MEAT) / 10 / w,
                    food, food * kcal / 6, prey.joinToString(", ") { k ->
                        val m = v(Tally.huntDayPrey(c, k, Tally.HuntDay.MET)) / 1000 / w; val kl = v(Tally.huntDayPrey(c, k, Tally.HuntDay.KILLS)) / 1000 / w
                        "%s %.3f/%.4f/%.2f/%.2f".format(k, m, kl, if (m > 0) kl / m else 0.0, v(Tally.huntDayPrey(c, k, Tally.HuntDay.MEAT)) / 10 / w) })
            })
    }
    run {
        // (Where bands' plant food grows, against the country they camp in: whether a forest band's bulbs and grain come
        // from the forest floor or from open ground within its reach.)
        val bs = inflation.world.Biome.entries
        fun pa(c: inflation.world.Biome, at: inflation.world.Biome, f: PlantFrom) = v(Tally.plantsAt(c, at, f.label))
        val camps = bs.map { c -> c to bs.sumOf { at -> PlantFrom.entries.sumOf { f -> pa(c, at, f) } } }.filter { it.second > 0.0 }.sortedByDescending { it.second }.map { it.first }
        if (camps.isNotEmpty())
            println("bands' plant food by where it grew, last year (camped in: food, kg of need taken a year thousands, then % of it by the country it grew in, the top four): " +
                camps.joinToString("; ") { c ->
                    c.name.lowercase() + ": " + PlantFrom.entries.mapNotNull { f ->
                        val all = bs.sumOf { pa(c, it, f) }
                        if (all <= 0.0) null else "%s %.0f (%s)".format(f.label, all / 1000, bs.filter { pa(c, it, f) > 0.0 }.sortedByDescending { pa(c, it, f) }.take(4)
                            .joinToString(", ") { at -> "%s %.0f%%".format(at.name.lowercase(), 100 * pa(c, at, f) / all) })
                    }.joinToString(", ")
                })
    }
    fun hg(k: Tally.Hungry) = v(Tally.hungry(k))
    val hungryWeeks = hg(Tally.Hungry.WEEKS).coerceAtLeast(1.0)
    fun sg(k: Tally.SmallGame) = v(Tally.smallGame(k))
    val personDays = sg(Tally.SmallGame.PEOPLE_DAYS).coerceAtLeast(1.0)
    // (The food asked is counted in kg of small game that would feed it, so the share is by what it feeds.)
    println(("bands' small game, last year: children caught %.3f kg a person-day (in %.0f%% of band-weeks), the grown gatherers %.3f; " +
        "together %.2f%% of the food asked, by what it feeds").format(sg(Tally.SmallGame.KIDS_KG) / 10 / personDays,
        100 * sg(Tally.SmallGame.KIDS_WEEKS) / sg(Tally.SmallGame.WEEKS).coerceAtLeast(1.0), sg(Tally.SmallGame.GROWN_KG) / 10 / personDays,
        100 * (sg(Tally.SmallGame.KIDS_KG) + sg(Tally.SmallGame.GROWN_KG)) / sg(Tally.SmallGame.ASKED).coerceAtLeast(1.0)))
    println(("bands' hungry weeks (fed under %.0f%% after eating), last year: %.0f of %.0f band-weeks (%.1f%%); in them: hunters took up no food %.0f%% (idle hands %.1f a week), " +
        "gatherers ranked foods out %.0f%% (the best one paid %.0f%% of the cut-off; best by kind: %s), a herd held %.0f%% (%.1f heads), something in the larder %.0f%%").format(
        100 * Thresholds.HUNGRY, hg(Tally.Hungry.WEEKS), ftWeeks, 100 * hg(Tally.Hungry.WEEKS) / ftWeeks,
        100 * hg(Tally.Hungry.HUNTERS_IDLE_WEEKS) / hungryWeeks, hg(Tally.Hungry.HUNTERS_IDLE_HANDS) / 10 / hungryWeeks,
        100 * hg(Tally.Hungry.RANKED_OUT_WEEKS) / hungryWeeks, hg(Tally.Hungry.RANKED_OUT_RATIO) / hg(Tally.Hungry.RANKED_OUT_WEEKS).coerceAtLeast(1.0),
        Food.entries.filter { v(Tally.hungryBest(it)) > 0 }.joinToString(", ") { "%s %.0f%%".format(it.label, 100 * v(Tally.hungryBest(it)) / hg(Tally.Hungry.RANKED_OUT_WEEKS).coerceAtLeast(1.0)) },
        100 * hg(Tally.Hungry.HERD_WEEKS) / hungryWeeks, hg(Tally.Hungry.HERD_HEADS) / hungryWeeks, 100 * hg(Tally.Hungry.LARDER_WEEKS) / hungryWeeks))
    // (What each kind of food paid the gatherers against the rate they stopped at, and how often it was taken up: whole run, then by month for each.)
    fun pay(f: Food, m: Int, k: Tally.Pay) = v(Tally.pay(f, m, k))
    println("what each food paid the gatherers (best offer a week, percent of the rate they stopped at: 100 = level with it), and the share of weeks on offer it was taken up in, whole run, then by month (Jan..Dec) as taken%/pay%:")
    for (f in Food.entries) {
        val offered = (0 until 12).sumOf { pay(f, it, Tally.Pay.OFFERED) }
        if (offered <= 0.0) continue
        println("     %-12s on offer %.0f band-weeks; taken up %.0f%%; mean pay %.0f%%; by month %s".format(f.label, offered,
            100 * (0 until 12).sumOf { pay(f, it, Tally.Pay.TAKEN) } / offered, (0 until 12).sumOf { pay(f, it, Tally.Pay.PERCENT) } / offered,
            (0 until 12).joinToString(" ") { m -> val n = pay(f, m, Tally.Pay.OFFERED).coerceAtLeast(1.0)
                "%.0f/%.0f".format(100 * pay(f, m, Tally.Pay.TAKEN) / n, pay(f, m, Tally.Pay.PERCENT) / n) }))
    }
    val wanted = Tally.ClothesMade.entries.sumOf { v(Tally.clothesMade(it)) }
    println("bands' clothes making, last year (band-weeks clothes were wanted: %.0f%% of band-weeks; by what stopped them): ".format(100 * wanted / weeks) +
        Tally.ClothesMade.entries.joinToString(", ") { c -> "%s %.0f%%".format(c.label, 100 * v(Tally.clothesMade(c)) / wanted.coerceAtLeast(1.0)) })
}
