/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import fr.f4ioz.satcombo.demo.VaraSatJs
import fr.f4ioz.satcombo.pc.EmissionBandeEtroitePc
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * VARA SAT's emission (lot 2) against a made-up modem and a made-up transmit chain: nothing is ever keyed. The session
 * guard, the PTT refused outside a session, the end of the session by STOP, by its time, by the ARQ session ending and
 * by the modem closing, the level, and the page's gestures.
 */
class VaraEmissionTest {

    private val dossier = java.nio.file.Files.createTempDirectory("vara-emi").toFile()
    private val aFermer = ArrayList<AutoCloseable>()
    @After fun nettoie() { aFermer.forEach { runCatching { it.close() } }; dossier.deleteRecursively() }

    private val temps = AtomicLong(1_000_000L)
    private val horloge: () -> Long = { temps.get() }

    private fun attends(msMax: Long = 8_000, c: () -> Boolean): Boolean { val fin = System.currentTimeMillis() + msMax; while (System.currentTimeMillis() < fin) { if (c()) return true; Thread.sleep(20) }; return c() }

    private fun module(chaine: ChaineVara?, reseau: Boolean = false): VaraSatPc {
        val v = VaraSatPc(File(dossier, "v"), StockageMemoire(), { "F4IOZ" }, null, SystemeSimule(true), SonMuetVara(), simule = { true }, horloge = horloge,
            chaine = chaine, reseauAutorise = { reseau }, garde = GardeSessionVara(horloge, 15 * 60_000L, 60 * 60_000L))
        aFermer += AutoCloseable { v.arrete() }
        assertNull(v.demarre())
        assertTrue(attends { v.lien?.ouvert == true })
        // The made-up modem's own band talks (IAMALIVE…): the clock under test is ours, the silence watch must not trip.
        v.lien!!.recoit("IAMALIVE")
        return v
    }

    private fun envoyees(v: VaraSatPc) = v.lien!!.lignes().filter { it.startsWith("→") }.map { it.removePrefix("→ ") }

    // ------------------------------------------------------------------ the guard, pure

    @Test fun `la garde ne s ouvre que par un clic et finit a l echeance`() {
        val g = GardeSessionVara(horloge, 15 * 60_000L, 40 * 60_000L)
        assertNotNull(g.pttAutorise())
        assertNotNull(g.ouvre(null, "cq")); assertFalse(g.ouverte)
        assertNull(g.ouvre(GardeSessionVara.Geste.CLIC, "cq"))
        assertNull(g.pttAutorise())
        assertEquals(15 * 60L, g.restantMs() / 1000)
        // A second session while one is open is refused; lengthening is a click, and never beyond the maximum.
        assertNotNull(g.ouvre(GardeSessionVara.Geste.CLIC, "connecte"))
        assertNotNull(g.prolonge(null))
        temps.addAndGet(10 * 60_000L)
        assertNull(g.prolonge(GardeSessionVara.Geste.CLIC))
        assertEquals(15 * 60L, g.restantMs() / 1000)
        temps.addAndGet(20 * 60_000L); assertNull(g.prolonge(GardeSessionVara.Geste.CLIC))
        assertEquals(10 * 60L, g.restantMs() / 1000)   // 40 min since the opening, at most
        temps.addAndGet(11 * 60_000L)
        assertNotNull(g.pttAutorise())
        assertEquals("durée de la session écoulée", g.tic())
        assertFalse(g.ouverte)
        assertNull(g.tic())
    }

    // ------------------------------------------------------------------ the module

    @Test fun `le PTT du modem est refuse hors session`() {
        val ch = ChaineFacticeVara()
        val v = module(ch)
        v.lien!!.recoit("PTT ON")
        assertTrue(attends { v.json().getJSONArray("entendus").toString().contains("refusé") })
        assertEquals(0, ch.appuis())
        assertFalse(ch.emet)
        // The modem is told to stop, and it was never made to listen for calls nor to call.
        assertTrue(envoyees(v).contains("ABORT"))
        assertTrue(envoyees(v).none { it.startsWith("CONNECT") || it.startsWith("CQFRAME") || it == "LISTEN ON" })
        // No automatic answer to an incoming call either.
        v.lien!!.recoit("PENDING")
        Thread.sleep(100)
        assertTrue(envoyees(v).none { it == "LISTEN ON" })
    }

    @Test fun `une session ouverte par un clic laisse le modem piloter son PTT, puis tout se referme`() {
        val ch = ChaineFacticeVara()
        val v = module(ch)
        assertNull(v.ouvreSession("connecte", "F5ABC", false, "", false))
        assertTrue(attends { envoyees(v).contains("CONNECT F4IOZ F5ABC") })
        assertTrue(ch.journal.contains("prepare"))
        // The made-up modem keys for the call, then links.
        assertTrue(attends { ch.appuis() >= 1 })
        assertTrue(attends { v.lien!!.liaison != null })
        assertTrue(attends { !ch.emet })
        assertTrue(v.sessionOuverte)
        // A key-down while linked (the ARQ acknowledgements) is followed, a key-up releases.
        v.lien!!.recoit("PTT ON"); assertTrue(ch.emet)
        v.lien!!.recoit("PTT OFF"); assertFalse(ch.emet)
        // The ARQ session ends: everything is closed.
        v.lien!!.recoit("DISCONNECTED")
        assertTrue(attends { !v.sessionOuverte })
        assertTrue(v.json().getJSONObject("emission").getJSONObject("session").getString("raison").contains("ARQ"))
        assertTrue(envoyees(v).containsAll(listOf("ABORT", "LISTEN OFF")))
        // Out of session: the PTT is refused again.
        val avant = ch.appuis()
        v.lien!!.recoit("PTT ON")
        assertEquals(avant, ch.appuis()); assertFalse(ch.emet)
    }

