package fr.f4ioz.satcombo.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CatalogueExtraNomTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun tle(nom: String) = """$nom
1 25544U 98067A   08264.51782528 -.00002182  00000-0 -11606-4 0  2927
2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.72125391563537
"""

    /** With SatNOGS ticked its name for a new satellite came first and hid « UNNE-1B »: the group « extra » (kept by hand) names it. */
    @Test fun `le nom du groupe extra l'emporte sur celui de SatNOGS`() {
        val dossier = tmp.newFolder("cache")
        java.io.File(dossier, "gp-index.json").writeText("""{"groupes":[{"id":"extra","nom":"Satellites ajoutés à la main","nombre":1,"url":"https://gp.exemple/gp/extra.json"}]}""")
        val src = java.io.File(dossier, "sources").also { it.mkdirs() }
        java.io.File(src, "satnogs.txt").writeText(tle("TBA - TO BE ASSIGNED"))
        java.io.File(src, "extra.txt").writeText(tle("UNNE-1B"))
        val c = Catalogue(dossier, enLigne = false)
        c.choix = Catalogue.Choix(sources = setOf("satnogs", "extra"))
        val l = c.satellites()
        assertTrue(l.map { it.name }.toString(), l.any { it.name == "UNNE-1B" })
        assertEquals(1, l.count { it.catalogNumber == 25544 })
        // Without the group ticked, the catalogue's name stays.
        c.choix = Catalogue.Choix(sources = setOf("satnogs"))
        assertEquals("TBA - TO BE ASSIGNED", c.satellites().single { it.catalogNumber == 25544 }.name)
    }

    /** A satellite listed under its temporary number (which follows the real one) and under the real one shows once. */
    @Test fun `le numero temporaire qui suit le vrai ne double pas le satellite`() {
        val dossier = tmp.newFolder("cache2")
        val src = java.io.File(dossier, "sources").also { it.mkdirs() }
        val autre = "UNNE-1B (TEMP)\n1 98205U 98067A   08264.51782528 -.00002182  00000-0 -11606-4 0  2921\n2 98205  51.6416 247.4627 0006703 130.5360 325.0288 15.72125391563531\n"
        java.io.File(src, "satnogs.txt").writeText(tle("UNNE-1B") + autre)
        // Without the follow table both are kept; with « 25544 follows… » stated the other way (real 25544, temporary 98205), only the real stays.
        java.io.File(dossier, "satnogs-suivis.json").writeText("""{"25544":98205}""")
        val c = Catalogue(dossier, enLigne = false)
        c.choix = Catalogue.Choix(sources = setOf("satnogs"))
        val l = c.satellites().map { it.catalogNumber }
        assertTrue(l.toString(), 25544 in l && 98205 !in l)
    }

    /** SatNOGS lists the satellite under a temporary number, « extra » under the real one, the same name: once, the one kept by hand. */
    @Test fun `le meme nom sous un autre numero que celui d'extra n'apparait pas deux fois`() {
        val dossier = tmp.newFolder("cache3")
        java.io.File(dossier, "gp-index.json").writeText("""{"groupes":[{"id":"extra","nom":"Satellites ajoutés à la main","nombre":1,"url":"https://gp.exemple/gp/extra.json"}]}""")
        val src = java.io.File(dossier, "sources").also { it.mkdirs() }
        val temp = "UNNE-1B\n1 98205U 98067A   08264.51782528 -.00002182  00000-0 -11606-4 0  2921\n2 98205  51.6416 247.4627 0006703 130.5360 325.0288 15.72125391563531\n"
        java.io.File(src, "satnogs.txt").writeText(temp)
        java.io.File(src, "extra.txt").writeText(tle("UNNE-1B"))
        val c = Catalogue(dossier, enLigne = false)
        c.choix = Catalogue.Choix(sources = setOf("satnogs", "extra"))
        val l = c.satellites().filter { it.name == "UNNE-1B" }.map { it.catalogNumber }
        assertEquals(listOf(25544), l)
    }
}
