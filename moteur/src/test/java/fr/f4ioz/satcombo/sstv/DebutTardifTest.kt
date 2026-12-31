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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * A picture joined late (QO-100, 26/12/2026, a Scottie S1 station): its
 * header swallowed by the picture before — joined late itself and still
 * running past its real end —, the next one joined a few seconds in, drawn
 * from the top, its end filled with what followed.
 */
class DebutTardifTest {

    private val fs = 11_025
    private val r36 = SstvMode.byName("Robot 36")!!
    private val s1 = SstvMode.byName("Scottie S1")!!

    /** Horizontal bands of [BANDE] rows, each its grey: a row's place can be read back. */
    private fun mire(m: SstvMode, graine: Int = 0): IntArray = IntArray(m.width * m.height) { i ->
        val y = i / m.width
        val v = 30 + ((y / BANDE + graine) * 67) % 200
        (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }

    private fun bruit(n: Int, seed: Long, niveau: Double = 300.0): ShortArray {
        val r = java.util.Random(seed)
        return ShortArray(n) { (r.nextGaussian() * niveau).toInt().coerceIn(-32767, 32767).toShort() }
    }

    /** An identifier sent after the picture: 1900/2100 Hz every 22 ms, [s] seconds (only its tones matter here). */
    private fun identifiant(s: Double): ShortArray {
        var ph = 0.0
        val r = java.util.Random(5)
        var f = 1900.0
        return ShortArray((s * fs).toInt()) { i ->
            if (i % (fs * 22 / 1000) == 0) f = if (r.nextBoolean()) 1900.0 else 2100.0
            ph += 2 * PI * f / fs
            (sin(ph) * 12000).toInt().toShort()
        }
    }

    /** Where block 0 begins in [SstvEncoder.encode]'s sound: the lead, the header, the first block's offset. */
    private fun bloc0(m: SstvMode) = ((120.0 + SstvDecoder.VIS_MS + m.firstBlockOffsetMs) * fs / 1000).toInt()

    private class Vu(val mode: SstvMode, val px: IntArray, val lignes: Int, val complete: Boolean, val entete: Boolean,
                     val avant: Int, val recu: Long, val debut: Long, val periode: Double, val ecart: Double)

    private fun decode(x: ShortArray): List<Vu> {
        val out = ArrayList<Vu>()
        lateinit var d: SstvDecoder
        d = SstvDecoder(fs, object : SstvDecoder.Listener {
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                out += Vu(mode, pixels.copyOf(), linesDone, complete, d.avecEntete, d.lignesAvant,
                    if (d.lignesAvant > 0) d.debutRecu else d.debutImage, d.debutImage, d.periodeLigne, d.correctionHz.toDouble())
            }
        }).also { it.continuous = true }
        var i = 0
        while (i < x.size) { val k = minOf(2048, x.size - i); d.feed(x.copyOfRange(i, i + k), k); i += k }
        d.finish()
        return out
    }

    private fun gris(px: IntArray, w: Int, y: Int): Int {
        var s = 0
        for (x in w / 4 until 3 * w / 4) s += (px[y * w + x] shr 8) and 0xFF
        return s / (w / 2)
    }

    /** Rows in [rangs] not the grey of their band in picture [ref] (a row of slack at band edges). */
    private fun malPlacees(px: IntArray, lignes: Int, m: SstvMode, ref: IntArray, rangs: IntRange): List<Int> = rangs.filter { y ->
        if (y >= lignes) return@filter true
        val g = gris(px, m.width, y)
        (-1..1).none { dy -> val yy = (y + dy).coerceIn(0, m.height - 1); abs(g - gris(ref, m.width, yy)) < 18 }
    }

    // ------------------------------------------------------------ joined late, no sound before

    @Test
    fun sans_son_avant_les_lignes_recues_vont_a_leur_place_sans_bruit_en_bas() {
        val tout = bruit(fs / 2, 1) + SstvEncoder.encode(r36, mire(r36), fs) + bruit(6 * fs, 2)
        val retard = fs / 2 + bloc0(r36) + 3 * fs
        val v = decode(tout.copyOfRange(retard, tout.size)).single()
        assertFalse(v.entete)
        // 3 s of Robot 36 (150 ms a line) never heard, and the train's own lines: about 24 rows above.
        assertTrue("rows put above: ${v.avant}", v.avant in 20..30)
        assertEquals(r36.height, v.lignes)
        assertFalse(v.complete)
        // Every row received at its true place, the bottom included: no noise after the real end.
        val mal = malPlacees(v.px, v.lignes, r36, mire(r36), v.avant until r36.height)
        assertTrue("misplaced: $mal", mal.size <= 3)
        // Above them: grey, never heard.
        assertEquals(0xFF7F7F7F.toInt(), v.px[(v.avant / 2) * r36.width + r36.width / 2])
    }

