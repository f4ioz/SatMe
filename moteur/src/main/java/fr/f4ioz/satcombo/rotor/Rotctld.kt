/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.rotor

import fr.f4ioz.satcombo.cat.CatJournal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.IOException
import java.io.OutputStreamWriter
import java.io.Writer
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.Socket
import java.util.Locale

/**
 * The dialect of `rotctld`, the Hamlib rotator daemon.
 *
 * No serial cable here: a TCP socket to a small server (often a Raspberry Pi
 * at the foot of the antenna) that talks to the controller. Hamlib knows far
 * more rotators than we ever will, and the phone needs no physical link.
 *
 * Text protocol, one command per line: `P 180.00 45.00` to aim, `p` to read,
 * `S` to stop; the server answers `RPRT 0` on success. Three traps, all hit:
 *
 * **Decimal point.** Hamlib parses numbers in C locale. `String.format`
 * without a [Locale] writes `180,00` on a French phone and the server answers
 * `RPRT -1` with no explanation. Everything here formats in [Locale.US].
 *
 * **`RPRT -1` instead of two position lines.** When the controller does not
 * answer, `p` returns a single error line. A reader that blindly expects two
 * lines eats the reply of the **next** command, and everything stays shifted
 * by one, forever.
 *
 * **Extended mode echo.** With extended replies, each answer is preceded by
 * the command echo (`get_pos:`), fields are named (`Azimuth: 180.000000`),
 * and it ends with `RPRT 0`. That final `RPRT 0` does not exist in simple
 * mode; forgetting it leaves an extra line in the pipe and the same shift.
 */
object RotctldCodec {

    /** Position query. */
    const val QUERY = "p\n"

    /** Immediate stop. */
    const val STOP = "S\n"

    /** The target, always with a decimal point whatever the locale. */
    fun moveCommand(azDeg: Double, elDeg: Double): String? {
        if (azDeg.isNaN() || elDeg.isNaN() || azDeg.isInfinite() || elDeg.isInfinite()) return null
        return String.format(Locale.US, "P %.2f %.2f\n", azDeg, elDeg)
    }
}

/**
 * The `rotctld` client over TCP.
 *
 * No Android dependency: tested against a thirty-line fake Hamlib server on a
 * system-chosen port.
 */
