package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiaisonEmeTest {
    @Test fun un_ordre_de_grandeur_connu_a_144_mhz() {
        // 500 W, 20 dBi each way, 1 dB of feed loss, 300 K: an echo a few dB under the 2500 Hz noise (a modest 2 m station).
        val r = LiaisonEme.calcule(144.0, 500.0, 20.0, 20.0, 300.0, 1.0, 384_400.0)
        assertTrue(r.snr2500Db.toString(), r.snr2500Db in -25.0..-10.0)
    }

    @Test fun le_rapport_suit_les_lois_de_la_puissance_du_gain_et_de_la_distance() {
        val base = LiaisonEme.calcule(144.0, 500.0, 20.0, 20.0, 300.0, 0.0, 384_400.0)
        assertEquals(3.01, LiaisonEme.calcule(144.0, 1000.0, 20.0, 20.0, 300.0, 0.0, 384_400.0).snr2500Db - base.snr2500Db, 0.01)
        assertEquals(6.0, LiaisonEme.calcule(144.0, 500.0, 23.0, 23.0, 300.0, 0.0, 384_400.0).snr2500Db - base.snr2500Db, 0.1)
        assertEquals(-3.01, LiaisonEme.calcule(144.0, 500.0, 20.0, 20.0, 600.0, 0.0, 384_400.0).snr2500Db - base.snr2500Db, 0.01)
        // Fourth power of the distance: apogee 406 700 km against 356 400 km at perigee, 40·log10 (the « dégradation »).
        assertEquals(-EmeLune.degrade(406_700.0) + EmeLune.degrade(356_400.0), LiaisonEme.calcule(144.0, 500.0, 20.0, 20.0, 300.0, 0.0, 406_700.0).snr2500Db - LiaisonEme.calcule(144.0, 500.0, 20.0, 20.0, 300.0, 0.0, 356_400.0).snr2500Db, 0.01)
    }

    @Test fun a_gain_egal_le_rapport_monte_avec_la_frequence_au_carre_des_longueurs_d_onde() {
        // The same gains at a higher frequency: the wavelength squared falls, the budget loses 20·log10(f2/f1).
        val a = LiaisonEme.calcule(144.0, 500.0, 20.0, 20.0, 300.0, 0.0, 384_400.0).snr2500Db
        val b = LiaisonEme.calcule(432.0, 500.0, 20.0, 20.0, 300.0, 0.0, 384_400.0).snr2500Db
        assertEquals(-20 * Math.log10(3.0), b - a, 0.01)
    }
}
