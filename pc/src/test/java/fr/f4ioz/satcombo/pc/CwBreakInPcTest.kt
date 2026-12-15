/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The rig's break-in around a CW message by the rig's keyer, with no real rig: a fake rig for the emission's own rules (a
 * rig not in CW is refused in so many words, a break-in found off is switched on for the message and put back at its end or
 * on STOP, a rig that refuses or does not confirm means no message at all), then the PC station with its simulated IC-9700
 * for the readings, the settings and the uplink held in CW against the Doppler loop.
 */
class CwBreakInPcTest {
    private var t = 1_700_000_000_000L
    private val sim = CwEmissionPc.CleSimulee()

    private class Cle : CwEmissionPc.Cle {
        override val nom = "poste d'essai"; override val simulee = false
        val envoyes = ArrayList<String>(); var arrets = 0
        /** The break-in the rig had when each piece was keyed. */
        val breakInALEnvoi = ArrayList<Int?>()
        var poste: Poste? = null
        override fun refus(): String? = null
        override suspend fun envoie(texte: String, wpm: Int): Boolean { envoyes += texte; breakInALEnvoi += poste?.breakIn; return true }
        override suspend fun arrete() { arrets++ }
    }

    /** A rig as the emission sees it: its mode, its break-in, and the ways it can say no. */
    private class Poste(var mode: String? = "CW", var breakIn: Int? = 0) : CwEmissionPc.PosteCw {
        var refuse: String? = null
        var refuseEcriture = false
        var fige = false
        var illisible = false
        val ecritures = ArrayList<Int>()
        var lectures = 0
        var tenue = false
        var emet = false
        val tenues = ArrayList<Boolean>()
        override fun tientDoppler(on: Boolean) { tenues += on }
        override fun refus() = refuse
        override suspend fun lis(): CwEmissionPc.Lecture { lectures++; return CwEmissionPc.Lecture(mode, if (illisible) null else breakIn, true) }
        override suspend fun regleBreakIn(n: Int): Pair<Boolean, Int?> {
            ecritures += n
            if (refuseEcriture) return false to (if (illisible) null else breakIn)
            if (!fige) breakIn = n
            return true to (if (illisible) null else breakIn)
        }
        override suspend fun monteeCw(on: Boolean): String? { tenue = on; mode = if (on) "CW" else "USB"; return null }
        override fun monteeCwTenue() = tenue
        override fun emet() = emet
        var armes = 0L
        override fun armements() = armes
    }

    private fun cw(p: Poste, cle: Cle = Cle()): Triple<CwEmissionPc, ArmementSession, Cle> {
        cle.poste = p
        val a = ArmementSession({ "F4IOZ" }, { t }, manuel = false)
        val c = CwEmissionPc(StockageMemoire(), a, { simulation -> if (simulation) sim else cle }, { "JN18FS" }, { 145_950_000L }, { t }, p)
        c.simulation = false
        return Triple(c, a, cle)
    }
    private fun journal(a: ArmementSession) = a.journal().map { it.resultat }
    private fun finis(c: CwEmissionPc) { repeat(200) { t += 200; c.tic() } }

    @Test fun un_poste_en_usb_est_refuse_en_toutes_lettres_et_rien_n_est_touche() {
        val p = Poste(mode = "USB", breakIn = 0)
        val (c, _, cle) = cw(p)
        val r = c.envoie(0, null, true, false)
        assertEquals("le poste est en USB : la CW par le manipulateur du poste demande le mode CW sur la voie d'émission", r)
        assertTrue(cle.envoyes.isEmpty()); assertTrue("the break-in is not touched for a message that does not go", p.ecritures.isEmpty())
        assertEquals("USB", c.json().getJSONObject("montee").getString("mode")); assertFalse(c.json().getJSONObject("montee").getBoolean("cw"))
        // The operator's gesture puts the uplink in CW; the message then goes.
        assertNotNull("not without a gesture", c.monteeCw(true, geste = false)); assertEquals("USB", p.mode)
        assertNull(c.monteeCw(true, geste = true)); assertTrue(c.json().getJSONObject("montee").getBoolean("tenue"))
        assertNull(c.envoie(0, null, true, false)); assertEquals(1, cle.envoyes.size)
    }

