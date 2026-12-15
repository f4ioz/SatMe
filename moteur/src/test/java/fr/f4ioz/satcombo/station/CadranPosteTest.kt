/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.BandesPoste
import fr.f4ioz.satcombo.station.CadranPoste.Situation
import fr.f4ioz.satcombo.station.CadranPoste.Tenue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The manual dial's rules: what was typed, the steps, what each rig offers, who has the rig, the hand given back. */
class CadranPosteTest {

    private fun ic9700(hz: Long) = BandesPoste.couvre("IC9700", hz, satellite = false)
    private fun ts2000(hz: Long) = BandesPoste.couvre("TS2000", hz, satellite = false)

    @Test fun la_saisie_en_megahertz_avec_point_ou_virgule() {
        assertEquals(145_500_000L, CadranPoste.analyse("145.500", ::ic9700))
        assertEquals(435_610_000L, CadranPoste.analyse("435,61", ::ic9700))
        assertEquals(145_500_000L, CadranPoste.analyse(" 145,5 MHz ", ::ic9700))
        assertEquals(1_296_200_000L, CadranPoste.analyse("1296.2", ::ic9700))
        assertEquals(145_000_000L, CadranPoste.analyse("145", ::ic9700))
        assertEquals(144_300_010L, CadranPoste.analyse("144.30001", ::ic9700))
    }

    @Test fun la_saisie_en_kilohertz_et_en_hertz() {
        assertEquals(145_500_000L, CadranPoste.analyse("145500", ::ic9700))
        assertEquals(145_500_000L, CadranPoste.analyse("145500 kHz", ::ic9700))
        assertEquals(145_500_000L, CadranPoste.analyse("145500k", ::ic9700))
        assertEquals(145_500_000L, CadranPoste.analyse("145500000", ::ic9700))
        assertEquals(145_500_000L, CadranPoste.analyse("145 500 000 Hz", ::ic9700))
        assertEquals(145_500_000L, CadranPoste.analyse("145.500.000", ::ic9700))
        assertEquals(144_174_500L, CadranPoste.analyse("144174,5 kHz", ::ic9700))
        // An HF rig: the same digits are kilohertz when megahertz is out of its reach.
        assertEquals(14_074_000L, CadranPoste.analyse("14074", ::ts2000))
        assertEquals(7_100_000L, CadranPoste.analyse("7100", ::ts2000))
        assertEquals(7_100_000L, CadranPoste.analyse("7.1", ::ts2000))
        assertEquals(1_840_000L, CadranPoste.analyse("1840", ::ts2000))
        // A decimal part is megahertz, whatever the rig: never quietly read as kilohertz.
        assertEquals(200_500_000L, CadranPoste.analyse("200.5", ::ts2000))
    }

    @Test fun la_saisie_hors_du_poste_reste_lisible_pour_dire_le_refus() {
        // Nothing fits the IC-9700: read by its size, so the band check can say what was understood.
        assertEquals(150_000_000L, CadranPoste.analyse("150", ::ic9700))
        assertEquals(14_074_000L, CadranPoste.analyse("14074", ::ic9700))
        assertEquals(28_500_000L, CadranPoste.analyse("28.5", ::ic9700))
        assertEquals(10_489_750_000L, CadranPoste.analyse("10489750000", ::ic9700))
    }

    @Test fun ce_qui_n_est_pas_une_frequence() {
        for (s in listOf("", "  ", "abc", "145.5.", "-145.5", "145,5,", "1e6", "145.500 GHz", "145..5", "0", "0.0", "145.5 hz", "MHz", "+145"))
            assertNull(s, CadranPoste.analyse(s))
        assertNull(CadranPoste.analyse("999999999999"))
    }

