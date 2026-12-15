/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.AlignementMontee
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

/**
 * The echo of an own CW message measured, a shift proposed and applied or taken back by clicks; the Tune's wait with its hard limit.
 * Everything is fed by hand: no rig, no sound card, nothing is ever keyed here.
 */
class AlignementMonteePcTest {
    private val rate = 12_000
    private var t = 1_000_000L
    private var tx = 0L
    private val ecritures = ArrayList<Long>()
    private var sat = 27607
    private var inverse: Boolean? = true
    private var mode: String? = "CW"
    private var message: Pair<Long, Long>? = null
    private var tuneErr: String? = null
    private var tuneDemandes = 0
    private var tuneActif = false
    private var fin = ""
    private val arrets = ArrayList<String>()
    private val journal = ArrayList<String>()

    private fun banc() = AlignementMonteePc(StockageMemoire(),
        txHz = { tx }, poseTx = { tx = it; ecritures += it }, satellite = { sat }, inverse = { inverse }, modeRx = { mode }, cibleCw = { 700 },
        dernierMessageCw = { message },
        tune = { _ -> tuneDemandes++; if (tuneErr == null) tuneActif = true; tuneErr },
        tuneEnCours = { tuneActif }, tonTune = { 1000 }, finTune = { fin }, arreteTune = { arrets += it; tuneActif = false },
        journalise = { journal += it }, horloge = { t })

    /** [secondes] of the downlink with a tone of [hz] (none: noise only), fed as the card would. */
    private fun son(a: AlignementMonteePc, secondes: Double, hz: Double?, amp: Double = 0.3) {
        val r = Random(7); val n = (secondes * rate).toInt()
        val pcm = ShortArray(n) { i -> ((0.05 * r.nextGaussian() + (if (hz != null) amp * sin(2 * PI * hz * i / rate) else 0.0)) * 32767).toInt().toShort() }
        var i = 0
        while (i < n) { val k = minOf(1024, n - i); t += k * 1000L / rate; a.ecoute(pcm.copyOfRange(i, i + k), k, rate); i += k }
    }

    // ------------------------------------------------------------------------- A: the echo of a CW message

    @Test fun un_message_envoye_puis_mesure_donne_une_proposition_et_rien_n_est_ecrit() {
        val a = banc()
        message = (t - 6_000L) to 3_000L
        son(a, 8.0, 760.0)
        assertNull(a.mesureCw(true))
        val p = a.proposition!!
        assertEquals(AlignementMontee.Decision.PROPOSE, p.decision)
        assertEquals(760.0, p.echoHz, 3.0)
        // Inverting transponder, receiving in CW: the echo 60 Hz high wants the uplink 60 Hz higher.
        proche(60L, p.deltaHz)
        // Nothing written by the measure itself, nothing keyed.
        assertTrue(ecritures.isEmpty()); assertEquals(0L, tx); assertEquals(0, tuneDemandes)
    }

    private fun proche(attendu: Long, reel: Long) { assertTrue("$reel vs $attendu", Math.abs(reel - attendu) <= 4) }

    @Test fun appliquer_ecrit_une_fois_et_annuler_remet_l_ancienne_valeur() {
        val a = banc(); tx = 120L
        message = (t - 6_000L) to 3_000L; son(a, 8.0, 760.0)
        assertNull(a.mesureCw(true))
        val nouveau = a.proposition!!.nouveauTxHz
        assertTrue(nouveau > 120L)
        // Only a click applies.
        assertNotNull(a.applique(false)); assertTrue(ecritures.isEmpty())
        assertNull(a.applique(true)); assertEquals(listOf(nouveau), ecritures); assertEquals(nouveau, tx)
        assertNull("one proposal, one application", a.proposition)
        assertNotNull(a.applique(true)); assertEquals(1, ecritures.size)
        assertNotNull(a.annule(false)); assertEquals(nouveau, tx)
        assertNull(a.annule(true)); assertEquals(120L, tx); assertEquals(listOf(nouveau, 120L), ecritures)
        assertNotNull("nothing left to undo", a.annule(true))
        assertTrue(journal.any { it.contains("appliqué") } && journal.any { it.contains("remis") })
    }

    @Test fun rien_sans_clic_et_rien_sans_message_envoye_par_l_operateur() {
        val a = banc(); son(a, 8.0, 760.0)
        message = (t - 6_000L) to 3_000L
        assertNotNull(a.mesureCw(false)); assertNull(a.proposition)
        message = null
        assertNotNull(a.mesureCw(true)); assertTrue(a.refus.contains("aucun message"))
        message = (t - 120_000L) to 3_000L
        assertNotNull(a.mesureCw(true)); assertTrue(a.refus.contains("plus de"))
    }

    @Test fun un_decalage_trop_grand_n_est_pas_propose_et_le_plafond_se_regle() {
        val a = banc(); message = (t - 6_000L) to 3_000L; son(a, 8.0, 2_400.0)
        assertNull(a.mesureCw(true))
        assertEquals(AlignementMontee.Decision.DEPASSE_PLAFOND, a.proposition!!.decision)
        assertNotNull(a.applique(true)); assertTrue(ecritures.isEmpty())
        a.plafondHz = 2_500
        assertNull(a.mesureCw(true))
        assertEquals(AlignementMontee.Decision.PROPOSE, a.proposition!!.decision)
        a.plafondHz = 99_999; assertEquals(2_500, a.plafondHz); a.plafondHz = 1; assertEquals(200, a.plafondHz)
    }

