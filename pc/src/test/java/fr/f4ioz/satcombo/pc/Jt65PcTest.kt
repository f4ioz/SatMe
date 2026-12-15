package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.Jt65
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Random

class Jt65PcTest {
    @Test fun coupe_d_origine_et_ne_garde_rien_sans_ecoute() {
        val j = Jt65Pc(StockageMemoire())
        assertFalse(j.actif); j.ecoute(ShortArray(4800), 4800, 48_000); assertTrue(j.entendus.isEmpty())
    }

    @Test fun une_minute_d_audio_est_decodee_a_la_fin_de_la_minute() {
        var t = Instant.parse("2026-03-10T12:29:59Z").toEpochMilli()
        val j = Jt65Pc(StockageMemoire(), { t }); j.actif = true
        // One warm-up block in the minute before (the first, cut, minute is dropped) …
        j.ecoute(ShortArray(480), 480, 48_000)
        t = Instant.parse("2026-03-10T12:30:00Z").toEpochMilli()
        // … then the whole minute 12:30 at 48 kHz: noise and a JT65B signal.
        val rate = 48_000
        val sig = Jt65.onde("CQ K1JT FN20", Jt65.SYNC_HZ + 20, 2, rate, 0.2)!!
        val rnd = Random(4)
        val total = 60 * rate
        val deb = rate
        var i = 0
        j.sousMode = 2
        while (i < total) {
            val n = minOf(4800, total - i)
            val bloc = ShortArray(n) { k -> val idx = i + k; (rnd.nextGaussian() * 800 + (if (idx - deb in sig.indices) sig[idx - deb] * 32767.0 else 0.0)).toInt().coerceIn(-32768, 32767).toShort() }
            t = Instant.parse("2026-03-10T12:30:00Z").toEpochMilli() + (i * 1000L / rate)
            j.ecoute(bloc, n, rate); i += n
        }
        t = Instant.parse("2026-03-10T12:31:00Z").toEpochMilli() + 50
        j.ecoute(ShortArray(480), 480, rate)
        var essais = 0
        while (j.entendus.isEmpty() && essais++ < 300) Thread.sleep(100)
        assertTrue(j.json().toString(), j.entendus.any { it.texte == "CQ K1JT FN20" })
        assertEquals("JT65B", j.entendus.first().sousMode)
    }
}
