/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The break-in by CI-V (`16 47`, 00 off / 01 semi / 02 full — IC-9700 CI-V Reference Guide) and the mode of the leg that
 * transmits, against the simulated rigs: the exact frames, a rig that refuses, one that does not answer, a model whose manual
 * does not give it (never asked, never a value made up), and the SUB band reached in satellite mode with MAIN selected again.
 */
class BreakInCivTest {
    private val sim = Ic9700Sim()
    private val civ = CivController().apply { pacingMs = 0L; attach(sim) }

    private fun hex(f: ByteArray) = f.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
    private fun trames() = sim.received.map { hex(it) }

    @Test fun la_lecture_envoie_16_47_et_rend_la_valeur_du_poste() = runBlocking {
        for (v in 0..2) { sim.breakIn = v; assertEquals(v, civ.readBreakIn()) }
        assertEquals("FE FE A2 E0 16 47 FD", trames().first())
        assertTrue(trames().all { it == "FE FE A2 E0 16 47 FD" })
    }

    @Test fun l_ecriture_envoie_16_47_et_la_valeur() = runBlocking {
        assertTrue(civ.setBreakIn(1)); assertEquals(1, sim.breakIn)
        assertTrue(civ.setBreakIn(2)); assertEquals(2, sim.breakIn)
        assertTrue(civ.setBreakIn(0)); assertEquals(0, sim.breakIn)
        assertEquals(listOf("FE FE A2 E0 16 47 01 FD", "FE FE A2 E0 16 47 02 FD", "FE FE A2 E0 16 47 00 FD"), trames())
        // Nothing but the three values is ever written.
        assertFalse(civ.setBreakIn(3)); assertFalse(civ.setBreakIn(-1)); assertEquals(3, sim.received.size)
    }

    @Test fun un_poste_qui_refuse_ou_se_tait_ne_donne_jamais_une_valeur_inventee() = runBlocking {
        sim.breakInRefuse = true
        assertFalse(civ.setBreakIn(1)); assertEquals(0, sim.breakIn)
        sim.breakInMuet = true; sim.breakIn = 2
        assertNull(civ.readBreakIn())
        // A value out of the three documented is not a reading either.
        sim.breakInMuet = false; sim.breakIn = 7
        assertNull(civ.readBreakIn())
    }

    @Test fun l_ic_910h_n_est_ni_lu_ni_regle_son_manuel_ne_le_donne_pas() = runBlocking {
        val s910 = Ic9700Sim(radioAddr = 0x60, modele = ModeleIcom.IC910)
        val c = CivController().apply { pacingMs = 0L; modele = ModeleIcom.IC910; radioAddr = 0x60; attach(s910) }
        assertNull(c.readBreakIn()); assertFalse(c.setBreakIn(1))
        assertTrue("no frame at all", s910.received.isEmpty())
        assertTrue(ModeleIcom.IC9700.breakIn); assertTrue(ModeleIcom.IC9100.breakIn); assertFalse(ModeleIcom.IC910.breakIn)
    }

    @Test fun en_mode_satellite_la_voie_d_emission_est_sub_et_main_est_reselectionnee() = runBlocking {
        sim.satMode = true; sim.breakIn = 1
        civ.selectMainSub(true); civ.setMode(0x00); civ.selectMainSub(false)   // SUB in LSB, MAIN in USB
        sim.received.clear()
        val e = civ.readEtatCwTx()
        assertEquals(CivController.EtatCwTx(true, 0x00, 1), e)
        assertEquals(listOf("FE FE A2 E0 16 5A FD", "FE FE A2 E0 07 D1 FD", "FE FE A2 E0 04 FD", "FE FE A2 E0 16 47 FD", "FE FE A2 E0 07 D0 FD"), trames())
        assertFalse(sim.onSub)
        // The uplink alone goes to CW: MAIN keeps its mode.
        val (ok, relu) = civ.setModeTx(0x03)
        assertTrue(ok); assertEquals(0x03, relu); assertEquals(0x03, sim.subMode); assertEquals(0x01, sim.mainMode); assertFalse(sim.onSub)
        // The break-in written and read back on the same leg.
        assertEquals(true to 2, civ.setBreakInTx(2)); assertFalse(sim.onSub)
    }

    @Test fun hors_mode_satellite_la_bande_en_service_est_lue_sans_rien_selectionner() = runBlocking {
        val e = civ.readEtatCwTx()
        assertEquals(CivController.EtatCwTx(false, 0x01, 0), e)
        assertTrue(trames().toString(), trames().none { it.startsWith("FE FE A2 E0 07") })
    }

    @Test fun le_simulateur_ne_prend_un_message_cw_qu_en_cw_et_ne_l_emet_qu_avec_le_break_in() = runBlocking {
        assertFalse("USB: refused", civ.envoieMessageCw("CQ"))
        civ.setMode(0x03)
        assertTrue(civ.envoieMessageCw("CQ")); assertEquals(listOf("CQ"), sim.messagesCw)
        assertTrue("break-in off: the side tone only", sim.messagesCwEmis.isEmpty())
        civ.setBreakIn(1)
        assertTrue(civ.envoieMessageCw("TEST")); assertEquals(listOf("TEST"), sim.messagesCwEmis)
        assertTrue(civ.arreteMessageCw()); assertEquals(1, sim.arretsCw)
    }
}
