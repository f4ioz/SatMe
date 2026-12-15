/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cat.BandesPoste
import fr.f4ioz.satcombo.station.CadranPoste
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * The manual dial of the « Poste » tab (`/api/poste/cadran`): what the rig's dial says, who has the rig, and the
 * operator's gestures — a frequency and a mode for the receive side, the hand taken from the Doppler loop or given
 * back, the memories. The rules are [CadranPoste]'s; the writing is [StationPc.regleCadran]'s (the CAT loop, between
 * two rounds, read back).
 *
 * **With the tracking.** While the Doppler loop drives the rig the dial writes nothing: it says so and offers
 * « Reprendre la main », which is the station's own « Maintien » ([StationPc.maintien]). A hand taken from here is
 * given back by itself when a followed pass begins or another satellite is followed, so the pass runs as it would
 * have with no dial; a « Maintien » the operator set with his own button is left alone.
 *
 * **MAIN, SUB and satellite mode (IC-9700).** Satellite mode left or taken again, MAIN and SUB exchanged, and — when a
 * band asked is held by the other receiver — the way out offered instead of a refusal ([CadranPoste.propositions]): the
 * exchange, or the other receiver moved to the free band. Each changes which VFO would transmit: one click each, never
 * while the rig transmits or the loop drives it, and the dial then says which receiver would transmit. The loop sets the
 * rig up again (satellite mode included) as soon as it drives: a followed pass runs as before.
 *
 * Nothing here transmits, and nothing is written while the rig transmits.
 */
