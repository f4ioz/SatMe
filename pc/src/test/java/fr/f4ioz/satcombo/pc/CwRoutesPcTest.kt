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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.Socket

/**
 * The CW tab's routes: the page, the state, and the guards at the HTTP level — arming and sending only on a click of this
 * PC's own page, STOP and disarming from anyone, the simulation only (no rig is ever connected here).
 */
class CwRoutesPcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-cwroutes-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var serveur: ServeurPc? = null
    @After fun fin() { serveur?.arrete(); portee.cancel(); dossier.deleteRecursively() }

    private val sim = CwEmissionPc.CleSimulee()

    private fun banc(): Pair<ServeurPc, CwEmissionPc> {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        st.settings.callsign = "F4IOZ"
        val cw = CwEmissionPc(st.stockage, ArmementSession({ st.settings.callsign }, manuel = false), { sim }, { "JN18FS" }, { 144_050_000L })
        val s = ServeurPc(st, 0).also { it.cwTx = cw; it.demarre(); serveur = it }
        return s to cw
    }

    private class Rep(val code: Int, val corps: String) { val json: JSONObject get() = JSONObject(corps) }

    private fun requete(s: ServeurPc, chemin: String, entetes: Map<String, String> = emptyMap(), m: String = "POST"): Rep {
        Socket("127.0.0.1", s.portReel).use { c ->
            c.soTimeout = 10_000
            val h = StringBuilder("$m $chemin HTTP/1.1\r\nHost: 127.0.0.1:${s.portReel}\r\nConnection: close\r\n")
            if (m == "POST") h.append("Content-Length: 0\r\n")
            entetes.forEach { (k, v) -> h.append("$k: $v\r\n") }
            c.getOutputStream().write(h.append("\r\n").toString().toByteArray()); c.getOutputStream().flush()
            val tout = c.getInputStream().readBytes().toString(Charsets.UTF_8)
            return Rep(tout.substringAfter(' ').substringBefore(' ').toInt(), tout.substringAfter("\r\n\r\n"))
        }
    }

    @Test fun la_page_a_son_onglet_dans_les_modes_et_l_etat_se_lit() {
        val (s, _) = banc()
        val page = requete(s, "/pc", m = "GET").corps
        assertTrue(page.contains("id=\"v-cw\"") && page.contains("data-v=\"cw\"") && page.contains("cw2Tic") && page.contains("INDICATIF MANQUANT") && !page.contains("api/cw/tx/arme"))
        val j = requete(s, "/api/cw/tx", m = "GET").json
        assertEquals("armee", j.getString("etat")); assertTrue(j.getBoolean("simulation")); assertEquals(12, j.getJSONArray("memoires").length())
    }

    @Test fun envoyer_demande_un_clic_de_la_page_locale_et_plus_rien_a_armer() {
        val (s, cw) = banc()
        val propre = mapOf("Origin" to "http://127.0.0.1:${s.portReel}", "X-SatMe-Geste" to "clic")
        // The arming routes are gone: nothing to type, nothing to unlock.
        assertEquals(CwEmissionPc.Etat.ARMEE, cw.etat())
        assertFalse(requete(s, "/api/cw/tx/arme?mot=ARMER", propre).json.optBoolean("ok", false))
        // Ready but no click on the page: nothing is keyed.
        for (h in listOf(emptyMap(), mapOf("X-SatMe-Geste" to "clic"), mapOf("Origin" to "http://exemple.invalid", "X-SatMe-Geste" to "clic")))
            assertFalse(h.toString(), requete(s, "/api/cw/tx/envoie?m=1", h).json.getBoolean("ok"))
        assertTrue(sim.envoyes.isEmpty())
        // A click: one message; a second click while it goes: refused.
        assertTrue(requete(s, "/api/cw/tx/envoie?m=1", propre).json.getBoolean("ok"))
        assertEquals(1, sim.envoyes.size)
        assertFalse(requete(s, "/api/cw/tx/envoie?m=1", propre).json.getBoolean("ok"))
        assertEquals("emission", requete(s, "/api/cw/tx", m = "GET").json.getString("etat"))
        // STOP needs no header at all, cuts, and the CW stays ready (no re-arming).
        assertEquals("armee", requete(s, "/api/cw/tx/stop").json.getString("etat"))
        assertTrue(sim.arrets >= 1)
        assertTrue(requete(s, "/api/cw/tx/envoie?m=1", propre).json.getBoolean("ok"))
    }

    @Test fun la_voie_reelle_ne_se_choisit_que_par_un_clic() {
        val (s, cw) = banc()
        val propre = mapOf("Origin" to "http://127.0.0.1:${s.portReel}", "X-SatMe-Geste" to "clic")
        assertFalse(requete(s, "/api/cw/tx/reglage?simulation=0").json.getBoolean("ok"))
        assertTrue(cw.simulation)
        assertTrue(requete(s, "/api/cw/tx/reglage?wpm=22&duree=30", propre).json.getBoolean("ok"))
        assertEquals(22, cw.wpm); assertEquals(30, cw.dureeMaxS)
    }

    @Test fun le_break_in_se_lit_dans_l_etat_et_ne_se_regle_que_par_un_clic() {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        st.settings.callsign = "F4IOZ"
        val cw = CwEmissionPc(st.stockage, ArmementSession({ st.settings.callsign }, manuel = false), { sim }, { "JN18FS" }, { 144_050_000L },
            poste = CwEmissionPc.PosteStation(st))
        val s = ServeurPc(st, 0).also { it.cwTx = cw; it.demarre(); serveur = it }
        val propre = mapOf("Origin" to "http://127.0.0.1:${s.portReel}", "X-SatMe-Geste" to "clic")
        // No rig: said as it is, never a value.
        val j = requete(s, "/api/cw/tx?panneau=1", m = "GET").json.getJSONObject("breakIn")
        assertFalse(j.getBoolean("pilote")); assertTrue(j.isNull("valeur")); assertEquals("non lisible (poste non connecté)", j.getString("texte"))
        assertEquals(1, j.getInt("pourCw")); assertFalse(j.getBoolean("laisse"))
        // The preferences are this PC's; the rig's own break-in and mode need a click of the page.
        assertTrue(requete(s, "/api/cw/tx/reglage?bkcw=2&bklaisse=1", propre).json.getBoolean("ok"))
        assertEquals(2, cw.breakInCw); assertTrue(cw.breakInLaisse)
        st.connecteCat("SIM", 0, 0)
        val fin = System.currentTimeMillis() + 10_000
        while (st.posteSimule == null || !st.etat.value.catConnecte) { check(System.currentTimeMillis() < fin); Thread.sleep(50) }
        val rig = st.posteSimule!!
        for (h in listOf(emptyMap(), mapOf("Origin" to "http://exemple.invalid", "X-SatMe-Geste" to "clic"))) {
            assertFalse(requete(s, "/api/cw/tx/reglage?breakin=1", h).json.getBoolean("ok"))
            assertFalse(requete(s, "/api/cw/tx/reglage?monteecw=1", h).json.getBoolean("ok"))
        }
        assertEquals(0, rig.breakIn); assertEquals(0x01, rig.mainMode)
        val r = requete(s, "/api/cw/tx/reglage?breakin=1", propre).json
        assertTrue(r.toString(), r.getBoolean("ok")); assertEquals(1, rig.breakIn)
        assertEquals("semi", r.getJSONObject("breakIn").getString("texte")); assertEquals(1, r.getJSONObject("breakIn").getInt("valeur"))
        assertTrue(requete(s, "/api/cw/tx/reglage?monteecw=1", propre).json.getBoolean("ok")); assertEquals(0x03, rig.mainMode)
        assertTrue(requete(s, "/api/cw/tx", m = "GET").json.getJSONObject("montee").getBoolean("cw"))
        // Nothing of this keyed anything.
        assertTrue(rig.commandesPtt.isEmpty()); assertTrue(rig.messagesCw.isEmpty())
    }
}
