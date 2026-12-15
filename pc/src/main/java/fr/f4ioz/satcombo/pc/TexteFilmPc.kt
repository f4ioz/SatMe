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
import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import org.json.JSONArray
import org.json.JSONObject

/**
 * Free texts written by the user over the journal's films, to describe them: each one has its place (the centre of its
 * box, shares of the frame: 0 left/top, 1 right/bottom), a size (share of the frame's height), a colour and a dark
 * band behind it for reading. Sent by the page as one JSON list (« txt »), drawn on every frame and card.
 */
object TexteFilmPc {
    class Texte(val texte: String, val x: Float, val y: Float, val taille: Float, val couleur: Int, val fond: Boolean)

    const val MAX_TEXTES = 20
    const val MAX_CARS = 300
    const val TAILLE_MIN = 0.02f
    const val TAILLE_MAX = 0.2f
    /** A text is never wider than this share of the frame: longer lines go on the next one. */
    const val LARGEUR_MAX = 0.9f

    /** The texts of the page's JSON list; the empty ones and the broken entries are left out. */
    fun depuis(json: String): List<Texte> {
        if (json.isBlank()) return emptyList()
        val a = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Texte>()
        for (i in 0 until minOf(a.length(), MAX_TEXTES)) {
            val o = a.optJSONObject(i) ?: continue
            val t = o.optString("t", "").replace('\r', '\n').trim().take(MAX_CARS)
            if (t.isEmpty()) continue
            val c = o.optString("c", "FFFFFF").removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16) ?: 0xFFFFFF
            out += Texte(t, o.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f), o.optDouble("y", 0.85).toFloat().coerceIn(0f, 1f),
                o.optDouble("s", 0.05).toFloat().coerceIn(TAILLE_MIN, TAILLE_MAX), c, o.optBoolean("f", true))
        }
        return out
    }

    /** The same list as JSON, as the page sends it. */
    fun versJson(l: List<Texte>): String = JSONArray().also { a ->
        for (t in l) a.put(JSONObject().put("t", t.texte).put("x", t.x.toDouble()).put("y", t.y.toDouble()).put("s", t.taille.toDouble())
            .put("c", "%06X".format(t.couleur and 0xFFFFFF)).put("f", t.fond))
    }.toString()

    fun dessine(g: Graphics2D, l: List<Texte>, w: Int, h: Int) {
        for (t in l) dessine(g, t, w, h)
    }

    private fun dessine(g: Graphics2D, t: Texte, w: Int, h: Int) {
        val px = (t.taille * h).coerceAtLeast(6f)
        g.font = RenduPc.police(10f).deriveFont(java.awt.Font.BOLD, px)
        val fm = g.fontMetrics
        val pad = px * 0.35f
        val ls = SousTitresPc.lignes(t.texte, fm, LARGEUR_MAX * w - 2 * pad)
        if (ls.isEmpty()) return
        val bl = ls.maxOf { fm.stringWidth(it) } + 2 * pad
        val bh = fm.height * ls.size + 2 * pad
        // The box is centred on the point asked, kept inside the frame.
        val bx = (t.x * w - bl / 2f).coerceIn(0f, maxOf(0f, w - bl))
        val by = (t.y * h - bh / 2f).coerceIn(0f, maxOf(0f, h - bh))
        val avant = g.composite
        g.composite = AlphaComposite.SrcOver
        if (t.fond) { g.color = Color(0, 0, 0, 150); g.fill(RoundRectangle2D.Float(bx, by, bl, bh, pad * 1.4f, pad * 1.4f)) }
        ls.forEachIndexed { i, s ->
            val lx = bx + (bl - fm.stringWidth(s)) / 2f
            val ly = by + pad + fm.ascent + i * fm.height
            // A thin dark outline keeps it readable without the band too.
            if (!t.fond) { g.color = Color(0, 0, 0, 200); val d = maxOf(1f, px / 18f)
                for ((dx, dy) in listOf(-d to 0f, d to 0f, 0f to -d, 0f to d)) g.drawString(s, lx + dx, ly + dy) }
            g.color = Color(t.couleur or (0xFF shl 24), true); g.drawString(s, lx, ly)
        }
        g.composite = avant
    }

    /** A copy of [b] with the texts over it (never drawn on [b] itself, which may be a card kept and drawn again). */
    fun sur(b: BufferedImage, l: List<Texte>): BufferedImage {
        if (l.isEmpty()) return b
        val c = BufferedImage(b.width, b.height, BufferedImage.TYPE_INT_RGB)
        val g = RenduPc.g2(c)
        try { g.drawImage(b, 0, 0, null); dessine(g, l, b.width, b.height) } finally { g.dispose() }
        return c
    }
}
