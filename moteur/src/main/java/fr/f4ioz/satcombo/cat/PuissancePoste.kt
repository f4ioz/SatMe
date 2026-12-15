/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat

import fr.f4ioz.satcombo.i18n.I18n
import java.util.Locale

/**
 * The RF output power a rig is SET to, as read over CAT, in watts as far as the rig lets us say it.
 *
 * - [watts]: the power in watts (null: the rig's scale cannot be turned into watts here);
 * - [approx]: true when [watts] is an estimate (an Icom's 0..255 knob is not a measurement: « environ »),
 *   false when the rig says watts itself (a Kenwood TS-2000's PC);
 * - [brut]: what the rig said, for the page ("128/255", "50 W", "haute");
 * - [maxW]: the rig's full power on this band (null: unknown);
 * - [emis]: while transmitting, the rig's own output meter (Icom CI-V 15 11, 0..255, the rig's scale, NOT calibrated), else null.
 *
 * Read only: nothing here writes to the rig.
 */
data class PuissancePoste(
    val modele: String,
    val watts: Double?,
    val approx: Boolean,
    val brut: String,
    val pct: Int? = null,
    val maxW: Double? = null,
    val emis: Int? = null,
)

/**
 * What each CAT protocol of the repository can tell about the power, and how it becomes watts. Written from the
 * rigs' own CAT references; nothing is invented: a rig whose CAT has no power command is listed in [NON_LISIBLE]
 * and nothing is ever shown for it.
 *
 * Readable (the set power):
 * - Icom CI-V (IC-9700, IC-9100, IC-910H, IC-705, IC-7000): `14 0A`, 0000..0255 (BCD), the knob's level: about
 *   watts = level / 255 x the rig's full power on the band (an estimate);
 * - Kenwood TS-2000: `PC;` answers `PC050;`, the power in watts (5..100); set with `PC050;`;
 * - Kenwood TH-D72: `PC b` answers `PC b,p`, p = 0 high (5 W), 1 medium/low (about 0.5 W), 2 extra low (about 0.05 W).
 *
 * Not readable by CAT (never shown): Yaesu FT-817 (its power is a menu setting, the CAT has no command for it: only a
 * relative meter while transmitting), the openHPSDR Brick2 / Hermes (SatMe only receives; the drive level is a
 * word the host sends, the board never reports it back), and the rigs SatMe reaches through rigctld only as a server.
 */
object PuissancePostes {

    /** Rig id to why its power cannot be read over CAT. */
    val NON_LISIBLE: Map<String, String> = mapOf(
        "FT817" to "FT-817 : la puissance est un réglage de menu, sans commande CAT",
        "BRICK2" to "Brick2 (openHPSDR) : réception seule, le niveau d'excitation n'est jamais renvoyé par la carte",
    )

    /** The rig's CAT can say its set power. */
    fun lisible(modele: String): Boolean = modele !in NON_LISIBLE && modele in LISIBLES

    private val LISIBLES = setOf("IC9700", "SIM", "IC9100", "IC910", "IC705", "IC7000", "TS2000", "TS2000SIM", "THD72")

    private fun famille(modele: String) = when (modele) { "SIM" -> "IC9700"; "TS2000SIM" -> "TS2000"; else -> modele }

    /** The rig's full power on [hz]'s band (W); with no frequency, the highest it ever gives (the safe side for a limit). */
    fun maxWatts(modele: String, hz: Long?): Double? {
        val m = famille(modele)
        val hf = hz != null && hz < 100_000_000L
        val vhf = hz != null && hz in 100_000_000L..200_000_000L
        val uhf = hz != null && hz in 300_000_000L..600_000_000L
        val shf = hz != null && hz > 1_000_000_000L
        return when (m) {
            "IC9700", "IC9100", "IC910" -> if (hz == null) 100.0 else if (hf && m == "IC9100") 100.0 else PuissanceRf.maxWatts(m, hz)
            "IC705" -> 10.0
            "IC7000" -> if (hz == null) 100.0 else if (uhf) 50.0 else if (hf || vhf) 100.0 else null
            "TS2000" -> if (hz == null) 100.0 else if (uhf) 50.0 else if (shf) 10.0 else if (hf || vhf) 100.0 else null
            "THD72" -> 5.0
            "FT817" -> 5.0
            else -> null
        }
    }

