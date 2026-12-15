/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.awt.AlphaComposite
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File

/**
 * A picture or a logo laid over the journal's films (videos, GIFs, pictures), chosen by the user: kept as one PNG
 * in the data folder ([enregistre]), drawn on every frame and card at the place, the width and the opacity asked.
 */
object LogoFilmPc {
    /** The picture and where it goes: shares of the free room (x, y: 0 left/top, 1 right/bottom), of the frame's width (l), opacity. */
    class Logo(val image: BufferedImage, val x: Float, val y: Float, val l: Float, val opacite: Float)

    /** The kept picture is at most this many pixels on its longer side. */
    const val COTE_MAX = 1024
    const val L_MIN = 0.03f
    const val L_MAX = 0.6f

    /** The rectangle (px: left, top, width, height) of a picture [iw]×[ih] in a frame [w]×[h]; null when it has no size. */
    fun rect(iw: Int, ih: Int, x: Float, y: Float, l: Float, w: Float, h: Float): FloatArray? {
        if (iw <= 0 || ih <= 0 || w <= 0f || h <= 0f) return null
        var lw = l.coerceIn(L_MIN, L_MAX) * w
        var lh = lw * ih / iw
        // Never taller than the frame: a tall picture is brought down.
        if (lh > h) { lh = h; lw = lh * iw / ih }
        return floatArrayOf(x.coerceIn(0f, 1f) * maxOf(0f, w - lw), y.coerceIn(0f, 1f) * maxOf(0f, h - lh), lw, lh)
    }

