/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.awt.Color
import java.awt.image.BufferedImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TexteFilmPcTest {
    private fun noir(w: Int, h: Int) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { b ->
        val g = b.createGraphics(); g.color = Color.BLACK; g.fillRect(0, 0, w, h); g.dispose()
    }
    /** Pixels not black in the rectangle [x0,x1)×[y0,y1). */
    private fun clairs(b: BufferedImage, x0: Int, y0: Int, x1: Int, y1: Int): Int {
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) if ((b.getRGB(x, y) and 0xFFFFFF) != 0) n++
        return n
    }

    @Test fun analyse() {
        val l = TexteFilmPc.depuis("""[{"t":"Été à Orléans \"ok\"","x":0.2,"y":2,"s":0.5,"c":"#FFD166","f":false},{"t":"   "},{"x":0.1},{"t":"b"}]""")
        assertEquals(2, l.size)
        assertEquals("Été à Orléans \"ok\"", l[0].texte)
        assertEquals(0.2f, l[0].x, 0f); assertEquals(1f, l[0].y, 0f); assertEquals(TexteFilmPc.TAILLE_MAX, l[0].taille, 0f)
        assertEquals(0xFFD166, l[0].couleur); assertEquals(false, l[0].fond)
        assertEquals(0xFFFFFF, l[1].couleur); assertEquals(true, l[1].fond)
        assertTrue(TexteFilmPc.depuis("").isEmpty()); assertTrue(TexteFilmPc.depuis("pas du json").isEmpty())
    }

    @Test fun memorisation() {
        val l = TexteFilmPc.depuis("""[{"t":"ligne 1\nligne 2 é","x":0.3,"y":0.4,"s":0.06,"c":"3FE0C8","f":true}]""")
        val r = TexteFilmPc.depuis(TexteFilmPc.versJson(l))
        assertEquals(l[0].texte, r[0].texte); assertEquals(l[0].x, r[0].x, 1e-6f); assertEquals(l[0].couleur, r[0].couleur); assertEquals(true, r[0].fond)
    }

    @Test fun dessineAuBonEndroit() {
        val b = noir(400, 300)
        val c = TexteFilmPc.sur(b, TexteFilmPc.depuis("""[{"t":"Bonjour","x":0.5,"y":0.2,"s":0.08}]"""))
        // Untouched source; the text is around the top-centre, nothing at the bottom.
        assertEquals(0, clairs(b, 0, 0, 400, 300))
        assertTrue(clairs(c, 100, 20, 300, 100) > 50)
        assertEquals(0, clairs(c, 0, 200, 400, 300))
    }

    @Test fun retourALaLigneEtCadre() {
        val long = "mot ".repeat(60).trim()
        val c = TexteFilmPc.sur(noir(300, 300), TexteFilmPc.depuis("""[{"t":"$long","x":1,"y":1,"s":0.06,"f":false}]"""))
        // Wrapped over several lines (more than one row band touched) and kept inside the frame (no exception, pixels near the bottom).
        assertTrue(clairs(c, 0, 150, 300, 300) > 100)
        assertTrue(clairs(c, 0, 0, 300, 40) == 0)
    }

    @Test fun videIgnore() {
        val b = noir(50, 50)
        assertSame(b, TexteFilmPc.sur(b, emptyList()))
        assertSame(b, TexteFilmPc.sur(b, TexteFilmPc.depuis("""[{"t":" "}]""")))
    }
}
