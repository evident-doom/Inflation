package inflation.ecology

import inflation.ecology.trace.*
import inflation.Part
import inflation.enumFloats
import inflation.world.Hex
import inflation.world.toHexArray
import inflation.world.HexArray
import inflation.world.get
import inflation.world.set
import inflation.world.Biome
import inflation.world.Weather
import kotlin.math.max
import kotlin.math.min
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI

// Bands meeting: how new a meeting is, whether it ends in a raid, what each takes up of the other's ways, the country they tell of, partners exchanged, kin visited, food given and the favours owed for it.

/** Years between two meetings of the same bands after which a meeting is wholly new: news is told, a feast given, once a season. An estimate. */
internal const val MEETING_AGAIN_YEARS = 0.25f

/**
 * How new this meeting of [a] and [b] is, 0..1: 1 if they have not met within [MEETING_AGAIN_YEARS], less the more lately
 * they last met. Bands that meet every week share words, ways and company every time (their cultures come closer
 * gradually) but tell news and feast each other in proportion to it: over a season, once between them. Records the meeting.
 */
internal fun HexGroups.meetingFresh(a: HexGroup, b: HexGroup, weather: Weather): Float {
    val ba = a.band ?: return 1f; val bb = b.band ?: return 1f
    // (At the tick of the step the meeting falls on: [HexGroups.meetTick], 0 but for meetings spread over a step.)
    val now = stepOf(weather.date) + meetTick
    val last = ba.lastMet[b.id]
    ba.lastMet[b.id] = now; bb.lastMet[a.id] = now
    return if (last == null) 1f else ((now - last) / (MEETING_AGAIN_YEARS * ticksPerYear)).coerceIn(0f, 1f)
}

/**
 * Two bands meet. If one is hungry and the other well stocked, or one holds a feud against the
 * other's people, it may raid: the less they understand each other, the likelier. Otherwise they
 * talk: they bring a few words into line, the less successful band may take up the other's ways,
 * they show each other tools, and bands that marry out exchange partners, who bring their skills.
 * Returns true if it came to a raid.
 */
