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
import kotlin.math.roundToLong

/**
 * Where our own transmission starts, read from our own signal heard again (the satellite's downlink, a relay): the DT of
 * a message we sent, against the DT of the other stations of the same slot. A chain that delays the audio (the card's
 * buffers, the rig's keying) makes every message start late; stations decode a signal that starts more than a few tenths of
 * a second late badly or not at all, and do not answer. The difference is the lateness; the transmission is then started
 * that much earlier ([correction]). Only what is measured coherently counts.
 */
object Ft8Calage {
    /** The nominal start of a message in its slot (s): DT 0 in WSJT-X's words. */
    const val DEBUT_NOMINAL_S = 0.5
    /** At least this many measures over at least this many slots, none further than [DISPERSION_MAX_S] from the median. */
    const val MESURES_MIN = 3
    const val TRANCHES_MIN = 2
    const val DISPERSION_MAX_S = 0.3
    /** The part of the gap a big correction goes (see [correction]). */
    const val PART = 0.7
    /** The measures kept: the newest. */
    const val MESURES_GARDEES = 8

    /**
     * One of our messages heard again: its slot, our DT, the group's DT, and how much later than the nominal start the program itself had
     * planned it ([planifieS]: the correction applied, the wait for the last slot's decode…). What remains, the **latency** of the chain
     * (card, rig, the satellite's path), is what a correction can take off: it does not depend on the correction already applied.
     */
    data class Mesure(val tranche: Long, val dtMoi: Double, val reference: Double, val planifieS: Double = 0.0) {
        /** Heard late by this much against the group (> 0: we start late). */
        val ecartS: Double get() = dtMoi - reference
        val latenceS: Double get() = ecartS - planifieS
    }

    /**
     * The group's DT for one slot: the median of the other stations' DT; alone in the slot, the nominal start moved by our
     * receiver's clock ([horlogeS], the median DT of the stations lately less the nominal: 0 when unknown).
     */
    fun reference(autres: List<Double>, horlogeS: Double = 0.0): Double =
        if (autres.isEmpty()) DEBUT_NOMINAL_S + horlogeS else mediane(autres)

    /** What the measures say: the gap heard (median), the chain's latency (median), how much they differ, and whether that is enough to act on. */
    data class Bilan(val n: Int, val tranches: Int, val ecartS: Double, val latenceS: Double, val dispersionS: Double, val dtMoi: Double, val reference: Double) {
        val coherent: Boolean get() = n >= MESURES_MIN && tranches >= TRANCHES_MIN && dispersionS < DISPERSION_MAX_S
    }

    fun bilan(l: List<Mesure>): Bilan? {
        val m = l.takeLast(MESURES_GARDEES)
        if (m.isEmpty()) return null
        val lat = m.map { it.latenceS }
        val med = mediane(lat)
        return Bilan(m.size, m.map { it.tranche }.distinct().size, mediane(m.map { it.ecartS }), med, lat.maxOf { abs(it - med) },
            mediane(m.map { it.dtMoi }), mediane(m.map { it.reference }))
    }

    /**
     * The bounds of the correction (ms): never earlier than the slot's start allows (the key stays in our slot), at most [MAX_MS] later: the
     * sound then starts at [DEBUT_NOMINAL_S] + 0.8 = 1.3 s into the slot, the latest a transmission may start (never more than 1.3 s off the slot).
     */
    const val MAX_MS = 800L
    fun min(debutMs: Long, delaiPttMs: Long): Long = -(debutMs - delaiPttMs)
    fun borne(ms: Long, minMs: Long): Long = ms.coerceIn(minMs, MAX_MS)

    /** The correction that takes the chain's latency off whole (ms, inside the bounds); null when the measures are not coherent (the page's « Appliquer » of a steady measure). */
    fun cible(bilan: Bilan?, minMs: Long): Long? =
        if (bilan == null || !bilan.coherent) null else borne((-bilan.latenceS * 1000.0).roundToLong(), minMs)

    /** Above this gap (s) between the correction in force and what the measures ask, the correction moves (the first measure is enough). */
    const val ZONE_ACTION_S = 0.12
    /** Up to this gap (s) the correction goes the whole way; beyond, by [PART]. */
    const val PLEINE_S = 0.4
    /** The last measures whose median is the lateness: two or three, the newest (nothing waits for a dispersion). */
    const val MESURES_RAPIDES = 3

    /** The correction the newest measures ask for, whole (ms, inside the bounds): the median latency of the last [MESURES_RAPIDES]; null without a measure. */
    fun cibleRapide(l: List<Mesure>, minMs: Long): Long? {
        val m = l.takeLast(MESURES_RAPIDES)
        if (m.isEmpty()) return null
        return borne((-mediane(m.map { it.latenceS }) * 1000.0).roundToLong(), minMs)
    }

    /**
     * The correction after one update, fast: from the first measure on, [courant] goes to what the last two or three measures ask when the gap
     * is above [ZONE_ACTION_S]: the whole way up to [PLEINE_S] of gap, by [PART] beyond. No wait for a dispersion: a message heard 1 s late is not noise,
     * and the next one is measured against the new start (the measures older than the last change are not counted by the caller).
     */
    fun correction(courant: Long, l: List<Mesure>, minMs: Long): Long {
        val c = cibleRapide(l, minMs) ?: return courant
        val ecart = (c - courant) / 1000.0
        if (abs(ecart) <= ZONE_ACTION_S) return courant
        return if (abs(ecart) <= PLEINE_S) c else borne(courant + ((c - courant) * PART).roundToLong(), minMs)
    }

    /** Whether two texts are the same message (case, spaces and the brackets of a hashed callsign aside). */
    fun memeMessage(a: String, b: String): Boolean = norme(a) == norme(b)
    private fun norme(s: String) = s.uppercase().replace("<", "").replace(">", "").trim().replace(Regex("\\s+"), " ")

    fun mediane(l: List<Double>): Double {
        val s = l.sorted(); val n = s.size
        return if (n == 0) 0.0 else if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2
    }
}
