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

/**
 * The colour fringe of a picture, for the tests: how far, in pixels, the red
 * and the blue sit sideways from the green. A transmitter whose clock runs
 * fast squeezes each line, and a decoder that cuts the line at the nominal
 * timing reads its channels at the wrong places: the edges of each colour
 * no longer coincide and text comes out doubled in colours.
 *
 * Measured on the horizontal gradients of each channel, correlated over the
 * whole picture (every row, shifts of ±[MAX] px), the peak refined to a
 * fraction of a pixel. Sign: positive when the channel sits right of green.
 */
object HorlogeSstvMesure {

    private const val MAX = 12

    /** (red − green, blue − green) shifts, px. */
    fun decalageCanaux(px: IntArray, w: Int, lignes: Int): Pair<Double, Double> {
        val h = lignes.coerceAtMost(px.size / w)
        fun grad(sh: Int) = Array(h) { y -> DoubleArray(w - 1) { x -> (((px[y * w + x + 1] shr sh) and 255) - ((px[y * w + x] shr sh) and 255)).toDouble() } }
        val r = grad(16); val g = grad(8); val b = grad(0)
        return decalage(g, r, w - 1) to decalage(g, b, w - 1)
    }

    /**
     * How torn the picture is: the mean sideways shift between each row and
     * the next (luma gradients correlated, ±[MAX] px), px. A picture placed
     * line by line on the right period reads a few tenths; one whose lines
     * jump with each relock several pixels.
     */
    fun dechirure(px: IntArray, w: Int, lignes: Int): Double {
        val h = lignes.coerceAtMost(px.size / w)
        fun l(p: Int) = 0.299 * ((p shr 16) and 255) + 0.587 * ((p shr 8) and 255) + 0.114 * (p and 255)
        val g = Array(h) { y -> DoubleArray(w - 1) { x -> l(px[y * w + x + 1]) - l(px[y * w + x]) } }
        var s = 0.0; var n = 0
        for (y in 0 until h - 1) {
            var e = 0.0
            for (x in g[y].indices) e += g[y][x] * g[y][x]
            if (e < 1e4) continue                  // a flat row says nothing
            s += abs(decalage(arrayOf(g[y]), arrayOf(g[y + 1]), w - 1)); n++
        }
        return if (n == 0) 0.0 else s / n
    }

    /** Where [c] best matches [ref] shifted, px (sub-pixel). */
    private fun decalage(ref: Array<DoubleArray>, c: Array<DoubleArray>, n: Int): Double {
        val corr = DoubleArray(2 * MAX + 1)
        for (s in -MAX..MAX) {
            var acc = 0.0
            for (y in ref.indices) {
                val a = ref[y]; val b = c[y]
                for (x in MAX until n - MAX) acc += a[x] * b[x + s]
            }
            corr[s + MAX] = acc
        }
        var k = 0
        for (i in corr.indices) if (corr[i] > corr[k]) k = i
        if (k == 0 || k == corr.size - 1) return (k - MAX).toDouble()
        val y0 = corr[k - 1]; val y1 = corr[k]; val y2 = corr[k + 1]
        val den = y0 - 2 * y1 + y2
        val d = if (abs(den) < 1e-12) 0.0 else 0.5 * (y0 - y2) / den
        return k - MAX + d
    }

    /**
     * Where, in row [y] of a picture whose left part is one colour and right
     * part another, channel [sh] (16 red, 8 green, 0 blue) crosses half-way,
     * px (sub-pixel); NaN when it does not.
     */
    fun bord(px: IntArray, w: Int, y: Int, sh: Int, x0: Int, x1: Int): Double {
        fun v(x: Int) = ((px[y * w + x] shr sh) and 255).toDouble()
        val a = v(x0); val b = v(x1)
        if (abs(b - a) < 60) return Double.NaN
        val mi = (a + b) / 2
        for (x in x0 until x1) {
            val p = v(x); val q = v(x + 1)
            if ((p - mi) * (q - mi) <= 0 && p != q) return x + (mi - p) / (q - p) + 0.5
        }
        return Double.NaN
    }
}