    @Test fun un_cran_du_pas_tombe_sur_la_grille() {
        assertEquals(145_512_500L, CadranPoste.pas(145_500_000L, 12_500L, 1))
        assertEquals(145_487_500L, CadranPoste.pas(145_500_000L, 12_500L, -1))
        // Off the grid: the next line of the grid, not a step further.
        assertEquals(145_500_000L, CadranPoste.pas(145_493_210L, 12_500L, 1))
        assertEquals(145_487_500L, CadranPoste.pas(145_493_210L, 12_500L, -1))
        assertEquals(144_300_010L, CadranPoste.pas(144_300_003L, 10L, 1))
        assertEquals(144_300_000L, CadranPoste.pas(144_300_003L, 10L, -1))
        assertEquals(0L, CadranPoste.pas(5_000L, 25_000L, -1))
        assertEquals(145_500_000L, CadranPoste.pas(145_500_000L, 0L, 1))
        assertEquals(145_500_000L, CadranPoste.pas(145_500_000L, 1_000L, 0))
        // Every step offered is one the dial knows, from 10 Hz to 25 kHz.
        assertEquals(10L, CadranPoste.PAS.first()); assertEquals(25_000L, CadranPoste.PAS.last())
    }

    @Test fun un_cran_d_un_chiffre_garde_les_autres() {
        assertEquals(146_500_000L, CadranPoste.chiffre(145_500_000L, 1_000_000L, 1))
        assertEquals(145_499_990L, CadranPoste.chiffre(145_500_000L, 10L, -1))
        assertEquals(145_493_310L, CadranPoste.chiffre(145_493_210L, 100L, 1))
        assertEquals(435_500_000L, CadranPoste.chiffre(145_500_000L, 100_000_000L, 1) + 190_000_000L)
        assertEquals(0L, CadranPoste.chiffre(50_000_000L, 100_000_000L, -1))
        // A weight that is not a digit of the dial changes nothing.
        assertEquals(145_500_000L, CadranPoste.chiffre(145_500_000L, 1L, 1))
        assertEquals(145_500_000L, CadranPoste.chiffre(145_500_000L, 10_000_000_000L, 1))
    }

    @Test fun les_bandes_et_les_modes_sont_ceux_du_poste() {
        assertEquals(listOf("2 m", "70 cm", "23 cm"), CadranPoste.boutonsBande("IC9700").map { it.nom })
        assertEquals(listOf("2 m", "70 cm", "23 cm"), CadranPoste.boutonsBande("SIM").map { it.nom })
        assertEquals(listOf("80 m", "40 m", "20 m", "15 m", "10 m", "6 m", "2 m", "70 cm", "23 cm"), CadranPoste.boutonsBande("TS2000").map { it.nom })
        assertEquals(listOf("2 m", "70 cm"), CadranPoste.boutonsBande("THD72").map { it.nom })
        assertTrue(CadranPoste.boutonsBande("INCONNU").isEmpty())
        // Each button goes where its rig can go.
        for (m in listOf("IC9700", "IC9100", "IC910", "TS2000", "FT817", "IC705", "THD72"))
            for (b in CadranPoste.boutonsBande(m)) assertTrue(m + " " + b.nom, BandesPoste.couvre(m, b.hz, satellite = false))
        assertEquals("2 m", CadranPoste.bandeDe("IC9700", 144_800_000L))
        assertEquals("70 cm", CadranPoste.bandeDe("IC9700", 437_800_000L))
        assertEquals("23 cm", CadranPoste.bandeDe("IC9700", 1_296_200_000L))
        assertEquals("20 m", CadranPoste.bandeDe("TS2000", 14_074_000L))
        assertNull(CadranPoste.bandeDe("TS2000", 10_000_000L))
        assertNull(CadranPoste.bandeDe("IC9700", 150_000_000L))
        assertTrue(CadranPoste.deuxBandes("IC9700")); assertTrue(CadranPoste.deuxBandes("SIM")); assertFalse(CadranPoste.deuxBandes("TS2000"))
        assertTrue("USB-D" in CadranPoste.modes("IC9700")); assertFalse("USB-D" in CadranPoste.modes("TS2000"))
        assertTrue(CadranPoste.modes("THD72").isEmpty())
    }

