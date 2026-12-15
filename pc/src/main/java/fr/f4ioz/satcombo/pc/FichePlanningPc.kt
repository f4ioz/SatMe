/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.FichePlanning
import fr.f4ioz.satcombo.sstv.RapportPdf
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.font.FontRenderContext
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/**
 * The planning sheet ([FichePlanning]) on the PC: as a PDF (the same PDFBox
 * pages as the event report) and as PNG pages (Java2D, for sharing a picture).
 * Nothing fetched, nothing sent.
 */
object FichePlanningPc {

    /** SatMe-PC's mark, taken at build time (the repository's icon). */
    val logo: ByteArray? by lazy { PlancheWebPc.LOGO }

    fun pdf(d: FichePlanning.Donnees): ByteArray =
        RapportPdfPc.pdfDe((d.sked?.let { "Skeds satellites avec " + it.etiquette + " " } ?: "Planning de passages satellites ") + d.indicatif, d.indicatif, d.noms.joinToString(", ")) { FichePlanning.dessine(d, it, logo) }

    /** All the pages one under the other in a single PNG (what the « Image PNG » button gives): the summary, then every pass with its polar plot and Doppler. */
    fun pngUnique(pages: List<ByteArray>): ByteArray {
        val im = pages.map { ImageIO.read(ByteArrayInputStream(it)) }
        val w = im.maxOf { it.width }; val h = im.sumOf { it.height }
        val g = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val c = g.createGraphics()
        c.color = java.awt.Color.WHITE; c.fillRect(0, 0, w, h)
        var y0 = 0
        im.forEach { c.drawImage(it, 0, y0, null); y0 += it.height }
        c.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(g, "png", it) }.toByteArray()
    }

    /** The sheet's pages as PNG pictures, [echelle] pixels per point (2 = 1190 × 1684). */
    fun png(d: FichePlanning.Donnees, echelle: Float = 2f): List<ByteArray> {
        val doc = PagesImage(echelle)
        FichePlanning.dessine(d, doc, logo)
        return doc.pngs()
    }

    private fun police(nom: String): Font = RapportPdfPc::class.java.getResourceAsStream("/fr/f4ioz/satcombo/pc/polices/$nom")!!.use { Font.createFont(Font.TRUETYPE_FONT, it) }
    private val normale by lazy { police("DejaVuSans.ttf") }
    private val grasse by lazy { police("DejaVuSans-Bold.ttf") }

    /** Pages drawn as pictures; the same [RapportPdf.Document] the PDF is drawn on. */
    private class PagesImage(val k: Float) : RapportPdf.Document {
        private val pages = ArrayList<BufferedImage>()
        private val frc = FontRenderContext(null, true, true)

        override fun largeur(s: String, taille: Float, gras: Boolean): Float =
            (if (gras) grasse else normale).deriveFont(taille).getStringBounds(s, frc).width.toFloat()

        override fun taille(image: ByteArray): Pair<Int, Int>? = runCatching { ImageIO.read(ByteArrayInputStream(image)).let { it.width to it.height } }.getOrNull()

        fun pngs(): List<ByteArray> = pages.map { im -> ByteArrayOutputStream().also { ImageIO.write(im, "png", it) }.toByteArray() }

        override fun page(): RapportPdf.Toile {
            val im = BufferedImage((RapportPdf.LARGEUR * k).toInt(), (RapportPdf.HAUTEUR * k).toInt(), BufferedImage.TYPE_INT_RGB)
            pages += im
            val g = im.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.color = Color.WHITE; g.fillRect(0, 0, im.width, im.height)
            g.scale(k.toDouble(), k.toDouble())
            return object : RapportPdf.Toile {
                private fun c(argb: Int) = Color(argb, true)
                private fun trait(epaisseur: Float, pointilles: FloatArray?, rond: Boolean) {
                    g.stroke = BasicStroke(epaisseur.coerceAtLeast(0.1f), if (rond) BasicStroke.CAP_ROUND else BasicStroke.CAP_BUTT,
                        if (rond) BasicStroke.JOIN_ROUND else BasicStroke.JOIN_MITER, 10f, pointilles?.takeIf { it.isNotEmpty() }, 0f)
                }
                private fun peint(s: java.awt.Shape, fond: Int?, bord: Int?, e: Float, pointilles: FloatArray? = null, rond: Boolean = false) {
                    fond?.let { g.color = c(it); g.fill(s) }
                    bord?.let { g.color = c(it); trait(e, pointilles, rond); g.draw(s) }
                }
                override fun texte(s: String, x: Float, y: Float, taille: Float, couleur: Int, gras: Boolean) {
                    g.font = (if (gras) grasse else normale).deriveFont(taille); g.color = c(couleur)
                    // A letter the font lacks is drawn as nothing by Java2D; fine for a picture.
                    g.drawString(s, x, y)
                }
                override fun ligne(xy: FloatArray, couleur: Int?, epaisseur: Float, pointilles: FloatArray?, rond: Boolean, ferme: Boolean, fond: Int?) {
                    if (xy.size < 4) return
                    val p = Path2D.Float(); p.moveTo(xy[0], xy[1])
                    var j = 2; while (j + 1 < xy.size) { p.lineTo(xy[j], xy[j + 1]); j += 2 }
                    if (ferme) p.closePath()
                    peint(p, fond, couleur, epaisseur, pointilles, rond)
                }
                override fun rect(x: Float, y: Float, w: Float, h: Float, fond: Int?, trait: Int?, epaisseur: Float, rayon: Float, pointilles: FloatArray?) {
                    peint(if (rayon > 0f) RoundRectangle2D.Float(x, y, w, h, rayon * 2, rayon * 2) else java.awt.geom.Rectangle2D.Float(x, y, w, h), fond, trait, epaisseur, pointilles)
                }
                override fun cercle(x: Float, y: Float, r: Float, fond: Int?, trait: Int?, epaisseur: Float) {
                    peint(Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r), fond, trait, epaisseur)
                }
                override fun image(octets: ByteArray, x: Float, y: Float, w: Float, h: Float) {
                    val img = runCatching { ImageIO.read(ByteArrayInputStream(octets)) }.getOrNull() ?: return
                    g.drawImage(img, x.toInt(), y.toInt(), w.toInt(), h.toInt(), null)
                }
            }
        }
    }
}
