/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

/**
 * SSTV off QO-100's narrow transponder, receive only: which sound the SSTV
 * decoder takes when the receiver is on QO-100, where the receiver is tuned
 * for pictures, and what to say of the receiving chain (the receiver, its
 * LNB's oscillator, the calibration on the beacon).
 *
 * Pure logic: nothing here starts a receiver, and nothing transmits.
 */
object SstvQo100 {

    const val AUTO = "auto"
    const val CARTE = "carte"
    const val SDR = "sdr"

    /**
     * The dial (suppressed carrier, sky Hz, USB) the « SSTV » gesture goes to
     * when the operator has kept none of his own.
     *
     * **A default of SatMe's, not a published frequency.** AMSAT-DL's band
     * plan of the narrow transponder names no SSTV frequency and no image
     * segment: it only has « digimodes (2700 Hz max. BW) » 10 489.580–650 and
     * « mixed modes (2700 Hz max. BW) & special purpose (incl. contest) »
     * 10 489.865–990, the rest being CW only, SSB only, beacons, broadcast
     * and emergency. An analogue picture is neither CW nor voice nor a
     * digimode: the mixed segment is where it belongs. A round dial well
     * inside it; the operator keeps his own with « Garder ce cadran ».
     *
     * Source: https://amsat-dl.org/en/p4-a-nb-transponder-bandplan-and-operating-guidelines/
     * (table « Bandplan », read on 11 December 2026).
     */
    const val CADRAN_DEFAUT_HZ = 10_489_900_000L

    /** The segment SSTV is looked for in (see [CADRAN_DEFAUT_HZ]). */
    val SEGMENT: Qo100.Segment get() = Qo100.SEGMENTS.first { it.cle == "mixte" }

    /**
     * The width demodulated for pictures: the band plan's 2 700 Hz. SSTV's
     * tones run from 1 100 Hz (header) to 2 300 Hz (white) above the dial,
     * and USB's own 2 400 Hz leaves white on the filter's edge.
     */
    const val LARGEUR_HZ = 2_700

    /** The log mode the cockpit shows while tuned for pictures. */
    const val MODE_CARNET = "SSTV"

    /**
     * Which source feeds the SSTV decoder ([CARTE] or [SDR]).
     *
     * - [geste]: the operator asked for QO-100's pictures (« SSTV QO-100 »).
     *   While the receiver plays QO-100 it feeds the decoder whatever the
     *   setting says — the setting itself is left as it was, and counts again
     *   once the receiver leaves QO-100.
     * - A source chosen by hand ([CARTE], [SDR]) is never overridden otherwise.
     * - « Auto »: the receiver while it plays, unless the rig's own card hears
     *   the satellite followed ([posteEntend]). On QO-100 ([cleSurQo100])
     *   that exception holds only while that satellite is up
     *   ([satelliteLeve]): a rig waiting for a pass hears nothing, and the
     *   pictures are on the receiver.
     */
    fun source(reglage: String, sdrJoue: Boolean, posteEntend: Boolean, cleSurQo100: Boolean, satelliteLeve: Boolean, geste: Boolean): String {
        if (geste && cleSurQo100 && sdrJoue) return SDR
        return when (reglage) {
            CARTE -> CARTE
            SDR -> SDR
            else -> if (sdrJoue && (!posteEntend || (cleSurQo100 && !satelliteLeve))) SDR else CARTE
        }
    }

    /** Why the decoder is on the receiver's sound, for the page ("" when it is not QO-100's doing). */
    fun raison(reglage: String, sdrJoue: Boolean, posteEntend: Boolean, cleSurQo100: Boolean, satelliteLeve: Boolean, geste: Boolean): String = when {
        !cleSurQo100 || !sdrJoue -> ""
        geste && reglage == CARTE -> "demandé par « SSTV QO-100 » (le réglage « carte son » reprendra en quittant QO-100)"
        reglage == CARTE -> ""
        reglage == SDR -> "source « clé SDR » choisie"
        posteEntend && satelliteLeve && !geste -> ""
        else -> "détecté : le récepteur est sur QO-100"
    }