@Part("meetings: talk or raid")
internal fun HexGroups.meetingEndsInRaid(a: HexGroup, b: HexGroup, weather: Weather, rite: RiteGathering? = null, fresh: Float = 1f, strangers: Float = 0f,
                                          at: inflation.world.Hex = hw.placeHex[b.place]): Boolean {
    val bandA = a.band ?: return false; val bandB = b.band ?: return false
    bandA.ensureMarks(fauna.totemKinds); bandB.ensureMarks(fauna.totemKinds)
    val u = Language.understanding(bandA.words, bandB.words)
    val ab = Regard(bandA, b.id, bandB, u, hex); val ba = Regard(bandB, a.id, bandA, u, hex)
    if (rite != null && rite.site in bandA.rite && rite.site in bandB.rite) { ab.holy = true; ba.holy = true }
    val metAs = MetAs(ab, ba)
    tallyMeeting(metAs, Tally.MeetingEnd.MET)
    val raider = if (raid(a, bandA, b, bandB, ab, weather, at, rite != null)) bandA else if (raid(b, bandB, a, bandA, ba, weather, at, rite != null)) bandB else null
    if (raider != null) {
        tallyMeeting(metAs, Tally.MeetingEnd.RAIDED)
        if (ab.holy && rite != null) { if (raider === bandA) sacrilege(bandA, a.id, b.id, rite) else sacrilege(bandB, b.id, a.id, rite) }
        return true
    }
    // A band that sees sickness among the others may keep away: no talk, no partners, no feast.
    fun showsSickness(x: Band) = x.sick.sum() > SICK_SHOWS
    fun shuns(x: Band) = drawn(DialSite.SHUN_SICK, x.will[BandWay.SHUNNING_THE_SICK], rnd.nextFloat(), x.shunSick) { 0.5f }
    if ((showsSickness(bandB) && shuns(bandA)) || (showsSickness(bandA) && shuns(bandB))) {
        stats.meeting(Met.BANDS_KEPT_AWAY_FROM_THE_SICK)
        return false
    }
    // Meeting in peace makes them a little closer; how close they are colours the rest.
    // (What each meeting brings, as many times over as they met in the step: [HexGroups.meetTimes], [meetChance].)
    bandA.befriend(b.id, meetChance(TIE_MEET)); bandB.befriend(a.id, meetChance(TIE_MEET))
    val close = Regard.close(ab, ba)
    // The naming game: the larger band's word tends to win.
    repeat(WORDS_PER_MEETING * meetTimes) {
        val k = rnd.nextInt(Language.CONCEPTS)
        if (bandA.words[k] != bandB.words[k]) {
            if (rnd.nextFloat() < a.size.toFloat() / (a.size + b.size)) bandB.words[k] = bandA.words[k] else bandA.words[k] = bandB.words[k]
        }
    }
    // Ways are copied from the band that does better: more food in hand, more children.
    fun doing(g: HexGroup) = g.wellOff() + g.young.toFloat() / max(1, g.adults) +
        STANDING * (g.band?.let { b -> b.ornamentWorth / ORNAMENT_DAYS } ?: 0f) / max(1, g.size) +
            RENOWN * (g.band?.renown ?: 0f)
    val (lo, hi) = if (doing(a) < doing(b)) bandA to bandB else bandB to bandA
    // Each sees what the other holds, as far as it understands it.
    bandA.hear(bandB, u); bandB.hear(bandA, u)
    for (t in Tradition.entries) {
        if (hi.holds(t) == lo.holds(t)) continue
        // A mark goes the way most of the bands about go: either may take up the other's, the likelier the more of the bands
        // it has seen hold that way (one draw for the two, so neither comes first).
        val (from, to) = if (!t.mark) {
            if (rnd.nextFloat() < meetChance(COPY_TRADITION * u)) hi to lo else continue
        } else {
            val toA = meetChance(COPY_TRADITION * u * conformist(bandA.heardShare(t, bandB.holds(t))))
            val toB = meetChance(COPY_TRADITION * u * conformist(bandB.heardShare(t, bandA.holds(t))))
            when (takeUpSide(rnd.nextFloat(), toA, toB)) { TakeUp.A -> bandB to bandA; TakeUp.B -> bandA to bandB; TakeUp.NEITHER -> continue }
        }
        to.traditions[t] = from.holds(t)
        stats.meeting(if (from.holds(t)) Met.Of.TOOK_UP else Met.Of.TOOK_LEAVE_OF, t.name.lowercase())
    }
    // How they settle quarrels is copied from the band that does better, as a way of use is.
    if (hi.disputeWay != lo.disputeWay && rnd.nextFloat() < meetChance(COPY_TRADITION * u)) {
        lo.disputeWay = hi.disputeWay; stats.meeting(Met.BANDS_TOOK_UP_ANOTHERS_DISPUTE_WAY)
    }
    // A totem goes the same way as a mark: either may take up the other's as the other keeps it (none, if it ate of its own).
    val keptA = bandA.keptTotem; val keptB = bandB.keptTotem
    if (keptA != keptB) {
        val toA = meetChance(COPY_TRADITION * u * conformist(bandA.heardTotemShare(keptB)))
        val toB = meetChance(COPY_TRADITION * u * conformist(bandB.heardTotemShare(keptA)))
        when (takeUpSide(rnd.nextFloat(), toA, toB)) {
            TakeUp.A -> { bandA.totem = keptB; bandA.totemBroken = 0f; stats.meeting(Met.BANDS_TOOK_UP_ANOTHERS_TOTEM) }
            TakeUp.B -> { bandB.totem = keptA; bandB.totemBroken = 0f; stats.meeting(Met.BANDS_TOOK_UP_ANOTHERS_TOTEM) }
            TakeUp.NEITHER -> {}
        }
    }
    // And where bands that both bury their dead lay them.
    if (bandA.holds(Tradition.BURIAL) && bandB.holds(Tradition.BURIAL) && bandA.burialWay != bandB.burialWay) {
        val toA = meetChance(COPY_TRADITION * u * conformist(bandA.heardBurialShare(bandB.burialWay)))
        val toB = meetChance(COPY_TRADITION * u * conformist(bandB.heardBurialShare(bandA.burialWay)))
        when (takeUpSide(rnd.nextFloat(), toA, toB)) {
            TakeUp.A -> { bandA.burialWay = bandB.burialWay; stats.meeting(Met.BANDS_TOOK_UP_ANOTHERS_BURIAL) }
            TakeUp.B -> { bandB.burialWay = bandA.burialWay; stats.meeting(Met.BANDS_TOOK_UP_ANOTHERS_BURIAL) }
            TakeUp.NEITHER -> {}
        }
    }
    // And their style marks, each as a mark does: of no use, copied by what is seen most.
    for (t in 0 until STYLE_TRAITS) {
        val sa = bandA.style[t]; val sb = bandB.style[t]
        if (sa == sb) continue
        val toA = meetChance(COPY_TRADITION * u * conformist(bandA.heardStyleShare(t, sb)))
        val toB = meetChance(COPY_TRADITION * u * conformist(bandB.heardStyleShare(t, sa)))
        when (takeUpSide(rnd.nextFloat(), toA, toB)) {
            TakeUp.A -> { bandA.style[t] = sb; stats.meeting(Met.BANDS_TOOK_UP_ANOTHERS_STYLE) }
            TakeUp.B -> { bandB.style[t] = sa; stats.meeting(Met.BANDS_TOOK_UP_ANOTHERS_STYLE) }
            TakeUp.NEITHER -> {}
        }
    }
    // A way of life goes as a mark does, as far as a band holds its own loosely ([Band.livelihoodHold]): either may come to
    // hold the one the other shows (none shown by a band living against its own).
    val showA = bandA.shownLivelihood; val showB = bandB.shownLivelihood
    val toA = if (showB != null && showB != bandA.heldLivelihood) meetChance(COPY_TRADITION * u * conformist(bandA.heardLivelihoodShare(showB)) * (1f - bandA.livelihoodHold)) else 0f
    val toB = if (showA != null && showA != bandB.heldLivelihood) meetChance(COPY_TRADITION * u * conformist(bandB.heardLivelihoodShare(showA)) * (1f - bandB.livelihoodHold)) else 0f
    if (toA + toB > 0f) when (takeUpSide(rnd.nextFloat(), toA, toB)) {
        TakeUp.A -> if (showB != null) { bandA.heldLivelihood = showB; bandA.livedOther = 0f; stats.meeting(Met.BANDS_TOOK_UP_ANOTHERS_WAY_OF_LIFE) }
        TakeUp.B -> if (showA != null) { bandB.heldLivelihood = showA; bandB.livedOther = 0f; stats.meeting(Met.BANDS_TOOK_UP_ANOTHERS_WAY_OF_LIFE) }
        TakeUp.NEITHER -> {}
    }
    riteMeet(bandA, bandB, ab, ba)
    teach(bandA, bandB, u, (doing(a) - doing(b)).coerceIn(-1f, 1f))
    // And the sick among them pass on what is catching.
    passIllness(bandA, bandB, strangers, meetTicks)
    // Each tells the other of the country it knows round about, as far as they understand each other.
    // (News told is old: bands that meet again and again have little new to tell, [meetingFresh].)
    if (rnd.nextFloat() < u * (0.6f + 0.4f * close) * fresh) tellOfCountry(a, bandA, b, bandB, ab, ba, weather)
    // Partners: where either holds to marrying out, young adults change bands, both ways, between bands that understand each
    // other and keep the same ways the likelier.
    val marry = (if (bandA.holds(Tradition.EXOGAMY)) 0.5f else 0f) + (if (bandB.holds(Tradition.EXOGAMY)) 0.5f else 0f)
    // (As far as each would take partners from the other: [Regard.weds], the less willing of the two.)
    if (a.adults >= 2 && b.adults >= 2 && rnd.nextFloat() < meetChance(MARRY * marry * (0.5f + close) * min(ab.weds, ba.weds))) {
        marryOut(a, bandA, b, bandB)
        bandA.befriend(b.id, TIE_MARRY); bandB.befriend(a.id, TIE_MARRY)
        stats.meeting(Met.BANDS_EXCHANGED_PARTNERS); dealt(Dealing.Kind.PARTNERS, a, b)
        tallyMeeting(metAs, Tally.MeetingEnd.PARTNERS)
    }
    return false
}

