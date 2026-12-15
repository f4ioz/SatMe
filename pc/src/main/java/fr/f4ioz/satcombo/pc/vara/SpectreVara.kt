/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

/**
 * The waterfall of the VARA SAT page: the spectrum, 0 to [HAUT] Hz, of the sound SatMe gives the modem (what the QO-100
 * receiver demodulates). The last samples are kept; a line is computed when the page asks (a few times a second), never
 * otherwise. Reading only.
 */
class SpectreVara {
    private var tampon = FloatArray(0)
    private var pos = 0
    private var plein = false
    @Volatile private var debit = 0
    @Volatile private var dernierMs = 0L

    /** The receiver's sound, as the modem gets it. */
    @Synchronized fun recoit(x: ShortArray, n: Int, rate: Int) {
        if (rate <= 0 || n <= 0) return
        if (rate != debit) { debit = rate; var t = 256; while (t < rate / 12) t *= 2; tampon = FloatArray(t); pos = 0; plein = false }
        for (i in 0 until n) { tampon[pos] = x[i] / 32768f; pos++; if (pos == tampon.size) { pos = 0; plein = true } }
        dernierMs = System.currentTimeMillis()
    }

    /** One line: [BANDES] levels in dB, from 0 to [HAUT] Hz. [simule]: the made-up modem, no sound: a noise floor, and a VARA-like block when [occupe]. */
    fun json(simule: Boolean, occupe: Boolean): JSONObject {
        val niveaux = synchronized(this) { if (plein && System.currentTimeMillis() - dernierMs < 3_000) calcule() else null }
            ?: if (simule) invente(occupe) else return JSONObject().put("ok", true).put("bins", JSONArray()).put("hautHz", HAUT)
        return JSONObject().put("ok", true).put("hautHz", HAUT).put("simule", simule && !plein)
            .put("bins", JSONArray(niveaux.map { Math.round(it * 10) / 10.0 }))
    }

    private fun calcule(): DoubleArray {
        val n = tampon.size
        val re = DoubleArray(n); val im = DoubleArray(n)
        for (i in 0 until n) re[i] = tampon[(pos + i) % n] * (0.5 - 0.5 * cos(2 * PI * i / (n - 1)))
        fft(re, im)
        val hzParCase = debit.toDouble() / n
        return DoubleArray(BANDES) { b ->
            val de = (b * HAUT / BANDES / hzParCase).toInt(); val a = maxOf(de + 1, ((b + 1) * HAUT / BANDES / hzParCase).toInt())
            var p = 0.0; for (k in de until minOf(a, n / 2)) p = maxOf(p, re[k] * re[k] + im[k] * im[k])
            10 * log10(p + 1e-12)
        }
    }

    private var graine = 12345L
    private fun bruit(): Double { graine = (graine * 1103515245L + 12345L) and 0x7fffffffL; return graine / 2147483647.0 }
    private fun invente(occupe: Boolean) = DoubleArray(BANDES) { b ->
        val hz = (b + 0.5) * HAUT / BANDES
        -62 + 6 * bruit() + if (occupe && hz in 600.0..2_000.0) 22 + 3 * bruit() else 0.0
    }

    companion object {
        const val BANDES = 200
        const val HAUT = 3_000

        /** In place, radix 2 ([re].size a power of two). */
        fun fft(re: DoubleArray, im: DoubleArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit
                if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
            var len = 2
            while (len <= n) {
                val ang = -2 * PI / len; val wr = cos(ang); val wi = sin(ang)
                var i = 0
                while (i < n) {
                    var cr = 1.0; var ci = 0.0
                    for (k in 0 until len / 2) {
                        val a = i + k; val b = a + len / 2
                        val tr = re[b] * cr - im[b] * ci; val ti = re[b] * ci + im[b] * cr
                        re[b] = re[a] - tr; im[b] = im[a] - ti; re[a] += tr; im[a] += ti
                        val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                    }
                    i += len
                }
                len = len shl 1
            }
        }
    }
}
