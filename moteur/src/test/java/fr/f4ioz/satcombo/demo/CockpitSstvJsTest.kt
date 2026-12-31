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
 * The SSTV tab as a receive and transmit cockpit: two columns (receptions ≈ 58 %, transmitting ≈ 42 %), the
 * transmitting one folding to a thin bar that keeps ARRÊT, the sub-tabs Réception, Émission and Mire merged into it,
 * and a transmission only from a click confirmed by the operator — never from a timer, never one after another.
 */
class CockpitSstvJsTest {
    private val page = PagePc.HTML
    private val onglet = page.substring(page.indexOf("id=\"v-sstv\""), page.indexOf("id=\"v-aprs\""))
    private val css = Regex("<style[^>]*>(.*?)</style>", RegexOption.DOT_MATCHES_ALL).findAll(page).joinToString("\n") { it.groupValues[1] }
    private val js = CockpitSstvJs.JS

    @Test fun deux_colonnes_la_reception_a_gauche_l_emission_a_droite_repliable() {
        assertTrue(css.contains(".sx { --sx-cote:calc(42% - 4px); }"))
        assertTrue(css.contains(".sx.sx-replie { --sx-cote:48px; }"))
        // The four places stay as they were; the column's width alone changes (no other rule moves them).
        assertTrue(css.contains("grid-template-areas:\"qo cote\" \"flux cote\" \"vign cote\""))
        // Folded: the sub-tabs gone, the bar kept with ÉMETTRE greyed and ARRÊT there.
        assertTrue(css.contains(".sx.sx-replie .sx-cote > .st { display:none; }"))
        assertTrue(Regex("\\.sx\\.sx-replie \\.sx-tx button\\.emettre \\{[^}]*pointer-events:none").containsMatchIn(css))
        assertFalse(Regex("\\.sx\\.sx-replie[^{]*arret-tx[^{]*\\{[^}]*display:none").containsMatchIn(css))
        // The choice kept on this browser, every access guarded.
        assertTrue(js.contains("try { localStorage.setItem('satme-sstv-replie'"))
        assertTrue(js.contains("try { if (localStorage.getItem('satme-sstv-replie') === '1') xcReplie(true); } catch (x) {}"))
        // The bar first in the column, then the sub-tabs.
        val cote = onglet.indexOf("id=\"sx-cote\"")
        assertTrue(cote in onglet.indexOf("id=\"sx-flux\"") until onglet.indexOf("id=\"sx-tx\""))
        assertTrue(onglet.indexOf("id=\"sx-tx\"") < onglet.indexOf("class=\"st-nav\"", cote))
    }

    @Test fun trois_onglets_et_une_seule_zone_d_emission() {
        val nav = onglet.substring(onglet.indexOf("<div class=\"st-nav\">"), onglet.indexOf("</div>", onglet.indexOf("<div class=\"st-nav\">")))
        assertEquals(listOf("sx-p-tx", "sx-p-reg", "sx-p-info"), Regex("data-p=\"([^\"]+)\"").findAll(nav).map { it.groupValues[1] }.toList())
        assertEquals(listOf("TX", "Réglages", "Infos"), Regex("<span>([^<]+)</span>").findAll(nav).map { it.groupValues[1] }.toList())
        val tx = onglet.indexOf("id=\"sx-p-tx\""); val reg = onglet.indexOf("id=\"sx-p-reg\""); val info = onglet.indexOf("id=\"sx-p-info\"")
        // One ÉMETTRE and one ARRÊT in the whole tab, one mode, one preview.
        assertEquals(1, Regex(">ÉMETTRE</button>").findAll(onglet).count())
        assertEquals(1, Regex(">ARRÊT</button>").findAll(onglet).count())
        for (parti in listOf("xs-go", "xs-stop", "xs-mode", "xs-apercu", "xs-source", "xs-sat", "xs-charge", "xs-interieur")) assertFalse(parti, page.contains("id=\"$parti\""))
        for (id in listOf("xc-apercu", "xc-calques", "xc-modeles", "xc-sel", "xc-mode", "xc-fsk", "xc-ctx", "xc-niveau", "xs-mhz", "xs-gain", "xs-modulation", "xs-emetteur", "xs-int-l", "xs-charge-avert", "xc-file"))
            assertTrue(id, onglet.indexOf("id=\"$id\"") in tx until reg)
        for (id in listOf("sx-p-rx", "sstv-continu", "xs-carte", "xs-cw", "so-carte", "so-couleur-carte", "sstv-redec-carte", "mi-carte"))
            assertTrue(id, onglet.indexOf("id=\"$id\"") in reg until info)
        for (id in listOf("sx-etat", "es", "xc-retour", "xc-histo", "gal-slot-sstv")) assertTrue(id, onglet.indexOf("id=\"$id\"") > info)
        // A sub-tab remembered from before opens « TX », never an empty column.
        assertTrue(page.contains("if (!p || !g(p) || !g(p).classList.contains('st-pan')) p = st.querySelector('.st-nav button').dataset.p;"))
    }

