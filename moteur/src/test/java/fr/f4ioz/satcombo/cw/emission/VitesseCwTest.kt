/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VitesseCwTest {
    @Test fun `la vitesse mesuree est reprise, arrondie`() {
        assertEquals(22, VitesseCw.memeVitesse(22.4))
        assertEquals(23, VitesseCw.memeVitesse(22.6))
        assertEquals("même vitesse (18 WPM)", VitesseCw.libelle(18.0))
    }

    @Test fun `bornee par le reglage`() {
        assertEquals(RegleCw.WPM_MAX, VitesseCw.memeVitesse(62.0))
        assertEquals(RegleCw.WPM_MIN, VitesseCw.memeVitesse(4.2))
        assertEquals(40, VitesseCw.memeVitesse(45.0, 5, 40))
    }

    @Test fun `pas de mesure, pas de vitesse`() {
        assertNull(VitesseCw.memeVitesse(null))
        assertNull(VitesseCw.memeVitesse(0.0))
        assertNull(VitesseCw.memeVitesse(Double.NaN))
        assertNull(VitesseCw.memeVitesse(120.0))
        assertNull(VitesseCw.libelle(0.0))
    }
}
