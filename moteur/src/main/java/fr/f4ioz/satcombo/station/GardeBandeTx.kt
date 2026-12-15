/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.BandPlan
import fr.f4ioz.satcombo.domain.Doppler
import java.util.Locale

/**
 * The last look at the rig before a satellite transmission: what the rig SAID of the leg that would transmit (satellite
 * mode, its frequency), against the uplink SatMe computed for the satellite followed. The dial of the « Poste » tab can
 * leave satellite mode, exchange MAIN and SUB or move a receiver to another band; the transmissions were guarded on the
 * computed uplink only, so one sent right after such a gesture would have left on whatever band the rig then had.
 *
 * **It only ever refuses.** It reads nothing itself (the CAT loop's last reading is used, with its age), writes nothing,
 * and when the rig's state is unknown, stale, unread or read only once as deviating, it lets the transmission go as it
 * always did and says « non vérifié »: only a deviation the rig said twice refuses.
 *
 * Which leg transmits on an IC-9700 (the only rig SatMe-PC keys through its PTT), each read exactly: **SUB in satellite
 * mode** (the uplink; SUB selected for the reading), **the VFO not shown in split** (one band, the ISS; read by 25 01,
 * nothing selected), **the dial (MAIN)** otherwise. A rig with one VFO or a pair of rigs is never keyed through this PTT.
 */
object GardeBandeTx {

    /**
     * What the transmission expects, in the RIG's Hz (converters applied). [modeSatellite]: the uplink is on another band
     * than the downlink, which the IC-9700 only does in satellite mode. [toleranceHz]: how far from [monteeHz] the leg that
     * transmits may be read ([tolerance]). [mainPrise]: the Doppler loop is on hold (the gesture that puts things right differs).
     */
    data class Attendu(val satellite: String, val monteeHz: Long, val toleranceHz: Long, val modeSatellite: Boolean, val mainPrise: Boolean = false)

    /**
     * What the rig said, and when ([luMs]). [satellite]: its satellite mode (null: it did not say). [split]: its split,
     * asked out of satellite mode only (null: not said, or not asked). [txHz]: the frequency of the leg that transmits —
     * SUB's when [satellite], the other VFO's in [split], else the dial's. [confirme]: a second reading, right after, said
     * the same (asked only when the first one deviates).
     */
    data class Lu(val satellite: Boolean?, val split: Boolean?, val txHz: Long?, val luMs: Long, val confirme: Boolean = false)

    sealed class Verdict {
        /** Nothing is expected of the rig (no satellite above the horizon with an uplink the rig transmits): nothing checked, as before. */
        object SansAttente : Verdict()
        /** The rig was read where the uplink is, [ageMs] ago. */
        data class Conforme(val ageMs: Long, val voie: String) : Verdict()
        /** The rig's state cannot be told: the transmission goes (as it always did), and this is said. */
        data class NonVerifie(val raison: String) : Verdict()
        /** The rig said, twice, something else than the uplink: no PTT. */
        data class Refus(val message: String) : Verdict()
    }

    /** A reading older than this says nothing any more: three periods of the CAT loop's slow reading (10 s). */
    const val FRAICHEUR_MS = 30_000L

    /** Beyond the passband and the Doppler: calibration, the TX shift, a reading a few seconds old while the dial turns. */
    const val MARGE_HZ = 50_000L

    /** The fastest range rate of a low orbit, km/s (as the Doppler loop's own out-of-band test). */
    private const val VITESSE_MAX_KMS = 7.6

    /**
     * How far from the computed uplink the rig's transmit leg may be read, the uplink's passband being [basHz]..[hautHz]
     * (sky Hz; one frequency for an FM channel or a fixed pair): the whole passband (the reading may be ten seconds old,
     * and the operator's dial crosses the passband in less), the largest Doppler of a low orbit on that frequency, and
     * [MARGE_HZ]. RS-44 (60 kHz on 2 m): about 114 kHz; an FM channel on 70 cm: about 61 kHz. A rig left on a terrestrial
     * frequency of the same band (145.500 for an uplink on 145.950) is outside; anything a pass does is inside.
     */
    fun tolerance(basHz: Long, hautHz: Long?): Long {
        val haut = maxOf(basHz, hautHz ?: basHz)
        val bas = minOf(basHz, hautHz ?: basHz)
        return (haut - bas) + Math.round(haut * VITESSE_MAX_KMS / Doppler.C_KM_S) + MARGE_HZ
    }

    enum class Ecart { HORS_MODE_SATELLITE, AUTRE_BANDE, LOIN }

