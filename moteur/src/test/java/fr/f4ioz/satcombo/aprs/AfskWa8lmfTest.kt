/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import fr.f4ioz.satcombo.aprs.AfskBancTest.Companion.gauss
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/**
 * The public yardstick for 1200-baud receivers: the WA8LMF TNC Test CD (wa8lmf.net/TNCtest), its
 * tracks as mono 16-bit WAV files in a folder given by `-Dsatme.wa8lmf=…` (or SATME_WA8LMF):
 * piste1.wav (40 minutes of Los Angeles traffic, flat), piste2.wav (the same, de-emphasized),
 * piste3.wav (100 identical Mic-E bursts), piste4.wav (a mobile driving around). Counts the frames
 * with a right FCS each receiver setting delivers (one frame heard by several slicers counts once).
 *
 * Published figures for Direwolf 1.7/1.8: track 1 some 1005-1018 without bit fixing, 1020-1035 with;
 * track 2 some 1000-1010. Hardware TNCs: some 800-900 on track 1.
 *
 * Off by default: some minutes of CPU per track.
 */
class AfskWa8lmfTest {

    companion object {
        /** Reads a mono (or first-channel) 16-bit WAV in pieces: its rate, then the samples a buffer at a time. */
        fun litWav(f: File, tampon: Int = 1 shl 16, surBloc: (ShortArray, Int) -> Unit): Int {
            RandomAccessFile(f, "r").use { raf ->
                val tete = ByteArray(12); raf.readFully(tete)
                var frequence = 0; var voies = 1
                val h = ByteArray(8)
                while (true) {
                    raf.readFully(h)
                    val bb = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
                    val id = String(h, 0, 4); val taille = bb.getInt(4).toLong() and 0xFFFFFFFFL
                    if (id == "fmt ") {
                        val fmt = ByteArray(taille.toInt()); raf.readFully(fmt)
                        val fb = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                        voies = fb.getShort(2).toInt(); frequence = fb.getInt(4)
                        if (taille and 1L == 1L) raf.skipBytes(1)
                        continue
                    }
                    if (id != "data") { raf.seek(raf.filePointer + taille + (taille and 1L)); continue }
                    val reste = minOf(taille, raf.length() - raf.filePointer)
                    val octets = ByteArray(tampon * 2 * voies)
                    val pcm = ShortArray(tampon)
                    var lu = 0L
                    while (lu < reste) {
                        val n = minOf(octets.size.toLong(), reste - lu).toInt()
                        raf.readFully(octets, 0, n)
                        lu += n
                        val k = n / 2 / voies
                        val b = ByteBuffer.wrap(octets).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until k) pcm[i] = b.getShort(i * 2 * voies)
                        surBloc(pcm, k)
                    }
                    return frequence
                }
            }
        }

        /** What one receiver setting got from one track: frames delivered, distinct ones, how they came. */
        class Compte(val trames: Int, val distinctes: Int, val stats: StatsAfsk, val secondes: Double)

        fun compte(f: File, r: ReglagesAfsk): Compte {
            var d: AfskDemodulateur? = null
            var n = 0
            val vues = HashSet<String>()
            val t0 = System.nanoTime()
            litWav(f) { pcm, k ->
                val dem = d ?: AfskDemodulateur(frequenceDe(f), r) { }.also { x ->
                    x.surReception = { rec -> n++; vues += rec.octets.joinToString("") { "%02x".format(it) } }
                    d = x
                }
                dem.traite(pcm, k)
            }
            return Compte(n, vues.size, d?.statistiques ?: StatsAfsk(), (System.nanoTime() - t0) / 1e9)
        }

        private fun frequenceDe(f: File): Int {
            RandomAccessFile(f, "r").use { raf ->
                raf.seek(12)
                val h = ByteArray(8)
                while (true) {
                    raf.readFully(h)
                    val bb = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
                    val taille = bb.getInt(4).toLong() and 0xFFFFFFFFL
                    if (String(h, 0, 4) == "fmt ") {
                        val fmt = ByteArray(16); raf.readFully(fmt)
                        return ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
                    }
                    raf.seek(raf.filePointer + taille + (taille and 1L))
                }
            }
        }

        private val SANS = ReglagesAfsk.APRS.copy(correction = CorrectionBits.AUCUNE)
        val REGLAGES = listOf(
            "sans correction" to SANS,
            "1 bit" to ReglagesAfsk.APRS.copy(correction = CorrectionBits.UN_BIT),
            "défaut (2 bits)" to ReglagesAfsk.APRS,
            // The receiver without its pre-emphasized pair, for comparison (SATME_WA8LMF_REGLAGES=x-…).
            "x-sans préacc. sans correction" to SANS.copy(preaccentuation = false),
            "x-sans préacc. défaut" to ReglagesAfsk.APRS.copy(preaccentuation = false),
        )
    }

    @Test
    fun pistes() {
        val dossier = (System.getProperty("satme.wa8lmf") ?: System.getenv("SATME_WA8LMF"))?.let(::File)
        assumeTrue(dossier != null && dossier.isDirectory)
        val seules = (System.getenv("SATME_WA8LMF_PISTES") ?: "1,2,3,4").split(',').map { it.trim() }
        val choix = (System.getenv("SATME_WA8LMF_REGLAGES") ?: "").split(',').filter { it.isNotBlank() }
        for (p in seules) {
            val f = File(dossier, "piste$p.wav")
            if (!f.isFile) { println("piste $p : absente"); continue }
            for ((nom, r) in REGLAGES) {
                if (if (choix.isEmpty()) nom.startsWith("x-") else choix.none { nom.startsWith(it) }) continue
                val c = compte(f, r)
                println("WA8LMF piste $p | $nom | ${c.trames} trames (${c.distinctes} distinctes) | ${c.stats.ligne()} | %.0f s".format(c.secondes))
            }
        }
    }

    /**
     * No frame out of noise: [secondes] of white noise (`-Dsatme.bruit=3600` for an hour) at 44.1 kHz,
     * strong and weak, through the full receiver with bit mending.
     */
    @Test
    fun bruit_aucune_trame() {
        val secondes = (System.getProperty("satme.bruit") ?: System.getenv("SATME_BRUIT"))?.toIntOrNull()
        assumeTrue(secondes != null && secondes > 0)
        val f = 44_100
        val rnd = Random(20261218)
        var n = 0
        val d = AfskDemodulateur(f, ReglagesAfsk.APRS) { }
        d.surReception = { n++ }
        val bloc = ShortArray(f)
        val t0 = System.nanoTime()
        for (s in 0 until secondes!!) {
            // The level wanders between -40 and -6 dBFS minute by minute, as a squelch left open would.
            val sigma = 32767 * Math.pow(10.0, (-40.0 + 34.0 * ((s / 60) % 7) / 6) / 20)
            for (i in bloc.indices) bloc[i] = (rnd.gauss() * sigma).coerceIn(-32768.0, 32767.0).toInt().toShort()
            d.traite(bloc)
        }
        println("bruit $secondes s : $n trames, ${d.statistiques.ligne()}, %.0f s".format((System.nanoTime() - t0) / 1e9))
        assertEquals(0, n)
    }
}
