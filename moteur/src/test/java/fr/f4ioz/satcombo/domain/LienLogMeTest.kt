/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LienLogMeTest {

    @Test
    fun la_racine_du_carnet() {
        assertEquals("https://log.example.org", LienLogMe.base("https://log.example.org/"))
        assertEquals("https://log.example.org", LienLogMe.base(" https://log.example.org/index.php/api/ "))
        assertEquals("http://127.0.0.1:8097", LienLogMe.base("http://127.0.0.1:8097/index.php"))
        assertEquals("https://h.org/wavelog", LienLogMe.base("https://h.org/wavelog/api"))
        assertEquals("", LienLogMe.base("ftp://h.org"))
        assertEquals("", LienLogMe.base(""))
    }

    @Test
    fun seul_un_logme_se_dit_logme() {
        assertTrue(LienLogMe.estLogMe("""{"status":"ok","version":"2.5.1","program":"LogMe","logme_version":"1.8"}"""))
        assertFalse(LienLogMe.estLogMe("""{"status":"ok","version":"2.5.1"}"""))
        assertFalse(LienLogMe.estLogMe("HTTP 401 missing or invalid api key"))
        assertFalse(LienLogMe.estLogMe(""))
    }

    @Test
    fun les_frequences_du_ciel_et_les_champs_vides_omis() {
        // SO-50: uplink 145.850, downlink 436.795 (sky, Doppler included), never an IF.
        val c = LienLogMe.contexte("SO-50", 436_795_000L, 145_850_000L, "jn18fs")
        assertEquals("SO-50", c["SAT_NAME"]); assertEquals("SAT", c["PROP_MODE"]); assertEquals("V/U", c["SAT_MODE"])
        assertEquals("145.850000", c["FREQ"]); assertEquals("2m", c["BAND"])
        assertEquals("436.795000", c["FREQ_RX"]); assertEquals("70cm", c["BAND_RX"])
        assertEquals("JN18FS", c["MY_GRIDSQUARE"])
        // Receive only (no uplink): no FREQ, BAND nor SAT_MODE invented.
        val r = LienLogMe.contexte("ISS (ZARYA)", 145_800_000L, null, "")
        assertEquals("ARISS", r["SAT_NAME"])
        assertFalse(r.containsKey("FREQ")); assertFalse(r.containsKey("BAND")); assertFalse(r.containsKey("SAT_MODE"))
        assertFalse(r.containsKey("MY_GRIDSQUARE"))
        // QO-100 in the sky: 2,4 GHz up, 10,489 GHz down.
        val q = LienLogMe.contexte("QO-100", 10_489_750_000L, 2_400_250_000L, "JN18")
        assertEquals("S/X", q["SAT_MODE"]); assertEquals("2400.250000", q["FREQ"]); assertEquals("10489.750000", q["FREQ_RX"])
        assertEquals("13cm", q["BAND"]); assertEquals("3cm", q["BAND_RX"])
        // No satellite followed: no SAT_NAME nor PROP_MODE.
        assertTrue(LienLogMe.contexte(null, null, null, "").isEmpty())
    }

    @Test
    fun l_adresse_echappee() {
        val u = LienLogMe.adresse("http://127.0.0.1:8097/", linkedMapOf("CALL" to "EA0XYZ/P", "GRIDSQUARE" to "", "RST_RCVD" to "-12",
            "COMMENT" to "a&b=c d", "NAME" to null, "SAT_NAME" to "SAUDISAT 1C"))
        assertEquals("http://127.0.0.1:8097/?qso&CALL=EA0XYZ%2FP&RST_RCVD=-12&COMMENT=a%26b%3Dc%20d&SAT_NAME=SAUDISAT%201C", u)
        assertEquals(64, LienLogMe.adresse("http://h", mapOf("COMMENT" to "x".repeat(100))).substringAfter("COMMENT=").length)
        assertEquals("", LienLogMe.adresse("", mapOf("CALL" to "F0AAA")))
    }

    @Test
    fun la_cadence_de_lecture() {
        val t = 10_000_000L
        assertTrue(LienLogMe.aLire(t, 0L, false))
        assertFalse(LienLogMe.aLire(t, t - 24_000L, true))
        assertTrue(LienLogMe.aLire(t, t - 25_000L, true))
        assertFalse(LienLogMe.aLire(t, t - 60_000L, false))
        assertTrue(LienLogMe.aLire(t, t - 300_000L, false))
        assertTrue(LienLogMe.aLire(t, t + 5_000L, false))
    }
}
