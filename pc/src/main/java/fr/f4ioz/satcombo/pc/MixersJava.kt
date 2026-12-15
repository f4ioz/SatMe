/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.Mixer
import javax.sound.sampled.TargetDataLine

/**
 * Lot « carteresiste » (10/12/2026): a card refused because another program held it opens again by itself once it is free.
 *
 * Seen: TellusMe asked for the IC-9700's codec while SatMe-PC held it; SatMe-PC let go, `arecord` opened it, yet TellusMe said
 * « CODEC [plughw:2,0] n'accepte ni 48 ni 44,1 kHz » every 5 s until its JVM was restarted (SatMe-PC the same way round:
 * « carte occupée au démarrage = relancer »).
 *
 * The cause, proven on a free USB card held for a moment by `arecord`: Java's ALSA provider (DirectAudioDeviceProvider) builds
 * each mixer once, the first time it is asked for, and keeps it for the JVM's life; the formats a mixer offers are read from the
 * card at that moment. Built while the card was held, the mixer offers no line at all — and keeps offering none once the card is
 * free (`isLineSupported` false, `getLine` « Line unsupported »). Nothing of ours was cached.
 *
 * The cure: when the mixer Java keeps refuses every capture format of a card that has a capture stream and is free now, Java's
 * copy of that one mixer is forgotten and built again (needs [OPTION] on the JVM's command line, set by the launchers). Without
 * the option, the card is read by `arecord` instead ([arecord]). Reception only: nothing is ever played or sent.
 */
object MixersJava {
    /** What the JVM needs for [oublie] (the launchers' default JVM options). */
    const val OPTION = "--add-opens=java.desktop/com.sun.media.sound=ALL-UNNAMED"
    /** One rebuild of the same mixer every 5 s at most (a card that really refuses the formats is not probed at every listing). */
    const val PAUSE_MS = 5_000L

    private val rebatis = ConcurrentHashMap<String, Long>()
    @Volatile var horloge: () -> Long = System::currentTimeMillis
    /** Where a rebuild is written (the log); nothing by default. */
    @Volatile var journal: (String) -> Unit = {}

    /** True when [m] can record in one of [formats]. */
    fun accepte(m: Mixer, formats: List<AudioFormat>): Boolean =
        formats.any { f -> runCatching { m.isLineSupported(DataLine.Info(TargetDataLine::class.java, f)) }.getOrDefault(false) }

    /**
     * Whether Java's mixer must be built again: it refuses every format ([accepte] false), the card has a capture stream
     * ([capture]), nobody holds it now ([occupee] false: built now, it would refuse everything again), and the last rebuild is
     * [PAUSE_MS] old.
     */
    fun doitRebatir(accepte: Boolean, capture: Boolean, occupee: Boolean, dernierMs: Long?, maintenant: Long): Boolean =
        !accepte && capture && !occupee && (dernierMs == null || maintenant - dernierMs >= PAUSE_MS)

    /** True when the card of mixer [nom] has a capture stream (/proc/asound/cardN/pcmDc); always true where Linux cannot be read. */
    fun aCapture(racine: File?, nom: String): Boolean {
        if (racine == null) return true
        val (n, d) = CartesSonLinux.numero(nom) ?: return false
        return File(racine, "proc/asound/card$n/pcm${d}c").isDirectory
    }

    /**
     * Java's mixer for [info], built again when the one it keeps refuses every format in [formats] though the card is free now
     * ([doitRebatir]). The mixer Java keeps otherwise (nothing is rebuilt for a card that accepts, or is held).
     */
    fun pourCapture(info: Mixer.Info, formats: List<AudioFormat>, racine: File?): Mixer {
        val m = CartesJava.mixer(info)
        if (accepte(m, formats)) return m
        val t = horloge()
        val occupee = racine != null && runCatching { CarteOccupee.ouverte(racine, info.name) }.getOrDefault(false)
        if (!doitRebatir(false, aCapture(racine, info.name), occupee, rebatis[info.name], t)) return m
        rebatis[info.name] = t
        if (!oublie(info.name)) return m
        val neuf = CartesJava.mixer(info)
        if (accepte(neuf, formats)) journal("son : « ${info.name} » relue par Java (elle avait été vue occupée)")
        return neuf
    }

    @Volatile private var interdit = false
    /** False once Java refused to let [oublie] work (the JVM started without [OPTION]). */
    val possible: Boolean get() = !interdit

