/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.Ft817Pair
import fr.f4ioz.satcombo.cat.PosteCat
import fr.f4ioz.satcombo.cat.PosteCatPaire
import fr.f4ioz.satcombo.cat.Ts2000Cote
import fr.f4ioz.satcombo.cat.Ts2000Sim
import fr.f4ioz.satcombo.data.SatPosition
import fr.f4ioz.satcombo.data.Transmitter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TS-2000 in SAT mode behind the loop (simulated rig): the uplink mode follows the transponder chosen, whatever the rig does. */
class StationCatTs2000ModeTest {

    private val modeB = Transmitter("Mode U/V (B) Lin SSB", "LSB", 432_125_000L, 432_175_000L, 145_925_000L, 145_975_000L,
        invert = true, alive = true, type = "Transponder")
    private val modeA = Transmitter("Mode V/A (A) Lin SSB", "USB", 145_850_000L, 145_950_000L, 29_400_000L, 29_500_000L,
        invert = false, alive = true, type = "Transponder")

    private class Monde(val poste: PosteCat, var t: Transmitter, var el: Double = 30.0, var pilote: Boolean = true) : MondeCat {
        override fun afcRxHz() = 0L
        override fun dopplerFin() = false
        override fun connecte() = true
        override fun poste() = poste
        override fun emetSeul() = false
        override fun aprsEnEmission() = false
        override fun satellite() = SatPosition(180.0, el, 1000.0, 0.0, 800.0, 0.0, 0.0, true)
        override fun catnum() = 7530
        override fun transpondeur() = t
        override fun sousHorizonAussi() = pilote
        override fun calibrationHz() = 0L
        override fun decalageTxHz() = 0L
        override fun poseDecalageTx(hz: Long) {}
        override fun decalageRxHz() = 0L
        override fun modeCw() = false
        override fun maintienDoppler() = false
        override fun dopplerRx() = true
        override fun moletteTxDecalage() = false
        override fun txSuitVite() = false
        override fun modelePoste() = "TS2000"
        override fun inversionForcee(): Boolean? = null
        override fun ctcssChoisi() = 0
        override fun ctcssAuto() = true
        override fun repos(): Long? = null
        override fun poseRepos(hz: Long) {}
        override fun posteRx(satHz: Long) = satHz
        override fun satDepuisPoste(posteHz: Long) = posteHz
        override fun posteTx(satHz: Long) = satHz
        override fun satDepuisPosteTx(posteHz: Long) = posteHz
    }

    private var t = 1_000_000L
    private val sim = Ts2000Sim()
    private val paire = Ft817Pair().also { it.configureTs2000(); it.rx.attach(sim); it.pacingMs = 0 }
    private val poste = PosteCatPaire(paire)

    @Test
    fun d_un_transpondeur_inverse_a_ao07_mode_a_la_montee_passe_en_usb_et_le_controle_revient_a_la_descente() = runBlocking {
        // On the author's rig: USB down, LSB up (the previous satellite).
        sim.mode = 2; sim.modeMontee = 1
        val m = Monde(poste, modeB, el = -56.0)
        val st = StationCat(m, horloge = { t })
        repeat(50) { st.tour(); t += 100 }
        // Below the horizon and driving: the mode of mode B (uplink LSB) is held.
        assertEquals(1, sim.modeMontee)
        m.t = modeA
        repeat(50) { st.tour(); t += 100 }
        assertEquals("the uplink in USB", 2, sim.modeMontee)
        assertEquals("the downlink in USB", 2, sim.mode)
        assertFalse("control given back to the downlink", sim.controleMontee)
        assertEquals(0, sim.tentativesEmission)
        assertTrue("no tone to cut in SSB", sim.ecritures.none { it == "TO0;" })
    }

    @Test
    fun le_poste_qui_rappelle_le_mode_de_la_bande_apres_le_changement_de_bande_est_corrige() = runBlocking {
        sim.mode = 2; sim.modeMontee = 1
        // Changing band, the rig recalls what the band held last: 2 m in LSB, 10 m in LSB too.
        sim.memoireParBande = mapOf("2m" to 1, "hf" to 1)
        val m = Monde(poste, modeA)
        val st = StationCat(m, horloge = { t })
        repeat(60) { st.tour(); t += 100 }
        assertEquals("the uplink in USB again after the band change", 2, sim.modeMontee)
        assertEquals("the downlink in USB again", 2, sim.mode)
        assertFalse(sim.controleMontee)
    }

    @Test
    fun un_mode_de_montee_non_pris_est_dit_en_clair() = runBlocking {
        val l = (paire.rx as Ts2000Cote).lien
        // Control cannot be read: the uplink side says why.
        sim.sat = false
        val ok = (paire.tx as Ts2000Cote).setMode("USB")
        assertFalse(ok)
        assertTrue(l.dernierRefus, l.dernierRefus.startsWith("mode de la montée non pris"))
        assertTrue(l.trace().isNotEmpty())
    }
}
