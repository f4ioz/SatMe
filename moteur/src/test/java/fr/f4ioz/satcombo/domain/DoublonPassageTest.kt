/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DoublonPassageTest {
    private val min = 60_000L
    private val aos = 10_000 * min
    private val los = aos + 12 * min
    private val maintenant = aos + 8 * min

    @Test fun meme_passage_deja_contacte() {
        val vus = listOf("F4XYZ" to aos + 3 * min)
        assertTrue(DoublonPassage.deja("F4XYZ", vus, maintenant, aos, los))
        assertEquals(aos + 3 * min, DoublonPassage.quand("F4XYZ", vus, DoublonPassage.depuis(maintenant, aos, los), maintenant))
    }

    @Test fun autre_passage_ne_compte_pas() {
        // Worked 20 minutes before the AOS (the previous pass, or earlier): it may be called again on this pass, even if inside 30 minutes.
        val vus = listOf("F4XYZ" to aos - 20 * min)
        assertFalse(DoublonPassage.deja("F4XYZ", vus, maintenant, aos, los))
        // A station not worked at all.
        assertFalse(DoublonPassage.deja("DL1ABC", listOf("F4XYZ" to aos + min), maintenant, aos, los))
    }

    @Test fun hors_passage_dans_la_fenetre() {
        // No pass (QO-100, terrestrial): 29 minutes ago still counts.
        val vus = listOf("F4XYZ" to maintenant - 29 * min)
        assertTrue(DoublonPassage.deja("F4XYZ", vus, maintenant, null, null))
        // The pass is over (LOS passed): same window.
        assertTrue(DoublonPassage.deja("F4XYZ", listOf("F4XYZ" to los + 2 * min), los + 5 * min, aos, los))
    }

    @Test fun hors_passage_hors_fenetre() {
        val vus = listOf("F4XYZ" to maintenant - 31 * min)
        assertFalse(DoublonPassage.deja("F4XYZ", vus, maintenant, null, null))
        // The pass not up yet: the window too.
        assertFalse(DoublonPassage.deja("F4XYZ", vus, maintenant, maintenant + 10 * min, maintenant + 20 * min))
    }

    @Test fun suffixe_p_ou_autre_c_est_la_meme_station() {
        val vus = listOf("F4XYZ/P" to aos + 2 * min)
        assertTrue("F4XYZ asked, F4XYZ/P worked", DoublonPassage.deja("F4XYZ", vus, maintenant, aos, los))
        assertTrue("F4XYZ/P asked, F4XYZ worked", DoublonPassage.deja("F4XYZ/P", listOf("F4XYZ" to aos + 2 * min), maintenant, aos, los))
        assertTrue("case and brackets", DoublonPassage.deja("<f4xyz>", vus, maintenant, aos, los))
        // The portable prefix form (DL/F4XYZ) is the same operator too: the longest part is the callsign.
        assertTrue(DoublonPassage.deja("F4XYZ", listOf("DL/F4XYZ" to aos + 2 * min), maintenant, aos, los))
        // Another callsign, even close, is another station.
        assertFalse(DoublonPassage.deja("F4XYY", vus, maintenant, aos, los))
    }

    @Test fun le_plus_recent_compte_et_les_horloges_folles_non() {
        val vus = listOf("F4XYZ" to aos + min, "F4XYZ" to aos + 6 * min)
        assertEquals(aos + 6 * min, DoublonPassage.quand("F4XYZ", vus, aos, maintenant))
        assertNull(DoublonPassage.quand("F4XYZ", listOf("F4XYZ" to maintenant + 10 * min), aos, maintenant))
        assertFalse(DoublonPassage.deja("", vus, maintenant, aos, los))
    }
}
