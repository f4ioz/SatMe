/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.data

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.time.Instant
import java.time.ZoneOffset

/**
 * The datagrams a logging program expects from WSJT-X (its public « network
 * message » format: big-endian, a magic number, a schema, a type, the
 * sender's name, then the fields): SatMe announces itself, and hands over
 * each contact logged, once as fields (type 5) and once as an ADIF record
 * (type 12) — log programs read one or the other.
 */
object MessageWsjtx {
    const val PORT = 2237
    const val MAGIQUE = 0xADBCCBDA.toInt()
    const val SCHEMA = 3
    const val NOM = "SatMe"
    const val BATTEMENT = 0
    const val QSO = 5
    const val FERME = 6
    const val ADIF = 12
    /** Days between the Julian day count and 1970-01-01. */
    private const val JULIEN_1970 = 2_440_588L

    private class Paquet(type: Int) {
        private val octets = ByteArrayOutputStream(256)
        private val s = DataOutputStream(octets)
        init { s.writeInt(MAGIQUE); s.writeInt(SCHEMA); s.writeInt(type); texte(NOM) }
        fun entier(v: Int) = apply { s.writeInt(v) }
        fun long(v: Long) = apply { s.writeLong(v) }
        /** A string: its length in bytes, then UTF-8. */
        fun texte(t: String) = apply { val b = t.toByteArray(Charsets.UTF_8); s.writeInt(b.size); s.write(b) }
        /** A moment in UTC: the Julian day, the milliseconds since midnight, the « UTC » mark. */
        fun moment(ms: Long) = apply {
            val z = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC)
            s.writeLong(z.toLocalDate().toEpochDay() + JULIEN_1970)
            s.writeInt((z.toLocalTime().toNanoOfDay() / 1_000_000L).toInt())
            s.writeByte(1)
        }
        fun fini(): ByteArray = octets.toByteArray()
    }

    /** « I am here »: sent now and then, so that the log program lists SatMe. */
    fun battement(version: String): ByteArray = Paquet(BATTEMENT).entier(SCHEMA).texte(version).texte("").fini()

    fun ferme(): ByteArray = Paquet(FERME).fini()

    /**
     * The contact as fields. [hz]: the frequency sent on (0 unknown); [propagation]: ADIF's PROP_MODE (« SAT »), or empty.
     * After the propagation mode, three more strings that WSJT-X itself does not send, read by position by some log programs (a reader
     * that stops at the propagation mode ignores them): the satellite's name ([satellite], as chosen by the « noms LoTW » option), its
     * SAT_MODE ([satMode], « V/U »…) and the receive frequency in MHz ([rxMhz], 0: empty). All empty for a terrestrial contact.
     */
    fun qso(e: LogEntry, monIndicatif: String, hz: Long, propagation: String, satellite: String = "", satMode: String = "", rxMhz: Double = 0.0): ByteArray = Paquet(QSO)
        .moment(e.timeMs).texte(e.callsign.trim().uppercase()).texte(e.theirLocator.trim().uppercase())
        .long(maxOf(0L, hz)).texte(e.mode.trim()).texte(e.rstSent.trim()).texte(e.rstRcvd.trim())
        .texte("").texte(e.note.trim()).texte(e.nom.trim()).moment(e.timeMs)
        .texte(monIndicatif).texte(monIndicatif).texte(e.myLocator.trim().uppercase())
        .texte("").texte("").texte(propagation)
        .texte(satellite.trim()).texte(satMode.trim()).texte(if (rxMhz > 0.0) "%.6f".format(java.util.Locale.US, rxMhz) else "").fini()

    /** The contact as an ADIF text: a short header, then [enregistrement] (one record, « <EOR> » included). */
    fun adif(enregistrement: String, version: String): ByteArray = Paquet(ADIF).texte(
        "\n<adif_ver:5>3.1.4\n<programid:" + NOM.length + ">" + NOM + "\n<programversion:" + version.length + ">" + version + "\n<EOH>\n" + enregistrement.trim() + "\n").fini()

    /** « hôte:port », « hôte » or empty (this PC, the usual port): the host and the port, null when it cannot be read. */
    fun cible(t: String): Pair<String, Int>? {
        val x = t.trim()
        if (x.isEmpty()) return "127.0.0.1" to PORT
        val hote = x.substringBeforeLast(':', x).trim()
        val port = if (':' in x) x.substringAfterLast(':').trim().toIntOrNull() ?: return null else PORT
        if (hote.isEmpty() || port !in 1..65535 || !Regex("[A-Za-z0-9.-]{1,253}").matches(hote)) return null
        return hote to port
    }
}
