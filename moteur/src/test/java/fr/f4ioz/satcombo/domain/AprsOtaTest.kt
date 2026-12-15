package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.AprsOta.Commande
import fr.f4ioz.satcombo.domain.AprsOta.Phase
import fr.f4ioz.satcombo.domain.AprsOta.Reponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AprsOtaTest {
    // ------------------------------------------------------------------ the texts to send (the handbook's examples)

    @Test fun les_commandes_sont_celles_du_manuel() {
        assertEquals("PING hello there", AprsOta.texte(Commande.Ping("hello there")))
        assertEquals("PING", AprsOta.texte(Commande.Ping()))
        assertEquals("CQ!", AprsOta.texte(Commande.Cq()))
        assertEquals("CQ", AprsOta.texte(Commande.Cq(machine = false)))
        assertEquals("CHASE K7ABC-6 greetings from mike", AprsOta.texte(Commande.Chase("k7abc-6", "greetings from mike")))
        assertEquals("CHASE K7ABC", AprsOta.texte(Commande.Chase("@K7ABC")))
        assertEquals("HOST op from the track at our high school", AprsOta.texte(Commande.Host("op from the track at our high school")))
        assertEquals("HOST", AprsOta.texte(Commande.Host()))
        assertEquals("QSL W1XYZ-5 thx for the contact 73", AprsOta.texte(Commande.Qsl("W1XYZ-5", "thx for the contact 73")))
        assertEquals("DONE gotta go thx 73", AprsOta.texte(Commande.Done("gotta go thx 73")))
        assertEquals("DONE K7ABC-6", AprsOta.texte(Commande.QuitteBlasts("K7ABC-6")))
        assertEquals("STAY", AprsOta.texte(Commande.Stay))
        assertEquals("TIME", AprsOta.texte(Commande.Temps()))
        assertEquals("TIME!", AprsOta.texte(Commande.Temps(machine = true)))
        assertEquals("CHASERS!", AprsOta.texte(Commande.Chasers()))
        assertEquals("BLAST moving to the north summit", AprsOta.texte(Commande.Blast("moving to the north summit")))
        assertEquals("BLAST K7ABC-6 thanks, 73", AprsOta.texte(Commande.Blast("thanks, 73", "K7ABC-6")))
        assertEquals("INFO", AprsOta.texte(Commande.Info()))
        assertEquals("INFO! K7ABC", AprsOta.texte(Commande.Info("K7ABC", machine = true)))
        assertEquals("PLAN 2026-08-12T18:30Z lake op, HT and a wire", AprsOta.texte(Commande.Plan("2026-08-12T18:30Z", "lake op, HT and a wire")))
        assertEquals("UNPLAN 2026-08-12T18:30Z", AprsOta.texte(Commande.Unplan("2026-08-12T18:30Z")))
        assertEquals("HELP", AprsOta.texte(Commande.Help))
    }

    @Test fun un_texte_long_est_coupe_a_67_caracteres_en_ascii() {
        val t = AprsOta.texte(Commande.Host("lakeshore op, HT and a signal stick — très très très long à lire et à entendre ~ | {"))
        assertTrue(t.length <= 67)
        assertTrue(t.all { it.code in 32..126 && it !in "|~{" })
    }

    // ------------------------------------------------------------------ what the bot says (the handbook's examples, word for word)

    @Test fun pong_dit_par_ou_on_est_passe() {
        val a = AprsOta.analyse("PONG heard on RF hello there") as Reponse.Pong
        assertTrue(a.rf); assertEquals("hello there", a.texte)
        val b = AprsOta.analyse("PONG heard on APRS-IS hello there") as Reponse.Pong
        assertFalse(b.rf)
    }

    @Test fun cq_machine_en_deux_pages_avec_un_hote_sans_carre() {
        val p1 = AprsOta.analyse("CQ! 1/2 5 K0TFU-1 CN87xo 12 K7ABC-6 DN40bs 45 WB4BOR-5 _ 60") as Reponse.CqMachine
        assertEquals(1, p1.page); assertEquals(2, p1.pages); assertEquals(5, p1.total)
        assertEquals(listOf("K0TFU-1", "K7ABC-6", "WB4BOR-5"), p1.ops.map { it.station })
        assertEquals("CN87xo", p1.ops[0].carre); assertEquals(12, p1.ops[0].minutesRestantes)
        assertNull(p1.ops[2].carre); assertEquals(60, p1.ops[2].minutesRestantes)
        val p2 = AprsOta.analyse("CQ! 2/2 5 NW5W-1 EM12ab 78 VE3XBI-9 FN03hr 90") as Reponse.CqMachine
        assertEquals(2, p2.ops.size)
        // A field past the ones known is ignored, not an error.
        assertEquals(1, (AprsOta.analyse("CQ! 1/1 1 K7ABC-6 DN40bs 45 extra") as Reponse.CqMachine).ops.size)
    }

    @Test fun cq_sans_op_et_cq_humain() {
        assertTrue(AprsOta.analyse("CQ! 1/1 0") is Reponse.CqMachine)
        assertEquals(0, (AprsOta.analyse("CQ! 1/1 0") as Reponse.CqMachine).ops.size)
        assertTrue(AprsOta.analyse("No ops on the air. Send HOST to start one.") is Reponse.AucunOp)
        val h = AprsOta.analyse("K7ABC-6 K0TFU-1 WB4BOR-5 NW5W-1") as Reponse.Indicatifs
        assertEquals(listOf("K7ABC-6", "K0TFU-1", "WB4BOR-5", "NW5W-1"), h.stations)
        val p = AprsOta.analyse("(2/2) NW5W-1 VE3XBI-9 more at aprsota.org/now") as Reponse.Indicatifs
        assertEquals(2, p.page); assertEquals(2, p.pages); assertTrue(p.suite); assertEquals(2, p.stations.size)
    }

    @Test fun chasser_les_messages_du_bot() {
        val d = AprsOta.analyse("Send a position report within 5 mins to chase K7ABC-6") as Reponse.DemandePositionChase
        assertEquals(5, d.minutes); assertEquals("K7ABC-6", d.hote)
        val c = AprsOta.analyse("Now chasing K7ABC-6 DN40fb. aprsota.org/K7ABC/ops/3") as Reponse.Chasing
        assertEquals("K7ABC-6", c.hote); assertEquals("DN40fb", c.lieu); assertEquals("K7ABC", c.indicatifHote); assertEquals(3, c.numeroOp)
        val desc = AprsOta.analyse("K7ABC-6: op from the track at our high school") as Reponse.Description
        assertEquals("op from the track at our high school", desc.texte)
        val q = AprsOta.analyse("DE K7ABC-6 QSL thx for the contact 73") as Reponse.QslRelayee
        assertEquals("K7ABC-6", q.hote); assertEquals("thx for the contact 73", q.message)
        val l = AprsOta.analyse("Chase limit reached. Send CHASE K7ABC again in 4 min.") as Reponse.Limite
        assertEquals("K7ABC", l.hote); assertEquals(4, l.minutes)
        val pb = AprsOta.analyse("No beacon received. Send CHASE K7ABC to try again.") as Reponse.PasDeBalise
        assertEquals("CHASE", pb.commande); assertEquals("K7ABC", pb.cible)
    }

    @Test fun heberger_les_messages_du_bot() {
        assertEquals(5, (AprsOta.analyse("Send a position report within 5 mins to go on the air") as Reponse.DemandePositionHote).minutes)
        val a = AprsOta.analyse("K7ABC-6 is on the air from DN40fb. aprsota.org/K7ABC") as Reponse.EnLAir
        assertEquals("K7ABC-6", a.station); assertEquals("DN40fb", a.lieu)
        val de = AprsOta.analyse("DE W1XYZ-5 DN40fb greetings from mike") as Reponse.DeChasseur
        assertEquals("W1XYZ-5", de.chasseur); assertEquals("DN40fb", de.carre); assertEquals("greetings from mike", de.message)
        assertTrue(AprsOta.analyse("Beacon arrived on APRS-IS, not RF. aprsota.org/handbook/host-an-op") is Reponse.BaliseSurAprsIs)
        assertTrue(AprsOta.analyse("Beacons had no usable position. Send HOST to try again.") is Reponse.BaliseSansPosition)
        assertTrue(AprsOta.analyse("Must transmit via RF to host. aprsota.org/handbook/host-an-op") is Reponse.HostSansRf)
        assertEquals("HOST", (AprsOta.analyse("No beacon received. Send HOST to try again.") as Reponse.PasDeBalise).commande)
        val s = AprsOta.analyse("Staying on the air. Off the air in 34 minutes, max 55 minutes") as Reponse.Reste
        assertEquals(34, s.minutesRestantes); assertEquals(55, s.plafond)
        assertTrue((AprsOta.analyse("At the 2 hour max. Off the air in 12 minutes.") as Reponse.Reste).auPlafond)
        val t = AprsOta.analyse("Off the air in 35 minutes, max 95 minutes. STAY adds 30 mins") as Reponse.Temps
        assertEquals(35, t.minutesRestantes); assertEquals(95, t.plafond); assertEquals(30, t.stayAjoute)
        val tm = AprsOta.analyse("TIME! 35 95") as Reponse.Temps
        assertEquals(35, tm.minutesRestantes); assertEquals(95, tm.plafond)
        val ch = AprsOta.analyse("CHASERS! 1/1 3 W1XYZ-5 N0CALL-7 KJ4HQS-15") as Reponse.ChasersMachine
        assertEquals(3, ch.total); assertEquals(3, ch.stations.size)
        assertEquals(0, (AprsOta.analyse("CHASERS! 1/1 0") as Reponse.ChasersMachine).stations.size)
        assertTrue(AprsOta.analyse("No one is waiting on your QSL.") is Reponse.PersonneNAttend)
        assertTrue(AprsOta.analyse("Op complete: 5 QSOs, 7 pts, 1 unanswered. aprsota.org/K7ABC") is Reponse.OpTerminee)
    }

    @Test fun info_humain_et_machine() {
        assertEquals(3, (AprsOta.analyse("3 chasing, 5 QSOs, 5 pts, 22 min left. STAY adds 30 mins") as Reponse.InfoMonOp).chasseurs)
        val autre = AprsOta.analyse("K7ABC-6 on the air from DN40fb, 5 QSOs, 22 min left") as Reponse.InfoAutre
        assertEquals("DN40fb", autre.lieu); assertEquals(22, autre.minutesRestantes)
        assertTrue(AprsOta.analyse("K7III isn't hosting an op. Send CQ or see aprsota.org/now") is Reponse.InfoPasHote)
        assertEquals("lakeshore op, HT and a signal stick", (AprsOta.analyse("INFO! K7ABC-6 DESC lakeshore op, HT and a signal stick") as Reponse.InfoDescription).texte)
        val rec = AprsOta.analyse("INFO! K7ABC-6 DN40bs 45 12 3 11 40.0542 -111.5250") as Reponse.InfoMachine
        assertEquals("DN40bs", rec.op.carre); assertEquals(45, rec.op.minutesRestantes); assertEquals(12, rec.op.qsos); assertEquals(3, rec.op.chasseurs)
        assertEquals(11, rec.op.points); assertEquals(40.0542, rec.op.lat!!, 1e-6); assertEquals(-111.5250, rec.op.lon!!, 1e-6)
        assertEquals("K7III", (AprsOta.analyse("INFO! K7III NIL") as Reponse.InfoAbsent).indicatif)
    }

    @Test fun blast_plan_et_refus() {
        val b = AprsOta.analyse("BLAST K7ABC-6: moving to the north summit") as Reponse.Blast
        assertEquals("K7ABC-6", b.de); assertNull(b.sur); assertEquals("moving to the north summit", b.texte)
        val b2 = AprsOta.analyse("BLAST W1XYZ-5 on K7ABC: thanks for the contact, 73") as Reponse.Blast
        assertEquals("W1XYZ-5", b2.de); assertEquals("K7ABC", b2.sur)
        assertEquals(3, (AprsOta.analyse("Blast sent to 3 stations.") as Reponse.BlastEnvoye).destinataires)
        assertEquals("12 Aug 2026 18:30Z", (AprsOta.analyse("Op planned for 12 Aug 2026 18:30Z. aprsota.org/plans") as Reponse.Plan).quand)
        assertEquals("12 Aug 2026 18:30Z", (AprsOta.analyse("Plan for 12 Aug 2026 18:30Z canceled.") as Reponse.PlanAnnule).quand)
        assertTrue(AprsOta.analyse("CQ finds an op. CHASE it. HOST your own. More at aprsota.org/help") is Reponse.Aide)
        for ((t, code) in listOf(
            "K7XYZ is not on the air. See aprsota.org/now" to "pas_en_l_air", "You cannot chase your own op" to "sa_propre_op",
            "Already chasing K7ABC. Wait for their QSL." to "deja_en_chasse", "You already have an op on the air" to "deja_hote",
            "Going quiet for maintenance. No new ops. aprsota.org" to "maintenance", "Unknown command. Send HELP or see aprsota.org/help" to "commande_inconnue",
            "Your op is run by K7ABC-6. Send QSL from it." to "autre_station", "QSL needs an op on the air. Send HOST to start one." to "sans_op",
            "No chase from W1XYZ to confirm" to "pas_de_chase", "W1XYZ-5 is waiting on your QSL. Send QSL W1XYZ-5." to "attend_qsl",
            "K7ABC went off the air. Send CQ to find another op." to "hote_parti",
        )) {
            val r = AprsOta.analyse(t)
            if (code == "hote_parti") assertTrue(t, r is Reponse.HoteParti) else assertEquals(t, code, (r as Reponse.Refus).code)
        }
        assertTrue(AprsOta.analyse("quelque chose d'imprévu").let { it is Reponse.Inconnu })
    }

    @Test fun le_resume_francais_existe_pour_chaque_reponse() {
        for (t in listOf("PONG heard on RF hi", "CQ! 1/1 1 K7ABC-6 DN40bs 45", "Now chasing K7ABC-6 DN40fb. aprsota.org/K7ABC/ops/3", "DE K7ABC-6 QSL thx", "Blast sent to 3 stations.", "x y z"))
            assertTrue(t, AprsOta.resume(AprsOta.analyse(t)).isNotBlank())
        assertTrue(AprsOta.resume(AprsOta.analyse("PONG heard on APRS-IS")).contains("Internet"))
    }

    // ------------------------------------------------------------------ the session

    private class Horloge(var t: Long = 1_800_000_000_000L)

    private fun session(h: Horloge) = AprsOta.Session({ "F4IOZ-7" }, { "JN18FS" }, { h.t })

    @Test fun ping_puis_cq_donnent_les_hotes_avec_distance() {
        val h = Horloge(); val s = session(h)
        s.commandeEnvoyee(Commande.Ping("test")); assertEquals(Phase.PING_ATTENDU, s.etat().phase)
        s.recu("PONG heard on RF test"); assertEquals(Phase.PING_OK, s.etat().phase); assertTrue(s.etat().ping!!.rf)
        s.commandeEnvoyee(Commande.Cq()); assertEquals(Phase.CQ_ATTENDU, s.etat().phase)
        s.recu("CQ! 1/2 3 K0TFU-1 CN87xo 12 K7ABC-6 DN40bs 45")
        s.recu("CQ! 2/2 3 EA4XYZ-9 IN80ab 70")
        val e = s.etat()
        assertEquals(Phase.HOTES, e.phase); assertEquals(3, e.hotes.size)
        assertEquals("EA4XYZ-9", e.hotes[2].station)
        assertTrue(e.hotes.all { it.distanceKm != null && it.distanceKm!! > 0 })
        assertEquals(h.t + 70 * 60_000L, e.hotes[2].finMs)
    }

    @Test fun cq_humain_donne_les_indicatifs_sans_carre() {
        val h = Horloge(); val s = session(h)
        s.commandeEnvoyee(Commande.Cq(machine = false))
        s.recu("K7ABC-6 K0TFU-1 WB4BOR-5")
        assertEquals(listOf("K7ABC-6", "K0TFU-1", "WB4BOR-5"), s.etat().hotes.map { it.station })
        assertNull(s.etat().hotes[0].distanceKm)
    }

    @Test fun un_contact_de_chasseur_de_bout_en_bout() {
        val h = Horloge(); val s = session(h)
        s.commandeEnvoyee(Commande.Chase("K7ABC", "greetings from mike"))
        assertEquals(Phase.CHASE_ENVOYE, s.etat().phase); assertEquals("K7ABC", s.etat().cible)
        h.t += 5_000
        s.recu("Send a position report within 5 mins to chase K7ABC-6")
        assertEquals(Phase.POSITION_ATTENDUE, s.etat().phase)
        assertEquals(5 * 60_000L, s.etat().restantMs(h.t))
        h.t += 60_000; s.positionEnvoyee(); assertEquals(Phase.BALISE_ENVOYEE, s.etat().phase)
        h.t += 20_000
        s.recu("Now chasing K7ABC-6 DN40fb. aprsota.org/K7ABC/ops/3")
        s.recu("K7ABC-6: op from the track at our high school")
        assertEquals(Phase.EN_CHASSE, s.etat().phase)
        h.t += 120_000
        s.recu("DE K7ABC-6 QSL thx for the contact 73")
        val e = s.etat()
        assertEquals(Phase.QSL_RECUE, e.phase); assertEquals(1, e.qsos.size)
        val q = e.qsos[0]
        assertEquals(AprsOta.QsoOta.Role.CHASSEUR, q.role); assertEquals("K7ABC", q.indicatif); assertEquals("DN40fb", q.carre)
        assertEquals("APRS OTA op n° 3 : thx for the contact 73", q.commentaire); assertEquals("APRS", q.mode)
        assertEquals("aprsota.org/K7ABC/ops/3", q.url)
        assertTrue(s.evenements().any { it is AprsOta.Evenement.Qso })
    }

    @Test fun la_position_qui_n_arrive_pas_expire_apres_cinq_minutes() {
        val h = Horloge(); val s = session(h)
        s.commandeEnvoyee(Commande.Chase("K7ABC"))
        s.recu("Send a position report within 5 mins to chase K7ABC-6")
        h.t += 4 * 60_000; s.tic(); assertEquals(Phase.POSITION_ATTENDUE, s.etat().phase)
        h.t += 2 * 60_000; s.tic()
        assertEquals(Phase.CHASSE_ECHEC, s.etat().phase)
        assertTrue(s.evenements().any { it is AprsOta.Evenement.Delai })
        // The bot's own « No beacon received » says the same.
        val h2 = Horloge(); val s2 = session(h2)
        s2.commandeEnvoyee(Commande.Host("test")); s2.recu("Send a position report within 5 mins to go on the air")
        s2.recu("No beacon received. Send HOST to try again.")
        assertEquals(Phase.HOST_ECHEC, s2.etat().phase)
    }

    @Test fun un_hote_de_bout_en_bout_avec_chasseurs_et_qsl() {
        val h = Horloge(); val s = session(h)
        s.commandeEnvoyee(Commande.Host("op from the park"))
        s.recu("Send a position report within 5 mins to go on the air")
        assertEquals(Phase.POSITION_HOTE_ATTENDUE, s.etat().phase)
        s.positionEnvoyee()
        s.recu("F4IOZ-7 is on the air from JN18fs. aprsota.org/F4IOZ")
        val e = s.etat()
        assertEquals(Phase.EN_L_AIR, e.phase); assertEquals(h.t + 60 * 60_000L, e.finOpMs)
        h.t += 10 * 60_000
        s.recu("DE W1XYZ-5 DN40fb greetings from mike")
        s.recu("DE N0CALL-7 EM12ab hello")
        assertEquals(2, s.etat().chasseurs.size); assertEquals("DN40fb", s.etat().chasseurs[0].carre)
        // The host's action: QSL to a chaser (the text goes out by the page; the engine then notes the contact).
        s.commandeEnvoyee(Commande.Qsl("W1XYZ", "thx 73"))
        val q = s.etat().qsos.single()
        assertEquals(AprsOta.QsoOta.Role.HOTE, q.role); assertEquals("W1XYZ", q.indicatif); assertEquals("DN40fb", q.carre); assertEquals("thx 73", q.message)
        assertTrue(s.etat().chasseurs.first { it.station == "W1XYZ-5" }.qslEnvoyee)
        // STAY and TIME move the end.
        h.t += 60_000
        s.recu("Staying on the air. Off the air in 80 minutes, max 100 minutes")
        assertEquals(h.t + 80 * 60_000L, s.etat().finOpMs)
        s.recu("Op complete: 1 QSOs, 1 pts. aprsota.org/F4IOZ"); assertEquals(Phase.OP_FINIE, s.etat().phase)
    }

    @Test fun un_hote_trop_longtemps_en_l_air_le_signale() {
        val h = Horloge(); val s = session(h)
        s.commandeEnvoyee(Commande.Host()); s.recu("Send a position report within 5 mins to go on the air"); s.positionEnvoyee()
        s.recu("F4IOZ-7 is on the air from JN18fs. aprsota.org/F4IOZ")
        h.t += 61 * 60_000; s.tic()
        assertEquals(Phase.OP_FINIE, s.etat().phase)
    }

    @Test fun host_refuse_hors_radio_et_hote_parti() {
        val h = Horloge(); val s = session(h)
        s.commandeEnvoyee(Commande.Host()); s.recu("Must transmit via RF to host. aprsota.org/handbook/host-an-op")
        assertEquals(Phase.HOST_ECHEC, s.etat().phase)
        val s2 = session(Horloge())
        s2.commandeEnvoyee(Commande.Chase("K7ABC")); s2.recu("Send a position report within 5 mins to chase K7ABC-6")
        s2.positionEnvoyee(); s2.recu("Now chasing K7ABC-6 DN40fb. aprsota.org/K7ABC/ops/3")
        s2.recu("K7ABC went off the air. Send CQ to find another op.")
        assertEquals(Phase.CHASSE_ECHEC, s2.etat().phase)
        val s3 = session(Horloge())
        s3.commandeEnvoyee(Commande.Chase("K7XYZ")); s3.recu("K7XYZ is not on the air. See aprsota.org/now")
        assertEquals(Phase.CHASSE_ECHEC, s3.etat().phase)
    }

    @Test fun le_fil_garde_ce_qui_est_parti_et_ce_qui_est_revenu() {
        val h = Horloge(); val s = session(h)
        s.commandeEnvoyee(Commande.Ping("x")); s.recu("PONG heard on RF x")
        val fil = s.etat().fil
        assertEquals(2, fil.size); assertEquals(AprsOta.Ligne.Sens.ENVOYE, fil[0].sens); assertEquals("PING x", fil[0].texte)
        assertEquals(AprsOta.Ligne.Sens.RECU, fil[1].sens)
        assertNotNull(AprsOta.distanceKm("JN18FS", "DN40bs")); assertNull(AprsOta.distanceKm("", "DN40bs"))
    }
}
