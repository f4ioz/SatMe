/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.LogEntry
import fr.f4ioz.satcombo.data.SkedAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PassagesRecommandesTest {

    private fun sked(call: String, vararg carres: String) = SkedAlert(call, 25544, "ISS", "FM", 0L, 600_000L, carres.toList(), null, null)
    private fun qso(call: String, carre: String) = LogEntry(timeMs = 1L, satName = "ISS", catnum = 25544, azimuthDeg = 0.0, elevationDeg = 0.0,
        callsign = call, theirLocator = carre)

    @Test fun `le carnet donne les carres et les pays acquis`() {
        val a = PassagesRecommandes.acquis(listOf(qso("F4ABC", "jn18du"), qso("DL1XYZ", "JO62"), qso("EA1ZZZ", ""), qso("", "zz99")))
        assertEquals(setOf("JN18", "JO62"), a.carres)
        assertEquals(3, a.pays.size)
    }

    @Test fun `un sked depuis un carre ou un pays absent du carnet recommande le passage`() {
        val a = PassagesRecommandes.acquis(listOf(qso("F4ABC", "JN18")))
        val r = PassagesRecommandes.raisons(listOf(sked("ea1abc", "IN53", "IN63"), sked("F5XYZ", "JN18")), a)
        assertEquals(3, r.size)
        assertEquals("locator nouveau IN53 (EA1ABC)", r[0])
        assertEquals("locator nouveau IN63 (EA1ABC)", r[1])
        assertTrue(r[2], r[2].startsWith("pays nouveau : ") && r[2].endsWith("(EA1ABC)"))
    }

    @Test fun `rien de nouveau, mes propres annonces, aucun sked - pas de marque`() {
        val a = PassagesRecommandes.acquis(listOf(qso("F4ABC", "JN18"), qso("EA1ABC", "IN53")))
        assertTrue(PassagesRecommandes.raisons(listOf(sked("F5XYZ", "JN18AA"), sked("EA3QQQ", "IN53")), a).isEmpty())
        assertTrue(PassagesRecommandes.raisons(listOf(sked("F4IOZ", "KP20")), a, moi = "f4ioz").isEmpty())
        assertTrue(PassagesRecommandes.raisons(emptyList(), a).isEmpty())
    }

    @Test fun `un meme carre annonce deux fois n'est dit qu'une fois`() {
        val a = PassagesRecommandes.Acquis(emptySet(), setOf(Dxcc.entite("F4ABC")!!.nom))
        assertEquals(listOf("locator nouveau JN05 (F1AAA)"), PassagesRecommandes.raisons(listOf(sked("F1AAA", "JN05"), sked("F1BBB", "JN05")), a))
    }
}
