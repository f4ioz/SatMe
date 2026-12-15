/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sdr.hpsdr

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/**
 * openHPSDR Protocol 1 (« old protocol »), **receive only**: the frames sent
 * to a Hermes-class board (the Brick2, ANAN-10E…, 1.8–60 MHz) and the IQ it
 * sends back. Written from the public openHPSDR Protocol 1 document; the
 * owner's own implementation, checked on his Brick2, ported here.
 *
 * SAFETY — the radio can transmit. Nothing here can make it do so:
 *  - the Metis start command asks for the IQ stream only (0x01), never the
 *    wide-band stream or anything else;
 *  - every C&C word sent keeps MOX/PTT (bit 0 of C0) at 0;
 *  - the TX payload of every EP2 frame (audio and IQ to the radio) is zeros,
 *    so even a keyed radio would have nothing to send;
 *  - the drive level (C0 = 0x12) is never written: it stays at the
 *    firmware's power-up value, and the zero payload makes it moot.
 * [GardeHpsdr] checks every datagram before it leaves; the tests check it too.
 */
object HpsdrProtocole {

    private val SYNC = byteArrayOf(0x7F, 0x7F, 0x7F)

    /** Sample rate → the C1 code of the C0=0x00 word. */
    val CODES_DEBIT = linkedMapOf(48_000 to 0, 96_000 to 1, 192_000 to 2, 384_000 to 3)

    /** IQ samples per EP6 frame (two sub-frames of 63). */
    const val ECHANTILLONS_TRAME = 126

    /** The Metis command (64 bytes): [demarre] true → the EP6 IQ stream (0x01) — never transmission; false → stop. */
    fun metis(demarre: Boolean): ByteArray = ByteArray(64).also { b ->
        b[0] = 0xEF.toByte(); b[1] = 0xFE.toByte(); b[2] = 0x04; b[3] = if (demarre) 0x01 else 0x00
    }

    /**
     * An EP2 frame (PC → radio, 1032 bytes): header `EF FE 01 02`, the sequence (u32 big-endian), two
     * 512-byte sub-frames each `7F 7F 7F` + C0..C4 + 504 zero bytes.
     *  - Sub-frame 1, C0 = 0x00 (configuration, MOX = 0): C1 = the rate code, C2..C4 = 0 (one receiver, duplex off).
     *  - Sub-frame 2, C0 = 0x02, C1..C4 = the frequency in Hz (u32 big-endian). In the Protocol 1 document
     *    0x02 is the **TX** NCO and 0x04 the RX1 NCO; on the Brick2 RX1 follows 0x02 (checked on the
     *    hardware: 0x04 tuned nothing) — in simplex (duplex bit off) the receiver follows the TX NCO.
     *    MOX stays 0, so nothing is transmitted. Keep it so unless checked again on the radio.
     */
    fun ep2(seq: Long, codeDebit: Int, freqHz: Long): ByteArray {
        val b = ByteArray(1032)
        b[0] = 0xEF.toByte(); b[1] = 0xFE.toByte(); b[2] = 0x01; b[3] = 0x02
        for (i in 0..3) b[4 + i] = ((seq ushr (24 - 8 * i)) and 0xFF).toByte()
        val f = freqHz and 0xFFFFFFFFL
        val mots = arrayOf(
            byteArrayOf(0x00, (codeDebit and 0x03).toByte(), 0, 0, 0),
            byteArrayOf(0x02, ((f ushr 24) and 0xFF).toByte(), ((f ushr 16) and 0xFF).toByte(), ((f ushr 8) and 0xFF).toByte(), (f and 0xFF).toByte()),
        )
        for ((k, cc) in mots.withIndex()) {
            val o = 8 + k * 512
            System.arraycopy(SYNC, 0, b, o, 3)
            System.arraycopy(cc, 0, b, o + 3, 5)
            // b[o+8 .. o+511]: the TX payload, zeros, always.
        }
        return b
    }

