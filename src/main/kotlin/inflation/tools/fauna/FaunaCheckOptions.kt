package inflation.tools.fauna

import inflation.Args
import inflation.Config
import inflation.ecology.HexSim
import inflation.ecology.HexSnapshot
import inflation.ecology.foundMinds
import inflation.ecology.startHerders
import inflation.ecology.startKnowledge
import inflation.ecology.startVillages
import inflation.Tuning
import inflation.learning.LearnedModel
import inflation.run.TestWorlds
import inflation.world.WorldConfig
import java.io.File
import inflation.world.WorldCache

/** What a fauna check runs: the world, how long, and the files it reads and writes. */
class FaunaCheckOptions(
    val cfg: WorldConfig,
    val years: Int,
    /** Residents start evenly spread instead of by habitat. */
    val uniform: Boolean,
    val historyFile: File?,
    val saveFile: File?,
    val loadFile: File?,
    /** Draws the weather afresh, after a load or on a fresh world (0: the saved weather, or the seed's). */
    val replicate: Long,
    val testWorld: TestWorlds.Entry?,
) {
    /**
     * Builds the model: the world (from the cache), the saved state it carries on from, and the learned
     * networks the config names ([LearnedModel]). Prints what it loaded.
     */
    fun start(): HexSim {
        val sim = HexSim(WorldCache.load(cfg) { println(it) }, uniformStart = uniform)
        testWorld?.let { TestWorlds.check(it, sim) }
        loadFile?.let { f ->
            val t0 = System.nanoTime()
            HexSnapshot.load(sim, f)
            println("carrying on the world saved in $f, at ${sim.weather.date} (loaded in %.1f s)".format((System.nanoTime() - t0) / 1e9))
            // (The saved state took the place of the villages the fresh world started with: a world carried on starts its
            // villages now, among the bands it carries on with.)
            sim.groups.startKnowledge()
            if (sim.groups.tuning.startSettled > 0f) sim.groups.startVillages()
            if (sim.groups.tuning.startHerders > 0f) sim.groups.startHerders()
            // (And its bands take up the planning kind's mind as founders do, t.planners: [foundMinds].)
            sim.groups.foundMinds()
        }
        sim.groups.tuning.absentKinds.takeIf { it.isNotEmpty() }?.let { removeKinds(sim, it) }
        // (A fresh world's weather is drawn afresh too, so its replicates are other weathers on the same land.)
        if (replicate != 0L) { sim.weather.reseed(replicate); println("weather drawn afresh: replicate $replicate") }
        Tuning.changed().takeIf { it.isNotEmpty() }?.let { println("tuning: $it") }
        LearnedModel.fromConfig(sim.groups) { println(it) }
        return sim
    }

    companion object {
        /** Takes every head of the kinds [names] out of [sim] ([inflation.Tuning.absentKinds]): residents and groups alike. */
        fun removeKinds(sim: HexSim, names: Set<String>) {
            val known = inflation.ecology.Catalogue.all.map { it.name }.toSet()
            require(names.all { it in known }) { "t.absentKinds: no kind ${names - known}; the kinds are $known" }
            val fauna = sim.fauna; var heads = 0.0
            for ((k, s) in fauna.kinds.withIndex()) if (s.name in names) {
                for (p in 0 until fauna.adults[k].size) { heads += (fauna.adults[k][p] + fauna.young[k][p]) * sim.land.areaKm2[p]; fauna.adults[k][p] = 0f; fauna.young[k][p] = 0f }
                // (And its grown young dispersing between hexes, of the kinds that hold ground.)
                fauna.dispersing?.get(k)?.let { pool -> heads += pool.sum(); pool.fill(0f) }
            }
            for (g in sim.groups.groups) if (g.species.name in names && g.alive) { heads += g.adults + g.young; g.adults = 0; g.young = 0 }
            // (And those the bands keep, in their herds and as their dogs: their strays go wild among their kind, and would
            // bring it back.)
            for (g in sim.groups.groups) { val b = g.band ?: continue
                for ((k, s) in fauna.kinds.withIndex()) if (s.name in names) {
                    if (k < b.herds.herd.size) { heads += b.herds.herd[k]; b.herds.herd[k] = 0f }
                    if (k < b.herds.herdYoung.size) { heads += b.herds.herdYoung[k]; b.herds.herdYoung[k] = 0f }
                }
                for ((i, s) in inflation.ecology.Catalogue.all.withIndex()) if (s.name in names && i < b.dogs.kept.size) { heads += b.dogs.kept[i]; b.dogs.kept[i] = 0f }
            }
            println("taken out: ${names.joinToString()} (%.0f heads)".format(heads))
        }

        private const val USAGE = "hex-fauna-check [--seed N] [--width KM] [--height KM] [--years N] [--save FILE] [--load FILE] [--world NAME] [--replicate R]"

        fun parse(args: Array<String>): FaunaCheckOptions {
            val a = Args(args, USAGE)
            // A test world sets the map and the state to carry on from; an option before --world on the line
            // gives way to it, one after it changes it.
            val testWorld = a.string("--world")?.let { TestWorlds.named(it) }
            val worldAt = args.indexOf("--world")
            fun stands(name: String) = testWorld == null || args.indexOf(name) > worldAt
            var cfg = testWorld?.config ?: WorldConfig(seed = 1)
            val seed = a.long("--seed", cfg.seed); val widthKm = a.int("--width", cfg.widthKm); val heightKm = a.int("--height", cfg.heightKm)
            if (stands("--seed")) cfg = cfg.copy(seed = seed)
            if (stands("--width")) cfg = cfg.copy(widthKm = widthKm)
            if (stands("--height")) cfg = cfg.copy(heightKm = heightKm)
            val years = a.int("--years", 10)
            val historyFile = a.file("--history")
            val saveFile = a.file("--save")
            val loadFile = a.file("--load").takeIf { stands("--load") } ?: testWorld?.state
            val replicate = a.long("--replicate", 0L)
            a.done()
            // Every kind spread evenly over the land at the start (uniformStart=true), instead of by its country.
            val uniform = Config.flag(Config.Key.UNIFORM_START, false)
            // The world's centre latitude (latitude=DEGREES), as the training maps set it; a test world keeps its own.
            if (testWorld == null) Config.string(Config.Key.LATITUDE)?.let { cfg = cfg.copy(centreLatitude = it.toDouble()) }
            return FaunaCheckOptions(cfg, years, uniform, historyFile, saveFile, loadFile, replicate, testWorld)
        }
    }
}
