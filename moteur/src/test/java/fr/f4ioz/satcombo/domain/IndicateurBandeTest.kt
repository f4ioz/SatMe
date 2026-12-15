/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.PrereglageFt
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.domain.IndicateurBande.Zone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndicateurBandeTest {
    /** RS-44-like: 60 kHz wide, inverting, V up / U down. */
    private val lineaire = Transmitter("Linear transponder", "USB", 145_935_000L, 145_995_000L, 435_610_000L, 435_670_000L,
        invert = true, alive = true, type = "Transponder")
    private val balise = Transmitter("CW beacon", "CW", null, null, 435_605_000L, 435_605_000L, invert = false, alive = true, type = "Beacon")
    private val ft4 = Transmitter("FT4 · préréglage", "USB-D", 145_940_000L, null, 435_640_000L, null, invert = true, alive = true, type = PrereglageFt.TYPE)
    private val fm = Transmitter("FM", "FM", 145_850_000L, 145_850_000L, 436_795_000L, 436_795_000L, invert = false, alive = true, type = "Transceiver")
    private val tous = listOf(lineaire, balise, ft4, fm)

    private fun at(hz: Long) = IndicateurBande.calcule(lineaire, tous, hz)!!

    @Test fun le_milieu_de_la_bande_est_au_milieu_de_la_barre() {
        val e = at(435_640_000L)
        assertEquals(Zone.DANS_LA_BANDE, e.zone); assertEquals(0.5, e.position, 1e-9); assertEquals(0L, e.ecartCentreHz); assertEquals(0L, e.horsBandeHz)
        assertEquals(60_000L, e.largeurHz)
    }

    @Test fun les_bords_de_la_bande_tombent_a_la_limite_des_marges() {
        assertEquals(0.12, at(435_610_000L).position, 1e-9)
        assertEquals(0.88, at(435_670_000L).position, 1e-9)
    }

    @Test fun pres_du_bord_a_cinq_pour_cent_de_la_largeur() {
        assertEquals(Zone.PRES_DU_BORD, at(435_612_000L).zone)      // 2 kHz < 3 kHz
        assertEquals(Zone.PRES_DU_BORD, at(435_668_000L).zone)
        assertEquals(Zone.DANS_LA_BANDE, at(435_614_000L).zone)     // 4 kHz
    }

    @Test fun hors_bande_dit_de_combien_et_la_marque_reste_visible() {
        val bas = at(435_600_000L)
        assertEquals(Zone.HORS_BANDE, bas.zone); assertEquals(10_000L, bas.horsBandeHz)
        assertTrue(bas.position in 0.02..0.12)
        val haut = at(435_900_000L)
        assertEquals(Zone.HORS_BANDE, haut.zone); assertEquals(230_000L, haut.horsBandeHz); assertEquals(0.98, haut.position, 1e-9)
    }

    @Test fun la_montee_suit_et_l_inversion_la_retourne() {
        val bas = at(435_610_000L); assertTrue(bas.inverse); assertEquals(145_995_000L, bas.monteeHz)
        assertEquals(145_935_000L, at(435_670_000L).monteeHz)
        assertEquals(145_965_000L, at(435_640_000L).monteeHz)
        val droit = lineaire.copy(invert = false)
        assertEquals(145_935_000L, IndicateurBande.calcule(droit, listOf(droit), 435_610_000L)!!.monteeHz)
    }

    @Test fun les_points_ft4_et_les_balises_sont_traces_et_le_reste_non() {
        val e = at(435_640_000L)
        assertEquals(listOf("CW beacon", "FT4 · préréglage"), e.points.map { it.libelle })
        val b = e.points[0]; assertTrue(b.balise); assertNull(b.largeur); assertEquals(0.12 + 0.76 * (-5_000.0 / 60_000), b.position, 1e-9)
        val f = e.points[1]; assertFalse(f.balise); assertEquals(2_500.0 / 60_000 * 0.76, f.largeur!!, 1e-9)
        assertEquals(0.12 + 0.76 * (30_000.0 / 60_000), f.position, 1e-9)
    }

    @Test fun un_point_trop_loin_de_la_bande_n_est_pas_trace() {
        val loin = balise.copy(description = "loin", downlinkLowHz = 435_400_000L, downlinkHighHz = 435_400_000L)
        assertTrue(IndicateurBande.calcule(lineaire, listOf(lineaire, loin), 435_640_000L)!!.points.isEmpty())
    }

    @Test fun un_prereglage_prend_la_bande_du_transpondeur_qui_le_contient() {
        val e = IndicateurBande.calcule(ft4, tous, 435_640_000L)
        assertNotNull(e); assertEquals(435_610_000L, e!!.basHz); assertEquals(435_670_000L, e.hautHz)
    }

    @Test fun sans_bornes_ou_sans_frequence_pas_de_barre() {
        assertNull(IndicateurBande.calcule(fm, tous, 145_850_000L))
        assertNull(IndicateurBande.calcule(balise, tous, 435_605_000L))
        assertNull(IndicateurBande.calcule(null, tous, 435_640_000L))
        assertNull(IndicateurBande.calcule(lineaire, tous, null))
        assertNull(IndicateurBande.calcule(lineaire, tous, 0L))
        val sansBornes = lineaire.copy(downlinkHighHz = null)
        assertNull(IndicateurBande.calcule(sansBornes, listOf(sansBornes), 435_640_000L))
        val nulle = lineaire.copy(downlinkHighHz = lineaire.downlinkLowHz)
        assertNull(IndicateurBande.calcule(nulle, listOf(nulle), 435_610_000L))
        // A preset with no transponder known around it: no band either, nothing made up.
        assertNull(IndicateurBande.calcule(ft4, listOf(ft4, fm), 435_640_000L))
    }

    @Test fun la_montee_est_absente_quand_le_catalogue_n_en_dit_rien() {
        val seul = lineaire.copy(uplinkLowHz = null, uplinkHighHz = null)
        assertNull(IndicateurBande.calcule(seul, listOf(seul), 435_640_000L)!!.monteeHz)
    }
}
