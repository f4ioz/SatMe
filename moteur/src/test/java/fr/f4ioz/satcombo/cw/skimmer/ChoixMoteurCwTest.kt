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
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which CW reader runs, with a simulated machine (with or without a graphics card, with or without the network). */
class ChoixMoteurCwTest {
    private val avecCarte = ChoixMoteurCw.Materiel(true, "NVIDIA GeForce RTX 3060", "", true, 12)
    private val sansCarte = ChoixMoteurCw.Materiel(false, "", "pas de pilote CUDA", true, 12)
    private val petit = ChoixMoteurCw.Materiel(false, "", "", true, 2)
    private val sansReseau = ChoixMoteurCw.Materiel(false, "", "", false, 12)

    @Test fun auto_prend_la_carte_quand_elle_est_la() {
        val c = ChoixMoteurCw.decide("auto", avecCarte)
        assertEquals("gpu", c.moteur); assertTrue(c.neurones); assertTrue(c.skimmer); assertFalse(c.repli)
        assertTrue(c.dit, c.dit.contains("RTX 3060")); assertEquals(12, c.traces)
    }

    @Test fun auto_sans_carte_prend_le_processeur() {
        val c = ChoixMoteurCw.decide("auto", sansCarte)
        assertEquals("cpu", c.moteur); assertEquals("cpu", c.materiel); assertTrue(c.neurones); assertEquals(3, c.traces)
    }

    @Test fun auto_sur_un_petit_processeur_ou_sans_reseau_retombe_sur_le_classique() {
        assertEquals("classique", ChoixMoteurCw.decide("auto", petit).moteur)
        assertFalse(ChoixMoteurCw.decide("auto", petit).neurones)
        assertEquals("classique", ChoixMoteurCw.decide("auto", sansReseau).moteur)
    }

    @Test fun gpu_demande_sans_carte_se_replie_en_le_disant() {
        val c = ChoixMoteurCw.decide("gpu", sansCarte)
        assertEquals("cpu", c.moteur); assertTrue(c.repli); assertTrue(c.dit, c.dit.contains("pas de pilote CUDA"))
        val d = ChoixMoteurCw.decide("gpu", ChoixMoteurCw.Materiel(false, "", "", false, 12))
        assertEquals("classique", d.moteur); assertTrue(d.repli)
    }

    @Test fun cpu_classique_et_aucune() {
        assertEquals("cpu", ChoixMoteurCw.decide("cpu", avecCarte).moteur)
        val k = ChoixMoteurCw.decide("classique", avecCarte)
        assertEquals("classique", k.moteur); assertFalse(k.neurones); assertTrue(k.skimmer)
        val a = ChoixMoteurCw.decide("aucune", avecCarte)
        assertEquals("aucune", a.moteur); assertFalse(a.skimmer); assertFalse(a.neurones)
    }

    @Test fun reglage_inconnu_vaut_auto_et_l_ancien_coupe_vaut_classique() {
        assertEquals("auto", ChoixMoteurCw.valide("n'importe quoi")); assertEquals("auto", ChoixMoteurCw.valide(null))
        assertEquals("classique", ChoixMoteurCw.valide("coupe"))
    }

    @Test fun le_nombre_de_traces_suit_la_puissance() {
        assertTrue(ChoixMoteurCw.traces("gpu", 4) > ChoixMoteurCw.traces("cpu", 32))
        assertEquals(1, ChoixMoteurCw.traces("cpu", 4)); assertEquals(ReglagesSkimmer.NEURONES_MAX, ChoixMoteurCw.traces("cpu", 128)); assertEquals(0, ChoixMoteurCw.traces("classique", 12))
    }
}
