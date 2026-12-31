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
import fr.f4ioz.satcombo.sstv.CompositionSstv.Fond
import fr.f4ioz.satcombo.sstv.CompositionSstv.Texte
import fr.f4ioz.satcombo.sstv.IndicatifSstv
import fr.f4ioz.satcombo.sstv.SstvMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage

/** The one drawing of an SSTV composition: the expected pixels (layers, crop, size per mode, text, callsign band). */
class RenduSstvPcTest {
    private val v = CompositionSstv.Valeurs("F4IOZ", "JN18FS", 1_798_000_000_000L)

    /** A source: left half red, right half blue, a green square in the middle. */
    private val source = BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB).also { b ->
        for (y in 0 until 300) for (x in 0 until 400) b.setRGB(x, y, if (x in 180..219 && y in 130..169) 0x00FF00 else if (x < 200) 0xFF0000 else 0x0000FF)
    }
    private fun sources(src: String, w: Int, h: Int): BufferedImage? = if (src == "collee:0123456789abcdef.png") source else null

    private fun px(b: BufferedImage, x: Int, y: Int) = b.getRGB(x, y) and 0xFFFFFF
    private fun proche(c: Int, attendu: Int, tol: Int = 24) =
        listOf(16, 8, 0).all { s -> kotlin.math.abs((c shr s and 0xFF) - (attendu shr s and 0xFF)) <= tol }

    @Test fun la_taille_est_celle_du_mode() {
        for (nom in listOf("Robot 36", "Martin M1", "Scottie S1", "PD 120", "PD 240")) {
            val m = SstvMode.byName(nom)!!
            val b = RenduSstvPc.compose(Composition(mode = nom), m, v, ::sources)
            assertEquals(nom, m.width, b.width); assertEquals(nom, m.height, b.height)
            assertEquals(m.width * m.height, RenduSstvPc.final(Composition(mode = nom), m, v, ::sources).size)
        }
    }

    @Test fun un_fond_uni_est_de_sa_couleur() {
        val m = SstvMode.byName("Robot 36")!!
        val b = RenduSstvPc.compose(Composition(fond = Fond("uni", couleur = 0x336699)), m, v, ::sources)
        for ((x, y) in listOf(0 to 0, 160 to 120, 319 to 239)) assertEquals(0x336699, px(b, x, y))
    }

    @Test fun le_recadrage_et_le_zoom_choisissent_la_partie_de_la_photo() {
        val m = SstvMode.byName("Martin M1")!!   // 320×256
        // Whole: red on the left, blue on the right, green in the middle.
        val tout = RenduSstvPc.compose(Composition(fond = Fond("collee:0123456789abcdef.png")), m, v, ::sources)
        assertTrue(proche(px(tout, 20, 128), 0xFF0000)); assertTrue(proche(px(tout, 300, 128), 0x0000FF)); assertTrue(proche(px(tout, 160, 128), 0x00FF00))
        // Zoom 3 on the left quarter: all red.
        val gauche = RenduSstvPc.compose(Composition(fond = Fond("collee:0123456789abcdef.png", zoom = 3.0, cx = 0.2, cy = 0.5)), m, v, ::sources)
        for ((x, y) in listOf(5 to 5, 160 to 128, 314 to 250)) assertTrue(proche(px(gauche, x, y), 0xFF0000))
        // Zoom 3 on the right quarter: all blue.
        val droite = RenduSstvPc.compose(Composition(fond = Fond("collee:0123456789abcdef.png", zoom = 3.0, cx = 0.85, cy = 0.5)), m, v, ::sources)
        for ((x, y) in listOf(5 to 5, 160 to 128, 314 to 250)) assertTrue(proche(px(droite, x, y), 0x0000FF))
        // A source that cannot be read: the plain colour, never an error.
        val absent = RenduSstvPc.compose(Composition(fond = Fond("collee:ffffffffffffffff.png", couleur = 0x102030)), m, v, ::sources)
        assertEquals(0x102030, px(absent, 160, 128))
    }

    @Test fun un_texte_est_ecrit_a_sa_place_dans_sa_couleur_avec_un_contour() {
        val m = SstvMode.byName("Martin M1")!!
        val c = Composition(fond = Fond("uni", couleur = 0x808080), textes = listOf(Texte("{MOI}", 0.25, 0.5, 0.2, 0xFFFF00)))
        val b = RenduSstvPc.compose(c, m, v, ::sources)
        // The text's box: from (80, 128), about 51 px high; yellow inside, black around its letters; nothing outside.
        var jaune = 0; var noir = 0
        for (y in 120 until 200) for (x in 70 until 320) { val p = px(b, x, y); if (proche(p, 0xFFFF00, 10)) jaune++; if (proche(p, 0, 10)) noir++ }
        assertTrue("jaune $jaune", jaune > 400); assertTrue("noir $noir", noir > 200)
        for (y in 0 until 110) for (x in 0 until 320) assertEquals(0x808080, px(b, x, y))
        for (y in 0 until 256) for (x in 0 until 70) assertEquals(0x808080, px(b, x, y))
        // Without its outline: no black.
        val sans = RenduSstvPc.compose(c.copy(textes = listOf(Texte("{MOI}", 0.25, 0.5, 0.2, 0xFFFF00, contour = false))), m, v, ::sources)
        var n = 0; for (y in 0 until 256) for (x in 0 until 320) if (proche(px(sans, x, y), 0, 30)) n++
        assertEquals(0, n)
    }

    @Test fun la_vignette_et_le_cadre_se_posent_par_dessus() {
        val m = SstvMode.byName("Martin M1")!!
        val c = Composition(fond = Fond("uni", couleur = 0x000000), cadre = CompositionSstv.Cadre(0xFFD54A, 4),
            vignette = CompositionSstv.Incrust("collee:0123456789abcdef.png", 0.5, 0.5, 0.25, bord = false))
        val b = RenduSstvPc.compose(c, m, v, ::sources)
        assertEquals(0xFFD54A, px(b, 0, 0)); assertEquals(0xFFD54A, px(b, 319, 255)); assertEquals(0xFFD54A, px(b, 3, 100))
        assertEquals(0x000000, px(b, 4 + 5, 100))
        // The thumbnail: 80 px wide from (160, 128), its left red, its right blue.
        assertTrue(proche(px(b, 165, 150), 0xFF0000)); assertTrue(proche(px(b, 235, 150), 0x0000FF))
        assertEquals(0x000000, px(b, 150, 150))
    }

    @Test fun le_rendu_final_porte_la_bande_de_l_indicatif_comme_toute_emission() {
        val m = SstvMode.byName("Robot 36")!!
        val c = Composition(fond = Fond("uni", couleur = 0x336699))
        val f = RenduSstvPc.final(c, m, v, ::sources)
        val bande = IndicatifSstv.hauteurBande(m.height)
        assertEquals(IndicatifSstv.FOND, f[1 * m.width + 1])
        assertTrue((0 until bande * m.width).any { f[it] == IndicatifSstv.ENCRE })
        assertEquals(0x336699, f[(bande + 5) * m.width + 5])
        // The same pixels for the same composition: the preview is what is sent.
        assertTrue(f.contentEquals(RenduSstvPc.final(c, m, v, ::sources)))
    }
}
