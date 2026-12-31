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
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The text written in a picture, read by two small networks (PP-OCRv6,
 * PaddlePaddle, Apache-2.0): one finds the lines, the other reads each.
 * Here everything around them — the picture made ready, the lines cut out
 * and set straight, the signs taken from the second one's output; the
 * networks themselves are run by [Reseaux].
 *
 * A picture is looked at twice ([VUES]): slightly blurred and enlarged to
 * 640 pixels, then to 1280 (the smallest writings). Measured on 142 real
 * QO-100 pictures read by eye, the sender's callsign: 99 with the first
 * look, 105 with both; tesseract read 16 to 25 of them.
 */
class LecteurTexte(private val reseaux: Reseaux) {

    /** The two networks: planar pictures in (−1…1, blue first), 1×3×h×w. */
    interface Reseaux {
        /** How much each pixel belongs to a line of text (0…1), w×h. */
        fun trouve(bgr: FloatArray, w: Int, h: Int): FloatArray
        /** For each step along a line [HAUTEUR] pixels high, the likelihood of each sign ([signes], 0 being none). */
        fun lit(bgr: FloatArray, w: Int): FloatArray
        /** The signs of [lit]'s output, from its rank 1 (the rare ones at its end may be missing). */
        val signes: List<String>
        /** How many likelihoods [lit] gives at each step: none, the signs, the space. */
        val classes: Int
    }

    /** One line read: its [texte], how sure (0…1), its box in the picture's own pixels, in which look ([vue]). */
    data class Ligne(val texte: String, val score: Float, val x0: Int, val y0: Int, val x1: Int, val y1: Int, val vue: Int = 0) {
        val h get() = y1 - y0
    }

    private class Plan(val w: Int, val h: Int, val c: Array<FloatArray>)

    /** A line found: its centre, its half sizes, its slant. */
    private class Boite(val cx: Double, val cy: Double, val a: Double, val b: Double, val angle: Double)

    /** The signs read: Latin only (its thousands of others are only noise here). */
    private val permis: BooleanArray by lazy {
        val signes = reseaux.signes; val n = reseaux.classes
        BooleanArray(n) { i ->
            i == 0 || i == n - 1 || signes.getOrNull(i - 1).orEmpty().let { s -> s.length == 1 && (s[0] in ' '..'~' || (s[0] in 'À'..'ž' && s[0] != '×' && s[0] != '÷')) }
        }
    }

    /** The lines of [px] ([w]×[h], RGB), both looks, top first in each. */
    fun lis(px: IntArray, w: Int, h: Int): List<Ligne> {
        if (w < 16 || h < 16) return emptyList()
        val r = ArrayList<Ligne>()
        for ((n, v) in VUES.withIndex()) {
            val k = v.largeur.toDouble() / w
            val grand = agrandit(floute(plan(px, w, h), v.flou * w / 320.0), (w * k).roundToInt(), (h * k).roundToInt())
            val f = minOf(1.0, DET_MAX.toDouble() / maxOf(grand.w, grand.h))
            val dw = maxOf(32, (grand.w * f / 32).roundToInt() * 32); val dh = maxOf(32, (grand.h * f / 32).roundToInt() * 32)
            val petit = if (dw == grand.w && dh == grand.h) grand else agrandit(grand, dw, dh)
            val carte = reseaux.trouve(entree(petit), dw, dh)
            val ex = grand.w.toDouble() / dw; val ey = grand.h.toDouble() / dh
            for (b in boites(carte, dw, dh)) {
                val (texte, score) = ligne(grand, b, ex, ey) ?: continue
                val dx = abs(b.a * cos(b.angle)) + abs(b.b * sin(b.angle)); val dy = abs(b.a * sin(b.angle)) + abs(b.b * cos(b.angle))
                r += Ligne(texte, score, ((b.cx - dx) * w / dw).toInt().coerceIn(0, w), ((b.cy - dy) * h / dh).toInt().coerceIn(0, h),
                    ((b.cx + dx) * w / dw).toInt().coerceIn(0, w), ((b.cy + dy) * h / dh).toInt().coerceIn(0, h), n)
            }
        }
        return r.sortedWith(compareBy({ it.vue }, { it.y0 }, { it.x0 }))
    }

