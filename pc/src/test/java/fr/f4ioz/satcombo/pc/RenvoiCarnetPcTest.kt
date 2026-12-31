/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import com.sun.net.httpserver.HttpServer
import fr.f4ioz.satcombo.data.LogEntry
import fr.f4ioz.satcombo.data.LogStore
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress

/** Contacts marked as sent go to the online log again on request, each to the profile of its locator (a fake Wavelog, never the real one). */
class RenvoiCarnetPcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-renvoi-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val wavelog = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    /** The profile id and the ADIF of each upload received. */
    private val recus = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
    @After fun fin() { wavelog.stop(0); portee.cancel(); dossier.deleteRecursively() }

    private val t0 = 1_791_800_000_000L
    private lateinit var st: StationPc

    /** Profiles 1 (JN18) and 2 (IN77) when [avecIn77]; a Wavelog that already holds F5DUP and refuses F5BAD. */
    private fun carnet(avecIn77: Boolean = true): CarnetPc {
        wavelog.createContext("/api/station_info") { x ->
            val maison = """{"station_id":"1","station_gridsquare":"JN18","station_callsign":"F4IOZ","station_profile_name":"maison"}"""
            val portable = """{"station_id":"2","station_gridsquare":"IN77","station_callsign":"F4IOZ","station_profile_name":"portable"}"""
            val b = ("[" + (if (avecIn77) "$maison,$portable" else maison) + "]").toByteArray()
            x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) }
        }
        wavelog.createContext("/api/qso") { x ->
            val o = org.json.JSONObject(x.requestBody.readBytes().toString(Charsets.UTF_8))
            val adif = o.getString("string")
            recus += o.getString("station_profile_id") to adif
            val (code, rep) = when {
                "F5DUP" in adif -> 400 to """{"status":"failed","messages":["Duplicate for F5DUP"]}"""
                "F5BAD" in adif -> 400 to """{"status":"failed","messages":["bad grid"]}"""
                else -> 201 to """{"status":"created"}"""
            }
            val b = rep.toByteArray(); x.sendResponseHeaders(code, b.size.toLong()); x.responseBody.use { it.write(b) }
        }
        wavelog.start()
        st = StationPc(StockageMemoire(), Catalogue(File(dossier, "cache"), enLigne = false), PortsSeriePc(), portee)
        st.settings.carnetUrl = "http://127.0.0.1:${wavelog.address.port}/"
        st.settings.carnetCle = "cle"; st.settings.callsign = "F4IOZ"
        return CarnetPc(st, LogStore(File(dossier, "qso_log.json"))) { t0 + 9_000_000L }
    }

    private fun contact(c: String, n: Int, mon: String, envoye: Long = t0) =
        LogEntry(t0 + n * 60_000L, "RS-44", 44909, 120.0, 20.0, myLocator = mon, callsign = c, theirLocator = "JN03", mode = "SSB", envoyeMs = envoye)

    @Test
    fun un_contact_marque_envoye_repart_au_profil_de_son_locator() {
        val c = carnet()
        c.store.add(contact("F5AAA", 1, "IN77UT")); c.store.add(contact("F5BBB", 2, "JN18FS"))
        val l = runBlocking { c.renvoie(c.store.load().map { it.timeMs }.toSet()) }
        assertEquals(listOf(CarnetPc.Issue.ENVOYE, CarnetPc.Issue.ENVOYE), l.map { it.issue })
        // The contact made from IN77UT went to the IN77 profile, the other to the JN18 one.
        assertEquals("2", recus.single { "F5AAA" in it.second }.first)
        assertEquals("1", recus.single { "F5BBB" in it.second }.first)
        assertTrue(c.store.load().all { it.envoyeMs > t0 })
    }

    @Test
    fun sans_profil_pour_le_carre_rien_ne_part_et_le_dit() {
        val c = carnet(avecIn77 = false)
        c.store.add(contact("F5AAA", 1, "IN77UT")); c.store.add(contact("F5BBB", 2, "JN18FS"))
        val l = runBlocking { c.renvoie(c.store.load().map { it.timeMs }.toSet()) }
        val a = l.single { it.indicatif == "F5AAA" }
        assertEquals(CarnetPc.Issue.SANS_PROFIL, a.issue)
        assertTrue(a.dit, a.dit.contains("IN77"))
        assertEquals("nothing sent to a wrong profile", 1, recus.size)
        assertEquals(t0, c.store.load().single { it.callsign == "F5AAA" }.envoyeMs)
    }

    @Test
    fun un_lot_dit_envoye_doublon_et_erreur_contact_par_contact() {
        val c = carnet()
        listOf("F5AAA", "F5DUP", "F5BAD", "F5CCC").forEachIndexed { i, s -> c.store.add(contact(s, i, "JN18FS")) }
        val l = runBlocking { c.renvoie(c.store.load().map { it.timeMs }.toSet()) }
        assertEquals(mapOf("F5AAA" to CarnetPc.Issue.ENVOYE, "F5DUP" to CarnetPc.Issue.DOUBLON, "F5BAD" to CarnetPc.Issue.ERREUR, "F5CCC" to CarnetPc.Issue.ENVOYE),
            l.associate { it.indicatif to it.issue })
        assertTrue(l.single { it.indicatif == "F5BAD" }.dit.contains("bad grid"))
        assertEquals("a failure does not stop the others", 4, recus.size)
        val e = c.store.load().associateBy { it.callsign }
        assertTrue(e.getValue("F5DUP").envoyeMs > t0)
        assertEquals("an error leaves the mark as it was", t0, e.getValue("F5BAD").envoyeMs)
        val j = JsonPc.renvoi(l)
        assertEquals(2, j.getInt("envoyes")); assertEquals(1, j.getInt("doublons")); assertEquals(1, j.getInt("erreurs"))
    }

    @Test
    fun l_import_dit_quels_contacts_il_a_marques_et_le_bouton_les_renvoie() {
        val c = carnet()
        val son = SonStation(SonPc(), st, File(dossier, "enr"), File(dossier, "sstv"))
        val imp = ImportPc(st, c, JournalPc(st, c, son, File(dossier, "journal"))) { t0 + 9_000_000L }
        val f = java.text.SimpleDateFormat("yyyyMMdd HHmmss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        fun qso(call: String, n: Int): String {
            val (d, h) = f.format(java.util.Date(t0 + n * 60_000L)).split(' ')
            return "<CALL:${call.length}>$call<QSO_DATE:8>$d<TIME_ON:6>$h<SAT_NAME:5>RS-44<PROP_MODE:3>SAT<GRIDSQUARE:4>JN03<MY_GRIDSQUARE:6>IN77UT<MODE:3>SSB<EOR>\n"
        }
        val adif = "Export\n<EOH>\n" + qso("F5AAA", 1) + qso("F5BBB", 2)
        val b = imp.depuisAdif(adif, dejaEnLigne = true)
        assertEquals(2, b.marques.size)
        assertEquals(2, JsonPc.bilan(b).getJSONArray("marques").length())
        assertTrue("marked, so never sent by itself", c.contacts().all { it.envoyeMs > 0 })
        // Not marked when the box is left unticked.
        assertEquals(0, imp.depuisAdif("Export\n<EOH>\n" + qso("F5ZZZ", 3), dejaEnLigne = false).marques.size)
        // The button: the same contacts, sent to the IN77 profile.
        val l = runBlocking { c.renvoie(b.marques.toSet()) }
        assertEquals(2, l.count { it.issue == CarnetPc.Issue.ENVOYE })
        assertTrue(recus.all { it.first == "2" })
    }
}