    /** The frequency an EP2 frame tunes (its 0x02 word), null when it carries none. */
    fun frequenceEp2(b: ByteArray): Long? {
        if (b.size < 1032 || (b[3].toInt() and 0xFF) != 0x02) return null
        for (k in 0..1) {
            val o = 8 + k * 512
            if ((b[o + 3].toInt() and 0xFE) == 0x02) {
                return ((b[o + 4].toLong() and 0xFF) shl 24) or ((b[o + 5].toLong() and 0xFF) shl 16) or
                    ((b[o + 6].toLong() and 0xFF) shl 8) or (b[o + 7].toLong() and 0xFF)
            }
        }
        return null
    }

    /** The rate an EP2 frame asks for (its 0x00 word), null when it carries none. */
    fun debitEp2(b: ByteArray): Int? {
        if (b.size < 1032) return null
        for (k in 0..1) {
            val o = 8 + k * 512
            if ((b[o + 3].toInt() and 0xFE) == 0x00) {
                val code = b[o + 4].toInt() and 0x03
                return CODES_DEBIT.entries.firstOrNull { it.value == code }?.key
            }
        }
        return null
    }

    /**
     * An EP6 frame (radio → PC): `EF FE 01 06`, the sequence, two 512-byte sub-frames (sync, five status bytes,
     * 63 samples of I 24-bit, Q 24-bit, mic 16-bit) → 126 complex samples, as I and Q interleaved (raw
     * radio orientation: the Brick2's spectrum comes inverted, conjugate it). Empty for anything else.
     */
    fun ep6(d: ByteArray, n: Int = d.size): FloatArray {
        if (n < 1032 || (d[0].toInt() and 0xFF) != 0xEF || (d[1].toInt() and 0xFF) != 0xFE || d[2].toInt() != 0x01 || d[3].toInt() != 0x06) return FloatArray(0)
        val out = FloatArray(2 * ECHANTILLONS_TRAME)
        var k = 0
        for (f in 0..1) {
            val o = 8 + f * 512
            if (d[o] != SYNC[0] || d[o + 1] != SYNC[1] || d[o + 2] != SYNC[2]) continue
            for (s in 0 until 63) {
                val p = o + 8 + s * 8
                out[k++] = s24(d, p).toFloat()
                out[k++] = s24(d, p + 3).toFloat()
            }
        }
        return if (k == out.size) out else out.copyOf(k)
    }

    /**
     * An EP6 frame built from 126 complex samples ([iq] interleaved, ±2²³): what a test radio or the
     * simulation sends. The mic samples are zero.
     */
    fun trameEp6(seq: Long, iq: FloatArray): ByteArray {
        val b = ByteArray(1032)
        b[0] = 0xEF.toByte(); b[1] = 0xFE.toByte(); b[2] = 0x01; b[3] = 0x06
        for (i in 0..3) b[4 + i] = ((seq ushr (24 - 8 * i)) and 0xFF).toByte()
        var k = 0
        for (f in 0..1) {
            val o = 8 + f * 512
            System.arraycopy(SYNC, 0, b, o, 3)
            for (s in 0 until 63) {
                val p = o + 8 + s * 8
                ecris24(b, p, iq.getOrElse(k++) { 0f }.toInt())
                ecris24(b, p + 3, iq.getOrElse(k++) { 0f }.toInt())
            }
        }
        return b
    }

    private fun ecris24(b: ByteArray, p: Int, v0: Int) {
        val v = v0.coerceIn(-0x800000, 0x7FFFFF)
        b[p] = ((v shr 16) and 0xFF).toByte(); b[p + 1] = ((v shr 8) and 0xFF).toByte(); b[p + 2] = (v and 0xFF).toByte()
    }

    /** A signed 24-bit big-endian integer. */
    fun s24(d: ByteArray, p: Int): Int {
        val v = ((d[p].toInt() and 0xFF) shl 16) or ((d[p + 1].toInt() and 0xFF) shl 8) or (d[p + 2].toInt() and 0xFF)
        return if (v and 0x800000 != 0) v - 0x1000000 else v
    }
}

