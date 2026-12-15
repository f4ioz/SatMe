/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.audio

import fr.f4ioz.satcombo.sdr.Fft
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * The rows of an audio waterfall (frequency / time), made once from the sound a decoder already hears: one FFT, about ten
 * a second at most, whatever the number of pages looking. Pure Kotlin (no page, no port, no Android import): SatMe-PC feeds
 * it from its sound broadcast, TellusMe (or a phone) can feed it from its own card.
 *
 * Each row is [bins] bytes from 0 Hz to [maxHz]: 0 for [DB_BAS] dBFS (a sine of full scale reads 0 dBFS) and 255 for
 * [DB_HAUT]. The FFT is [taille] points (about 20 Hz a bin: the smallest power of two over rate/24), Hann-windowed, taken on the newest samples of each
 * [cadenceMs]. The last [CAPACITE] rows are kept (ten seconds), so a page that polls twice a second misses nothing.
 */
class ChuteAudio(val maxHz: Int = 4000, val cadenceMs: Int = 100) {

    /** One row: its number, the time of the sound it ends (ms), the bytes. */
    class Ligne(val seq: Long, val ms: Long, val octets: ByteArray)

    private var rate = 0
    private var taille = 0
    private var fen = DoubleArray(0)
    private var re = DoubleArray(0)
    private var im = DoubleArray(0)
    private var bins = 0
    private var anneau = FloatArray(0)
    private var ecrit = 0L
    private var prochain = 0L
    private val lignes = ArrayDeque<Ligne>()
    private var seq = 0L
    @Volatile private var dernierMs = 0L
    @Volatile private var niveauDb = -120.0

    /** The sound is here: a block of [n] samples at [fs] Hz, ending at [maintenantMs]. */
    @Synchronized fun pousse(pcm: ShortArray, n: Int, fs: Int, maintenantMs: Long) {
        if (n <= 0 || fs < 4000) return
        if (fs != rate) prepare(fs)
        var somme = 0.0
        for (i in 0 until n) { val v = pcm[i] / 32768f; anneau[((ecrit + i) % anneau.size).toInt()] = v; somme += v * v }
        ecrit += n
        niveauDb = 10 * log10(maxOf(somme / n, 1e-12))
        dernierMs = maintenantMs
        val pas = (fs.toLong() * cadenceMs / 1000L).coerceAtLeast(1)
        // Late by seconds (a pause): begin again at once, never a burst of rows.
        if (ecrit - prochain > pas * 4) prochain = ecrit - pas
        while (ecrit >= prochain + taille) {
            ligneAu(prochain + taille, maintenantMs - (ecrit - prochain - taille) * 1000L / fs)
            prochain += pas
        }
    }

    private fun prepare(fs: Int) {
        rate = fs
        taille = Integer.highestOneBit(maxOf(512, fs / 24)).let { if (it < fs / 24) it * 2 else it }.coerceIn(512, 4096)
        fen = DoubleArray(taille) { 0.5 - 0.5 * cos(2.0 * PI * it / (taille - 1)) }
        re = DoubleArray(taille); im = DoubleArray(taille)
        bins = (maxHz.toLong() * taille / fs).toInt().coerceIn(8, taille / 2)
        anneau = FloatArray(taille * 4)
        ecrit = 0; prochain = 0; lignes.clear()
    }

    /** The row for the [taille] samples ending at [fin] (exclusive). */
    private fun ligneAu(fin: Long, ms: Long) {
        for (i in 0 until taille) { re[i] = anneau[((fin - taille + i) % anneau.size).toInt()] * fen[i]; im[i] = 0.0 }
        Fft.transform(re, im)
        val ref = taille / 4.0
        val o = ByteArray(bins)
        for (k in 0 until bins) {
            val db = 20 * log10(maxOf(sqrt(re[k] * re[k] + im[k] * im[k]) / ref, 1e-9))
            o[k] = (((db - DB_BAS) / (DB_HAUT - DB_BAS)) * 255).toInt().coerceIn(0, 255).toByte()
        }
        lignes.addLast(Ligne(++seq, ms, o))
        while (lignes.size > CAPACITE) lignes.removeFirst()
    }

    /** Hz between two bytes of a row (0 until the sound arrives). */
    @Synchronized fun pasHz(): Double = if (taille == 0) 0.0 else rate.toDouble() / taille

    /** The rows after number [depuis] (the last [max] at most). */
    @Synchronized fun depuis(depuis: Long, max: Int = 40): List<Ligne> = lignes.filter { it.seq > depuis }.takeLast(max)

    /**
     * What `api/son/chute` answers: `actif` (sound seen in the last 2 s), the rate, `bins` bytes from 0 to `haut` Hz by `pas`,
     * the scale (`dbBas`, `dbHaut`), `seq` (the newest row) and the `lignes` after [depuis] (`s`, `t`, `d` in base 64).
     */
    @Synchronized fun json(depuis: Long, maintenantMs: Long): JSONObject {
        val l = depuis(depuis)
        return JSONObject().put("ok", true).put("actif", maintenantMs - dernierMs < 2000L && dernierMs > 0).put("rate", rate)
            .put("bins", bins).put("bas", 0).put("haut", Math.round(bins * pasHz())).put("pas", Math.round(pasHz() * 100) / 100.0)
            .put("dbBas", DB_BAS).put("dbHaut", DB_HAUT).put("niveau", Math.round(niveauDb * 10) / 10.0).put("seq", seq)
            .put("cadenceMs", cadenceMs)
            .put("lignes", JSONArray(l.map { JSONObject().put("s", it.seq).put("t", it.ms).put("d", Base64.getEncoder().encodeToString(it.octets)) }))
    }

    companion object {
        const val CAPACITE = 100
        const val DB_BAS = -110
        const val DB_HAUT = -10
    }
}
