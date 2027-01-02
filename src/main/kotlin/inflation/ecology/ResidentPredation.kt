package inflation.ecology

import inflation.ecology.trace.*
import inflation.enumFloats
import inflation.ecology.HexFauna.Companion.FEAR_HALF
import inflation.ecology.HexFauna.Companion.YOUNG_WEIGHT
import inflation.world.Place
import inflation.world.Weather
import inflation.world.get
import inflation.world.set
import inflation.ecology.HexSmallLife.DeadPool
import inflation.Kg
import inflation.Par
import inflation.KgKm2
import inflation.KgM2
import inflation.min
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import java.util.concurrent.atomic.DoubleAdder

// The residents' hunters and their game: what each hunter sees and can catch, the kills they make, and the fear that keeps game away.

/** Notes [kg] of game killed at place [p], for the fear of it. */
fun HexFauna.killed(p: Place, kg: Kg) { fear[p] += kg.v / land.areaKm2[p] }

/** The odds that an animal of [kg] about place [p] is killed by the residents' hunters in a week, as they hunted there this week ([killRate]). */
fun HexFauna.residentKillOdds(kg: Float, p: Place, young: Boolean = false): Float {
    val rates = killRate
    var v = 0f
    for (k in kindIds) { val r = rates[k] ?: continue; if (r[p] > 0f) v += r[p] * kinds[k].preySize(kg, young) }
    return v
}

/** The heads of kind [k] kept by bands camped at [p] ([keptAt]), per km² of the place: they crowd its residents of their kind ([hazards]). */
internal fun HexFauna.keptKm2(k: FaunaKind, p: Place): Float {
    val bs = keptAt?.get(p.i) ?: return 0f
    var h = 0f
    for (b in bs) h += b.herds.herd.getOrElse(k.i) { 0f } + b.herds.herdYoung.getOrElse(k.i) { 0f }
    return h / land.areaKm2[p]
}

/**
 * The odds that a resident of kind [k] at place [p] (one of its young if [young]) is killed by hunters in a week, all of
 * them: the residents' hunters as they hunted there this week ([residentKillOdds]) and the hunting parties as they did
 * in their last week ([groupKilled]).
 */
fun HexFauna.huntedOdds(k: FaunaKind, p: Place, young: Boolean): Float {
    val s = kinds[k]
    val own = tuning.ownDanger
    fun at(kg: Float) = (1f - own) * (if (own < 1f) residentKillOdds(kg, p, young) else 0f) + own * (if (own > 0f) ownKillOdds(s, kg, p) else 0f)
    // (A young one: this year's newborn at their weight, the older young at theirs, by their shares: [HexFauna.newbornOf].)
    val hunted = if (!young) at(s.massKg) else { val f = newbornOf(k.i, p); f * at(newbornKg(k.i, p)) + (1f - f) * at(olderYoungKg(k.i, p)) }
    return hunted + groupKilled[k][p]
}

/**
 * The odds that an animal of kind [ps] weighing [kg] at place [p] is killed by the residents' hunters in a week, as they
 * hunted there this week: each hunter's take per kg of the game it could catch there ([killRate], reckoned on
 * [catchable] kg) times how often it comes on this kind by their hours ([Niches.meets]) and how catchable this one is
 * to it there ([catchable]: its shelter, speed and watchfulness on this ground). So a wild goat by its crags, a roe in
 * its thickets and an onager on the open plain know themselves safer there than where they are caught.
 */
fun HexFauna.ownKillOdds(ps: Species, kg: Float, p: Place): Float {
    val rates = killRate
    // (By patch: where this kind feeds, where each hunter searched, at the odds of each patch: as the hunters' kill rate is
    // reckoned on the game they met, [huntResidents].)
    val view = patchView(p, huntScratch.get().oddsView); val j = slots[ps.index]
    if (j >= 0) preyShares(j, p, view) else view.area.a.copyInto(view.shares.a)
    val gr = groundShelterOf(ps, p)
    var v = 0f
    for (h in kindIds) { val r = rates[h] ?: continue
        if (!(r[p] > 0f) || kinds[h] === ps) continue
        lastSplit(h.i, p, view)
        var c = 0f
        for (q in HuntPatch.entries) { val m = view.metIn(q); if (m > 0f) c += m * catchableIn(kinds[h], ps, kg, p, gr, view, q) }
        v += r[p] * Niches.meets(kinds[h], ps) * c }
    return v
}

/**
 * Folds the step's [huntedOdds] of each plant-eating kind into [HexFauna.huntedLately] and [HexFauna.huntedYoungLately],
 * the old fading by [HexFauna.FEAR_KEEP] a tick (compounded over a step of several): every step, moving or not, after
 * the residents' hunters have hunted and with the parties' last week's kills ([groupKilled]).
 */
internal fun HexFauna.noteHunted() {
    val keep = clock.keep(HexFauna.FEAR_KEEP)
    for (k in kindIds) {
        if (kinds[k].carnivore) continue
        val g = huntedLately[k]; val y = huntedYoungLately[k]
        Par.forEachPlace("residents: hunted lately", n) { p ->
            g[p] = keep * g[p] + (1f - keep) * huntedOdds(k, p, false)
            y[p] = keep * y[p] + (1f - keep) * huntedOdds(k, p, true)
        }
    }
}

/**
 * Resident hunter [k] at place [p] hunts for up to [meat] of meat, as a pack of its kind would on the same ground (one
 * model for both): its grown go about in parties of its kind's usual size, each searching the place as a pack's party
 * searches its ground ([sweptKm2]'s going and senses, as far as the weather lets it see); each kind of game there, grown
 * and young, and the herds kept at bands' camps, is come
 * on and killed at a pack's odds ([killChance], [seenFirst]), takes a pack's days to stalk, kill and eat, and is weighed
 * also by the days its danger costs ([dangerDays]); the party takes the best first while they raise its rate (Charnov's
 * rule, as [Offers.takeUp]) for as many of the week's days as it needs ([spent]: the party-days its hunting took this
 * week so far), and none while its other food pays more a party-day ([minRate]). Its search image of each kind is a pack's at as many meetings as it has here ([SEARCH_HALF]).
 * Of each kill it eats what a party can (a beast's whole prey, gorging included: [Nourishment.PREY]), the best of it first
 * ([bestFirst]), or the best alone where kills come so easily that the muscle pays less than the next kill, after the scavengers about have had their share ([scavengedShare]); what it cannot,
 * and the parts it leaves ([MEAT_SHARE]), are left as carrion. Returns what it ate.
 */
