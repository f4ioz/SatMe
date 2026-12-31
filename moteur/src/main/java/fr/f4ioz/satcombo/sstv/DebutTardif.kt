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
import kotlin.math.roundToInt

/**
 * **A picture joined late, caught up from the sound kept.**
 *
 * The live decoder starts a picture without its header on a train of its
 * sync pulses ([SstvDecoder.continuous]): a pass picked up mid-picture, a
 * header lost in a fade or swallowed by the picture before. Its first rows
 * — four at least, the train's own — were never drawn. When the sound before
 * it is still there (the decoder's memory of the last minutes, or the
 * continuous recording), the picture is followed back line by line on its
 * pulses ([cherche]), its header looked for right before the first one, and
 * the whole picture decoded again from its true start ([rattrape],
 * [RedecodageSstv]). Whoever keeps the picture compares the two and keeps
 * the better, as the automatic re-decoding does.
 *
 * Pure Kotlin, offline.
 */
object DebutTardif {

    /** Where the picture truly begins in the sound given. */
    class Debut(
        /** Its block 0, samples of the sound given. */
        val debut: Double,
        /** Blocks found on their pulses before the first one received. */
        val blocsAvant: Int,
        /** Its header ends right before block 0 (else it begins on its first pulse found). */
        val entete: Boolean,
        /** Its tones' offset, Hz: as given, corrected on its pulses. */
        val ecartHz: Double = 0.0,
    )

    /** A picture caught up: decoded again from [debut], [extraitDe] the sample of the sound given its decoding started at. */
    class Rattrapage(val resultat: RedecodageSstv.Resultat, val debut: Debut, val extraitDe: Int)

    /**
     * In [pcm] at [rate], the picture of [mode] whose first block received
     * begins at [recu] (samples), followed at the line period [periode]
     * (samples) with its tones [ecartHz] off (the live decoder's correction):
     * its pulses followed back block by block while they are there (two
     * missed in a row end it), at most [maxAvant] blocks, then its header
     * looked for before the first. Null when the first block received has no
     * pulse where it should, or the sound does not reach back.
     */
    fun cherche(pcm: ShortArray, rate: Int, mode: SstvMode, recu: Double, periode: Double, ecartHz: Double,
                maxAvant: Int = mode.blocks): Debut? {
        if (periode <= 0 || recu < 0 || recu >= pcm.size) return null
        val spms = rate / 1000.0
        val echelle = periode / (mode.blockMs * spms)
        val syncAt = mode.syncAtMs * spms * echelle
        val lSync = (mode.syncMs * spms * echelle).roundToInt().coerceAtLeast(2)
        val lPorche = (minOf(3.0, mode.syncMs / 3) * spms).roundToInt().coerceAtLeast(1)
        // Only the stretch looked at is read: from a picture and a header before it, to two lines after.
        val a = maxOf(0, (recu - (maxAvant + 1) * periode - (mode.firstBlockOffsetMs + SstvDecoder.VIS_MS + 300) * spms).toInt())
        val b = minOf(pcm.size, (recu + 2 * periode).toInt())
        if (b - a < 2 * periode) return null
        val morceau = pcm.copyOfRange(a, b)
        val r0 = recu - a
        // The tones' offset, read on the pulses received (the lowest tone): a picture joined late was never tuned on
        // a header, and the live decoder follows only small errors (a QO-100 station 170 Hz off, 26/12/2026).
        val ecart = ecartHz + (ecartPulses(RedecodageSstv.frequences(morceau, rate, FILTRE_LARGE_HZ, ecartHz), r0, periode, lSync) ?: 0.0)
        val f = RedecodageSstv.frequences(morceau, rate, FILTRE_HZ, ecart)
        val n = f.size
        val q = IntArray(n + 1)
        for (i in 0 until n) q[i + 1] = q[i] + (if (f[i] > 1050f && f[i] < 1350f) 1 else 0)
        fun dans(x: Int, y: Int): Int { val xx = x.coerceIn(0, n); val yy = y.coerceIn(0, n); return if (yy > xx) q[yy] - q[xx] else 0 }
        // A pulse opening at x: 1200 Hz over its length, not in the porch after.
        fun score(x: Int): Double = (dans(x, x + lSync).toDouble() / lSync) - dans(x + lSync, x + lSync + lPorche).toDouble() / lPorche
        val rayon = (RAYON_MS * spms).roundToInt()
        /** The best pulse within [rayon] of [c] (index in f), or null. */
        fun pulse(c: Double): Int? {
            val c0 = c.roundToInt()
            var best = Double.NEGATIVE_INFINITY; var at = -1
            for (x in maxOf(0, c0 - rayon)..minOf(n - lSync - lPorche, c0 + rayon)) { val s = score(x); if (s > best) { best = s; at = x } }
            return if (at >= 0 && best >= SCORE_MIN) at else null
        }
        // The first block received must show its own pulse: that is the grid.
        var decal = (pulse(r0 + syncAt) ?: return null) - (r0 + syncAt)
        var avant = 0; var manques = 0; var k = 1
        while (k <= maxAvant) {
            val c = r0 + syncAt - k * periode + decal
            if (c - rayon < 0) break
            val p = pulse(c)
            if (p != null) { decal += (p - c) * 0.5; avant = k; manques = 0 }
            else if (++manques >= 2) break
            k++
        }
        val debut0 = r0 - avant * periode + decal
        // The header: its second leader (1900 Hz) and its bits (1100–1300 Hz) right before block 0, give or take.
        val finVisPrevue = debut0 - mode.firstBlockOffsetMs * spms
        var entete = false
        val pas = (2 * spms).roundToInt().coerceAtLeast(1)
        var e = -ENTETE_JEU_MS * spms
        while (e <= ENTETE_JEU_MS * spms && !entete) {
            val fin = (finVisPrevue + e).roundToInt()
            entete = enteteFinit(f, fin, spms)
            e += pas
        }
        return Debut(a + debut0, avant, entete, ecart)
    }

