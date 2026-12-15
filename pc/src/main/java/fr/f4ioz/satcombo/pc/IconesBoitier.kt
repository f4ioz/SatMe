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
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage

/** The little pictures of the box's screens, drawn with Java2D (no image file, no font beyond the JVM's). */
object IconesBoitier {
    enum class Glyphe { AUCUN, PRECEDENT, SUIVANT, LECTURE, ARRET, HAUT, BAS, MOINS, PLUS, ZERO, CARNET, SATELLITE, HORLOGE,
        ANTENNE, ROTOR, MICRO_COUPE, HAUT_PARLEUR, ETOILE, ISS, BANDES }

    /** The built-in icons, by the name a profile gives them (`builtin:<name>`): drawn here, with Java2D, no image copied. */
    val BIBLIOTHEQUE: Map<String, Glyphe> = linkedMapOf(
        "satellite" to Glyphe.SATELLITE, "iss" to Glyphe.ISS, "antenne" to Glyphe.ANTENNE, "rotor" to Glyphe.ROTOR,
        "micro_coupe" to Glyphe.MICRO_COUPE, "haut_parleur" to Glyphe.HAUT_PARLEUR, "horloge" to Glyphe.HORLOGE, "carnet" to Glyphe.CARNET,
        "etoile" to Glyphe.ETOILE, "bandes" to Glyphe.BANDES, "fleche_gauche" to Glyphe.PRECEDENT, "fleche_droite" to Glyphe.SUIVANT,
        "fleche_haut" to Glyphe.HAUT, "fleche_bas" to Glyphe.BAS, "lecture" to Glyphe.LECTURE, "arret" to Glyphe.ARRET,
        "plus" to Glyphe.PLUS, "moins" to Glyphe.MOINS, "zero" to Glyphe.ZERO)
    val NOMS: Set<String> get() = BIBLIOTHEQUE.keys

    val FOND = Color(0x10, 0x16, 0x20)
    val VERT = Color(0x3F, 0xE0, 0x8C)
    val AMBRE = Color(0xFF, 0xB4, 0x54)
    val CYAN = Color(0x3F, 0xC8, 0xE0)
    val GRIS = Color(0x70, 0x78, 0x88)
    val ROUGE = Color(0xE0, 0x5A, 0x5A)
    val BLANC = Color(0xF0, 0xF4, 0xF8)

