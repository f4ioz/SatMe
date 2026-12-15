/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.sdr.Fft
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Moves every frequency of a piece of audio by an amount that varies in time: the CAT's Doppler steps taken back out of the
 * sound given to the FT8/FT4 decoder (and to it alone: what is heard and recorded stays as it came).
 *
 * The real audio is made analytic (its negative frequencies removed by one FFT over the whole piece), turned by the phase the
 * shift accumulates, and its real part kept. A piece of 15 s at 12 kHz is two FFTs of 2^18 points, a few tens of ms.
 */
object DecalageAudio {

    /** The shift is read again every this many ms (a step is a step; the slope between two is 0.4 Hz per 10 ms at 40 Hz/s). */
    const val PAS_LECTURE_MS = 10L
    /** Below this everywhere, nothing is done (the same array comes back). */
    const val SEUIL_HZ = 0.5

    /**
     * [audio] at [cadence] whose first sample was heard at [origineMs] (UTC ms), with [decalageHz] (Hz to add at an instant,
     * null: unknown, taken as 0) applied. Returns [audio] itself when the shift stays under [SEUIL_HZ].
     */
    fun applique(audio: FloatArray, cadence: Double, origineMs: Long, decalageHz: (Long) -> Double?): FloatArray {
        if (audio.isEmpty()) return audio
        val parBloc = (cadence * PAS_LECTURE_MS / 1000.0).toInt().coerceAtLeast(1)
        val blocs = (audio.size + parBloc - 1) / parBloc
        val d = DoubleArray(blocs) { b ->
            val tMs = origineMs + Math.round((b * parBloc + parBloc / 2.0) * 1000.0 / cadence)
            runCatching { decalageHz(tMs) }.getOrNull()?.takeIf { it.isFinite() } ?: 0.0
        }
        if (d.all { abs(it) < SEUIL_HZ }) return audio

        var n = 1
        while (n < audio.size) n = n shl 1
        val re = DoubleArray(n); val im = DoubleArray(n)
        for (i in audio.indices) re[i] = audio[i].toDouble()
        Fft.transform(re, im)
        // Analytic: positive frequencies doubled, negative ones removed, DC and Nyquist kept.
        for (k in 1 until n / 2) { re[k] *= 2.0; im[k] *= 2.0 }
        for (k in n / 2 + 1 until n) { re[k] = 0.0; im[k] = 0.0 }
        // Inverse by the forward transform of the conjugate.
        for (k in 0 until n) im[k] = -im[k]
        Fft.transform(re, im)
        val out = FloatArray(audio.size)
        var phase = 0.0
        for (i in audio.indices) {
            val zr = re[i] / n; val zi = -im[i] / n
            out[i] = (zr * cos(phase) - zi * sin(phase)).toFloat()
            phase += 2.0 * PI * d[i / parBloc] / cadence
            if (phase > PI) phase -= 2.0 * PI else if (phase < -PI) phase += 2.0 * PI
        }
        return out
    }
}