class RotctldRotor(
    /**
     * A S.A.T. (CSN Technologies): its Hamlib server is « a simple server » that honours `P az el` and `p` only. So no `S` is ever sent
     * (the stop is a move to where the mast is), and a move whose `RPRT` does not come is taken as accepted: the position read says the rest.
     */
    private val sat: Boolean = false,
    /** A reason not to move now (null: go), asked before each move: the S.A.T. tracking by itself must not be fought. */
    private val garde: (() -> String?)? = null,
) : RotorDriver {

    private var socket: Socket? = null
    private var reader: BufferedReader? = null
    private var writer: Writer? = null

    override val isOpen: Boolean get() = socket?.isConnected == true && socket?.isClosed == false

    /** Opens the socket to [host]:[port]. */
    suspend fun open(host: String, port: Int, timeoutMs: Int = 2000, readTimeoutMs: Int = READ_TIMEOUT_MS): Boolean =
        withContext(Dispatchers.IO) {
            close()
            runCatching {
                val s = Socket()
                s.connect(InetSocketAddress(host, port), timeoutMs)
                s.soTimeout = readTimeoutMs
                socket = s
                reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.US_ASCII))
                writer = OutputStreamWriter(s.getOutputStream(), Charsets.US_ASCII)
                true
            }.getOrDefault(false)
        }

    /**
     * Stops the mast, then closes: a Hamlib adaptor left with a move under
     * way keeps slewing after the operator has gone. The stop is bounded
     * ([STOP_ON_CLOSE_MS]) so a silent server cannot hold the disconnection.
     * Never throws; the socket is closed whatever the stop did.
     */
    suspend fun stopAndClose(): Boolean = withContext(Dispatchers.IO) {
        var stopped = false
        if (isOpen) {
            val s = socket
            runCatching { s?.soTimeout = STOP_ON_CLOSE_MS }
            stopped = runCatching { stopBlocking() }.getOrDefault(false)
        }
        close()
        stopped
    }

    override fun close() {
        runCatching { writer?.close() }
        runCatching { reader?.close() }
        runCatching { socket?.close() }
        writer = null; reader = null; socket = null
    }

    /**
     * Discards leftovers before asking a question.
     *
     * Safety net against the shift: a stray line from a previous reply (an
     * extended-mode `RPRT 0`, an unexpected error) goes here, not into the
     * next read.
     */
    private fun drain(r: BufferedReader) {
        var guard = 0
        runCatching { while (r.ready() && guard++ < 32) { if (r.readLine() == null) break } }
    }

    /**
     * One line, or null. A timeout keeps the link (the server is slow, not
     * gone); the end of the stream or an I/O error closes it, so [isOpen]
     * tells the truth at once instead of the next read timing out forever.
     */
    private fun ligne(r: BufferedReader): String? = try {
        r.readLine() ?: run { close(); null }
    } catch (e: SocketTimeoutException) {
        null
    } catch (e: IOException) {
        close(); null
    }

    private fun send(s: String): Boolean {
        val w = writer ?: return false
        val r = reader ?: return false
        drain(r)
        return runCatching {
            w.write(s); w.flush()
            CatJournal.log(true, s.toByteArray(Charsets.US_ASCII), "rotctld → " + s.trim())
            true
        }.getOrElse { close(); false }
    }

    /** Waits for the report of a write command. True on `RPRT 0`. */
    private fun readRprt(): Boolean {
        val r = reader ?: return false
        var guard = 0
        while (guard++ < 8) {
            val line = ligne(r) ?: return false
            val t = line.trim()
            if (t.isEmpty()) continue
            CatJournal.log(false, t.toByteArray(Charsets.US_ASCII), "rotctld ← $t")
            if (t.startsWith("RPRT", ignoreCase = true))
                return t.substring(4).trim().toIntOrNull() == 0
        }
        return false
    }

    /**
     * Reads a position, in simple or extended mode.
     *
     * The mode is detected on the fly: a line ending with a colon and nothing
     * after it is the command echo, so extended mode, so a final `RPRT` must be
     * consumed. In simple mode two numbers are enough.
     */
    private fun readPositionReply(): RotorPos? {
        val r = reader ?: return null
        val vals = ArrayList<Double>()
        var extended = false
        var guard = 0
        while (guard++ < 10) {
            val line = ligne(r) ?: return null
            val t = line.trim()
            if (t.isEmpty()) continue
            CatJournal.log(false, t.toByteArray(Charsets.US_ASCII), "rotctld ← $t")
            if (t.startsWith("RPRT", ignoreCase = true)) {
                val code = t.substring(4).trim().toIntOrNull()
                return if (code == 0 && vals.size >= 2) RotorPos(vals[0], vals[1]) else null
            }
            val body = if (t.contains(':')) t.substringAfter(':').trim() else t
            if (body.isEmpty()) { extended = true; continue }
            val d = body.toDoubleOrNull() ?: continue
            vals += d
            if (vals.size == 2 && !extended) return RotorPos(vals[0], vals[1])
        }
        return null
    }

    override suspend fun moveTo(azDeg: Double, elDeg: Double): Boolean =
        withContext(Dispatchers.IO) {
            if (!isOpen) return@withContext false
            val cmd = RotctldCodec.moveCommand(azDeg, elDeg) ?: return@withContext false
            if (garde?.invoke() != null) return@withContext false
            if (!send(cmd)) return@withContext false
            if (sat) readRprtOuRien() else readRprt()
        }

    override suspend fun readPosition(): RotorPos? = withContext(Dispatchers.IO) {
        if (!isOpen) return@withContext null
        if (!send(RotctldCodec.QUERY)) return@withContext null
        readPositionReply()
    }

    override suspend fun stop(): Boolean = withContext(Dispatchers.IO) { stopBlocking() }

    private fun stopBlocking(): Boolean {
        if (!isOpen) return false
        if (sat) {
            // No `S` for a S.A.T.: it is aimed where it stands (the mast stops there).
            if (!send(RotctldCodec.QUERY)) return false
            val p = readPositionReply() ?: return false
            val cmd = RotctldCodec.moveCommand(p.azDeg, p.elDeg) ?: return false
            if (!send(cmd)) return false
            return readRprtOuRien()
        }
        if (!send(RotctldCodec.STOP)) return false
        return readRprt()
    }

    /** A S.A.T.'s answer to a move: `RPRT 0` or nothing within half a second is a yes; a report with an error is a no. */
    private fun readRprtOuRien(): Boolean {
        val s = socket ?: return false
        val avant = runCatching { s.soTimeout }.getOrDefault(1500)
        runCatching { s.soTimeout = 500 }
        try {
            val r = reader ?: return false
            var guard = 0
            while (guard++ < 4) {
                val line = try { r.readLine() } catch (e: SocketTimeoutException) { return true } catch (e: Exception) { close(); return false } ?: run { close(); return false }
                val t = line.trim(); if (t.isEmpty()) continue
                CatJournal.log(false, t.toByteArray(Charsets.US_ASCII), "rotctld ← $t")
                if (t.startsWith("RPRT", ignoreCase = true)) return t.substring(4).trim().toIntOrNull() == 0
            }
            return true
        } finally { runCatching { s.soTimeout = avant } }
    }

    companion object {
        /** Wait for a reply, ms. */
        const val READ_TIMEOUT_MS = 1500

        /** Wait for the reply to the stop sent when closing, ms. */
        const val STOP_ON_CLOSE_MS = 700
    }
}

