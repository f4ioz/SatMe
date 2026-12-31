/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.sstv.CompositionSstv
import fr.f4ioz.satcombo.sstv.CompositionSstv.Composition
import fr.f4ioz.satcombo.sstv.CompositionSstv.Incrust
import fr.f4ioz.satcombo.sstv.IndicatifSstv
import fr.f4ioz.satcombo.sstv.SstvMode
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.font.TextLayout
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage

/**
 * The one drawing of an SSTV composition ([CompositionSstv]): the page's preview, the queue's pictures and what the
 * Pluto, the bladeRF or the rig send all come from [final]. The background cropped to the mode's frame, the
 * thumbnail and the logo, the frame, the texts (outlined, so they read on any picture), then the callsign band every
 * transmission carries ([IndicatifSstv]). [sources] reads a source (« mire », « recue:… », « collee:… », a file…).
 */
object RenduSstvPc {

    /** The composition alone, at [m]'s size (no callsign band). */
    fun compose(c: Composition, m: SstvMode, v: CompositionSstv.Valeurs, sources: (String, Int, Int) -> BufferedImage?): BufferedImage {
        val w = m.width; val h = m.height
        val r = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = r.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.color = Color(c.fond.couleur); g.fillRect(0, 0, w, h)
            val fond = if (c.fond.src == "uni") null else runCatching { sources(c.fond.src, w, h) }.getOrNull()
            if (fond != null) {
                val (x, y, rw, rh) = CompositionSstv.recadrage(fond.width, fond.height, w, h, c.fond.zoom, c.fond.cx, c.fond.cy).toList()
                g.drawImage(fond, 0, 0, w, h, x, y, x + rw, y + rh, null)
            }
            c.vignette?.let { incruste(g, it, w, h, sources) }
            c.logo?.let { incruste(g, it, w, h, sources) }
            c.cadre?.let { k ->
                g.color = Color(k.couleur)
                val e = k.epaisseur
                g.fillRect(0, 0, w, e); g.fillRect(0, h - e, w, e); g.fillRect(0, 0, e, h); g.fillRect(w - e, 0, e, h)
            }
            for (t in c.textes) texte(g, CompositionSstv.remplace(t.t, c, v), t, w, h)
        } finally { g.dispose() }
        return r
    }

    private fun incruste(g: Graphics2D, i: Incrust, w: Int, h: Int, sources: (String, Int, Int) -> BufferedImage?) {
        if (i.src.isBlank()) return
        val b = runCatching { sources(i.src, w, h) }.getOrNull() ?: return
        val dw = Math.round(i.l * w).toInt().coerceIn(4, w)
        val dh = Math.round(dw.toDouble() * b.height / b.width).toInt().coerceIn(4, h)
        val x = Math.round(i.x * w).toInt().coerceIn(0, w - dw); val y = Math.round(i.y * h).toInt().coerceIn(0, h - dh)
        g.drawImage(b, x, y, dw, dh, null)
        if (i.bord) { g.color = Color.WHITE; g.stroke = BasicStroke(2f); g.drawRect(x, y, dw - 1, dh - 1) }
    }

    /** The text's font for a line [px] high. */
    fun police(px: Int): Font = Font(Font.SANS_SERIF, Font.BOLD, px.coerceAtLeast(6))

    private fun texte(g: Graphics2D, s: String, t: CompositionSstv.Texte, w: Int, h: Int) {
        if (s.isBlank()) return
        val px = Math.round(t.h * h).toInt().coerceAtLeast(6)
        val f = police(px)
        val l = TextLayout(s, f, g.fontRenderContext)
        // Top-left corner at (x, y): the ascent below it.
        val x = (t.x * w).toFloat(); val y = (t.y * h).toFloat() + l.ascent
        val forme = l.getOutline(AffineTransform.getTranslateInstance(x.toDouble(), y.toDouble()))
        if (t.contour) {
            g.color = Color(0, 0, 0)
            g.stroke = BasicStroke(maxOf(2f, px / 7f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(forme)
        }
        g.color = Color(t.couleur); g.fill(forme)
    }

    /** What is sent: the composition at [m]'s size with the callsign band over its top (RGB pixels). */
    fun final(c: Composition, m: SstvMode, v: CompositionSstv.Valeurs, sources: (String, Int, Int) -> BufferedImage?): IntArray =
        IndicatifSstv.incruste(EmissionSstvPc.pixels(compose(c, m, v, sources)), m.width, m.height, v.moi.trim().uppercase())

    fun png(px: IntArray, w: Int, h: Int): ByteArray {
        val b = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        b.setRGB(0, 0, w, h, px, 0, w)
        return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(b, "png", it) }.toByteArray()
    }
}
