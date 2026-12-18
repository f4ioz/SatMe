/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.rotor.BornesControleur
import fr.f4ioz.satcombo.rotor.RotorDeroule
import fr.f4ioz.satcombo.rotor.RotorDriver
import fr.f4ioz.satcombo.rotor.RotorGardeButee
import fr.f4ioz.satcombo.rotor.RotorMath
import fr.f4ioz.satcombo.rotor.RotorPas
import fr.f4ioz.satcombo.rotor.RotorPos
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The azimuth end-stop guard, and the park that does not repeat. No hardware, no socket. */
class RotorButeeTest {

    private class Bouchon : RotorDriver {
        val envoyes = ArrayList<RotorPos>()
        override val isOpen = true
        override suspend fun moveTo(azDeg: Double, elDeg: Double): Boolean { envoyes += RotorPos(azDeg, elDeg); return true }
        override suspend fun readPosition(): RotorPos? = null
        override suspend fun stop() = true
        override fun close() {}
    }

    private fun garde(l: RotorMath.Limits, b: Bouchon, fromStop: Boolean = false) =
        RotorGardeButee(b) { BornesControleur.de(l, fromStop) }

    @Test
    fun rien_ne_part_au_dela_de_la_butee_360_nord() = runBlocking {
        val b = Bouchon(); val g = garde(RotorMath.Limits(azMaxDeg = 360.0, azStopDeg = 0.0), b)
        assertTrue(g.moveTo(0.0, 10.0)); assertTrue(g.moveTo(360.0, 10.0)); assertTrue(g.moveTo(359.7, 10.0))
        assertFalse(g.moveTo(-5.0, 10.0)); assertFalse(g.moveTo(365.0, 10.0)); assertFalse(g.moveTo(Double.NaN, 10.0))
        assertEquals(3, b.envoyes.size)
        assertEquals(3, g.refus)
        assertEquals(RotorPos(Double.NaN, 10.0).elDeg, g.dernierRefus!!.elDeg, 0.0)
    }

    @Test
    fun rotor_450_butee_nord_atteint_le_recouvrement_mais_pas_au_dela() = runBlocking {
        val b = Bouchon(); val g = garde(RotorMath.Limits(azMaxDeg = 450.0, azStopDeg = 0.0), b)
        assertTrue(g.moveTo(400.0, 0.0)); assertTrue(g.moveTo(450.0, 0.0))
        assertFalse(g.moveTo(455.0, 0.0)); assertFalse(g.moveTo(-1.0, 0.0))
    }

    @Test
    fun butee_sud_360_et_450() = runBlocking {
        val b = Bouchon()
        val g360 = garde(RotorMath.Limits(azMaxDeg = 360.0, azStopDeg = 180.0), b)
        assertTrue(g360.moveTo(180.0, 0.0)); assertTrue(g360.moveTo(540.0, 0.0))
        assertFalse(g360.moveTo(170.0, 0.0)); assertFalse(g360.moveTo(545.0, 0.0))
        val g450 = garde(RotorMath.Limits(azMaxDeg = 450.0, azStopDeg = 180.0), b)
        assertTrue(g450.moveTo(630.0, 0.0)); assertFalse(g450.moveTo(640.0, 0.0)); assertFalse(g450.moveTo(179.0, 0.0))
    }

    @Test
    fun butee_sud_comptee_depuis_la_butee_pour_le_controleur() = runBlocking {
        // The controller counts from its stop: its 0..360 is the true 180..540.
        val b = Bouchon(); val g = garde(RotorMath.Limits(azMaxDeg = 360.0, azStopDeg = 180.0), b, fromStop = true)
        assertTrue(g.moveTo(0.0, 0.0)); assertTrue(g.moveTo(360.0, 0.0))
        assertFalse(g.moveTo(400.0, 0.0)); assertFalse(g.moveTo(-3.0, 0.0))
    }

    @Test
    fun lecture_et_arret_passent_toujours() = runBlocking {
        val b = Bouchon(); val g = garde(RotorMath.Limits(azMaxDeg = 360.0), b)
        assertTrue(g.stop()); assertTrue(g.isOpen); assertNull(g.readPosition())
    }

