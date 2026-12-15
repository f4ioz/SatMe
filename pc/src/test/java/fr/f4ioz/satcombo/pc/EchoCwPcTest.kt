/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EchoCwPcTest {
    private fun envoi() = JSONObject().put("t", 1000L).put("duree", 2000L).put("texte", "CQ").put("wpm", 20).put("simule", false)

    @Test fun `sans satellite au dessus de l horizon, aucun echo n est cherche ni compte`() {
        var cherche = false
        val e = EchoCwPc({ cherche = true; null }, { envoi() }, { 700 }, passage = { EchoCwPc.Passage("RS-44", 44909, 0L, 0L) },
            horloge = { 20_000L }, satelliteAuDessus = { false })
        e.tic(); e.tic()
        assertFalse(cherche)
        assertTrue(e.sansSatellite)
        val j = e.json()
        assertEquals("pas de satellite : l'écho n'est pas cherché", j.getString("texte"))
        assertTrue(j.getBoolean("sansSatellite"))
        assertFalse(j.has("recu"))
        assertTrue(e.sessions().isEmpty())
    }

    @Test fun `avec un satellite, le message est cherche et compte`() {
        var cherche = false
        val e = EchoCwPc({ cherche = true; null }, { envoi() }, { 700 }, passage = { EchoCwPc.Passage("RS-44", 44909, 1L, 2L) },
            horloge = { 20_000L }, satelliteAuDessus = { true })
        e.tic()
        assertTrue(cherche)
        assertFalse(e.sansSatellite)
        assertEquals(1, e.sessions().single().emissions.size)
    }
}