/**
 * A chance [p] a meeting brings, over the [HexGroups.meetTimes] meetings one meeting stands for (a pair of bands that met
 * that many times in the step, [neighboursMeet]): 1 - (1 - p)^times; [p] itself for a single meeting.
 */
internal fun HexGroups.meetChance(p: Float) = if (meetTimes == 1) p else 1f - (1f - p.coerceIn(0f, 1f)).pow(meetTimes)

/** Which of two bands a meeting's one draw has take up the other's way: [A], [B], or neither. */
private enum class TakeUp { A, B, NEITHER }

/** The one draw [r] for the two sides of a take-up, so that neither comes first: A below [toA], B in the [toB] after it. */
private fun takeUpSide(r: Float, toA: Float, toB: Float) = if (r < toA) TakeUp.A else if (r < toA + toB) TakeUp.B else TakeUp.NEITHER

/**
 * How two bands stood toward each other as they met ([ab], one's regard of the other, and [ba]): how well they understood
 * each other, how far apart their customs were, and how wary the warier was. For the identity census: taken once, so that
 * all a meeting came to is counted in the classes it began in.
 */
internal class MetAs(ab: Regard, ba: Regard) {
    val understood = Tally.Understood.of(ab.understood)
    val customs = Tally.CustomsApart.of(ab.customsApart)
    val wary = Tally.Wary.of(max(ab.wariness, ba.wariness))
}

