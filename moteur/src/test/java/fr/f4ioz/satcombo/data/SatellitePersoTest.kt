package fr.f4ioz.satcombo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SatellitePersoTest {
    private val ISS = """ISS (ZARYA)
1 25544U 98067A   08264.51782528 -.00002182  00000-0 -11606-4 0  2927
2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.72125391563537"""

    @Test fun `les frequences se lisent en MHz, virgule ou point, bande comprise`() {
        assertEquals(145_925_000L to 145_925_000L, SatellitePerso.frequence("145.925"))
        assertEquals(436_888_000L to 436_888_000L, SatellitePerso.frequence("436,888"))
        assertEquals(435_800_000L to 436_000_000L, SatellitePerso.frequence("436.000 - 435.800"))
        assertNull(SatellitePerso.frequence("abc")); assertNull(SatellitePerso.frequence("0.5")); assertNull(SatellitePerso.frequence(""))
    }

    @Test fun `les emetteurs tapes sont lus ligne a ligne, les fautes nommees`() {
        val (bons, fautes) = SatellitePerso.lisEmetteurs("""
            # un commentaire
            Relais FM ; 436.888 ; 145.925 ; fm ; 67 
            Balise ; 145.8
            Transpondeur ; 435.800-436.000 ; 145.900-146.000 ; USB ; ; inverse
            Mauvais ; pas-un-nombre
            Sans mode connu ; 437.1 ; ; XYZ
            ; 
        """.trimIndent())
        assertEquals(3, bons.size)
        assertEquals(436_888_000L, bons[0].dlBas); assertEquals(145_925_000L, bons[0].ulBas); assertEquals("FM", bons[0].mode); assertEquals(67.0, bons[0].ctcss!!, 0.01)
        assertNull(bons[1].ulBas)
        assertTrue(bons[2].inverse); assertEquals(435_800_000L, bons[2].dlBas); assertEquals(436_000_000L, bons[2].dlHaut)
        assertTrue(fautes.any { "illisible" in it }); assertTrue(fautes.any { "mode inconnu" in it }); assertEquals(3, fautes.size)
        // The page's box gets the same lines back.
        assertEquals(bons.map { it.copy(nom = it.nom) }, SatellitePerso.lisEmetteurs(SatellitePerso.texteEmetteurs(bons)).first)
    }

    @Test fun `un emetteur devient un Transmitter vivant, transpondeur si bande`() {
        val (bons, _) = SatellitePerso.lisEmetteurs("Relais ; 436.888 ; 145.925 ; FM ; 67\nTrp ; 435.8-436.0 ; 145.9-146.0 ; USB ; ; inv")
        val r = SatellitePerso.transmitter(bons[0]); val t = SatellitePerso.transmitter(bons[1])
        assertTrue(r.alive); assertEquals("Transceiver", r.type); assertTrue("CTCSS 67.0" in r.description)
        assertEquals("Transponder", t.type); assertTrue(t.isTransponder); assertTrue(t.invert)
    }

    @Test fun `les elements d'une entree portent le nom tape`() {
        val e = SatellitePerso.Entree("UNNE-1", 25544, "elements", "", ISS, 0L, emptyList())
        val t = SatellitePerso.elements(e)
        assertNotNull(t); assertEquals("UNNE-1", t!!.name); assertEquals(25544, t.catalogNumber)
        assertNull(SatellitePerso.elements(e.copy(elements = "n'importe quoi")))
        assertNull(SatellitePerso.elements(e.copy(source = "numero", elements = "")))
    }

    @Test fun `le fichier se relit tel qu'il a ete ecrit`() {
        val (em, _) = SatellitePerso.lisEmetteurs("Relais ; 436.888 ; 145.925 ; FM ; 67")
        val l = listOf(SatellitePerso.Entree("UNNE-1", 25544, "elements", "", ISS, 123L, em), SatellitePerso.Entree("Nouveau", 99999, "numero", "", "", 0L, emptyList()))
        assertEquals(l, SatellitePerso.lis(SatellitePerso.json(l)))
        assertTrue(SatellitePerso.lis("pas du json").isEmpty())
    }

    @Test fun `le groupe extra du serveur est lu`() {
        val m = SatellitePerso.lisExtra("""{"version":1,"satellites":[{"norad":98765,"nom":"UNNE-1","emetteurs":[
            {"nom":"FM","dl":436888000,"ul":145925000,"mode":"FM","ctcss":67.0,"baud":null,"inverse":false},
            {"nom":"APRS","dl":145825000,"ul":null,"mode":"AFSK","ctcss":null,"baud":1200,"inverse":false}]}]}""")
        assertEquals(2, m[98765]!!.size)
        assertEquals(145_925_000L, m[98765]!![0].ulBas); assertNull(m[98765]!![1].ulBas); assertFalse(m[98765]!![1].inverse)
        assertTrue(SatellitePerso.lisExtra("n'importe quoi").isEmpty())
    }
}
