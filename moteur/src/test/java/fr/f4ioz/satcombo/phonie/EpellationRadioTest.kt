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

class EpellationRadioTest {

    private val ctx = EpellationRadio.Contexte("F4IOZ", setOf("DM9EE", "EA5ABC", "RW3XYZ"))
    private fun c(t: String, l: String = "en", x: EpellationRadio.Contexte = ctx) = LangageOm.corrige(t, l, ctx = x)

    @Test fun `table de cas`() {
        val cas = listOf(
            // NATO complete, English figures
            "Fox trot four India Oscar Zulu" to "F4IOZ",
            "Foxtrot four India Oscar Zulu" to "F4IOZ",
            "my locator is Juliette November one five" to "my locator is JN15",
            "Juliett November one eight Foxtrot Sierra" to "JN18FS",
            "grid Juliet November one eight" to "grid JN18",
            "Sierra Papa five Alpha Bravo Charlie" to "SP5ABC",
            "Whisky Xray one Yankee Zulu Quebec" to "WX1YZQ",
            "Romeo Whiskey three Xray Yankee Zulu" to "RW3XYZ",
            "Kilo Lima Mike niner Tango Uniform Victor" to "KLM9TUV",
            // digits spoken with the engine's habits
            "Echo Alpha fife Alpha Bravo Charlie" to "EA5ABC",
            "Golf tree Hotel Papa Oscar" to "G3HPO",
            // noise between words, letters said one by one with pauses
            "Juliett, November, one, eight" to "JN18",
        )
        for ((de, vers) in cas) assertEquals(de, vers, c(de))
    }

    @Test fun `chiffres francais et alphabet francais`() {
        assertEquals("F4IOZ", c("Foxtrot quatre India Oscar Zoulou", "fr"))
        assertEquals("JN18", c("Juliette November un huit", "fr"))
        assertEquals("locator JN18FS", c("locator Juliett November un huit Foxtrot Sierra", "fr"))
        assertEquals("F5SIM", c("Foxtrot cinq Sierra India Mike", "fr"))
    }

    @Test fun `mots ordinaires non touches`() {
        for (t in listOf("I stayed at a hotel near the golf course", "le delta du Rhone", "echo of the past", "alpha and omega",
            "Il joue au golf avec Mike", "we go to the hotel tomorrow", "papa est parti", "victor hugo", "tango argentin et india pale ale")) {
            assertEquals(t, c(t, if (t.startsWith("Il") || t.startsWith("le") || t.startsWith("papa") || t.startsWith("victor") || t.startsWith("tango")) "fr" else "en"))
        }
    }

    @Test fun `mots colles par le moteur`() {
        assertEquals("DM9EE CQ SATILITE.", c("DELTA-MIKE9EchoEchoCQSATILITE."))
        assertEquals("F4IOZ", c("FoxtrotFourIndiaOscarZulu"))
        assertEquals("JN18FS", c("JulietNovemberOneEightFoxtrotSierra"))
        assertEquals("Mexico", c("Mexico"))
        assertEquals("hotelier", c("hotelier"))
    }

    @Test fun `un mot a une lettre pres a cote d un nom ou d un chiffre`() {
        assertEquals("DM9EE", c("Delsa Mike nine Echo Echo"))
        assertEquals("DM9EE", c("Delta Mike nine Echo Eco"))
        assertEquals("Delsa", c("Delsa"))
    }

    @Test fun `indicatifs composes et ponctuation`() {
        assertEquals("F4IOZ/P", c("Foxtrot Four India Oscar Zulu portable"))
        assertEquals("F4IOZ/P", c("Fox trot four India Oscar Zulu stroke Papa"))
        assertEquals("CQ CQ de F4IOZ/MM, over.", c("CQ CQ de Foxtrot Four India Oscar Zulu stroke Mike Mike, over."))
        assertEquals("de F4IOZ.", c("de FOXTROT FOUR INDIA OSCAR ZULU."))
        assertEquals("de F4IOZ", c("de f4ioz"))
    }

    @Test fun `indicatif entendu proche d un indicatif connu est propose avec un point d interrogation`() {
        assertEquals("DM9EED (DM9EE ?)", c("DM9EED"))
        assertEquals("CQ CQ DM9EED (DM9EE ?). CQ Satellite.", c("CQ CQ DM9EED. CQ Satellite."))
        // already known, or nothing close: left alone; never twice
        assertEquals("DM9EE", c("DM9EE"))
        assertEquals("F4IOY (F4IOZ ?)", c("F4IOY", x = EpellationRadio.Contexte("F4IOZ")))
        assertEquals("F4IOY", c("F4IOY", x = EpellationRadio.Contexte()))
        assertEquals("DM9EED (DM9EE ?)", c(c("DM9EED")))
        assertEquals("DL1XYZ", c("DL1XYZ"))
        assertEquals("DM9EED", c("DM9EED", x = EpellationRadio.Contexte("F4IOZ")))
    }

    @Test fun `reperes`() {
        val t = "CQ de DM9EE JN18FS, F4IOZ/P QO-100 RS-44 FT8"
        val r = EpellationRadio.reperes(t).map { t.substring(it.debut, it.fin) }
        assertEquals(listOf("DM9EE", "JN18FS", "F4IOZ/P"), r)
        assertTrue(EpellationRadio.reperes("rien a voir").isEmpty())
        assertEquals(listOf("DM9EE"), EpellationRadio.indicatifs("DM9EE et DM9EE"))
    }

    @Test fun `le prompt de Whisper recoit l alphabet quand on le demande`() {
        val sans = LangageOm.prompt("en", "F4IOZ")
        val avec = LangageOm.prompt("en", "F4IOZ", epellation = true, locator = "JN18FS")
        assertTrue(!sans.contains("Foxtrot, Golf"))
        assertTrue(avec.contains("Foxtrot, Golf") && avec.contains("Juliett November one eight Foxtrot Sierra"))
        assertTrue(avec.length <= LangageOm.MAX_PROMPT)
    }

    @Test fun `contact realiste ISS et RS-44`() {
        assertEquals("CQ CQ CQ, this is F4IOZ, F4IOZ, calling CQ on RS-44.",
            c("CQ CQ CQ, this is Foxtrot Four India Oscar Zulu, Fox trot four India Oscar Zulu, calling CQ on RS-44."))
        assertEquals("DM9EE de F4IOZ, you are 59, my locator is JN18FS, over.",
            c("Delta Mike nine Echo Echo de Foxtrot four India Oscar Zulu, you are five nine, my locator is Juliett November one eight Foxtrot Sierra, over."))
        assertEquals("F4IOZ de EA5ABC, merci pour le contact, 73.",
            c("F4IOZ de Echo Alpha cinq Alpha Bravo Charlie, merci pour le contact, soixante-treize.", "fr"))
        assertEquals("OR4ISS, this is RW3XYZ, locator KO85, thank you, 73.",
            c("OR4ISS, this is Romeo Whiskey three Xray Yankee Zulu, locator Kilo Oscar eight five, thank you, seventy-three."))
    }
}