    @Test fun le_break_in_coupe_est_mis_en_semi_pour_le_message_puis_remis_comme_avant() {
        val p = Poste(breakIn = 0)
        val (c, a, cle) = cw(p)
        assertNull(c.envoie(0, null, true, false))
        assertEquals(listOf(1), p.ecritures); assertEquals(1, p.breakIn)
        assertEquals("the rig had its break-in on when the message was keyed", listOf<Int?>(1), cle.breakInALEnvoi.take(1))
        assertTrue(journal(a).toString(), journal(a).any { it == "break-in mis en semi" })
        assertTrue(c.json().getJSONObject("breakIn").getBoolean("aRemettre"))
        // Still on while the message runs…
        repeat(5) { t += 200; c.tic() }; assertEquals(1, p.breakIn)
        // …and put back once it is over (a moment later: the rig finishes its last element).
        finis(c)
        assertEquals(CwEmissionPc.Etat.ARMEE, c.etat())
        assertEquals(listOf(1, 0), p.ecritures); assertEquals(0, p.breakIn)
        assertTrue(journal(a).toString(), journal(a).any { it == "break-in remis comme avant : coupé" })
        assertFalse(c.json().getJSONObject("breakIn").getBoolean("aRemettre"))
    }

    @Test fun la_remise_attend_la_fin_reelle_du_message() {
        val p = Poste(breakIn = 0)
        val (c, _, _) = cw(p)
        assertNull(c.envoie(null, "E", true, true))
        // Just after the computed end: the message is over for SatMe, the break-in not yet put back.
        while (c.etat() == CwEmissionPc.Etat.EN_EMISSION) { t += 50; c.tic() }
        assertEquals(1, p.breakIn)
        t += CwEmissionPc.MARGE_REMISE_MS - 200; c.tic(); assertEquals(1, p.breakIn)
        t += 300; c.tic(); assertEquals(0, p.breakIn)
    }

    @Test fun stop_remet_le_break_in_tout_de_suite() {
        val p = Poste(breakIn = 0)
        val (c, a, cle) = cw(p)
        assertNull(c.envoie(0, null, true, false)); assertEquals(1, p.breakIn)
        c.stop()
        assertEquals(1, cle.arrets); assertEquals(0, p.breakIn); assertEquals(listOf(1, 0), p.ecritures)
        assertTrue(journal(a).any { it == "break-in remis comme avant : coupé" })
        // Nothing more later.
        finis(c); assertEquals(listOf(1, 0), p.ecritures)
    }

    @Test fun le_reglage_full_est_suivi_et_un_break_in_deja_actif_n_est_pas_touche() {
        val p = Poste(breakIn = 0)
        val (c, a, _) = cw(p)
        c.breakInCw = 2
        assertNull(c.envoie(0, null, true, false)); assertEquals(2, p.breakIn)
        assertTrue(journal(a).any { it == "break-in mis en full" })
        finis(c); assertEquals(0, p.breakIn)
        // The operator's own semi: left as it is, before and after.
        val q = Poste(breakIn = 1)
        val (d, _, _) = cw(q)
        d.breakInCw = 2
        assertNull(d.envoie(0, null, true, false)); finis(d)
        assertTrue(q.ecritures.isEmpty()); assertEquals(1, q.breakIn)
    }

    @Test fun le_poste_qui_refuse_le_reglage_fait_refuser_l_envoi() {
        val p = Poste(breakIn = 0).apply { refuseEcriture = true }
        val (c, a, cle) = cw(p)
        val r = c.envoie(0, null, true, false)
        assertNotNull(r); assertTrue(r!!, r.startsWith("break-in coupé sur le poste : l'activer (BK-IN)") && r.contains("refusé le réglage"))
        assertTrue("nothing keyed", cle.envoyes.isEmpty()); assertEquals(CwEmissionPc.Etat.ARMEE, c.etat())
        assertTrue(journal(a).any { it.startsWith("refusé : break-in coupé sur le poste") })
        assertTrue(c.json().getJSONArray("historique").isEmpty)
    }