    private fun ligne(p: Plan, b: Boite, ex: Double, ey: Double): Pair<String, Float>? {
        val largeur = 2 * b.a * ex; val haut = 2 * b.b * ey
        if (largeur < 6 || haut < 6 || haut > 2 * largeur) return null
        val lw = ceil(HAUTEUR * largeur / haut).toInt().coerceIn(8, 1600)
        val total = maxOf(320, lw)
        val e = FloatArray(3 * HAUTEUR * total)
        val c = cos(b.angle); val s = sin(b.angle)
        for (y in 0 until HAUTEUR) for (x in 0 until lw) {
            val u = ((x + 0.5) / lw * 2 - 1) * b.a; val v = ((y + 0.5) / HAUTEUR * 2 - 1) * b.b
            val sx = (b.cx + u * c - v * s) * ex - 0.5; val sy = (b.cy + u * s + v * c) * ey - 0.5
            val x0 = floor(sx).toInt(); val y0 = floor(sy).toInt(); val fx = (sx - x0).toFloat(); val fy = (sy - y0).toFloat()
            val xa = x0.coerceIn(0, p.w - 1); val xb = (x0 + 1).coerceIn(0, p.w - 1)
            val ya = y0.coerceIn(0, p.h - 1) * p.w; val yb = (y0 + 1).coerceIn(0, p.h - 1) * p.w
            for (k in 0..2) {
                val q = p.c[2 - k]
                val h0 = q[ya + xa] * (1 - fx) + q[ya + xb] * fx; val h1 = q[yb + xa] * (1 - fx) + q[yb + xb] * fx
                e[(k * HAUTEUR + y) * total + x] = (h0 * (1 - fy) + h1 * fy) / 127.5f - 1f
            }
        }
        return signes(reseaux.lit(e, total))
    }

    /** The signs of the reader's output [o]: the likeliest at each step, repeats merged, the blanks dropped. */
    private fun signes(o: FloatArray): Pair<String, Float>? {
        val n = permis.size; val signes = reseaux.signes
        val t = StringBuilder(); var avant = 0; var somme = 0f; var pris = 0
        for (pas in 0 until o.size / n) {
            var m = 0; var v = -1f; val d = pas * n
            for (i in 0 until n) if (o[d + i] > v && permis[i]) { v = o[d + i]; m = i }
            if (m != 0 && m != avant) { t.append(if (m == n - 1) " " else signes[m - 1]); somme += v; pris++ }
            avant = m
        }
        val s = t.toString().trim()
        return if (s.isEmpty()) null else s to somme / pris
    }

