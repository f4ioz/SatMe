/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.SourcePcm
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin

/**
 * A squelch on the film's sound: where nothing is modulated (the FM hiss: broadband noise, flat in the voice band, no structure)
 * the sound is lowered; where there is voice, tones (SSTV, FT4/FT8, packet) — energy gathered in harmonics or lines, a spectrum
 * far from flat — it is kept. Per short window: the band's energy against the noise floor of the recording and its spectral
 * flatness (geometric over arithmetic mean of the power, 0 for a pure line, about 0.56 for white noise); a hysteresis (open
 * on a clearly structured window, stay open on a half-structured one), a hang of a quarter of a second and a window of
 * pre-roll so no syllable is clipped; the gain changes over about 30 ms (no click). The existing activity detection is only a hint
 * that loosens the thresholds where it says something is heard.
 */
object SquelchFilmPc {
    const val BANDE_BAS_HZ = 300.0
    const val BANDE_HAUT_HZ = 3400.0
    /** Flatness under which a window is structured (opens), and under which an open one stays open. */
    const val OUVRE = 0.32
    const val TIENT = 0.42
    const val OUVRE_INDICE = 0.38
    const val TIENT_INDICE = 0.48
    const val MAINTIEN_S = 0.25
    const val FONDU_S = 0.03

    fun fenetre(rate: Int) = if (rate >= 32_000) 1024 else 512