internal fun HexFauna.huntResidents(k: FaunaKind, p: Place, meat: KgM2, weather: Weather, spent: FloatArray, minRate: Float = 0f): KgM2 {
    if (meat.v <= 0f) return KgM2.ZERO
    val hunter = kinds[k]
    val area = land.areaKm2[p]
    val partyHeads = (if (hunter.foragingParty > 0) minOf(hunter.foragingParty, hunter.groupSize) else hunter.groupSize).toFloat()
    val parties = adults[k][p] * area / partyHeads
    val daysLeft = days - spent[0]
    if (parties <= 0f || daysLeft <= 0f) return KgM2.ZERO
    // (What a party searches of the place in the week, and how open the ground and clear the view: as for a pack, [openness].)
    val seen = sightAt(land, p, weather)
    // (Over a step of several ticks the place is searched afresh each tick: as much as its area each.)
    val swept = min(area * clock.ticks, hunter.dailyTravelKm * days * 2f * hunter.senseKm * SEARCHING * seen)
    val cover = land.plants.cover(p)
    val open = VIGILANCE * (1f - cover) * openTo(hunter)
    val clear = 0.5f + 0.5f * seen / (1f - SIGHT_COVER * cover).coerceAtLeast(0.1f)
    // (Its kills eaten by the party and its young, grown and half the young as a pack's are ([ForageWeek.gutKg]): the more mouths
    // at a carcass, the sooner it is eaten. Counted for the grown alone, a cheetah with her cubs took 1.3 days over each
    // gazelle and ran out of days in the week among a hundred gazelle a km², fed 0.85 and dying of hunger, bal5_1203.)
    val grown = adults[k][p]
    val partyKg = (partyHeads + if (grown > 0f) 0.5f * partyHeads * young[k][p] / grown else 0f) * hunter.massKg
    val eats = 1f / (partyKg * EATING_RATE)
    // (The days a kg of a kill keeps it from hunting: its meal, [MEAL_RATE]. What a kg costs it in the gut's room is [eats].)
    val meal = 1f / (partyKg * MEAL_RATE)
    // (What the scavengers about take of each kill before the hunter has eaten it: [scavengedShare]. It goes on hunting
    // the sooner, and what they took lies as carrion for them.)
    val lost = scavengedShare(k, p)
    val most = max(partyHeads * hunter.dailyIntakeKg * days, partyKg * EATING_RATE * days)
    // The game on offer ([GameOffer]): each kind's grown and young, and each camp's kept herds, grown and
    // young; heads per km², each one's weight, its kills a party-day of searching, and the days each takes.
    val camps = keptAt?.get(p.i)
    // (The tables are this thread's, written over from the first offer on: only the [m] offers made are read, [HuntScratch].)
    val sc = huntScratch.get()
    sc.fit(4 * kinds.size + (camps?.sumOf { 2 * it.herds.herd.size } ?: 0))
    val kindOf = sc.kindOf; val part = sc.part; val campOf = sc.campOf
    val dens = sc.dens; val mass = sc.mass; val rate = sc.rate; val time = sc.time; val eat = sc.eat
    // (What the eaten share of each kill is worth, in kg of its meat as the whole carcass is: [bestFirst].)
    val worth = sc.worth
    // (The days each kill takes but its eating: its handling, stalks and danger.)
    val fixed = sc.fixed
    var m = 0
    var game = 0f
    // (For [offerTrace] alone: each offer's kill odds, meeting share, search image, catchability and seen-first odds.)
    val tr = offerTrace
    val trv = sc.trv
    // (Each offer's kill odds a try: the tries a kill takes are where the game fights back, [foughtBack].)
    val succ = sc.succ
    // (The young of a kind that lie out ([Species.liesOut]) in their first months: come on one by one, and not watching.)
    val month = weather.date.month
    // (An offer's kill odds a try [success], its meeting share [met], and for the trace its catchability and seen-first odds.)
    fun add(j: Int, pt: GameOffer, c: Int, d: Float, kg: Float, ps: Species, success: Float, met: Float, catchKg: Float, seenAt: Float, gladeKills: Float = -1f, gladeCatch: Float = -1f) {
        // (Its search image of the kind, by the packs' rule, m / (m + SEARCH_HALF): m the meetings with it over SEARCH_DAYS, as
        // often as it comes on them here. A resident lives its life on this ground and knows its game: it keeps to the kinds it
        // meets often and passes up what has grown rare there, the switching that lets scarce game recover.)
        val meets = d * swept * met / days
        val known = meets * SEARCH_DAYS.toFloat()
        val r = meets * success * known / (known + SEARCH_HALF)
        if (!(r > 0f)) return
        val meat1 = min(kg * (1f - lost), most)
        kindOf[m] = j; part[m] = pt; campOf[m] = c; dens[m] = d; mass[m] = kg; rate[m] = r; eat[m] = meat1; worth[m] = meat1 * bestFirst(meat1 / kg)
        succ[m] = success.coerceIn(1e-3f, 1f)
        fixed[m] = handlingDays(hunter, kg) + (STALK_DAYS + dangerDays(hunter, ps, kg, partyHeads)) / succ[m]
        time[m] = fixed[m] + meat1 * meal
        if (tr != null) { trv[7 * m] = success; trv[7 * m + 1] = met; trv[7 * m + 2] = known / (known + SEARCH_HALF); trv[7 * m + 3] = catchKg; trv[7 * m + 4] = seenAt
            trv[7 * m + 5] = gladeKills; trv[7 * m + 6] = gladeCatch }
        m++
    }
    // The herds kept at camps, met on the place as a whole at its mean cover.
    fun offer(j: Int, pt: GameOffer, c: Int, d: Float, kg: Float, ps: Species, guard: Float, groupHeads: Float, shelter: Float) {
        if (d <= 0f) return
        val catchKg = catchable(hunter, ps, kg, p, shelter, cover)
        game += d * kg * catchKg
        val success = killChance(catchKg, 1f) * guard
        if (!(success > 0f)) return
        val seenAt = seenFirst(open, clear, null, ps, hunter, groupHeads)
        add(j, pt, c, d, kg, ps, success, Niches.meets(hunter, ps) * goesOn(seenAt, hunter, ps) / groupHeads.coerceAtLeast(1f), catchKg, seenAt)
    }
    // The game in the wild, hunted by patch (docs/design/woodland-predation.md): each kind met where it fed ([preyShares]),
    // as the party searches each patch ([splitSearch]: by the ground and its liking for it), at
    // each patch's odds. First the catchability of each offer in each patch.
    val view = patchView(p, sc.huntView)
    val wild = sc.wild; var wilds = 0
    val catchQ = sc.catchQ; val shareQ = sc.shareQ
    // (An offer's number a km² and weight: the grown, and the young as this year's newborn and the older, [HexFauna.newbornOf].)
    fun heads(j: Int, o: WildOffer, nb: Float) = when (o) { WildOffer.GROWN -> adults[j][p]; WildOffer.NEWBORN -> nb * young[j][p]; WildOffer.OLDER -> (1f - nb) * young[j][p] }
    fun weight(j: Int, o: WildOffer) = when (o) { WildOffer.GROWN -> kinds[j].massKg; WildOffer.NEWBORN -> newbornKg(j, p); WildOffer.OLDER -> olderYoungKg(j, p) }
    for ((j, s) in kindPairs) {
        // (Not other beasts of prey: hunters kill their rivals and their young, [Danger.STRIFE] and the lions' killing, but
        // do not live on them as game. As game, wolves and hyenas ate each other: a quarter of each's deaths.)
        if (j == k || s === hunter || Catalogue.beastOfPrey(s)) continue
        if (adults[j][p] + young[j][p] <= 0f) continue
        wild[wilds++] = j.i
        preyShares(j.i, p, view); shareQ.put(j.i, view.shares)
        val nb = newbornOf(j.i, p); val gr = groundShelterOf(s, p)
        for (o in WildOffer.entries) { if (heads(j.i, o, nb) <= 0f) continue
            val kg = weight(j.i, o)
            for (q in HuntPatch.entries) { val sh = view.shares[q]; if (sh <= 0f) continue
                catchQ[j.i, o, q] = catchableIn(hunter, s, kg, p, gr, view, q) } }
    }
    splitSearch(hunter, view)
    huntSplit[k]?.set(p, view.search[HuntPatch.OPEN], view.search[HuntPatch.WET])
    // (Each offer by patch, one rule with the bands' parties: [meetAndKill]. Summed, one offer of the kind's.)
    val share = sc.share; val catches = sc.catches; val meet = sc.meet
    fun offerWild(j: Int, o: WildOffer, pt: GameOffer, d: Float, kg: Float, ps: Species, groupHeads: Float, alone: Boolean) {
        if (d <= 0f) return
        shareQ.into(j, share); catchQ.into(j, o, catches)
        view.meetAndKill(meet, hunter, ps, clear, null, 1f, alone, false, share, catches)
        // (The game it could catch, as it meets it: what its kills are reckoned on for the odds of being hunted, [ownKillOdds].)
        game += d * kg * meet.caught
        if (!(meet.met > 0f) || !(meet.hit > 0f)) return
        add(j, pt, -1, d, kg, ps, meet.hit / meet.met, Niches.meets(hunter, ps) * meet.met / (if (alone) 1f else groupHeads.coerceAtLeast(1f)), meet.where,
            if (meet.meetAll > 0f) meet.seen / meet.meetAll else 0f, meet.gladeHit / meet.hit, meet.gladeCatch)
    }
    for (w in 0 until wilds) {
        val j = wild[w]
        val s = kinds[j]; val nb = newbornOf(j, p)
        // (Only the newborn lie out.)
        offerWild(j, WildOffer.GROWN, GameOffer.GROWN, heads(j, WildOffer.GROWN, nb), weight(j, WildOffer.GROWN), s, s.groupSize.toFloat(), false)
        offerWild(j, WildOffer.NEWBORN, GameOffer.YOUNG, heads(j, WildOffer.NEWBORN, nb), weight(j, WildOffer.NEWBORN), s, s.groupSize.toFloat(),
            s.liesOut && inflation.monthsFrom(birthMonthAt(s, p), month) < Species.LIE_OUT_MONTHS)
        offerWild(j, WildOffer.OLDER, GameOffer.YOUNG, heads(j, WildOffer.OLDER, nb), weight(j, WildOffer.OLDER), s, s.groupSize.toFloat(), false)
    }
    // (The herds kept at bands' camps there, as their kind in the wild, come on as one band of all their heads, through
    // each band's guard against beasts: [stalkGuard], by night its fire, dogs, watch and palisade, by day its dogs.)
    if (camps != null) for ((c, b) in camps.withIndex()) {
        val guard = stalkGuard(b, 0f, b.fencedNow()); val yh = b.herds.youngHerd()
        for (j in b.herds.herd.indices) {
            val all = b.herds.herd[j] + yh[j]
            if (j == k.i || all < 1f) continue
            val s = kinds[j]; val sh = preyShelter(s, p)
            offer(j, GameOffer.KEPT_GROWN, c, b.herds.herd[j] / area, s.massKg, s, guard, all, sh)
            offer(j, GameOffer.KEPT_YOUNG, c, yh[j] / area, YOUNG_WEIGHT * s.massKg, s, guard, all, sh)
        }
    }
    if (m == 0) return KgM2.ZERO
    // (Best first by kg a day of handling; taken while each raises the party's rate: the first [used] of [order].)
    val order = sc.order; val key = sc.key
    var gain = 0f; var spentRate = 1f; var used = 0
    fun ranked() {
        // (A stable sort, highest first: ties keep the offers' order, as a stable sort by descending worth a day did.)
        for (i in 0 until m) { key[i] = worth[i] / time[i]; order[i] = i }
        for (i in 1 until m) {
            val o = order[i]; val kv = key[o]; var at = i - 1
            while (at >= 0 && java.lang.Float.compare(kv, key[order[at]]) > 0) { order[at + 1] = order[at]; at-- }
            order[at + 1] = o
        }
        gain = 0f; spentRate = 1f; used = 0
        for (r in 0 until m) {
            val i = order[r]
            if (worth[i] / time[i] <= gain / spentRate) break
            gain += rate[i] * worth[i]; spentRate += rate[i] * time[i]; used++
        }
    }
    // How much of each kill it eats: it leaves a carcass once the next kg of it pays less a day of eating than its hunting
    // does on the whole (the marginal-value rule, Charnov 1976). It eats the best first ([bestFirst]): the organs and fat,
    // then the muscle, worth less a kg the more of it is gone, down to [MUSCLE_TAIL] for the last scraps off the bone. So
    // where kills come easily it eats the best of each, leaves the rest as carrion and kills the more, as lynx kill more
    // roe where roe are many (Nilsen et al. 2009, from memory); where kills are hard it eats them through. A kg at a given
    // share of a kill pays the same whatever the kill, so it eats the same share of all of them: where the next kg's worth
    // ([eatenWorth]) meets its rate at that share, found by going to it from the whole a few times. (Leaving the muscle
    // at once, all or nothing, the cats ate a seventh of each gazelle in the open, and the gazelle fell to half, gz1222.)
    ranked()
    run {
        val whole = sc.whole; eat.copyInto(whole, 0, 0, m)
        var share = 1f
        repeat(SHARE_STEPS) {
            // (The share at which a kg eaten pays as much a day as its hunting, [eatenWorth] at the party's eating rate.)
            val next = shareAtWorth(gain / spentRate * eats * WHOLE_WORTH)
            if (abs(next - share) < 0.02f) return@run
            share = next
            for (i in 0 until m) {
                val e = min(whole[i], share * mass[i])
                eat[i] = e; worth[i] = e * bestFirst(e / mass[i]); time[i] = fixed[i] + e * meal
            }
            ranked()
        }
    }
    // (The days it hunts: as many as the meat asked for takes at that rate, as far as the week goes.)
    val intake = gain / spentRate
    // (Not while its other food pays better a day spent: [minRate], kg a party-day, as a pack ranks its foods, [Offers].)
    if (!(intake > 0f) || intake < minRate) { huntTrace?.invoke(k.i, p.i, intake, minRate, 0f, parties, 0f); return KgM2.ZERO }
    val d = min(daysLeft, meat.perKm2.v * area / parties / intake)
    spent[0] += d
    if (tr != null) for (r in 0 until used) { val i = order[r]; val h = handlingDays(hunter, mass[i]); val st = STALK_DAYS / trv[7 * i].coerceIn(1e-3f, 1f)
        tr(k.i, p.i, floatArrayOf(kindOf[i].toFloat(), part[i].ordinal.toFloat(), d, parties, rate[i], spentRate, trv[7 * i], trv[7 * i + 1], trv[7 * i + 2],
            h, st, fixed[i] - h - st, eat[i] * meal, eat[i], mass[i], dens[i], trv[7 * i + 3], trv[7 * i + 4], swept, eats, r.toFloat(), trv[7 * i + 5], trv[7 * i + 6])) }
    var ate = 0f; var killedKg = 0f
    // (The hunters its kills cost, heads per km²: [foughtBack].)
    var fought = 0f
    for (r in 0 until used) {
        val i = order[r]
        // (Taken from what is there as it falls, at most half of it a tick, as for a pack: [takenOfGame].)
        val kills = takenOfGame(parties * d * rate[i] / spentRate, dens[i] * area, days, clock.tickDays)
        if (!(kills > 0f)) continue
        val j = kindOf[i]; val s = kinds[j]; val kg = mass[i]
        val perKm2 = kills / area
        when (part[i]) {
            GameOffer.GROWN -> { adults[j][p] = max(0f, adults[j][p] - perKm2); huntedByResidents[j][p] += kills; killsByHunter[2 * (k.i * kinds.size + j)].add(kills.toDouble()) }
            // (Its young killed at their own weight, newborn or older, while the young are kept at their mean: the difference a known leak.)
            GameOffer.YOUNG -> { youngPoolLeak?.add((kills * (kg - youngKg(j))).toDouble()); young[j][p] = max(0f, young[j][p] - perKm2); huntedByResidents[j][p] += kills; killsByHunter[2 * (k.i * kinds.size + j) + 1].add(kills.toDouble()) }
            GameOffer.KEPT_GROWN, GameOffer.KEPT_YOUNG -> { val b = camps?.get(campOf[i]) ?: continue
                // (What it takes of the herds comes out of the bands' herds, the band to learn of it as it keeps them: [Herd.herdTaken].)
                val from = if (part[i] == GameOffer.KEPT_YOUNG) b.herds.youngHerd() else b.herds.herd
                val heads = min(from[j], kills)
                from[j] -= heads
                if (diagnostics.huntSteps) campTaken[j][if (part[i] == GameOffer.KEPT_YOUNG) 0 else 1].add(heads.toDouble())
                if (b.herds.herdTaken.size != b.herds.herd.size) b.herds.herdTaken = FloatArray(b.herds.herd.size)
                b.herds.herdTaken[j] += heads
                retaliate(k.i, p, heads)
                keptTakenBy.computeIfAbsent(hunter) { DoubleAdder() }.add(heads.toDouble())
            }
        }
        if (diagnostics.huntSteps && camps != null && (part[i] == GameOffer.GROWN || part[i] == GameOffer.YOUNG)) campTaken[j][if (part[i] == GameOffer.YOUNG) 2 else 3].add(kills.toDouble())
        fought += perKm2 * foughtBack(hunter, s, kg) / succ[i]
        killedKg += kills * kg
        val eaten = kills * eat[i]
        // (It eats the best of each kill first, so what it ate is worth more a kg the less of the kill it had: [bestFirst].)
        ate += kills * worth[i]
        // (What it could not eat of each kill, and the parts it leaves of what it did, lie as carrion.)
        small.deposit(DeadPool.CARRION, p, KgKm2((kills * (kg - eat[i]) + eaten * (1f - MEAT_SHARE)) / area).perM2)
        ateBook?.add(-(eaten * MEAT_SHARE).toDouble())
    }
    // (The kg it killed of the game as catchable, for the odds of being hunted: [residentKillOdds].)
    if (game > 0f) killRate[k]?.let { it[p] += killedKg / area / game }
    if (killedKg > 0f) killedKgByCountry[k.i * inflation.world.Biome.entries.size + land.country.kind[p]].add(killedKg.toDouble())
    // (Those its game killed die, left where they fell; their meat is no longer to be found.)
    if (fought > 0f) {
        val dead = min(fought, adults[k][p])
        adults[k][p] -= dead
        foughtBackDead[k][p] += dead * area
        small.deposit(DeadPool.CARRION, p, KgKm2(dead * hunter.massKg).perM2)
    }
    // (Game takes fright at the kills, by their weight.)
    killed(p, Kg(killedKg))
    huntTrace?.invoke(k.i, p.i, intake, minRate, d, parties, ate)
    return KgKm2(ate / area).perM2
}

