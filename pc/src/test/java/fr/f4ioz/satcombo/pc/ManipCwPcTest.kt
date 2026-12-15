package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cw.DecodeurCw
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManipCwPcTest {
    /** The keying of [texte] replayed as contact changes, one every millisecond, then a long silence. */
    private fun rejoue(texte: String, wpm: Int): String {
        val sortie = StringBuilder()
        val c = ManipCwPc.CleVersTexte { sortie.append(it) }
        var t = 1_000L
        c.etat(false, t)
        t += 500; c.etat(false, t)
        for ((bas, ms) in DecodeurCw.manipulation(texte, wpm)) {
            val fin = t + Math.round(ms)
            c.etat(bas, t)
            while (t < fin) { t++; c.etat(bas, t) }
        }
        c.etat(false, t)
        for (k in 0 until 3000) { t++; c.etat(false, t) }
        return sortie.toString().trim()
    }

    @Test fun la_cle_lue_sur_une_ligne_est_decodee() {
        assertEquals("CQ DE F4IOZ K", rejoue("CQ DE F4IOZ K", 18))
    }

    @Test fun vitesses_differentes() {
        for (w in listOf(12, 22, 28)) assertEquals("w$w", "TEST 599", rejoue("TEST 599", w))
    }

    @Test fun par_defaut_rien_n_ecoute_et_les_reglages_sont_bornes() {
        val m = ManipCwPc(StockageMemoire())
        assertEquals("aucune", m.source); assertFalse(m.ouvert)
        m.source = "n'importe quoi"; assertEquals("aucune", m.source)
        m.source = "serie"; assertEquals("serie", m.source)
        m.ligne = "XYZ"; assertEquals("CTS", m.ligne)
        m.tonHz = 5000; assertEquals(1000, m.tonHz)
        assertTrue(m.json(false).getJSONArray("lignes").length() == 4)
    }

    @Test fun l_audio_n_est_lu_que_si_la_source_le_demande() {
        val m = ManipCwPc(StockageMemoire())
        val pcm = ShortArray(8000) { (Math.sin(2 * Math.PI * 700 * it / 8000) * 20000).toInt().toShort() }
        m.ecouteAudio(pcm, pcm.size, 8000)
        assertEquals(0L, m.version)
    }
}
