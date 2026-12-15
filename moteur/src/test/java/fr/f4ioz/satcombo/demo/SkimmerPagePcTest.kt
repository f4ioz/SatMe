package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The skimmer's panel is in the page once, and its script is valid JavaScript (checked by node when there is one). */
class SkimmerPagePcTest {
    @Test fun dans_la_page_une_seule_fois() {
        val h = PagePc.HTML
        assertEquals(1, Regex("id=\"sk-det\"").findAll(h).count())
        assertTrue(h.contains("function skTic"))
        assertFalse(SkimmerPagePc.JS.contains("`"))
        assertFalse(SkimmerPagePc.JS.contains("\${"))
    }

    @Test fun javascript_valide() {
        val node = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }
        assumeTrue(node)
        val f = java.io.File.createTempFile("skimmer", ".js"); f.writeText(SkimmerPagePc.JS)
        val p = ProcessBuilder("node", "--check", f.path).redirectErrorStream(true).start()
        val out = p.inputStream.readBytes().decodeToString()
        assertEquals(out, 0, p.waitFor())
        f.delete()
    }
}
