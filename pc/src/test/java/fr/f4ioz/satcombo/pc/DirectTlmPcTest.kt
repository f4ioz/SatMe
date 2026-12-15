/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import java.io.File
import java.nio.file.Files

/** Telemetry › Direct on the server: counters of the pass, log, curves, the light endpoint, the tuning off by default. */
class DirectTlmPcTest {
    private fun stockage() = StockageFichier(File.createTempFile("tlm", ".properties").also { it.delete(); it.deleteOnExit() })
    private fun ctx(el: Double, aos: Long = 1_000L, norad: Int = 99999) = DirectTlmPc.Contexte("HADES-SA", norad, 120.0, el, aos, aos + 600_000L, 436_880_000L, 436_875_000L, "sdr")

    @Test fun `les compteurs sont ceux du passage et repartent a zero au suivant`() {
        var t = 10_000L
        val d = DirectTlmPc { t }
        assertTrue(d.tick(t, ctx(5.0), DirectTlmPc.Cumuls(7, 1, 3, 0), 0, null))
        t += 1000; d.tick(t, ctx(6.0), DirectTlmPc.Cumuls(9, 2, 8, 1), t, 120.0)
        val j = d.json(t, DirectTlmPc.Cumuls(9, 2, 8, 1), 2).getJSONObject("compteurs")
        assertEquals(2, j.getInt("trames")); assertEquals(1, j.getInt("crcFaux")); assertEquals(5, j.getInt("ssdv")); assertEquals(1, j.getInt("voix"))
        assertEquals(2, j.getInt("doublons")); assertEquals(8, j.getInt("parMinute"))
        // Same pass: not a new one; another AOS above the horizon: new.
        assertFalse(d.tick(t + 1000, ctx(7.0), DirectTlmPc.Cumuls(9, 2, 8, 1), t, null))
        assertTrue(d.tick(t + 2000, ctx(7.0, aos = 90_000L), DirectTlmPc.Cumuls(9, 2, 8, 1), t, null))
        assertEquals(0, d.json(t + 2000, DirectTlmPc.Cumuls(9, 2, 8, 1), 0).getJSONObject("compteurs").getInt("trames"))
    }

    @Test fun `un decodeur efface ne donne pas de compteur negatif`() {
        var t = 1_000L
        val d = DirectTlmPc { t }
        d.tick(t, ctx(5.0), DirectTlmPc.Cumuls(), 0, null)
        t += 1000; d.tick(t, ctx(5.0), DirectTlmPc.Cumuls(10, 0, 0, 0), t, null)
        t += 1000; d.tick(t, ctx(5.0), DirectTlmPc.Cumuls(0, 0, 0, 0), t, null)
        assertTrue(d.json(t, DirectTlmPc.Cumuls(0, 0, 0, 0), 0).getJSONObject("compteurs").getInt("trames") >= 0)
    }

    @Test fun `le journal garde les derniers evenements, le plus recent d'abord`() {
        val d = DirectTlmPc { 5L }
        repeat(250) { d.evenement("tlm", "t$it") }
        val l = d.json(5, DirectTlmPc.Cumuls(), 0).getJSONArray("journal")
        assertEquals(60, l.length()); assertEquals("t249", l.getJSONObject(0).getString("a"))
    }

    @Test fun `le point d'entree direct tient dans un petit JSON et rien n'est cale par defaut`() {
        val t = TelemesurePc(stockage(), Files.createTempDirectory("tlm").toFile(), null)
        assertFalse(t.calageActif)
        t.contexteDirect = { ctx(12.0) }
        t.echantillonne(20_000L)
        val j = t.jsonDirect()
        assertTrue(j.getBoolean("ok"))
        assertEquals("coupe", j.getJSONObject("rx").getString("etat"))
        assertEquals(12.0, j.getJSONObject("rx").getDouble("el"), 0.01)
        assertEquals(60, j.getJSONArray("courbe").length())
        assertFalse(j.getJSONObject("calage").getBoolean("option"))
        assertTrue(j.toString().length < 8_000)
        t.action("/api/telemesure/calage", mapOf("on" to "1"))
        assertTrue(t.calageActif)
        t.action("/api/telemesure/calage", mapOf("on" to "0"))
        assertFalse(t.calageActif)
    }

