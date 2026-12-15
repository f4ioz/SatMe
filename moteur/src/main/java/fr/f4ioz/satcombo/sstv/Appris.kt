/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.sqrt

/**
 * The numbers of a series' footer learnt on this station, by itself: a
 * picture whose slide is known without its footer being read (the timetable
 * says it with enough anchors, the local AI read it and agrees, the hand set
 * it) gives the zone left of its « /12 » ([ZL] wide, the footer's own height)
 * as an example of that number for that style. Two agreeing examples make a
 * pattern; the next pictures are then read by it ([lit]).
 *
 * Kept private (a JSON file beside the gallery, never published). Guards,
 * a wrong number being worse than none: an example is kept only if it looks
 * like the ones already kept for that number (else it is thrown away), not
 * more like another number's; the cells where examples differ (the picture
 * behind) are left out of the comparison; a number is read only when it is
 * clearly its pattern and clearly ahead of the next.
 */
class Appris(private val fichier: File? = null) {

    /** Examples of one number of one style: cells 0..255, -1 outside the picture. */
    private class Exemples(val l: Int, val h: Int) { val liste = ArrayList<FloatArray>(); val cles = ArrayList<String>() }

    private val styles = HashMap<String, HashMap<Int, Exemples>>()
    @Volatile private var charge = false

    // ------------------------------------------------------------ zone

    /** The zone of [g] left of the « /12 » at ([x], [y]): [ZL]×[h], -1 where outside the picture. */
    fun zone(g: IntArray, x: Int, y: Int, h: Int, l: Int = ZL): FloatArray =
        FloatArray(l * h) { i ->
            val xx = x - l + i % l; val yy = y + i / l
            if (xx !in 0..319 || yy !in 0..239) -1f else g[yy * 320 + xx].toFloat()
        }

    // ------------------------------------------------------------ learning

    /** How many examples of [n] in [style]. */
    @Synchronized fun exemples(style: String, n: Int): Int { charger(); return styles[style]?.get(n)?.liste?.size ?: 0 }

    /** The numbers of [style] that can be read (at least [MIN_EXEMPLES] examples). */
    @Synchronized fun actifs(style: String): Set<Int> {
        charger(); return styles[style]?.filter { it.value.liste.size >= MIN_EXEMPLES }?.keys.orEmpty()
    }

    /**
     * One example of [n] for [style] from the zone [z] ([ZL]×[h]); false (and
     * nothing kept) when the zone is flat, unlike the examples already there,
     * or likelier another number than this one.
     */
    @Synchronized fun apprend(style: String, n: Int, z: FloatArray, h: Int, cle: String = "", l: Int = ZL): Boolean {
        charger()
        if (n !in 1..99 || z.size != l * h) return false
        if (contraste(z) < CONTRASTE_MIN) return false
        val st = styles.getOrPut(style) { HashMap() }
        val ex = st.getOrPut(n) { Exemples(l, h) }
        if (ex.h != h || ex.l != l) return false
        // Each picture once: two examples from one picture are not two examples.
        if (cle.isNotEmpty() && cle in ex.cles) return false
        // Unlike what this number looked like before: thrown away.
        if (ex.liste.isNotEmpty()) {
            val m = moyenne(ex.liste)
            if (ncc(z, m, poids(ex.liste, z)) < ACCORD) return false
        }
        // Likelier another number than its own: confusion.
        for ((k, o) in st) if (k != n && o.liste.size >= 1 && o.h == h && o.l == l) {
            val m = moyenne(o.liste)
            val propre = if (ex.liste.isEmpty()) -1f else ncc(z, moyenne(ex.liste), null)
            if (ncc(z, m, null) >= CONFUSION && ncc(z, m, null) > propre) return false
        }
        if (ex.liste.size >= MAX_EXEMPLES) { ex.liste.removeAt(0); if (ex.cles.isNotEmpty()) ex.cles.removeAt(0) }
        ex.liste += z; ex.cles += cle
        enregistre()
        return true
    }

    /**
     * The number at the footer: the likest active pattern of [style] over the
     * zone left of the « /12 » at ([x], [y]) (a pixel of jitter tried), when
     * clearly it and ahead of the next; null otherwise.
     */
    @Synchronized fun lit(g: IntArray, style: String, x: Int, y: Int, h: Int, l: Int = ZL): Int? {
        charger()
        val st = styles[style] ?: return null
        if (h <= 0) return null
        val scores = ArrayList<Pair<Int, Float>>()
        for ((n, ex) in st) {
            if (ex.liste.size < MIN_EXEMPLES || ex.h != h || ex.l != l) continue
            val m = moyenne(ex.liste); val w = poids(ex.liste, null)
            var best = -1f
            for (dy in -1..1) for (dx in -1..1) best = maxOf(best, ncc(zone(g, x + dx, y + dy, h, l), m, w))
            scores += n to best
        }
        scores.sortByDescending { it.second }
        val a = scores.getOrNull(0) ?: return null
        val b = scores.getOrNull(1)?.second ?: -1f
        return if (a.second >= SEUIL && a.second - b >= AVANCE) a.first else null
    }

