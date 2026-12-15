/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.JournalFt
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * The FT4/FT8 waterfall of the journal's videos, as the page draws it over the replay: the recording's last 46 seconds at the frame's
 * time, the newest at the top, the slots' edges and their times, and the callsigns of the pass's decodes written at their audio
 * frequency in the slot they sent in ([CascadeJournal] gives the rows).
 */
object CascadeVideoPc {
    /** One recording's rows and when it started (UTC ms). */
    class Piece(val origine: Long, val lignes: CascadeJournal.Lignes)
    /** Where it is: shares of the free room (left, top) and of the view (width, height), as the page keeps them. */
    class Place(val x: Float, val y: Float, val l: Float, val h: Float)

    private const val VUE_MS = 46_000L
    private val FOND = Color(5, 7, 13)
    private val BORD = Color(63, 224, 200)
    private val PALETTE: IntArray = run {
        val arr = arrayOf(intArrayOf(5, 7, 13), intArrayOf(20, 40, 110), intArrayOf(30, 160, 170), intArrayOf(240, 200, 60), intArrayOf(255, 255, 230))
        IntArray(256) { i ->
            val v = i / 255.0 * 4; val k = minOf(3, v.toInt()); val f = v - k
            val c = IntArray(3) { n -> Math.round(arr[k][n] + (arr[k + 1][n] - arr[k][n]) * f).toInt() }
            (c[0] shl 16) or (c[1] shl 8) or c[2]
        }
    }
    private fun hm(t: Long) = SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(t))

    /** The panel's rectangle (px) in a view [w]×[h]. */
    fun rect(p: Place, w: Float, h: Float): FloatArray {
        val lw = p.l.coerceIn(0.18f, 1f) * w; val lh = p.h.coerceIn(0.12f, 1f) * h
        return floatArrayOf(p.x.coerceIn(0f, 1f) * maxOf(0f, w - lw), p.y.coerceIn(0f, 1f) * maxOf(0f, h - lh), lw, lh)
    }

    fun dessine(g: Graphics2D, pieces: List<Piece>, ft: List<JournalFt.Decode>, p: Place, t: Long, w: Float, h: Float, moi: String, qsos: Set<String>) {
        val piece = pieces.lastOrNull { it.origine <= t } ?: return
        val c = piece.lignes
        val (px, py, pl, ph) = rect(p, w, h).let { listOf(it[0], it[1], it[2], it[3]) }
        val avant = g.composite; val clip = g.clip
        g.color = FOND; g.fill(RoundRectangle2D.Float(px, py, pl, ph, 10f, 10f))
        g.clipRect(px.toInt(), py.toInt(), Math.ceil(pl.toDouble()).toInt(), Math.ceil(ph.toDouble()).toInt())
        val k1 = Math.floor((t - piece.origine) / c.pasMs).toInt().coerceAtMost(c.nb - 1)
        val k0 = Math.max(0, Math.ceil((t - VUE_MS - piece.origine) / c.pasMs).toInt())
        val n = k1 - k0 + 1
        if (n > 0) {
            val img = BufferedImage(c.colonnes, n, BufferedImage.TYPE_INT_RGB)
            for (r in 0 until n) { val k = k1 - r; for (q in 0 until c.colonnes) img.setRGB(q, r, PALETTE[c.donnees[k * c.colonnes + q].toInt() and 0xFF]) }
            g.drawImage(img, px.toInt(), py.toInt(), pl.toInt(), Math.round((n * c.pasMs / VUE_MS * ph).toFloat()), null)
        }
        fun y(tt: Long) = py + (t - tt).toFloat() / VUE_MS * ph
        fun x(hz: Int) = px + (hz - c.basse).toFloat() / (c.haute - c.basse) * pl
        val u = minOf(pl / 360f, ph / 240f).coerceIn(0.9f, 2.4f)
        val fPetit = Font(Font.SANS_SERIF, Font.PLAIN, 1).deriveFont(10f * u)
        val fGras = Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(11f * u)
        val fts = if (ft.isNotEmpty()) JournalFt.dureeTranche(ft[0].mode) else 7_500L
        g.font = fPetit
        var tt = Math.floorDiv(t, fts) * fts
        while (tt > t - VUE_MS) {
            val yy = y(tt)
            g.color = Color(232, 240, 247, 80)
            g.stroke = java.awt.BasicStroke(1f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_MITER, 10f, floatArrayOf(4f, 4f), 0f)
            g.draw(java.awt.geom.Line2D.Float(px, yy, px + pl, yy)); g.stroke = java.awt.BasicStroke(1f)
            g.color = if (Math.floorDiv(tt, fts) % 2L == 0L) Color(0x3FE0C8) else Color(0xFFB454)
            val s = hm(tt); g.drawString(s, px + pl - g.fontMetrics.stringWidth(s) - 4f * u, yy - 2f * u)
            tt -= fts
        }
        g.font = fGras
        val fm = g.fontMetrics; val pris = ArrayList<FloatArray>()
        for (d in ft) {
            val tl = d.tMs + JournalFt.dureeTranche(d.mode) * 85 / 100
            if (tl > t || tl < t - VUE_MS) continue
            val ind = d.appelant?.takeIf { it.isNotBlank() } ?: continue
            val xx = x(d.hz); val lw = fm.stringWidth(ind) + 6f * u; var yy = y(tl)
            while (pris.any { Math.abs(it[1] - yy) < 14f * u && xx < it[0] + it[2] && it[0] < xx + lw }) yy += 14f * u
            pris.add(floatArrayOf(xx, yy, lw))
            if (yy < py + 10f * u || yy > py + ph) continue
            g.color = Color(5, 7, 13, 190); g.fill(java.awt.geom.Rectangle2D.Float(xx - 2f, yy - 11f * u, lw, 14f * u))
            g.color = when { JournalFt.pourMoi(d, moi) -> PanneauFtPc.MOI; JournalFt.avecQso(d, qsos) -> PanneauFtPc.QSO; JournalFt.estCq(d) -> PanneauFtPc.CQ; else -> PanneauFtPc.TEXTE }
            g.drawString(ind, xx + 1f, yy)
        }
        g.font = fPetit; g.color = BORD
        g.drawString("FT4/FT8 · " + hm(t), px + 6f * u, py + 13f * u)
        g.clip = clip; g.composite = avant
        g.color = Color(BORD.red, BORD.green, BORD.blue, 140); g.stroke = java.awt.BasicStroke(maxOf(1f, u))
        g.draw(RoundRectangle2D.Float(px, py, pl, ph, 10f, 10f))
    }
}
