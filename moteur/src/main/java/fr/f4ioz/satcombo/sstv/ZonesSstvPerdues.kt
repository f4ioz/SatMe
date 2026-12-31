/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import kotlin.math.abs

/**
 * « SSTV non décodée ? »: the stretches of a recording where sync pulses come at a
 * line period of a known mode ([TopsSstv]) with no picture decoded there. A regular
 * train of at least [MIN_TOPS] pulses is what a picture sent leaves, decoded or not.
 * All times are ms from the start of the recording.
 */
object ZonesSstvPerdues {

    const val MIN_TOPS = 12

    /** One stretch: where it starts and ends, the mode whose line period the pulses keep, how many pulses. */
    data class Zone(val debutMs: Long, val finMs: Long, val mode: String, val tops: Int)

    /** The time a picture decoded fills: first and last ms from the start of the recording. */
    data class Plage(val debutMs: Long, val finMs: Long)

    /** Every train of pulses, decoded or not (merged when they overlap, the one with most pulses naming the mode). */
    fun trains(tops: List<TopsSstv.Top>): List<Zone> {
        val out = ArrayList<Zone>()
        for (m in SstvMode.ALL) {
            val p = m.blockMs
            val tol = maxOf(2.0, 0.015 * p)
            var i = 0
            while (i < tops.size) {
                if (!longueurOk(tops[i], m)) { i++; continue }
                var dernier = i; var n = 1
                var j = i + 1
                while (j < tops.size) {
                    val ecart = (tops[j].finMs - tops[dernier].finMs).toDouble()
                    if (ecart > 2 * p + tol) break
                    if (longueurOk(tops[j], m) && (abs(ecart - p) <= tol || abs(ecart - 2 * p) <= tol * 2)) { dernier = j; n++ }
                    j++
                }
                if (n >= MIN_TOPS) {
                    out += Zone(tops[i].finMs - p.toLong(), tops[dernier].finMs + p.toLong(), m.name, n)
                    i = dernier + 1
                } else i++
            }
        }
        return fusionne(out)
    }

    private fun longueurOk(t: TopsSstv.Top, m: SstvMode) = t.dureeMs >= m.syncMs * 0.6 && t.dureeMs <= m.syncMs * 1.4

    private fun fusionne(l: List<Zone>): List<Zone> {
        val s = l.sortedBy { it.debutMs }
        val out = ArrayList<Zone>()
        for (z in s) {
            val d = out.lastOrNull()
            if (d != null && z.debutMs <= d.finMs) out[out.size - 1] = Zone(d.debutMs, maxOf(d.finMs, z.finMs), if (z.tops > d.tops) z.mode else d.mode, maxOf(z.tops, d.tops))
            else out += z
        }
        return out
    }

    /** The trains with no decoded picture over at least half of them. */
    fun nonDecodees(tops: List<TopsSstv.Top>, images: List<Plage>): List<Zone> = trains(tops).filter { z ->
        val longueur = (z.finMs - z.debutMs).coerceAtLeast(1L)
        val couvert = images.sumOf { (minOf(it.finMs, z.finMs) - maxOf(it.debutMs, z.debutMs)).coerceAtLeast(0L) }
        couvert * 2 < longueur
    }

    /** The stretch a picture received at [recuMs] (its end) fills, as the recording sees it: its mode's length before, a margin around. */
    fun plageImage(recuMs: Long, mode: String?): Plage {
        val dur = (SstvMode.byName(mode ?: "")?.frameSeconds ?: 120.0) * 1000.0
        return Plage((recuMs - dur * 1.1 - 20_000L).toLong(), recuMs + 20_000L)
    }

    /** What to give the SSTV decoder for a zone: a few seconds before (for the header), a minute after. */
    fun aDecoder(z: Zone, dureeMs: Long): LongRange = maxOf(0L, z.debutMs - 15_000L)..minOf(dureeMs, z.finMs + 60_000L)
}
