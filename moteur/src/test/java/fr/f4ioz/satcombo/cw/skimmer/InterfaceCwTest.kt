/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The skimmer's interface data: the statistics and their squares, the corrections learned on this computer only. */
class InterfaceCwTest {
    private val J = 86_400_000L

    @Test fun les_statistiques_comptent_24_heures_30_jours_et_le_total() {
        var h = 100 * J
        val s = StatistiquesCw { h }
        s.note("F5AAA", 14015.0, 12, 22, true, "France", h - 40 * J)   // 40 days ago: total only
        s.note("F5BBB", 14020.0, 20, 25, false, "France", h - 10 * J)  // 10 days ago: 30 days
        s.note("DL1CCC", 14030.0, 8, 18, true, "Allemagne", h - 3_600_000L) // an hour ago: 24 h
        val j = s.json("total", h)
        assertEquals(3, j.getJSONObject("total").getInt("stations"))
        assertEquals(2, j.getJSONObject("j30").getInt("stations"))
        assertEquals(1, j.getJSONObject("h24").getInt("stations"))
        assertEquals(2, j.getJSONObject("total").getInt("pays"))
        assertEquals(24, j.getJSONArray("parHeure").length()); assertEquals(30, j.getJSONArray("parJour").length())
        assertEquals("F5BBB", s.json("j30", h).getJSONArray("forts").getJSONObject(0).getString("call"))
        assertEquals(1, s.json("h24", h).getJSONArray("actifs").length())
    }

    @Test fun les_carres_viennent_des_sources_et_la_meilleure_gagne() {
        val h = 50 * J
        val s = StatistiquesCw { h }
        s.note("F5AAA", 1.0, 10, 20, false, "France", h)
        s.locator("F5AAA", "in98", "qrz")
        assertEquals("IN98", s.json("total", h).getJSONArray("carres").getJSONObject(0).getString("sq"))
        s.locator("F5AAA", "JN18ab", "ft8")           // a decode beats a card
        s.locator("F5AAA", "IN98", "qrz")             // and is not moved back
        val c = s.json("total", h).getJSONArray("carres")
        assertEquals(1, c.length()); assertEquals("JN18", c.getJSONObject(0).getString("sq"))
        s.locator("F5ZZZ", "JN18", "ft8")             // unknown call: ignored
        s.locator("F5AAA", "ZZ99", "ft8")             // not a square
        assertEquals("JN18", s.json("total", h).getJSONArray("carres").getJSONObject(0).getString("sq"))
        assertEquals(0, s.sansLocator().size)
    }

    @Test fun les_statistiques_restent_sur_le_disque_local() {
        val f = File.createTempFile("stats", ".json"); f.delete()
        val h = 60 * J
        val a = StatistiquesCw { h }; a.lie(f)
        a.note("F5AAA", 1.0, 10, 20, true, "France", h); a.locator("F5AAA", "IN98", "ft8"); a.ecris()
        val b = StatistiquesCw { h }; b.lie(f)
        assertEquals(1, b.json("total", h).getJSONObject("total").getInt("stations"))
        assertEquals("IN98", b.json("total", h).getJSONArray("carres").getJSONObject(0).getString("sq"))
        f.delete()
    }

    @Test fun une_correction_retenue_est_reappliquee_et_reste_locale() {
        val f = File.createTempFile("corr", ".json"); f.delete()
        val c = CorrectionsCw(); c.lie(f)
        assertTrue(c.apprends("F5S1M", "F5SIM", 700, 22, 14, "9999", "CQ DE F5S1M K"))
        assertFalse(c.apprends("X", "X"))
        assertEquals("F5SIM", c.bonPour("F5S1M"))
        assertEquals(setOf("F5SIM"), c.appels { ValidationIndicatifs.forme(it) })
        val d = CorrectionsCw(); d.lie(f)
        assertEquals("F5SIM", d.bonPour("F5S1M"))
        assertTrue(d.exporte().contains("F5S1M\tF5SIM"))
        d.oublie("F5S1M"); assertNull(d.bonPour("F5S1M"))
        d.videTout(); assertEquals(0, d.taille())
        // The module has no way to the network at all.
        assertFalse(File("src/main/java/fr/f4ioz/satcombo/cw/skimmer/CorrectionsCw.kt").takeIf { it.isFile }?.readText()?.contains("java.net") ?: false)
        f.delete()
    }

