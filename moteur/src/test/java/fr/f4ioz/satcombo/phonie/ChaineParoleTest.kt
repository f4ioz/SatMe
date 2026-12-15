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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * « Traduction parlée »'s chain with fake engines (nothing loaded): a recogniser, a translator, a voice and a speaker that
 * each take some time. The stages overlap, the first phrase is said before the last is written out, nothing is said twice at
 * once, the order is kept, and a phrase already in the listener's language is not translated.
 */
class ChaineParoleTest {

    private class Phrase(val n: Int, val langue: String, val texte: String)
    private val debut = System.nanoTime()
    private fun ms() = (System.nanoTime() - debut) / 1_000_000
    private val journal = Collections.synchronizedList(ArrayList<String>())
    private fun note(s: String) { journal += "${ms()} $s" }
    private fun quand(s: String): Long = synchronized(journal) { journal.first { it.endsWith(" $s") }.substringBefore(' ').toLong() }

    @Test fun `les etages se recouvrent, la premiere phrase est dite tot, une a la fois, dans l ordre`() {
        val traductions = AtomicInteger()
        val enLecture = AtomicInteger(); val maxEnsemble = AtomicInteger()
        val dites = Collections.synchronizedList(ArrayList<String>())
        val lecture = EtageParole<Pair<Phrase, FloatArray>, Unit>("lecture", 8, { (p, _) ->
            maxEnsemble.accumulateAndGet(enLecture.incrementAndGet()) { a, b -> maxOf(a, b) }
            note("joue ${p.n}"); Thread.sleep(120); dites += p.texte
            enLecture.decrementAndGet(); Unit })
        val synthese = EtageParole<Phrase, Pair<Phrase, FloatArray>>("synthese", 8, { p -> note("synth ${p.n}"); Thread.sleep(60); p to FloatArray(10) },
            { lecture.pousse(it) })
        val traduction = EtageParole<Phrase, Phrase>("traduction", 8, { p ->
            // Nothing to translate in the listener's language (here: French).
            if (CheminTraduction.memeLangue(p.langue, "fr")) p
            else { traductions.incrementAndGet(); note("trad ${p.n}"); Thread.sleep(40); Phrase(p.n, "fr", "fr:" + p.texte) }
        }, { synthese.pousse(it) })
        // The recogniser: one phrase every 100 ms (as the cutter closes them), 80 ms to write each.
        val phrases = listOf(Phrase(1, "pl", "dzień dobry"), Phrase(2, "fr", "bonjour"), Phrase(3, "pl", "tu SP9ABC"), Phrase(4, "pl", "do usłyszenia"))
        for (p in phrases) { Thread.sleep(20); note("stt ${p.n}"); Thread.sleep(80); traduction.pousse(p) }
        assertTrue(traduction.attendVide(5_000)); assertTrue(synthese.attendVide(5_000)); assertTrue(lecture.attendVide(5_000))
        listOf(traduction, synthese, lecture).forEach { it.arrete() }

        assertEquals(listOf("fr:dzień dobry", "bonjour", "fr:tu SP9ABC", "fr:do usłyszenia"), dites.toList())
        // The phrase in French went straight through: three translations for four phrases.
        assertEquals(3, traductions.get())
        // Never two voices at once.
        assertEquals(1, maxEnsemble.get())
        // The first phrase is said before the last one is even written out (the chain, not one over at a time)…
        assertTrue(journal.toString(), quand("joue 1") < quand("stt 4"))
        // …and the third is translated while the second is synthesised or said.
        assertTrue(journal.toString(), quand("trad 3") < quand("joue 2") + 120)
    }

    @Test fun `file pleine, la plus ancienne part, une perimee n est pas traitee, une panne n arrete pas l etage`() {
        val faits = Collections.synchronizedList(ArrayList<Int>())
        val porte = java.util.concurrent.CountDownLatch(1)
        val echecs = AtomicInteger()
        val e = EtageParole<Int, Int>("essai", 2, { x -> if (x == 1) porte.await(); if (x == 5) throw IllegalStateException("panne"); faits += x; x },
            perime = { it == 4 }, echec = { _, _ -> echecs.incrementAndGet() })
        e.pousse(1)
        while (!e.occupe) Thread.sleep(5)
        e.pousse(2); e.pousse(3); e.pousse(4)      // 2 goes: the queue holds 2
        assertEquals(1L, e.sautees)
        porte.countDown()
        assertTrue(e.attendVide(2_000))
        e.pousse(5); e.pousse(6)
        assertTrue(e.attendVide(2_000))
        e.arrete()
        assertEquals(listOf(1, 3, 6), faits.toList())
        assertEquals(1L, e.perimees)
        assertEquals(1, echecs.get())
    }
}
