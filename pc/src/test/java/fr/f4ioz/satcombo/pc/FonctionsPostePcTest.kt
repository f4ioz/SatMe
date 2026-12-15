/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cat.fonctions.CapacitesPoste
import fr.f4ioz.satcombo.cat.fonctions.Groupe
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lot « postes-pc »: the rigs' CAT functions in SatMe-PC, on the simulated IC-9700 and TS-2000 only (nothing real is touched). The tables are the
 * engine's, shared with TellusMe; here: the line stays the CAT loop's, the reading is economical, a write is read back, the power stays under the
 * ceiling, the VOX stays on this PC, the routes work (with a page's origin), and **nothing keys**.
 */
class FonctionsPostePcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-fonctions-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private fun station() = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee).also { it.demarre() }

    private fun attends(ms: Long = 8_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(50) }
    }

    private fun etat(o: JSONObject, id: String) = o.getJSONArray("fonctions").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == id } }

    @Test fun le_ts2000_simule_lit_ecrit_et_relit_ses_fonctions() {
        val st = station(); st.connecteCat("TS2000SIM", 0, 0)
        attends { st.etat.value.catConnecte }
        val f = FonctionsPostePc(st)
        val j = f.json(setOf(Groupe.RECEPTEUR), compact = false, frais = false)
        assertTrue(j.toString(), j.getBoolean("simule")); assertEquals("TS2000", j.getString("poste")); assertTrue(j.isNull("indisponible"))
        assertEquals("ok", etat(j, "af").getString("etat"))
        val r = f.ecris("af", "128", emission = false, local = true, qui = "ici")
        assertTrue(r.toString(), r.getBoolean("ok")); assertEquals(128, r.getInt("valeur"))
        // Out of range, read only, unknown, wrong route: refused before the line.
        for ((id, v, em) in listOf(Triple("af", "300", false), Triple("smetre", "3", false), Triple("zzz", "1", false), Triple("micro", "50", false), Triple("af", "5", true)))
            assertFalse("$id $v", f.ecris(id, v, em, true, "ici").getBoolean("ok"))
        // The transmit side: its own route, journalled; the power under the ceiling (no hz known: the rig's highest, 100 W).
        st.garde.reglage.maxW = 40.0
        assertFalse(f.ecris("puissance", "60", true, true, "ici").getBoolean("ok"))
        assertTrue(f.ecris("puissance", "30", true, true, "ici").getBoolean("ok"))
        assertTrue(f.journal.any { it.getString("fonction") == "puissance" && it.getInt("valeur") == 30 && it.getString("par") == "ici" })
        // The VOX and the break-in stay on this PC.
        assertFalse(f.ecris("vox", "1", true, local = false, qui = "réseau").getBoolean("ok"))
        assertTrue(f.ecris("vox", "1", true, local = true, qui = "ici").getBoolean("ok"))
        st.deconnecteCat()
    }

    @Test fun l_ic9700_simule_passe_par_la_boucle_cat_sans_rien_emettre() {
        val st = station(); st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        val sim = st.posteSimule!!
        val f = FonctionsPostePc(st)
        assertEquals("IC9700", f.json(null, false, false).getString("poste"))
        // Every writable function of the table, written then read back; the guard of the table: no PTT, no CW message.
        for (fn in CapacitesPoste.IC9700.fonctions.filter { it.ecriture && it.id != "puissance" && it.id != "filtre" && it.id != "memoire" }) {
            val v = when (fn.type) {
                fr.f4ioz.satcombo.cat.fonctions.TypeFonction.INTERRUPTEUR -> 1
                fr.f4ioz.satcombo.cat.fonctions.TypeFonction.CHOIX -> fn.choix.last().v
                fr.f4ioz.satcombo.cat.fonctions.TypeFonction.ACTION -> fn.min
                else -> fn.min + (fn.max - fn.min) / 2 / fn.pas.coerceAtLeast(1) * fn.pas.coerceAtLeast(1)
            }
            val local = true
            val r = f.ecris(fn.id, v.toString(), fn.emission, local, "ici")
            if (fn.surPlace && !fn.lecture) continue
            assertTrue("${fn.id}: $r", r.getBoolean("ok") || fn.lecture.not())
        }
        assertTrue("aucun PTT", sim.commandesPtt.isEmpty()); assertTrue("aucun message CW", sim.messagesCw.isEmpty())
        // The power goes through the engine's TX-band writer, under the ceiling.
        st.garde.reglage.maxW = 50.0
        assertFalse(f.ecris("puissance", "255", true, true, "ici").getBoolean("ok"))
        val p = f.ecris("puissance", "100", true, true, "ici")
        assertTrue(p.toString(), p.getBoolean("ok")); assertEquals(100, p.getInt("valeur")); assertEquals("main=${sim.puissanceMain} sub=${sim.puissanceSub} onSub=${sim.onSub}", 100, if (sim.onSub) sim.puissanceSub else sim.puissanceMain)
        assertTrue(sim.commandesPtt.isEmpty())
        st.deconnecteCat()
    }

    @Test fun un_poste_sans_table_ou_deconnecte_le_dit() {
        val st = station()
        val f = FonctionsPostePc(st)
        // Not connected: the IC-9700's table is known, the rig does not answer.
        assertEquals("le poste ne répond pas", f.service.indisponible())
        assertFalse(f.ecris("af", "1", false, true, "ici").getBoolean("ok"))
        // A rig whose table is not written: said once, nothing is sent.
        assertTrue(CapacitesPoste.de("AUCUN").fonctions.isEmpty())
    }

    @Test fun les_routes_lisent_ecrivent_et_refusent() {
        val st = station(); st.connecteCat("TS2000SIM", 0, 0)
        attends { st.etat.value.catConnecte }
        val s = ServeurPc(st, 0); s.demarre()
        try {
            val base = "http://127.0.0.1:${s.portReel}"
            fun get(u: String) = JSONObject((URL(base + u).openConnection() as HttpURLConnection).inputStream.bufferedReader().readText())
            // java.net.http: HttpURLConnection never sends a hand-set Origin.
            val client = java.net.http.HttpClient.newHttpClient()
            fun post(u: String, origine: String = base): JSONObject = JSONObject(client.send(java.net.http.HttpRequest.newBuilder(java.net.URI(base + u))
                .header("Origin", origine).POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build(), java.net.http.HttpResponse.BodyHandlers.ofString()).body())
            val j = get("/api/poste/fonctions?g=recepteur,cw")
            assertEquals("TS2000", j.getString("poste")); assertTrue(j.getJSONArray("groupes").length() > 3)
            assertTrue(j.getJSONArray("fonctions").length() > 0)
            assertTrue(post("/api/poste/fonction?id=rf&v=77").getBoolean("ok"))
            assertEquals(77, etat(get("/api/poste/fonctions?g=recepteur&compact=1&frais=1"), "rf").getInt("valeur"))
            // The transmit side by its own route only; a foreign origin refused; no other verb.
            assertFalse(post("/api/poste/fonction?id=micro&v=50").getBoolean("ok"))
            assertTrue(post("/api/poste/fonction/emission?id=micro&v=50").getBoolean("ok"))
            assertFalse(post("/api/poste/fonction?id=rf&v=1", "http://autre.example").getBoolean("ok"))
            assertFalse(post("/api/poste/fonctions").getBoolean("ok"))
            assertTrue(get("/api/poste/fonctions/journal").getJSONArray("journal").length() >= 1)
        } finally { s.arrete(); st.deconnecteCat() }
    }

    @Test fun la_configuration_de_chaque_poste_est_gardee_et_rendue_par_la_route() {
        val stockage = StockageMemoire()
        stockage.edit().putString(StationPc.CLE_CAT_PROFILS, """{"TS2000":{"modele":"TS2000","cle":"usb-RigExpert-1","port":0,"baud":57600,"cleTx":"","portTx":0,"rxIc705":false,"txIc705":false,"bandeTx":0},
            "THD72":{"modele":"THD72","cle":"","port":0,"baud":9600,"cleTx":"","portTx":0,"rxIc705":false,"txIc705":false,"bandeTx":1}}""").apply()
        val st = StationPc(stockage, Catalogue(dossier, enLigne = false), PortsSeriePc(), portee).also { it.demarre() }
        val s = ServeurPc(st, 0); s.demarre()
        try {
            val j = JSONObject((URL("http://127.0.0.1:${s.portReel}/api/poste/profils").openConnection() as HttpURLConnection).inputStream.bufferedReader().readText())
            val p = j.getJSONObject("profils")
            // Each rig has its own: the TS-2000's speed, and its adapter not plugged here (said so, the port number is not guessed).
            assertEquals(57_600, p.getJSONObject("TS2000").getInt("baud")); assertTrue(p.getJSONObject("TS2000").getBoolean("absent")); assertEquals(-1, p.getJSONObject("TS2000").getInt("port"))
            assertEquals(1, p.getJSONObject("THD72").getInt("bandeTx")); assertFalse(p.getJSONObject("THD72").getBoolean("absent"))
            assertFalse(p.has("IC9700"))
        } finally { s.arrete() }
    }
}
