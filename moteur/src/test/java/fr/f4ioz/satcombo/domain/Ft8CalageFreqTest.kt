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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Ft8CalageFreqTest {
    /** A message heard again: slot, where it came back, the tone keyed, the column aimed at. */
    private fun m(tranche: Long, retour: Int, ton: Int, cible: Int) = Ft8CalageFreq.Mesure(tranche, retour, ton, cible)
    private fun corr(courant: Int, cible: Int, choisi: Int, l: List<Ft8CalageFreq.Mesure>, t: Long = 100_000L, memoire: Pair<Int, Long>? = null) =
        Ft8CalageFreq.correction(courant, cible, choisi, l, t, 200, 2_800, memoire)

    @Test fun le_passage_du_16_11_retour_a_1503_hz_cible_500_hz_converge() {
        // Tone chosen 1145 Hz, the partner (GW4VXE) at ~500 Hz, my return at 1503: the chain is +358 Hz. No dispersion guard, no wait for 3 measures.
        val choisi = 1_145; val cible = 500; val chaine = 358
        var decalage = 0
        val l = ArrayList<Ft8CalageFreq.Mesure>()
        val retours = ArrayList<Int>()
        for (k in 1..3) {
            val ton = Ft8CalageFreq.tonHz(choisi, decalage, 200, 2_800)
            val retour = ton + chaine
            retours.add(retour)
            l.add(m(k * 15_000L, retour, ton, cible))
            decalage = corr(decalage, cible, choisi, l, k * 15_000L + 15_000L)
        }
        // First message: 1503, 1003 Hz above; the 500 Hz column needs a 142 Hz tone: below the band, so 200 Hz is the floor (offset −945). 70 % of it first (−661).
        assertEquals(1_503, retours[0])
        assertEquals(retours.toString(), 842, retours[1])   // 70 % of the way (one lone measure) ...
        // ... then the second agrees: the third is on the lowest tone the audio band allows (200 Hz + the chain), 58 Hz above the column.
        assertEquals(retours.toString(), 558, retours[2])
        assertTrue(decalage < 0 && decalage >= -Ft8CalageFreq.BORNE_HZ)
    }

    @Test fun le_premier_retour_corrige_sans_garde_de_dispersion_ni_trois_mesures() {
        // A single measure 40 Hz above the column: the offset follows at once (the old rule asked for 3 measures within 15 Hz).
        assertEquals(-40, corr(0, 1_000, 1_000, listOf(m(0, 1_040, 1_000, 1_000))))
        // Under 20 Hz: nothing moves.
        assertEquals(0, corr(0, 1_000, 1_000, listOf(m(0, 1_015, 1_000, 1_000))))
        // Up to 300 Hz: the whole gap.
        assertEquals(-290, corr(0, 1_000, 1_000, listOf(m(0, 1_290, 1_000, 1_000))))
        // Beyond: 70 % (a lone measure), 100 % once two measures agree.
        assertEquals(-700, corr(0, 1_500, 1_500, listOf(m(0, 2_500, 1_500, 1_500))))
        assertEquals(-1_010, corr(0, 1_500, 1_500, listOf(m(0, 2_500, 1_500, 1_500), m(15_000, 2_510, 1_500, 1_500))))
        // Scattered measures (the passage: 1445 … 2030 Hz): the newest one counts, no waiting for them to agree.
        // (chain 345, 680, 910: the last one, held at the band's floor (−900), 70 % of the way since the two last do not agree.)
        assertEquals(-630, corr(0, 1_100, 1_100, listOf(m(0, 1_445, 1_100, 1_100), m(15_000, 1_780, 1_100, 1_100), m(30_000, 2_010, 1_100, 1_100))))
    }

    @Test fun l_erreur_ne_depend_pas_du_decalage_deja_applique() {
        // The offset in force (−300) moved the tone from 1145 to 845: the chain (+358) is the same whatever the offset.
        val a = m(0, 1_203, 845, 500); val b = m(0, 1_503, 1_145, 500)
        assertEquals(358, a.chaineHz); assertEquals(358, b.chaineHz)
        // Where the return fell against its column: 703 Hz high, then 1003 Hz high.
        assertEquals(703, a.erreurHz)
        // Converged: the offset that lands on 500 is −1003; it stays there.
        assertEquals(-803, corr(-803, 700, 1_145, listOf(m(0, 700, 342, 700))))
        // A column that the audio band cannot reach (tone 142 Hz would be needed for 500): the tone stops at 200 Hz, return at 558.
        assertEquals(-945, corr(0, 500, 1_145, listOf(b, m(15_000, 1_503, 1_145, 500))))
    }

    @Test fun avant_la_premiere_mesure_la_derniere_erreur_connue_place_le_premier_message() {
        val memoire = 358 to 90_000L
        // A new partner at 800 Hz, tone chosen 1145, the satellite's chain remembered (+358): the very first message is aimed at 800.
        assertEquals(800 - 358 - 1_145, corr(0, 800, 1_145, emptyList(), 100_000L, memoire))
        // Too old (over 30 min) or unknown: nothing.
        assertEquals(0, corr(0, 800, 1_145, emptyList(), 90_000L + 31 * 60_000L, memoire))
        assertEquals(0, corr(0, 800, 1_145, emptyList(), 100_000L, null))
        assertNull(Ft8CalageFreq.estimation(emptyList(), 100_000L, null))
    }

    @Test fun la_derive_residuelle_est_suivie_mais_bornee() {
        // The chain drifts 1 Hz/s: three returns over 60 s, the next message 15 s after the last.
        val l = listOf(m(0, 1_100, 1_000, 1_000), m(30_000, 1_130, 1_000, 1_000), m(60_000, 1_160, 1_000, 1_000))
        assertEquals(175, Ft8CalageFreq.estimation(l, 75_000L))        // 160 + 1 Hz/s × 15 s
        // Never extrapolated by more than 60 Hz, whatever the time since the last return.
        assertEquals(220, Ft8CalageFreq.estimation(l, 60_000L + 10 * 60_000L))
        // Two measures 15 s apart: too close to read a drift from, the newest stands alone.
        assertEquals(130, Ft8CalageFreq.estimation(listOf(m(0, 1_100, 1_000, 1_000), m(15_000, 1_130, 1_000, 1_000)), 30_000L))
    }

    @Test fun les_bornes_la_bande_audio_et_le_ton() {
        assertEquals(1_500, Ft8CalageFreq.borne(9_000)); assertEquals(-1_500, Ft8CalageFreq.borne(-9_000))
        assertEquals(2_900, Ft8CalageFreq.tonHz(2_850, 200, 200, 2_900))
        assertEquals(200, Ft8CalageFreq.tonHz(250, -200, 200, 2_900))
        assertEquals(1_480, Ft8CalageFreq.tonHz(1_500, -20, 200, 2_900))
        // A target out of reach: the tone stays in the band 200..2800.
        assertEquals(1_500, Ft8CalageFreq.ideal(4_000, 1_145, 0, 200, 2_800))       // the bound first (±1500)
        assertEquals(2_800 - 2_500, Ft8CalageFreq.ideal(4_000, 2_500, 0, 200, 2_800))  // then the band
        assertEquals(200 - 1_145, Ft8CalageFreq.ideal(-500, 1_145, 0, 200, 2_800))
        // Out of the ±1500 bounds around the chosen frequency.
        assertEquals(-1_500, Ft8CalageFreq.ideal(250, 2_700, 0, 200, 2_800))
    }

    @Test fun sens_du_transpondeur_inverseur_dans_la_montee() {
        // In audio terms the return follows the tone either way; the uplink's RF shift has the sideband's sign.
        for (d in listOf(-40, 0, 17)) {
            assertEquals(d, Ft8CalageFreq.retourSuit(d))
            assertEquals(d, Ft8CalageFreq.decalageMontee(d, false))
            assertEquals(-d, Ft8CalageFreq.decalageMontee(d, true))
        }
    }

    @Test fun seules_les_dernieres_mesures_comptent_pour_le_bilan() {
        val vieilles = (0..7).map { m(it.toLong(), 1_100, 1_000, 1_000) }
        val b = Ft8CalageFreq.bilan(vieilles + (8..15).map { m(it.toLong(), 1_010, 1_000, 1_000) })!!
        assertEquals(10.0, b.erreurHz, 0.001); assertTrue(b.coherent)
        assertNull(Ft8CalageFreq.bilan(emptyList()))
        assertFalse(Ft8CalageFreq.bilan(listOf(m(0, 1_500, 1_000, 1_000), m(1, 1_900, 1_000, 1_000)))!!.coherent)
    }

    // --- RS-44 FT4, 17/11/2026: MM9SQL answered at 2238, 1776, 1578 Hz for a partner at ~1311-1426 Hz (the chain was +1375 Hz: the floor).

    @Test fun nouveau_partenaire_loin_la_correction_est_entiere_d_un_coup() {
        // Chain +1375, chosen 1205, offset still -342 (tone 863, return 2238) from a column far away; one measure only, so the damping would apply.
        val l = listOf(m(0, 2_238, 863, 2_776))
        val amorti = corr(-342, 1_311, 1_205, l)                       // same partner drifting: 70 % of the way
        val entier = Ft8CalageFreq.correction(-342, 1_311, 1_205, l, 100_000L, 200, 2_800, null, nouvelleCible = true)
        assertEquals(200, Ft8CalageFreq.tonHz(1_205, entier, 200, 2_800))   // the lowest tone the band allows: the return lands at 1575
        assertTrue(amorti > entier)
        assertTrue(Math.abs(entier) <= Ft8CalageFreq.BORNE_HZ)
    }

    @Test fun la_colonne_sous_le_plancher_est_signalee_inatteignable() {
        assertEquals(-264, Ft8CalageFreq.inatteignable(1_311, 1_375, 200, 2_800))   // 264 Hz below the lowest tone: the VFO is off
        assertEquals(0, Ft8CalageFreq.inatteignable(2_049, 1_375, 200, 2_800))      // PD1B: fine
        assertEquals(0, Ft8CalageFreq.inatteignable(2_200, 1_375, 200, 2_800))      // EI3FW: fine
    }

    @Test fun pd1b_et_ei3fw_ne_changent_pas() {
        // Chain +1375, chosen 1205: PD1B at 2049 needs tone 674 (offset -531), EI3FW at 2200 needs 825 (-380); same result with or without the new rule.
        val l = listOf(m(0, 2_000, 625, 2_049), m(15_000, 2_030, 655, 2_049))
        for (cible in listOf(2_049, 2_200)) {
            val a = corr(-342, cible, 1_205, l)
            val b = Ft8CalageFreq.correction(-342, cible, 1_205, l, 100_000L, 200, 2_800, null, nouvelleCible = true)
            assertEquals(cible - 1_375 - 1_205, b); assertEquals(a, b)
        }
    }

    @Test fun un_saut_de_la_chaine_ecarte_les_mesures_d_avant() {
        // The VFO moved by hand between the 2nd and the 3rd: only what came back after says anything about the chain now.
        val l = listOf(m(0, 1_500, 500, 1_000), m(15_000, 1_505, 505, 1_000), m(30_000, 2_300, 520, 1_000), m(45_000, 2_310, 530, 1_000))
        assertEquals(listOf(30_000L, 45_000L), Ft8CalageFreq.recentes(l).map { it.tranche })
        assertEquals(l.take(2), Ft8CalageFreq.recentes(l.take(2)))
    }
}
