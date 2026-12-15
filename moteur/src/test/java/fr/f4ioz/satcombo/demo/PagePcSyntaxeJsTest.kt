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

/**
 * The page's script must at least parse: one stray quote in it leaves the browser with an empty skeleton
 * (this happened with the FT8/FT4 transmit card). Checked with node when the machine has it.
 */
class PagePcSyntaxeJsTest {
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun le_script_de_la_page_de_satme_pc_est_syntaxiquement_correct() {
        assumeTrue("node absent", node())
        val scripts = Regex("<script[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).findAll(PagePc.HTML).map { it.groupValues[1] }.toList()
        assertTrue(scripts.isNotEmpty())
        val f = File.createTempFile("satme-page", ".js")
        try {
            f.writeText(scripts.joinToString("\n;\n"))
            val p = ProcessBuilder("node", "--check", f.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue(sortie.take(600), p.waitFor() == 0)
        } finally { f.delete() }
    }

    /** The sheet page (SatMe-PC and the phone), with its AI illustration panel: its script is valid JavaScript too. */
    @Test fun le_script_de_la_page_planche_est_syntaxiquement_correct() {
        assumeTrue("node absent", node())
        for (pc in listOf(true, false)) {
            val scripts = Regex("<script[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).findAll(PagePlanche.html(pc)).map { it.groupValues[1] }.toList()
            assertTrue(scripts.isNotEmpty())
            assertTrue(scripts.joinToString("\n").contains("panneauIllustration"))
            val f = File.createTempFile("satme-planche", ".js")
            try {
                f.writeText(scripts.joinToString("\n;\n"))
                val p = ProcessBuilder("node", "--check", f.path).redirectErrorStream(true).start()
                val sortie = p.inputStream.bufferedReader().readText()
                assertTrue(sortie.take(600), p.waitFor() == 0)
            } finally { f.delete() }
        }
    }
}