    @Test fun la_relecture_qui_ne_confirme_pas_fait_refuser_l_envoi() {
        // The rig says yes and stays off.
        val p = Poste(breakIn = 0).apply { fige = true }
        val (c, _, cle) = cw(p)
        val r = c.envoie(0, null, true, false)
        assertNotNull(r); assertTrue(r!!, r.contains("break-in coupé sur le poste : l'activer (BK-IN)") && r.contains("relecture"))
        assertTrue(cle.envoyes.isEmpty())
        // The rig does not say its break-in at all: the write cannot be confirmed either.
        val q = Poste(breakIn = 0).apply { illisible = true }
        val (d, _, cle2) = cw(q)
        val r2 = d.envoie(0, null, true, false)
        assertNotNull(r2); assertTrue(r2!!, r2.startsWith("break-in non lisible sur le poste") && r2.contains("l'activer (BK-IN)")); assertTrue(cle2.envoyes.isEmpty())
        assertTrue("never written blind", q.ecritures.isEmpty())
        assertEquals("non lisible", d.json().getJSONObject("breakIn").getString("texte"))
        assertTrue(d.json().getJSONObject("breakIn").isNull("valeur"))
    }

    @Test fun ne_pas_toucher_refuse_l_envoi_si_le_break_in_est_coupe() {
        val p = Poste(breakIn = 0)
        val (c, _, cle) = cw(p)
        c.breakInCw = 0
        val r = c.envoie(0, null, true, false)
        assertNotNull(r); assertTrue(r!!, r.startsWith("break-in coupé sur le poste : l'activer (BK-IN)"))
        assertTrue(p.ecritures.isEmpty()); assertTrue(cle.envoyes.isEmpty())
        p.breakIn = 2
        assertNull(c.envoie(0, null, true, false)); assertTrue(p.ecritures.isEmpty())
    }

    @Test fun le_laisser_active_ne_remet_rien() {
        val p = Poste(breakIn = 0)
        val (c, _, _) = cw(p)
        c.breakInLaisse = true
        assertNull(c.envoie(0, null, true, false)); finis(c)
        assertEquals(listOf(1), p.ecritures); assertEquals(1, p.breakIn)
        c.stop(); assertEquals(listOf(1), p.ecritures)
    }

    @Test fun deux_messages_a_la_suite_gardent_l_etat_d_origine_a_remettre() {
        val p = Poste(breakIn = 0)
        val (c, _, _) = cw(p)
        assertNull(c.envoie(null, "E", true, true))
        while (c.etat() == CwEmissionPc.Etat.EN_EMISSION) { t += 50; c.tic() }
        // A second message before the break-in was put back: it is on because of the first one, and off is still what to put back.
        assertNull(c.envoie(null, "T", true, true)); assertEquals(listOf(1), p.ecritures)
        finis(c)
        assertEquals(listOf(1, 0), p.ecritures); assertEquals(0, p.breakIn)
    }

    @Test fun la_simulation_ne_lit_ni_ne_regle_le_poste_a_l_envoi() {
        val p = Poste(mode = "USB", breakIn = 0)
        val (c, _, cle) = cw(p)
        c.simulation = true
        assertNull(c.envoie(0, null, true, false)); finis(c)
        assertTrue(p.ecritures.isEmpty()); assertEquals(0, p.lectures); assertTrue(cle.envoyes.isEmpty()); assertFalse(sim.envoyes.isEmpty())
    }

