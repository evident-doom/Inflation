package inflation.learning

import inflation.Config
import inflation.ecology.HexGroups
import inflation.run.baselineDir
import inflation.run.baselinesRoot
import inflation.run.LatestData
import java.io.File

/**
 * The learned networks a run chooses by, the same for every program (hex-fauna, the viewer, the checks): nets=DIR (a
 * directory or a baseline's name) sets the bands' ways by DIR's ways.mlp where present (people camp on their hex's low
 * ground by the hand-written rule, their people.mlp kept only for the training's critic); ways=FILE sets them instead.
 * Without nets= the latest baseline is used ([latestBaseline]): the hand-written choices only seed a new world's
 * start (founding), they are not a way to run one; a run with no baseline at all stops and says so.
 */
object LearnedModel {
    /** Sets [groups]' choices from the config's keys, saying with [log] what it loaded. */
    fun fromConfig(groups: HexGroups, log: (String) -> Unit) =
        apply(groups, configuredNets(), Config.string(WaysKind.BANDS.configKey), log)

    /** nets= as the config gives it, else the latest baseline; stops if there is neither. */
    fun configuredNets(): String = Config.string(Config.Key.NETS) ?: latestBaseline()?.path
        ?: error("no trained networks: nets= names none and ${baselinesRoot()} holds no baseline. Train one (hex-ppo) and keep it with `baseline save`")

    /**
     * The baseline kept last (by the time its info.txt says, else its folder's); where none is kept here, the nets kept in
     * the repository, fetched ([LatestData]); or none.
     */
    fun latestBaseline(): File? = keptBaseline() ?: LatestData.latestNets()

    private fun keptBaseline(): File? = baselinesRoot().listFiles()?.filter { it.isDirectory && Role.entries.any { r -> r.file(it).exists() } }
        ?.maxByOrNull { d -> File(d, "info.txt").takeIf { it.exists() }?.readLines()?.firstOrNull()?.removePrefix("kept ")
            ?.let { runCatching { java.time.LocalDateTime.parse(it) }.getOrNull() } ?: java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(d.lastModified()), java.time.ZoneId.systemDefault()) }

    fun apply(groups: HexGroups, nets: String?, ways: String?, log: (String) -> Unit) {
        val dir = nets?.let { baselineDir(it) }
        if (dir != null) log("choosing by the learned networks in $dir")
        val k = WaysKind.BANDS
        val f = ways?.let { File(it) } ?: dir?.let { File(it, k.file) }?.takeIf { it.exists() } ?: return
        k.set(groups, k.load(f)); log("${k.whose} ways by $f")
        // (Where the bands' ways are learned, their bands go through the planner held to their hex, for their camp's terms ([CampPolicy]);
        // it camps them on their low ground as the hand-written rule does.)
        val p = CampPolicy(); for (s in groups.kinds) groups.policies[s] = p
    }
}
