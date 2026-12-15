/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.LiaisonsFt
import fr.f4ioz.satcombo.i18n.t
import fr.f4ioz.satcombo.pc.RenduPc.texte
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.image.BufferedImage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * The pass's FT4/FT8 contacts and CQs ([LiaisonsFt]) as cards: one line per contact (when and how long, the two stations with their squares, the
 * distance, which way they were heard, the steps seen, complete or not), then the CQs and who answered; what concerns my callsign picked out. The list
 * is never cut: it goes over as many pages as it needs ([pages], « 2/3 » at the foot), each a card of the video's end or a picture of its own,
 * or as one tall picture ([uneImage]). A square that did not come from this pass's messages (another pass of the day, the log) is written « ~JN01 ».
 */
object ContactsFtPc {
    /** The card's colours: the dark one (the video's), or a light one to print. */
    class Theme(val fond1: Color, val fond2: Color, val titre: Color, val texte: Color, val gris: Color, val accent: Color, val moi: Color, val ok: Color, val filet: Color)
    val SOMBRE = Theme(Color(12, 19, 31), Color(7, 11, 18), Color.WHITE, Color(226, 233, 243), Color(140, 155, 175), Color(0, 229, 255), Color(255, 107, 107), Color(91, 214, 138), Color(255, 255, 255, 40))
    val CLAIR = Theme(Color(255, 255, 255), Color(244, 247, 250), Color(20, 30, 45), Color(30, 40, 55), Color(105, 118, 135), Color(0, 120, 160), Color(200, 40, 40), Color(30, 140, 70), Color(0, 0, 0, 50))