    @Test fun `STOP ferme la session et coupe le PTT`() {
        val ch = ChaineFacticeVara()
        val v = module(ch)
        // « ecoute » sends no frame: the made-up modem keys only when the test says so.
        assertNull(v.ouvreSession("ecoute", "", false, "", false))
        v.lien!!.recoit("PTT ON")
        assertTrue(ch.emet)
        v.stop()
        assertFalse(ch.emet); assertFalse(v.sessionOuverte)
        assertTrue(ch.journal.any { it == "relache STOP" })
        assertTrue(envoyees(v).containsAll(listOf("ABORT", "CLEANTXBUFFER", "LISTEN OFF")))
        // STOP again, or from the route, is harmless.
        assertTrue(v.sert("/api/vara/session/stop", "POST", emptyMap()).getBoolean("ok"))
        v.lien!!.recoit("PTT ON"); assertFalse(ch.emet)
    }

    @Test fun `la session se ferme a l echeance et le PTT est coupe`() {
        val ch = ChaineFacticeVara()
        val v = module(ch)
        assertNull(v.ouvreSession("ecoute", "", false, "", false, dureeMs = 5 * 60_000L))
        v.lien!!.recoit("PTT ON"); assertTrue(ch.emet)
        v.lien!!.recoit("IAMALIVE")
        temps.addAndGet(5 * 60_000L + 1_000L)
        v.lien!!.recoit("IAMALIVE")
        v.tic()
        assertFalse(v.sessionOuverte); assertFalse(ch.emet)
        assertTrue(v.json().getJSONObject("emission").getJSONObject("session").getString("raison").contains("durée"))
    }

    @Test fun `le PTT est coupe si le modem se ferme`() {
        val ch = ChaineFacticeVara()
        val v = module(ch)
        assertNull(v.ouvreSession("ecoute", "", false, "", false))
        v.lien!!.recoit("PTT ON"); assertTrue(ch.emet)
        v.lien!!.ferme()
        assertFalse(ch.emet); assertFalse(v.sessionOuverte)
        assertTrue(v.json().getJSONArray("entendus").toString().contains("modem fermé"))
    }

    @Test fun `une balise ou un CQ ne dure que sa trame et rien n est programme`() {
        val ch = ChaineFacticeVara()
        val v = module(ch)
        assertNull(v.ouvreSession("balise", "", false, "", false))
        assertTrue(attends { envoyees(v).contains("CQFRAME F4IOZ") })
        assertTrue(attends { ch.appuis() >= 1 })
        assertTrue(attends { !ch.emet })
        // Not linked: the session closes a few seconds after the frame, and nothing is sent again.
        temps.addAndGet(5_000L); v.lien!!.recoit("IAMALIVE"); v.tic()
        assertFalse(v.sessionOuverte)
        Thread.sleep(150)
        assertEquals(1, envoyees(v).count { it.startsWith("CQFRAME") })
    }

    @Test fun `accepter les appels est un clic dans une session, et se retire a la fin`() {
        val ch = ChaineFacticeVara()
        val v = module(ch)
        assertNull(v.ouvreSession("ecoute", "", false, "", false))
        assertTrue(envoyees(v).contains("LISTEN ON"))
        v.stop()
        assertEquals("LISTEN OFF", envoyees(v).last())
    }

    @Test fun `les refus de la chaine et des regles empechent la session`() {
        val ch = ChaineFacticeVara()
        val v = module(ch)
        ch.refusPrevu = "hors du segment numérique"
        assertEquals("hors du segment numérique", v.ouvreSession("cq", "", false, "", false))
        assertFalse(v.sessionOuverte)
        ch.refusPrevu = null
        assertTrue(v.ouvreSession("connecte", "pas un indicatif!", false, "", false)!!.contains("illisible"))
        assertTrue(v.ouvreSession("autre", "", false, "", false)!!.contains("inconnu"))
        // A click from another machine needs « émission par le réseau autorisée ».
        assertTrue(v.ouvreSession("cq", "", true, "192.168.1.9", false)!!.contains("réseau"))
        assertFalse(v.sessionOuverte)
        // The chain refusing the key itself (level, LEILA, band): the session is closed at once.
        assertNull(v.ouvreSession("ecoute", "", false, "", false))
        ch.refusAppui = "LEILA entendue"
        v.lien!!.recoit("PTT ON")
        assertFalse(v.sessionOuverte); assertFalse(ch.emet)
        // The chain cutting out by itself (level guard, time-out): the session follows.
        ch.refusAppui = null
        assertNull(v.ouvreSession("ecoute", "", false, "", false))
        v.lien!!.recoit("PTT ON"); assertTrue(ch.emet)
        ch.emet = false
        v.lien!!.recoit("IAMALIVE"); v.tic()
        assertFalse(v.sessionOuverte)
    }

