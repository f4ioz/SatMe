package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.domain.Ft8CalageFreq
import fr.f4ioz.satcombo.domain.Ft8Qso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** RS-44, 08/12 18:13: UA9APA's CQ at -06, its answer « F4IOZ UA9APA +07 » at -16 dB on 1961 Hz. */
class Ft4Rs44Ua9apaTest {
    private val t0 = 1_796_753_550_000L
    private fun recu(texte: String, de: String, a: String?, snr: Int, n: Int): Ft8Qso.Recu {
        val debut = t0 + n * Ft8Qso.dureeTrancheMs(true)
        return Ft8Qso.Recu(texte, de, a, null, snr, 1961, debut, Ft8Qso.estPaire(Ft8Qso.tranche(debut, true)))
    }

    @Test fun le_r_rapport_porte_le_snr_de_sa_reponse_pas_celui_de_son_cq() {
        val q = Ft8Qso("F4IOZ", "JN18FS"); q.ft4 = true
        val cq = recu("CQ UA9APA MO05", "UA9APA", null, -6, 1)
        q.repond(cq, cq.tranche + 7_500)
        assertEquals("UA9APA F4IOZ JN18", q.aEnvoyer())
        q.envoye(1, cq.tranche + 7_500)
        q.recoit(listOf(recu("F4IOZ UA9APA +07", "UA9APA", "F4IOZ", -16, 3)), true)
        assertEquals("UA9APA F4IOZ R-16", q.aEnvoyer())
        // Repeated: the same report, even if its next line comes louder.
        q.envoye(3, t0 + 4 * 7_500L)
        q.recoit(listOf(recu("F4IOZ UA9APA +07", "UA9APA", "F4IOZ", -4, 5)), true)
        assertEquals("UA9APA F4IOZ R-16", q.aEnvoyer())
    }

    @Test fun une_colonne_trop_haute_n_est_pas_suivie() {
        // 1961 Hz with a chain of -164 Hz: 2125 Hz keyed, too high.
        assertFalse(Ft8CalageFreq.suitColonne(1961, -164))
        assertTrue(Ft8CalageFreq.suitColonne(822, -133))
        assertTrue(Ft8CalageFreq.suitColonne(1850, -100))
        assertTrue(Ft8CalageFreq.suitColonne(2100, 120))
    }
}
