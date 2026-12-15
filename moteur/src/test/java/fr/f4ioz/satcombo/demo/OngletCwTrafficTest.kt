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

/** The CW tab's traffic helpers: nothing among them keys; each one that changes something is a click with the gesture marker. */
class OngletCwTrafficTest {
    private val js = OngletCwPc.JS
    private val html = OngletCwPc.HTML

    private fun fonction(nom: String): String = js.substringAfter("function $nom(").substringBefore("\n}")

    @Test fun `l echo de soi se lit, rien de plus`() {
        assertTrue(js.contains("cw2Get('api/cw/echo')"))
        assertFalse(fonction("cw2RendEcho").contains("fetch") || fonction("cw2RendEcho").contains("cw2Geste"))
        assertTrue(html.contains("id=\"cw2-echo\""))
    }

    @Test fun `se caler regle une frequence et n emet rien`() {
        val f = fonction("cw2Cale")
        assertTrue(f.contains("cw2Geste('api/alignement?cale='"))
        assertFalse(f.contains("cw/tx/envoie") || f.contains("tune"))
        // The waterfall's click calls it only after « Se caler au clic », once (the mode drops at the first use).
        val ecoute = js.substringAfter("document.addEventListener('ca-clic'").substringBefore("});")
        assertTrue(ecoute.contains("if (!CW2.caleClic"))
        assertTrue(f.contains("CW2.caleClic = false"))
        assertTrue(html.contains("id=\"cw2-cale-annule\"") && html.contains("cw2AlAction('annule')"))
        // Still exactly two places that send.
        assertEquals(2, Regex(Regex.escape("api/cw/tx/envoie")).findAll(js).count())
        assertTrue(ChuteAudioJs.CODE.contains("new CustomEvent('ca-clic'") || ChuteAudioJs.PAGE.contains("new CustomEvent('ca-clic'"))
    }

    @Test fun `meme vitesse est un reglage`() {
        val f = js.substringAfter("async function cw2MemeVitesse()").substringBefore("\n")
        assertTrue(f.contains("cw2Regle('wpmComme='"))
        assertFalse(f.contains("envoie"))
        assertTrue(html.contains("id=\"cw2-meme-v\""))
    }

    @Test fun `champs depuis le decodage, le carnet seulement sur un clic`() {
        val appel = fonction("cw2Appel")
        assertTrue(appel.contains("cw2Geste('api/cw/tx/reglage?appel='"))
        assertFalse(appel.contains("envoie") || appel.contains("cw2Note"))
        // The contact is offered, and only the button notes it.
        assertFalse(fonction("cw2FinRend").contains("cw2Note") || fonction("cw2FinRend").contains("carnet/ajoute"))
        assertTrue(fonction("cw2FinNote").contains("return cw2Note()"))
        assertTrue(html.contains("onclick=\"cw2FinNote()\""))
        val carnet = CarnetCwJs.CODE
        assertTrue(CarnetCwJs.HTML.contains("onclick=\"cwcFinNote()\""))
        val rend = carnet.substringAfter("// After a closing memory").substringBefore("// The contact noted when")
        assertFalse(rend.contains("cwcNote") || rend.contains("enregistreContact"))
    }

    @Test fun `tampon de frappe visible, corrige, vide`() {
        val p = PagePc.HTML
        assertTrue(p.contains("id=\"btx-tampon\"") && p.contains("id=\"btx-t-parti\"") && p.contains("id=\"btx-t-reste\""))
        val code = PagePc.HTML
        assertTrue(code.contains("if (ev.key === 'Backspace') { ev.preventDefault(); bxFrappeRetour(); return; }"))
        assertTrue(code.contains("if (ev.key === 'Escape') { bxFrappeVide(); return; }"))
        val retour = code.substringAfter("function bxFrappeRetour() {").substringBefore("\n}")
        assertTrue(retour.contains("&retour=1") && !retour.contains("bxAppuie"))
        val vide = code.substringAfter("function bxFrappeVide() {").substringBefore("\n}")
        assertTrue(vide.contains("&vide=1") && !vide.contains("bxAppuie"))
        // The refresh only reads.
        val rend = code.substringAfter("function bxTamponRend(t) {").substringBefore("\n}")
        assertFalse(rend.contains("method: 'POST'") || rend.contains("bxAppuie"))
    }

    @Test fun `le bilan CW est en lecture seule, dans une fenetre`() {
        val f = js.substringAfter("async function cw2BilOuvre() {").substringBefore("\nfunction cw2BilRend(")
        assertTrue(f.contains("fetch('api/cw/bilan')"))
        assertFalse(f.contains("POST") || f.contains("cw2Geste"))
        assertFalse(fonction("cw2BilRend").contains("fetch"))
        assertTrue(html.contains("<dialog class=\"f8bil\" id=\"cw2-bil-dlg\""))
        assertTrue(PagePc.HTML.contains(".f8bil {"))
    }

    @Test fun `manipulation en mode son, des reglages et un lien`() {
        assertTrue(html.contains("onchange=\"cw2Regle('rampe=' + this.value)\"") && html.contains("min=\"2\" max=\"10\""))
        assertTrue(html.contains("onchange=\"cw2Regle('poids=' + this.value)\""))
        assertTrue(html.contains("onclick=\"f8sonOuvre()\""))
        assertTrue(Ft8EmissionJs.CODE.contains("function f8sonOuvre("))
        assertFalse(fonction("cw2RendSon").contains("fetch") || fonction("cw2RendSon").contains("cw2Regle"))
    }
}
