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

/**
 * The SSTV tab over the whole width, one screen where nothing moves (SstvPageStable): no fixed maximum width, four places
 * of one size (the main decoder, then QO-100 in parallel and the channels), each stream's own SSTV waterfall on its card,
 * the QO-100 zone and the strip a fixed height, and nothing gone (every identifier and button of before).
 */
class SstvPleineLargeurTest {
    private val page = PagePc.HTML
    private val onglet = page.substring(page.indexOf("id=\"v-sstv\""), page.indexOf("id=\"v-aprs\""))
    private val css = Regex("<style[^>]*>(.*?)</style>", RegexOption.DOT_MATCHES_ALL).findAll(page).joinToString("\n") { it.groupValues[1] }
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")

    /** Every rule of the page's style whose selector names [motif], flattened out of the @media blocks. */
    private fun regles(motif: Regex): List<Pair<String, String>> =
        Regex("([^{}]+)\\{([^{}]*)\\}").findAll(css).map { it.groupValues[1].trim().substringAfterLast(';').trim() to it.groupValues[2] }
            .filter { motif.containsMatchIn(it.first) }.toList()

    @Test fun `the SSTV tab has no fixed maximum width`() {
        // The tab's frames: the grid, the places, the cards; none capped in pixels.
        val cadres = Regex("(^|[\\s,>])(#v-sstv|\\.sx|\\.sx-flux|\\.sx-place|\\.sx-carte|\\.sx-direct|\\.sx-image|\\.csg|\\.csg-c|\\.csg-img|\\.sv-casc|\\.sv-voy-l)([\\s,:{.#\\[>]|$)")
        val r = regles(cadres).filterNot { it.first.contains(".sx-vg") }
        assertTrue(r.size > 10)
        for ((sel, corps) in r) {
            assertFalse("$sel { $corps }", Regex("(^|;|\\s)max-width\\s*:\\s*\\d+px").containsMatchIn(corps))
            if (Regex("(^|\\s)\\.sx(-flux)?$").containsMatchIn(sel))
                assertFalse("$sel { $corps }", Regex("grid-template-columns[^;]*minmax\\([^)]*,\\s*\\d+px\\)").containsMatchIn(corps))
        }
        assertFalse(css.contains("minmax(280px,400px)"))
        assertFalse(css.contains("max-width:720px"))
        assertFalse(CanauxSstvJs.CSS.contains("width:320px"))
    }

    @Test fun `four places of one size that never move, whatever the sub-tab or the streams`() {
        // 2×2 on every screen (4 in a row made tall narrow places, the pictures smaller); each place's size set by the grid only.
        assertTrue(css.contains(".sx-flux { --sx-ch-h:clamp(36px, 5vh, 60px); display:grid; gap:8px; grid-template-columns:repeat(2, minmax(0,1fr)); grid-template-rows:repeat(2, minmax(0,1fr));"))
        assertFalse(css.contains(".sx-flux { grid-template-columns:repeat(4"))
        assertTrue(Regex("\\.sx-place \\{[^}]*contain:size layout").containsMatchIn(css))
        assertTrue(css.contains("grid-template-areas:\"qo cote\" \"flux cote\" \"vign cote\""))
        assertTrue(css.contains("#v-sstv .sx { height:100%; box-sizing:border-box; grid-template-rows:auto minmax(0,1fr) auto; }"))
        // The side column no longer widens with the sub-tab; its frames scroll inside.
        assertFalse(css.contains("#sx-p-rx[hidden]"))
        assertTrue(css.contains(".sx-cote > .st { flex:1 1 0; min-height:0; display:flex; flex-direction:column; }"))
        // Nothing shown / hidden that would move the rest: no « :empty { display:none } » in the cards, numbers in fixed widths.
        for ((sel, corps) in regles(Regex("\\.sx-(pas|carte|barre|place|flux)")))
            assertFalse("$sel { $corps }", sel.contains(":empty") && corps.contains("display:none"))
        assertTrue(Regex("\\.sx-barre > span[^{]*\\{[^}]*tabular-nums").containsMatchIn(css))
        assertTrue(Regex("\\.sx-vign-l \\{[^}]*height:calc\\(var\\(--sx-vg-h\\) \\+ 12px\\)").containsMatchIn(css))
        // The QO-100 zone always in its place, at its size.
        assertFalse(SstvZoneQo100Js.HTML.contains("hidden aria-label"))
        assertFalse(SstvZoneQo100Js.CSS.contains(".sx-qo.plie .sx-qo-corps { display:none"))
        // Pictures sharp: whole pixels when that fills the card, else no smoothing.
        assertTrue(css.contains("image-rendering:pixelated"))
        assertTrue(page.contains("function sxEntier(s)") && page.contains("k / s >= 0.85"))
    }

