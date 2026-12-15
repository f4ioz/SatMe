package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.PrereglageFt
import fr.f4ioz.satcombo.data.Transmitter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrereglagesFtPcTest {
    @get:Rule val tmp = TemporaryFolder()

    private val rs44 = Transmitter("Mode U/V linear transponder (inverting)", "SSB", 145_935_000L, 145_995_000L, 435_610_000L, 435_640_000L, true, true, "Transponder")

    @Test fun `RS-44 FT4 est livre, modifiable, duplicable, supprimable et retablissable`() {
        val m = PrereglagesFtPc(tmp.newFolder("a"))
        val l = m.toutes(); assertEquals(1, l.size); assertTrue(l[0].livre); assertEquals(435_611_000L, l[0].descenteHz)
        // Changed: kept apart, shown as modified; the original value comes back with « rétablir ».
        assertNull(m.enregistre(l[0].copy(descenteHz = 435_615_000L, note = "décalée")))
        assertEquals(435_615_000L, m.trouve("rs44-ft4")!!.descenteHz); assertTrue(m.trouve("rs44-ft4")!!.modifie)
        assertTrue(m.retablis("rs44-ft4")); assertEquals(435_611_000L, m.trouve("rs44-ft4")!!.descenteHz); assertFalse(m.trouve("rs44-ft4")!!.modifie)
        // Copied: an own preset, then removed; the delivered one removed and put back.
        val n = m.duplique("rs44-ft4")!!
        assertEquals(2, m.toutes().size); assertFalse(m.trouve(n)!!.livre)
        assertTrue(m.supprime(n)); assertEquals(1, m.toutes().size)
        assertTrue(m.supprime("rs44-ft4")); assertTrue(m.toutes().isEmpty())
        assertTrue(m.retablis("rs44-ft4")); assertEquals(1, m.toutes().size)
        assertFalse(m.retablis("u-inconnu")); assertFalse(m.supprime("u-inconnu"))
    }

    @Test fun `un preset a soi s'ajoute, se corrige, est refuse quand il est faux, et reste sur le disque`() {
        val dossier = tmp.newFolder("b")
        val m = PrereglagesFtPc(dossier)
        val p = PrereglageFt.Prereglage("", 49069, "LEDSAT", "FT8", 437_200_000L, 145_900_000L, "USB-D")
        assertNull(m.enregistre(p)); val id = m.toutes().last().id
        assertTrue(id.startsWith("u-")); assertEquals(2, m.toutes().size)
        assertNull(m.enregistre(m.trouve(id)!!.copy(note = "corrigé"))); assertEquals("corrigé", m.trouve(id)!!.note); assertEquals(2, m.toutes().size)
        assertNotNull(m.enregistre(p.copy(id = "u-x", mode = "JT65")))
        assertEquals("corrigé", PrereglagesFtPc(dossier).trouve(id)!!.note)
    }

    @Test fun `le catalogue donne le preset comme emetteur de son satellite, avec la montee deduite`() {
        val dossier = tmp.newFolder("c")
        java.io.File(dossier, "emetteurs").mkdirs()
        // SatNOGS' transmitters as kept on disk for RS-44 (no network: Catalogue is offline).
        java.io.File(dossier, "emetteurs/44909.json").writeText("""[{"description":"Mode U/V linear transponder (inverting)","mode":"SSB","uplink_low":145935000,"uplink_high":145995000,"downlink_low":435610000,"downlink_high":435640000,"invert":true,"alive":true,"type":"Transponder"}]""")
        val c = Catalogue(dossier, enLigne = false)
        c.emetteurs(44909)
        val l = c.emetteurs(44909)
        val t = l.first { PrereglageFt.estPrereglage(it) }
        assertEquals("FT4 · préréglage", t.description); assertEquals(435_611_000L, t.downlinkLowHz); assertEquals(145_993_000L, t.uplinkLowHz); assertTrue(t.invert)
        // After the satellite's own transmitters: the first of the list is what a satellite followed starts on, and the log's frequency.
        assertTrue(l.indexOf(t) > l.indexOfFirst { it.isTransponder })
        assertTrue(!PrereglageFt.estPrereglage(l.first()))
        assertTrue(c.emetteurs(25544).none { PrereglageFt.estPrereglage(it) })
    }
}
