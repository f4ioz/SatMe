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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TamponFrappeCwTest {
    @Test fun `ce qui est parti et ce qui reste`() {
        val t = TamponFrappeCw()
        assertEquals(8, t.tape("cq de f4"))
        assertEquals('C', t.prend()); assertEquals('Q', t.prend())
        assertEquals("CQ", t.partis); assertEquals(" DE F4", t.restants)
        assertFalse(t.fini)
        assertEquals("CQ", t.json().getString("partis"))
    }

    @Test fun `retour arriere seulement sur ce qui n est pas parti`() {
        val t = TamponFrappeCw()
        t.tape("AB")
        assertEquals('A', t.prend())
        assertTrue(t.retour()); assertEquals("", t.restants)
        assertFalse("A est parti", t.retour())
        assertEquals("A", t.partis)
        t.tape("C"); assertEquals('C', t.prend()); assertNull(t.prend())
        assertTrue(t.fini)
    }

    @Test fun `echap vide tout`() {
        val t = TamponFrappeCw()
        t.tape("TEST"); t.prend()
        t.vide()
        assertEquals("", t.partis); assertEquals("", t.restants); assertNull(t.prend())
    }

    @Test fun `seulement ce qui se manipule, pas deux espaces`() {
        val t = TamponFrappeCw()
        t.tape("  é a  b!?")
        assertEquals("A B?", t.restants)
    }

    @Test fun `plein, les plus anciens partis font de la place, jamais ce qui attend`() {
        val t = TamponFrappeCw(5)
        t.tape("ABCDE"); t.prend(); t.prend()
        assertEquals(2, t.tape("FGH"))
        assertEquals("", t.partis); assertEquals("CDEFG", t.restants)
        assertEquals(0, t.tape("I"))
    }

    @Test fun `le manipulateur prend lettre par lettre, la suivante reste corrigeable`() {
        val t = TamponFrappeCw()
        val m = fr.f4ioz.satcombo.sdr.ManipulateurCw(8000, 20, 700.0)
        m.alimentation = { t.prend() }
        t.tape("EE")
        val b = ShortArray(80)
        m(b)
        assertEquals("E", t.partis); assertEquals("E", t.restants)
        assertTrue(m.occupe)
        assertTrue(t.retour())
        repeat(100) { m(b) }
        assertEquals("E", t.partis); assertTrue(t.fini); assertFalse(m.occupe)
        // A space after a pause is still a word gap, then the next letter.
        t.tape(" T")
        m(b); assertEquals("E ", t.partis)
        repeat(30) { m(b) }
        assertEquals("E T", t.partis)
    }
}