    /** How what the rig said differs from what is expected, whatever the reading's age; null when it does not, or cannot be told. */
    fun ecart(a: Attendu?, l: Lu?): Ecart? {
        a ?: return null
        val sat = l?.satellite ?: return null
        val tx = l.txHz ?: return null
        // Out of satellite mode the leg that transmits depends on the split: not said, nothing can be told.
        if (!sat && l.split == null) return null
        if (a.modeSatellite && !sat) return Ecart.HORS_MODE_SATELLITE
        if (BandPlan.band(tx) != BandPlan.band(a.monteeHz)) return Ecart.AUTRE_BANDE
        if (Math.abs(tx - a.monteeHz) > a.toleranceHz) return Ecart.LOIN
        return null
    }

    /** Two readings in a row say the same thing of the rig (satellite mode, split, and the same place within a kilohertz). */
    fun memeEtat(a: Lu, b: Lu): Boolean =
        a.satellite != null && a.satellite == b.satellite && a.split == b.split && a.txHz != null && b.txHz != null && Math.abs(a.txHz - b.txHz) <= 1_000L

    /** The verdict before keying, [maintenant] on the clock of [Lu.luMs]. */
    fun decide(a: Attendu?, l: Lu?, maintenant: Long, fraicheurMs: Long = FRAICHEUR_MS): Verdict {
        a ?: return Verdict.SansAttente
        l ?: return Verdict.NonVerifie("le poste n'a pas été relu depuis son dernier réglage")
        val age = maxOf(0L, maintenant - l.luMs)
        if (age > fraicheurMs) return Verdict.NonVerifie("dernière lecture du poste il y a ${age / 1000} s")
        val sat = l.satellite ?: return Verdict.NonVerifie("le poste n'a pas dit s'il est en mode satellite")
        if (!sat && l.split == null) return Verdict.NonVerifie("le poste n'a pas dit s'il est en split")
        val tx = l.txHz ?: return Verdict.NonVerifie("le poste n'a pas dit sa fréquence d'émission")
        val voie = voie(sat, l.split == true)
        val e = ecart(a, l) ?: return Verdict.Conforme(age, voie)
        if (!l.confirme) return Verdict.NonVerifie("écart lu une seule fois, relecture en cours")
        val quand = "lu il y a ${age / 1000} s"
        val ou = "${bande(tx)} ($voie, ${mhz(tx)} MHz, $quand)"
        val montee = "la montée de ${a.satellite}"
        val quoi = when (e) {
            Ecart.HORS_MODE_SATELLITE -> "Le poste n'est plus en mode satellite : il émettrait sur $ou et non sur $montee (${bande(a.monteeHz)}, ${mhz(a.monteeHz)} MHz)"
            Ecart.AUTRE_BANDE -> "Le poste émettrait sur $ou alors que $montee est sur ${bande(a.monteeHz)} (${mhz(a.monteeHz)} MHz)"
            Ecart.LOIN -> "Le poste émettrait sur ${mhz(tx)} MHz ($voie, $quand), à ${Math.abs(tx - a.monteeHz) / 1000} kHz de $montee (${mhz(a.monteeHz)} MHz)"
        }
        return Verdict.Refus("$quoi : rien n'est émis. Pour remettre le poste en ordre : " + geste(a))
    }

    /** The gesture that has the Doppler loop set the rig up again (satellite mode, bands, modes). */
    private fun geste(a: Attendu): String =
        if (a.mainPrise) "« Rendre la main au pilote » dans l'onglet Poste."
        else "dans l'onglet Poste, « Reprendre la main » puis « Rendre la main au pilote »."

    /** The leg that transmits, by its name on the rig. */
    fun voie(satellite: Boolean, split: Boolean = false): String = if (satellite) "SUB" else if (split) "MAIN, VFO d'émission du split" else "MAIN"

    fun bande(hz: Long): String = when (BandPlan.band(hz)) {
        BandPlan.Band.V -> "2 m"
        BandPlan.Band.U -> "70 cm"
        BandPlan.Band.L -> "23 cm"
        BandPlan.Band.AUTRE -> "${hz / 1_000_000} MHz"
    }

    private fun mhz(hz: Long): String = String.format(Locale.FRANCE, "%.3f", hz / 1e6)

    /** One line for the page, under the dial: what the guard knows now. Empty when nothing is expected. */
    fun ligne(v: Verdict, satellite: String): String = when (v) {
        Verdict.SansAttente -> ""
        is Verdict.Conforme -> "Avant d'émettre vers $satellite : poste vérifié il y a ${v.ageMs / 1000} s (${v.voie} sur la montée)."
        is Verdict.NonVerifie -> "Avant d'émettre vers $satellite : poste non vérifié (${v.raison}) ; l'émission n'est pas bloquée, regarde le poste."
        is Verdict.Refus -> "Émission vers $satellite refusée tant que le poste n'est pas en ordre."
    }
}
