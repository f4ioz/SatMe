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
import org.junit.Assert.*
import org.junit.Test

/** TellusMe and its page, simulated: its dial, its focus. */
class TellusFaux : MondeTellus {
    @Volatile var hz = 7_074_000L
    @Volatile var mode = "USB"
    @Volatile var bande = "40m"
    @Volatile var aLeFocus = false
    @Volatile var injoignable = false
    val appels = java.util.Collections.synchronizedList(ArrayList<String>())
    val bandes = listOf("80m", "40m", "20m")
    val accords = mapOf("80m" to 3_573_000L, "40m" to 7_074_000L, "20m" to 14_074_000L)
    override fun etat() = if (injoignable) null else MondeTellus.Etat(hz, mode, bande, listOf("CW", "USB", "LSB", "FM"), bandes, true)
    override fun accorde(hz: Long): Boolean { appels += "accorde $hz"; this.hz = hz; bande = accords.entries.firstOrNull { it.value == hz }?.key ?: bande; return true }
    override fun regleMode(mode: String): Boolean { appels += "mode $mode"; this.mode = mode; return true }
    override fun accordBande(nom: String) = accords[nom]
    override fun focus() = if (injoignable) null else aLeFocus to System.currentTimeMillis()
}

class BoitierFocusTest {
    private fun attend(ms: Long = 3000, c: () -> Boolean): Boolean {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) { if (c()) return true; Thread.sleep(10) }
        return c()
    }

    private fun montage(): Triple<GestionnaireBoitierPc, BoitierSimule, Pair<MondeFaux, TellusFaux>> {
        val monde = MondeFaux(); val tellus = TellusFaux(); val b = BoitierSimule()
        val g = GestionnaireBoitierPc(StockageMemoire(), monde, OuvreurBoitier { b }, sondeMs = 20, rafraichitMs = 20, tellusMonde = tellus)
        g.actif = true; g.profilTellus = true; g.demarre()
        assertTrue(attend { g.etat == "ouvert" })
        return Triple(g, b, monde to tellus)
    }

    @Test fun sansFocusLesEcransSontEteintsEtLesTouchesMuettes() {
        val (g, b, m) = montage()
        assertEquals("neutre", g.profil())
        // The waiting screen (SAT ME) shows, and nothing else: the keys do nothing.
        assertTrue(attend { b.images.size == 6 })
        b.envoie(BoitierTouches.Evenement.Touche(1, true))
        b.envoie(BoitierTouches.Evenement.Rotation(1, 1))
        Thread.sleep(150)
        assertNull(m.first.courant); assertEquals(0L, m.first.decalage); assertTrue(m.second.appels.isEmpty())
        g.arrete()
    }

    @Test fun lefocusBasculeLesProfilsEtLesImages() {
        val (g, b, m) = montage()
        val (monde, tellus) = m
        monde.courant = 2; monde.el = 20.0
        g.declareFocus("satme", true)
        assertTrue(attend { g.profil() == "satme" && b.images.size == 6 })
        val imSatme = b.images[0]!!
        // The SatMe page loses the focus, TellusMe's page gets it: the keys change within the loop's rhythm.
        g.declareFocus("satme", false); tellus.aLeFocus = true
        assertTrue(attend { g.profil() == "tellus" })
        assertTrue(attend { b.images[0] !== imSatme && b.images.size == 6 })
        // Key 2 of TellusMe's profile: next band; the middle knob: tunes by the step.
        b.envoie(BoitierTouches.Evenement.Touche(2, true))
        assertTrue(attend { tellus.appels.contains("accorde 14074000") })
        b.envoie(BoitierTouches.Evenement.Rotation(1, 2))
        assertTrue(attend { tellus.hz == 14_074_200L })
        b.envoie(BoitierTouches.Evenement.Appui(1, true))
        assertTrue(attend { g.pasTellusHz == 1000 })
        b.envoie(BoitierTouches.Evenement.Rotation(1, -1))
        assertTrue(attend { tellus.hz == 14_073_200L })
        b.envoie(BoitierTouches.Evenement.Touche(4, true))
        assertTrue(attend { tellus.appels.contains("mode LSB") })
        b.envoie(BoitierTouches.Evenement.Rotation(2, -1))
        assertTrue(attend { tellus.mode == "USB" })
        // None of SatMe's own actions ran meanwhile.
        assertNull(monde.courant.takeIf { it != 2 }); assertEquals(0L, monde.decalage)
        // Back to SatMe: its keys again.
        tellus.aLeFocus = false; g.declareFocus("satme", true)
        assertTrue(attend { g.profil() == "satme" })
        b.envoie(BoitierTouches.Evenement.Rotation(1, 1))
        assertTrue(attend { monde.decalage == 10L })
        g.arrete()
    }

    @Test fun tellusIntrouvableOuProfilCoupe() {
        val (g, _, m) = montage()
        m.second.aLeFocus = true; m.second.injoignable = true
        Thread.sleep(150)
        assertEquals("neutre", g.profil())
        m.second.injoignable = false
        assertTrue(attend { g.profil() == "tellus" })
        g.profilTellus = false
        assertTrue(attend { g.profil() == "neutre" })
        g.arrete()
    }

    @Test fun lePageSatMeSeTaitOuPerdLeFocus() {
        var t = 1_000_000L
        val f = FocusBoitier { t }
        f.declare("satme", true)
        assertEquals("satme", f.actuel())
        t += 7000
        assertNull(f.actuel())
        f.declare("satme", true); f.declare("tellus", true, t + 500)
        assertEquals("tellus", f.actuel())
        f.declare("tellus", false)
        assertEquals("satme", f.actuel())
    }

    @Test fun clientTellusN_appelleQueLesRoutesDeReception() {
        val vus = java.util.Collections.synchronizedList(ArrayList<String>())
        val c = ClientTellusBoitier({ "http://x" }, lecteur = { ch ->
            vus += "GET $ch"
            when (ch) {
                "/api/etat" -> """{"hz":7074000,"mode":"USB","modes":["CW","USB"],"bande":"40m","bandes":["40m","20m"],"connecte":true}"""
                "/api/focus" -> """{"focus":true,"age_ms":300}"""
                "/api/plan" -> """{"bandes":[{"nom":"40m","accord":7074000},{"nom":"20m","accord":14074000}]}"""
                else -> null
            }
        }, envoyeur = { ch, corps -> vus += "POST $ch $corps"; """{"ok":true}""" })
        c.etat(); c.focus(); c.accordBande("20m")
        assertTrue(attendLocal { c.etat() != null && c.focus() != null && c.accordBande("20m") == 14_074_000L })
        assertEquals(7_074_000L, c.etat()!!.hz); assertTrue(c.focus()!!.first)
        assertTrue(c.accorde(14_074_000L)); assertTrue(c.regleMode("CW"))
        val permis = Regex("^(GET /api/(etat|focus|plan)|POST /api/(accorde hz=\\d+|mode m=\\w+))$")
        assertTrue(vus.toString(), vus.all { permis.matches(it) })
    }

    private fun attendLocal(c: () -> Boolean) = attend(3000, c)
}
