/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChoixVoixTest {
    private var t = 0L
    private val fr = ParoleTraduite.VOIX.filter { it.langue == "fr" }   // Siwis, Jessica (women), Gilles, Pierre (men)

    @Test fun `une voix grave pour un homme, aigue pour une femme`() {
        val c = ChoixVoix { t }
        assertEquals(true, c.choisit(fr, 110.0)!!.masculine)
        assertEquals(false, c.choisit(fr, 220.0)!!.masculine)
        assertNull(c.choisit(emptyList(), 110.0))
    }

    @Test fun `la meme station garde sa voix, celle qui repond en a une autre`() {
        val c = ChoixVoix { t }
        val a = c.choisit(fr, 115.0, "F4IOZ")!!
        t += 5_000
        // Another man answers: another man's voice.
        val b = c.choisit(fr, 135.0, "EA4ABC")!!
        assertEquals(true, b.masculine); assertNotEquals(a.id, b.id)
        t += 5_000
        // The first again (his pitch measured a little otherwise on a short phrase): his voice.
        assertEquals(a.id, c.choisit(fr, 122.0, "F4IOZ")!!.id)
        assertEquals(b.id, c.choisit(fr, 131.0, "EA4ABC")!!.id)
        // Without a callsign, by the pitch.
        assertEquals(b.id, c.choisit(fr, 134.0)!!.id)
    }

    @Test fun `oublie apres cinq minutes de silence`() {
        val c = ChoixVoix { t }
        val a = c.choisit(fr, 115.0, "F4IOZ")!!
        t += 5_000
        c.choisit(fr, 140.0, "EA4ABC")
        t += ChoixVoix.OUBLI_MS + 1
        // Both forgotten: the voice nearest his pitch again.
        assertEquals(true, c.choisit(fr, 140.0, "EA4ABC")!!.masculine)
        assertEquals(true, a.masculine)
    }
}
