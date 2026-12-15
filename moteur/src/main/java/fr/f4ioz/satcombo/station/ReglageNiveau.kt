/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

/**
 * The rig's menus as read (IC-9700): DATA MOD (0..5), USB MOD Level (0..255), and the sound output's Output Select of the link in use
 * (USB AF/IF Output, or LAN AF/IF Output over the network: 0 = AF, 1 = IF); null = not read. Read only.
 */
data class MenusModulation(val dataMod: Int?, val usbModLevel: Int?, val sortieSon: Int? = null) {
    val pourcentUsb: Int? get() = usbModLevel?.let { Math.round(it * 100f / 255f) }
}

/** One reading of the rig's meters while it transmits (its own scale, 0..255); null = not answered. */
data class Mesure(val alc: Int?, val po: Int?)

/**
 * The warning shown on the FT8/FT4 transmit card when the rig's menus cannot carry the sound SatMe sends: DATA MOD
 * must take the USB sound card (or LAN over the network link) and USB MOD Level must not be 0 or very low. Read
 * only: SatMe changes no menu of the rig, except USB MOD Level, and only on the operator's click in the « Régler le niveau » dialog.
 */
object AvertissementNiveau {
    /** USB MOD Level at or under this (of 255, about 5 %) is called very low. */
    const val USB_TRES_BAS = 13

    private val NOMS = listOf("MIC", "ACC", "MIC,ACC", "USB", "MIC,USB", "LAN")

    /** The warning, or null when the menus are right (or not read). [reseau]: the sound goes through the network link. */
    fun texte(m: MenusModulation?, reseau: Boolean): String? = dataMod(m, reseau) ?: usbMod(m, reseau)

    /** DATA MOD's part of the warning, null when right or not read. */
    fun dataMod(m: MenusModulation?, reseau: Boolean): String? {
        val d = m?.dataMod ?: return null
        val bon = if (reseau) d == 5 else d == 3 || d == 4
        return if (bon) null else "DATA MOD du poste est sur " + (NOMS.getOrNull(d) ?: d.toString()) + " : il faut " + (if (reseau) "LAN" else "USB") +
            " pour que le son de SatMe soit pris (menu SET > Connectors > MOD Input > DATA MOD)."
    }

    /** USB MOD Level's part of the warning, null when right, not read, or not in use. */
    fun usbMod(m: MenusModulation?, reseau: Boolean): String? {
        if (m == null) return null
        val d = m.dataMod
        val u = m.usbModLevel
        if (u != null && !reseau && (d == null || d == 3 || d == 4)) {
            if (u == 0) return "USB MOD Level est à 0 % : le poste ne modulera pas (menu SET > Connectors > MOD Input > USB MOD Level)."
            if (u <= USB_TRES_BAS) return "USB MOD Level est très bas (" + m.pourcentUsb + " %) : le poste modulera à peine (menu SET > Connectors > MOD Input > USB MOD Level)."
        }
        return null
    }
}

/**
 * « Régler le niveau »: the rule that raises SatMe's own audio level during a Tune until the rig's ALC starts to move,
 * then backs off a little and keeps that. Pure: fed the clock and the meters, it says the level to apply now. It touches
 * nothing of the rig; the caller owns the Tune, its guards and its STOP.
 */
class ReglageNiveau(
    /** Where the climb starts and the highest level (dBFS of the peak, as the setting). */
    private val departDb: Int = -30,
    private val maxDb: Int = 0,
    private val pasDb: Int = 2,
    private val intervalleMs: Long = 200L,
    /** The ALC reading from which it « moves » (of 255; the guide's ALC zone ends at 120). */
    private val seuilAlc: Int = 12,
    /** The backing off from the level at which the ALC first moved (about 10 % of the amplitude). */
    private val reculDb: Int = 1,
    private val dureeMaxMs: Long = 8_000L,
    /** Po (of 255) at or under which the rig is taken as not modulating at the top level. */
    private val poMuet: Int = 2,
    /** How long the top level is held to judge it. */
    private val tenueMaxMs: Long = 700L,
) {
    companion object { const val DEPART_DB = -30 }

    enum class Fin { EN_COURS, ALC, MAX_SANS_ALC, SANS_MODULATION, PO_ILLISIBLE, TEMPS }

    var niveauDb: Int = departDb; private set
    var fin: Fin = Fin.EN_COURS; private set
    var message: String = ""; private set
    /** The level to keep once finished (null: the setting stays as it was). */
    var retenuDb: Int? = null; private set

    private var t0 = Long.MIN_VALUE
    private var dernierPasMs = Long.MIN_VALUE
    private var debutMaxMs = Long.MIN_VALUE
    private var alcConsecutifs = 0
    private var premierAlcDb: Int? = null
    private var poMaxVu: Int? = null
    var alcMaxVu: Int = 0; private set

    /** Starts the clock (the instant the tone starts to sound). */
    fun demarre(t: Long) { t0 = t; dernierPasMs = t }

    val demarre: Boolean get() = t0 != Long.MIN_VALUE

    private fun clos(f: Fin, retenu: Int?, m: String) { fin = f; retenuDb = retenu; message = m }

    /** One round: the meters read at [t]; returns the level to apply to the audio now. */
    fun pas(t: Long, m: Mesure?): Int {
        if (fin != Fin.EN_COURS || !demarre || t < t0) return niveauDb
        m?.po?.let { poMaxVu = maxOf(poMaxVu ?: 0, it) }
        m?.alc?.let { alcMaxVu = maxOf(alcMaxVu, it) }
        if (m?.alc != null && m.alc >= seuilAlc) {
            if (alcConsecutifs == 0) premierAlcDb = niveauDb
            alcConsecutifs++
        } else alcConsecutifs = 0
        if (alcConsecutifs >= 2) {
            val garde = maxOf(departDb, (premierAlcDb ?: niveauDb) - reculDb)
            niveauDb = garde
            clos(Fin.ALC, garde, "niveau réglé à $garde dB : l'ALC bouge à partir de ${premierAlcDb} dB, reculé de $reculDb dB")
            return niveauDb
        }
        if (t - t0 >= dureeMaxMs) {
            clos(Fin.TEMPS, null, "réglage interrompu au bout de ${dureeMaxMs / 1000} s sans conclure : niveau inchangé")
            return niveauDb
        }
        if (niveauDb >= maxDb) {
            if (debutMaxMs == Long.MIN_VALUE) debutMaxMs = t
            if (t - debutMaxMs >= tenueMaxMs) {
                val po = poMaxVu
                when {
                    po == null -> clos(Fin.PO_ILLISIBLE, null, "puissance Po non lue (CAT) : niveau inchangé")
                    po <= poMuet -> clos(Fin.SANS_MODULATION, null,
                        "le poste ne module pas : vérifier USB MOD Level / DATA MOD / volume Windows de USB Audio CODEC")
                    else -> clos(Fin.MAX_SANS_ALC, maxDb, "niveau maximum ($maxDb dB) sans que l'ALC bouge : gardé")
                }
            }
            return niveauDb
        }
        if (t - dernierPasMs >= intervalleMs) {
            dernierPasMs = t
            niveauDb = minOf(maxDb, niveauDb + pasDb)
        }
        return niveauDb
    }
}
