package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.SatPass
import org.junit.Test
import org.junit.Assert.assertEquals

class PassagesSuiviJoursTest {
    private val h = 3_600_000L
    // 2026-12-13 10:00 UTC
    private val t0 = 1_797_156_000_000L
    private fun p(aosH: Double, dureeMin: Int = 10) = SatPass("X", 1, t0 + (aosH * h).toLong(), t0 + (aosH * h).toLong() + dureeMin * 60_000L,
        30.0, 0.0, 0.0, true, false)

    @Test fun groupe_par_jour_local() {
        // 10:00 UTC, zone +1 h: local 11:00. Passes at +1 h (12:00 today), +14 h (01:00 tomorrow), +40 h (03:00 in 2 days).
        val l = PassagesSuiviJours.groupe(listOf(p(40.0), p(1.0), p(14.0)), t0, h)
        assertEquals(listOf(0, 1, 2), l.map { it.indice })
        assertEquals(listOf(t0 + h, t0 + 14 * h, t0 + 40 * h), l.flatMap { it.passages }.map { it.aosEpochMs })
    }

    @Test fun borne_72_heures_et_passages_finis() {
        val l = PassagesSuiviJours.groupe(listOf(p(-2.0), p(-0.1), p(71.9), p(72.1)), t0, 0L)
        // -2 h over, -0.1 h (6 min before, 10 min long): running; 71.9 in; 72.1 out.
        assertEquals(2, l.sumOf { it.passages.size })
        assertEquals(0, l.first().indice)
        assertEquals(3, l.last().indice)
    }

    @Test fun passage_en_cours_reste_dans_aujourd_hui_et_vide() {
        assertEquals(0, PassagesSuiviJours.groupe(emptyList(), t0, 0L).size)
        assertEquals(0, PassagesSuiviJours.indiceJour(t0, t0, -5 * h))
        assertEquals(1, PassagesSuiviJours.indiceJour(t0 + 14 * h, t0, 0L))
    }
}
