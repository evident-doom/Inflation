package inflation.ecology

import inflation.ecology.HexFauna.Companion.LEAVE_CROWD
import inflation.ecology.HexFauna.Companion.newbornOfYoung
import inflation.ecology.HexFauna.Companion.newbornShare
import inflation.ecology.trace.*
import inflation.ecology.HexFauna.Companion.EXTINCT
import inflation.ecology.HexFauna.Companion.OUTBREAK_START
import inflation.ecology.HexFauna.Companion.STRIFE_YOUNG
import inflation.ecology.HexFauna.Companion.YOUNG_WEIGHT
import inflation.Par
import inflation.EnumFloats
import inflation.enumFloats
import inflation.Profile
import inflation.world.Place
import inflation.world.get
import inflation.world.set
import inflation.Books
import inflation.world.Date
import inflation.world.Weather
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import inflation.Tuning
import inflation.min

// The residents' births and deaths: the young born in season, what kills grown and young, and the books of their deaths.

/**
 * The share of a grown [k]'s body at [p] that is fat: the most it can carry ([Species.mostFatShare]) as far as its
 * reserves are full ([reserve] against [Species.maxFatDays]). Fat at the end of a lean winter, fat in a good autumn.
 */
fun HexFauna.fatShare(k: Int, p: Place): Float {
    val s = kinds[k]
    return s.mostFatShare * (reserve[k][p] / s.maxFatDays.coerceAtLeast(1e-3f)).coerceIn(0f, 1f)
}