    // ------------------------------------------------------------ maths

    private fun contraste(z: FloatArray): Float {
        val v = z.filter { it >= 0 }
        if (v.size < z.size / 2) return 0f
        return (v.max() - v.min())
    }

    private fun moyenne(l: List<FloatArray>): FloatArray = FloatArray(l[0].size) { i ->
        var s = 0f; var n = 0
        for (z in l) if (z[i] >= 0) { s += z[i]; n++ }
        if (n > 0) s / n else -1f
    }

    /**
     * Cells to compare: those where the examples agree (the picture behind a
     * footer differs from one slide to the next), and [z] shows when given.
     */
    private fun poids(l: List<FloatArray>, z: FloatArray?): BooleanArray {
        val m = moyenne(l)
        return BooleanArray(m.size) { i ->
            if (m[i] < 0 || (z != null && z[i] < 0)) return@BooleanArray false
            if (l.size < 2) return@BooleanArray true
            var v = 0f; var n = 0
            for (e in l) if (e[i] >= 0) { v += (e[i] - m[i]) * (e[i] - m[i]); n++ }
            n >= 2 && sqrt(v / n) < ECART_MAX
        }
    }

    /** Correlation of [a] with [b] over the cells kept in [w] (both shown); -1 when too few. */
    private fun ncc(a: FloatArray, b: FloatArray, w: BooleanArray?): Float {
        var n = 0; var sa = 0.0; var sb = 0.0
        for (i in a.indices) if (a[i] >= 0 && b[i] >= 0 && (w == null || w[i])) { n++; sa += a[i]; sb += b[i] }
        if (n < a.size / 3) return -1f
        val ma = sa / n; val mb = sb / n
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) if (a[i] >= 0 && b[i] >= 0 && (w == null || w[i])) {
            val x = a[i] - ma; val y = b[i] - mb; ab += x * y; aa += x * x; bb += y * y
        }
        return if (aa > 0 && bb > 0) (ab / sqrt(aa * bb)).toFloat() else 0f
    }

    // ------------------------------------------------------------ file

    private fun enregistre() {
        val f = fichier ?: return
        val o = JSONObject()
        for ((s, st) in styles) {
            val so = JSONObject()
            for ((n, ex) in st) so.put(n.toString(), JSONObject().put("h", ex.h).put("l", ex.l)
                .put("z", JSONArray(ex.liste.map { z -> z.joinToString(",") { it.toInt().toString() } })).put("k", JSONArray(ex.cles)))
            o.put(s, so)
        }
        runCatching {
            f.parentFile?.mkdirs()
            val t = File(f.path + ".tmp"); t.writeText(o.toString()); t.renameTo(f)
        }
    }

    private fun charger() {
        if (charge) return
        charge = true
        val f = fichier?.takeIf { it.isFile } ?: return
        runCatching {
            val o = JSONObject(f.readText())
            for (s in o.keys()) {
                val st = HashMap<Int, Exemples>(); val so = o.getJSONObject(s)
                for (k in so.keys()) {
                    val e = so.getJSONObject(k); val ex = Exemples(e.optInt("l", ZL), e.getInt("h"))
                    val za = e.getJSONArray("z")
                    for (i in 0 until za.length()) {
                        val z = za.getString(i).split(",").map { it.toFloat() }.toFloatArray()
                        if (z.size == ex.l * ex.h) { ex.liste += z; ex.cles += e.optJSONArray("k")?.optString(i).orEmpty() }
                    }
                    st[k.toInt()] = ex
                }
                styles[s] = st
            }
        }
    }

    /** What is known, for the page: style → number → examples. */
    @Synchronized fun resume(): JSONObject {
        charger()
        val o = JSONObject()
        for ((s, st) in styles) o.put(s, JSONObject().also { so -> for ((n, ex) in st.toSortedMap()) so.put(n.toString(), ex.liste.size) })
        return o
    }

    /** Forgets everything learnt for [style] ("" all). */
    @Synchronized fun oublie(style: String = "") {
        charger(); if (style.isEmpty()) styles.clear() else styles.remove(style); enregistre()
    }

    companion object {
        /** The zone's width: two figures and the space before the « /12 ». */
        const val ZL = 24
        /** Examples to make a pattern. */
        const val MIN_EXEMPLES = 2
        const val MAX_EXEMPLES = 6
        /** A new example at least this like the ones kept (cells they agree on). */
        const val ACCORD = 0.8f
        /** An example this like another number's pattern, and likelier it than its own: refused. */
        const val CONFUSION = 0.9f
        /** Cells where examples differ more than this (levels) are left out. */
        const val ECART_MAX = 25f
        /** Grey levels between the lightest and the darkest cell, at least. */
        const val CONTRASTE_MIN = 60f
        const val SEUIL = 0.9f
        const val AVANCE = 0.06f

    }
}
