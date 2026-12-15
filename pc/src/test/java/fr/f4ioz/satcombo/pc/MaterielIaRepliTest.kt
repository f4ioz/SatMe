/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cw.skimmer.LecteurCw
import fr.f4ioz.satcombo.cw.skimmer.MaterielIa
import fr.f4ioz.satcombo.cw.skimmer.ModeleCw
import fr.f4ioz.satcombo.cw.skimmer.TraitsCw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The card that fails (at the start, or on the way) never loses a text: the processor reads on from the same window. */
class MaterielIaRepliTest {
    private class Faux(override val gpu: Boolean, val tombe: Boolean = false) : LecteurCw, AutoCloseable {
        override val nom = if (gpu) "carte d'essai" else "processeur d'essai"
        var appels = 0
        override fun probabilites(x: FloatArray, t: Int): FloatArray { appels++; if (tombe) error("mémoire vidéo épuisée"); return FloatArray(2) { if (gpu) 1f else 0f } }
        override fun probabilitesLot(xs: List<FloatArray>, t: Int): List<FloatArray> = xs.map { probabilites(it, t) }
        override fun close() {}
    }

    private fun modele() = ModeleCw.embarque() ?: error("poids du réseau absents")

    @Test fun carte_absente_au_demarrage_le_processeur_lit_et_la_raison_est_dite() {
        val m = MaterielIa(modele()) { throw IllegalStateException("pas de pilote") }
        m.choix = "auto"
        assertFalse(m.utiliseGpu)
        val e = m.etat()
        assertEquals("cpu", e.getString("utilise")); assertTrue(e.getString("dit"), e.getString("dit").contains("pas de pilote"))
    }

    @Test fun carte_qui_tombe_en_route_repli_sans_coupure() {
        val carte = Faux(true, tombe = true)
        val m = MaterielIa(modele()) { carte }
        m.choix = "gpu"
        assertTrue(m.utiliseGpu)
        // The failing call is answered by the processor at once (no exception, a result).
        val r = m.probabilites(FloatArray(TraitsCw.BINS * 64), 64)
        assertTrue(r.isNotEmpty())
        assertFalse(m.utiliseGpu)
        assertTrue(m.raisonGpu, m.raisonGpu.contains("a échoué"))
        assertEquals("cpu", m.etat().getString("utilise"))
    }

    @Test fun choix_cpu_n_essaie_jamais_la_carte() {
        var essais = 0
        val m = MaterielIa(modele()) { essais++; Faux(true) }
        m.choix = "cpu"
        m.actif(); m.actif()
        assertEquals(0, essais)
    }
}
