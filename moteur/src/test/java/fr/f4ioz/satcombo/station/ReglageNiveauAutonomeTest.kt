/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.CivController
import fr.f4ioz.satcombo.cat.Ic9700Sim
import fr.f4ioz.satcombo.cat.PosteCatCiv
import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * « Régler le niveau » on its own (neither the FT8/FT4 listening nor an armed transmission): the rig taken to its data mode, read back,
 * the tone, the PTT let go first and the modes put back. On a fake IC-9700 (the real CI-V code, the real data switch): nothing is keyed for real.
 */
class ReglageNiveauAutonomeTest {

    private class Ecoute : Ft8Ecoute {
        override val mode = "FT8"
        override val entendus: List<Ft8Entendu> = emptyList()
        /** The listening is NOT running: the setting must not need it. */
        override var enMarche = false
        override var presse = false
        override var derniereTrancheDecodee = Long.MAX_VALUE / 2
        override var qsoEnCours: Ft8Decodeur.Apriori? = null
    }

    private val sim = Ic9700Sim()
    private val civ = CivController().apply { pacingMs = 0L; attach(sim) }
    private val posteCat = PosteCatCiv(civ)
    private var t = 1_700_000_010_000L
    private val bascule = BasculeDonnees { t }
    private val evenements = ArrayList<String>()
    private var donneesAuAppui: Pair<Boolean, Boolean>? = null
    private var donneesAuRelache: Pair<Boolean, Boolean>? = null
    private var refusPoste: String? = null
    private var alcDes = -10
    private var pas = 0
    private lateinit var coeur: Ft8EmissionCoeur

    private val poste = object : Ft8Poste {
        var cle = false
        override fun refus(): String? = refusPoste
        override fun appuie(client: String, distant: Boolean, adresse: String): String? {
            cle = true; sim.transmitting = true; evenements += "PTT on"; donneesAuAppui = sim.mainData to sim.subData; return null
        }
        override fun vie(client: String) = cle
        override fun relache(raison: String) {
            if (cle) { evenements += "PTT off"; donneesAuRelache = sim.mainData to sim.subData }
            cle = false; sim.transmitting = false
        }
        override fun tenuPar(client: String) = cle
        override fun raisonEtat() = ""
        override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String? = null
        override fun sonVers() = JSONObject().put("carte", "fausse")
    }

    private fun coeur(simule: Boolean = false, donnees: Boolean = true): Ft8EmissionCoeur {
        val c = Ft8EmissionCoeur(StockageMemoire(), Ecoute(), poste, { "F4IOZ" }, { "JN18FS" }, horloge = { t }, simule = { simule },
            modeDonnees = object : Ft8EmissionCoeur.ModeDonnees {
                override fun possible() = true
                override fun pret() = bascule.pret(posteCat, coeur.veutDonnees)
                override fun modePoste() = "USB-D"
                override fun remis() = !bascule.actif || coeur.veutDonnees
            })
        coeur = c
        c.donnees = donnees
        c.metAuto(false, true)
        c.mesuresPoste = object : Ft8EmissionCoeur.MesuresPoste {
            override fun menus() = MenusModulation(3, 128)
            override fun metres() = runBlocking { Mesure(civ.readAlcMeter(), civ.readPoMeter()) }
            override fun surVoieTx(bloc: () -> Unit) { runBlocking { civ.surVoieTx { bloc() } } }
            override fun reseau() = false
            override fun donneesTx() = runBlocking { civ.surVoieTx { civ.readDataMode() } }
        }
        return c
    }

    /** Time runs 20 ms at a time: the CAT loop's data switch, the core's tick, and the setting's reading every 40 ms. */
    private fun deroule(ms: Long, vie: Boolean = true) {
        val fin = t + ms
        while (t < fin) {
            t += 20
            if (vie) coeur.vie()
            runBlocking { bascule.tour(posteCat, coeur.veutDonnees, poste.cle) }
            coeur.tic(t)
            if (++pas % 2 == 0) {
                val n = coeur.json().getJSONObject("reglageNiveau").getDouble("niveauDb")
                sim.alcMeter = if (n >= alcDes) 40 else 0; sim.poMeter = ((n + 31) * 8).toInt().coerceAtLeast(0)
                coeur.pasReglage()
            }
        }
    }

    private fun r() = coeur.json().getJSONObject("reglageNiveau")
    private fun etapes() = r().getJSONArray("etapes").let { a -> (0 until a.length()).map { a.getString(it) } }
    private fun trames() = sim.received.map { f -> f.copyOfRange(4, f.size - 1).joinToString(" ") { "%02X".format(it) } }

    @Test fun satellite_sans_ecoute_ni_armement_usb_d_ptt_reglage_ptt_relache_modes_rendus() {
        runBlocking { civ.setSatelliteMode(true) }
        val c = coeur(donnees = false)           // the box « Mode données » unticked: the setting forces it anyway
        assertFalse(c.veutDonnees)
        assertNull(c.regleNiveau(avecFil = false))
        assertEquals("pas de PTT avant le mode données", emptyList<String>(), evenements)
        assertTrue(r().getBoolean("actif")); assertEquals("donnees", r().getString("phase"))
        deroule(10_500)
        assertEquals(listOf("PTT on", "PTT off"), evenements)
        assertEquals("les deux bandes en données au moment de la clé", true to true, donneesAuAppui)
        assertEquals("la clé relâchée avant la remise des modes", true to true, donneesAuRelache)
        assertFalse(sim.mainData); assertFalse(sim.subData)
        assertTrue("aucune écriture de mode pendant l'émission", sim.modesPendantEmission.isEmpty())
        assertTrue("1A 06 01 01, jamais 26", trames().contains("1A 06 01 01") && trames().none { it.startsWith("26") })
        assertFalse(sim.onSub)
        assertEquals(-11, c.niveauDb)
        assertFalse(r().getBoolean("actif")); assertTrue(r().getBoolean("ok"))
        val e = etapes().joinToString(" | ")
        assertTrue(e, e.contains("garde-fous") && e.contains("mode données confirmé") && e.contains("(USB-D)") && e.contains("émission du ton")
            && e.contains("PTT relâché") && e.contains("modes remis comme avant ✓"))
        assertEquals(0, sim.refusals)
    }