    @Test fun les_frequences_usuelles_sont_celles_que_le_poste_recoit() {
        val ic = CadranPoste.usuelles("IC9700")
        assertEquals(145_500_000L, ic.first { it.nom == "Appel FM 2 m" }.hz)
        assertEquals(144_800_000L, ic.first { it.nom == "APRS" }.hz)
        assertEquals(145_800_000L, ic.first { it.nom.startsWith("ISS voix") }.hz)
        assertEquals(437_800_000L, ic.first { it.nom == "ISS répéteur" }.hz)
        assertEquals("USB-D", ic.first { it.nom == "FT8 2 m" }.mode)
        // A rig with no data mode on its dial gets USB; a rig with no 23 cm band does not get its frequency.
        assertEquals("USB", CadranPoste.usuelles("TS2000").first { it.nom == "FT8 2 m" }.mode)
        assertTrue(CadranPoste.usuelles("FT817").none { it.hz > 1_000_000_000L })
        assertTrue(CadranPoste.usuelles("THD72").all { it.mode.isEmpty() })
        for (m in listOf("IC9700", "TS2000", "FT817", "THD72")) for (u in CadranPoste.usuelles(m)) {
            assertTrue(BandesPoste.couvre(m, u.hz, satellite = false))
            assertTrue(u.mode.isEmpty() || u.mode in CadranPoste.modes(m))
        }
    }

    @Test fun les_memoires_se_gardent_se_remplacent_et_se_retirent() {
        var l = CadranPoste.ajouteMemoire(emptyList(), "  Relais  du   coin ", 145_612_500L, "FM").getOrThrow()
        assertEquals("Relais du coin", l.single().nom)
        l = CadranPoste.ajouteMemoire(l, "Balise", 432_400_000L, "CW").getOrThrow()
        // The same name again: replaced, not doubled.
        l = CadranPoste.ajouteMemoire(l, "relais du coin", 145_625_000L, "FM").getOrThrow()
        assertEquals(2, l.size); assertEquals(145_625_000L, l.first { it.nom.startsWith("relais") }.hz)
        assertEquals(l, CadranPoste.memoiresDe(CadranPoste.memoiresVers(l)))
        assertEquals(listOf("Balise"), CadranPoste.retireMemoire(l, "RELAIS DU COIN").map { it.nom })
        assertTrue(CadranPoste.ajouteMemoire(l, "   ", 145_000_000L, "").isFailure)
        assertTrue(CadranPoste.ajouteMemoire(l, "x", 0L, "").isFailure)
        // Markup never gets into a name; a broken setting is an empty list, never an exception.
        assertEquals("bscriptb", CadranPoste.nomPropre("<b>script</b>").replace("/", ""))
        assertFalse(CadranPoste.nomPropre("a<b>\"c&d").any { it in "<>\"&" })
        assertTrue(CadranPoste.memoiresDe("pas du json").isEmpty()); assertTrue(CadranPoste.memoiresDe(null).isEmpty())
        assertTrue(CadranPoste.memoiresDe("""[{"nom":"","hz":1},{"hz":145000000},7,{"nom":"ok","hz":145000000}]""").map { it.nom } == listOf("ok"))
        var plein = emptyList<CadranPoste.Repere>()
        repeat(CadranPoste.MEMOIRES_MAX) { plein = CadranPoste.ajouteMemoire(plein, "m$it", 145_000_000L + it, "").getOrThrow() }
        assertTrue(CadranPoste.ajouteMemoire(plein, "de trop", 145_000_000L, "").isFailure)
        assertTrue(CadranPoste.ajouteMemoire(plein, "m3", 146_000_000L, "").isSuccess)
    }

    @Test fun qui_tient_le_poste() {
        assertEquals(Tenue.ABSENT, CadranPoste.tenue(Situation(connecte = false, pilote = true)))
        assertEquals(Tenue.LIBRE, CadranPoste.tenue(Situation(connecte = true)))
        assertEquals(Tenue.PILOTE, CadranPoste.tenue(Situation(connecte = true, pilote = true, occupe = "Doppler", satellite = "RS-44")))
        assertEquals(Tenue.PILOTE, CadranPoste.tenue(Situation(connecte = true, occupe = "SatMe-PC se prépare au passage de RS-44")))
        assertEquals(Tenue.MAIN, CadranPoste.tenue(Situation(connecte = true, occupe = "passage de RS-44 en cours", mainPrise = true)))
        // A transmission and QO-100 come before everything: the hand taken does not hide them.
        assertEquals(Tenue.EMISSION, CadranPoste.tenue(Situation(connecte = true, emet = true, mainPrise = true)))
        assertEquals(Tenue.QO100, CadranPoste.tenue(Situation(connecte = true, qo100 = true, mainPrise = true)))
        assertTrue(CadranPoste.phrase(Situation(connecte = true, pilote = true, satellite = "RS-44")).contains("SatMe-PC pilote le poste pour RS-44"))
        assertTrue(CadranPoste.peutReprendre(Situation(connecte = true, pilote = true)))
        for (s in listOf(Situation(connecte = true), Situation(connecte = true, emet = true, pilote = true), Situation(connecte = true, qo100 = true),
            Situation(connecte = true, mainPrise = true), Situation(connecte = false)))
            assertFalse(s.toString(), CadranPoste.peutReprendre(s))
    }

