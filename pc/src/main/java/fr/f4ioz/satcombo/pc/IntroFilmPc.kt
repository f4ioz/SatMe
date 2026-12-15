/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.pc.MascottesBoitier.Humeur
import fr.f4ioz.satcombo.pc.MascottesBoitier.Qui
import fr.f4ioz.satcombo.i18n.t
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

/**
 * The film's animated opening (and a short closing) with the trio of mascots, Gamma, Kepler and Doppler, drawn in code with Java2D
 * ([MascottesBoitier]: the same drawings as the site's) frame after frame: the same frames in the film and in the preview. Three styles —
 * the mascot comes in and speaks (« entree »), throws a satellite into orbit (« satellite »), does its radio gag (« radio »: Doppler
 * stretches with the waves, Kepler draws the orbit, Gamma catches a signal) — each about 3, 6 or 10 seconds, ending on the SatMe mark with the
 * satellite, the callsign and the day. Off by default. Our own characters, a few friendly words, nothing else to carry.
 */
object IntroFilmPc {
    /** [qui] the mascot, [style] « entree », « satellite » or « radio », [secondes] 3, 6 or 10, [outro]: a short closing too. */
    class Reglage(val qui: Qui, val style: String, val secondes: Int, val outro: Boolean = false,
                  /** What the speech bubble says: « dialogue » (the mascot's own words), « titre » (the film's title) or « libre » (the text [libre]). */
                  val bulle: String = "dialogue", val libre: String = "")

    val STYLES = listOf("entree", "satellite", "radio", "trio")
    val BULLES = listOf("dialogue", "titre", "libre")
    val DUREES = listOf(3, 6, 10)
    const val OUTRO_S = 3

    /** What the texts say: the satellite, the station, the day (UTC). */
    class Info(val satellite: String, val indicatif: String, val locator: String, val jour: String, val titre: String = "")

    fun qui(id: String): Qui? = when (id.lowercase()) { "gamma" -> Qui.GAMMA; "kepler" -> Qui.KEPLER; "doppler" -> Qui.DOPPLER; else -> null }
    /** The setting asked (« trio » as the mascot is the three together); null when no mascot is asked. */
    fun reglage(qui: String, style: String, secondes: String, outro: Boolean, bulle: String = "dialogue", libre: String = ""): Reglage? {
        val trio = qui.equals("trio", true)
        val q = if (trio) Qui.GAMMA else qui(qui) ?: return null
        return Reglage(q, if (trio) "trio" else style.takeIf { s -> s in STYLES } ?: "entree", secondes.toIntOrNull()?.takeIf { s -> s in DUREES } ?: 3, outro,
            bulle.takeIf { it in BULLES } ?: "dialogue", libre.trim().take(200))
    }

    /** What the bubble (or the trio's banner) says. */
    fun texteBulle(r: Reglage, info: Info): String = when (r.bulle) {
        "titre" -> info.titre.ifBlank { info.satellite + " · " + info.jour }
        "libre" -> r.libre.ifBlank { info.titre.ifBlank { info.satellite } }
        else -> ligne(r.qui, info)
    }