/**
 * The last check before a datagram leaves for the radio: only the frames
 * [HpsdrProtocole] builds for reception pass. A discovery packet, a Metis
 * start of the IQ stream alone or a stop, an EP2 frame whose every C0 has
 * MOX at 0, whose C0 words are only 0x00 (config) and 0x02 (frequency), and
 * whose TX payload is all zeros. Anything else is refused — never sent.
 */
object GardeHpsdr {

    fun permis(b: ByteArray, n: Int = b.size): Boolean {
        if (n < 4 || (b[0].toInt() and 0xFF) != 0xEF || (b[1].toInt() and 0xFF) != 0xFE) return false
        return when (b[2].toInt() and 0xFF) {
            0x02 -> n == 63 && (3 until n).all { b[it].toInt() == 0 }
            0x04 -> n == 64 && (b[3].toInt() == 0x00 || b[3].toInt() == 0x01) && (4 until n).all { b[it].toInt() == 0 }
            0x01 -> n == 1032 && (b[3].toInt() and 0xFF) == 0x02 && (0..1).all { k ->
                val o = 8 + k * 512
                val c0 = b[o + 3].toInt() and 0xFF
                b[o] == 0x7F.toByte() && b[o + 1] == 0x7F.toByte() && b[o + 2] == 0x7F.toByte() &&
                    (c0 and 0x01) == 0 && (c0 == 0x00 || c0 == 0x02) &&
                    (c0 != 0x00 || (b[o + 5].toInt() == 0 && b[o + 6].toInt() == 0 && b[o + 7].toInt() == 0)) &&
                    (o + 8 until o + 512).all { b[it].toInt() == 0 }
            }
            else -> false
        }
    }
}

/**
 * Finding the radio on the LAN: the 63-byte discovery packet (`EF FE 02` +
 * zeros) to its address and/or broadcast on port 1024; the first answer
 * (`EF FE 02` idle, `EF FE 03` in use) says its MAC, firmware and board.
 */
object HpsdrDecouverte {

    data class Radio(val enLigne: Boolean, val occupee: Boolean = false, val ip: String = "", val mac: String = "", val firmware: String = "",
                     val carte: String = "", val erreur: String = "", val port: Int = 1024)

    val CARTES = mapOf(0x00 to "Atlas/Metis", 0x01 to "Hermes (ANAN-10/10E, Brick2)", 0x02 to "Griffin", 0x04 to "Angelia (ANAN-100)",
        0x05 to "Orion (ANAN-100D)", 0x06 to "Hermes-Lite", 0x0A to "Orion MkII (ANAN-7000/8000)")

    fun paquet(): ByteArray = ByteArray(63).also { it[0] = 0xEF.toByte(); it[1] = 0xFE.toByte(); it[2] = 0x02 }

    /** A discovery answer (what a radio sends back): idle or [occupee], MAC, firmware ×10, board code. */
    fun reponseRadio(mac: ByteArray, firmware: Int, carte: Int, occupee: Boolean = false): ByteArray = ByteArray(60).also { b ->
        b[0] = 0xEF.toByte(); b[1] = 0xFE.toByte(); b[2] = if (occupee) 0x03 else 0x02
        for (i in 0 until 6) b[3 + i] = mac.getOrElse(i) { 0 }
        b[9] = firmware.toByte(); b[10] = carte.toByte()
    }

    /** A discovery answer read; null when it is not one. */
    fun reponse(d: ByteArray, n: Int, ip: String, port: Int = 1024): Radio? {
        if (n < 11 || (d[0].toInt() and 0xFF) != 0xEF || (d[1].toInt() and 0xFF) != 0xFE) return null
        val etat = d[2].toInt() and 0xFF
        if (etat != 2 && etat != 3) return null
        val code = d[10].toInt() and 0xFF
        return Radio(true, etat == 3, ip, (3..8).joinToString(":") { "%02X".format(d[it].toInt() and 0xFF) },
            String.format(java.util.Locale.ROOT, "%.1f", (d[9].toInt() and 0xFF) / 10.0), CARTES[code] ?: "inconnu (0x%02X)".format(code),
            port = port)
    }

