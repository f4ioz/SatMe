/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CW on the air from the CW tab, with no rig at all: the keying is a simulation that counts. The guards: nothing without the
 * arming, one gesture one message, nothing by itself, the longest message, STOP, the disarming by silence, the band, a way that
 * refuses. A fake « real » way records what it is asked, to show that nothing reaches it when a guard says no.
 */
class CwEmissionPcTest {
    private var t = 1_700_000_000_000L
    private var indicatif = "F4IOZ"
    private val sim = CwEmissionPc.CleSimulee()

    private class CleReelleFausse(var refuse: String? = null) : CwEmissionPc.Cle {
        override val nom = "poste d'essai"; override val simulee = false
        val envoyes = ArrayList<String>(); var arrets = 0
        override fun refus() = refuse
        override suspend fun envoie(texte: String, wpm: Int): Boolean { envoyes += texte; return true }
        override suspend fun arrete() { arrets++ }
    }

    private fun cw(reelle: CleReelleFausse? = null, hz: Long? = 144_050_000L): Pair<CwEmissionPc, ArmementSession> {
        val a = ArmementSession({ indicatif }, { t }, manuel = false)
        val c = CwEmissionPc(StockageMemoire(), a, { simulation -> if (simulation) sim else reelle ?: sim }, { "JN18FS" }, { hz }, { t })
        return c to a
    }

    @Test fun par_defaut_la_simulation_est_choisie_et_l_emission_est_prete_avec_un_indicatif_sans_rien_a_armer() {
        val (c, a) = cw()
        assertTrue(c.simulation); assertEquals(CwEmissionPc.Etat.ARMEE, c.etat()); assertTrue(a.armee)
        assertEquals("armee", c.json().getString("etat")); assertFalse(c.json().has("mot")); assertFalse(c.json().has("inactifRestantS"))
        // Without a valid callsign nothing is ready: the only lock left, and it is the regulation's.
        indicatif = "N0CALL"; assertEquals(CwEmissionPc.Etat.DESARMEE, c.etat())
        indicatif = ""; assertEquals(CwEmissionPc.Etat.DESARMEE, c.etat())
        indicatif = "F4IOZ"; assertEquals(CwEmissionPc.Etat.ARMEE, c.etat())
    }

    @Test fun rien_ne_part_sans_indicatif_meme_sur_un_clic() {
        val (c, a) = cw()
        indicatif = ""
        val r = c.envoie(0, null, geste = true, confirmeLibre = false)
        assertNotNull(r); assertTrue(r!!, r.contains("indicatif"))
        assertTrue(sim.envoyes.isEmpty()); assertTrue(a.journal().any { it.resultat.startsWith("refusé") })
    }

    @Test fun sans_geste_de_la_page_rien_ne_part() {
        val (c, _) = cw()
        val r = c.envoie(0, null, geste = false, confirmeLibre = false)
        assertNotNull(r); assertTrue(sim.envoyes.isEmpty())
    }

    @Test fun un_geste_un_message_jamais_de_repetition_ni_de_suite() {
        val (c, _) = cw()
        assertNull(c.envoie(0, null, true, false))   // F1: CQ
        assertEquals(CwEmissionPc.Etat.EN_EMISSION, c.etat())
        // A second gesture while the first is going is refused.
        assertNotNull(c.envoie(1, null, true, false))
        val avant = sim.envoyes.size
        // The message runs out; whatever the time, nothing else is keyed by itself.
        repeat(50) { t += 5_000; c.tic() }
        assertEquals(CwEmissionPc.Etat.ARMEE, c.etat())
        assertEquals(avant, sim.envoyes.size)
        assertEquals("CQ CQ CQ DE F4IOZ F4IOZ K", sim.envoyes.joinToString(" "))
        // The next message needs its own gesture.
        assertNull(c.envoie(5, null, true, false)); assertTrue(sim.envoyes.size > avant)
    }

    @Test fun le_texte_libre_demande_une_confirmation() {
        val (c, _) = cw()
        assertNotNull(c.envoie(null, "TEST", true, false)); assertTrue(sim.envoyes.isEmpty())
        assertNull(c.envoie(null, "test <AR>", true, true)); assertEquals("TEST <AR>", sim.envoyes.single())
    }

    @Test fun un_champ_manquant_ou_un_texte_vide_est_refuse() {
        val (c, _) = cw()
        assertNotNull(c.envoie(1, null, true, false))        // F2 needs {LUI}
        c.lui = "DL1ABC"; assertNull(c.envoie(1, null, true, false)); assertTrue(sim.envoyes.single().startsWith("DL1ABC DE F4IOZ"))
        val (d, _) = cw(); assertNotNull(d.envoie(null, "###", true, true))
    }

    @Test fun un_message_trop_long_pour_la_duree_maximale_est_refuse() {
        val (c, _) = cw()
        c.wpm = 5; c.dureeMaxS = 5
        val r = c.envoie(null, "CQ CQ CQ DE F4IOZ F4IOZ K", true, true)
        assertNotNull(r); assertTrue(r!!, r.contains("trop long")); assertTrue(sim.envoyes.isEmpty())
    }

