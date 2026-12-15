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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The language as a hint for callsigns: the prefix not heard, the language and the country that do not match. */
class IndicatifsLangueTest {

    private fun lis(t: String, l: String, connus: Set<String> = emptySet()) =
        AnalysePhonie.analyse(IndicatifsPhonie.prepare(t), l, connus).filter { it.genre == AnalysePhonie.Genre.INDICATIF }

    @Test fun `heard whole, nothing is added`() {
        val e = lis("ici foxtrot quatre alpha bravo charlie", "fr").single()
        assertEquals("F4ABC", e.valeur); assertEquals("", e.devine)
        assertEquals("F4ABC", lis("F4 ABC bonjour", "fr").single().valeur)
        assertEquals("", lis("F4 ABC bonjour", "fr").single().devine)
    }

    @Test fun `French speech, prefix not heard, F is added and said so`() {
        val e = lis("ici quatre alpha bravo charlie pour un contact", "fr").single()
        assertEquals("F4ABC", e.valeur); assertEquals("prefixe", e.devine)
        val w = lis("de 4ABC bonne journée", "fr").single()
        assertEquals("F4ABC", w.valeur); assertEquals("prefixe", w.devine)
    }

    @Test fun `German and Spanish take their own usual prefix, English guesses nothing`() {
        assertEquals("DL4ABC", lis("hier vier alpha bravo charlie", "de").single().valeur)
        assertEquals("EA4ABC", lis("aqui cuatro alpha bravo charlie", "es").single().valeur)
        assertTrue(lis("this is four alpha bravo charlie", "en").isEmpty())
        assertTrue(lis("this is four alpha bravo charlie", "").isEmpty())
    }

    @Test fun `a callsign the station knows wins over the language's usual prefix, in any language`() {
        assertEquals("ON4ABC", lis("ici quatre alpha bravo charlie", "fr", setOf("ON4ABC")).single().valeur)
        assertEquals("ON4ABC", lis("ici quatre alpha bravo charlie", "fr", setOf("ON4ABC")).single().devine.let { "ON4ABC" })
        val e = lis("this is four alpha bravo charlie", "en", setOf("W4ABC")).single()
        assertEquals("W4ABC", e.valeur); assertEquals("connu", e.devine)
    }

    @Test fun `a sentence with figures and letters is no callsign`() {
        assertTrue(lis("il est quatre heures et j'ai un a b", "fr").isEmpty())
        assertTrue(lis("cinq neuf merci", "fr").isEmpty())
        assertTrue(lis("quatre a", "fr").isEmpty())
    }

    @Test fun `a foxtrot badly written is put right before a figure`() {
        assertEquals("F4ABC", lis("ici foxtrote quatre alpha bravo charlie", "fr").single().valeur)
        assertEquals("F4ABC", lis("ici fox-trot quatre alpha bravo charlie", "fr").single().valeur)
    }

    @Test fun `language and country do not match - marked, English never`() {
        assertTrue("langue" in IndicatifsLangue.alertes("JA1ABC", "fr", false))
        assertFalse("langue" in IndicatifsLangue.alertes("F4IOZ", "fr", false))
        assertFalse("langue" in IndicatifsLangue.alertes("ON4ABC", "fr", false))
        assertFalse("langue" in IndicatifsLangue.alertes("HB9ABC", "fr", false))
        assertFalse("langue" in IndicatifsLangue.alertes("VE2ABC", "fr", false))
        assertFalse("langue" in IndicatifsLangue.alertes("TK5AB", "fr", false))
        assertFalse("langue" in IndicatifsLangue.alertes("FG4ABC", "fr", false))
        assertFalse("langue" in IndicatifsLangue.alertes("JA1ABC", "en", false))
        assertFalse("langue" in IndicatifsLangue.alertes("JA1ABC", "", false))
        assertFalse("langue" in IndicatifsLangue.alertes("JA1ABC", "fr", false, connu = true))
        assertTrue("langue" in IndicatifsLangue.alertes("F4IOZ", "de", false))
        assertTrue("devine" in IndicatifsLangue.alertes("F4ABC", "fr", true))
    }

    @Test fun `the judgement carries what to check, and the line shows it`() {
        val els = lis("ici quatre alpha bravo charlie", "fr")
        val j = IndicatifsPhonie.juge(els, "ici quatre alpha bravo charlie", langue = "fr").single()!!
        assertTrue("devine" in j.raisons)
        assertNotNull(IndicatifsPhonie.lectures(els, "ici quatre alpha bravo charlie", "", "fr").single().json().optJSONArray("r"))
        val ja = IndicatifsPhonie.juge(lis("ici juliett alpha un alpha bravo charlie", "fr"), "ici juliett alpha un alpha bravo charlie", langue = "fr").single()!!
        assertTrue("langue" in ja.raisons)
        assertNull(IndicatifsPhonie.lectures(lis("ici foxtrot quatre alpha bravo charlie", "fr"), "ici foxtrot quatre alpha bravo charlie", "", "fr").single().json().optJSONArray("r"))
    }

    @Test fun `a figure one off a better supported reading is flagged`() {
        val els = listOf(AnalysePhonie.Element(AnalysePhonie.Genre.INDICATIF, "F5IOZ", 0, 5), AnalysePhonie.Element(AnalysePhonie.Genre.INDICATIF, "F4IOZ", 7, 12), AnalysePhonie.Element(AnalysePhonie.Genre.INDICATIF, "F4IOZ", 14, 19))
        val j = IndicatifsPhonie.juge(els, "F5IOZ, F4IOZ, F4IOZ", langue = "fr")
        assertTrue("chiffre" in j[0]!!.raisons)
    }

    @Test fun `the language's flag`() {
        assertEquals("🇫🇷" to "France", IndicatifsLangue.drapeauLangue("fr"))
        assertNull(IndicatifsLangue.drapeauLangue("xx"))
    }
}