    @Test fun rien_n_est_regle_hors_d_un_envoi_et_la_lecture_suit_le_panneau() {
        val p = Poste(breakIn = 0)
        val (c, _, _) = cw(p)
        // Nobody looks at the panel: the rig is not even read, whatever the time.
        repeat(100) { t += 1_000; c.tic() }
        assertEquals(0, p.lectures); assertTrue(p.ecritures.isEmpty())
        assertEquals("non lisible", c.json().getJSONObject("breakIn").getString("texte"))
        // The panel is shown: read again every few seconds, never written.
        repeat(20) { c.vuPanneau(); t += 1_000; c.tic() }
        assertTrue(p.lectures.toString(), p.lectures in 4..6); assertTrue(p.ecritures.isEmpty())
        assertEquals("coupé", c.json().getJSONObject("breakIn").getString("texte")); assertEquals(0, c.json().getJSONObject("breakIn").getInt("valeur"))
        p.breakIn = 2; repeat(5) { c.vuPanneau(); t += 1_000; c.tic() }
        assertEquals("full", c.json().getJSONObject("breakIn").getString("texte"))
        // Not while the rig is keyed (a reading selects the transmit band for an instant).
        p.emet = true; val n = p.lectures
        repeat(10) { c.vuPanneau(); t += 1_000; c.tic() }; assertEquals(n, p.lectures)
    }

    @Test fun une_lecture_recente_du_panneau_fait_partir_le_message_sans_relire_le_poste() {
        val p = Poste(breakIn = 1)
        var hz = 145_950_000L
        val cle = Cle(); cle.poste = p
        val a = ArmementSession({ "F4IOZ" }, { t }, manuel = false)
        val c = CwEmissionPc(StockageMemoire(), a, { cle }, { "JN18FS" }, { hz }, { t }, p); c.simulation = false
        c.vuPanneau(); c.tic(); assertEquals(1, p.lectures)
        // Young (the panel's reading), CW, break-in on: no reading before the message.
        t += 1_000; assertNull(c.envoie(null, "E", true, true)); assertEquals(1, p.lectures); assertEquals(1, cle.envoyes.size)
        finis(c)
        // Too old: read again.
        val n = p.lectures
        t += CwEmissionPc.PERIODE_LECTURE_MS + CwEmissionPc.MARGE_FRAICHEUR_MS + 1; assertNull(c.envoie(null, "E", true, true)); assertEquals(n + 1, p.lectures)
        finis(c)
        // Young but the rig changed by hand meanwhile: the rig's own state wins only once read — another band or a new arming reads it.
        c.vuPanneau(); c.tic(); val m = p.lectures
        hz = 435_100_000L; p.mode = "USB"
        assertNotNull(c.envoie(null, "E", true, true)); assertEquals(m + 1, p.lectures)
        hz = 145_950_000L; p.mode = "CW"; c.vuPanneau(); t += 5_000; c.tic(); val k = p.lectures
        p.armes++; p.mode = "FM"
        assertNotNull(c.envoie(null, "E", true, true)); assertEquals(k + 1, p.lectures)
        // A reading that does not say « CW, break-in on » is never trusted to refuse either: read again.
        p.mode = "CW"; p.breakIn = 0; c.vuPanneau(); t += 5_000; c.tic(); val j = p.lectures
        p.breakIn = 1; assertNull(c.envoie(null, "E", true, true)); assertEquals(j + 1, p.lectures); assertTrue(p.ecritures.isEmpty())
    }

    @Test fun le_break_in_mis_pour_un_message_reste_tant_que_le_panneau_est_ouvert() {
        val p = Poste(breakIn = 0)
        val (c, _, _) = cw(p)
        assertNull(c.envoie(null, "E", true, true)); assertEquals(listOf(1), p.ecritures)
        // The panel shown: still on long after the message, the next one finds it on (nothing written again).
        repeat(50) { c.vuPanneau(); t += 200; c.tic() }
        assertEquals(1, p.breakIn); assertEquals(listOf(1), p.ecritures)
        assertNull(c.envoie(null, "T", true, true)); assertEquals(listOf(1), p.ecritures)
        repeat(50) { c.vuPanneau(); t += 200; c.tic() }
        // The panel closed: put back as it was.
        finis(c)
        assertEquals(listOf(1, 0), p.ecritures); assertEquals(0, p.breakIn)
    }

