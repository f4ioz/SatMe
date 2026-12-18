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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The keyer's timing, sample by sample at 1 kHz (one sample = one millisecond; at 20 WPM a dot is 60 samples): paddles iambic A
 * and B, weight, straight key, text, break-in, the dead man and the STOP. No sound card, no transmitter.
 */
class ManipulateurTest {
    private var t = 0L
    private fun manip(wpm: Int = 20) = Manipulateur(1_000, { t }).also { it.wpm = wpm }

    /** [n] samples of the raw key. */
    private fun Manipulateur.cles(n: Int): List<Boolean> = List(n) { echantillon(); cle }

    /** The key as runs (down?, length). */
    private fun runs(l: List<Boolean>): List<Pair<Boolean, Int>> {
        val r = ArrayList<Pair<Boolean, Int>>()
        for (b in l) if (r.isNotEmpty() && r.last().first == b) r[r.size - 1] = b to r.last().second + 1 else r += b to 1
        return r
    }

    private fun marques(l: List<Boolean>) = runs(l).filter { it.first }.map { it.second }

    @Test fun `un point tenu brievement fait un seul point`() {
        val m = manip()
        m.palettes(true, false)
        val a = m.cles(100)
        m.palettes(false, false)
        val l = a + m.cles(400)
        assertEquals(listOf(60), marques(l))
        assertEquals(true to 60, runs(l).first())
    }

    @Test fun `palettes serrees les points et les traits alternent`() {
        val m = manip()
        m.palettes(true, true)
        val r = runs(m.cles(480))
        assertEquals(listOf(true to 60, false to 60, true to 180, false to 60, true to 60), r.take(5))
    }

    @Test fun `iambique B ajoute l element oppose, A s arrete`() {
        for ((mode, attendu) in listOf(Manipulateur.Iambique.B to listOf(60, 180, 60), Manipulateur.Iambique.A to listOf(60, 180))) {
            val m = manip(); m.iambique = mode
            m.palettes(true, true)
            // Released both during the dah (120..300).
            val a = m.cles(150)
            m.palettes(false, false)
            assertEquals("$mode", attendu, marques(a + m.cles(600)))
        }
    }

    @Test fun `palettes inversees`() {
        val m = manip(); m.inverse = true
        m.palettes(true, false)
        assertEquals(180, marques(m.cles(200)).first())
    }

    @Test fun `le poids allonge le signe et raccourcit l espace`() {
        val m = manip(); m.poids = 60
        m.palettes(true, false)
        val r = runs(m.cles(260))
        // Delta = 10/50 of a dot (12 ms): 72 on, 48 off.
        assertEquals(listOf(true to 72, false to 48, true to 72), r.take(3))
        // Bounded as the tone's own weight.
        m.poids = 99; assertEquals(FormeCw.POIDS_MAX, m.poids)
    }

    @Test fun `la vitesse change la duree des elements`() {
        val m = manip(wpm = 30)
        m.palettes(false, true)
        assertEquals(120, marques(m.cles(300)).first())
        m.wpm = 999; assertEquals(Manipulateur.WPM_MAX, m.wpm)
    }

    @Test fun `le texte passe avant les palettes et se chronometre`() {
        val m = manip()
        m.envoie("EE")
        assertTrue(m.texteEnCours)
        m.palettes(false, true)
        val l = m.cles(700)
        m.palettes(false, false)
        // E, letter gap, E, then the dah held meanwhile.
        val r = runs(l)
        assertEquals(listOf(true to 60, false to 180, true to 60, false to 180, true to 180), r.take(5))
        assertFalse(m.texteEnCours)
    }

    @Test fun `la pioche tient la porteuse`() {
        val m = manip()
        m.droite(true)
        val a = m.cles(250)
        m.droite(false)
        val l = a + m.cles(50)
        assertEquals(listOf(250), marques(l))
    }

    @Test fun `le break-in tient l emetteur apres la derniere marque`() {
        val m = manip(); m.maintienMs = 100; m.retardMs = 8
        m.palettes(true, false)
        val l = m.cles(30)
        m.palettes(false, false)
        // The first edge waits for the relays.
        assertEquals(8, l.indexOfFirst { it })
        // The dot ends at 68: still needed 90 ms later, no longer after the hold and the envelope's fall.
        repeat(68 + 90 - 30) { m.echantillon() }
        assertTrue(m.actif)
        repeat(30) { m.echantillon() }
        assertFalse(m.actif)
        assertFalse(m.occupe)
    }

    @Test fun `homme mort palettes sans nouvelles relachees`() {
        val m = manip()
        m.palettes(false, true)
        m.cles(100)
        // The page goes on saying it is there: the dah stream goes on.
        t += 1_000; m.vivant()
        assertTrue(m.cles(1_000).count { it } > 500)
        assertTrue(m.tenu)
        // Then silence for longer than the dead man's time: released, the keying stops by itself.
        t += Manipulateur.CHIEN_MS + 1
        val l = m.cles(700)
        assertFalse(m.tenu)
        assertTrue(l.takeLast(300).none { it })
    }

    @Test fun `homme mort aussi pour la pioche`() {
        val m = manip()
        m.droite(true)
        m.cles(50)
        t += Manipulateur.CHIEN_MS + 1
        val l = m.cles(50)
        assertTrue(l.takeLast(30).none { it })
        assertFalse(m.tenu)
    }

    @Test fun `STOP coupe tout et l enveloppe retombe en douceur`() {
        val m = manip()
        m.envoie("PARIS PARIS")
        m.palettes(true, true)
        m.droite(true)
        val g = List(30) { m.echantillon() }
        assertTrue(g.last() > 0.99)
        m.stop()
        val apres = List(20) { m.echantillon() }
        assertFalse(m.cle); assertFalse(m.tenu); assertFalse(m.texteEnCours); assertEquals(0, m.enAttente)
        // Down along the ramp (5 ms), not at once, then nothing.
        assertTrue(apres.first() > 0.0 && apres.first() < 1.0)
        assertTrue(apres.zipWithNext().all { (a, b) -> b <= a })
        assertEquals(0.0, apres.last(), 0.0)
        assertTrue(m.cles(500).none { it })
    }

    @Test fun `la frappe au fil de l eau`() {
        val m = manip()
        val file = ArrayDeque(listOf('E', ' ', 'T'))
        m.alimentation = { file.removeFirstOrNull() }
        val r = runs(m.cles(800))
        // E, its letter gap (3) and the space's 4 more: a word gap of 7, then T.
        assertEquals(listOf(true to 60, false to 420, true to 180), r.take(3))
    }
}
