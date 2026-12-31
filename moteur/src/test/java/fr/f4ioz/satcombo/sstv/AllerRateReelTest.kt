/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.sdr.Fft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10

/**
 * The QO-100 receiver's sound of 27/12/2026, 11:03–11:07 UTC, when « il y avait de la SSTV, rien n'est décodé ».
 * The transponder search went to « Scottie S1 » on 10 489,618 at 11:03:28: a clean Scottie S1 (OK2DGB) came there
 * until 11:05:12, its header gone by, its sync pulses weak (a few dB over the noise, 50–100 Hz high) — the train hunt
 * never started it; the search then left it for a « Robot 72 » on 10 489,625 (only noise in the sound there), and came
 * back at 11:06 onto the next Scottie S1, again never started.
 *
 * Replayed as SatMe-PC does now: the decoder started on the picture without its header (« prise en route ») 1.5 s after
 * the move, in the mode the search read; the receiver held there (the sound up to 11:05:12 only: the dial moved after).
 * Read only; skipped without the recording. SATME_ALLER_WAV: the continuous recording (a copy: the station's own one
 * is read only once its « .temps » says it is over), SATME_ALLER_DEBUT the epoch ms of its first sample (default its
 * « .temps »). Diagnostics: SATME_ALLER_SPECTRE, SATME_ALLER_PLI (a-b,… s), SATME_ALLER_TOPS (a:b:mode,…),
 * SATME_ALLER_FORCE (s:mode,…), SATME_ALLER_SORTIE (a folder for the PNGs), seconds from 11:02:30.
 */
class AllerRateReelTest {

    private fun fichier(): File? {
        val env = System.getenv("SATME_ALLER_WAV")?.takeIf { it.isNotBlank() }?.let { File(it) }
        if (env != null) return env.takeIf { it.isFile }
        // The station's own copy only once its recording is over (« fin » written): never read while written.
        val f = File(System.getProperty("user.home"), ".satme/enregistrements/SatMe_QO-100_20261227_103835Z.wav")
        val temps = File(f.path.removeSuffix(".wav") + ".temps")
        val fini = runCatching { temps.readLines().any { it.startsWith("fin=") && it != "fin=0" } }.getOrDefault(false)
        return f.takeIf { it.isFile && fini }
    }

    /** The recording's first sample, ms since the epoch. */
    private fun debutMs(f: File): Long {
        System.getenv("SATME_ALLER_DEBUT")?.toLongOrNull()?.let { return it }
        val t = File(f.path.removeSuffix(".wav") + ".temps")
        return runCatching { t.readLines().first { it.startsWith("debut=") }.substringAfter("=").toLong() }.getOrNull() ?: 1_798_367_915_419L
    }

    /** 27/12/2026 at [h]:[m]:[s] UTC, epoch ms. */
    private fun utc(h: Int, m: Int, s: Int) = 1_798_329_600_000L + 1000L * (h * 3600 + m * 60 + s)