    fun dessine(g: Graphics2D, lg: Logo, w: Float, h: Float) {
        val r = rect(lg.image.width, lg.image.height, lg.x, lg.y, lg.l, w, h) ?: return
        val avant = g.composite
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, lg.opacite.coerceIn(0f, 1f))
        g.drawImage(lg.image, Math.round(r[0]), Math.round(r[1]), Math.round(r[2]), Math.round(r[3]), null)
        g.composite = avant
    }

    /** A copy of [b] with the logo over it ([b] itself may be a picture kept and drawn again: it is never drawn on twice). */
    fun sur(b: BufferedImage, lg: Logo?): BufferedImage {
        if (lg == null) return b
        val c = BufferedImage(b.width, b.height, BufferedImage.TYPE_INT_RGB)
        val g = c.createGraphics()
        try { g.drawImage(b, 0, 0, null); dessine(g, lg, b.width.toFloat(), b.height.toFloat()) } finally { g.dispose() }
        return c
    }

    /**
     * Reads the user's file (PNG, JPEG, GIF, BMP…) and keeps it as a PNG at [dest], its alpha kept, brought down to [COTE_MAX]:
     * null when kept, else why not (not a picture).
     */
    fun enregistre(source: File, dest: File): String? {
        val img = runCatching { javax.imageio.ImageIO.read(source) }.getOrNull() ?: return "image"
        if (img.width < 1 || img.height < 1) return "image"
        val k = minOf(1.0, COTE_MAX.toDouble() / maxOf(img.width, img.height))
        val w = Math.max(1, Math.round(img.width * k).toInt()); val h = Math.max(1, Math.round(img.height * k).toInt())
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.drawImage(img, 0, 0, w, h, null)
        } finally { g.dispose() }
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        if (!javax.imageio.ImageIO.write(out, "png", tmp)) return "image"
        if (!tmp.renameTo(dest)) { dest.delete(); if (!tmp.renameTo(dest)) return "image" }
        // The untouched picture is kept beside it: the background removal and the trimming start from it, so they can be undone.
        runCatching { dest.copyTo(origine(dest), overwrite = true) }
        return null
    }

    /** Where the untouched copy of the kept picture [dest] lives. */
    fun origine(dest: File) = File(dest.parentFile, dest.nameWithoutExtension + "-orig.png")

    /**
     * What is done to the picture, never destructively (always computed from the original):
     * [rogner] trims the transparent or uniform margins, [fond] makes the background transparent
     * ([tol] 0..100 the colour tolerance, [pipette] an RGB colour chosen by the user, else the one found on the edges).
     */
    class Reglages(val rogner: Boolean = false, val fond: Boolean = false, val tol: Int = 20, val pipette: Int? = null)

    private const val ALPHA_VIDE = 8

    private fun dist(a: Int, b: Int): Double {
        val dr = ((a shr 16) and 255) - ((b shr 16) and 255); val dg = ((a shr 8) and 255) - ((b shr 8) and 255); val db = (a and 255) - (b and 255)
        return Math.sqrt((dr * dr + dg * dg + db * db).toDouble())
    }

    private fun argb(img: BufferedImage): BufferedImage {
        if (img.type == BufferedImage.TYPE_INT_ARGB) return img
        val c = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_ARGB)
        val g = c.createGraphics(); try { g.drawImage(img, 0, 0, null) } finally { g.dispose() }
        return c
    }

    /** The most frequent opaque colour (RGB, 5 bits per channel then the real first one met) on the edges, null when the edges are transparent. */
    fun couleurDuFond(img: BufferedImage): Int? {
        val w = img.width; val h = img.height
        val n = HashMap<Int, IntArray>() // quantised -> [count, first rgb]
        var vides = 0; var tot = 0
        fun vu(x: Int, y: Int) {
            val p = img.getRGB(x, y); tot++
            if ((p ushr 24) < ALPHA_VIDE) { vides++; return }
            val rgb = p and 0xFFFFFF; val q = ((rgb shr 3) and 0x1F1F1F)
            val e = n.getOrPut(q) { intArrayOf(0, rgb) }; e[0]++
        }
        for (x in 0 until w) { vu(x, 0); vu(x, h - 1) }
        for (y in 1 until h - 1) { vu(0, y); vu(w - 1, y) }
        if (vides * 2 > tot) return null // already cut out
        return n.values.maxByOrNull { it[0] }?.get(1)
    }

    /**
     * Makes the background transparent: from every edge pixel close to [couleur] (null: the colour found on the edges), the
     * area is spread (flood fill, 4 neighbours) over the pixels within [tol] % of the colour range; the edge of what is kept is
     * softened over about one pixel. A picture already cut out (transparent edges) is returned unchanged unless a colour is given.
     */
    fun enleveFond(src: BufferedImage, tol: Int, couleur: Int? = null): BufferedImage {
        val img = argb(src); val w = img.width; val h = img.height
        val ref = couleur ?: couleurDuFond(img) ?: return src
        val seuil = tol.coerceIn(0, 100) / 100.0 * 441.7
        val px = IntArray(w * h); img.getRGB(0, 0, w, h, px, 0, w)
        fun proche(i: Int): Boolean { val p = px[i]; return (p ushr 24) < ALPHA_VIDE || dist(p, ref) <= seuil }
        val retire = BooleanArray(w * h)
        val pile = IntArray(w * h); var sp = 0
        fun pousse(i: Int) { if (!retire[i] && proche(i)) { retire[i] = true; pile[sp++] = i } }
        for (x in 0 until w) { pousse(x); pousse((h - 1) * w + x) }
        for (y in 0 until h) { pousse(y * w); pousse(y * w + w - 1) }
        while (sp > 0) {
            val i = pile[--sp]; val x = i % w; val y = i / w
            if (x > 0) pousse(i - 1); if (x < w - 1) pousse(i + 1); if (y > 0) pousse(i - w); if (y < h - 1) pousse(i + w)
        }
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val res = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (retire[i]) { res[i] = 0; continue }
            // Share of removed pixels in the 3×3 neighbourhood: kept pixels next to the background get a softer alpha.
            var k = 0; var m = 0
            for (dy in -1..1) for (dx in -1..1) {
                val xx = x + dx; val yy = y + dy
                if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                m++; if (retire[yy * w + xx]) k++
            }
            val p = px[i]
            val a = Math.round((p ushr 24) * (1.0 - 0.5 * k / m)).toInt()
            res[i] = (a shl 24) or (p and 0xFFFFFF)
        }
        out.setRGB(0, 0, w, h, res, 0, w)
        return out
    }

    /** Cuts the transparent or uniform-coloured margins ([tolerance] on the colour); the picture itself when there is nothing to cut or nothing left. */
    fun rogne(src: BufferedImage, tolerance: Int = 12): BufferedImage {
        val img = argb(src); val w = img.width; val h = img.height
        val ref = couleurDuFond(img) // null: the margins are transparent
        fun vide(x: Int, y: Int): Boolean {
            val p = img.getRGB(x, y)
            return if (ref == null) (p ushr 24) < ALPHA_VIDE else (p ushr 24) < ALPHA_VIDE || dist(p, ref) <= tolerance
        }
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) if (!vide(x, y)) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y }
        if (x1 < 0 || (x0 == 0 && y0 == 0 && x1 == w - 1 && y1 == h - 1)) return src
        val out = BufferedImage(x1 - x0 + 1, y1 - y0 + 1, BufferedImage.TYPE_INT_ARGB)
        out.setRGB(0, 0, out.width, out.height, img.getRGB(x0, y0, out.width, out.height, null, 0, out.width), 0, out.width)
        return out
    }

    /** The original with the settings applied (background first, then the trimming). */
    fun traite(orig: BufferedImage, r: Reglages): BufferedImage {
        var b = orig
        if (r.fond) b = enleveFond(b, r.tol, r.pipette)
        if (r.rogner) b = rogne(b)
        return b
    }

    /** Rewrites the kept picture [dest] from its original with [r]; false when there is no picture. */
    fun applique(dest: File, r: Reglages): Boolean {
        val o = origine(dest).let { if (it.isFile) it else dest }
        val img = runCatching { javax.imageio.ImageIO.read(o) }.getOrNull() ?: return false
        val out = argb(traite(img, r))
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        if (!javax.imageio.ImageIO.write(out, "png", tmp)) return false
        if (!tmp.renameTo(dest)) { dest.delete(); if (!tmp.renameTo(dest)) return false }
        return true
    }

    /** The logo asked by the request's words ([p]: « logo » 1, « logoX », « logoY », « logoL », « logoO »), from the kept file [f]; null when not asked or none kept. */
    fun depuis(p: (String) -> String, f: File): Logo? {
        if (p("logo") != "1" || !f.isFile) return null
        val img = runCatching { javax.imageio.ImageIO.read(f) }.getOrNull() ?: return null
        return Logo(img, p("logoX").toFloatOrNull() ?: 0.97f, p("logoY").toFloatOrNull() ?: 0.04f,
            (p("logoL").toFloatOrNull() ?: 0.14f).coerceIn(L_MIN, L_MAX), (p("logoO").toFloatOrNull() ?: 0.85f).coerceIn(0f, 1f))
    }
}
