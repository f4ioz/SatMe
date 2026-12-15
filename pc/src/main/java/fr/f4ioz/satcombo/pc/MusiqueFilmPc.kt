/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.SourcePcm
import java.awt.image.BufferedImage
import java.io.File

/**
 * Background music for the journal's films, from a file the user chose (SatMe carries none: the rights are theirs),
 * heard under the recordings and lowered while a voice is there (« ducking »), with a fade in and out; and the
 * film's own fade through black at its ends and between its cards and the pass.
 */
object MusiqueFilmPc {
    /** The music asked: [fichier] (any sound ffmpeg reads), its [niveau] (0..1 of full scale), lowered to [bas] times that under a voice when [duck]. */
    class Reglage(val fichier: File, val niveau: Float, val duck: Boolean,
                  /** The credit written on the closing card (a piece made by AI), null: none. */
                  val credit: String? = null,
                  /** For each frame of the film (1/[fps] s from the start): is there speech (the music is lowered) or not (it plays in full). Null: judged by the sound's energy. */
                  val parole: BooleanArray? = null, val fps: Int = 1)

    /** The recording's level (of full scale, per block) above which a voice is taken to be there. */
    const val SEUIL_VOIX = 0.012f
    /** Under a voice the music is this share of its level. */
    const val BAS = 0.22f
    private const val ATTAQUE_MS = 60.0
    private const val RELACHE_MS = 700.0
    const val FONDU_S = 1.5

    /**
     * Where speech is, in real time (ms), for the music to be lowered there and heard in full elsewhere: the lines of the [repliques]
     * (subtitles) and the [voix] messages, a little around ([AUTOUR_PAROLE_MS]), lines closer than [TROU_PAROLE_MS] joined; [phonie]
     * (the passes' voice zones) stands in when there is nothing else. Empty: nothing known (the sound's energy is used then).
     */
    fun zonesParole(repliques: List<LongRange>, voix: List<LongRange>, phonie: List<LongRange>): List<LongRange> {
        val src = (repliques + voix).ifEmpty { phonie }
        val out = ArrayList<LongRange>()
        for (r in src.map { (it.first - AUTOUR_PAROLE_MS)..(it.last + AUTOUR_PAROLE_MS) }.sortedBy { it.first }) {
            val d = out.lastOrNull()
            if (d != null && r.first <= d.last + TROU_PAROLE_MS) out[out.size - 1] = d.first..maxOf(d.last, r.last) else out += r
        }
        return out
    }
    const val AUTOUR_PAROLE_MS = 600L
    const val TROU_PAROLE_MS = 1_200L

    /** The music made into mono samples at [rate], at most [secondes] long (looped if shorter), by ffmpeg; null when it cannot be read. */
    fun decode(ff: String, f: File, rate: Int, secondes: Double): ShortArray? = runCatching {
        val p = ProcessBuilder(ff, "-v", "error", "-i", f.absolutePath, "-t", "%.1f".format(java.util.Locale.US, secondes), "-ac", "1", "-ar", "$rate", "-f", "s16le", "-")
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val b = p.inputStream.readBytes(); p.waitFor()
        if (b.size < 2) return@runCatching null
        ShortArray(b.size / 2) { i -> ((b[2 * i].toInt() and 0xFF) or (b[2 * i + 1].toInt() shl 8)).toShort() }
    }.getOrNull()

