/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.AprsEmission
import fr.f4ioz.satcombo.aprs.Paquet
import fr.f4ioz.satcombo.aprs.TypeAprs
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Automatic APRS: locked by default, ISS up only, one frame at a time, acknowledgements, Thursday's check-in, limits. */
class AprsAutoPcTest {
    private val jeudi = 1_794_441_600_000L + 3_600_000L        // Thursday 2026-11-12 01:00 UTC
    private var t = jeudi
    private var elevation: Double? = 40.0
    private var paquets: List<Paquet> = emptyList()
    private val envoyes = ArrayList<List<Any>>()
    private var refus: String? = null

    private fun auto(st: StockageMemoire = StockageMemoire()) = AprsAutoPc(st, { "F4IOZ" }, { "JN18FS" }, { t }, { elevation }, { paquets },
        { type, dest, texte, numero -> refus ?: run { envoyes += listOf(type, dest, texte, numero); null } })

    private fun recu(de: String, corps: String, id: String, quand: Long = t) = Paquet(
        fr.f4ioz.satcombo.aprs.Trame(fr.f4ioz.satcombo.aprs.Adresse(AprsEmission.TOCALL), fr.f4ioz.satcombo.aprs.Adresse.de(de), emptyList(), (":F4IOZ    :$corps{$id").toByteArray()),
        quand, TypeAprs.MESSAGE, destinataire = "F4IOZ", message = corps, idMessage = id)

    private fun avance(a: AprsAutoPc, ms: Long) { val fin = t + ms; while (t < fin) { t += 3_000; a.tic(t) } }

    @Test fun case_decochee_rien_ne_part_meme_options_cochees_et_iss_haute() {
        val a = auto(); a.checkinJeudi = true; a.statutPasse = true
        avance(a, 600_000)
        assertTrue(envoyes.isEmpty())
        assertNotNull(a.metMarche(true, false)); assertFalse(a.marche)
    }

    @Test fun le_checkin_du_jeudi_part_une_fois_vers_aprsph_numerote_pendant_le_passage() {
        val a = auto(); a.checkinJeudi = true
        assertNull(a.metMarche(true, true))
        elevation = 5.0                    // ISS too low: nothing
        avance(a, 120_000); assertTrue(envoyes.isEmpty())
        elevation = 40.0
        avance(a, 300_000)
        assertEquals(1, envoyes.size)
        assertEquals(listOf("message", "APRSPH", "HOTG Hello from JN18 via ISS", true), envoyes[0])
        // Once a Thursday: not again the same day, even with the box still ticked.
        avance(a, 600_000); assertEquals(1, envoyes.size)
    }

    @Test fun le_canal_occupe_repousse_la_trame_jusqu_a_ce_qu_il_soit_libre() {
        var occupe = true
        val a = AprsAutoPc(StockageMemoire(), { "F4IOZ" }, { "JN18FS" }, { t }, { elevation }, { paquets },
            { type, dest, texte, numero -> envoyes += listOf(type, dest, texte, numero); null }, canalOccupe = { occupe })
        a.checkinJeudi = true
        assertNull(a.metMarche(true, true))
        // The satellite is sending: it cannot hear, nothing goes.
        avance(a, 120_000); assertTrue(envoyes.isEmpty()); assertTrue(a.attendCanal); assertTrue(a.json().getBoolean("attendCanal"))
        occupe = false
        avance(a, 6_000); assertEquals(1, envoyes.size); assertFalse(a.attendCanal)
    }

    @Test fun pas_de_checkin_un_autre_jour() {
        val a = auto(); a.checkinJeudi = true
        t += 24 * 3_600_000L                 // the Friday
        assertNull(a.metMarche(true, true))
        avance(a, 300_000); assertTrue(envoyes.isEmpty())
    }

    @Test fun un_message_numerote_recu_est_accuse_une_fois_et_pas_un_message_ancien_ni_sans_numero() {
        val a = auto()
        paquets = listOf(recu("K1ABC", "vieux", "3", t - 60_000L))   // heard before the box was ticked
        assertNull(a.metMarche(true, true))
        paquets = paquets + recu("G4XYZ", "salut", "12", t + 1_000L) + recu("N0AAA", "sans numero", "", t + 2_000L).copy(idMessage = null)
        avance(a, 200_000)
        assertEquals(listOf(listOf("message", "G4XYZ", "ack12", false)), envoyes)
    }

    @Test fun un_refus_de_la_voie_n_est_pas_martele_et_ne_coupe_pas() {
        val a = auto(); a.checkinJeudi = true
        assertNull(a.metMarche(true, true))
        refus = "la radio n'est pas sur 145,825 MHz"
        avance(a, 100_000)
        assertTrue(envoyes.isEmpty())
        assertTrue(a.marche)
        assertEquals("la radio n'est pas sur 145,825 MHz", a.dernierRefus)
        refus = null
        avance(a, 60_000)
        assertEquals(1, envoyes.size)
    }

    @Test fun le_statut_de_passage_est_limite_en_nombre_et_en_rythme() {
        val a = auto(); a.statutPasse = true; a.statutMin = 5
        t += 24 * 3_600_000L                 // no Thursday here
        assertNull(a.metMarche(true, true))
        avance(a, 40 * 60_000L)
        // Every 5 minutes at best, two per pass (the 40-minute window's), never more.
        assertTrue(envoyes.size in 2..4)
        assertTrue(envoyes.all { it[0] == "statut" })
    }

    @Test fun la_limite_et_stop_decochent_mais_plus_de_veille() {
        val a = auto(); a.statutPasse = true; a.statutMin = 5; a.autoMax = 1
        t += 24 * 3_600_000L
        assertNull(a.metMarche(true, true))
        avance(a, 600_000)
        assertFalse(a.marche); assertTrue(a.raison, a.raison.contains("limite"))
        // No watch any more: an hour without any gesture leaves the box ticked (nothing to send here: no check-in, no status).
        val b = auto()
        assertNull(b.metMarche(true, true))
        repeat(1200) { t += 3_000; b.tic(t) }
        assertTrue(b.marche); assertEquals("", b.raison)
        assertFalse(b.json().has("veille")); assertFalse(b.json().has("deverrouille"))
        val c = auto(); assertNull(c.metMarche(true, true)); c.coupe("arrêt demandé")
        assertFalse(c.marche)
    }
}
