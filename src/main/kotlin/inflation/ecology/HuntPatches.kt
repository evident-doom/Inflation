package inflation.ecology

import inflation.EnumFloats
import inflation.enumFloats
import inflation.world.Place
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// Hunting by patch (docs/design/woodland-predation.md): a place's glades, wood and wet floor, the game feeding in each as
// it does ([splitPatches]), and a hunter's search split over them by its liking for the ground and the game there.

/** The patches a hunter hunts: the glades' open ground, the wood, and the wet floor of a floodplain ([Patch] with the high crowns in the wood). */
internal enum class HuntPatch { OPEN, WOOD, WET }
internal val HUNT_PATCHES = HuntPatch.entries.size

/** A place as a hunter meets it, patch by patch ([patchView]): each patch's share of the ground, its cover and crowns; and the hunter's search split. */
internal class PatchView {
    val area = enumFloats<HuntPatch>(); val cover = enumFloats<HuntPatch>(); val trees = enumFloats<HuntPatch>()
    val search = enumFloats<HuntPatch>()
    /** Scratch: a kind's shares of its feeding in each patch ([preyShares]). */
    val shares = enumFloats<HuntPatch>()
    /** The place's mean cover and crowns. */
    var meanCover = 0f; var meanTrees = 0f
}

/**
 * [p] as hunters meet it: the glades' share of its dry ground, the wood's, the wet floor's; the glades' cover and the
 * wood's ([inflation.world.HexPlants.overCover]'s two parts; their mean by area is [inflation.world.HexPlants.cover]),
 * the wet floor at the place's mean; the crowns in the wood at their share of it, and in the glades at the place's mean:
 * a glade is a gap in its wood, and the model knows its share of the ground, not its size, so a dash or a look out of it
 * runs into the trunks as the crowns around it stand. (Treeless, a woodland glade was the open steppe to a cheetah: it
 * caught gazelle there at 0.93 as on the steppe at 0.92, and lived in the forest's glades, a tenth of all cheetahs,
 * cd1224.) A stalker comes on game in a patch from that patch's
 * own cover: a glade's game chose the glade as where it is safest, and a stalker at the glade's edge is seen as it
 * leaves the wood. (Lent 0.3 of the wood's cover at the edge, a stalker did better on the gazelle in a glade than the
 * glade was worth, and the woodland gazelle fell a fifth, hp1224; Olli 2026-12-24: no stalker does better in the glades
 * than in a dense wood.) The search split is left as the ground's shares ([searchByArea]).
 */
internal fun HexFauna.patchView(p: Place, v: PatchView): PatchView {
    val pl = land.plants
    val t = pl.canopy(p); val g = pl.gladeArea(p, t); val m = pl.gladeUnderstory(p, t); val w = 1f - g
    val shrub = pl.shrub[p.i]
    val inGlades = if (g > 0f) min(1f, shrub * m / g / 2f) else 0f
    val inWood = if (w > 0f) min(1f, (t + shrub * (1f - m) / 2f) / w) else 0f
    val wet = land.floodShare[p.i].coerceIn(0f, 1f); val dry = 1f - wet
    val mean = g * inGlades + w * inWood
    v.meanCover = mean; v.meanTrees = t
    v.area[HuntPatch.OPEN] = dry * g; v.area[HuntPatch.WOOD] = dry * w; v.area[HuntPatch.WET] = wet
    v.cover[HuntPatch.OPEN] = inGlades; v.cover[HuntPatch.WOOD] = inWood; v.cover[HuntPatch.WET] = mean
    v.trees[HuntPatch.OPEN] = t; v.trees[HuntPatch.WOOD] = if (w > 0f) min(1f, t / w) else 0f; v.trees[HuntPatch.WET] = t
    searchByArea(v)
    return v
}

/** A search split as the ground lies: each patch its share of the place. */
internal fun searchByArea(v: PatchView) { v.area.a.copyInto(v.search.a) }

/** Whether patch [q] of [v] is there at all. */
internal fun PatchView.has(q: HuntPatch) = area[q] > MIN_PATCH

/** [PatchView.has]: a patch of less than this share of its place is taken as none. */
internal const val MIN_PATCH = 1e-4f

/**
 * Where kind [j] fed at [p] this step, its shares of its feeding by patch ([HexFauna.feedShare], from [splitPatches]),
 * into [v]'s [PatchView.shares], over the patches that are there; spread as the ground lies before it has fed, or for a hunter.
 */
internal fun HexFauna.preyShares(j: Int, p: Place, v: PatchView) {
    val out = v.shares; val fs = feedShare[j]
    // (A hunter as game, its young or its kind taken by a bigger one, keeps no feeding shares: as the ground lies.)
    if (fs == null || !fs.known(p)) { for (q in HuntPatch.entries) out[q] = v.area[q] }
    else fs.into(p, out)
    var sum = 0f
    for (q in HuntPatch.entries) { if (!v.has(q)) out[q] = 0f; sum += out[q] }
    if (sum > 0f) for (q in HuntPatch.entries) out[q] /= sum else for (q in HuntPatch.entries) out[q] = v.area[q]
}

