/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.domain.Ft8Qso
import fr.f4ioz.satcombo.domain.Pileup
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F4IOZ's evening of 14/12/2026 replayed: FT8 terrestrial on 144.174 MHz, « Émission automatique » ticked, the station's own settings
 * (repeat the CQ ×3, answer by itself, chain, automatic CQ of a new country / square), contacts written to the log as they end.
 * Simulated sequencer and rig: the decodes land 300 ms after their slot's end, as the slots recorded that evening show (0.1–0.8 s).
 */
class Ft8AutoTerrestreTest {
    private class Ecoute : Ft8Ecoute {
        override var mode = "FT8"
        override var entendus: List<Ft8Entendu> = emptyList()
        override var enMarche = true
        override var presse = false
        override var derniereTrancheDecodee = -1L
        override var qsoEnCours: Ft8Decodeur.Apriori? = null
        override var reponseRapide = false
    }
    private class Poste : Ft8Poste {
        var cle = false
        override fun refus(): String? = null
        override fun appuie(client: String, distant: Boolean, adresse: String): String? { cle = true; return null }
        override fun vie(client: String) = cle
        override fun relache(raison: String) { cle = false }
        override fun tenuPar(client: String) = cle
        override fun raisonEtat() = ""
        override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String? = null
        override fun sonVers() = JSONObject()
    }

    private val duree = 15_000L
    private val ecoute = Ecoute()
    /** 16:47:30 UTC, 14/12/2026: our CQ's slot (even). */
    private val h164730 = 1_797_266_850_000L
    private var t = h164730 - 2_000L
    private val poste = Poste()
    /** What was sent, (slot start, text). */
    private val envoyes = ArrayList<Pair<Long, String>>()
    private val sauts = ArrayList<String>()
    /** Every line written to the TX journal. */
    private val journal = ArrayList<String>()
    private val carnet = LinkedHashMap<String, Long>()
    /** Every contact written to the log, in order (a contact written twice shows twice). */
    private val notes = ArrayList<String>()

    /** What reading the log costs (ms of the clock): the station's 4549 contacts, 1.7 MB of JSON read and parsed, measured 140–400 ms. */
    private var coutConnu = 0L
    /** The rig's USB-D: asked when the coeur wants it, ready one CAT round later (null: not asked). */
    private var donneesDepuis: Long? = null
    private val rondeCatMs = 800L
    private lateinit var c0: Ft8EmissionCoeur

    private fun coeur(): Ft8EmissionCoeur {
        val s = StockageMemoire()
        val c = Ft8EmissionCoeur(s, ecoute, poste, { "F4IOZ" }, { "JN18FS" }, horloge = { t }, simule = { false },
            noteur = { f, _, _, _ -> carnet[Pileup.base(f.indicatif)] = t; notes.add(f.indicatif); null },
            modeDonnees = object : Ft8EmissionCoeur.ModeDonnees {
                override fun possible() = true
                override fun pret() = donneesDepuis?.let { t - it >= rondeCatMs } ?: false
                override fun modePoste(): String? = "USB-D"
            })
        c0 = c
        c.metAuto(true, true)
        c.cqRepete = true; c.cqMax = 3; c.autoCqPays = true; c.autoCqCarre = true
        c.connu = { t += coutConnu; Pileup.Connu(recents = HashMap(carnet)) }
        c.journalTx = { _, l -> journal.add(l); if (l.startsWith("SAUT")) sauts.add(l) }
        c.auEnvoi = { texte, tranche, _ -> envoyes.add(tranche to texte) }
        return c
    }