/** How much fear puts game off a place, 0..1. */
fun HexFauna.afraid(p: Place) = fear[p] / (fear[p] + FEAR_HALF)

/**
 * The resident game hunter [s] sees at place [p], kg per km²: every other kind there but the beasts of prey, grown and young (this year's newborn and the older at their own
 * weights, [HexFauna.newbornOf]), by its weight and how catchable it is ([catchable]). Resident hunters and the groups count it alike.
 */
fun HexFauna.game(s: Species, p: Place): Float {
    var v = 0f
    // (Each kind where it fed, at the odds of that ground: [catchOver].)
    val view = patchView(p, huntScratch.get().gameView)
    for ((j, ps) in kindPairs) {
        if (ps === s || Catalogue.beastOfPrey(ps)) continue
        val a = adults[j][p]; val y = young[j][p]
        if (a + y <= 0f) continue
        // (Its young as this year's newborn and the older, each at its own weight: [HexFauna.newbornOf].)
        val gr = groundShelterOf(ps, p); val nb = newbornOf(j.i, p); val nKg = newbornKg(j.i, p); val oKg = olderYoungKg(j.i, p)
        preyShares(j.i, p, view)
        v += a * ps.massKg * catchOver(s, ps, ps.massKg, p, gr, view) +
            y * (nb * nKg * catchOver(s, ps, nKg, p, gr, view) + (1f - nb) * oKg * catchOver(s, ps, oKg, p, gr, view))
    }
    return v
}

