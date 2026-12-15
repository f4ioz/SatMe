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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

/**
 * HamDRM on the PC: off until switched on, the sound of a real recording (Y_c8Q-PmE04.wav, 175 s, 48 kHz stereo, a
 * 16-QAM picture) played into the card's listener as a sound card would deliver it, up to the picture in the gallery,
 * the state the page reads (mode, width, QAM, callsign, spectrum, constellation) and the file's safety. Skipped when
 * the recording is absent (folder in HAMDRM_WAV, else ~/lecture-autres/hamdrm-donnees/youtube).
 */
class HamDrmPcTest {

    private fun wav(nom: String): File? {
        val v = System.getenv("HAMDRM_WAV")
        val d = if (!v.isNullOrBlank()) File(v) else File(System.getProperty("user.home"), "lecture-autres/hamdrm-donnees/youtube")
        return File(d, nom).takeIf { it.isFile }
    }

    /** Left channel of a 16-bit PCM WAV, and its rate. */
    private fun lit(f: File): Pair<ShortArray, Int> = RandomAccessFile(f, "r").use { r ->
        val t = ByteArray(44); r.readFully(t)
        val b = ByteBuffer.wrap(t).order(ByteOrder.LITTLE_ENDIAN)
        val canaux = b.getShort(22).toInt(); val rate = b.getInt(24)
        val n = ((r.length() - 44) / (2 * canaux)).toInt()
        val oct = ByteArray(n * 2 * canaux); r.readFully(oct)
        val bb = ByteBuffer.wrap(oct).order(ByteOrder.LITTLE_ENDIAN)
        ShortArray(n) { i -> val s = bb.getShort(); repeat(canaux - 1) { bb.getShort() }; s } to rate
    }

    private fun neuf(dossier: File, fil: Boolean = false, jp2: (File, File) -> Boolean = { _, _ -> false }) =
        HamDrmPc(StockageMemoire(), dossier, fil = fil, jp2 = jp2)

    @Test fun eteint_par_defaut_et_n_ecoute_rien() {
        val d = Files.createTempDirectory("hamdrm").toFile()
        val h = neuf(d)
        assertFalse(h.actif)
        h.ecouteCarte(ShortArray(48_000) { (it % 100).toShort() }, 48_000, 48_000)
        assertEquals("off", h.phase())
        assertEquals(0, h.galerie().length())
        assertFalse(h.json().has("mode"))
    }

    @Test fun son_44100_du_sdr_ramene_a_48000_sans_planter() {
        val d = Files.createTempDirectory("hamdrm").toFile()
        val h = neuf(d); h.actif = true
        val bruit = java.util.Random(1)
        repeat(30) { h.ecouteSdr(ShortArray(4410) { (bruit.nextGaussian() * 800).toInt().toShort() }, 4410, 44_100) }
        assertEquals("recherche", h.phase())
        assertEquals(0, h.galerie().length())
    }

    @Test fun rejoue_un_enregistrement_jusqu_a_l_image_dans_la_galerie() {
        val f = wav("Y_c8Q-PmE04.wav"); assumeTrue("enregistrement absent", f != null)
        val (son, rate) = lit(f!!)
        val d = Files.createTempDirectory("hamdrm").toFile()
        val h = neuf(d); h.actif = true
        var i = 0
        val bloc = rate / 50
        while (i < son.size) { val n = minOf(bloc, son.size - i); h.ecouteCarte(son.copyOfRange(i, i + n), n, rate); i += n }
        h.termine()
        val j = h.json()
        println("HAMDRMPC " + j.toString().take(400))
        assertEquals("B", j.getString("mode"))
        assertEquals(16, j.getInt("qam"))
        assertTrue(j.getInt("paquetsBons") > 200)
        assertTrue(j.getJSONArray("spectre").length() > 20)
        assertTrue(j.getJSONArray("pilotes").length() == 3)
        assertTrue(j.getJSONArray("constellation").length() > 100)
        val g = h.galerie()
        assertTrue("une image dans la galerie", g.length() >= 1)
        val e = g.getJSONObject(0)
        assertEquals("F4DDK", e.getString("indicatif"))
        assertTrue(e.getString("fichier").endsWith(".jp2"))
        // The received JPEG 2000 file is kept whole (starts with its signature box).
        val oct = h.fichier(e.getString("fichier"))!!.readBytes()
        assertTrue(oct.size > 10_000)
        assertEquals(0x6A.toByte(), oct[4]); assertEquals(0x50.toByte(), oct[5])
        // No JPEG 2000 decoder here: no preview, the page offers the file.
        assertTrue(e.isNull("png"))
        assertTrue(e.getInt("segmentsRecus") > 300)
    }

    @Test fun apercu_jp2_par_le_programme_externe_quand_il_existe() {
        val f = wav("Y_c8Q-PmE04.wav"); assumeTrue("enregistrement absent", f != null)
        val (son, rate) = lit(f!!)
        val d = Files.createTempDirectory("hamdrm").toFile()
        var appels = 0
        // A stand-in for opj_decompress: writes a small PNG.
        val h = neuf(d, jp2 = { _, png ->
            appels++
            javax.imageio.ImageIO.write(java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", png); true
        })
        h.actif = true
        var i = 0
        while (i < son.size) { val n = minOf(rate / 50, son.size - i); h.ecouteCarte(son.copyOfRange(i, i + n), n, rate); i += n }
        h.termine()
        assertTrue(appels >= 1)
        val e = h.galerie().getJSONObject(0)
        assertFalse(e.isNull("png"))
        assertNotNull(h.fichier(e.getString("png")))
    }

    @Test fun les_noms_de_fichier_ne_sortent_pas_du_dossier() {
        val d = Files.createTempDirectory("hamdrm").toFile()
        val h = neuf(d)
        File(d, "a.png").writeBytes(byteArrayOf(1))
        assertNotNull(h.fichier("a.png"))
        assertNull(h.fichier("../a.png")); assertNull(h.fichier("/etc/passwd")); assertNull(h.fichier(".caché")); assertNull(h.fichier(""))
        assertFalse(h.supprime("../x"))
        assertTrue(h.supprime("a")); assertNull(h.fichier("a.png"))
    }

    @Test fun reglages_et_interrupteur() {
        val d = Files.createTempDirectory("hamdrm").toFile()
        val h = neuf(d)
        assertTrue(h.action(mapOf("on" to "1")).getBoolean("ok")); assertTrue(h.actif)
        h.action(mapOf("source" to "sdr")); assertEquals("sdr", h.source)
        h.action(mapOf("source" to "n'importe quoi")); assertEquals("sdr", h.source)
        h.action(mapOf("on" to "0")); assertFalse(h.actif)
        assertEquals("off", h.phase())
    }
}
