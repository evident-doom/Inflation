package inflation.ecology

import kotlin.math.max
import kotlin.math.pow

/**
 * How many animals of a ground-holding hunter family hold territories a km² on the food it lives on, by that family's
 * field relation between prey and territory size (Olli 2026-11-30: strife stands in for fighting to keep territories, whose
 * sizes go with the prey; no one number fits). Past them the floaters fight ([strife]). Plan and sources:
 * /mnt/project-files/design/2026-11-30-territories-from-prey.md.
 */
sealed interface Territories {
    /** Holders a km² on [preyKgKm2], the prey it lives on there, kg a km² ([prey]). */
    fun holdersKm2(preyKgKm2: Float): Float
    /**
     * The prey the field relation is fitted on: true for the game of its size alone ([preyBiomass], as the record counts
     * the roe for lynx), false for all the food it lives on lately ([HexFauna.gameMean], [huntersFood]).
     */
    val onGame: Boolean get() = false

    /**
     * Linear in the prey's deer-equivalents with a floor where there is next to no game, as Fuller, Mech and Cochrane 2003
     * (Wolves, ch. 6) fit wolves over 32 studies: wolves per 1000 km² = 3.5 + 3.3 × ungulate biomass index a km² (deer 1,
     * elk 3, moose 6), r² 0.64; read 2026-11-30. Field counts are holders and floaters together; floaters are some 10-20% of
     * wolves, left in the line.
     */
    data class Linear(val perThousandAtNone: Float, val perThousandPerDeer: Float) : Territories {
        override fun holdersKm2(preyKgKm2: Float) = (perThousandAtNone + perThousandPerDeer * max(0f, preyKgKm2) / DEER_EQUIVALENT_KG) / 1000f
    }

    /**
     * A power of the prey, through one field point: [atRef] holders a km² on [refPreyKgKm2] of prey, as [exponent] of the
     * prey beyond. Herfindal et al. 2005 (J. Zool. 265:63): lynx home ranges shrink with roe density as its -0.78th power
     * (r² 0.52, 23 lynx), so lynx go with the prey's 0.78th; read 2026-11-30.
     */
    data class Power(val refPreyKgKm2: Float, val atRef: Float, val exponent: Float, override val onGame: Boolean = false) : Territories {
        override fun holdersKm2(preyKgKm2: Float) = atRef * (max(0f, preyKgKm2) / refPreyKgKm2).pow(exponent)
    }

    companion object {
        /**
         * Fuller's deer-equivalent, kg of prey: a white-tailed deer, with moose at six of them. From memory (adult
         * white-tailed deer some 45-100 kg), not checked.
         */
        const val DEER_EQUIVALENT_KG = 60f
        /** Wolves: Fuller, Mech and Cochrane 2003. */
        val FULLER_WOLVES = Linear(perThousandAtNone = 3.5f, perThousandPerDeer = 3.3f)
        /**
         * Lynx: Herfindal et al. 2005's exponent on roe density, so on the game of its size ([onGame]), through Białowieża's
         * lynx, some 3 to the 100 km² (from memory, not checked) on roe at 0.6-4.8 a km² (Jędrzejewska et al. 1997, Acta
         * Theriol. 42:399) with the young of red deer and boar: some 100 kg a km² of game of its size. (On all its food,
         * small prey and carrion with it, the line stood 10-20 times above the lynx: territories806.)
         */
        val HERFINDAL_LYNX = Power(refPreyKgKm2 = 100f, atRef = 0.03f, exponent = 0.78f, onGame = true)
        /**
         * Where nothing is sourced yet: the multiple of a kind's usual numbers ([HexFauna.usualAt]: Fuller's ratio for
         * hunters of game, Carbone and Gittleman's for the rest, Damuth's by food for the bear) its territories were held
         * to hold before, tuned against field densities.
         */
        const val UNSOURCED_TIMES_USUAL = 2f
    }
}