/**
 * What a read-only link test found. [ok] only with a real position.
 * [cause] says why not, for the operator: nothing listens, the server hung up
 * (a second client refused, a wrong port), it said nothing, or it refused.
 */
data class SondeRotctld(val ok: Boolean, val pos: RotorPos? = null, val cause: Cause = Cause.AUCUNE, val rprt: Int? = null) {
    enum class Cause { AUCUNE, INJOIGNABLE, FIN_DE_FLUX, MUET, REFUS }
}

/**
 * The link test of a `rotctld`: a fresh connection, one `p`, a read, and
 * the connection closed. It never sends a move or a stop — pressing « Test »
 * must not turn a mast — and it never reuses an open driver's last reading:
 * each call asks the server again, so a mast that has since moved, or a
 * server that has since gone, shows.
 */
object RotctldSonde {

    suspend fun lit(host: String, port: Int, connectMs: Int = 2000, readMs: Int = RotctldRotor.READ_TIMEOUT_MS): SondeRotctld =
        withContext(Dispatchers.IO) {
            val s = Socket()
            try {
                try { s.connect(InetSocketAddress(host, port), connectMs) } catch (e: IOException) {
                    return@withContext SondeRotctld(false, cause = SondeRotctld.Cause.INJOIGNABLE)
                }
                s.soTimeout = readMs
                val w = OutputStreamWriter(s.getOutputStream(), Charsets.US_ASCII)
                val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.US_ASCII))
                try { w.write(RotctldCodec.QUERY); w.flush() } catch (e: IOException) {
                    return@withContext SondeRotctld(false, cause = SondeRotctld.Cause.FIN_DE_FLUX)
                }
                val vals = ArrayList<Double>()
                var guard = 0
                while (guard++ < 10) {
                    val l = try { r.readLine() } catch (e: SocketTimeoutException) {
                        return@withContext SondeRotctld(false, cause = SondeRotctld.Cause.MUET)
                    } catch (e: IOException) {
                        return@withContext SondeRotctld(false, cause = SondeRotctld.Cause.FIN_DE_FLUX)
                    } ?: return@withContext SondeRotctld(false, cause = SondeRotctld.Cause.FIN_DE_FLUX)
                    val t = l.trim()
                    if (t.isEmpty()) continue
                    if (t.startsWith("RPRT", ignoreCase = true)) {
                        val code = t.substring(4).trim().toIntOrNull()
                        return@withContext if (code == 0 && vals.size >= 2)
                            SondeRotctld(true, RotorPos(vals[0], vals[1]))
                        else SondeRotctld(false, cause = SondeRotctld.Cause.REFUS, rprt = code)
                    }
                    val body = if (t.contains(':')) t.substringAfter(':').trim() else t
                    if (body.isEmpty()) continue
                    val d = body.toDoubleOrNull() ?: continue
                    vals += d
                    // Simple mode ends after two numbers; extended mode goes on to RPRT 0
                    // (the connection is closed right after, no leftover to shift anything).
                    if (vals.size == 2 && !t.contains(':')) return@withContext SondeRotctld(true, RotorPos(vals[0], vals[1]))
                }
                if (vals.size >= 2) SondeRotctld(true, RotorPos(vals[0], vals[1]))
                else SondeRotctld(false, cause = SondeRotctld.Cause.MUET)
            } finally { runCatching { s.close() } }
        }
}
