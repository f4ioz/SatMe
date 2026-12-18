/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.LogEntry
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The audio explorer's route: a recording's shape and the pass's markers, never the WAV itself. */
class JournalAudioPcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-audio-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private val t0 = 1_791_800_000_000L
    private fun stamp(t: Long) = SimpleDateFormat("yyyyMMdd'_'HHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(t))

    @Test
    fun la_route_donne_la_forme_de_l_enregistrement_et_les_reperes_du_passage() {
        val st = StationPc(StockageMemoire(), Catalogue(File(dossier, "cache"), enLigne = false), PortsSeriePc(), portee)
        st.settings.journalDecalageQsoS = 0
        val carnet = CarnetPc(st, LogStore(File(dossier, "qso_log.json")))
        val son = SonStation(SonPc(), st, File(dossier, "enregistrements"), File(dossier, "sstv"))
        val j = JournalPc(st, carnet, son, File(dossier, "journal"))
        val web = JournalWebPc(j, st, dossier)
        // 20 s at 24 kHz: silent, except a loud tone from 10 s to 12 s.
        val nom = "SatMe_SO-50_${stamp(t0)}.wav"
        File(dossier, "enregistrements").mkdirs()
        val w = EnregistreurWav(File(dossier, "enregistrements/$nom"), 48_000)
        val s = ShortArray(20 * 48_000) { i -> if (i in 10 * 48_000 until 12 * 48_000) (20000 * Math.sin(2 * Math.PI * 800 * i / 48_000)).toInt().toShort() else 0 }
        w.ajoute(s, s.size); w.ferme()
        val e = JournalPassage.Entree(27607, "SO-50", t0, t0 + 600_000L, "JN18FS", enregistrements = listOf(nom),
            points = (0..10).map { JournalPassage.Point(t0 + it * 60_000L, 100.0 + it * 10, 5.0 + (if (it == 4) 40 else it)) },
            emissions = listOf(JournalPassage.Emission(t0 + 5_000L, t0 + 8_000L)))
        j.rangement.enregistre(e)
        carnet.store.add(LogEntry(t0 + 15_000L, "SO-50", 27607, 120.0, 7.0, callsign = "F5XYZ", theirLocator = "JN03", mode = "FM", nom = "Jean"))

        fun lit(route: String, p: Map<String, String>) = web.sert(route) { p[it].orEmpty() }
        val r = lit("/audio/explore", mapOf("id" to e.id, "n" to "0", "b" to "200"))
        assertEquals("200 OK", r.statut)
        // Far smaller than the sound (1.9 MB): a few thousand numbers.
        assertTrue(r.corps.size < 6_000)
        val o = JSONObject(String(r.corps))
        assertEquals(t0, o.getLong("o")); assertEquals(20_000L, o.getLong("du"))
        val max = o.getJSONArray("max"); val min = o.getJSONArray("min")
        assertEquals(200, max.length()); assertEquals(200, min.length())
        // The tone is in cases 100..119 (of 100 ms), the rest silent.
        assertEquals(0, max.getInt(50)); assertTrue(max.getInt(110) > 60); assertTrue(min.getInt(110) < -60); assertEquals(0, max.getInt(150))
        val k = o.getJSONArray("marques").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        val genres = k.map { it.getString("k") }
        assertTrue(genres.toString(), "aos" in genres && "tx" in genres && "qso" in genres)
        // The pass's closest point (4 min in) and LOS are beyond this 20 s recording.
        assertTrue("tca" !in genres && "los" !in genres)
        val tx = k.first { it.getString("k") == "tx" }
        assertEquals(t0 + 5_000L, tx.getLong("de")); assertEquals(t0 + 8_000L, tx.getLong("a"))
        // A zoom on 10 s..12 s, finer, whole window.
        val z = JSONObject(String(lit("/audio/explore", mapOf("id" to e.id, "n" to "0", "de" to "10000", "a" to "12000", "b" to "100")).corps))
        assertEquals(10_000L, z.getLong("de")); assertEquals(12_000L, z.getLong("a"))
        assertTrue((0 until 100).all { z.getJSONArray("max").getInt(it) > 20 })
        // No such pass, no such recording: nothing.
        assertTrue(lit("/audio/explore", mapOf("id" to "0_0", "n" to "0")).statut != "200 OK")
        assertTrue(lit("/audio/explore", mapOf("id" to e.id, "n" to "3")).statut != "200 OK")
    }
}
