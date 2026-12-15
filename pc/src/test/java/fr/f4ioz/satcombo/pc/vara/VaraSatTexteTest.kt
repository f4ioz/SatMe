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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** The full page's conversation (/vara-sat): text only in a session the operator opened, the link made; against a made-up modem. */
class VaraSatTexteTest {
    private val dossier = java.nio.file.Files.createTempDirectory("vara-texte").toFile()
    private val aFermer = ArrayList<AutoCloseable>()
    @After fun nettoie() { aFermer.forEach { runCatching { it.close() } }; dossier.deleteRecursively() }
    private val temps = AtomicLong(1_000_000L)
    private fun attends(msMax: Long = 8_000, c: () -> Boolean): Boolean { val fin = System.currentTimeMillis() + msMax; while (System.currentTimeMillis() < fin) { if (c()) return true; Thread.sleep(20) }; return c() }

    private fun module(): VaraSatPc {
        val v = VaraSatPc(File(dossier, "v"), StockageMemoire(), { "F4IOZ" }, null, SystemeSimule(true), SonMuetVara(), simule = { true }, horloge = { temps.get() },
            chaine = ChaineFacticeVara(), garde = GardeSessionVara({ temps.get() }, 15 * 60_000L, 60 * 60_000L))
        aFermer += AutoCloseable { v.arrete() }
        assertNull(v.demarre())
        assertTrue(attends { v.lien?.ouvert == true })
        v.lien!!.recoit("IAMALIVE")
        return v
    }

    @Test fun `le texte ne part que dans une session ouverte, liaison etablie`() {
        val v = module()
        val ecrit = StringBuffer(); v.simulateur!!.surDonnees = { ecrit.append(String(it, Charsets.ISO_8859_1)) }
        // No session: refused, and the page is told why.
        assertTrue(v.ditTexte("bonjour")!!.contains("aucune session"))
        assertFalse(v.json().getJSONObject("texte").getBoolean("possible"))
        assertTrue(v.json().getJSONObject("texte").getString("pourquoi").contains("session"))
        // A session listening for calls, no link yet: refused still.
        assertNull(v.ouvreSession("ecoute", "", false, "", false))
        assertTrue(v.ditTexte("bonjour")!!.contains("liaison"))
        // The link made: the line goes by the data port, ended by CR, and shows as my bubble.
        v.lien!!.recoit("CONNECTED QF4AAA F4IOZ")
        assertTrue(attends { v.lien!!.liaison != null })
        assertTrue(v.json().getJSONObject("texte").getBoolean("possible"))
        assertNull(v.ditTexte("  bonjour\nQF4AAA  "))
        assertTrue(attends { ecrit.toString() == "bonjour QF4AAA\r" })
        assertNotNull(v.ditTexte("   "))
        // What the other station sends is its bubble, with its call sign.
        v.simulateur!!.recoitDonnees("salut F4IOZ\r".toByteArray())
        assertTrue(attends { v.json().getJSONArray("dialogue").toString().contains("salut F4IOZ") })
        val d = v.json().getJSONArray("dialogue").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        assertEquals("F4IOZ", d.first { it.getString("sens") == "tx" }.getString("de"))
        assertEquals("QF4AAA", d.first { it.getString("sens") == "rx" }.getString("de"))
        assertEquals("QF4AAA", v.json().getString("autre"))
        // STOP: nothing more can be written.
        v.stop()
        assertNotNull(v.ditTexte("encore"))
        assertFalse(ecrit.contains("encore"))
    }

    @Test fun `plus dix minutes s ajoute au reste, par un clic, sans depasser le maximum`() {
        val v = module()
        assertNotNull(v.prolongeDe(10 * 60_000L))
        assertNull(v.ouvreSession("ecoute", "", false, "", false))
        temps.addAndGet(5 * 60_000L)
        assertNull(v.prolongeDe(10 * 60_000L))
        assertEquals(20 * 60L, v.garde.restantMs() / 1000)
        assertTrue(v.sert("/api/vara/session/prolonge", "POST", mapOf("min" to "10")).getBoolean("ok"))
        assertEquals(30 * 60L, v.garde.restantMs() / 1000)
        repeat(5) { v.prolongeDe(10 * 60_000L) }
        assertEquals(55 * 60L, v.garde.restantMs() / 1000)   // 60 min since the opening, at most
    }

    @Test fun `la chute d eau lit le son donne au modem`() {
        val s = SpectreVara()
        assertEquals(0, s.json(false, false).getJSONArray("bins").length())
        val x = ShortArray(12_000) { (8_000 * Math.sin(2 * Math.PI * 1_500.0 * it / 12_000)).toInt().toShort() }
        s.recoit(x, x.size, 12_000)
        val b = s.json(false, false).getJSONArray("bins")
        assertEquals(SpectreVara.BANDES, b.length())
        val pic = (0 until b.length()).maxByOrNull { b.getDouble(it) }!!
        assertEquals(1_500.0, (pic + 0.5) * SpectreVara.HAUT / SpectreVara.BANDES, 20.0)
        // The made-up modem, with no sound: a band invented, said so.
        assertTrue(SpectreVara().json(true, true).getBoolean("simule"))
    }
}