    @Test fun un_mot_corrige_a_la_main_devient_sur_et_la_regle_sert_la_fois_suivante() {
        val corr = CorrectionsCw()
        val c = ConversationsCw(estAppel = { ValidationIndicatifs.forme(it) }, appris = { corr.bonPour(it) }, appelsAppris = { corr.appels { x -> ValidationIndicatifs.forme(x) } })
        val texte = "CQ CQ DE F5SIM F5SIM K"
        val t = c.tour(1, 700.0, 1000, 6000, texte, "9".repeat(texte.length), 22.0, 14.0)
        assertNotNull(t)
        val i = t!!.mots.indexOfFirst { it.texte == "F5SIM" }
        val avant = t.texte
        val ok = c.corrigeMot(t.id, i, "f5sjm")
        assertNotNull(ok)
        assertEquals("F5SJM", t.mots[i].texte); assertTrue(t.mots[i].main); assertEquals("F5SIM", t.mots[i].lu)
        assertTrue(t.texte != avant)
        assertEquals(1, c.toutes().flatMap { it.tours }.first { it.id == t.id }.json().getJSONArray("mots").getJSONArray(i).getInt(3))
        assertNull(c.corrigeMot(9999, 0, "X"))
        // Remember: « read X, was Y » is written as Y next time the same reading comes.
        corr.apprends("QK1T", "OK1T")
        val u = c.tour(2, 900.0, 20_000, 25_000, "CQ DE QK1T K", "9".repeat(12), 20.0, 10.0)
        assertTrue(u == null || u.mots.none { it.texte == "QK1T" })
    }

    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun le_javascript_commun_est_valide_et_juge_la_lisibilite() {
        org.junit.Assume.assumeTrue(node())
        val f = File.createTempFile("skc", ".js")
        // The shared script in a bare Node: reliability of a word, its HTML, the squares' centre.
        f.writeText(SkimmerCommun.JS + """
            const assert = require('assert');
            assert.strictEqual(SkC.lisibilite('9999'), 0);
            assert.strictEqual(SkC.lisibilite('9979'), 0);
            assert.strictEqual(SkC.lisibilite('9659'), 1);
            assert.strictEqual(SkC.lisibilite('2349'), 2);
            assert.ok(SkC.mot('F5SIM', '99999', '', false).includes('skc-l0'));
            assert.ok(SkC.mot('F5SIM', '99499', '', false).includes('skc-l1'));
            assert.ok(SkC.mot('F5SIM', '12399', '', false).includes('skc-l2'));
            const m = SkC.mot('F5SIM', '99999', 'F5S1M', true, { clic: true, data: ' data-i="3"' });
            assert.ok(m.includes('skc-main') && m.includes('skc-clic') && m.includes('data-i="3"'));
            assert.ok(!SkC.mot('<b>', '999', '', false).includes('<b>'));
        """.trimIndent())
        val p = ProcessBuilder("node", f.path).redirectErrorStream(true).start()
        val out = p.inputStream.readBytes().decodeToString()
        assertEquals(out, 0, p.waitFor())
        f.delete()
    }

    @Test fun le_commun_n_a_aucun_acces_reseau_hors_les_pages_locales() {
        // The statistics and the corrections are fetched from this very server, nothing else.
        val js = SkimmerCommun.JS
        assertFalse(js.contains("http://") || js.contains("https://") || js.contains("XMLHttpRequest") || js.contains("sendBeacon") || js.contains("WebSocket"))
        assertFalse(js.contains("`"))
    }
}
