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

/**
 * The gallery sorted: copies of one slide put together (an ARISS series
 * sends its 12 slides again and again, a week gives dozens of copies), each
 * picture given a mark (0–100) so the best copy of each slide comes first,
 * and the slide's number — set by hand, read on the ARISS footer, or
 * worked out from the time ([HoraireDiapos]).
 *
 * The mark (documented in docs/station-pc*.md), from 100:
 * - rows missing (the picture stopped early, flat rows to the end): their share off;
 * - rows lost inside the picture ([SstvMeta.SstvShot.trous]: a picture joined late, its top grey; a fade): their
 *   share off as well — grey is flat, it would pass for clean rows (QO-100, 27/12/2026: a picture 95 rows grey at
 *   the top marked above its own full copy decoded again, which was dropped);
 * - rows spoilt, each 0..1: specks (a pixel far from its neighbourhood's
 *   median — the speckle of a weak FM signal in Robot 36; a slide's own
 *   letters are wider than a pixel), green bands, a row unlike both its
 *   neighbours (a burst), horizontal streaks; their sum ×1.1 off;
 * - sync slips (the rest of the picture shifted sideways): 4 each, 20 at most;
 * - in its group ([groupe]), a picture begun late (the slide moved up)
 *   loses the share of its top it lacks.
 * Measured on the picture brought to 320×240 (Robot 36's size). Tuned on
 * the 117 pictures of the owner's gallery (ARISS series 33 and 34).
 *
 * Pure Kotlin: the phone and SatMe-PC give the pixels.
 */
object ClassementSstv {

    /** The size pictures are measured at. */
    const val L = 320
    const val H = 240
    /** Thumbnail compared between pictures: [GL]×[GH] grey cells. */
    private const val GL = 32
    private const val GH = 48

    /** What one picture is like. */
    class Analyse(
        /** For the sheet ([Planche]): small grey and its noise. */
        val signature: Planche.Signature,
        /** 0–100. */
        val note: Int,
        /** Share of rows missing at the bottom (picture stopped early). */
        val manque: Float,
        /** Share of rows spoilt by noise. */
        val abimees: Float,
        /** Share of green speckle pixels over the rows received. */
        val vert: Float,
        /** Sideways jumps of the picture (sync slips). */
        val glissements: Int,
        /** Slide read on the footer ("SLIDE n/12"), 0 when not read. */
        val lu: Int,
        /** [GL]×[GH] cells: brightness, red and blue less brightness. */
        internal val vignette: FloatArray,
        /** The thumbnail rows worth comparing (received, not spoilt). */
        internal val bonnes: BooleanArray,
        /** The series' number read on the footer (« СЕРИЯ 33 »), 0 when not read. */
        val serie: Int = 0,
        /** What the footer reading found where (style, « /12 »'s place, who read it): see [LectureDiapo.Lecture]. */
        val lecture: LectureDiapo.Lecture? = null,
        /** Colour smear 0..1: the red, green and blue pictures shifted sideways from each other (a weak signal's smudge). */
        val bave: Float = 0f,
        /** Each of the [H] rows' noise, 0 clean .. 1 nothing left (the rows not received: 1). */
        val rangees: FloatArray? = null,
        /** Share of rows lost inside the picture (its gaps, grey), not counted in [manque]. */
        val perdues: Float = 0f,
        /** The thumbnail's own number: two pictures' likeness is worked out once for these ([Accords]). */
        val no: Int = numeros.incrementAndGet(),
    ) {
        /** How the slide was read: 0 not read, 1 patterns, 2 learnt on this station, 3 the local AI. */
        val source: Int get() = if (lu <= 0) 0 else (lecture?.source ?: 0) + 1
        /** Stars 0–5 for a badge. */
        val etoiles: Int get() = ((note + 10) / 20).coerceIn(0, 5)
    }

