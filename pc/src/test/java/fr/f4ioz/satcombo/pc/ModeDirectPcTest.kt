/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.Trame
import fr.f4ioz.satcombo.data.LogStore
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.station.GardeBandeTx
import fr.f4ioz.satcombo.station.ModeDirect
import fr.f4ioz.satcombo.station.ModuleTrafic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.Socket

/**
 * « Direct (sans satellite) » on the simulated IC-9700, the PC station following a satellite with a linear transponder: the
 * state (the loop on hold, no satellite told to it, the dial read), no pass takes the rig back (it is only said), one module
 * at a time with the rig's mode following it, the guards (never across a transmission, the guard before a satellite
 * transmission expects nothing and expects again once the mode is left), the log and the APRS of the ground. The simulated
 * rig only: no port, no card, nothing keyed but the simulator's own PTT.
 */
class ModeDirectPcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-direct-" + System.nanoTime()).apply {
        File(this, "emetteurs").mkdirs()
        File(this, "amsat-tle.txt").writeText(PartagePcTest.TLE)
        File(this, "emetteurs/25544.json").writeText("""[
          {"description":"Lineaire V/U inverseur","mode":"USB","uplink_low":145935000,"uplink_high":145995000,"downlink_low":435610000,"downlink_high":435670000,"alive":true,"invert":true,"type":"Transponder"}]""")
    }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var serveur: ServeurPc? = null
    @After fun fin() { serveur?.arrete(); portee.cancel(); dossier.deleteRecursively() }

    @Volatile private var t = Catalogue.lisTle(PartagePcTest.TLE).first().epochMs!!

    private fun attends(ms: Long = 20_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(20) }
    }

    /** The station driving the simulated rig for the satellite followed (« sous l'horizon » too): satellite mode, SUB on the uplink. */
    private fun station(): StationPc {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee, horloge = { t })
        st.settings.manualLocator = "JN18FS"; st.demarre()
        st.catSousHorizon = true
        attends { st.suis(25544) }
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        attends(30_000) { st.etat.value.position != null && st.etat.value.emetteurs.isNotEmpty() }
        attends { st.pilotageDoppler() && st.posteSimule!!.satMode && st.attenduTx() != null }
        return st
    }

    private fun requete(s: ServeurPc, m: String, chemin: String): JSONObject {
        Socket("127.0.0.1", s.portReel).use { c ->
            c.soTimeout = 10_000
            val h = StringBuilder("$m $chemin HTTP/1.1\r\nHost: 127.0.0.1:${s.portReel}\r\nConnection: close\r\n")
            if (m == "POST") h.append("Content-Length: 0\r\n")
            c.getOutputStream().write(h.append("\r\n").toString().toByteArray()); c.getOutputStream().flush()
            return JSONObject(c.getInputStream().readBytes().toString(Charsets.UTF_8).substringAfter("\r\n\r\n"))
        }
    }

    @Test fun le_mode_direct_met_le_pilote_en_pause_lit_le_cadran_et_se_quitte_en_rendant_la_main() {
        val st = station()
        val sim = st.posteSimule!!
        assertFalse(st.verdictBandeTx() is GardeBandeTx.Verdict.SansAttente)
        // Never across a transmission.
        st.posteEmet = { true }
        assertTrue(st.prendDirect()!!.contains("émet")); assertFalse(st.etat.value.direct)
        st.posteEmet = { false }
        assertNull(st.prendDirect())
        assertTrue(st.etat.value.direct); assertTrue("the direct mode is the station's own hold", st.etat.value.maintienDoppler)
        assertFalse(st.pilotageDoppler())
        // Satellite mode left on the rig (the dial's own gesture): MAIN, the frequency shown, would transmit.
        attends { !sim.satMode }
        attends { st.directDitRecent().contains("MAIN") }
        // The guard before a satellite transmission expects nothing: it cannot refuse a transmission on the ground.
        assertNull(st.attenduTx()); assertTrue(st.verdictBandeTx() is GardeBandeTx.Verdict.SansAttente)
        // The operator turns the dial: read, shown as the station's frequency, never written back; no uplink is invented.
        sim.tourneMolette(144_050_000L)
        attends { st.stationCat.etat.value.descenteHz == 144_050_000L }
        Thread.sleep(800)
        assertEquals(144_050_000L, sim.mainHz); assertFalse(sim.satMode)
        assertEquals(144_050_000L, st.stationCat.etat.value.descenteHz)
        assertFalse("nothing drives", st.stationCat.etat.value.rxPilote)
        assertTrue(sim.commandesPtt.isEmpty())
        // Left by the hold's own button: the hand goes back to the pilot, which sets the rig up again, and the guard expects again.
        st.maintien(false)
        assertFalse(st.etat.value.direct); assertFalse(st.etat.value.maintienDoppler)
        attends { st.pilotageDoppler() && sim.satMode && sim.mainHz in 435_000_000L..436_000_000L && sim.subHz in 145_000_000L..146_000_000L }
        attends { st.attenduTx() != null && st.verdictBandeTx() is GardeBandeTx.Verdict.Conforme }
        assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun aucun_passage_ne_reprend_le_poste_en_mode_direct_il_est_seulement_annonce() {
        val st = station()
        val sim = st.posteSimule!!
        attends(30_000) { st.etat.value.passage != null }
        val pass = st.etat.value.passage!!
        val s = ServeurPc(st, 0).also { it.demarre(); serveur = it }
        // The dial's own hand first (the one a pass takes back), then the direct mode over it.
        assertTrue(requete(s, "POST", "/api/poste/cadran?a=main&on=1").getBoolean("ok"))
        var d = requete(s, "POST", "/api/direct?on=1")
        assertTrue(d.toString(), d.getBoolean("ok") && d.getBoolean("direct"))
        attends { !sim.satMode }
        sim.tourneMolette(144_050_000L)
        attends { requete(s, "GET", "/api/direct").optLong("hz") == 144_050_000L }
        var c = requete(s, "GET", "/api/poste/cadran")
        assertEquals("main", c.getString("tenue")); assertTrue(c.getBoolean("direct")); assertFalse(c.getBoolean("mainAuto"))
        assertTrue(c.getString("phrase"), c.getString("phrase").contains("Mode direct") && c.getString("phrase").contains("ISS"))
        d = requete(s, "GET", "/api/direct")
        assertFalse("far from the pass: the time only", d.getJSONObject("avis").getBoolean("urgent"))
        assertEquals(listOf("CW 2 m", "CW 70 cm"), d.getJSONObject("raccourcis").getJSONArray("cw").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("nom") } })
        // The followed pass is about to begin: said, asked, and nothing is taken back.
        t = pass.aosEpochMs - 2 * 60_000L
        attends { st.etat.value.maintenant == t }
        Thread.sleep(1_500)
        c = requete(s, "GET", "/api/poste/cadran")
        assertTrue(st.etat.value.direct && st.etat.value.maintienDoppler); assertEquals("main", c.getString("tenue"))
        d = requete(s, "GET", "/api/direct")
        assertTrue(d.getJSONObject("avis").getBoolean("urgent"))
        assertEquals("ISS se lève dans 2 min : quitter le mode direct ?", d.getJSONObject("avis").getString("texte"))
        // The pass under way: still the operator's rig, where he left it.
        t = pass.aosEpochMs + 60_000L
        attends { st.etat.value.maintenant == t }
        Thread.sleep(1_500)
        d = requete(s, "GET", "/api/direct")
        assertTrue(d.getBoolean("direct")); assertTrue(d.getJSONObject("avis").getBoolean("enCours"))
        assertFalse(st.pilotageDoppler()); assertFalse(sim.satMode); assertEquals(144_050_000L, sim.mainHz)
        // A shortcut is the dial's own route: one click sets the frequency and the mode.
        val r = requete(s, "POST", "/api/poste/cadran?a=regle&hz=432050000&mode=CW")
        assertTrue(r.toString(), r.getBoolean("ok")); assertEquals(432_050_000L, sim.mainHz); assertEquals(0x03, sim.mainMode)
        // Left: the pilot takes the rig for the pass under way.
        d = requete(s, "POST", "/api/direct?on=0")
        assertFalse(d.getBoolean("direct"))
        attends { st.pilotageDoppler() && sim.satMode && sim.mainHz in 435_000_000L..436_000_000L }
        assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun un_module_a_la_fois_et_le_mode_du_poste_suit_le_module_en_mode_direct() = runBlocking {
        val st = station()
        val sim = st.posteSimule!!
        assertNull(st.prendDirect())
        attends { !sim.satMode }
        sim.tourneMolette(144_050_000L)
        val sub = sim.subMode
        // The CW module: the rig (in USB) goes to CW, by the dial's path; said on the CW tab.
        assertEquals(ModeDirect.Bascule.Ecrit("CW"), st.directRegleLeMode(ModuleTrafic.Decodeur.CW))
        assertEquals(0x03, sim.mainMode); assertEquals(ModuleTrafic.Decodeur.CW, st.moduleTrafic)
        assertEquals("poste passé en CW pour la CW (mode direct)" to true, st.avisModeCwPage(true))
        assertEquals(ModeDirect.Bascule.Rien, st.directRegleLeMode(ModuleTrafic.Decodeur.CW))
        // FT4/FT8 activated: the CW decoder was stopped for it, the rig goes to the data mode; the last gesture wins.
        assertEquals(ModeDirect.Bascule.Ecrit("USB-D"), st.directRegleLeMode(ModuleTrafic.Decodeur.FT, listOf(ModuleTrafic.Decodeur.CW)))
        assertEquals(0x01, sim.mainMode); assertTrue(sim.mainData); assertEquals(ModuleTrafic.Decodeur.FT, st.moduleTrafic)
        assertEquals("décodeur CW arrêté : poste passé en USB-D pour le FT4/FT8 (mode direct)" to true, st.avisModeFtPage(true))
        assertNull("the CW tab has nothing of its own to say", st.avisModeCwPage(false))
        // The APRS of the ground: FM.
        assertEquals(ModeDirect.Bascule.Ecrit("FM"), st.directRegleLeMode(ModuleTrafic.Decodeur.APRS))
        assertEquals(0x05, sim.mainMode); assertTrue(st.avisModeAprsPage(true)!!.second)
        // Never a mode while the rig is keyed: said, nothing written.
        st.posteEmet = { true }
        assertEquals(ModeDirect.Bascule.Rien, st.directRegleLeMode(ModuleTrafic.Decodeur.CW))
        assertEquals(0x05, sim.mainMode); assertFalse(st.avisModeCwPage(true)!!.second)
        st.posteEmet = { false }
        // The page's own gesture (the CW decoder switched on) takes the same way.
        assertNull(st.cwActiveParLOperateur())
        attends { sim.mainMode == 0x03 }
        st.ft8ChoisiParLOperateur("FT4", listOf(ModuleTrafic.Decodeur.CW))
        attends { sim.mainMode == 0x01 && sim.mainData }
        // Only the receiver shown was touched, never a frequency, never the PTT.
        assertEquals(sub, sim.subMode); assertEquals(144_050_000L, sim.mainHz); assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun arreter_ft_puis_cw_en_mode_direct_n_ecrit_ni_frequence_ni_mode_de_transpondeur() = runBlocking {
        val st = station()
        val sim = st.posteSimule!!
        assertNull(st.prendDirect())
        attends { !sim.satMode }
        sim.tourneMolette(144_174_000L)
        // FT4/FT8 on the ground (no preset of a satellite followed, no transponder armed), then stopped: the rig stays as it is.
        st.directRegleLeMode(ModuleTrafic.Decodeur.CW)
        assertEquals(ModeDirect.Bascule.Ecrit("USB-D"), st.directRegleLeMode(ModuleTrafic.Decodeur.FT))
        val emetteur = st.etat.value.emetteur; val armements = st.stationCat.armements
        st.ft8ArreteParLOperateur("FT4")
        assertNull(st.moduleTrafic)
        Thread.sleep(2_500)
        assertEquals(144_174_000L, sim.mainHz); assertEquals(0x01, sim.mainMode); assertTrue("the data mode is not taken off", sim.mainData)
        // CW on the ground, then stopped: no « retour en USB / LSB » of a transponder, the rig stays in CW where the operator is.
        assertEquals(ModeDirect.Bascule.Ecrit("CW"), st.directRegleLeMode(ModuleTrafic.Decodeur.CW))
        val (subHz, subMode) = sim.subHz to sim.subMode
        st.cwArreteParLOperateur()
        assertNull(st.moduleTrafic)
        Thread.sleep(2_500)
        assertEquals(144_174_000L, sim.mainHz); assertEquals(0x03, sim.mainMode)
        assertEquals(subHz, sim.subHz); assertEquals(subMode, sim.subMode); assertFalse(sim.satMode)
        assertEquals("the transmitter followed is not changed", emetteur, st.etat.value.emetteur)
        assertEquals("nothing armed", armements, st.stationCat.armements)
        assertTrue(st.etat.value.direct && st.etat.value.maintienDoppler); assertTrue(sim.commandesPtt.isEmpty())
        // The mode's change in direct mode is said on the page's short notice too.
        assertTrue(st.avisPoste!!.titre, st.avisPoste!!.titre.startsWith("Mode direct"))
    }

    @Test fun le_contact_du_mode_direct_est_note_terrestre_sur_la_frequence_et_le_mode_du_poste() = runBlocking {
        val st = station()
        val sim = st.posteSimule!!
        val carnet = CarnetPc(st, LogStore(File(dossier, "qso_log.json")))
        // On the satellite, as always.
        assertEquals("ISS", carnet.ajoute("F1AAA", "JN18", "599", "599")!!.satName)
        assertNull(st.prendDirect())
        attends { !sim.satMode }
        sim.tourneMolette(144_050_000L)
        st.directRegleLeMode(ModuleTrafic.Decodeur.CW)
        attends { st.stationCat.etat.value.descenteHz == 144_050_000L && st.modePoste() == "CW" }
        val c = carnet.ajoute("F1BBB", "JN03", "579", "599", "CW 20 WPM")!!
        assertEquals("", c.satName); assertEquals(0, c.catnum); assertEquals("CW", c.mode)
        assertEquals(144.05, c.downlinkMhz, 1e-9); assertEquals(144.05, c.uplinkMhz, 1e-9)
        // FT4 on the ground: the liaison is terrestrial whatever is followed, the contact has no satellite.
        assertNull(carnet.ajouteNumerique("F1CCC", "JN05", "-10", "-12", "", "FT4", false, st.stationCat.etat.value.descenteHz))
        assertEquals("", carnet.contacts().first { it.callsign == "F1CCC" }.satName)
        // Out of the direct mode: the satellite again.
        st.quitteDirect()
        assertEquals("ISS", carnet.ajoute("F1DDD", "JN18", "599", "599")!!.satName)
    }

    private class Fausse : EmissionPostePc.Sortie {
        override val nom = "fausse"
        override fun pousse(pcm: ShortArray, n: Int, taux: Int): String? = null
        override fun ferme() {}
    }

    @Test fun l_aprs_du_sol_part_d_un_clic_en_mode_direct_seulement_et_jamais_par_un_satellite() {
        val st = station()
        val sim = st.posteSimule!!
        var h = 10_000_000L
        val emis = ArrayList<Trame>()
        val p = EmissionPostePc(st, { null }, { h }, { _, _ -> Fausse() })
        val f = TraficLeoPc(st.stockage, p, dossier, { TraficLeoPc.situation(st) }, { "F4IOZ" }, { "JN18FS" },
            positionAprs = { choix -> if (choix == "exacte" || choix == "floue") 48.8 to 2.3 else null }, aprsEmis = { tr, _ -> emis += tr },
            horloge = { h }, simule = { false }, module = { true })
        p.gardeTrafic = { f.garde() }
        var poste: Pair<Long?, String?> = 144_800_000L to "FM"
        f.direct = { st.etat.value.direct }; f.posteDirect = { poste }
        fun joue() { var n = 0; while (f.emet && n++ < 10_000) { h += 20; f.vie(); f.tic() }; check(!f.emet) }
        f.vie()
        // Out of the direct mode: no frame on the ground.
        assertTrue(f.envoieAprsDirect("statut", "", "essai")!!.contains("mode direct"))
        assertEquals(25544, TraficLeoPc.situation(st).catnum)
        assertNull(st.prendDirect())
        attends { !sim.satMode }
        // No satellite is worked: none of its guards, and nothing through it — by a click or by an automatism.
        assertNull(TraficLeoPc.situation(st).catnum); assertNull(f.garde())
        assertTrue(f.envoieAprs("statut", "", "essai")!!.contains("mode direct"))
        // The rig must be in FM, and never on the satellites' frequency.
        poste = 144_800_000L to "USB"
        assertTrue(f.envoieAprsDirect("statut", "", "essai")!!.contains("FM"))
        poste = 145_825_000L to "FM"
        assertTrue(f.envoieAprsDirect("statut", "", "essai")!!.contains("satellites"))
        poste = null to "FM"
        assertTrue(f.envoieAprsDirect("statut", "", "essai")!!.contains("inconnue"))
        assertTrue(sim.commandesPtt.isEmpty())
        // One click, one frame, by the path of the ground; keyed once and released.
        poste = 144_800_000L to "FM"
        assertNull(f.refusAprsDirect())
        assertNull(f.envoieAprsDirect("position", "", "", "floue"))
        assertTrue(sim.transmitting)
        joue()
        assertFalse(sim.transmitting); assertEquals(listOf(true, false), sim.commandesPtt.toList())
        assertEquals(1, emis.size); assertEquals(listOf("WIDE1-1", "WIDE2-1"), emis[0].relais.map { it.toString().removeSuffix("*") })
        // The pace of the shared frequency, and no beacon: nothing more leaves by itself.
        assertTrue(f.envoieAprsDirect("statut", "", "essai")!!.contains("une trame toutes les"))
        repeat(300) { h += 1_000; f.vie(); f.tic() }
        assertEquals(2, sim.commandesPtt.size); assertEquals(1, emis.size)
        // The path: a satellite's alias is refused, an empty one is direct reach.
        assertNotNull(f.regleCheminDirect("ARISS")); assertEquals(ModeDirect.CHEMIN_DEFAUT, f.cheminDirect)
        assertNull(f.regleCheminDirect("")); assertEquals("", f.cheminDirect)
        assertNull(f.envoieAprsDirect("message", "F1ABC", "bonjour"))
        joue()
        assertEquals(2, emis.size); assertTrue(emis[1].relais.isEmpty())
        // The rig's own guards still hold: keyed elsewhere, nothing more.
        st.quitteDirect()
        assertTrue(f.envoieAprsDirect("statut", "", "essai")!!.contains("mode direct"))
        assertEquals(4, sim.commandesPtt.size)
    }
}
