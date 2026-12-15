/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FusionQsoNumeriqueTest {
    private fun e(t: Long, call: String, mode: String = "FT4", cat: Int = 44909, loc: String = "", rs: String = "", rr: String = "", lo: String = "") =
        LogEntry(timeMs = t, satName = "RS-44", catnum = cat, azimuthDeg = 0.0, elevationDeg = 0.0, callsign = call, theirLocator = loc,
            rstSent = rs, rstRcvd = rr, mode = mode, locatorOrigine = lo)

    // MM9SQL, RS-44, 17/11/2026: our RR73 went out twice (he repeated his R-02), 44 s apart.
    private val premier = e(1794929136111, "MM9SQL", loc = "IO87", rs = "-06", rr = "-02", lo = "SAISI")
    private val second = e(1794929180581, "MM9SQL", loc = "IO87", rs = "-04", rr = "-02", lo = "FT4/FT8 (autre message)")

    @Test fun le_meme_qso_envoye_deux_fois_n_est_note_qu_une_fois() {
        val d = FusionQsoNumerique.doublonDe(listOf(premier), second)
        assertEquals(premier, d)
        assertEquals(premier, FusionQsoNumerique.fusionne(premier, second))   // the entry already there is the reference
    }

    @Test fun les_champs_vides_sont_completes() {
        val vide = e(1794929136111, "MM9SQL", rr = "-02")
        val f = FusionQsoNumerique.fusionne(vide, second)
        assertEquals("IO87", f.theirLocator); assertEquals("-04", f.rstSent); assertEquals("-02", f.rstRcvd); assertEquals(1794929136111, f.timeMs)
    }

    @Test fun une_autre_station_entre_deux_fait_deux_contacts() {
        assertNull(FusionQsoNumerique.doublonDe(listOf(e(1794929160000, "EI3FW"), premier), second))
    }

    @Test fun trop_loin_autre_mode_ou_autre_satellite_ne_fusionnent_pas() {
        assertNull(FusionQsoNumerique.doublonDe(listOf(premier), second.copy(timeMs = premier.timeMs + 11 * 60_000L)))
        assertNull(FusionQsoNumerique.doublonDe(listOf(premier), second.copy(mode = "FT8")))
        assertNull(FusionQsoNumerique.doublonDe(listOf(premier), second.copy(catnum = 24278)))
        assertNull(FusionQsoNumerique.doublonDe(listOf(premier), second.copy(mode = "USB")))
    }
}