/**
 * The food hunter [s] lives on at place [p], kg per km², what its numbers follow ([HexFauna.usualAt]): the game of its size
 * ([preyBiomass]) for a hunter that lives mainly on game; for one that lives on small prey and carrion, each of its animal
 * foods as far as it lives on it: the game of its size, the small prey it reaches ([HexSmallLife.smallPreyReached]), the fruit and the
 * carrion lying there, weighed by their shares of its diet. (Counted whole, the game held a striped hyena, a tenth of whose
 * food it is, as if it lived on nothing else: settled 30 years, hyenas stood 10-14 times as thick as before and took more
 * boar, gazelle and roe than any other hunter, w1122 2026-11-23.)
 */
fun HexFauna.huntersFood(s: Species, p: Place): Float {
    if (HexFauna.holdsByPrey(s)) return preyBiomass(s, p)
    val d = s.diet
    var food = 0f; var shares = 0f
    // (Its animal foods by what it has lately lived on there ([ateShare]), on the catalogue's scale of animal to fruit.)
    val k = slot(s).i; val animal = d.animal
    val meat = animal * ateShare(k, p, AnimalFood.MEAT); val smallPrey = animal * ateShare(k, p, AnimalFood.SMALL_PREY); val carrion = animal * ateShare(k, p, AnimalFood.CARRION)
    if (meat > 0f) { food += meat * preyBiomass(s, p); shares += meat }
    if (smallPrey > 0f) { food += smallPrey * small.smallPreyReached(p, if (d.roots > 0f) SmallHunt.ROOT else SmallHunt.STALK); shares += smallPrey }
    if (carrion > 0f) { food += carrion * small.carrion[p.i] * 1e6f; shares += carrion }
    // (And the fruit it eats, as the carrion, by its share: a jackal's fruit, a sixth of its food, was left out, and its
    // territories followed the rest alone.)
    if (d.fruit > 0f) { food += d.fruit * this.food.fruit[p] * 1e6f; shares += d.fruit }
    return if (shares > 0f) food / shares else 0f
}

