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
import org.junit.Assert.assertTrue
import org.junit.Test

/** TS-2000 in SAT mode, AO-7 mode A: downlink 29 MHz on VFO A, uplink 2 m on VFO B. Simulated rig only. */
class Ts2000HfTest {

    @Test fun ao7_mode_a_descente_10_m_et_montee_2_m_ecrites_sur_fa_et_fb() = runBlocking {
        val sim = Ts2000Sim(sat = true)
        val p = Ft817Pair(); p.configureTs2000(); p.rx.attach(sim); p.pacingMs = 0
        p.setPair(29_449_875L, 145_900_621L)
        assertEquals(29_449_875L, sim.fa); assertEquals(145_900_621L, sim.fb)
        assertTrue(sim.sat)
        assertEquals(0, sim.refus); assertEquals(0, sim.tentativesEmission)
    }

    @Test fun un_poste_qui_ignore_fa_sans_dire_non_est_signale_en_clair() = runBlocking {
        val sim = Ts2000Sim(sat = true)
        val muet = object : SerialLink by sim {
            override fun write(bytes: ByteArray, timeoutMs: Int): Boolean =
                if (String(bytes).startsWith("FA0002")) true else sim.write(bytes, timeoutMs)
        }
        val l = Ts2000Lien().apply { attach(muet); pacingMs = 0 }
        assertFalse(Ts2000Cote(l, descente = true).setFrequency(29_449_875L))
        assertTrue(l.dernierRefus, l.dernierRefus.contains("FA00029449875;") && l.dernierRefus.contains("sans effet"))
        assertTrue(l.dernierRefusMs > 0)
    }

    @Test fun un_refus_du_poste_est_note_et_rend_faux() = runBlocking {
        val sim = Ts2000Sim(sat = true)
        val l = Ts2000Lien().apply { attach(sim); pacingMs = 0 }
        // FR is refused in SAT mode: the rig's "?;" lands on the status line's field.
        assertTrue(Ts2000.refuse(l.commande("FR0;")))
        assertEquals("FR0;", l.dernierRefus)
    }
}
