/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D

/**
 * The trio of mascots, Gamma, Kepler and Doppler, redrawn with Java2D from the drawings of the F4IOZ site (mascottes.js:
 * the same shapes and colours, in the same 64-unit square), for the key box's waiting screen.
 * Our own characters: no licence to carry.
 */
object MascottesBoitier {
    enum class Qui { GAMMA, KEPLER, DOPPLER }
    enum class Humeur { NEUTRE, CONTENT, REFLECHIT, SURPRIS, RIT, DORT, CLIN, OUPS }

    private val OR = Color(0xFFC94D); private val ROSE = Color(0xFF6FAE); private val VISAGE = Color(0x0B1730)
    private val GAMMA = Color(0x4FC3FF); private val GAMMA_BORD = Color(0x2A7FAF)
    private val KEPLER = Color(0xF2B544); private val KEPLER_BORD = Color(0xB07A1A); private val PANNEAU = Color(0x2D4FA8); private val PANNEAU_LIGNE = Color(0x8FB0FF)
    private val DOPPLER = Color(0xFF7A59); private val DOPPLER_BORD = Color(0xC24E33); private val CASQUE = Color(0x2B2F45)
    val BLEU = Color(0x4F8BFF); val ROUGE = Color(0xFF5A5A)

    private fun trait(g: Graphics2D, c: Color, w: Float, s: java.awt.Shape) { g.color = c; g.stroke = BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(s) }
    private fun plein(g: Graphics2D, c: Color, s: java.awt.Shape) { g.color = c; g.fill(s) }
    private fun q(x: Double, y: Double, cx: Double, cy: Double, x2: Double, y2: Double) = Path2D.Double().also { it.moveTo(x, y); it.quadTo(cx, cy, x2, y2) }

    private fun yeux(g: Graphics2D, x: Double, y: Double, ecart: Double, rx: Double, ry: Double, h: Humeur, pupille: Color = VISAGE) {
        val gx = x - ecart / 2; val dx = x + ecart / 2
        fun ouvert(cx: Double, k: Double = 1.0) {
            plein(g, Color.WHITE, Ellipse2D.Double(cx - rx * k, y - ry * k, 2 * rx * k, 2 * ry * k))
            plein(g, pupille, Ellipse2D.Double(cx + rx * .35 - rx * .34, y - ry * .4 - rx * .34, rx * .68, rx * .68))
        }
        fun arc(cx: Double) = trait(g, Color.WHITE, 1.8f, q(cx - rx - .6, y + .8, cx - rx - .6 + rx + .6, y + .8 - ry * 1.5, cx - rx - .6 + 2 * rx + 1.2, y + .8))
        fun ferme(cx: Double) = trait(g, Color.WHITE, 1.8f, q(cx - rx - .4, y, cx - rx - .4 + rx + .4, y + ry * .9, cx - rx - .4 + 2 * rx + .8, y))
        fun enHaut(cx: Double) { plein(g, Color.WHITE, Ellipse2D.Double(cx - rx, y - ry, 2 * rx, 2 * ry)); plein(g, pupille, Ellipse2D.Double(cx + rx * .3 - rx * .5, y - ry * .45 - rx * .5, rx, rx)) }
        when (h) {
            Humeur.RIT -> { arc(gx); arc(dx) }
            Humeur.DORT -> { ferme(gx); ferme(dx) }
            Humeur.CLIN -> { ouvert(gx); arc(dx) }
            Humeur.SURPRIS -> { ouvert(gx, 1.25); ouvert(dx, 1.25) }
            Humeur.REFLECHIT -> { enHaut(gx); enHaut(dx) }
            else -> { ouvert(gx); ouvert(dx) }
        }
    }

    private fun bouche(g: Graphics2D, x: Double, y: Double, s: Double, h: Humeur, encre: Color = OR) {
        fun p(dx: Double, dy: Double) = doubleArrayOf(x + dx * s, y + dy * s)
        when (h) {
            Humeur.CONTENT -> { val a = p(-8.0, -2.0); trait(g, encre, 2.4f, q(a[0], a[1], a[0] + 8 * s, a[1] + 9 * s, a[0] + 16 * s, a[1])) }
            Humeur.CLIN -> { val a = p(-7.0, -1.0); trait(g, encre, 2.4f, q(a[0], a[1], a[0] + 8 * s, a[1] + 7 * s, a[0] + 14 * s, a[1] - 3 * s)) }
            Humeur.RIT -> {
                val a = p(-8.0, -2.0); val f = Path2D.Double(); f.moveTo(a[0], a[1]); f.lineTo(a[0] + 16 * s, a[1])
                f.quadTo(a[0] + 16 * s, a[1] + 9 * s, a[0] + 8 * s, a[1] + 9 * s); f.quadTo(a[0], a[1] + 9 * s, a[0], a[1]); f.closePath()
                plein(g, Color(0x2A0F1E), f); trait(g, encre, 1.6f, f)
            }
            Humeur.SURPRIS -> { val e = Ellipse2D.Double(x - 3 * s, y + s - 3.6 * s, 6 * s, 7.2 * s); plein(g, Color(0x2A0F1E), e); trait(g, encre, 1.6f, e) }
            Humeur.REFLECHIT -> { val a = p(-5.0, 1.0); trait(g, encre, 2.4f, q(a[0], a[1], a[0] + 5 * s, a[1] - 1.5 * s, a[0] + 10 * s, a[1] + s)) }
            Humeur.DORT -> plein(g, Color(0x2A0F1E), Ellipse2D.Double(x + s - 1.8 * s, y + s - 1.4 * s, 3.6 * s, 2.8 * s))
            Humeur.OUPS -> { val a = p(-6.0, 2.0); trait(g, encre, 2.4f, q(a[0], a[1], a[0] + 6 * s, a[1] - 5 * s, a[0] + 12 * s, a[1])) }
            else -> { val a = p(-6.0, 0.0); trait(g, encre, 2.4f, q(a[0], a[1], a[0] + 6 * s, a[1] + 4 * s, a[0] + 12 * s, a[1])) }
        }
    }

