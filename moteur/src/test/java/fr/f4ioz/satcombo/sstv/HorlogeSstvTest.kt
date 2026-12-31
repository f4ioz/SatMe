/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.abs

/**
 * A transmitter whose clock is off (QO-100, 26/12/2026: Scottie lines 0.7 %
 * short): the live decoder measures the line period on the pulses and scales
 * the channels and pixels inside each line to it — the colours stay on top of
 * each other, the first lines drawn again once the clock is known.
 */
class HorlogeSstvTest {

    private var bandeAvant = true
    @Before fun sansBande() { bandeAvant = RedecodageSstv.bandeParDefaut; RedecodageSstv.bandeParDefaut = false }
    @After fun rendLaBande() { RedecodageSstv.bandeParDefaut = bandeAvant }

    private val fs = 11_025

    /** Blue on the left, yellow on the right: red and green rise, blue falls, all at x = 160. */
    private fun bleuJaune(m: SstvMode) = IntArray(m.width * m.height) { i -> if (i % m.width < m.width / 2) 0xFF0000FF.toInt() else 0xFFFFFF00.toInt() }

    /**
     * The sound as if the transmitter's clock were [ppm] off: resampled with a
     * windowed sinc (a straight line between samples dulls the tones by an
     * amount that changes with the fraction, which the picture shows).
     */
    private fun horloge(pcm: ShortArray, ppm: Double): ShortArray {
        if (ppm == 0.0) return pcm
        val f = 1 + ppm * 1e-6
        val n = (pcm.size * f).toInt()
        val l = 16
        return ShortArray(n) { i ->
            val x = i / f; val a = x.toInt()
            var s = 0.0; var w = 0.0
            for (j in a - l + 1..a + l) {
                if (j !in pcm.indices) continue
                val d = x - j
                val c = (if (abs(d) < 1e-9) 1.0 else kotlin.math.sin(Math.PI * d) / (Math.PI * d)) * (0.5 + 0.5 * kotlin.math.cos(Math.PI * d / l))
                s += c * pcm[j]; w += c
            }
            (if (w != 0.0) s / w else 0.0).coerceIn(-32767.0, 32767.0).toInt().toShort()
        }
    }

    private class R(val px: IntArray, val lignes: Int, val ppm: Double, val corrigee: Boolean)

