/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10

/** The QO-100 analyser's arithmetic: the FFT and its floor on a made-up transponder, the columns at each zoom, the compact line, the click's dial. */
class PanadapterQo100Test {

    private val cadence = ScenesQo100.CADENCE
    /** The scene's centre, sky Hz: its 0 Hz there. */
    private val centre = 10_489_750_000.0

    private fun spectre(sc: ScenesQo100, n: Int = 8192): PanadapterQo100.Spectre {
        val s = PanadapterQo100.Spectre(n)
        assertTrue(s.calcule(sc.i, sc.q, sc.n, sc.n, 8))
        return s
    }

    /** What white noise of the scene gives in a bin, dB: its power through the window. */
    private fun bruitAttendu(sc: ScenesQo100, n: Int): Double {
        val w = PanadapterQo100.blackmanHarris(n)
        val s1 = w.sum(); val s2 = w.sumOf { it * it }
        return 10 * log10(2 * sc.sigma * sc.sigma * s2 / (s1 * s1))
    }

    private fun case(hz: Double, n: Int) = (n / 2 + hz / (cadence / n)).toInt()

    @Test fun la_taille_de_la_fft_suit_le_zoom() {
        val r = fr.f4ioz.satcombo.sdr.Dsp.RTL_RATE.toDouble()
        assertEquals(8192, PanadapterQo100.tailleFft(500_000.0, 1000, r))
        assertEquals(16384, PanadapterQo100.tailleFft(100_000.0, 1000, r))
        assertEquals(32768, PanadapterQo100.tailleFft(50_000.0, 1000, r))
        assertEquals(65536, PanadapterQo100.tailleFft(20_000.0, 1000, r))
        assertEquals(65536, PanadapterQo100.tailleFft(5_000.0, 1400, r))
    }

    @Test fun le_plancher_du_bruit_seul_est_celui_attendu() {
        val sc = ScenesQo100(1.0, 7)
        val s = spectre(sc)
        val p = PanadapterQo100.plancher(s.db)
        assertEquals(bruitAttendu(sc, 8192), p.toDouble(), 2.0)
    }

    @Test fun porteuse_blu_et_sstv_sortent_du_bruit_sans_bouger_le_plancher() {
        val bruit = ScenesQo100(4.0, 11)
        val p0 = PanadapterQo100.plancher(spectre(bruit).db)
        val sc = ScenesQo100(4.0, 11)
        sc.porteuse(-12_000.0, 30.0)
        sc.blu(5_000.0, 20.0)
        sc.sstv(-25_000.0, 20.0)
        val s = spectre(sc)
        val p = PanadapterQo100.plancher(s.db)
        assertEquals(p0.toDouble(), p.toDouble(), 1.0)
        // The carrier: a line where it is, close to its own power.
        val k = case(-12_000.0, 8192)
        val pic = (k - 3..k + 3).maxOf { s.db[it] }
        assertTrue("porteuse $pic vs plancher $p", pic > p + 40)
        // SSB and SSTV: their band above the floor.
        fun moyenne(de: Double, a: Double) = (case(de, 8192)..case(a, 8192)).map { s.db[it].toDouble() }.average()
        assertTrue(moyenne(5_300.0, 7_500.0) > p + 6)
        assertTrue(moyenne(-25_000.0 + 1_300.0, -25_000.0 + 2_200.0) > p + 6)
        // Elsewhere, the noise.
        assertEquals(p.toDouble(), moyenne(15_000.0, 20_000.0), 3.0)
    }

    @Test fun l_ecart_d_une_balise_est_mesure_entre_deux_cases() {
        val sc = ScenesQo100(1.0, 3)
        sc.porteuse(37.0, 30.0)
        val s = spectre(sc)
        val p = PanadapterQo100.plancher(s.db)
        val e = PanadapterQo100.ecartBalise(s.db, centre, cadence, 10_489_750_000L, 1_500.0, p)
        assertNotNull(e)
        // The scene drifts a little (a few Hz): within a bin's width (8 Hz).
        assertEquals(37.0, e!!, 8.0)
        // Nothing there: no offset.
        assertNull(PanadapterQo100.ecartBalise(s.db, centre, cadence, 10_489_770_000L, 1_500.0, p))
        // Turned over by the LNB: the same beacon, its offset the same.
        val inv = s.db.reversedArray()
        assertEquals(37.0, PanadapterQo100.ecartBalise(inv, centre, -cadence, 10_489_750_000L, 1_500.0, p)!!, 10.0)
    }

    @Test fun chaque_colonne_correspond_a_sa_frequence_a_chaque_zoom() {
        val sc = ScenesQo100(0.5, 5)
        val f = 10_489_761_000.0
        sc.porteuse(f - centre, 35.0)
        val s = spectre(sc, 16384)
        for (span in listOf(60_000.0, 20_000.0, 10_000.0, 5_000.0)) {
            val n = 800
            val bas = f - span * 0.37
            val cols = PanoramaQo100.colonnes(s.db, centre, cadence, n, Math.round(bas), Math.round(bas + span))!!
            val m = cols.indices.maxByOrNull { cols[it] }!!
            val attendu = ((f - Math.round(bas)) / span * n).toInt()
            val tol = maxOf(2, (cadence / 16384 / span * n).toInt() + 2)
            assertTrue("à $span Hz : colonne $m, attendue $attendu", Math.abs(m - attendu) <= tol)
        }
    }

