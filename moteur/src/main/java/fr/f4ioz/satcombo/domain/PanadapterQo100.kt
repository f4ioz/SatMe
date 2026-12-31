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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The QO-100 analyser's arithmetic (spectrum over the waterfall, the
 * narrow-band transponder): the fine FFT whose size follows the zoom, the
 * noise floor, the beacons' offsets, the compact line sent to the page.
 * Pure: the receiver's thread ([fr.f4ioz.satcombo.pc] side) feeds it.
 */
object PanadapterQo100 {

    const val FFT_MIN = 8_192
    const val FFT_MAX = 65_536
    /** A column the receiver does not cover, in the compact line. */
    const val OCTET_HORS = 255
    /** The compact line's step, dB per unit. */
    const val PAS_DB = 0.5f
    /** Where the floor sits in the compact line: so many dB above its zero. */
    const val MARGE_SOUS_PLANCHER_DB = 20f

    /**
     * The FFT size for a view [etendueHz] wide drawn on [colonnes] columns at
     * [cadenceHz] samples a second: at least a bin per column, 8k to 64k.
     */
    fun tailleFft(etendueHz: Double, colonnes: Int, cadenceHz: Double): Int {
        if (etendueHz <= 0.0) return FFT_MAX
        val voulu = cadenceHz * colonnes.coerceAtLeast(1) / etendueHz
        var n = FFT_MIN
        while (n < voulu && n < FFT_MAX) n = n shl 1
        return n
    }

    /** The four-term Blackman-Harris window (sidelobes near −92 dB): a weak station beside a strong one stays visible. */
    fun blackmanHarris(n: Int): DoubleArray = DoubleArray(n) { k ->
        val x = 2.0 * PI * k / (n - 1)
        0.35875 - 0.48829 * cos(x) + 0.14128 * cos(2 * x) - 0.01168 * cos(3 * x)
    }

    /**
     * A spectrum of [taille] bins, averaged over overlapping segments
     * (half-overlap): dBFS per bin from −fs/2 to +fs/2 (index 0 the lowest,
     * the middle the receiver's centre), a full-scale tone at 0 dB.
     */
    class Spectre(val taille: Int) {
        init { require(taille >= 16 && taille and (taille - 1) == 0) { "taille non puissance de deux : $taille" } }
        private val fen = blackmanHarris(taille)
        private val gain2 = fen.sum().let { it * it }
        private val re = DoubleArray(taille)
        private val im = DoubleArray(taille)
        private val acc = DoubleArray(taille)
        val db = FloatArray(taille)

        /**
         * The last samples of [i]/[q] (a ring of [anneau] values, the newest
         * just before [fin], [dispo] of them usable), on up to [segmentsMax]
         * segments. False when there are fewer than [taille] samples.
         */
        fun calcule(i: FloatArray, q: FloatArray, fin: Int, dispo: Int, segmentsMax: Int, anneau: Int = i.size): Boolean {
            if (dispo < taille) return false
            val pas = taille / 2
            val segs = (1 + (dispo - taille) / pas).coerceIn(1, segmentsMax.coerceAtLeast(1))
            acc.fill(0.0)
            for (s in 0 until segs) {
                // Segment s ends s half-sizes before the newest sample.
                val debut = fin - taille - s * pas
                for (k in 0 until taille) {
                    val j = Math.floorMod(debut + k, anneau)
                    re[k] = i[j] * fen[k]; im[k] = q[j] * fen[k]
                }
                Fft.transform(re, im)
                for (k in 0 until taille) acc[k] += re[k] * re[k] + im[k] * im[k]
            }
            val demi = taille / 2
            val norme = 1.0 / (segs * gain2)
            for (k in 0 until taille) {
                val src = if (k < demi) k + demi else k - demi
                val p = acc[src] * norme
                db[k] = if (p <= 1e-20) -200f else (10.0 * log10(p)).toFloat()
            }
            return true
        }
    }

    /** Under this width the view is computed in baseband ([ZoomBande]): finer bins than the whole band's FFT gives. */
    const val ZOOM_SOUS_HZ = 25_000.0

    /**
     * The decimation for a view [etendueHz] wide: the largest power of two
     * leaving at least twice the view's width (4 to 256); 1 for a wide view.
     */
    fun facteurZoom(etendueHz: Double, cadenceHz: Double): Int {
        if (etendueHz >= ZOOM_SOUS_HZ || etendueHz <= 0.0) return 1
        var d = 1
        while (d < 256 && cadenceHz / (d * 2) >= 2 * etendueHz) d = d shl 1
        return if (d < 4) 1 else d
    }