    private fun decode(pcm: ShortArray): R {
        var r: R? = null
        lateinit var d: SstvDecoder
        d = SstvDecoder(fs, object : SstvDecoder.Listener {
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                if (r == null) r = R(pixels.copyOf(), linesDone, d.ecartHorlogePpm, d.horlogeCorrigee)
            }
        })
        var i = 0
        while (i < pcm.size) { val k = minOf(2048, pcm.size - i); d.feed(pcm.copyOfRange(i, i + k), k); i += k }
        d.finish()
        return r!!
    }

    /** Per row: the spread between the three channels' edges, and the green edge, px. */
    private fun bords(px: IntArray, m: SstvMode, lignes: Int): Pair<DoubleArray, DoubleArray> {
        val ecarts = ArrayList<Double>(); val verts = ArrayList<Double>()
        for (y in 0 until lignes) {
            val e = intArrayOf(16, 8, 0).map { HorlogeSstvMesure.bord(px, m.width, y, it, m.width / 2 - 40, m.width / 2 + 40) }
            if (e.any { it.isNaN() }) { ecarts += 99.0; continue }
            ecarts += e.max() - e.min(); verts += e[1]
        }
        return ecarts.toDoubleArray() to verts.toDoubleArray()
    }

    @Test
    fun les_couleurs_restent_superposees_quelle_que_soit_l_horloge() {
        val rapport = StringBuilder()
        var faux = 0
        for (nom in listOf("Scottie S1", "Scottie S2", "Martin M1", "Robot 36")) for (ppm in doubleArrayOf(-7000.0, 3000.0, 0.0)) {
            val m = SstvMode.byName(nom)!!
            val r = decode(horloge(SstvTestSignal.encode(m, bleuJaune(m), fs), ppm))
            val (ecarts, verts) = bords(r.px, m, r.lignes)
            val tri = ecarts.sorted()
            val med = tri[tri.size / 2]; val p90 = tri[tri.size * 9 / 10]
            val vtri = verts.sorted()
            val pente = abs(verts.copyOfRange(2, 22).sorted()[10] - verts.copyOfRange(verts.size - 22, verts.size - 2).sorted()[10])
            rapport.append(String.format(java.util.Locale.US, "%-10s %+6.0f ppm : lignes %d, mesuré %+.0f ppm%s, écart canaux médian %.2f px, 90 %% %.2f px, bord vert %.2f, pente %.2f px%n",
                nom, ppm, r.lignes, r.ppm, if (r.corrigee) " (corrigé)" else "", med, p90, vtri[vtri.size / 2], pente))
            // Robot 36: its chroma pixel is 1.5 samples at 11 025 Hz, read on whole samples, so blue moves by up to
            // a pixel with each line's sub-sample phase (0.6 px either way at 0 ppm, as before this change), and a
            // clock error sweeps that phase from line to line: the median is held under a pixel, a tenth of the
            // lines may reach 1.2.
            val p90Max = if (m.family == Family.ROBOT36) 1.2 else 1.0
            val ok = r.lignes == m.height && med < 1.0 && p90 < p90Max && pente <= 1.0 &&
                r.corrigee == (abs(ppm) >= SstvDecoder.HORLOGE_SEUIL_PPM) &&
                (ppm == 0.0 || abs(r.ppm - ppm) < 300)
            if (!ok) faux++
        }
        print(rapport)
        assertEquals(rapport.toString(), 0, faux)
    }

    @Test
    fun les_premieres_lignes_sont_redessinees() {
        // The lines decoded before the clock was measured: drawn again on the measured line.
        val m = SstvMode.byName("Scottie S1")!!
        val r = decode(horloge(SstvTestSignal.encode(m, bleuJaune(m), fs), -7000.0))
        val (ecarts, _) = bords(r.px, m, 12)
        assertTrue("premières lignes : " + ecarts.joinToString { String.format(java.util.Locale.US, "%.2f", it) }, ecarts.drop(1).all { it < 1.0 })
    }

    @Test
    fun le_redecodage_trouve_la_periode_autour_de_la_mesure_en_direct() {
        val m = SstvMode.byName("Scottie S2")!!
        val pcm = horloge(SstvTestSignal.encode(m, bleuJaune(m), fs), -7000.0)
        val r = RedecodageSstv.decode(pcm, fs, m, RedecodageSstv.Options(centrePpm = -6900.0))!!
        assertTrue("dérive trouvée ${r.derivePpm}", abs(r.derivePpm + 7000) <= 100)
        val (ecarts, _) = bords(r.pixels, m, r.lignes)
        val tri = ecarts.sorted()
        assertTrue("écart canaux médian ${tri[tri.size / 2]}", tri[tri.size / 2] < 1.0)
    }

    @Test
    fun l_ecart_d_horloge_va_dans_le_meta() {
        val s = SstvMeta.decode("SatMe_SSTV_QO-100_20261226_194438Z_ScottieS2.png", "mode=Scottie S2\n")
        assertEquals(0, s.horlogePpm)
        assertFalse(SstvMeta.encode(s).contains("clockppm"))
        val t = s.copy(horlogePpm = -6843)
        val u = SstvMeta.decode(t.fileName, SstvMeta.encode(t))
        assertEquals(-6843, u.horlogePpm)
        assertTrue(RedecodageAuto.horlogeAFaire(u))
        assertFalse(RedecodageAuto.horlogeAFaire(u.copy(horlogePpm = 1500)))
    }

    @Test
    fun une_horloge_tres_fausse_redecode_meme_option_coupee() {
        val dir = Files.createTempDirectory("horloge").toFile()
        try {
            val s = SstvMeta.SstvShot(fileName = "SatMe_SSTV_QO-100_20261226_194438Z_ScottieS2.png", mode = "Scottie S2", horlogePpm = -6900)
            File(dir, s.fileName).writeBytes(ByteArray(1))
            SstvSon.fichier(File(dir, s.fileName)).writeBytes(ByteArray(1))
            val lances = ArrayList<Runnable>()
            val corr = CorrectionsGalerie({ null }, { _, _, _, _ -> false })
            val auto = RedecodageAuto(corr, actif = { false }, lance = { lances += it })
            assertFalse("option coupée, horloge juste", auto.demande(dir, s.copy(horlogePpm = 0)))
            assertTrue("option coupée, horloge fausse", auto.demande(dir, s, force = RedecodageAuto.horlogeAFaire(s)))
            assertEquals(1, lances.size)
        } finally { dir.deleteRecursively() }
    }
}