/**
 * What hunter [s]'s foods at place [p] yield in a year, kg per km²: the yearly production of the game of its size it can
 * get at ([gameYield]), of the small prey it reaches ([HexSmallLife.smallPreyReached], at [SMALL_PREY_YIELD]) and, as
 * carrion, of all the game there (whatever dies is food for someone), each as far as it lives on it, by the shares of its
 * diet. What its territories go by ([HexFauna.holdersAt]): a holder's ground yields its need, not merely feeds it this
 * week, so it cannot live on the small prey while it eats out the game it lives on (terp1203: with the ground going by
 * the week's food, the cats lived on rodents, roe fell to a tenth and lions to a hundredth).
 */
fun HexFauna.foodYield(s: Species, p: Place): Float {
    val d = s.diet
    if (d.animal <= 0f) return 0f
    // (By what it has lately lived on there ([ateShare]), not the catalogue's shares: where it lives on roe its room is
    // the roe's yield, where on voles the voles'. By the catalogue's, the small prey's 300 kg a km² a year held the lynx
    // as many among no roe as among 40 a km², rr1221.)
    val k = slot(s).i
    val meat = ateShare(k, p, AnimalFood.MEAT); val smallPrey = ateShare(k, p, AnimalFood.SMALL_PREY); val carrion = ateShare(k, p, AnimalFood.CARRION)
    var y = 0f
    if (meat > 0f) y += meat * gameYield(s, p, true)
    if (smallPrey > 0f) y += smallPrey * SMALL_PREY_YIELD * small.smallPreyReached(p, if (d.roots > 0f) SmallHunt.ROOT else SmallHunt.STALK)
    if (carrion > 0f) y += carrion * gameYield(s, p, false)
    return y
}

/**
 * The yearly production of the game at place [p], kg per km²: each kind's standing grown and young by its [yearlyYield];
 * for [byHunter], only as far as it is of a size [s] takes and the ground lets [s] get at it, as [preyBiomass] counts it,
 * and by how much more of it a hunter can secure where the game goes hungry ([hungryYield]).
 */
fun HexFauna.gameYield(s: Species, p: Place, byHunter: Boolean): Float {
    var v = 0f
    val rugged = land.ruggedness[p.i]
    val view = if (byHunter) patchView(p, huntScratch.get().yieldView) else null
    for ((j, ps) in kindPairs) {
        if (ps === s || Catalogue.beastOfPrey(ps)) continue
        val a = adults[j][p]; val y = young[j][p]
        if (a + y <= 0f) continue
        if (view == null) { v += yearlyYield(ps) * (a * ps.massKg + y * youngKg(j.i)); continue }
        val turn = yearlyYield(ps) * hungryYield(fed[j][p])
        val gr = groundShelterOf(ps, p); preyShares(j.i, p, view)
        val nb = newbornOf(j.i, p); val nKg = newbornKg(j.i, p); val oKg = olderYoungKg(j.i, p)
        fun kg(m: Float, young: Boolean) = m * s.preySize(m, young).let { if (it > 0f) it * leavesOver(s, ps, m, gr, view, rugged) else 0f }
        v += turn * (a * kg(ps.massKg, false) + y * (nb * kg(nKg, true) + (1f - nb) * kg(oKg, true)))
    }
    return v
}

/**
 * The share of its standing weight a kind of game bears in a year, from its own breeding: a female's young a year, half
 * its grown being females, spread over the years a head lives before it breeds and the one it breeds in; less the young
 * lost of chill, hunger and being lain on before any hunter comes ([Species.firstYearLost]), which no hunter lives on.
 * Deer 0.11, roe and gazelle 0.20-0.22, aurochs 0.07, boar 0.5. (Below what is taken of a growing herd, as it is of one
 * near its ceiling, where fewer young live: [inflation.Tuning.securedShare] takes the rest.) (Counting the lost too, a
 * boar's big litters, half of them dead in weeks, gave the oak woods twice the hunters' room their game yields, and the
 * cheetahs, lions and striped hyenas lived the most of them in the temperate forest, hunters-by-country on bal22_1206.)
 */
internal fun yearlyYield(s: Species) = 0.5f * s.youngPerFemale * (1f - s.firstYearLost.coerceAtLeast(0f)) / (1f + s.yearsToMaturity)

/**
 * How much more of a kind of game's yield its hunters can secure than [inflation.Tuning.securedShare] where it is fed
 * [fed] (0..1), as a factor on its yield: a holder secures that share of a well-fed herd's yield, the rest going to the
 * herd's own growth, its rivals and the weather; of a hungry herd, its weak die whether it takes them or not, and it
 * secures the yield's hungry share (1 - fed) whole: securedShare + (1 - securedShare) x (1 - fed), over securedShare. A
 * hunter's ground shrinks as its game crowds past its food, as wolves' do with their prey's numbers (Fuller's line), and
 * with it the hunters' numbers and kills rise there. (Before, the ground went by the herds' breeding alone: a herd of
 * slow breeders standing far past its food made little more room for hunters than one at its usual numbers, and onager
 * stood at 50 a km² where wolves stood at half Fuller's line and filled only half their ground, bal16_1205.)
 */
internal fun HexFauna.hungryYield(fed: Float): Float {
    val sec = tuning.securedShare
    return 1f + (1f / sec - 1f) * (1f - fed.coerceIn(0f, 1f))
}

/**
 * The share of its standing weight the small prey a hunter reaches bear in a year ([foodYield]): rodents raise up to 10
 * young a head a year, hares 4, birds 1.5 to 6, reptiles and tortoises fewer; of that, what one hunter secures is far less.
 * (A round figure, not a field one: at 3, the small prey held leopards and cheetahs at 10-100 times their numbers on thin game, yq1203; they are shared with the foxes, the birds of prey and every small hunter. What a hunter can catch of them, as a pack's party does, [smallDaysPerKg], holds the big ones off living on them.
 * At 1, with residents ranking small game against game, jackals stood at 0.1 a km², half the field's least, held by their rivals, bal3_1203.)
 */
const val SMALL_PREY_YIELD = 1.5f

/**
 * The prey of a size hunter [s] takes standing at place [p], kg per km²: every other kind there but the beasts of prey,
 * grown and young (newborn and older at their own weights, [HexFauna.newbornOf]), by its weight as far as it is of a size [s]
 * takes ([Species.preySize]) and as far as the ground here lets [s] get at it ([coverLeaves]). What hunters' numbers follow
 * ([HexFauna.usualAt], [HexFauna.holdersAt]), as the record measures it: however well the prey defends itself, but on the
 * ground the hunter hunts. (Counted whatever the cover, the boar and roe of the oak woods gave a cheetah as much room as
 * the gazelle of the steppe, and resident cheetahs stood at 0.07 a km² in the woods, three times the field's most, and
 * ate the gazelle down from the woods they lived in, cats1202; Olli 2026-12-02, "go ahead" on a hunter's room following
 * the game it can catch.)
 */