/**
 * A hunter's liking for patch [q], as a plant-eater's for its feeding ground ([splitPatches]: its [Habitat.cover] and
 * [Habitat.wet], to the power [inflation.Tuning.patches]); people's 1 everywhere: they go where the game is.
 */
internal fun HexFauna.huntLike(s: Species, q: HuntPatch): Float {
    if (s.human) return 1f
    val h = s.habitat
    val like = when (q) { HuntPatch.OPEN -> max(LIKE_LEAST, 0.5f * (1f - h.cover)); HuntPatch.WOOD -> max(LIKE_LEAST, 0.5f * (1f + h.cover)); HuntPatch.WET -> max(LIKE_LEAST, 0.5f * (1f + h.wet)) }
    val sharp = tuning.patches
    return if (sharp != 1f) like.pow(sharp) else like
}

/**
 * Hunter [s]'s search split over [v]'s patches: each patch's ground times its liking for it ([huntLike]), as it keeps
 * to its own ground whatever the game there. (Searching where the game it could catch lay, it crowded into the few
 * glades of a wood where the gazelle fed, and met them there more than on the open steppe: gazelle fell a fifth in
 * the woodland, hp1224.)
 */
internal fun HexFauna.splitSearch(s: Species, v: PatchView) {
    var sum = 0f
    for (q in HuntPatch.entries) { v.search[q] = if (v.has(q)) huntLike(s, q) * v.area[q] else 0f; sum += v.search[q] }
    if (sum > 0f) for (q in HuntPatch.entries) v.search[q] /= sum else searchByArea(v)
}

/**
 * How often a hunter searching as [v.search] comes on game fed as [v.shares] ([preyShares]) in patch [q], against
 * meeting it spread evenly at its place's density: its search there times the game's share there, over the patch's
 * share of the ground. Summed over the patches, 1 when both lie as the ground does.
 */
internal fun PatchView.metIn(q: HuntPatch) = if (has(q)) search[q] * shares[q] / area[q] else 0f

/** [catchable] in patch [q] of [v] at [p]: the patch's cover and crowns, its shelter for [ps] ([shelterIn]), and the cover a stalker comes on it from. */
internal fun HexFauna.catchableIn(s: Species, ps: Species, massKg: Float, p: Place, ground: Float, v: PatchView, q: HuntPatch): Float =
    catchableAt(s, ps, massKg, p, shelterIn(ps, ground, v, q), v.cover[q], v.trees[q])

/** Kind [ps]'s shelter in patch [q] of [v], [ground] its shelter from the ground and water there ([Niches.groundShelter]). */
internal fun shelterIn(ps: Species, ground: Float, v: PatchView, q: HuntPatch): Float = Niches.shelterAt(ps, ground, v.cover[q], v.trees[q])

/** Kind [j]'s ground shelter at [p], as [preyShelter] keeps it. */
internal fun HexFauna.groundShelterOf(ps: Species, p: Place): Float {
    val k = slots[ps.index]
    return if (k >= 0) groundShelter[k][p.i] else Niches.groundShelter(ps, p, land)
}

/**
 * Over the patches of [v] that game of kind [j] fed in ([preyShares]), the share of it a hunter [s] can catch, wherever
 * it fed: each patch's [catchableIn] by the game's share there. For what the game gives a hunter wherever it hunts it:
 * the game it sees ([game]), the room it makes ([preyBiomass]).
 */
internal fun HexFauna.catchOver(s: Species, ps: Species, massKg: Float, p: Place, ground: Float, v: PatchView): Float {
    var c = 0f
    for (q in HuntPatch.entries) if (v.shares[q] > 0f) c += v.shares[q] * catchableIn(s, ps, massKg, p, ground, v, q)
    return c
}

/**
 * The search split of resident hunter kind [k] at [p] as it last hunted there ([HexFauna.huntSplit]) into [v], or as the
 * ground lies where it has not.
 */
internal fun HexFauna.lastSplit(k: Int, p: Place, v: PatchView) {
    val hs = huntSplit[k]
    if (hs == null || !hs.known(p)) { searchByArea(v); return }
    hs.into(p, v.search)
}

/** A float for each of some kinds and each [HuntPatch], for one place's hunt: kept flat, read and written by kind and patch alone. */
internal class KindPatches(kinds: Int) {
    private val a = FloatArray(kinds * HUNT_PATCHES)
    operator fun get(k: Int, q: HuntPatch) = a[k * HUNT_PATCHES + q.ordinal]
    operator fun set(k: Int, q: HuntPatch, v: Float) { a[k * HUNT_PATCHES + q.ordinal] = v }
    /** Kind [k]'s floats, from [from]. */
    fun put(k: Int, from: EnumFloats<HuntPatch>) { from.a.copyInto(a, k * HUNT_PATCHES) }
    /** Kind [k]'s floats, into [out]. */
    fun into(k: Int, out: EnumFloats<HuntPatch>) { a.copyInto(out.a, 0, k * HUNT_PATCHES, (k + 1) * HUNT_PATCHES) }
}