    @Test fun les_refus_sont_dits() {
        val libre = Situation(connecte = true)
        assertNull(CadranPoste.refus(libre, "IC9700", 145_500_000L, "FM"))
        assertNull(CadranPoste.refus(libre, "IC9700", null, "USB-D"))
        assertNull(CadranPoste.refus(libre, "IC9700", 435_000_000L, null, sub = true))
        assertNull(CadranPoste.refus(Situation(connecte = true, mainPrise = true, occupe = "passage en cours"), "IC9700", 145_500_000L, null))
        // Never while transmitting, whatever else is true.
        assertTrue(CadranPoste.refus(Situation(connecte = true, emet = true), "IC9700", 145_500_000L, null)!!.contains("émet"))
        assertTrue(CadranPoste.refus(Situation(connecte = true, emet = true, mainPrise = true), "IC9700", null, "FM")!!.contains("émet"))
        // The Doppler loop: the hand first.
        val pilote = CadranPoste.refus(Situation(connecte = true, pilote = true, satellite = "RS-44"), "IC9700", 145_500_000L, null)!!
        assertTrue(pilote, pilote.contains("RS-44") && pilote.contains("Reprendre la main"))
        assertTrue(CadranPoste.refus(Situation(connecte = true, occupe = "SatMe-PC se prépare au passage de ISS"), "IC9700", 145_500_000L, null)!!.contains("Reprendre la main"))
        assertTrue(CadranPoste.refus(Situation(connecte = true, qo100 = true), "IC9700", 145_500_000L, null)!!.contains("QO-100"))
        assertTrue(CadranPoste.refus(Situation(connecte = false), "IC9700", 145_500_000L, null)!!.contains("non connecté"))
        // The rig's own bands, its modes, its one receiver.
        assertTrue(CadranPoste.refus(libre, "IC9700", 150_000_000L, null)!!.contains("hors de ses bandes"))
        assertTrue(CadranPoste.refus(libre, "IC9700", 14_074_000L, null)!!.contains("hors de ses bandes"))
        assertNull(CadranPoste.refus(libre, "TS2000", 14_074_000L, "USB"))
        assertTrue(CadranPoste.refus(libre, "TS2000", 14_074_000L, "USB-D")!!.contains("inconnu de ce poste"))
        assertTrue(CadranPoste.refus(libre, "THD72", null, "FM")!!.contains("ne se règle pas"))
        assertTrue(CadranPoste.refus(libre, "TS2000", 145_000_000L, null, sub = true)!!.contains("un récepteur"))
        assertNotNull(CadranPoste.refus(libre, "IC9700", null, null))
        assertNotNull(CadranPoste.refus(libre, "IC9700", -5L, null))
    }

    @Test fun la_main_est_rendue_quand_un_passage_suivi_commence() {
        val p = CadranPoste.Prise(1_000_000L, 44909)
        // The same satellite, no pass yet: the operator keeps the hand.
        assertNull(CadranPoste.rend(p, 44909, passageEnCours = false, debutMs = 2_000_000L, nomPassage = "RS-44"))
        // The pass's window opens after the hand was taken: the loop has the rig again, and it is said.
        val dit = CadranPoste.rend(p, 44909, passageEnCours = true, debutMs = 2_000_000L, nomPassage = "RS-44")!!
        assertTrue(dit, dit.contains("RS-44") && dit.contains("repris le pilotage"))
        // Taken during a pass: kept until that pass is over, given back at the next one.
        assertNull(CadranPoste.rend(p, 44909, passageEnCours = true, debutMs = 900_000L, nomPassage = "RS-44"))
        assertNull(CadranPoste.rend(p, 44909, passageEnCours = true, debutMs = null, nomPassage = "RS-44"))
        // Another satellite followed (by hand, the automatic mode, the autopilot): given back at once.
        assertNotNull(CadranPoste.rend(p, 25544, passageEnCours = false, debutMs = null, nomPassage = ""))
        assertNotNull(CadranPoste.rend(CadranPoste.Prise(1_000_000L, null), 25544, passageEnCours = false, debutMs = null, nomPassage = ""))
        // Nothing followed any more: nothing to give back to.
        assertNull(CadranPoste.rend(p, null, passageEnCours = false, debutMs = null, nomPassage = ""))
    }