    /**
     * Measures a picture: [px] ARGB, [w]×[h]; [hauteurMode] the mode's own
     * height (a picture stopped early may be saved shorter), 0 unknown;
     * [complete] as the decoder said; [trous] the mode's rows lost inside it ([SstvMeta.SstvShot.trous]).
     */
    fun analyse(px: IntArray, w: Int, h: Int, hauteurMode: Int = 0, complete: Boolean = true, trous: List<IntRange> = emptyList()): Analyse {
        // Brought to 320×240: the rows the picture has, the rest missing.
        val hm = if (hauteurMode >= h) hauteurMode else h
        val lignes = ((h.toLong() * H + hm / 2) / hm).toInt().coerceIn(1, H)
        val r = IntArray(L * H); val g = IntArray(L * H); val b = IntArray(L * H)
        for (y in 0 until lignes) {
            val sy = (y.toLong() * hm / H).toInt().coerceIn(0, h - 1)
            for (x in 0 until L) {
                val c = px[sy * w + (x.toLong() * w / L).toInt().coerceIn(0, w - 1)]
                val i = y * L + x
                r[i] = (c shr 16) and 0xFF; g[i] = (c shr 8) and 0xFF; b[i] = c and 0xFF
            }
        }
        // Rows of one flat colour to the end: stopped early (the decoder fills them black or grey).
        var recues = lignes
        if (!complete || lignes < H) while (recues > 0 && rangeeVide(r, g, b, recues - 1)) recues--
        val manque = (H - recues) / H.toFloat()
        // The rows lost inside it (grey filler): neither clean nor compared.
        val perdue = BooleanArray(H) { y -> y < recues && trous.isNotEmpty() && ((y.toLong() * hm / H).toInt()).let { sy -> trous.any { sy in it } } }
        val nPerdues = perdue.count { it }

        val lum = IntArray(L * H) { (r[it] * 77 + g[it] * 150 + b[it] * 29) shr 8 }
        // Each row's noise, 0 clean .. 1 nothing left: pixels off their neighbourhood (the speckle
        // of a weak signal; a slide's own edges and letters are wider than one pixel), green bands.
        val bruitRangee = FloatArray(H)
        var vertTotal = 0
        val med = IntArray(9)
        fun median(c: IntArray, x: Int, y: Int): Int {
            var k = 0
            for (dy in -1..1) for (dx in -1..1) med[k++] = c[(y + dy).coerceIn(0, recues - 1) * L + (x + dx).coerceIn(0, L - 1)]
            med.sort(); return med[4]
        }
        // Green speckle is made of pixels with no green above and below them, or a whole row of them (a band):
        // a lime letter or a green field is made of pixels piled up, in part of the row.
        val vert9 = BooleanArray(L * H) { g[it] > r[it] + 50 && g[it] > b[it] + 50 }
        fun isole(x: Int, y: Int) = !(y > 0 && y < recues - 1 && vert9[(y - 1) * L + x] && vert9[(y + 1) * L + x])
        for (y in 0 until recues) {
            var v = 0; var imp = 0
            val bandeVerte = (0 until L).count { vert9[y * L + it] } >= L * 6 / 10
            for (x in 0 until L) {
                val i = y * L + x
                if (vert9[i] && (bandeVerte || isole(x, y))) v++
                val e = abs(r[i] - median(r, x, y)) + abs(g[i] - median(g, x, y)) + abs(b[i] - median(b, x, y))
                if (e > SEUIL_POINT) imp++
            }
            vertTotal += v
            val vr = v / L.toFloat(); val ir = imp / L.toFloat()
            bruitRangee[y] = maxOf(((vr - 0.04f) / 0.20f), ir / POINTS_PLEIN).coerceIn(0f, 1f)
        }
        // A row much unlike both its neighbours: a burst of noise.
        for (y in 1 until recues - 1) {
            var a = 0; var c = 0; var n = 0
            for (x in 0 until L) {
                val i = y * L + x
                a += abs(lum[i] - lum[i - L]); c += abs(lum[i] - lum[i + L]); n += abs(lum[i - L] - lum[i + L])
            }
            val saut = (minOf(a, c) - n / 2f).coerceAtLeast(0f) / L
            if (saut > SEUIL_SAUT) bruitRangee[y] = maxOf(bruitRangee[y], 0.8f)
        }
        // Streaks: rows smeared sideways, each unlike the next (noise drawn along the lines), over 4 rows.
        // Each pair of rows unlike (the median of three: one edge of the slide's own drawing is one pair only).
        for (y0 in 0 until recues - 4 step 2) {
            val vs = FloatArray(3); var hz = 0L
            for ((k, y) in (y0 + 1 until y0 + 4).withIndex()) {
                var v = 0L
                for (x in 1 until L) { val i = y * L + x; v += abs(lum[i] - lum[i - L]); hz += abs(lum[i] - lum[i - 1]) }
                vs[k] = v / (L - 1).toFloat()
            }
            vs.sort()
            val nv = vs[1]
            if (nv > 18f && nv > 2.6f * (hz / (3f * (L - 1)))) for (y in y0 until y0 + 4) bruitRangee[y] = maxOf(bruitRangee[y], ((nv - 18f) / 20f + 0.5f).coerceAtMost(1f))
        }
        for (y in 0 until recues) if (perdue[y]) bruitRangee[y] = 0f
        val abimee = BooleanArray(H) { y -> y < recues && (bruitRangee[y] >= 0.5f || perdue[y]) }
        val abimees = (0 until recues).sumOf { bruitRangee[it].toDouble() }.toFloat() / H
        val perdues = nPerdues / H.toFloat()
        val vert = if (recues > 0) vertTotal / (recues * L).toFloat() else 0f
        val glissements = glissements(lum, recues, abimee)

        val bave = bavure(r, g, b, recues)
        val penalite = (manque + perdues) * 100f + abimees * 110f + (glissements * 4).coerceAtMost(20) + bave * PENALITE_BAVE
        val note = (100f - penalite).roundToInt().coerceIn(0, 100)

        // Thumbnail: cells of brightness and colour, from the rows received and clean.
        val vignette = FloatArray(GL * GH * 3); val bonnes = BooleanArray(GH)
        for (cy in 0 until GH) {
            val y0 = cy * H / GH; val y1 = (cy + 1) * H / GH
            var ok = 0
            for (y in y0 until y1) if (y < recues && !abimee[y]) ok++
            bonnes[cy] = ok * 2 > (y1 - y0)
            for (cx in 0 until GL) {
                val x0 = cx * L / GL; val x1 = (cx + 1) * L / GL
                var sy = 0L; var sr = 0L; var sb = 0L; var n = 0
                for (y in y0 until y1) {
                    if (y >= recues || perdue[y] || (abimee[y] && ok > 0)) continue
                    for (x in x0 until x1) { val i = y * L + x; sy += lum[i]; sr += r[i] - lum[i]; sb += b[i] - lum[i]; n++ }
                }
                val k = (cy * GL + cx) * 3
                if (n > 0) { vignette[k] = sy / n.toFloat(); vignette[k + 1] = sr / n.toFloat(); vignette[k + 2] = sb / n.toFloat() }
            }
        }
        val sig = Planche.signature(px, w, h)
        return Analyse(sig, note, manque, abimees, vert, glissements, 0, vignette, bonnes, bave = bave,
            rangees = FloatArray(H) { y -> if (y < recues && !perdue[y]) bruitRangee[y] else 1f }, perdues = perdues)
    }

