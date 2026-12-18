/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.demo.OngletPlanning
import fr.f4ioz.satcombo.demo.OngletSked
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Long mutual searches and their cancel; the satellites ticked first in the pickers. */
class PlanningSkedRechercheTest {
    private val jour = 86_400_000L

    @Test fun `la recherche va jusqu'a 90 jours et avertit au-dela de 30`() {
        assertEquals(90L * jour, PlanningSked.finRecherche(0, 200L * jour))
        assertEquals(45L * jour, PlanningSked.finRecherche(0, 45L * jour))
        assertFalse(PlanningSked.periodeLongue(0, 30L * jour))
        assertTrue(PlanningSked.periodeLongue(0, 31L * jour))
        assertTrue(PlanningSked.periodeLongue(0, 400L * jour))
    }

    @Test fun `une recherche annulee s'arrete`() {
        val tle = fr.f4ioz.satcombo.data.TleEntry("ISS", "1 25544U 98067A   26100.00000000  .00010000  00000-0  18000-3 0  9990", "2 25544  51.6400 100.0000 0005000  50.0000 310.0000 15.50000000    10", 25544)
        val obs = fr.f4ioz.satcombo.data.Observer(48.0, 2.0, 0.0, "JN18")
        val r = runCatching { PlanningSked.fenetres(PassPredictor(), listOf(tle), obs, obs, 0.0, 0.0, 0L, 48) { true } }
        assertTrue(r.exceptionOrNull() is java.util.concurrent.CancellationException)
    }

    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun `les satellites coches viennent en tete dans le choix`() {
        assumeTrue("node absent", node())
        val js = OngletSked.JS
        val fn = Regex("function triSats\\(.*?\\n\\}", RegexOption.DOT_MATCHES_ALL).find(js)!!.value
        val f = File.createTempFile("tri", ".js")
        try {
            f.writeText(fn + """
const l = [{catnum:1,nom:'AO-7',fav:false},{catnum:2,nom:'FO-29',fav:true},{catnum:3,nom:'ISS',fav:false},{catnum:4,nom:'SO-50',fav:true}];
console.log(triSats(l, new Set([3])).map(s => s.nom).join(','));
""")
            val p = ProcessBuilder("node", f.path).redirectErrorStream(true).start()
            assertEquals("ISS,FO-29,SO-50,AO-7", p.inputStream.bufferedReader().readText().trim())
        } finally { f.delete() }
        assertTrue(OngletPlanning.JS.contains("plCoches.has(b.catnum) - plCoches.has(a.catnum)"))
    }

    @Test fun `la page a le bouton Annuler`() {
        assertTrue(OngletSked.HTML.contains("id=\"k-annule\""))
        assertTrue(OngletSked.JS.contains("api/skeds/annule"))
    }
}
