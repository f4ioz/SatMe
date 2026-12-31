/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** « SSTV QO-100 » on the page: in the SSTV tab and the cockpit, once each, and nothing that transmits. */
class SstvQo100JsTest {
    private val page = PagePc.HTML

    @Test fun `the button and the chain are in the SSTV tab and in the cockpit`() {
        val sstv = page.indexOf("id=\"v-sstv\""); val qo = page.indexOf("id=\"v-qo100\"")
        for (id in listOf("sq1-b-sstv", "sq1-etat-sstv", "sq1-chaine-sstv")) {
            assertEquals(id, 1, Regex("id=\"$id\"").findAll(page).count())
            assertTrue(id, page.indexOf("id=\"$id\"") in sstv until qo)
        }
        for (id in listOf("sq1-b-qo", "sq1-etat-qo", "sq1-chaine-qo", "sq1-garde", "sq1-defaut")) {
            assertEquals(id, 1, Regex("id=\"$id\"").findAll(page).count())
            assertTrue(id, page.indexOf("id=\"$id\"") > qo)
        }
        assertEquals(1, Regex("SSTV off QO-100: the gesture, the receiving chain").findAll(page).count())
    }

    @Test fun `the script only reads its state and asks for the reception`() {
        val s = SstvQo100Js.JS
        val appels = Regex("api/[a-z0-9/-]+").findAll(s).map { it.value }.toSet()
        // « QO-100 en parallèle »: its picture under way and its switch; « Aller écouter » a picture found. Receive only.
        assertEquals(setOf("api/sstv/qo100", "api/sstv/qo100/ecoute", "api/sstv/qo100/garde", "api/sstv/qo100/encours", "api/sstv/qo100/parallele",
            "api/sstv/large/aller"), appels)
        for (interdit in listOf("emission", "ptt", "PTT", "arme")) assertFalse(interdit, s.contains(interdit))
        // No Kotlin template in a script (PagePc's rule).
        assertFalse(s.contains("\${"))
    }

    @Test fun `the card of QO-100 in parallel is in the SSTV tab and in the cockpit, once each`() {
        val sstv = page.indexOf("id=\"v-sstv\""); val qo = page.indexOf("id=\"v-qo100\"")
        for (k in listOf("sstv", "qo")) for (id in listOf("sq2-$k", "sq2-img-$k", "sq2-pas-$k", "sq2-on-$k", "sq2-barre-$k", "sq2-etat-$k")) {
            assertEquals(id, 1, Regex("id=\"$id\"").findAll(page).count())
            val i = page.indexOf("id=\"$id\"")
            assertTrue(id, if (k == "sstv") i in sstv until qo else i > qo)
        }
        // Its setting in Réglages › SSTV.
        assertTrue(page.contains("id=\"so-parallele\"") && page.contains("Garder QO-100 en parallèle pendant les passages"))
    }

    @Test fun `a chain not set says why with a link to the setting`() {
        val s = SstvQo100Js.JS
        assertTrue(s.contains("q.reglage !== 'pret'") && s.contains("sq1Regler(event)"))
        assertTrue(s.contains("vue('sdr')") && s.contains("g('cv-carte')"))
        assertTrue(page.contains("id=\"cv-carte\"") && page.contains("id=\"v-sdr\""))
    }
}
