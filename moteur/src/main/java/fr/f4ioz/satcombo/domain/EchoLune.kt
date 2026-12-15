/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The **echo test** of an EME station: a tone is sent for about 2.3 s, the Moon sends it back 2.5 s later, and what returns tells how
 * well the station works: how strong the echo is (against the noise in 2500 Hz, the EME world's reference), how far from the nominal
 * tone it falls (the Doppler left over, the rig's calibration), how wide the line is (the Doppler spread of the Moon's rough surface:
 * the lunar libration) and when it arrives (the round trip).
 *
 * One cycle is a recording of the receiver's audio starting at the start of the tone. [analyse] reads one cycle; [Moyenne] adds the
 * spectra of cycles (the echo is far below the noise: it shows by averaging, as a weak signal does on a waterfall).
 */
object EchoLune {
    const val RATE = 12_000
    /** Length of the tone sent (s). */
    const val DUREE_TON_S = 2.3
    /** A cycle: the tone, the wait, the echo, the rest (s). */
    const val CYCLE_S = 6.0
    private const val TAILLE = 32768

    /** The measure of an echo. [ok] false: nothing found above the noise. */
    data class Mesure(val ok: Boolean, val snrDb: Double, val dfHz: Double, val largeurHz: Double, val delaiS: Double, val spectre: FloatArray, val enveloppe: FloatArray)

    /** A spectrum around the tone, [pas] Hz per point, the tone at the middle point. */
    class Spectre(val pas: Double, val dens: DoubleArray)

    /**
     * The spectrum of the echo window of [x] (one cycle at [RATE] Hz, index 0 = start of the tone sent): from [delaiAttenduS] after the
     * start, [DUREE_TON_S] long, around [tonHz] ± [demi] Hz. The power per bin, the bin width in Hz.
     */
    fun spectreFenetre(x: FloatArray, tonHz: Double, delaiAttenduS: Double, demi: Double = 100.0): Spectre {
        val debut = ((delaiAttenduS - 0.15) * RATE).toInt().coerceAtLeast(0)
        val n = ((DUREE_TON_S + 0.3) * RATE).toInt().coerceAtMost(x.size - debut).coerceAtLeast(0)
        val re = FloatArray(TAILLE); val im = FloatArray(TAILLE)
        // A Hann window: the tone's leakage stays out of the noise estimate.
        for (i in 0 until n) { val w = 0.5 - 0.5 * cos(2 * PI * i / maxOf(1, n - 1)); re[i] = (x[debut + i] * w).toFloat() }
        Ft8Signal.fft(re, im)
        val bin = RATE.toDouble() / TAILLE
        val k0 = ((tonHz - demi) / bin).toInt(); val k1 = ((tonHz + demi) / bin).toInt()
        return Spectre(bin, DoubleArray(k1 - k0 + 1) { val k = k0 + it; (re[k] * re[k] + im[k] * im[k]).toDouble() })
    }

    /** Reads a spectrum: the line near the middle ([cherche] Hz either side), against the noise elsewhere. */
    fun lis(sp: Spectre, cherche: Double = 40.0, delai: Double = 0.0, enveloppe: FloatArray = FloatArray(0), cycles: Int = 1): Mesure {
        val p = sp.dens; val n = p.size; val milieu = n / 2
        val demi = (cherche / sp.pas).toInt()
        // The noise: the median of the bins away from the middle, the line's neighbourhood left out.
        val bruitBins = (0 until n).filter { abs(it - milieu) > (cherche / sp.pas).toInt() + 8 }.map { p[it] }.sorted()
        if (bruitBins.isEmpty()) return Mesure(false, -99.0, 0.0, 0.0, delai, FloatArray(n), enveloppe)
        // A median of exponential variates is below their mean by ln 2.
        val bruit = bruitBins[bruitBins.size / 2] / 0.6931
        var pic = milieu; for (i in (milieu - demi).coerceAtLeast(1)..(milieu + demi).coerceAtMost(n - 2)) if (p[i - 1] + p[i] + p[i + 1] > p[pic - 1] + p[pic] + p[pic + 1]) pic = i
        // The line: the power above the noise within ± width of the peak (the half-power points, at least 3 Hz).
        val larg = maxOf((5.0 / sp.pas).toInt(), 3)
        var s = 0.0; var m1 = 0.0; var m2 = 0.0
        for (i in (pic - larg).coerceAtLeast(0)..(pic + larg).coerceAtMost(n - 1)) { val e = maxOf(p[i] - bruit, 0.0); s += e; m1 += e * i }
        val centre = if (s > 0) m1 / s else pic.toDouble()
        for (i in (pic - larg).coerceAtLeast(0)..(pic + larg).coerceAtMost(n - 1)) { val e = maxOf(p[i] - bruit, 0.0); m2 += e * (i - centre) * (i - centre) }
        // The width: the rms spread of the line (Hz), twice it as a full width at about half power.
        val largeur = if (s > 0) 2.0 * sqrt(m2 / s) * sp.pas else 0.0
        // The line's energy over the noise summed (in units of the noise in one bin) is the tone against the noise in one bin's width
        // (Parseval, window and all); the noise in 2500 Hz is that many times wider.
        val snr = if (s > 0 && bruit > 0) 10 * log10((s / bruit) * sp.pas / 2500.0) else -99.0
        // The peak must stand out of the noise by 6 sigma: the noise of a spectrum is as large as its mean, and falls as 1/sqrt(cycles) when averaged.
        val ok = snr > -40.0 && p[pic] > (1.0 + 6.0 / sqrt(cycles.toDouble())) * bruit
        return Mesure(ok, Math.round(snr * 10) / 10.0, Math.round((centre - milieu) * sp.pas * 100) / 100.0, Math.round(largeur * 10) / 10.0, delai,
            FloatArray(n) { (p[it] / bruit).toFloat() }, enveloppe)
    }

    /**
     * One cycle: [x] from the start of the tone, [tonHz] the tone (as heard: the receiver's audio), [delaiAttenduS] the echo's expected
     * round trip. The delay measured from the envelope of the line.
     */
    fun analyse(x: FloatArray, tonHz: Double, delaiAttenduS: Double): Mesure {
        val sp = spectreFenetre(x, tonHz, delaiAttenduS)
        val m0 = lis(sp)
        // The envelope of the line over the whole cycle: demodulated at the line's frequency, smoothed over 0.1 s.
        val f = tonHz + m0.dfHz
        val pas = RATE / 10
        val nPoints = x.size / (RATE / 20)
        val env = FloatArray(nPoints)
        for (k in 0 until nPoints) {
            val a = k * (RATE / 20); val b = minOf(x.size, a + pas)
            var re = 0.0; var im = 0.0
            for (i in a until b) { val ph = 2 * PI * f * i / RATE; re += x[i] * cos(ph); im += x[i] * sin(ph) }
            env[k] = ((re * re + im * im) / maxOf(1, b - a)).toFloat()
        }
        // The delay: where a 2.3 s rectangle sums the most.
        val larg = (DUREE_TON_S * 20).toInt()
        var meilleur = 0; var ms = -1.0
        for (d in 0..(env.size - larg).coerceAtLeast(0)) { var s = 0.0; for (i in d until minOf(env.size, d + larg)) s += env[i]; if (s > ms) { ms = s; meilleur = d } }
        val delai = meilleur / 20.0
        return m0.copy(delaiS = delai, enveloppe = env)
    }

    /** The sum of the spectra of several cycles: the echo comes out of the noise. */
    class Moyenne(private val demi: Double = 100.0) {
        private var somme: DoubleArray? = null
        private var pas = 0.0
        var cycles = 0; private set
        private var delais = ArrayList<Double>()

        /** Adds the cycle's spectrum, aligned on its own peak (the Doppler left over moves a little from cycle to cycle). */
        @Synchronized fun ajoute(sp: Spectre, delai: Double) {
            val s = somme ?: DoubleArray(sp.dens.size).also { somme = it; pas = sp.pas }
            if (s.size != sp.dens.size) return
            for (i in s.indices) s[i] += sp.dens[i]
            cycles++; delais += delai
        }
        @Synchronized fun efface() { somme = null; cycles = 0; delais = ArrayList() }
        @Synchronized fun mesure(): Mesure? {
            val s = somme ?: return null
            val m = lis(Spectre(pas, DoubleArray(s.size) { s[it] / cycles }), cycles = cycles)
            return m.copy(delaiS = if (delais.isEmpty()) 0.0 else delais.sorted()[delais.size / 2])
        }
    }
}