internal fun HexFauna.breedAndDie(weather: Weather, date: Date) {
    stepDamp(); reckonShared()
    // (Each kind's places in [BREED_BLOCKS] blocks that keep a hex whole, each block on its own core with its own tallies, added
    // up after in block order: the blocks do not depend on the cores, so a run is the same on any number of them.)
    val blocks = BREED_BLOCKS; val bounds = breedBounds(blocks)
    val deadB = Array(kinds.size * blocks) { DoubleArray(ResidentDeath.entries.size) }
    val fadedB = DoubleArray(kinds.size * blocks); val bornB = DoubleArray(kinds.size * blocks); val eggsB = DoubleArray(kinds.size * blocks)
    // Each kind on its own core, with its own carcasses, added up after.
    val carcasses = Array(kinds.size) { FloatArray(n) }
    val bornBook = land.books?.adder(Books.Stuff.MATTER, "residents born and grew up")
    stepYoungShare(date, bornBook)
    val ids = kindIds.toList()
    // (Each kind's leave table made before its blocks share it: [makeLeaving].)
    for (k in ids) makeLeaving(k)
    Par.forEach("residents: births, deaths", ids.size * blocks) { job -> val k = ids[job / blocks]; val blk = job % blocks; val kb = k.i * blocks + blk
        Profile.kind("residents: births, deaths", kinds[k].name) {
        val s = kinds[k]
        val carcassKg = carcasses[k]
        val grow = years / s.yearsToMaturity
        val thinGone = if (tuning.thinFadeDays > 0f) HexFauna.EXTINCT_FLOOR else EXTINCT
        val a = adults[k]; val y = young[k]; val f = fed[k]; val dk = dry[k]; val leavingK = leaving[k]
        val hz = enumFloats<Danger>()
        for (pi in bounds[blk] until bounds[blk + 1]) { val p = Place(pi)
            if (a[p] + y[p] <= 0f) { dk[p] = 0f; continue }
            val area = land.areaKm2[p]
            // Births: half the adults are mothers; a mother bears what her food and reserves can build.
            val share = seasonShare(k, p, date)
            // (The crowding the step's deaths go by is the step's midway heads: the heads it began with and half the young
            // born in it. One reckoning at any step length (plan section 52.A.1): charged with its end's crowd, the whole step
            // would die as crowded as it ends.)
            var crowdHeads = a[p] + y[p]
            var bornHere = 0f
            val line = breedingLine(s)
            if (share > 0f) {
                bred[k][p] += share
                val hatch = hatching(s, p)
                val laid = dueLaid(k, p, protein[k][p], share); val due = laid * hatch
                val brought = broughtShare(k.i, p)
                val born = 0.5f * a[p] * due * breeding(s, due, reserve[k][p], fedByFood[k][p], days, line, brought)
                crowdHeads += 0.5f * born
                y[p] += born
                bornHere = born
                // (The eggs the robbers took are left as carrion at the nest, as the hens made them.)
                // (As many of the eggs as of the hatched the hens' food and reserves build: [breeding]'s share of them.)
                if (hatch < 1f && laid > 0f) { val robbed = 0.5f * a[p] * laid * (1f - hatch) * breeding(s, due, reserve[k][p], fedByFood[k][p], days, line, brought) * area
                    val eggKg = HexFauna.newbornShare(s, s.birthMonth) * s.massKg
                    carcassKg[p] += robbed * eggKg; bornBook?.add((robbed * eggKg).toDouble()); eggsB[kb] += robbed.toDouble() }
                bornB[kb] += (born * area).toDouble()
                bornTrace?.invoke(k.i, p.i, born * area)
                bornBook?.add((born * area * youngShare[k.i] * s.massKg).toDouble())
                // The young are made of what their mothers ate: what the week's food did not build comes off the mothers' reserves (as in groups).
                if (born > 0f && a[p] > 0f) reserve[k][p] = max(0f, reserve[k][p] - fromReserves(s, born / (0.5f * a[p]), f[p], days, line))
            }
            // Deaths.
            // Thirst by the groups' rule: an animal drinks where water is within half its days without
            // water's going (or gets enough from green food and prey); beyond that, its days without water
            // mount week to week, and past what it can bear they kill as they do a pack.
            if (drinks(s, p)) dk[p] = 0f
            else dk[p] += Hazards.dryDays(s, days, f[p], land.plants.green[p])
            hazards(k, p, weather, date.month, f[p], dk[p], crowdHeads + keptKm2(k, p), hz)
            spent[k][p] = Hazards.spentAfter(s, spent[k][p], f[p], days)
            val hunger = hz[Danger.HUNGER]; val cold = hz[Danger.COLD]; val heat = hz[Danger.HEAT]; val thirst = hz[Danger.THIRST]; val disease = hz.disease()
            val crowd = hz[Danger.CROWD]
            // Where they are crowded far past the usual, now and then a plague breaks out among them.
            val over = crowd - 1f
            // (Mostly where they are hungry too, as their sickness of crowding: [Hazards.crowdStarts], [inflation.Tuning.crowdWellFed]; hunters
            // as plant-eaters, now their ground goes by their food, [HexFauna.holdersAt]: exempt, as fed as they always stood, plagues
            // held them in their stead, 0.2-0.4 of the cats a year, terb1202.)
            if (over > 0f && hash(p, k) < OUTBREAK_START * over * over * years * Hazards.crowdStarts(Hazards.condition(f[p], reserve[k][p], s.maxFatDays, line), tuning.crowdWellFed)) startOutbreak(s, hw.placeHex[p])
            val fireA = hz[Danger.FIRE_A]; val floodA = hz[Danger.FLOOD_A]; val snowA = hz[Danger.SNOW_A]
            val adultSum = s.backgroundMortality * years + hunger + cold + heat + thirst + disease + fireA + floodA + snowA + hz[Danger.STRIFE]
            val adultOdds = adultSum.coerceIn(0f, Hazards.MAX_GROWN_ODDS)
            val eagle = youngTakenOdds(s, p); val croc = crocodileOdds(p, weather)
            val starved = starvedOdds(protein[k][p])
            val youngSum = youngSum(s, hz, eagle, croc, starved)
            val youngOdds = youngSum.coerceIn(0f, Hazards.MAX_YOUNG_ODDS)
            // (The young born this step face its deaths only from their birth on: [StepClock.newbornExposure], 1 at one tick a step.)
            val yExposed = y[p] - bornHere * (1f - clock.newbornExposure)
            val da = a[p] * adultOdds; val dy = yExposed * youngOdds
            // (The causes are booked as shares of the deaths that happen: where the odds are capped, each cause is cut alike.)
            val ca = if (adultSum > 0f) a[p] * adultOdds / adultSum * area else 0f
            val cy = if (youngSum > 0f) yExposed * youngOdds / youngSum * area else 0f
            bookDeaths(k, p, ca, cy, hz, eagle, croc, starved, deadB[kb])
            sickBook[3 * k.i].add(((ca + cy) * hz[Danger.OUTBREAK]).toDouble())
            sickBook[3 * k.i + 1].add(((a[p] + y[p]) * area).toDouble()); sickBook[3 * k.i + 2].add(((a[p] + y[p]) * area * crowd * crowd).toDouble())
            a[p] -= da; y[p] -= dy
            carcassKg[p] += (da + youngShare[k.i] * dy) * area * s.massKg
            // Growing up.
            val up = y[p] * grow * growingShare(fedByFood[k][p], tuning.youngGrowthFull)
            y[p] -= up; a[p] += up
            // (Of a kind that holds ground, grown young are due to leave it, the more where it is crowded: [leaving].)
            leavingK?.let { it[hw.placeHex[p]] += up * area * leaveShare(a[p] + y[p], roomAt(k.i, p)) }
            bornBook?.add((up * area * (1f - youngShare[k.i]) * s.massKg).toDouble())
            // (Too thin to hold on: gone below the floor here, fading when they spill, [EXTINCT]; with t.thinFadeDays=0 gone below EXTINCT.)
            if (a[p] + y[p] < thinGone) { fadedB[kb] += ((a[p] + y[p]) * area).toDouble(); carcassKg[p] += (a[p] + 0.3f * y[p]) * area * s.massKg; a[p] = 0f; y[p] = 0f }
        }
    } }
    val dead = Array(kinds.size) { k -> DoubleArray(ResidentDeath.entries.size).also { d -> for (b in 0 until blocks) { val src = deadB[k * blocks + b]; for (c in d.indices) d[c] += src[c] } } }
    val faded = DoubleArray(kinds.size) { k -> var s = 0.0; for (b in 0 until blocks) s += fadedB[k * blocks + b]; s }
    for (k in kindIds) for (b in 0 until blocks) { bornThisWeek[k.i] += bornB[k.i * blocks + b]; eggsTakenThisWeek[k.i] += eggsB[k.i * blocks + b] }
    for (c in carcasses) for (p in land.places) carcassKg[p] += c[p]
    land.books?.let { b -> var sum = 0.0; for (p in land.places) sum += carcassKg[p]; b.flow(Books.Stuff.MATTER, "carcasses (to the soil)", -sum) }
    record?.foldResidents()
    for ((k, s) in kinds.withKinds()) {
        // (Summed place by place in order, so that a run is the same on any number of cores.)
        // (Added to the step's, not set: over a step of several ticks the residents may take each tick as a week, [HexSim.step].)
        deaths.merge(Tally.of(s, DeathCause.RESIDENT_HUNTERS), huntedByResidents[k].let { h ->
            var sum = 0.0
            for (p in h.indices) {
                sum += h[p]
                record?.let { it.animalKg[PlaceRecord.Cause.KILLED.ordinal][p] += h[p] * s.massKg }
                h[p] = 0f
            }
            sum
        }, Double::plus)
        for (c in ResidentDeath.entries) deaths.merge(Tally.of(s, c.cause), dead[k][c], Double::plus)
        if (faded[k] > 0.0) deaths.merge(Tally.of(s, FADED_OUT), faded[k], Double::plus)
        deaths.merge(Tally.of(s, DeathCause.PREY_FOUGHT_BACK), foughtBackDead[k].let { h ->
            var sum = 0.0
            for (p in h.indices) { sum += h[p]; record?.let { it.animalKg[PlaceRecord.Cause.KILLED.ordinal][p] += h[p] * s.massKg }; h[p] = 0f }
            sum
        }, Double::plus)
    }
}