    private fun hm(ms: Long) = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))

    /** The steps as a short chain (« locator › rapport › R-rapport › RR73 »). */
    internal fun etapes(l: List<String>) = l.joinToString(" › ")

    /** A square, with « ~ » in front when it was not read in this pass's messages. */
    internal fun loc(l: String, orig: String) = if (l.isEmpty()) "" else (if (orig.isNotEmpty() && orig != LiaisonsFt.ORIGINE_PASSAGE) "~" else "") + l

    private sealed class El {
        class Section(val titre: String) : El()
        class Cols(val cols: List<Pair<String, Float>>) : El()
        class Contact(val c: LiaisonsFt.Contact) : El()
        class Cq(val c: LiaisonsFt.Cq) : El()
        object Espace : El()
    }
    private fun poids(e: El) = if (e === El.Espace) 0.6f else 1f

    private fun elements(r: LiaisonsFt.Resultat): List<El> {
        val l = ArrayList<El>()
        if (r.contacts.isNotEmpty()) {
            l += El.Section(t("journal_lia_contacts") + " (" + r.contacts.size + ")")
            l += El.Cols(listOf("UTC" to 0f, t("journal_lia_col_a") to 0.12f, t("journal_lia_col_b") to 0.33f, "km" to 0.545f, t("journal_lia_col_cotes") to 0.60f, t("journal_lia_col_etapes") to 0.655f, "" to 0.965f))
            r.contacts.forEach { l += El.Contact(it) }
        }
        if (r.cqs.isNotEmpty()) {
            if (l.isNotEmpty()) l += El.Espace
            l += El.Section("CQ (" + r.cqs.size + ")")
            l += El.Cols(listOf("UTC" to 0f, t("journal_lia_col_station") to 0.12f, "×" to 0.33f, t("journal_lia_col_repondus") to 0.38f))
            r.cqs.forEach { l += El.Cq(it) }
        }
        return l
    }

    /** The pages' elements: filled in order, a section's title never alone at the foot of a page (it takes its columns and one line with it). */
    private fun decoupe(els: List<El>, premiere: Float, suite: Float): List<List<El>> {
        val pages = ArrayList<ArrayList<El>>(); var cur = ArrayList<El>(); var reste = premiere
        fun saute() { pages += cur; cur = ArrayList(); reste = suite }
        for ((i, e) in els.withIndex()) {
            val besoin = if (e is El.Section) 3f else poids(e)
            if (reste < besoin && cur.isNotEmpty()) saute()
            if (e === El.Espace && cur.isEmpty()) continue
            // A rows' page that opens without columns: the columns come back on top of it.
            if (cur.isEmpty() && pages.isNotEmpty() && (e is El.Contact || e is El.Cq)) {
                val cols = els.take(i).lastOrNull { it is El.Cols }
                if (cols != null) { cur += cols; reste -= poids(cols) }
            }
            cur += e; reste -= poids(e)
        }
        if (cur.isNotEmpty() || pages.isEmpty()) pages += cur
        return pages
    }

    /** [s] cut to [max] px, « … » at its end when it was. */
    private fun coupe(g: java.awt.Graphics2D, f: Font, s: String, max: Float): String {
        val fm = g.getFontMetrics(f)
        if (fm.stringWidth(s) <= max) return s
        var t = s
        while (t.isNotEmpty() && fm.stringWidth("$t…") > max) t = t.dropLast(1)
        return "$t…"
    }

    private fun pageDe(w: Int, h: Int, sc: RenduPc.Scene, els: List<El>, k: Int, n: Int, theme: Theme): BufferedImage {
        val r = sc.liaisons
        val b = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = RenduPc.g2(b)
        g.paint = GradientPaint(0f, 0f, theme.fond1, 0f, h.toFloat(), theme.fond2); g.fillRect(0, 0, w, h)
        val u = RenduPc.echelle(w, h) * 1.05f
        val marge = 34f * u; val ligne = 14.5f * u
        val ft = RenduPc.police(11f * u); val fg = RenduPc.police(11f * u, true); val fh = RenduPc.police(9.5f * u, true)
        val fi = ft.deriveFont(Font.ITALIC)
        var y = marge + 18f * u
        g.texte(t("journal_lia_titre") + if (k > 0) " · " + t("journal_lia_suite") else "", marge, y, theme.titre, RenduPc.police(21f * u, true))
        if (k == 0) {
            y += 15f * u
            val stat = if (r != null) " · " + r.contacts.size + " " + t("journal_lia_contacts").lowercase() + " · " + r.cqs.size + " CQ" else ""
            g.texte(sc.e.satName + " · " + SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(sc.e.debutMs)) + stat,
                marge, y, theme.gris, RenduPc.police(11f * u))
        }
        y += 20f * u
        val larg = w - 2 * marge
        fun x(f: Float) = marge + f * larg
        for (e in els) when (e) {
            is El.Section -> { g.texte(e.titre, marge, y, theme.accent, RenduPc.police(12f * u, true)); y += ligne }
            is El.Cols -> {
                for ((c, f) in e.cols) g.texte(c, x(f), y, theme.gris, fh)
                y += ligne * 0.9f
                g.color = theme.filet; g.drawLine(marge.toInt(), (y - ligne * 0.7f).toInt(), (w - marge).toInt(), (y - ligne * 0.7f).toInt())
            }
            is El.Contact -> {
                val c = e.c; val col = if (c.avecMoi) theme.moi else theme.texte; val f = if (c.avecMoi) fg else ft
                g.texte(hm(c.debutMs) + (if (c.dureeS > 0) " · " + c.dureeS + " s" else ""), marge, y, theme.gris, ft)
                val la = loc(c.locA, c.origA); val lb = loc(c.locB, c.origB)
                g.texte(c.a, x(0.12f), y, col, f)
                if (la.isNotEmpty()) g.texte(la, x(0.12f) + g.getFontMetrics(f).stringWidth(c.a + " "), y, theme.gris, if (la.startsWith("~")) fi else ft)
                g.texte(c.b, x(0.33f), y, col, f)
                if (lb.isNotEmpty()) g.texte(lb, x(0.33f) + g.getFontMetrics(f).stringWidth(c.b + " "), y, theme.gris, if (lb.startsWith("~")) fi else ft)
                g.texte(c.distanceKm?.toString() ?: "", x(0.545f), y, theme.gris, ft)
                g.texte(c.cotes, x(0.60f), y, theme.gris, ft)
                g.texte(coupe(g, ft, etapes(c.etapes), x(0.955f) - x(0.655f)), x(0.655f), y, theme.gris, ft)
                g.texte(if (c.complet) "✓" else "·", x(0.965f), y, if (c.complet) theme.ok else theme.gris, fg)
                y += ligne
            }
            is El.Cq -> {
                val c = e.c; val col = if (c.moi) theme.moi else theme.texte; val f = if (c.moi) fg else ft
                g.texte(hm(c.premiereMs), marge, y, theme.gris, ft)
                g.texte(c.qui, x(0.12f), y, col, f)
                val lq = loc(c.locator, c.orig)
                if (lq.isNotEmpty()) g.texte(lq, x(0.12f) + g.getFontMetrics(f).stringWidth(c.qui + " "), y, theme.gris, if (lq.startsWith("~")) fi else ft)
                g.texte(c.nb.toString(), x(0.33f), y, theme.gris, ft)
                g.texte(coupe(g, ft, if (c.repondus.isEmpty()) "—" else c.repondus.joinToString(" "), x(0.97f) - x(0.38f)), x(0.38f), y, if (c.repondus.isEmpty()) theme.gris else theme.ok, ft)
                y += ligne
            }
            El.Espace -> y += ligne * 0.6f
        }
        if (els.isEmpty()) g.texte(t("journal_lia_vide"), marge, y, theme.gris, ft)
        // The foot: the legend, and the page.
        val fp = RenduPc.police(9f * u)
        g.texte(coupe(g, fp, "✓ " + t("journal_lia_leg_ok") + " · ~ " + t("journal_lia_leg_orig") + " · → ← ↔ " + t("journal_lia_leg_cotes"), larg), marge, h - marge * 0.55f, theme.gris, fp)
        if (n > 1) g.texte((k + 1).toString() + "/" + n, w - marge, marge + 18f * u, theme.gris, RenduPc.police(14f * u, true), droite = true)
        g.dispose()
        return b
    }

    private fun decoupeDe(w: Int, h: Int, sc: RenduPc.Scene): List<List<El>> {
        val r = sc.liaisons ?: LiaisonsFt.Resultat(emptyList(), emptyList(), emptyList())
        val u = RenduPc.echelle(w, h) * 1.05f
        val marge = 34f * u; val ligne = 14.5f * u
        val premiere = (h - 2 * marge - 53f * u + 20f * u) / ligne - 0.5f
        val suite = (h - 2 * marge - 30f * u + 20f * u) / ligne - 0.5f
        return decoupe(elements(r), premiere.coerceAtLeast(6f), suite.coerceAtLeast(6f))
    }

    /** How many cards the list takes in a frame [w]×[h]. */
    fun nbPages(w: Int, h: Int, sc: RenduPc.Scene): Int = decoupeDe(w, h, sc).size

    /** The cards, every contact and CQ in them, in as many pages as it takes. */
    fun pages(w: Int, h: Int, sc: RenduPc.Scene, theme: Theme = SOMBRE): List<BufferedImage> {
        val l = decoupeDe(w, h, sc)
        return l.mapIndexed { k, p -> pageDe(w, h, sc, p, k, l.size, theme) }
    }

    /** The first card (the older single-card use). */
    fun image(w: Int, h: Int, sc: RenduPc.Scene): BufferedImage = pages(w, h, sc).first()

    /** The whole list as one tall picture of width [w]. */
    fun uneImage(w: Int, sc: RenduPc.Scene, theme: Theme = SOMBRE): BufferedImage {
        val r = sc.liaisons ?: LiaisonsFt.Resultat(emptyList(), emptyList(), emptyList())
        val els = elements(r)
        val u = RenduPc.echelle(w, w * 9 / 16) * 1.05f
        val marge = 34f * u; val ligne = 14.5f * u
        val h = (2 * marge + 33f * u + els.sumOf { poids(it).toDouble() }.toFloat() * ligne + 20f * u).toInt().coerceAtLeast(300)
        return pageDe(w, h, sc, els, 0, 1, theme)
    }

    /**
     * The table alone as files in [sortie]: one PNG when it all fits in one picture, else a ZIP of PNGs (a page each, « tableau-ft-<sat>-<date>-01.png »…);
     * [une]: one tall picture instead of pages; [clair]: the light card. Null when no pass of [scenes] has a contact or a CQ.
     */
    fun exporte(scenes: List<RenduPc.Scene>, une: Boolean, clair: Boolean, sortie: File, progres: (Float) -> Unit = {}): File? {
        val theme = if (clair) CLAIR else SOMBRE
        val horodate = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val images = ArrayList<Pair<String, BufferedImage>>()
        for ((i, sc) in scenes.withIndex()) {
            val r = sc.liaisons ?: continue
            if (r.contacts.isEmpty() && r.cqs.isEmpty()) continue
            val e = sc.e
            val base = "tableau-ft-" + e.satName.replace(Regex("[^A-Za-z0-9-]"), "-") + "-" + horodate.format(java.util.Date(e.debutMs)) + "Z"
            val (w, h) = RenduPc.tailleImage(sc)
            if (une) images += "$base.png" to uneImage(w, sc, theme)
            else pages(w, h, sc, theme).let { l -> l.forEachIndexed { k, im -> images += (if (l.size > 1) "$base-%02d.png".format(k + 1) else "$base.png") to im } }
            progres((i + 1f) / scenes.size * 0.8f)
        }
        if (images.isEmpty()) return null
        sortie.mkdirs()
        val nom = "SatMe_" + scenes[0].e.satName.replace(Regex("[^A-Za-z0-9-]"), "-") + "_" + horodate.format(java.util.Date(scenes[0].e.debutMs)) + "Z_tableau-ft"
        return if (images.size == 1) File(sortie, "$nom.png").also { javax.imageio.ImageIO.write(images[0].second, "png", it) }
        else File(sortie, "$nom.zip").also { f ->
            java.util.zip.ZipOutputStream(f.outputStream().buffered()).use { z ->
                for ((nm, im) in images) { z.putNextEntry(java.util.zip.ZipEntry(nm)); javax.imageio.ImageIO.write(im, "png", z); z.closeEntry() }
            }
        }
    }
}