    /**
     * A key's picture: a [glyphe] on top, [titre] (large) and [sous] (small) below, in [couleur];
     * [actif] false: greyed (the action is not possible now).
     */
    fun touche(glyphe: Glyphe, titre: String, sous: String = "", couleur: Color = CYAN, actif: Boolean = true, taille: Int = ProtocoleMirabox.IMAGE): BufferedImage {
        // Drawn at 64 and scaled when another size is asked: the layout is in 64ths.
        val k = taille / 64.0
        val img = BufferedImage(taille, taille, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.scale(k, k)
        g.color = FOND; g.fillRect(0, 0, 64, 64)
        val c = if (actif) couleur else GRIS
        g.color = c
        g.stroke = BasicStroke(1f)
        g.drawRoundRect(1, 1, 61, 61, 8, 8)
        val aGlyphe = glyphe != Glyphe.AUCUN
        if (aGlyphe) glyphe(g, glyphe, 32.0, if (sous.isEmpty() && titre.isEmpty()) 32.0 else 20.0, if (titre.isEmpty()) 36.0 else 22.0)
        g.color = if (actif) BLANC else GRIS
        val lignes = if (aGlyphe) 1 else 2
        val coupe = coupeTitre(titre, lignes)
        var y = if (aGlyphe) 44 else if (sous.isEmpty()) 28 else 24
        for (l in coupe) { texte(g, l, y, 14f, 58); y += 15 }
        if (sous.isNotEmpty()) { g.color = if (actif) c else GRIS; texte(g, sous, if (aGlyphe) 58 else maxOf(y + 4, 52), 11f, 58) }
        g.dispose()
        return img
    }

    private fun texte(g: Graphics2D, s: String, ybase: Int, taille: Float, largeur: Int) {
        var f = Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(taille)
        while (g.getFontMetrics(f).stringWidth(s) > largeur && f.size2D > 7f) f = f.deriveFont(f.size2D - 1f)
        g.font = f
        val w = g.getFontMetrics(f).stringWidth(s)
        g.drawString(s, (64 - w) / 2f, ybase.toFloat())
    }

    /** The title in at most [n] lines, cut at a space or a dash when it is too long for one. */
    fun coupeTitre(t: String, n: Int): List<String> {
        if (t.isEmpty()) return emptyList()
        if (n <= 1 || t.length <= 9) return listOf(t)
        val i = t.indices.filter { t[it] == ' ' || t[it] == '-' }.minByOrNull { Math.abs(it - t.length / 2) } ?: return listOf(t.take(9), t.drop(9).take(9))
        return listOf(t.substring(0, i + if (t[i] == '-') 1 else 0).trim(), t.substring(i + 1).trim()).filter { it.isNotEmpty() }
    }

    fun dessine(g: Graphics2D, gl: Glyphe, cx: Double, cy: Double, h: Double) = glyphe(g, gl, cx, cy, h)

    private fun glyphe(g: Graphics2D, gl: Glyphe, cx: Double, cy: Double, h: Double) {
        val r = h / 2
        g.stroke = BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        fun poly(vararg p: Double, plein: Boolean = true) {
            val s = Path2D.Double(); s.moveTo(p[0], p[1])
            for (i in 2 until p.size step 2) s.lineTo(p[i], p[i + 1])
            s.closePath(); if (plein) g.fill(s) else g.draw(s)
        }
        fun ligne(x1: Double, y1: Double, x2: Double, y2: Double) = g.draw(java.awt.geom.Line2D.Double(x1, y1, x2, y2))
        when (gl) {
            Glyphe.PRECEDENT -> { poly(cx + r * .6, cy - r, cx - r * .8, cy, cx + r * .6, cy + r) }
            Glyphe.SUIVANT -> { poly(cx - r * .6, cy - r, cx + r * .8, cy, cx - r * .6, cy + r) }
            Glyphe.LECTURE -> poly(cx - r * .6, cy - r, cx + r * .9, cy, cx - r * .6, cy + r)
            Glyphe.ARRET -> g.fill(java.awt.geom.Rectangle2D.Double(cx - r * .8, cy - r * .8, r * 1.6, r * 1.6))
            Glyphe.HAUT -> poly(cx - r, cy + r * .6, cx, cy - r * .8, cx + r, cy + r * .6)
            Glyphe.BAS -> poly(cx - r, cy - r * .6, cx, cy + r * .8, cx + r, cy - r * .6)
            Glyphe.MOINS -> ligne(cx - r, cy, cx + r, cy)
            Glyphe.PLUS -> { ligne(cx - r, cy, cx + r, cy); ligne(cx, cy - r, cx, cy + r) }
            Glyphe.ZERO -> g.draw(java.awt.geom.Ellipse2D.Double(cx - r * .7, cy - r, r * 1.4, r * 2))
            Glyphe.CARNET -> { g.draw(java.awt.geom.RoundRectangle2D.Double(cx - r * .8, cy - r, r * 1.6, r * 2, 4.0, 4.0)); for (i in -1..1) ligne(cx - r * .4, cy + i * r * .5, cx + r * .4, cy + i * r * .5) }
            Glyphe.SATELLITE -> {
                g.fill(java.awt.geom.Rectangle2D.Double(cx - r * .25, cy - r * .25, r * .5, r * .5))
                g.draw(java.awt.geom.Rectangle2D.Double(cx - r, cy - r * .3, r * .6, r * .6)); g.draw(java.awt.geom.Rectangle2D.Double(cx + r * .4, cy - r * .3, r * .6, r * .6))
                ligne(cx - r * .4, cy, cx - r * .25, cy); ligne(cx + r * .25, cy, cx + r * .4, cy)
            }
            Glyphe.HORLOGE -> { g.draw(java.awt.geom.Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2)); ligne(cx, cy, cx, cy - r * .6); ligne(cx, cy, cx + r * .45, cy + r * .2) }
            Glyphe.ANTENNE -> { ligne(cx, cy + r, cx, cy - r * .2); ligne(cx - r * .7, cy + r, cx, cy - r * .2); ligne(cx + r * .7, cy + r, cx, cy - r * .2)
                g.draw(java.awt.geom.Arc2D.Double(cx - r * .6, cy - r * 1.1, r * 1.2, r * 1.2, 30.0, 120.0, java.awt.geom.Arc2D.OPEN)); g.fill(java.awt.geom.Ellipse2D.Double(cx - 2.0, cy - r * .3, 4.0, 4.0)) }
            Glyphe.ROTOR -> { g.draw(java.awt.geom.Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2)); ligne(cx, cy, cx + r * .7, cy - r * .7); g.fill(java.awt.geom.Ellipse2D.Double(cx - 2.5, cy - 2.5, 5.0, 5.0)) }
            Glyphe.MICRO_COUPE -> { g.draw(java.awt.geom.RoundRectangle2D.Double(cx - r * .3, cy - r, r * .6, r * 1.2, r * .6, r * .6)); g.draw(java.awt.geom.Arc2D.Double(cx - r * .6, cy - r * .5, r * 1.2, r * 1.2, 180.0, 180.0, java.awt.geom.Arc2D.OPEN)); ligne(cx - r, cy + r, cx + r, cy - r) }
            Glyphe.HAUT_PARLEUR -> { poly(cx - r, cy - r * .35, cx - r * .4, cy - r * .35, cx + r * .1, cy - r * .8, cx + r * .1, cy + r * .8, cx - r * .4, cy + r * .35, cx - r, cy + r * .35)
                g.draw(java.awt.geom.Arc2D.Double(cx - r * .3, cy - r * .5, r * 1.0, r * 1.0, -50.0, 100.0, java.awt.geom.Arc2D.OPEN)); g.draw(java.awt.geom.Arc2D.Double(cx - r * .2, cy - r * .9, r * 1.5, r * 1.8, -50.0, 100.0, java.awt.geom.Arc2D.OPEN)) }
            Glyphe.ETOILE -> { val p = DoubleArray(20); for (i in 0 until 10) { val a = Math.PI / 5 * i - Math.PI / 2; val rr = if (i % 2 == 0) r else r * .42; p[2 * i] = cx + rr * Math.cos(a); p[2 * i + 1] = cy + rr * Math.sin(a) }; poly(*p) }
            Glyphe.ISS -> { g.fill(java.awt.geom.Rectangle2D.Double(cx - r * .15, cy - r * .5, r * .3, r * 1.0)); for (sx in listOf(-1, 1)) for (dy in listOf(-.7, .1)) g.fill(java.awt.geom.Rectangle2D.Double(if (sx < 0) cx - r else cx + r * .35, cy + r * dy, r * .65, r * .6)); ligne(cx - r * .35, cy, cx + r * .35, cy) }
            Glyphe.BANDES -> { for (i in -2..2) { val hh = r * (0.4 + 0.25 * (2 - Math.abs(i))); g.fill(java.awt.geom.Rectangle2D.Double(cx + i * r * .4 - r * .12, cy + r * .8 - hh * 1.6, r * .24, hh * 1.6)) } }
            Glyphe.AUCUN -> {}
        }
    }

    /**
     * A key as the operator programmed it: background and text colours, a built-in icon or [utilisateur] picture, a short [texte]
     * (values of the day already put in), text size p/m/g. The same drawing on the box and in the editor's preview.
     */
    fun personnalisee(t: ToucheDef, texte: String, utilisateur: BufferedImage? = null, taille: Int = ProtocoleMirabox.IMAGE): BufferedImage {
        val k = taille / 64.0
        val img = BufferedImage(taille, taille, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.scale(k, k)
        val fond = t.fond.takeIf { it.isNotEmpty() }?.let { Color.decode(it) } ?: FOND
        val encre = t.texte.takeIf { it.isNotEmpty() }?.let { Color.decode(it) } ?: BLANC
        g.color = fond; g.fillRect(0, 0, 64, 64)
        g.color = encre; g.stroke = BasicStroke(1f); g.drawRoundRect(1, 1, 61, 61, 8, 8)
        val aIcone = utilisateur != null || t.icone.startsWith("builtin:")
        val zone = if (!aIcone) 0.0 else if (texte.isEmpty()) 46.0 else 30.0
        if (aIcone) {
            val cy = if (texte.isEmpty()) 32.0 else 19.0
            if (utilisateur != null) g.drawImage(utilisateur, (32 - zone / 2).toInt(), (cy - zone / 2).toInt(), zone.toInt(), zone.toInt(), null)
            else BIBLIOTHEQUE[t.icone.removePrefix("builtin:")]?.let { dessine(g, it, 32.0, cy, zone * .85) }
        }
        if (texte.isNotEmpty()) {
            val base = when (t.taille) { "p" -> 10f; "g" -> 19f; else -> 14f }
            var f = Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(base)
            val largeur = 56
            val maxLignes = if (aIcone) 1 else 3
            var lignes: List<String>
            while (true) {
                val fm = g.getFontMetrics(f)
                lignes = enLignes(texte, fm, largeur)
                if ((lignes.size <= maxLignes && lignes.all { fm.stringWidth(it) <= largeur }) || f.size2D <= 7f) break
                f = f.deriveFont(f.size2D - 1f)
            }
            lignes = lignes.take(maxLignes)
            g.font = f; g.color = encre
            val fm = g.getFontMetrics(f)
            val h = fm.height
            var y = if (aIcone) 58f else (64f - h * lignes.size) / 2f + fm.ascent
            for (l in lignes) { g.drawString(l, (64 - fm.stringWidth(l)) / 2f, y); y += h }
        }
        g.dispose()
        return img
    }

    private fun enLignes(t: String, fm: java.awt.FontMetrics, largeur: Int): List<String> {
        val l = ArrayList<String>(); var cur = ""
        for (mot in t.split(' ').filter { it.isNotEmpty() }) {
            val essai = if (cur.isEmpty()) mot else "$cur $mot"
            if (fm.stringWidth(essai) <= largeur || cur.isEmpty()) cur = essai else { l += cur; cur = mot }
        }
        if (cur.isNotEmpty()) l += cur
        return l
    }

    /** Saves a picture as PNG (the probe and the tests keep what was sent). */
    fun png(img: BufferedImage, f: java.io.File) { f.parentFile?.mkdirs(); javax.imageio.ImageIO.write(img, "png", f) }
}
