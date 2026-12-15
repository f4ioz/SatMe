/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Where our own transmission lands, in audio Hz, read from our own signal heard again on the satellite's downlink: the twin of
 * [Ft8Calage] (which does the time). A transponder's drift, a Doppler that is not perfect, the rig's calibration make our message come
 * back in another column of the waterfall than the one it left from. What is measured is the **chain's offset** (the Hz between the tone keyed
 * and the column it came back in, whatever the correction in force), and the tone keyed is moved so that the next return falls on the
 * **target column**: the audio frequency of the station answered (WSJT-X's Rx = Tx; for a CQ, the frequency chosen). The chosen frequency is
 * never changed, only the tone actually keyed.
 *
 * It is quick: the first message heard again already corrects (no dispersion guard: a wrong column by hundreds of Hz is not noise), by the
 * whole gap up to [PLEINE_HZ] and by [PART] of it beyond; before any measure, the last chain offset known (this session, or the satellite's
 * a short while ago) and its drift ([estimation]) place even the first message near the target.
 *
 * **Sign.** The audio tone is an uplink offset in the rig's sideband: on a non-inverting transponder (USB up) a tone shifted by δ Hz moves
 * the uplink by +δ and the return by +δ; on an inverting one (LSB up) the uplink moves by −δ but the transponder turns it round, so the
 * return moves by +δ again. In audio terms the return always follows the tone ([retourSuit]); the uplink shift to show the operator, in RF
 * terms, is [decalageMontee]: +δ or −δ by the sense of the transponder.
 */
object Ft8CalageFreq {
    /** Below this gap (Hz) between where the return would land and the target nothing changes (a third of an FT4 tone's width). */
    const val ZONE_MORTE_HZ = 20.0
    /** Up to this gap the correction is whole; beyond, by [PART] (something else may be wrong: a wrong partner's column, a wrong transmitter). */
    const val PLEINE_HZ = 300.0
    const val PART = 0.7
    /** The offset's bounds (Hz) around the chosen frequency: the target may be far from it (the partner is where it is). */
    const val BORNE_HZ = 1500
    /** The measures kept: the newest. */
    const val MESURES_GARDEES = 8
    /** The drift is read over this many measures at most, spread over at least [PENTE_MIN_S]; at most [PENTE_MAX_HZ_S] Hz/s, never extrapolated by more than [EXTRAPOLE_MAX_HZ]. */
    const val MESURES_PENTE = 3
    const val PENTE_MIN_S = 40.0
    const val PENTE_MAX_HZ_S = 3.0
    const val EXTRAPOLE_MAX_HZ = 60.0
    /** The chain's offset known from before the measures (the satellite's, remembered) counts for this long. */
    const val MEMOIRE_MS = 30 * 60_000L
    /** Two measures this close (Hz) agree: the estimate is trusted whole even when the gap is large. */
    const val ACCORD_HZ = 60

    /**
     * One of our messages heard again: its slot's start (ms), the audio Hz it came back at ([retourHz], the decoded frequency), the tone
     * that was keyed ([tonHz], the correction in force included) and the column it was aimed at ([cibleHz]).
     */
    data class Mesure(val tranche: Long, val retourHz: Int, val tonHz: Int, val cibleHz: Int) {
        /** What the chain is off by, without our own offset (Hz): independent of the correction already applied. */
        val chaineHz: Int get() = retourHz - tonHz
        /** How far from its target column the return fell (Hz, > 0: above). */
        val erreurHz: Int get() = retourHz - cibleHz
    }

    /** What the measures say, for the page: the gap to the column (median of the last three), their spread. */
    data class Bilan(val n: Int, val tranches: Int, val erreurHz: Double, val dispersionHz: Double, val chaineHz: Double) {
        /** Only a hint for the page: the correction does not wait for it. */
        val coherent: Boolean get() = n >= 2 && dispersionHz < 15.0
    }

    fun bilan(l: List<Mesure>): Bilan? {
        val m = l.takeLast(MESURES_PENTE)
        if (m.isEmpty()) return null
        val e = m.map { it.erreurHz.toDouble() }
        val med = Ft8Calage.mediane(e)
        return Bilan(m.size, m.map { it.tranche }.distinct().size, med, e.maxOf { abs(it - med) }, Ft8Calage.mediane(m.map { it.chaineHz.toDouble() }))
    }

    fun borne(hz: Int): Int = hz.coerceIn(-BORNE_HZ, BORNE_HZ)

    /**
     * The chain's offset expected for a message sent at [tMs]: the newest measure's, moved along the drift (a least-squares line over the
     * last [MESURES_PENTE] measures when they span [PENTE_MIN_S] or more, bounded). [memoire] (the satellite's last offset, its time) stands in
     * when nothing was measured in this session; null when nothing is known at all.
     */
    fun estimation(l: List<Mesure>, tMs: Long, memoire: Pair<Int, Long>? = null): Int? {
        val m = l.takeLast(MESURES_PENTE)
        if (m.isEmpty()) return memoire?.takeIf { tMs - it.second in 0..MEMOIRE_MS }?.first
        val derniere = m.last()
        var pente = 0.0
        val etendue = (m.last().tranche - m.first().tranche) / 1000.0
        if (m.size >= 2 && etendue >= PENTE_MIN_S) {
            val tm = m.map { it.tranche / 1000.0 }.average(); val cm = m.map { it.chaineHz.toDouble() }.average()
            val sxx = m.sumOf { (it.tranche / 1000.0 - tm) * (it.tranche / 1000.0 - tm) }
            if (sxx > 0) pente = (m.sumOf { (it.tranche / 1000.0 - tm) * (it.chaineHz - cm) } / sxx).coerceIn(-PENTE_MAX_HZ_S, PENTE_MAX_HZ_S)
        }
        val avance = pente * (tMs - derniere.tranche) / 1000.0
        return derniere.chaineHz + avance.coerceIn(-EXTRAPOLE_MAX_HZ, EXTRAPOLE_MAX_HZ).roundToInt()
    }

    /** The audio offset that would put the return exactly on [cibleHz] ([choisiHz] chosen, [chaineHz] expected), inside the bounds and the audio band. */
    fun ideal(cibleHz: Int, choisiHz: Int, chaineHz: Int, basHz: Int, hautHz: Int): Int =
        (choisiHz + borne(cibleHz - chaineHz - choisiHz)).coerceIn(basHz, hautHz) - choisiHz

    /**
     * The offset after one update: [courant] moved toward the [ideal]. Unchanged inside the dead zone ([ZONE_MORTE_HZ]) or without any estimate;
     * whole up to [PLEINE_HZ] of gap (or whatever the gap when the last two measures agree), by [PART] beyond. No dispersion guard.
     */
    fun correction(courant: Int, cibleHz: Int, choisiHz: Int, l: List<Mesure>, tMs: Long, basHz: Int, hautHz: Int, memoire: Pair<Int, Long>? = null,
                   nouvelleCible: Boolean = false): Int {
        val chaine = estimation(l, tMs, memoire) ?: return courant
        val ideal = ideal(cibleHz, choisiHz, chaine, basHz, hautHz)
        val ecart = (ideal - courant).toDouble()          // what the return would still miss by
        if (abs(ecart) <= ZONE_MORTE_HZ) return courant
        val m = l.takeLast(2)
        val fiable = (m.size == 2 && abs(m[0].chaineHz - m[1].chaineHz) <= ACCORD_HZ) || (m.isEmpty() && memoire != null)
        // Another station answered: the whole way at once (the damping is for the drift of one contact, not for a change of column).
        return if (abs(ecart) <= PLEINE_HZ || fiable || nouvelleCible) ideal else borne(courant + (ecart * PART).roundToInt())
    }

    /** A jump of the chain's offset this big between two returns is not a drift: the VFO was moved by hand (or the rig retuned). */
    const val SAUT_CHAINE_HZ = 250

    /** The measures since the last jump of the chain: those from before the VFO was moved say nothing about the chain now. */
    fun recentes(l: List<Mesure>): List<Mesure> {
        var d = 0
        for (i in 1 until l.size) if (abs(l[i].chaineHz - l[i - 1].chaineHz) > SAUT_CHAINE_HZ) d = i
        return l.subList(d, l.size)
    }

    /**
     * How far the target column cannot be reached (Hz, 0 when it can): the tone needed ([cibleHz] minus the chain's offset) falls outside
     * the audio band [basHz]..[hautHz], so the return stops at the edge (the chain is too far off: retune the VFO).
     */
    /**
     * The highest audio tone keyed to land on a partner's column. Higher, the rig's TX audio is at its edge: four R-06 keyed at
     * 2125 Hz never came back through RS-44 (UA9APA, 08/12) while those under 1500 Hz did. Above it, we answer from our own frequency.
     */
    const val TON_MAX_COLONNE_HZ = 2_000

    /** Follow the partner's column [cibleHz] only when the tone it needs (the column less the chain) stays under [TON_MAX_COLONNE_HZ]. */
    fun suitColonne(cibleHz: Int, chaineHz: Int): Boolean = cibleHz - chaineHz <= TON_MAX_COLONNE_HZ

    fun inatteignable(cibleHz: Int, chaineHz: Int, basHz: Int, hautHz: Int): Int {
        val ton = cibleHz - chaineHz
        return if (ton < basHz) ton - basHz else if (ton > hautHz) ton - hautHz else 0
    }

    /** The audio tone really keyed: the chosen frequency plus the offset, kept inside the audio band. */
    fun tonHz(choisiHz: Int, decalageHz: Int, basHz: Int, hautHz: Int): Int = (choisiHz + decalageHz).coerceIn(basHz, hautHz)

    /** In audio terms the return always follows the tone, inverting transponder or not (the LSB of an inverting uplink cancels the inversion). */
    fun retourSuit(decalageHz: Int): Int = decalageHz

    /** The same offset as an uplink shift in RF Hz: the sign of the sideband (LSB up for an inverting transponder). */
    fun decalageMontee(decalageHz: Int, inverse: Boolean): Int = if (inverse) -decalageHz else decalageHz
}
