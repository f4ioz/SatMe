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

/** « Translate to English » on the journal's written lines (subtitles / transcriptions) of a pass: per line, all, kept, engine missing. */
class JournalTraduisStPcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-journal-trad-st-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private val t0 = 1_793_118_571_000L

    private class Faux(val appels: MutableList<List<String>>) : MoteurPhonie {
        override fun demarre() = fr.f4ioz.satcombo.phonie.ProtocolePhonie.Message.Pret("", "", "", 0.0, "")
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean) = throw UnsupportedOperationException()
        override fun traduit(id: Long, textes: List<String>, de: String, cible: String): List<String>? { appels += textes; return textes.map { "EN:$it" } }
        override fun arrete() {}
    }

    private fun monte(): Pair<JournalWebPc, JournalPassage.Entree> {
        val st = StationPc(StockageMemoire(), Catalogue(File(dossier, "cache"), enLigne = false), PortsSeriePc(), portee)
        val son = SonStation(SonPc(), st, File(dossier, "enregistrements"), File(dossier, "sstv"))
        val j = JournalPc(st, CarnetPc(st, LogStore(File(dossier, "qso_log.json"))), son, File(dossier, "journal"))
        val web = JournalWebPc(j, st, dossier)
        val e = JournalPassage.Entree(25544, "ISS (ZARYA)", t0, t0 + 600_000L, "JN18FS")
        j.rangement.enregistre(e)
        val f = SousTitresPc.fichier(File(dossier, "journal/soustitres"), e.id).also { it.parentFile.mkdirs() }
        f.writeText(SousTitresPc.json(listOf(
            SousTitresPc.Replique(t0 + 1000, t0 + 3000, "Bonjour à tous"),
            SousTitresPc.Replique(t0 + 5000, t0 + 7000, "Ici l'école de Lyon")), "", "fr"), Charsets.UTF_8)
        return web to e
    }

    private fun appelle(web: JournalWebPc, e: JournalPassage.Entree, chemin: String, de: String = "") =
        JSONObject(String(web.sert(chemin, { when (it) { "ids" -> e.id; "id" -> e.id; "de" -> de; else -> "" } }, "POST") { false }.corps))
    private fun liste(web: JournalWebPc, e: JournalPassage.Entree) = appelle(web, e, "/soustitres/liste").getJSONArray("repliques")
    private fun attends(f: () -> Boolean) { val fin = System.currentTimeMillis() + 5000; while (!f() && System.currentTimeMillis() < fin) Thread.sleep(20) }

    @Test
    fun traduit_une_ligne_puis_le_reste_et_garde() {
        val (web, e) = monte()
        val appels = mutableListOf<List<String>>()
        web.moteurSt = { Faux(appels) }
        assertTrue(appelle(web, e, "/soustitres/traduis", (t0 + 5000).toString()).getBoolean("ok"))
        attends { liste(web, e).getJSONObject(1).getString("x").isNotEmpty() }
        assertEquals("", liste(web, e).getJSONObject(0).getString("x"))
        assertEquals("EN:Ici l'école de Lyon", liste(web, e).getJSONObject(1).getString("x"))
        attends { !appelle(web, e, "/soustitres/etat").getBoolean("trad") }
        assertTrue(appelle(web, e, "/soustitres/traduis").getBoolean("ok"))
        attends { liste(web, e).getJSONObject(0).getString("x").isNotEmpty() }
        assertEquals("EN:Bonjour à tous", liste(web, e).getJSONObject(0).getString("x"))
        // Nothing translated twice.
        attends { !appelle(web, e, "/soustitres/etat").getBoolean("trad") }
        assertEquals("vide", appelle(web, e, "/soustitres/traduis").getString("raison"))
        assertEquals(listOf(listOf("Ici l'école de Lyon"), listOf("Bonjour à tous")), appels)
    }

    @Test
    fun sans_moteur_message_propre() {
        val (web, e) = monte()
        val r = appelle(web, e, "/soustitres/traduis")
        assertFalse(r.getBoolean("ok")); assertEquals("moteur", r.getString("raison"))
        assertFalse(appelle(web, e, "/soustitres/etat").getJSONArray("passages").isNull(0))
        assertEquals("", liste(web, e).getJSONObject(0).getString("x"))
    }
}
