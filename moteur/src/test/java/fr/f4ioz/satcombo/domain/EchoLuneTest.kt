package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class EchoLuneTest {
    private val rate = EchoLune.RATE

    /** A cycle: the receiver's audio with noise and, [delai] s after the start, an echo of a 1500 Hz tone moved by [df] Hz and spread by [spread] Hz. */
    private fun cycle(snr2500: Double, df: Double, spread: Double, delai: Double, graine: Long): FloatArray {
        val x = FloatArray((EchoLune.CYCLE_S * rate).toInt())
        val rnd = Random(graine)
        // The echo's amplitude: a complex low-pass noise (the lunar surface's Doppler spread), unit power.
        val lissage = maxOf(1, (rate / (spread * 2.5)).toInt())
        val n = (EchoLune.DUREE_TON_S * rate).toInt()
        val bruitRe = DoubleArray(n + lissage) { rnd.nextGaussian() }; val bruitIm = DoubleArray(n + lissage) { rnd.nextGaussian() }
        val deb = (delai * rate).toInt()
        // Noise sigma for the SNR in 2500 Hz: the signal's power is 1/2 (a unit-amplitude tone), the noise's is sigma² over rate/2 Hz.
        val sigma = sqrt(0.5 / Math.pow(10.0, snr2500 / 10.0) * (rate / 2.0) / 2500.0)
        for (i in x.indices) x[i] = (rnd.nextGaussian() * sigma).toFloat()
        var accRe = 0.0; var accIm = 0.0
        for (i in 0 until lissage) { accRe += bruitRe[i]; accIm += bruitIm[i] }
        val norme = sqrt(lissage.toDouble())
        for (i in 0 until n) {
            val ar = accRe / norme; val ai = accIm / norme
            accRe += bruitRe[i + lissage] - bruitRe[i]; accIm += bruitIm[i + lissage] - bruitIm[i]
            val ph = 2 * Math.PI * (1500.0 + df) * i / rate
            if (deb + i < x.size) x[deb + i] += (ar * Math.cos(ph) - ai * Math.sin(ph)).toFloat()
        }
        return x
    }

    private fun sqrt(v: Double) = Math.sqrt(v)

    @Test fun un_echo_net_est_mesure_en_decalage_largeur_delai_et_rapport() {
        val m = EchoLune.analyse(cycle(10.0, 7.3, 1.5, 2.56, 1), 1500.0, 2.56)
        assertTrue(m.toString(), m.ok)
        assertEquals(7.3, m.dfHz, 0.8)
        assertEquals(2.56, m.delaiS, 0.15)
        assertEquals(10.0, m.snrDb, 4.0)
        assertTrue("largeur " + m.largeurHz, m.largeurHz in 0.4..5.0)
    }

    @Test fun le_bruit_seul_ne_donne_pas_d_echo() {
        val m = EchoLune.analyse(cycle(-60.0, 0.0, 1.0, 2.56, 2), 1500.0, 2.56)
        assertFalse(m.toString(), m.ok)
    }

    @Test fun la_moyenne_de_plusieurs_cycles_fait_sortir_un_echo_sous_le_bruit() {
        val moyenne = EchoLune.Moyenne()
        var seul = 0
        for (g in 1L..30L) {
            val x = cycle(-26.0, 3.0, 1.5, 2.56, 100 + g)
            if (EchoLune.analyse(x, 1500.0, 2.56).ok) seul++
            moyenne.ajoute(EchoLune.spectreFenetre(x, 1500.0, 2.56), 2.56)
        }
        val m = moyenne.mesure()!!
        assertTrue("moyenne $m, seul $seul/30", m.ok)
        assertEquals(3.0, m.dfHz, 1.0)
        assertTrue("un cycle seul la voit moins souvent : $seul", seul < 30)
    }
}
