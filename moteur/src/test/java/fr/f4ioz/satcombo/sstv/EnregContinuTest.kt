/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The continuous SSTV recording: the pulses and zones found in a made-up sound, the slices, the purge. */
class EnregContinuTest {

    private val rate = 22_050

    private fun image(m: SstvMode) = IntArray(m.width * m.height) { i -> 0xFF000000.toInt() or if ((i % m.width) < m.width / 2) 0xFFFFFF else 0x2040A0 }

    /** [silenceAvantS] s of noise, a Robot 36 transmission of [lignes] lines, [silenceApresS] s of noise. */
    private fun son(lignes: Int, silenceAvantS: Int, silenceApresS: Int, graine: Int = 1): ShortArray {
        val m = SstvMode.byName("Robot 36")!!
        val r = Random(graine)
        fun bruit(s: Int) = ShortArray(s * rate) { (r.nextInt(-300, 300)).toShort() }
        return bruit(silenceAvantS) + SstvEncoder.encode(m, image(m), rate, blocks = lignes, leadMs = 300.0, trailMs = 200.0) + bruit(silenceApresS)
    }

    private fun tops(s: ShortArray): List<TopsSstv.Top> {
        val t = TopsSstv(rate)
        var i = 0
        while (i < s.size) { val n = minOf(4096, s.size - i); t.ajoute(s.copyOfRange(i, i + n), n); i += n }
        return t.tops
    }

    @Test
    fun les_tops_d_une_image_envoyee_sont_trouves_a_la_cadence_de_la_ligne() {
        val t = tops(son(100, 3, 2))
        assertTrue("tops=${t.size}", t.size in 95..110)
        val ecarts = t.zipWithNext { a, b -> b.finMs - a.finMs }.filter { it < 400 }
        assertTrue(ecarts.count { it in 148..152 } >= ecarts.size * 9 / 10)
    }

    @Test
    fun du_bruit_et_du_silence_ne_donnent_aucune_zone() {
        val r = Random(7)
        val s = ShortArray(rate * 20) { r.nextInt(-8000, 8000).toShort() }
        assertTrue(ZonesSstvPerdues.nonDecodees(tops(s), emptyList()).isEmpty())
        assertTrue(ZonesSstvPerdues.nonDecodees(tops(ShortArray(rate * 5)), emptyList()).isEmpty())
    }

    @Test
    fun une_image_sans_image_decodee_est_une_zone_sstv_non_decodee() {
        val z = ZonesSstvPerdues.nonDecodees(tops(son(100, 3, 2)), emptyList())
        assertEquals(1, z.size)
        // Sent from about 3.3 s to 3.3 + 15 s.
        assertTrue("${z[0]}", z[0].debutMs in 1_500L..4_500L && z[0].finMs in 16_000L..20_500L)
        assertTrue(z[0].tops >= 90)
    }

    @Test
    fun une_zone_ou_une_image_est_decodee_n_est_pas_marquee() {
        val t = tops(son(100, 3, 2))
        // The picture decoded ends at 18.3 s.
        val plage = ZonesSstvPerdues.plageImage(18_300L, "Robot 36")
        assertTrue(ZonesSstvPerdues.nonDecodees(t, listOf(plage)).isEmpty())
        // A picture decoded elsewhere in the recording does not hide it.
        assertEquals(1, ZonesSstvPerdues.nonDecodees(t, listOf(ZonesSstvPerdues.plageImage(600_000L, "Robot 36"))).size)
    }

    @Test
    fun la_tranche_se_coupe_a_une_heure() {
        assertTrue(!EnregContinu.trancheFinie(1_000L, 1_000L + 3_599_999L))
        assertTrue(EnregContinu.trancheFinie(1_000L, 1_000L + 3_600_000L))
    }

    private fun f(nom: String, jours: Double, mo: Long, maintenant: Long) =
        RetentionSon.Fichier(nom, mo * 1_048_576L, maintenant - (jours * 86_400_000L).toLong())

    @Test
    fun la_purge_respecte_les_regles() {
        val t = 1_800_000_000_000L
        val vieux = f("SatMe_A_20260101_000000Z.wav", 30.0, 100, t)
        val vieuxImage = f("SatMe_B_20260101_010000Z.wav", 30.0, 100, t)
        val vieuxGarde = f("SatMe_C_20260101_020000Z.wav", 30.0, 100, t)
        val vieuxJournal = f("SatMe_D_20260101_030000Z.wav", 30.0, 100, t)
        val vieuxEnCours = f("SatMe_E_20260101_040000Z.wav", 30.0, 100, t)
        val recent = f("SatMe_F_20261215_000000Z.wav", 2.0, 100, t)
        val p = EnregContinu.plan(EnregContinu.Reglages(14, 0), listOf(vieux, vieuxImage, vieuxGarde, vieuxJournal, vieuxEnCours, recent),
            mapOf(vieuxImage.nom to listOf("img.png")), setOf(vieuxGarde.nom), setOf(vieuxJournal.nom), setOf(vieuxEnCours.nom), t)
        assertEquals(listOf(vieux.nom), p.supprimer.map { it.nom })
        assertEquals(EnregContinu.Raison.IMAGE, p.proteges[vieuxImage.nom])
        assertEquals(EnregContinu.Raison.GARDE, p.proteges[vieuxGarde.nom])
        assertEquals(EnregContinu.Raison.JOURNAL, p.proteges[vieuxJournal.nom])
        assertEquals(EnregContinu.Raison.EN_COURS, p.proteges[vieuxEnCours.nom])
    }

    @Test
    fun la_taille_efface_les_plus_anciens_sans_toucher_aux_proteges() {
        val t = 1_800_000_000_000L
        // 6 recordings of 5 GB, the oldest holds a picture: 30 GB with a limit of 20 GB.
        val l = (0 until 6).map { f("SatMe_X_2026120${it + 1}_000000Z.wav", 10.0 - it, 5L * 1024, t) }
        val p = EnregContinu.plan(EnregContinu.Reglages(0, 20), l, mapOf(l[0].nom to listOf("img.png")), emptySet(), emptySet(), emptySet(), t)
        assertEquals(listOf(l[1].nom, l[2].nom), p.supprimer.map { it.nom })
        // Both limits off: nothing.
        assertTrue(EnregContinu.plan(EnregContinu.Reglages(0, 0), l, emptyMap(), emptySet(), emptySet(), emptySet(), t).supprimer.isEmpty())
    }
}