    /**
     * A narrow view in baseband: the samples shifted so that the view's
     * centre is at 0 Hz, low-passed (Blackman windowed sinc, 0.3 of the new
     * rate) and kept one in [facteur], then a [taille]-point FFT
     * (Blackman-Harris). dBFS per bin from −fs/(2·facteur) to +fs/(2·facteur).
     */
    class ZoomBande(val taille: Int, val facteur: Int) {
        init { require(taille >= 16 && taille and (taille - 1) == 0 && facteur >= 2) }
        val longueur = 12 * facteur + 1
        /** The samples one line takes. */
        val besoin = taille * facteur + longueur
        private val h = FloatArray(longueur).also { h ->
            val fc = 0.3 / facteur
            val m = (longueur - 1) / 2.0
            var s = 0.0
            val d = DoubleArray(longueur) { k ->
                val x = k - m
                val sinc = if (x == 0.0) 2 * fc else sin(2 * PI * fc * x) / (PI * x)
                val w = 0.42 - 0.5 * cos(2 * PI * k / (longueur - 1)) + 0.08 * cos(4 * PI * k / (longueur - 1))
                (sinc * w).also { s += it }
            }
            for (k in 0 until longueur) h[k] = (d[k] / s).toFloat()
        }
        private val fen = blackmanHarris(taille)
        private val gain2 = fen.sum().let { it * it }
        private val mi = FloatArray(besoin)
        private val mq = FloatArray(besoin)
        private val re = DoubleArray(taille)
        private val im = DoubleArray(taille)
        val db = FloatArray(taille)

        /**
         * The newest [besoin] samples of [i]/[q] (the newest just before
         * [dispo]), the view's centre [decalageHz] from the receiver's centre
         * (in the stream's own sense), at [cadenceHz]. False when too few.
         */
        fun calcule(i: FloatArray, q: FloatArray, dispo: Int, decalageHz: Double, cadenceHz: Double): Boolean {
            val m = besoin
            if (dispo < m) return false
            val s0 = dispo - m
            val w = -2 * PI * decalageHz / cadenceHz
            val c = cos(w); val s = sin(w)
            var cr = 1.0; var ci = 0.0
            for (k in 0 until m) {
                val x = i[s0 + k]; val y = q[s0 + k]
                mi[k] = (x * cr - y * ci).toFloat(); mq[k] = (x * ci + y * cr).toFloat()
                val nr = cr * c - ci * s; ci = cr * s + ci * c; cr = nr
                if (k and 1023 == 1023) { val g = 1.0 / sqrt(cr * cr + ci * ci); cr *= g; ci *= g }
            }
            for (k in 0 until taille) {
                val b = k * facteur
                var ar = 0f; var ai = 0f
                for (j in 0 until longueur) { val hj = h[j]; ar += mi[b + j] * hj; ai += mq[b + j] * hj }
                re[k] = ar * fen[k]; im[k] = ai * fen[k]
            }
            Fft.transform(re, im)
            val demi = taille / 2
            for (k in 0 until taille) {
                val src = if (k < demi) k + demi else k - demi
                val p = (re[src] * re[src] + im[src] * im[src]) / gain2
                db[k] = if (p <= 1e-20) -200f else (10.0 * log10(p)).toFloat()
            }
            return true
        }
    }

    /** The zoom's FFT size: the finest the ring of [anneau] samples allows, 512 to 8192. */
    fun tailleZoom(facteur: Int, anneau: Int): Int {
        var n = 8192
        while (n > 512 && n * facteur + 12 * facteur + 1 > anneau) n = n shr 1
        return n
    }

    /**
     * The noise floor of [db] between [de] and [a] (exclusive): the 30th
     * percentile, read on a 0.25 dB histogram. Stations take a small share of
     * the transponder: they hardly move it.
     */
    fun plancher(db: FloatArray, de: Int = 0, a: Int = db.size): Float {
        val d = de.coerceIn(0, db.size); val f = a.coerceIn(d, db.size)
        if (f - d < 8) return Float.NaN
        val bas = -220f; val pas = 0.25f; val n = 1000
        val h = IntArray(n)
        for (k in d until f) h[((db[k] - bas) / pas).toInt().coerceIn(0, n - 1)]++
        val cible = (f - d) * 0.3
        var cumul = 0
        for (k in 0 until n) { cumul += h[k]; if (cumul >= cible) return bas + (k + 0.5f) * pas }
        return bas + n * pas
    }

