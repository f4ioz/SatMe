/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.DecodeursMultiples
import fr.f4ioz.satcombo.domain.ZonesReceptionQo100
import fr.f4ioz.satcombo.domain.ZonesReceptionQo100.Sstv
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

/** `GET /api/qo100/zones`: what receives on QO-100 for the analyser, light, read only. */
class ZonesQo100PcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-zones-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var serveur: ServeurPc? = null
    @After fun fin() { serveur?.arrete(); portee.cancel(); dossier.deleteRecursively() }

    private fun requete(s: ServeurPc, chemin: String, m: String = "GET"): Pair<Int, String> {
        Socket("127.0.0.1", s.portReel).use { c ->
            c.soTimeout = 10_000
            val h = "$m $chemin HTTP/1.1\r\nHost: 127.0.0.1:${s.portReel}\r\nConnection: close\r\n" + (if (m == "POST") "Content-Length: 0\r\n" else "") + "\r\n"
            c.getOutputStream().write(h.toByteArray()); c.getOutputStream().flush()
            val tout = c.getInputStream().readBytes().toString(Charsets.UTF_8)
            return tout.substringAfter(' ').substringBefore(' ').toInt() to tout.substringAfter("\r\n\r\n")
        }
    }

    @Test fun sans_reception_la_reponse_est_vide_et_bien_formee() {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        val s = ServeurPc(st, 0).also { it.demarre(); serveur = it }
        val (code, corps) = requete(s, "/api/qo100/zones")
        assertEquals(200, code)
        val j = JSONObject(corps)
        assertFalse(j.getBoolean("recoit")); assertEquals(0, j.getJSONArray("zones").length())
        assertTrue(j.isNull("fouille")); assertTrue(j.isNull("trouvaille")); assertEquals(120, j.getInt("dureeTrouvailleS"))
        // Read only: the same with nothing behind it, twice, and nothing changed in between.
        assertEquals(corps, requete(s, "/api/qo100/zones").second)
    }

    @Test fun chaque_zone_porte_sa_bande_sa_couleur_son_etiquette_et_son_detail() {
        val d = 10_489_620_000L
        val e = ZonesReceptionQo100.Etat(ZonesReceptionQo100.ordonne(listOf(
            ZonesReceptionQo100.principal(d, "USB", 2_700, Sstv("Martin M1", 108, 256, 88)),
            ZonesReceptionQo100.canalSstv(2, d + 10_000, Sstv("PD 50", 124, 496, null), "PD 50"),
            ZonesReceptionQo100.multiple(7, d - 30_000, DecodeursMultiples.Decodeur.FT8, "USB", false),
        )), ZonesReceptionQo100.fouille(d, 5_000, false, 0L, 0L), ZonesReceptionQo100.trouvaille(d, null, 3_000, "PD 50", 30))
        val j = ZonesQo100Pc.json(true, e)
        assertTrue(j.getBoolean("recoit"))
        val z = j.getJSONArray("zones")
        assertEquals(3, z.length())
        // The main decoder last: drawn on top.
        val p = z.getJSONObject(2)
        assertEquals("principal", p.getString("type")); assertTrue(p.getBoolean("principal")); assertTrue(p.getBoolean("enCours"))
        assertEquals("SSTV · Martin M1 · 42 %", p.getString("etiquette")); assertEquals(42, p.getInt("progres")); assertEquals(88, p.getInt("note"))
        assertEquals(d + 300, p.getLong("bas")); assertEquals(d + 2_700, p.getLong("haut")); assertEquals(d, p.getLong("cadran"))
        val c = (0 until 2).map { z.getJSONObject(it) }.first { it.getString("type") == "canal" }
        assertEquals("canal 2 · PD 50 · 25 %", c.getString("etiquette")); assertEquals(2, c.getInt("id")); assertTrue(c.isNull("note"))
        val f = (0 until 2).map { z.getJSONObject(it) }.first { it.getString("type") == "multiple" }
        assertEquals("FT8", f.getString("etiquette")); assertEquals("#B07CFF", f.getString("couleur")); assertFalse(f.has("progres"))
        assertEquals(d + 1_200 - 5_000, j.getJSONObject("fouille").getLong("bas"))
        assertEquals(d + 3_000 + 1_700, j.getJSONObject("trouvaille").getLong("hz")); assertEquals("PD 50", j.getJSONObject("trouvaille").getString("mode"))
    }
}
