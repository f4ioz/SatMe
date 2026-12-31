/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.sstv.LecteurTexte
import fr.f4ioz.satcombo.sstv.SstvMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/** The pictures received read in the background: a false reader, then the real one when its models are on this PC. */
class LectureSstvPcTest {
    private val d = java.nio.file.Files.createTempDirectory("satme-lecture").toFile().apply { deleteOnExit() }
    private val images = File(d, "sstv").apply { mkdirs() }

    private fun image(nom: String, vararg textes: String, fsk: String = ""): File {
        val i = BufferedImage(320, 256, BufferedImage.TYPE_INT_RGB)
        i.createGraphics().apply {
            color = Color(0x20, 0x40, 0x70); fillRect(0, 0, 320, 256); color = Color.WHITE; font = Font(Font.SANS_SERIF, Font.BOLD, 30)
            textes.forEachIndexed { k, t -> drawString(t, 24, 70 + 60 * k) }; dispose()
        }
        val f = File(images, nom); ImageIO.write(i, "png", f)
        if (fsk.isNotEmpty()) SstvMeta.change(f) { it.copy(idFin = fsk) }
        return f
    }
    private fun nom(h: String) = "SatMe_SSTV_QO-100_20261228_${h}Z_MartinM1.png"
    private fun service(l: List<LecteurTexte.Ligne>) = LectureSstvPc(StockageMemoire(), d, { images }, moi = { "F4IOZ" }, lit = { _, _, _ -> l }, attenteMs = 0)
    private val ligne = LecteurTexte.Ligne("CQ SSTV de G4XYZ", 0.98f, 20, 100, 300, 130)

    @Test fun `une image recue est lue puis envoyee, et tout est garde`() {
        val s = service(listOf(ligne)); s.demarre()
        val n = nom("120000"); image(n)
        val fini = CountDownLatch(1); var alors = ""
        s.recue(n) { alors = s.emetteurSur(n); fini.countDown() }
        assertTrue(fini.await(20, TimeUnit.SECONDS)); assertEquals("G4XYZ", alors)
        val j = s.json(true); assertEquals("G4XYZ", j.getJSONObject("images").getJSONObject(n).getString("e")); assertEquals("sur", j.getJSONObject("images").getJSONObject(n).getString("s"))
        assertTrue(!s.json(false).has("images")); assertTrue(s.version > 0)
        s.arrete()
        assertTrue(File(d, "sstv-lus.json").readText().contains("G4XYZ"))
    }

    @Test fun `sans lecteur ou coupee, l'image part tout de suite`() {
        val s = LectureSstvPc(StockageMemoire(), d, { images }); var n = 0
        s.recue(nom("130000")) { n++ }; assertEquals(1, n)
        val t = service(listOf(ligne)); t.action("actif") { "0" }; t.recue(nom("130000")) { n++ }; assertEquals(2, n)
        assertEquals("lecteur non installé", s.action("relire") { "" }); assertEquals("inconnu", s.action("x") { "" })
        assertTrue(!s.json(false).getBoolean("installe"))
    }

    @Test fun `le site recoit l'emetteur meme si l'image est illisible`() {
        val s = service(emptyList()); s.demarre(); File(images, nom("140000")).writeText("pas une image")
        val fini = CountDownLatch(1); s.recue(nom("140000")) { fini.countDown() }
        assertTrue(fini.await(20, TimeUnit.SECONDS)); assertEquals("", s.emetteurSur(nom("140000"))); s.arrete()
    }

    /** With the models (SATME_LECTEUR: the folder holding « ia/ »): PP-OCRv6 on a drawn picture. */
    @Test fun `le vrai lecteur`() {
        val l = System.getenv("SATME_LECTEUR")?.let { LecteurSstvPc(File(it)) }
        assumeTrue(l != null && l.installe())
        val f = image(nom("150000"), "CQ SSTV", "de EA4ABC", "IN80DK"); val i = ImageIO.read(f)
        val t = LecteurTexte(l!!).lis(i.getRGB(0, 0, 320, 256, null, 0, 320), 320, 256)
        val e = fr.f4ioz.satcombo.sstv.ElementsImage.lis(t, 256)
        assertEquals("$t", "EA4ABC", e.emetteur); assertEquals(listOf("IN80DK"), e.locators)
        l.libere()
    }
}
