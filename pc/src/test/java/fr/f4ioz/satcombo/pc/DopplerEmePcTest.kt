package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.domain.EmeLune
import fr.f4ioz.satcombo.location.Maidenhead
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DopplerEmePcTest {
    private var t = Instant.parse("2026-03-10T05:00:00Z").toEpochMilli()
    private var cible: Pair<Long, Long>? = null
    private var appliquee: Pair<Long, Long>? = null
    private var obs: Observer? = Observer(48.77, 2.46, 80.0)

    private fun d(): DopplerEmePc = DopplerEmePc(StockageMemoire(), { obs }, { cible = it }, { "" }, { appliquee }, { t })

    @Test fun eteint_d_origine_et_rien_n_est_demande_au_poste() {
        val x = d(); x.tic()
        assertFalse(x.actif); assertNull(cible)
    }

    @Test fun mon_echo_le_recepteur_suit_le_doppler_et_l_emetteur_reste_nominal() {
        val x = d(); x.nominalHz = 432_065_000L
        assertNull(x.demarre()); x.tic()
        val dop = EmeLune.point(48.77, 2.46, 80.0, t, 432.065).dopplerHz
        val c = cible!!
        assertEquals(432_065_000L + Math.round(dop), c.first); assertEquals(432_065_000L, c.second)
        assertTrue(Math.abs(c.first - 432_065_000L) in 1..2000)
    }

    @Test fun chez_le_dx_l_emetteur_est_precompense_de_la_demi_difference_des_doppler() {
        val x = d(); x.nominalHz = 144_125_000L; x.mode = "dx"; x.dx = "FN42"
        assertNull(x.demarre()); x.tic()
        val (la, lo) = Maidenhead.centre("FN42")!!
        val me = EmeLune.point(48.77, 2.46, 80.0, t, 144.125).dopplerHz
        val dx = EmeLune.point(la, lo, 0.0, t, 144.125).dopplerHz
        val c = cible!!
        assertEquals(144_125_000L + Math.round(me), c.first)
        assertEquals(144_125_000L + Math.round((dx - me) / 2.0), c.second)
    }

    @Test fun le_mode_dx_exige_un_locator_et_une_position() {
        val x = d(); x.mode = "dx"
        assertNotNull(x.demarre())
        obs = null; x.mode = "echo"; assertNotNull(x.demarre())
    }

    @Test fun l_arret_ramene_la_frequence_nominale_puis_laisse_le_poste_tranquille() {
        val x = d(); x.nominalHz = 144_125_000L
        assertNull(x.demarre()); x.tic()
        x.arrete()
        assertEquals(144_125_000L to 144_125_000L, cible)
        appliquee = 144_125_000L to 144_125_000L
        x.tic()
        assertNull(cible)
        assertFalse(x.actif)
    }
}
