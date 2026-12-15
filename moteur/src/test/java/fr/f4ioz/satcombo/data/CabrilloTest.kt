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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Cabrillo export. Fictitious contacts only. */
class CabrilloTest {

    // 2026-09-21 19:33:20 UTC
    private val t0 = 1_790_019_200_000L

    private fun base(c: String = "F5ZZZ", t: Long = t0) =
        LogEntry(t, "SO-50", 27607, 100.0, 20.0, myLocator = "JN18FS", callsign = c, theirLocator = "JN03AB",
            mode = "FM", uplinkMhz = 145.850, downlinkMhz = 436.795)

    @Test
    fun `a satellite contact gives its uplink band, the squares as exchange and the default report`() {
        assertEquals("QSO: 144 FM 2026-09-21 1933 F4XYZ 59 JN18 F5ZZZ 59 JN03", Cabrillo.ligne(base(), "f4xyz"))
    }

    @Test
    fun `frequency column is kHz on HF and the band name above 30 MHz`() {
        assertEquals("14074", Cabrillo.frequence(14.074))
        assertEquals("7030", Cabrillo.frequence(7.0301))
        assertEquals("50", Cabrillo.frequence(50.313))
        assertEquals("144", Cabrillo.frequence(145.9))
        assertEquals("432", Cabrillo.frequence(435.1))
        assertEquals("1.2G", Cabrillo.frequence(1267.0))
        assertEquals("2.3G", Cabrillo.frequence(2400.25))
        assertEquals("10G", Cabrillo.frequence(10489.75))
        assertEquals("0", Cabrillo.frequence(0.0))
    }

    @Test
    fun `mode column follows the Cabrillo five`() {
        assertEquals("CW", Cabrillo.mode("CW"))
        assertEquals("PH", Cabrillo.mode("USB"))
        assertEquals("PH", Cabrillo.mode("LSB"))
        assertEquals("FM", Cabrillo.mode("FM"))
        assertEquals("RY", Cabrillo.mode("RTTY"))
        assertEquals("DG", Cabrillo.mode("FT4"))
        assertEquals("DG", Cabrillo.mode("FT8"))
        assertEquals("PH", Cabrillo.mode(""))
    }

    @Test
    fun `a contest exchange replaces the square, serial padded to three digits`() {
        val e = base().copy(mode = "CW", rstSent = "579", rstRcvd = "", stx = 7, srx = 123, stxString = "JN18", srxString = "IO91 UK")
        assertEquals("QSO: 144 CW 2026-09-21 1933 F4XYZ 579 007 JN18 F5ZZZ 599 123 IO91 UK", Cabrillo.ligne(e, "F4XYZ"))
    }

    @Test
    fun `downlink is used when no uplink is known, and the contact's own station callsign wins`() {
        val e = base().copy(uplinkMhz = 0.0, stationCallsign = "f4xyz/p", mode = "USB", rstSent = "57", rstRcvd = "55")
        assertEquals("QSO: 432 PH 2026-09-21 1933 F4XYZ/P 57 JN18 F5ZZZ 55 JN03", Cabrillo.ligne(e, "F4XYZ"))
    }

    @Test
    fun `listening entries and entries without callsign never go out`() {
        assertNull(Cabrillo.ligne(base().copy(swl = true), "F4XYZ"))
        assertNull(Cabrillo.ligne(base(c = " "), "F4XYZ"))
    }

    @Test
    fun `a report with a space stays one column`() {
        val l = Cabrillo.ligne(base().copy(rstSent = "5 9"), "F4XYZ")!!
        assertEquals(10, l.removePrefix("QSO: ").split(" ").size)
    }

    @Test
    fun `the file is framed, sorted by time, CRLF, with the contest and the grid`() {
        val f = Cabrillo.export(listOf(base("F5BBB", t0 + 120_000), base("F5AAA", t0), base().copy(swl = true)),
            Cabrillo.Entete("f4xyz", "ARRL-FD", creePar = "SatMe-PC test"))
        val l = f.split("\r\n")
        assertEquals("START-OF-LOG: 3.0", l.first())
        assertEquals("", l.last())
        assertEquals("END-OF-LOG:", l[l.size - 2])
        assertFalse(f.replace("\r\n", "").contains('\n'))
        assertTrue(l.contains("CONTEST: ARRL-FD"))
        assertTrue(l.contains("CALLSIGN: F4XYZ"))
        assertTrue(l.contains("CREATED-BY: SatMe-PC test"))
        assertTrue(l.contains("CATEGORY-MODE: FM"))
        assertTrue(l.contains("GRID-LOCATOR: JN18FS"))
        assertTrue(l.contains("OPERATORS: F4XYZ"))
        val qso = l.filter { it.startsWith("QSO: ") }
        assertEquals(2, qso.size)
        assertTrue(qso[0].contains(" F5AAA ")); assertTrue(qso[1].contains(" F5BBB "))
        assertTrue(qso[1].contains(" 1935 "))
        assertFalse(f.contains("SOAPBOX"))
    }

    @Test
    fun `the contest comes from the contacts when they share one, modes mixed are said`() {
        val a = base("F5AAA").copy(contestId = "REF-SSB"); val b = base("F5BBB", t0 + 60_000).copy(contestId = "REF-SSB", mode = "USB")
        val f = Cabrillo.export(listOf(a, b), Cabrillo.Entete("F4XYZ"))
        assertTrue(f.contains("CONTEST: REF-SSB\r\n"))
        assertTrue(f.contains("CATEGORY-MODE: MIXED\r\n"))
        val g = Cabrillo.export(listOf(a, b.copy(contestId = "AUTRE")), Cabrillo.Entete("F4XYZ"))
        assertTrue(g.contains("CONTEST: \r\n"))
    }

    @Test
    fun `contacts without the exchange received are counted and said`() {
        val l = listOf(base(), base("F5BBB", t0 + 60_000).copy(theirLocator = ""), base("F5CCC", t0 + 90_000).copy(theirLocator = "", srx = 4))
        assertEquals(1, Cabrillo.sansEchange(l))
        val f = Cabrillo.export(l, Cabrillo.Entete("F4XYZ", "TEST"))
        assertTrue(f.contains("SOAPBOX: 1 QSO without the exchange received"))
        assertTrue(f.contains("QSO: 144 FM 2026-09-21 1934 F4XYZ 59 JN18 F5BBB 59\r\n"))
    }

    @Test
    fun `an empty log still gives a valid frame`() {
        val f = Cabrillo.export(emptyList(), Cabrillo.Entete("F4XYZ", "TEST", locator = "jn18fs"))
        assertTrue(f.startsWith("START-OF-LOG: 3.0\r\n")); assertTrue(f.endsWith("END-OF-LOG:\r\n"))
        assertTrue(f.contains("GRID-LOCATOR: JN18FS\r\n"))
        assertFalse(f.contains("QSO:"))
    }
}
