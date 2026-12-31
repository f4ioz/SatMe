/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.domain.Qo100
import fr.f4ioz.satcombo.sdr.Dsp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * QO-100's narrow transponder as the receiver gives it (complex IQ at [fs], the PLL at [pllHz]), made a block at a
 * time (never all in memory): noise, then each station added — CW and BPSK beacons, SSTV pictures in USB.
 * For the tests (the same stations as [RechercheTransponderSstvTest]'s).
 */
class BandeQo100Synthetique(val fs: Double = Dsp.RTL_RATE.toDouble(), val pllHz: Long, seed: Long) {
    val rnd = java.util.Random(seed)
    val sigma = 0.01
    private val n0 = 2 * sigma * sigma / fs
    /** Amplitude of a signal [snrDb] over the noise in 2.5 kHz. */
    fun amplitude(snrDb: Double) = sqrt(10.0.pow(snrDb / 10) * n0 * 2500)
    private val stations = ArrayList<(Long, FloatArray, FloatArray, Int) -> Unit>()

    /** A tone at [hz] (sky) whose amplitude at sample k is [a]. */
    private fun ton(hz: Double, a: (Long) -> Double) {
        val w = 2 * PI * (hz - pllHz) / fs
        val wr = cos(w); val wi = sin(w)
        var cr = 1.0; var ci = 0.0
        stations += { k0, i, q, m ->
            for (j in 0 until m) {
                val v = a(k0 + j)
                if (v != 0.0) { i[j] += (v * cr).toFloat(); q[j] += (v * ci).toFloat() }
                val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
            }
            val g = 1.0 / sqrt(cr * cr + ci * ci); cr *= g; ci *= g
        }
    }

    /** A CW beacon: its call keyed over and over at [wpm], 4 ms edges. */
    fun cw(hz: Double, snrDb: Double, wpm: Int = 20) {
        val motif = "1110101110100010111010100011101011101110001110111011100011101010001110111000101011100000001110101000000".map { it == '1' }
        val point = 1.2 / wpm * fs
        val a = amplitude(snrDb)
        val rampe = 0.004 * fs
        ton(hz) { k ->
            val u = (k / point).toLong()
            if (!motif[(u % motif.size).toInt()]) 0.0 else {
                val dans = k - u * point
                val debut = u == 0L || !motif[((u - 1) % motif.size).toInt()]
                val fin = !motif[((u + 1) % motif.size).toInt()]
                a * minOf(1.0, if (debut) dans / rampe else 1.0, if (fin) (point - dans) / rampe else 1.0)
            }
        }
    }

    /** BPSK at [baud] (the middle beacon's 400), a cosine through each reversal. */
    fun bpsk(hz: Double, snrDb: Double, baud: Double) {
        val a = amplitude(snrDb)
        val parSym = fs / baud
        val r = java.util.Random(rnd.nextLong())
        val signes = IntArray(200_000); var s = 1
        val inv = BooleanArray(signes.size) { r.nextBoolean() }
        for (j in signes.indices) { signes[j] = s; if (inv[j]) s = -s }
        ton(hz) { k ->
            val x = k / parSym; val j = x.toInt().coerceAtMost(signes.size - 1); val f = x - j
            a * if (inv[j]) signes[j] * cos(PI * f) else signes[j].toDouble()
        }
    }

    /** The beacons as they are: CW low and high, BPSK 400 in the middle, the multimedia one (fast PSK). */
    fun balises() {
        cw(Qo100.BALISE_BASSE_HZ.toDouble(), 25.0)
        bpsk(Qo100.BALISE_MEDIANE_HZ.toDouble(), 25.0, 400.0)
        bpsk(Qo100.BALISE_MULTIMEDIA_HZ.toDouble(), 20.0, 2_400.0)
        cw(Qo100.BALISE_HAUTE_HZ.toDouble(), 25.0, wpm = 16)
    }

    /** The test picture: gradients and a pattern, so a picture spoilt shows. */
    fun mire(mode: SstvMode): IntArray = IntArray(mode.width * mode.height) { k ->
        val x = k % mode.width; val y = k / mode.width
        (0xff shl 24) or ((x * 255 / mode.width) shl 16) or ((y * 255 / mode.height) shl 8) or ((x xor y) and 0xff)
    }

    /**
     * [images] SSTV pictures one after another (half a second apart), USB, the suppressed carrier at [hz] (sky),
     * starting [debutS] s in; silence after them.
     */
    fun sstv(hz: Double, snrDb: Double, mode: SstvMode, images: Int = 1, debutS: Double = 0.0, image: IntArray = mire(mode)) {
        val ra = 11_025.0
        val un = SstvEncoder.encode(mode, image, ra.toInt())
        val audio = FloatArray(((images * (un.size + ra / 2)) + 8).toInt())
        var k = 0
        repeat(images) {
            for (s in un) { if (k >= audio.size) break; audio[k++] = s / 26000f }
            k += ra.toInt() / 2
        }
        // The upper side alone: a complex band-pass 150..3150 Hz.
        val lp = Dsp.lowPass(127, 1500.0, ra)
        val hr = DoubleArray(lp.size) { lp[it] * cos(2 * PI * 1650.0 * it / ra) }
        val hi = DoubleArray(lp.size) { lp[it] * sin(2 * PI * 1650.0 * it / ra) }
        val ar = FloatArray(audio.size); val ai = FloatArray(audio.size)
        for (x in audio.indices) {
            var r = 0.0; var m = 0.0
            for (j in lp.indices) { val y = x - j; if (y < 0) break; r += hr[j] * audio[y]; m += hi[j] * audio[y] }
            ar[x] = r.toFloat(); ai[x] = m.toFloat()
        }
        val g = amplitude(snrDb) * sqrt(2.0)
        val w = 2 * PI * (hz - pllHz) / fs
        val wr = cos(w); val wi = sin(w)
        var cr = 1.0; var ci = 0.0
        val k0Debut = (debutS * fs).toLong()
        val fin = k0Debut + (audio.size * fs / ra).toLong()
        fun cubique(v: FloatArray, x: Double): Double {
            val b = x.toInt(); val f = x - b
            fun at(j: Int) = if (j < 0 || j >= v.size) 0.0 else v[j].toDouble()
            val p0 = at(b - 1); val p1 = at(b); val p2 = at(b + 1); val p3 = at(b + 2)
            return 0.5 * (2 * p1 + (-p0 + p2) * f + (2 * p0 - 5 * p1 + 4 * p2 - p3) * f * f + (-p0 + 3 * p1 - 3 * p2 + p3) * f * f * f)
        }
        stations += { k0, i, q, m ->
            for (j in 0 until m) {
                val kk = k0 + j
                if (kk >= k0Debut && kk < fin) {
                    val x = (kk - k0Debut) * ra / fs
                    val r = cubique(ar, x) * g; val u = cubique(ai, x) * g
                    i[j] += (r * cr - u * ci).toFloat(); q[j] += (r * ci + u * cr).toFloat()
                }
                val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
            }
            val n = 1.0 / sqrt(cr * cr + ci * ci); cr *= n; ci *= n
        }
    }

    /** The block of [m] samples from [k0]. */
    fun bloc(k0: Long, i: FloatArray, q: FloatArray, m: Int) {
        for (j in 0 until m) { i[j] = (sigma * rnd.nextGaussian()).toFloat(); q[j] = (sigma * rnd.nextGaussian()).toFloat() }
        for (s in stations) s(k0, i, q, m)
    }
}
