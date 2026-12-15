/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.Ft8Cascade
import fr.f4ioz.satcombo.telemesure.LectureWav
import org.json.JSONObject
import java.io.File
import java.util.Base64

/**
 * The FT4/FT8 waterfall of a pass's recording, for the journal's replay: the same analysis as the live tab ([Ft8Cascade], 200 to 3000 Hz),
 * read from the WAV once and kept in rows a little coarser (one every [SAUT] analysis steps, [COLONNES] columns), as one base64 block the page
 * unrolls. Row *k* is at the recording's start + *k* × `pasMs`.
 */
object CascadeJournal {
    /** Analysis steps skipped between two rows kept (128 ms each): 3 gives a row every 384 ms. */
    const val SAUT = 3
    const val COLONNES = 256
    private val cache = object : LinkedHashMap<String, String>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 3
    }

    /** The rows of a recording: [nb] rows of [colonnes] bytes in [donnees], one every [pasMs] from the recording's start. */
    class Lignes(val donnees: ByteArray, val colonnes: Int, val nb: Int, val pasMs: Double, val basse: Int, val haute: Int)

    private val gardees = object : LinkedHashMap<String, Lignes?>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lignes?>?) = size > 3
    }

    fun json(f: File): String = synchronized(cache) { cache.getOrPut(f.path + "|" + f.lastModified() + "|" + f.length()) { calcule(f.readBytes()) } }

    /** The recording's rows (the video draws them frame by frame); null when it cannot be read. */
    fun lignes(f: File): Lignes? = synchronized(gardees) { gardees.getOrPut(f.path + "|" + f.lastModified() + "|" + f.length()) { analyse(f.readBytes()) } }

    internal fun calcule(octets: ByteArray): String {
        val l = analyse(octets) ?: return JSONObject().put("ok", false).put("raison", "wav illisible").toString()
        return JSONObject().put("ok", true).put("basse", l.basse).put("haute", l.haute).put("colonnes", l.colonnes).put("lignes", l.nb)
            .put("pasMs", l.pasMs).put("donnees", Base64.getEncoder().encodeToString(l.donnees)).toString()
    }

    internal fun analyse(octets: ByteArray): Lignes? {
        val (pcm, rate) = LectureWav.lis(octets) ?: return null
        // To 12 kHz by averaging (the recordings are 24 or 48 kHz).
        val facteur = Math.round(rate / 12_000.0).toInt().coerceAtLeast(1)
        val n = pcm.size / facteur
        val x = ShortArray(n) { i -> var s = 0; for (k in 0 until facteur) s += pcm[i * facteur + k]; (s / facteur).toShort() }
        val c = Ft8Cascade(BASSE_HZ, HAUTE_HZ, 512, 12_000, lignesMax = Int.MAX_VALUE / 4)
        var i = 0
        while (i < n) { val m = minOf(1024, n - i); c.verse(x.copyOfRange(i, i + m), m); i += m }
        val lignes = c.depuis(0L).filterIndexed { k, _ -> k % SAUT == 0 }
        val sortie = ByteArray(lignes.size * COLONNES)
        for ((r, l) in lignes.withIndex()) for (k in 0 until COLONNES) sortie[r * COLONNES + k] = maxOf(l[2 * k].toInt() and 0xFF, l[2 * k + 1].toInt() and 0xFF).toByte()
        return Lignes(sortie, COLONNES, lignes.size, c.pasMs * SAUT, BASSE_HZ, HAUTE_HZ)
    }

    const val BASSE_HZ = 200
    const val HAUTE_HZ = 3000
}