    @Test fun un_zoom_etroit_passe_en_bande_de_base_et_separe_deux_porteuses_proches() {
        assertEquals(1, PanadapterQo100.facteurZoom(50_000.0, 1_058_400.0))
        assertEquals(16, PanadapterQo100.facteurZoom(20_000.0, 1_058_400.0))
        assertEquals(64, PanadapterQo100.facteurZoom(5_000.0, 1_058_400.0))
        assertEquals(4096, PanadapterQo100.tailleZoom(64, 1 shl 19))
        val sc = ScenesQo100(1.0, 9)
        val f1 = centre + 11_000.0
        sc.porteuse(f1 - centre, 30.0)
        sc.porteuse(f1 + 40.0 - centre, 30.0)
        // A strong one outside the view, where a poor filter would fold it inside.
        sc.porteuse(f1 + 15_000.0 - centre, 45.0)
        // The scene runs at a sixteenth of the receiver's rate: a decimation of 4 here is the receiver's 64.
        val d = 4
        val z = PanadapterQo100.ZoomBande(PanadapterQo100.tailleZoom(d, sc.n), d)
        val milieu = f1 + 500.0
        assertTrue(z.calcule(sc.i, sc.q, sc.n, milieu - centre, cadence))
        val large = cadence / d
        val bas = Math.round(milieu - 2_500.0); val n = 1000
        val cols = PanoramaQo100.colonnes(z.db, milieu, large, n, bas, bas + 5_000)!!
        val p = PanadapterQo100.plancher(z.db, z.taille / 5, z.taille * 4 / 5)
        val c1 = ((f1 - bas) / 5_000.0 * n).toInt(); val c2 = ((f1 + 40 - bas) / 5_000.0 * n).toInt()
        val pic1 = (c1 - 3..c1 + 3).maxOf { cols[it] }; val pic2 = (c2 - 3..c2 + 3).maxOf { cols[it] }
        assertTrue("porteuses $pic1 $pic2 plancher $p", pic1 > p + 30 && pic2 > p + 30)
        // 40 Hz apart: a deep dip between them (the whole band's 64k FFT gives 16 Hz bins, here a few Hz).
        val creux = cols[(c1 + c2) / 2]
        assertTrue("creux $creux", creux < minOf(pic1, pic2) - 15)
        // From 15 kHz away (some 75 dB over the floor in a bin), what folds in stays some 60 dB lower: near the noise.
        val replie = cols.filterIndexed { k, _ -> Math.abs(k - c1) > 30 && Math.abs(k - c2) > 30 }.maxOrNull()!!
        assertTrue("repli $replie plancher $p", replie < p + 20)
    }

    @Test fun la_ligne_compacte_se_relit() {
        val cols = floatArrayOf(-100f, -80.25f, PanoramaQo100.HORS, -200f, 10f)
        val b = PanadapterQo100.ligne(42, 10_489_500_000.0, 10_490_000_000.0, -98f, 16384, cols)
        assertEquals(PanadapterQo100.ENTETE + cols.size, b.size)
        assertEquals('Q'.code.toByte(), b[0]); assertEquals('A'.code.toByte(), b[1])
        val base = -98f - PanadapterQo100.MARGE_SOUS_PLANCHER_DB
        val o = b.copyOfRange(PanadapterQo100.ENTETE, b.size)
        assertEquals(-100f, PanadapterQo100.dbDe(o[0], base)!!, 0.26f)
        assertEquals(-80.25f, PanadapterQo100.dbDe(o[1], base)!!, 0.26f)
        assertNull(PanadapterQo100.dbDe(o[2], base))
        // Below the scale: its bottom; above: its top, never « not covered ».
        assertEquals(base, PanadapterQo100.dbDe(o[3], base)!!, 0.01f)
        assertEquals(base + 254 * PanadapterQo100.PAS_DB, PanadapterQo100.dbDe(o[4], base)!!, 0.01f)
    }

    @Test fun la_vue_reste_dans_le_transpondeur() {
        assertEquals(Qo100.REGLETTE_BAS_HZ.toDouble() to Qo100.REGLETTE_BAS_HZ + 5_000.0, PanadapterQo100.fenetre(10_489_000_000.0, 10_489_000_100.0))
        assertEquals(Qo100.REGLETTE_BAS_HZ.toDouble() to Qo100.REGLETTE_HAUT_HZ.toDouble(), PanadapterQo100.fenetre(10_480_000_000.0, 10_499_000_000.0))
        assertEquals(10_489_700_000.0 to 10_489_720_000.0, PanadapterQo100.fenetre(10_489_700_000.0, 10_489_720_000.0))
    }

    @Test fun un_clic_accorde_dans_le_bon_sens_de_la_blu() {
        // USB: the sound above the dial, the dial below the point clicked by half the passband.
        assertEquals(10_489_698_650L, TraficQo100.cadranClic(10_489_700_000L, "USB", 2_700))
        // LSB: above it.
        assertEquals(10_489_701_350L, TraficQo100.cadranClic(10_489_700_000L, "LSB", 2_700))
        // FM, AM: on it.
        assertEquals(10_489_700_000L, TraficQo100.cadranClic(10_489_700_004L, "NFM", 12_000))
        // A width the server does not give: 2.7 kHz.
        assertEquals(10_489_698_650L, TraficQo100.cadranClic(10_489_700_000L, "usb", 0))
    }
}