    private fun hms(ms: Long) = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))

    /** Lines heard, by the slot (start, UTC ms) they were sent in: published 300 ms after its end. */
    private val programme = HashMap<Long, List<Ft8Entendu>>()
    private fun entend(tranche: Long, texte: String, de: String, snr: Int, hz: Int, ap: Boolean = false) {
        val mots = texte.split(" ")
        val loc = mots.getOrNull(2)?.takeIf { Regex("[A-R]{2}[0-9]{2}").matches(it) }
        val a = if (mots[0] == "CQ") null else mots[0]
        programme[tranche] = programme[tranche].orEmpty() + Ft8Entendu(tranche, texte, de, a, loc, hz, snr, 0.6, "FT8", ap = ap)
    }

    /** The page open (it says « still there » each tick); false: closed, nothing asks. */
    private var pageOuverte = true

    private fun pas(c: Ft8EmissionCoeur, jusqua: Long) {
        while (t < jusqua) {
            t += 20
            val fin = Ft8Qso.tranche(t, false) * duree - duree
            if (ecoute.derniereTrancheDecodee < fin && t - (fin + duree) >= 300) {
                programme[fin]?.let { ecoute.entendus = it + ecoute.entendus }
                ecoute.derniereTrancheDecodee = fin
            }
            // The CAT loop: the data mode follows the coeur's wish one round later, and is put back when no longer wanted.
            if (c.veutDonnees) { if (donneesDepuis == null) donneesDepuis = t } else donneesDepuis = null
            if (pageOuverte) c.vie()
            c.tic(t)
        }
    }

    private fun s(hhmmss: String): Long {
        val (h, m, sec) = hhmmss.split(":").map { it.toLong() }
        return h164730 - (16 * 3600 + 47 * 60 + 30) * 1000L + (h * 3600 + m * 60 + sec) * 1000L
    }

    @Test fun un_appel_recu_au_repos_part_au_creneau_suivant() {
        coutConnu = 300
        val c = coeur()
        // Nothing under way: F4LHZ calls me at 16:50:15; the answer goes at 16:50:30.
        entend(s("16:50:15"), "F4IOZ F4LHZ JN18", "F4LHZ", -5, 1814)
        entend(s("16:50:45"), "F4IOZ F4LHZ R-07", "F4LHZ", 3, 1818)
        entend(s("16:51:15"), "F4IOZ F4LHZ 73", "F4LHZ", 2, 1818)
        t = s("16:50:00"); pas(c, s("16:52:30"))
        assertEquals(envoyes.map { hms(it.first) + " " + it.second }.toString(),
            listOf("16:50:30 F4LHZ F4IOZ -05", "16:51:00 F4LHZ F4IOZ RR73"), envoyes.map { hms(it.first) + " " + it.second })
        assertTrue("noté : $carnet", "F4LHZ" in carnet)
        assertTrue("pas de saut : $sauts", sauts.isEmpty())
    }

    @Test fun la_soiree_du_14_12_rejouee() {
        coutConnu = 300
        val c = coeur()
        t = s("16:47:29"); assertEquals(null, c.appelleCq())
        // What the station heard that evening (the RX journal), slot by slot.
        entend(s("16:48:15"), "F4IOZ F5JRN JN18", "F5JRN", -2, 1578)
        entend(s("16:48:45"), "F4IOZ F5JRN R+08", "F5JRN", -6, 1575)
        entend(s("16:49:15"), "F4IOZ F5JRN 73", "F5JRN", -4, 1585)
        entend(s("16:49:15"), "F4IOZ F4LHZ JN18", "F4LHZ", -5, 1814)
        entend(s("16:49:45"), "F4IOZ F4LHZ R-07", "F4LHZ", 3, 1818)
        entend(s("16:50:15"), "F4IOZ F4LHZ 73", "F4LHZ", 2, 1818)
        pas(c, s("16:52:30"))
        val vus = envoyes.map { hms(it.first) + " " + it.second }
        assertEquals(vus.toString(), listOf(
            "16:47:30 CQ F4IOZ JN18",
            // « Répéter mon CQ » (3 at most): the second, nobody having answered yet.
            "16:48:00 CQ F4IOZ JN18",
            // F5JRN's call of 16:48:15 answered in the very next slot, its R+08 likewise.
            "16:48:30 F5JRN F4IOZ -02",
            "16:49:00 F5JRN F4IOZ RR73",
            // F5JRN's 73 heard, the contact over and noted; F4LHZ, calling since 16:49:15, is answered at once.
            "16:49:30 F4LHZ F4IOZ -05",
            "16:50:00 F4LHZ F4IOZ RR73",
        ), vus)
        // No 73 after our RR73 (their 73 closes it), and no « already worked » line for the partner of the contact under way.
        assertTrue("sauts : $sauts", sauts.isEmpty())
        assertTrue("notés : $carnet", carnet.keys.containsAll(listOf("F5JRN", "F4LHZ")))
    }

    /** DF0FHK's lines of 19:09–19:17 on 14/12 (the RX journal): it answers « -18 » eight times without hearing us, then RR73. */
    private fun programmeDf0fhk() {
        entend(s("19:09:30"), "CQ DF0FHK JO30", "DF0FHK", -14, 1890)
        entend(s("19:10:00"), "CQ DF0FHK JO30", "DF0FHK", -12, 1893)
        entend(s("19:11:30"), "DF1MP DF0FHK RR73", "DF0FHK", -18, 1888)
        for ((h, snr) in listOf("19:12:00" to -21, "19:12:30" to -21, "19:13:00" to -17, "19:13:30" to -14, "19:14:00" to -20, "19:14:30" to -19,
                "19:15:00" to -20, "19:15:30" to -14, "19:16:00" to -16, "19:16:30" to -18)) entend(s(h), "F4IOZ DF0FHK -18", "DF0FHK", snr, 1903)
        entend(s("19:17:00"), "F4IOZ DF0FHK RR73", "DF0FHK", -15, 1901)
    }

    /** The operator's double-click on DF0FHK's CQ of 19:10:00, a few seconds before our slot of 19:10:45. */
    private fun clicDf0fhk(c: Ft8EmissionCoeur) {
        t = s("19:10:40")
        assertEquals(null, c.repond(Ft8Qso.Recu("CQ DF0FHK JO30", "DF0FHK", null, "JO30", -12, 1893, s("19:10:00"), true)))
    }

    private fun vus() = envoyes.map { hms(it.first) + " " + it.second }

    @Test fun df0fhk_du_14_12_la_reponse_part_au_creneau_suivant_et_ne_s_arrete_pas_tant_qu_il_repond() {
        coutConnu = 300
        val c = coeur()
        programmeDf0fhk()
        clicDf0fhk(c)
        pas(c, s("19:18:00"))
        // Tx1 three times (no answer: it was ending its contact with DF1MP), its « -18 » of 19:12:00 answered at 19:12:15, then the same
        // R-21 as long as it repeats its report (it did not hear us): it is not silent, the contact is not closed (on the air: a gap at
        // 19:15:15 and a click needed). Its RR73 of 19:17:00: our 73 at 19:17:15.
        val attendu = listOf("19:10:45 DF0FHK F4IOZ JN18", "19:11:15 DF0FHK F4IOZ JN18", "19:11:45 DF0FHK F4IOZ JN18") +
            listOf("19:12:15", "19:12:45", "19:13:15", "19:13:45", "19:14:15", "19:14:45", "19:15:15", "19:15:45", "19:16:15", "19:16:45").map { "$it DF0FHK F4IOZ R-21" } +
            "19:17:15 DF0FHK F4IOZ 73"
        assertEquals(vus().toString(), attendu, vus())
        assertFalse(c.pause)
        assertTrue("noté : $carnet", "DF0FHK" in carnet)
    }

    @Test fun arreter_avec_rester_en_auto_coupe_le_contact_sans_pause_et_echap_met_toujours_en_pause() {
        coutConnu = 300
        val c = coeur()
        assertFalse("décoché d'origine", c.autoReste)
        c.reglage(mapOf("reste" to "1")); assertTrue(c.autoReste); assertTrue(c.json().getJSONObject("auto").getBoolean("reste"))
        programmeDf0fhk()
        clicDf0fhk(c)
        pas(c, s("19:11:40"))
        c.arreteBouton()
        assertTrue(c.autoMarche); assertFalse(c.pause); assertFalse(c.arme); assertEquals(null, c.sequence.partenaire)
        assertFalse(journal.toString(), journal.any { it.startsWith("PAUSE") })
        // Its « -18 » of 19:12:00: the station just stopped is not called again by itself.
        pas(c, s("19:12:40"))
        assertEquals(listOf("19:10:45 DF0FHK F4IOZ JN18", "19:11:15 DF0FHK F4IOZ JN18"), vus())
        assertFalse(c.pause)
        // Échap, the TX light: the ordinary stop, always a pause.
        c.arrete()
        assertTrue(c.pause)
        // Already paused: the button does not start it again.
        c.arreteBouton(); assertTrue(c.pause)
        // Unticked: the button pauses.
        assertEquals(null, c.metAuto(true, true)); c.autoReste = false
        c.arreteBouton(); assertTrue(c.pause)
    }

    @Test fun stop_met_en_pause_le_dit_en_grand_et_reprendre_l_auto_repart() {
        coutConnu = 300
        val c = coeur()
        programmeDf0fhk()
        clicDf0fhk(c)
        pas(c, s("19:11:40"))
        // The operator's STOP (the button, or Échap while a message is armed): the automation pauses, the box stays ticked.
        c.arrete()
        assertTrue(c.autoMarche); assertTrue(c.pause); assertEquals("arrêt demandé", c.pauseRaison); assertEquals(s("19:11:40"), c.pauseMs)
        val a = c.json().getJSONObject("auto")
        assertTrue(a.getBoolean("marche") && a.getBoolean("pause")); assertEquals("arrêt demandé", a.getString("pauseRaison"))
        // The pause is written to the TX journal and to the page's journal: the next diagnosis has its proof.
        assertTrue(journal.toString(), journal.any { it.startsWith("PAUSE\t" + s("19:11:40") + "\tFT8\tarrêt demandé") })
        assertTrue(c.journal().toString(), c.journal().any { it.contains("en pause : arrêt demandé") })
        pas(c, s("19:12:20"))
        // Paused: its « -18 » of 19:12:00 is not answered by itself.
        assertEquals(listOf("19:10:45 DF0FHK F4IOZ JN18", "19:11:15 DF0FHK F4IOZ JN18"), vus())
        // « Reprendre l'auto » (the box ticked again): the contact goes on at the next slot.
        assertEquals(null, c.metAuto(true, true))
        assertFalse(c.pause); assertEquals("", c.pauseRaison)
        assertTrue(journal.toString(), journal.any { it.startsWith("REPRISE\t") && it.endsWith("reprise par l'opérateur") })
        pas(c, s("19:13:00"))
        assertEquals("19:12:45 DF0FHK F4IOZ R-21", vus().last())
    }

    @Test fun les_gardes_du_moment_ne_mettent_pas_l_auto_en_pause() {
        coutConnu = 300
        val c = coeur()
        programmeDf0fhk()
        clicDf0fhk(c)
        // The mode changed under the message armed by the click: that message is dropped, the automation is not paused.
        ecoute.mode = "FT4"; pas(c, s("19:10:42")); ecoute.mode = "FT8"
        assertFalse(c.arme); assertFalse("mode changé : pas de pause", c.pause)
        // The page closed for a while: nothing is armed nor sent meanwhile, and no pause either.
        pageOuverte = false
        pas(c, s("19:12:20"))
        assertFalse("page fermée : pas de pause", c.pause)
        assertTrue(vus().toString(), envoyes.none { it.first in s("19:11:15")..s("19:12:15") })
        // The page back: the automation goes on by itself, its « -18 » answered.
        pageOuverte = true
        pas(c, s("19:13:00"))
        assertEquals("19:12:45 DF0FHK F4IOZ R-21", vus().last())
        assertTrue(journal.toString(), journal.none { it.startsWith("PAUSE") })
    }

    @Test fun abandonner_un_contact_laisse_l_auto_repondre_aux_suivants() {
        coutConnu = 300
        val c = coeur()
        programmeDf0fhk()
        entend(s("19:12:30"), "F4IOZ F4LHZ JN18", "F4LHZ", -5, 1814)
        clicDf0fhk(c)
        pas(c, s("19:12:05"))
        // « Abandonner » DF0FHK: not a stop of the automation; DF0FHK is left alone, F4LHZ (calling at 19:12:30) answered at 19:12:45.
        c.abandonne()
        assertFalse(c.pause)
        pas(c, s("19:13:00"))
        assertEquals("19:12:45 F4LHZ F4IOZ -05", vus().last())
        assertTrue(envoyes.none { it.second.startsWith("DF0FHK") && it.first >= s("19:12:00") })
    }

    @Test fun sans_satellite_la_page_sait_qu_aucun_retour_ne_viendra_et_recoit_notre_frequence() {
        coutConnu = 300
        val c = coeur()
        programmeDf0fhk()
        clicDf0fhk(c)
        pas(c, s("19:11:00"))
        val j = c.json()
        assertTrue(j.getBoolean("sansRetour"))
        val e = j.getJSONArray("envoisRecents").getJSONObject(0)
        assertEquals("DF0FHK F4IOZ JN18", e.getString("texte")); assertEquals(s("19:10:45"), e.getLong("tranche"))
        assertEquals("FT8", e.getString("mode")); assertTrue(e.getInt("hz") in 200..3000)
    }

    /** The station's log as it was on 14/12 at 19:20, in short: satellite contacts with Germany and JO31, the four terrestrial ones of the evening. */
    private fun carnetDu14(): List<Pileup.Contact> = listOf(
        Pileup.Contact("DL6AP", "JO31", "RS-44", 435.640, s("12:00:00")),
        Pileup.Contact("PA3GAN", "JO21", "SO-50", 436.795, s("11:00:00")),
        Pileup.Contact("F5JRN", "JN18", "", 144.174, s("16:49:30")),
        Pileup.Contact("F4LHZ", "JN18", "", 144.174, s("16:50:30")),
        Pileup.Contact("DF0FHK", "JO30", "", 144.174, s("19:17:28")))

    @Test fun dj8vw_cq_jo31_en_terrestre_appele_tout_seul_nouveau_locator_sur_2m() {
        coutConnu = 0
        val c = coeur()
        val contacts = carnetDu14()
        // As Main builds it: terrestrial (no satellite link), the rig on 144.174 MHz.
        c.connu = { Pileup.connuDe(contacts, true, "2m", { fr.f4ioz.satcombo.domain.Dxcc.entite(it)?.nom }, t) }
        // 19:20:15, 19:20:45: « CQ DJ8VW JO31 » (the RX journal), nothing under way, the box ticked, « nouveau pays » and « nouveau locator » ticked.
        // Germany is already worked on 2 m (DF0FHK at 19:17), JO31 is not: called as a new square.
        for (h in listOf("19:20:15", "19:20:45", "19:21:15")) entend(s(h), "CQ DJ8VW JO31", "DJ8VW", -13, 2073)
        t = s("19:20:00"); pas(c, s("19:21:00"))
        assertEquals(listOf("19:20:30 DJ8VW F4IOZ JN18"), vus())
        assertTrue(c.journal().toString(), c.journal().any { it == "appel automatique de DJ8VW : nouveau locator (JO31)" })
    }

    @Test fun le_connu_compte_tout_le_carnet_sur_satellite_et_seulement_la_bande_en_terrestre() {
        val pays = { c: String -> fr.f4ioz.satcombo.domain.Dxcc.entite(c)?.nom }
        val contacts = carnetDu14()
        val terre = Pileup.connuDe(contacts, true, "2m", pays, s("19:20:00"))
        assertFalse("JO31 pas travaillé en terrestre sur 2 m", "JO31" in terre.carres)
        // Germany worked on 2 m (DF0FHK), the Netherlands only by satellite: PA2WDR (JO21, 19:24:45) is a new country and square on 2 m.
        assertTrue(pays("DJ8VW") in terre.pays); assertFalse(pays("PA2WDR") in terre.pays); assertFalse("JO21" in terre.carres)
        assertTrue("JO30" in terre.carres && "JN18" in terre.carres)
        // The callsigns and the recent contacts always from the whole log (« déjà contacté »).
        assertTrue("DL6AP" in terre.indicatifs && "DF0FHK" in terre.recents)
        // Another band: none of the 2 m ones.
        assertTrue(Pileup.connuDe(contacts, true, "70cm", pays, s("19:20:00")).carres.isEmpty())
        // On a satellite: the whole log, as before.
        val sat = Pileup.connuDe(contacts, false, null, pays, s("19:20:00"))
        assertTrue("JO31" in sat.carres && pays("DJ8VW") in sat.pays)
    }

    @Test fun son_rr73_repete_une_fois_recoit_notre_73_une_fois_de_plus() {
        coutConnu = 300
        val c = coeur()
        // A station called by hand (its CQ heard elsewhere): Tx1, its report, our R-report, its RR73, our 73; its RR73 again (it did not
        // hear our 73): our 73 once more, then nothing. Noted once.
        entend(s("16:50:45"), "F4IOZ F4LHZ -07", "F4LHZ", -7, 1818)
        entend(s("16:51:15"), "F4IOZ F4LHZ RR73", "F4LHZ", -6, 1818)
        entend(s("16:51:45"), "F4IOZ F4LHZ RR73", "F4LHZ", -6, 1818)
        t = s("16:50:20"); assertEquals(null, c.appelleStation("F4LHZ", "JN18"))
        pas(c, s("16:53:00"))
        assertEquals(listOf("16:50:30 F4LHZ F4IOZ JN18", "16:51:00 F4LHZ F4IOZ R-07", "16:51:30 F4LHZ F4IOZ 73", "16:52:00 F4LHZ F4IOZ 73"),
            envoyes.map { hms(it.first) + " " + it.second })
        assertEquals(listOf("F4LHZ"), notes)
        assertTrue("pas de saut : $sauts", sauts.isEmpty())
    }

    /**
     * F4EGM, 14/12 19:57–20:01 (the RX and TX journals): our R-09 at 19:57:30, its RR73 at 19:57:45, our 73 at 19:58:00; it repeats its RR73
     * at 19:58:15, 19:58:45, 19:59:15 (it did not hear us). On the air the automation called DJ8VW at 19:58:30 (« nouveau locator ») and the
     * operator paused it to send the 73 by hand. Now: our 73 again at 19:58:30 and 19:59:00 (two at most), then DJ8VW at 19:59:30.
     */
    @Test fun f4egm_du_14_12_son_rr73_repete_recoit_notre_73_avant_tout_appel_automatique() {
        coutConnu = 0
        val c = coeur()
        val contacts = carnetDu14()
        c.connu = { Pileup.connuDe(contacts + notes.map { Pileup.Contact(it, "JN29", "", 144.174, t) }, true, "2m", { fr.f4ioz.satcombo.domain.Dxcc.entite(it)?.nom }, t) }
        entend(s("19:56:15"), "CQ DJ8VW JO31", "DJ8VW", -17, 2074)
        entend(s("19:56:45"), "CQ DJ8VW JO31", "DJ8VW", -15, 2075)
        entend(s("19:57:15"), "F4IOZ F4EGM +05", "F4EGM", -9, 1152)
        entend(s("19:57:45"), "F4IOZ F4EGM RR73", "F4EGM", -8, 1150)
        entend(s("19:58:15"), "F4IOZ F4EGM RR73", "F4EGM", -8, 1152)
        entend(s("19:58:15"), "CQ DJ8VW JO31", "DJ8VW", -18, 2076)
        // A guessed (a priori) line of the same slot: never taken.
        entend(s("19:58:15"), "F4IOZ F4EGM -01", "F4EGM", -17, 1146, ap = true)
        entend(s("19:58:45"), "F4IOZ F4EGM RR73", "F4EGM", -14, 1166)
        entend(s("19:58:45"), "CQ DJ8VW JO31", "DJ8VW", -15, 2087)
        entend(s("19:59:15"), "F4IOZ F4EGM RR73", "F4EGM", -10, 1161)
        entend(s("19:59:15"), "CQ DJ8VW JO31", "DJ8VW", -17, 2089)
        // The contact under way as on the air: its « +05 » of 19:57:15 answered (R-09) at 19:57:30.
        t = s("19:57:28")
        assertEquals(null, c.repond(Ft8Qso.Recu("F4IOZ F4EGM +05", "F4EGM", "F4IOZ", null, -9, 1152, s("19:57:15"), false)))
        pas(c, s("19:58:29"))
        // Its slot of 19:58:15 not read yet: nothing new has started by itself (on the air DJ8VW was taken here).
        assertEquals("F4EGM", c.sequence.partenaire)
        pas(c, s("19:59:45"))
        assertEquals(vus().toString(), listOf(
            "19:57:30 F4EGM F4IOZ R-09",
            "19:58:00 F4EGM F4IOZ 73",
            "19:58:30 F4EGM F4IOZ 73",
            "19:59:00 F4EGM F4IOZ 73",
            // Its RR73 of 19:59:15 once more: two 73s sent again already, the automation goes on (the CQ of DJ8VW, a new square on 2 m).
            "19:59:30 DJ8VW F4IOZ JN18",
        ), vus())
        assertEquals("noté une seule fois", listOf("F4EGM"), notes)
        assertTrue(c.journal().toString(), c.journal().containsAll(listOf("F4EGM répète son RR73 : 73 renvoyé (1/2)", "F4EGM répète son RR73 : 73 renvoyé (2/2)")))
        assertFalse(c.pause)
    }

    @Test fun f4egm_un_autre_message_apres_notre_73_arrete_les_renvois() {
        coutConnu = 0
        val c = coeur()
        entend(s("19:57:15"), "F4IOZ F4EGM +05", "F4EGM", -9, 1152)
        entend(s("19:57:45"), "F4IOZ F4EGM RR73", "F4EGM", -8, 1150)
        // It calls another station at once: our 73 is not sent again.
        entend(s("19:58:15"), "DF6MK F4EGM JN29", "F4EGM", -8, 1152)
        t = s("19:57:28")
        assertEquals(null, c.repond(Ft8Qso.Recu("F4IOZ F4EGM +05", "F4EGM", "F4IOZ", null, -9, 1152, s("19:57:15"), false)))
        pas(c, s("19:59:00"))
        assertEquals(listOf("19:57:30 F4EGM F4IOZ R-09", "19:58:00 F4EGM F4IOZ 73"), vus())
        assertEquals(listOf("F4EGM"), notes)
    }

    @Test fun en_pause_le_rr73_repete_propose_le_73_sans_l_emettre() {
        coutConnu = 0
        val c = coeur()
        entend(s("19:57:15"), "F4IOZ F4EGM +05", "F4EGM", -9, 1152)
        entend(s("19:57:45"), "F4IOZ F4EGM RR73", "F4EGM", -8, 1150)
        entend(s("19:58:15"), "F4IOZ F4EGM RR73", "F4EGM", -8, 1152)
        t = s("19:57:28")
        assertEquals(null, c.repond(Ft8Qso.Recu("F4IOZ F4EGM +05", "F4EGM", "F4IOZ", null, -9, 1152, s("19:57:15"), false)))
        pas(c, s("19:58:20"))
        // The operator pauses the automation after our 73.
        c.arrete()
        pas(c, s("19:59:00"))
        assertEquals(listOf("19:57:30 F4EGM F4IOZ R-09", "19:58:00 F4EGM F4IOZ 73"), vus())
        // The 73 is ready (Tx5), not sent; the contact stays over and noted once.
        assertEquals(5, c.sequence.prochain)
        assertEquals("F4EGM F4IOZ 73", c.sequence.aEnvoyer())
        assertEquals(Ft8Qso.Etape.FINI, c.sequence.etape)
        // Sent by hand: noted still once.
        assertEquals(null, c.active(true))
        pas(c, s("19:59:00") + 15_000L)
        assertEquals("19:59:00 F4EGM F4IOZ 73", vus().last())
        assertEquals(listOf("F4EGM"), notes)
    }

    // ------------------------------------------------------------ the CQ of a new square while our CQ waits for an answer (14/12, 21:15–21:20)

    /** Terrestrial on 2 m, the log of 14/12: JO21 (PA3GAN) and JO32 never worked on 2 m. */
    private fun coeurDu14Soir(): Ft8EmissionCoeur {
        coutConnu = 0
        val c = coeur()
        val contacts = carnetDu14()
        c.connu = { Pileup.connuDe(contacts, true, "2m", { fr.f4ioz.satcombo.domain.Dxcc.entite(it)?.nom }, t) }
        return c
    }

    @Test fun on4wiy_du_14_12_son_cq_nouveau_locator_interrompt_notre_cq_sans_reponse() {
        val c = coeurDu14Soir()
        // The operator's CQ again at 21:16:21 (repeat ×3, even slots), nobody answers; CQ ON4WIY JO21 at 21:16:45 (odd), JO21 new on 2 m.
        entend(s("21:16:45"), "CQ ON4WIY JO21", "ON4WIY", -11, 1420)
        t = s("21:16:21"); assertEquals(null, c.appelleCq())
        pas(c, s("21:20:00"))
        // Its CQ odd: our call in the even slot that follows, in place of our second CQ; our CQ never resumes by itself afterwards.
        assertEquals(listOf("21:16:30 CQ F4IOZ JN18", "21:17:00 ON4WIY F4IOZ JN18"), vus().take(2))
        assertEquals(vus().toString(), 1, vus().count { it.contains("CQ F4IOZ") })
        assertEquals(0, c.json().getJSONObject("auto").getInt("cqRestant"))
        assertTrue(c.journal().toString(), c.journal().any { it.startsWith("appel automatique de ON4WIY : ") && it.contains("nouveau locator (JO21)") })
    }

    @Test fun une_reponse_a_notre_cq_passe_avant_le_cq_nouveau_du_meme_creneau() {
        val c = coeurDu14Soir()
        entend(s("21:16:45"), "CQ ON4WIY JO21", "ON4WIY", -11, 1420)
        // F5ABC, never worked (F5JRN, worked at 16:49 on 2 m, would be a skip of the day).
        entend(s("21:16:45"), "F4IOZ F5ABC JN03", "F5ABC", -4, 1578)
        t = s("21:16:21"); assertEquals(null, c.appelleCq())
        pas(c, s("21:17:20"))
        assertEquals(listOf("21:16:30 CQ F4IOZ JN18", "21:17:00 F5ABC F4IOZ -04"), vus())
    }

    @Test fun dk2yct_du_14_12_notre_serie_de_cq_finie_l_etape_restee_cq_son_cq_est_appele() {
        val c = coeurDu14Soir()
        // One CQ by the click, no repeat: the series over at 21:16:30, the step stays « CQ », nothing armed.
        c.cqRepete = false
        t = s("21:16:21"); assertEquals(null, c.appelleCq())
        pas(c, s("21:18:40"))
        assertEquals(Ft8Qso.Etape.CQ, c.sequence.etape); assertFalse(c.arme)
        // CQ DK2YCT JO32 at 21:18:45 (JO32 new on 2 m, DK2YCT never worked): called at 21:19:00.
        entend(s("21:18:45"), "CQ DK2YCT JO32", "DK2YCT", -9, 1730)
        entend(s("21:19:15"), "CQ DK2YCT JO32", "DK2YCT", -9, 1730)
        pas(c, s("21:19:20"))
        assertEquals(listOf("21:16:30 CQ F4IOZ JN18", "21:19:00 DK2YCT F4IOZ JN18"), vus())
    }

    @Test fun notre_cq_arme_pas_encore_parti_est_remplace_par_l_appel_du_cq_nouveau() {
        val c = coeurDu14Soir()
        // ON4WIY's CQ (21:16:00, even) decoded at 21:16:15.3; the operator's CQ clicked just before, armed for 21:16:30: never sent,
        // ON4WIY called in the odd slot instead.
        entend(s("21:16:00"), "CQ ON4WIY JO21", "ON4WIY", -11, 1420)
        t = s("21:16:14"); ecoute.derniereTrancheDecodee = s("21:15:45")
        assertEquals(null, c.appelleCq()); assertTrue(c.arme)
        pas(c, s("21:16:50"))
        assertEquals(listOf("21:16:15 ON4WIY F4IOZ JN18"), vus())
        assertEquals(0, c.json().getJSONObject("auto").getInt("cqRestant"))
    }
}