/**
 * Books kind [k]'s deaths at place [p] by cause into [dd] (heads) and the place record (kg): [ca] and [cy] the
 * grown and young heads dying per unit of odds ([breedAndDie]), [hz] the week's [hazards], and the young's
 * [eagle], [croc]odile and [starved] odds.
 */
private fun HexFauna.bookDeaths(k: FaunaKind, p: Place, ca: Float, cy: Float, hz: EnumFloats<Danger>, eagle: Float, croc: Float, starved: Float, dd: DoubleArray) {
    val s = kinds[k]
    val hunger = hz[Danger.HUNGER]; val cold = hz[Danger.COLD]; val heat = hz[Danger.HEAT]; val thirst = hz[Danger.THIRST]; val disease = hz.disease()
    val fireA = hz[Danger.FIRE_A]; val floodA = hz[Danger.FLOOD_A]; val snowA = hz[Danger.SNOW_A]
    val fireY = hz[Danger.FIRE_Y]; val floodY = hz[Danger.FLOOD_Y]; val snowY = hz[Danger.SNOW_Y]
    dd[ResidentDeath.AGE] += ca * s.backgroundMortality * years
    dd[ResidentDeath.YOUNG_LOST] += cy * s.youngMortality * years
    dd[ResidentDeath.HUNGER] += (ca + Hazards.YOUNG_HARDER * cy) * hunger
    dd[ResidentDeath.COLD] += (ca + Hazards.YOUNG_HARDER * cy) * cold
    dd[ResidentDeath.HEAT] += (ca + Hazards.YOUNG_HARDER * cy) * heat
    dd[ResidentDeath.DISEASE] += (ca + cy) * disease
    // (Of the small hunters' share, [youngTakenOdds], the eagles' and the foxes'.)
    val byEagles = eaglesOnYoung(s, p); val byFoxes = eagle - byEagles
    dd[ResidentDeath.EAGLES] += cy * byEagles; dd[ResidentDeath.FOXES] += cy * byFoxes
    dd[ResidentDeath.FIRE] += ca * fireA + cy * fireY
    dd[ResidentDeath.FLOOD] += ca * floodA + cy * floodY
    dd[ResidentDeath.SNOW] += ca * snowA + cy * snowY
    dd[ResidentDeath.CROCODILES] += cy * croc
    dd[ResidentDeath.THIRST] += (ca + Hazards.YOUNG_HARDER * cy) * thirst
    dd[ResidentDeath.SHORT_OF_PROTEIN] += cy * starved
    val strife = hz[Danger.STRIFE]
    dd[ResidentDeath.RIVALS] += ca * strife; dd[ResidentDeath.YOUNG_KILLED_BY_RIVALS] += cy * STRIFE_YOUNG * strife
    record?.let { r ->
        val ka = ca * s.massKg; val ky = cy * s.massKg
        r.resident(k.i, p, PlaceRecord.Cause.HUNGER, (ka + Hazards.YOUNG_HARDER * ky) * hunger)
        r.resident(k.i, p, PlaceRecord.Cause.THIRST, (ka + Hazards.YOUNG_HARDER * ky) * thirst)
        r.resident(k.i, p, PlaceRecord.Cause.COLD, (ka + Hazards.YOUNG_HARDER * ky) * cold + ka * snowA + ky * snowY)
        r.resident(k.i, p, PlaceRecord.Cause.ILLNESS, (ka + ky) * disease)
        r.resident(k.i, p, PlaceRecord.Cause.KILLED, ky * (eagle + croc) + (ka + STRIFE_YOUNG * ky) * strife)
        r.resident(k.i, p, PlaceRecord.Cause.OTHER, ka * s.backgroundMortality * years + ky * (s.youngMortality * years + starved) +
            (ka + Hazards.YOUNG_HARDER * ky) * heat + ka * (fireA + floodA) + ky * (fireY + floodY))
    }
}