fun HexFauna.preyBiomass(s: Species, p: Place): Float {
    var v = 0f
    val rugged = land.ruggedness[p.i]
    val view = patchView(p, huntScratch.get().biomassView)
    for ((j, ps) in kindPairs) {
        if (ps === s || Catalogue.beastOfPrey(ps)) continue
        val a = adults[j][p]; val y = young[j][p]
        if (a + y <= 0f) continue
        val gr = groundShelterOf(ps, p); preyShares(j.i, p, view)
        val nb = newbornOf(j.i, p); val nKg = newbornKg(j.i, p); val oKg = olderYoungKg(j.i, p)
        fun kg(m: Float, young: Boolean) = m * s.preySize(m, young).let { if (it > 0f) it * leavesOver(s, ps, m, gr, view, rugged) else 0f }
        v += a * kg(ps.massKg, false) + y * (nb * kg(nKg, true) + (1f - nb) * kg(oKg, true))
    }
    return v
}

/**
 * The share of its chances at prey [ps] weighing [massKg] that hunter [s] keeps here against on open, flat ground, 0..1:
 * what the prey's [shelter], the [cover] and the [trees] take from it ([closingIn]: refuge, hiding, room to run, a clear
 * sprint, a runner of the open seeing it coming) for its way of hunting, and for a stalker that hunts from cover what the
 * open and flat take from it ([stalkFromCover], by [rugged]). So a stalker keeps most of it in the woods, a courser little.
 */
private fun HexFauna.coverLeaves(s: Species, ps: Species, massKg: Float, shelter: Float, cover: Float, trees: Float, rugged: Float): Float {
    val open = closingIn(s, ps, massKg, 0f, 0f, 0f)
    // (And as far as it hunts from cover, what the open takes from its stalk ([stalkFromCover]): against open ground, as
    // the rest, a stalker that needs cover would keep all of it everywhere and its room would not follow the cover.)
    return if (open > 0f) (closingIn(s, ps, massKg, shelter, cover, trees) / open).coerceIn(0f, 1f) * stalkFromCover(s, cover, rugged) else 0f
}

/**
 * [coverLeaves] over the patches kind [ps] fed in at [p] ([preyShares] in [v]): each patch's, by its share there. A
 * hunter's room follows the game wherever it feeds, at the odds of the ground it feeds on (hunting by patch,
 * docs/design/woodland-predation.md).
 */
private fun HexFauna.leavesOver(s: Species, ps: Species, massKg: Float, ground: Float, v: PatchView, rugged: Float): Float {
    var c = 0f
    for (q in HuntPatch.entries) if (v.shares[q] > 0f) c += v.shares[q] * coverLeaves(s, ps, massKg, shelterIn(ps, ground, v, q), v.cover[q], v.trees[q], rugged)
    return c
}

/**
 * How catchable an animal of kind [ps] weighing [massKg] (grown, or young) is for hunter [s] at place [p] this week,
 * 0..1: its size against what the hunter takes ([Species.preySize]), defence, refuge in broken ground, small prey
 * hiding in thick cover, and for stalkers, dark nights.
 */
fun HexFauna.catchable(s: Species, ps: Species, massKg: Float, p: Place): Float = catchable(s, ps, massKg, p, preyShelter(ps, p))

/** [catchable], given [shelter], [ps]'s [preyShelter] at [p]: for a caller that weighs its grown and young, or many hunters, alike. */
fun HexFauna.catchable(s: Species, ps: Species, massKg: Float, p: Place, shelter: Float): Float = catchable(s, ps, massKg, p, shelter, land.plants.cover(p))

/** [catchable], given [shelter] and the [cover] at [p] ([inflation.world.HexPlants.cover]): for a caller that weighs many kinds at one place. */
fun HexFauna.catchable(s: Species, ps: Species, massKg: Float, p: Place, shelter: Float, cover: Float): Float =
    catchableAt(s, ps, massKg, p, shelter, cover, land.plants.canopy(p))

/** [catchable] on ground of this [cover] and [trees] at [p] (a patch of it, [catchableIn]). */
internal fun HexFauna.catchableAt(s: Species, ps: Species, massKg: Float, p: Place, shelter: Float, cover: Float, trees: Float): Float =
    (s.preySize(massKg, young = massKg < ps.massKg) * (1f - youngDefence(ps, massKg) * condition(ps, p)) * closingIn(s, ps, massKg, shelter, cover, trees) *
        stalkFromCover(s, cover, land.ruggedness[p.i])).coerceIn(0f, 1f)

/**
 * The share of its stalk hunter [s] keeps at a place of this [cover] and broken ground ([HexLand.ruggedness]), 0..1: a
 * stalker that hunts from cover (its [Habitat.cover], where above 0) gets close the less, the more open and flat the
 * place, by [STALK_OPEN]. A leopard ambushes from thickets, gullies and rocks, and on a bare plain is seen long before it
 * is near: leopards are scarce on open plains, which they cross rather than hold, while cheetahs and lions own them
 * (from memory, not checked). Without it a leopard caught as well on the open steppe as in a wood, and there it stood at
 * 2.4 times main's numbers and killed more game than the gazelle bore, lt1222. Cheetahs, lions, wolves and people, whose
 * habitat cover is 0 or less, are untouched.
 */
internal fun stalkFromCover(s: Species, cover: Float, rugged: Float): Float {
    val fromCover = max(0f, s.habitat.cover) * s.stalking
    if (fromCover <= 0f) return 1f
    return 1f - STALK_OPEN * fromCover * (1f - max(cover, rugged)).coerceIn(0f, 1f)
}

/**
 * [stalkFromCover]: the share of its stalk a hunter that hunts wholly from cover ([Habitat.cover] and [Species.stalking]
 * 1) loses on bare, flat ground. An estimate.
 */
internal const val STALK_OPEN = 0.6f

/**
 * How much of its kind's defence game of kind [ps] at place [p] still has, 0..1, by how it has fed there ([HexFauna.fed]):
 * a hunter tests the herd and takes the weak, and the share of them grows as the food fails. All of it fed in full; at
 * fed f, 1 - [inflation.Tuning.weakCatch] x (1 - f). Wolves' kills run to the old, the young and those in poor marrow
 * (from memory: the Isle Royale moose, the Yellowstone elk), so the hunters take most where hunger would have taken
 * them, and least where the game is well fed. Hungry, it watches less (Illius and FitzGibbon 1994); weak besides, thin
 * past its fat, it runs worse: x (1 - [inflation.Tuning.weakEscape] x its [weakness]). 1 for a kind not living here as residents.
 */
internal fun HexFauna.condition(ps: Species, p: Place): Float {
    val k = slots[ps.index]
    if (k < 0) return 1f
    // (Hungry, it feeds head down and watches less; weak, it runs worse: [Hazards.weakness], [inflation.Tuning.weakEscape].)
    val watch = (1f - tuning.weakCatch * (1f - fed[k][p].coerceIn(0f, 1f))).coerceIn(0f, 1f)
    return watch * (1f - tuning.weakEscape * weakness(k, p)).coerceIn(0f, 1f)
}