    @Test fun `un clic distant ouvre une session avec l emission par le reseau autorisee, et la confirmation de l air suit`() {
        val ch = ChaineFacticeVara()
        val v = module(ch, reseau = true)
        assertNull(v.ouvreSession("ecoute", "", true, "192.168.1.9", true))
        v.lien!!.recoit("PTT ON")
        assertTrue(ch.journal.any { it == "appuie confirme=true distant=true" })
    }

    // ------------------------------------------------------------------ the real chain, simulated, under the rules of QO-100

    private fun be(cartes: MutableList<String> = ArrayList()): EmissionBandeEtroitePc {
        val b = EmissionBandeEtroitePc(StockageMemoire(), { "F4IOZ" }, simulationSeule = { true },
            ouvreCarte = { nom, _ -> cartes += nom; ({ }) to "" })
        b.reglage(mapOf("lie" to "0", "cadran" to "2400100000"), local = true)
        return b
    }

    @Test fun `la chaine ne sert que le segment numerique, au niveau limite, avec la garde de niveau`() {
        val cartes = ArrayList<String>()
        val b = be(cartes = cartes)
        val c = ChaineBePluto(b)
        // Downlink 10 489.600: the wide digital segment.
        assertNull(c.refus())
        // The voice segment (downlink 10 489.800) or the CW one: refused.
        b.reglage(mapOf("cadran" to "2400300000"), local = true)
        assertTrue(c.refus()!!.contains("numérique"))
        b.reglage(mapOf("cadran" to "2400025000"), local = true)
        assertTrue(c.refus()!!.contains("numérique"))
        // The narrow digital segment (500 Hz wide, the FT8 one) is too narrow for VARA SAT; the wide one is the place.
        b.reglage(mapOf("cadran" to "2400040000"), local = true)
        assertTrue(c.refus()!!.contains("plus étroit"))
        b.reglage(mapOf("cadran" to "2400100000"), local = true)
        assertNull(c.refus())
        assertNull(c.prepare())
        val j = b.json("vara-sat")
        assertEquals("num", j.getString("mode")); assertEquals("carte", j.getString("source")); assertEquals(PontSonVara.CARTE_TX, j.getString("carte"))
        assertTrue(j.getJSONObject("garde").getBoolean("on"))
        // Keyed: the modem's card is the source, the level under the chain's own cap whatever the gain asked.
        b.reglage(mapOf("gain" to "0"), local = true)
        assertNull(c.appuie(false, "", false))
        assertTrue(c.emet)
        assertEquals(listOf(PontSonVara.CARTE_TX), cartes)
        assertTrue(c.etat().getDouble("gainDb") <= EmissionBandeEtroitePc.PLAFOND_DEFAUT_DB)
        c.relache("test")
        assertFalse(c.emet)
    }

    // ------------------------------------------------------------------ the page's gestures

    @Test fun `les gestes d emission de la page ne sont que dans des onclick`() {
        val carte = VaraSatJs.CARTE; val js = VaraSatJs.JS
        // Every route that opens or lengthens a session is built in a function the card's buttons call, and nowhere else.
        // (The card opens and lengthens sessions; writing, files and Winlink are the full page's, PageVaraSatTest.)
        for (r in VaraSatPc.ROUTES_EMISSION.filterNot { it.startsWith("/api/vara/session/") }) assertFalse(r, js.contains(r.removePrefix("/")) || carte.contains(r.removePrefix("/")))
        for (r in VaraSatPc.ROUTES_EMISSION.filter { it.startsWith("/api/vara/session/") }) {
            val u = r.removePrefix("/")
            assertFalse("$u dans le HTML", carte.contains(u))
            assertEquals("$u dans le JS : une fois", 1, Regex(Regex.escape(u)).findAll(js).count())
        }
        for (f in listOf("varaSession", "varaProlonge")) {
            assertFalse("$f appelée hors onclick", Regex("(?<!function )\\b$f\\(").findAll(js).any())
            assertTrue("$f sans bouton", Regex("onclick=\"$f\\(").containsMatchIn(carte))
        }
        // The timers (setInterval/setTimeout) only read: none of them calls an action or a session.
        for (m in Regex("(setInterval|setTimeout)\\(([^;]*)\\)").findAll(js)) assertFalse(m.value, Regex("varaAction|varaSession|varaProlonge|fetch").containsMatchIn(m.groupValues[2]))
        // STOP is an onclick and is the only POST of the card made from the HTML.
        assertTrue(carte.contains("onclick=\"varaAction('api/vara/session/stop"))
        assertFalse(Regex("<[^>]*\\bapi/vara/session[^>]*>").findAll(carte).any { !it.value.contains("onclick=") })
    }
}
