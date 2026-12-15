/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** « Direct (sans satellite) »: the rules and the words ([ModeDirect]). */
class ModeDirectTest {

    @Test fun les_raccourcis_de_chaque_module_sont_ceux_du_plan_de_bande() {
        val cw = ModeDirect.raccourcis(ModeDirect.Module.CW, "IC9700")
        assertEquals(listOf(144_050_000L, 432_050_000L), cw.map { it.hz }); assertTrue(cw.all { it.mode == "CW" })
        val ft = ModeDirect.raccourcis(ModeDirect.Module.FT, "IC9700")
        assertEquals(listOf("FT8 2 m" to 144_174_000L, "FT4 2 m" to 144_170_000L), ft.map { it.nom to it.hz }); assertTrue(ft.all { it.mode == "USB-D" })
        assertEquals(listOf(144_800_000L to "FM"), ModeDirect.raccourcis(ModeDirect.Module.APRS, "IC9700").map { it.hz to it.mode })
        // A rig whose dial has no data mode: plain USB. A rig that is not in the table: no mode set from here.
        assertTrue(ModeDirect.raccourcis(ModeDirect.Module.FT, "TS2000").all { it.mode == "USB" })
        assertTrue(ModeDirect.raccourcis(ModeDirect.Module.CW, "inconnu").all { it.mode == "" })
        assertEquals(ModeDirect.Module.FT, ModeDirect.Module.de(" FT ")); assertNull(ModeDirect.Module.de("sstv"))
    }

    @Test fun le_mode_direct_ne_se_prend_ni_en_emission_ni_a_qo100() {
        assertNull(ModeDirect.refus(emet = false, qo100 = false))
        assertTrue(ModeDirect.refus(emet = true, qo100 = false)!!.contains("émet"))
        assertTrue(ModeDirect.refus(emet = false, qo100 = true)!!.contains("QO-100"))
    }

    @Test fun le_passage_qui_vient_est_dit_et_la_question_posee_sans_rien_reprendre() {
        val aos = 1_800_000_000_000L
        val p = ModeDirect.Passage("RS-44", aos, aos + 15 * 60_000L)
        assertNull(ModeDirect.avis(null, aos))
        // Far: the time only.
        val loin = ModeDirect.avis(p, aos - 3 * 3_600_000L)!!
        assertFalse(loin.urgent); assertTrue(loin.texte, loin.texte.contains("RS-44") && loin.texte.contains("sans reprendre le poste"))
        // Near: the question.
        val pres = ModeDirect.avis(p, aos - 3 * 60_000L)!!
        assertTrue(pres.urgent); assertFalse(pres.enCours)
        assertEquals("RS-44 se lève dans 3 min : quitter le mode direct ?", pres.texte)
        assertEquals("RS-44 se lève dans moins d'une minute : quitter le mode direct ?", ModeDirect.avis(p, aos - 20_000L)!!.texte)
        assertTrue(ModeDirect.avis(p, aos - ModeDirect.AVANCE_MS)!!.urgent)
        assertFalse(ModeDirect.avis(p, aos - ModeDirect.AVANCE_MS - 1_000L)!!.urgent)
        // Under way: said, and still only a question.
        val la = ModeDirect.avis(p, aos + 60_000L)!!
        assertTrue(la.urgent && la.enCours); assertTrue(la.texte, la.texte.contains("passe en ce moment") && la.texte.contains("ne touche pas au poste"))
        assertNull(ModeDirect.avis(p, p.losMs))
    }

    @Test fun le_mode_du_poste_suit_le_module_seulement_s_il_ne_le_sert_pas() {
        val modes = CadranPoste.modes("IC9700")
        val cw = ModuleTrafic.Decodeur.CW; val ft = ModuleTrafic.Decodeur.FT; val aprs = ModuleTrafic.Decodeur.APRS
        assertEquals(ModeDirect.Bascule.Ecrit("CW"), ModeDirect.bascule(cw, "USB", modes))
        assertEquals(ModeDirect.Bascule.Ecrit("CW"), ModeDirect.bascule(cw, "FM", modes))
        // Already there (the reverse side too): nothing written.
        assertEquals(ModeDirect.Bascule.Rien, ModeDirect.bascule(cw, "CW", modes))
        assertEquals(ModeDirect.Bascule.Rien, ModeDirect.bascule(cw, "CW-R", modes))
        // FT4/FT8: out of CW or FM into the data mode; a rig already in SSB (LSB too) is left as it is.
        assertEquals(ModeDirect.Bascule.Ecrit("USB-D"), ModeDirect.bascule(ft, "CW", modes))
        assertEquals(ModeDirect.Bascule.Ecrit("USB-D"), ModeDirect.bascule(ft, "FM", modes))
        assertEquals(ModeDirect.Bascule.Rien, ModeDirect.bascule(ft, "USB", modes))
        assertEquals(ModeDirect.Bascule.Rien, ModeDirect.bascule(ft, "LSB-D", modes))
        assertEquals(ModeDirect.Bascule.Ecrit("USB"), ModeDirect.bascule(ft, "CW", CadranPoste.modes("TS2000")))
        // APRS: FM.
        assertEquals(ModeDirect.Bascule.Ecrit("FM"), ModeDirect.bascule(aprs, "USB-D", modes))
        assertEquals(ModeDirect.Bascule.Rien, ModeDirect.bascule(aprs, "FM", modes))
        // A mode not read: the module's own is written; a rig whose mode is not set from here: said, or nothing when unread.
        assertEquals(ModeDirect.Bascule.Ecrit("CW"), ModeDirect.bascule(cw, null, modes))
        assertTrue(ModeDirect.bascule(cw, "USB", emptyList()) is ModeDirect.Bascule.Avertit)
        assertEquals(ModeDirect.Bascule.Rien, ModeDirect.bascule(cw, null, emptyList()))
        // The warning while a module listens in a mode that does not serve it.
        assertNull(ModeDirect.avertissement(cw, "CW")); assertNull(ModeDirect.avertissement(cw, null))
        assertTrue(ModeDirect.avertissement(cw, "FM")!!.contains("FM"))
        assertTrue(ModeDirect.avertissement(ft, "CW")!!.contains("FT4/FT8"))
    }

