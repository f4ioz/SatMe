/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.sdr.EmetteurDatv
import fr.f4ioz.satcombo.sdr.EtatEmission
import fr.f4ioz.satcombo.horloge.ContexteHorloge
import fr.f4ioz.satcombo.led.ContexteLed
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.sdr.PlutoEmission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
 * « Prise en main complète à distance »: off, every « this PC only » refusal stays as it was; on, a remote page logged in by
 * the password does what this PC's page does; on but without a session, nothing at all. Switched on from this PC's page only,
 * never without a password; the guards stay (never switched off from afar, a remote holder's link lost cuts).
 * Only fakes and simulations here: no rig, no Pluto, no strip, nothing on the air.
 */
class PriseEnMainPcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-pem-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var serveur: ServeurPc? = null
    @After fun fin() { serveur?.arrete(); portee.cancel(); dossier.deleteRecursively() }

    // ------------------------------------------------------------------ the switch alone

    @Test fun le_reglage_seul() {
        var t = 1_000_000L
        var mdp = false
        val p = PriseEnMainPc(StockageMemoire()) { t }.also { it.accesDefini = { mdp }; it.demo = { false } }
        // Off by default: a remote session is not this PC.
        assertFalse(p.active); assertFalse(p.autorise(false, true)); assertTrue(p.autorise(true, false))
        // Never from afar, never without a password.
        assertEquals(PriseEnMainPc.REFUS_DISTANT, p.regle(true, ici = false))
        assertEquals(PriseEnMainPc.REFUS_SANS_MDP, p.regle(true, ici = true))
        assertFalse(p.demandee)
        mdp = true
        assertNull(p.regle(true, ici = true))
        assertTrue(p.active)
        // On: a session counts as this PC; no session, nothing.
        assertTrue(p.autorise(false, true)); assertFalse(p.autorise(false, false))
        // The password removed: inactive at once.
        mdp = false; assertFalse(p.active); assertFalse(p.autorise(false, true)); mdp = true
        // Who was seen, for a while.
        p.vu("192.168.1.20"); t += 10_000; p.vu("10.8.0.3")
        assertEquals(listOf("192.168.1.20", "10.8.0.3"), p.distants())
        t += PriseEnMainPc.VU_MS - 5_000
        assertEquals(listOf("10.8.0.3"), p.distants())
        // Off from anywhere.
        assertNull(p.regle(false, ici = false))
        assertFalse(p.active); assertFalse(p.autorise(false, true))
        // The demonstration: never.
        p.demo = { true }
        assertEquals(PriseEnMainPc.REFUS_DEMO, p.regle(true, ici = true))
    }

    @Test fun un_garde_fou_ne_se_desactive_pas_a_distance() {
        assertNotNull(PriseEnMainPc.refusGardeFou(mapOf("garde" to "0"), sansArret = listOf("garde")))
        assertNull(PriseEnMainPc.refusGardeFou(mapOf("garde" to "1"), sansArret = listOf("garde")))
        for (v in listOf("", "0", "-3", "abc")) assertNotNull(v, PriseEnMainPc.refusGardeFou(mapOf("pwmax" to v), sansZero = listOf("pwmax")))
        assertNull(PriseEnMainPc.refusGardeFou(mapOf("pwmax" to "12,5"), sansZero = listOf("pwmax")))
        assertNull(PriseEnMainPc.refusGardeFou(mapOf("tot" to "2"), sansZero = listOf("pwmax"), sansArret = listOf("garde")))
    }

    @Test fun le_bandeau_sur_les_pages() {
        val h = PriseEnMainPc.bandeau("<html><body class=\"x\"><p>a</p></body></html>")
        assertTrue(h.contains("<body class=\"x\"><div id=\"satme-pem\""))
        assertEquals(h, PriseEnMainPc.bandeau(h))
        assertEquals("{\"ok\":true}", PriseEnMainPc.bandeau("{\"ok\":true}"))
    }

    // ------------------------------------------------------------------ the routes

    private val mdp = "mot-de-passe-de-test"

    /** A fake Pluto that only remembers. */
    private class FauxTx(val r: PlutoEmission.Reglage) : EmetteurDatv {
        @Volatile var emet = true
        override val nom = "faux Pluto"
        override fun etatCommun() = EtatEmission(emet, 0, 0, r.frequenceHz, r.gainDb, 0, 0, "", "")
        override fun arrete(raison: String) { emet = false }
        override fun regleGain(db: Double): Double? = db
    }

    private inner class Banc {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee).also { it.settings.callsign = "F4IOZ" }
        val acces = AccesDistantPc(File(dossier, "acces"), reseau = true, iterations = 1000)
        val sim = CwEmissionPc.CleSimulee()
        val cw = CwEmissionPc(st.stockage, ArmementSession({ st.settings.callsign }, manuel = false), { sim }, { "JN18FS" }, { 144_050_000L })
        val txs = ArrayList<FauxTx>()
        val be = EmissionBandeEtroitePc(StockageMemoire(), { "F4IOZ" }, reseauAutorise = { st.txReseauEffectif },
            descenteCockpit = { 10_489_800_000L }, fabrique = { r, _, _ -> FauxTx(r).also { txs += it } to null }, sonde = { false })
        val envoyesAprs = ArrayList<String>()
        val aprs = AprsAutoPc(StockageMemoire(), { "F4IOZ" }, { "JN18FS" }, { System.currentTimeMillis() }, { 40.0 }, { emptyList() },
            { _, _, texte, _ -> envoyesAprs += texte; null })
        val poste = EmissionPostePc(st, { null })
        val manip = ManipCwPc(StockageMemoire())
        val led = BandeYeelightPc(StockageMemoire(), { ContexteLed(System.currentTimeMillis()) }, { true })
        val chemins = CheminsAprsPc(StockageMemoire(), { emptyList() }, { "" })
        val s = ServeurPc(st, 0).also {
            it.acces = acces; it.cwTx = cw; it.emissionBe = be; it.aprsAuto = aprs; it.emissionPoste = poste; it.manipCw = manip
            it.bandeLed = led; it.cheminsAprs = chemins
            it.demarre(); serveur = it
        }
        var jeton: String? = null
        val origine get() = mapOf("Origin" to "http://127.0.0.1:${s.portReel}", "X-SatMe-Geste" to "clic")

        fun motDePasse() {
            acces.regle(mdp)
            jeton = (acces.connecte("192.168.1.20", mdp) as AccesDistantPc.Connexion.Ouverte).jeton
        }

        /** From this PC itself ([ici]) or from another machine, with the session ([avecSession]) or not. */
        fun req(chemin: String, ici: Boolean, avecSession: Boolean = true, m: String = "POST", entetes: Map<String, String> = emptyMap()): Rep {
            s.estLocal = { ici }
            Socket("127.0.0.1", s.portReel).use { c ->
                c.soTimeout = 10_000
                val h = StringBuilder("$m $chemin HTTP/1.1\r\nHost: 127.0.0.1:${s.portReel}\r\nConnection: close\r\n")
                if (m == "POST") h.append("Content-Length: 0\r\n")
                if (avecSession && jeton != null) h.append("Cookie: ${AccesDistantPc.COOKIE}=$jeton\r\n")
                entetes.forEach { (k, v) -> h.append("$k: $v\r\n") }
                c.getOutputStream().write(h.append("\r\n").toString().toByteArray()); c.getOutputStream().flush()
                val tout = c.getInputStream().readBytes().toString(Charsets.UTF_8)
                return Rep(tout.substringAfter(' ').substringBefore(' ').toInt(), tout.substringAfter("\r\n\r\n"))
            }
        }

        fun active() = req("/api/prise-en-main?actif=1", ici = true, entetes = origine).json
    }

    private class Rep(val code: Int, val corps: String) {
        val json: JSONObject get() = JSONObject(corps)
        val ok: Boolean get() = code == 200 && runCatching { json.optBoolean("ok", true) }.getOrDefault(false)
        val erreur: String get() = runCatching { json.optString("erreur") }.getOrDefault("")
    }

    @Test fun s_active_seulement_ici_par_un_clic_et_avec_un_mot_de_passe() {
        val b = Banc()
        // No password: refused, said so.
        val sans = b.active()
        assertFalse(sans.getBoolean("ok")); assertTrue(sans.getString("erreur"), sans.getString("erreur").contains("définis d'abord le mot de passe"))
        b.motDePasse()
        // From afar, logged in: never.
        val loin = b.req("/api/prise-en-main?actif=1", ici = false, entetes = b.origine).json
        assertFalse(loin.getBoolean("ok")); assertEquals(PriseEnMainPc.REFUS_DISTANT, loin.getString("erreur"))
        // From afar, no session: not even asked.
        assertEquals(401, b.req("/api/prise-en-main?actif=1", ici = false, avecSession = false).code)
        // From this PC but not a click of its page (another site, a script): refused.
        assertFalse(b.req("/api/prise-en-main?actif=1", ici = true).json.getBoolean("ok"))
        assertFalse(b.req("/api/prise-en-main?actif=1", ici = true, entetes = mapOf("Origin" to "http://exemple.invalid", "X-SatMe-Geste" to "clic")).json.getBoolean("ok"))
        assertFalse(b.st.priseEnMain.active)
        // A click here: on.
        val ok = b.active()
        assertTrue(ok.toString(), ok.getBoolean("ok") && ok.getBoolean("active"))
        // Who is connected from afar, read from anywhere; the band on the pages.
        b.req("/api/etat", ici = false, m = "GET")
        val lu = b.req("/api/prise-en-main", ici = true, m = "GET").json
        assertEquals("127.0.0.1", lu.getJSONArray("distants").getString(0))
        assertTrue(b.req("/pc", ici = false, m = "GET").corps.contains("id=\"satme-pem\""))
        // Off from afar (the safe direction).
        assertTrue(b.req("/api/prise-en-main?actif=0", ici = false).json.getBoolean("ok"))
        assertFalse(b.st.priseEnMain.active)
    }

    /**
     * Each « this PC only » refusal: off → refused from afar; on with a session → let through; on without a session → 401.
     * [faire] asks it from afar; [refuse] says whether the answer is the « this PC only » refusal.
     */
    private fun troisCas(b: Banc, nom: String, faire: (Boolean) -> Rep, refuse: (Rep) -> Boolean) {
        b.st.priseEnMain.regle(false, true)
        val off = faire(true)
        assertTrue("$nom désactivé : ${off.code} ${off.corps}", refuse(off))
        assertTrue(b.active().getBoolean("ok"))
        val on = faire(true)
        assertFalse("$nom activé : ${on.code} ${on.corps}", refuse(on))
        assertEquals("$nom sans session", 401, faire(false).code)
        b.st.priseEnMain.regle(false, true)
    }

    private fun refusPc(r: Rep) = r.code == 403 || (!r.ok && Regex("PC de la station|page de ce PC|pas à distance|sur place|clic sur la page").containsMatchIn(r.erreur))

    @Test fun chaque_refus_est_leve_seulement_avec_la_prise_en_main_et_une_session() {
        val b = Banc()
        b.motDePasse()
        // The CW tab: its settings, a message by a click.
        troisCas(b, "cw réglage", { s -> b.req("/api/cw/tx/reglage?wpm=22", ici = false, avecSession = s) }, ::refusPc)
        assertEquals(22, b.cw.wpm)
        troisCas(b, "cw envoi", { s -> b.req("/api/cw/tx/envoie?m=1", ici = false, avecSession = s, entetes = b.origine).also { b.cw.stop() } }, ::refusPc)
        // The CW key's settings.
        troisCas(b, "cw clé", { s -> b.req("/api/cw/cle?ton=650", ici = false, avecSession = s) }, ::refusPc)
        // Automatic APRS.
        troisCas(b, "aprs auto", { s -> b.req("/api/aprs/auto?marche=1", ici = false, avecSession = s).also { b.aprs.coupe("test") } }, ::refusPc)
        // The APRS paths.
        troisCas(b, "chemins", { s -> b.req("/api/aprs/chemins?cle=ISS&chemin=ARISS", ici = false, avecSession = s) }, ::refusPc)
        // The light strip.
        troisCas(b, "yeelight", { s -> b.req("/api/led?lummax=50", ici = false, avecSession = s) }, ::refusPc)
        // The IC-9700's transmit settings: time-out, cap, guard.
        troisCas(b, "poste réglage", { s -> b.req("/api/poste/emission/reglage?tot=2&plafond=50", ici = false, avecSession = s) }, ::refusPc)
        // The Pluto's narrow band: its guards' settings.
        troisCas(b, "pluto réglage", { s -> b.req("/api/be/emission/reglage?tot=2&plafond=-20", ici = false, avecSession = s) }, ::refusPc)
        // Transmitting over the network (the Pluto from afar).
        troisCas(b, "émission réseau", { s ->
            b.req("/api/emission/controle?confirme=1&client=loin", ici = false, avecSession = s)
            b.req("/api/be/emission/demarre?client=loin", ici = false, avecSession = s).also { b.be.relache("test") }
        }) { r -> if (r.ok) false else { assertTrue(r.corps, r.code == 401 || r.erreur.contains("émission par le réseau non autorisée") || b.st.priseEnMain.active); true } }
        // The Pluto's key and paddles from afar.
        b.be.reglage(mapOf("mode" to "cw", "lie" to "0", "cadran" to "2400025000"), local = true)
        troisCas(b, "palettes", { s ->
            b.req("/api/emission/controle?confirme=1&client=loin", ici = false, avecSession = s)
            b.req("/api/be/emission/demarre?client=loin", ici = false, avecSession = s)
            b.req("/api/be/cw?client=loin&dit=1", ici = false, avecSession = s, entetes = b.origine).also {
                b.req("/api/be/cw?client=loin&dit=0", ici = false, avecSession = s); b.be.relache("test") }
        }) { r -> if (r.ok) false else { assertTrue(r.corps, r.code == 401 || r.erreur.contains("pas de manipulateur") || b.st.priseEnMain.active); true } }
        assertTrue(b.txs.all { !it.emet })
    }

    @Test fun ft8_automatismes_test_du_son_calage_et_horloge() {
        val b = Banc()
        b.motDePasse()
        // FT8/FT4 with nothing to key (no rig, simulated): only the refusals are looked at.
        val f = Ft8EmissionPc(StockageMemoire(), Ft8Pc(null, null), null, { "F4IOZ" }, { "JN18FS" }, simule = { true })
        b.s.ft8Tx = f
        b.s.horloge = HorlogeAwtrixPc(StockageMemoire(), File(dossier, "awtrix"), { ContexteHorloge(System.currentTimeMillis()) }, { false })
        troisCas(b, "ft8 auto", { s -> b.req("/api/ft8/tx?auto=1", ici = false, avecSession = s).also { f.metAuto(false, true) } }, ::refusPc)
        troisCas(b, "ft8 cq auto", { s -> b.req("/api/ft8/tx?acp=1", ici = false, avecSession = s) }, ::refusPc)
        troisCas(b, "ft8 calage", { s -> b.req("/api/ft8/tx?calage=0", ici = false, avecSession = s) }, ::refusPc)
        troisCas(b, "ft8 correction du son", { s -> b.req("/api/ft8/tx?corrigeSon=inconnue", ici = false, avecSession = s) }, ::refusPc)
        // The sound test: let through to the controller, which asks a remote client to confirm first (nothing keyed here).
        troisCas(b, "ft8 test du son", { s -> b.req("/api/ft8/tx?testeSon=1", ici = false, avecSession = s) }, ::refusPc)
        troisCas(b, "awtrix", { s -> b.req("/api/horloge?vitesse=120", ici = false, avecSession = s) }, ::refusPc)
        assertFalse(f.emet)
    }

    @Test fun les_garde_fous_restent_a_distance() {
        val b = Banc()
        b.motDePasse()
        assertTrue(b.active().getBoolean("ok"))
        // A guard switched off, a limit removed: never from afar.
        for (q in listOf("garde=0", "pwmax=", "pwmax=0", "pwbloque=0"))
            assertFalse(q, b.req("/api/poste/emission/reglage?$q", ici = false).ok)
        assertFalse(b.req("/api/be/emission/reglage?garde=0", ici = false).ok)
        // Here, as before.
        assertTrue(b.req("/api/poste/emission/reglage?garde=0", ici = true).ok)
        // The time-out and the caps stay clamped above zero.
        assertTrue(b.req("/api/poste/emission/reglage?tot=0&plafond=0", ici = false).ok)
        assertEquals(1, b.poste.totMin); assertEquals(1, b.poste.plafondPct)
        assertTrue(b.req("/api/be/emission/reglage?tot=0", ici = false).ok)
        assertEquals(1, b.be.totMin)
        // STOP from anyone, even logged in from afar with the switch off.
        b.st.priseEnMain.regle(false, true)
        assertTrue(b.req("/api/cw/tx/stop", ici = false).code == 200)
    }

    @Test fun la_liaison_perdue_coupe_le_ptt_et_les_palettes_tenus_a_distance() {
        val b = Banc()
        b.motDePasse()
        assertTrue(b.active().getBoolean("ok"))
        b.be.reglage(mapOf("mode" to "cw", "lie" to "0", "cadran" to "2400025000"), local = true)
        b.req("/api/emission/controle?confirme=1&client=loin", ici = false)
        b.req("/api/be/emission/demarre?client=loin", ici = false).let { assertTrue(it.corps, it.ok) }
        assertTrue(b.req("/api/be/cw?client=loin&dah=1", ici = false, entetes = b.origine).ok)
        assertTrue(b.be.emet)
        // Still there: kept.
        repeat(3) { Thread.sleep(500); assertTrue(b.req("/api/be/emission/vie?client=loin", ici = false).ok); b.be.tic() }
        assertTrue(b.be.emet)
        // Another client may not take it over, only stop it.
        assertFalse(b.req("/api/be/emission/demarre?client=autre", ici = true).ok)
        // The link lost (nothing more from it), the paddles still down: cut within the dead man's time.
        Thread.sleep(2_600)
        b.be.tic()
        assertFalse(b.be.emet)
        assertTrue(b.txs.last().emet.not())
        assertTrue(b.be.json("loin").getString("raison"), b.be.json("loin").getString("raison").contains("nouvelles"))
    }

    @Test fun couper_la_prise_en_main_relache_ce_que_tient_un_client_distant() {
        val b = Banc()
        b.motDePasse()
        assertTrue(b.active().getBoolean("ok"))
        b.req("/api/emission/controle?confirme=1&client=loin", ici = false)
        assertTrue(b.req("/api/be/emission/demarre?client=loin", ici = false).ok)
        assertTrue(b.be.emet)
        assertTrue(b.req("/api/prise-en-main?actif=0", ici = true).json.getBoolean("ok"))
        assertFalse(b.be.emet)
        // Off: the remote press refused again, as before.
        assertTrue(b.req("/api/be/emission/demarre?client=loin", ici = false).erreur.contains("émission par le réseau non autorisée"))
    }
}
