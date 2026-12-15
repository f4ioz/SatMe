/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.CivController
import fr.f4ioz.satcombo.cat.Ic9700Sim
import fr.f4ioz.satcombo.cat.ModeleIcom
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The frames the manual dial's gestures on MAIN and SUB rest on, against the simulated IC-9700: the exchange (07 B0) and the band register read (1A 01). */
class CadranPosteCivTest {

    @Test fun l_echange_main_sub_part_en_07_b0_et_echange_frequences_et_modes() = runBlocking {
        val sim = Ic9700Sim()
        val cat = CivController().also { it.attach(sim) }
        cat.selectMainSub(false); cat.setMode(0x05)
        assertEquals(435_000_000L, sim.mainHz); assertEquals(145_000_000L, sim.subHz)
        sim.puissanceMain = 40; sim.puissanceSub = 200
        val avant = sim.received.size
        assertTrue(cat.echangeMainSub())
        val f = sim.received.drop(avant).single()
        assertEquals(listOf(0x07, 0xB0), listOf(f[4].toInt() and 0xFF, f[5].toInt() and 0xFF))
        assertEquals(145_000_000L, sim.mainHz); assertEquals(435_000_000L, sim.subHz)
        assertEquals(0x01, sim.mainMode); assertEquals(0x05, sim.subMode)
        assertEquals(200, sim.puissanceMain); assertEquals(40, sim.puissanceSub)
        assertEquals(0, sim.refusals)
        // Refused by the rig: said, nothing moved.
        sim.echangeRefuse = true
        assertFalse(cat.echangeMainSub())
        assertEquals(145_000_000L, sim.mainHz)
        // Nothing here keyed the rig.
        assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun le_registre_de_bande_se_lit_et_dit_si_la_bande_existe() = runBlocking {
        val sim = Ic9700Sim()
        val cat = CivController().also { it.attach(sim) }
        sim.registres[3] = Triple(1_296_200_000L, 0x01, true)
        val r = cat.lisRegistreBande(3)!!
        assertEquals(1_296_200_000L, r.hz); assertEquals(0x01, r.mode); assertTrue(r.donnees)
        assertEquals(145_500_000L, cat.lisRegistreBande(1)!!.hz); assertEquals(0x05, cat.lisRegistreBande(1)!!.mode)
        assertFalse(cat.lisRegistreBande(2)!!.donnees)
        // Only reads went out: `1A 01 <band> <register>`, never more data.
        assertTrue(sim.received.all { it.size == 9 && (it[4].toInt() and 0xFF) == 0x1A && (it[5].toInt() and 0xFF) == 0x01 })
        // A rig without its 1200 MHz band refuses that register: not confirmed.
        sim.module23cm = false
        assertNull(cat.lisRegistreBande(3))
        assertNull(cat.lisRegistreBande(4))
        // The other Icoms are not asked.
        val vieux = Ic9700Sim(radioAddr = 0x7C, modele = ModeleIcom.IC9100)
        val cat2 = CivController().also { it.modele = ModeleIcom.IC9100; it.radioAddr = 0x7C; it.attach(vieux) }
        assertNull(cat2.lisRegistreBande(1)); assertFalse(cat2.echangeMainSub())
        assertTrue(vieux.received.isEmpty())
    }
}