    @Test fun sans_echo_net_ou_sans_sens_du_transpondeur_rien_n_est_propose() {
        val a = banc(); message = (t - 6_000L) to 3_000L; son(a, 8.0, null)
        assertNotNull(a.mesureCw(true)); assertNull(a.proposition)
        inverse = null; son(a, 8.0, 760.0); message = (t - 6_000L) to 3_000L
        assertNotNull(a.mesureCw(true)); assertNull(a.proposition)
        inverse = false; mode = "FM"
        assertNotNull(a.mesureCw(true)); assertTrue(a.refus.contains("mode de réception"))
        mode = null; assertNotNull(a.mesureCw(true))
    }

    @Test fun une_proposition_perimee_ou_dont_le_contexte_a_change_n_est_pas_appliquee() {
        val a = banc(); message = (t - 6_000L) to 3_000L; son(a, 8.0, 760.0)
        assertNull(a.mesureCw(true)); sat = 99
        assertNotNull(a.applique(true)); assertTrue(ecritures.isEmpty()); sat = 27607
        tx = 77L
        assertNotNull(a.applique(true)); assertTrue(a.refus.contains("a changé")); tx = 0L
        t += AlignementMonteePc.PROPOSITION_VALIDE_MS + 1
        assertNotNull(a.applique(true)); assertTrue(ecritures.isEmpty())
    }

    // ------------------------------------------------------------------------- B: the Tune, and what waits for it

    @Test fun le_tune_part_d_un_clic_seulement_une_fois_et_pas_en_boucle() {
        val a = banc(); son(a, 3.0, null)
        assertNotNull(a.tuneEtMesure(false)); assertEquals(0, tuneDemandes)
        assertNull(a.tuneEtMesure(true)); assertEquals(1, tuneDemandes); assertTrue(a.enCours)
        assertNotNull("already under way", a.tuneEtMesure(true)); assertEquals(1, tuneDemandes)
        // Over; a second one too soon is refused; later it is allowed again, still by a click.
        tuneActif = false; fin = AlignementMonteePc.FIN_NORMALE; son(a, 4.5, 1000.0 + 20.0); a.tic()
        assertFalse(a.enCours)
        assertNotNull(a.tuneEtMesure(true)); assertEquals(1, tuneDemandes)
        t += AlignementMonteePc.ENTRE_TUNES_MS + 1; son(a, 3.0, null)
        assertNull(a.tuneEtMesure(true)); assertEquals(2, tuneDemandes)
        // Ticking without a Tune asked starts nothing.
        tuneActif = false; fin = AlignementMonteePc.FIN_NORMALE; a.tic(); t += 60_000L; a.tic()
        assertEquals(2, tuneDemandes)
    }

    @Test fun le_refus_du_tune_n_emet_rien_et_ne_mesure_rien() {
        val a = banc(); son(a, 3.0, null); tuneErr = "une émission est déjà armée ou en cours"
        assertNotNull(a.tuneEtMesure(true)); assertFalse(a.enCours); assertTrue(a.refus.contains("armée"))
        a.tic(); assertNull(a.proposition)
    }

    @Test fun sans_son_de_la_descente_le_tune_n_est_meme_pas_demande() {
        val a = banc()   // nothing heard at all
        assertNotNull(a.tuneEtMesure(true)); assertEquals(0, tuneDemandes)
        inverse = null; son(a, 3.0, null)
        assertNotNull(a.tuneEtMesure(true)); assertEquals(0, tuneDemandes)
    }

    @Test fun le_tune_termine_est_mesure_et_propose_seulement() {
        val a = banc(); son(a, 3.0, null)
        assertNull(a.tuneEtMesure(true)); mode = "USB"
        son(a, 4.0, 1_000.0 - 35.0)
        tuneActif = false; fin = AlignementMonteePc.FIN_NORMALE; son(a, 0.5, 1_000.0 - 35.0); a.tic()
        val p = a.proposition!!
        assertEquals("Tune", p.source); assertEquals(1_000.0, p.cibleHz, 0.0); assertEquals(-35.0, p.echoHz - 1_000.0, 3.0)
        proche(-35L, p.deltaHz)
        assertTrue("proposed, not applied", ecritures.isEmpty())
    }

    @Test fun un_tune_coupe_par_stop_ne_mesure_rien() {
        val a = banc(); son(a, 3.0, null); assertNull(a.tuneEtMesure(true))
        tuneActif = false; fin = "arrêt demandé"; son(a, 2.0, 1_020.0); a.tic()
        assertNull(a.proposition); assertFalse(a.enCours)
        assertTrue(journal.any { it.contains("interrompu") })
    }

    @Test fun un_tune_qui_ne_finit_pas_est_coupe_a_la_limite_dure() {
        val a = banc(); son(a, 3.0, null); assertNull(a.tuneEtMesure(true))
        t += 3_000L; a.tic(); assertTrue(a.enCours); assertTrue(arrets.isEmpty())
        t += (AlignementMonteePc.TUNE_S + 4) * 1000L; a.tic()
        assertEquals(1, arrets.size); assertFalse(a.enCours); assertNull(a.proposition)
        assertTrue(journal.any { it.contains("délai dépassé") })
    }
}
