package fr.f4ioz.satcombo.aprs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AprsIssTest {
    private fun p(src: String, lat: Double?, lon: Double?, t: Long = 1_000L, emis: Boolean = false) = Paquet(
        Trame(Adresse(AprsEmission.TOCALL), Adresse.de(src), emptyList(), "=0000.41N/00010.00E".toByteArray()), t, TypeAprs.POSITION,
        lat = lat, lon = lon, emis = emis)

    @Test fun la_balise_de_l_iss_au_point_fictif_est_remplacee_par_l_orbite() {
        val q = AprsIss.corrige(p("RS0ISS", 0.0067, 0.1667)) { t -> 48.5 + t / 1000.0 to 2.5 }
        assertTrue(q.posCalculee); assertEquals(49.5, q.lat!!, 1e-9); assertEquals(2.5, q.lon!!, 1e-9)
    }

    @Test fun une_autre_station_ou_une_vraie_position_ne_bouge_pas() {
        val f = { _: Long -> 10.0 to 10.0 }
        for (x in listOf(p("F4IOZ", 0.0, 0.0), p("RS0ISS", 48.8, 2.4), p("RS0ISS", null, null), p("RS0ISS", 0.0, 0.0, emis = true))) assertSame(x, AprsIss.corrige(x, f))
    }

    @Test fun sans_orbite_le_paquet_reste_tel_quel() {
        val x = p("RS0ISS", 0.0, 0.1)
        assertSame(x, AprsIss.corrige(x) { null })
        assertTrue(AprsIss.fictive(x)); assertFalse(AprsIss.fictive(x.copy(posCalculee = true)))
    }
}
