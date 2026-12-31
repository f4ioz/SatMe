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
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** « Noter dans LogMe »: the links in the page, and the address built under node. */
class LogMeJsTest {

    @Test
    fun la_page_porte_les_liens() {
        val h = PagePc.HTML
        assertTrue(h.contains("function lmLien("))
        assertTrue(h.contains(".lm-lien {"))
        // FT8/FT4 (tab and QO-100 cockpit), CW (decoder, tab, QO-100 spots), SSTV (gallery and viewer).
        assertTrue(h.contains("lmLienFt(e, H.mode) + (e.mode && e.mode !== H.mode"))
        assertTrue(h.contains("lmLienFt(e, H.mode) : '') + '</td></tr>'"))
        assertTrue(h.contains("lmLienCw(w.m, c.ton)"))
        assertTrue(h.contains("lmLienCw(x.call, 0, x.hz)"))
        assertTrue(h.contains("lmLienCw(s.call, s.hz)"))
        assertTrue(h.contains("lmLienSstv(i, true)"))
        assertTrue(h.contains("const lm = lmLienSstv(i);"))
        // Only links: nothing posted.
        assertTrue(!LogMeJs.JS.contains("fetch(") && !LogMeJs.JS.contains("POST"))
    }

    @Test
    fun l_adresse_sous_node() {
        val node = listOf("/usr/bin/node", "/usr/local/bin/node").firstOrNull { File(it).canExecute() }
            ?: runCatching { ProcessBuilder("which", "node").start().inputStream.bufferedReader().readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
        assumeTrue("node absent", node != null)
        val d = File(System.getProperty("java.io.tmpdir"), "satme-logme-" + System.nanoTime()).apply { mkdirs() }
        try {
            val js = File(d, "logme.js").apply {
                writeText(LogMeJs.JS + "\nmodule.exports = { lmLien, lmLienFt, lmLienCw, lmLienSstv, lmAdresse, lmCle };\n")
            }
            val essai = File(d, "essai.js").apply { writeText(LogMeJsTest::class.java.getResource("/logme-lien-test.js")!!.readText()) }
            val p = ProcessBuilder(node, essai.path, js.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue("node trop long", p.waitFor(60, TimeUnit.SECONDS))
            assertEquals(sortie, 0, p.exitValue())
        } finally { d.deleteRecursively() }
    }
}
