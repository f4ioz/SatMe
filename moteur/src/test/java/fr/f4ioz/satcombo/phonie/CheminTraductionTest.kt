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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheminTraductionTest {
    private val paires = setOf("de_fr", "de_en", "en_fr", "pl_en", "nb_en", "fr_en")

    @Test fun `la paire directe d abord, sinon par l anglais`() {
        assertEquals(listOf("de_fr"), CheminTraduction.chemin("de", "fr", paires))
        assertEquals("direct", CheminTraduction.genre("de", "fr", paires))
        assertEquals(listOf("pl_en", "en_fr"), CheminTraduction.chemin("pl", "fr", paires))
        assertEquals("pivot", CheminTraduction.genre("pl", "fr", paires))
        assertEquals(listOf("en_fr"), CheminTraduction.chemin("en", "fr", paires))
        assertEquals(listOf("fr_en"), CheminTraduction.chemin("fr", "en", paires))
    }

    @Test fun `rien a traduire dans la meme langue, rien sans paire`() {
        assertEquals(emptyList<String>(), CheminTraduction.chemin("fr", "fr", paires))
        assertEquals("aucune", CheminTraduction.genre("fr", "fr", emptySet()))
        assertTrue(CheminTraduction.memeLangue("fr", "fr"))
        assertFalse(CheminTraduction.memeLangue("", "fr"))
        assertNull(CheminTraduction.chemin("es", "fr", paires))
        assertEquals("manque", CheminTraduction.genre("es", "fr", paires))
        assertNull(CheminTraduction.chemin("pl", "de", paires))
        assertNull(CheminTraduction.chemin("", "fr", paires))
    }

    @Test fun `les codes de Whisper que Argos nomme autrement`() {
        assertEquals(listOf("nb_en", "en_fr"), CheminTraduction.chemin("no", "fr", paires))
    }
}
