/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.data

import fr.f4ioz.satcombo.domain.ModifEnvoi
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The five optional fields of the listening logbook (2026-11-08: TellusMe's Carnet, shared with SatMe-PC): a station heard
 * (SWL=Y), the end of a contact, the power, where the contact came from, the recording it belongs to. An older file reads as
 * it is, what SatMe-PC writes does not change, an « entendu » never reaches an online upload. Fictitious contacts only.
 */
class CarnetEcouteTest {
    private val t0 = 1_794_000_000_000L
    private fun tmp() = java.io.File.createTempFile("qso_log", ".json").apply { deleteOnExit() }

    private fun hf(c: String = "OK1XXW", t: Long = t0) = LogEntry(t, "", 0, 0.0, -1.0, myLocator = "JN18FS", callsign = c,
        theirLocator = "JO70", mode = "CW", rstSent = "599", rstRcvd = "579", downlinkMhz = 7.0253, uplinkMhz = 7.0253, nom = "Petr")

    private fun ecoute() = hf().copy(swl = true, rstSent = "", finMs = t0 + 180_000, puissanceW = 0.0, origine = "texte-cw", enreg = "20261108-183900-40m.opus@372")

    @Test fun `un ancien carnet se relit tel quel et se reecrit sans cle nouvelle`() {
        val f = tmp()
        f.writeText("""[{"t":$t0,"s":"","c":0,"az":0,"el":-1,"n":"x","ml":"JN18FS","cs":"F5ZZZ","tl":"","mg":"","md":"SSB","rs":"59","rr":"59","dl":7.074,"ul":7.074,"ev":0,"lo":"","nm":"","qt":"","em":""}]""")
        val e = LogStore(f).load().single()
        assertFalse(e.swl); assertEquals(0L, e.finMs); assertEquals(0.0, e.puissanceW, 0.0); assertEquals("", e.origine); assertEquals("", e.enreg)
        LogStore(f).save(listOf(e))
        val o = JSONArray(f.readText()).getJSONObject(0)
        for (k in listOf("sw", "fin", "pw", "or", "en")) assertFalse(k, o.has(k))
    }

    @Test fun `les cinq champs survivent au disque`() {
        val f = tmp()
        val e = ecoute().copy(puissanceW = 10.0)
        LogStore(f).save(listOf(e, hf(t = t0 - 60_000)))
        val l = LogStore(f).load()
        assertEquals(e, l[0])
        assertEquals(hf(t = t0 - 60_000), l[1])
    }

    @Test fun `l-adif dit entendu, fin, puissance, origine et enregistrement`() {
        val a = Adif.export(listOf(ecoute().copy(puissanceW = 10.0)), "F4XXX")
        assertTrue(a.contains("<SWL:1>Y"))
        assertFalse("pas de report envoyé pour un entendu", a.contains("RST_SENT"))
        assertTrue(a.contains("<RST_RCVD:3>579"))
        assertTrue(a.contains("<QSO_DATE_OFF:8>") && a.contains("<TIME_OFF:6>"))
        assertTrue(a.contains("<TX_PWR:2>10"))
        assertTrue(a.contains("<APP_TELLUSME_ORIGINE:8>texte-cw"))
        assertTrue(a.contains("<APP_TELLUSME_ENREG:28>20261108-183900-40m.opus@372"))
        // A contact of before: none of them.
        val b = Adif.export(listOf(hf()), "F4XXX")
        for (t in listOf("SWL", "TIME_OFF", "QSO_DATE_OFF", "TX_PWR", "APP_TELLUSME")) assertFalse(t, b.contains(t))
        assertTrue(b.contains("<RST_SENT:3>599"))
    }

    @Test fun `un entendu ne part jamais en ligne`() {
        // Every upload (Wavelog, QRZ, the site) builds its record with Adif.enregistrement: nothing for a station only heard.
        assertEquals("", Adif.enregistrement(ecoute(), "F4XXX"))
        assertTrue(Adif.enregistrement(ecoute().copy(swl = false), "F4XXX").contains("<CALL:6>OK1XXW"))
        // The file export keeps it (it is the operator's own file).
        assertTrue(Adif.export(listOf(ecoute()), "F4XXX").contains("<CALL:6>OK1XXW"))
        // And the « modified since the upload » check sees nothing to compare.
        assertTrue(ModifEnvoi.empreinte(ecoute()).isEmpty())
    }

    @Test fun `aller-retour adif sans perte`() {
        val l = listOf(ecoute().copy(puissanceW = 12.5), hf(c = "PY2XXH", t = t0 - 3_600_000).copy(mode = "FT8", rstSent = "-12", rstRcvd = "-10",
            downlinkMhz = 14.07524, uplinkMhz = 14.07524, theirLocator = "GG66", qth = "São Paulo", nom = "Paulo", finMs = t0 - 3_600_000 + 165_000, origine = "ft8"),
            hf(c = "LU5XXQ", t = t0 - 7_200_000).copy(mode = "FT4", rstSent = "-16", rstRcvd = "-18", downlinkMhz = 14.08, uplinkMhz = 14.08),
            hf(c = "EA5XXF", t = t0 - 9_000_000).copy(mode = "USB", rstSent = "59", rstRcvd = "57", downlinkMhz = 14.2, uplinkMhz = 14.2))
        val r = AdifImport.entrees(Adif.export(l, "F4XXX"))
        assertEquals(4, r.lus); assertEquals(0, r.sansIndicatif + r.sansDate)
        for ((a, b) in l.zip(r.entrees)) {
            assertEquals(a.callsign, b.callsign); assertEquals(a.timeMs / 1000, b.timeMs / 1000); assertEquals(a.finMs / 1000, b.finMs / 1000)
            assertEquals(a.swl, b.swl); assertEquals(a.puissanceW, b.puissanceW, 0.01); assertEquals(a.origine, b.origine); assertEquals(a.enreg, b.enreg)
            assertEquals(a.downlinkMhz, b.downlinkMhz, 1e-6); assertEquals(a.theirLocator, b.theirLocator); assertEquals(a.nom, b.nom); assertEquals(a.qth, b.qth)
            assertEquals(Adif.modeOf(a.mode), Adif.modeOf(b.mode)); assertEquals(a.rstRcvd, b.rstRcvd)
            if (!a.swl) assertEquals(a.rstSent, b.rstSent)
        }
        // FT4 is MFSK/FT4 in the file and comes back as FT4; USB as SSB/USB, back as USB.
        assertEquals("FT4", r.entrees[2].mode); assertEquals("USB", r.entrees[3].mode)
        // « São Paulo » is 10 UTF-8 bytes: the field after it is read whole (ADIF counts bytes).
        assertEquals("São Paulo", r.entrees[1].qth); assertEquals("ft8", r.entrees[1].origine)
    }

    @Test fun `l-import d-un autre logiciel est tolerant`() {
        val t = "Export\n<EOH>\n<CALL:5>F5ZZZ<QSO_DATE:8>20261108<TIME_ON:4>1813<BAND:3>40m<MODE:2>CW<FREQ:5>7.012<TX_PWR:4>100W<EOR>\n" +
            "<CALL:0><QSO_DATE:8>20261108<TIME_ON:4>1814<EOR>\n<CALL:5>F6ZZZ<QSO_DATE:3>abc<EOR>\n"
        val r = AdifImport.entrees(t)
        assertEquals(3, r.lus); assertEquals(1, r.sansIndicatif); assertEquals(1, r.sansDate)
        val e = r.entrees.single()
        assertEquals("F5ZZZ", e.callsign); assertEquals(7.012, e.downlinkMhz, 1e-9); assertEquals(100.0, e.puissanceW, 0.0); assertFalse(e.swl); assertEquals(0L, e.finMs)
    }
}