/**
 * Counts what came of two bands meeting ([what]) by how they stood toward each other ([metAs]): for the identity census.
 * Nothing in the model reads it back, and it draws no chance.
 */
internal fun GroupWorld.tallyMeeting(metAs: MetAs, what: Tally.MeetingEnd) {
    stats.tally(Tally.meetingsBy(metAs.understood, what), 1)
    stats.tally(Tally.meetingsBy(metAs.customs, what), 1)
    stats.tally(Tally.meetingsBy(metAs.wary, what), 1)
}

/**
 * Bands [a] and [b] (regarding each other as [ab] and [ba]) tell each other of the country round about,
 * the routes they know, where they met, where their homes and those of others they know are, the
 * appointments they keep, and the places they remember (as far as they trust each other).
 */
/**
 * The km of easy going about a home whose country bands that meet tell each other of ([tellOfCountry]): its people's day or
 * two of walking out ([DAY_WALK_KM]), by the ground ([reachOf]).
 */
internal fun GroupWorld.toldKm(): Float = 2f * DAY_WALK_KM

@Part("meetings: tell of country")
private fun HexGroups.tellOfCountry(a: HexGroup, bandA: Band, b: HexGroup, bandB: Band, ab: Regard, ba: Regard, weather: Weather) {
    val u = ab.understood
    val h0 = hw.placeHex[a.place]
    // (Of the country about each one's home: where they meet from hexes apart, as bands that hold their home hex do, each
    // comes away with a map of the other's country too.)
    val hb = hw.placeHex[b.place]
    // (The country about it is what its people walk, by the ground ([toldKm]): not across a strait or a cliff they cannot go.)
    val told = toldKm()
    for ((home, who) in if (hb == h0) arrayOf(h0 to a) else arrayOf(h0 to a, hb to b)) {
        searchedAtLeast(who, home, told, weather).forEachWithin(told) { h, _ ->
            if (bandA.knows(h)) bandB.learn(h, hex.size); if (bandB.knows(h)) bandA.learn(h, hex.size) }
    }
    stats.meeting(Met.BANDS_TOLD_OF_COUNTRY); dealt(Dealing.Kind.TOLD, a, b)
    // And of the ways they know further off: landmarks, and the legs between those they know, each about its own home.
    // (Within [ROUTE_TOLD_KM] of where each teller lives, by the going as it walks it ([searchedAtLeast]).)
    val routeKm = ROUTE_TOLD_KM.toFloat()
    val nearA = searchedAtLeast(a, h0, routeKm, weather); val nearB = searchedAtLeast(b, hb, routeKm, weather)
    val toldWays = routes.tell(bandA, bandB, h0) { nearA.km(it, routeKm) != null } + routes.tell(bandB, bandA, hb) { nearB.km(it, routeKm) != null }
    if (toldWays > 0) stats.meeting(Met.BANDS_TOLD_OF_ROUTES)
    // Where they met is a meeting place; and a band without an appointment, or with a weaker one,
    // takes up the other's (the more they are close, the likelier).
    val wk = stepOf(weather.date); val sMeet = PlaceMemory.seasonOf(weather.date.month)
    a.memory.mark(h0, sMeet, wk, ticksPerYear, a.memory.met, 1f); b.memory.mark(h0, sMeet, wk, ticksPerYear, b.memory.met, 1f)
    // And where each has its houses, and the homes of others they know of: settled bands can be found. A home shown is seen
    // at first hand, today and where it is; a home told of goes with the day it was last seen ([KnownHome.seen]), and only to a
    // hearer it is worth knowing to ([homeReachKm]): within reach of it, or famous. The further it lies from the hearer, the
    // less sure where ([HEARSAY_OFF]): the hearer takes it as told, or keeps its own if surer.
    val today = weather.date.absoluteDay
    fun showsHome(teller: HexGroup, bt: Band, hearer: Band) {
        if (bt.houseHex.none || bt.house < Thresholds.HOUSE_STANDING) return
        val k = hearer.homes.getOrPut(teller.id) { KnownHome(bt.houseHex) }
        k.hex = bt.houseHex; k.seen = today; k.off = 0f; k.lineage = bt.mainLineage(); hearer.homesVersion++
    }
    fun tellsHomes(bt: Band, hearer: HexGroup, bh: Band) {
        // (How far each home lies from the hearer for knowing of it ([homeKm]): by the going near, by its fame further.)
        val at = hw.placeHex[hearer.place]; val reach = homesReach(hearer, weather)
        // (A home the hearer knows as lately seen is nothing to tell: no draw is made for it. Most are: bands that meet come to know the same homes.)
        for ((id, kt) in bt.homes) {
            if (id == hearer.id) continue
            val seen = kt.seen.takeIf { it != KnownHome.UNSEEN } ?: continue
            val kh = bh.homes[id]
            val had = kh?.seen?.takeIf { it != KnownHome.UNSEEN }
            if (had != null && had >= seen) continue
            val km = homeKm(reach, at, id, kt.hex)?.toDouble() ?: continue
            if (rnd.nextFloat() >= u) continue
            val off = (if (kt.off.isNaN()) 0f else kt.off) + HEARSAY_OFF * km.toFloat()
            val k = if (had == null || off < (if (kh.off.isNaN()) Float.MAX_VALUE else kh.off)) {
                val h = blurred(kt.hex, HEARSAY_OFF * km)
                (kh ?: KnownHome(h).also { bh.homes[id] = it }).also { it.hex = h; it.off = off }
            } else kh
            k.seen = seen; bh.homesVersion++
            if (k.lineage < 0) k.lineage = kt.lineage
        }
    }
    showsHome(b, bandB, bandA); showsHome(a, bandA, bandB)
    tellsHomes(bandB, a, bandA); tellsHomes(bandA, b, bandB)
    fun adopt(x: HexGroup, bx: Band, y: HexGroup, by: Band, r: Regard) {
        if (by.appointHex.none || by.appointHex == bx.appointHex) return
        val theirs = y.memory.deadAt(by.appointHex) + y.memory.metAt(by.appointHex)
        val ours = if (!bx.appointHex.none) x.memory.deadAt(bx.appointHex) + x.memory.metAt(bx.appointHex) else 0f
        if (theirs > ours && rnd.nextFloat() < r.takesUpPlace) {
            bx.appointment = by.appointment
            stats.meeting(Met.BANDS_TOOK_UP_ANOTHERS_APPOINTMENT)
        }
    }
    adopt(a, bandA, b, bandB, ab); adopt(b, bandB, a, bandA, ba)
    // And of the places they remember, each as far as it trusts the other.
    a.memory.hear(b.memory, wk, ticksPerYear, ab.trust); b.memory.hear(a.memory, wk, ticksPerYear, ba.trust)
}