/**
 * What kills kind [k]'s animals at place [p] this week besides old age, as shares of them ([Danger.HUNGER] and the rest
 * into [out]): hunger fed [fed], cold and heat, thirst [dry] days without water, disease among [heads] of its kind per
 * km² ([Danger.SICK]; and a raging outbreak, [Danger.OUTBREAK]: together [HZ_DISEASE]), fire, flood and deep snow, for the grown and the young, and the hunters
 * ([huntedOdds]). The one rule residents die by ([breedAndDie], which takes the hunters' kills as they make
 * them) and weigh a place to stay or leave by ([stayOdds], [arriveOdds]).
 */
internal fun HexFauna.hazards(k: FaunaKind, p: Place, weather: Weather, month: Int, fed: Float, dry: Float, heads: Float, out: EnumFloats<Danger>, spentBefore: Float = spent[k][p]) {
    val s = kinds[k]
    // (Hunger, cold and heat, and thirst kill residents by the same rules as packs and bands.)
    val sleeping = asleep(k, p)
    out[Danger.HUNGER] = Hazards.hunger(s, spentBefore, fed, days)
    // (Each tick's cold or heat over the step kills as it would have ([Weather.overTicks]: the weather keeps its ticks), and thirst as the dry days mounted through the step.)
    // (The weak die the more of it: [Hazards.weakness], [inflation.Tuning.weakCold].)
    out[Danger.COLD] = if (sleeping) 0f else weather.overTicks(p) { Hazards.cold(s, feltC(s, p, it), month) } *
        (1f + tuning.weakCold * Hazards.weakness(s, fed, reserve[k][p]))
    out[Danger.HEAT] = if (sleeping) 0f else weather.overTicks(p) { Hazards.heat(s, feltC(s, p, it)) }
    out[Danger.THIRST] = if (dry <= 0f) 0f
        else Hazards.thirstOver(s, dry - min(dry, Hazards.dryDays(s, days, fed, land.plants.green[p])), dry, days, clock.tickDays)
    // (Crowded by its own kind and by those that share its parasites, counted as so many of its own: [sharersKm2].)
    // Crowding breeds the plagues ([outbreakDeaths]); the numbers are held by food, the hunters, the weather and the
    // plagues, not by a sickness set by numbers alone (that backstop was off since nosick1128 and huntab1128, and is gone).
    // A hunter is crowded against what its territories hold ([roomAt]), the room it moves, settles and fights by: against
    // its usual numbers, the leopards that filled the lean land stood crowded there and a quarter to two-fifths of their
    // deaths were plagues, bal7_1203. A plant-eater against what the place grows of its food ([crowdRoomAt]).
    val others = sharersKm2(k, p); val u = crowdRoomAt(k.i, p)
    out[Danger.CROWD] = Hazards.crowding(heads + others, u)
    // Damp ground breeds flukes and foot rot in the kinds that do not bear it ([wetSickness]).
    out[Danger.SICK] = wetSickness(s, p, fed) * years
    out[Danger.OUTBREAK] = outbreakDeaths(s, p)
    // Hunters hold ground, and the plant-eaters that hold it as they do (the bear, [Species.holdsGround]): past the numbers
    // their territories hold, those that find their need there ([HexFauna.holdersAt]), the floaters fight the holders and kill their young. Only the grown hold ground or float: the
    // young live on their parents' ([grownShare]). (Counted with the grown, each spring's litters put the places over their
    // holders, and the young died to rivals where territories stood empty: wolves at 0.3-0.7 of Fuller's line, lynx at
    // 0.1-0.3 of Herfindal's, while 40-60% of their heads fought, pred1202.)
    out[Danger.STRIFE] = if (s.carnivore || s.holdsGround) strife(heads * grownShare(k.i, p), holdersAt(k.i, p)) else 0f
    val (fireA, floodA, snowA) = calamities(s, p, weather, false)
    val (fireY, floodY, snowY) = calamities(s, p, weather, true)
    out[Danger.FIRE_A] = fireA; out[Danger.FLOOD_A] = floodA; out[Danger.SNOW_A] = if (sleeping) 0f else snowA
    out[Danger.FIRE_Y] = fireY; out[Danger.FLOOD_Y] = floodY; out[Danger.SNOW_Y] = if (sleeping) 0f else snowY
    // (And the hunters, resident and roaming, as they hunted there lately; [breedAndDie] takes their kills as they make them.)
    out[Danger.HUNTED] = huntedOdds(k, p, false)
}

/**
 * The share of kind [k]'s heads at place [p] that are grown: those that hold ground or float ([strife]); the young live on
 * their parents' ground. All of them where none stand there yet (those arriving, [ResidentMoving]).
 */
internal fun HexFauna.grownShare(k: Int, p: Place): Float {
    val a = adults[k][p]; val all = a + young[k][p]
    return if (all > 0f) a / all else 1f
}

