/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** The commands of the sound server the bridge needs: the real ones, or a made-up machine's (tests). */
interface ServeurSon {
    /** `pactl <args>`: its output, or null when it failed. */
    fun pactl(vararg a: String): String?
    /** Starts `pacat` playing on [carte] at [debit] S/s (mono, 16 bits): the stream to write to, or null and why. */
    fun lecteur(carte: String, debit: Int): Pair<java.io.OutputStream?, String>
    /** Stops what [lecteur] started. */
    fun arreteLecteur()
    /**
     * Reads [carte] (a monitor, 48 kHz mono) and hands each block (samples, count, rate) to [recoit]: its closer, or null and why.
     * Only the transmit chain's source for a session the guard opened ([GardeSessionVara]).
     */
    fun capture(carte: String, recoit: (ShortArray, Int, Int) -> Unit): Pair<(() -> Unit)?, String>
}

class ServeurSonReel : ServeurSon {
    @Volatile private var p: Process? = null
    override fun pactl(vararg a: String): String? = runCatching {
        val pr = ProcessBuilder(listOf("pactl") + a).redirectErrorStream(true).start()
        pr.outputStream.close()
        val t = pr.inputStream.bufferedReader().readText()
        if (pr.waitFor(5, TimeUnit.SECONDS) && pr.exitValue() == 0) t else null
    }.getOrNull()

    override fun lecteur(carte: String, debit: Int): Pair<java.io.OutputStream?, String> {
        p?.destroy()
        val pr = runCatching {
            ProcessBuilder("pacat", "--playback", "--device=$carte", "--format=s16le", "--rate=$debit", "--channels=1", "--latency-msec=80",
                "--client-name=SatMe", "--stream-name=recepteur vers VARA SAT")
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        }.getOrElse { return null to "pacat introuvable (paquet pulseaudio-utils)" }
        p = pr
        return pr.outputStream to ""
    }

    override fun arreteLecteur() { p?.destroy(); p = null }

    override fun capture(carte: String, recoit: (ShortArray, Int, Int) -> Unit): Pair<(() -> Unit)?, String> {
        val pr = runCatching {
            ProcessBuilder("parec", "--device=$carte", "--format=s16le", "--rate=48000", "--channels=1", "--latency-msec=20", "--client-name=SatMe", "--stream-name=VARA SAT vers emission")
                .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        }.getOrElse { return null to "parec introuvable (paquet pulseaudio-utils)" }
        pr.outputStream.close()
        val flux = java.io.DataInputStream(pr.inputStream)
        Thread({
            val o = ByteArray(960); val x = ShortArray(480)
            // Whole samples only (10 ms at a time): a half sample read would shift every one after it.
            runCatching { while (pr.isAlive) { flux.readFully(o); for (k in 0 until 480) x[k] = ((o[2 * k + 1].toInt() shl 8) or (o[2 * k].toInt() and 0xFF)).toShort(); recoit(x, 480, 48_000) } }
        }, "vara-capture-tx").apply { isDaemon = true; start() }
        return ({ pr.destroy() }) to ""
    }
}

/**
 * The sound between SatMe-PC and the VARA modem it runs, with nothing to set by hand: two virtual sound cards
 * (PulseAudio / PipeWire null sinks).
 *
 * - [RX]: SatMe plays there what the receiver demodulates (the SDR's audio, or the rig's card as captured, copied
 *   by `pacat`); the modem listens to its monitor ([ENTREE]). The modem hears the receiver itself, not the
 *   loudspeaker.
 * - [TX]: the modem's own output goes there and nowhere else: neither a loudspeaker nor a rig's card. Without a
 *   session opened by the operator ([GardeSessionVara]) nothing reads it.
 *
 * The cards are made when missing (they vanish with the sound server) and left in place.
 */
class PontSonVara(private val serveur: ServeurSon = ServeurSonReel()) {
    companion object {
        const val RX = "satme_vara_rx"
        const val TX = "satme_vara_tx"
        const val ENTREE = "$RX.monitor"
        /** The modem's output, as the transmit chain's source (a sound card by name, see [fr.f4ioz.satcombo.pc.Main]). */
        const val CARTE_TX = "$TX.monitor"
        /** Half scale: the receiver's audio is at full scale, the modem wants headroom. */
        private const val NIVEAU = 0.5f
    }

    @Volatile var erreur = ""; private set
    @Volatile private var sortie: java.io.OutputStream? = null
    @Volatile private var debit = 0
    @Volatile var blocs = 0L; private set
    private val file = ArrayBlockingQueue<ByteArray>(64)

    /** Makes the two virtual cards when they are not there. Null when both are, else why not. */
    @Synchronized fun prepare(): String? {
        val sinks = serveur.pactl("list", "short", "sinks") ?: return "pactl ne répond pas (PulseAudio ou PipeWire-pulse est-il installé ?)".also { erreur = it }
        for ((nom, desc) in listOf(RX to "SatMe-VARA-reception", TX to "SatMe-VARA-emission"))
            if (sinks.lineSequence().none { it.split('\t').getOrNull(1) == nom })
                serveur.pactl("load-module", "module-null-sink", "sink_name=$nom", "sink_properties=device.description=$desc")
                    ?: return "la carte son virtuelle $nom n'a pas pu être créée".also { erreur = it }
        erreur = ""
        return null
    }

    /** Starts playing the receiver's audio on [RX] at [debitVoulu] S/s. Null when playing, else why not. */
    @Synchronized fun ouvre(debitVoulu: Int): String? {
        prepare()?.let { return it }
        if (sortie != null && debit == debitVoulu) return null
        serveur.arreteLecteur(); sortie = null; debit = debitVoulu
        file.clear()
        val (o, err) = serveur.lecteur(RX, debit)
        if (o == null) { erreur = err; return err }
        sortie = o
        // Its own thread: the radio's thread never waits for the sound server (a full queue drops the block).
        Thread({
            runCatching { while (sortie === o) { val b = file.poll(500, TimeUnit.MILLISECONDS) ?: continue; o.write(b); o.flush(); blocs++ } }
            runCatching { o.close() }
        }, "vara-pont-son").apply { isDaemon = true; start() }
        return null
    }

    val ouvert: Boolean get() = sortie != null

    /** One block of the receiver's audio (16 bits, [n] samples at [rate]): played at that rate. */
    fun recoit16(x: ShortArray, n: Int, rate: Int) {
        if (rate <= 0) return
        if (sortie == null || debit != rate) { if (ouvre(rate) != null) return }
        val b = ByteArray(2 * n)
        for (i in 0 until n) { val v = (x[i] * NIVEAU).toInt().coerceIn(-32768, 32767); b[2 * i] = v.toByte(); b[2 * i + 1] = (v shr 8).toByte() }
        file.offer(b)
    }

    /** The modem's output as the transmit chain's sound (only called by the chain, for a session the guard opened); closer, or null and why. */
    fun captureTx(recoit: (ShortArray, Int, Int) -> Unit): Pair<(() -> Unit)?, String> {
        prepare()?.let { return null to it }
        return serveur.capture(CARTE_TX, recoit)
    }

    @Synchronized fun ferme() { sortie = null; serveur.arreteLecteur(); file.clear() }
}
