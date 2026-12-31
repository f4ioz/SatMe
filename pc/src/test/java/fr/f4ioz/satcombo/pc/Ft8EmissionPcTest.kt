/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.station.Ft8Entendu
import fr.f4ioz.satcombo.station.Ft8EmissionCoeur
import fr.f4ioz.satcombo.domain.Ft8Onde
import fr.f4ioz.satcombo.domain.LocatorPartenaire
import fr.f4ioz.satcombo.domain.Ft8Qso
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * FT8/FT4 transmit through the simulated IC-9700: the PTT on, the whole
 * message's audio to a fake way to the rig while keyed, the PTT off after;
 * nothing keyed when refused (the demonstration, the clock, the watchdog,
 * a halt), and no contact started by itself. No port, no card opened.
 */
class Ft8EmissionPcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-ft8tx-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively(); ModeDemo.desactive() }

    private fun attends(ms: Long = 5_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(20) }
    }

    /** A fake way to the rig: the samples counted, and whether the rig was keyed for each block. */
    private inner class Fausse : EmissionPostePc.Sortie {
        val recus = AtomicLong(); @Volatile var horsPtt = 0
        lateinit var st: StationPc
        override val nom = "fausse"
        override fun pousse(pcm: ShortArray, n: Int, taux: Int): String? {
            recus.addAndGet(n.toLong()); if (!st.posteSimule!!.transmitting) horsPtt++
            assertEquals(48_000, taux); return null
        }
        override fun ferme() {}
    }

    /** An even FT8 slot's start. */
    private var t = 1_700_000_010_000L
    private val fausse = Fausse()

    private fun station(): StationPc {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        st.settings.manualLocator = "JN18FS"
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        fausse.st = st
        return st
    }

    private class Banc(val st: StationPc, val ft8: Ft8Pc, val tx: Ft8EmissionPc)

    private val notes = ArrayList<Triple<String, String, String>>()
    /** The locator and its origin handed to the log with each contact. */
    private val locs = ArrayList<Pair<String, String?>>()

    private fun banc(simule: () -> Boolean = { false }, donnees: Boolean = false, deroule: Boolean = false, liaison: () -> Ft8EmissionCoeur.Liaison = { Ft8EmissionCoeur.Liaison() }): Banc {
        val st = station()
        val ft8 = Ft8Pc { t }
        ft8.demarre("FT8")
        val poste = EmissionPostePc(st, { null }, { t }, { _, _ -> fausse })
        val md = if (!donnees) null else object : Ft8EmissionCoeur.ModeDonnees {
            override fun possible() = st.donneesPossibles()
            override fun pret() = st.donneesPretes()
            override fun modePoste() = st.modePoste()
        }
        val tx = Ft8EmissionPc(StockageMemoire(), ft8, poste, { "F4IOZ" }, { "JN18FS" }, liaison = liaison, horloge = { t }, simule = simule, modeDonnees = md,
            noteur = { f, mode, _, o -> notes += Triple(f.indicatif, mode, f.rapportRecu); locs += f.carre to o; null })
        // The tests of one click, one message start with the box unticked (it is ticked by default: see the « deroule » tests).
        if (!deroule) tx.metAuto(false, true)
        if (donnees) { st.donneesFt8 = { tx.veutDonnees }; st.posteEmet = { poste.poste.etat.emet || tx.emet } }
        return Banc(st, ft8, tx)
    }

    @Test fun usb_d_avant_la_cle_et_remis_apres() {
        val b = banc(donnees = true)
        val sim = b.st.posteSimule!!
        assertTrue(b.st.donneesPossibles())
        assertFalse(sim.mainData)
        assertNull(b.tx.appelleCq())
        assertTrue(b.tx.veutDonnees)
        // Switched by the CAT loop, between two Doppler rounds; not keyed before.
        attends { b.st.basculeDonnees.actif }
        assertTrue(sim.mainData)
        assertTrue(b.st.donneesPretes())
        avance(b, 5_000)
        assertTrue(b.tx.json().getBoolean("donneesActif"))
        avance(b, 9_500)
        assertEquals(listOf(true, false), sim.commandesPtt)
        assertTrue("no mode written while keyed", sim.modesPendantEmission.isEmpty())
        // One message sent, disarmed: the flag as it was.
        assertFalse(b.tx.arme)
        assertFalse(b.tx.veutDonnees)
        attends { !b.st.basculeDonnees.actif }
        assertFalse(sim.mainData)
        attends { b.tx.json().optString("modePoste") == "USB" }
    }

    @Test fun phonie_relache_le_mode_donnees_et_le_ptt_a_la_main_previent() {
        val b = banc(donnees = true)
        val sim = b.st.posteSimule!!
        b.ft8.arrete(); b.ft8.demarre("FT4")
        assertTrue(b.tx.veutDonnees)
        attends { b.st.basculeDonnees.actif }
        assertTrue(sim.mainData)
        assertEquals("", b.tx.json().getString("alertePhonie"))
        // The operator keys the rig by hand while the data mode is held: the page is told.
        b.tx.pttManuel = { true }
        assertEquals("ptt", b.tx.json().getString("alertePhonie"))
        // « Phonie »: the flag is put back, nothing is sent, the alert is gone.
        b.tx.passeEnPhonie(true)
        assertFalse(b.tx.veutDonnees)
        attends { !b.st.basculeDonnees.actif }
        assertFalse(sim.mainData)
        assertTrue(b.tx.json().getBoolean("phonie")); assertEquals("", b.tx.json().getString("alertePhonie"))
        // Back to FT4 on request, and the phonie is forgotten when listening stops.
        b.tx.passeEnPhonie(false)
        assertTrue(b.tx.veutDonnees)
        b.tx.passeEnPhonie(true); b.ft8.arrete(); b.tx.json()
        assertFalse(b.tx.phonie)
    }

    @Test fun ft4_a_l_ecoute_met_le_poste_en_mode_donnees_sans_emettre() {
        val b = banc(donnees = true)
        val sim = b.st.posteSimule!!
        // FT8 listened to, not armed: the flag untouched.
        assertFalse(b.tx.veutDonnees)
        b.ft8.arrete(); b.ft8.demarre("FT4")
        assertFalse(b.tx.arme)
        assertTrue(b.tx.veutDonnees)
        attends { b.st.basculeDonnees.actif }
        assertTrue(sim.mainData)
        assertTrue("nothing keyed", sim.commandesPtt.isEmpty())
        // Listening stopped: the flags as they were.
        b.ft8.arrete()
        assertFalse(b.tx.veutDonnees)
        attends { !b.st.basculeDonnees.actif }
        assertFalse(sim.mainData)
    }

    @Test fun mode_donnees_decoche_rien_n_est_commute() {
        val b = banc(donnees = true)
        b.tx.reglage(mapOf("donnees" to "0"))
        assertNull(b.tx.appelleCq())
        assertFalse(b.tx.veutDonnees)
        avance(b, 14_500)
        assertEquals(listOf(true, false), b.st.posteSimule!!.commandesPtt)
        assertFalse(b.st.posteSimule!!.mainData)
        assertFalse(b.st.basculeDonnees.actif)
        assertFalse(b.tx.json().getBoolean("donnees"))
    }

    /** Runs the loop from now to [jusqua] ms later, 20 ms a step, the page saying it is there. */
    /** Until three seconds before our own slot: armed in good time, as an operator's click is, the sound starts at the nominal instant. */
    private fun avantMonCreneau(b: Banc) {
        while (true) {
            val prochain = Ft8Qso.tranche(t + 2_900, false)
            if (Ft8Qso.estPaire(prochain) == b.tx.qso.pair && (t + 2_900) % 15_000 < 40) return
            t += 20; b.tx.vie(); b.tx.tic(t)
        }
    }

    private fun avance(b: Banc, jusqua: Long) {
        val fin = t + jusqua
        while (t < fin) { t += 20; b.tx.vie(); b.tx.tic(t) }
    }

    @Test fun rien_ne_part_sans_geste_de_l_operateur() {
        val b = banc()
        // A station calling me: shown, never answered by itself.
        b.ft8.injecte(listOf(Ft8Entendu(t - 15_000, "F4IOZ G4ABC IO91", "G4ABC", "F4IOZ", "IO91", 1200, -5, 0.5, "FT8")))
        avance(b, 31_000)
        assertFalse(b.tx.arme)
        assertTrue(b.st.posteSimule!!.commandesPtt.isEmpty())
        assertEquals(0L, fausse.recus.get())
    }

    @Test fun un_cq_cle_envoie_le_message_entier_puis_relache() {
        val b = banc()
        assertNull(b.tx.appelleCq())
        assertTrue(b.tx.arme)
        avance(b, 14_500)
        assertEquals(listOf(true, false), b.st.posteSimule!!.commandesPtt)
        assertFalse(b.st.posteSimule!!.transmitting)
        // The whole transmission at 48 kHz, every block while keyed.
        val attendu = (Ft8Onde.dureeS(false) * 48_000).toLong()
        assertEquals(attendu, fausse.recus.get())
        assertEquals(0, fausse.horsPtt)
        assertEquals(1, b.tx.envois)
        assertEquals("CQ F4IOZ JN18", b.tx.dernier!!.first)
        // One click, one message: disarmed, the next even slot does not call again.
        assertFalse(b.tx.arme)
        avance(b, 60_000)
        assertEquals(listOf(true, false), b.st.posteSimule!!.commandesPtt)
        assertEquals(1, b.tx.envois)
    }

    @Test fun l_arret_coupe_le_ptt_au_milieu_du_message() {
        val b = banc()
        b.tx.appelleCq()
        avance(b, 5_000)
        assertTrue(b.st.posteSimule!!.transmitting)
        b.tx.arrete()
        assertFalse(b.st.posteSimule!!.transmitting)
        assertEquals(listOf(true, false), b.st.posteSimule!!.commandesPtt)
        val avant = fausse.recus.get()
        avance(b, 20_000)
        assertEquals(avant, fausse.recus.get())
        assertEquals(listOf(true, false), b.st.posteSimule!!.commandesPtt)
    }

    @Test fun la_demonstration_ne_cle_jamais() {
        ModeDemo.active()
        val b = banc(simule = { ModeDemo.actif })
        assertNull(b.tx.appelleCq())
        avance(b, 14_500)
        assertEquals(1, b.tx.envois)              // simulated
        assertTrue(b.st.posteSimule!!.commandesPtt.isEmpty())
        assertEquals(0L, fausse.recus.get())
        assertTrue(b.tx.json().getBoolean("simule"))
    }

    @Test fun une_horloge_decalee_refuse_l_emission() {
        val b = banc()
        // Every station 1.6 s late: our clock is 1.1 s ahead (FT8 allows 1 s).
        b.ft8.injecte((1..6).map { Ft8Entendu(t - it * 15_000L, "CQ G${it}ABC IO91", "G${it}ABC", null, "IO91", 600 + it * 100, -5, 1.6, "FT8") })
        val r = b.tx.appelleCq()
        assertNotNull(r)
        assertTrue(r!!, r.contains("horloge"))
        avance(b, 15_000)
        assertTrue(b.st.posteSimule!!.commandesPtt.isEmpty())
    }

    @Test fun un_cq_n_est_jamais_repete_ni_la_sequence_enchainee() {
        val b = banc()
        b.tx.appelleCq()
        // Two minutes: one CQ, then silence (no repeated CQ, no watchdog needed).
        avance(b, 120_000)
        assertFalse(b.tx.arme)
        assertEquals(listOf(true, false), b.st.posteSimule!!.commandesPtt)
        assertTrue(b.tx.raison, b.tx.raison.contains("envoyé"))
        // A station answering my CQ moves the proposal, but nothing is sent by it.
        b.ft8.injecte(listOf(Ft8Entendu(t - t % 15_000 + 15_000, "F4IOZ G4ABC IO91", "G4ABC", "F4IOZ", "IO91", 1200, -5, 0.5, "FT8")))
        avance(b, 60_000)
        assertFalse(b.tx.arme)
        assertEquals(listOf(true, false), b.st.posteSimule!!.commandesPtt)
        assertEquals(1, b.tx.envois)
        // The reply is prepared (Tx2) and goes only on a new click.
        assertEquals(2, b.tx.qso.prochain)
        assertNull(b.tx.active(true))
        avance(b, 30_000)
        assertEquals(2, b.tx.envois)
        assertFalse(b.tx.arme)
        assertEquals(listOf(true, false, true, false), b.st.posteSimule!!.commandesPtt)
    }

    @Test fun le_deroulement_est_coche_par_defaut_avec_des_defauts_qui_font_marcher_le_mode_simple() {
        val b = banc(deroule = true)
        val a = b.tx.json().getJSONObject("auto")
        assertTrue(a.getBoolean("marche")); assertTrue(a.getBoolean("reponse")); assertTrue(a.getBoolean("enchaine")); assertFalse(a.getBoolean("cqRepete"))
        assertEquals(3, a.getInt("reessais")); assertFalse(a.getBoolean("pause"))
        assertEquals("", a.getString("guet"))
        // The old stored settings (a sequence, a watchdog) are ignored, not read.
        val st = StockageMemoire().also { it.edit().putBoolean("pc_ft8_tx_auto", true).putInt("pc_ft8_tx_chien", 10).apply() }
        val tx = Ft8EmissionPc(st, b.ft8, null, { "F4IOZ" }, { "JN18FS" }, horloge = { t }, simule = { true })
        assertFalse(tx.arme)
        assertTrue(tx.autoMarche)
        assertTrue(tx.autoReponse); assertTrue(tx.autoEnchaine)
    }

    @Test fun la_case_se_coche_sans_autre_etape_et_aucun_verrou_ne_subsiste() {
        val b = banc(deroule = true)
        // Ticked by default; no « unlock at start-up » option, no watch any more in what the page reads.
        val a = b.tx.json().getJSONObject("auto")
        assertTrue(a.getBoolean("marche"))
        for (cle in listOf("deverrouille", "deverrouilleDemarrage", "veille", "veilleReste")) assertFalse(cle, a.has(cle))
        // Unticked then ticked: that is all (no confirmation, no gesture beforehand), nothing armed or sent by it.
        assertNull(b.tx.metAuto(false, true)); assertFalse(b.tx.autoMarche); assertFalse(b.tx.autoActif)
        assertNull(b.tx.metAuto(true, true))
        assertTrue(b.tx.autoMarche); assertFalse(b.tx.arme)
        // Without a callsign the box refuses (nothing could be sent anyway).
        val sans = Ft8EmissionPc(StockageMemoire(), b.ft8, null, { "" }, { "JN18FS" }, horloge = { t }, simule = { true })
        assertNotNull(sans.metAuto(true, true))
        assertNull(b.tx.metAuto(false, true)); assertFalse(b.tx.autoMarche)
    }

    @Test fun le_calage_fait_partir_le_son_plus_tot_et_se_regle_depuis_cette_page_seulement() {
        val b = banc()
        // Without correction the sound starts at the nominal 0.5 s.
        avantMonCreneau(b); assertNull(b.tx.appelleCq()); avance(b, 18_000)
        assertEquals(500L, b.tx.dernierDepartMs)
        // From another machine: refused.
        assertNotNull(b.tx.poseCalageTx(-250, false)); assertEquals(0L, b.tx.calageTxMs)
        assertNull(b.tx.poseCalageTx(-250, true)); assertEquals(-250L, b.tx.calageTxMs)
        avantMonCreneau(b); assertNull(b.tx.appelleCq()); avance(b, 18_000)
        assertEquals(250L, b.tx.dernierDepartMs)
        // Bounded: the key stays in our own slot.
        b.tx.poseCalageTx(-9_999, true); assertEquals(-350L, b.tx.calageTxMs)
        b.tx.poseCalageTx(9_999, true); assertEquals(800L, b.tx.calageTxMs)
        assertEquals(0L, run { b.tx.poseCalageTx(0, true); b.tx.calageTxMs })
    }

    @Test fun mon_propre_signal_entendu_en_retour_regle_le_calage_des_la_premiere_mesure() {
        val b = banc()
        assertTrue(b.tx.calageAuto)
        assertFalse(b.tx.json().getJSONObject("calageTx").getBoolean("mesure"))
        avantMonCreneau(b); assertNull(b.tx.appelleCq()); avance(b, 18_000)
        val (texte, tranche, hz) = b.tx.dernier!!
        // Heard again in the downlink: ours at 0.85 s, the others of the slot at 0.5 s; and another operator's message with our callsign, not ours.
        b.ft8.injecte(listOf(
            Ft8Entendu(tranche, texte, "F4IOZ", null, null, hz, -10, 0.85, "FT8"),
            Ft8Entendu(tranche, "CQ K1ABC FN42", "K1ABC", null, "FN42", 1000, -9, 0.5, "FT8"),
            Ft8Entendu(tranche, "CQ G4ABC IO91", "G4ABC", null, "IO91", 1800, -9, 0.5, "FT8"),
            Ft8Entendu(tranche, "K1ABC F4IOZ -03", "F4IOZ", "K1ABC", null, 2200, -9, 0.1, "FT8")))
        val c = b.tx.json().getJSONObject("calageTx")
        assertTrue(c.getBoolean("mesure")); assertEquals(1, c.getInt("n"))
        assertEquals(350, c.getInt("ecartMs")); assertEquals(350, c.getInt("latenceMs")); assertEquals(-350, c.getInt("cibleMs"))
        // One measure is enough: the correction goes the whole way (350 ms is under 400), not 70 % of it, and without waiting for the dispersion.
        avance(b, 2_000)
        assertEquals(-350L, b.tx.calageTxMs)
        // It changed: the older measures no longer count, until a new one comes.
        assertFalse(b.tx.json().getJSONObject("calageTx").getBoolean("mesure"))
        // The manual button now has nothing to apply (no measure since the change).
        assertNotNull(b.tx.appliqueMesure(true))
    }

    private fun retourDe(b: Banc, decalage: Int, autres: Int = 0) {
        val (texte, tranche, hz) = b.tx.dernier!!
        b.ft8.injecte(listOf(
            Ft8Entendu(tranche, texte, "F4IOZ", null, null, hz + decalage + autres, -10, 0.5, "FT8"),
            Ft8Entendu(tranche, "CQ K1ABC FN42", "K1ABC", null, "FN42", 1000, -9, 0.5, "FT8")))
    }

    @Test fun mon_signal_revenu_dans_une_autre_colonne_regle_le_calage_de_frequence_sur_un_satellite() {
        var sat: String? = "RS-44"
        val b = banc(liaison = { Ft8EmissionCoeur.Liaison(satellite = sat, inverse = true) })
        assertTrue(b.tx.calageFreqAuto)
        val hz0 = b.tx.frequenceHz
        // A CQ: the target is the frequency chosen. The first return, 30 Hz high, corrects at once (no 3 measures, no 15 Hz dispersion guard).
        avantMonCreneau(b); assertNull(b.tx.appelleCq()); avance(b, 18_000); retourDe(b, 30)
        val c = b.tx.json().getJSONObject("calageFreq")
        assertTrue(c.getBoolean("mesure")); assertEquals(1, c.getInt("n")); assertEquals(30, c.getInt("erreurHz")); assertEquals(-30, c.getInt("cibleHz"))
        assertEquals(hz0, c.getInt("colonneHz"))
        avance(b, 2_000)
        assertEquals(-30, b.tx.calageFreqHz)                       // the whole gap (under 300 Hz)
        // The tone keyed moves, the operator's frequency never; inverting transponder: the uplink shift has the other sign.
        assertEquals(hz0, b.tx.frequenceHz)
        val j = b.tx.json().getJSONObject("calageFreq")
        assertEquals(hz0 - 30, j.getInt("tonHz")); assertEquals(30, j.getInt("montee")); assertTrue(j.getBoolean("inverse"))
        // Another satellite: back to zero.
        sat = "AO-91"; avance(b, 6_000)
        assertEquals(0, b.tx.calageFreqHz)
    }

    @Test fun la_colonne_visee_est_celle_de_la_station_repondue_et_l_ecart_se_lit_en_direct() {
        val b = banc(simule = { false }, liaison = { Ft8EmissionCoeur.Liaison(satellite = "RS-44", inverse = true) })
        // The passage of 16/11: tone 1145, my return at 1503 (chain +358), the partner GW4VXE at 500.
        b.tx.frequenceHz = 1_145
        avance(b, 100)                                             // the satellite is read at the first ticks (the offset reset then, not in the middle of a message)
        t += 15_000 - t % 15_000; avance(b, 100)
        val c0 = Ft8Entendu(t - t % 15_000 - 15_000, "CQ GW4VXE IO81", "GW4VXE", null, "IO81", 500, -9, 0.5, "FT8")
        b.ft8.injecte(listOf(c0))
        assertNull(b.tx.repond(Ft8Qso.Recu(c0.texte, c0.appelant, null, c0.locator, c0.rapportDb, c0.frequenceHz, c0.tranche, false)))
        // « Aller sur sa fréquence » off (as delivered): we stay on our own; ticked: the partner's column.
        assertFalse(b.tx.suitPartenaire); assertEquals(1_145, b.tx.colonneCibleHz())
        b.tx.suitPartenaire = true
        assertEquals(500, b.tx.colonneCibleHz())
        avance(b, 45_000)
        // Nothing known of the chain yet: the first message goes at the chosen tone.
        val (texte, tranche, _) = b.tx.dernier!!
        b.ft8.injecte(listOf(Ft8Entendu(tranche, texte, "F4IOZ", null, null, 1_503, -10, 0.5, "FT8")))
        val c = b.tx.json().getJSONObject("calageFreq")
        assertEquals(500, c.getInt("colonneHz")); assertEquals(1_503, c.getInt("retourHz")); assertEquals(1_003, c.getInt("erreurHz"))
        avance(b, 2_000)
        assertEquals(-661, b.tx.calageFreqHz)                      // 70 % of the −945 Hz the audio band allows (the 500 Hz column wants a 142 Hz tone), the first measure alone
        // That large offset is the aim (the partner sits 645 Hz below the red line), not a rig off frequency: no « calage anormal » alarm.
        assertFalse(b.tx.json().getJSONObject("calageFreq").getBoolean("anormal"))
    }

    @Test fun le_calage_de_frequence_ne_mesure_rien_hors_satellite_et_se_coupe_ou_se_remet_a_zero() {
        val b = banc()
        avantMonCreneau(b); assertNull(b.tx.appelleCq()); avance(b, 18_000); retourDe(b, 30)
        avance(b, 6_000)
        assertFalse(b.tx.json().getJSONObject("calageFreq").getBoolean("mesure"))
        assertEquals(0, b.tx.calageFreqHz)
        val s = banc(liaison = { Ft8EmissionCoeur.Liaison(satellite = "RS-44") })
        s.tx.calageFreqAuto = false
        avantMonCreneau(s); assertNull(s.tx.appelleCq()); avance(s, 18_000); retourDe(s, 30)
        avance(s, 6_000)
        assertEquals(0, s.tx.calageFreqHz)
        s.tx.calageFreqAuto = true; avance(s, 6_000)
        assertTrue(s.tx.calageFreqHz != 0)
        s.tx.remetCalageFreq(); assertEquals(0, s.tx.calageFreqHz)
    }

    @Test fun le_calage_automatique_se_coupe_et_ne_change_rien_sans_mesure() {
        val b = banc()
        b.tx.calageAuto = false
        avance(b, 20_000)
        assertEquals(0L, b.tx.calageTxMs)
        assertFalse(b.tx.json().getJSONObject("calageTx").getBoolean("auto"))
        assertNotNull(b.tx.appliqueMesure(true))
    }

    @Test fun la_page_fermee_arrete_l_emission() {
        val b = banc()
        // Armed too late for this slot: the message waits for the next one.
        t += 3_000
        b.tx.appelleCq()
        assertTrue(b.tx.arme)
        val fin = t + 20_000
        while (t < fin) { t += 20; b.tx.tic(t) }     // no vie(): the page went away
        assertFalse(b.tx.arme)
        assertTrue(b.tx.raison.contains("page"))
        assertFalse(b.st.posteSimule!!.transmitting)
    }

    @Test fun repondre_a_une_station_dans_le_creneau_oppose_et_ailleurs_qu_elle() {
        val b = banc()
        // K1ABC calls CQ at 1500 Hz in the odd slot just before.
        val e = Ft8Entendu(t - 15_000, "CQ K1ABC FN42", "K1ABC", null, "FN42", 1500, -9, 0.5, "FT8")
        b.ft8.injecte(listOf(e))
        assertNull(b.tx.repond(Ft8Qso.Recu(e.texte, e.appelant, null, e.locator, e.rapportDb, e.frequenceHz, e.tranche, false)))
        assertTrue(b.tx.qso.pair)
        // Not on its frequency: moved to a clear one.
        assertTrue(kotlin.math.abs(b.tx.frequenceHz - 1500) >= 60)
        avance(b, 14_500)
        assertEquals("K1ABC F4IOZ JN18", b.tx.dernier!!.first)
        assertFalse(b.tx.arme)
        // Its report comes in the odd slot: R + report is proposed, not sent.
        b.ft8.injecte(listOf(Ft8Entendu(t - t % 15_000 + 15_000, "F4IOZ K1ABC -11", "K1ABC", "F4IOZ", null, 1500, -9, 0.5, "FT8")))
        avance(b, 30_000)
        assertEquals("K1ABC F4IOZ JN18", b.tx.dernier!!.first)
        assertEquals(1, b.tx.envois)
        // One more click, one more message.
        assertNull(b.tx.active(true))
        avance(b, 30_000)
        assertEquals("K1ABC F4IOZ R-09", b.tx.dernier!!.first)
        assertEquals(2, b.tx.envois)
        assertFalse(b.tx.arme)
    }

    @Test fun le_pile_up_classe_ceux_qui_appellent_et_l_operateur_choisit() {
        val b = banc()
        b.tx.connu = { fr.f4ioz.satcombo.domain.Pileup.Connu(pays = setOf("France")) }
        b.ft8.injecte(listOf(
            Ft8Entendu(t - 15_000, "F4IOZ F1ABC JN18", "F1ABC", "F4IOZ", "JN18", 1500, -4, 0.5, "FT8"),
            Ft8Entendu(t - 15_000, "F4IOZ K1XYZ FN42", "K1XYZ", "F4IOZ", "FN42", 1700, -18, 0.5, "FT8"),
            Ft8Entendu(t - 15_000, "W1AW N5XX JO62", "N5XX", "W1AW", "JO62", 1900, 5, 0.5, "FT8")))
        // Only those calling me, a new country first.
        assertEquals(listOf("K1XYZ", "F1ABC"), b.tx.file(t).map { it.appel.indicatif })
        b.tx.pileCriteres = setOf(fr.f4ioz.satcombo.domain.Pileup.Critere.FORT)
        assertEquals(listOf("F1ABC", "K1XYZ"), b.tx.file(t).map { it.appel.indicatif })
        // The operator answers one: it is the partner and leaves the list; the other waits.
        val r = Ft8Qso.Recu("F4IOZ F1ABC JN18", "F1ABC", "F4IOZ", "JN18", -4, 1500, t - 15_000, false)
        assertNull(b.tx.repond(r))
        assertEquals("F1ABC", b.tx.qso.partenaire)
        assertEquals(listOf("K1XYZ"), b.tx.file(t).map { it.appel.indicatif })
        // « Passer au suivant »: the first contact dropped, the one waiting answered.
        b.tx.suivant()
        assertEquals("K1XYZ", b.tx.qso.partenaire)
        // « Abandonner »: nothing armed, nobody kept.
        b.tx.abandonne()
        assertNull(b.tx.qso.partenaire); assertFalse(b.tx.arme)
        assertEquals(fr.f4ioz.satcombo.domain.Ft8Qso.Etape.REPOS, b.tx.qso.etape)
    }

    @Test fun plusieurs_reponses_a_mon_cq_la_meilleure_selon_les_criteres_devient_le_partenaire() {
        val b = banc()
        b.tx.pileCriteres = setOf(fr.f4ioz.satcombo.domain.Pileup.Critere.FORT)
        b.tx.sequence.appelleCq(true, t)
        b.ft8.injecte(listOf(
            Ft8Entendu(t + 15_000, "F4IOZ F1ABC JN18", "F1ABC", "F4IOZ", "JN18", 1500, -14, 0.5, "FT8"),
            Ft8Entendu(t + 15_000, "F4IOZ K1XYZ FN42", "K1XYZ", "F4IOZ", "FN42", 1700, -2, 0.5, "FT8")))
        b.tx.tic(t + 31_000)
        assertEquals("K1XYZ", b.tx.qso.partenaire)
        assertTrue(b.tx.qso.dernierRetourMs > 0)
    }

    // ------------------------------------------------------------ automatic transmission (unlocked)

    private fun cqDe(c: String, loc: String, hz: Int, tranche: Long) = Ft8Entendu(tranche, "CQ $c $loc", c, null, loc, hz, -9, 0.5, "FT8")

    @Test fun case_decochee_rien_ne_se_repete_meme_options_cochees() {
        val b = banc()
        b.tx.cqRepete = true; b.tx.autoEnchaine = true; b.tx.autoReponse = true
        assertFalse(b.tx.autoMarche)
        assertNull(b.tx.appelleCq())
        avance(b, 150_000)
        assertEquals(1, b.tx.envois)
        assertFalse(b.tx.arme)
    }

    @Test fun la_case_se_coche_depuis_ce_pc_seulement() {
        val b = banc()
        assertNotNull(b.tx.metAuto(true, false))
        assertFalse(b.tx.autoMarche)
        assertNull(b.tx.metAuto(true, true))
        assertTrue(b.tx.autoMarche)
        assertNull(b.tx.metAuto(false, true))
        assertFalse(b.tx.autoMarche)
    }

    @Test fun cq_repete_au_plus_cqmax_fois_puis_s_arrete() {
        val b = banc(simule = { true })
        b.tx.cqRepete = true; b.tx.cqMax = 3
        assertNull(b.tx.metAuto(true, true))
        assertNull(b.tx.appelleCq())
        avance(b, 240_000)
        assertEquals(3, b.tx.envois)
        assertFalse(b.tx.arme)
        assertEquals(0, b.tx.json().getJSONObject("auto").getInt("cqRestant"))
    }

    @Test fun reponse_automatique_au_premier_qui_repond_au_cq() {
        val b = banc(simule = { true })
        b.tx.autoReponse = true
        assertNull(b.tx.metAuto(true, true))
        assertNull(b.tx.appelleCq())
        avance(b, 14_500)
        assertEquals(1, b.tx.envois)
        // K1ABC answers in the odd slot: Tx2 (its report) goes by itself, in our next slot.
        b.ft8.injecte(listOf(Ft8Entendu(t - t % 15_000 + 15_000, "F4IOZ K1ABC FN42", "K1ABC", "F4IOZ", "FN42", 1500, -9, 0.5, "FT8")))
        avance(b, 45_000)
        assertEquals(2, b.tx.envois)
        assertTrue(b.tx.dernier!!.first.startsWith("K1ABC F4IOZ"))
    }

    @Test fun sans_la_case_reponse_automatique_la_reponse_n_est_que_proposee() {
        val b = banc(simule = { true })
        b.tx.autoReponse = false
        assertNull(b.tx.metAuto(true, true))
        assertNull(b.tx.appelleCq())
        avance(b, 14_500)
        b.ft8.injecte(listOf(Ft8Entendu(t - t % 15_000 + 15_000, "F4IOZ K1ABC FN42", "K1ABC", "F4IOZ", "FN42", 1500, -9, 0.5, "FT8")))
        avance(b, 60_000)
        assertEquals(1, b.tx.envois)
        assertEquals(2, b.tx.qso.prochain)
    }

    @Test fun enchainement_le_message_suivant_part_a_la_reponse_puis_le_meme_est_repete_sans_reponse() {
        val b = banc(simule = { true })
        b.tx.autoEnchaine = true; b.tx.reessais = 2
        assertNull(b.tx.metAuto(true, true))
        val e = cqDe("K1ABC", "FN42", 1500, t - 15_000)
        b.ft8.injecte(listOf(e))
        assertNull(b.tx.repond(Ft8Qso.Recu(e.texte, e.appelant, null, e.locator, e.rapportDb, e.frequenceHz, e.tranche, false)))
        avance(b, 14_500)
        assertEquals("K1ABC F4IOZ JN18", b.tx.dernier!!.first)
        // The report comes: R + report follows by itself.
        b.ft8.injecte(listOf(Ft8Entendu(t - t % 15_000 + 15_000, "F4IOZ K1ABC -11", "K1ABC", "F4IOZ", null, 1500, -9, 0.5, "FT8")))
        avance(b, 45_000)
        assertEquals("K1ABC F4IOZ R-09", b.tx.dernier!!.first)
        assertEquals(2, b.tx.envois)
        // No answer: the same message again, twice, then no more.
        avance(b, 240_000)
        assertEquals(4, b.tx.envois)
        assertFalse(b.tx.arme)
    }

    @Test fun repondre_a_un_report_envoie_le_r_report_mesure_puis_la_suite_s_enchaine_sans_reclic() {
        val b = banc(simule = { true })
        assertNull(b.tx.metAuto(true, true))
        // The station sent its report to me (heard at -9 dB): one click on « Répondre », the message that goes is R and my measured report.
        val ligne = Ft8Entendu(t - 15_000, "F4IOZ K1ABC -11", "K1ABC", "F4IOZ", null, 1500, -9, 0.5, "FT8")
        b.ft8.injecte(listOf(ligne))
        assertNull(b.tx.repond(Ft8Qso.Recu(ligne.texte, ligne.appelant, ligne.appele, null, ligne.rapportDb, ligne.frequenceHz, ligne.tranche, false)))
        assertEquals("K1ABC", b.tx.qso.partenaire)
        assertEquals("K1ABC F4IOZ R-09", b.tx.json().getString("armeTexte"))
        avance(b, 14_500)
        assertEquals("K1ABC F4IOZ R-09", b.tx.dernier!!.first)
        // Its R-report comes back: RR73 follows by itself (the answered station is the partner, no second click).
        b.ft8.injecte(listOf(Ft8Entendu(t - t % 15_000 + 15_000, "F4IOZ K1ABC R-12", "K1ABC", "F4IOZ", null, 1500, -8, 0.5, "FT8")))
        avance(b, 45_000)
        assertEquals("K1ABC F4IOZ RR73", b.tx.dernier!!.first)
        assertEquals(2, b.tx.envois)
        assertEquals(Ft8Qso.Etape.FINI, b.tx.qso.etape)
        assertEquals("K1ABC", notes.last().first)
    }

    @Test fun le_message_affiche_est_celui_qui_va_partir_meme_si_une_ligne_arrive_entre_le_clic_et_le_creneau() {
        val b = banc(simule = { true })
        val e = cqDe("K1ABC", "FN42", 1500, t - 15_000)
        b.ft8.injecte(listOf(e))
        assertNull(b.tx.repond(Ft8Qso.Recu(e.texte, e.appelant, null, e.locator, e.rapportDb, e.frequenceHz, e.tranche, false)))
        val arme = b.tx.json().getString("armeTexte")
        assertEquals("K1ABC F4IOZ JN18", arme)
        // Its report arrives before our slot: the proposal moves on, but what is armed (and shown as such) is what goes.
        b.ft8.injecte(listOf(Ft8Entendu(t - 5_000, "F4IOZ K1ABC -11", "K1ABC", "F4IOZ", null, 1500, -9, 0.5, "FT8")))
        b.tx.tic(t)
        assertTrue(b.tx.arme)
        assertEquals(arme, b.tx.json().getString("armeTexte"))
        avance(b, 30_000)
        assertEquals(arme, b.tx.dernier!!.first)
    }

    @Test fun repondre_a_un_73_ne_propose_rien() {
        val b = banc(simule = { true })
        val r = b.tx.repond(Ft8Qso.Recu("F4IOZ K1ABC 73", "K1ABC", "F4IOZ", null, -9, 1500, t - 15_000, false))
        assertNotNull(r); assertFalse(b.tx.arme)
        avance(b, 30_000)
        assertEquals(0, b.tx.envois)
    }

    private fun ligne(texte: String, de: String, a: String?, db: Int = -9, decal: Long = 15_000) =
        Ft8Entendu(t - t % 15_000 + decal, texte, de, a, null, 1500, db, 0.5, "FT8")

    /** A line of the partner in the next slot of the parity opposite to ours (ours hold our own signal). */
    private fun ligneDuPartenaire(b: Banc, texte: String, de: String, db: Int = -9): Ft8Entendu {
        var n = Ft8Qso.tranche(t, false) + 1
        while (Ft8Qso.estPaire(n) == b.tx.qso.pair) n++
        return Ft8Entendu(n * 15_000, texte, de, "F4IOZ", null, 1500, db, 0.5, "FT8")
    }

    @Test fun un_clic_sur_un_cq_et_tout_se_deroule_seul_jusqu_au_note() {
        val b = banc(simule = { true }, deroule = true)
        val e = cqDe("K1ABC", "FN42", 1500, t - 15_000)
        b.ft8.injecte(listOf(e))
        assertNull(b.tx.repond(Ft8Qso.Recu(e.texte, e.appelant, null, e.locator, e.rapportDb, e.frequenceHz, e.tranche, false)))
        avance(b, 14_500)
        assertEquals("K1ABC F4IOZ JN18", b.tx.dernier!!.first)
        // Not one more click from here: its report, then its RR73, each answered by itself.
        b.ft8.injecte(listOf(ligneDuPartenaire(b, "F4IOZ K1ABC -11", "K1ABC")))
        avance(b, 45_000)
        assertEquals("K1ABC F4IOZ R-09", b.tx.dernier!!.first)
        b.ft8.injecte(listOf(ligneDuPartenaire(b, "F4IOZ K1ABC RR73", "K1ABC")))
        avance(b, 45_000)
        assertEquals("K1ABC F4IOZ 73", b.tx.dernier!!.first)
        assertEquals(3, b.tx.envois)
        assertEquals("K1ABC", notes.last().first)
        assertFalse(b.tx.arme)
    }

    @Test fun un_appel_recu_est_repondu_seul_puis_le_meme_deroulement_et_un_second_appelant_attend() {
        val b = banc(simule = { true }, deroule = true)
        b.tx.vie()
        // Two stations call me at once: the first of the pile answered, the other waits.
        b.ft8.injecte(listOf(ligne("F4IOZ K1ABC FN42", "K1ABC", "F4IOZ", -5, 0), ligne("F4IOZ G4XYZ IO91", "G4XYZ", "F4IOZ", -15, 0)))
        avance(b, 31_000)
        val premier = b.tx.qso.partenaire!!
        assertTrue(premier == "K1ABC" || premier == "G4XYZ")
        val autre = if (premier == "K1ABC") "G4XYZ" else "K1ABC"
        assertTrue(b.tx.dernier!!.first, b.tx.dernier!!.first.startsWith("$premier F4IOZ"))
        // Its report comes: R-report by itself; the other caller is still not answered.
        b.ft8.injecte(listOf(ligneDuPartenaire(b, "F4IOZ $premier -11", premier)))
        avance(b, 60_000)
        assertTrue(b.tx.dernier!!.first, b.tx.dernier!!.first.startsWith("$premier F4IOZ R"))
        assertEquals(premier, b.tx.qso.partenaire)
        assertFalse(b.tx.dernier!!.first.startsWith(autre))
    }

    @Test fun silence_de_la_station_reessais_bornes_puis_contact_ferme_et_arret_propre() {
        val b = banc(simule = { true }, deroule = true)
        b.tx.reessais = 2
        val e = cqDe("K1ABC", "FN42", 1500, t - 15_000)
        b.ft8.injecte(listOf(e))
        assertNull(b.tx.repond(Ft8Qso.Recu(e.texte, e.appelant, null, e.locator, e.rapportDb, e.frequenceHz, e.tranche, false)))
        avance(b, 600_000)
        // The first message and two tries again, then the contact is closed: nothing more goes.
        assertEquals(3, b.tx.envois)
        assertEquals(Ft8Qso.Etape.REPOS, b.tx.qso.etape)
        assertNull(b.tx.qso.partenaire)
        assertTrue(b.tx.autoRaison, b.tx.autoRaison.contains("ne répond plus"))
        assertFalse(b.tx.arme)
    }

    @Test fun stop_arrete_net_le_deroulement_et_aucun_appel_ne_le_relance() {
        val b = banc(simule = { true }, deroule = true)
        val e = cqDe("K1ABC", "FN42", 1500, t - 15_000)
        b.ft8.injecte(listOf(e))
        assertNull(b.tx.repond(Ft8Qso.Recu(e.texte, e.appelant, null, e.locator, e.rapportDb, e.frequenceHz, e.tranche, false)))
        b.tx.arrete()
        assertFalse(b.tx.arme)
        b.ft8.injecte(listOf(ligne("F4IOZ G4XYZ IO91", "G4XYZ", "F4IOZ", decal = 0), ligne("F4IOZ K1ABC -11", "K1ABC", "F4IOZ")))
        avance(b, 120_000)
        assertEquals(0, b.tx.envois)
        assertTrue(b.tx.pause)
    }

    @Test fun le_guet_repond_une_fois_au_cq_de_la_station_guettee_et_pas_aux_autres() {
        val b = banc(simule = { true })
        b.tx.autoEnchaine = false          // the watch answers once; chaining is another box
        assertNull(b.tx.metAuto(true, true))
        assertNull(b.tx.guette("k1abc"))
        // Another station's CQ: nothing.
        b.ft8.injecte(listOf(cqDe("G4XYZ", "IO91", 900, t - 15_000)))
        avance(b, 31_000)
        assertEquals(0, b.tx.envois)
        assertNotNull(b.tx.guet)
        // The watched one calls CQ: answered, once.
        b.ft8.injecte(listOf(cqDe("K1ABC", "FN42", 1500, t - t % 15_000 + 15_000)))
        avance(b, 45_000)
        assertEquals(1, b.tx.envois)
        assertEquals("K1ABC F4IOZ JN18", b.tx.dernier!!.first)
        assertNull(b.tx.guet)
    }

    @Test fun le_guet_par_locator() {
        val b = banc(simule = { true })
        b.tx.autoEnchaine = false          // the watch answers once; chaining is another box
        assertNull(b.tx.metAuto(true, true))
        assertNull(b.tx.guette("FN"))
        assertTrue(b.tx.guet!!.locator)
        b.ft8.injecte(listOf(cqDe("K1ABC", "FN42", 1500, t - t % 15_000 + 15_000)))
        avance(b, 45_000)
        assertEquals(1, b.tx.envois)
        assertNotNull(b.tx.guette("trop long pour un indicatif!!"))
    }

    @Test fun stop_coupe_tout_et_met_en_pause_jusqu_au_prochain_clic() {
        val b = banc(simule = { true })
        b.tx.cqRepete = true
        assertNull(b.tx.metAuto(true, true))
        assertNull(b.tx.guette("K1ABC"))
        assertNull(b.tx.appelleCq())
        b.tx.arrete()
        assertTrue("the box stays ticked", b.tx.autoMarche); assertTrue(b.tx.pause)
        assertNull(b.tx.guet)
        assertFalse(b.tx.autoActif)
        avance(b, 120_000)
        assertEquals(0, b.tx.envois)
        // The operator's next click starts again.
        assertNull(b.tx.appelleCq()); assertFalse(b.tx.pause)
    }

    @Test fun plus_de_veille_l_automatique_reste_en_marche_sans_geste_de_l_operateur() {
        val b = banc(simule = { true })
        assertNull(b.tx.metAuto(true, true))
        assertNull(b.tx.guette("K1ABC"))
        // Twenty minutes without any gesture: the old watch (10 min by default) would have switched it off.
        avance(b, 1_200_000)
        assertTrue(b.tx.autoMarche)
        assertNotNull(b.tx.guet)
        assertEquals("", b.tx.autoRaison)
    }

    @Test fun la_limite_de_messages_automatiques_coupe() {
        val b = banc(simule = { true })
        b.tx.cqRepete = true; b.tx.cqMax = 30; b.tx.autoMax = 2
        assertNull(b.tx.metAuto(true, true))
        assertNull(b.tx.appelleCq())
        avance(b, 400_000)
        // The click's own message and two by itself, then the limit.
        assertEquals(3, b.tx.envois)
        assertTrue(b.tx.pause)
        assertTrue(b.tx.autoRaison, b.tx.autoRaison.contains("limite"))
    }

    @Test fun tune_part_d_un_clic_sans_deverrouillage_court_et_laisse_le_contact_intact() {
        val b = banc()
        b.tx.tuneS = 2
        assertFalse(b.tx.autoMarche)
        assertNull(b.tx.tune())
        // Not over an armed or running transmission.
        assertNotNull(b.tx.tune())
        avance(b, 3_500)
        assertEquals(listOf(true, false), b.st.posteSimule!!.commandesPtt)
        assertTrue(fausse.recus.get() >= 2 * 48_000L - 4_800)
        assertEquals(0, b.tx.envois)
        assertEquals(Ft8Qso.Etape.REPOS, b.tx.qso.etape)
        assertFalse(b.st.posteSimule!!.transmitting)
        assertEquals("Tune terminé", b.tx.raison)
    }

    @Test fun tune_s_arrete_au_stop() {
        val b = banc()
        b.tx.tuneS = 10
        assertNull(b.tx.tune())
        avance(b, 1_000)
        assertTrue(b.st.posteSimule!!.transmitting)
        b.tx.arrete()
        assertFalse(b.st.posteSimule!!.transmitting)
        assertFalse(b.tx.autoMarche)
    }

    @Test fun appeler_une_station_tapee_a_la_main_prepare_tx1_une_fois() {
        val b = banc(simule = { true })
        assertNotNull(b.tx.appelleStation("x", "FN42"))
        assertNotNull(b.tx.appelleStation("F4IOZ", ""))
        assertNull(b.tx.appelleStation("k1abc", "fn42"))
        assertEquals("K1ABC", b.tx.qso.partenaire)
        assertTrue(b.tx.arme)
        avance(b, 30_500)
        assertEquals("K1ABC F4IOZ JN18", b.tx.dernier!!.first)
        assertEquals(1, b.tx.envois)
        assertFalse(b.tx.arme)
    }

    @Test fun l_echo_de_notre_message_sur_la_descente_est_signale() {
        val b = banc(simule = { true })
        assertNull(b.tx.appelleCq())
        avance(b, 14_500)
        val d = b.tx.dernier!!
        assertFalse(b.tx.json().has("echo"))
        // Our own CQ heard back on the downlink, in the same slot, a few Hz off.
        b.ft8.injecte(listOf(Ft8Entendu(d.second, "CQ F4IOZ JN18", "F4IOZ", null, "JN18", d.third + 12, -14, 0.5, "FT8")))
        val e = b.tx.json().getJSONObject("echo")
        assertEquals(12, e.getInt("ecartHz"))
        assertEquals(-14, e.getInt("db"))
        assertTrue(b.tx.json().has("dureeMs"))
    }

    private val T0 = 1_700_000_010_000L
    private fun slot(n: Int) = T0 + n * 15_000L
    private fun recu(texte: String, de: String?, a: String?, n: Int, loc: String? = null) =
        Ft8Qso.Recu(texte, de, a, loc, -10, 1200, slot(n), Ft8Qso.estPaire(Ft8Qso.tranche(slot(n), false)))

    /** A whole contact driven on the sequence itself: K1ABC called CQ, I answer, his report, my R-report, his RR73, my 73. */
    private fun qsoComplet(q: Ft8Qso) {
        q.moi = "F4IOZ"; q.carre = "JN18"
        q.repond(recu("CQ K1ABC FN42", "K1ABC", null, 0, "FN42"), slot(1))
        q.envoye(1, slot(2) + 13_000)
        q.recoit(listOf(recu("F4IOZ K1ABC -12", "K1ABC", "F4IOZ", 3)), true)
        q.envoye(3, slot(4) + 13_000)
        q.recoit(listOf(recu("F4IOZ K1ABC RR73", "K1ABC", "F4IOZ", 5)), true)
        q.envoye(5, slot(6) + 13_000)
    }

    @Test fun un_qso_termine_est_note_tout_seul_une_fois_avec_son_mode() {
        val b = banc()
        b.ft8.demarre("FT4")
        assertTrue(b.tx.noterAuto)
        val q = b.tx.sequence
        qsoComplet(q)
        assertNotNull(q.aNoter)
        b.tx.tic(t); b.tx.tic(t + 20)
        assertEquals(1, notes.size)
        assertEquals("K1ABC", notes[0].first); assertEquals("FT4", notes[0].second)
        assertNull(q.aNoter)
        assertTrue(b.tx.dernierNote, b.tx.dernierNote.contains("noté au carnet"))
    }

    @Test fun decoche_le_qso_attend_le_clic() {
        val b = banc(); b.tx.noterAuto = false
        val q = b.tx.sequence
        qsoComplet(q)
        b.tx.tic(t)
        assertTrue(notes.isEmpty()); assertNotNull(q.aNoter)
    }

    /** A contact with a prefixed callsign: its own messages carry no square ([recu] without a locator). */
    private fun qsoSansLocator(q: Ft8Qso, c: String) {
        q.moi = "F4IOZ"; q.carre = "JN18"
        q.repond(recu("CQ $c", c, null, 0, null), slot(1))
        q.envoye(1, slot(2) + 13_000)
        q.recoit(listOf(recu("F4IOZ <$c> -12", c, "F4IOZ", 3)), true)
        q.envoye(3, slot(4) + 13_000)
        q.recoit(listOf(recu("<F4IOZ> $c RR73", c, "F4IOZ", 5)), true)
        q.envoye(5, slot(6) + 13_000)
    }

    private fun entendu(c: String, loc: String?) = Ft8Entendu(t - 60_000L, "CQ $c", c, null, loc, 1500, -8, 0.1, "FT4", false)

    @Test fun le_locator_manquant_d_un_indicatif_compose_vient_d_un_autre_message_de_sa_base() {
        val b = banc(); b.ft8.demarre("FT4")
        // Another message of the bare callsign, with its square, was heard earlier.
        b.ft8.entendus = listOf(entendu("R1CR", "KP03"), entendu("K9ZZZ", "EM10"))
        val q = b.tx.sequence; qsoSansLocator(q, "SM/R1CR")
        b.tx.tic(t); b.tx.tic(t + 20)
        assertEquals("SM/R1CR", notes.single().first)
        assertEquals("KP03" to LocatorPartenaire.ORIGINE_FLUX, locs.single())
    }

    @Test fun a_defaut_le_locator_vient_du_carnet_avec_son_origine() {
        val b = banc(); b.ft8.demarre("FT4")
        b.tx.locatorCarnet = { c -> if (LocatorPartenaire.base(c) == "R1CR") "KP03ab" else null }
        val q = b.tx.sequence; qsoSansLocator(q, "SM/R1CR")
        b.tx.tic(t); b.tx.tic(t + 20)
        assertEquals("KP03AB" to LocatorPartenaire.ORIGINE_CARNET, locs.single())
    }

    @Test fun rien_de_trouve_reste_inconnu_et_un_locator_saisi_n_est_jamais_remplace() {
        val b = banc(); b.ft8.demarre("FT4")
        b.ft8.entendus = listOf(entendu("R1CR", "KP03"))
        b.tx.locatorCarnet = { "JO20" }
        // Nothing for this station: the log is given as it was, no locator, no origin.
        val q = b.tx.sequence; qsoSansLocator(q, "W1AW")
        b.tx.locatorCarnet = { null }
        b.tx.tic(t); b.tx.tic(t + 20)
        assertEquals("" to null, locs.single())
        // A locator typed by hand for the contact stays, whatever the flux or the log hold.
        locs.clear(); notes.clear()
        val b2 = banc(); b2.ft8.demarre("FT4"); b2.ft8.entendus = listOf(entendu("R1CR", "KP03")); b2.tx.locatorCarnet = { "JO20" }
        val q2 = b2.tx.sequence; qsoSansLocator(q2, "SM/R1CR")
        assertNull(b2.tx.note(null, "IN88", null, null, ""))
        assertEquals("IN88", locs.single().first)
        assertNull(locs.single().second)
    }

    // ------------------------------------------------------------------------- « Aligner la montée » by Tune, on the simulated rig

    private var txAlign = 0L
    private val ecrituresAlign = ArrayList<Long>()
    private fun alignement(b: Banc, mode: String = "USB") = AlignementMonteePc(StockageMemoire(),
        txHz = { txAlign }, poseTx = { txAlign = it; ecrituresAlign += it }, satellite = { 27607 }, inverse = { true }, modeRx = { mode }, cibleCw = { 700 },
        dernierMessageCw = { null }, tune = { s -> b.tx.tune(s) }, tuneEnCours = { b.tx.tuneEnCours() }, tonTune = { b.tx.tonTuneHz() },
        finTune = { b.tx.raison }, arreteTune = { b.tx.arrete(it) }, horloge = { t })

    /** The clock moves, the FT8/FT4 loop turns, the downlink's audio comes as the card gives it (a tone of [hz], or noise). */
    private fun avanceAvecSon(b: Banc, a: AlignementMonteePc, ms: Long, hz: Double?) {
        val r = java.util.Random(5); var k = 0
        val fin = t + ms
        while (t < fin) {
            t += 20; b.tx.vie(); b.tx.tic(t)
            val pcm = ShortArray(240) { i -> ((0.05 * r.nextGaussian() + (if (hz != null) 0.3 * Math.sin(2 * Math.PI * hz * (k * 240 + i) / 12_000) else 0.0)) * 32767).toInt().toShort() }
            a.ecoute(pcm, 240, 12_000); k++
            a.tic()
        }
    }

    @Test fun l_alignement_par_tune_porte_la_porteuse_court_mesure_l_echo_et_ne_change_rien_seul() {
        val b = banc(); val a = alignement(b); b.tx.tuneS = 10   // the setting allows more: the alignment still asks for 4 s at most
        avanceAvecSon(b, a, 2_500, null)
        val ton = b.tx.tonTuneHz()
        // Nothing without the click.
        assertNotNull(a.tuneEtMesure(false)); assertTrue(b.st.posteSimule!!.commandesPtt.isEmpty())
        assertNull(a.tuneEtMesure(true))
        avanceAvecSon(b, a, 300, ton + 40.0)
        assertTrue("keyed for the carrier", b.st.posteSimule!!.transmitting)
        // The carrier's length is the alignment's, not longer.
        avanceAvecSon(b, a, 7_000, ton + 40.0)
        assertEquals(listOf(true, false), b.st.posteSimule!!.commandesPtt)
        assertFalse(b.st.posteSimule!!.transmitting)
        assertEquals("Tune terminé", b.tx.raison)
        assertTrue("the carrier lasted about " + AlignementMonteePc.TUNE_S + " s of audio", fausse.recus.get() in (AlignementMonteePc.TUNE_S * 48_000L - 9_600)..(AlignementMonteePc.TUNE_S * 48_000L + 9_600))
        assertFalse(a.enCours)
        val p = a.proposition!!
        assertEquals(40.0, p.echoHz - ton, 3.0); assertEquals(40.0, p.deltaHz.toDouble(), 3.0)
        // Proposed, nothing written: only a click applies, and another takes it back.
        assertTrue(ecrituresAlign.isEmpty()); assertEquals(0L, txAlign)
        assertNull(a.applique(true)); assertEquals(p.nouveauTxHz, txAlign)
        assertNull(a.annule(true)); assertEquals(0L, txAlign)
        assertEquals(0, b.tx.envois)
    }

    @Test fun stop_pendant_le_tune_relache_le_ptt_et_ne_mesure_rien() {
        val b = banc(); val a = alignement(b)
        avanceAvecSon(b, a, 2_500, null)
        assertNull(a.tuneEtMesure(true))
        avanceAvecSon(b, a, 1_000, b.tx.tonTuneHz() + 40.0)
        assertTrue(b.st.posteSimule!!.transmitting)
        b.tx.arrete()
        assertFalse(b.st.posteSimule!!.transmitting)
        avanceAvecSon(b, a, 500, null)
        assertFalse(a.enCours); assertNull(a.proposition)
    }

    @Test fun le_tune_d_alignement_est_refuse_sur_une_emission_armee_et_ne_cle_rien() {
        val b = banc(simule = { true }); val a = alignement(b)
        avanceAvecSon(b, a, 2_500, null)
        assertNull(b.tx.appelleCq())
        assertNotNull(a.tuneEtMesure(true))
        assertTrue(a.refus.contains("armée") || a.refus.contains("en cours"))
        assertFalse(a.enCours); assertNull(a.proposition)
    }

    @Test fun l_ecoute_ft8_arretee_ou_le_poste_qui_refuse_empeche_le_tune() {
        val b = banc(); val a = alignement(b)
        avanceAvecSon(b, a, 2_500, null)
        b.ft8.arrete()
        assertNotNull(a.tuneEtMesure(true)); assertTrue(b.st.posteSimule!!.commandesPtt.isEmpty()); assertFalse(a.enCours)
    }
}
