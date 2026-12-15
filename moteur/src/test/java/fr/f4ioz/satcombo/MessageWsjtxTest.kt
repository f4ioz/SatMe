/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.data.Adif
import fr.f4ioz.satcombo.data.LogEntry
import fr.f4ioz.satcombo.data.MessageWsjtx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream

/** The datagrams sent to the log programs, read back field by field as their format says. */
class MessageWsjtxTest {

    private fun lit(b: ByteArray) = DataInputStream(ByteArrayInputStream(b))
    private fun DataInputStream.texte(): String { val n = readInt(); return String(readNBytes(n), Charsets.UTF_8) }
    private fun DataInputStream.entete(type: Int) {
        assertEquals(0xADBCCBDA.toInt(), readInt()); assertEquals(3, readInt()); assertEquals(type, readInt()); assertEquals("SatMe", texte())
    }

    // 2026-11-20 07:15:30 UTC.
    private val quand = 1_795_158_930_000L
    private val qso = LogEntry(timeMs = quand, satName = "SO-50", catnum = 27607, azimuthDeg = 0.0, elevationDeg = 0.0, myLocator = "JN18fs",
        callsign = "f5abc", theirLocator = "JN03", note = "merci", nom = "Jean", mode = "FM", rstSent = "59", rstRcvd = "57", uplinkMhz = 145.850)

    @Test fun `le battement dit le schema et la version`() {
        val d = lit(MessageWsjtx.battement("2026.11.9"))
        d.entete(0); assertEquals(3, d.readInt()); assertEquals("2026.11.9", d.texte()); assertEquals("", d.texte()); assertEquals(0, d.available())
    }

    @Test fun `le contact part champ par champ`() {
        val d = lit(MessageWsjtx.qso(qso, "F4IOZ", 145_850_000L, "SAT"))
        d.entete(5)
        // 2026-11-20 is Julian day 2 461 365; 07:15:30 is 26 130 000 ms after midnight; 1 marks UTC.
        assertEquals(2_461_365L, d.readLong()); assertEquals(26_130_000, d.readInt()); assertEquals(1, d.readByte().toInt())
        assertEquals("F5ABC", d.texte()); assertEquals("JN03", d.texte()); assertEquals(145_850_000L, d.readLong())
        assertEquals("FM", d.texte()); assertEquals("59", d.texte()); assertEquals("57", d.texte())
        assertEquals("", d.texte()); assertEquals("merci", d.texte()); assertEquals("Jean", d.texte())
        assertEquals(2_461_365L, d.readLong()); assertEquals(26_130_000, d.readInt()); assertEquals(1, d.readByte().toInt())
        assertEquals("F4IOZ", d.texte()); assertEquals("F4IOZ", d.texte()); assertEquals("JN18FS", d.texte())
        assertEquals("", d.texte()); assertEquals("", d.texte()); assertEquals("SAT", d.texte())
        // Terrestrial or unknown satellite: the three satellite strings are empty.
        assertEquals("", d.texte()); assertEquals("", d.texte()); assertEquals("", d.texte())
        assertEquals(0, d.available())
    }

    @Test fun `la fiche ADIF part avec son en-tete`() {
        val d = lit(MessageWsjtx.adif("<CALL:5>F5ABC <EOR>", "2026.11.9"))
        d.entete(12)
        val t = d.texte()
        assertTrue(t, t.contains("<adif_ver:5>3.1.4") && t.contains("<programid:5>SatMe") && t.contains("<programversion:9>2026.11.9"))
        assertTrue(t, t.indexOf("<EOH>") < t.indexOf("<CALL:5>F5ABC") && t.trimEnd().endsWith("<EOR>"))
        assertEquals(0, d.available())
    }

    @Test fun `la cible se lit avec ou sans port`() {
        assertEquals("127.0.0.1" to 2237, MessageWsjtx.cible(""))
        assertEquals("192.168.0.20" to 2237, MessageWsjtx.cible(" 192.168.0.20 "))
        assertEquals("carnet.local" to 2333, MessageWsjtx.cible("carnet.local:2333"))
        for (x in listOf("hôte:2237", "a b", "pc:0", "pc:70000", "pc:abc", ":2237")) assertNull(x, MessageWsjtx.cible(x))
    }

    @Test fun `le contact satellite porte le nom le mode et la frequence de reception`() {
        val d = lit(MessageWsjtx.qso(qso, "F4IOZ", 145_850_000L, "SAT", "ARISS", "V/U", 436.795))
        d.entete(5); d.readLong(); d.readInt(); d.readByte()
        repeat(2) { d.texte() }; d.readLong(); repeat(6) { d.texte() }; d.readLong(); d.readInt(); d.readByte()
        repeat(3) { d.texte() }; d.texte(); d.texte(); assertEquals("SAT", d.texte())
        assertEquals("ARISS", d.texte()); assertEquals("V/U", d.texte()); assertEquals("436.795000", d.texte()); assertEquals(0, d.available())
    }

    @Test fun `la fiche ADIF suit l option noms LoTW`() {
        val iss = qso.copy(satName = "ISS", uplinkMhz = 145.990, downlinkMhz = 437.800)
        val avec = Adif.enregistrement(iss, "F4IOZ", "F4IOZ", true); val sans = Adif.enregistrement(iss, "F4IOZ", "F4IOZ", false)
        assertTrue(avec, avec.contains("<SAT_NAME:5>ARISS") && avec.contains("<SAT_MODE:3>V/U"))
        assertTrue(sans, sans.contains("<SAT_NAME:3>ISS") && sans.contains("<SAT_MODE:3>V/U"))
    }

    @Test fun `le mode satellite vient des bandes de montee et de descente`() {
        for ((m, up, down) in listOf(Triple("U/V", 435.640, 145.965), Triple("V/U", 145.850, 436.795), Triple("L/U", 1269.5, 436.5),
            Triple("S/X", 2400.2, 10489.6), Triple("H/V", 21.2, 145.9), Triple("U/S", 435.3, 2401.5), Triple("K/K", 24048.0, 24048.0))) {
            assertEquals(m, Adif.satMode(up, down))
        }
        assertEquals("", Adif.satMode(0.0, 436.795)); assertEquals("", Adif.satMode(14.074, 14.074))
    }
}