    /**
     * Colour smear, 0..1: each pair of colour channels has its edges (horizontal gradients) at the same
     * places in a clean picture. When they fit much better shifted by 2 pixels or more than in place, the
     * channels are shifted from each other: the picture is smudged, its text doubled in colours.
     * Only the gain over the fit in place counts: a plain picture or one of one colour says nothing.
     */
    private fun bavure(r: IntArray, g: IntArray, b: IntArray, recues: Int): Float {
        if (recues < 40) return 0f
        fun gain(a: IntArray, c: IntArray): Float {
            var meilleur = -2f; var decal = 0; var enPlace = 0f
            for (s in -MAX_DECAL..MAX_DECAL) {
                var sab = 0.0; var saa = 0.0; var sbb = 0.0
                for (y in 0 until recues step 2) for (x in MAX_DECAL + 1 until L - MAX_DECAL - 1) {
                    val i = y * L + x
                    val ga = (a[i + 1] - a[i - 1]).toDouble(); val gb = (c[i + s + 1] - c[i + s - 1]).toDouble()
                    sab += ga * gb; saa += ga * ga; sbb += gb * gb
                }
                // Edges at the same places, whatever their sign (red against green may go opposite ways).
                val cor = abs(sab / Math.sqrt(saa * sbb + 1.0)).toFloat()
                if (s == 0) enPlace = cor
                if (cor > meilleur) { meilleur = cor; decal = s }
            }
            return if (abs(decal) >= 2 && meilleur >= COR_BAVE_MIN) meilleur - enPlace else 0f
        }
        val g3 = maxOf(gain(r, g), gain(b, g), gain(r, b))
        return ((g3 - GAIN_BAVE_MIN) / GAIN_BAVE_PLEIN).coerceIn(0f, 1f)
    }

    /** Largest shift tried between colour channels, pixels. */
    private const val MAX_DECAL = 6
    /** Fit gain (correlation) from which the channels count as shifted, and the added gain for the full penalty. */
    private const val GAIN_BAVE_MIN = 0.1f
    /** The shifted fit must itself be real (a correlation this high). */
    private const val COR_BAVE_MIN = 0.2f
    private const val GAIN_BAVE_PLEIN = 0.20f
    /** Marks taken off a picture fully smudged. */
    private const val PENALITE_BAVE = 35f