/**
 * The share of a ground-holding kind's grown animals among [heads] a km² killed in a step by their own kind
 * ([Danger.STRIFE]; the young [STRIFE_YOUNG] times as many): none while the territories there hold them all
 * ([holdersKm2]: [HexFauna.holdersAt], those that find their need there); beyond, the floaters fight the holders for ground, each
 * floater the more often the more floaters there are to each holder, so the kind loses [Tuning.floaterDeaths] a year for
 * each floater to a holder (Olli 2026-11-30: crowding raises strife; /mnt/project-files/design/2026-11-30-strife-from-territories.md).
 * Where it settles is where the floaters' deaths and departures balance the births. (Before: past 2 times the usual
 * numbers, 2 deaths a year at twice them, growing with the square of the excess. As residents nothing else held them but
 * the breeding spacing: leopards rose fivefold in ten years, ab-residents 2026-10-31.)
 */
internal fun HexFauna.strife(heads: Float, holdersKm2: Float): Float {
    val d = tuning.floaterDeaths
    fun rate(n: Float) = if (holdersKm2 > 0f && n > holdersKm2) d * (n / holdersKm2 - 1f) else 0f
    if (clock.ticks == 1) return rate(heads) * years
    // (Over a step of several ticks they fight down toward the territories there are, the heads falling tick by tick: [Hazards.fallingOver].)
    return Hazards.fallingOver(heads, clock.ticks, years / clock.ticks) { n -> rate(n) }
}

/**
 * The heads per km² of the other kinds at place [p] that crowd kind [k] by sharing its parasites ([HexFauna.sharers]),
 * counted as so many of [k]'s own: each other kind's numbers against its usual density, times [k]'s usual. So two kinds
 * of one sort living together each sicken at half the numbers either would alone.
 */
internal fun HexFauna.sharersKm2(k: FaunaKind, p: Place): Float = shared[k.i][p.i]

/** Reckons [HexFauna.shared] from the numbers now ([sharersKm2]). */
internal fun HexFauna.reckonShared() {
    val rate = overTicks(HexFauna.GAME_WEEK); val foodRate = overTicks(HexFauna.USUAL_FOOD_WEEK)
    // (A save from before every hunter held ground by its food has none kept for the small hunters: begin it now.)
    for (k in kinds.indices) if (kinds[k].carnivore && gameMean[k].isEmpty()) gameMean[k] = FloatArray(n) { Float.NaN }
    val gameOnly = gameOnlyMean ?: Array(kinds.size) { k -> if (kinds[k].territories?.onGame == true) FloatArray(n) { Float.NaN } else FloatArray(0) }.also { gameOnlyMean = it }
    val yields = yieldMean ?: Array(kinds.size) { k -> if (kinds[k].carnivore) FloatArray(n) { Float.NaN } else FloatArray(0) }.also { yieldMean = it }
    val usuals = ThreadLocal.withInitial { FloatArray(kinds.size) }
    Par.forEachPlace("residents: shared crowding", n) { p ->
        // (Each against the room its crowding is reckoned by at the place, [crowdRoomAt]: what the place grows of its food
        // for a plant-eater, what its territories hold for a hunter. Reckoned once a kind, as the step began.)
        val u = usuals.get(); for (k in kinds.indices) u[k] = crowdRoomAt(k, p)
        // (And the nest robbers here: [HexFauna.hatching].)
        var rob = small.foxes[p.i]; for (k in nestRobberKinds) rob += (adults[k][p] + young[k][p]) * kinds[k].massKg * kinds[k].diet.smallPrey; nestRobbers[p.i] = rob
        for (k in kinds.indices) {
            val row = sharers[k]; var sum = 0f
            for (j in row.indices) { val w = row[j]; if (j == k || w <= 0f) continue
                val h = adults[j][p] + young[j][p]; if (h > 0f) sum += w * h / u[j] }
            shared[k][p.i] = sum * u[k]
            // (And the prey of its size a hunter that holds ground by it has here, lately: [HexFauna.usualAt].)
            val g = gameMean[k]
            if (g.isNotEmpty()) { val now = huntersFood(kinds[k], p); val m = g[p.i]; g[p.i] = if (m.isNaN()) now else m + (now - m) * rate }
            // (And what a hunter's foods here yield in a year, what its territories go by: [HexFauna.holdersAt].)
            val ym = yields[k]
            if (ym.isNotEmpty()) { val now = foodYield(kinds[k], p); val m = ym[p.i]; ym[p.i] = if (m.isNaN()) now else m + (now - m) * rate }
            // (And the game of its size alone, for a hunter whose field line goes with it: [HexFauna.gameOnlyMean].)
            val go = gameOnly[k]
            if (go.isNotEmpty()) { val now = preyBiomass(kinds[k], p); val m = go[p.i]; go[p.i] = if (m.isNaN()) now else m + (now - m) * rate }
            // (And a plant-eater's food here, about a year's mean: [HexFauna.foodScale].)
            val fm = foodMean[k]
            if (fm.isNotEmpty()) { val now = foodFor(kinds[k], p); val m = fm[p.i]; fm[p.i] = if (m.isNaN()) now else m + (now - m) * foodRate }
        }
    }
    if (tuning.usualByFood > 0f) reckonFoodRef()
}