    @Test fun la_duree_maximale_coupe_aussi_un_message_en_cours() {
        val (c, _) = cw()
        c.wpm = 12; c.dureeMaxS = 30
        assertNull(c.envoie(null, "CQ TEST DE F4IOZ", true, true))
        c.dureeMaxS = 5; t += 6_000; c.tic()
        assertEquals(CwEmissionPc.Etat.ARMEE, c.etat()); assertTrue(sim.arrets > 0)
    }

    @Test fun stop_coupe_tout_de_suite_et_la_cw_reste_prete_sans_rearmement() {
        val (c, a) = cw()
        assertNull(c.envoie(0, null, true, false))
        c.stop()
        assertEquals(CwEmissionPc.Etat.ARMEE, c.etat()); assertTrue(a.armee); assertTrue(sim.arrets >= 1)
        assertTrue(a.journal().any { it.resultat.contains("STOP") })
        // Nothing to arm again: the next gesture sends.
        assertNull(c.envoie(0, null, true, false))
        // STOP when nothing is under way is harmless and still cuts.
        c.stop(); val n = sim.arrets; c.stop(); assertTrue(sim.arrets > n)
        assertEquals(CwEmissionPc.Etat.ARMEE, c.etat())
    }

    @Test fun main_donne_a_la_cw_son_propre_armement() {
        val main = java.io.File("src/main/java/fr/f4ioz/satcombo/pc/Main.kt").readText()
        assertTrue(main.contains("CwEmissionPc(station.stockage, ArmementSession("))
        assertFalse(main.contains("CwEmissionPc(station.stockage, emissionPoste.armement"))
        assertTrue(main.contains("kiss.armement = emissionPoste.armement"))
    }

    @Test fun plus_de_desarmement_apres_dix_minutes_sans_geste() {
        val (c, a) = cw()
        t += 60 * 60_000L
        assertEquals(CwEmissionPc.Etat.ARMEE, c.etat()); assertTrue(a.armee)
        assertNull(c.envoie(0, null, true, false))
    }

    @Test fun un_indicatif_change_est_suivi_jamais_un_ancien() {
        val (c, _) = cw()
        indicatif = "F4XXX"
        assertEquals(CwEmissionPc.Etat.ARMEE, c.etat()); assertNull(c.envoie(0, null, true, false))
        assertEquals("CQ CQ CQ DE F4XXX F4XXX K", sim.envoyes.joinToString(" "))
        // Taken out, a message in progress stops and the next one is refused.
        indicatif = ""; c.tic()
        assertEquals(CwEmissionPc.Etat.DESARMEE, c.etat()); assertNotNull(c.envoie(0, null, true, false))
    }

    @Test fun un_long_message_part_par_morceaux_de_30_caracteres_aux_bons_moments() {
        val (c, _) = cw()
        c.lui = "DL1ABC"; c.wpm = 25
        assertNull(c.envoie(null, "DL1ABC DE F4IOZ TU FER QSO 73 73 DE F4IOZ F4IOZ SK E E", true, true))
        assertEquals(1, sim.envoyes.size)
        repeat(300) { t += 200; c.tic() }
        assertTrue(sim.envoyes.size >= 2); assertTrue(sim.envoyes.all { it.length <= 30 })
        assertEquals("DL1ABC DE F4IOZ TU FER QSO 73 73 DE F4IOZ F4IOZ SK E E", sim.envoyes.joinToString(" "))
    }

    @Test fun la_voie_reelle_ne_recoit_rien_si_un_garde_fou_dit_non() {
        val reelle = CleReelleFausse(refuse = "poste non connecté")
        val (c, _) = cw(reelle); c.simulation = false
        assertNotNull(c.envoie(0, null, true, false)); assertTrue(reelle.envoyes.isEmpty()); assertTrue(sim.envoyes.isEmpty())
        // Out of the bands: refused, nothing sent to the real way either.
        val r2 = CleReelleFausse(); val (d, _) = cw(r2, hz = 7_030_000L); d.simulation = false
        val e = d.envoie(0, null, true, false); assertNotNull(e); assertTrue(e!!, e.contains("bandes")); assertTrue(r2.envoyes.isEmpty())
        // Frequency unknown: refused on the real way, tolerated in simulation.
        val r3 = CleReelleFausse(); val (f, _) = cw(r3, hz = null); f.simulation = false
        assertNotNull(f.envoie(0, null, true, false)); assertTrue(r3.envoyes.isEmpty())
    }

    @Test fun la_voie_reelle_prend_le_message_quand_tout_est_bon() {
        val reelle = CleReelleFausse()
        val (c, _) = cw(reelle); c.simulation = false
        assertNull(c.envoie(0, null, true, false)); assertEquals(1, reelle.envoyes.size); assertTrue(sim.envoyes.isEmpty())
        assertFalse(c.json().getBoolean("voieSimulee"))
        c.arreteTout("STOP"); assertEquals(1, reelle.arrets)
    }