    private fun rangeeVide(r: IntArray, g: IntArray, b: IntArray, y: Int): Boolean {
        val i0 = y * L
        var n = 0
        for (x in 0 until L) { val i = i0 + x; if (abs(r[i] - r[i0]) + abs(g[i] - g[i0]) + abs(b[i] - b[i0]) > 24) n++ }
        return n < L / 40 && r[i0] + g[i0] + b[i0] < 120
    }

    /**
     * Sideways jumps: blocks of 4 rows compared with the block above, the
     * shift that fits best; a jump when it is not 0 and fits much better,
     * on rows with something to compare (not a plain sky).
     */
    private fun glissements(lum: IntArray, recues: Int, abimee: BooleanArray): Int {
        val bloc = 4; val nb = recues / bloc
        if (nb < 3) return 0
        val profil = Array(nb) { k -> FloatArray(L) { x -> var s = 0; for (y in k * bloc until (k + 1) * bloc) s += lum[y * L + x]; s / bloc.toFloat() } }
        val sale = BooleanArray(nb) { k -> (k * bloc until (k + 1) * bloc).any { abimee[it] } }
        var sauts = 0
        for (k in 1 until nb) {
            if (sale[k] || sale[k - 1]) continue
            val a = profil[k - 1]; val c = profil[k]
            fun ecart(dx: Int): Float {
                var s = 0f; var n = 0
                for (x in 16 until L - 16) { s += abs(c[x] - a[x + dx]); n++ }
                return s / n
            }
            var relief = 0f
            for (x in 1 until L) relief += abs(c[x] - c[x - 1])
            relief /= L
            if (relief < 6f) continue
            val e0 = ecart(0)
            var meilleur = 0; var em = e0
            for (dx in -12..12) { if (dx == 0) continue; val e = ecart(dx); if (e < em) { em = e; meilleur = dx } }
            if (abs(meilleur) >= 3 && em < e0 * 0.45f && e0 > 12f) sauts++
        }
        return sauts
    }

    /** A pixel this far (R+G+B) from its neighbourhood's median is a speck. */
    private const val SEUIL_POINT = 150
    /** This share of specks in a row: nothing left of it. */
    private const val POINTS_PLEIN = 0.45f
    private const val SEUIL_SAUT = 28f

    // ------------------------------------------------------------ alike

    /**
     * How alike two pictures are, 0..1 (above [SEUIL]: one slide): the
     * share of thumbnail cells that match (brightness and colour within
     * [ECART_CASE]) over the rows good in both. A slight shift sideways and
     * any shift up or down are tried (a picture begun late, without its
     * header, is the slide's lower part at the top), at least a third of
     * the picture in common. Null when they have not that much to compare.
     */
    fun ressemblance(a: Analyse, b: Analyse): Float? = accord(a, b)?.first

    /** [ressemblance] and the shift up or down (thumbnail rows, + when [b] is lower) where it is best. */
    fun accord(a: Analyse, b: Analyse): Pair<Float, Int>? {
        var meilleur = -1f; var dyMeilleur = 0
        val va = a.vignette; val vb = b.vignette
        fun essaie(dy: Int) {
            var communes = 0
            for (y in 0 until GH) { val yb = y + dy; if (yb in 0 until GH && a.bonnes[y] && b.bonnes[yb]) communes++ }
            if (communes < MIN_RANGEES) return
            for (dx in -1..1) {
                var n = 0; var k = 0
                val x0 = maxOf(0, -dx); val x1 = minOf(GL, GL - dx)
                // Cells still to see: once even all of them matching would not reach the best so far, no use going on.
                var reste = communes * (x1 - x0)
                for (y in 0 until GH) {
                    val yb = y + dy
                    if (yb !in 0 until GH || !a.bonnes[y] || !b.bonnes[yb]) continue
                    for (x in x0 until x1) {
                        val i = (y * GL + x) * 3; val j = (yb * GL + x + dx) * 3
                        // Dark sky in both says nothing (every slide of a series has much of it).
                        if (va[i] < SOMBRE && vb[j] < SOMBRE) continue
                        n++
                        if (abs(va[i] - vb[j]) + 0.7f * (abs(va[i + 1] - vb[j + 1]) + abs(va[i + 2] - vb[j + 2])) <= ECART_CASE) k++
                    }
                    reste -= x1 - x0
                    if (k + reste < meilleur * (n + reste) - 0.01f) break
                }
                if (n > 0 && k + reste >= meilleur * (n + reste) - 0.01f) {
                    var r = k / n.toFloat()
                    // Pale pictures of different drawings, with a frame in common, agree within the tolerance almost
                    // everywhere: what tells them apart is the drawing, which a copy follows (even a noisy one) and
                    // another picture does not. It only takes off: of no use below the best so far.
                    if (r >= meilleur && n >= MIN_CASES && !memeDessin(a, b, dy, dx, n)) r *= 0.5f
                    if (r > meilleur || (r == meilleur && abs(dy) < abs(dyMeilleur))) { meilleur = r; dyMeilleur = dy }
                }
            }
        }
        // Every third shift, then round the best.
        for (dy in -GH / 2..GH / 2 step 3) essaie(dy)
        val c = dyMeilleur
        for (dy in c - 2..c + 2) if (dy != c && dy in -GH / 2..GH / 2) essaie(dy)
        return if (meilleur >= 0f) meilleur to dyMeilleur else null
    }

