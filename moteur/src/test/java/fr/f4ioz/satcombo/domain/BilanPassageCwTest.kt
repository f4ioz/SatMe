/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.BilanPassageCw.Emission
import fr.f4ioz.satcombo.domain.BilanPassageCw.Station
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BilanPassageCwTest {
    private fun e(t: Long, recu: Boolean?, db: Double? = null, dec: Double? = null, sim: Boolean = false) = Emission(t, "CQ DE F4IOZ K", sim, recu, db, dec)
    private fun b(l: List<Emission>, st: List<Station> = emptyList(), q: List<String> = emptyList()) = BilanPassageCw.bilan("RS-44", 0L, 600_000L, l, st, q)

    @Test fun `tout revient bien`() {
        val r = b(listOf(e(1, true, 20.0, 12.0), e(2, true, 18.0, -8.0)), listOf(Station("EA4ABC", 12, 20), Station("DL1ABC", 20, 22)), listOf("EA4ABC", "EA4ABC"))
        assertEquals(2, r.emissions); assertEquals(2, r.echos); assertEquals(19, r.dbMoyen)
        assertEquals(listOf("Rien d'anormal : tes messages reviennent bien."), r.causes)
        assertEquals("DL1ABC", r.stations.first().indicatif)
        assertEquals(listOf("EA4ABC"), r.qsos)
        assertTrue(BilanPassageCw.json(r).getJSONArray("causes").getJSONObject(0).getBoolean("ok"))
    }

    @Test fun `pas d echo`() {
        val r = b(listOf(e(1, false), e(2, false), e(3, false)))
        assertEquals(listOf("Pas d'écho : montée, niveau ou pointage."), r.causes)
    }

    @Test fun `echo faible et decale`() {
        val r = b(listOf(e(1, true, 7.0, 180.0), e(2, true, 8.0, 150.0)))
        assertTrue(r.causes.contains("Écho faible : puissance ou pointage."))
        assertTrue(r.causes.any { it.startsWith("Écho décalé de plus de 100 Hz") })
        assertEquals(2, r.echosFaibles); assertEquals(2, r.echosDecales)
    }

    @Test fun `echo irregulier`() {
        val r = b(listOf(e(1, true, 20.0, 0.0), e(2, false), e(3, false)))
        assertEquals("Écho irrégulier (1 sur 3) : niveau, pointage ou Doppler de la montée.", r.causes.first())
    }

    @Test fun `simulation, rien envoye, rien mesure`() {
        assertEquals("Seulement des messages simulés : rien n'est parti au poste.", b(listOf(e(1, null, sim = true))).causes.first())
        assertEquals("Aucun message CW envoyé ce passage.", b(emptyList()).causes.first())
        assertEquals("Écho non mesuré : pas de son de la descente pendant tes messages.", b(listOf(e(1, null))).causes.first())
        assertEquals(1, b(listOf(e(1, null, sim = true), e(2, true, 15.0, 0.0))).simulees)
    }
}
