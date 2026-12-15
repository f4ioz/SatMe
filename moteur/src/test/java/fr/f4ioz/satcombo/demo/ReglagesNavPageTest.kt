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
import org.junit.Assert.assertTrue
import org.junit.Test

/** Réglages: the sub-tabs of the long panels, the search field, the short sub-titles of the list. */
class ReglagesNavPageTest {
    private val html = PagePc.HTML
    private val js = ReglagesNavPagePc.SCRIPT

    /** The panels' ids, from the page's own table. */
    private val panneaux = Regex("""\{ id: '([a-z]+)', nom: '[^']+', ico: '""").findAll(html).map { it.groupValues[1] }.toList()

    @Test fun le_script_et_le_style_sont_dans_la_page_une_fois() {
        assertEquals(1, Regex("function regCherche\\(").findAll(html).count())
        assertEquals(1, Regex("\\.reg-hors \\{").findAll(html).count())
        assertTrue(html.contains("const REG_LOUPE = \"<svg"))
        assertTrue("Les réglages passent par les sous-onglets", html.contains("regNavPret();") && html.contains("regApres(id);") && html.contains("regSousVue();"))
    }

    @Test fun chaque_panneau_a_un_sous_titre_court() {
        assertEquals(16, panneaux.size)
        val courts = Regex("""(\w+): '([^']+)'""").findAll(js.substringAfter("var REG_COURT = {").substringBefore("};")).associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals(panneaux.toSet(), courts.keys)
        // One line of the 232 px list: measured whole up to about 32 characters.
        courts.forEach { (id, t) -> assertTrue("$id : « $t » trop long", t.length <= 32) }
    }

    @Test fun les_sous_onglets_nomment_des_blocs_qui_existent() {
        val table = js.substringAfter("var REG_SOUS = {").substringBefore("};")
        val cles = Regex("""^\s{2}(\w+): \{""", RegexOption.MULTILINE).findAll(table).map { it.groupValues[1] }.toList()
        assertEquals(listOf("modules", "materiel", "interfaces", "phonie"), cles)
        assertTrue(panneaux.containsAll(cles))
        val ids = Regex("#([a-z0-9-]+)").findAll(table).map { it.groupValues[1] }.toSet()
        assertTrue(ids.size >= 13)
        // In the page's HTML, or built by the station diagram (PageStationJs: s.id = 'ps-schema').
        ids.forEach { assertTrue("#$it introuvable", html.contains("id=\"$it\"") || html.contains(".id = '$it'")) }
    }

    /** Seen 11/12: three cards no panel named sat under the last one (Sauvegarde). */
    @Test fun les_cartes_orphelines_ont_retrouve_leur_panneau() {
        val table = html.substringAfter("const CATS_REG = [").substringBefore("];")
        fun cartes(id: String) = table.lines().first { it.contains("id: '$id'") }.substringAfter("cartes: [")
        assertTrue(cartes("emission").contains("'Puissance maximale'"))
        assertTrue(cartes("enligne").contains("'PSK Reporter'") && cartes("enligne").contains("'Contacts vers un autre logiciel'"))
        assertTrue(html.contains("<div class=\"t\">PSK Reporter</div>") && html.contains("<div class=\"t\">Puissance maximale "))
    }

    @Test fun un_sous_onglet_cache_par_classe_jamais_par_hidden() {
        // `hidden` belongs to each card's own logic (module off, hardware absent): a sub-tab must not fight it.
        assertTrue(js.contains("classList.toggle('reg-hors', hors)"))
        assertTrue(!js.contains("e.hidden = ") && !js.contains("el.hidden = "))
    }
}