    @Test fun le_selecteur_regle_le_break_in_sur_un_geste_seulement() {
        val p = Poste(breakIn = 0)
        val (c, a, _) = cw(p)
        assertNotNull(c.regleBreakIn(1, geste = false)); assertTrue(p.ecritures.isEmpty())
        assertNotNull(c.regleBreakIn(3, geste = true)); assertTrue(p.ecritures.isEmpty())
        assertNull(c.regleBreakIn(2, geste = true)); assertEquals(2, p.breakIn)
        assertEquals("full", c.json().getJSONObject("breakIn").getString("texte"))
        assertTrue(journal(a).any { it == "break-in réglé à la main : full" })
        p.refuseEcriture = true
        val r = c.regleBreakIn(0, geste = true); assertNotNull(r); assertTrue(r!!, r.contains("n'a pas pris"))
        // A rig that is not driven says so, and nothing is tried.
        val q = Poste().apply { refuse = "non piloté pour ce poste" }
        val (d, _, _) = cw(q)
        assertEquals("break-in : non piloté pour ce poste", d.regleBreakIn(1, geste = true)); assertTrue(q.ecritures.isEmpty())
        val j = d.json().getJSONObject("breakIn")
        assertFalse(j.getBoolean("pilote")); assertEquals("non piloté pour ce poste", j.getString("texte")); assertTrue(j.isNull("valeur"))
    }

