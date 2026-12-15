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
import org.junit.Assert.assertTrue
import org.junit.Test

class GlossaireRadioTest {

    @Test fun `les mots radio sont des marques que le traducteur laisse, puis reviennent`() {
        val p = GlossaireRadio.protege("Roger EB1AO, 59, mi QTH es IN52, 73 y QSL vía buró", "es")
        assertEquals(listOf("EB1AO", "59", "QTH", "IN52", "73", "QSL"), p.jetons)
        assertFalse(p.texte.contains("EB1AO")); assertFalse(p.texte.contains("73")); assertFalse(p.texte.contains("QSL"))
        assertTrue(p.texte.contains("XQ1") && p.texte.contains("XQ6"))
        // What a translator gives back (the marks moved, spaced by a pivot), made words again.
        val t = GlossaireRadio.restaure("Roger XQ1, XQ2, mon XQ3 est XQ 4, XQ5 et XQ6 via le bureau", p.jetons)
        assertEquals("Roger EB1AO, 59, mon QTH est IN52, 73 et QSL via le bureau", t)
    }

    @Test fun `une marque perdue par le traducteur est remise a la fin`() {
        val p = GlossaireRadio.protege("Dziękuję SP9ABC, raport 59", "pl")
        assertEquals("Merci, rapport 59, SP9ABC.", GlossaireRadio.restaure("Merci, rapport XQ2", p.jetons))
    }

    @Test fun `un indicatif epele est un seul mot garde`() {
        val p = GlossaireRadio.protege("Hier ist Delta Lima fünf Alfa Bravo Charlie, Rapport fünf neun", "de")
        assertTrue(p.jetons.toString(), "DL5ABC" in p.jetons)
        assertFalse(p.texte.contains("Alfa"))
    }

    @Test fun `le meme mot deux fois, une marque`() {
        val p = GlossaireRadio.protege("F4IOZ de EA4ABC, F4IOZ", "en")
        assertEquals(listOf("F4IOZ", "EA4ABC"), p.jetons)
        assertEquals("F4IOZ de EA4ABC, F4IOZ", GlossaireRadio.restaure(p.texte, p.jetons))
    }

    @Test fun `dit a la maniere radio dans la langue cible, 73 reste 73`() {
        assertEquals("Ici Foxtrot 4 India Oscar Zulu, 5 9, 73, Q S L.", GlossaireRadio.pourParole("Ici F4IOZ, 59, 73, QSL.", "fr"))
        assertEquals("Locator Juliett November 1 8, C Q SAT.", GlossaireRadio.pourParole("Locator JN18, CQSAT.", "fr"))
        assertEquals("Report 5 9 from Echo Alfa 4 Alfa Bravo Charlie barre Papa.", GlossaireRadio.pourParole("Report 5/9 from EA4ABC/P.", "fr"))
        // A number that is no report stays a number.
        assertEquals("Il fait 35 degrés, 73.", GlossaireRadio.pourParole("Il fait 35 degrés, 73.", "fr"))
        assertEquals("Foxtrot 4 India Oscar Zulu stroke Papa", GlossaireRadio.epelle("F4IOZ/P", "en"))
    }

    @Test fun `ponctuation et majuscules propres`() {
        assertEquals("Bonjour à tous. Ici F4IOZ, à vous.", GlossaireRadio.propre("bonjour à tous . ici F4IOZ ,à vous"))
        assertEquals("Il me manque la dernière lettre…", GlossaireRadio.propre("il me manque la dernière lettre..."))
        assertEquals("Merci! Et 73.", GlossaireRadio.propre("merci!! et 73,"))
        assertEquals("", GlossaireRadio.propre(" , . "))
    }

    @Test fun `phrases pour la voix`() {
        assertEquals(listOf("Bonjour.", "Ici F4IOZ, à vous."), GlossaireRadio.phrases("Bonjour. Ici F4IOZ, à vous."))
        val long = (1..30).joinToString(", ") { "mot$it" } + "."
        assertTrue(GlossaireRadio.phrases(long, 60).all { it.length <= 70 })
    }
}