    /** The bins of a spectrum ([taille], centred on [centreHz], [etendueSignee] Hz wide, negative when turned over) between two sky frequencies. */
    fun cases(taille: Int, centreHz: Double, etendueSignee: Double, basHz: Double, hautHz: Double): IntRange {
        val hz = etendueSignee / taille
        val a = taille / 2.0 + (basHz - centreHz) / hz
        val b = taille / 2.0 + (hautHz - centreHz) / hz
        return minOf(a, b).toInt().coerceIn(0, taille)..maxOf(a, b).toInt().coerceIn(0, taille)
    }

    /**
     * A beacon's measured offset from [repereHz] (Hz, the peak refined
     * between bins), searched within [demiFenetreHz]; null when nothing there
     * stands [seuilDb] above [plancherDb].
     */
    fun ecartBalise(db: FloatArray, centreHz: Double, etendueSignee: Double, repereHz: Long, demiFenetreHz: Double,
                    plancherDb: Float, seuilDb: Float = 10f): Double? {
        val n = db.size
        val hz = etendueSignee / n
        val r = cases(n, centreHz, etendueSignee, repereHz - demiFenetreHz, repereHz + demiFenetreHz)
        if (r.last - r.first < 3) return null
        var m = r.first.coerceAtMost(n - 1)
        for (k in r.first until r.last.coerceAtMost(n)) if (db[k] > db[m]) m = k
        if (db[m] < plancherDb + seuilDb) return null
        // The highest point on the window's edge: the slope of something beside it, not the beacon.
        if (m <= r.first || m >= r.last.coerceAtMost(n) - 1) return null
        // Parabola through the peak and its neighbours.
        val d = if (m in 1 until n - 1) {
            val a = db[m - 1].toDouble(); val b = db[m].toDouble(); val c = db[m + 1].toDouble()
            val den = a - 2 * b + c
            if (abs(den) < 1e-9) 0.0 else (0.5 * (a - c) / den).coerceIn(-0.5, 0.5)
        } else 0.0
        val f = centreHz + (m + d - n / 2.0) * hz
        return f - repereHz
    }

    /** dB columns ([PanoramaQo100.HORS] where not covered) in the compact line's bytes: [baseDb] + byte × [PAS_DB]. */
    fun quantifie(colonnes: FloatArray, baseDb: Float): ByteArray = ByteArray(colonnes.size) { k ->
        val v = colonnes[k]
        if (v == PanoramaQo100.HORS || v.isNaN()) OCTET_HORS.toByte()
        else ((v - baseDb) / PAS_DB).roundToInt().coerceIn(0, OCTET_HORS - 1).toByte()
    }

    /** The byte's dB back (null: not covered); the page does the same. */
    fun dbDe(octet: Byte, baseDb: Float): Float? = (octet.toInt() and 0xFF).let { if (it == OCTET_HORS) null else baseDb + it * PAS_DB }

    /** Size of the compact line's header. */
    const val ENTETE = 40

    /**
     * The compact line, little-endian: « QA », version 1, flags (bit 0: the
     * receiver's view turned over), the line's number (u32), its low and high
     * sky Hz (f64 each), the zero's dB, the step, the floor (f32 each), the
     * column count and the FFT size (u16 each, the size over 8), then a byte a
     * column.
     */
    fun ligne(numero: Long, basHz: Double, hautHz: Double, plancherDb: Float, fft: Int, colonnes: FloatArray, inverse: Boolean = false): ByteArray {
        val base = plancherDb - MARGE_SOUS_PLANCHER_DB
        val o = quantifie(colonnes, base)
        val b = ByteBuffer.allocate(ENTETE + o.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put('Q'.code.toByte()).put('A'.code.toByte()).put(1.toByte()).put((if (inverse) 1 else 0).toByte())
        b.putInt((numero and 0xFFFFFFFFL).toInt())
        b.putDouble(basHz).putDouble(hautHz)
        b.putFloat(base).putFloat(PAS_DB).putFloat(plancherDb)
        b.putShort(o.size.toShort()).putShort((fft / 8).toShort())
        b.put(ByteArray(ENTETE - b.position()))
        b.put(o)
        return b.array()
    }

    /** The view asked, kept within QO-100's ruler and 5 kHz to the whole of it. */
    fun fenetre(basHz: Double, hautHz: Double): Pair<Double, Double> {
        val b0 = Qo100.REGLETTE_BAS_HZ.toDouble(); val t0 = Qo100.REGLETTE_HAUT_HZ.toDouble()
        val span = (hautHz - basHz).coerceIn(ETENDUE_MIN_HZ, t0 - b0)
        val b = basHz.coerceIn(b0, t0 - span)
        return b to b + span
    }

    const val ETENDUE_MIN_HZ = 5_000.0
}