    /**
     * Forgets Java's copy of mixer [nom] (ALSA provider), so the next [AudioSystem.getMixer] reads the card again. Only that one:
     * the lines already open on other mixers are untouched. False when it could not be done (no such mixer, another provider,
     * the JVM without [OPTION]).
     */
    fun oublie(nom: String): Boolean {
        if (interdit) return false
        return try {
            val c = Class.forName("com.sun.media.sound.DirectAudioDeviceProvider")
            val fi = c.getDeclaredField("infos").apply { isAccessible = true }
            val fd = c.getDeclaredField("devices").apply { isAccessible = true }
            synchronized(c) {
                val infos = fi.get(null) as? Array<*> ?: return false
                val devices = fd.get(null) as? Array<Any?> ?: return false
                val i = infos.indexOfFirst { (it as? Mixer.Info)?.name == nom }
                if (i < 0 || i >= devices.size) return false
                devices[i] = null
                CartesJava.oublieMixer(nom)
                true
            }
        } catch (e: RuntimeException) {
            // InaccessibleObjectException (a RuntimeException) when the JVM was started without the option.
            if (e.javaClass.simpleName == "InaccessibleObjectException") interdit = true
            false
        } catch (_: ReflectiveOperationException) {
            interdit = true
            false
        } catch (_: LinkageError) {
            interdit = true
            false
        }
    }

    // ------------------------------------------------------------------ last resort: arecord

    /** The `arecord` command reading mixer [nom] (« CODEC [plughw:2,0] » → plughw:2,0), 16-bit mono at [rate]; null for another name. */
    fun commandeArecord(nom: String, rate: Int): List<String>? {
        val (n, d) = CartesSonLinux.numero(nom) ?: return null
        return listOf("arecord", "-q", "-D", "plughw:$n,$d", "-f", "S16_LE", "-r", rate.toString(), "-c", "1", "-t", "raw", "-")
    }

    /** `arecord` found on this PC's path. */
    fun arecordPresent(): Boolean =
        System.getenv("PATH").orEmpty().split(File.pathSeparatorChar).any { File(it, "arecord").let { f -> f.isFile && f.canExecute() } }

    /**
     * Card [nom] read by `arecord` at [rate] (Linux): the line, or why not — its own words, in English (« Device or resource busy »:
     * what [CarteOccupee.diagnostic] recognises). The process is this program's own child, closed with the line.
     */
    fun arecord(nom: String, rate: Int, attenteMs: Long = 400): Pair<LigneCapture?, String> {
        val cmd = commandeArecord(nom, rate) ?: return null to "$nom : pas une carte ALSA"
        if (!arecordPresent()) return null to "arecord absent"
        val p = runCatching {
            ProcessBuilder(cmd).also { it.environment()["LC_ALL"] = "C" }.redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))).start()
        }.getOrElse { return null to (it.message ?: "arecord") }
        val erreur = StringBuffer()
        Thread({ runCatching { p.errorStream.bufferedReader().forEachLine { if (erreur.length < 400) erreur.append(it).append(' ') } } },
            "satme-arecord-err").apply { isDaemon = true }.start()
        // Refused (busy, no such device): arecord stops at once.
        if (p.waitFor(attenteMs, TimeUnit.MILLISECONDS)) {
            runCatching { p.errorStream.close() }
            return null to erreur.toString().trim().ifEmpty { "arecord s'est arrêté (code ${p.exitValue()})" }
        }
        return LigneArecord(p) to ""
    }
}

/** The card read by an `arecord` child process ([MixersJava.arecord]): its standard output, raw 16-bit little-endian mono. */
class LigneArecord(private val p: Process, private val sortie: InputStream = p.inputStream) : LigneCapture {
    override fun lit(b: ByteArray, off: Int, len: Int): Int {
        var lu = 0
        while (lu < len) {
            val k = runCatching { sortie.read(b, off + lu, len - lu) }.getOrDefault(-1)
            if (k < 0) return if (lu > 0) lu else -1
            lu += k
        }
        return lu
    }
    /** Unknown: a pipe's fill is not the card's buffer, and the holes are not guessed from it (never a silence made up). */
    override fun enAttente(): Int = -1
    override val tampon: Int get() = -1
    override fun ferme() {
        p.destroy()
        if (!runCatching { p.waitFor(1, TimeUnit.SECONDS) }.getOrDefault(false)) p.destroyForcibly()
        runCatching { sortie.close() }
    }
}
