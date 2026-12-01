package inflation.learning

import inflation.ecology.trace.HexHistory
import inflation.Config
import inflation.ecology.Catalogue
import inflation.run.Nominal
import inflation.run.TestWorlds
import inflation.run.baselineDir
import inflation.run.baselinesRoot
import inflation.run.configWith
import inflation.run.startFaunaCheck
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * The training's check of a round's networks: is the ecosystem as a whole no worse with them, and does
 * each role do better with its new network than with its kept one, the other roles as they now are?
 *
 * The test world ([Config] key `ppo.checkWorld`, default lake-1) runs from its settled state for
 * `ppo.checkYears` years (default 10: the 5-year check hardly separated nets near carrying capacity, 10 years did, 2026-10-24), its weather drawn `ppo.checkReplicates` ways (default 3, other ones at each check), each
 * way with: every role's new network ("new"); every role's kept one ("kept"); and, for each role, its
 * kept network with the others' new ("kept hunters" and so on). The runs are their own processes, beside
 * the training, each under the training's own config with only the networks changed. A role's new network is kept when, set against its kept one with the others' new (all
 * new against "kept hunters" and so on, so that only that role's network differs):
 * - the ecosystem holds: no kind's numbers in the last whole year fall more than [FALL] below in every
 *   weather alike (a fall in one weather only is chance), no kind present is gone in every weather, and
 *   there are not fewer people in every weather (for the hunters' network, only if `ppo.hunterPeopleVeto`
 *   is true, as it is by default; a run that sets it false lets a hunters network through that costs people); and
 * - its own members fare better: the role's kinds, each counting the same, number more in the last whole year, by more than
 *   `ppo.keepSigma` (default 1) standard errors of the weathers' differences.
 *
 * Except that a role whose networks changed net major version ([NetVersion]) since the kept ones were saved has its new
 * network kept without the comparison (unless a kind is gone in every weather): it is the baseline the later rounds are judged against.
 *
 * Every `ppo.checkReferenceEvery`-th check this run starts (default 2; 0: never) adds an arm "reference": the networks of a baseline from outside
 * this run (`ppo.checkReference`: a baseline's name or a directory; unset, the default baseline [LearnedModel.latestBaseline] as it
 * stood when the run began; "hand": none). The check says how the new and the kept networks fare against it, for the run not to
 * be judged by its own kept networks alone. Reported only: it does not decide what is kept. A role whose reference network is
 * missing, or was saved with other outputs than today's (an output's meaning may have changed), plays by the hand-written
 * choices in that arm, and the line says so; one saved under another net major with the same outputs plays by it (new inputs
 * weigh nothing, [Schema.fit]), and the line gives its major.
 */
class EcoCheck(private val out: File) {
    private val world = TestWorlds.named(Config.string(Config.Key.PPO_CHECK_WORLD) ?: "lake-1")
    private val years = Config.int(Config.Key.PPO_CHECK_YEARS, 10)
    private val replicates = Config.int(Config.Key.PPO_CHECK_REPLICATES, 3)
    /** Whether fewer people in every weather keeps the hunters' new network out (it always does for the people's). */
    private val hunterPeopleVeto = Config.flag(Config.Key.PPO_HUNTER_PEOPLE_VETO, true)
    /** How many standard errors above none a role's own kinds must stand with the new network to be kept (0: any gain keeps it). */
    private val keepSigma = Config.float(Config.Key.PPO_KEEP_SIGMA, 1f).toDouble()
    // (Daemon threads: a run that ends is not kept alive by its check's pool.)
    private val pool = Executors.newFixedThreadPool(Config.int(Config.Key.PPO_CHECK_PARALLEL, 10)) { r -> Thread(r, "eco-check").also { it.isDaemon = true } }
    /** The networks each role plays with outside training, and that the new ones are judged against. */
    val kept = File(out, "kept")
    /** How often (in checks) the reference arm runs; 0: never. */
    private val referenceEvery = Config.int(Config.Key.PPO_CHECK_REFERENCE_EVERY, 2)
    /** The reference networks' directory (resolved once, so that a baseline kept during the run does not change it), or null for the hand-written choices. */
    private val referenceGiven = Config.string(Config.Key.PPO_CHECK_REFERENCE)
    private val reference: File? = when (referenceGiven) {
        "hand" -> null
        null -> LearnedModel.latestBaseline()
        else -> baselineDir(referenceGiven).also { require(it.isDirectory) { "ppo.checkReference: no directory $it" } }
    }
    /** The checks started in this run, for [referenceEvery]. */
    private var checksStarted = 0
    /** The roles whose reference network plays in the reference arm (the rest play by the hand-written choices), and what the line says of each. */
    private val referenceRoles: Map<Role, String> = Role.entries.associateWith { r -> referenceUse(r) }