    /**
     * The frequency (the rig's own Hz) that decides the full power: the uplink when known; with a satellite followed and no
     * uplink, null (never the downlink: RS-44 sends on VHF 100 W and listens on UHF 75 W); terrestrial, the dial is the TX.
     */
    fun frequenceTx(montee: Long?, satelliteSuivi: Boolean, cadran: Long?): Long? = montee ?: if (satelliteSuivi) null else cadran

    /** The TX band's name for the page (« VHF », « UHF »…), null when the frequency is unknown (never guessed). */
    fun nomBande(hz: Long?): String? = when {
        hz == null -> null
        hz < 30_000_000L -> "HF"
        hz < 100_000_000L -> "50 MHz"
        hz in 100_000_000L..200_000_000L -> "VHF"
        hz in 300_000_000L..600_000_000L -> "UHF"
        hz > 1_000_000_000L -> "1,2 GHz"
        else -> null
    }

    /** An Icom's level 0..255 as a reading: about watts = level / 255 x full power (an estimate). */
    fun deIcom(modele: String, niveau: Int, hz: Long?): PuissancePoste {
        val n = niveau.coerceIn(0, PuissanceRf.MAX)
        // The band unknown (an IF the converters moved): the rig's highest full power, the safe side for a limit.
        val max = maxWatts(modele, hz) ?: maxWatts(modele, null)
        return PuissancePoste(famille(modele), max?.let { it * n / PuissanceRf.MAX }, true, "$n/${PuissanceRf.MAX}", PuissanceRf.pourcent(n), max)
    }

    /** The level an Icom needs so that its power is at most [w] watts (rounded down), null when the full power is unknown. */
    fun niveauIcom(modele: String, w: Double, hz: Long?): Int? {
        // The band unknown: the highest full power, so the level is the lower one (the safe side).
        val max = maxWatts(modele, hz) ?: maxWatts(modele, null) ?: return null
        if (max <= 0.0) return null
        return Math.floor(w.coerceAtLeast(0.0) / max * PuissanceRf.MAX + 1e-9).toInt().coerceIn(0, PuissanceRf.MAX)
    }

    /** A TS-2000's `PC` answer: the watts it says (exact). */
    fun deKenwood(modele: String, w: Int, hz: Long?): PuissancePoste =
        PuissancePoste(famille(modele), w.toDouble(), false, "$w W", maxW = maxWatts(modele, hz), pct = maxWatts(modele, hz)?.let { Math.round(w * 100.0 / it).toInt().coerceIn(0, 100) })

    /** A TH-D72's power level: 0 high (5 W), 1 medium/low (about 0.5 W), 2 extra low (about 0.05 W). */
    fun deThd72(niveau: Int): PuissancePoste? {
        val w = when (niveau) { 0 -> 5.0; 1 -> 0.5; 2 -> 0.05; else -> return null }
        return PuissancePoste("THD72", w, niveau != 0, when (niveau) { 0 -> "haute"; 1 -> "moyenne"; else -> "très basse" }, maxW = 5.0)
    }

    /** The TH-D72's level for at most [w] watts, null when even the lowest is above. */
    fun niveauThd72(w: Double): Int? = when { w >= 5.0 -> 0; w >= 0.5 -> 1; w >= 0.05 -> 2; else -> null }

    /** « 50 W », « 0,5 W », « environ 50 W » (the number as the language writes it). */
    fun texteW(w: Double, approx: Boolean): String {
        val n = if (w >= 10.0 || w == Math.rint(w)) String.format(Locale.ROOT, "%.0f", w) else String.format(Locale.ROOT, "%.1f", w)
        val s = if (I18n.t("pw_virgule") == ",") n.replace('.', ',') else n
        return (if (approx) I18n.t("pw_environ") + " " else "") + s + " W"
    }
}
