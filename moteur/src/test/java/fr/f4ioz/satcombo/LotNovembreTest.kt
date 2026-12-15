/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.data.SatPass
import fr.f4ioz.satcombo.demo.ApiStation
import fr.f4ioz.satcombo.domain.Ft8Pliage
import fr.f4ioz.satcombo.domain.Ft8Qso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

/** The directed CQ's word, and the old elements' mark on a pass of the list. */
class LotNovembreTest {

    @Test fun `le mot du CQ entre dans Tx6 et le message se plie`() {
        val q = Ft8Qso("F4IOZ", "JN18FS")
        assertEquals("CQ F4IOZ JN18", q.genere(6))
        q.motCq = " pota "
        assertEquals("CQ POTA F4IOZ JN18", q.genere(6))
        assertNotNull(Ft8Pliage.plie(q.genere(6)))
        q.motCq = "DX"
        assertEquals("CQ DX F4IOZ JN18", q.genere(6))
    }

    @Test fun `un mot de CQ impossible est ecarte`() {
        val q = Ft8Qso("F4IOZ", "JN18")
        for (m in listOf("POTAS", "P0TA", "CQ DX", "")) { q.motCq = m; assertEquals(m, "CQ F4IOZ JN18", q.genere(6)) }
    }

    @Test fun `un indicatif compose garde un CQ nu`() {
        val q = Ft8Qso("F4IOZ/P", "JN18")
        q.motCq = "POTA"
        assertEquals("CQ F4IOZ/P", q.genere(6))
    }

    private val jour = 86_400_000L
    private fun passe(aos: Long) = SatPass("SO-50", 27607, aos, aos + 600_000, 40.0, 10.0, 200.0, sunlit = false, nightAtObserver = false)

    @Test fun `des elements recents ne marquent pas le passage`() {
        val o = ApiStation.passage(passe(10 * jour), epoqueMs = 10 * jour - 3 * jour)
        assertFalse(o.has("tle"))
    }

    @Test fun `des elements vieux marquent le passage avec leur age`() {
        val o = ApiStation.passage(passe(30 * jour), epoqueMs = 30 * jour - 9 * jour)
        assertEquals("ATTENTION", o.getString("tle")); assertEquals(9, o.getInt("tleJ"))
        assertEquals("VIEUX", ApiStation.passage(passe(30 * jour), epoqueMs = 30 * jour - 20 * jour).getString("tle"))
    }

    @Test fun `sans epoque connue le passage reste sans marque`() {
        assertFalse(ApiStation.passage(passe(30 * jour)).has("tle"))
    }
}