    /** Broadcast address of every active IPv4 interface (what a Brick2 answers: it ignores 255.255.255.255 and unicast). */
    fun adressesDiffusion(): List<InetAddress> = try {
        java.net.NetworkInterface.getNetworkInterfaces().toList().filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast }.distinct()
    } catch (e: Exception) { emptyList() }

    private fun adressesLocales(): Set<String> = try {
        java.net.NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.map { it.hostAddress }.toSet()
    } catch (e: Exception) { emptySet() }

    /**
     * Asks [hote] (if any) and the broadcast addresses (if [diffusion] or no host) on [port]; waits [attenteMs]
     * for the first answer. Only ever on the operator's request: a broadcast reaches every radio of the LAN.
     * The question leaves from source port 1024 (fallback: an ephemeral one) and also goes to the broadcast
     * address of each active interface, asked again every 600 ms: the Brick2 answers only that way, and often
     * not to the first questions (checked on the real one).
     */
    fun cherche(hote: String, port: Int, diffusion: Boolean, attenteMs: Int = 4000,
                diffusions: () -> List<InetAddress> = ::adressesDiffusion, portSource: Int = 1024, reprisesMs: Int = 600): Radio = try {
        DatagramSocket(null).use { s ->
            s.reuseAddress = true; s.broadcast = true
            try { s.bind(InetSocketAddress(portSource)) } catch (e: Exception) { s.bind(InetSocketAddress(0)) }
            val p = paquet()
            fun envoie(a: InetAddress) { try { s.send(DatagramPacket(p, p.size, a, port)) } catch (_: Exception) { } }
            val cibles = buildList {
                if (hote.isNotEmpty()) add(InetAddress.getByName(hote))
                if (diffusion || hote.isEmpty()) { add(InetAddress.getByName("255.255.255.255")); addAll(diffusions()) }
            }
            val moi = adressesLocales()
            val b = ByteArray(1500)
            val fin = System.currentTimeMillis() + attenteMs
            var prochaine = 0L
            var r: Radio? = null
            val arret = HpsdrProtocole.metis(false)
            fun arrete(a: InetAddress) { try { s.send(DatagramPacket(arret, arret.size, a, port)) } catch (_: Exception) { } }
            // A radio left streaming by a client that went away without stopping it answers no discovery (pihpsdr
            // sends the Metis STOP first, for the same reason): to the host at once, to the broadcasts if nobody answered.
            if (hote.isNotEmpty()) { arrete(InetAddress.getByName(hote)); Thread.sleep(20) }
            var reprise = 0
            // The question is asked again every [reprisesMs]: the real Brick2 often lets the first ones go unanswered.
            while (r == null && System.currentTimeMillis() < fin) {
                val now = System.currentTimeMillis()
                if (now >= prochaine) {
                    if (reprise++ == 1) cibles.forEach(::arrete)
                    cibles.forEach(::envoie); prochaine = now + reprisesMs
                }
                s.soTimeout = maxOf(1L, minOf(prochaine, fin) - System.currentTimeMillis()).toInt()
                val dp = DatagramPacket(b, b.size)
                try { s.receive(dp) } catch (e: SocketTimeoutException) { continue }
                // Our own question coming back from a broadcast is not an answer.
                if (dp.port == s.localPort && dp.address.hostAddress in moi) continue
                // An IQ frame (EF FE 01) from a radio streaming to us unasked: stop it, its answer follows.
                if (dp.length > 3 && dp.data[0] == 0xEF.toByte() && dp.data[1] == 0xFE.toByte() && dp.data[2].toInt() == 1) { arrete(dp.address); continue }
                r = reponse(dp.data, dp.length, dp.address.hostAddress, dp.port)
            }
            r ?: Radio(false)
        }
    } catch (e: Exception) { Radio(false, erreur = (e.message ?: e.javaClass.simpleName).take(100)) }
}