    @Test
    fun une_image_prise_a_son_entete_ne_bouge_pas() {
        val tout = bruit(fs / 2, 1) + SstvEncoder.encode(r36, mire(r36), fs) + bruit(6 * fs, 2)
        val v = decode(tout).single()
        assertTrue(v.entete); assertTrue(v.complete); assertEquals(0, v.avant)
        assertTrue(malPlacees(v.px, v.lignes, r36, mire(r36), 0 until r36.height).size <= 3)
    }

    // ------------------------------------------------------------ joined late, the sound before kept

    @Test
    fun avec_le_son_enregistre_l_image_commencee_3_s_avant_l_ecoute_est_complete() {
        val tout = bruit(fs / 2, 1) + SstvEncoder.encode(r36, mire(r36), fs) + bruit(6 * fs, 2)
        val retard = fs / 2 + bloc0(r36) + 3 * fs
        val v = decode(tout.copyOfRange(retard, tout.size)).single()
        // The live decoder heard from [retard] on; the recording holds it all.
        val r = DebutTardif.rattrape(tout, fs, r36, (v.recu + retard).toDouble(), v.periode, v.ecart)
        assertNotNull(r); r!!
        assertTrue("header found", r.debut.entete)
        assertTrue("blocks before: ${r.debut.blocsAvant}", r.debut.blocsAvant in 20..30)
        assertTrue(r.resultat.complete)
        assertEquals(r36.height, r.resultat.lignes)
        val mal = malPlacees(r.resultat.pixels, r.resultat.lignes, r36, mire(r36), 0 until r36.height)
        assertTrue("misplaced: $mal", mal.size <= 3)
        // Its true row 0 where the live decoder put it, give or take a line.
        assertTrue(abs(r.debut.debut - (v.debut + retard)) < v.periode * 1.5)
    }

    @Test
    fun rien_avant_rien_a_rattraper() {
        val tout = bruit(fs / 2, 1) + SstvEncoder.encode(r36, mire(r36), fs) + bruit(6 * fs, 2)
        val retard = fs / 2 + bloc0(r36) + 3 * fs
        val apres = tout.copyOfRange(retard, tout.size)
        val v = decode(apres).single()
        // Only what the decoder heard: nothing before its first pulses but the train's own lines, no header.
        val d = DebutTardif.cherche(apres, fs, r36, v.recu.toDouble(), v.periode, v.ecart)
        assertNotNull(d); assertFalse(d!!.entete)
        assertTrue(d.blocsAvant <= 6)
    }

    // ------------------------------------------------------------ the sequence of 26/12: picture, identifier, header

    private fun sequence(silenceS: Double): Pair<List<Vu>, Int> {
        val a = SstvEncoder.encode(s1, mire(s1, 1), fs, leadMs = 0.0, trailMs = 0.0)
        val b = SstvEncoder.encode(s1, mire(s1, 2), fs)
        // Picture A joined 8 s in, as the station's first one was (19 rows).
        val debutA = bloc0(s1) - (120 * fs / 1000) + 8 * fs
        val tout = a.copyOfRange(debutA, a.size) + identifiant(1.5) + bruit((silenceS * fs).toInt(), 3) + b + bruit(3 * fs, 4)
        return decode(tout) to debutA
    }

    private fun verifieSequence(l: List<Vu>) {
        assertEquals("pictures: ${l.map { "${it.lignes}/${it.entete}" }}", 2, l.size)
        val (a, b) = l
        // A: joined late, its rows received at the bottom, nothing after its end.
        assertFalse(a.entete)
        assertTrue("A rows above: ${a.avant}", a.avant in 19..28)
        assertTrue(malPlacees(a.px, a.lignes, s1, mire(s1, 1), a.avant until s1.height).size <= 3)
        // B: its header heard, whole.
        assertTrue("B on its header", b.entete)
        assertTrue(b.complete)
        assertEquals(0, b.avant)
        assertTrue(malPlacees(b.px, b.lignes, s1, mire(s1, 2), 0 until s1.height).size <= 3)
    }

    @Test
    fun image_identifiant_30_s_de_silence_puis_l_entete_suivant_est_pris() = verifieSequence(sequence(30.0).first)

    @Test
    fun image_identifiant_puis_l_entete_suivant_aussitot_est_pris() = verifieSequence(sequence(4.0).first)

    @Test
    fun l_ecart_d_accord_va_dans_la_fiche() {
        val s = SstvMeta.SstvShot(fileName = "x.png", mode = "Scottie S1", accordHz = -172)
        assertEquals(-172, SstvMeta.decode("x.png", SstvMeta.encode(s)).accordHz)
        assertEquals(0, SstvMeta.decode("x.png", SstvMeta.encode(s.copy(accordHz = 0))).accordHz)
    }

    companion object { const val BANDE = 16 }
}
