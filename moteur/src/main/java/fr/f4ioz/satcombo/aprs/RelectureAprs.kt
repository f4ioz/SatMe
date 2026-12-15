/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import java.io.InputStream

/**
 * A recording read again for its APRS frames, after the pass: what the live
 * decoder missed (it was off, the sound had gaps, the PC was busy) is found
 * here, each frame with its place in the recording.
 */
object RelectureAprs {

    /** For the measures: how long the carrier detect was on while a recording was read (ms), filled by [relit] when given. */
    class Occupation { var occupeMs = 0L; var totalMs = 0L; val plages = ArrayList<LongArray>() }

    /** One frame found: when it ended (ms into the recording) and how it was received (« corrigée 1 bit », null when clean). */
    class Trouvee(val trame: Trame, val dansMs: Long, val marque: String?)

    /**
     * [flux]: 16-bit little-endian mono samples at [frequence] Hz, read to its end
     * (or until [annule] says so). [progres] is told the samples read, now and then.
     */
    fun relit(flux: InputStream, frequence: Int, reglages: ReglagesAfsk = ReglagesAfsk.APRS,
              annule: () -> Boolean = { false }, progres: (Long) -> Unit = {}, occupation: Occupation? = null): List<Trouvee> {
        val l = ArrayList<Trouvee>()
        lateinit var d: AfskDemodulateur
        d = AfskDemodulateur(frequence, reglages) { }
        d.surReception = { r -> r.trame?.let { t -> l += Trouvee(t, d.position * 1000 / frequence, r.marque) } }
        val octets = ByteArray(8192)
        val pcm = ShortArray(4096)
        var reste = -1
        while (!annule()) {
            val k = flux.read(octets, 0, octets.size)
            if (k <= 0) break
            var n = 0; var i = 0
            if (reste >= 0) { pcm[n++] = ((reste and 0xFF) or (octets[0].toInt() shl 8)).toShort(); i = 1; reste = -1 }
            while (i + 1 < k) { pcm[n++] = ((octets[i].toInt() and 0xFF) or (octets[i + 1].toInt() shl 8)).toShort(); i += 2 }
            if (i < k) reste = octets[i].toInt() and 0xFF
            if (occupation == null) d.traite(pcm, n)
            else {
                // Ten milliseconds at a time: when the carrier detect was on.
                val pas = maxOf(1, frequence / 100); var i0 = 0; val un = ShortArray(pas)
                while (i0 < n) {
                    val m = minOf(pas, n - i0); System.arraycopy(pcm, i0, un, 0, m); d.traite(un, m); i0 += m
                    val t = d.position * 1000 / frequence
                    if (d.occupe) { occupation.occupeMs += 10; val p = occupation.plages.lastOrNull(); if (p != null && t - p[1] <= 20) p[1] = t else occupation.plages += longArrayOf(t - 10, t) }
                }
                occupation.totalMs = d.position * 1000 / frequence
            }
            progres(d.position)
        }
        return l
    }

    /**
     * Of the frames [trouvees] in a recording begun at [debutMs], those the log does not have yet:
     * [connues] are the frames already kept (their time), the same frame within [ecartMs] being the same reception.
     */
    fun nouvelles(trouvees: List<Trouvee>, debutMs: Long, connues: List<Pair<Trame, Long>>, ecartMs: Long = 20_000L): List<Trouvee> {
        val parTrame = connues.groupBy({ it.first }, { it.second })
        val gardees = ArrayList<Trouvee>()
        for (t in trouvees) {
            val quand = debutMs + t.dansMs
            if (parTrame[t.trame]?.any { kotlin.math.abs(it - quand) <= ecartMs } == true) continue
            if (gardees.any { it.trame == t.trame && kotlin.math.abs(it.dansMs - t.dansMs) <= ecartMs }) continue
            gardees += t
        }
        return gardees
    }
}