    @Test fun un_clic_sur_une_image_recue_l_integre() {
        assertEquals(listOf("vignette", "fond", "reponse", "voir"), Regex("value=\"([a-z]+)\"").findAll(CockpitSstvJs.CLIC).map { it.groupValues[1] }.toList())
        assertTrue(onglet.contains("id=\"xc-clic\""))
        // Only while « TX » is on screen; the viewer otherwise, and always by the magnifier.
        assertTrue(page.contains("if (b && !xcClicRecue(b.dataset.nom)) clVoir(b.dataset.nom);"))
        assertTrue(js.contains("if (!xcVisible() || !xcC || xcClic() === 'voir') return false;"))
        assertTrue(page.contains("class=\"sx-loupe\" data-nom=\""))
        // Dragged onto the preview, and from the viewer.
        assertTrue(js.contains("e.dataTransfer.setData('text/x-satme-recue'") && js.contains("e.dataTransfer.getData('text/x-satme-recue')"))
        assertTrue(page.contains("onclick=\"xcDepuisVue('vignette')\"") && page.contains("onclick=\"xcDepuisVue('reponse')\""))
        // Using a picture never sends anything.
        val f = js.substring(js.indexOf("function xcIncruste("), js.indexOf("async function xcDepuisVue("))
        assertFalse(f.contains("demarre") || f.contains("xcEmettre"))
    }

    @Test fun emettre_envoie_l_image_de_l_apercu() {
        val f = js.substring(js.indexOf("async function xcEmettre("), js.indexOf("async function xcArrete("))
        // Not on screen: the tab is opened, nothing goes.
        assertTrue(f.contains("if (!xcVisible()) { xcOuvreTx();"))
        assertTrue(f.indexOf("if (!xcVisible())") < f.indexOf("confirm(q)"))
        // What was confirmed is what goes: the copy taken before the question.
        assertTrue(f.indexOf("image = xcClone(xcC)") in 0 until f.indexOf("confirm(q)"))
        assertTrue(f.contains("const id = deja ? deja.id : await xcMetFile(image)"))
    }

    @Test fun une_emission_part_d_un_clic_confirme_jamais_d_un_minuteur_ni_a_la_suite() {
        val f = js.substring(js.indexOf("async function xcEmettre("), js.indexOf("async function xcArrete("))
        assertTrue(f.contains("if (!confirm(q)) return;"))
        assertTrue(f.indexOf("confirm(q)") < f.indexOf("txPeutDemarrer()"))
        assertTrue(f.indexOf("txPeutDemarrer()") < f.indexOf("api/sstv/cockpit/demarre?confirme=1"))
        assertTrue(f.contains("headers: { 'X-SatMe-Geste': 'clic' }"))
        // Called only by the operator's buttons.
        for (interdit in listOf("setInterval(xcEmettre", "setTimeout(xcEmettre", "setTimeout(() => xcEmettre", "xcEmettre(e.id)", "xcEmettre(x.id)"))
            assertFalse(interdit, page.contains(interdit))
        assertEquals(1, Regex("xcEmettre\\(").findAll(onglet).count())
        // The refresh only reads.
        val tic = js.substring(js.indexOf("setInterval(() => { if (!g('v-sstv').hidden"))
        assertTrue(tic.startsWith("setInterval(() => { if (!g('v-sstv').hidden && !document.hidden) { xcCharge(); xsCharge(); } }, 3000);"))
        val charge = js.substring(js.indexOf("async function xcCharge()"), js.indexOf("function xcApercu("))
        assertFalse(charge.contains("POST"))
        // ARRÊT: in the bar, in « tout arrêter » (Escape), on leaving the page.
        assertTrue(CockpitSstvJs.BARRE.contains("onclick=\"xcArrete()\""))
        assertTrue(page.contains("'api/sstv/emission/arrete', 'api/sstv/cockpit/arrete', 'api/mire/stop'"))
        assertTrue(js.contains("navigator.sendBeacon('api/sstv/cockpit/arrete')"))
        // The heartbeat is kept while the cockpit transmits (the controller would stop it otherwise).
        assertTrue(page.contains("if (!XS.emet && !(XC && XC.emet)) xsVie(false);"))
    }

    @Test fun repondre_sur_chaque_image_recue_et_noter_dans_logme() {
        assertTrue(page.contains("class=\"sx-rep\" data-nom=\"") && page.contains("xcRepondre(r.dataset.nom)"))
        assertTrue(js.contains("fetch('api/sstv/cockpit/repondre?nom='"))
        assertTrue(js.contains("lmLien(h.dest, { MODE: 'SSTV'"))
        assertTrue(onglet.contains("Dernières reçues"))
    }

    @Test fun le_texte_kotlin_ne_contient_pas_de_gabarit_oublie() {
        for (s in listOf(CockpitSstvJs.JS, CockpitSstvJs.HTML, CockpitSstvJs.CSS, CockpitSstvJs.BARRE)) assertFalse(s.contains("\${"))
    }
}
