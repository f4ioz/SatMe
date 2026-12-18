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

/** The journal page's audio explorer: in the page served, its words and route there, and the script parses. */
class PageJournalAudioJsTest {
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun la_page_servie_a_l_explorateur_audio() {
        val html = PageJournal.html()
        for (m in listOf("function aeOuvre", "'/audio/explore'", "id: 'dlgAudio'", "#aeToile", "\"ae_ouvrir\":\"", "\"ae_k_tx\":\"", "onclick: () => aeOuvre(s)")) assertTrue("absent : $m", html.contains(m))
        assumeTrue("node absent", node())
        val scripts = Regex("<script[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] }.toList()
        val f = File.createTempFile("satme-journal-audio", ".js")
        try {
            f.writeText(scripts.joinToString("\n;\n"))
            val p = ProcessBuilder("node", "--check", f.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue(sortie.take(600), p.waitFor() == 0)
        } finally { f.delete() }
    }

    @Test fun chaque_mot_de_l_explorateur_existe_en_francais_et_en_anglais() {
        for (k in PageJournalAudio.CLES) {
            assertTrue(k, fr.f4ioz.satcombo.i18n.FR.containsKey(k))
            assertTrue(k, fr.f4ioz.satcombo.i18n.EN.containsKey(k))
        }
    }
}
