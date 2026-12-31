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
import kotlin.math.sqrt

/**
 * The return check of an SSTV transmission through QO-100: the picture sent against the one decoded from the downlink
 * meanwhile. How alike they are (a mark 0–100), how far the received one slid (pixels, sideways and down: a slant or a
 * late start), and its colour cast (the mean difference, red, green, blue). Pure: two arrays of RGB pixels.
 */
object RetourSstv {

    data class Ecart(
        /** 0–100: 100 the same picture. */
        val note: Int,
        /** The received picture slid by this much (pixels of the picture sent). */
        val decalageX: Int,
        val decalageY: Int,
        /** Received minus sent, mean of each channel (−255…255). */
        val dr: Int,
        val dg: Int,
        val db: Int,
    ) {
        /** The colour cast's size (0–441). */
        val couleur: Int get() = sqrt((dr * dr + dg * dg + db * db).toDouble()).roundToInt()
    }

    private const val GW = 80
    private const val GH = 64
    /** Searched: up to an eighth of the picture each way. */
    private const val PAS_MAX = 10

    /** [px] ([w]×[h]) as a [GW]×[GH] grid of the mean of each channel. */
    private fun grille(px: IntArray, w: Int, h: Int): Array<DoubleArray> {
        val r = DoubleArray(GW * GH); val g = DoubleArray(GW * GH); val b = DoubleArray(GW * GH); val n = IntArray(GW * GH)
        for (y in 0 until h) {
            val gy = y * GH / h
            for (x in 0 until w) {
                val k = gy * GW + x * GW / w
                val p = px[y * w + x]
                r[k] += (p shr 16 and 0xFF).toDouble(); g[k] += (p shr 8 and 0xFF).toDouble(); b[k] += (p and 0xFF).toDouble(); n[k]++
            }
        }
        for (k in 0 until GW * GH) if (n[k] > 0) { r[k] /= n[k]; g[k] /= n[k]; b[k] /= n[k] }
        return arrayOf(r, g, b)
    }

    private fun luma(c: Array<DoubleArray>) = DoubleArray(GW * GH) { 0.299 * c[0][it] + 0.587 * c[1][it] + 0.114 * c[2][it] }

    /** Mean absolute difference of luminance, [b] moved by ([dx], [dy]) cells, over the cells both cover. */
    private fun ecart(a: DoubleArray, b: DoubleArray, dx: Int, dy: Int): Double {
        var s = 0.0; var n = 0
        for (y in 0 until GH) {
            val yb = y + dy; if (yb !in 0 until GH) continue
            for (x in 0 until GW) {
                val xb = x + dx; if (xb !in 0 until GW) continue
                s += abs(a[y * GW + x] - b[yb * GW + xb]); n++
            }
        }
        return if (n < GW * GH / 2) Double.MAX_VALUE else s / n
    }

    /** The picture sent ([env], [w]×[h]) against the one received ([rec], [rw]×[rh], any size: brought to the same frame). */
    fun compare(env: IntArray, w: Int, h: Int, rec: IntArray, rw: Int, rh: Int): Ecart {
        require(env.size == w * h && rec.size == rw * rh)
        val ce = grille(env, w, h); val cr = grille(rec, rw, rh)
        val le = luma(ce); val lr = luma(cr)
        var meilleur = Double.MAX_VALUE; var bx = 0; var by = 0
        for (dy in -PAS_MAX..PAS_MAX) for (dx in -PAS_MAX..PAS_MAX) {
            val e = ecart(le, lr, dx, dy)
            // The smaller move wins a tie: a flat picture does not slide.
            if (e < meilleur - 1e-9 || (abs(e - meilleur) <= 1e-9 && abs(dx) + abs(dy) < abs(bx) + abs(by))) { meilleur = e; bx = dx; by = dy }
        }
        fun moyenne(c: DoubleArray) = c.average()
        val dr = (moyenne(cr[0]) - moyenne(ce[0])).roundToInt()
        val dg = (moyenne(cr[1]) - moyenne(ce[1])).roundToInt()
        val db = (moyenne(cr[2]) - moyenne(ce[2])).roundToInt()
        val note = (100.0 * (1.0 - meilleur / 96.0)).roundToInt().coerceIn(0, 100)
        return Ecart(note, (bx * w.toDouble() / GW).roundToInt(), (by * h.toDouble() / GH).roundToInt(), dr, dg, db)
    }
}