/**
 * Where a home told of at [h] is taken to be when told from [km] off: a hex up to that far from it, any way (uniformly over
 * the disc); [h] itself when that is under half a hex.
 */
private fun HexGroups.blurred(h: Hex, km: Double): Hex {
    if (km < 0.5 * hex.hexKm) return h
    val (x, y) = hex.centreKm(h)
    val r = km * sqrt(rnd.nextDouble()); val a = 2.0 * PI * rnd.nextDouble()
    return hex.hexAt(x + r * cos(a), y + r * sin(a))
}

/** One or two young adults from each band join the other; their descent and skills come with them. */
private fun GroupWorld.marryOut(a: HexGroup, bandA: Band, b: HexGroup, bandB: Band) {
    val sa = min(2, a.adults / 4).coerceAtLeast(1).toFloat() / a.adults
    val sb = min(2, b.adults / 4).coerceAtLeast(1).toFloat() / b.adults
    val kin = kinship(bandA.lineage, bandB.lineage)
    // The children of a partner from outside are less inbred: as kin as the two bands' shared descent allows.
    val fa = bandA.inbred; val fb = bandB.inbred
    bandA.inbred = (1f - sa) * fa + sa * OUTSIDER_KIN * kin
    bandB.inbred = (1f - sb) * fb + sb * OUTSIDER_KIN * kin
    val la = bandA.lineage.copyOf()
    for (i in la.indices) { bandA.lineage[i] += sa * (bandB.lineage[i] - la[i]); bandB.lineage[i] += sb * (la[i] - bandB.lineage[i]) }
    // Partners bring what they know how to do.
    for (i in Biome.entries) {
        val x = bandA.plants[i]
        bandA.plants[i] = max(x, x + sa * (bandB.plants[i] - x))
        bandB.plants[i] = max(bandB.plants[i], bandB.plants[i] + sb * (x - bandB.plants[i]))
    }
    // (Each partner holds the skills its band's people do, as many as hold them; it brings them along,
    // a little short of the best it learned from, and its old band loses them.)
    val na = sa * a.adults; val nb = sb * b.adults
    val fromA = enumFloats<Skill> { i -> if (bandA.holders[i] > 0f) min(na, na * bandA.holders[i] / a.adults) else 0f }
    val fromB = enumFloats<Skill> { i -> if (bandB.holders[i] > 0f) min(nb, nb * bandB.holders[i] / b.adults) else 0f }
    // (A band takes in the skill [got] of its partners hold, a little short of [best], the best of the band they came from.)
    fun takeIn(to: Band, i: Skill, got: Float, best: Float) {
        if (got <= 0f) return
        if (!to.knowsSkill[i]) {
            to.knowsSkill[i] = true
            to.skills[i] = 0f
            to.lastUsed[i] = to.weeks
        }
        to.skills[i] = max(to.skills[i], best - TRANSMIT_LOSS)
        to.holders[i] = max(0f, to.holders[i]) + got
    }
    for (i in Skill.entries) {
        val la = bandA.skills[i]; val lb = bandB.skills[i]
        takeIn(bandA, i, fromB[i], lb)
        takeIn(bandB, i, fromA[i], la)
        if (bandA.holders[i] > 0f) bandA.holders[i] = max(0f, bandA.holders[i] - fromA[i])
        if (bandB.holders[i] > 0f) bandB.holders[i] = max(0f, bandB.holders[i] - fromB[i])
    }
    // Kin by marriage forgive.
    bandA.amends(bandB, 0.5f); bandB.amends(bandA, 0.5f)
}