    // ------------------------------------------------------------------ MAIN and SUB, satellite mode

    private val trois = setOf("2 m", "70 cm", "23 cm")

    @Test fun une_bande_libre_se_regle_sans_manoeuvre() {
        val r = CadranPoste.DeuxRecepteurs("70 cm", "2 m", false, trois)
        assertTrue(CadranPoste.propositions(r, sub = false, bande = "23 cm").isEmpty())
        assertTrue(CadranPoste.propositions(r, sub = false, bande = "70 cm").isEmpty())
        assertTrue(CadranPoste.propositions(r, sub = true, bande = "23 cm").isEmpty())
        // The other receiver not read: nothing is known to be in the way.
        assertTrue(CadranPoste.propositions(CadranPoste.DeuxRecepteurs("70 cm", null, false, trois), false, "2 m").isEmpty())
    }

    @Test fun la_bande_tenue_par_l_autre_recepteur_l_echange_d_abord_puis_la_bande_libre() {
        // MAIN 70 cm, SUB 2 m (after a V/U pass), « 2 m » asked for MAIN.
        val r = CadranPoste.DeuxRecepteurs("70 cm", "2 m", false, trois)
        val p = CadranPoste.propositions(r, sub = false, bande = "2 m")
        assertEquals(listOf(CadranPoste.Manoeuvre.ECHANGE, CadranPoste.Manoeuvre.DETOUR), p.map { it.manoeuvre })
        assertTrue(p[0].texte, p[0].texte.contains("MAIN prend le 2 m") && p[0].texte.contains("SUB le 70 cm"))
        assertEquals("23 cm", p[1].libre)
        assertTrue(p[1].texte, p[1].texte.contains("Déplacer SUB sur le 23 cm") && p[1].texte.contains("libère le 2 m pour MAIN"))
        // The other way round: « 70 cm » asked for SUB, MAIN goes to the free band.
        val q = CadranPoste.propositions(r, sub = true, bande = "70 cm")
        assertEquals("23 cm", q[1].libre)
        assertTrue(q[1].texte, q[1].texte.contains("Déplacer MAIN sur le 23 cm"))
        // Whatever the three bands, the free one is the third.
        assertEquals("70 cm", CadranPoste.propositions(CadranPoste.DeuxRecepteurs("23 cm", "2 m", false, trois), false, "2 m")[1].libre)
        assertEquals("2 m", CadranPoste.propositions(CadranPoste.DeuxRecepteurs("23 cm", "70 cm", false, trois), false, "70 cm")[1].libre)
        assertTrue(CadranPoste.pourquoiPrise(false, "2 m").contains("SUB tient déjà le 2 m"))
    }

    @Test fun sans_troisieme_bande_confirmee_ou_en_mode_satellite_l_echange_seul() {
        val r = CadranPoste.DeuxRecepteurs("70 cm", "2 m", false, setOf("2 m", "70 cm"))
        assertEquals(listOf(CadranPoste.Manoeuvre.ECHANGE), CadranPoste.propositions(r, false, "2 m").map { it.manoeuvre })
        // Nothing confirmed at all (the register did not answer): the exchange alone.
        assertEquals(1, CadranPoste.propositions(r.copy(presentes = emptySet()), false, "2 m").size)
        // Satellite mode (SUB is the uplink), or not read: the exchange alone.
        assertEquals(1, CadranPoste.propositions(r.copy(satellite = true, presentes = trois), false, "2 m").size)
        assertEquals(1, CadranPoste.propositions(r.copy(satellite = null, presentes = trois), false, "2 m").size)
        // This receiver's own band not read: the free band cannot be told.
        assertEquals(1, CadranPoste.propositions(CadranPoste.DeuxRecepteurs(null, "2 m", false, trois), false, "2 m").size)
    }