class CadranPostePc(
    private val station: StationPc,
    private val occupation: () -> OccupationPc.Resultat,
    private val emet: () -> Boolean,
) {
    /** The hand taken from the dial (null: not taken here). */
    @Volatile private var prise: CadranPoste.Prise? = null
    private var veilleur: Thread? = null
    /** What was said when the hand went back by itself, and when. */
    @Volatile private var annonce = ""
    @Volatile private var annonceMs = 0L
    /** What the rig answered to the last tuning of each receiver ("MAIN", "SUB"): frequency, mode, when. */
    private class Ecrit(val hz: Long?, val mode: String?, val ms: Long)
    private val ecrits = java.util.concurrent.ConcurrentHashMap<String, Ecrit>()
    @Volatile private var modeSatellite: Boolean? = null
    @Volatile private var modeSatelliteMs = 0L
    /** The dial moved the receivers or left satellite mode since the loop last drove the rig (it sets it up again then). */
    @Volatile private var change = false

    private fun maintenant(): Long = station.etat.value.maintenant.takeIf { it > 0L } ?: System.currentTimeMillis()

    private fun modele(): String = station.etat.value.catModele

    private fun situation(oc: OccupationPc.Resultat = occupation()): CadranPoste.Situation {
        val e = station.etat.value
        return CadranPoste.Situation(
            connecte = e.catConnecte,
            emet = runCatching { emet() }.getOrDefault(true) || runCatching { station.posteEmet() }.getOrDefault(true),
            qo100 = station.qo100.etat.value.auPoste,
            pilote = runCatching { station.pilotageDoppler() }.getOrDefault(false),
            occupe = oc.poste,
            mainPrise = e.maintienDoppler,
            satellite = e.suivi?.name ?: oc.passage?.nom.orEmpty())
    }

    /** The hand taken here goes back when a followed pass begins ([CadranPoste.rend]); called by the watch and by each reading. */
    @Synchronized internal fun surveille() {
        val p = prise ?: return
        val e = station.etat.value
        // Lifted elsewhere (the « Maintien » button): nothing left to give back.
        if (!e.maintienDoppler) { prise = null; return }
        // « Direct (sans satellite) »: that hold is kept across the passes, nothing is given back by itself.
        if (e.direct) { prise = null; return }
        val oc = occupation()
        val dit = CadranPoste.rend(p, e.suivi?.catalogNumber, oc.passageEnCours, oc.debutMs, oc.passage?.nom.orEmpty()) ?: return
        prise = null
        station.maintien(false)
        annonce = dit; annonceMs = System.currentTimeMillis()
    }

    /** Watches for the pass while the hand is taken, and only then: the thread ends with the hand given back. */
    @Synchronized private fun veille() {
        if (veilleur?.isAlive == true) return
        veilleur = thread(isDaemon = true, name = "satme-cadran-poste") {
            while (prise != null) {
                runCatching { surveille() }
                runCatching { Thread.sleep(500) }.onFailure { return@thread }
            }
        }
    }

    private fun reperes(l: List<CadranPoste.Repere>) =
        JSONArray(l.map { JSONObject().put("nom", it.nom).put("hz", it.hz).put("mode", it.mode).put("quoi", it.quoi) })

    private fun memoires() = CadranPoste.memoiresDe(station.stockage.getString(CLE_MEMOIRES, ""))

    fun json(): JSONObject {
        surveille()
        val e = station.etat.value
        val m = modele()
        val oc = occupation()
        val s = situation(oc)
        val tenue = CadranPoste.tenue(s)
        val ce = station.stationCat.etat.value
        // The IC-9700 with nothing driving it is read on demand (dial, mode, S-meter), as for the programs that share it.
        val lu = if (station.posteIc9700() && !s.pilote) station.demandeLecture(false)?.takeIf { station.ageLecture(it) < 4_000L } else null
        val ecrit = ecrits["MAIN"]
        // What the rig answered to a tuning a moment ago comes before a reading that may be older than it.
        val frais = ecrit?.takeIf { !s.pilote && System.currentTimeMillis() - it.ms < 2_500L }
        val hz = frais?.hz ?: lu?.hz ?: ce.descenteHz?.let { station.posteRxCat(it) } ?: ecrit?.hz
        val modeBoucle = ce.mode?.let { it + if (ce.donnees == true && !it.endsWith("-D")) "-D" else "" }
        val mode = frais?.mode ?: lu?.mode ?: (if (s.pilote) modeBoucle else ecrit?.mode ?: modeBoucle)
        val t = maintenant()
        // Satellite mode: what a gesture just read comes before the periodic reading; unknown while the loop drives (it sets it itself).
        if (s.pilote) { change = false; modeSatellite = null }
        else if (lu?.satellite != null && System.currentTimeMillis() - modeSatelliteMs > 2_500L) modeSatellite = lu.satellite
        if (!station.posteIc9700()) modeSatellite = null
        val bandeMain = hz?.let { CadranPoste.bandeDe(m, it) }
        val o = JSONObject().put("ok", true)
            .put("connecte", e.catConnecte).put("simule", e.catSimule).put("modele", m).put("libelle", BandesPoste.libelle(m))
            .put("hz", hz ?: JSONObject.NULL).put("mode", mode ?: JSONObject.NULL)
            .put("lu", lu?.hz != null || ce.descenteHz != null)
            .put("smetre", lu?.smetre ?: JSONObject.NULL)
            .put("tenue", tenue.name.lowercase()).put("satellite", s.satellite).put("direct", e.direct)
            .put("phrase", if (e.direct && tenue == CadranPoste.Tenue.MAIN) fr.f4ioz.satcombo.station.ModeDirect.phrase(s.satellite) else CadranPoste.phrase(s))
            .put("peutReprendre", CadranPoste.peutReprendre(s))
            .put("mainAuto", prise != null)
            .put("deux", CadranPoste.deuxBandes(m)).put("modeSatellite", modeSatellite ?: JSONObject.NULL)
            .put("pas", JSONArray(CadranPoste.PAS))
            .put("bandes", reperes(CadranPoste.boutonsBande(m))).put("bandeActive", bandeMain ?: JSONObject.NULL)
            .put("emettrait", (if (CadranPoste.deuxBandes(m)) CadranPoste.emettrait(modeSatellite) else null) ?: JSONObject.NULL)
            .put("manoeuvres", CadranPoste.deuxBandes(m) && CadranPoste.refusManoeuvre(s, m) == null)
            .put("modes", JSONArray(CadranPoste.modes(m)))
            .put("usuelles", reperes(CadranPoste.usuelles(m))).put("memoires", reperes(memoires()))
            .put("couverture", BandesPoste.resume(m, satellite = false))
        ecrits["SUB"]?.let { o.put("sub", JSONObject().put("hz", it.hz ?: JSONObject.NULL).put("mode", it.mode ?: JSONObject.NULL)
            .put("bande", it.hz?.let { h -> CadranPoste.bandeDe(m, h) } ?: JSONObject.NULL)) }
        // The guard before a satellite transmission (the rig as the CAT loop read it): its refusal is the warning, its state is shown.
        val garde = if (station.posteIc9700()) runCatching { station.verdictBandeTx() }.getOrNull() else null
        // In direct mode no satellite is transmitted to: the one thing to warn about is a rig left in satellite mode (SUB would transmit).
        if (e.direct) { if (CadranPoste.deuxBandes(m)) fr.f4ioz.satcombo.station.ModeDirect.alerteSatellite(modeSatellite, ecrits["SUB"]?.hz?.let { h -> CadranPoste.bandeDe(m, h) })?.let { o.put("alerte", it) } }
        else if (CadranPoste.deuxBandes(m)) CadranPoste.alerteSatellite(s, modeSatellite, bandeMain, change, garde)?.let { o.put("alerte", it) }
        garde?.let { fr.f4ioz.satcombo.station.GardeBandeTx.ligne(it, s.satellite) }?.takeIf { it.isNotEmpty() }?.let { o.put("garde", it) }
        // The followed pass to come: when the loop takes the rig back by itself.
        oc.passage?.takeIf { it.aosMs > t }?.let { o.put("prochain", JSONObject().put("nom", it.nom).put("aos", it.aosMs).put("debut", oc.debutMs ?: it.aosMs)) }
        if (annonce.isNotEmpty() && System.currentTimeMillis() - annonceMs < 120_000L) o.put("annonce", annonce)
        return o
    }

    private fun non(raison: String, quoi: String = "refus") = json().put("ok", false).put("erreur", raison).put("refus", quoi)

    /**
     * A gesture of the page: `a` = regle (saisie or hz, mode, bande), main (on), memoire (nom, hz, mode), oublie (nom);
     * on the IC-9700 also satellite (on), echange, and manoeuvre (m = echange or detour, pour = the band asked, bande =
     * the receiver that asks; then, unless origine=bande, the tuning that was asked: saisie or hz, mode).
     */
    fun action(q: Map<String, String>): JSONObject = when (q["a"]) {
        "regle" -> regle(q)
        "main" -> main(q["on"] == "1")
        "satellite" -> manoeuvre(CadranPoste.Manoeuvre.SATELLITE, q)
        "echange" -> manoeuvre(CadranPoste.Manoeuvre.ECHANGE, q)
        "manoeuvre" -> when (q["m"]) {
            "echange" -> manoeuvre(CadranPoste.Manoeuvre.ECHANGE, q)
            "detour" -> manoeuvre(CadranPoste.Manoeuvre.DETOUR, q)
            else -> non("manœuvre inconnue", "parametre")
        }
        "memoire" -> {
            val hz = q["hz"]?.toLongOrNull() ?: 0L
            CadranPoste.ajouteMemoire(memoires(), q["nom"].orEmpty(), hz, q["mode"].orEmpty().takeIf { it in AccordPostePc.MODES }.orEmpty()).fold(
                { station.stockage.edit().putString(CLE_MEMOIRES, CadranPoste.memoiresVers(it)).apply(); json() },
                { non(it.message ?: "mémoire refusée", "memoire") })
        }
        "oublie" -> {
            station.stockage.edit().putString(CLE_MEMOIRES, CadranPoste.memoiresVers(CadranPoste.retireMemoire(memoires(), q["nom"].orEmpty()))).apply()
            json()
        }
        else -> non("geste inconnu", "parametre")
    }

    /** « Reprendre la main » (the Doppler loop on hold, by the station's own « Maintien ») and « Rendre la main ». */
    private fun main(on: Boolean): JSONObject {
        val s = situation()
        if (on) {
            if (!CadranPoste.peutReprendre(s)) return non(when (CadranPoste.tenue(s)) {
                CadranPoste.Tenue.EMISSION -> "le poste émet : la main ne se reprend pas pendant une émission"
                CadranPoste.Tenue.QO100 -> "QO-100 tient le poste : décoche « au poste » dans l'onglet QO-100"
                CadranPoste.Tenue.ABSENT -> "poste non connecté"
                else -> "tu as déjà la main"
            })
            synchronized(this) {
                prise = CadranPoste.Prise(maintenant(), station.etat.value.suivi?.catalogNumber)
                annonce = ""
                station.maintien(true)
            }
            veille()
        } else {
            // The rig is not where the uplink is (the guard before a transmission refuses), whoever moved it: the loop sets it up again.
            if (runCatching { station.verdictBandeTx() }.getOrNull() is fr.f4ioz.satcombo.station.GardeBandeTx.Verdict.Refus) station.stationCat.oublieArmement()
            synchronized(this) { prise = null; station.maintien(false) }
        }
        return json()
    }

    private val noms = mapOf(fr.f4ioz.satcombo.cat.BandPlan.Band.V to "2 m", fr.f4ioz.satcombo.cat.BandPlan.Band.U to "70 cm", fr.f4ioz.satcombo.cat.BandPlan.Band.L to "23 cm")

    /** What the rig answered to a gesture on its two receivers, kept for the page; returns it as [CadranPoste.DeuxRecepteurs]. */
    private fun retiens(rep: JSONObject): CadranPoste.DeuxRecepteurs {
        val m = modele()
        val maintenant = System.currentTimeMillis()
        fun un(cle: String, nom: String): String? {
            val o = rep.optJSONObject(cle) ?: return null
            val hz = if (o.isNull("hz")) null else o.optLong("hz")
            ecrits[nom] = Ecrit(hz, o.optString("mode").ifBlank { null }, maintenant)
            return hz?.let { CadranPoste.bandeDe(m, it) }
        }
        val main = un("main", "MAIN"); val sub = un("sub", "SUB")
        modeSatellite = rep.optBoolean("satellite"); modeSatelliteMs = maintenant
        val a = rep.optJSONArray("presentes")
        val presentes = (0 until (a?.length() ?: 0)).mapNotNull { i -> runCatching { noms[fr.f4ioz.satcombo.cat.BandPlan.Band.valueOf(a!!.getString(i))] }.getOrNull() }.toSet()
        return CadranPoste.DeuxRecepteurs(main, sub, modeSatellite, presentes)
    }

    /** Satellite mode, the exchange, the other receiver moved: refused in words or done, read back and said in one line. */
    private fun manoeuvre(quoi: CadranPoste.Manoeuvre, q: Map<String, String>): JSONObject {
        val m = modele()
        CadranPoste.refusManoeuvre(situation(), m)?.let { return non(it) }
        val sub = q["bande"]?.trim()?.lowercase() == "sub"
        val pour = q["pour"]?.trim().orEmpty()
        val demande = when (quoi) {
            CadranPoste.Manoeuvre.SATELLITE -> ManoeuvrePoste(ManoeuvrePoste.Quoi.SATELLITE, on = q["on"] == "1")
            CadranPoste.Manoeuvre.ECHANGE -> ManoeuvrePoste(ManoeuvrePoste.Quoi.ECHANGE)
            CadranPoste.Manoeuvre.DETOUR -> ManoeuvrePoste(ManoeuvrePoste.Quoi.DETOUR, sub = sub,
                bande = noms.entries.firstOrNull { it.value == pour }?.key ?: return non("bande à libérer inconnue", "parametre"))
        }
        val r = kotlinx.coroutines.runBlocking { station.manoeuvreCadran(demande) }
        val rep = r.getOrElse { return non(it.message.orEmpty().ifBlank { "le poste n'a pas pris cette manœuvre" }, "poste") }
        change = true
        val dit = CadranPoste.dit(quoi, retiens(rep), sub, pour.ifBlank { null })
        // The tuning that was asked for in the first place (a frequency typed, a memory): done now that the band is free.
        // A band's button asks for nothing more: each band keeps the frequency and the mode the rig had there.
        val suite = q["a"] == "manoeuvre" && q["origine"] != "bande" && (!q["saisie"].isNullOrBlank() || q["hz"] != null || !q["mode"].isNullOrBlank())
        if (suite) {
            val j = regle(q)
            return if (j.optBoolean("ok", true)) j.put("fait", dit) else j.put("erreur", dit + " Mais : " + j.optString("erreur")).put("fait", dit)
        }
        return json().put("fait", dit)
    }

    private fun regle(q: Map<String, String>): JSONObject {
        val m = modele()
        val sub = q["bande"]?.trim()?.lowercase() == "sub"
        val hz = when {
            !q["saisie"].isNullOrBlank() -> CadranPoste.analyse(q["saisie"].orEmpty()) { BandesPoste.couvre(m, it, satellite = false) }
                ?: return non("« ${q["saisie"].orEmpty().take(30)} » n'est pas une fréquence (exemples : 145.500, 435,61, 145500 kHz)", "parametre")
            // Notches of the wheel or the arrows from [de]: p up, m down, each by the step's grid or by one digit ([CadranPoste.pas], [CadranPoste.chiffre]).
            !q["crans"].isNullOrEmpty() -> {
                val crans = q["crans"].orEmpty()
                val de = q["de"]?.trim()?.toLongOrNull()?.takeIf { it > 0L } ?: return non("fréquence de départ illisible", "parametre")
                if (crans.length > 64 || crans.any { it != 'p' && it != 'm' }) return non("crans illisibles", "parametre")
                val poids = q["chiffre"]?.toLongOrNull()
                val pas = q["pas"]?.toLongOrNull()
                if (poids != null && poids !in CadranPoste.POIDS_MIN..CadranPoste.POIDS_MAX) return non("chiffre inconnu", "parametre")
                if (poids == null && pas !in CadranPoste.PAS) return non("pas inconnu (${CadranPoste.PAS.joinToString(", ")} Hz)", "parametre")
                crans.fold(de) { h, c -> val sens = if (c == 'p') 1 else -1; if (poids != null) CadranPoste.chiffre(h, poids, sens) else CadranPoste.pas(h, pas!!, sens) }
            }
            q["hz"] != null -> q["hz"]?.trim()?.toLongOrNull() ?: return non("fréquence illisible", "parametre")
            else -> null
        }
        val nomMode = q["mode"]?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        CadranPoste.refus(situation(), m, hz, nomMode, sub)?.let { return non(it) }
        val mode = nomMode?.let { AccordPostePc.MODES[it] ?: return non("mode $it inconnu", "parametre") }
        val r = kotlinx.coroutines.runBlocking { station.regleCadran(AccordPostePc.Demande(hz, mode, sub)) }
        return r.fold({ rep ->
            val lu = if (rep.isNull("hz")) null else rep.optLong("hz")
            ecrits[if (sub) "SUB" else "MAIN"] = Ecrit(lu ?: hz, rep.optString("mode").ifBlank { nomMode }, System.currentTimeMillis())
            if (rep.has("satellite") && station.posteIc9700()) modeSatellite = rep.optBoolean("satellite")
            json().put("regle", JSONObject().put("bande", if (sub) "SUB" else "MAIN").put("hz", lu ?: JSONObject.NULL).put("mode", rep.opt("mode") ?: JSONObject.NULL))
        }, {
            val m9700 = it.message.orEmpty()
            // The IC-9700 never has both receivers on one band: instead of a bare refusal, the ways out are offered
            // ([CadranPoste.propositions]) — nothing is done before the operator clicks one.
            if ("autre côté" in m9700 && hz != null) {
                val bande = CadranPoste.bandeDe(m, hz)
                val etat = kotlinx.coroutines.runBlocking { station.manoeuvreCadran(ManoeuvrePoste(ManoeuvrePoste.Quoi.ETAT)) }.getOrNull()?.let { e -> retiens(e) }
                val props = if (etat != null && bande != null) CadranPoste.propositions(etat, sub, bande) else emptyList()
                if (props.isNotEmpty() && bande != null) return non(CadranPoste.pourquoiPrise(sub, bande), "manoeuvre")
                    .put("pour", bande).put("demande", JSONObject().put("hz", hz).put("mode", nomMode ?: ""))
                    .put("propositions", JSONArray(props.map { p -> JSONObject().put("m", p.manoeuvre.name.lowercase()).put("texte", p.texte).put("libre", p.libre ?: JSONObject.NULL) }))
            }
            non(if ("autre côté" in m9700) m9700.substringBefore(" (bande déjà prise") + " : l'autre récepteur (" + (if (sub) "MAIN" else "SUB") +
                ") tient déjà cette bande, et l'IC-9700 n'a jamais ses deux récepteurs sur la même. Échange MAIN et SUB sur le poste, ou règle d'abord l'autre récepteur ailleurs."
                else m9700.ifBlank { "le poste n'a pas pris ce réglage" }, "poste")
        })
    }

    companion object {
        /** The operator's named memories (a JSON array), kept in the settings. */
        const val CLE_MEMOIRES = "pc_cadran_memoires"
    }
}

/** One gesture on the IC-9700's two receivers ([StationPc.manoeuvreCadran]). [sub]: the receiver that asks for [bande] (DETOUR). */
class ManoeuvrePoste(val quoi: Quoi, val on: Boolean = false, val sub: Boolean = false, val bande: fr.f4ioz.satcombo.cat.BandPlan.Band? = null) {
    enum class Quoi { ETAT, SATELLITE, ECHANGE, DETOUR }
}