    /** In-place radix-2 FFT. */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) { var b = n shr 1; while (j and b != 0) { j = j xor b; b = b shr 1 }; j = j xor b
            if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val c = im[i]; im[i] = im[j]; im[j] = c } }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len; val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci; val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi; re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t
                }
                i += len
            }
            len = len shl 1
        }
    }

    /** One window's features: band energy (dB) and flatness of its spectrum whitened by the recording's own noise template. */
    class Trait(val energieDb: Double, val platitude: Double)

    /** The band's power spectrum of each window (Hann, FFT). */
    fun spectres(pcm: ShortArray, rate: Int): List<DoubleArray> {
        val n = fenetre(rate)
        val hann = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        val k0 = Math.ceil(BANDE_BAS_HZ * n / rate).toInt(); val k1 = Math.floor(BANDE_HAUT_HZ * n / rate).toInt().coerceAtMost(n / 2 - 1)
        val re = DoubleArray(n); val im = DoubleArray(n)
        return (0 until pcm.size / n).map { w ->
            for (i in 0 until n) { re[i] = pcm[w * n + i] * hann[i] / 32768.0; im[i] = 0.0 }
            fft(re, im)
            DoubleArray(k1 - k0 + 1) { j -> val k = k0 + j; re[k] * re[k] + im[k] * im[k] + 1e-14 }
        }
    }

    /**
     * Each window's features. FM hiss is not white: after the demodulator its power climbs with the frequency (about as its square), so
     * its raw flatness looks « structured »; the spectrum is first divided by the recording's own noise template (the median of each
     * bin over all the windows: the hiss is what the recording mostly holds). What is left of hiss is white noise (flatness about 0.56);
     * a voice (harmonics), a tone (SSTV, FT4/FT8), a packet leave peaks far above the template and a flatness much lower.
     */
    fun traits(pcm: ShortArray, rate: Int): List<Trait> {
        val sp = spectres(pcm, rate)
        if (sp.isEmpty()) return emptyList()
        val nb = sp[0].size
        // The noise template. Its first guess is a percentile of each bin (the hiss is what stays low), then the median of the windows found
        // hiss-like, taken again twice. Which percentile depends on how much of the recording is voice, so four are tried and the template kept
        // is the one under which most windows look like plain white noise (flatness 0.45 to 0.70).
        fun plat(m: DoubleArray) = sp.map { p -> var somme = 0.0; var logs = 0.0; for (j in 0 until nb) { val x = p[j] / m[j]; somme += x; logs += ln(x) }; exp(logs / nb) / (somme / nb) }
        fun parBin(idx: List<Int>, q: Double) = DoubleArray(nb) { j -> val v = DoubleArray(idx.size) { sp[idx[it]][j] }; v.sort(); v[(q * (v.size - 1)).toInt()] }
        val tous = sp.indices.toList()
        var modele = parBin(tous, 0.5); var meilleur = -1.0
        for (q in doubleArrayOf(0.15, 0.25, 0.35, 0.5)) {
            var m = parBin(tous, q)
            for (tour in 0 until 3) {
                val bruit = plat(m).withIndex().filter { it.value > 0.45 }.map { it.index }
                if (bruit.size < 10) break
                m = parBin(bruit, 0.5)
            }
            val part = plat(m).count { it in 0.45..0.70 }.toDouble() / sp.size
            if (part > meilleur) { meilleur = part; modele = m }
        }
        return sp.map { p ->
            var somme = 0.0; var logs = 0.0; var brut = 0.0
            for (j in 0 until nb) { val x = p[j] / modele[j]; somme += x; logs += ln(x); brut += p[j] }
            Trait(10 * log10(brut / nb + 1e-14), exp(logs / nb) / (somme / nb))
        }
    }

    /**
     * Which windows are modulated ([hint]: per window, something heard there by the other detectors — loosens the thresholds).
     * Only the structure counts, not the level: with FM the hiss falls when a carrier is there, so a voice can be quieter than the hiss.
     */
    fun ouvert(t: List<Trait>, rate: Int, hint: (Int) -> Boolean = { false }): BooleanArray {
        if (t.isEmpty()) return BooleanArray(0)
        val n = fenetre(rate)
        val maintien = Math.ceil(MAINTIEN_S * rate / n).toInt()
        val sortie = BooleanArray(t.size)
        var ouvert = false; var reste = 0
        for (i in t.indices) {
            val h = hint(i)
            // Opening wants two structured windows in a row: a lone one is the hiss's chance (a hiss window is below 0.32 about once in thirty).
            val ouvre = t[i].platitude < (if (h) OUVRE_INDICE else OUVRE) && (i + 1 >= t.size || t[i + 1].platitude < (if (hint(i + 1)) OUVRE_INDICE else OUVRE) + 0.08)
            val tient = t[i].platitude < (if (h) TIENT_INDICE else TIENT)
            if (ouvre || (ouvert && tient)) { ouvert = true; reste = maintien } else if (ouvert) { reste--; if (reste <= 0) ouvert = false }
            sortie[i] = ouvert
        }
        // A window of pre-roll: the beginning of a syllable is not cut.
        val brut = sortie.copyOf()
        for (i in 1 until t.size) if (brut[i] && !brut[i - 1]) sortie[i - 1] = true
        return sortie
    }

    /** Which windows of [pcm] are modulated: the whole recording read once, its noise template its own ([hint] loosens the thresholds). */
    fun masque(pcm: ShortArray, rate: Int, hint: (Int) -> Boolean = { false }): BooleanArray = ouvert(traits(pcm, rate), rate, hint)

    /**
     * [src] (samples [debut] on, of the recording [masque] was made of) with the unmodulated windows lowered by [quantite], the gain eased over
     * [FONDU_S]; done on the recording at its own speed, before any speeding up (the hiss's colour changes when it is sped up).
     */
    fun applique(src: ShortArray, debut: Long, masque: BooleanArray, rate: Int, quantite: Float): ShortArray {
        val q = quantite.coerceIn(0f, 1f)
        if (q <= 0f || src.isEmpty()) return src
        val n = fenetre(rate)
        val a = exp(-1.0 / (FONDU_S * rate / 3)).toFloat()
        fun cible(i: Int): Float { val w = ((debut + i) / n).toInt(); return if (w < masque.size && !masque[w]) 1f - q else 1f }
        var g = cible(0)
        return ShortArray(src.size) { i -> val c = cible(i); g = c + (g - c) * a; (src[i] * g).toInt().coerceIn(-32768, 32767).toShort() }
    }

    /** [pcm] with the unmodulated windows lowered by [quantite] (1: silence), the gain eased over [FONDU_S]. */
    fun attenue(pcm: ShortArray, rate: Int, quantite: Float, hint: (Int) -> Boolean = { false }): ShortArray {
        val q = quantite.coerceIn(0f, 1f)
        if (q <= 0f || pcm.isEmpty()) return pcm
        val n = fenetre(rate)
        val o = ouvert(traits(pcm, rate), rate, hint)
        val a = exp(-1.0 / (FONDU_S * rate / 3)).toFloat()
        var g = 1f
        return ShortArray(pcm.size) { i ->
            val w = i / n
            val cible = if (w < o.size && !o[w]) 1f - q else 1f
            g = cible + (g - cible) * a
            (pcm[i] * g).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    /** [src] (the film's sound, all read) squelched; [garde]: per frame of 1/[fps] s, the other detectors' « something is heard » (the hint). */
    fun source(src: SourcePcm, rate: Int, garde: BooleanArray, fps: Int, quantite: Float): SourcePcm {
        if (quantite <= 0f) return src
        val tout = java.io.ByteArrayOutputStream(); val buf = ShortArray(16384); val ob = ByteArray(buf.size * 2)
        var total = 0
        while (true) { val k = src.lis(buf); if (k <= 0) break; for (i in 0 until k) { ob[2 * i] = buf[i].toByte(); ob[2 * i + 1] = (buf[i].toInt() shr 8).toByte() }; tout.write(ob, 0, 2 * k); total += k }
        val b = tout.toByteArray()
        val pcm = ShortArray(total) { i -> ((b[2 * i].toInt() and 0xFF) or (b[2 * i + 1].toInt() shl 8)).toShort() }
        val n = fenetre(rate)
        val r = attenue(pcm, rate, quantite) { w -> val fr = (w.toLong() * n * fps / rate).toInt(); fr < garde.size && garde[fr] }
        var pos = 0
        return SourcePcm { out -> val k = minOf(out.size, r.size - pos); if (k > 0) System.arraycopy(r, pos, out, 0, k); pos += maxOf(k, 0); maxOf(k, 0) }
    }
}