    class Verdict(val round: Int, val roles: Map<Role, Boolean>, val lines: List<String>)

    /** The kept networks start as the ones the run starts from. */
    fun init() { if (!File(kept, Role.HUNTERS.file(kept).name).exists()) copyRoles(out, kept, Role.entries) }

    /** Checks the networks in [candidate] (a copy of round [round]'s, counted from 0) against the kept ones, beside the training. */
    fun start(round: Int, candidate: File): CompletableFuture<Verdict> {
        val withReference = referenceEvery > 0 && ++checksStarted % referenceEvery == 0
        return CompletableFuture.supplyAsync { check(round, candidate, withReference) }
    }

    private fun check(round: Int, candidate: File, withReference: Boolean): Verdict {
        val dir = File(out, "checks/round-${round + 1}").also { it.mkdirs() }
        val arms = linkedMapOf("new" to Role.entries.associateWith { candidate }, "kept" to Role.entries.associateWith { kept })
        for (r in Role.entries) arms["kept-$r"] = Role.entries.associateWith { if (it == r) kept else candidate }
        // (The reference arm's roles that play by the hand-written choices get no file copied: a role without a network keeps them.)
        if (withReference) arms[REFERENCE] = referenceRoles.filterValues { it.startsWith(USES) }.keys.mapNotNull { r -> reference?.let { r to it } }.toMap()
        val runs = arms.mapValues { (name, from) ->
            val armDir = File(dir, name).also { it.mkdirs() }
            for ((r, src) in from) copyRoles(src, armDir, listOf(r))
            // The training's own config (its model keys judge the networks as they were trained), with this arm's networks.
            val cfg = File(armDir, "check.properties")
            // (The checks meet the usual weather even when the training's worlds are given extra hard years, so that arms trained either way are judged alike.)
            val keys = configWith(mapOf(Config.Key.WEATHER_STRESS_YEARS to "0", Config.Key.PPO_STRESS_BOOST to "0",
                Config.Key.NETS to armDir.absoluteFile.invariantSeparatorsPath) +
                // (A ways network, bands' or hunters', is the arm's where it has one, not the training config's. A run started from
                // scratch has none kept for the bands until a check keeps one: that arm sets them by the scaffold.)
                listOf(WaysKind.BANDS, WaysKind.HUNTERS).mapNotNull { k -> File(armDir, k.file).takeIf { it.exists() }?.let { k.configKey to it.absoluteFile.invariantSeparatorsPath } })
            cfg.writer().use { keys.store(it, "check arm $name, written by the training's ecosystem check") }
            // (Each check meets other weathers, the same in all its arms: the kept network is run again each time, so a series of checks does not climb two weathers' luck.)
            (0 until replicates).map { r -> pool.submit<File> { runOne(cfg, armDir, r, round * replicates + r) } }
        }.mapValues { (_, fs) -> fs.map { TestWorlds.Run(it.get()) } }
        return judge(round, runs)
    }

    /** What the reference arm plays [r] by: its network in [reference] ("uses ...") or the hand-written choices, and why. */
    private fun referenceUse(r: Role): String {
        val ref = reference ?: return if (referenceGiven == "hand") "hand-written (ppo.checkReference=hand)" else "hand-written (no baseline in ${baselinesRoot()})"
        val f = r.file(ref)
        if (!f.exists()) return "hand-written (no ${f.name} in $ref)"
        // (The mover's and the ways network's outputs as saved, against today's: a network saved without names is taken to fit.)
        fun outputsFit(file: File, today: List<String>) = Schema.namesFile(file).takeIf { it.exists() }?.readLines()?.getOrNull(1)?.split("|")?.let { it == today } ?: true
        val waysFile = File(ref, r.ways.file)
        if (!outputsFit(f, Schema.MOVER_OUT)) return "hand-written (${f.name} in $ref has other outputs than today's)"
        if (waysFile.exists() && !outputsFit(waysFile, r.ways.outNames)) return "hand-written (${waysFile.name} in $ref has other outputs than today's)"
        val v = Schema.versionOf(f)
        return "$USES $ref (net major ${if (v == NetVersion.NONE) "none" else "${v.major}"}, today's ${r.net.major})"
    }

    private fun runOne(cfg: File, armDir: File, r: Int, weather: Int): File {
        val history = File(armDir, "r$r.csv")
        val p = startFaunaCheck(cfg, "-Xmx${Config.int(Config.Key.PPO_CHECK_HEAP_GB, 12)}g",
            listOf("--world", world.name, "--years", "$years", "--replicate", "$weather", "--history", history.path), File(armDir, "r$r.txt"))
        require(p.waitFor() == 0) { "check run failed: see ${File(armDir, "r$r.txt")}" }
        return history
    }

