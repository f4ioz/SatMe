/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.data.Transmitter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Facile interface (FacilePagePc): a third interface that leaves the simple and the complete ones as they
 * were, a view of its own that never calls a transmit address, with big targets and its texts in two languages.
 */
class FacilePagePcTest {

    private val h = PagePc.HTML
    private val js = FacilePagePc.JS + FacileDecodeurPc.JS

    private fun t(desc: String, mode: String?, dl: Long?, dlH: Long? = null, ul: Long? = null, ulH: Long? = null, alive: Boolean = true, baud: Double? = null) =
        Transmitter(desc, mode, ul, ulH, dl, dlH, true, alive, "Transmitter", baud)

    @Test
    fun les_trois_interfaces_et_la_complete_reste_le_defaut() {
        assertEquals(listOf("simple", "complete", "facile"), ApparencePagePc.INTERFACES)
        assertEquals("complete", ApparencePagePc.defaut("interface"))
        assertEquals("facile", ApparencePagePc.valeur("interface", "facile"))
        assertEquals("simple", ApparencePagePc.valeur("interface", "simple"))
        assertEquals(null, ApparencePagePc.valeur("interface", "tout-petit"))
        // The header's switch and the settings' card offer it.
        assertTrue(ApparencePagePc.ENTETE.contains("data-ui=\"facile\""))
        assertTrue(ApparencePagePc.CARTE.contains("data-v=\"facile\""))
    }

