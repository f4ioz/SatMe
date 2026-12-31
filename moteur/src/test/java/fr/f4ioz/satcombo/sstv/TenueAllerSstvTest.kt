/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** After a move onto a picture: the decoder started on it once, the receiver held until it is over. */
class TenueAllerSstvTest {

    private var t = 1_000_000L
    private val robot = SstvMode.byName("Robot 72")!!

    @Test fun `started once after the new dial's sound comes, held a picture's length, then free`() {
        val x = TenueAllerSstv { t }
        assertFalse(x.tient(false))
        x.aller(robot, 40.0)
        assertNull(x.aPrendre(false))
        assertTrue(x.tient(false))
        t += TenueAllerSstv.DELAI_PRISE_MS
        assertEquals(TenueAllerSstv.Prise(robot, 40.0), x.aPrendre(false))
        assertNull(x.aPrendre(false))
        t += 60_000L
        assertTrue(x.tient(false))
        t += (robot.frameSeconds * 1000).toLong()
        assertFalse(x.tient(false))
        assertEquals(0L, x.resteS())
    }

    @Test fun `a picture begun on its own is not started again, and holds while it comes`() {
        val x = TenueAllerSstv { t }
        x.aller(robot)
        t += 500L
        assertNull(x.aPrendre(true))
        t += 5_000L
        assertNull(x.aPrendre(false))
        // Past the picture's length, still decoding: held; once over, free.
        t += 200_000L
        assertTrue(x.tient(true))
        assertFalse(x.tient(false))
    }

    @Test fun `too late for the same picture, nothing started, and the way back forgets`() {
        val x = TenueAllerSstv { t }
        x.aller(robot)
        t += 100_000L
        assertNull(x.aPrendre(false))
        x.aller(null)
        assertNull(x.aPrendre(false))
        assertTrue(x.tient(false))
        x.oublie()
        assertFalse(x.tient(false))
    }
}