    /**
     * The dial for pictures: the one already tuned when it was tuned for
     * SSTV (a picture clicked in the waterfall is not left), else the one the
     * operator kept ([gardeHz], 0 none), else [CADRAN_DEFAUT_HZ]. Always
     * within the narrow transponder.
     */
    fun cadran(cadranActuelHz: Long, modeCarnet: String, gardeHz: Long): Long = when {
        modeCarnet.equals(MODE_CARNET, ignoreCase = true) && Qo100.NB.contientDescente(cadranActuelHz) -> cadranActuelHz
        gardeHz > 0L && Qo100.NB.contientDescente(gardeHz) -> gardeHz
        else -> CADRAN_DEFAUT_HZ
    }

    /** The demodulated width for pictures from the one set ([actuelleHz], 0: the mode's own): never narrower than [LARGEUR_HZ]. */
    fun largeur(actuelleHz: Int): Int = maxOf(actuelleHz, LARGEUR_HZ)

    /**
     * What the receiver is set to for the dial [cadranHz] (sky, nominal):
     * the LNB's drift measured on the beacon ([calageHz]) added to the sky
     * frequency, then through the LNB — IF = RF − LO, or LO − RF when the
     * oscillator is above ([inverse]). [olHz] 0: no converter, the receiver
     * tunes the sky itself.
     */
    fun accordRecepteur(cadranHz: Long, calageHz: Long, olHz: Long, inverse: Boolean): Long {
        val ciel = cadranHz + calageHz
        return if (olHz <= 0L) ciel else if (inverse) olHz - ciel else ciel - olHz
    }

    /** How ready the receiving chain is for QO-100. */
    enum class Reglage {
        /** A receiver, tuned within its range through the LNB's line. */
        PRET,
        /** No receiver in this SatMe. */
        SANS_RECEPTEUR,
        /** No converter line in front of the receiver for 10 489 MHz, and the receiver does not tune that high. */
        SANS_CONVERSION,
        /** A line, but the IF it gives is outside what the receiver tunes. */
        HORS_GAMME,
    }

    fun reglage(recepteurPresent: Boolean, olHz: Long, accordHz: Long, gamme: LongRange): Reglage = when {
        !recepteurPresent -> Reglage.SANS_RECEPTEUR
        accordHz in gamme -> Reglage.PRET
        olHz <= 0L -> Reglage.SANS_CONVERSION
        else -> Reglage.HORS_GAMME
    }

    /** What to tell the operator when the chain is not ready ("" when it is). */
    fun conseil(r: Reglage, accordHz: Long): String = when (r) {
        Reglage.PRET -> ""
        Reglage.SANS_RECEPTEUR -> "Aucun récepteur SDR n'est réglé dans ce SatMe : la SSTV de QO-100 se reçoit par un récepteur derrière le LNB."
        Reglage.SANS_CONVERSION -> "Aucune ligne « Clé SDR » pour 10 489 MHz dans les convertisseurs : sans l'oscillateur du LNB, le récepteur ne peut pas s'accorder sur QO-100."
        Reglage.HORS_GAMME -> "Avec l'oscillateur réglé, le récepteur devrait s'accorder sur ${mhz(accordHz)} MHz, hors de sa gamme : vérifier l'OL du LNB."
    }

    /** 739 750 000 → « 739,750 ». */
    fun mhz(hz: Long): String = String.format(java.util.Locale.FRANCE, "%.3f", hz / 1e6)

    /** The chain in one line: « RTL-SDR · R820T — LNB 9 750,000 MHz — reçu sur 739,912 MHz — calage +1 250 Hz (automatique) ». */
    fun ligne(recepteur: String, olHz: Long, inverse: Boolean, accordHz: Long, calageHz: Long, calageAuto: Boolean?): String {
        val l = mutableListOf(recepteur.ifBlank { "récepteur" })
        l += if (olHz > 0L) "OL du LNB " + mhz(olHz) + " MHz" + (if (inverse) " (inversé)" else "") else "sans convertisseur"
        l += "accordé sur " + mhz(accordHz) + " MHz"
        l += "calage " + (if (calageHz > 0) "+" else "") + calageHz + " Hz" + when (calageAuto) { true -> " (automatique)"; false -> " (à la main)"; null -> "" }
        return l.joinToString(" — ")
    }
}