    // ------------------------------------------------------------ the PC station and its simulated IC-9700

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-bkin-" + System.nanoTime()).apply {
        File(this, "emetteurs").mkdirs()
        File(this, "amsat-tle.txt").writeText("""ISS
1 25544U 98067A   26284.17638745  .00009430  00000-0  18014-3 0  9996
2 25544  51.6312  86.0933 0006713 248.1316 111.8959 15.48821882589734
""")
        File(this, "emetteurs/25544.json").writeText("""[
          {"description":"Linear transponder (essai)","mode":"USB","uplink_low":145900000,"uplink_high":145960000,"downlink_low":435600000,"downlink_high":435660000,"alive":true,"invert":true,"type":"Transponder"}]""")
    }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private fun attends(ms: Long = 10_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(50) }
    }

    @Test fun le_hold_du_doppler_expire_seul_et_cwPosteArrete_le_rend() {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        assertFalse(st.texteCwTenu())
        st.tientDopplerPourTexteCw(true, 60); assertTrue(st.texteCwTenu())
        Thread.sleep(120); assertFalse("a forgotten hold runs out", st.texteCwTenu())
        st.tientDopplerPourTexteCw(true); assertTrue(st.texteCwTenu())
        runBlocking { st.cwPosteArrete() }   // no rig connected: still given back
        assertFalse(st.texteCwTenu())
    }

    @Test fun le_poste_simule_dit_son_break_in_et_le_prend() = runBlocking {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        val p = CwEmissionPc.PosteStation(st)
        assertEquals("poste non connecté", p.refus()); assertNull(p.lis())
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        val sim = st.posteSimule!!
        assertNull(p.refus())
        assertEquals(CwEmissionPc.Lecture("USB", 0, false), p.lis())
        assertEquals(true to 1, p.regleBreakIn(1)); assertEquals(1, sim.breakIn)
        assertEquals(CwEmissionPc.Lecture("USB", 1, false), p.lis())
        sim.breakInRefuse = true
        assertEquals(false to 1, p.regleBreakIn(0)); assertEquals(1, sim.breakIn)
        // Nothing followed: the band in use goes to CW on the gesture, and back to what it was.
        assertNull(p.monteeCw(true)); assertEquals(0x03, sim.mainMode); assertTrue(p.monteeCwTenue())
        assertNull(p.monteeCw(false)); assertEquals(0x01, sim.mainMode); assertFalse(p.monteeCwTenue())
        // The keyer itself stays refused on a simulated rig: nothing of this keys.
        assertNotNull(st.refusCwPoste()); assertTrue(sim.messagesCw.isEmpty()); assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun la_montee_passee_en_cw_tient_pendant_le_pilotage_d_un_satellite() = runBlocking {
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
        attends { sim.subMode == 0x00 && sim.mainMode == 0x01 }   // inverting transponder: LSB up, USB down
        val p = CwEmissionPc.PosteStation(st)
        assertNull(p.monteeCw(true))
        assertEquals("the uplink only", 0x03, sim.subMode); assertEquals(0x01, sim.mainMode)
        assertEquals("CW", p.lis()!!.mode); assertTrue(p.lis()!!.satellite)
        // The loop drives on (it looks at the mode every two seconds): the uplink stays in CW.
        Thread.sleep(5_000)
        assertEquals(0x03, sim.subMode); assertEquals(0x01, sim.mainMode)
        // A new arming of the rig for this satellite writes CW again, not the transponder's LSB.
        st.stationCat.oublieArmement()
        Thread.sleep(1_500)
        assertEquals(0x03, sim.subMode); assertEquals(0x01, sim.mainMode)
        // The operator takes it back: the transponder's mode again.
        assertNull(p.monteeCw(false))
        assertEquals(0x00, sim.subMode); assertEquals(0x01, sim.mainMode); assertFalse(p.monteeCwTenue())
        Thread.sleep(1_000); assertEquals(0x00, sim.subMode); assertEquals(0x01, sim.mainMode)
    }

    @Test fun le_doppler_est_tenu_pendant_le_message_et_rendu_a_la_fin() {
        val p = Poste(); val (c, _, _) = cw(p); p.tenues.clear()
        assertNull(c.envoie(0, null, true, false))
        assertEquals(listOf(true), p.tenues)
        finis(c)
        assertEquals(listOf(true, false), p.tenues)
    }

    @Test fun stop_rend_le_doppler_et_un_envoi_refuse_aussi() {
        val p = Poste(); val (c, _, cle) = cw(p); p.tenues.clear()
        assertNull(c.envoie(0, null, true, false)); c.stop()
        assertEquals(listOf(true, false), p.tenues); assertEquals(1, cle.arrets)
        // The rig refuses the piece: held then given back, the message forgotten.
        val refus = object : CwEmissionPc.Cle {
            override val nom = "x"; override val simulee = false
            override fun refus(): String? = null
            override suspend fun envoie(texte: String, wpm: Int) = false
            override suspend fun arrete() {}
        }
        val p2 = Poste()
        val a = ArmementSession({ "F4IOZ" }, { t }, manuel = false)
        val c3 = CwEmissionPc(StockageMemoire(), a, { refus }, { "JN18FS" }, { 145_950_000L }, { t }, p2); c3.simulation = false; p2.tenues.clear()
        assertNotNull(c3.envoie(0, null, true, false))
        assertEquals(listOf(true, false), p2.tenues)
    }

    @Test fun la_simulation_ne_tient_pas_le_doppler() {
        val p = Poste(); val (c, _, _) = cw(p); c.simulation = true; p.tenues.clear()
        assertNull(c.envoie(0, null, true, false)); finis(c)
        assertFalse(p.tenues.contains(true))
    }

    /** When the second piece of a long text reaches the rig, the first taking [retardMs] to be taken (its turn between two rounds). */
    private fun departDuDeuxieme(retardMs: Long): Long {
        val p = Poste(breakIn = 1)
        val lente = object : CwEmissionPc.Cle {
            override val nom = "poste lent"; override val simulee = false
            val envoyes = ArrayList<Long>()
            override fun refus(): String? = null
            override suspend fun envoie(texte: String, wpm: Int): Boolean { envoyes += t; t += retardMs; return true }
            override suspend fun arrete() {}
        }
        val a = ArmementSession({ "F4IOZ" }, { t }, manuel = false)
        val c = CwEmissionPc(StockageMemoire(), a, { lente }, { "JN18FS" }, { 145_950_000L }, { t }, p); c.simulation = false
        val debut = t
        assertNull(c.envoie(null, "CQ CQ CQ DE F4IOZ F4IOZ F4IOZ CQ SAT K", true, true, 25))
        while (lente.envoyes.size < 2) { t += 10; c.tic(); check(t - debut < 60_000) }
        return lente.envoyes[1] - debut
    }

    /** A piece the rig took late (it waited for its turn between two Doppler rounds) moves the next ones by as much: never on top of it. */
    @Test fun un_morceau_pris_en_retard_decale_les_suivants() {
        val alheure = departDuDeuxieme(0)
        val enRetard = departDuDeuxieme(700)
        assertTrue("$alheure → $enRetard", enRetard - alheure in 690L..720L)
    }

    /**
     * The PC station against its simulated IC-9700, the satellite followed: while a CW text is held (the rig keys it), the
     * Doppler loop goes on writing the frequencies, and each piece of text (14 0C, 17 …) reaches the line between two rounds,
     * never inside one that selected the other band (07 D1 … 07 D0) — the fake CI-V port records every frame in order.
     */
    @Test fun les_morceaux_de_texte_passent_entre_deux_tours_pendant_que_le_doppler_continue() = runBlocking {
        val iss = Catalogue.lisTle(File(dossier, "amsat-tle.txt").readText()).first()
        val passage = PassPredictor().upcomingPasses(iss, Observer(48.77, 2.46), iss.epochMs!!, 48, 10.0).first()
        var heure = (passage.aosEpochMs + passage.losEpochMs) / 2 - 60_000
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee, horloge = { heure })
        st.settings.manualLocator = "JN18FS"
        st.demarre()
        assertTrue(st.suis(25544))
        attends { st.etat.value.position != null && st.etat.value.emetteurs.isNotEmpty() }
        st.connecteCat("SIM", 0, 0)
        attends { st.pilotageDoppler() && st.posteSimule?.satMode == true }
        val sim = st.posteSimule!!
        attends { sim.subMode == 0x00 && sim.mainMode == 0x01 }
        // The uplink in CW (the operator's gesture), as the rig's keyer wants it.
        assertNull(CwEmissionPc.PosteStation(st).monteeCw(true))
        st.tientDopplerPourTexteCw(true)
        fun trames(): List<ByteArray> { while (true) runCatching { return sim.received.toList() } }
        val debut = trames().size
        repeat(6) {
            heure += 10_000   // the satellite moves on: Doppler writes are due
            assertTrue(st.texteCwEntreDeuxTours("CQ CQ DE F4IOZ", 22))
            Thread.sleep(400)
        }
        st.tientDopplerPourTexteCw(false)
        val l = trames()
        var autreBande = false
        val ordre = ArrayList<Char>()
        l.forEachIndexed { i, f ->
            val cmd = f.getOrElse(4) { 0 }.toInt() and 0xFF
            val d0 = f.getOrElse(5) { 0 }.toInt() and 0xFF
            if (cmd == 0x07 && (d0 == 0xD1 || d0 == 0x01)) autreBande = true
            if (cmd == 0x07 && (d0 == 0xD0 || d0 == 0x00)) autreBande = false
            if (i < debut) return@forEachIndexed
            if (cmd == 0x17 || (cmd == 0x14 && d0 == 0x0C)) {
                assertFalse("a piece of text inside a round that selected the other band (frame $i)", autreBande)
                ordre += 'T'
            }
            if (cmd == 0x05 && f.size > 7) ordre += 'F'
        }
        assertEquals("six pieces sent", 6, sim.messagesCw.size)
        val s = ordre.joinToString("")
        assertTrue("Doppler writes between the pieces of text: $s", s.trim('F').count { it == 'F' } > 0)
    }
}
