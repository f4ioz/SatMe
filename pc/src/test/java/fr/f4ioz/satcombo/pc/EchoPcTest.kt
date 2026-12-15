package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.EchoLune
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class EchoPcTest {
    @Test fun un_cycle_enregistre_est_lu_a_l_heure_du_debut_du_ton() {
        val rate = EchoLune.RATE
        var t = 1_000_000L
        val e = EchoPc(StockageMemoire(), { 2.56 }, { 0.0 }, { t })
        val rnd = Random(5)
        val n = (6.6 * rate).toInt()
        val pcm = ShortArray(n) { (rnd.nextGaussian() * 300).toInt().toShort() }
        // The echo: 1500 Hz + 4 Hz, 2.3 s from 2.56 s after the start.
        for (i in 0 until (2.3 * rate).toInt()) { val k = (2.56 * rate).toInt() + i; pcm[k] = (pcm[k] + 3000 * Math.sin(2 * Math.PI * 1504.0 * i / rate)).toInt().toShort() }
        var i = 0
        while (i < n) { val b = minOf(1200, n - i); t = 1_000_000L + (i + b) * 1000L / rate; e.ecoute(pcm.copyOfRange(i, i + b), b, rate); i += b }
        e.debutCycle(1_000_000L)
        var essais = 0
        while (e.json().getJSONArray("cycles").length() == 0 && essais++ < 100) Thread.sleep(100)
        val c = e.json().getJSONArray("cycles").getJSONObject(0)
        assertTrue(c.toString(), c.getBoolean("ok"))
        assertEquals(4.0, c.getDouble("df"), 1.0)
        assertEquals(2.56, c.getDouble("delai"), 0.15)
    }
}
