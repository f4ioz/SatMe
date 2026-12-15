/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The features' two norms ([TraitsCw]), the CWN2 weights' header and the word-gap factor of the keying. */
class TraitsCwTest {
    private val fs = 3000

    /** A keyed carrier (1 s on, 1 s off) at [hz], an optional keyed neighbour, white noise of power [bruit] per sample, all times [gain]. */
    private fun signal(n: Int, bruit: Double, gain: Double, hz: Double = 0.0, voisin: Double = 0.0, voisinHz: Double = 140.0, graine: Long = 5): FloatArray {
        val a = Random(graine)
        val x = FloatArray(2 * n)
        for (i in 0 until n) {
            val cle = (i / fs) % 2 == 0
            val voisinCle = (i / (fs / 2)) % 2 == 0
            var re = Math.sqrt(bruit / 2) * a.nextGaussian(); var im = Math.sqrt(bruit / 2) * a.nextGaussian()
            if (cle) { re += cos(2 * PI * hz * i / fs); im += sin(2 * PI * hz * i / fs) }
            if (voisinCle && voisin > 0) { re += voisin * cos(2 * PI * voisinHz * i / fs); im += voisin * sin(2 * PI * voisinHz * i / fs) }
            x[2 * i] = (re * gain).toFloat(); x[2 * i + 1] = (im * gain).toFloat()
        }
        return x
    }

    private fun traits(x: FloatArray, norme: Int): List<FloatArray> {
        val t = TraitsCw(norme)
        val r = ArrayList<FloatArray>()
        t.echantillons(x, 0, x.size / 2) { r += it.copyOf() }
        return r
    }

    @Test fun le_gain_de_la_chaine_ne_change_pas_la_norme_au_quantile() {
        val x1 = signal(6 * fs, 0.05, 1.0)
        val x2 = signal(6 * fs, 0.05, 1000.0)
        val a = traits(x1, TraitsCw.NORME_Q90LOG); val b = traits(x2, TraitsCw.NORME_Q90LOG)
        var d = 0.0; var n = 0
        for (k in 200 until a.size) for (j in 0 until TraitsCw.BINS) { d += Math.abs(a[k][j] - b[k][j]); n++ }
        assertTrue("écart moyen ${d / n}", d / n < 0.01)
    }

    @Test fun bruit_seul_et_porteuse_se_distinguent() {
        val f = traits(signal(8 * fs, 0.05, 1.0), TraitsCw.NORME_Q90LOG)
        // The carrier is on during the seconds 0, 2, 4…; frames are 187.5 a second.
        fun moy(deSec: Double, aSec: Double, bin: Int) = (f.indices).filter { it / 187.5 in deSec..aSec }.map { f[it][bin].toDouble() }.average()
        val bruit = moy(3.2, 3.8, 3); val porteuse = moy(4.2, 4.8, 3)
        assertTrue("bruit $bruit", bruit in 0.3..1.5)
        assertTrue("porteuse $porteuse contre bruit $bruit", porteuse > bruit + 1.2)
        // Away from the carrier (the outer bins) the key makes nothing.
        assertEquals(moy(3.2, 3.8, 0), moy(4.2, 4.8, 0), 0.3)
    }

    @Test fun un_voisin_fort_d_un_seul_cote_ne_noie_pas_la_porteuse() {
        val f = traits(signal(8 * fs, 0.05, 1.0, voisin = 30.0, voisinHz = 140.0), TraitsCw.NORME_Q90LOG)
        val porteuse = f.indices.filter { it / 187.5 in 4.2..4.8 }.map { f[it][3].toDouble() }.average()
        assertTrue("porteuse $porteuse", porteuse > 1.8)
    }

    @Test fun la_norme_en_dB_est_celle_d_avant() {
        // The default is the original norm: the first frames' values are what the shipped weights were trained on (bounded −3…8).
        val f = traits(signal(3 * fs, 0.05, 1.0), TraitsCw.NORME_DB)
        assertTrue(f.all { fr -> fr.all { it in -3f..8f } })
        assertEquals(TraitsCw.NORME_DB, TraitsCw().norme)
    }

    @Test fun les_poids_CWN2_portent_leur_norme() {
        fun fichier(magie: String, norme: Int?): ByteArray {
            val o = ByteArrayOutputStream(); val d = DataOutputStream(o)
            d.write(magie.toByteArray()); d.writeInt(ModeleCw.ALPHABET.size); if (norme != null) d.writeInt(norme)
            d.writeInt(1); d.writeByte(3); d.writeInt(7); d.writeInt(ModeleCw.ALPHABET.size)
            repeat(7 * ModeleCw.ALPHABET.size + ModeleCw.ALPHABET.size) { d.writeShort(0x2C00) } // 0.0625 in half precision
            return o.toByteArray()
        }
        val m1 = ModeleCw.lis(fichier("CWN1", null).inputStream())
        val m2 = ModeleCw.lis(fichier("CWN2", TraitsCw.NORME_Q90LOG).inputStream())
        assertEquals(TraitsCw.NORME_DB, m1.norme); assertEquals(TraitsCw.NORME_Q90LOG, m2.norme)
        val p = m2.probabilites(FloatArray(7 * 4), 4)
        assertEquals(1.0, p.take(ModeleCw.ALPHABET.size).sumOf { it.toDouble() }, 1e-4)
    }

    @Test fun l_espace_entre_mots_se_regle_sans_toucher_aux_lettres() {
        val a = SyntheseCw(20.0).elements("AB CD"); val b = SyntheseCw(20.0, espacementMot = 0.5).elements("AB CD")
        assertEquals(a.size, b.size)
        val silences = { l: List<Pair<Boolean, Double>> -> l.filter { !it.first }.map { it.second } }
        val sa = silences(a); val sb = silences(b)
        val mot = sa.indices.maxByOrNull { sa[it] }!!
        assertEquals(sa[mot] * 0.5, sb[mot], 1e-6)
        for (i in sa.indices) if (i != mot) assertEquals(sa[i], sb[i], 1e-9)
    }
}