/**
 * Deaths a year of [s] at place [p], fed [fed], of the sickness of damp ground: flukes, lungworm and foot rot, as damp as
 * the ground it grazes has been ([dampFor], of [HexFauna.damp]), for a kind as far as it does not bear it ([Species.dampTolerance]); far more
 * among the underfed, as crowding's.
 */
internal fun HexFauna.wetSickness(s: Species, p: Place, fed: Float): Float {
    val d = dampFor(s, p); if (!(d > 0f)) return 0f
    return HexFauna.WET_SICK * d * (1f - s.dampTolerance).coerceIn(0f, 1f) * (1f + HexFauna.MALNOURISHED * (1f - fed).coerceIn(0f, 1f))
}

/**
 * Brings each place's [HexFauna.damp] a step on: the share of it whose soil is sodden this week ([HexHydrology.saturated]:
 * marsh and bog, a flooded floodplain, a valley floor over a high water table), where the fluke's snails live and hooves
 * soften, followed at [HexFauna.DAMP_WEEK] a week. (Reckoned from the soil's water against what it holds, the winter
 * soil of the hills at field capacity counted as wet ground, and goats, sheep and gazelle sickened on their own hills.)
 */
internal fun HexFauna.stepDamp() {
    val h = land.hydro; val rate = overTicks(HexFauna.DAMP_WEEK)
    for (p in land.places) {
        val now = h.saturated(p)
        val d = damp[p.i]
        damp[p.i] = if (d.isNaN()) now else d + (now - d) * rate
    }
}

/**
 * The share of what a hunting mother of kind [k] at place [p] spares of her food that reaches her young ([breeding]): a
 * kill big enough to share feeds them at the carcass, or carried in the gut by a canid, so game and carrion reach them
 * whole; small prey caught one at a time takes a trip home a catch, which takes as long again as handling it
 * ([smallHandlingDaysPerKg]), on top of the days catching it took ([smallDaysPerKg]); and the time she has is her food's.
 * So of what she lives on as small prey ([ateShare]), the young get a catch's days over the catch's and the trip's. A
 * mother on voles keeps herself, but raises fewer young than one on roe (Canada lynx: kittens died when the hares
 * crashed, while the grown lived on squirrels and grouse, O'Donoghue et al. 1997, from memory). 1 for a kind that is
 * not a hunter, its milk made of its food.
 */
internal fun HexFauna.broughtShare(k: Int, p: Place): Float {
    val s = kinds[k]
    if (!s.carnivore || s.diet.smallPrey <= 0f) return 1f
    val small = ateShare(k, p, AnimalFood.SMALL_PREY)
    if (small <= 0f) return 1f
    val catching = smallDaysPerKg(s, p, partyHeads(s))
    if (!catching.isFinite()) return 1f - small
    val trip = smallHandlingDaysPerKg(s)
    return 1f - small * trip / (catching + trip)
}

/** The young a mother of kind [k] at place [p] is due this step, its [share] of her season, fed [protein] of her need for it ([youngDue]), and as far as her sodium there allows ([saltBreeding]). */
internal fun HexFauna.dueYoung(k: FaunaKind, p: Place, protein: Float, share: Float) =
    dueLaid(k, p, protein, share) * hatching(kinds[k], p)

/** [dueYoung] before the nest robbers' take: the eggs a hen of a kind that lays is due, the young of one that bears them live. */
internal fun HexFauna.dueLaid(k: FaunaKind, p: Place, protein: Float, share: Float) =
    youngDue(kinds[k], protein * saltBreeding(kinds[k], p), share)

/**
 * The share of [s]'s eggs at [p] that hatch rather than are robbed: 1 for a kind that bears its young live; else its
 * eggs lie [Species.nestDays] in the nest, taken at [inflation.Tuning.nestRobRate] a year for each kg/km² of the nest robbers there
 * ([HexFauna.nestRobbers]: each robbing kind by the share of its food it hunts as small prey, the ground's small finds a
 * nest is found among; the small life's foxes all of theirs). (What the hens spent on the robbed eggs is not charged them.)
 */
internal fun HexFauna.hatching(s: Species, p: Place): Float =
    if (s.nestDays <= 0f) 1f else exp(-tuning.nestRobRate * nestRobbers[p.i] * s.nestDays / Date.DAYS_PER_YEAR)

/**
 * The month kind [s]'s mothers start their year again ([bred]): the middle of the months outside its season as it
 * began ([Species.birthMonth]). (A place whose season has drifted over it lets its mothers bear part of a season again.)
 */
internal fun HexFauna.offSeason(s: Species) = offSeason(s, s.birthMonth)

/**
 * The share of her season a mother of kind [k] at place [p] bears this week of [date] ([dueYoung]): none out of the
 * place's season; else a week's share of the season ([Date.DAYS_PER_MONTH] days a month, so a month of four or five
 * weekly steps counts alike), no more than she has left ([bred]), and in the season's last week all she has left.
 */
private fun HexFauna.seasonShare(k: FaunaKind, p: Place, date: Date) = seasonShare(kinds[k], birthStart[k][p.i].toInt(), max(0f, 1f - bred[k][p]), date, days)

