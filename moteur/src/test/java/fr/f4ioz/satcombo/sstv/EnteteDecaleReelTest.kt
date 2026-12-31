/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * QO-100, 27/12/2026 16:26–16:33 (D1): OM4ATC's pictures heard on a channel left on PA5DJ's frequency, their tones
 * 103 to 170 Hz low; its next headers were missed. Their own sound (header included) decoded again with the tones moved
 * to 200 and 240 Hz low, 200 Hz high: the live decoder reads every header and the whole picture now — the old
 * 1000–2500 Hz band lost them below −200 Hz. Read only; skipped without the station's recordings.
 */
class EnteteDecaleReelTest {

    private val dossier = File(System.getProperty("user.home"), ".satme/sstv")
    private val noms = listOf("162818Z_MartinM1", "163245Z_MartinM1")

    @Test fun `headers of OM4ATC read with the tones moved`() {
        val fichiers = noms.map { File(dossier, "SatMe_SSTV_QO-100_20261227_$it.wav") }.filter { it.isFile }
        assumeTrue(fichiers.isNotEmpty())
        val avant = HashMap<String, Boolean>()
        for (f in fichiers) {
            val (pcm, rate) = AfcBanc.litWav(f) ?: continue
            val nom = f.name.substringAfter("20261227_").substringBefore("_")
            // The station's own offset in this sound (Hz), and how much further down it is moved so it sits 200 or 240 Hz low, or 200 Hz high.
            val propre = if (nom == "162818Z") -170.0 else -103.0
            val (re, im) = DecalageSon.analytique(pcm)
            for (total in listOf(-200.0, -240.0, +200.0)) {
                val d = total - propre
                for (bande in listOf<Triple<Double, Double, Int>?>(Triple(BandePasseSstv.BAS, BandePasseSstv.HAUT, BandePasseSstv.ORDRE), null)) {
                    val r = decode(re, im, pcm.size, rate, d, false, bande)
                    println("En-tête décalé [%s] %+4.0f Hz (bande %s) : en-tête %s, %d lignes, correction %+.0f Hz".format(
                        nom, total, bande?.let { "${it.first.toInt()}-${it.second.toInt()}" } ?: "en direct", if (r.vis) "lu" else "RATÉ", r.lignes, r.correction))
                    if (bande == null) {
                        // Live, now: the header read, the picture whole, its tuning error found.
                        assertTrue("$nom à $total Hz : en-tête", r.vis)
                        assertEquals("$nom à $total Hz : lignes", 256, r.lignes)
                        assertEquals("$nom à $total Hz : correction", total, r.correction.toDouble(), 30.0)
                    } else avant["$nom $total"] = r.vis && r.lignes == 256
                }
            }
        }
        // The old band lost at least one of them (what happened on 27/12).
        println("avec l'ancienne bande 1000–2500 : $avant")
        assertTrue(avant.values.any { !it })
    }

    class R(val vis: Boolean, val lignes: Int, val correction: Float, val cadran: Long)

    /**
     * The sound (analytic [re], [im]) with its tones moved by [d] Hz, decoded as a channel does — its automatic tuning
     * on ([afc]), moving the channel's dial, the sound following at once (coupled).
     */
    private fun decode(re: DoubleArray, im: DoubleArray, n0: Int, rate: Int, d: Double, afc: Boolean, bande: Triple<Double, Double, Int>? = null): R {
        var vis = false; var lignes = 0
        val dec = SstvDecoder(rate, object : SstvDecoder.Listener {
            override fun onVis(mode: SstvMode) { vis = true }
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) { lignes = maxOf(lignes, linesDone) }
        })
        dec.continuous = true
        dec.bandeEssai = bande
        val a = SstvAfc(rate)
        var pos = 0L
        val cible = object : CibleAfc {
            override fun sens() = 1
            override val couplee = true
            override fun position() = pos
            override fun deplace(hz: Int) { pos += hz }
        }
        var i = 0; var c = 0f; var ph = 0.0
        val bloc = ShortArray(1024)
        while (i < n0) {
            val n = minOf(1024, n0 - i)
            // The dial up by pos: the tones down by as much (USB).
            val w = 2 * Math.PI * (d - pos) / rate
            for (k in 0 until n) {
                bloc[k] = (re[i + k] * Math.cos(ph) - im[i + k] * Math.sin(ph)).coerceIn(-32767.0, 32767.0).toInt().toShort()
                ph += w; if (ph > Math.PI) ph -= 2 * Math.PI; if (ph < -Math.PI) ph += 2 * Math.PI
            }
            if (afc) a.nourrit(dec, bloc, n, cible) else dec.feed(bloc, n)
            if (dec.decoding) c = dec.correctionHz
            i += n
        }
        dec.finish()
        return R(vis, lignes, c, pos)
    }
}

/** Tones of a real sound moved by a few Hz (the analytic signal turned): a station heard off tune, for the tests. */
object DecalageSon {
    fun decale(pcm: ShortArray, rate: Int, hz: Double): ShortArray {
        val (re, im) = analytique(pcm)
        val w = 2 * Math.PI * hz / rate
        return ShortArray(pcm.size) { i ->
            val c = Math.cos(w * i); val s = Math.sin(w * i)
            (re[i] * c - im[i] * s).coerceIn(-32767.0, 32767.0).toInt().toShort()
        }
    }

    /** The analytic signal of [pcm] (its real part the sound itself). */
    fun analytique(pcm: ShortArray): Pair<DoubleArray, DoubleArray> {
        var n = 1; while (n < pcm.size) n = n shl 1
        val re = DoubleArray(n); val im = DoubleArray(n)
        for (i in pcm.indices) re[i] = pcm[i].toDouble()
        fft(re, im, false)
        // Analytic: negative frequencies off, positive ones doubled.
        for (k in 1 until n / 2) { re[k] *= 2.0; im[k] *= 2.0 }
        for (k in n / 2 + 1 until n) { re[k] = 0.0; im[k] = 0.0 }
        fft(re, im, true)
        return re to im
    }

    private fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val a = 2 * Math.PI / len * (if (inverse) 1 else -1)
            val wr = Math.cos(a); val wi = Math.sin(a)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
    }
}
