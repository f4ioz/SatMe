/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The receiver stepped by SatMe under a picture (QO-100, 27/12/2026: the analyser's wheel, +100 Hz three times, then
 * −400 Hz, during Robot 36 pictures): the decoder told of each step ([SuiviVfoSstv]) keeps the picture's colours.
 */
class SstvVfoSuiviTest {

    private val fs = 11_025

    /** Colour bars on every line: a colour cast shows on all of them. */
    private fun barres(m: SstvMode): IntArray {
        val cols = intArrayOf(0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0x00FFFF, 0x808080)
        return IntArray(m.width * m.height) { p -> cols[(p % m.width) * 8 / m.width] or 0xFF000000.toInt() }
    }

    private class Sortie(val image: AfcBanc.Image?, val suivis: Int, val corrections: Int)

    /**
     * [pcm] heard through a receiver stepped by [pas] (time s, receiver Hz) as the interface commands them; the tones
     * go down by [sens] × its position. Its sound comes [latenceMs] after the order; SatMe reads the position
     * [lectureMs] after it. [suivi]: the decoder told ([SuiviVfoSstv]); [afc]: the automatic tuning moves it too.
     */
    private fun decode(pcm: ShortArray, pas: List<Pair<Double, Long>>, suivi: Boolean, sens: Int = 1, afc: Boolean = false,
                       latenceMs: Int = 0, lectureMs: Int = 0, bloc: Int = 1024): Sortie {
        var image: AfcBanc.Image? = null
        val dec = SstvDecoder(fs, object : SstvDecoder.Listener {
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                if (linesDone >= mode.height / 2 && image == null) image = AfcBanc.Image(mode, pixels.copyOf(), linesDone)
            }
        }).also { it.continuous = true }
        val s = if (suivi) SuiviVfoSstv(fs) else null
        val a = if (afc) SstvAfc(fs) else null
        var afcHz = 0L
        val cible = object : CibleAfc {
            override fun sens() = sens
            override val couplee = latenceMs == 0
            override fun position() = afcHz
            override fun deplace(hz: Int) { afcHz += hz }
        }
        val c = s?.surveille(cible) ?: cible
        fun operateur(t: Double): Long = pas.filter { it.first <= t }.sumOf { it.second }
        val d = AfcBanc.Decaleur(fs)
        val x = ShortArray(bloc); val y = ShortArray(bloc)
        var i = 0
        while (i < pcm.size) {
            val n = minOf(bloc, pcm.size - i)
            val t = i.toDouble() / fs
            for (k in 0 until n) x[k] = pcm[i + k]
            // The sound as it arrives: the receiver where it was latenceMs ago (the tuning's own moves, coupled, at once).
            d.traite(x, n, y, -sens.toDouble() * (operateur(t - latenceMs / 1000.0) + afcHz))
            val accord = SuiviVfoSstv.Accord(operateur(t - lectureMs / 1000.0) + afcHz, sens, latenceMs, if (lectureMs > 0) 2_000 else 0)
            val nourrit: (ShortArray, Int) -> Unit = if (a != null) { p, k -> a.nourrit(dec, p, k, c) } else { p, k -> dec.feed(p, k) }
            if (s != null) s.verse(dec, y, n, accord, nourrit) { hz -> a?.sonDecale(hz) } else nourrit(y, n)
            i += n
        }
        dec.finish()
        return Sortie(image, s?.suivis ?: 0, a?.etat?.corrections ?: 0)
    }

    /** Each line's mean difference per colour channel (0..255) to [ref]. */
    private fun parLigne(a: AfcBanc.Image, ref: AfcBanc.Image): DoubleArray {
        val w = a.mode.width
        return DoubleArray(minOf(a.lignes, ref.lignes)) { yy ->
            var s = 0L
            for (xx in 0 until w) {
                val u = a.pixels[yy * w + xx]; val v = ref.pixels[yy * w + xx]
                s += abs((u shr 16 and 255) - (v shr 16 and 255)) + abs((u shr 8 and 255) - (v shr 8 and 255)) + abs((u and 255) - (v and 255))
            }
            s / (3.0 * w)
        }
    }

    /** Lines tinted (more than 12 levels off) between each step's line and the next one's. */
    private fun teinteesParPas(d: DoubleArray, lignesPas: List<Int>): List<Int> =
        lignesPas.mapIndexed { k, l0 ->
            val l1 = if (k + 1 < lignesPas.size) lignesPas[k + 1] else d.size
            (maxOf(0, l0 - 1) until minOf(d.size, l1)).count { d[it] > 12.0 }
        }

    private class Cas(val mode: SstvMode, val pas: List<Pair<Double, Long>>, val debutS: Double, val lignes: List<Int>)

    /** +100 Hz three times, then −400 Hz, under the picture (the interface's steps, receiver Hz). */
    private fun cas(nom: String): Cas {
        val m = SstvMode.byName(nom)!!
        // The first line starts after the lead (600 ms) and the header (about 910 ms + the mode's own start).
        val debut = 0.6 + 0.91 + 0.1
        val periode = m.blockMs / 1000.0 / m.linesPerBlock
        val lignes = listOf(0.25, 0.40, 0.55, 0.75).map { (it * m.height).toInt() }
        val pas = lignes.mapIndexed { k, l -> (debut + l * periode + 0.37 * periode) to (if (k < 3) 100L else -400L) }
        return Cas(m, pas, debut, lignes)
    }

    private fun verifie(nom: String, sens: Int = 1, afc: Boolean = false, latenceMs: Int = 0, lectureMs: Int = 0, seuil: Int = 3): List<Int> {
        val c = cas(nom)
        val son = SstvEncoder.encode(c.mode, barres(c.mode), fs, leadMs = 600.0, trailMs = 400.0)
        val ref = decode(son, emptyList(), suivi = false).image!!
        val r = decode(son, c.pas, suivi = true, sens = sens, afc = afc, latenceMs = latenceMs, lectureMs = lectureMs)
        val img = r.image!!
        val t = teinteesParPas(parLigne(img, ref), c.lignes)
        println("%s, sens %+d, AFC %s, son %d ms après, lu %d ms après : lignes teintées par pas %s (pas suivis %d, pas de l'AFC %d)".format(
            nom, sens, if (afc) "en marche" else "coupée", latenceMs, lectureMs, t, r.suivis, r.corrections))
        assertEquals("$nom: picture whole", c.mode.height, img.lignes)
        assertTrue("$nom, sens $sens, AFC $afc, $latenceMs/$lectureMs ms: tinted lines per step $t", t.all { it < seuil })
        return t
    }

    @Test fun `Robot 36 et Martin M1 - trois pas de +100 Hz puis -400 Hz, aucune bande`() {
        for (nom in listOf("Robot 36", "Martin M1")) {
            val c = cas(nom)
            val son = SstvEncoder.encode(c.mode, barres(c.mode), fs, leadMs = 600.0, trailMs = 400.0)
            val ref = decode(son, emptyList(), suivi = false).image!!
            // Before: the steps read as a tuning error.
            val avant = decode(son, c.pas, suivi = false).image
            val ta = avant?.let { teinteesParPas(parLigne(it, ref), c.lignes) }
            println("$nom sans suivi : lignes teintées par pas $ta")
            for (sens in listOf(1, -1)) verifie(nom, sens)
        }
    }

    @Test fun `avec l'AFC en marche, ses pas et ceux de l'operateur ne se comptent pas deux fois`() {
        for (nom in listOf("Robot 36", "Martin M1")) verifie(nom, afc = true)
    }

    @Test fun `le son d'un poste revient plus tard - le pas est pris a son arrivee`() {
        verifie("Robot 36", latenceMs = SstvAfc.ATTENTE_MS)
        verifie("Martin M1", latenceMs = SstvAfc.ATTENTE_MS)
    }

    @Test fun `cadran du poste lu en retard - pas de double recalage`() {
        // Read 1 s after its sound came: the pulses' own jump (4 pulses) may take it first; the read only adds what is left.
        for (nom in listOf("Robot 36", "Martin M1")) {
            val c = cas(nom)
            val son = SstvEncoder.encode(c.mode, barres(c.mode), fs, leadMs = 600.0, trailMs = 400.0)
            val ref = decode(son, emptyList(), suivi = false).image!!
            val r = decode(son, c.pas, suivi = true, lectureMs = 1_000).image!!
            val d = parLigne(r, ref)
            val t = teinteesParPas(d, c.lignes)
            // The end: the last step settled, nothing left over.
            val fin = d.takeLast(c.mode.height / 8).average()
            println("$nom, lu 1 s en retard : lignes teintées par pas $t, écart du dernier huitième %.1f".format(fin))
            assertTrue("$nom: end off by $fin", fin < 8.0)
        }
    }

    @Test fun `entre deux images rien ne bouge, et un pas hors de portee recale franchement`() {
        val d = SstvDecoder(fs, object : SstvDecoder.Listener {})
        // Idle: nothing followed.
        val s = SuiviVfoSstv(fs)
        val pcm = ShortArray(1024)
        s.verse(d, pcm, 1024, SuiviVfoSstv.Accord(0, 1), { p, k -> d.feed(p, k) })
        s.verse(d, pcm, 1024, SuiviVfoSstv.Accord(300, 1), { p, k -> d.feed(p, k) })
        assertEquals(0, s.suivis)
        assertEquals(0f, d.correctionHz)
        // Beyond a header's reach: the correction stops at the edge, said so.
        assertTrue(d.suitAccord(-500.0))
        assertEquals(500f, d.correctionHz)
        assertTrue(!d.suitAccord(-300.0))
        assertEquals(600f, d.correctionHz)
        // Far beyond (another signal: « Aller écouter »): back to 0, the next pulses tune it.
        assertTrue(!d.suitAccord(5_000.0))
        assertEquals(0f, d.correctionHz)
    }
}
