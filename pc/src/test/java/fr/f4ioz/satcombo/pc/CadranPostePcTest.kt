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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.Socket

/**
 * The manual dial's route (`/api/poste/cadran`) on the simulated rigs only: a frequency typed, notches, a mode, MAIN and
 * SUB, the refusals (band, transmission, the Doppler loop), the hand taken and given back when the pass begins, the memories.
 */
class CadranPostePcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-cadran-" + System.nanoTime()).apply {
        File(this, "emetteurs").mkdirs()
        File(this, "amsat-tle.txt").writeText(PartagePcTest.TLE)
        File(this, "emetteurs/25544.json").writeText("""[
          {"description":"FM voice repeater (V/U)","mode":"FM","uplink_low":145990000,"downlink_low":437800000,"alive":true,"invert":false,"type":"Transceiver"}]""")
    }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var serveur: ServeurPc? = null
    private val stockage = StockageMemoire()
    @After fun fin() { serveur?.arrete(); portee.cancel(); dossier.deleteRecursively() }

    @Volatile private var t = Catalogue.lisTle(PartagePcTest.TLE).first().epochMs!!

    private fun attends(ms: Long = 10_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(20) }
    }

    private fun station() = StationPc(stockage, Catalogue(dossier, enLigne = false), PortsSeriePc(), portee, horloge = { t })
        .also { it.settings.manualLocator = "JN18FS"; it.demarre() }

    private fun monte(st: StationPc): ServeurPc = ServeurPc(st, 0).also { it.demarre(); serveur = it }

    private fun requete(s: ServeurPc, m: String, chemin: String, entetes: Map<String, String> = emptyMap()): JSONObject {
        Socket("127.0.0.1", s.portReel).use { c ->
            c.soTimeout = 10_000
            val h = StringBuilder("$m $chemin HTTP/1.1\r\nHost: 127.0.0.1:${s.portReel}\r\nConnection: close\r\n")
            if (m == "POST") h.append("Content-Length: 0\r\n")
            entetes.forEach { (k, v) -> h.append("$k: $v\r\n") }
            c.getOutputStream().write(h.append("\r\n").toString().toByteArray()); c.getOutputStream().flush()
            return JSONObject(c.getInputStream().readBytes().toString(Charsets.UTF_8).substringAfter("\r\n\r\n"))
        }
    }

    private fun geste(s: ServeurPc, q: String) = requete(s, "POST", "/api/poste/cadran?$q")
    private fun noms(j: JSONObject, cle: String) = j.getJSONArray(cle).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("nom") } }

    @Test fun regle_le_poste_libre_par_saisie_crans_bande_et_mode() {
        val st = station()
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        val sim = st.posteSimule!!
        val s = monte(st)
        var e = requete(s, "GET", "/api/poste/cadran")
        assertEquals("libre", e.getString("tenue")); assertTrue(e.getBoolean("deux")); assertFalse(e.getBoolean("peutReprendre"))
        assertEquals(listOf("2 m", "70 cm", "23 cm"), noms(e, "bandes"))
        assertTrue(noms(e, "usuelles").contains("APRS"))
        // The dial is read off the rig (free rig: read on demand).
        attends { e = requete(s, "GET", "/api/poste/cadran"); !e.isNull("hz") && e.getBoolean("lu") }
        assertEquals(sim.mainHz, e.getLong("hz"))
        // Typed, with a comma, and a mode.
        var r = geste(s, "a=regle&saisie=433%2C500&mode=FM")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals(433_500_000L, sim.mainHz); assertEquals(0x05, sim.mainMode)
        assertEquals(433_500_000L, r.getJSONObject("regle").getLong("hz")); assertEquals("FM", r.getJSONObject("regle").getString("mode"))
        assertEquals(433_500_000L, r.getLong("hz")); assertEquals("70 cm", r.getString("bandeActive"))
        // The IC-9700 never has both receivers on one band: nothing is forced, the ways out are offered (see the test below).
        r = geste(s, "a=regle&saisie=145.500")
        assertFalse(r.getBoolean("ok")); assertEquals("manoeuvre", r.getString("refus"))
        assertTrue(r.getString("erreur"), r.getString("erreur").contains("SUB tient déjà le 2 m"))
        assertEquals(433_500_000L, sim.mainHz); assertEquals(145_000_000L, sim.subHz)
        // Two notches up of the 12.5 kHz step, then one notch down of the 100 Hz digit.
        assertTrue(geste(s, "a=regle&de=433500000&crans=pp&pas=12500").getBoolean("ok"))
        assertEquals(433_525_000L, sim.mainHz)
        assertTrue(geste(s, "a=regle&de=433525000&crans=m&chiffre=100").getBoolean("ok"))
        assertEquals(433_524_900L, sim.mainHz)
        // A mode alone, its data variant too; the frequency stays.
        assertTrue(geste(s, "a=regle&mode=USB-D").getBoolean("ok"))
        assertEquals(0x01, sim.mainMode); assertTrue(sim.mainData); assertEquals(433_524_900L, sim.mainHz)
        // The other receiver.
        r = geste(s, "a=regle&saisie=145.8&bande=sub")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals(145_800_000L, sim.subHz); assertEquals(433_524_900L, sim.mainHz)
        assertEquals(145_800_000L, r.getJSONObject("sub").getLong("hz"))
        assertFalse(sim.onSub)
        // Out of the rig's bands, not a frequency, an unknown step, an unknown mode: refused in words, nothing written.
        val avant = sim.received.size
        r = geste(s, "a=regle&saisie=150")
        assertFalse(r.getBoolean("ok")); assertTrue(r.getString("erreur"), r.getString("erreur").contains("hors de ses bandes"))
        assertTrue(geste(s, "a=regle&de=449999990&crans=pppp&chiffre=1000000").getString("erreur").contains("hors de ses bandes"))
        assertTrue(geste(s, "a=regle&saisie=bonjour").getString("erreur").contains("n'est pas une fréquence"))
        assertFalse(geste(s, "a=regle&de=145500000&crans=p&pas=7").getBoolean("ok"))
        assertFalse(geste(s, "a=regle&de=145500000&crans=px&pas=1000").getBoolean("ok"))
        assertFalse(geste(s, "a=regle&mode=DV").getBoolean("ok"))
        assertFalse(geste(s, "a=regle").getBoolean("ok"))
        assertFalse(geste(s, "a=autre").getBoolean("ok"))
        assertTrue(sim.received.drop(avant).none { val c = it[4].toInt() and 0xFF; c == 0x05 || c == 0x06 || c == 0x00 || c == 0x01 })
        assertEquals(433_524_900L, sim.mainHz)
        // Keyed (by hand): nothing is written, and it is said.
        sim.transmitting = true
        r = geste(s, "a=regle&saisie=432.200")
        assertFalse(r.getBoolean("ok")); assertTrue(r.getString("erreur"), r.getString("erreur").contains("émet"))
        assertEquals(433_524_900L, sim.mainHz)
        sim.transmitting = false
        // Nothing here ever keyed the rig.
        assertTrue(sim.commandesPtt.isEmpty())
    }

    private fun libre(): Triple<StationPc, fr.f4ioz.satcombo.cat.Ic9700Sim, ServeurPc> {
        val st = station()
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        return Triple(st, st.posteSimule!!, monte(st))
    }

    private fun props(r: JSONObject) = r.getJSONArray("propositions").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("m") } }

    @Test fun la_bande_tenue_par_sub_se_prend_par_l_echange_ou_par_la_bande_libre() {
        val (_, sim, s) = libre()
        // After a V/U pass: MAIN 70 cm, SUB 2 m. « 2 m » asked for MAIN by its band button.
        assertEquals(435_000_000L, sim.mainHz); assertEquals(145_000_000L, sim.subHz)
        var r = geste(s, "a=regle&hz=145500000&mode=FM")
        assertFalse(r.getBoolean("ok")); assertEquals("manoeuvre", r.getString("refus")); assertEquals("2 m", r.getString("pour"))
        assertEquals(listOf("echange", "detour"), props(r))
        assertEquals("23 cm", r.getJSONArray("propositions").getJSONObject(1).getString("libre"))
        // Offered only: nothing moved yet, and SUB is not left selected.
        assertEquals(435_000_000L, sim.mainHz); assertEquals(145_000_000L, sim.subHz); assertFalse(sim.onSub)
        // One click on the exchange: MAIN has the 2 m where SUB was, nothing more is forced.
        r = geste(s, "a=manoeuvre&m=echange&pour=2%20m&origine=bande&hz=145500000&mode=FM")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals(145_000_000L, sim.mainHz); assertEquals(435_000_000L, sim.subHz); assertFalse(sim.onSub)
        assertEquals(1, sim.echange)
        assertTrue(r.getString("fait"), r.getString("fait").contains("MAIN est sur le 2 m, SUB sur le 70 cm") && r.getString("fait").contains("MAIN (2 m) qui émettrait"))
        assertEquals(145_000_000L, r.getLong("hz")); assertEquals("2 m", r.getString("bandeActive")); assertEquals("MAIN", r.getString("emettrait"))
        assertEquals(435_000_000L, r.getJSONObject("sub").getLong("hz")); assertEquals("70 cm", r.getJSONObject("sub").getString("bande"))
        // Back, by the button « MAIN ⇄ SUB ».
        r = geste(s, "a=echange")
        assertTrue(r.toString(), r.getBoolean("ok")); assertEquals(435_000_000L, sim.mainHz); assertEquals(145_000_000L, sim.subHz)
        // The other way out: SUB moved to the free band (what the rig keeps there), MAIN takes the 2 m where SUB was.
        sim.registres[3] = Triple(1_297_500_000L, 0x05, false)
        r = geste(s, "a=manoeuvre&m=detour&pour=2%20m&origine=bande")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals(1_297_500_000L, sim.subHz); assertEquals(0x05, sim.subMode); assertEquals(145_000_000L, sim.mainHz); assertFalse(sim.onSub)
        assertTrue(r.getString("fait"), r.getString("fait").startsWith("SUB déplacé sur le 23 cm pour libérer le 2 m"))
        // A frequency typed (not a band button) is tuned once the band is free: « 70 cm » for SUB... is free now; ask MAIN for 23 cm, held by SUB.
        r = geste(s, "a=regle&saisie=1296.2&mode=USB")
        assertEquals(listOf("echange", "detour"), props(r)); assertEquals("70 cm", r.getJSONArray("propositions").getJSONObject(1).getString("libre"))
        r = geste(s, "a=manoeuvre&m=detour&pour=23%20cm&hz=1296200000&mode=USB")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals(1_296_200_000L, sim.mainHz); assertEquals(0x01, sim.mainMode); assertEquals(433_500_000L, sim.subHz)
        assertTrue(r.getString("fait").contains("SUB déplacé sur le 70 cm")); assertEquals(1_296_200_000L, r.getJSONObject("regle").getLong("hz"))
        // SUB asking for the band MAIN holds: the same, the other way round.
        r = geste(s, "a=regle&saisie=1296.5&bande=sub")
        assertEquals("manoeuvre", r.getString("refus")); assertTrue(r.getString("erreur").contains("MAIN tient déjà le 23 cm"))
        r = geste(s, "a=manoeuvre&m=detour&pour=23%20cm&bande=sub&hz=1296500000")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals(1_296_500_000L, sim.subHz); assertEquals(145_500_000L, sim.mainHz)
        assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun sans_module_23_cm_seul_l_echange_est_offert() {
        val (_, sim, s) = libre()
        sim.module23cm = false
        var r = geste(s, "a=regle&hz=145500000")
        assertEquals(listOf("echange"), props(r))
        // Asked all the same: refused in words, nothing moved.
        r = geste(s, "a=manoeuvre&m=detour&pour=2%20m&origine=bande")
        assertFalse(r.getBoolean("ok")); assertTrue(r.getString("erreur"), r.getString("erreur").contains("ne confirme pas"))
        assertEquals(435_000_000L, sim.mainHz); assertEquals(145_000_000L, sim.subHz)
        // The exchange refused by the rig: said, nothing moved.
        sim.echangeRefuse = true
        r = geste(s, "a=echange")
        assertFalse(r.getBoolean("ok")); assertTrue(r.getString("erreur"), r.getString("erreur").contains("refuse l'échange"))
        assertEquals(435_000_000L, sim.mainHz)
    }

    @Test fun le_mode_satellite_se_quitte_et_se_reprend_jamais_en_emission() {
        val (_, sim, s) = libre()
        sim.satMode = true
        var e = requete(s, "GET", "/api/poste/cadran")
        attends { e = requete(s, "GET", "/api/poste/cadran"); !e.isNull("modeSatellite") }
        assertTrue(e.getBoolean("modeSatellite")); assertEquals("SUB", e.getString("emettrait")); assertTrue(e.getBoolean("manoeuvres"))
        // In satellite mode SUB is the uplink: the exchange alone is offered for a band it holds.
        assertEquals(listOf("echange"), props(geste(s, "a=regle&hz=145500000")))
        var r = geste(s, "a=satellite&on=0")
        assertTrue(r.toString(), r.getBoolean("ok")); assertFalse(sim.satMode)
        assertFalse(r.getBoolean("modeSatellite")); assertEquals("MAIN", r.getString("emettrait"))
        assertTrue(r.getString("fait"), r.getString("fait").startsWith("Mode satellite quitté") && r.getString("fait").contains("MAIN (70 cm) qui émettrait"))
        // No satellite followed: nothing to warn about.
        assertFalse(r.has("alerte"))
        // Keyed (by hand): the three gestures are refused, nothing is written.
        sim.transmitting = true
        val avant = sim.received.size
        for (q in listOf("a=satellite&on=1", "a=echange", "a=manoeuvre&m=detour&pour=2%20m", "a=manoeuvre&m=echange&pour=2%20m")) {
            r = geste(s, q)
            assertFalse(q, r.getBoolean("ok")); assertTrue(r.getString("erreur"), r.getString("erreur").contains("émet"))
        }
        assertTrue(sim.received.drop(avant).none { val c = it[4].toInt() and 0xFF; c == 0x05 || c == 0x06 || c == 0x07 || c == 0x16 && it.size > 7 })
        assertFalse(sim.satMode); assertEquals(0, sim.echange)
        sim.transmitting = false
        r = geste(s, "a=satellite&on=1")
        assertTrue(r.toString(), r.getBoolean("ok")); assertTrue(sim.satMode); assertTrue(r.getString("fait").startsWith("Mode satellite repris"))
        assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun les_manoeuvres_attendent_la_main_et_le_pilote_remet_le_mode_satellite() {
        val st = station()
        st.catSousHorizon = true
        attends(20_000) { st.suis(25544) }
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        val sim = st.posteSimule!!
        val s = monte(st)
        attends(30_000) { st.etat.value.position != null && st.etat.value.emetteurs.isNotEmpty() }
        attends(20_000) { st.pilotageDoppler() && sim.satMode }
        // The loop drives: none of the three gestures, « Reprendre la main » first.
        for (q in listOf("a=satellite&on=0", "a=echange", "a=manoeuvre&m=detour&pour=2%20m")) {
            val r = geste(s, q)
            assertFalse(q, r.getBoolean("ok")); assertTrue(r.getString("erreur"), r.getString("erreur").contains("Reprendre la main"))
        }
        assertTrue(sim.satMode); assertEquals(0, sim.echange)
        assertFalse(requete(s, "GET", "/api/poste/cadran").getBoolean("manoeuvres"))
        // The hand taken: satellite mode left and the receivers exchanged, and the dial warns (a satellite is followed).
        assertTrue(geste(s, "a=main&on=1").getBoolean("ok"))
        var r = JSONObject()
        attends { r = geste(s, "a=satellite&on=0"); r.getBoolean("ok") }
        assertFalse(sim.satMode)
        assertTrue(r.optString("alerte"), r.optString("alerte").contains("n'est plus en mode satellite") && r.optString("alerte").contains("ISS"))
        assertTrue(geste(s, "a=echange").getBoolean("ok"))
        val mainEchange = sim.mainHz
        assertTrue(mainEchange in 144_000_000L..146_000_000L)
        // The hand given back: the loop sets the rig up again as before — satellite mode, downlink on MAIN, uplink on SUB.
        assertEquals("pilote", geste(s, "a=main&on=0").getString("tenue"))
        attends(20_000) { sim.satMode && sim.mainHz in 430_000_000L..440_000_000L && sim.subHz in 144_000_000L..146_000_000L }
        attends { !requete(s, "GET", "/api/poste/cadran").has("alerte") }
        assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun les_autres_postes_n_ont_pas_ces_manoeuvres() {
        val st = station()
        st.connecteCat("TS2000SIM", 0, 0)
        attends { st.etat.value.catConnecte }
        val s = monte(st)
        val e = requete(s, "GET", "/api/poste/cadran")
        assertFalse(e.getBoolean("manoeuvres")); assertTrue(e.isNull("emettrait")); assertTrue(e.isNull("modeSatellite"))
        for (q in listOf("a=satellite&on=1", "a=echange", "a=manoeuvre&m=echange&pour=2%20m")) assertFalse(q, geste(s, q).getBoolean("ok"))
    }

    @Test fun les_memoires_restent_dans_les_reglages() {
        val st = station()
        val s = monte(st)
        var r = geste(s, "a=memoire&nom=Relais%20du%20coin&hz=145612500&mode=FM")
        assertTrue(r.toString(), r.getBoolean("ok")); assertEquals(listOf("Relais du coin"), noms(r, "memoires"))
        assertFalse(geste(s, "a=memoire&nom=&hz=145612500").getBoolean("ok"))
        assertFalse(geste(s, "a=memoire&nom=x").getBoolean("ok"))
        geste(s, "a=memoire&nom=Balise&hz=432400000&mode=CW")
        assertTrue(stockage.getString(CadranPostePc.CLE_MEMOIRES, "")!!.contains("Balise"))
        r = geste(s, "a=oublie&nom=relais%20du%20coin")
        assertEquals(listOf("Balise"), noms(r, "memoires"))
        // No rig: the dial says so and tunes nothing.
        assertEquals("absent", r.getString("tenue"))
        assertTrue(geste(s, "a=regle&saisie=145.500").getString("erreur").contains("non connecté"))
    }

    @Test fun le_pilote_doppler_garde_le_poste_puis_le_reprend_au_passage() {
        val st = station()
        st.catSousHorizon = true
        attends(20_000) { st.suis(25544) }
        attends(30_000) { st.etat.value.passage != null }
        val pass = st.etat.value.passage!!
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        val sim = st.posteSimule!!
        val s = monte(st)
        attends(30_000) { st.etat.value.position != null && st.etat.value.emetteurs.isNotEmpty() }
        attends(20_000) { st.pilotageDoppler() }
        // The loop has the rig: shown, nothing written, the hand offered.
        var e = requete(s, "GET", "/api/poste/cadran")
        assertEquals("pilote", e.getString("tenue")); assertTrue(e.getBoolean("peutReprendre"))
        assertTrue(e.getString("phrase"), e.getString("phrase").contains("SatMe-PC pilote le poste pour ISS"))
        var r = geste(s, "a=regle&saisie=436.500")
        assertFalse(r.getBoolean("ok")); assertTrue(r.getString("erreur"), r.getString("erreur").contains("Reprendre la main"))
        assertTrue(sim.mainHz != 436_500_000L)
        // « Reprendre la main »: the station's own hold, then the dial writes.
        r = geste(s, "a=main&on=1")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertTrue(st.etat.value.maintienDoppler); assertEquals("main", r.getString("tenue")); assertTrue(r.getBoolean("mainAuto"))
        assertEquals("ISS", r.getJSONObject("prochain").getString("nom"))
        attends { r = geste(s, "a=regle&saisie=436.500&mode=FM"); r.getBoolean("ok") }
        assertEquals(436_500_000L, sim.mainHz)
        Thread.sleep(400)
        assertEquals(436_500_000L, sim.mainHz)
        // Given back by hand, taken again.
        assertEquals("pilote", geste(s, "a=main&on=0").getString("tenue"))
        assertFalse(st.etat.value.maintienDoppler)
        assertTrue(geste(s, "a=main&on=1").getBoolean("ok"))
        assertTrue(st.etat.value.maintienDoppler)
        // The followed pass begins: the loop takes the rig back by itself, and the dial says it.
        t = pass.aosEpochMs - 2 * 60_000L
        attends { st.etat.value.maintenant == t }
        attends { !st.etat.value.maintienDoppler }
        e = requete(s, "GET", "/api/poste/cadran")
        assertEquals("pilote", e.getString("tenue")); assertFalse(e.getBoolean("mainAuto"))
        assertTrue(e.optString("annonce"), e.optString("annonce").contains("Le passage de ISS commence"))
        assertFalse(geste(s, "a=regle&saisie=436.500").getBoolean("ok"))
        // During the pass the operator may still take the hand: kept until this pass is over.
        t = pass.aosEpochMs + 60_000L
        attends { st.etat.value.maintenant == t }
        assertTrue(geste(s, "a=main&on=1").getBoolean("ok"))
        Thread.sleep(1_200)
        assertTrue(st.etat.value.maintienDoppler)
        assertEquals("pilote", geste(s, "a=main&on=0").getString("tenue"))
        // A hold set with the operator's own button is never lifted by the dial.
        st.maintien(true)
        assertFalse(requete(s, "GET", "/api/poste/cadran").getBoolean("mainAuto"))
        s.cadranPoste.surveille()
        assertTrue(st.etat.value.maintienDoppler)
        assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun un_ts2000_se_regle_sur_son_recepteur() {
        val st = station()
        st.connecteCat("TS2000SIM", 0, 0)
        attends { st.etat.value.catConnecte }
        val s = monte(st)
        val e = requete(s, "GET", "/api/poste/cadran")
        assertEquals("libre", e.getString("tenue")); assertFalse(e.getBoolean("deux"))
        assertTrue(noms(e, "bandes").containsAll(listOf("20 m", "2 m", "70 cm")))
        var r = geste(s, "a=regle&saisie=14074&mode=USB")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertEquals(14_074_000L, r.getJSONObject("regle").getLong("hz"))
        r = geste(s, "a=regle&saisie=145.500&mode=FM")
        assertTrue(r.toString(), r.getBoolean("ok")); assertEquals(145_500_000L, r.getLong("hz")); assertEquals(145_500_000L, r.getJSONObject("regle").getLong("hz"))
        assertFalse(geste(s, "a=regle&saisie=145.500&bande=sub").getBoolean("ok"))
        assertFalse(geste(s, "a=regle&saisie=200.5").getBoolean("ok"))
    }
}
