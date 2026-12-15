/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.sstv.Planche
import fr.f4ioz.satcombo.sstv.SstvMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage

/** An incomplete picture is shown at normal size, from the top, not zoomed to fill its box. */
class PlanchePartiellePcTest {
    private val valeurs = PlancheRenduPc.Valeurs("F4IOZ", "Olivier", "JN18DU", "", "")

    /** Left half red, right half blue, [h] rows of 320. */
    private fun image(h: Int) = BufferedImage(320, h, BufferedImage.TYPE_INT_RGB).also { b ->
        for (y in 0 until h) for (x in 0 until 320) b.setRGB(x, y, if (x < 160) 0xFF0000 else 0x0000FF)
    }

    private fun rendu(img: BufferedImage): Pair<BufferedImage, java.awt.geom.Rectangle2D.Float> {
        val m = Planche.genereGrille("g", "g", 1).copy(legende = false, numeros = false, cases = listOf(Planche.Zone(0.2f, 0.2f, 0.4f, 0.4f * 1.414f * 0.75f)))
        val shot = SstvMeta.SstvShot(fileName = "a.png", satName = "ISS", timeMs = 1L, mode = "Robot 36", complete = false)
        val b = PlancheRenduPc.dessine(m, null, 1600, mapOf(0 to (img to shot)), valeurs, logo = null)
        val z = m.cases[0]
        return b to java.awt.geom.Rectangle2D.Float(z.x * b.width, z.y * b.height, z.w * b.width, z.h * b.height)
    }

    @Test fun une_image_coupee_garde_sa_taille_et_laisse_le_bas_vide() {
        assertTrue(PlancheRenduPc.partielle(image(120)))
        assertTrue(!PlancheRenduPc.partielle(image(240)))
        val (b, r) = rendu(image(120))
        // Half of the 240 rows received: the picture fills the box's top half, at the box's full width.
        val x0 = (r.x + r.width * 0.1f).toInt(); val x1 = (r.x + r.width * 0.9f).toInt()
        assertEquals(0xFF0000, b.getRGB(x0, (r.y + r.height * 0.25f).toInt()) and 0xFFFFFF)
        assertEquals(0x0000FF, b.getRGB(x1, (r.y + r.height * 0.25f).toInt()) and 0xFFFFFF)
        // Not zoomed: the left red and the right blue both still show at the very sides of the box.
        assertEquals(0xFF0000, b.getRGB((r.x + 3).toInt(), (r.y + r.height * 0.25f).toInt()) and 0xFFFFFF)
        // The rows not received: blank (dark), not the picture stretched down.
        val bas = b.getRGB(x0, (r.y + r.height * 0.8f).toInt()) and 0xFFFFFF
        assertTrue("bas ${bas.toString(16)}", bas != 0xFF0000 && bas != 0x0000FF)
    }
}
