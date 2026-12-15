/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cw.skimmer.ChoixMoteurCw
import fr.f4ioz.satcombo.cw.skimmer.ModeleCw
import fr.f4ioz.satcombo.cw.skimmer.ReglagesSkimmer
import fr.f4ioz.satcombo.cw.skimmer.SkimmerCw
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONObject

/**
 * **The CW skimmer on the PC's sound** (the same engine as TellusMe's, `fr.f4ioz.satcombo.cw.skimmer`): every CW note
 * of the sound card (or of the dongle's demodulated audio) decoded at once — a list of traces with their audio
 * frequency, speed, signal-to-noise ratio, text and the callsigns believed. Reception only: nothing here keys or
 * transmits. It works only while someone looks at it (the page asks for [json]), at a low priority, and stops itself
 * trimming its traces when its load climbs, so the sound of SatMe-PC is never starved.
 *
 * « Skimmer IA »: the neural second stage, on the graphics card when it can be used (NVIDIA, [LecteurCuda]), else on the
 * processor; [reglageIa] says in words what runs.
 */
class SkimmerPc(private val stockage: Stockage, private val fil: Boolean = true, private val horloge: () -> Long = System::currentTimeMillis,
    /** Where the statistics and the learned corrections live (this computer only); null: nowhere (the tests). */
    private val dossier: java.io.File? = null) {

    /** The squares FT8 / FT4 gave (call → square), when the station can say: set by the station. */
    @Volatile var locatorsFt8: () -> Map<String, String> = { emptyMap() }

    /** The skimmer on (off by default: it costs a core's share while someone looks). */
    var actif: Boolean
        get() = stockage.getBoolean("pc_skimmer", false)
        set(v) { stockage.edit().putBoolean("pc_skimmer", v).apply(); if (!v) coupe() }

    val reglages = ReglagesSkimmer(stockage) { MAX_TRACES_PC }

    @Volatile private var moteur: SkimmerCw? = null
    private var iq = FloatArray(0)

    /** The engine, made when first needed. */
    @Synchronized private fun cw(): SkimmerCw = moteur ?: run {
        // First time: the reader is chosen from the setting and the machine ([ChoixMoteurCw]): the card when it can be used, else the processor, else the classic decoder.
        applique()
        // The note's frequency is the audio's: no dial, the centre is 0.
        SkimmerCw(reglages, actif = { actif }, fil = fil,
            fabriqueGpu = { fabriqueGpu() }).also {
            it.filtreFn = { filtre() }; moteur = it
            dossier?.let { d -> it.stats.lie(java.io.File(d, "stats-cw.json")); it.corrections.lie(java.io.File(d, "corrections-cw.json")) }
        }
    }

    /** The filter assumed for the mode now (audio Hz, low and high), null when unknown: set by the station. */
    @Volatile var filtre: () -> Pair<Double, Double>? = { null }

    private fun coupe() { moteur?.ferme(); moteur = null }

    /** The page's « Remettre à zéro » of the statistics. */
    fun videStats() { moteur?.stats?.videTout(); dossier?.let { java.io.File(it, "stats-cw.json").delete() } }

    /** From the sound card's thread: [n] samples at [rate]. Returns at once when the skimmer is off or nobody looks. */
    fun ecoute(pcm: ShortArray, n: Int, rate: Int) {
        if (!actif || !skimmerPermis) return
        val s = moteur ?: return
        if (!s.enService()) return
        if (iq.size < 2 * n) iq = FloatArray(2 * n)
        // In the units of a 24-bit I/Q (16-bit audio × 256): the levels the skimmer was tuned on.
        for (i in 0 until n) { iq[2 * i] = pcm[i] * 256f; iq[2 * i + 1] = 0f }
        s.fenetreRel = BAS_HAUT
        if (fil) s.recoit(iq, n, 0L, rate) else s.traite(iq.copyOf(2 * n), n, 0L, rate)
    }

    /** What the page reads: the skimmer's own JSON (the shape of TellusMe's `/api/skimmer`), the on/off and the Skimmer IA in words. */
    fun json(trace: Int? = null): JSONObject {
        val o = if (actif && skimmerPermis) cw().also { it.touche() }.json(trace) else JSONObject().put("actif", false).put("traces", org.json.JSONArray()).put("stations", org.json.JSONArray())
        o.put("pc", JSONObject().put("actif", actif).put("ia", reglageIa()).put("iaReglage", iaReglage).put("moteur", moteurJson()).put("materiel", materielJson()).put("source", "le son de la carte son"))
        return o
    }

    /** The statistics page's data (`GET api/skimmer/stats?periode=h24|j30|total`): the engine's when it runs, else what the file kept. */
    fun stats(periode: String): JSONObject {
        val ft8 = runCatching { locatorsFt8() }.getOrDefault(emptyMap()).mapValues { it.value to "ft8" }
        moteur?.let { return fr.f4ioz.satcombo.cw.skimmer.ApiInterfaceCw.stats(it, periode, ft8) }
        val s = fr.f4ioz.satcombo.cw.skimmer.StatistiquesCw()
        dossier?.let { s.lie(java.io.File(it, "stats-cw.json")) }
        for ((c, l) in ft8) s.locator(c, l.first, l.second)
        return s.json(if (periode in setOf("h24", "j30", "total")) periode else "total").put("ok", true)
    }

    /** The last overs heard (`GET api/skimmer/tours`), for the words to be mended by a click. */
    fun tours(): JSONObject = moteur?.let { fr.f4ioz.satcombo.cw.skimmer.ApiInterfaceCw.tours(it) } ?: JSONObject().put("ok", true).put("tours", org.json.JSONArray())

    fun cascade(depuis: Long, n: Int): JSONObject = if (actif) cw().cascade(depuis, n) else JSONObject().put("lignes", org.json.JSONArray())

    /** The CW page's « IA » setting: auto, gpu, cpu, classique or aucune ([ChoixMoteurCw]). Auto by default. */
    var iaReglage: String
        get() = ChoixMoteurCw.valide(stockage.getString("pc_cw_ia", null) ?: "auto")
        private set(v) { stockage.edit().putString("pc_cw_ia", ChoixMoteurCw.valide(v)).apply() }

    /** What this machine offers (a function so that the tests simulate a machine with or without a card). */
    @Volatile var detecteMateriel: () -> ChoixMoteurCw.Materiel = {
        val coeurs = Runtime.getRuntime().availableProcessors()
        val modele = runCatching { ModeleCw.embarque() != null }.getOrDefault(false)
        try { val c = LecteurCuda.detecte(); ChoixMoteurCw.Materiel(true, c.nom, "", modele, coeurs) }
        catch (e: Throwable) { ChoixMoteurCw.Materiel(false, "", (e.message ?: e.javaClass.simpleName).take(120), modele, coeurs) }
    }

    /** The graphics card's reader (replaced by the tests: no test touches the real card). */
    @Volatile var fabriqueGpu: () -> fr.f4ioz.satcombo.cw.skimmer.LecteurCw = { LecteurCuda.cree(ModeleCw.embarque() ?: throw IllegalStateException("poids du réseau absents")) }

    /** « aucune »: no skimmer at all (only the single-note decoder of the Carnet's card). */
    val skimmerPermis: Boolean get() = iaReglage != "aucune"

    @Volatile private var appliqueFait = false
    @Volatile var choix: ChoixMoteurCw.Choix = ChoixMoteurCw.decide("auto", ChoixMoteurCw.Materiel(false, modeleDisponible = false)); private set

    /** The setting turned into the skimmer's own: network on or off, card or processor, how many traces at once. */
    @Synchronized fun applique(): ChoixMoteurCw.Choix {
        val c = ChoixMoteurCw.decide(iaReglage, runCatching(detecteMateriel).getOrDefault(ChoixMoteurCw.Materiel(false, modeleDisponible = false)))
        choix = c; appliqueFait = true
        reglages.neurones = c.neurones
        reglages.materielIa = if (c.moteur == "cpu") "cpu" else if (iaReglage == "gpu") "gpu" else "auto"
        // The number of traces the network follows: adapted to the power, until the operator chooses his own.
        if (c.neurones && (!reglages.neuronesTracesChoisi || stockage.getBoolean("pc_cw_ia_traces_auto", false))) {
            reglages.neuronesTraces = c.traces
            stockage.edit().putBoolean("pc_cw_ia_traces_auto", true).apply()
        }
        return c
    }

    /** « coupe », « auto », « gpu » or « cpu »: the legacy Skimmer IA setting (« coupe » when no network runs). */
    fun reglageIa(): String = if (!reglages.neurones) "coupe" else reglages.materielIa

    fun fixeIa(v: String) {
        iaReglage = if (v == "coupe") "classique" else v
        applique()
        if (iaReglage == "aucune") coupe()
    }

    /** What really runs, for the page: the setting, the choice made, the reader in use (card, processor, classic), its load. */
    fun moteurJson(): JSONObject {
        // The choice is made at the first look, even when nothing listens yet (the page says what would run).
        if (!appliqueFait) applique()
        val c = choix
        val e = moteur?.materiel?.etat()
        val utilise = when {
            !skimmerPermis -> "aucune"
            !c.neurones -> "classique"
            e != null -> if (e.optString("utilise") == "gpu") "gpu" else "cpu"
            else -> c.moteur
        }
        // The card let go on the way (a failure, memory): the processor reads on, said here.
        val repli = c.repli || (c.moteur == "gpu" && utilise == "cpu")
        val dit = if (utilise == c.moteur) c.dit else if (utilise == "cpu" && c.moteur == "gpu") "carte graphique lâchée en route" + (e?.optString("raison").orEmpty().let { if (it.isNotBlank()) " ($it)" else "" }) + " : IA sur le processeur" else c.dit
        return JSONObject().put("reglage", iaReglage).put("voulu", c.moteur).put("utilise", utilise).put("repli", repli).put("dit", dit)
            .put("traces", c.traces).put("tracesIa", reglages.neuronesTraces)
            .put("coeurs", Runtime.getRuntime().availableProcessors())
    }

    /** The card as the driver sees it (no engine needed), and what the network runs on now. */
    fun materielJson(): JSONObject {
        val o = JSONObject()
        try { val c = LecteurCuda.detecte(); o.put("carte", c.nom).put("memoMo", c.memoMo).put("capacite", c.capacite).put("pilote", c.pilote).put("gpuUtilisable", true) }
        catch (e: Throwable) { o.put("gpuUtilisable", false).put("raison", (e.message ?: e.javaClass.simpleName).take(200)).put("autres", runCatching { LecteurCuda.autresCartes() }.getOrDefault("")) }
        moteur?.materiel?.let { o.put("etat", it.etat()) }
        return o
    }

    /** The POSTs: `/api/skimmer/on`, `/reglages` (ia, snrMini, traces, maxTraces), `/choisis`. */
    fun action(chemin: String, q: Map<String, String>): JSONObject {
        when (chemin) {
            "/api/skimmer/on" -> actif = q["on"] == "1"
            "/api/skimmer/reglages" -> {
                q["ia"]?.let { if (it == "coupe" || it in ChoixMoteurCw.REGLAGES) fixeIa(it) }
                q["snrMini"]?.toIntOrNull()?.let { reglages.snrMiniDb = it }
                q["traces"]?.toIntOrNull()?.let { reglages.neuronesTraces = it; stockage.edit().putBoolean("pc_cw_ia_traces_auto", false).apply() }
                q["maxTraces"]?.toIntOrNull()?.let { reglages.maxTraces = it }
                q["seuilDb"]?.toIntOrNull()?.let { reglages.seuilDb = it }
            }
            // A word mended by the operator's click; « retiens=1 »: also remembered, on this computer only.
            "/api/skimmer/corrige" -> return moteur?.let { fr.f4ioz.satcombo.cw.skimmer.ApiInterfaceCw.corrige(it, q["tour"]?.toIntOrNull() ?: -1, q["i"]?.toIntOrNull() ?: -1, q["bon"].orEmpty(), q["retiens"] == "1") }
                ?: JSONObject().put("ok", false).put("erreur", "skimmer coupé")
            "/api/skimmer/choisis" -> if (actif) cw().choisis(q["id"]?.toIntOrNull(), q["hz"]?.toDoubleOrNull())
        }
        return JSONObject().put("ok", true).put("actif", actif).put("ia", reglageIa())
    }

    companion object {
        /** The audio band watched (Hz): above the DC and the low cut, up to the top of the card's usable sound. */
        val BAS_HAUT = 250.0 to 3_300.0
        /** At most so many traces by default on the PC (the sound comes first). */
        const val MAX_TRACES_PC = 24
    }
}