    /**
     * [voix] (the recordings' sound, null: none) with [musique] under it, [total] samples long at [rate]: the music looped,
     * at [Reglage.niveau], lowered under a voice (a block of 20 ms above [SEUIL_VOIX]; down in 60 ms, back up in 0.7 s),
     * faded in over [FONDU_S] and out over the same at the end.
     */
    fun mixe(voix: SourcePcm?, rate: Int, musique: ShortArray, r: Reglage, total: Long): SourcePcm {
        val bloc = rate / 50
        val tmp = ShortArray(bloc)
        var pos = 0L
        var gain = 1f
        val a = Math.exp(-1000.0 / (ATTAQUE_MS * 50.0)).toFloat() // per 20 ms block: the share of the old gain kept
        val rl = Math.exp(-1000.0 / (RELACHE_MS * 50.0)).toFloat()
        val fondu = (FONDU_S * rate).toLong().coerceAtLeast(1)
        var fini = voix == null
        return SourcePcm { buf ->
            var n = 0
            while (n < buf.size && pos < total) {
                val k = minOf(bloc.toLong(), total - pos, (buf.size - n).toLong()).toInt()
                java.util.Arrays.fill(tmp, 0, k, 0)
                // Exactly k samples of the voice, never more: a block cut short by the end of [buf] that read a whole 20 ms threw the rest
                // away, and the recording ran ahead of the pictures and the subtitles (+5.5 % with 8192-sample buffers at 24 kHz).
                var lus = 0
                while (!fini && lus < k) {
                    val dest = if (lus == 0 && k == bloc) tmp else ShortArray(k - lus)
                    val got = voix!!.lis(dest)
                    if (got <= 0) { fini = true; break }
                    if (dest !== tmp) System.arraycopy(dest, 0, tmp, lus, got)
                    lus += got
                }
                var e = 0.0; for (i in 0 until k) e += (tmp[i] / 32768.0) * (tmp[i] / 32768.0)
                val pa = r.parole
                val voixLa = r.duck && (if (pa != null) pa.getOrElse((pos * r.fps / rate).toInt()) { false } else Math.sqrt(e / k) > SEUIL_VOIX)
                val cible = if (voixLa) BAS else 1f
                // Down quickly, back up slowly.
                gain = if (cible < gain) cible + (gain - cible) * a else cible + (gain - cible) * rl
                for (i in 0 until k) {
                    val t = pos + i
                    val f = minOf(1f, minOf(t.toFloat() / fondu, (total - t).toFloat() / fondu)).coerceAtLeast(0f)
                    val m = musique[(t % musique.size).toInt()] * r.niveau * gain * f
                    buf[n + i] = (tmp[i] + m).toInt().coerceIn(-32768, 32767).toShort()
                }
                n += k; pos += k
            }
            n
        }
    }

    /** The factor (0..1) a frame [k] of [total] is shown with: dark at the ends and at [bornes] (frames where the cards meet the pass), [nd] frames each way. */
    fun facteur(k: Int, total: Int, bornes: List<Int>, nd: Int): Float {
        if (nd <= 0) return 1f
        // The ends fade from black; a boundary dips: the nearer to it, the darker.
        val ends = minOf(k + 0.5f, total - k - 0.5f) / nd
        val dip = bornes.minOfOrNull { b -> (Math.abs(k - b) + 0.5f) / nd } ?: 1f
        return minOf(1f, ends, dip).coerceIn(0f, 1f)
    }

    /** A copy of [b] darkened to [f] (never the image itself: the cards are drawn once and shown many times). */
    fun assombri(b: BufferedImage, f: Float): BufferedImage {
        if (f >= 0.999f) return b
        val c = BufferedImage(b.width, b.height, BufferedImage.TYPE_INT_RGB)
        val g = c.createGraphics()
        try { g.drawImage(b, 0, 0, null); g.color = java.awt.Color(0, 0, 0, Math.round(255 * (1f - f))); g.fillRect(0, 0, b.width, b.height) } finally { g.dispose() }
        return c
    }

    /**
     * The radio's background noise lowered where there is neither voice nor data: [src] (the film's sound, frame after frame) at
     * 1 - [quantite] of its level in the frames [garde] says false (a frame is 1/[fps] s from the start), whole in the others; the
     * change is smoothed over about 30 ms so that nothing clicks. The music added after is not touched: it is heard there.
     */
    fun attenue(src: SourcePcm, rate: Int, garde: BooleanArray, fps: Int, quantite: Float): SourcePcm {
        val q = quantite.coerceIn(0f, 1f)
        if (q <= 0f) return src
        val a = Math.exp(-1.0 / (0.03 * rate)).toFloat()
        var i = 0L; var g = 1f
        return SourcePcm { buf ->
            val n = src.lis(buf)
            for (k in 0 until n) {
                val fr = ((i + k) * fps / rate).toInt()
                val cible = if (fr < garde.size && !garde[fr]) 1f - q else 1f
                g = cible + (g - cible) * a
                buf[k] = (buf[k] * g).toInt().coerceIn(-32768, 32767).toShort()
            }
            i += maxOf(n, 0)
            n
        }
    }
}
