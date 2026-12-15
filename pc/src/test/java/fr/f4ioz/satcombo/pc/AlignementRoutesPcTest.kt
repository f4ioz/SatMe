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
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

/** The alignment's routes: reading is free, every action is a click of this PC's own page; no rig, no card, nothing keyed. */
class AlignementRoutesPcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-align-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var serveur: ServeurPc? = null
    @After fun fin() { serveur?.arrete(); portee.cancel(); dossier.deleteRecursively() }

    private var tx = 0L
    private val ecritures = ArrayList<Long>()
    private var tunes = 0
    private val rate = 12_000

    private fun banc(): Pair<ServeurPc, AlignementMonteePc> {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        val t0 = System.currentTimeMillis()
        val a = AlignementMonteePc(StockageMemoire(), { tx }, { tx = it; ecritures += it }, { 27607 }, { true }, { "CW" }, { 700 },
            { (System.currentTimeMillis() - 5_000L) to 2_000L }, { _ -> tunes++; null }, { false }, { 1000 }, { "" }, {}, {}, { System.currentTimeMillis() })
        // The downlink's audio: a tone 50 Hz above the target, a few seconds of it.
        val r = Random(2)
        val pcm = ShortArray(6 * rate) { i -> ((0.05 * r.nextGaussian() + 0.3 * sin(2 * PI * 750.0 * i / rate)) * 32767).toInt().toShort() }
        a.ecoute(pcm, pcm.size, rate)
        val s = ServeurPc(st, 0).also { it.alignement = a; it.demarre(); serveur = it }
        return s to a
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

    @Test fun sans_clic_de_la_page_locale_rien_ne_part_ni_ne_s_ecrit() {
        val (s, a) = banc()
        val propre = mapOf("Origin" to "http://127.0.0.1:${s.portReel}", "X-SatMe-Geste" to "clic")
        assertEquals(1500, requete(s, "/api/alignement", m = "GET").json.getInt("plafond"))
        for (h in listOf(emptyMap(), mapOf("X-SatMe-Geste" to "clic"), mapOf("Origin" to "http://exemple.invalid", "X-SatMe-Geste" to "clic"))) {
            assertFalse(h.toString(), requete(s, "/api/alignement?tune=1", h).json.optBoolean("ok", true))
            assertFalse(requete(s, "/api/alignement?cw=1", h).json.optBoolean("ok", true))
            assertFalse(requete(s, "/api/alignement?applique=1", h).json.optBoolean("ok", true))
            assertFalse(requete(s, "/api/alignement?annule=1", h).json.optBoolean("ok", true))
        }
        assertEquals(0, tunes); assertTrue(ecritures.isEmpty()); assertEquals(null, a.proposition)
        // A click: the echo of the message is measured, a proposal comes, nothing is written until « applique ».
        assertTrue(requete(s, "/api/alignement?cw=1", propre).json.optBoolean("ok", true))
        val p = a.proposition!!
        assertEquals(750.0, p.echoHz, 3.0); assertTrue(ecritures.isEmpty())
        assertFalse(requete(s, "/api/alignement?applique=1").json.optBoolean("ok", true)); assertTrue(ecritures.isEmpty())
        assertTrue(requete(s, "/api/alignement?applique=1", propre).json.optBoolean("ok", true)); assertEquals(1, ecritures.size)
        assertTrue(requete(s, "/api/alignement?annule=1", propre).json.optBoolean("ok", true)); assertEquals(0L, tx)
    }

    @Test fun le_tune_part_d_un_clic_local_une_seule_fois() {
        val (s, _) = banc()
        val propre = mapOf("Origin" to "http://127.0.0.1:${s.portReel}", "X-SatMe-Geste" to "clic")
        // The Tune of the stub never ends in this bench: a second click is refused, nothing more is asked.
        assertTrue(requete(s, "/api/alignement?tune=1", propre).json.optBoolean("ok", true))
        assertEquals(1, tunes)
        assertFalse(requete(s, "/api/alignement?tune=1", propre).json.optBoolean("ok", true))
        assertEquals(1, tunes)
    }

    @Test fun le_plafond_se_regle_depuis_le_pc_de_la_station_dans_ses_bornes() {
        val (s, a) = banc()
        requete(s, "/api/alignement?plafond=900"); assertEquals(900, a.plafondHz)
        requete(s, "/api/alignement?plafond=50000"); assertEquals(2500, a.plafondHz)
    }
}
