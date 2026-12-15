/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.AlignementMontee.Decision
import fr.f4ioz.satcombo.domain.CalageCorrespondant.EchoMesure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalageCorrespondantTest {

    @Test fun `sans echo mesure, ma note sert de reference`() {
        // Non-inverting, USB: his note 200 Hz above mine → the uplink goes up 200 Hz.
        val c = CalageCorrespondant.calcule(900.0, null, 700.0, false, 1, 0L, 1500)
        assertEquals(Decision.PROPOSE, c.decision)
        assertEquals(200L, c.deltaHz); assertEquals(200L, c.nouveauTxHz)
        assertFalse(c.depuisEcho)
    }

    @Test fun `transpondeur inverseur, le sens s inverse`() {
        val c = CalageCorrespondant.calcule(900.0, null, 700.0, true, 1, 50L, 1500)
        assertEquals(-200L, c.deltaHz); assertEquals(-150L, c.nouveauTxHz)
    }

    @Test fun `reception en LSB, le son tourne`() {
        val c = CalageCorrespondant.calcule(900.0, null, 700.0, false, -1, 0L, 1500)
        assertEquals(-200L, c.deltaHz)
    }

    @Test fun `l echo mesure est suivi du changement de montee depuis`() {
        // Measured at 760 Hz with the shift at 0; the shift has since moved +40 Hz (non-inverting, USB): my echo is at 800 Hz now.
        val e = EchoMesure(760.0, 0L)
        assertEquals(800.0, CalageCorrespondant.echoMaintenant(e, 700.0, 40L, false, 1), 1e-9)
        assertEquals(720.0, CalageCorrespondant.echoMaintenant(e, 700.0, 40L, true, 1), 1e-9)
        val c = CalageCorrespondant.calcule(650.0, e, 700.0, false, 1, 40L, 1500)
        assertTrue(c.depuisEcho)
        assertEquals(800.0, c.echoHz, 1e-9)
        assertEquals(-150L, c.deltaHz); assertEquals(-110L, c.nouveauTxHz)
        // Applying it puts the echo right on his note.
        assertEquals(650.0, CalageCorrespondant.echoMaintenant(e, 700.0, c.nouveauTxHz, false, 1), 1e-9)
    }

    @Test fun `deja cale, plafond, inconnu`() {
        assertEquals(Decision.DEJA_ALIGNE, CalageCorrespondant.calcule(705.0, null, 700.0, false, 1, 0L, 1500).decision)
        val loin = CalageCorrespondant.calcule(2900.0, null, 700.0, false, 1, 0L, 1500)
        assertEquals(Decision.DEPASSE_PLAFOND, loin.decision); assertEquals(0L, loin.nouveauTxHz)
        assertEquals(Decision.INVALIDE, CalageCorrespondant.calcule(900.0, null, 700.0, null, 1, 0L, 1500).decision)
        assertEquals(Decision.INVALIDE, CalageCorrespondant.calcule(900.0, null, 700.0, false, null, 0L, 1500).decision)
        assertEquals(Decision.INVALIDE, CalageCorrespondant.calcule(Double.NaN, null, 700.0, false, 1, 0L, 1500).decision)
    }
}