    @Test
    fun les_regles_de_simple_et_de_complete_sont_inchangees() {
        val c = ApparencePagePc.CSS
        listOf("[data-ui=\"simple\"] .ui-c { display:none !important; }", "html:not([data-ui=\"simple\"]) .ui-s { display:none !important; }",
            "[data-ui=\"simple\"] { --fs-m:14px; --fs-s:13px; --fs-l:15px; }", "[data-ui=\"simple\"] #v-station .gros { font-size:32px; }").forEach { assertTrue(it, c.contains(it)) }
        assertTrue(PagePc.STYLE_CADRE.contains("[data-ui=\"simple\"] #onglets .ui-c { display:none !important; }"))
        assertEquals(setOf("frise", "sked", "carres", "carte", "orbites", "avions", "ais", "espace", "sondes", "montage", "noeud", "journal", "planche"), ApparencePagePc.ONGLETS_COMPLETS)
        // Nothing of the Facile style touches the other interfaces: each rule starts with #facile or html[data-ui="facile"].
        val css = (FacilePagePc.CSS + FacileDecodeurPc.CSS).replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        assertFalse(Regex("""\.ui-[cs]\b""").containsMatchIn(css)); assertFalse(css.contains("data-ui=\"simple\""))
        val selecteurs = Regex("(?:^|[}{])\\s*([^{}@]+)\\{").findAll(css).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() && it != "from" && it != "to" }.toList()
        assertTrue(selecteurs.size > 50)
        selecteurs.forEach { s -> s.split(',').map { it.trim() }.forEach { one ->
            assertTrue("sélecteur hors de Facile : $one", one.startsWith("#facile") || one.startsWith("html[data-ui=\"facile\"]")) } }
    }

    @Test
    fun la_vue_est_dans_la_page_avec_ses_six_onglets_et_son_etat_partage() {
        assertTrue(h.contains("<div id=\"facile\""))
        FacilePagePc.ONGLETS.forEach { (id, _, _) ->
            assertTrue(id, h.contains("id=\"fc-t-$id\"")); assertTrue(id, h.contains("id=\"fc-v-$id\""))
        }
        assertEquals(listOf("satellites", "suivre", "carnet", "decoder", "passages", "station", "reglages"), FacilePagePc.ONGLETS.map { it.first })
        // One state: the page's own E, P and C; no second poll of the following.
        assertTrue(js.contains("E.suivi") && js.contains("E.passage") && js.contains("E.ciel") && js.contains("E.emetteurs") && js.contains("P || []"))
        assertFalse(js.contains("setInterval(() => fetch"))
        assertTrue(h.indexOf("id=\"facile\"") < h.indexOf("<script>"))
        // PC only: the phone never offers it.
        assertTrue(js.contains("SATME_TELEPHONE"))
        // The Kotlin template: no dollar in the script, the style or the markup.
        assertFalse(js.contains('$')); assertFalse(FacilePagePc.CSS.contains('$')); assertFalse(FacileDecodeurPc.CSS.contains('$'))
    }

    @Test
    fun le_mode_facile_n_appelle_aucune_adresse_d_emission() {
        val adresses = Regex("""['"](api/[a-z0-9/_-]+)""").findAll(js).map { it.groupValues[1].trimEnd('/') }.toSet()
        assertTrue(adresses.size >= 16)
        adresses.forEach { assertTrue("adresse non permise : $it", it in FacilePagePc.ADRESSES_PERMISES) }
        // Whatever the list, nothing that keys or sends: no transmit, PTT, send, play, stop-the-transmitter address.
        FacilePagePc.ADRESSES_PERMISES.forEach { a ->
            listOf("emission", "ptt", "demarre", "envoie", "sstv/emission", "datv", "ft8/tx", "cw/emission", "be/", "poste/emission", "rigctld", "molette", "api/message", "messagerie", "tx", "pointer", "parquer", "aller", "stop", "astre").forEach { m ->
                assertFalse("$a contient $m", a.contains(m))
            }
        }
        // And the script posts only through post() or a POST on api/repos (the reception cursor): no other fetch with a method.
        val methodes = Regex("""method:\s*'(\w+)'""").findAll(js).map { it.groupValues[1] }.toList()
        assertEquals(listOf("POST"), methodes)
        assertTrue(js.contains("fetch('api/repos?d='"))
        // No call of the page's transmit functions either.
        // The rig and the mast are connected and disconnected, never moved by hand nor told to track: no rotator move, park or stop address.
        assertFalse(js.contains("api/rotor/suivre") || js.contains("api/rotor/aller") || js.contains("api/cat/accord"))
        listOf("arretEmissions", "txfSurveille", "preparePassage", "enregistre()", "ptt", "emet(", "envoieMessage", "rigctld").forEach { assertFalse(it, js.contains(it)) }
        // The header says so, and the real stop is one button away.
        assertTrue(FacilePagePc.HTML.contains("id=\"fc-rx\""))
        assertTrue(ApparencePagePc.SOURCE.getJSONObject("textes").getJSONObject("fc_rx").getString("fr").contains("Émission désarmée"))
    }

    @Test
    fun les_cibles_font_au_moins_56_pixels() {
        val css = FacilePagePc.CSS
        assertTrue(css.contains("--fc-cible:56px"))
        listOf(".fc-btn {", ".fc-champ {", ".fc-tx {").forEach { r ->
            val i = css.indexOf("#facile $r"); assertTrue(r, i >= 0)
            assertTrue(r, css.substring(i, css.indexOf('}', i)).contains("min-height:var(--fc-cible)"))
        }
        assertTrue(css.contains("min-height:72px"))                                  // the rail
        assertTrue(css.contains("html[data-ui=\"facile\"] body > :not(#facile)"))    // the other interfaces' page is out of the way
        assertTrue(css.contains("@media (max-width: 800px)"))                        // the phone's stacking
    }

    @Test
    fun les_badges_viennent_des_emetteurs() {
        assertEquals(listOf("FM"), FacilePagePc.badges(listOf(t("Mode V/V FM", "FM", 145_800_000))))
        assertEquals(listOf("FM"), FacilePagePc.badges(listOf(t("FMN", "FMN", 145_850_000))))
        assertEquals(listOf("SSB", "CW"), FacilePagePc.badges(listOf(t("Linéaire", "SSB", 435_800_000, 435_900_000, 145_900_000, 146_000_000))))
        assertEquals(listOf("CW"), FacilePagePc.badges(listOf(t("Balise", "CW", 145_900_000))))
        assertEquals(listOf("FM", "SSTV"), FacilePagePc.badges(listOf(t("ISS SSTV", "SSTV", 145_800_000), t("V/V FM", "FM", 145_800_000))))
        // A data transmitter (a baud rate) is not FM voice; a dead one counts for nothing.
        assertEquals(emptyList<String>(), FacilePagePc.badges(listOf(t("APRS", "FM", 145_825_000, baud = 1200.0), t("Mort", "FM", 145_000_000, alive = false))))
        val j = FacilePagePc.modesJson(mapOf(1 to listOf(t("a", "FM", 1)), 2 to emptyList()))
        assertEquals("FM", j.getJSONObject("modes").getJSONArray("1").getString(0))
        assertFalse(j.getJSONObject("modes").has("2"))
    }

    @Test
    fun les_textes_sont_en_francais_et_en_anglais() {
        val textes = ApparencePagePc.SOURCE.getJSONObject("textes")
        val utilises = Regex("""(?:fcT|APT)\('(fc_[a-z0-9_]+)'""").findAll(js).map { it.groupValues[1] }.toMutableSet()
        utilises += Regex("""data-apt(?:=\\?")(fc_[a-z0-9_]+|ap_facile[a-z_]*)""").findAll(FacilePagePc.HTML).map { it.groupValues[1] }
        utilises += Regex("""data-aph="(fc_[a-z0-9_]+)"""").findAll(FacilePagePc.HTML).map { it.groupValues[1] }
        utilises.removeAll { it.endsWith("_") }
        utilises += FacilePagePc.ONGLETS.map { "fc_t_" + it.first }
        utilises += listOf("ap_facile", "ap_facile_d")
        assertTrue(utilises.size > 60)
        utilises.forEach { k ->
            assertTrue("texte absent : $k", textes.has(k))
            val o = textes.getJSONObject(k)
            assertTrue("$k fr", o.getString("fr").isNotBlank()); assertTrue("$k en", o.getString("en").isNotBlank())
        }
        val fr = ApparencePagePc.textes(false); val en = ApparencePagePc.textes(true)
        assertEquals("Émission désarmée · réception seulement", fr.getString("fc_rx"))
        assertEquals("Transmit disarmed · receive only", en.getString("fc_rx"))
        assertEquals("Follow", en.getString("fc_suivre"))
        // The compass: sixteen points in each language.
        assertEquals(16, fr.getString("fc_rose").split(',').size); assertEquals(16, en.getString("fc_rose").split(',').size)
    }

    @Test
    fun le_carnet_reprend_les_appels_du_carnet_existant() {
        // Logged through the existing address (the server stamps the satellite, the time, the frequencies and the mode).
        assertTrue(js.contains("api/carnet/ajoute?c="))
        assertTrue(js.contains("api/carnet/propositions?c=") && js.contains("api/qrz?c=") && js.contains("api/carnet/station?c="))
        assertTrue(js.contains("versLui(") && js.contains("carreLL("))               // the page's own distance and bearing
        assertTrue(js.contains("api/repos?d="))                                    // the cursor tunes the reception as the wheel does
        assertTrue(FacilePagePc.HTML.contains("carnet.adi"))
        // The reports are buttons, phone and CW sets.
        assertTrue(js.contains("'599'") && js.contains("'59'"))
    }

    @Test
    fun l_onglet_station_connecte_et_deconnecte_avec_les_adresses_existantes() {
        assertTrue(js.contains("api/cat/connecter?modele=") && js.contains("api/cat/deconnecter") && js.contains("api/rotor/connecter?lien=") && js.contains("api/rotor/deconnecter"))
        assertTrue(js.contains("api/reconnexion?rotor=") && ApparencePagePc.SOURCE.getJSONObject("textes").has("fc_memorise_non_reco"))
        assertTrue(js.contains("api/ports") && js.contains("api/reconnexion?auto=") && js.contains("api/poste/lecture"))
        // A lone FT-817 or IC-705 is the pair's RX side; the TX side stays empty.
        assertTrue(js.contains("portTx=-1"))
        // The state is always in the header, whatever the tab.
        assertTrue(FacilePagePc.HTML.contains("id=\"fc-p-poste\"") && FacilePagePc.HTML.contains("id=\"fc-p-rotor\""))
        // Every failure's words and advice exist in both languages (the keys are built from the kind of failure).
        val textes = ApparencePagePc.SOURCE.getJSONObject("textes")
        val genres = listOf("demo", "port", "acces", "muet", "autre_poste", "ouverture", "autre", "delai")
        genres.forEach { g ->
            listOf("fc_pourquoi_$g", "fc_f_$g").filter { it != "fc_f_muet" || true }.forEach { k ->
                assertTrue(k, textes.has(k)); assertTrue(k, textes.getJSONObject(k).getString("en").isNotBlank())
            }
        }
        assertTrue(textes.has("fc_f_muet_poste") && textes.has("fc_f_muet_rotor"))
    }

    @Test
    fun l_onglet_decoder_lit_et_n_emet_rien() {
        val dj = FacileDecodeurPc.JS
        // A real tab, not the « bientôt »: the four modes, the three others, the lightbox.
        assertTrue(h.contains("id=\"fd-modes\"") && h.contains("id=\"fd-box\"") && !h.contains("fc-bientot"))
        FacileDecodeurPc.MODES.forEach { (id, _) -> assertTrue(id, h.contains("data-fd=\"$id\"")) }
        FacileDecodeurPc.AUTRES.forEach { (id, _) -> assertTrue(id, h.contains("data-fa=\"$id\"")) }
        // Every address it calls is one of the permitted reads or reception-only switches; none transmits, tunes the rig or answers.
        val adresses = Regex("""['"](api/[a-z0-9/_-]+)""").findAll(dj).map { it.groupValues[1].trimEnd('/') }.toSet()
        assertTrue(adresses.size >= 10)
        adresses.forEach { assertTrue("adresse non permise : $it", it in FacileDecodeurPc.ADRESSES) }
        listOf("ft8/tx", "emission", "cat/accord", "api/molette", "api/repos", "trafic-sat", "telemesure/genesis/relit", "tlmPost", "api/be/").forEach { assertFalse(it, dj.contains(it)) }
        // The listening switches: only the decoders' own (SSTV, FT8 on/off and mode, APRS, CW).
        assertTrue(dj.contains("api/sstv/reglage?actif=") && dj.contains("api/ft8?on=") && dj.contains("api/son/options?aprs=") && dj.contains("api/cw?on="))
        // « Note in the log » only fills the log's form: no call, no answer.
        assertFalse(dj.contains("Appeler") || dj.contains("Répondre") || dj.contains("carnet/ajoute"))
        assertTrue(dj.contains("fcVue('carnet')"))
        // The pictures come from the complete interface's own addresses (with their cache).
        assertTrue(dj.contains("api/sstv/encours.png?v=") && dj.contains("'sstv/' + enc("))
        // Texts in two languages, including the keys built by the selector and the explanations.
        val textes = ApparencePagePc.SOURCE.getJSONObject("textes")
        val cles = Regex("""'(fd_[a-z0-9_]+)'""").findAll(dj).map { it.groupValues[1] }.toMutableSet()
        cles += FacileDecodeurPc.MODES.map { "fd_m_" + it.first } + FacileDecodeurPc.AUTRES.map { "fd_m_" + it.first }
        cles.removeAll { it.endsWith("_") }
        assertTrue(cles.size > 50)
        cles.forEach { k -> assertTrue("texte absent : $k", textes.has(k)); assertTrue("$k en", textes.getJSONObject(k).getString("en").isNotBlank()) }
    }
}
