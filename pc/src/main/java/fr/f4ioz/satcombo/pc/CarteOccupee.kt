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

/**
 * Lot « carteoccupee » (07/12/2026): a sound card held by another program (TellusMe on the same PC) is told as it is.
 * Seen: SatMe-PC wanted the IC-9700's USB codec, TellusMe held it, Java then refused every format and the page said
 * « CODEC n'accepte ni 48 ni 44,1 kHz » — false — and a card held that way vanished from the list (« absente, non branchée »).
 *
 * Read only, from /proc: the card's capture stream (`/proc/asound/cardN/pcmDc/sub0/hw_params`, « closed » when free) and, as far as
 * the system allows without any privilege, the process that holds `/dev/snd/pcmCnDmc` (its own `/proc/<pid>/fd`). Nothing is opened.
 */
object CarteOccupee {
    /** What a message told for a busy card always contains (the memory, the page and the tests look for it). */
    const val MARQUE = "occupée par un autre logiciel"

    /** A process holding the card; [parent]: its parent's pid (0 unknown) — an `arecord` started by a program is that program's. */
    data class Tenue(val pid: Long, val nom: String, val parent: Long = 0L)

    /** True when [message] is the one of a busy card. */
    fun estOccupee(message: String?): Boolean = message?.contains(MARQUE) == true

    /** The card held by another program, read from [racine] (« / » on the PC): true when its capture stream is open. */
    fun ouverte(racine: File, nomMixer: String): Boolean {
        val (n, d) = CartesSonLinux.numero(nomMixer) ?: return false
        val hw = File(racine, "proc/asound/card$n/pcm${d}c/sub0/hw_params")
        val t = runCatching { hw.readText().trim() }.getOrNull() ?: return false
        return t.isNotEmpty() && !t.equals("closed", ignoreCase = true)
    }

    /** The processes (other than [moi]) that hold the capture device of [nomMixer]: only those whose descriptors may be read. */
    fun detenteurs(racine: File, nomMixer: String, moi: Long = ProcessHandle.current().pid()): List<Tenue> {
        val (n, d) = CartesSonLinux.numero(nomMixer) ?: return emptyList()
        val cible = "/dev/snd/pcmC${n}D${d}c"
        val r = ArrayList<Tenue>()
        for (p in File(racine, "proc").listFiles().orEmpty()) {
            val pid = p.name.toLongOrNull() ?: continue
            if (pid == moi) continue
            val tient = runCatching {
                File(p, "fd").listFiles().orEmpty().any { runCatching { java.nio.file.Files.readSymbolicLink(it.toPath()).toString() == cible }.getOrDefault(false) }
            }.getOrDefault(false)
            if (tient) r += Tenue(pid, nomDe(p), parentDe(p))
        }
        return r.sortedBy { it.pid }
    }

    /** The parent's pid, from `/proc/<pid>/stat` (« 123 (arecord) S 77 … »: the field after the state); 0 when unknown. */
    fun parentDe(p: File): Long =
        runCatching { File(p, "stat").readText().substringAfterLast(')').trim().split(' ').getOrNull(1)?.toLongOrNull() }.getOrNull() ?: 0L

    /**
     * « TellusMe », « SatMe-PC » when the command line says so, else the process's short name. An `arecord` (the last resort of
     * [MixersJava]) is named after the program that started it.
     */
    private fun nomDe(p: File): String {
        val cmd = runCatching { File(p, "cmdline").readText().replace('\u0000', ' ') }.getOrDefault("")
        val comm = runCatching { File(p, "comm").readText().trim() }.getOrDefault("")
        if (comm == "arecord") {
            val pere = parentDe(p)
            val d = File(p.parentFile, pere.toString())
            if (pere > 1 && d.isDirectory) nomDe(d).takeIf { it != "?" }?.let { return it }
        }
        return when {
            cmd.contains("tellus", ignoreCase = true) -> "TellusMe"
            cmd.contains("satme", ignoreCase = true) -> "SatMe-PC"
            comm.isNotEmpty() -> comm
            else -> "?"
        }
    }

    /** « carte « CODEC » occupée par un autre logiciel (TellusMe, processus 123) », « … (TellusMe ?) » when nobody can be named. */
    fun message(nomMixer: String, tenus: List<Tenue>): String {
        val carte = nomMixer.substringBefore(" [").trim().ifEmpty { nomMixer }
        val qui = if (tenus.isEmpty()) "TellusMe ?" else tenus.joinToString(", ") { "${it.nom}, processus ${it.pid}" }
        return "carte « $carte » $MARQUE ($qui)"
    }

    /**
     * Why [nomMixer] could not be opened, told plainly. [erreurs]: what Java threw on each format ([javax.sound.sampled.LineUnavailableException]
     * or not), [pris]: every format was refused without opening anything. Null when the card is not busy (the caller then says what it knows).
     * A busy card is recognised by Java's own words (« busy », « occupé »), by its capture stream open in /proc, or by a holder found.
     */
    fun diagnostic(racine: File?, nomMixer: String, erreurs: List<Throwable>, moi: Long = ProcessHandle.current().pid()): String? {
        val dit = erreurs.any { e -> val m = (e.message ?: "").lowercase(); m.contains("busy") || m.contains("occup") }
        val tous = racine?.let { runCatching { detenteurs(it, nomMixer, -1L) }.getOrDefault(emptyList()) }.orEmpty()
        // This program's own arecord child is this program too.
        val tenus = tous.filter { it.pid != moi && it.parent != moi }
        // Held by this very program (another capture of its own): not « another software ».
        if (tenus.isEmpty() && tous.isNotEmpty()) return null
        val ouverte = racine?.let { runCatching { ouverte(it, nomMixer) }.getOrDefault(false) } == true
        return if (dit || tenus.isNotEmpty() || ouverte) message(nomMixer, tenus) else null
    }
}