    @Test fun les_memoires_se_changent_et_se_nettoient() {
        val (c, _) = cw()
        assertEquals(12, c.memoires.size)
        c.changeMemoire(7, "Perso", "cq de {moi} <ar> #$%"); assertEquals("Perso", c.memoires[7].nom); assertEquals("CQ DE {MOI} <AR>", c.memoires[7].texte)
        c.changeMemoire(99, "x", "y"); assertEquals(12, c.memoires.size)
    }

    @Test fun le_json_dit_l_etat_en_clair_et_donne_le_plan_du_cote() {
        val (c, _) = cw(); assertNull(c.envoie(null, "E T", true, true))
        val j = c.json()
        assertEquals("emission", j.getString("etat")); assertTrue(j.getJSONObject("message").getJSONArray("plan").length() >= 3)
        assertTrue(j.getBoolean("voieSimulee"))
        assertEquals("E T", j.getJSONArray("historique").getJSONObject(0).getString("texte"))
    }

    @Test fun la_note_de_la_page_part_de_la_prise_par_le_poste_pas_du_clic() {
        // A rig that takes the first piece 800 ms after the click (it waited for its turn between two Doppler rounds).
        val lente = object : CwEmissionPc.Cle {
            override val nom = "poste lent"; override val simulee = true
            override fun refus(): String? = null
            override suspend fun envoie(texte: String, wpm: Int): Boolean { t += 800; return true }
            override suspend fun arrete() {}
        }
        val a = ArmementSession({ indicatif }, { t }, manuel = false)
        val c = CwEmissionPc(StockageMemoire(), a, { _ -> lente }, { "JN18FS" }, { 144_050_000L }, { t })
        val debut = t
        assertNull(c.envoie(null, "V", true, true))
        run {
            val m = c.json().getJSONObject("message")
            assertEquals(debut + 800, m.getLong("prisMs"))
            assertEquals(0L, m.getLong("depuisPriseMs"))
            t += 100
            assertEquals(100L, c.json().getJSONObject("message").getLong("depuisPriseMs"))
            assertEquals(900L, c.json().getJSONObject("message").getLong("ecouleMs"))
        }
    }

    @Test fun en_simulation_la_note_part_a_l_acceptation_et_la_page_ne_joue_rien_avant_la_prise() {
        val (c, _) = cw(); assertNull(c.envoie(null, "V", true, true))
        val m = c.json().getJSONObject("message")
        assertEquals(m.getLong("prisMs"), t); assertEquals(0L, m.getLong("depuisPriseMs"))
    }

    @Test fun un_refus_ne_laisse_rien_dans_l_historique() {
        val (c, _) = cw(); indicatif = ""; assertNotNull(c.envoie(0, null, true, false))
        assertEquals(0, c.json().getJSONArray("historique").length())
    }

    @Test fun douze_memoires_et_les_modeles_sont_dans_l_etat() {
        val (c, _) = cw()
        val j = c.json()
        assertEquals(12, j.getJSONArray("memoires").length())
        assertTrue(j.getJSONArray("modeles").length() >= 10)
        assertTrue(j.getJSONArray("champs").length() >= 7)
    }

    @Test fun l_apercu_remplit_les_champs_sans_rien_envoyer() {
        val (c, a) = cw()
        c.lui = "F5ABC"; c.nom = "Olivier"; c.nr = 12
        val o = c.apercu("{LUI} DE {MOI} NAME {NOM} NR {NR}", 20)
        assertEquals("F5ABC DE F4IOZ NAME OLIVIER NR 012", o.getString("texte"))
        assertTrue(o.getLong("dureeMs") > 0)
        assertTrue(sim.envoyes.isEmpty()); assertTrue(a.journal().isEmpty())
        c.nom = ""
        assertTrue(c.apercu("NAME {NOM}", 20).getString("raison").contains("prénom"))
    }

    @Test fun le_numero_d_ordre_avance_apres_un_envoi_qui_l_utilise() {
        val (c, a) = cw()
        c.lui = "F5ABC"; c.nr = 5
        assertNull(c.envoie(10, null, geste = true, confirmeLibre = false))
        assertEquals(6, c.nr)
        assertTrue(sim.envoyes.last().contains("005"))
    }

    @Test fun la_manipulation_est_relue_par_le_decodeur() {
        val (c, _) = cw()
        assertNull(c.envoie(0, null, geste = true, confirmeLibre = false))
        val h = c.json().getJSONArray("historique").getJSONObject(0)
        assertTrue(h.toString(), h.getBoolean("identique"))
        assertEquals(1, c.json().getJSONObject("stats").getInt("relusIdentiques"))
    }

    @Test fun l_echo_montre_ce_qui_est_deja_parti() {
        val (c, _) = cw()
        assertNull(c.envoie(0, null, geste = true, confirmeLibre = false))
        t += 2_000
        val m = c.json().getJSONObject("message")
        assertTrue(m.getString("fait").isNotEmpty() && "CQ CQ CQ DE F4IOZ F4IOZ K".startsWith(m.getString("fait")))
    }
}
