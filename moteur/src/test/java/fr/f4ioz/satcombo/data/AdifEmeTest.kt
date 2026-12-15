package fr.f4ioz.satcombo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdifEmeTest {
    private fun eme() = LogEntry(timeMs = 1_794_000_000_000L, satName = "", catnum = 0, azimuthDeg = 0.0, elevationDeg = 0.0, myLocator = "JN18",
        callsign = "K1JT", theirLocator = "FN20", mode = "JT65", rstSent = "O", rstRcvd = "RO", downlinkMhz = 144.125, uplinkMhz = 144.125, propMode = "EME")

    @Test fun un_contact_eme_est_ecrit_avec_prop_mode_eme_et_sans_sat_name() {
        val out = Adif.export(listOf(eme()), "F4XXX")
        assertTrue(out, out.contains("<PROP_MODE:3>EME"))
        assertFalse(out.contains("SAT_NAME"))
        assertTrue(out.contains("<MODE:4>JT65"))
    }

    @Test fun le_prop_mode_fait_l_aller_retour_par_l_adif_et_par_le_fichier() {
        val out = Adif.export(listOf(eme()), "F4XXX")
        val lus = AdifImport.entrees(out).entrees
        assertEquals(1, lus.size)
        assertEquals("EME", lus[0].propMode)
        // And the log's own file keeps it.
        val dir = java.nio.file.Files.createTempDirectory("eme").toFile()
        val f = java.io.File(dir, "log.json")
        val store = LogStore(f)
        store.save(listOf(eme()))
        assertEquals("EME", store.load()[0].propMode)
    }

    @Test fun un_contact_satellite_garde_prop_mode_sat() {
        val s = eme().copy(satName = "AO-7", propMode = "")
        val out = Adif.export(listOf(s), "F4XXX")
        assertTrue(out.contains("<PROP_MODE:3>SAT"))
    }
}