    /** Over the [n] cells compared at this shift, the brightness of [b] follows [a]'s. */
    private fun memeDessin(a: Analyse, b: Analyse, dy: Int, dx: Int, n: Int): Boolean {
        var sa = 0.0; var sb = 0.0; var saa = 0.0; var sbb = 0.0; var sab = 0.0
        for (y in 0 until GH) {
            val yb = y + dy
            if (yb !in 0 until GH || !a.bonnes[y] || !b.bonnes[yb]) continue
            for (x in maxOf(0, -dx) until minOf(GL, GL - dx)) {
                val u = a.vignette[(y * GL + x) * 3]; val v = b.vignette[(yb * GL + x + dx) * 3]
                if (u < SOMBRE && v < SOMBRE) continue
                sa += u; sb += v; saa += u.toDouble() * u; sbb += v.toDouble() * v; sab += u.toDouble() * v
            }
        }
        val va = n * saa - sa * sa; val vb = n * sbb - sb * sb
        return !(va > 0 && vb > 0 && (n * sab - sa * sb) / Math.sqrt(va * vb) < CORR_MIN)
    }

    /** Each thumbnail's number (see [Analyse.no]). */
    private val numeros = java.util.concurrent.atomic.AtomicInteger()

    /**
     * The likenesses already worked out, kept from one sorting to the next: a picture more costs its own
     * comparisons, not everybody's again (QO-100, 01/01/2027: 1,700 pictures, minutes of work at each one
     * received). Not for two threads at once.
     */
    class Accords {
        private var cles = LongArray(1 shl 12)
        private var parts = FloatArray(1 shl 12)
        private var decalages = ByteArray(1 shl 12)
        var taille = 0; private set

        /** [ClassementSstv.accord], from memory when known; a likeness below 0: nothing to compare. */
        fun accord(a: Analyse, b: Analyse): Pair<Float, Int>? {
            val k = a.no.toLong() shl 32 or b.no.toLong()
            var i = place(k)
            if (cles[i] != k) {
                val r = ClassementSstv.accord(a, b)
                if (taille >= MAX) { cles = LongArray(1 shl 12); parts = FloatArray(1 shl 12); decalages = ByteArray(1 shl 12); taille = 0 }
                else if (taille * 2 >= cles.size) agrandit()
                i = place(k)
                cles[i] = k; parts[i] = r?.first ?: -1f; decalages[i] = (r?.second ?: 0).toByte(); taille++
                return r
            }
            return if (parts[i] < 0f) null else parts[i] to decalages[i].toInt()
        }

        private fun place(k: Long): Int {
            val m = cles.size - 1
            var h = k * -7046029254386353131L; h = h xor (h ushr 32)
            var i = h.toInt() and m
            while (cles[i] != 0L && cles[i] != k) i = (i + 1) and m
            return i
        }

        private fun agrandit() {
            val c = cles; val p = parts; val d = decalages
            cles = LongArray(c.size * 2); parts = FloatArray(c.size * 2); decalages = ByteArray(c.size * 2)
            for (j in c.indices) if (c[j] != 0L) { val i = place(c[j]); cles[i] = c[j]; parts[i] = p[j]; decalages[i] = d[j] }
        }

        private companion object { const val MAX = 4_000_000 }
    }

    fun meme(a: Analyse, b: Analyse): Boolean = (ressemblance(a, b) ?: 0f) > SEUIL

