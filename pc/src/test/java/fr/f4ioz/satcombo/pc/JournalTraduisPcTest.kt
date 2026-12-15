/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.LogStore
import fr.f4ioz.satcombo.domain.JournalPassage
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.telemesure.AssemblageVoix
import fr.f4ioz.satcombo.telemesure.VoixGenesis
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

/** « Translate to English » on the journal's GENESIS voice messages: fake engine, kept result, engine missing. */
class JournalTraduisPcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-journal-trad-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private val t0 = 1_793_118_571_000L
    private val sat = "HADES-SA (SpinnyONE)"

    private class Faux(val appels: MutableList<List<String>>, val marche: Boolean = true) : MoteurPhonie {
        override fun demarre(): fr.f4ioz.satcombo.phonie.ProtocolePhonie.Message.Pret {
            if (!marche) throw IllegalStateException("absent")
            return fr.f4ioz.satcombo.phonie.ProtocolePhonie.Message.Pret("", "", "", 0.0, "")
        }
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean) = throw UnsupportedOperationException()
        override fun traduit(id: Long, textes: List<String>, de: String, cible: String): List<String>? { appels += textes; return textes.map { "EN:$it" } }
        override fun arrete() {}
    }

    private fun monte(): Triple<JournalWebPc, JournalPassage.Entree, String> {
        val st = StationPc(StockageMemoire(), Catalogue(File(dossier, "cache"), enLigne = false), PortsSeriePc(), portee)
        val son = SonStation(SonPc(), st, File(dossier, "enregistrements"), File(dossier, "sstv"))
        val j = JournalPc(st, CarnetPc(st, LogStore(File(dossier, "qso_log.json"))), son, File(dossier, "journal"))
        val web = JournalWebPc(j, st, dossier)
        val e = JournalPassage.Entree(68446, sat, t0, t0 + 600_000L, "JN18FS")
        j.rangement.enregistre(e)
        val c2 = ByteArray(VoixGenesis.TRAMES_PAR_PAQUET * VoixGenesis.OCTETS_C2) { i -> if (i % 4 == 3) 0 else (i * 5 + 1).toByte() }
        val m = AssemblageVoix(dossier)
        for (n in 0 until 3) m.ajoute(n, VoixGenesis.envoye(c2), t0 + 120_000L + n * 400L, sat)
        File(dossier, "phonie").mkdirs()
        File(dossier, "phonie/2026-10-27.jsonl").writeText(JSONObject().put("t", t0 + 120_000L).put("src", VoixGenesis.SOURCE_PHONIE)
            .put("sat", sat).put("langue", "es").put("texte", "Hola desde el espacio").toString() + "\n")
        return Triple(web, e, AssemblageVoix.tous(dossier).first().getString("nom"))
    }

    private fun voix(web: JournalWebPc, e: JournalPassage.Entree) =
        JSONObject(String(web.sert("/passage") { if (it == "id") e.id else "" }.corps)).getJSONArray("voix").getJSONObject(0)

    private fun traduis(web: JournalWebPc, e: JournalPassage.Entree, nom: String) =
        JSONObject(String(web.sert("/journal/traduis", { when (it) { "id" -> e.id; "nom" -> nom; else -> "" } }, "POST") { false }.corps))

    private fun attends(f: () -> Boolean) { val fin = System.currentTimeMillis() + 5000; while (!f() && System.currentTimeMillis() < fin) Thread.sleep(20) }

    @Test
    fun traduit_une_fois_et_garde() {
        val (web, e, nom) = monte()
        val appels = mutableListOf<List<String>>()
        web.moteurSt = { Faux(appels) }
        assertTrue(JSONObject(String(web.sert("/passage") { if (it == "id") e.id else "" }.corps)).getBoolean("voixTrad"))
        assertEquals("400 Bad Request", web.sert("/journal/traduis") { if (it == "id") e.id else "" }.statut)
        assertTrue(traduis(web, e, nom).getBoolean("ok"))
        attends { voix(web, e).getString("traduction").isNotEmpty() }
        assertEquals("EN:Hola desde el espacio", voix(web, e).getString("traduction"))
        // Kept in a file, and not asked again.
        assertTrue(File(dossier, "journal/traductions-voix.json").readText().contains("EN:Hola"))
        attends { !traduis(web, e, nom).getBoolean("ok") }
        assertEquals("vide", traduis(web, e, nom).getString("raison"))
        assertEquals(1, appels.size)
    }

    @Test
    fun sans_moteur_message_propre() {
        val (web, e, nom) = monte()
        assertFalse(JSONObject(String(web.sert("/passage") { if (it == "id") e.id else "" }.corps)).getBoolean("voixTrad"))
        val r = traduis(web, e, nom)
        assertFalse(r.getBoolean("ok")); assertEquals("moteur", r.getString("raison"))
        assertEquals("", voix(web, e).getString("traduction"))
    }

    @Test
    fun moteur_qui_ne_demarre_pas_donne_une_erreur() {
        val (web, e, nom) = monte()
        web.moteurSt = { Faux(mutableListOf(), false) }
        assertTrue(traduis(web, e, nom).getBoolean("ok"))
        attends { voix(web, e).getString("tradErr").isNotEmpty() }
        assertEquals("moteur", voix(web, e).getString("tradErr"))
    }

    @Test
    fun textes_fr_et_en() {
        for (k in listOf("trad", "trad_tout", "trad_aide", "trad_en_cours", "trad_moteur", "trad_occupe", "trad_langue", "trad_deja", "trad_echec")) {
            val cle = "pj_voix_$k"
            assertTrue(cle, fr.f4ioz.satcombo.i18n.FR.containsKey(cle))
            assertTrue(cle, fr.f4ioz.satcombo.i18n.EN.containsKey(cle))
        }
    }
}
