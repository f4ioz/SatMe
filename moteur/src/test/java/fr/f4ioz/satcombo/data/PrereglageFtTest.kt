package fr.f4ioz.satcombo.data

import fr.f4ioz.satcombo.data.PrereglageFt.Prereglage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrereglageFtTest {
    /** RS-44's linear transponder as SatNOGS lists it: uplink 145.935–145.995, downlink 435.640–435.610, inverting. */
    private val rs44 = Transmitter("Mode U/V linear transponder (inverting)", "SSB", 145_935_000L, 145_995_000L, 435_610_000L, 435_640_000L, true, true, "Transponder")
    private val ft4 = PrereglageFt.LIVRES.single { it.id == "rs44-ft4" }

    @Test fun `la montee de RS-44 FT4 se deduit du transpondeur inverseur`() {
        // Downlink 435.611: 1 kHz above the bottom of 30 kHz, so 1/30 of the way: inverted, 1/30 of 60 kHz = 2 kHz under the top of the uplink band.
        val r = PrereglageFt.resout(ft4, listOf(rs44))!!
        assertEquals(145_993_000L, r.monteeHz); assertTrue(r.inverse); assertTrue(r.calculee)
        // Another downlink in the band: the other end of the uplink.
        assertEquals(145_935_000L, PrereglageFt.resout(ft4.copy(descenteHz = 435_640_000L), listOf(rs44))!!.monteeHz)
    }

    @Test fun `sans transpondeur connu la montee n'est pas inventee, une montee tapee passe devant`() {
        assertNull(PrereglageFt.resout(ft4, emptyList()))
        assertNull(PrereglageFt.resout(ft4.copy(descenteHz = 437_000_000L), listOf(rs44)))
        val fm = ft4.copy(monteeHz = 145_850_000L, inverse = false)
        val r = PrereglageFt.resout(fm, listOf(rs44))!!
        assertEquals(145_850_000L, r.monteeHz); assertFalse(r.calculee); assertFalse(r.inverse)
    }

    @Test fun `le mode de la montee est le miroir quand le satellite inverse`() {
        assertEquals("LSB-D", PrereglageFt.modeMontee("USB-D", true))
        assertEquals("USB", PrereglageFt.modeMontee("LSB", true))
        assertEquals("USB-D", PrereglageFt.modeMontee("USB-D", false))
        assertEquals("FM", PrereglageFt.modeMontee("FM", true))
    }

    @Test fun `un preset devient un emetteur de son satellite, les autres satellites n'en ont pas`() {
        val l = PrereglageFt.transmitters(44909, PrereglageFt.fusion(PrereglageFt.Fichier()), listOf(rs44))
        assertEquals(1, l.size)
        val t = l[0]
        assertEquals("FT4 · préréglage", t.description); assertEquals(435_611_000L, t.downlinkLowHz); assertEquals(145_993_000L, t.uplinkLowHz)
        assertTrue(t.invert); assertEquals("USB-D", t.mode); assertFalse(t.isTransponder); assertTrue(PrereglageFt.estPrereglage(t))
        assertTrue(PrereglageFt.transmitters(25544, PrereglageFt.fusion(PrereglageFt.Fichier()), listOf(rs44)).isEmpty())
        assertTrue(PrereglageFt.transmitters(44909, PrereglageFt.fusion(PrereglageFt.Fichier()), emptyList()).isEmpty())
    }

    @Test fun `deux presets du meme mode se numerotent`() {
        val deux = PrereglageFt.fusion(PrereglageFt.Fichier(ajoutes = listOf(ft4.copy(id = "u-2", descenteHz = 435_620_000L, livre = false))))
        val l = PrereglageFt.transmitters(44909, deux, listOf(rs44))
        assertEquals(listOf("FT4 · préréglage 1", "FT4 · préréglage 2"), l.map { it.description })
    }

    @Test fun `le livre se modifie, se supprime et se retablit, les siens s'ajoutent`() {
        val change = ft4.copy(descenteHz = 435_615_000L, note = "décalé")
        val f = PrereglageFt.Fichier(modifies = mapOf("rs44-ft4" to change))
        val m = PrereglageFt.fusion(f).single()
        assertEquals(435_615_000L, m.descenteHz); assertTrue(m.livre); assertTrue(m.modifie)
        assertTrue(PrereglageFt.fusion(PrereglageFt.Fichier(supprimes = setOf("rs44-ft4"))).isEmpty())
        // Put back: the entry is simply no longer in the file.
        assertFalse(PrereglageFt.fusion(PrereglageFt.Fichier()).single().modifie)
        val a = PrereglageFt.fusion(PrereglageFt.Fichier(ajoutes = listOf(Prereglage("u-1", 49069, "LEDSAT", "FT8", 437_200_000L, 145_900_000L, "USB-D"))))
        assertEquals(2, a.size); assertFalse(a[1].livre)
    }

    @Test fun `la validation dit pourquoi`() {
        assertNull(PrereglageFt.verifie(ft4))
        assertNotNull(PrereglageFt.verifie(ft4.copy(mode = "JT65")))
        assertNotNull(PrereglageFt.verifie(ft4.copy(descenteHz = 1_000L)))
        assertNotNull(PrereglageFt.verifie(ft4.copy(monteeHz = 5L)))
        assertNotNull(PrereglageFt.verifie(ft4.copy(modePoste = "AM")))
        assertNotNull(PrereglageFt.verifie(ft4.copy(norad = 0)))
        assertNotNull(PrereglageFt.verifie(ft4.copy(note = "<b>")))
        assertNotNull(PrereglageFt.verifie(ft4.copy(id = "Pas Valide")))
    }

    @Test fun `le fichier se relit tel qu'il a ete ecrit, les lignes fausses sont ecartees`() {
        val f = PrereglageFt.Fichier(
            ajoutes = listOf(Prereglage("u-1", 49069, "LEDSAT", "FT8", 437_200_000L, 145_900_000L, "FM-D", "essai", true)),
            modifies = mapOf("rs44-ft4" to ft4.copy(descenteHz = 435_615_000L, livre = false)), supprimes = setOf("autre"))
        val lu = PrereglageFt.lis(PrereglageFt.json(f))
        assertEquals(f, lu)
        assertTrue(PrereglageFt.lis("n'importe quoi").ajoutes.isEmpty())
        assertTrue(PrereglageFt.lis("""{"ajoutes":[{"id":"x","norad":1,"mode":"JT9","descenteHz":1,"modePoste":"USB"}]}""").ajoutes.isEmpty())
    }

    @Test fun `le transpondeur d'un prereglage est celui qui contient sa descente`() {
        val liste = PrereglageFt.transmitters(44909, listOf(ft4), listOf(rs44))
        val p = liste.single()
        // The preset is a fixed pair, not a band: on its own FT8/FT4 transmitting would take it for an FM satellite.
        assertFalse(p.isTransponder)
        val tp = PrereglageFt.transpondeurDe(p, listOf(p, rs44))
        assertNotNull(tp); assertEquals(145_935_000L, tp!!.uplinkLowHz); assertEquals(145_995_000L, tp.uplinkHighHz); assertTrue(tp.invert)
        // Not a preset, or no transponder around it: nothing.
        assertNull(PrereglageFt.transpondeurDe(rs44, listOf(rs44)))
        assertNull(PrereglageFt.transpondeurDe(p, listOf(p)))
        assertNull(PrereglageFt.transpondeurDe(null, listOf(rs44)))
    }
}