    /** The decoder as live (continuous), fed [pcm]; [prise]: started in [mode] at that sample. The best picture. */
    private fun decode(pcm: ShortArray, rate: Int, prise: Int?, mode: SstvMode?): Triple<SstvMode, IntArray, Int>? {
        var best: Triple<SstvMode, IntArray, Int>? = null
        val dec = SstvDecoder(rate, object : SstvDecoder.Listener {
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                if (linesDone > (best?.third ?: 0)) best = Triple(mode, pixels.copyOf(), linesDone)
            }
        })
        dec.continuous = true
        var i = 0
        while (i < pcm.size) {
            val n = minOf(1024, pcm.size - i)
            if (prise != null && mode != null && i <= prise && prise < i + n && !dec.decoding) dec.forceStart(mode)
            dec.feed(pcm.copyOfRange(i, i + n), n)
            i += n
        }
        dec.finish()
        return best
    }

    @Test fun `the Scottie S1 gone to at 11 03 28 is decoded once started on it`() {
        val f = fichier()
        assumeTrue(f != null)
        val debut = debutMs(f!!)
        // SATME_ALLER_DE (second of the day, UTC): diagnostics only, 300 s from there.
        System.getenv("SATME_ALLER_DE")?.toLongOrNull()?.let { s ->
            val de = 1_798_329_600_000L + 1000L * s
            val (p, r) = fenetre(f, (de - debut) / 1000.0, 300.0) ?: return
            diagnostics(p, r, de)
            return
        }
        val de = utc(11, 2, 30)
        val (tout, rate) = fenetre(f, (de - debut) / 1000.0, 300.0) ?: run { assumeTrue(false); return }
        assumeTrue(tout.size > rate * 160)
        diagnostics(tout, rate, de)
        // The receiver on 10 489,618 from 11:03:28 to 11:05:12 (the search moved it then).
        val a = ((utc(11, 3, 20) - de) * rate / 1000).toInt()
        val b = ((utc(11, 5, 12) - de) * rate / 1000).toInt()
        val pcm = tout.copyOfRange(a, b)
        val scottie = SstvMode.byName("Scottie S1")!!
        // Before: the decoder alone (header gone by, train hunt on) starts nothing.
        val seul = decode(pcm, rate, null, null)
        println("Aller réel, décodeur seul : " + (seul?.let { "${it.first.name} ${it.third} lignes" } ?: "aucune image"))
        // Now: started 1.5 s after the move, in the mode the search read.
        val prise = ((utc(11, 3, 28) + TenueAllerSstv.DELAI_PRISE_MS - utc(11, 3, 20)) * rate / 1000).toInt()
        val img = decode(pcm, rate, prise, scottie)
        assertNotNull("rien décodé après la prise en route", img)
        val (m, px, lignes) = img!!
        val h = minOf(lignes, m.height)
        val note = ClassementSstv.analyse(px, m.width, h, m.height, false).note
        println("Aller réel, pris en route : ${m.name}, $h lignes, note $note")
        System.getenv("SATME_ALLER_SORTIE")?.let { d -> png(File(d, "aller_reel_scottie.png"), m, px, h) }
        assertEquals("Scottie S1", m.name)
        assertTrue("$h lignes", h >= 200)
        assertTrue("note $note", note >= 70)
    }

    private fun png(f: File, m: SstvMode, px: IntArray, h: Int) {
        val bi = java.awt.image.BufferedImage(m.width, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until m.width) bi.setRGB(x, y, px[y * m.width + x] and 0xFFFFFF)
        f.parentFile.mkdirs(); javax.imageio.ImageIO.write(bi, "png", f)
    }

    private fun diagnostics(pcm: ShortArray, rate: Int, de: Long) {
        if (System.getenv("SATME_ALLER_SPECTRE") != null) spectre(pcm, rate, de)
        System.getenv("SATME_ALLER_PLI")?.split(",")?.forEach { x ->
            val (a, b) = x.split("-").map { it.toInt() }
            pli(pcm, rate, de, a, b)
        }
        System.getenv("SATME_ALLER_TOPS")?.split(",")?.forEach { x ->
            val (a, b, nom) = x.split(":")
            tops(pcm, rate, de, a.toInt(), b.toInt(), SstvMode.ALL.first { it.name == nom })
        }
        System.getenv("SATME_ALLER_FORCE")?.split(",")?.forEach { x ->
            val (s0, nom) = x.split(":")
            force(pcm, rate, de, s0.toInt(), SstvMode.ALL.first { it.name == nom })
        }
    }

    private fun heure(de: Long, ms: Long): String {
        val t = (de + ms) / 1000 % 86_400
        return "%02d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60)
    }

    /**
     * The sound from [a] to [b] s (into the window) folded over each mode's line: per 1 ms of the line, the share of
     * 1 000–1 450 Hz in 1 000–2 400 Hz (a sync shows as a bump), its contrast, and where the sync tone sits.
     */
    private fun pli(pcm: ShortArray, rate: Int, de: Long, a: Int, b: Int) {
        val n = 256
        val w = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        val hop = rate / 1000.0
        val trames = ((b - a) * 1000)
        val bas = DoubleArray(trames); val prof = Array(trames) { DoubleArray(20) }
        for (t in 0 until trames) {
            val k0 = a * rate + (t * hop).toInt()
            if (k0 + n > pcm.size) break
            val re = DoubleArray(n) { pcm[k0 + it] * w[it] }; val im = DoubleArray(n)
            Fft.transform(re, im)
            var tot = 0.0; var s = 0.0
            for (j in 0 until n / 2) {
                val f = j * rate.toDouble() / n; val e = re[j] * re[j] + im[j] * im[j]
                if (f in 1000.0..2400.0) tot += e
                if (f in 1000.0..1450.0) s += e
                val q = ((f - 1000) / 50).toInt(); if (f >= 1000 && q < 20) prof[t][q] += e
            }
            bas[t] = s / (tot + 1e-9)
        }
        for (m in SstvMode.ALL) {
            val p = m.blockMs
            val bins = p.toInt()
            val pl = DoubleArray(bins); val c = IntArray(bins)
            for (t in 0 until trames) { val k = ((t % p) ).toInt().coerceAtMost(bins - 1); pl[k] += bas[t]; c[k]++ }
            for (k in 0 until bins) pl[k] /= maxOf(1, c[k])
            // The sync's width, smoothed.
            val sw = m.syncMs.toInt().coerceAtLeast(3)
            val lisse = DoubleArray(bins) { k -> (0 until sw).sumOf { pl[(k + it) % bins] } / sw }
            val kMax = lisse.indices.maxBy { lisse[it] }
            val med = lisse.sorted()[bins / 2]
            println("Pli %s %ds–%ds %s : contraste %.2f, top à %d ms".format(heure(de, a * 1000L), a, b, m.name, lisse[kMax] / med, kMax))
            if (m.name in setOf("Scottie S1", "Robot 72", "Martin M1", "Scottie S2", "Martin M2") && lisse[kMax] / med > 1.3) {
                // Where the sync tone sits: the profile inside the top against the rest of the line.
                val dans = DoubleArray(20); val hors = DoubleArray(20)
                for (t in 0 until trames) { val k = (t % p).toInt(); val d = ((k - kMax + bins) % bins) < sw
                    for (q in 0 until 20) if (d) dans[q] += prof[t][q] else hors[q] += prof[t][q] }
                val sd = dans.sum(); val sh = hors.sum()
                println("   ton du top (50 Hz de 1000) : " + (0 until 20).joinToString(" ") { "%.1f".format(10 * log10((dans[it] / sd + 1e-12) / (hors[it] / sh + 1e-12))) })
            }
        }
    }

    /**
     * The decoder's own view of the sync pulses from [a] to [b] s: its band-pass and discriminator (narrow reading),
     * the line of [m] fitted on the folded frequency (period and phase), then per line the sync window's mean
     * frequency and its share of samples under 1 350 Hz — what the idle train hunt votes on.
     */
    private fun tops(pcm: ShortArray, rate: Int, de: Long, a: Int, b: Int, m: SstvMode) {
        val x = pcm.copyOfRange(a * rate, minOf(pcm.size, b * rate))
        BandePasseSstv.Causal(rate).traite(x, x.size)
        val f = FloatArray(x.size); val fn = FloatArray(x.size)
        Demodulator(rate).process(x, x.size, f, fn)
        val spms = rate / 1000.0
        val sl = (m.syncMs * spms).toInt()
        var best = Triple(Double.MAX_VALUE, 0.0, 0)
        for (ppm in -400..400 step 10) {
            val p = m.blockMs * spms * (1 + ppm / 1e6)
            val lignes = ((x.size - sl) / p).toInt()
            val pl = DoubleArray(p.toInt() + 1)
            for (l in 0 until lignes) { val o = (l * p).toInt(); for (k in 0 until p.toInt()) pl[k] += fn[o + k].coerceIn(1000f, 1700f) }
            for (k in 0 until p.toInt() - sl) { var s = 0.0; for (j in 0 until sl) s += pl[k + j]; s /= sl * lignes.toDouble(); if (s < best.first) best = Triple(s, p, k) }
        }
        val (moy, p, ph) = best
        println("Tops %s %s : période %.2f ms (%+.0f ppm), top moyen %.0f Hz".format(heure(de, a * 1000L), m.name, p / spms, (p / (m.blockMs * spms) - 1) * 1e6, moy))
        val lignes = ((x.size - ph - sl) / p).toInt()
        val moyennes = ArrayList<Double>(); val parts = ArrayList<Double>()
        for (l in 0 until lignes) {
            val o = (ph + l * p).toInt()
            var s = 0.0; var sous = 0
            for (j in 0 until sl) { s += fn[o + j]; if (fn[o + j] < 1350f) sous++ }
            moyennes += s / sl; parts += sous.toDouble() / sl
        }
        fun q(l: List<Double>, r: Double) = l.sorted()[((l.size - 1) * r).toInt()]
        println("   par ligne : fréquence du top p10 %.0f, médiane %.0f, p90 %.0f Hz ; part sous 1 350 Hz p10 %.2f, médiane %.2f, p90 %.2f ; lignes où plus de la moitié est sous 1 350 : %d/%d".format(
            q(moyennes, .1), q(moyennes, .5), q(moyennes, .9), q(parts, .1), q(parts, .5), q(parts, .9), parts.count { it > 0.5 }, lignes))
        // The rest of the line, for comparison: its narrow frequency's spread.
        var n = 0; var sous = 0
        for (l in 0 until lignes) { val o = (ph + l * p).toInt(); for (k in sl + (2 * spms).toInt() until (p - 2 * spms).toInt()) { n++; if (fn[o + k] < 1350f) sous++ } }
        println("   hors top : part sous 1 350 Hz %.3f".format(sous.toDouble() / n))
    }

    /** [m] started by hand at [s0] s into the window, as « prise en route »: what comes out. */
    private fun force(pcm: ShortArray, rate: Int, de: Long, s0: Int, m: SstvMode) {
        var best: Triple<SstvMode, IntArray, Int>? = null
        val dec = SstvDecoder(rate, object : SstvDecoder.Listener {
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                if (linesDone > (best?.third ?: 0)) best = Triple(mode, pixels.copyOf(), linesDone)
            }
        })
        var i = 0
        val debut = s0 * rate
        while (i < pcm.size) {
            val n = minOf(1024, pcm.size - i)
            if (i <= debut && debut < i + n) dec.forceStart(m)
            dec.feed(pcm.copyOfRange(i, i + n), n)
            i += n
        }
        dec.finish()
        val b = best
        if (b == null) { println("Forcé %s à %s : rien".format(m.name, heure(de, s0 * 1000L))); return }
        val h = minOf(b.third, b.first.height)
        val note = ClassementSstv.analyse(b.second, b.first.width, h, b.first.height, true).note
        println("Forcé %s à %s : %d lignes, note %d, correction %.0f Hz".format(m.name, heure(de, s0 * 1000L), h, note, dec.correctionHz))
        System.getenv("SATME_ALLER_SORTIE")?.let { d -> png(File(d, "force_${s0}_${m.name.replace(" ", "")}.png"), b.first, b.second, h) }
    }

    /** Every 2 s: the level per 100 Hz from 300 to 2 900 Hz (dB, the window's own floor at 0). */
    private fun spectre(pcm: ShortArray, rate: Int, de: Long) {
        val n = 4096
        val w = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        var s = 0
        while (s + rate * 2 <= pcm.size) {
            val p = DoubleArray(n / 2)
            var k = s
            while (k + n <= s + rate * 2) {
                val re = DoubleArray(n) { pcm[k + it] * w[it] }; val im = DoubleArray(n)
                Fft.transform(re, im)
                for (j in 0 until n / 2) p[j] += re[j] * re[j] + im[j] * im[j]
                k += n / 2
            }
            val bandes = (3 until 29).map { b -> val a = (b * 100 * n / rate); val z = ((b + 1) * 100 * n / rate); (a until z).sumOf { p[it] } / (z - a) }
            val plancher = bandes.sorted()[3].coerceAtLeast(1e-9)
            println(heure(de, s * 1000L / rate) + " " + bandes.joinToString(" ") { "%3.0f".format(10 * log10(it / plancher)) })
            s += rate * 2
        }
    }

    /** [secondes] of a mono 16-bit WAV from [depuisS], whatever its header says of its length (written still). */
    private fun fenetre(f: File, depuisS: Double, secondes: Double): Pair<ShortArray, Int>? = RandomAccessFile(f, "r").use { r ->
        val t = ByteArray(12); r.readFully(t)
        if (String(t, 0, 4) != "RIFF") return null
        var rate = 0
        while (r.filePointer + 8 <= r.length()) {
            val c = ByteArray(8); r.readFully(c)
            val id = String(c, 0, 4)
            val taille = ByteBuffer.wrap(c, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            if (id == "fmt ") {
                val b = ByteArray(taille.toInt()); r.readFully(b)
                rate = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
            } else if (id == "data") {
                val o = r.filePointer + (depuisS * rate).toLong() * 2
                if (o >= r.length()) return null
                val n = minOf((secondes * rate).toLong(), (r.length() - o) / 2).toInt()
                val b = ByteArray(n * 2); r.seek(o); r.readFully(b)
                val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
                return ShortArray(n) { bb.getShort() } to rate
            } else r.seek(r.filePointer + taille + (taille and 1))
        }
        null
    }
}
