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

/** « Bilan du passage »: a button and a dialog in the FT4/FT8 tab, read with a GET; opened by itself once after the LOS, only when something was sent. */
class Ft8BilanPageTest {
    private val html = PagePc.HTML
    private val code = Ft8EmissionJs.CODE

    @Test fun le_bouton_et_la_fenetre() {
        assertTrue(html.contains("id=\"f8bil-ouvre\" onclick=\"f8bilOuvre()\""))
        assertTrue(html.contains("📋 Bilan du passage"))
        for (id in listOf("f8bil-dlg", "f8bil-corps", "f8bil-sous")) assertEquals(id, 1, Regex("id=\"$id\"").findAll(html).count())
        // In a dialog: the tab's own layout is unchanged (it still fits 1400×900).
        assertTrue(html.contains("<dialog class=\"f8bil\" id=\"f8bil-dlg\""))
    }

    @Test fun lecture_seule_et_une_fois_apres_le_los() {
        val f = code.substringAfter("async function f8bilOuvre(").substringBefore("\nfunction f8bilRend(")
        assertTrue(f.contains("fetch('api/ft8/bilan'"))
        assertFalse(f.contains("POST") || f.contains("f8txPost") || f.contains("f8txDemarre"))
        val tic = code.substringAfter("function f8bilLosTic(X) {").substringBefore("\n}")
        assertTrue(tic.contains("f8bilVu !== f8bilLos") && tic.contains("f8bilOuvre(f8bilLos, true)"))
        assertTrue(code.contains("if (seulSiEmis && !(j && j.ok !== false && j.emissions > 0)) return;"))
    }
}
