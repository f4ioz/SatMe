/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cat.SerialLink
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The TH-D72's APRS (its KISS TNC keys itself) under the same guard as the
 * rest of SatMe-PC's transmitting: the session armed with the callsign, a
 * click on this PC's own page, 20 s between frames, the log; no beacon; a
 * position only when chosen for the frame. Simulated serial line only: no
 * radio, no port.
 */
class KissGardeEmissionPcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-kissgarde-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var serveur: ServeurPc? = null
    @After fun fin() { serveur?.arrete(); portee.cancel(); dossier.deleteRecursively() }

    private fun attends(ms: Long = 5_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(20) }
    }

    private var t = 1_700_000_000_000L
    private val ecrit = CopyOnWriteArrayList<ByteArray>()
    private val fauxCable = object : SerialLink {
        override fun write(bytes: ByteArray, timeoutMs: Int): Boolean { ecrit += bytes; return true }
        override fun read(buf: ByteArray, timeoutMs: Int): Int { Thread.sleep(20); return 0 }
        override fun close() {}
    }

    private class Banc(val st: StationPc, val kiss: KissPc, val poste: EmissionPostePc)

    private fun banc(indicatif: String = "F4IOZ"): Banc {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee, horloge = { t })
        st.settings.manualLocator = "JN18FS"
        st.settings.callsign = indicatif
        st.demarre()
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null && st.etat.value.observateur != null }
        val poste = EmissionPostePc(st, { null }, { t })
        val kiss = KissPc(st, AprsPc(File(dossier, "aprs"), { "" }), { t })
        kiss.armement = poste.armement
        kiss.lien.attache(fauxCable, "TH-D72 (essai)", 9600)
        return Banc(st, kiss, poste)
    }

    private fun emet(b: Banc, type: String = "statut", texte: String = "essai", geste: Boolean = true, pos: String? = null, dest: String = "") =
        runBlocking { b.kiss.emet(type, dest, texte, false, "WIDE", true, pos, geste) }

    @Test fun rien_ne_part_sans_indicatif_meme_sur_un_clic() {
        val b = banc(indicatif = "")
        val r = emet(b)
        assertNotNull(r); assertTrue(r!!, r.contains("indicatif"))
        assertTrue(ecrit.isEmpty())
        assertEquals(0, b.kiss.lien.etat.value.envoyees)
        // The refusal is in the log.
        assertTrue(b.poste.armement.journal().any { it.resultat.startsWith("refusé") })
    }

    @Test fun rien_ne_part_sans_geste_meme_pret() {
        val b = banc()
        val r = emet(b, geste = false)
        assertNotNull(r); assertTrue(r!!, r.contains("clic"))
        assertTrue(ecrit.isEmpty())
    }

    @Test fun la_garde_n_est_pas_optionnelle() {
        val b = banc()
        b.kiss.armement = null
        assertNotNull(emet(b))
        assertTrue(ecrit.isEmpty())
    }

    @Test fun un_clic_une_trame_sans_rien_a_armer_puis_vingt_secondes_et_journal() {
        val b = banc()
        // Ready as soon as the settings hold a callsign: no word, no arming step.
        assertTrue(b.poste.armement.armee)
        assertEquals("F4IOZ", b.poste.armement.indicatif)
        assertNull(emet(b, texte = "bonjour"))
        assertEquals(1, ecrit.size)
        assertEquals(1, b.kiss.lien.etat.value.envoyees)
        // 20 s between two frames.
        t += 5_000
        assertNotNull(emet(b, texte = "encore"))
        assertEquals(1, ecrit.size)
        t += 20_000
        assertNull(emet(b, texte = "encore"))
        assertEquals(2, ecrit.size)
        // Every attempt is in the log, refused or not.
        val j = b.poste.armement.journal().map { it.resultat }
        assertEquals(2, j.count { it == "émis" })
    }

    @Test fun un_indicatif_change_est_suivi_jamais_un_ancien() {
        val b = banc()
        b.st.settings.callsign = "F4XYZ"
        assertEquals("F4XYZ", b.poste.armement.indicatif)
        assertNull(emet(b))
        assertEquals(1, ecrit.size)
        // Taken out: nothing goes.
        b.st.settings.callsign = ""
        t += 60_000
        assertNull(b.poste.armement.indicatif); assertFalse(b.poste.armement.armee)
        val r = emet(b); assertNotNull(r); assertTrue(r!!, r.contains("indicatif"))
        assertEquals(1, ecrit.size)
    }

    @Test fun pas_d_indicatif_pas_d_emission() {
        val b = banc(indicatif = "")
        assertFalse(b.poste.armement.armee); assertNotNull(emet(b))
        val c = banc(indicatif = "N0CALL")
        assertFalse(c.poste.armement.armee); assertNotNull(emet(c))
    }

    @Test fun la_session_ne_garde_aucun_etat_d_un_demarrage_a_l_autre() {
        val b = banc()
        // A new run (a new session object): ready from the settings alone, nothing stored, nothing to arm again.
        val b2 = EmissionPostePc(b.st, { null }, { t })
        assertTrue(b2.armement.armee)
        assertFalse(b2.armement.json().has("mot"))
    }

    @Test fun la_position_n_est_jointe_que_si_elle_est_choisie_pour_la_trame() {
        val b = banc()
        // The old lasting « position approchée » setting changes nothing: no choice, no position frame.
        b.st.settings.aprsPositionFloue = true
        for (choix in listOf(null, "", "aucune", "n'importe quoi")) {
            val r = emet(b, type = "position", pos = choix)
            assertNotNull(choix.toString(), r)
            assertTrue(r!!, r.contains("position"))
            t += 25_000
        }
        assertTrue(ecrit.isEmpty())
        // Chosen for this frame: sent; the next one chosen again.
        assertNull(emet(b, type = "position", pos = "exacte"))
        assertEquals(1, ecrit.size)
        t += 25_000
        assertNotNull(emet(b, type = "position", pos = null))
        assertEquals(1, ecrit.size)
        // A message or a status never carries a position.
        t += 25_000
        assertNull(emet(b, type = "message", texte = "salut", dest = "F6ABC", pos = "exacte"))
        val dernier = String(ecrit.last(), Charsets.ISO_8859_1)
        assertFalse(dernier.contains("="))
    }

    // ------------------------------------------------------------------ the server: a click on this PC's page only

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

    @Test fun le_serveur_n_emet_que_sur_un_clic_de_la_page_locale_et_n_a_plus_de_route_d_armement() {
        val b = banc()
        val s = ServeurPc(b.st, 0, kiss = b.kiss).also { it.demarre(); serveur = it }
        val propre = mapOf("Origin" to "http://127.0.0.1:${s.portReel}", "X-SatMe-Geste" to "clic")
        val emis = "/api/kiss/emet?type=statut&texte=essai&chemin=WIDE&confirme=1"
        // Ready, but no click on the page: refused, nothing written.
        for (h in listOf(emptyMap(), mapOf("X-SatMe-Geste" to "clic"), mapOf("Origin" to "http://127.0.0.1:${s.portReel}"),
            mapOf("Origin" to "http://exemple.invalid", "X-SatMe-Geste" to "clic"))) {
            assertFalse(h.toString(), requete(s, emis, h).json.getBoolean("ok"))
        }
        assertEquals(0, b.kiss.lien.etat.value.envoyees)
        // A GET never transmits.
        assertTrue(requete(s, emis, propre, m = "GET").code != 200 || !requete(s, emis, propre, m = "GET").corps.contains("\"ok\":true"))
        assertEquals(0, b.kiss.lien.etat.value.envoyees)
        // The click on the page: one frame, without any arming beforehand.
        val ok = requete(s, emis, propre).json
        assertTrue(ok.toString(), ok.getBoolean("ok"))
        assertEquals(1, b.kiss.lien.etat.value.envoyees)
        // The arming routes no longer exist (the click is the only gate).
        assertFalse(requete(s, "/api/kiss/arme?mot=ARMER", propre).code == 200 && requete(s, "/api/kiss/arme?mot=ARMER", propre).corps.contains("\"tx\""))
        // The state tells it.
        val e = requete(s, "/api/kiss", m = "GET").json
        assertTrue(e.getJSONObject("tx").getBoolean("armee"))
    }

    @Test fun les_anciens_reglages_balise_et_position_floue_sont_ignores() {
        val b = banc()
        b.st.settings.aprsBaliseIss = true
        b.st.settings.aprsPositionFloue = true
        // Ticking for a long time over a pass: nothing is ever written to the radio.
        repeat(50) { t += 60_000L; runBlocking { b.kiss.tic() } }
        assertTrue(ecrit.isEmpty())
        assertEquals(0, b.kiss.lien.etat.value.envoyees)
        assertTrue(KissPc::class.java.declaredMethods.none { it.name.contains("balise", ignoreCase = true) })
        // The old route is gone: ticking the setting does not arm a beacon.
        val s = ServeurPc(b.st, 0, kiss = b.kiss).also { it.demarre(); serveur = it }
        val r = requete(s, "/api/kiss/reglage?balise=1&floue=1", mapOf("Origin" to "http://127.0.0.1:${s.portReel}"))
        assertTrue(r.code == 200)
        repeat(20) { t += 60_000L; runBlocking { b.kiss.tic() } }
        assertTrue(ecrit.isEmpty())
    }
}