    /**
     * How far the sync pulses of the [BLOCS_ECART] blocks from [r0] sit from 1200 Hz in [f], Hz: in each block
     * the window of a pulse's length with the lowest mean (the pulse: every other tone is 1500 Hz or above),
     * their median. Null when it reads as no pulse (above 1500 Hz).
     */
    private fun ecartPulses(f: FloatArray, r0: Double, periode: Double, lSync: Int): Double? {
        val v = ArrayList<Double>()
        for (k in 0 until BLOCS_ECART) {
            val i0 = (r0 + k * periode).toInt(); val i1 = minOf(f.size, (r0 + (k + 1) * periode).toInt())
            if (i0 < 0 || i1 - i0 < 2 * lSync) continue
            var s = 0.0
            for (i in i0 until i0 + lSync) s += f[i]
            var best = s
            for (i in i0 + lSync until i1) { s += f[i] - f[i - lSync]; if (s < best) best = s }
            v += best / lSync
        }
        if (v.isEmpty()) return null
        val m = v.sorted()[v.size / 2]
        return if (m > 1450.0) null else m - SstvTone.SYNC
    }

    /** A header ends at [fin] (index in [f]): its bits under 1400 Hz, both leaders on 1900 Hz. */
    private fun enteteFinit(f: FloatArray, fin: Int, spms: Double): Boolean {
        fun part(x: Double, y: Double, lo: Float, hi: Float): Double {
            val i = (fin + x * spms).roundToInt(); val j = (fin + y * spms).roundToInt()
            if (i < 0 || j > f.size || j <= i) return 0.0
            var c = 0
            for (t in i until j) if (f[t] > lo && f[t] < hi) c++
            return c.toDouble() / (j - i)
        }
        return part(-295.0, -5.0, 1000f, 1400f) > 0.7 &&
            part(-590.0, -310.0, 1800f, 2000f) > 0.7 &&
            part(-895.0, -620.0, 1800f, 2000f) > 0.6
    }

    /**
     * The picture of [mode] joined late, decoded again from its true start:
     * [cherche] in [pcm], then [RedecodageSstv] from just before its header
     * (or its first pulse) to the end of [pcm]. Null when nothing was before
     * the first block received, or the decoding did not start where the
     * pulses said (another picture in the sound).
     */
    fun rattrape(pcm: ShortArray, rate: Int, mode: SstvMode, recu: Double, periode: Double, ecartHz: Double,
                 maxAvant: Int = mode.blocks, centrePpm: Double = 0.0): Rattrapage? {
        val d = cherche(pcm, rate, mode, recu, periode, ecartHz, maxAvant) ?: return null
        if (d.blocsAvant <= 0) return null
        val spms = rate / 1000.0
        val marge = if (d.entete) mode.firstBlockOffsetMs + SstvDecoder.VIS_MS + 400 else 300.0
        val i0 = (d.debut - marge * spms).roundToInt().coerceIn(0, pcm.size)
        val o = RedecodageSstv.optionsPour(d.ecartHz, centrePpm)
        val r = runCatching { RedecodageSstv.decode(pcm.copyOfRange(i0, pcm.size), rate, mode, o) }.getOrNull() ?: return null
        // It must start where the pulses said: a picture before it in the sound would be another.
        if (r.debuts.isEmpty() || abs(i0 + r.debuts[0] - d.debut) > ACCORD_DEBUT_MS * spms) return null
        return Rattrapage(r, d, i0)
    }

    /** The low-pass the tones' offset is first read through, Hz: wide enough for a sync pulse 300 Hz low. */
    private const val FILTRE_LARGE_HZ = 1100.0
    /** Blocks the tones' offset is read on ([ecartPulses]). */
    private const val BLOCS_ECART = 9
    /** The low-pass the pulses are read through, Hz (as [RedecodageSstv]). */
    private const val FILTRE_HZ = 700.0
    /** A pulse is looked for this far either side of where the line before puts it, ms. */
    private const val RAYON_MS = 6.0
    /** Its score ([cherche]): over 1200 Hz most of its length, not in the porch after. */
    private const val SCORE_MIN = 0.55
    /** The header is looked for this far either side of where block 0 puts its end, ms. */
    private const val ENTETE_JEU_MS = 20.0
    /** The decoding must start this close to where the pulses put block 0, ms. */
    private const val ACCORD_DEBUT_MS = 30.0
}
