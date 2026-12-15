package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.domain.Ft8Qso
import fr.f4ioz.satcombo.domain.Pileup
import fr.f4ioz.satcombo.domain.Pileup.Critere
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PileupTest {
    private val T0 = 1_800_000_000_000L - 1_800_000_000_000L % 15_000L
    private fun slot(n: Int) = T0 + n * 15_000L
    private fun recu(texte: String, de: String?, a: String?, n: Int, snr: Int = -10, loc: String? = null) =
        Ft8Qso.Recu(texte, de, a, loc, snr, 1200, slot(n), Ft8Qso.estPaire(Ft8Qso.tranche(slot(n), false)))

    private fun appel(c: String, snr: Int, premiere: Int = 0, derniere: Int = premiere, loc: String? = null) =
        Pileup.Appel(c, loc, snr, 0.0, 1200, slot(premiere), slot(derniere), "F4IOZ $c JN18")

    private fun file(appels: List<Pileup.Appel>, criteres: Set<Critere> = Pileup.DEFAUT, connu: Pileup.Connu = Pileup.Connu(),
                     pays: Map<String, String> = emptyMap(), km: Map<String, Int> = emptyMap(), restant: Map<String, Long> = emptyMap(),
                     maintenant: Long = slot(1), purge: Int = 4, ignore: Boolean = false) =
        Pileup.file(appels, criteres, connu, { pays[Pileup.base(it)] }, { km[Pileup.base(it.indicatif)] }, { restant[Pileup.base(it.indicatif)] },
            maintenant, 15_000L, purge, ignore).map { it.appel.indicatif }

    @Test fun `le plus fort d'abord, a defaut d'autre critere`() {
        val l = file(listOf(appel("A1AA", -15), appel("B2BB", -3), appel("C3CC", -9)), setOf(Critere.FORT))
        assertEquals(listOf("B2BB", "C3CC", "A1AA"), l)
    }

    @Test fun `un nouveau pays passe avant le signal`() {
        val connu = Pileup.Connu(pays = setOf("France"))
        val l = file(listOf(appel("F1AA", 0), appel("EA4BB", -20)), connu = connu, pays = mapOf("F1AA" to "France", "EA4BB" to "Spain"))
        assertEquals(listOf("EA4BB", "F1AA"), l)
    }

    @Test fun `le plus presse par le LOS passe avant, celui qui ne voit pas le satellite apres`() {
        val l = file(listOf(appel("A1AA", 0), appel("B2BB", -20), appel("C3CC", -10)), setOf(Critere.LOS),
            restant = mapOf("A1AA" to 600L, "B2BB" to 45L))
        assertEquals(listOf("B2BB", "A1AA", "C3CC"), l)
    }

    @Test fun `le plus loin d'abord et le premier arrive d'abord`() {
        val a = listOf(appel("A1AA", 0, premiere = 0), appel("B2BB", 0, premiere = 1))
        assertEquals(listOf("B2BB", "A1AA"), file(a, setOf(Critere.LOIN), km = mapOf("A1AA" to 500, "B2BB" to 9000)))
        assertEquals(listOf("A1AA", "B2BB"), file(a, setOf(Critere.ARRIVEE), maintenant = slot(1)))
    }

    @Test fun `une station deja contactee passe apres les autres, ou sort de la liste`() {
        val connu = Pileup.Connu(indicatifs = setOf("A1AA"))
        val a = listOf(appel("A1AA", 5), appel("B2BB", -20))
        assertEquals(listOf("B2BB", "A1AA"), file(a, connu = connu))
        assertEquals(listOf("B2BB"), file(a, connu = connu, ignore = true))
    }

    @Test fun `un appelant disparu depuis plusieurs creneaux est purge`() {
        val l = file(listOf(appel("A1AA", 0, premiere = 0, derniere = 0), appel("B2BB", 0, premiere = 5, derniere = 6)), maintenant = slot(7), purge = 3)
        assertEquals(listOf("B2BB"), l)
    }

    @Test fun `les appelants sont ceux qui m'appellent, un par station, doublons fondus, 73 et appels a d'autres ecartes`() {
        val l = listOf(
            recu("F4IOZ W9XYZ -07", "W9XYZ", "F4IOZ", 0, -7), recu("F4IOZ W9XYZ -05", "W9XYZ", "F4IOZ", 1, -5, "EN34"),
            recu("F4IOZ EA4AB IN80", "EA4AB", "F4IOZ", 1, -12, "IN80"),
            recu("F4IOZ K1DONE 73", "K1DONE", "F4IOZ", 1),
            recu("W1AW DL1XX JO62", "DL1XX", "W1AW", 1),
            recu("CQ JA1ZZ PM95", "JA1ZZ", null, 1),
            recu("F4IOZ F4IOZ JN18", "F4IOZ", "F4IOZ", 1),
        )
        val a = Pileup.appelants(l, "F4IOZ").sortedBy { it.indicatif }
        assertEquals(listOf("EA4AB", "W9XYZ"), a.map { it.indicatif })
        val w = a.first { it.indicatif == "W9XYZ" }
        assertEquals(-5, w.snrDb); assertEquals(slot(0), w.premiere); assertEquals(slot(1), w.derniere); assertEquals("EN34", w.locator)
    }

    @Test fun `tail-ending, ceux qui finissent un QSO avec un autre`() {
        val l = listOf(recu("K1ABC W1AW RR73", "W1AW", "K1ABC", 1), recu("W1AW N5XX 73", "N5XX", "W1AW", 1), recu("F4IOZ EA4AB IN80", "EA4AB", "F4IOZ", 1),
            recu("K1ABC W1AW RR73", "W1AW", "K1ABC", 0))
        val f = Pileup.fins(l, "F4IOZ", slot(1) + 5_000L, 15_000L)
        assertEquals(listOf("W1AW", "N5XX"), f.map { it.appelant }.sortedByDescending { it == "W1AW" })
        assertEquals(2, f.size)
    }

    @Test fun `plusieurs reponses a mon CQ, le critere choisit sinon la premiere`() {
        val q = Ft8Qso("F4IOZ", "JN18")
        q.ft4 = false
        q.appelleCq(true, slot(0))
        val lignes = listOf(recu("F4IOZ AA1AA -03", "AA1AA", "F4IOZ", 1, -3), recu("F4IOZ BB2BB IN80", "BB2BB", "F4IOZ", 1, -18, "IN80"))
        // The operator's criterion takes the weakest one (a new country): it is the partner, its report is the one it gets.
        q.departage = { c -> c.minByOrNull { it.snrDb } }
        assertTrue(q.recoit(lignes, true))
        assertEquals("BB2BB", q.partenaire); assertEquals(Ft8Qso.Etape.RAPPORT, q.etape); assertEquals(slot(1) + 15_000L, q.dernierRetourMs)
        // Without a criterion: the first line.
        val q2 = Ft8Qso("F4IOZ", "JN18"); q2.appelleCq(true, slot(0))
        q2.recoit(lignes, true)
        assertEquals("AA1AA", q2.partenaire)
        assertNull(Ft8Qso("F4IOZ").partenaire)
        assertFalse(q2.dernierRetourMs == 0L)
    }

    @Test fun `une station notee au carnet depuis moins de 12 h n'est plus dans la file, ni ses appels suivants`() {
        val maintenant = slot(1)
        val recents = Pileup.recents(listOf("A1AA" to maintenant - 60_000L, "D4DD" to maintenant - 13 * 3_600_000L, "E5EE/P" to maintenant - 3_600_000L), maintenant)
        // The bare callsign of a recent contact; a contact older than the window is not recent (it only marks « déjà »).
        assertEquals(setOf("A1AA", "E5EE"), recents.keys)
        val connu = Pileup.Connu(indicatifs = setOf("A1AA", "D4DD", "E5EE"), recents = recents)
        val appels = listOf(appel("A1AA", -3), appel("B2BB", -15), appel("D4DD", -5), appel("E5EE/P", -2))
        // Gone, though « ignorer les déjà contactés » is not ticked; the others stay (D4DD worked long ago: last, marked).
        assertEquals(listOf("B2BB", "D4DD"), file(appels, connu = connu, maintenant = maintenant))
        // Its next call (73, RR73 again, a slot later) does not bring it back.
        val encore = appels + appel("A1AA", 0, premiere = 1, derniere = 1)
        assertEquals(listOf("B2BB", "D4DD"), file(encore, connu = connu, maintenant = maintenant))
        // Nothing noted: everyone is there.
        assertEquals(4, file(appels, maintenant = maintenant).size)
    }

    @Test fun `les contacts du futur ou sans indicatif ne comptent pas comme recents`() {
        val m = 1_800_000_000_000L
        assertTrue(Pileup.recents(listOf("" to m, "A1AA" to m + 3_600_000L), m).isEmpty())
    }
}