/**
 * A band that went hungry this week and has nothing laid by goes to a band within a day or two's
 * walk that has, and is fed there: foragers rarely starve while their neighbours eat, because food
 * is shared on demand and kin are visited in lean times (and the debt is remembered). The hungry
 * band goes where it can hope for most, a band that owes it favours before one that merely has food;
 * it eats what makes up its week, and takes some home; a band that holds to sharing gives more, and a band gives more
 * to one it is close to ([Regard.close]), as at a meeting.
 */
@Part("people: visit kin")
internal fun HexGroups.visitKin(weather: Weather) {
    // (The hungry come in a drawn order, not by age in the list: the first take the most from the best-stocked.)
    val today = weather.date.absoluteDay
    val hungry = groups.filter { it.alive && it.band != null && it.fed < VISIT_FED && it.larder < it.dailyNeedKg * days }.sortedBy { tieBreak(seedBase, it.id, 0, today) }
    if (hungry.isEmpty()) return
    val byHex = HashMap<Hex, ArrayList<HexGroup>>()
    for (g in groups) if (g.alive && g.band != null && g.larder > 0f) byHex.getOrPut(hw.placeHex[g.place]) { ArrayList() } += g
    for (g in hungry) {
        val gb = g.band ?: continue
        // The best-stocked band within a day or two's walk by the ground ([kinReachKm], [reachOf]), the nearer by the going the better.
        var best: HexGroup? = null; var bestScore = 0f
        val h0 = hw.placeHex[g.place]
        val reachKm = kinReachKm(); val reach = reachOf(g, h0, reachKm, weather)
        for (i in 0 until reach.hexes.size) {
            if (reach.dist[i] > reachKm) continue
            for (o in byHex[reach.hexes[i]].orEmpty()) if (o !== g) {
                // (What it can hope for there: an ordinary share of the larder, the more the closer the band holds it
                // ([Regard.close], as at a meeting), or what the band owes it.)
                val ob = o.band ?: continue
                val owed = min(0.9f * o.larder, weeksOfFavours(ob.owesTo(g.id)) * FAVOUR_DAYS * g.dailyNeedKg)
                val score = max(BAND_GIFT * (1f + Regard(ob, g.id, gb, map = hex).close) * o.larder, owed) / (1f + reach.dist[i] / hex.hexKm.toFloat())
                if (score > bestScore) {
                    bestScore = score
                    best = o
                }
            }
        }
        val o = best ?: continue; val ob = o.band ?: continue
        // (How much the band visited gives is its choice, more to a band it is close to, as at a meeting; and it owes the
        // favours it owes.)
        val close = Regard(ob, g.id, gb, map = hex).close
        val base = min(0.9f, BAND_GIFT * (if (ob.holds(Tradition.SHARING)) 2f else 1f) * (1f + close))
        val share = 0.9f * shareOfWill(ob.giveWill, base / 0.9f)
        dialUse?.amount(DialSite.GIVE_VISIT, ob.giveWill, share, base)
        val week = g.dailyNeedKg * days
        val need = (1f - g.fed) * week + week
        // (From another hex its people walk there and back, a day's walk and more ([walkDays]: all its grown, as the hungry
        // go to eat where the food is), and take home what they can carry ([carryKg]). Olli, 13 Nov 2026: no free movement.)
        val ho = hw.placeHex[o.place]
        val apart = ho != h0
        // (Its way there by the ground, [findWay]: none, and it cannot go.)
        val way = if (apart) findWay(g, h0, ho, weather) ?: continue else null
        val most = if (apart) (1f - g.fed) * week + carryKg(g, gb) else need
        val gift = given(o, g, minOf(share * o.larder, need, most), min(need, most))
        if (gift <= 0f) continue
        // (All its grown walk there and back, wearing the way, from its next step's days: [tripAlong].)
        if (way != null) tripAlong(g, way, g.adults.toFloat(), WalkPaid.NEXT_STEP)
        // (What it is given goes into its stores, and it eats of them what it fell short of this week as it eats any meal
        // ([Meal]): what spoils first first, its protein feeding only so far, the seed corn kept back.)
        moveFood(o, g, gift, LarderMove.KIN)
        val meal = Meal(min(gift, (1f - g.fed) * week)); meal.eat(enumFloats(), enumFloats(), g)
        g.fed += (meal.wantAll - meal.need) / week
        land.books?.flow(inflation.Books.Stuff.MATTER, "eaten", -meal.ateKg.toDouble())
        // Who was helped remembers: grudges against the helpers' people fade, and it owes them a favour.
        gb.amends(ob, 0.5f)
        helped(o, g, gift, FavourKind.KIN)
        stats.meeting(Met.HUNGRY_BANDS_FED_BY_KIN); dealt(Dealing.Kind.FED_KIN, o, g)
    }
}