/** The wild game a resident hunter is offered of each kind ([huntResidents]): its grown, its newborn of this year and its older young, each at its own weight. */
internal enum class WildOffer { GROWN, NEWBORN, OLDER }

/** A float for each of some kinds, each [WildOffer] of it and each [HuntPatch]: [KindPatches] over kind and offer. */
internal class OfferPatches(kinds: Int) {
    private val t = KindPatches(kinds * WildOffer.entries.size)
    private fun key(j: Int, o: WildOffer) = j * WildOffer.entries.size + o.ordinal
    operator fun set(j: Int, o: WildOffer, q: HuntPatch, v: Float) { t[key(j, o), q] = v }
    fun into(j: Int, o: WildOffer, out: EnumFloats<HuntPatch>) { t.into(key(j, o), out) }
}

/** What a hunter's party meets of one offer of game, patch by patch, and how it fares there ([meetAndKill]). */
internal class PatchMeet {
    /** Meetings the party goes on with, summed over the patches, each its search there times the game's share there over the patch's ground ([PatchView.metIn]), less what saw it first and got away ([goesOn]). */
    var met = 0f
    /** Kills, the meetings gone on with by the kill odds in each patch ([killChance]). */
    var hit = 0f
    /** The seen-first odds ([seenFirst]) by the meetings before any got away, and those meetings. */
    var seen = 0f; var meetAll = 0f
    /** The catchability by the game's share in each patch (wherever it fed), and by the meetings (as the party comes on it). */
    var where = 0f; var caught = 0f
    /** The meetings a band's drive won back from game that saw it first ([DRIVE]). */
    var driven = 0f
    /** In the glades alone: the kills and the catchability, for the trace. */
    var gladeHit = 0f; var gladeCatch = 0f
    fun clear() { met = 0f; hit = 0f; seen = 0f; meetAll = 0f; where = 0f; caught = 0f; driven = 0f; gladeHit = 0f; gladeCatch = 0f }
}

/**
 * Hunter [hunter]'s party searching [this] place as [PatchView.search] comes on game of kind [ps], fed as [share] by patch and
 * catchable as [catches] there, into [out]. In each patch: its meetings there ([PatchView.metIn]); the game sees it first by the
 * patch's cover ([seenFirst]: [clear] the view, [band] the party's band if a band's) and gets away as far as it outruns it
 * ([goesOn]), save where a band's party drives it ([drive], [DRIVE]) and for young that lie out ([alone]: come on one by one,
 * not watching); and the kill odds of each meeting gone on with ([killChance] at [edge]). One rule for the resident hunters
 * ([huntResidents]) and the bands' parties ([huntingOdds]). (The prey's own reckoning of its danger, [ownKillOdds], meets
 * its hunters the same way but folds the seen-first odds into their kill rate.)
 */
internal fun PatchView.meetAndKill(out: PatchMeet, hunter: Species, ps: Species, clear: Float, band: Band?, edge: Float,
    alone: Boolean, drive: Boolean, share: EnumFloats<HuntPatch>, catches: EnumFloats<HuntPatch>) {
    out.clear()
    for (q in HuntPatch.entries) {
        val sh = share[q]; if (sh <= 0f || !has(q)) continue
        val c = catches[q]
        val mq = search[q] * sh / area[q]
        out.where += sh * c; out.caught += mq * c
        val success = killChance(c, edge)
        val seenQ = if (alone) 0f else seenFirst(VIGILANCE * (1f - cover[q]) * openTo(hunter), clear, band, ps, hunter, ps.groupSize.toFloat())
        val w = when {
            alone -> mq
            drive -> mq * goesOn(seenQ * (1f - DRIVE * (1f - cover[q])), hunter, ps)
            else -> mq * goesOn(seenQ, hunter, ps)
        }
        if (drive && !alone) out.driven += w - mq * goesOn(seenQ, hunter, ps)
        out.met += w; out.hit += w * success; out.seen += mq * seenQ; out.meetAll += mq
        if (q == HuntPatch.OPEN) { out.gladeHit = w * success; out.gladeCatch = c }
    }
}

/**
 * A share for each [HuntPatch] at each place, kept as the glades' and the wet floor's with the wood the rest: where a kind fed
 * ([HexFauna.feedShare]) or a hunter searched ([HexFauna.huntSplit]). Unknown at a place till first set there.
 */
internal class PatchShares(n: Int) {
    private val open = FloatArray(n) { -1f }; private val wet = FloatArray(n) { -1f }
    fun known(p: Place) = open[p.i] >= 0f
    fun set(p: Place, openShare: Float, wetShare: Float) { open[p.i] = openShare; wet[p.i] = wetShare }
    /** The shares at [p] into [out], the wood's the rest of the glades' and the wet floor's. */
    fun into(p: Place, out: EnumFloats<HuntPatch>) {
        val o = open[p.i]; val w = wet[p.i]
        out[HuntPatch.OPEN] = o; out[HuntPatch.WET] = w; out[HuntPatch.WOOD] = max(0f, 1f - o - w)
    }
}
