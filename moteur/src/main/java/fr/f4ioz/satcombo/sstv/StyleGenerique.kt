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
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A footer style found by the station itself, for a series it does not know
 * (series 36...): from pictures of one series whose slide numbers are known
 * without reading them (the AI's validated reading, the timetable), the
 * « /12 » is found as what does not change from one picture to the next in a
 * row of text glyphs — the same « /12 » on every slide — with, just left of
 * it, glyphs that do change with the slide. Text is any glyphs standing off
 * their surroundings (light on dark or dark on light, any colour, any font).
 * The candidate is kept only if the zone left of it says the number: alike
 * for the same slide, unlike for another. The style has no patterns of its own:
 * [Appris] learns its numbers from the pictures whose slide is known.
 * Provisional, named « ? » until the series' number is read.
 */
object StyleGenerique {

    private class Comp(val x: Int, val y: Int, val w: Int, val h: Int) {
        val cx get() = x + w / 2.0; val cy get() = y + h / 2.0
    }

    /** Pixels standing off their neighbourhood (a 9×9 mean) by more than this are text. */
    private const val CONTRASTE = 80
    private const val RECHERCHE = 5
    internal var debug = false

    private fun masque(g: IntArray): BooleanArray {
        val w = 320; val h = 240
        val ii = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) { var s = 0L; for (x in 0 until w) { s += g[y * w + x]; ii[(y + 1) * (w + 1) + x + 1] = ii[y * (w + 1) + x + 1] + s } }
        return BooleanArray(w * h) { i ->
            val x = i % w; val y = i / w
            val x0 = maxOf(0, x - 4); val x1 = minOf(w, x + 5); val y0 = maxOf(0, y - 4); val y1 = minOf(h, y + 5)
            val n = (x1 - x0) * (y1 - y0)
            val m = (ii[y1 * (w + 1) + x1] - ii[y0 * (w + 1) + x1] - ii[y1 * (w + 1) + x0] + ii[y0 * (w + 1) + x0]).toDouble() / n
            abs(g[i] - m) > CONTRASTE
        }
    }

    /** Glyph-sized connected parts of the text mask (8-connected). */
    private fun glyphes(m: BooleanArray): List<Comp> {
        val w = 320; val h = 240
        val vu = BooleanArray(m.size); val out = ArrayList<Comp>()
        val pile = IntArray(m.size)
        for (s in m.indices) {
            if (!m[s] || vu[s]) continue
            var sp = 0; pile[sp++] = s; vu[s] = true
            var x0 = s % w; var x1 = x0; var y0 = s / w; var y1 = y0; var n = 0
            while (sp > 0) {
                val p = pile[--sp]; n++
                val px = p % w; val py = p / w
                if (px < x0) x0 = px; if (px > x1) x1 = px; if (py < y0) y0 = py; if (py > y1) y1 = py
                if (n > 600) break
                for (dy in -1..1) for (dx in -1..1) {
                    val qx = px + dx; val qy = py + dy
                    if (qx !in 0 until w || qy !in 0 until h) continue
                    val q = qy * w + qx
                    if (m[q] && !vu[q]) { vu[q] = true; pile[sp++] = q }
                }
            }
            val cw = x1 - x0 + 1; val ch = y1 - y0 + 1
            if (n <= 600 && ch in 6..26 && cw in 2..20) out += Comp(x0, y0, cw, ch)
        }
        return out
    }

    private fun coupe(g: IntArray, x0: Int, y0: Int, w: Int, h: Int) =
        FloatArray(w * h) { i -> val x = x0 + i % w; val y = y0 + i / w; if (x in 0..319 && y in 0..239) g[y * 320 + x].toFloat() else 0f }

    private fun ncc(a: FloatArray, b: FloatArray): Float {
        val n = a.size; var ma = 0.0; var mb = 0.0
        for (i in 0 until n) { ma += a[i]; mb += b[i] }
        ma /= n; mb /= n
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in 0 until n) { val x = a[i] - ma; val y = b[i] - mb; ab += x * y; aa += x * x; bb += y * y }
        return if (aa > 0 && bb > 0) (ab / sqrt(aa * bb)).toFloat() else 0f
    }

    /** Best offset of the crop of [ref] ([w]×[h] at ([x], [y]) in [gr]) in [g]: dx, dy, correlation. */
    private fun aligne(gr: IntArray, g: IntArray, x: Int, y: Int, w: Int, h: Int): Triple<Int, Int, Float> {
        val t = coupe(gr, x, y, w, h)
        var best = Triple(0, 0, -1f)
        for (dy in -RECHERCHE..RECHERCHE) for (dx in -RECHERCHE..RECHERCHE) {
            val c = ncc(t, coupe(g, x + dx, y + dy, w, h))
            if (c > best.third) best = Triple(dx, dy, c)
        }
        return best
    }

    /**
     * The style of the series the pictures [images] (grey 320×240 and the slide's number each) belong to;
     * null when no « n/N » is found with certainty. At least 4 pictures, 2 slides, one slide twice.
     */
    fun decouvre(images: List<Pair<IntArray, Int>>, nom: String = "?"): LectureDiapo.Style? {
        if (images.size < 4 || images.map { it.second }.toSet().size < 2 || images.groupBy { it.second }.values.none { it.size >= 2 }) return null
        val ref = images.first().first
        val comps = glyphes(masque(ref))
        // Glyphs that stay the same in every picture: overlay text, not the slide.
        val fixes = ArrayList<Comp>(); val variables = ArrayList<Comp>()
        for (c in comps) {
            if (c.w * c.h < 12) continue
            var bons = 0
            for ((g, _) in images.drop(1)) if (aligne(ref, g, c.x - 1, c.y - 1, c.w + 2, c.h + 2).third >= 0.8f) bons++
            if (bons >= (images.size - 1) * 0.8) fixes += c else variables += c
        }
        // Runs of fixed glyphs on one line, close together: « /12 », a callsign, a series' number.
        fixes.sortBy { it.x }
        val runs = ArrayList<List<Comp>>()
        for (c in fixes) {
            val k = runs.indexOfLast { l -> abs(l.last().cy - c.cy) <= 4 && c.x - (l.last().x + l.last().w) <= 7 && c.x >= l.last().x }
            if (k >= 0) runs[k] = runs[k] + c else runs += listOf(c)
        }
        if (debug) println("comps=${comps.size} fixes=${fixes.size} variables=${variables.size} runs=${runs.map { r -> r.map { "${it.x},${it.y},${it.w}x${it.h}" } }}")
        var meilleur: Pair<LectureDiapo.Style, Float>? = null
        for (r in runs) {
            if (r.size !in 2..4) continue
            val x0 = r.first().x; val y0 = r.minOf { it.y }; val x1 = r.maxOf { it.x + it.w }; val y1 = r.maxOf { it.y + it.h }
            val bw = x1 - x0 + 2; val bh = y1 - y0 + 2
            if (bw !in 12..48 || bh !in 8..28 || x0 - 1 + bw > 320) continue
            // Left of it, close, a glyph that changes: the slide's number.
            val voisins = variables.filter { v -> v.x + v.w <= x0 + 1 && x0 - (v.x + v.w) <= 10 && abs(v.cy - (y0 + y1) / 2.0) <= 6 && v.h >= bh * 0.5 }
            if (voisins.isEmpty()) continue
            val zx0 = (voisins.minOf { it.x } - 1).coerceAtLeast(x0 - Appris.ZL)
            // Each picture's bar, aligned on the reference's.
            val pos = images.map { (g, n) -> val a = aligne(ref, g, x0 - 1, y0 - 1, bw, bh); Triple(g, n, a) }
            if (pos.any { it.third.third < 0.7f }) continue
            val moy = FloatArray(bw * bh)
            for ((g, _, a) in pos) { val c = coupe(g, x0 - 1 + a.first, y0 - 1 + a.second, bw, bh); for (i in moy.indices) moy[i] += c[i] / pos.size }
            // The zone must say the slide: alike for one slide, unlike for another.
            val zw = x0 - zx0 + 1
            if (zw < 3) continue
            val zones = pos.map { (g, n, a) -> n to coupe(g, zx0 + a.first, y0 - 1 + a.second, zw, bh) }
            var dedans = 0f; var nd = 0; var dehors = 0f; var nh = 0
            for (i in zones.indices) for (j in i + 1 until zones.size) {
                val c = ncc(zones[i].second, zones[j].second)
                if (zones[i].first == zones[j].first) { dedans += c; nd++ } else { dehors += c; nh++ }
            }
            if (nd == 0 || nh == 0) continue
            val d = dedans / nd; val h = dehors / nh
            if (debug) println("  run ${r.size} d=$d h=$h bw=$bw bh=$bh voisins=${voisins.size}")
            if (d < 0.8f || d - h < 0.2f) continue
            val st = LectureDiapo.Style(nom, moy, bw, bh, Appris.ZL, emptyMap(), (bh * 0.8f).toInt(), 0, null, 0, 0, 0)
            if (meilleur == null || d - h > meilleur.second) meilleur = st to (d - h)
        }
        return meilleur?.first
    }

    // ------------------------------------------------------------ kept

    /** The styles found, kept in a private file ([fichier]): name → the « /12 » as grey levels. */
    class Registre(private val fichier: File?) {
        private val l = ArrayList<LectureDiapo.Style>()
        @Volatile private var charge = false

        @Synchronized fun styles(): List<LectureDiapo.Style> { charger(); return l.toList() }

        @Synchronized fun ajoute(s: LectureDiapo.Style) {
            charger(); l.removeAll { it.nom == s.nom }; l += s
            val f = fichier ?: return
            val a = JSONArray()
            for (x in l) a.put(JSONObject().put("nom", x.nom).put("bl", x.bl).put("bh", x.bh).put("zl", x.zl).put("rangs", x.rangs)
                .put("barre", x.barre.joinToString(",") { it.toInt().toString() }))
            runCatching { f.parentFile?.mkdirs(); val t = File(f.path + ".tmp"); t.writeText(a.toString()); t.renameTo(f) }
        }

        @Synchronized fun oublie() { charger(); l.clear(); fichier?.delete() }

        private fun charger() {
            if (charge) return
            charge = true
            val f = fichier?.takeIf { it.isFile } ?: return
            runCatching {
                val a = JSONArray(f.readText())
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    val b = o.getString("barre").split(",").map { it.toFloat() }.toFloatArray()
                    if (b.size == o.getInt("bl") * o.getInt("bh"))
                        l += LectureDiapo.Style(o.getString("nom"), b, o.getInt("bl"), o.getInt("bh"), o.getInt("zl"), emptyMap(), o.getInt("rangs"))
                }
            }
        }
    }
}
