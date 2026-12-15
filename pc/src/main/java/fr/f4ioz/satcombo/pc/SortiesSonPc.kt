/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.audio.SortieSon
import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.Mixer
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine

/**
 * Java Sound's playback mixers as [SortieSon] reads them, and the line to the rig opened by its rules: the playback side of the
 * card set (Windows names it apart from the capture side), in a format the mixer really announces (mono, else stereo).
 */
object SortiesSonPc {
    /** Where Linux is read (« / »); null elsewhere. */
    @Volatile var racine: File? = File("/").takeIf { System.getProperty("os.name").orEmpty().startsWith("Linux") }
    @Volatile var journal: (String) -> Unit = { System.err.println(it) }

    fun format(f: AudioFormat): SortieSon.Format? {
        val signe = when (f.encoding) { AudioFormat.Encoding.PCM_SIGNED -> true; AudioFormat.Encoding.PCM_UNSIGNED -> false; else -> return null }
        return SortieSon.Format(if (f.sampleRate > 0) f.sampleRate.toInt() else -1, f.channels, f.sampleSizeInBits, signe, f.isBigEndian)
    }

    fun format(f: SortieSon.Format) = AudioFormat(f.taux.toFloat(), f.bits, f.canaux, f.signe, f.grosBoutiste)

    /** True when the ALSA card of mixer [nom] has a playback stream (/proc/asound/cardN/pcmDp). */
    fun aLecture(racine: File, nom: String): Boolean {
        val (n, d) = CartesSonLinux.numero(nom) ?: return false
        return File(racine, "proc/asound/card$n/pcm${d}p").isDirectory
    }

    /** Mixer [info] as Java shows it now. */
    fun decrit(info: Mixer.Info): SortieSon.Mixer {
        val m = CartesJava.mixer(info)
        val sorties = m.sourceLineInfo.filterIsInstance<DataLine.Info>().filter { SourceDataLine::class.java.isAssignableFrom(it.lineClass) }
            .flatMap { it.formats.toList() }.mapNotNull { format(it) }.distinct()
        val entree = m.targetLineInfo.any { it is DataLine.Info && TargetDataLine::class.java.isAssignableFrom(it.lineClass) }
        // ALSA: a card that has a playback stream but shows no format was read while held — its formats are unknown, not absent.
        val lu = !(sorties.isEmpty() && racine?.let { aLecture(it, info.name) } == true)
        return SortieSon.Mixer(info.name, info.description.orEmpty(), sorties, entree, lu)
    }

    /** Card [nom] alone (empty when Java does not list it). */
    fun seul(nom: String): List<SortieSon.Mixer> =
        CartesJava.info(nom)?.let { listOf(decrit(it)) }.orEmpty()

    /**
     * Every mixer. Linux: a card whose capture is held now is listed without asking Java for its mixer (built while the card is
     * held, Java's mixer would refuse it for good: see [MixersJava]) unless it is [sauf], the one being opened anyway.
     */
    fun tous(sauf: String = ""): List<SortieSon.Mixer> = CartesJava.infos().map { info ->
        val r = racine
        if (r != null && info.name != sauf && runCatching { CarteOccupee.ouverte(r, info.name) }.getOrDefault(false))
            SortieSon.Mixer(info.name, info.description.orEmpty(), lu = false)
        else runCatching { decrit(info) }.getOrElse { SortieSon.Mixer(info.name, info.description.orEmpty(), lu = false) }
    }

    /** The playback line for the card [voulue] at [taux] (or the closest the card offers), [tamponMs] of buffer, started; [monoSeul]: mono at [taux] only. */
    fun ouvre(voulue: String, taux: Int, tamponMs: Int = 100, monoSeul: Boolean = false): SortieSon.Ouverte<SourceDataLine> =
        SortieSon.ouvre(voulue, taux, { seul(voulue) }, { tous(voulue) }, monoSeul) { nom, f ->
            val info = CartesJava.info(nom) ?: throw SortieSon.Refus("carte son « $nom » introuvable")
            val af = format(f)
            (CartesJava.mixer(info).getLine(DataLine.Info(SourceDataLine::class.java, af)) as SourceDataLine).also {
                try { it.open(af, f.taux / 1000 * tamponMs * af.frameSize); it.start() } catch (e: Exception) { runCatching { it.close() }; throw e }
            }
        }

    @Volatile private var prevu: Triple<Long, String, Pair<String, String>?> = Triple(0L, "", null)

    /**
     * Where the sound for the card [voulue] will really go when it is not that card itself (Windows: the playback side of a
     * capture card), and the words for the page; or ("" and why) when nothing can be opened. Null when it is the card itself, and
     * on Linux (one name for both ways: nothing to tell, no mixer asked for). Read again every 5 s.
     */
    fun prevue(voulue: String, t: Long = System.currentTimeMillis()): Pair<String, String>? {
        if (voulue.isBlank() || racine != null || ModeDemo.actif) return null
        val (quand, cle, p) = prevu
        if (cle == voulue && t - quand in 0 until 5_000L) return p
        val r = when (val c = runCatching { SortieSon.carte(voulue, tous()) }.getOrNull()) {
            is SortieSon.Carte.Trouvee -> if (c.dApres.isEmpty()) null else c.nom to "Émission : ${c.nom} — trouvée d'après la carte « ${c.dApres} »"
            is SortieSon.Carte.Refusee -> "" to c.message
            null -> null
        }
        prevu = Triple(t, voulue, r)
        return r
    }

    /** The playback cards that are not among [captures] (Windows: « Haut-parleurs (…) »), for the « Sortie » list; none on Linux. */
    fun sortiesSeules(captures: Collection<String>): List<String> =
        if (racine != null || ModeDemo.actif) emptyList()
        else runCatching { SortieSon.sortiesProposees(tous()).filter { it !in captures } }.getOrDefault(emptyList())

    /** What Java shows, for the operator to copy. */
    fun diagnostic(voulue: String): String = if (ModeDemo.actif) "démonstration : aucune vraie carte son" else runCatching {
        SortieSon.diagnostic(tous(), voulue, System.getProperty("os.name").orEmpty() + ", Java " + System.getProperty("java.version").orEmpty())
    }.getOrElse { "sorties son illisibles : " + (it.message ?: it.javaClass.simpleName) }
}
