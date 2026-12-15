/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.data.PrereglageFt
import fr.f4ioz.satcombo.data.Transmitter
import java.util.Locale

/**
 * Where the rig goes when the operator starts or stops a module's listening on a satellite ([ModuleTrafic]), and the short
 * notice the page shows about it (« FT4 sur RS-44 — descente … USB-D · montée … LSB-D »).
 *
 *  - FT4/FT8 started: the satellite's « Fréquences FT4/FT8 » preset of that mode, when there is one, becomes the transmitter
 *    followed (its fixed pair, Doppler on each leg); the transmitter followed before is kept to come back to.
 *  - FT4/FT8 stopped (by hand, or by the CW activated): back to that transmitter, at the rest it had (the operator's place in
 *    the passband, else its middle).
 *  - CW: no CW segment is known in the data (the presets are FT4/FT8 only): the frequency stays, only the modes change.
 *
 * Pure: the station reads the list and the rig, and chooses.
 */
object ModuleFrequence {

    /** The notice's duration, seconds (Réglages › Apparence): 2 by default, 0 = never shown, at most [DUREE_MAX_S]. */
    const val DUREE_DEFAUT_S = 2
    const val DUREE_MAX_S = 10
    /** A warning (nothing written to the rig) stays longer: at least this, ms. */
    const val ALERTE_MIN_MS = 5_000L

    fun borneDuree(s: Int): Int = s.coerceIn(0, DUREE_MAX_S)

    /** How long the page shows a notice, ms (0: not shown). A warning stays at least [ALERTE_MIN_MS], twice the setting when longer. */
    fun dureeMs(reglageS: Int, alerte: Boolean): Long {
        val s = borneDuree(reglageS)
        if (s == 0) return 0L
        return if (alerte) maxOf(ALERTE_MIN_MS, 2_000L * s) else 1_000L * s
    }

    /** The transmitter followed before a preset, to come back to: its description and its rest (null: the middle). */
    data class Retour(val catnum: Int, val description: String, val reposHz: Long?)

    /** The entry of [emetteurs] made from the satellite's preset for [modeFt] (« FT4 · préréglage »), or null. */
    fun indexPrereglage(emetteurs: List<Transmitter>, modeFt: String): Int? =
        emetteurs.indexOfFirst { PrereglageFt.estPrereglage(it) && it.description.startsWith("$modeFt ·") }.takeIf { it >= 0 }

    /** The mode of the preset [t] is made from (« FT4 »), null when [t] is not a preset. */
    fun modePrereglage(t: Transmitter?): String? =
        t?.takeIf { PrereglageFt.estPrereglage(it) }?.description?.substringBefore(" ·")?.trim()

    /** Where [r] is in [emetteurs] now (null: gone, the list changed). */
    fun indexRetour(emetteurs: List<Transmitter>, r: Retour): Int? =
        emetteurs.indexOfFirst { it.description == r.description && !PrereglageFt.estPrereglage(it) }.takeIf { it >= 0 }

    /** « 435,6110 MHz »: what the page shows of a frequency written, to 100 Hz. */
    fun mhz(hz: Long): String = String.format(Locale.FRANCE, "%.4f MHz", hz / 1_000_000.0)

    /** « descente 435,6110 MHz USB-D · montée 145,9940 MHz LSB-D »: each leg known, frequency and mode (either may be missing). */
    fun voies(descenteHz: Long?, modeDescente: String?, monteeHz: Long?, modeMontee: String?): String {
        fun voie(nom: String, hz: Long?, m: String?): String? =
            if (hz == null && m == null) null else nom + (hz?.let { " " + mhz(it) } ?: "") + (m?.let { " $it" } ?: "")
        return listOfNotNull(voie("descente", descenteHz, modeDescente), voie("montée", monteeHz, modeMontee)).joinToString(" · ")
    }
}