    companion object {
        /** A look: the width it is enlarged to, its blur (pixels of a 320-wide picture). */
        class Vue(val largeur: Int, val flou: Double)
        val VUES = listOf(Vue(640, 0.7), Vue(1280, 1.0))
        /** The reader's line height. */
        const val HAUTEUR = 48
        private const val DET_MAX = 960
        private const val SEUIL = 0.3f
        private const val SEUIL_BOITE = 0.5
        private const val ELARGI = 1.6

        private fun plan(px: IntArray, w: Int, h: Int) = Plan(w, h, Array(3) { k -> FloatArray(w * h) { i -> (px[i] shr (16 - 8 * k) and 255).toFloat() } })

        private fun entree(p: Plan): FloatArray { val n = p.w * p.h; return FloatArray(3 * n) { i -> p.c[2 - i / n][i % n] / 127.5f - 1f } }

        private fun floute(p: Plan, sigma: Double): Plan {
            val r = ceil(sigma * 3).toInt().coerceAtLeast(1)
            val n = FloatArray(2 * r + 1) { exp(-((it - r) * (it - r)) / (2 * sigma * sigma)).toFloat() }
            val s = n.sum(); for (i in n.indices) n[i] /= s
            return Plan(p.w, p.h, Array(3) { k ->
                val a = p.c[k]; val t = FloatArray(a.size); val o = FloatArray(a.size)
                for (y in 0 until p.h) for (x in 0 until p.w) { var v = 0f; for (i in -r..r) v += n[i + r] * a[y * p.w + (x + i).coerceIn(0, p.w - 1)]; t[y * p.w + x] = v }
                for (y in 0 until p.h) for (x in 0 until p.w) { var v = 0f; for (i in -r..r) v += n[i + r] * t[(y + i).coerceIn(0, p.h - 1) * p.w + x]; o[y * p.w + x] = v }
                o
            })
        }

        /** Four neighbours (Catmull-Rom) and their weights for each of [n] samples along [de] pixels. */
        private fun poids(de: Int, n: Int): Pair<IntArray, FloatArray> {
            val i4 = IntArray(4 * n); val p4 = FloatArray(4 * n)
            for (x in 0 until n) {
                val s = (x + 0.5) * de / n - 0.5; val b = floor(s).toInt(); val f = (s - b).toFloat()
                for (j in 0..3) i4[4 * x + j] = (b - 1 + j).coerceIn(0, de - 1)
                p4[4 * x] = f * (-0.5f + f * (1f - 0.5f * f)); p4[4 * x + 1] = 1f + f * f * (-2.5f + 1.5f * f)
                p4[4 * x + 2] = f * (0.5f + f * (2f - 1.5f * f)); p4[4 * x + 3] = f * f * (-0.5f + 0.5f * f)
            }
            return i4 to p4
        }

        private fun agrandit(p: Plan, w: Int, h: Int): Plan {
            val (xi, xp) = poids(p.w, w); val (yi, yp) = poids(p.h, h)
            return Plan(w, h, Array(3) { k ->
                val a = p.c[k]; val t = FloatArray(w * p.h); val o = FloatArray(w * h)
                for (y in 0 until p.h) for (x in 0 until w) { var v = 0f; for (j in 0..3) v += xp[4 * x + j] * a[y * p.w + xi[4 * x + j]]; t[y * w + x] = v }
                for (y in 0 until h) for (x in 0 until w) { var v = 0f; for (j in 0..3) v += yp[4 * y + j] * t[yi[4 * y + j] * w + x]; o[y * w + x] = v.coerceIn(0f, 255f) }
                o
            })
        }

        /** The lines in the finder's map [m]: each patch above the threshold, in its smallest slanted box, widened. */
        private fun boites(m: FloatArray, w: Int, h: Int): List<Boite> {
            val haut = BooleanArray(w * h)
            for (y in 0 until h) for (x in 0 until w) if (m[y * w + x] > SEUIL)
                for (dy in 0..1) for (dx in 0..1) if (x + dx < w && y + dy < h) haut[(y + dy) * w + x + dx] = true
            val r = ArrayList<Boite>(); val pile = IntArray(w * h)
            for (d in haut.indices) {
                if (!haut[d]) continue
                var n = 0; pile[n++] = d; haut[d] = false
                val pts = ArrayList<Int>()
                while (n > 0) {
                    val i = pile[--n]; pts += i
                    val x = i % w; val y = i / w
                    for (yy in maxOf(0, y - 1)..minOf(h - 1, y + 1)) for (xx in maxOf(0, x - 1)..minOf(w - 1, x + 1)) {
                        val j = yy * w + xx
                        if (haut[j]) { haut[j] = false; pile[n++] = j }
                    }
                }
                if (pts.size < 12) continue
                val b = serre(pts, w) ?: continue
                if (2 * minOf(b.a, b.b) < 3 || moyenne(m, w, h, b) < SEUIL_BOITE) continue
                val e = 4 * b.a * b.b * ELARGI / (4 * (b.a + b.b))
                r += Boite(b.cx, b.cy, b.a + e, b.b + e, b.angle)
            }
            return r
        }

        /** The smallest slanted box around [pts], its long way nearest the horizontal. */
        private fun serre(pts: List<Int>, w: Int): Boite? {
            val gauche = HashMap<Int, Int>(); val droite = HashMap<Int, Int>()
            for (i in pts) { val y = i / w; val x = i % w; gauche[y] = minOf(gauche[y] ?: x, x); droite[y] = maxOf(droite[y] ?: x, x) }
            val p = (gauche.map { (y, x) -> x to y } + droite.map { (y, x) -> x to y }).distinct().sortedWith(compareBy({ it.first }, { it.second }))
            if (p.size < 3) return null
            fun croix(o: Pair<Int, Int>, a: Pair<Int, Int>, b: Pair<Int, Int>) = (a.first - o.first).toLong() * (b.second - o.second) - (a.second - o.second).toLong() * (b.first - o.first)
            fun demi(l: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
                val c = ArrayList<Pair<Int, Int>>()
                for (q in l) { while (c.size >= 2 && croix(c[c.size - 2], c[c.size - 1], q) <= 0) c.removeAt(c.size - 1); c += q }
                return c.dropLast(1)
            }
            val coque = demi(p) + demi(p.reversed())
            var mieux: Boite? = null; var aire = Double.MAX_VALUE
            for (i in coque.indices) {
                val a = coque[i]; val b = coque[(i + 1) % coque.size]
                var t = atan2((b.second - a.second).toDouble(), (b.first - a.first).toDouble())
                while (t > Math.PI / 4) t -= Math.PI / 2
                while (t <= -Math.PI / 4) t += Math.PI / 2
                val c = cos(t); val s = sin(t)
                var u0 = 1e9; var u1 = -1e9; var v0 = 1e9; var v1 = -1e9
                for (q in coque) { val u = q.first * c + q.second * s; val v = -q.first * s + q.second * c; u0 = minOf(u0, u); u1 = maxOf(u1, u); v0 = minOf(v0, v); v1 = maxOf(v1, v) }
                val sur = (u1 - u0) * (v1 - v0)
                if (sur < aire - 1e-6) {
                    aire = sur; val u = (u0 + u1) / 2; val v = (v0 + v1) / 2
                    mieux = Boite(u * c - v * s + 0.5, u * s + v * c + 0.5, (u1 - u0) / 2, (v1 - v0) / 2, t)
                }
            }
            return mieux
        }

        private fun moyenne(m: FloatArray, w: Int, h: Int, b: Boite): Double {
            val c = cos(b.angle); val s = sin(b.angle); var t = 0.0; var n = 0
            val na = maxOf(2, (2 * b.a).toInt()); val nb = maxOf(2, (2 * b.b).toInt())
            for (j in 0 until nb) for (i in 0 until na) {
                val u = ((i + 0.5) / na * 2 - 1) * b.a; val v = ((j + 0.5) / nb * 2 - 1) * b.b
                val x = (b.cx + u * c - v * s).toInt(); val y = (b.cy + u * s + v * c).toInt()
                if (x in 0 until w && y in 0 until h) { t += m[y * w + x]; n++ }
            }
            return if (n == 0) 0.0 else t / n
        }
    }
}