    private fun texte(g: Graphics2D, s: String, x: Double, y: Double, taille: Float, c: Color, gras: Boolean = true) {
        g.font = Font(Font.SANS_SERIF, if (gras) Font.BOLD else Font.PLAIN, 1).deriveFont(taille); g.color = c
        g.drawString(s, (x - g.fontMetrics.stringWidth(s) / 2.0).toFloat(), y.toFloat())
    }

    /** What floats over a head: sleep's Zs, a question, an exclamation. [t] animates the Zs. */
    private fun dessus(g: Graphics2D, x: Double, y: Double, h: Humeur, t: Double) {
        when (h) {
            Humeur.DORT -> { val d = (t * 2.3) % 6; for (i in 0..2) texte(g, if (i == 2) "Z" else "z", x + i * 5 + d / 2, y - i * 6.5 - d, 8f - i * -1f, Color(0x9AA8BA)) }
            Humeur.REFLECHIT -> texte(g, "?", x, y, 13f, OR)
            Humeur.SURPRIS -> texte(g, "!", x, y, 13f, OR)
            else -> {}
        }
    }

    /**
     * [qui] in [humeur] with its centre (svg point 32,34) at ([cx], [cy]); [s] the scale (1 = 64 units), [miroir] looking left,
     * [etire] the horizontal stretch (Doppler's running gag), [temps] animates the little things (Zs).
     */
    fun dessine(g0: Graphics2D, qui: Qui, humeur: Humeur, cx: Double, cy: Double, s: Double, miroir: Boolean = false, etire: Double = 1.0, temps: Double = 0.0) {
        val g = g0.create() as Graphics2D
        try {
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
            val t = AffineTransform(); t.translate(cx, cy); t.scale(s * etire * (if (miroir) -1 else 1), s); t.translate(-32.0, -34.0); g.transform(t)
            when (qui) {
                Qui.GAMMA -> gamma(g, humeur, temps)
                Qui.KEPLER -> kepler(g, humeur, temps)
                Qui.DOPPLER -> doppler(g, humeur, temps)
            }
        } finally { g.dispose() }
    }

    private fun gamma(g: Graphics2D, h: Humeur, t: Double) {
        trait(g, GAMMA_BORD, 2.5f, Line2D.Double(32.0, 11.0, 32.0, 4.0)); plein(g, ROSE, Ellipse2D.Double(32 - 3.4, 4 - 3.4, 6.8, 6.8))
        val corps = RoundRectangle2D.Double(7.0, 11.0, 50.0, 44.0, 34.0, 34.0); plein(g, GAMMA, corps); trait(g, GAMMA_BORD, 1.5f, corps)
        plein(g, VISAGE, RoundRectangle2D.Double(14.0, 18.0, 36.0, 23.0, 18.0, 18.0))
        yeux(g, 32.0, 28.0, 14.0, 3.3, 4.2, h); bouche(g, 32.0, 35.0, 1.0, h)
        g.color = Color(255, 111, 174, 180); g.fill(Ellipse2D.Double(18.5 - 2.4, 35 - 2.4, 4.8, 4.8)); g.fill(Ellipse2D.Double(45.5 - 2.4, 35 - 2.4, 4.8, 4.8))
        texte(g, "Γ", 32.0, 52.5, 12f, VISAGE)
        val bras = Path2D.Double(); bras.moveTo(7.0, 38.0); bras.curveTo(2.0, 40.0, 1.0, 45.0, 3.0, 48.0); bras.moveTo(57.0, 38.0); bras.curveTo(62.0, 40.0, 63.0, 45.0, 61.0, 48.0)
        trait(g, GAMMA, 3f, bras); dessus(g, 50.0, 12.0, h, t)
    }