    @Test fun `the main decoder in the first place, QO-100 in parallel and the channels in the three others`() {
        val flux = onglet.indexOf("id=\"sx-flux\""); val cote = onglet.indexOf("class=\"sx-cote\"")
        val places = (1..4).map { onglet.indexOf("id=\"sx-place-$it\"") }
        assertTrue(places.all { it in flux until cote }); assertEquals(places.sorted(), places)
        for (id in listOf("i-encours", "sstv-barre", "sstv-casc", "sstv-prochaine", "sstv-idfin", "sstv-conseil", "sstv-statut"))
            assertTrue(id, onglet.indexOf("id=\"$id\"") in places[0] until places[1])
        for (n in 2..4) assertTrue(onglet.contains("id=\"sx-vide-$n\"") && onglet.contains("id=\"sx-vide-t-$n\""))
        // The parallel decoder waits in the decoder's state while it does not listen; the channels' box is hidden.
        val repos = onglet.indexOf("id=\"sx-repos\"")
        assertTrue(repos > cote && onglet.indexOf("id=\"sq2-sstv\"") > repos)
        assertTrue(onglet.contains("<section class=\"csg\" id=\"csg\" hidden"))
        assertFalse(CanauxSstvJs.JS.contains("box.hidden = false"))
        // The parallel decoder takes the first of the three places while it listens; a stream keeps its place.
        assertTrue(page.contains("function sxRange()") && page.contains("if (pEcoute && !pl.includes(p.parentElement))"))
        assertTrue(page.contains("if (pl.includes(c.parentElement) || c.classList.contains('part')) continue;"))
        assertTrue(page.contains("(enCours ? '' : 'en écoute : ')") && CanauxSstvJs.JS.contains("sxPas(enCours ? x.mode : x.modeVu, x.mhz, x.note, enCours)"))
    }

    @Test fun `nothing is laid over the main picture`() {
        assertTrue(onglet.contains("<div class=\"sx-image\"><img id=\"i-encours\" alt=\"\"></div>"))
        assertFalse(css.contains(".sx-image > ."))
        assertTrue(css.contains(".sx-carte .sq2-vue { position:absolute; left:9px; right:9px; bottom:5px;"))
        val titre = onglet.substring(onglet.indexOf("<div class=\"sx-rc-t\">"), onglet.indexOf("id=\"sstv-casc\""))
        assertTrue(titre.contains("id=\"sstv-prochaine\""))
        assertTrue(css.contains(".sx-pas-l { height:22px; }") && css.contains(".sx-mots { height:20px; }"))
    }

    @Test fun `each stream has its own SSTV waterfall at the top of its card, the same everywhere`() {
        // No waterfall band any more across the tab: one per card, the main one's measured sync included.
        assertFalse(onglet.contains("data-ca-mode=\"sstv\""))
        assertFalse(onglet.contains("id=\"sx-bande\""))
        assertTrue(onglet.contains("<div class=\"sx-ch sv-casc\" id=\"sstv-casc\""))
        assertTrue(onglet.contains("<div class=\"sx-ch\" id=\"sx-ch-q\"></div>"))
        assertTrue(CanauxSstvJs.JS.contains("'<div class=\"sx-ch\"></div><a class=\"csg-img\""))
        for (n in 2..4) assertTrue(onglet.contains("<div class=\"sx-ch sx-ch-vide\" aria-hidden=\"true\">"))
        // The same marks, height, rows and scale; fed by api/sstv/chutes, not by the shared poller.
        assertTrue(SstvSpectreJs.PAGE.contains("mode: 'sstvaccord', bas: 900, haut: 2600, lignes: 64, hauteurCss: '100%', externe: true, compact: true"))
        assertTrue(page.contains("fetch('api/sstv/chutes?'"))
        assertTrue(ChuteAudioJs.PAGE.contains("function caVisible(i) { return !i.externe && caVu(i); }"))
        assertTrue(ChuteAudioJs.PAGE.contains("CA.inst.forEach(function (i) { if (i.regle) i.regle(c, d); });"))
        assertTrue(css.contains(".sx-ch { height:var(--sx-ch-h);"))
    }

