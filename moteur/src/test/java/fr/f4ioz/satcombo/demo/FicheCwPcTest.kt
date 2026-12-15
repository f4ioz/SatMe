/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The CW tab's contact card: in the tab, floating, the Carnet's routes and map, two languages, never the focus. */
class FicheCwPcTest {
    private val page = PagePc.HTML
    private val js = FicheCwPc.JS

    @Test fun la_fiche_est_dans_l_onglet_cw_en_surimpression() {
        val cw = page.substringAfter("id=\"v-cw\"").substringBefore("id=\"v-images\"")
        assertTrue(cw.contains("id=\"cwf\"") && cw.contains("id=\"cwf-carte\""))
        assertTrue(FicheCwPc.CSS.contains(".cwf { position:absolute;") && FicheCwPc.CSS.contains(".cwp { position:relative; }"))
        assertTrue(page.contains("function cwfRend()") && page.contains("cwfSaisie(c); }"))
    }

    @Test fun elle_reprend_les_routes_et_la_carte_du_carnet() {
        assertTrue(js.contains("api/carnet/station?c=") && js.contains("api/carnet/propositions?c=") && js.contains("E.passageCarnet"))
        assertTrue(js.contains("dessineCarteStation2(") && js.contains("versLui(") && js.contains("carreLL("))
        // QRZ only when the QRZ card is wanted.
        val q = js.substringAfter("async function cwfCharge").substringBefore("function cwfLoc")
        assertTrue(q.indexOf("if (!CWF.h.fiche") in 1 until q.indexOf("api/qrz"))
        // A pause before asking, a plausible callsign only.
        assertTrue(js.contains("cwfCharge(tout), 400)") && js.contains("cwfPlausible(b)"))
    }

    @Test fun elle_ne_prend_jamais_le_clavier() {
        assertFalse(js.contains(".focus("))
        assertTrue(js.contains("addEventListener('mousedown', ev => ev.preventDefault())"))
        assertTrue(FicheCwPc.HTML.contains("tabindex=\"-1\""))
        assertFalse("aucune émission depuis la fiche", js.contains("cw/tx") || js.contains("cw2Geste") || js.contains("method: 'POST'"))
    }

    @Test fun les_textes_sont_en_francais_et_en_anglais() {
        val textes = ApparencePagePc.SOURCE.getJSONObject("textes")
        val cles = Regex("""cw2T\('([a-z0-9_]+)'""").findAll(js).map { "cw_" + it.groupValues[1] }.toSet()
        assertTrue(cles.size >= 15)
        cles.forEach { k ->
            assertTrue("texte absent : $k", textes.has(k))
            assertTrue("$k en", textes.getJSONObject(k).getString("en").isNotBlank())
        }
    }
}
