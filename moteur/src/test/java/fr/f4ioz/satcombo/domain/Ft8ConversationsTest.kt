/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.Ft8Conversations.Etat
import fr.f4ioz.satcombo.domain.Ft8Conversations.Ligne
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ft8ConversationsTest {
    private fun l(t: Long, de: String?, a: String?, texte: String) = Ligne(t, de, a, texte)

    private val flux = listOf(
        l(10, "K1ABC", null, "CQ K1ABC FN42"),
        l(20, "G4XYZ", "DL1ABC", "DL1ABC G4XYZ IO91"),
        l(30, "F4IOZ", "K1ABC", "K1ABC F4IOZ JN18"),
        l(40, "DL1ABC", "G4XYZ", "G4XYZ DL1ABC -07"),
        l(50, "K1ABC", "F4IOZ", "F4IOZ K1ABC -11"),
        l(60, "G4XYZ", "DL1ABC", "DL1ABC G4XYZ RR73"),
        l(70, "F4IOZ", "K1ABC", "K1ABC F4IOZ R-09"),
    )

    @Test fun les_messages_sont_groupes_par_paire_non_ordonnee_et_les_cq_a_part() {
        val g = Ft8Conversations.groupe(flux, "F4IOZ")
        assertEquals(listOf("F4IOZ⇄K1ABC", "DL1ABC⇄G4XYZ", "CQ"), g.map { it.cle })
        assertEquals(listOf(30L, 50L, 70L), g[0].lignes.map { it.tMs })
        assertEquals(listOf(20L, 40L, 60L), g[1].lignes.map { it.tMs })
        assertEquals(listOf(10L), g[2].lignes.map { it.tMs })
    }

    @Test fun ma_conversation_est_en_haut_l_etat_vient_du_dernier_message_et_les_autres_par_activite() {
        val g = Ft8Conversations.groupe(flux, "F4IOZ", partenaire = "K1ABC")
        assertTrue(g[0].miene); assertEquals(Etat.EN_COURS, g[0].etat); assertEquals(70L, g[0].derniereMs)
        assertFalse(g[1].miene); assertEquals(Etat.TERMINE, g[1].etat)
        assertEquals(Etat.EN_COURS, g[2].etat)               // the CQ group is never « closed »
        // Newest activity first among the others.
        val plus = flux + l(80, "EA1AA", "EA2BB", "EA2BB EA1AA -03")
        assertEquals(listOf("F4IOZ⇄K1ABC", "EA1AA⇄EA2BB", "DL1ABC⇄G4XYZ", "CQ"), Ft8Conversations.groupe(plus, "F4IOZ").map { it.cle })
    }

    @Test fun mes_qso_seulement_et_partenaire_en_tete_parmi_les_miens() {
        assertEquals(listOf("F4IOZ⇄K1ABC"), Ft8Conversations.groupe(flux, "F4IOZ", seulementMiens = true).map { it.cle })
        val deux = flux + l(90, "F4IOZ", "G4XYZ", "G4XYZ F4IOZ JN18")
        assertEquals("F4IOZ⇄G4XYZ", Ft8Conversations.groupe(deux, "F4IOZ").first().cle)
        assertEquals("F4IOZ⇄K1ABC", Ft8Conversations.groupe(deux, "F4IOZ", partenaire = "K1ABC").first().cle)
    }

    @Test fun les_indicatifs_composes_et_haches_se_regroupent_par_base() {
        val g = Ft8Conversations.groupe(listOf(l(1, "PJ4/K1ABC", "F4IOZ", "F4IOZ PJ4/K1ABC -05"), l(2, "F4IOZ", "PJ4/K1ABC", "<PJ4/K1ABC> F4IOZ R-04")), "F4IOZ")
        assertEquals(1, g.size); assertEquals(2, g[0].lignes.size)
    }

    @Test fun un_73_ferme_la_conversation_un_rapport_non() {
        assertTrue(Ft8Conversations.termine("F4IOZ K1ABC 73")); assertTrue(Ft8Conversations.termine("F4IOZ K1ABC RRR"))
        assertFalse(Ft8Conversations.termine("F4IOZ K1ABC R-09")); assertFalse(Ft8Conversations.termine("CQ K1ABC FN42"))
    }
}
