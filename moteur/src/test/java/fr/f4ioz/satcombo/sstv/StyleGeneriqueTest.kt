/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.Random

/**
 * A footer of a series the styles do not know, found by the station from
 * pictures made here with other fonts, colours and places (synthetic footers).
 */
class StyleGeneriqueTest {

    /** One way of drawing the footer. */
    private class Pied(val police: Font, val texte: Color, val x: Int, val y: Int, val fond: Color, val clair: Boolean)

    private val PIEDS = listOf(
        Pied(Font("SansSerif", Font.BOLD, 13), Color(255, 255, 255), 240, 205, Color(10, 10, 20), true),
        Pied(Font("Serif", Font.PLAIN, 14), Color(255, 220, 60), 120, 190, Color(15, 25, 15), true),
        Pied(Font("Monospaced", Font.BOLD, 13), Color(20, 20, 20), 200, 215, Color(235, 235, 225), false),
    )

    /** The picture of slide [n]: its own photo (blocks), a title, the callsign line, the footer « n/12 » moved by [jx], [jy]. */
    private fun image(p: Pied, n: Int, graine: Long, jx: Int, jy: Int): IntArray {
        val b = BufferedImage(320, 240, BufferedImage.TYPE_INT_RGB)
        val g = b.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = p.fond; g.fillRect(0, 0, 320, 240)
        val q = Random(n * 7919L)
        for (cy in 1 until 8) for (cx in 1 until 12) {
            val v = 40 + q.nextInt(150)
            g.color = if (p.clair) Color(v, v, v) else Color(255 - v / 2, 255 - v / 2, 255 - v / 2)
            g.fillRect(cx * 20, cy * 12, 20, 12)
        }
        g.color = p.texte
        g.font = Font("SansSerif", Font.PLAIN, 11); g.drawString("Slide title number $n of the series", 10, 170 + n % 3)
        g.font = p.police
        g.drawString("$n/12", p.x + jx - (if (n >= 10) 8 else 0), p.y + jy)
        g.drawString("NA1SS", 6, 236); g.drawString("RS0ISS", 250, 236)
        g.dispose()
        val r = Random(graine)
        return IntArray(320 * 240) { val c = b.getRGB(it % 320, it / 320); val d = (r.nextGaussian() * 4).toInt()
            fun k(s: Int) = (((c shr s) and 0xFF) + d).coerceIn(0, 255)
            (0xFF shl 24) or (k(16) shl 16) or (k(8) shl 8) or k(0) }
    }

    private fun gris(px: IntArray) = LectureDiapo.gris(px, 320, 240)

    @Test fun le_pied_d_une_serie_inconnue_est_trouve_avec_d_autres_polices_couleurs_et_places() {
        for ((k, p) in PIEDS.withIndex()) {
            val jeu = ArrayList<Pair<IntArray, Int>>()
            val r = Random(k.toLong())
            for (boucle in 0..1) for (n in listOf(3, 4, 5, 6, 7, 8))
                jeu += gris(image(p, n, boucle * 50L + n, r.nextInt(3) - 1, r.nextInt(3) - 1)) to n
            val st = StyleGenerique.decouvre(jeu, "?36")
            assertNotNull("pied $k", st)
            // The « /12 » of that style is then found in a new picture, and in the right place (± the jitter).
            val nouveau = gris(image(p, 9, 777L, 1, 0))
            val (x, y, c) = LectureDiapo.cherche(nouveau, st!!)!!
            assertTrue("pied $k corrélation $c", c >= 0.7f)
            assertTrue("pied $k place $x,$y", Math.abs(y - (p.y - 12)) <= 8)
        }
    }

    @Test fun les_nombres_s_apprennent_puis_se_lisent_sans_faux_meme_a_deux_chiffres() {
        val p = PIEDS[0]
        val jeu = ArrayList<Pair<IntArray, Int>>()
        for (boucle in 0..1) for (n in 1..12) jeu += gris(image(p, n, boucle * 50L + n, boucle, 0)) to n
        val st = StyleGenerique.decouvre(jeu.filterIndexed { i, _ -> i % 12 < 8 }, "?36")!!
        val ap = Appris()
        // Learnt from two loops, as the station does from the slides it knows.
        for ((i, e) in jeu.withIndex()) {
            val (x, y, c) = LectureDiapo.cherche(e.first, st)!!
            if (c < 0.7f) continue
            ap.apprend(st.nom, e.second, ap.zone(e.first, x, y, st.bh), st.bh, "i$i")
        }
        assertTrue("appris ${ap.actifs(st.nom)}", ap.actifs(st.nom).size >= 8)
        // A third loop with another jitter and noise: right or not read, never wrong.
        var justes = 0
        for (n in 1..12) {
            val g = gris(image(p, n, 900L + n, -1, 1))
            val (x, y, c) = LectureDiapo.cherche(g, st)!!
            val lu = if (c >= 0.6f) ap.lit(g, st.nom, x, y, st.bh) else null
            assertTrue("$n lu $lu", lu == null || lu == n)
            if (lu == n) justes++
        }
        assertTrue("justes $justes", justes >= 8)
    }

    @Test fun sans_numero_qui_change_ou_avec_un_seul_numero_rien_n_est_invente() {
        val p = PIEDS[0]
        // One slide only: nothing says which glyphs are the number.
        val un = (0..5).map { gris(image(p, 4, it.toLong(), 0, 0)) to 4 }
        assertNull(StyleGenerique.decouvre(un))
        // Pure noise: no footer.
        val r = Random(1)
        val bruit = (0..7).map { IntArray(320 * 240) { r.nextInt(256) } to (it % 4 + 1) }
        assertNull(StyleGenerique.decouvre(bruit))
    }

    @Test fun le_registre_garde_les_styles_en_prive() {
        val d = Files.createTempDirectory("reg").toFile()
        try {
            val s = LectureDiapo.Style("?36", FloatArray(20 * 13) { it.toFloat() % 255 }, 20, 13, 24, emptyMap(), 10)
            StyleGenerique.Registre(File(d, "s.json")).ajoute(s)
            val l = StyleGenerique.Registre(File(d, "s.json")).styles()
            assertEquals(1, l.size); assertEquals("?36", l[0].nom); assertEquals(20, l[0].bl)
        } finally { d.deleteRecursively() }
    }
}