    private fun kepler(g: Graphics2D, h: Humeur, t: Double) {
        for (x in listOf(0.0, 54.0)) {
            val p = RoundRectangle2D.Double(x, 24.0, 10.0, 18.0, 3.0, 3.0); plein(g, PANNEAU, p); trait(g, Color(0x1B3277), 1f, p)
            g.color = PANNEAU_LIGNE; g.stroke = BasicStroke(.7f); g.draw(Line2D.Double(x, 30.0, x + 10, 30.0)); g.draw(Line2D.Double(x, 36.0, x + 10, 36.0)); g.draw(Line2D.Double(x + 5, 24.0, x + 5, 42.0))
        }
        trait(g, KEPLER_BORD, 1.5f, Line2D.Double(13.0, 33.0, 10.0, 33.0)); trait(g, KEPLER_BORD, 1.5f, Line2D.Double(51.0, 33.0, 54.0, 33.0))
        val ant = Path2D.Double(); ant.moveTo(22.0, 14.0); ant.lineTo(18.0, 7.0); ant.lineTo(13.0, 6.0); trait(g, KEPLER_BORD, 1.8f, ant)
        plein(g, ROSE, Ellipse2D.Double(12.5 - 2.2, 6 - 2.2, 4.4, 4.4)); trait(g, KEPLER_BORD, 1.8f, Line2D.Double(42.0, 14.0, 42.0, 11.0))
        val corps = RoundRectangle2D.Double(13.0, 13.0, 38.0, 39.0, 18.0, 18.0); plein(g, KEPLER, corps); trait(g, KEPLER_BORD, 1.5f, corps)
        plein(g, VISAGE, RoundRectangle2D.Double(16.5, 21.0, 31.0, 22.0, 16.0, 16.0))
        yeux(g, 32.0, 29.5, 12.4, 2.6, 3.3, h)
        g.color = OR; g.stroke = BasicStroke(1.1f); g.draw(Ellipse2D.Double(25.8 - 4.9, 29.5 - 4.9, 9.8, 9.8)); g.draw(Ellipse2D.Double(38.2 - 4.9, 29.5 - 4.9, 9.8, 9.8)); g.draw(Line2D.Double(30.7, 29.5, 33.3, 29.5))
        bouche(g, 32.0, 37.6, .72, h)
        trait(g, KEPLER_BORD, 1.5f, Line2D.Double(24.0, 52.0, 24.0, 56.0)); trait(g, KEPLER_BORD, 1.5f, Line2D.Double(40.0, 52.0, 40.0, 56.0))
        texte(g, "a³/T²", 32.0, 49.6, 6.5f, VISAGE); dessus(g, 47.0, 10.0, h, t)
    }

    private fun doppler(g: Graphics2D, h: Humeur, t: Double) {
        val av = Path2D.Double(); av.append(q(55.0, 24.0, 59.0, 33.0, 55.0, 42.0), false); av.append(q(58.5, 22.0, 63.0, 33.0, 58.5, 44.0), false); av.append(q(61.5, 20.0, 66.5, 33.0, 61.5, 46.0), false)
        trait(g, BLEU, 1.8f, av)
        val ar = Path2D.Double(); ar.append(q(9.0, 26.0, 6.0, 33.0, 9.0, 40.0), false); ar.append(q(4.0, 22.0, -1.0, 33.0, 4.0, 44.0), false)
        trait(g, Color(ROUGE.red, ROUGE.green, ROUGE.blue, 215), 1.8f, ar)
        val meche = Path2D.Double(); meche.append(q(24.0, 14.0, 26.0, 7.0, 32.0, 6.0), false); meche.append(q(30.0, 13.0, 33.0, 7.0, 39.0, 8.0), false); trait(g, DOPPLER_BORD, 2.4f, meche)
        val corps = Ellipse2D.Double(12.0, 14.0, 40.0, 40.0); plein(g, DOPPLER, corps); trait(g, DOPPLER_BORD, 1.5f, corps)
        trait(g, CASQUE, 2.6f, java.awt.geom.Arc2D.Double(13.5, 12.5, 37.0, 37.0, 0.0, 180.0, java.awt.geom.Arc2D.OPEN))
        plein(g, CASQUE, RoundRectangle2D.Double(9.5, 27.0, 7.0, 12.0, 7.0, 7.0)); plein(g, CASQUE, RoundRectangle2D.Double(47.5, 27.0, 7.0, 12.0, 7.0, 7.0))
        trait(g, CASQUE, 2.6f, q(51.0, 38.0, 49.0, 46.0, 40.0, 45.0)); plein(g, CASQUE, Ellipse2D.Double(39 - 1.8, 45 - 1.8, 3.6, 3.6))
        yeux(g, 32.0, 31.0, 13.0, 3.4, 4.0, h)
        g.color = Color(255, 111, 174, 190); g.fill(Ellipse2D.Double(21 - 2.4, 38 - 2.4, 4.8, 4.8)); g.fill(Ellipse2D.Double(43 - 2.4, 38 - 2.4, 4.8, 4.8))
        bouche(g, 32.0, 39.0, .8, h, VISAGE); dessus(g, 48.0, 12.0, h, t)
    }
}
