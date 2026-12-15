/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Files and pictures between two stations (TM1, TellusMe's format), each with its made-up modem, the two data ports joined by the
 * test: nothing is keyed (made-up chains), nothing leaves the machine.
 */
class VaraFichierTest {
    private val dossier = java.nio.file.Files.createTempDirectory("vara-fichier").toFile()
    private val aFermer = ArrayList<AutoCloseable>()
    @After fun nettoie() { aFermer.forEach { runCatching { it.close() } }; dossier.deleteRecursively() }
    private fun attends(msMax: Long = 10_000, c: () -> Boolean): Boolean { val fin = System.currentTimeMillis() + msMax; while (System.currentTimeMillis() < fin) { if (c()) return true; Thread.sleep(20) }; return c() }

    private fun station(moi: String): VaraSatPc {
        val v = VaraSatPc(File(dossier, moi), StockageMemoire(), { moi }, null, SystemeSimule(true), SonMuetVara(), simule = { true },
            chaine = ChaineFacticeVara(), recus = File(dossier, "$moi/vara-sat/recus"))
        v.pauseBlocMs = 5
        aFermer += AutoCloseable { v.arrete() }
        assertNull(v.demarre())
        assertTrue(attends { v.lien?.ouvert == true })
        return v
    }

    /** A calls B; the two made-up modems carry each other's data. */
    private fun relie(): Pair<VaraSatPc, VaraSatPc> {
        val a = station("F4IOZ"); val b = station("F5ABC")
        a.simulateur!!.surDonnees = { b.simulateur!!.recoitDonnees(it) }
        b.simulateur!!.surDonnees = { a.simulateur!!.recoitDonnees(it) }
        assertNull(b.ouvreSession("ecoute", "", false, "", false))
        assertNull(a.ouvreSession("connecte", "F5ABC", false, "", false))
        assertTrue(attends { a.lien!!.liaison != null })
        b.lien!!.recoit("CONNECTED F4IOZ F5ABC")
        assertTrue(attends { b.lien!!.liaison != null })
        return a to b
    }

    private fun image(): ByteArray {
        val img = java.awt.image.BufferedImage(320, 240, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val r = java.util.Random(7)
        for (y in 0 until 240) for (x in 0 until 320) img.setRGB(x, y, ((x * 255 / 320) shl 16) or ((y * 255 / 240) shl 8) or r.nextInt(80))
        return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test fun `un fichier fait l aller-retour entre deux stations et est range`() {
        val (a, b) = relie()
        val octets = ByteArray(3_000) { (it * 31 % 251).toByte() }
        assertNull(a.envoieFichier("../../etc/notes.bin", octets))
        assertTrue(attends { b.boite.tous().any { it.sens == "rx" && it.etat == "ok" } })
        assertTrue(attends { a.boite.tous().single().etat == "ok" })
        val recu = b.boite.tous().single { it.sens == "rx" }
        assertEquals("notes.bin", recu.nom)
        assertArrayEquals(octets, b.fichier(recu.id)!!.second)
        // Kept in the settings folder, under a name of SatMe's, never a path the other station chose.
        val ranges = File(dossier, "F5ABC/vara-sat/recus").listFiles()!!.toList()
        assertEquals(1, ranges.size); assertTrue(ranges[0].name.endsWith("-F4IOZ-notes.bin")); assertArrayEquals(octets, ranges[0].readBytes())
        // Each side knows the other speaks TM1.
        assertTrue(a.pairTm1!!.startsWith("SatMe")); assertTrue(b.pairTm1!!.startsWith("SatMe"))
        assertTrue(b.json().getJSONArray("fichiers").getJSONObject(0).has("range"))
    }

    @Test fun `une image part en JPEG progressif et se voit pendant qu elle arrive`() {
        val (a, b) = relie()
        a.pauseBlocMs = 120
        assertNull(a.envoieFichier("photo.png", image()))
        val tx = a.boite.tous().single()
        assertTrue(tx.image); assertEquals("photo.jpg", tx.nom)
        // SOF2: a progressive JPEG (coarse first, then sharper).
        assertTrue((0 until tx.taille - 1).any { tx.octets[it] == 0xFF.toByte() && tx.octets[it + 1] == 0xC2.toByte() })
        assertTrue(tx.taille > 3 * Tm1.BLOC)
        // While it comes: a part of it, already a picture's start, served as such.
        assertTrue(attends { b.boite.tous().any { it.sens == "rx" && it.fait in 1 until it.taille } })
        val part = b.fichier(b.boite.tous().first { it.sens == "rx" }.id)!!
        assertEquals("image/jpeg", part.first); assertTrue(part.second.size < tx.taille)
        assertEquals(0xFF.toByte(), part.second[0]); assertEquals(0xD8.toByte(), part.second[1])
        assertTrue(attends(20_000) { b.boite.tous().any { it.sens == "rx" && it.etat == "ok" } })
        assertNotNull(javax.imageio.ImageIO.read(b.fichier(b.boite.tous().first().id)!!.second.inputStream()))
    }

    @Test fun `un envoi s arrete, et l autre station le sait`() {
        val (a, b) = relie()
        a.pauseBlocMs = 200
        assertNull(a.envoieFichier("long.bin", ByteArray(20_000) { it.toByte() }))
        assertTrue(attends { b.boite.tous().any { it.fait > 0 } })
        val id = a.boite.tous().single().id
        assertNull(a.sert("/api/vara/fichier/stop", "POST", mapOf("id" to id)).optString("erreur", null))
        assertEquals("arret", a.boite.tous().single().etat)
        assertTrue(attends { b.boite.tous().single().etat == "arret" })
        assertTrue(b.boite.tous().single().fait < 20_000)
        // Stopping again: nothing under way.
        assertNotNull(a.arreteFichier(id))
    }

    @Test fun `la taille est limitee et rien ne part hors session`() {
        val (a, _) = relie()
        val gros = ByteArray(VaraSatPc.ENVOI_MAX + 1) { (it * 7).toByte() }
        assertTrue(a.envoieFichier("gros.bin", gros)!!.contains("trop gros"))
        assertTrue(a.sert("/api/vara/fichier/envoie", "POST", mapOf("nom" to "x.bin")) { null }.getString("erreur").contains("trop gros"))
        assertTrue(a.boite.tous().isEmpty())
        a.stop()
        assertTrue(a.envoieFichier("petit.bin", ByteArray(10))!!.contains("session"))
    }

    @Test fun `une station qui ne parle pas TM1 ne recoit qu une ligne HELLO, avant le premier fichier`() {
        val a = station("F4IOZ")
        a.attenteBonjourMs = 400
        val ecrit = java.io.ByteArrayOutputStream(); a.simulateur!!.surDonnees = { synchronized(ecrit) { ecrit.write(it) } }
        assertNull(a.ouvreSession("connecte", "F5XYZ", false, "", false))
        assertTrue(attends { a.lien!!.liaison != null })
        // Text alone: no TM1 at all.
        assertNull(a.ditTexte("bonjour"))
        assertTrue(attends { synchronized(ecrit) { ecrit.size() } > 0 }); Thread.sleep(200)
        assertFalse(synchronized(ecrit) { ecrit.toByteArray() }.contains(1.toByte()))
        assertNull(a.envoieFichier("a.bin", ByteArray(100)))
        assertTrue(attends { a.boite.tous().single().etat == "arret" })
        val t = String(synchronized(ecrit) { ecrit.toByteArray() }, Charsets.ISO_8859_1)
        assertEquals("bonjour\r\u0001TM1 HELLO SatMe pc\r", t)
        assertTrue(a.json().getJSONArray("dialogue").toString().contains("n'a pas répondu"))
    }
}
