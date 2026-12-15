/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

import fr.f4ioz.satcombo.domain.MacrosCw
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChampsCwTest {
    @Test fun `un indicatif clique est pris, le reste non`() {
        assertEquals("EA4ABC", ChampsCw.indicatif("ea4abc"))
        assertEquals("F4IOZ/P", ChampsCw.indicatif("F4IOZ/P"))
        assertEquals("DL1ABC", ChampsCw.indicatif("DL1ABC?"))
        assertNull(ChampsCw.indicatif("5NN"))
        assertNull(ChampsCw.indicatif("JN18"))
        assertNull(ChampsCw.indicatif("CQ"))
        assertNull(ChampsCw.indicatif("TU"))
        assertNull(ChampsCw.indicatif(""))
    }

    @Test fun `le report vient du signal`() {
        assertEquals("599", ChampsCw.rst(null))
        assertEquals("519", ChampsCw.rst(-3.0))
        assertEquals("519", ChampsCw.rst(0.0))
        assertEquals("549", ChampsCw.rst(12.0))
        assertEquals("569", ChampsCw.rst(20.0))
        assertEquals("599", ChampsCw.rst(40.0))
        for (s in -10..60) assertTrue(Regex("5[1-9]9").matches(ChampsCw.rst(s.toDouble())))
    }

    @Test fun `une memoire de fin est reconnue`() {
        assertTrue(ChampsCw.estFin("EA4ABC DE F4IOZ TU 73 <SK>"))
        assertTrue(ChampsCw.estFin("EA4ABC QSL TU <SK>"))
        assertTrue(ChampsCw.estFin("EA4ABC TU"))
        assertTrue(ChampsCw.estFin("TU EE"))
        assertTrue(ChampsCw.estFin("GL 73"))
        // A thank-you inside the contact, and the other messages: no.
        assertFalse(ChampsCw.estFin("EA4ABC DE F4IOZ TU UR 599 599 <BK>"))
        assertFalse(ChampsCw.estFin("CQ CQ DE F4IOZ K"))
        assertFalse(ChampsCw.estFin("LOC JN18 JN18 <BK>"))
        assertFalse(ChampsCw.estFin(""))
        // The default memories: only « 73 » closes.
        assertEquals(listOf("73"), MacrosCw.PAR_DEFAUT.filter { ChampsCw.estFin(it.texte) }.map { it.nom })
    }

    @Test fun `le champ CALL vaut LUI`() {
        val (t, err) = MacrosCw.developpe("{CALL} DE {MOI} K", "F4IOZ", "ea4abc", "JN18")
        assertNull(err); assertEquals("EA4ABC DE F4IOZ K", t)
        assertEquals("indicatif du correspondant à saisir", MacrosCw.developpe("{CALL} K", "F4IOZ", "", "JN18").second)
        assertEquals("{CALL} TU", MacrosCw.nettoie("{call} tu"))
    }
}