/** Days of a band's food that make one favour ([Band.favours]): a week. */
internal const val FAVOUR_DAYS = 7f

/**
 * [giver] helped [taker] with [kg] of food: [taker] owes it favours, the more the more of its needs the
 * help met; help to a band that is owed favours settles them first.
 */
internal fun HexGroups.helped(giver: HexGroup, taker: HexGroup, kg: Float, kind: FavourKind = FavourKind.FOOD) {
    if (kg <= 0f) return
    helpedBy(giver, taker, favoursOfGift(kg / max(1e-3f, FAVOUR_DAYS * taker.dailyNeedKg)), kind)
}

/**
 * [giver] helped [taker] by [f] favours, of food ([helped]) or goods ([gaveGoods]): [taker] owes it them; help to a band
 * that is owed favours settles them first.
 */
internal fun helpedBy(giver: HexGroup, taker: HexGroup, f: Float, kind: FavourKind) {
    val gb = giver.band ?: return; val tb = taker.band ?: return
    if (f <= 0f) return
    // (For the census: what of it settled what the giver owed, and what is new credit, by what it was: [Band.favoursMade].)
    val settled = min(f, gb.owesTo(taker.id))
    gb.favoursSettled[kind.ordinal] += settled; gb.favoursMade[kind.ordinal] += f - settled
    // (Help beyond what it owed wins its leader standing; repaying a debt wins none.)
    wonStanding(gb, f - settled, LeadFrom.GIFTS)
    fun add(b: Band, other: Int, by: Float) { val v = (b.favours[other] ?: 0f) + by; if (abs(v) < 0.01f) b.favours.remove(other) else b.favours[other] = v }
    add(gb, taker.id, f); add(tb, giver.id, -f)
}