/** How weak kind slot [k]'s residents at [p] are, 0..1 ([Hazards.weakness]): by how fed they were last week and the fat on them. */
internal fun HexFauna.weakness(k: Int, p: Place): Float = Hazards.weakness(kinds[k], fed[k][p], reserve[k][p])

/**
 * How well an animal of kind [ps] weighing [massKg] fends off a hunter, 0..1: its kind's [Species.defence] for a grown one,
 * less for the young by the square root of their weight against the grown's. A calf is guarded by its mother and the herd
 * but is no bull: lions take buffalo calves far more readily than grown buffalo, wolves moose calves than cows (from
 * memory). At [YOUNG_WEIGHT] of the grown's weight, about half the grown's defence.
 */
fun youngDefence(ps: Species, massKg: Float): Float = ps.defence * kotlin.math.sqrt((massKg / ps.massKg).coerceIn(0f, 1f))

/** How well game of kind [ps] can shelter at place [p] now ([Niches.shelter]), its ground's part as worked out for the run. */
fun HexFauna.preyShelter(ps: Species, p: Place): Float {
    val k = slots[ps.index]
    return if (k >= 0) Niches.shelter(ps, p, land, groundShelter[k][p]) else Niches.shelter(ps, p, land)
}

private fun HexFauna.closingIn(s: Species, ps: Species, massKg: Float, shelter: Float, cover: Float, trees: Float): Float {
    // Shelter: crags, dens, thickets and trees, as the prey uses them ([preyShelter]); small prey hide in any cover.
    // (Hunters that follow the scent find much of what hides; shelter counts for half against them.)
    // (But crags are a wild goat's whole defence: no hunter follows it up a cliff.)
    val refuge = 1f - (if (ps.climbing >= 0.5f) 1f else 0.5f) * SHELTER_EFFECT * shelter
    // Small prey hide in thick cover from hunters that run them down; a stalker uses the same cover to get close.
    val hide = 1f - HIDING * cover * (1f - s.stalking) * max(0f, 1f - massKg / HIDING_KG)
    // Stalkers hunt by night: dark weeks around the new moon hide them, bright ones give them away.
    val dark = 1f + MOON_DARK * s.stalking * (1f - 2f * moon)
    // A courser must run its quarry down; a stalker gets close unseen and needs no speed. (Against quarry faster than it,
    // a courser's chance falls with the square of their speeds: a chase is won or lost on the gap, and a wolf rarely runs
    // down a grown ostrich or onager in the open. Linear, a hunter a sixth slower than its quarry still closed in nine
    // times in ten.)
    // (A runner of the open plains ([watchesInOpen]) outruns only what it sees coming from afar: in thick cover a hunter is on
    // it at a bound, and its speed counts for the less, the thicker the cover. Without it gazelle, onagers, horses and
    // ostriches stood thick in the woods: dens1121.)
    val ratio = min(1f, s.speedKmh / ps.speedKmh).let { if (watchesInOpen(ps)) 1f - (1f - it) * (1f - cover) else it }
    val speed = s.stalking + (1f - s.stalking) * ratio * ratio
    // And it needs room to run: in thick woods and scrub a chase ends at the first tangle.
    val room = 1f - COURSING_COVER * (1f - s.stalking) * cover
    // And a sprinter needs a clear run: a hunter faster than any endurance runner wins on a dash of a few hundred metres,
    // seen and run over open ground, and among trees the trunks cut both the sight and the run, the more the longer the
    // dash its speed asks for ([sprintNeed]); with the square of the crowns' share ([inflation.world.HexPlants.canopy]), as
    // the gaps that hold a whole dash close up (Olli 2026-12-02). (Without it a cheetah kept 60% of its chances in a closed
    // wood and stood three times the field's most in the oak woods, cats1202/room1202.)
    val sprint = 1f - sprintNeed(s) * trees * trees
    // And first it must find it: among trees a hunter that goes by the eye sees game at tens of metres, not hundreds, and
    // walks past most of it, as far as the crowns close ([inflation.world.HexPlants.canopy]); one that waits in ambush lets
    // the game come to it, and one that goes by the nose ([Species.scent]) finds it by the wind.
    val sight = sightAmongTrees(s, trees, s.scent)
    return refuge * hide * dark * speed * room * sprint * sight
}

/**
 * [closingIn]'s finding: the share of the game a hunter that goes wholly by the eye and does not wait in ambush walks past
 * under a closed canopy. An estimate: in distance sampling the strip in which forest ungulates are seen runs to some 20-40 m,
 * against some 200 m and more in open woodland and savanna (from memory), a tenth or less; hunters make up much of it by
 * spoor, calls and waiting at trails and licks, so a closed canopy is taken to hide 0.8 of it.
 */
internal const val SIGHT_TREES = 0.8f

/**
 * [closingIn]'s finding among [trees] for hunter [s] going by a nose as keen as [scent]: the share of the game it does not
 * walk past ([SIGHT_TREES]), as far as it waits for its game ([Species.ambush]) or smells it.
 */
internal fun sightAmongTrees(s: Species, trees: Float, scent: Float) = 1f - SIGHT_TREES * trees * (1f - s.ambush) * (1f - scent)

/**
 * How much hunter [s] lives by a sprint, 0..1: by how far its speed passes an endurance runner's ([SPRINT_FROM_KMH]: wolves
 * and lions run their prey down or rush it from close by), full at [SPRINT_FULL_KMH]. The cheetah, at 105 km/h, all; every
 * other hunter here none.
 */
internal fun sprintNeed(s: Species) = ((s.speedKmh - SPRINT_FROM_KMH) / (SPRINT_FULL_KMH - SPRINT_FROM_KMH)).coerceIn(0f, 1f)

/** [sprintNeed]: the speed past which a hunter lives by a sprint, and the speed at which it lives by nothing else, km/h. Estimates. */
internal const val SPRINT_FROM_KMH = 60f
internal const val SPRINT_FULL_KMH = 100f


/**
 * How much a rival [s] ([Catalogue.residentRivals]) is put off place [p] by a much stronger hunting party standing there
 * ([strongest]): by the rule packs keep ([AVOID_STRONGER] where it is more than twice its band's [residentStrength]).
 */
internal fun HexFauna.outranked(s: Species, p: Place): Float {
    if (s !in Catalogue.residentRivals) return 0f
    return if (strongest[p] > 2f * residentStrength(s)) AVOID_STRONGER else 0f
}


/**
 * The share of each kill resident hunter [k] makes at place [p] that scavengers take before it has eaten it: the small ones
 * everywhere ([SMALL_SCAVENGED]: ravens, crows, vultures, eagles, foxes), and the big resident ones about ([BIG_SCAVENGED_MOST]
 * of it as their kg a km² come to [inflation.Tuning.bigScavengedHalf]): each kind that eats carrion, by its share of carrion in its diet and by
 * its weight against the hunter's (a bear drives a lynx off its kill, a jackal waits its turn). Real hunters kill two to three
 * times what they eat: Yellowstone's wolves killed 6-17 kg a wolf a day in winter of which some 3.3 was theirs once the
 * scavengers had theirs (NPS; Smith et al.), lynx a roe every 5-6 days (Okarma et al. 1997). The shares are estimates.
 */