    /**
     * A partial picture [a] is the top of [b] (both [w] wide, ARGB, rows from 0): its first [lignes] rows, in place, match
     * [b]'s — cells of 8×4 pixels, their brightness within [ECART_DEBUT] on average and following the same drawing
     * (correlation at least [CORR_DEBUT]). For a partial picture kept just before its whole copy (QO-100, 27/12/2026
     * 16:23: 67 rows, then the same picture whole, 8.6 grey levels apart): the same picture, twice. False when too
     * few rows to say ([MIN_LIGNES_DEBUT]) or a plain picture (nothing to compare).
     */
    fun memeDebut(a: IntArray, b: IntArray, w: Int, lignes: Int): Boolean {
        val h = minOf(lignes, a.size / w, b.size / w)
        if (h < MIN_LIGNES_DEBUT || w < 16) return false
        val ca = ArrayList<Double>(); val cb = ArrayList<Double>()
        // The first and last rows left out (a picture's start and a partial picture's last row are often torn).
        for (y0 in 2 until h - 2 - 3 step 4) for (x0 in 0 until w - 7 step 8) {
            var sa = 0.0; var sb = 0.0
            for (y in y0 until y0 + 4) for (x in x0 until x0 + 8) {
                val pa = a[y * w + x]; val pb = b[y * w + x]
                sa += ((pa shr 16) and 0xFF) * 0.299 + ((pa shr 8) and 0xFF) * 0.587 + (pa and 0xFF) * 0.114
                sb += ((pb shr 16) and 0xFF) * 0.299 + ((pb shr 8) and 0xFF) * 0.587 + (pb and 0xFF) * 0.114
            }
            ca += sa / 32; cb += sb / 32
        }
        val n = ca.size
        if (n < 16) return false
        val ma = ca.average(); val mb = cb.average()
        var e = 0.0; var sab = 0.0; var saa = 0.0; var sbb = 0.0
        for (k in 0 until n) { val u = ca[k] - ma; val v = cb[k] - mb; e += abs(ca[k] - cb[k]); sab += u * v; saa += u * u; sbb += v * v }
        if (saa < n * 25.0 || sbb < n * 25.0) return false
        return e / n <= ECART_DEBUT && sab / Math.sqrt(saa * sbb) >= CORR_DEBUT
    }

    /** [memeDebut]: rows needed, mean brightness difference allowed (grey levels), correlation needed. */
    const val MIN_LIGNES_DEBUT = 16
    const val ECART_DEBUT = 25.0
    const val CORR_DEBUT = 0.7

    /** Above this [ressemblance], one slide. */
    const val SEUIL = 0.6f
    /** Two cells match within this (brightness, plus colour ×0.7). */
    private const val ECART_CASE = 45f
    private const val SOMBRE = 40f
    /** Below this correlation of the cells' brightness, two pictures are not one slide. */
    private const val CORR_MIN = 0.4f
    /** Cells compared, at least, to judge by their correlation. */
    private const val MIN_CASES = 60
    /** Thumbnail rows in common, at least (a third of the picture). */
    private const val MIN_RANGEES = GH / 3

    // ------------------------------------------------------------ groups

    /** Where a slide's number comes from. */
    enum class Origine { MAIN, LU, ESTIME, AUCUNE }

    /** Copies of one slide, the best first. */
    data class Groupe(
        /** Stable name: the hand's group, else the earliest picture's name. */
        val id: String,
        val images: List<SstvMeta.SstvShot>,
        /** 1..[total], 0 unknown. */
        val diapo: Int = 0,
        val total: Int = 12,
        val origine: Origine = Origine.AUCUNE,
        /** Each picture's mark in the group (its own, less the top it lacks). */
        val notes: Map<String, Int> = emptyMap(),
        /** The series' number its pictures' footers say (the most of them), 0 none read. */
        val serie: Int = 0,
    ) {
        val meilleure: SstvMeta.SstvShot get() = images.first()
    }