/**
 * What [giver] gives hungry [taker], short of [need] kg, when of its own accord it would give [chosen]
 * kg: no less than the favours it owes [taker], as fully as it chooses to return them ([Band.repayWill]),
 * up to the need and nine tenths of its larder. A return it could have made and held back costs it
 * [taker]'s regard, as far as it fell short (as much as a gift of that size would have won).
 */
internal fun HexGroups.given(giver: HexGroup, taker: HexGroup, chosen: Float, need: Float): Float {
    val gb = giver.band ?: return chosen
    val owed = weeksOfFavours(gb.owesTo(taker.id)) * FAVOUR_DAYS * taker.dailyNeedKg
    val room = min(0.9f * giver.larder, need)
    val due = min(owed, room)
    if (due <= 0f) return chosen
    // (Above its 1 a band returns more than it owes, as far as the need and its larder go: food for regard.)
    val gift = max(chosen, min(owed * max(0f, gb.repayWill), room))
    dialUse?.amount(DialSite.REPAYING, gb.repayWill, gift, max(chosen, due))
    if (gift < due) taker.band?.befriend(giver.id, -TIE_GIFT * (due - gift) / due)
    stats.meeting(if (gift < due) Met.FAVOURS_HELD_BACK else Met.FAVOURS_RETURNED)
    return gift
}

/** How a band's name for its gifts counts against food in hand when other bands weigh whose ways to take up; share of it that fades a year. */
internal const val RENOWN = 0.2f
internal const val RENOWN_FADE = 0.2f