internal fun HexFauna.scavengedShare(k: FaunaKind, p: Place): Float {
    val hunter = kinds[k]
    var kg = 0f
    for ((j, s) in kindPairs) {
        if (j == k || s.diet.carrion <= 0f) continue
        val heads = adults[j][p] + young[j][p]
        if (heads <= 0f) continue
        kg += heads * s.massKg * s.diet.carrion / s.diet.total.coerceAtLeast(1e-6f) * (s.massKg / (s.massKg + hunter.massKg))
    }
    // (A leopard hauls its kill up a tree where there are trees, out of the big ones' reach, as a pack's is out of a robber's: [Niches.killCached].)
    val big = BIG_SCAVENGED_MOST * kg / (kg + tuning.bigScavengedHalf) * (1f - Niches.killCached(hunter, p, land))
    return 1f - (1f - SMALL_SCAVENGED) * (1f - big)
}

/** [scavengedShare]: what the small scavengers take of a kill wherever it lies, and the most the big ones take (at [inflation.Tuning.bigScavengedHalf] of their kg a km², weighed, half that). Estimates. */
internal const val SMALL_SCAVENGED = 0.15f
internal const val BIG_SCAVENGED_MOST = 0.5f


/**
 * What a kg a hunter eats of a kill is worth against a kg of the whole carcass, when it eats [share] of it (0..1) and the
 * best first: the organs, the fat about the gut and the marrow ([BEST_SHARE] of the carcass), [BEST_WORTH] times a kg of
 * the muscle, then the muscle. 1 when it eats the whole kill; more the less of it it had, as scavengers take the poorer meat.
 * (A carnivore opens the belly and takes the liver, heart and fat first: they hold most of the fat, vitamin A and B12 and
 * iron it needs; lean muscle alone cannot feed it. The shares are estimates, from memory of the record.)
 */
internal fun bestFirst(share: Float): Float {
    val x = share.coerceIn(1e-3f, 1f)
    return eatenGot(x) / x / WHOLE_WORTH
}

/** What the first [x] (0..1) of a carcass is worth, eaten best first, in kg of the first muscle ([bestFirst]). */
private fun eatenGot(x: Float): Float {
    if (x <= BEST_SHARE) return BEST_WORTH * x
    val m = x - BEST_SHARE
    return BEST_WORTH * BEST_SHARE + m - (1f - MUSCLE_TAIL) * m * m / (2f * (1f - BEST_SHARE))
}

/** What the next kg of a carcass is worth when [x] (0..1) of it is eaten, best first, in kg of the first muscle ([bestFirst]). */
internal fun eatenWorth(x: Float): Float =
    if (x <= BEST_SHARE) BEST_WORTH else 1f - (1f - MUSCLE_TAIL) * (min(x, 1f) - BEST_SHARE) / (1f - BEST_SHARE)

/** The share of a carcass eaten best first at which the next kg is worth [w] ([eatenWorth]): all of the best at least, and at most the whole. */
internal fun shareAtWorth(w: Float): Float = when {
    w >= 1f -> BEST_SHARE
    w <= MUSCLE_TAIL -> 1f
    else -> BEST_SHARE + (1f - w) * (1f - BEST_SHARE) / (1f - MUSCLE_TAIL)
}

/**
 * [bestFirst]: the share of a carcass that is organs, gut fat and marrow, and what a kg of it is worth against a kg of
 * muscle. Estimates. (At 2.5 the hunters ate a third to a half of each kill where kills came easily, and the gazelle
 * fell to a quarter in 10 years; 1.25 with [MUSCLE_TAIL] 0.75 kept the roe, and nearer whole eating gained nothing
 * more, et1222 and ew1222.)
 */
internal const val BEST_SHARE = 0.15f
internal const val BEST_WORTH = 1.25f
/**
 * [bestFirst]: what a kg of the last of a carcass is worth, the hide, gristle and scraps off the bone, against a kg of
 * the first muscle: its worth falls evenly from that to this as it is eaten. An estimate: a cat gnaws a carcass to the
 * bone where kills are hard and leaves the half where they are easy (from memory of the kill studies). (0.25 before:
 * with [BEST_WORTH] 2.5 its value changed nothing, et1222.)
 */
internal const val MUSCLE_TAIL = 0.75f
/** A whole carcass's worth, eaten best first, in kg of the first muscle: what [bestFirst] scales by. */
internal val WHOLE_WORTH = eatenGot(1f)
/** How many times [huntResidents] goes to the share it eats of its kills before it settles. */
private const val SHARE_STEPS = 4

/** The game on offer to a resident hunter ([huntResidents]): a kind's grown, its young, and the herds kept at bands' camps, grown and young. */
internal enum class GameOffer { GROWN, YOUNG, KEPT_GROWN, KEPT_YOUNG }

/**
 * One thread's working tables for a resident's hunt ([huntResidents]) and the game reckonings ([ownKillOdds], [game],
 * [gameYield], [preyBiomass]; each its own [PatchView], so one may run inside another): made once a thread and written
 * over at each call, where they were made afresh for every hunter at every place (some 30% of the bytes a step made,
 * profile 2027-01-02). Each call reads only what it wrote: the offers up to its count, the views as [patchView] fills them.
 */
internal class HuntScratch(kinds: Int) {
    val huntView = PatchView(); val oddsView = PatchView(); val gameView = PatchView(); val yieldView = PatchView(); val biomassView = PatchView()
    val catchQ = OfferPatches(kinds); val shareQ = KindPatches(kinds)
    val share = enumFloats<HuntPatch>(); val catches = enumFloats<HuntPatch>(); val meet = PatchMeet()
    val wild = IntArray(kinds)
    /** The offers' tables ([huntResidents]), room for [room] offers. */
    private var room = 0
    var kindOf = IntArray(0); private set
    var campOf = IntArray(0); private set
    var part: Array<GameOffer> = emptyArray(); private set
    var dens = FloatArray(0); private set
    var mass = FloatArray(0); private set
    var rate = FloatArray(0); private set
    var time = FloatArray(0); private set
    var eat = FloatArray(0); private set
    var worth = FloatArray(0); private set
    var fixed = FloatArray(0); private set
    var succ = FloatArray(0); private set
    var whole = FloatArray(0); private set
    var key = FloatArray(0); private set
    var order = IntArray(0); private set
    /** For the hunt trace alone ([HexFauna.offerTrace]): seven numbers an offer. */
    var trv = FloatArray(0); private set
    /** Room for at least [offers] offers. */
    fun fit(offers: Int) {
        if (offers <= room) return
        room = offers
        kindOf = IntArray(offers); campOf = IntArray(offers); part = Array(offers) { GameOffer.GROWN }
        dens = FloatArray(offers); mass = FloatArray(offers); rate = FloatArray(offers); time = FloatArray(offers); eat = FloatArray(offers)
        worth = FloatArray(offers); fixed = FloatArray(offers); succ = FloatArray(offers); whole = FloatArray(offers); key = FloatArray(offers)
        order = IntArray(offers); trv = FloatArray(7 * offers)
    }
}