    @Test fun la_note_cliquee_donne_le_cadran_qui_la_ramene_au_ton() {
        // CW and USB: a note 250 Hz above the pitch is 250 Hz above the dial. CW-R and LSB: the other way.
        assertEquals(144_050_250L, ModeDirect.cadranPourNote(144_050_000L, "CW", 950.0, 700))
        assertEquals(144_049_750L, ModeDirect.cadranPourNote(144_050_000L, "CW-R", 950.0, 700))
        assertEquals(144_299_700L, ModeDirect.cadranPourNote(144_300_000L, "USB-D", 400.0, 700))
        assertEquals(144_300_300L, ModeDirect.cadranPourNote(144_300_000L, "LSB", 400.0, 700))
        // Already at the pitch, FM, a dial not read: nothing offered.
        assertNull(ModeDirect.cadranPourNote(144_050_000L, "CW", 710.0, 700))
        assertNull(ModeDirect.cadranPourNote(145_500_000L, "FM", 950.0, 700))
        assertNull(ModeDirect.cadranPourNote(144_050_000L, null, 950.0, 700))
        assertNull(ModeDirect.cadranPourNote(0L, "CW", 950.0, 700))
        assertTrue(ModeDirect.motFiltre(500).contains("500 Hz")); assertTrue(ModeDirect.motFiltre(null).contains("filtre du poste"))
    }

    @Test fun deux_fois_la_meme_station_c_est_par_heure_au_sol() {
        val t = 1_800_000_000_000L
        assertEquals(t - 3_600_000L, ModeDirect.dejaDepuis(t))
        // The window given to the pass rule as a pass that began an hour ago: the same « depuis ».
        assertEquals(ModeDirect.dejaDepuis(t), fr.f4ioz.satcombo.domain.DoublonPassage.depuis(t, ModeDirect.dejaDepuis(t), t + 1))
    }

    @Test fun le_chemin_aprs_du_sol_est_borne_et_jamais_celui_d_un_satellite() {
        assertEquals(listOf("WIDE1-1", "WIDE2-1"), ModeDirect.chemin(ModeDirect.CHEMIN_DEFAUT).first)
        assertEquals(listOf("WIDE1-1", "WIDE2-1"), fr.f4ioz.satcombo.aprs.EmissionKiss.chemin("TERRE", issEnVue = false))
        assertEquals(emptyList<String>(), ModeDirect.chemin("  ").first)
        assertEquals(listOf("F1ZZZ-3"), ModeDirect.chemin("f1zzz-3").first)
        assertNotNull(ModeDirect.chemin("WIDE1-1,WIDE2-2,WIDE3-3").second)
        assertNotNull(ModeDirect.chemin("WIDE1-16").second)
        assertNotNull(ModeDirect.chemin("pas un relais").second)
        assertTrue(ModeDirect.chemin("ARISS").second!!.contains("satellite"))
        assertTrue(ModeDirect.chemin("RS0ISS-4,WIDE2-1").second!!.contains("satellite"))
    }

    @Test fun le_cadran_dit_le_mode_direct_et_le_mode_satellite_oublie() {
        assertTrue(ModeDirect.phrase("RS-44").contains("ne le reprendra pas tout seul pour RS-44"))
        assertTrue(ModeDirect.phrase("").endsWith("ne pilote pas le poste."))
        assertNull(ModeDirect.alerteSatellite(false, "70 cm")); assertNull(ModeDirect.alerteSatellite(null, null))
        assertTrue(ModeDirect.alerteSatellite(true, "70 cm")!!.contains("SUB (70 cm)"))
    }
}