    private fun lastYear(rs: List<TestWorlds.Run>, key: String) = rs.map { it.yearly(key, it.years.last()) }.filter { !it.isNaN() }.average()

    /** Each weather's last whole year of [key]. */
    private fun lastYears(rs: List<TestWorlds.Run>, key: String) = rs.map { it.yearly(key, it.years.last()).let { v -> if (v.isNaN()) 0.0 else v } }

    /**
     * Why the ecosystem fails with [new] against [old] (the same weathers in the same order); empty when it holds.
     * A kind counts as fallen or gone only when it is so in every weather, and only one at least [RARE] strong with
     * the old networks: a few dozen animals rise and fall too much by chance to judge by.
     */
    private fun fails(new: List<TestWorlds.Run>, old: List<TestWorlds.Run>, kinds: List<String>): List<String> {
        val why = ArrayList<String>()
        for (k in kinds) {
            val n = lastYears(new, HexHistory.Key.animals(k)); val o = lastYears(old, HexHistory.Key.animals(k))
            val pairs = n.indices.filter { o[it] > 0.0 }
            if (pairs.isEmpty() || o.sum() / pairs.size < RARE) continue
            if (pairs.all { n[it] <= 0.0 }) why += "$k gone"
            else if (pairs.all { n[it] < (1 - FALL) * o[it] }) why += "$k %+.0f%%".format(100 * (n.sum() / o.sum() - 1))
        }
        val pn = lastYears(new, HexHistory.Key.animals(Catalogue.HUMAN.name)); val po = lastYears(old, HexHistory.Key.animals(Catalogue.HUMAN.name))
        if (pn.indices.all { pn[it] < po[it] }) why += "fewer people"
        return why
    }

    /** The mean relative change of [kinds] with [new] against [old] in each weather (the same weathers in the same order): each kind counts the same, kinds absent with the old network are left out. */
    private fun changeBy(kinds: List<String>, new: List<TestWorlds.Run>, old: List<TestWorlds.Run>): List<Double> {
        val n = kinds.map { lastYears(new, HexHistory.Key.animals(it)) }; val o = kinds.map { lastYears(old, HexHistory.Key.animals(it)) }
        return new.indices.mapNotNull { w ->
            val rel = kinds.indices.filter { o[it][w] > 0.0 }.map { n[it][w] / o[it][w] - 1.0 }
            if (rel.isEmpty()) null else rel.average()
        }
    }

    /** The standard error of the mean of [x] (0 for fewer than two). */
    private fun standardError(x: List<Double>): Double {
        if (x.size < 2) return 0.0
        val m = x.average()
        return sqrt(x.sumOf { (it - m) * (it - m) } / (x.size - 1) / x.size)
    }

    private fun judge(round: Int, runs: Map<String, List<TestWorlds.Run>>): Verdict {
        val new = runs.getValue("new"); val kept = runs.getValue("kept")
        val kinds = new.first().allKeys.mapNotNull { HexHistory.Key.animalKind(it) }
        val lines = ArrayList<String>()
        val cells = kinds.mapNotNull { k -> val n = lastYear(new, HexHistory.Key.animals(k)); val o = lastYear(kept, HexHistory.Key.animals(k)); if (o > 0.0) "%s %+.1f%%".format(k, 100 * (n / o - 1)) else null }
        val all = fails(new, kept, kinds)
        lines += "check round %d ecosystem (%s, %d years, %d weathers; last year, every role new against every role kept): %s -> %s".format(
            round + 1, world.name, years, replicates, cells.joinToString(", "), if (all.isEmpty()) "holds" else "fails: " + all.joinToString(", "))
        // (Reported only: whether the runs stayed within nominal limits does not decide what is kept.)
        lines += "check round %d within nominal limits (series): every role new %s; every role kept %s".format(round + 1,
            new.joinToString(", ") { it.nominal.brief() }, kept.joinToString(", ") { it.nominal.brief() })
        val roles = Role.entries.associateWith { r ->
            val alone = runs.getValue("kept-$r")
            val failed = fails(new, alone, kinds)
            // (Fewer people is not held against the hunters' network when ppo.hunterPeopleVeto is false; the log says so.)
            val peopleIgnored = r == Role.HUNTERS && !hunterPeopleVeto && "fewer people" in failed
            val why = if (peopleIgnored) failed - "fewer people" else failed
            val own = Catalogue.learned.filter { Role.of(it) == r }.map { it.name }
            // Its own kinds' relative change, weather by weather (each kind counts the same, as in training), and whether the mean beats
            // its noise: more than [keepSigma] standard errors above none over the weathers.
            val change = changeBy(own, new, alone)
            val mean = change.average(); val se = standardError(change)
            val better = change.isNotEmpty() && mean > 0.0 && mean > keepSigma * se
            // A new net major version has no earlier version to be judged against: the first network trained under it is the baseline.
            val baseline = r.netMajorChanged(this.kept)
            // (The baseline is kept unless a kind is gone in every weather: that is no longer doing worse, it is a collapse.)
            val collapsed = why.filter { it.endsWith(" gone") }
            val keep = if (baseline) collapsed.isEmpty() else better && why.isEmpty()
            lines += "check round %d %s: own kinds %+.1f%% +- %.1f%% with the new network against the kept one (mean of its kinds' change over %d weathers, needs %.1f standard errors above none), the others new; ecosystem %s -> %s".format(
                round + 1, r, 100 * mean, 100 * se, change.size, keepSigma,
                (if (why.isEmpty()) "holds" else "fails: " + why.joinToString(", ")) + if (peopleIgnored) " (fewer people not held against hunters)" else "",
                if (keep) "kept" else "not kept")
            // (A role's ways network is tried and kept with it, never alone: its decision is the role's.)
            lines += "check round %d %s %s ways network (%s): %s, decided with the %s network above".format(
                round + 1, r, r.ways.whose, r.ways.file, if (keep) "kept" else "not kept", r)
            if (baseline) lines += "check round %d %s: net major version %d (the kept network has %s): the new network is the baseline, kept whatever the comparison above unless a kind is gone in every weather (%s)".format(
                round + 1, r, r.net.major, Schema.versionOf(r.file(this.kept)).let { "${it.major}.${it.minor}".takeIf { _ -> it != NetVersion.NONE } ?: "none" },
                if (collapsed.isEmpty()) "none is" else collapsed.joinToString(", "))
            keep
        }
        runs[REFERENCE]?.let { ref -> lines += referenceLines(round, new, kept, ref, kinds) }
        return Verdict(round, roles, lines)
    }

