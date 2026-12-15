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
import java.io.File
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class LogoFilmPcTest {
    private fun rouge(w: Int, h: Int) = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { b ->
        for (y in 0 until h) for (x in 0 until w) b.setRGB(x, y, 0xFFFF0000.toInt())
    }
    private fun fond(w: Int, h: Int) = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { b ->
        val g = b.createGraphics(); g.color = Color.BLACK; g.fillRect(0, 0, w, h); g.dispose()
    }

    @Test fun placeEtTaille() {
        // Width 20 % of 1000, a square: 200×200; top right corner (x = 1, y = 0).
        val r = LogoFilmPc.rect(100, 100, 1f, 0f, 0.2f, 1000f, 500f)!!
        assertEquals(listOf(800f, 0f, 200f, 200f), r.toList())
        // Bottom left.
        assertEquals(listOf(0f, 300f), LogoFilmPc.rect(100, 100, 0f, 1f, 0.2f, 1000f, 500f)!!.take(2))
        // A tall picture never taller than the frame.
        val t = LogoFilmPc.rect(100, 1000, 0.5f, 0.5f, 0.6f, 1000f, 500f)!!
        assertEquals(500f, t[3], 0.01f); assertEquals(50f, t[2], 0.01f)
        assertNull(LogoFilmPc.rect(0, 10, 0f, 0f, 0.2f, 100f, 100f))
    }

    @Test fun opaciteEtCopie() {
        val b = fond(100, 100)
        val lg = LogoFilmPc.Logo(rouge(10, 10), 0f, 0f, 0.5f, 0.5f)
        val c = LogoFilmPc.sur(b, lg)
        // Half-opaque red over black: about 128; the original is not drawn on.
        assertTrue(Math.abs(((c.getRGB(5, 5) shr 16) and 255) - 128) <= 2)
        assertEquals(0, b.getRGB(5, 5) and 0xFFFFFF)
        // Outside the picture (50×50 at the top left) nothing changed.
        assertEquals(0, c.getRGB(90, 90) and 0xFFFFFF)
        assertTrue(LogoFilmPc.sur(b, null) === b)
    }

    @Test fun enregistreReduitEtGardeLAlpha() {
        val d = File.createTempFile("logo", "").let { it.delete(); it.also { f -> f.mkdirs() } }
        try {
            val src = File(d, "grand.png"); javax.imageio.ImageIO.write(rouge(2000, 1000), "png", src)
            val dest = File(d, "sous/logo.png")
            assertNull(LogoFilmPc.enregistre(src, dest))
            val k = javax.imageio.ImageIO.read(dest)
            assertEquals(1024, k.width); assertEquals(512, k.height); assertTrue(k.colorModel.hasAlpha())
            // Not a picture: refused, the kept one stays.
            val txt = File(d, "x.txt"); txt.writeText("pas une image")
            assertNotNull(LogoFilmPc.enregistre(txt, dest)); assertTrue(dest.isFile)
            // The request's words.
            val p = mapOf("logo" to "1", "logoX" to "0.1", "logoY" to "0.2", "logoL" to "0.9", "logoO" to "0.3")
            val lg = LogoFilmPc.depuis({ p[it].orEmpty() }, dest)!!
            assertEquals(0.1f, lg.x, 0f); assertEquals(LogoFilmPc.L_MAX, lg.l, 0f); assertEquals(0.3f, lg.opacite, 0f)
            assertNull(LogoFilmPc.depuis({ if (it == "logo") "0" else "" }, dest))
            assertNull(LogoFilmPc.depuis({ p[it].orEmpty() }, File(d, "absent.png")))
        } finally { d.deleteRecursively() }
    }

    private fun disque(w: Int, h: Int, fond: Int, marge: Int = 0) = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { b ->
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - w / 2.0; val dy = y - h / 2.0; val r = (minOf(w, h) / 2 - marge) * 0.6
            b.setRGB(x, y, if (dx * dx + dy * dy <= r * r) 0xFFFF0000.toInt() else fond)
        }
    }

    @Test fun enleveLeFondBlancAutourDuDisque() {
        val o = disque(100, 100, 0xFFFFFFFF.toInt())
        val r = LogoFilmPc.enleveFond(o, 20)
        assertEquals(0, r.getRGB(0, 0) ushr 24); assertEquals(0, r.getRGB(99, 50) ushr 24)
        assertEquals(255, r.getRGB(50, 50) ushr 24); assertEquals(0xFF0000, r.getRGB(50, 50) and 0xFFFFFF)
        // The edge is softened over about a pixel: a kept pixel next to the background is less opaque.
        var doux = 0; for (x in 0 until 100) { val a = r.getRGB(x, 50) ushr 24; if (a in 1..254) doux++ }
        assertTrue(doux in 1..4)
        // The original is untouched.
        assertEquals(0xFFFFFF, o.getRGB(0, 0) and 0xFFFFFF)
    }

    @Test fun toleranceZeroEtMax() {
        // A slightly off-white background: tolerance 0 keeps it, a normal tolerance removes it, the maximum removes all that is reachable.
        val o = disque(60, 60, 0xFFF8F8F8.toInt()); o.setRGB(0, 0, 0xFFFFFFFF.toInt())
        val zero = LogoFilmPc.enleveFond(o, 0)
        assertEquals(0, zero.getRGB(0, 0) ushr 24); assertTrue(zero.getRGB(59, 59) ushr 24 > 0)
        assertEquals(0, LogoFilmPc.enleveFond(o, 10).getRGB(59, 59) ushr 24)
        val max = LogoFilmPc.enleveFond(o, 100)
        assertEquals(0, max.getRGB(30, 30) ushr 24)
    }

    @Test fun pipetteChoisitLaCouleur() {
        val o = disque(60, 60, 0xFF00FF00.toInt())
        // Eyedropper on red: the edge is green, nothing reachable matches red from the edge, so the green stays.
        val r = LogoFilmPc.enleveFond(o, 10, 0xFF0000)
        assertTrue(r.getRGB(0, 0) ushr 24 > 0)
        assertEquals(0, LogoFilmPc.enleveFond(o, 10, 0x00FF00).getRGB(0, 0) ushr 24)
    }

    @Test fun imageDejaTransparenteInchangee() {
        val o = BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB)
        for (y in 10 until 30) for (x in 10 until 30) o.setRGB(x, y, 0xFF3366CC.toInt())
        val r = LogoFilmPc.enleveFond(o, 30)
        assertTrue(r === o)
        assertEquals(0xFF3366CC.toInt(), r.getRGB(20, 20))
    }

    @Test fun rogneLesMarges() {
        val o = BufferedImage(100, 80, BufferedImage.TYPE_INT_ARGB)
        for (y in 20 until 60) for (x in 30 until 70) o.setRGB(x, y, 0xFFFF0000.toInt())
        val r = LogoFilmPc.rogne(o)
        assertEquals(40, r.width); assertEquals(40, r.height)
        // Uniform margins too (white).
        val b = BufferedImage(100, 80, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 80) for (x in 0 until 100) b.setRGB(x, y, 0xFFFFFFFF.toInt())
        for (y in 20 until 60) for (x in 30 until 70) b.setRGB(x, y, 0xFF0000FF.toInt())
        assertEquals(40, LogoFilmPc.rogne(b).width)
        // Nothing to cut, or all margin: unchanged.
        val plein = rouge(10, 10); assertTrue(LogoFilmPc.rogne(plein) === plein)
    }

    @Test fun enregistreGardeLOriginalEtAppliqueNonDestructif() {
        val dir = File.createTempFile("satme-logo-t", "").also { it.delete(); it.mkdirs() }
        try {
            val src = File(dir, "src.png"); javax.imageio.ImageIO.write(disque(100, 100, 0xFFFFFFFF.toInt()), "png", src)
            val dest = File(dir, "journal/logo-film.png")
            assertNull(LogoFilmPc.enregistre(src, dest))
            assertTrue(LogoFilmPc.origine(dest).isFile)
            assertTrue(LogoFilmPc.applique(dest, LogoFilmPc.Reglages(rogner = true, fond = true, tol = 20)))
            val t = javax.imageio.ImageIO.read(dest)
            assertTrue(t.width < 100); assertEquals(0, t.getRGB(0, 0) ushr 24)
            // Back to the original.
            assertTrue(LogoFilmPc.applique(dest, LogoFilmPc.Reglages()))
            val o = javax.imageio.ImageIO.read(dest)
            assertEquals(100, o.width); assertEquals(255, o.getRGB(0, 0) ushr 24)
        } finally { dir.deleteRecursively() }
    }
}