    @Test fun `le calage ne bouge rien sans trame, et rend ce qu'il a ajoute en s'arretant`() {
        val t = TelemesurePc(stockage(), Files.createTempDirectory("tlm").toFile(), null)
        var pos = 0L
        var deplaces = 0
        t.cibleCalage = { object : fr.f4ioz.satcombo.sstv.CibleAfc {
            override fun sens() = 1
            override val couplee = true
            override fun position() = pos
            override fun deplace(hz: Int) { pos += hz; deplaces++ }
        } }
        t.calageActif = true
        repeat(30) { t.echantillonne(1_000L * (it + 1)) }
        assertEquals(0, deplaces)
        t.calageActif = false
        assertEquals(0L, pos)
    }

    private class Recepteur(var pos: Long = 0L, var dispo: Boolean = true, val couplee: Boolean = true) {
        var vrai = 800.0; var ajoute = 0L
        val cible = object : fr.f4ioz.satcombo.sstv.CibleAfc {
            override fun sens() = 1
            override fun disponible() = dispo
            override val couplee = this@Recepteur.couplee
            override fun position() = pos
            override fun deplace(hz: Int) { pos += hz; ajoute += hz }
        }
    }

    private fun banc(r: Recepteur): TelemesurePc {
        val t = TelemesurePc(stockage(), Files.createTempDirectory("tlm").toFile(), null)
        t.cibleCalage = { r.cible }
        t.mesureForcee = { Triple(TelemesurePc.CALAGE_IQ, r.vrai - r.ajoute, 1) }
        return t
    }

    @Test fun `un ecart constant est corrige par la boucle, uniquement sur la reception`() {
        val r = Recepteur(); val t = banc(r)
        t.calageActif = true
        repeat(120) { t.echantillonne(1_000L * (it + 1)) }
        assertTrue("ajoute " + r.ajoute, r.ajoute in 760L..960L)
        val c = t.jsonDirect().getJSONObject("calage")
        assertEquals("cale", c.getString("etat"))
        assertEquals(r.ajoute, c.getLong("cumulHz"))
        // Off: everything given back.
        t.calageActif = false
        assertEquals(0L, r.ajoute)
    }

    @Test fun `un reglage manuel suspend le calage sans lutter, puis il reprend`() {
        val r = Recepteur(); val t = banc(r)
        t.calageActif = true
        repeat(60) { t.echantillonne(1_000L * (it + 1)) }
        val avant = r.ajoute
        assertTrue(avant > 0)
        // The operator moves the offset by hand.
        r.pos += 500; r.vrai -= 500
        t.echantillonne(61_000L)
        assertEquals("suspendu", t.jsonDirect().getJSONObject("calage").getString("etat"))
        val posManuelle = r.pos
        repeat(80) { t.echantillonne(62_000L + 1_000L * it) }
        assertEquals("rien ne bouge pendant la pause", posManuelle, r.pos)
        // After the pause it measures again and corrects what is left.
        repeat(120) { t.echantillonne(150_000L + 1_000L * it) }
        assertTrue(abs(r.vrai - r.ajoute) <= 60.0 + 1)
        assertTrue(t.direct.json(300_000L, DirectTlmPc.Cumuls(), 0).getJSONArray("journal").toString().contains("manuel"))
    }

    @Test fun `la boucle du poste qui lache la molette rend ce qui a ete ajoute`() {
        val r = Recepteur(couplee = false); val t = banc(r)
        t.calageActif = true
        repeat(60) { t.echantillonne(1_000L * (it + 1)) }
        assertTrue(r.ajoute > 0)
        r.dispo = false
        t.echantillonne(61_000L)
        assertEquals(0L, r.ajoute)
        assertEquals("suspendu", t.jsonDirect().getJSONObject("calage").getString("etat"))
    }

    @Test fun `pas de calage sans signal`() {
        val r = Recepteur(); val t = banc(r)
        t.mesureForcee = { null }
        t.calageActif = true
        repeat(200) { t.echantillonne(1_000L * (it + 1)) }
        assertEquals(0L, r.ajoute)
    }
}