    /**
     * The pictures put in groups, by satellite: those the hand put in a
     * group ([SstvMeta.SstvShot.groupe]) stay there; the others go with the
     * group they look like most (compared with its best few), else start
     * one. In each group the best mark first; groups by first reception.
     * Pictures not analysed go alone.
     */
    fun groupe(images: List<SstvMeta.SstvShot>, analyses: Map<String, Analyse>, accords: Accords = Accords()): List<Groupe> {
        class G(val id: String, val sat: String, val membres: ArrayList<SstvMeta.SstvShot> = ArrayList())
        val gs = ArrayList<G>()
        val note = { s: SstvMeta.SstvShot -> analyses[s.fileName]?.note ?: -1 }
        // What a picture was read « of » (12, 24), 0 when its slide is not read.
        val sur = { s: SstvMeta.SstvShot -> analyses[s.fileName]?.takeIf { it.lu > 0 }?.let { it.lecture?.sur ?: 12 } ?: 0 }
        for ((k, l) in images.filter { it.groupe.isNotBlank() }.groupBy { normalSat(it.satName) to it.groupe })
            gs += G(k.second, k.first, ArrayList(l))
        // The best pictures placed first: a group is judged on its clean copies.
        val libres = images.filter { it.groupe.isBlank() }.sortedWith(compareByDescending<SstvMeta.SstvShot> { note(it) }.thenBy { it.timeMs })
        for (s in libres) {
            val a = analyses[s.fileName]
            val sat = normalSat(s.satName)
            var choisi: G? = null; var mieux = SEUIL
            if (a != null) for (gr in gs) {
                // A picture put on its own by the hand keeps its group to itself.
                if (gr.sat != sat || gr.id.startsWith("seule-")) continue
                // The « /12 » series and the « /24 » one are two series: never one group.
                val surS = sur(s)
                if (surS > 0 && gr.membres.map(sur).firstOrNull { it > 0 }.let { it != null && it != surS }) continue
                val e = gr.membres.asSequence().mapNotNull { analyses[it.fileName] }.sortedByDescending { it.note }.take(4)
                    .mapNotNull { accords.accord(a, it)?.first }.maxOrNull() ?: continue
                if (e > mieux) { mieux = e; choisi = gr }
            }
            if (choisi != null) choisi.membres += s else gs += G("", sat, arrayListOf(s))
        }
        return gs.map { gr ->
            val notes = notesDuGroupe(gr.membres, analyses, accords)
            val tri = gr.membres.sortedWith(compareByDescending<SstvMeta.SstvShot> { notes[it.fileName] ?: -1 }.thenBy { it.timeMs })
            val (n, tot, o) = numero(tri, analyses)
            val serie = tri.mapNotNull { analyses[it.fileName]?.serie?.takeIf { k -> k > 0 } }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 0
            Groupe(gr.id.ifBlank { tri.minByOrNull { it.timeMs }!!.fileName }, tri, n, tot, o, notes, serie)
        }.let { enBlocs(it) }
    }

    /**
     * Each picture's mark in its group: its own, less what the others show
     * it lacks — a picture begun late (without its header) is the slide
     * moved up, its top lost: the rows it is moved by, off the mark.
     */
    private fun notesDuGroupe(l: List<SstvMeta.SstvShot>, analyses: Map<String, Analyse>, accords: Accords): Map<String, Int> {
        val an = l.mapNotNull { s -> analyses[s.fileName]?.let { s.fileName to it } }
        if (an.isEmpty()) return emptyMap()
        val ref = an.maxByOrNull { it.second.note }!!
        val dy = an.associate { (n, a) -> n to (if (n == ref.first) 0 else accords.accord(ref.second, a)?.second ?: 0) }
        // The best one may be the one moved: the shift most of them share is the slide's place.
        val zero = dy.values.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 0
        return an.associate { (n, a) ->
            val d = abs((dy[n] ?: 0) - zero)
            n to (a.note - d * 100 / GH).coerceIn(0, 100)
        }
    }

    /** The group's number: the hand's (the most said), else the footer read (twice, or once with none against). */
    private fun numero(l: List<SstvMeta.SstvShot>, analyses: Map<String, Analyse>): Triple<Int, Int, Origine> {
        l.filter { it.diapo > 0 }.groupingBy { it.diapo to (it.diapos.takeIf { t -> t > 0 } ?: 12) }.eachCount().maxByOrNull { it.value }
            ?.let { return Triple(it.key.first, it.key.second, Origine.MAIN) }
        // The slide and what it is of (« 3/12 », « 20/24 »): two series in one pass are told apart by their total.
        val lus = l.mapNotNull { s -> analyses[s.fileName]?.let { a -> a.lu.takeIf { n -> n > 0 }?.let { n -> n to (a.lecture?.sur ?: 12) } } }
            .groupingBy { it }.eachCount()
        val top = lus.maxByOrNull { it.value } ?: return Triple(0, 12, Origine.AUCUNE)
        val contre = lus.values.sum() - top.value
        return if (top.value > contre) Triple(top.key.first, top.key.second, Origine.LU) else Triple(0, 12, Origine.AUCUNE)
    }

