/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** The journal page as served: its script parses (node), and the logo's functions and words are in it. */
class PageJournalLogoJsTest {
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun la_page_servie_a_le_logo_les_sous_titres_et_se_lit() {
        val html = PageJournal.html()
        for (m in listOf("function logoRecharge", "function majLogo", "function blocLogo", "id: 'logoApercu'", "'/logo/envoie'", "'/logo/efface'", "logoO: O.logoO",
             "function blocSt", "function blocFilm", "'/intro/image'", "introBulle: O.introBulle", "['trio', T.in_trio]", "intro: O.intro", "\"in_titre\":", "\"st_sens\":", "sens: O.stSens", "function silDessine", "function blocSil", "sil: silRequete(), act: zonesRequete('n')", "function frMenuOuvre", "function silAutoPrends", "addEventListener('pointercancel'", "silMode", "function boutonRepete", "function marqRafraichit", "addEventListener('contextmenu'", "function volumeBruit", "function gardesCharge", "att: b(O.att)", "function marqDessine", "function blocMarq", "marq: marqRequete()", "if (pc) { blocMarq(p); blocSil(p); blocFilm(p);", "function blocMusiqueIa", "'/musique/ia/genere'", "musId: musFilmId()", "\"musia_absent\":", "'/musique/envoie'", "fondu: b(O.fondu)", "function majSt", "function stCharge", "id: 'stOrig'", "id: 'stTrad'", "function stReglagesZone", "function stBoite", "function stDecSet", "satme-journal-st-modeles", "'/soustitres/prepare'", "'/soustitres/liste'", "\"st_titre\":", "st: '1', stz: JSON.stringify(Object.assign({}, O.stz, { passe: stNbPasse() })), stDec: stDecGet()", "function stBoitePassee", "id: 'stOrigP'", "\"st_passe\":", "\"logo_titre\":", "'/logo/traite'", "'/logo/orig'", "id: 'logoDamier'", "logoFond: false", "\"logo_fond\":", "\"logo_pipette\":", "\"logo_aide\":", "function ftSite", "if (avec) ftSite(b);", "type=ft8-passage&ref=")) assertTrue("absent de la page : $m", html.contains(m))
        assumeTrue("node absent", node())
        val scripts = Regex("<script[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] }.toList()
        assertTrue(scripts.isNotEmpty())
        val f = File.createTempFile("satme-journal", ".js")
        try {
            f.writeText(scripts.joinToString("\n;\n"))
            val p = ProcessBuilder("node", "--check", f.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue(sortie.take(600), p.waitFor() == 0)
        } finally { f.delete() }
    }
}
