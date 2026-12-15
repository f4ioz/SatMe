/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * A bench, not a test: the cutters (the usual one, by over; « Traduction parlée »'s, by phrase) run on recordings of the station,
 * fed in 20 ms blocks as the sound card gives them. Skipped unless `SATME_BANC_PHONIE` names a folder of WAV files (16-bit mono);
 * writes `decoupes.json` there: per file and per cutter, each piece's start and length (s from the file's start) and when it was
 * ready (the block that closed it), and `decoupe-<cutter>/<file>-<n>.wav`: what the engine is given (16 kHz, normalised).
 */
class BancDecoupeTest {

    @Test fun banc() {
        val d = System.getenv("SATME_BANC_PHONIE")?.let(::File)
        assumeTrue(d != null && d.isDirectory)
        val sortie = JSONObject()
        val decoupes = linkedMapOf<String, () -> DecoupeVoix>("avant" to { DecoupeVoix(maxS = 25.0) }, "apres" to { DecoupeVoix.parPhrase() })
        for (f in d!!.listFiles { x -> x.name.startsWith("flux_") && x.name.endsWith(".wav") }!!.sorted()) {
            val (pcm, rate) = litWav(f.readBytes())
            val j = JSONObject()
            for ((nom, fabrique) in decoupes) {
                val dossier = File(d, "decoupe-$nom").apply { mkdirs() }
                val c = CapteurPhonie(fabrique)
                val bloc = rate / 50
                val l = JSONArray()
                var i = 0
                fun note(p: CapteurPhonie.Piece, pretMs: Long) {
                    val n = l.length()
                    File(dossier, f.name.removeSuffix(".wav") + "-$n.wav").writeBytes(ParoleTraduite.wav(ParoleTraduite.enShorts(DecoupeVoix.normalise(p.segment.pcm), 0.99f), 16_000))
                    l.put(JSONObject().put("debut", p.debutMs / 1000.0).put("duree", p.segment.dureeS).put("pret", pretMs / 1000.0).put("suite", p.segment.suite)
                        .put("fichier", "decoupe-$nom/" + f.name.removeSuffix(".wav") + "-$n.wav"))
                }
                while (i < pcm.size) {
                    val n = minOf(bloc, pcm.size - i)
                    val finMs = (i + n) * 1000L / rate
                    c.pousse(pcm.copyOfRange(i, i + n), n, rate, finMs).forEach { note(it, finMs) }
                    i += n
                }
                c.vide().forEach { note(it, pcm.size * 1000L / rate) }
                j.put(nom, l)
            }
            sortie.put(f.name, j)
        }
        File(d, "decoupes.json").writeText(sortie.toString(1))
    }

    private fun litWav(b: ByteArray): Pair<ShortArray, Int> {
        val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        var p = 12; var rate = 16_000
        while (p + 8 <= b.size) {
            val id = String(b, p, 4); val n = bb.getInt(p + 4)
            if (id == "fmt ") rate = bb.getInt(p + 12)
            if (id == "data") { val m = minOf(n, b.size - p - 8) / 2; return ShortArray(m) { bb.getShort(p + 8 + 2 * it) } to rate }
            p += 8 + n + (n and 1)
        }
        return ShortArray(0) to rate
    }
}
