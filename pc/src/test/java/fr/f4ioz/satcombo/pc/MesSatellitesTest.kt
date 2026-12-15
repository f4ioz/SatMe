package fr.f4ioz.satcombo.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MesSatellitesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val ISS = """ISS (ZARYA)
1 25544U 98067A   08264.51782528 -.00002182  00000-0 -11606-4 0  2927
2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.72125391563537"""

    @Test fun `un satellite tape a la main entre dans le catalogue avec ses emetteurs`() {
        val c = Catalogue(tmp.newFolder("cache"), enLigne = false)
        assertNull(c.satellites().firstOrNull { it.name == "UNNE-1" })
        val r = c.mes.ajoute("UNNE-1", null, "elements", ISS, "", "Relais FM ; 436.888 ; 145.925 ; FM ; 67\nAPRS ; 145.825 ; ; AFSK")
        assertNull(r.erreur, r.erreur)
        val s = c.satellites().firstOrNull { it.name == "UNNE-1" }
        assertNotNull(s); assertEquals(25544, s!!.catalogNumber)
        // Its transmitters are the ones typed (no network: SatNOGS adds none).
        val e = c.emetteurs(25544)
        assertEquals(2, e.size); assertEquals(436_888_000L, e[0].downlinkLowHz); assertEquals(145_925_000L, e[0].uplinkLowHz)
        assertTrue(c.emetteursConnus().containsKey(25544))
        // Kept on disk: a new catalogue finds it again.
        assertEquals("UNNE-1", Catalogue(tmp.root.resolve("cache"), enLigne = false).satellites().first { it.catalogNumber == 25544 }.name)
        assertTrue(c.mes.supprime(25544)); assertTrue(c.satellites().none { it.name == "UNNE-1" })
    }

    @Test fun `les refus disent pourquoi`() {
        val c = Catalogue(tmp.newFolder("cache2"), enLigne = false)
        assertTrue(c.mes.ajoute("X", null, "elements", "n'importe quoi", "", "").erreur!!.contains("illisibles"))
        assertTrue(c.mes.ajoute("X", 12345, "elements", ISS, "", "").erreur!!.contains("12345"))
        assertTrue(c.mes.ajoute("X", null, "elements", ISS, "", "mauvais ; pas-un-nombre").erreur!!.contains("émetteurs"))
        assertTrue(c.mes.ajoute("X", null, "url", "", "https://celestrak.org/x", "").erreur!!.contains("CelesTrak"))
        assertTrue(c.mes.ajoute("", 99999, "numero", "", "", "").erreur!!.contains("nom"))
        assertTrue(c.mes.toutes().isEmpty())
    }

    @Test fun `par numero sans reponse du serveur, l'entree et ses emetteurs sont gardes sans elements`() {
        val c = Catalogue(tmp.newFolder("cache3"), enLigne = false)
        val r = c.mes.ajoute("UNNE-1B", 99999, "numero", "", "", "Relais ; 436.888 ; 145.925 ; FM")
        assertNull(r.erreur); assertTrue(r.dit.contains("pas (encore)"))
        assertEquals(1, c.mes.toutes().size); assertTrue(c.satellites().none { it.name == "UNNE-1B" })
        assertEquals(1, c.emetteurs(99999).size)
    }

    @Test fun `les emetteurs du groupe extra du serveur s'ajoutent`() {
        val dossier = tmp.newFolder("cache4")
        java.io.File(dossier, "extra-emetteurs.json").writeText("""{"version":1,"satellites":[{"norad":98765,"nom":"X","emetteurs":[{"nom":"FM","dl":436888000,"ul":145925000,"mode":"FM","ctcss":67.0,"baud":null,"inverse":false}]}]}""")
        val c = Catalogue(dossier, enLigne = false)
        assertEquals(1, c.emetteurs(98765).size); assertEquals(436_888_000L, c.emetteurs(98765)[0].downlinkLowHz)
    }
}