    /** The reference arm's lines: each role's own kinds with every role new, and with every role kept, against the reference arm; reported only. */
    private fun referenceLines(round: Int, new: List<TestWorlds.Run>, keptRuns: List<TestWorlds.Run>, ref: List<TestWorlds.Run>, kinds: List<String>): List<String> {
        val lines = ArrayList<String>()
        lines += "check round %d reference (reported only, decides nothing): %s".format(round + 1,
            Role.entries.joinToString("; ") { "$it ${referenceRoles.getValue(it)}" })
        for (r in Role.entries) {
            val own = Catalogue.learned.filter { Role.of(it) == r }.map { it.name }
            fun cell(arm: List<TestWorlds.Run>) = changeBy(own, arm, ref).let { c -> "%+.1f%% +- %.1f%%".format(100 * c.average(), 100 * standardError(c)) }
            lines += "check round %d %s against the reference: own kinds with every role new %s, with every role kept %s (mean of its kinds' change over %d weathers)".format(
                round + 1, r, cell(new), cell(keptRuns), ref.size)
        }
        val failsNew = fails(new, ref, kinds); val failsKept = fails(keptRuns, ref, kinds)
        val people = HexHistory.Key.animals(Catalogue.HUMAN.name)
        lines += "check round %d ecosystem against the reference: every role new %s, every role kept %s; people last year: new %.0f, kept %.0f, reference %.0f".format(round + 1,
            if (failsNew.isEmpty()) "holds" else "fails: " + failsNew.joinToString(", "), if (failsKept.isEmpty()) "holds" else "fails: " + failsKept.joinToString(", "),
            lastYear(new, people), lastYear(keptRuns, people), lastYear(ref, people))
        return lines
    }

    /** Applies [v]: copies each role's new network that passed from [candidate] into the kept ones. */
    fun apply(v: Verdict, candidate: File) { copyRoles(candidate, kept, v.roles.filterValues { it }.keys) }

    companion object {
        /** How far a kind may fall below its numbers with the kept networks. */
        const val FALL = 0.10
        /** Kinds fewer than this on average with the old networks are reported but do not fail the ecosystem (Olli's choice: rare kinds need tuning of their own). */
        const val RARE = 200.0
        /** The reference arm's name. */
        const val REFERENCE = "reference"
        private const val USES = "uses"

        /** Copies [roles]' networks, with their side files and their ways networks (bands' for people, packs' for hunters), from [from] to [to]. */
        fun copyRoles(from: File, to: File, roles: Collection<Role>) {
            to.mkdirs()
            for (r in roles) {
                val prefixes = listOf(r.label + ".mlp", r.ways.file)
                from.listFiles()?.filter { f -> f.isFile && prefixes.any { f.name.startsWith(it) } }?.forEach { it.copyTo(File(to, it.name), overwrite = true) }
            }
        }
    }
}
