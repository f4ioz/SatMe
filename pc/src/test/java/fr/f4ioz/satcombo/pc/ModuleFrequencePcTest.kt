/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cat.Ic9700Sim
import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.data.PrereglageFt
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.station.ModuleTrafic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The operator's request (13 Dec. 2026): on RS-44, starting FT4 listening puts the rig on the satellite's FT4 frequency in
 * USB-D / LSB-D by itself, stopping it goes back to the transponder in USB / LSB, the same for the CW; a short notice says each
 * time what was written. Played on the simulated IC-9700, the PC station driving an inverting linear transponder (RS-44's
 * layout, on the ISS's orbit for the passes) with an FT4 preset in its passband.
 */
class ModuleFrequencePcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-modfreq-" + System.nanoTime()).apply {
        File(this, "emetteurs").mkdirs()
        File(this, "amsat-tle.txt").writeText("""ISS
1 25544U 98067A   26284.17638745  .00009430  00000-0  18014-3 0  9996
2 25544  51.6312  86.0933 0006713 248.1316 111.8959 15.48821882589734
""")
        File(this, "emetteurs/25544.json").writeText("""[
          {"description":"Linear transponder (essai)","mode":"USB","uplink_low":145935000,"uplink_high":145995000,"downlink_low":435610000,"downlink_high":435670000,"alive":true,"invert":true,"type":"Transponder"}]""")
    }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private fun attends(ms: Long = 10_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(50) }
    }

    private fun station(prereglage: Boolean = true): Pair<StationPc, Ic9700Sim> {
        val iss = Catalogue.lisTle(File(dossier, "amsat-tle.txt").readText()).first()
        val passage = PassPredictor().upcomingPasses(iss, Observer(48.77, 2.46), iss.epochMs!!, 48, 10.0).first()
        val heure = (passage.aosEpochMs + passage.losEpochMs) / 2
        val cat = Catalogue(dossier, enLigne = false)
        if (prereglage) assertNull(cat.prereglages.enregistre(PrereglageFt.Prereglage("", 25544, "ISS essai", "FT4", 435_611_000L, null, "USB-D")))
        val st = StationPc(StockageMemoire(), cat, PortsSeriePc(), portee, horloge = { heure })
        st.settings.manualLocator = "JN18FS"
        st.demarre()
        assertTrue(st.suis(25544))
        attends { st.etat.value.position != null && st.etat.value.emetteurs.isNotEmpty() }
        st.connecteCat("SIM", 0, 0)
        attends { st.pilotageDoppler() && st.posteSimule?.satMode == true }
        val sim = st.posteSimule!!
        attends { sim.subMode == 0x00 && sim.mainMode == 0x01 }
        return st to sim
    }

    /** The notice after [n0] whose title starts with [titre]. */
    private fun avis(st: StationPc, n0: Long, titre: String): StationPc.AvisPoste {
        attends(12_000) { st.avisPoste?.let { it.n > n0 && it.titre.startsWith(titre) } == true }
        return st.avisPoste!!
    }

    /** « descente 435,6234 MHz » → Hz. */
    private fun hz(texte: String, voie: String): Long =
        Regex("$voie (\\d+),(\\d{4}) MHz").find(texte)!!.groupValues.let { it[1].toLong() * 1_000_000L + it[2].toLong() * 100L }

    @Test fun ft4_lance_va_au_prereglage_en_usb_d_lsb_d_puis_revient_au_transpondeur_a_l_arret() {
        val (st, sim) = station()
        // The operator was somewhere in the passband (not its middle).
        st.deplaceRepos(12_000L)
        val repos = st.etat.value.repos!!
        st.donneesFt8 = { true }   // FT4 listening wants the data modes (« Mode données » ticked)
        val n0 = st.avisPoste?.n ?: 0L
        st.ft8ChoisiParLOperateur("FT4")
        val a = avis(st, n0, "FT4 sur ISS")
        assertFalse(a.texte, a.alerte)
        assertTrue(PrereglageFt.estPrereglage(st.emetteurChoisi()))
        assertTrue(a.texte, a.texte.startsWith("préréglage FT4 de ISS · descente "))
        assertTrue(a.texte, a.texte.contains(" USB-D · montée ") && a.texte.contains(" LSB-D (Doppler compris)"))
        // The rig is where the notice says (Doppler: within 12 kHz of the preset; the loop keeps writing).
        assertEquals(0x01, sim.mainMode); assertTrue(sim.mainData); assertEquals(0x00, sim.subMode); assertTrue(sim.subData)
        val dl = hz(a.texte, "descente"); val ul = hz(a.texte, "montée")
        assertTrue("$dl", kotlin.math.abs(dl - 435_611_000L) < 12_000L); assertTrue("${sim.mainHz}", kotlin.math.abs(sim.mainHz - dl) < 2_000L)
        assertTrue("$ul", kotlin.math.abs(ul - 145_994_000L) < 5_000L); assertTrue("${sim.subHz}", kotlin.math.abs(sim.subHz - ul) < 1_000L)

        // Stopped: back to the transponder where the operator was, USB / LSB without -D.
        st.donneesFt8 = { false }
        val n1 = st.avisPoste!!.n
        st.ft8ArreteParLOperateur("FT4")
        val b = avis(st, n1, "Écoute FT4 arrêtée")
        assertEquals("Écoute FT4 arrêtée — retour en USB / LSB", b.titre)
        assertTrue(b.texte, b.texte.startsWith("« Linear transponder (essai) » repris à 435,6520 MHz (où tu étais) · descente "))
        assertEquals("Linear transponder (essai)", st.emetteurChoisi()?.description)
        assertEquals(repos, st.etat.value.repos)
        assertEquals(0x01, sim.mainMode); assertFalse(sim.mainData); assertEquals(0x00, sim.subMode); assertFalse(sim.subData)
        assertNull(st.moduleTrafic)
        assertTrue("nothing keyed", sim.commandesPtt.isEmpty())
    }

    @Test fun cw_lancee_apres_le_ft4_reprend_le_transpondeur_en_cw_puis_usb_lsb_a_l_arret() {
        val (st, sim) = station()
        st.donneesFt8 = { true }
        st.ft8ChoisiParLOperateur("FT4")
        attends { PrereglageFt.estPrereglage(st.emetteurChoisi()) }
        avis(st, 0L, "FT4 sur ISS")
        st.donneesFt8 = { false }
        val n0 = st.avisPoste!!.n
        st.cwActiveParLOperateur(listOf(ModuleTrafic.Decodeur.FT))
        val a = avis(st, n0, "CW sur ISS")
        assertFalse(a.texte, a.alerte)
        assertTrue(a.texte, a.texte.contains("« Linear transponder (essai) » repris au milieu de sa bande"))
        assertTrue(a.texte, a.texte.contains("fréquence inchangée (aucun segment CW connu pour ISS)"))
        assertTrue(a.texte, a.texte.contains(" CW · montée ") && a.texte.endsWith(" CW (Doppler compris)"))
        assertEquals("Linear transponder (essai)", st.emetteurChoisi()?.description)
        assertEquals(0x03, sim.mainMode); assertEquals(0x03, sim.subMode)

        val n1 = st.avisPoste!!.n
        st.cwArreteParLOperateur()
        val b = avis(st, n1, "CW arrêtée")
        assertEquals("CW arrêtée — retour en USB / LSB", b.titre)
        assertEquals(0x01, sim.mainMode); assertEquals(0x00, sim.subMode)
        assertTrue(sim.commandesPtt.isEmpty())
    }

    /** The operator (13 Dec.): « quand on arrête la cw, pareil, revenir en usb / lsb sur le passage / transpondeur » — a non-inverting one too. */
    @Test fun cw_arretee_sur_un_transpondeur_non_inverseur_revient_en_usb_et_rend_la_montee_tenue() {
        File(dossier, "emetteurs/25544.json").writeText("""[
          {"description":"Linear non inverseur (essai)","mode":"USB","uplink_low":145935000,"uplink_high":145995000,"downlink_low":435610000,"downlink_high":435670000,"alive":true,"invert":false,"type":"Transponder"}]""")
        val iss = Catalogue.lisTle(File(dossier, "amsat-tle.txt").readText()).first()
        val passage = PassPredictor().upcomingPasses(iss, Observer(48.77, 2.46), iss.epochMs!!, 48, 10.0).first()
        val heure = (passage.aosEpochMs + passage.losEpochMs) / 2
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee, horloge = { heure })
        st.settings.manualLocator = "JN18FS"
        st.demarre()
        assertTrue(st.suis(25544))
        attends { st.etat.value.position != null && st.etat.value.emetteurs.isNotEmpty() }
        st.connecteCat("SIM", 0, 0)
        attends { st.pilotageDoppler() && st.posteSimule?.satMode == true }
        val sim = st.posteSimule!!
        attends { sim.subMode == 0x01 && sim.mainMode == 0x01 }
        st.cwActiveParLOperateur()
        attends { sim.subMode == 0x03 && sim.mainMode == 0x03 }
        // « Passer la montée en CW » of the CW tab, held too.
        assertNull(kotlinx.coroutines.runBlocking { CwEmissionPc.PosteStation(st).monteeCw(true) }); assertTrue(st.monteeCwTenue())
        val n0 = st.avisPoste?.n ?: 0L
        st.cwArreteParLOperateur()
        val b = avis(st, n0, "CW arrêtée")
        assertEquals("CW arrêtée — retour en USB", b.titre)
        assertFalse(b.alerte)
        assertFalse("the hold given back", st.monteeCwTenue())
        assertEquals(0x01, sim.mainMode); assertEquals(0x01, sim.subMode)
        Thread.sleep(2_500); assertEquals(0x01, sim.mainMode); assertEquals(0x01, sim.subMode)
        assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun sans_prereglage_seul_le_mode_change_et_c_est_dit() {
        val (st, sim) = station(prereglage = false)
        val avant = st.emetteurChoisi()?.description
        st.donneesFt8 = { true }
        st.ft8ChoisiParLOperateur("FT4")
        val a = avis(st, 0L, "FT4 sur ISS")
        assertTrue(a.texte, a.texte.startsWith("pas de préréglage FT4 pour ISS (Réglages › Satellites › Fréquences FT4/FT8) : fréquence inchangée · descente "))
        assertEquals(avant, st.emetteurChoisi()?.description)
        assertEquals(0x01, sim.mainMode); assertEquals(0x00, sim.subMode)
    }

    @Test fun ne_pilote_pas_rien_n_est_ecrit_et_la_fenetre_avertit() {
        val (st, sim) = station()
        val avant = st.emetteurChoisi()?.description
        // « Maintien »: the operator holds the rig.
        st.maintien(true)
        Thread.sleep(300)
        val hzAvant = sim.mainHz
        st.ft8ChoisiParLOperateur("FT4")
        val a = avis(st, 0L, "FT4 sur ISS")
        assertTrue(a.alerte)
        assertTrue(a.texte, a.texte.contains("« Maintien »") && a.texte.contains("fréquence FT4 et mode du poste non changés"))
        assertEquals("the preset is not chosen", avant, st.emetteurChoisi()?.description)
        Thread.sleep(1_500)
        assertEquals(hzAvant, sim.mainHz); assertFalse(sim.mainData)
        st.maintien(false)

        // Keyed (anyone's PTT): the same, nothing written while it transmits.
        st.posteEmet = { true }
        val n1 = st.avisPoste!!.n
        st.cwActiveParLOperateur()
        val b = avis(st, n1, "CW sur ISS")
        assertTrue(b.texte, b.alerte)
        Thread.sleep(1_500)
        assertEquals(0x01, sim.mainMode); assertEquals(0x00, sim.subMode)
        assertTrue(sim.modesPendantEmission.isEmpty())
    }

    @Test fun la_duree_de_la_fenetre_est_un_reglage_borne() {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        assertEquals(2, st.dureeAvisPosteS)
        st.dureeAvisPosteS = 0; assertEquals(0, st.dureeAvisPosteS)
        st.dureeAvisPosteS = 45; assertEquals(10, st.dureeAvisPosteS)
        st.dureeAvisPosteS = 3
        st.annonce("FT4 sur RS-44", "descente 435,6110 MHz USB-D")
        val o = JsonPc.etat(st).getJSONObject("avisPoste")
        assertEquals(3, o.getInt("duree")); assertEquals(3_000L, o.getLong("ms")); assertEquals("FT4 sur RS-44", o.getString("titre"))
        st.annonce("FT4 sur RS-44", "« Maintien »", alerte = true)
        assertEquals(6_000L, JsonPc.etat(st).getJSONObject("avisPoste").getLong("ms"))
    }
}
