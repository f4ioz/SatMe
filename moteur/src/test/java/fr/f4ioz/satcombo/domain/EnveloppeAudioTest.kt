/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnveloppeAudioTest {
    private val rate = 1000   // 1 sample per ms

    private fun nourrit(m: EnveloppeAudio.Mesure, s: ShortArray, bloc: Int = 64) {
        var i = 0
        while (i < s.size) { val n = minOf(bloc, s.size - i); if (!m.ajoute(s.copyOfRange(i, i + n), n)) break; i += n }
    }

    @Test fun une_enveloppe_garde_le_pic_de_chaque_case_et_le_silence() {
        // 1000 ms: silence, a loud negative and positive burst in the second quarter, silence.
        val s = ShortArray(1000) { i -> if (i in 250..260) (if (i % 2 == 0) 32767 else -32768).toShort() else 0 }
        val m = EnveloppeAudio.Mesure(rate, 0, 1000, 4)
        nourrit(m, s)
        val r = m.resultat()
        assertEquals(4, r.cases)
        assertEquals(listOf(0, 127, 0, 0), r.max.toList())
        assertEquals(listOf(0, -128, 0, 0), r.min.toList())
    }

    @Test fun le_resultat_ne_depend_pas_de_la_taille_des_blocs() {
        val s = ShortArray(5000) { i -> (Math.sin(i / 7.0) * 20000).toInt().toShort() }
        fun mesure(bloc: Int) = EnveloppeAudio.Mesure(rate, 0, 5000, 50).also { nourrit(it, s, bloc) }.resultat()
        val a = mesure(7); val b = mesure(4096)
        assertEquals(a.min.toList(), b.min.toList()); assertEquals(a.max.toList(), b.max.toList())
    }

    @Test fun une_fenetre_ne_mesure_que_son_morceau_et_dit_quand_s_arreter() {
        // Samples worth 1..4 per second-long stretch: the window 1000..3000 sees only the 2nd and 3rd.
        val s = ShortArray(4000) { i -> (((i / 1000) + 1) * 256).toShort() }
        val m = EnveloppeAudio.Mesure(rate, 1000, 3000, 2)
        var suite = true; var i = 0
        while (i < s.size && suite) { suite = m.ajoute(s.copyOfRange(i, i + 500), 500); i += 500 }
        assertFalse(suite)
        assertTrue(i < s.size)
        val r = m.resultat()
        assertEquals(listOf(2, 3), r.max.toList()); assertEquals(listOf(2, 3), r.min.toList())
    }

    @Test fun un_enregistrement_plus_court_laisse_les_dernieres_cases_vides() {
        val m = EnveloppeAudio.Mesure(rate, 0, 1000, 10)
        nourrit(m, ShortArray(500) { 10_000 })
        val r = m.resultat()
        assertEquals(0, r.max[9]); assertEquals(0, r.min[9])
        assertTrue(r.max[0] > 0 && r.max[4] > 0)
    }

    @Test fun le_json_a_deux_tableaux_de_la_taille_demandee() {
        val j = EnveloppeAudio.json(EnveloppeAudio.Mesure(rate, 0, 100, 3).resultat())
        assertEquals("\"min\":[0,0,0],\"max\":[0,0,0]", j)
    }
}
