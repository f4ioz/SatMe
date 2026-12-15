/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** « Carte son muette » and the sound card taken again: the decisions alone, with a clock in hand. */
class AlerteSonEtRepriseTest {

    // ---- mute card

    @Test
    fun une_carte_sous_moins_60_dbfs_pendant_10_s_declenche_l_alerte() {
        val a = AlerteSonMuet()
        a.demarre(0L)
        var t = 0L
        // A peak of 20 (about −64 dBFS), a block every 40 ms.
        while (t < 9_900L) { t += 40; a.bloc(20, t) }
        assertFalse("not yet 10 s", a.muet(t))
        while (t < 10_100L) { t += 40; a.bloc(20, t) }
        assertTrue(a.muet(t))
        assertTrue(a.silenceMs(t) >= 10_000L)
    }

    @Test
    fun le_souffle_d_un_recepteur_ou_un_signal_fait_disparaitre_l_alerte_aussitot() {
        val a = AlerteSonMuet()
        a.demarre(0L)
        var t = 0L
        while (t < 12_000L) { t += 40; a.bloc(5, t) }
        assertTrue(a.muet(t))
        // −40 dBFS (a receiver's hiss is far above): the alert is gone at the next block.
        t += 40; a.bloc(330, t)
        assertFalse(a.muet(t))
    }

    @Test
    fun un_souffle_de_recepteur_ne_declenche_jamais() {
        val a = AlerteSonMuet()
        a.demarre(0L)
        var t = 0L
        while (t < 60_000L) { t += 40; a.bloc(900, t) }   // about −31 dBFS
        assertFalse(a.muet(t))
    }

    @Test
    fun une_carte_qui_n_envoie_plus_rien_n_est_pas_une_carte_muette() {
        val a = AlerteSonMuet()
        a.demarre(0L)
        var t = 0L
        while (t < 12_000L) { t += 40; a.bloc(0, t) }
        assertTrue(a.muet(t))
        // No block for 5 s: it is the dropped card's case (RepriseCarte), not this alert.
        assertFalse(a.muet(t + 5_000L))
    }

    @Test
    fun arretee_l_alerte_se_tait() {
        val a = AlerteSonMuet(); a.demarre(0L)
        var t = 0L
        while (t < 12_000L) { t += 40; a.bloc(0, t) }
        a.arrete()
        assertFalse(a.muet(t))
    }

    // ---- dropped card

    @Test
    fun la_carte_qui_decroche_est_rouverte_tout_de_suite_puis_de_plus_en_plus_espace() {
        val r = RepriseCarte()
        var t = 100_000L
        // Alive: blocks keep coming.
        assertEquals(RepriseCarte.Geste.RIEN, r.decide(t, true, true, t - 40, 90_000L))
        // The capture thread died: a first try at once.
        t += 1_000L
        assertEquals(RepriseCarte.Geste.ROUVRE, r.decide(t, true, false, 100_960L, 90_000L))
        assertTrue(r.decrochee)
        assertFalse(r.resultat(t, false))
        // Waits 2 s, 5 s, 10 s, 30 s, then 30 s again.
        val attentes = ArrayList<Long>()
        repeat(5) {
            val debut = t
            while (r.decide(t, true, false, 100_960L, 90_000L) != RepriseCarte.Geste.ROUVRE) t += 100
            attentes += t - debut
            r.resultat(t, false)
        }
        assertEquals(listOf(2_000L, 5_000L, 10_000L, 30_000L, 30_000L), attentes)
    }

    @Test
    fun une_ligne_figee_compte_comme_decrochee() {
        val r = RepriseCarte()
        val t = 50_000L
        // The capture 'runs' but gave no block for 6 s.
        assertEquals(RepriseCarte.Geste.ROUVRE, r.decide(t, true, true, 43_000L, 40_000L))
    }

    @Test
    fun le_retour_de_la_carte_remet_tout_a_zero_et_compte() {
        val r = RepriseCarte()
        var t = 0L
        r.decide(1_000L, true, false, 0L, 0L)
        r.resultat(1_000L, false)
        t = 3_000L
        assertEquals(RepriseCarte.Geste.ROUVRE, r.decide(t, true, false, 0L, 0L))
        assertTrue(r.resultat(t, true))
        assertFalse(r.decrochee)
        assertEquals(1, r.reprises); assertEquals(2, r.reprisEssais); assertEquals(2_000L, r.reprisApresMs)
        assertEquals(RepriseCarte.Geste.RIEN, r.decide(t + 100, true, true, t + 50, t))
    }

    @Test
    fun une_carte_arretee_a_la_main_n_est_pas_reprise() {
        val r = RepriseCarte()
        assertEquals(RepriseCarte.Geste.RIEN, r.decide(1_000_000L, false, false, 0L, 0L))
        assertFalse(r.decrochee)
    }

    @Test
    fun la_meme_carte_est_retrouvee_par_son_identite_malgre_un_autre_numero() {
        val noms = listOf("PCH [plughw:0,0]", "USB Audio CODEC [plughw:3,0]", "C-Media USB Headphone Set [plughw:4,0]")
        assertEquals("USB Audio CODEC [plughw:3,0]", RepriseCarte.retrouve("USB Audio CODEC [plughw:2,0]", noms))
        assertEquals("exact name first", "PCH [plughw:0,0]", RepriseCarte.retrouve("PCH [plughw:0,0]", noms))
        assertNull("another card is never taken", RepriseCarte.retrouve("Autre carte [plughw:2,0]", noms))
        // Two identical cards: told apart only by the exact name, never guessed.
        assertNull(RepriseCarte.retrouve("USB Audio CODEC [plughw:2,0]", listOf("USB Audio CODEC [plughw:3,0]", "USB Audio CODEC [plughw:4,0]")))
    }
}