    /** [txt] in the largest font (from [px0] down to [pxMin]) whose lines, cut at words (a word too long is cut), fit [maxW] × [maxH]. */
    fun ajuste(g: Graphics2D, txt: String, maxW: Double, maxH: Double, px0: Float, pxMin: Float, gras: Boolean = true, tronque: Boolean = true): Pair<java.awt.Font, List<String>> {
        var px = px0
        while (true) {
            val f = RenduPc.police(px, gras); val fm = g.getFontMetrics(f)
            val l = ArrayList<String>(); var cur = ""
            for (m0 in txt.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }) {
                var m = m0
                while (fm.stringWidth(m) > maxW && m.length > 1) { var k = m.length - 1; while (k > 1 && fm.stringWidth(m.substring(0, k)) > maxW) k--; if (cur.isNotEmpty()) { l += cur; cur = "" }; l += m.substring(0, k); m = m.substring(k) }
                val e = if (cur.isEmpty()) m else "$cur $m"
                if (cur.isNotEmpty() && fm.stringWidth(e) > maxW) { l += cur; cur = m } else cur = e
            }
            if (cur.isNotEmpty()) l += cur
            if (l.size * fm.height <= maxH || px <= pxMin) return f to (if (tronque) l.take(maxOf(1, (maxH / fm.height).toInt())) else l)
            px -= 1f
        }
    }

    private val FOND = Color(0x0A0F18); private val CYAN = Color(0x3FE0C8); private val OR = Color(0xFFC94D)

    /** Frames of the opening (8 a second, as the film). */
    fun nbImages(r: Reglage) = r.secondes * SessionRenduPc.FPS
    fun nbOutro() = OUTRO_S * SessionRenduPc.FPS

    private fun doux(u: Double) = (1 - Math.cos(Math.PI * u.coerceIn(0.0, 1.0))) / 2
    private fun rebond(u: Double): Double { val x = u.coerceIn(0.0, 1.0) - 1; return 1 + 2.70158 * x * x * x + 1.70158 * x * x }
    private fun entre(u: Double, a: Double, b: Double) = ((u - a) / (b - a)).coerceIn(0.0, 1.0)

    private fun ciel(g: Graphics2D, w: Int, h: Int, u: Double) {
        g.color = FOND; g.fillRect(0, 0, w, h)
        val r = java.util.Random(11)
        for (i in 0 until 60) { val x = r.nextInt(w); val y = r.nextInt(h); val c = 0.4 + 0.6 * Math.abs(Math.sin(u * 6 + i)); g.color = Color(255, 255, 255, (150 * c).toInt()); g.fillRect(x, y, 2, 2) }
        // The Earth's limb at the bottom.
        g.color = Color(0x12304A); g.fill(Ellipse2D.Double(-w * 0.3, h * 0.86, w * 1.6, h * 1.2)); g.color = Color(0x2A6FA8); g.stroke = BasicStroke(h / 140f); g.draw(Arc2D.Double(-w * 0.3, h * 0.86, w * 1.6, h * 1.2, 20.0, 140.0, Arc2D.OPEN))
    }

    private fun texte(g: Graphics2D, s: String, x: Double, y: Double, taille: Float, c: Color, gras: Boolean = true, centre: Boolean = true) {
        g.font = RenduPc.police(taille, gras); g.color = c
        g.drawString(s, (if (centre) x - g.fontMetrics.stringWidth(s) / 2.0 else x).toFloat(), y.toFloat())
    }

    /** A speech bubble holding [txt], fitted (size, line breaks) inside [larg] × [haut] at ([x], [y]), pointing to ([px], [py]); nothing leaves it. */
    private fun bulle(g: Graphics2D, txt: String, x: Double, y: Double, larg: Double, haut: Double, taille: Float, px: Double, py: Double, alpha: Double) {
        val marge = taille * 0.6
        // Never cut: when the smallest font still does not fit, the bubble grows (more lines) instead.
        val (f, l) = ajuste(g, txt, larg - 2 * marge, haut - 2 * marge, taille, taille * 0.45f, tronque = false)
        g.font = f; val fm = g.fontMetrics
        val hh = fm.height * l.size + 2 * marge
        val av = g.composite; g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha.coerceIn(0.0, 1.0).toFloat())
        val corps = RoundRectangle2D.Double(x, y, larg, hh, taille.toDouble(), taille.toDouble())
        val pointe = Path2D.Double().also { it.moveTo(x + larg * 0.18, y + hh - 1); it.lineTo(px, py); it.lineTo(x + larg * 0.34, y + hh - 1); it.closePath() }
        g.color = Color.WHITE; g.fill(corps); g.fill(pointe)
        g.color = Color(0x0B1730); l.forEachIndexed { i, s -> g.drawString(s, (x + (larg - fm.stringWidth(s)) / 2).toFloat(), (y + marge + fm.ascent + fm.height * i).toFloat()) }
        g.composite = av
    }

    /**
     * The closing title: the SatMe mark (it already writes « SatMe »: said once), then the satellite, callsign and day, appearing with [a] 0..1.
     * [cy] is the middle of the block; [u] the mark's size.
     */
    private fun titre(g: Graphics2D, w: Int, h: Int, info: Info, a: Double, dp: Float, cx: Double, cy: Double, u: Float = 9f) {
        val av = g.composite; g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a.coerceIn(0.0, 1.0).toFloat())
        val d = dp.toDouble()
        MarquePc.dessine(g, cx.toFloat(), (cy - 14 * d).toFloat(), u * dp, centre = true, couleur = CYAN)
        // Long names go on several lines (nothing cut, nothing overflowing); what follows moves down.
        val maxW = w * 0.9
        var bas = cy + 30 * d
        fun multi(t: String, taille: Float, c: Color, gras: Boolean) {
            val (f, l) = ajuste(g, t, maxW, h * 2.0, taille, taille, gras, tronque = false)
            g.font = f; val fm = g.fontMetrics; g.color = c
            l.forEachIndexed { i, x -> g.drawString(x, (cx - fm.stringWidth(x) / 2.0).toFloat(), (bas + i * fm.height).toFloat()) }
            bas += (l.size - 1) * fm.height
        }
        multi(info.satellite, 26f * dp, OR, true)
        val l2 = listOf(info.indicatif, info.locator).filter { it.isNotBlank() }.joinToString(" · ")
        bas += 26 * d
        if (l2.isNotBlank()) { multi(l2, 18f * dp, CYAN, true); bas += 22 * d }
        multi(info.jour, 14f * dp, Color(170, 185, 205), false)
        g.composite = av
    }

    fun ligne(qui: Qui, info: Info) = t(when (qui) { Qui.GAMMA -> "intro_gamma"; Qui.KEPLER -> "intro_kepler"; Qui.DOPPLER -> "intro_doppler" }).replace("{0}", info.satellite)

    private fun satellite(g: Graphics2D, x: Double, y: Double, s: Double, ang: Double) {
        val g2 = g.create() as Graphics2D
        g2.translate(x, y); g2.rotate(ang); g2.scale(s, s)
        g2.color = Color(0x2D4FA8); g2.fill(RoundRectangle2D.Double(-30.0, -5.0, 20.0, 10.0, 2.0, 2.0)); g2.fill(RoundRectangle2D.Double(10.0, -5.0, 20.0, 10.0, 2.0, 2.0))
        g2.color = Color(0x8FB0FF); g2.stroke = BasicStroke(0.8f); g2.draw(Line2D.Double(-20.0, -5.0, -20.0, 5.0)); g2.draw(Line2D.Double(20.0, -5.0, 20.0, 5.0))
        g2.color = Color(0xF2B544); g2.fill(RoundRectangle2D.Double(-9.0, -7.0, 18.0, 14.0, 4.0, 4.0))
        g2.color = Color(0xFF6FAE); g2.stroke = BasicStroke(1.2f); g2.draw(Line2D.Double(0.0, -7.0, 0.0, -13.0)); g2.fill(Ellipse2D.Double(-2.0, -15.0, 4.0, 4.0))
        g2.dispose()
    }

    /** Frame [k] of [n] of the opening. */
    fun image(k: Int, r: Reglage, info: Info, w: Int, h: Int): BufferedImage {
        val b = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = RenduPc.g2(b); val dp = RenduPc.echelle(w, h)
        val n = nbImages(r); val u = if (n <= 1) 1.0 else k.toDouble() / (n - 1)
        ciel(g, w, h, u)
        val s = h / 160.0                       // the mascot's scale: about 40 % of the height
        val sol = h * 0.72                      // where it stands
        val titreDe = 0.72                      // the closing title from here
        val cx = w * 0.30
        when (r.style) {
            "satellite" -> {
                val e = rebond(entre(u, 0.0, 0.25))
                val x = -w * 0.2 + (cx + w * 0.2) * e
                val lance = entre(u, 0.3, 0.62)
                val hum = if (u < 0.3) Humeur.NEUTRE else if (lance < 1) Humeur.CONTENT else Humeur.RIT
                MascottesBoitier.dessine(g, r.qui, hum, x, sol - Math.abs(Math.sin(u * 20)) * (if (u < 0.25) 6 else 0) * dp, s)
                if (lance > 0) {
                    // Thrown in an arc to the top right, then circling.
                    val ax = x + 30 * dp; val ay = sol - 30 * dp; val bx = w * 0.74; val by = h * 0.28
                    val px = ax + (bx - ax) * doux(lance); val py = ay + (by - ay) * lance - Math.sin(Math.PI * lance) * h * 0.25
                    g.color = Color(255, 255, 255, 60); g.stroke = BasicStroke(1.5f * dp, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, floatArrayOf(4f * dp, 6f * dp), 0f)
                    g.draw(Arc2D.Double(bx - w * 0.16, by - h * 0.14, w * 0.32, h * 0.28, 0.0, 360.0, Arc2D.OPEN))
                    val orb = if (lance >= 1) entre(u, 0.62, 0.9) * 2 * Math.PI else 0.0
                    val sx = if (lance < 1) px else bx + w * 0.16 * Math.cos(orb - Math.PI / 2 + Math.PI / 2)
                    val sy = if (lance < 1) py else by + h * 0.14 * Math.sin(orb)
                    satellite(g, sx, sy, dp * 0.7, if (lance < 1) lance * 6 else orb)
                }
            }
            "radio" -> radio(g, r.qui, u, w, h, dp, s, sol, cx)
            "trio" -> { trio(g, r, info, u, w, h, dp); g.dispose(); return b }
            else -> {
                val e = rebond(entre(u, 0.0, 0.3))
                val x = -w * 0.2 + (cx + w * 0.2) * e
                val saut = if (u < 0.3) Math.abs(Math.sin(u * 22)) * 8 * dp else 0.0
                MascottesBoitier.dessine(g, r.qui, if (u < 0.3) Humeur.SURPRIS else Humeur.CONTENT, x, sol - saut, s, temps = u * 10)
                bulle(g, texteBulle(r, info), x + 28 * s * 0.6, sol - 100 * s * 0.5 - 60 * dp - h * 0.12, w * 0.46, h * 0.30, 19f * dp, x + 20 * s * 0.4, sol - 50 * s * 0.5, entre(u, 0.32, 0.45) * (1 - entre(u, 0.66, 0.74)))
            }
        }
        titre(g, w, h, info, entre(u, titreDe, titreDe + 0.2), dp, w * 0.68, h * 0.5)
        g.dispose()
        return b
    }

    /**
     * The three together: they come in one after the other (Gamma sliding from the left, Kepler from the right, Doppler dropping in), Gamma holds up the
     * banner with the title, Kepler traces the orbit, Doppler catches the signal and stretches with it; then they stand around the SatMe title,
     * which appears, and Doppler photobombs with a stretch (the running gag).
     */
    private fun trio(g: Graphics2D, r: Reglage, info: Info, u: Double, w: Int, h: Int, dp: Float) {
        val s = h / 215.0; val sol = h * 0.86
        val xg = w * 0.20; val xd = w * 0.50; val xk = w * 0.80
        val eg = rebond(entre(u, 0.0, 0.16)); val ek = rebond(entre(u, 0.10, 0.26)); val ed = rebond(entre(u, 0.20, 0.36))
        val hop = { k: Double -> if (k > 0.0 && k < 1.0) Math.abs(Math.sin(k * 14)) * 9 * dp else 0.0 }
        val gx = -w * 0.2 + (xg + w * 0.2) * eg; val kx = w * 1.2 - (w * 1.2 - xk) * ek
        val dy = -h * 0.8 * (1 - ed)                                    // Doppler drops from above
        val gag = entre(u, 0.38, 0.66); val fin = entre(u, 0.66, 1.0)
        // Kepler's orbit above him, traced while he thinks; Doppler's waves; Gamma's banner.
        g.stroke = BasicStroke(2f * dp, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        if (gag > 0 && fin < 0.6) {
            val rx = w * 0.11; val ry = h * 0.07; val ox = xk; val oy = sol - h * 0.36
            g.color = Color(255, 255, 255, 120); g.draw(Arc2D.Double(ox - rx, oy - ry, 2 * rx, 2 * ry, 90.0, -360.0 * gag, Arc2D.OPEN))
            val ang = Math.PI / 2 - 2 * Math.PI * gag
            satellite(g, ox + rx * Math.cos(ang), oy - ry * Math.sin(ang), dp * 0.5, ang)
            for (i in 0 until 3) { val f = ((u * 3 + i / 3.0) % 1.0); val r0 = 14 * dp + f * w * 0.07
                g.color = Color(0x4F8BFF).let { Color(it.red, it.green, it.blue, (200 * (1 - f)).toInt()) }; g.draw(Arc2D.Double(xd + 34 * dp, sol - r0 - 30 * s, r0 * 1.2, 2 * r0, -50.0, 100.0, Arc2D.OPEN))
                g.color = Color(0xFF5A5A).let { Color(it.red, it.green, it.blue, (190 * (1 - f)).toInt()) }; g.draw(Arc2D.Double(xd - 34 * dp - r0 * 1.2, sol - r0 - 30 * s, r0 * 1.2, 2 * r0, 130.0, 100.0, Arc2D.OPEN)) }
        }
        val pd = Math.sin(u * 2 * Math.PI * 3)
        val photo = entre(u, 0.88, 0.97).let { if (it < 0.5) it * 2 else (1 - it) * 2 }       // Doppler's stretch at the end
        val etire = 1.0 + (if (gag in 0.01..0.99) 0.3 * Math.abs(pd) else 0.0) + photo * 0.9
        MascottesBoitier.dessine(g, Qui.GAMMA, if (u < 0.16) Humeur.SURPRIS else if (gag in 0.01..0.99) Humeur.CONTENT else Humeur.CLIN, gx, sol - hop(entre(u, 0.0, 0.16)), s, temps = u * 10)
        MascottesBoitier.dessine(g, Qui.KEPLER, if (gag in 0.01..0.99) Humeur.REFLECHIT else if (fin > 0) Humeur.CLIN else Humeur.CONTENT, kx, sol - hop(entre(u, 0.10, 0.26)), s, temps = u * 10)
        MascottesBoitier.dessine(g, Qui.DOPPLER, if (photo > 0.1) Humeur.RIT else if (u < 0.36) Humeur.SURPRIS else Humeur.CONTENT, xd + (if (gag in 0.01..0.99) 10 * pd * dp else 0.0), sol + dy, s, etire = etire, temps = u * 10)
        // Gamma holds the banner with the title (or the text asked) over his head.
        val banniere = entre(u, 0.38, 0.46) * (1 - entre(u, 0.64, 0.72))
        if (banniere > 0) {
            val bw = w * 0.5; val bh = h * 0.26; val bx = xg - 20 * dp; val by = sol - 100 * s * 0.5 - bh - 40 * dp
            bulle(g, texteBulle(r, info), bx, by, bw, bh, 20f * dp, xg, sol - 62 * s * 0.5, banniere)
        }
        titre(g, w, h, info, entre(u, 0.7, 0.9), dp, w * 0.5, h * 0.22, 7f)
    }

    /** The radio gags: Doppler stretches with the waves, Kepler draws the orbit, Gamma catches a signal. */
    private fun radio(g: Graphics2D, qui: Qui, u: Double, w: Int, h: Int, dp: Float, s: Double, sol: Double, cx: Double) {
        val e = rebond(entre(u, 0.0, 0.2)); val x = -w * 0.2 + (cx + w * 0.2) * e
        g.stroke = BasicStroke(2.2f * dp, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        when (qui) {
            Qui.DOPPLER -> {
                // Going by: stretched toward the front, waves squeezed ahead (blue), spread behind (red).
                val p = Math.sin(u * 2 * Math.PI * 2)
                val etire = 1.0 + 0.35 * Math.abs(p)
                for (i in 0 until 4) { val f = ((u * 3 + i / 4.0) % 1.0); val r0 = 20 * dp + f * w * 0.12
                    g.color = Color(0x4F8BFF).let { Color(it.red, it.green, it.blue, (200 * (1 - f)).toInt()) }; g.draw(Arc2D.Double(x + r0 * 0.2 - r0 * 0.6, sol - r0, r0 * 1.2, 2 * r0, -50.0, 100.0, Arc2D.OPEN))
                    val r1 = 20 * dp + f * w * 0.22
                    g.color = Color(0xFF5A5A).let { Color(it.red, it.green, it.blue, (190 * (1 - f)).toInt()) }; g.draw(Arc2D.Double(x - r1 * 1.1, sol - r1, r1 * 1.2, 2 * r1, 130.0, 100.0, Arc2D.OPEN)) }
                MascottesBoitier.dessine(g, Qui.DOPPLER, if (Math.abs(p) > 0.6) Humeur.RIT else Humeur.CONTENT, x + 12 * p * dp, sol, s, etire = etire, temps = u * 10)
            }
            Qui.KEPLER -> {
                val rx = w * 0.14; val ry = h * 0.11; val ox = w * 0.64; val oy = h * 0.34
                val tr = entre(u, 0.2, 0.7)
                g.color = Color(255, 255, 255, 120); g.draw(Arc2D.Double(ox - rx, oy - ry, 2 * rx, 2 * ry, 90.0, -360.0 * tr, Arc2D.OPEN))
                val ang = Math.PI / 2 - 2 * Math.PI * tr
                satellite(g, ox + rx * Math.cos(ang), oy - ry * Math.sin(ang), dp * 0.6, ang)
                g.color = OR; g.fill(Ellipse2D.Double(ox - 5.0 * dp, oy - 5.0 * dp, 10.0 * dp, 10.0 * dp))
                MascottesBoitier.dessine(g, Qui.KEPLER, if (tr < 1) Humeur.REFLECHIT else Humeur.CLIN, x, sol, s, temps = u * 10)
            }
            else -> {
                // A signal comes in from the right, the antenna on top catches it: surprise, then delight.
                val ant = x + 5 * s * 0.1; val ay = sol - 62 * s * 0.5
                val v = entre(u, 0.15, 0.6)
                val path = Path2D.Double(); var first = true
                for (i in 0..120) { val f = i / 120.0; val px = w * 0.95 - (w * 0.95 - (ant + 10 * dp)) * f * v
                    val py = ay - Math.sin(f * 30 + u * 14) * 12 * dp * (1 - f * 0.4) * (if (f * v < 0.02) 0.0 else 1.0)
                    if (first) { path.moveTo(px, py); first = false } else path.lineTo(px, py) }
                g.color = CYAN; g.draw(path)
                MascottesBoitier.dessine(g, Qui.GAMMA, if (v < 0.9) Humeur.SURPRIS else Humeur.RIT, x, sol, s, temps = u * 10)
            }
        }
    }

    /** Frame [k] of the short closing: the mascot waves goodbye (73!) over the SatMe mark. */
    fun imageOutro(k: Int, r: Reglage, info: Info, w: Int, h: Int): BufferedImage {
        val b = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = RenduPc.g2(b); val dp = RenduPc.echelle(w, h)
        val n = nbOutro(); val u = if (n <= 1) 1.0 else k.toDouble() / (n - 1)
        ciel(g, w, h, u)
        val s = h / 160.0; val sol = h * 0.72; val x = w * 0.30
        MascottesBoitier.dessine(g, r.qui, if (Math.sin(u * 30) > 0) Humeur.CONTENT else Humeur.CLIN, x, sol - Math.abs(Math.sin(u * 14)) * 6 * dp, s, temps = u * 10)
        bulle(g, t("intro_outro"), x + 28 * s * 0.6, sol - 100 * s * 0.5 - 40 * dp, w * 0.34, h * 0.16, 18f * dp, x + 20 * s * 0.4, sol - 50 * s * 0.5, entre(u, 0.1, 0.25))
        titre(g, w, h, info, entre(u, 0.05, 0.3), dp, w * 0.68, h * 0.5)
        g.dispose()
        return b
    }
}