    @Test fun `nothing is gone from the SSTV tab`() {
        val ids = listOf(
            // The live card (before: the left column).
            "i-mode", "i-encours", "sstv-idfin", "sstv-barre", "sstv-prochaine", "sstv-statut", "sstv-conseil",
            "sq2-sstv", "sq2-img-sstv", "sq2-pas-sstv", "sq2-on-sstv", "sq2-barre-sstv", "sq2-etat-sstv", "sq2-vue-sstv",
            "csv-sstv", "csv-cartes-sstv", "csv-note-sstv", "pq-sstv", "sstv-repare-l", "sstv-repare", "sstv-niveau", "sstv-source-active", "sstv-etat",
            "sq", "sq-vu", "sq-crete", "sq-db", "sq-avis", "sq-lignes", "sq-snr", "sq-note", "sx-tx", "sx-tx-pastille", "sx-tx-pc", "sx-tx-go", "sx-tx-stop",
            // The satellite followed, the channels, the waterfall and its light.
            "es", "es-plie", "es-corps", "es-ciel", "es-globe", "es-infos", "csg", "sstv-casc", "sstv-voyant", "sstv-vu", "sstv-vu-i", "sstv-vu-t",
            // The sub-tabs.
            "sx-p-rx", "sx-p-tx", "sx-p-mire", "sx-p-img", "sx-p-reg", "sstv-actif", "sstv-source", "sq1-b-sstv", "sstv-force", "sstv-caler", "sstv-abandon",
            "sstv-ecart", "sstv-afc", "sstv-large-aller", "sstv-large-retour", "xs-carte", "xc-ctx", "sx-p-info", "mi-carte", "mi-joue", "gal-slot-sstv", "sstv-continu",
            "so-carte", "so-canaux", "sstv-redec-carte", "sstv-redec", "sstv-annule")
        for (id in ids) {
            assertEquals(id, 1, Regex("id=\"$id\"").findAll(page).count())
            assertTrue(id, onglet.contains("id=\"$id\""))
        }
        for (b in listOf("enregistre()", "xcEmettre()", "xcArrete()", "hsRepare()", "esPlie()", "esCache(true)", "sq2Bascule(this.checked)", "sq2Aller()"))
            assertTrue(b, onglet.contains(b))
    }

    @Test fun `the QO-100 zone sits above the places, marks the cards with their colour and number, and only reads`() {
        val zone = onglet.indexOf("id=\"sx-qo\""); val flux = onglet.indexOf("id=\"sx-flux\"")
        assertTrue(zone in 0 until flux)
        for (id in listOf("sx-qo-spectre", "sx-qo-chute", "sx-qo-plie", "sx-qo-msg")) assertEquals(id, 1, Regex("id=\"$id\"").findAll(page).count())
        // The same numbers on the spectrum and on the cards: P, ∥, the channel's.
        val js = SstvZoneQo100Js.JS
        assertTrue(js.contains("z.type === 'principal' ? 'P' : z.type === 'parallele' ? '∥' : z.type === 'canal' ? String(z.id)"))
        assertTrue(onglet.contains("<span class=\"sx-num\">P</span>") && onglet.contains("<span class=\"sx-num\">∥</span>"))
        assertTrue(CanauxSstvJs.JS.contains("'<div class=\"csg-t\"><span class=\"sx-num\">' + x.id + '</span>"))
        assertFalse(page.substring(page.indexOf("id=\"v-qo100\"")).let { it.substring(0, it.indexOf("qa-analyseur")) }.contains("class=\"sx-num\""))
        // A click puts a card forward; paused (its place kept) while the main decoder follows a satellite.
        assertTrue(js.contains("el.classList.add('sx-vise')") && js.contains("p.aos <= n && n <= p.los"))
        // Read only: the zones' GET and the analyser's lines; no POST, nothing tuned, nothing sent.
        assertEquals(setOf("api/qo100/zones"), Regex("api/[a-z0-9/-]+").findAll(js).map { it.value }.toSet())
        for (interdit in listOf("POST", "post(", "accorde", "csvEcoute", "emission", "ptt", "PTT")) assertFalse(interdit, js.contains(interdit))
        assertFalse(js.contains("\${"))
    }
}
