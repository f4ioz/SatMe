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
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The online log when it is a LogMe: identified by `api/version`, its contacts read back quickly during a pass, none twice,
 * none sent back. Against a fake log on 127.0.0.1 (never the real LogMe nor any real service).
 */
class LogMePcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-logme-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val faux = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    @After fun fin() { faux.stop(0); portee.cancel(); dossier.deleteRecursively() }

    private val t0 = 1_791_800_000_000L
    @Volatile private var maintenant = t0
    @Volatile private var passage = false
    /** Every request the fake log got: the route and the `fetchfromid` asked (-1 when none). */
    private val requetes = CopyOnWriteArrayList<Pair<String, Long>>()
    /** The fake log's contacts: id → ADIF record. */
    private val enregistrements = java.util.concurrent.ConcurrentSkipListMap<Long, String>()

    private val f = java.text.SimpleDateFormat("yyyyMMdd HHmmss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    private fun qso(call: String, ms: Long): String {
        val (d, h) = f.format(java.util.Date(ms)).split(' ')
        return "<CALL:${call.length}>$call<QSO_DATE:8>$d<TIME_ON:6>$h<SAT_NAME:5>RS-44<PROP_MODE:3>SAT<GRIDSQUARE:4>IN80<MY_GRIDSQUARE:6>JN18FS<MODE:3>FT8<EOR>\n"
    }

    private fun repond(x: com.sun.net.httpserver.HttpExchange, code: Int, corps: String) {
        val b = corps.toByteArray(); x.sendResponseHeaders(code, b.size.toLong()); x.responseBody.use { it.write(b) }
    }

    private lateinit var st: StationPc
    private lateinit var carnet: CarnetPc

    private fun lm(programme: String?): LogMePc {
        faux.createContext("/") { x ->
            val chemin = x.requestURI.path.replace(Regex("^/index\\.php"), "").replace(Regex("^/index\\.php"), "")
            val corps = runCatching { JSONObject(x.requestBody.readBytes().toString(Charsets.UTF_8)) }.getOrNull()
            requetes += chemin to (corps?.optLong("fetchfromid", -1L) ?: -1L)
            when {
                chemin == "/api/version" -> repond(x, 200, JSONObject().put("status", "ok").put("version", "2.5.1")
                    .apply { if (programme != null) put("program", programme) }.toString())
                chemin.startsWith("/api/station_info") ->
                    repond(x, 200, """[{"station_id":"1","station_gridsquare":"JN18FS","station_callsign":"F4IOZ","station_profile_name":"maison"}]""")
                chemin == "/api/get_contacts_adif" -> {
                    val depuis = corps!!.getLong("fetchfromid")
                    val l = enregistrements.tailMap(depuis, false)
                    if (l.isEmpty()) repond(x, 200, JSONObject().put("status", "successful").put("message", "No new QSOs available.")
                        .put("lastfetchedid", depuis).put("exported_qsos", 0).put("adif", JSONObject.NULL).toString())
                    else repond(x, 200, JSONObject().put("status", "successful").put("lastfetchedid", l.lastKey()).put("exported_qsos", l.size)
                        .put("adif", "LogMe\n<EOH>\n" + l.values.joinToString("")).toString())
                }
                else -> repond(x, 404, "{}")
            }
        }
        faux.start()
        st = StationPc(StockageMemoire(), Catalogue(File(dossier, "cache"), enLigne = false), PortsSeriePc(), portee)
        st.settings.carnetUrl = "http://127.0.0.1:${faux.address.port}/index.php/"
        st.settings.carnetCle = "cle"; st.settings.callsign = "F4IOZ"
        carnet = CarnetPc(st, LogStore(File(dossier, "qso_log.json"))) { maintenant }
        val son = SonStation(SonPc(), st, File(dossier, "enr"), File(dossier, "sstv"))
        val imp = ImportPc(st, carnet, JournalPc(st, carnet, son, File(dossier, "journal"))) { maintenant }
        return LogMePc(st, carnet, imp) { maintenant }.also { it.passageEnCours = { passage } }
    }

    private fun lectures() = requetes.count { it.first == "/api/get_contacts_adif" }

    @Test
    fun un_carnet_qui_n_est_pas_logme_n_a_ni_lien_ni_lecture() {
        val l = lm(programme = null)
        enregistrements[1L] = qso("EA0XYZ", t0 - 60_000L)
        runBlocking { l.tic() }
        assertNull(l.json())
        assertEquals(0, lectures())
        assertTrue(carnet.contacts().isEmpty())
    }

    @Test
    fun logme_donne_sa_racine_et_le_contexte_du_contact() {
        val l = lm("LogMe")
        runBlocking { l.tic() }
        val j = l.json()!!
        assertEquals("http://127.0.0.1:${faux.address.port}", j.getString("base"))
        assertTrue(j.has("champs"))
    }

    @Test
    fun pendant_un_passage_un_contact_note_dans_logme_arrive_vite_et_une_seule_fois() {
        val l = lm("LogMe")
        // Already in LogMe: one from last week (left to « Importer »), one from this pass.
        enregistrements[10L] = qso("OLD1AA", t0 - 7 * 86_400_000L)
        enregistrements[11L] = qso("EA0XYZ", t0 - 5 * 60_000L)
        // And one SatMe-PC made itself, already in its own log (sent to LogMe, read back: never twice).
        carnet.store.add(LogEntry(t0 - 3 * 60_000L, "RS-44", 44909, 120.0, 20.0, myLocator = "JN18FS", callsign = "DL0ABC", theirLocator = "JO62", mode = "FT8", envoyeMs = t0))
        enregistrements[12L] = qso("DL0ABC", t0 - 3 * 60_000L + 30_000L)
        passage = true
        runBlocking { l.tic() }
        assertEquals(setOf("EA0XYZ", "DL0ABC"), carnet.contacts().map { it.callsign }.toSet())
        assertEquals(2, carnet.contacts().size)
        assertEquals(0L, requetes.last { it.first == "/api/get_contacts_adif" }.second)
        // A contact noted in LogMe during the pass: there 25 s later, read from the last id.
        enregistrements[13L] = qso("F0AAA", t0 + 10_000L)
        maintenant = t0 + 20_000L; runBlocking { l.tic() }
        assertEquals("not yet: 20 s", 1, lectures())
        maintenant = t0 + 25_000L; runBlocking { l.tic() }
        assertEquals(2, lectures())
        assertEquals(12L, requetes.last { it.first == "/api/get_contacts_adif" }.second)
        assertTrue(carnet.contacts().any { it.callsign == "F0AAA" })
        // Read again with nothing new: nothing twice.
        maintenant = t0 + 50_000L; runBlocking { l.tic() }
        assertEquals(3, lectures())
        assertEquals(13L, requetes.last { it.first == "/api/get_contacts_adif" }.second)
        assertEquals(3, carnet.contacts().size)
        // Marked as already in the online log: SatMe-PC never sends them back (LogMe sends to LoTW).
        assertTrue(carnet.contacts().all { it.envoyeMs > 0L })
        assertTrue("nothing sent: only reads", requetes.none { it.first.contains("/api/qso") || it.first.contains("lotw", true) })
    }

    @Test
    fun hors_passage_la_lecture_attend_cinq_minutes() {
        val l = lm("LogMe")
        runBlocking { l.tic() }
        assertEquals(1, lectures())
        maintenant = t0 + 60_000L; runBlocking { l.tic() }
        assertEquals(1, lectures())
        // The pass begins: read at once (more than 25 s since the last).
        passage = true; runBlocking { l.tic() }
        assertEquals(2, lectures())
        passage = false
        maintenant = t0 + 60_000L + 299_000L; runBlocking { l.tic() }
        assertEquals(2, lectures())
        maintenant = t0 + 60_000L + 300_000L; runBlocking { l.tic() }
        assertEquals(3, lectures())
    }

    @Test
    fun changer_de_carnet_oublie_logme() {
        val l = lm("LogMe")
        runBlocking { l.tic() }
        assertNotNull(l.json())
        st.settings.carnetCle = ""
        runBlocking { l.tic() }
        assertNull(l.json())
    }
}