    @Test
    fun un_rotor_360_a_la_butee_nord_tient_la_position_au_lieu_de_faire_le_tour() {
        val l = RotorMath.Limits(azMaxDeg = 360.0, azStopDeg = 0.0)
        // Mast at 2, satellite at 355 (5 degrees behind the stop): the aim stays at the stop.
        val a = RotorMath.follow(355.0, 10.0, RotorPos(2.0, 10.0), l)
        assertEquals(0.0, a.azDeg, 1e-9)
        assertEquals(5.0, a.errorDeg, 1e-9)
        // Mast at 358, satellite at 3: it goes to 363 -> clamped at 360, no lap back to 3.
        val b = RotorMath.follow(3.0, 10.0, RotorPos(358.0, 10.0), l)
        assertEquals(360.0, b.azDeg, 1e-9)
        // And the tracking command, never a step the long way round.
        val c = RotorPas.commande(RotorPos(a.azDeg, a.elDeg), RotorPos(2.0, 10.0), 0.0, 0.0, 2.0, l, 100_000L, 0L)
        assertTrue(c == null || c.azDeg in 0.0..360.0)
        if (c != null) assertTrue(kotlin.math.abs(c.azDeg - 2.0) <= 3.0)
    }

    @Test
    fun pas_de_tour_complet_pour_un_ecart_dans_la_zone_morte() {
        val l = RotorMath.Limits(azMaxDeg = 360.0, azStopDeg = 0.0)
        val v = RotorDeroule.vise(355.0, 10.0, RotorPos(2.0, 10.0), l, false, 10.0, 0L, emptyList(), false, 6.0) { null }
        assertEquals(RotorDeroule.Etat.SUIT, v.etat)
        assertEquals(0.0, v.aim.azDeg, 1e-9)
    }

    // ---- parking does not repeat --------------------------------------------

    private val l360 = RotorMath.Limits(azMaxDeg = 360.0, azStopDeg = 0.0)
    private val park = RotorPos(0.0, 0.0)

    @Test
    fun une_consigne_deja_atteinte_n_est_pas_renvoyee() {
        // Parked: mast reads 358 for a command of 0 (rounding near the north): inside the margin.
        assertNull(RotorPas.commande(park, RotorPos(358.5, 0.0), 0.0, 0.0, 4.0, l360, 1_000_000L, 0L,
            derniere = park))
        // Even with no memory of a previous command, a mast already there is left alone.
        assertNull(RotorPas.commande(RotorPos(3.0, 0.0), RotorPos(2.0, 0.0), 0.0, 0.0, 4.0, l360, 1_000_000L, 0L))
    }

    @Test
    fun un_mat_qui_ne_prend_pas_le_parking_n_est_relance_que_trois_fois() {
        val actuel = RotorPos(30.0, 0.0)   // stuck 30 degrees from the park, not moving
        var envois = 0
        var relances = 0
        var t = 1_000_000L
        var dernierEnvoi = 0L
        repeat(20) {
            t += 11_000L
            val c = RotorPas.commande(park, actuel, 0.0, 0.0, 4.0, l360, t, dernierEnvoi,
                derniere = park, matImmobileMs = 60_000L, relances = relances)
            if (c != null) { envois++; relances++; dernierEnvoi = t }
        }
        assertEquals(RotorPas.RELANCES_MAX, envois)
    }

    @Test
    fun la_perte_vraie_est_aussi_plafonnee() {
        val c = RotorPas.commande(park, RotorPos(200.0, 0.0), 0.0, 0.0, 4.0, l360, 10_000_000L, 0L,
            derniere = park, matImmobileMs = 0L, relances = 0)
        assertNotNull(c)
        assertNull(RotorPas.commande(park, RotorPos(200.0, 0.0), 0.0, 0.0, 4.0, l360, 10_000_000L, 0L,
            derniere = park, matImmobileMs = 0L, relances = RotorPas.RELANCES_MAX))
    }

    @Test
    fun le_nord_arrondi_de_l_autre_cote_de_la_butee_n_est_pas_un_mat_perdu() {
        // Command 0, reading 359.4 (or 0.6 on a 450 mast reading 360.6): the same place.
        for (lu in listOf(359.4, 358.0, 360.0)) assertNull(RotorPas.commande(park, RotorPos(lu, 0.0), 0.0, 0.0, 4.0,
            l360, 10_000_000L, 0L, derniere = park, matImmobileMs = 600_000L))
        assertEquals(2.0, RotorPas.ecartCompas(359.0, 1.0), 1e-9)
    }

    @Test
    fun une_nouvelle_consigne_repart_de_zero() {
        // A different command is not a repeat, whatever the counter says.
        val c = RotorPas.commande(RotorPos(90.0, 0.0), RotorPos(0.0, 0.0), 0.0, 0.0, 4.0, l360, 1_000_000L, 0L,
            derniere = park, relances = RotorPas.RELANCES_MAX)
        assertNotNull(c); assertEquals(90.0, c!!.azDeg, 1e-9)
    }
}