    @Test fun les_manoeuvres_sont_refusees_en_emission_sous_pilote_et_sur_les_autres_postes() {
        val libre = Situation(connecte = true)
        assertNull(CadranPoste.refusManoeuvre(libre, "IC9700"))
        assertNull(CadranPoste.refusManoeuvre(Situation(connecte = true, pilote = true, mainPrise = true, satellite = "RS-44"), "IC9700"))
        assertTrue(CadranPoste.refusManoeuvre(Situation(connecte = true, emet = true), "IC9700")!!.contains("pendant une émission"))
        // Transmitting comes first, even with the hand taken.
        assertTrue(CadranPoste.refusManoeuvre(Situation(connecte = true, emet = true, mainPrise = true), "IC9700")!!.contains("émet"))
        assertTrue(CadranPoste.refusManoeuvre(Situation(connecte = true, pilote = true, satellite = "RS-44"), "IC9700")!!.contains("Reprendre la main"))
        assertTrue(CadranPoste.refusManoeuvre(Situation(connecte = true, occupe = "passage dans 2 min"), "IC9700")!!.contains("Reprendre la main"))
        assertTrue(CadranPoste.refusManoeuvre(Situation(connecte = true, qo100 = true), "IC9700")!!.contains("QO-100"))
        assertTrue(CadranPoste.refusManoeuvre(Situation(connecte = false), "IC9700")!!.contains("non connecté"))
        for (m in listOf("TS2000", "IC9100", "IC910", "PAIRE", "THD72", "FT817")) assertNotNull(m, CadranPoste.refusManoeuvre(libre, m))
    }

    @Test fun ce_qui_a_ete_fait_est_dit_avec_le_recepteur_qui_emettrait() {
        val apres = CadranPoste.DeuxRecepteurs("2 m", "23 cm", false, trois)
        val d = CadranPoste.dit(CadranPoste.Manoeuvre.DETOUR, apres, sub = false, bande = "2 m")
        assertTrue(d, d.startsWith("SUB déplacé sur le 23 cm pour libérer le 2 m") && d.contains("c'est MAIN (2 m) qui émettrait"))
        val e = CadranPoste.dit(CadranPoste.Manoeuvre.ECHANGE, CadranPoste.DeuxRecepteurs("2 m", "70 cm", true))
        assertTrue(e, e.contains("MAIN est sur le 2 m, SUB sur le 70 cm") && e.contains("SUB (70 cm) qui émettrait"))
        assertTrue(CadranPoste.dit(CadranPoste.Manoeuvre.SATELLITE, CadranPoste.DeuxRecepteurs("70 cm", "2 m", false)).startsWith("Mode satellite quitté"))
        assertTrue(CadranPoste.dit(CadranPoste.Manoeuvre.SATELLITE, CadranPoste.DeuxRecepteurs("70 cm", "2 m", true)).startsWith("Mode satellite repris"))
        assertEquals("SUB", CadranPoste.emettrait(true)); assertEquals("MAIN", CadranPoste.emettrait(false)); assertNull(CadranPoste.emettrait(null))
    }

    @Test fun le_cadran_avertit_quand_le_poste_n_est_plus_regle_pour_le_satellite_suivi() {
        val main = Situation(connecte = true, mainPrise = true, satellite = "RS-44")
        val a = CadranPoste.alerteSatellite(main, satellite = false, bandeMain = "70 cm", change = true)!!
        assertTrue(a, a.contains("n'est plus en mode satellite") && a.contains("MAIN (70 cm)") && a.contains("RS-44"))
        // Receivers exchanged from the dial, satellite mode still on.
        assertTrue(CadranPoste.alerteSatellite(main, true, "2 m", change = true)!!.contains("ne sont plus ceux"))
        // Nothing moved, no satellite followed, or the loop drives (it sets the rig up itself): no warning.
        assertNull(CadranPoste.alerteSatellite(main, true, "70 cm"))
        assertNull(CadranPoste.alerteSatellite(main, false, "70 cm"))
        assertTrue(CadranPoste.alerteSatellite(Situation(connecte = true, satellite = "RS-44"), false, "70 cm", change = true)!!.contains("au prochain passage suivi"))
        assertNull(CadranPoste.alerteSatellite(Situation(connecte = true), false, "70 cm", change = true))
        assertNull(CadranPoste.alerteSatellite(Situation(connecte = true, pilote = true, satellite = "RS-44"), false, "70 cm", change = true))
    }
}