    @Test fun terrestre_la_voie_en_donnees_puis_remise_comme_avant() {
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false))
        deroule(10_500)
        assertEquals(listOf("PTT on", "PTT off"), evenements)
        assertEquals(true to false, donneesAuAppui)
        assertFalse(sim.mainData); assertEquals(-11, c.niveauDb)
    }

    @Test fun les_modes_donnees_deja_la_pour_le_ft8_restent_comme_avant() {
        sim.mainData = true
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false))
        deroule(10_500)
        assertTrue("l'opérateur était déjà en USB-D : il y reste", sim.mainData)
        assertEquals(-11, c.niveauDb)
    }

    @Test fun stop_au_milieu_cle_relachee_d_abord_puis_modes_rendus_niveau_inchange() {
        runBlocking { civ.setSatelliteMode(true) }
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false))
        while (!poste.cle && t < 1_700_000_030_000L) deroule(20)
        assertTrue(poste.cle)
        deroule(600)
        c.arrete("arrêt demandé")
        assertFalse(poste.cle)
        assertEquals("la clé relâchée alors que les modes sont encore en données", true to true, donneesAuRelache)
        deroule(600)
        assertFalse(sim.mainData); assertFalse(sim.subData)
        assertEquals(-12, c.niveauDb)
        assertFalse(r().getBoolean("actif")); assertFalse(r().getBoolean("ok"))
        assertTrue(r().getString("message").contains("niveau inchangé"))
        assertEquals(listOf("PTT on", "PTT off"), evenements)
        assertTrue(sim.modesPendantEmission.isEmpty())
    }

    @Test fun stop_pendant_l_attente_du_mode_rien_n_est_emis_et_les_modes_sont_rendus() {
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false))
        c.arrete("arrêt demandé")
        deroule(400)
        assertTrue(evenements.isEmpty()); assertFalse(sim.mainData)
        assertFalse(r().getBoolean("actif")); assertEquals(-12, c.niveauDb)
    }

    @Test fun poste_qui_refuse_usb_d_rien_n_est_emis_et_le_poste_reste_comme_avant() {
        runBlocking { civ.setMode(0x02) }          // AM: no data variant, the rig refuses 1A 06 01 01
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false))
        deroule(7_000)
        assertTrue("aucune clé", evenements.isEmpty())
        assertFalse(r().getBoolean("actif")); assertFalse(r().getBoolean("ok"))
        assertTrue(r().getString("message"), r().getString("message").contains("n'a pas confirmé le mode données"))
        assertEquals(-12, c.niveauDb)
        assertFalse(sim.mainData)
    }

    @Test fun refus_en_demonstration_avant_toute_commande_au_poste() {
        val n0 = sim.received.size
        val c = coeur(simule = true)
        assertTrue(c.regleNiveau(avecFil = false)!!.startsWith("démonstration"))
        assertEquals(n0, sim.received.size); assertTrue(evenements.isEmpty())
    }

    @Test fun refus_des_regles_du_poste_dit_clairement_pourquoi_et_ne_touche_a_rien() {
        refusPoste = "QO-100 : l'accord est sur une balise ou hors du plan de bande, écoute seule"
        val n0 = sim.received.size
        val c = coeur()
        val e = c.regleNiveau(avecFil = false)!!
        assertTrue(e, e.startsWith("réglage du niveau refusé : QO-100"))
        assertEquals("pas une trame vers le poste", n0, sim.received.size)
        assertTrue(evenements.isEmpty()); assertFalse(r().getBoolean("actif"))
    }

    @Test fun indicatif_manquant_et_message_arme_refuses() {
        val c = Ft8EmissionCoeur(StockageMemoire(), Ecoute(), poste, { "" }, { "JN18FS" }, horloge = { t })
        c.mesuresPoste = object : Ft8EmissionCoeur.MesuresPoste {
            override fun menus() = null; override fun metres() = null; override fun surVoieTx(bloc: () -> Unit) = bloc(); override fun reseau() = false
        }
        assertTrue(c.regleNiveau(avecFil = false)!!.contains("indicatif"))
        assertTrue(evenements.isEmpty())
    }

    @Test fun la_garde_du_poste_minuterie_coupe_le_reglage() {
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false))
        while (!poste.cle && t < 1_700_000_030_000L) deroule(20)
        deroule(300)
        poste.relache("minuterie")             // the rig TX's own guard lets the PTT go
        deroule(600)
        assertFalse(r().getBoolean("actif")); assertEquals(-12, c.niveauDb)
        assertFalse(sim.mainData)
    }

    @Test fun page_fermee_le_reglage_est_coupe() {
        alcDes = 99                                // the ALC never moves: the setting would go on to the top level (3 s and more)
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false))
        while (!poste.cle && t < 1_700_000_030_000L) deroule(20)
        deroule(6_000, vie = false)
        assertFalse(poste.cle); assertFalse(r().getBoolean("actif"))
        assertTrue(r().getString("message").contains("page SatMe fermée"))
        assertEquals(-12, c.niveauDb)
    }

    @Test fun un_seul_reglage_a_la_fois() {
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false))
        assertEquals("un réglage du niveau est déjà en cours", c.regleNiveau(avecFil = false))
    }
}