    /**
     * The groups in blocks: the « /12 » series first, then the « /24 » one (a second series), each in
     * order of first reception. A group not numbered goes with the numbered one nearest to it in time.
     */
    fun enBlocs(l: List<Groupe>): List<Groupe> {
        if (l.isEmpty()) return l
        val t = { g: Groupe -> g.images.minOf { it.timeMs } }
        val num = l.filter { it.diapo > 0 && it.origine != Origine.AUCUNE }
        fun bloc(g: Groupe) = if (g.diapo > 0 && g.origine != Origine.AUCUNE) g.total
            else num.minByOrNull { Math.abs(t(it) - t(g)) }?.total ?: g.total
        return l.sortedWith(compareBy<Groupe>({ bloc(it) }, { t(it) }))
    }

    private fun normalSat(s: String) = s.uppercase().replace(Regex("[^A-Z0-9]"), "")

    /**
     * Groups not numbered given the number the time says ([HoraireDiapos]),
     * when all its pictures agree within [toleranceS]: an estimate, shown so.
     */
    fun estime(groupes: List<Groupe>, horaire: HoraireDiapos.Modele?, debutDe: (SstvMeta.SstvShot) -> Long,
               toleranceS: Double = 40.0): List<Groupe> {
        if (horaire == null) return groupes
        return groupes.map { g ->
            if (g.origine != Origine.AUCUNE) return@map g
            val n = g.images.map { HoraireDiapos.diapoA(horaire, debutDe(it), toleranceS) }
            val d = n.firstOrNull() ?: 0
            if (d > 0 && n.all { it == d }) g.copy(diapo = d, total = horaire.nb, origine = Origine.ESTIME) else g
        }
    }

    /** When a picture began: its time is when it was saved (the end), less what it lasted. */
    fun debut(s: SstvMeta.SstvShot, a: Analyse? = null): Long {
        val m = SstvMode.byName(s.mode)
        val d = if (m != null) (SstvEncoder.seconds(m) * 1000).toLong() else (HoraireDiapos.DUREE_S * 1000).toLong()
        val part = if (a != null) 1f - a.manque else 1f
        return s.timeMs - (d * part).toLong()
    }

    /**
     * The anchors of the timetable: each picture of a numbered group (by hand
     * or read), whole ones only (the start of a picture stopped early is
     * not sure), the copies decoded again from a recording left out.
     */
    fun reperes(groupes: List<Groupe>, analyses: Map<String, Analyse>): List<HoraireDiapos.Repere> =
        groupes.filter { it.diapo > 0 && (it.origine == Origine.MAIN || it.origine == Origine.LU) }.flatMap { g ->
            g.images.filter { it.complete && it.timeMs > 0 && (analyses[it.fileName]?.manque ?: 0f) < 0.02f }
                .distinctBy { it.timeMs / 20_000L }
                .map { HoraireDiapos.Repere(debut(it, analyses[it.fileName]), g.diapo) }
        }

    /** The best picture of each group (for the sheet): their names. */
    fun meilleures(groupes: List<Groupe>): List<String> = groupes.map { it.meilleure.fileName }

    /**
     * A slide's badge on a thumbnail: « 2/12 » read on the footer, « 2/12✎ »
     * set by hand, « ≈2/12 » estimated from the timetable; "" none.
     */
    fun badge(diapo: Int, total: Int, origine: Origine): String = when {
        diapo <= 0 || origine == Origine.AUCUNE -> ""
        origine == Origine.MAIN -> "$diapo/$total✎"
        origine == Origine.ESTIME -> "≈$diapo/$total"
        else -> "$diapo/$total"
    }

    /** [Origine] as the pages name it: « main », « lu », « estime », "". */
    fun code(o: Origine): String = when (o) { Origine.MAIN -> "main"; Origine.LU -> "lu"; Origine.ESTIME -> "estime"; Origine.AUCUNE -> "" }

    /** [a] with what the footer reading found: the slide, the series' number. */
    fun avecLu(a: Analyse, lu: Int, serie: Int = 0, l: LectureDiapo.Lecture? = null): Analyse =
        Analyse(a.signature, a.note, a.manque, a.abimees, a.vert, a.glissements, lu, a.vignette, a.bonnes, serie, l ?: a.lecture, a.bave, a.rangees, a.perdues, a.no)

    /** [a] with [l]. */
    fun avecLu(a: Analyse, l: LectureDiapo.Lecture): Analyse = avecLu(a, l.diapo, l.serie, l)
}
