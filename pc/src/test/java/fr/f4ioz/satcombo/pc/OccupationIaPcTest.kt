/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What makes the SSTV AI reading wait: the Doppler loop alone, kept on for hours, does not. */
class OccupationIaPcTest {
    private val aos = 1_000_000_000_000L
    private val los = aos + 600_000L
    private fun oc(t: Long, pilotage: Boolean = true, emet: Boolean = false) = OccupationPc.calcule(
        OccupationPc.Entree(t, OccupationPc.Passage("ISS", 25544, aos, los), 3, nomSuivi = "ISS", pilotageDoppler = pilotage, emet = emet))

    @Test fun `le Doppler seul, longtemps apres le passage, ne retient pas l'IA`() {
        val r = oc(los + 3 * 3_600_000L)
        assertTrue(r.raison.startsWith("SatMe-PC pilote le poste"))
        assertEquals("", r.raisonPourIa)
    }

    @Test fun `pendant le passage l'IA attend`() {
        assertTrue(oc(aos + 60_000L).raisonPourIa.isNotEmpty())
    }

    @Test fun `une emission retient l'IA`() {
        assertTrue(oc(los + 3 * 3_600_000L, pilotage = false, emet = true).raisonPourIa.startsWith("SatMe-PC émet"))
    }
}
