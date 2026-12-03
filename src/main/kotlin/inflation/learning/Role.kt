package inflation.learning

import inflation.ecology.Species
import java.io.File

/**
 * The learned networks, by role: people's alone since the packs went (2026-12-03: every beast of prey lives as a resident,
 * [inflation.ecology.Catalogue.residentHunters], so no kind played the hunters' networks). Lists of networks go in this order.
 */
enum class Role {
    PEOPLE;

    /** Its name in files and on the command line. */
    val label = name.lowercase()

    /**
     * The version of its networks (the mover and the ways network that goes with it): raise the major by hand when
     * either changes structure (see [NetVersion]). History: 1 = hunters' and people's networks as of model 4.17; people 2 = the bands' ways network with the carry and time outputs (model 4.23); people 3 = one network for the
     * week's plan: the ways read the mover's last hidden layer at the place chosen, and train it (model 4.26); people 4 = the ways' keenness on each way of building (model 4.29); people 5 = the night watch (model 4.62); people 6 = efforts on food without a ceiling, e^x for 2/(1+e^-x) (model 4.66); people 7 = efforts weigh foods in the ranking instead of their rate (model 4.67); people 8 = the band's last week's plan ([inflation.ecology.BandInputs.HELD]) and each place's plant food by kind ([inflation.ecology.HexFeatures.PLANT_FOOD]), for the mover to follow the plan (model 5); people 9 = the pulls of the hand-written band score as inputs, for the mover to weigh them as it learns: keeping off others' homes, the raid target, salt, the sown crop, herd loss, an unlucky camp, the house left, a feast ([inflation.ecology.HexFeatures.KEEPS_OFF] to [inflation.ecology.HexFeatures.FEAST_DRAW]); people 10 (and the hunters' 2, gone since) = the deaths a mover foresees at each place ([inflation.ecology.HexFeatures.DEATHS_FORESEEN]); people 11 = no people's mover: bands camp on their hex's low ground by the hand-written rule ([CampPolicy]), the ways read the camp's own terms ([CampTerms]) instead of the mover's last hidden layer, and the band's camp-move inputs (km, days, load) are gone (docs/design/band-movement-removal.md, Phase 6). people.mlp is kept, untrained, only as what the people's critic reads; people 12 = the time weights of the weir and the well ([inflation.ecology.BandWay.TIME_WEIRS], [inflation.ecology.BandWay.TIME_WELLS]), as the palisade's (docs/design/life-review.md).
     */
    val net get() = NetVersion(PEOPLE_MAJOR, 0)

    /** Whether the networks of this role in [dir] were saved under another net major version than today's (or none). */
    fun netMajorChanged(dir: File) = listOf(file(dir), File(dir, ways.file)).filter { it.exists() }.any { Schema.versionOf(it).major != net.major }

    /** Its network in [dir]. */
    fun file(dir: File) = File(dir, "$label.mlp")

    /** The ways network that goes with it: the bands'. */
    val ways get() = WaysKind.BANDS

    /** Its critic in [dir] (see [Critic]). */
    fun criticFile(dir: File) = File(dir, "$label.critic.mlp")

    override fun toString() = label

    companion object {
        private const val PEOPLE_MAJOR = 12

        /** The role of group kind [s]: every group is people. */
        fun of(s: Species): Role { require(s.human) { "${s.name} lives in no groups: only people do" }; return PEOPLE }

        /** The role called [label] (as on the command line). */
        fun named(label: String) = entries.firstOrNull { it.label == label } ?: error("no role \"$label\": roles are ${entries.joinToString()}")
    }
}