/** The share of [s]'s young at [p] the small hunters take in a step: eagles ([eaglesOnYoung]) and foxes ([foxesOnYoung]). */
internal fun HexFauna.youngTakenOdds(s: Species, p: Place) = eaglesOnYoung(s, p) + foxesOnYoung(s, p)

/** Eagles take the young of the smaller hoofed animals in the open: the share of [s]'s young at [p] they take in a step. */
internal fun HexFauna.eaglesOnYoung(s: Species, p: Place): Float {
    val k = slots[s.index]
    if (k < 0) return if (youngKgOf(s) <= EAGLE_PREY_KG) small.eagleRisk(p) * years else 0f
    // (Of a resident kind's young, those light enough: this year's newborn and the older young each at its own weight, [HexFauna.newbornOf].)
    val nb = newbornOf(k, p)
    val light = (if (newbornKg(k, p) <= EAGLE_PREY_KG) nb else 0f) + (if (olderYoungKg(k, p) <= EAGLE_PREY_KG) 1f - nb else 0f)
    return small.eagleRisk(p) * light * years
}

/**
 * Foxes and the other small carnivores (wildcats, martens, mongooses) find the young of the hoofed animals lying hidden in
 * their first weeks, as light as [FOX_PREY_KG]: the share of [s]'s young at [p] they take in a step, as many foxes as
 * there are ([HexSmallLife.foxRisk]), as far as the mother does not drive them off ([Species.defence]). What they kill
 * lies as carrion, which they and the jackals find first.
 */
internal fun HexFauna.foxesOnYoung(s: Species, p: Place): Float {
    // (By the newborn's own weight, not the mean of the young of all the years they take to grow: a roe's fawn weighs a kilo
    // or two, the yearlings beside it a dozen. Of the young, only the newborn's share is at risk. Their age is from the
    // births where they are ([birthStart], moved by [shiftBreeding]), not the kind's usual birth month.)
    val birth = birthMonthAt(s, p)
    if (s.massKg * HexFauna.newbornShare(s, youngMonth, birth) > FOX_PREY_KG) return 0f
    return small.foxRisk(p) * (1f - s.defence).coerceAtLeast(0f) * HexFauna.newbornOfYoung(s, youngMonth, birth) * years
}

/**
 * Brings each kind's young's weight ([HexFauna.youngShare]) to [date]'s, booking what they put on (or, as the year's
 * young join the last year's, the mean's fall) into [book] as growth: the young's weight in the stocks matches its flows.
 */
internal fun HexFauna.stepYoungShare(date: Date, book: java.util.concurrent.atomic.DoubleAdder?) {
    youngMonth = date.month
    for ((k, s) in kinds.withKinds()) {
        val now = HexFauna.youngShareIn(s, date.month); val d = now - youngShare[k.i]
        if (d == 0f) continue
        if (book != null) { var heads = 0.0; for (p in land.places) heads += young[k][p] * land.areaKm2[p]; book.add(heads * d * s.massKg) }
        youngShare[k.i] = now
    }
}

/** The month [s]'s young are born in at [p]: its residents' own there ([birthStart]), or its usual one for a kind not kept as residents. */
internal fun HexFauna.birthMonthAt(s: Species, p: Place): Int {
    val k = slots[s.index]
    return if (k >= 0) birthStart[k][p.i].toInt() else s.birthMonth
}

/** Crocodiles take the young that come down to warm rivers and lakes to drink: the share at [p] they take in a step. */
internal fun HexFauna.crocodileOdds(p: Place, weather: Weather) = water.crocodileRisk(p, weather) * years

/**
 * The odds, summed before any cap, that one of [s]'s young dies in a step besides the hunters' take: their usual deaths, the [hazards] in [hz]
 * (hunger, cold and thirst harder on them), [eagle]s and [croc]odiles, and, fed [protein] of their need for it, the
 * young short of protein ([starvedOdds]), which grow slowly and die more.
 */
private fun HexFauna.youngSum(s: Species, hz: EnumFloats<Danger>, eagle: Float, croc: Float, starved: Float) =
    youngFixed(s, hz, eagle, croc, starved) + Hazards.YOUNG_HARDER * hz[Danger.HUNGER] + hz[Danger.SICK] + STRIFE_YOUNG * hz[Danger.STRIFE]

/**
 * Of [youngSum], the odds that do not change with the numbers at a place or how well they are fed: their usual
 * deaths, cold and thirst, a raging outbreak, fire, flood and snow, [eagle]s, [croc]odiles and [starved] of protein.
 */
internal fun HexFauna.youngFixed(s: Species, hz: EnumFloats<Danger>, eagle: Float, croc: Float, starved: Float) =
    s.youngMortality * years + Hazards.YOUNG_HARDER * (hz[Danger.COLD] + hz[Danger.HEAT] + hz[Danger.THIRST]) + hz[Danger.OUTBREAK] + eagle +
        hz[Danger.FIRE_Y] + hz[Danger.FLOOD_Y] + hz[Danger.SNOW_Y] + croc + starved

/**
 * Of a grown one's odds of dying in a step ([adultShare] and old age), those that do not change with the numbers at a
 * place or how well they are fed: old age, cold, thirst, a raging outbreak, fire, flood, snow and the hunters.
 */
internal fun HexFauna.grownFixed(s: Species, hz: EnumFloats<Danger>) =
    s.backgroundMortality * years + hz[Danger.COLD] + hz[Danger.HEAT] + hz[Danger.THIRST] + hz[Danger.OUTBREAK] + hz[Danger.FIRE_A] + hz[Danger.FLOOD_A] + hz[Danger.SNOW_A] + hz[Danger.HUNTED]

/** The share of the young that die short of protein in a step, fed [protein] of their need for it. */
internal fun HexFauna.starvedOdds(protein: Float) = tuning.youngProteinDeaths * (1f - protein) * years

/** The share of the grown among [out] ([hazards]) that die this week, besides old age. */
internal fun HexFauna.adultShare(out: EnumFloats<Danger>) =
    out[Danger.HUNGER] + out[Danger.COLD] + out[Danger.HEAT] + out[Danger.THIRST] + out.disease() + out[Danger.FIRE_A] + out[Danger.FLOOD_A] + out[Danger.SNOW_A] + out[Danger.HUNTED] +
        out[Danger.STRIFE]

/**
 * The share of kind [k]'s grown residents at place [p] that would die next week if they stayed ([hazards]): fed as
 * they were this week, their days without water going on where they cannot drink.
 */
internal fun HexFauna.stayOdds(k: FaunaKind, p: Place, weather: Weather, out: EnumFloats<Danger>): Float {
    val s = kinds[k]
    val f = fed[k][p]
    val dryNext = if (drinks(s, p)) 0f else dry[k][p] + Hazards.dryDays(s, days, f, land.plants.green[p])
    hazards(k, p, weather, weather.date.month, f, dryNext, adults[k][p] + young[k][p] + keptKm2(k, p), out)
    return adultShare(out)
}

/** How many blocks of places [breedAndDie] splits each kind's into, for the cores: a fixed number, so a run is the same on any number of cores. */
private const val BREED_BLOCKS = 32

/** The first place of each of [blocks] blocks of about as many places, and [n] after the last; no hex's places are parted. */
private fun HexFauna.breedBounds(blocks: Int): IntArray {
    val b = IntArray(blocks + 1)
    for (i in 1 until blocks) {
        var q = max(b[i - 1], (n.toLong() * i / blocks).toInt())
        while (q in 1 until n && hw.placeHex[q] == hw.placeHex[q - 1]) q++
        b[i] = q
    }
    b[blocks] = n
    return b
}

/** A young of kind [k]'s weight now, kg ([youngShare]). */
internal fun HexFauna.youngKg(k: Int) = youngShare[k] * kinds[k].massKg

/** A young of [s]'s weight now, kg, for a kind kept as residents; the groups' fixed [YOUNG_WEIGHT] for any other. */
internal fun HexFauna.youngKgOf(s: Species): Float { val k = slots[s.index]; return if (k >= 0) youngKg(k) else YOUNG_WEIGHT * s.massKg }

/**
 * Of kind [k]'s young at a place, this year's newborn, counted from its birth month there ([birthMonthAt]): their share of the young ([newbornOfYoung], the cohorts alike), and their
 * weight now, kg ([newbornShare]); and the older young's ([olderYoungKg]). The hunters and eagles take each at its own
 * weight, as the foxes do ([foxesOnYoung]): pooled, an ostrich's 1.5 kg chicks stood as 38 kg birds beside the yearlings,
 * out of the jackals' and eagles' reach, and a boar's piglets as 31 kg (young1201).
 */
internal fun HexFauna.newbornOf(k: Int, p: Place) = newbornOfYoung(kinds[k], youngMonth, birthMonthAt(kinds[k], p))

internal fun HexFauna.newbornKg(k: Int, p: Place): Float =
    if (newbornOf(k, p) >= 1f) youngKg(k) else min(newbornShare(kinds[k], youngMonth, birthMonthAt(kinds[k], p)) * kinds[k].massKg, youngKg(k))

/** [newbornOf]: the weight of kind [k]'s young at [p] but this year's newborn, kg, so the two weigh as the young do ([youngKg]). */
internal fun HexFauna.olderYoungKg(k: Int, p: Place): Float {
    val f = newbornOf(k, p); if (f <= 0f || f >= 1f) return youngKg(k)
    val nKg = newbornKg(k, p)
    return ((youngKg(k) - f * nKg) / (1f - f)).coerceIn(nKg, kinds[k].massKg)
}

/**
 * The share of a ground-holding kind's young growing up at a place where its kind stands at [heads] per km² that leave it:
 * [Tuning.dispersalLeaveBase] of them wherever they are born (most young wolves leave the pack they were born in, young male
 * lions their pride, a young leopard, lynx or bear its mother's range), and more as the ground is crowded beyond the
 * territories there ([usual]: [roomAt]), up to that and [LEAVE_CROWD] more at twice them.
 */
internal fun HexFauna.leaveShare(heads: Float, usual: Float) = tuning.dispersalLeaveBase + LEAVE_CROWD * (heads / usual - 1f).coerceIn(0f, 1f)
