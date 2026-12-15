/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.phonie.BullePhonie
import fr.f4ioz.satcombo.phonie.DecoupeVoix
import fr.f4ioz.satcombo.phonie.FiltreParole
import fr.f4ioz.satcombo.phonie.FiltrePhonie
import fr.f4ioz.satcombo.phonie.GlossaireRadio
import fr.f4ioz.satcombo.phonie.LangageOm
import fr.f4ioz.satcombo.phonie.ParoleTraduite
import fr.f4ioz.satcombo.phonie.ProtocolePhonie
import fr.f4ioz.satcombo.phonie.ProtocolePhonie.Message
import fr.f4ioz.satcombo.phonie.Reechantillonneur
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * A bench, not a test: « Traduction parlée » before and after this lot, on the station's own recordings, with the real engines
 * (Whisper turbo, Argos's pairs, Piper, the timbre converter) read from `~/.satme/stt` — nothing written there: the helpers are
 * this tree's scripts. Skipped unless `SATME_BANC_TRADPARLEE` names the folder of the cutter's bench (`decoupes.json`, see
 * BancDecoupeTest). `SATME_BANC_CALCUL`: « cuda » or « cpu » for Whisper; `SATME_BANC_SORTIE`: where the listening files go.
 *
 * Each stage's time is measured for real, piece by piece; the chain is then played out on those times (one recogniser, then
 * — before — one worker synthesising and playing each over whole; — after — a translating stage, a synthesising stage and a
 * playing stage, each one at a time), so that the latency from a phrase's end to its voice is what the station would hear.
 */
class BancTradParleeTest {

    private val stt = File(System.getProperty("user.home"), ".satme/stt")
    private val env = mapOf("PYTHONIOENCODING" to "utf-8", "PYTHONUNBUFFERED" to "1", "HF_HUB_OFFLINE" to "1", "TRANSFORMERS_OFFLINE" to "1",
        "HF_HUB_DISABLE_TELEMETRY" to "1", "OMP_THREAD_LIMIT" to "2")

    private class Chrono<T>(val f: T) { var s = 0.0 }

    /** One piece through the stages: what was measured, what was said. */
    private class Piece(val flux: String, val debutS: Double, val dureeS: Double, val pretS: Double) {
        var sttS = 0.0; var tradS = 0.0; var synthS = 0.0; var cloneS = 0.0
        var langue = ""; var texte = ""; var traduction = ""; var dit = ""
        var morceaux: List<ProtocolePhonie.Morceau> = emptyList()
        var son: ShortArray? = null; var rate = 22_050
        /** Each phrase said: its end in the stream (s), its start in the voice's sound (s). */
        val phrases = ArrayList<Pair<Double, Double>>()
        var jetonsSource = 0; var jetonsGardes = 0
        var ecarte = ""
        // The chain played out.
        var finStt = 0.0; var finTrad = 0.0; var finSynth = 0.0; var joueS = -1.0
    }

    @Test fun banc() {
        val corpus = System.getenv("SATME_BANC_TRADPARLEE")?.let(::File)
        assumeTrue(corpus != null && File(corpus, "decoupes.json").isFile && File(stt, "bin/python").isFile)
        val calcul = System.getenv("SATME_BANC_CALCUL") ?: "cpu"
        val sortie = File(System.getenv("SATME_BANC_SORTIE") ?: corpus!!.path).apply { mkdirs() }
        val py = File(stt, "bin/python").path
        val res = File("src/main/resources/phonie").absoluteFile
        val script = File(res, "satme_phonie.py").path
        val scriptVoix = File(res, "satme_voix.py").path
        val decoupes = JSONObject(File(corpus, "decoupes.json").readText())

        val moteur = MoteurProcessus(listOf(py, script, "--modele", "turbo", "--modeles", "$stt/modeles", "--calcul", calcul, "--traduction", "$stt/traduction"), env)
        val pret = moteur.demarre()
        val traducteur = MoteurProcessus(listOf(py, script, "--traduction-seule", "--modeles", "$stt/modeles", "--traduction", "$stt/traduction"), env)
        traducteur.demarre()
        val piper = SynthesePiper(listOf(py, scriptVoix, "--parle", "--voix", "$stt/voix"), env).also { it.demarre() }
        val cloneOk = File(stt, "clonage/bin/python").isFile && File(stt, "clonage/modele/checkpoint.pth").isFile
        val clone = if (cloneOk) ConvertisseurProcessus(listOf("$stt/clonage/bin/python", scriptVoix, "--convertit", "--clone", "$stt/clonage/modele"), env).also { it.demarre() } else null

        val resultat = JSONObject().put("calcul", pret.calcul + " " + pret.type).put("clone", cloneOk)
        val voixMs = Chrono(0); val cloneMs = Chrono(0)
        val synthese = object : SyntheseVoix {
            override fun dit(voix: String, locuteur: String, phrases: List<String>, longueur: Double): Pair<List<FloatArray>, Int> {
                val t = System.nanoTime(); val r = piper.dit(voix, locuteur, phrases, longueur); voixMs.s += (System.nanoTime() - t) / 1e9; return r
            }
            override fun arrete() {}
        }
        val convertisseur = clone?.let { c -> object : ConvertisseurVoix {
            override fun convertit(ref: FloatArray, refRate: Int, src: FloatArray, srcRate: Int): Pair<FloatArray, Int> {
                val t = System.nanoTime(); val r = c.convertit(ref, refRate, src, srcRate); cloneMs.s += (System.nanoTime() - t) / 1e9; return r
            }
            override fun arrete() {}
        } }
        val moi = "F4IOZ"; val loc = "JN18FS"
        var id = 0L
        for (mode in listOf("avant", "apres")) {
            val install = InstallPhoniePc(stt.parentFile)
            val parole = ParolePc(StockageMemoire(), install, { py }, { "fr" }, { 0L }, { null }, {}, { _, _ -> }, { synthese }, { convertisseur }, flux = mode == "apres")
            parole.intonation = if (cloneOk) "clonee" else "proche"
            val doublons = FiltreParole()
            var horlogeDoublons = 0L
            val doublonsF = FiltreParole { horlogeDoublons }
            val pieces = ArrayList<Piece>()
            for (flux in decoupes.keys().asSequence().sorted()) {
                val l = decoupes.getJSONObject(flux).getJSONArray(mode)
                for (k in 0 until l.length()) {
                    val j = l.getJSONObject(k)
                    val p = Piece(flux, j.getDouble("debut"), j.getDouble("duree"), j.getDouble("pret"))
                    pieces += p
                    val pcm = ParolePc.litWav(File(corpus, j.getString("fichier")).readBytes()).first
                    val prompt = LangageOm.prompt("", moi, LangageOm.Vocabulaire.VIDE, true, loc)
                    val mots = LangageOm.motsCles(moi)
                    moteur.options(OptionsStt(leger = mode == "apres"))
                    var t = System.nanoTime()
                    val r = moteur.transcrit(++id, pcm, "", mode == "avant", if (mode == "avant") "fr" else "", prompt, mots)
                    p.sttS = (System.nanoTime() - t) / 1e9
                    if (r !is Message.Reponse) { p.ecarte = "erreur"; continue }
                    p.langue = r.langue
                    var gardes = FiltrePhonie.garde(r.morceaux).filterNot { LangageOm.recopieDuPrompt(it.texte, prompt) }
                    if (gardes.isEmpty()) { p.ecarte = if (r.morceaux.isEmpty()) "rien" else "filtre-stt"; continue }
                    val ctx = fr.f4ioz.satcombo.phonie.EpellationRadio.Contexte(moi, emptySet())
                    p.texte = LangageOm.corrige(gardes.joinToString(" ") { it.texte.trim() }, r.langue, LangageOm.Vocabulaire.VIDE, ctx)
                    p.jetonsSource = GlossaireRadio.protege(p.texte, r.langue).jetons.size
                    if (mode == "apres" && r.langue != "fr" && r.langue.isNotBlank()) {
                        val proteges = gardes.map { GlossaireRadio.protege(LangageOm.corrige(it.texte, r.langue, LangageOm.Vocabulaire.VIDE, ctx), r.langue) }
                        t = System.nanoTime()
                        val tr = traducteur.traduit(++id, proteges.map { it.texte }, r.langue, "fr")
                        p.tradS = (System.nanoTime() - t) / 1e9
                        if (tr != null) gardes = gardes.zip(proteges.zip(tr)).map { (m, pt) -> m.copy(traduction = GlossaireRadio.restaure(pt.second, pt.first.jetons)) }
                    }
                    if (mode == "avant") p.tradS = r.traductionS
                    p.morceaux = gardes
                    val traduit = if (gardes.any { it.traduction.isNotBlank() }) gardes.joinToString(" ") { it.traduction.trim() }.trim() else r.traduction.trim()
                    p.traduction = runCatching { LangageOm.corrige(traduit, "fr") }.getOrDefault(traduit)
                    val b = BullePhonie(id, (p.debutS * 1000).toLong(), p.dureeS, "carte", null, "", r.langue, r.proba, p.texte, p.traduction,
                        BullePhonie.confiance(gardes), r.calculS, emptyList(), if (p.traduction.isNotBlank()) "fr" else "")
                    val e = ParolePc.Entendu(b, pcm, gardes, r.traduction)
                    voixMs.s = 0.0; cloneMs.s = 0.0
                    t = System.nanoTime()
                    if (mode == "avant") {
                        val ph = parole.aDire(e) ?: run { p.ecarte = "pas-a-dire"; null } ?: continue
                        val langue = if (b.traduction.isNotBlank() && b.langue != "fr") "fr" else b.langue
                        val rd = parole.rends(ph, langue, pcm, ProtocolePhonie.RATE, b.langue)
                        p.son = rd.pcm; p.rate = rd.rate; p.dit = ph.joinToString(" ") { it.second }
                        positions(p, ph.map { it.first.finS }, ph.map { it.second })
                    } else {
                        val pr = parole.prepare(e) ?: run { p.ecarte = "filtre-parole"; null } ?: continue
                        horlogeDoublons = (p.pretS * 1000).toLong()
                        if (doublonsF.doublon(pr.texte, flux)) { p.ecarte = "doublon"; continue }
                        val rd = parole.rends(pr.phrases, pr.langue, pcm, ProtocolePhonie.RATE, b.langue)
                        p.son = rd.pcm; p.rate = rd.rate; p.dit = pr.texte
                        positions(p, pr.phrases.map { it.first.finS }, pr.phrases.map { it.second })
                    }
                    val tot = (System.nanoTime() - t) / 1e9
                    p.synthS = tot - cloneMs.s; p.cloneS = cloneMs.s
                    if (p.langue != "fr" && p.traduction.isNotBlank()) p.jetonsGardes = GlossaireRadio.protege(p.texte, p.langue).jetons.count { p.dit.contains(it) || p.traduction.contains(it) }
                }
            }
            doublons.oublie()
            joue(pieces, mode)
            resultat.put(mode, rapport(pieces))
            ecoute(pieces, corpus!!, sortie, mode)
            File(sortie, "banc-$mode.json").writeText(JSONArray(pieces.map { p ->
                JSONObject().put("flux", p.flux).put("debut", p.debutS).put("duree", p.dureeS).put("pret", p.pretS).put("stt", p.sttS).put("trad", p.tradS)
                    .put("synth", p.synthS).put("clone", p.cloneS).put("langue", p.langue).put("texte", p.texte).put("traduction", p.traduction)
                    .put("dit", p.dit).put("ecarte", p.ecarte).put("joue", p.joueS).put("phrases", JSONArray(p.phrases.map { JSONArray(listOf(it.first, it.second)) }))
            }).toString(1))
        }
        listOf(moteur, traducteur).forEach { it.arrete() }; piper.arrete(); clone?.arrete()
        File(sortie, "banc.json").writeText(resultat.toString(1))
    }

    /** Where each phrase said ends in the stream, and where its voice starts in the sound made (the phrases one after the other, 0.25 s between). */
    private fun positions(p: Piece, fins: List<Double>, textes: List<String>) {
        val son = p.son ?: return
        val total = son.size / p.rate.toDouble()
        val poids = textes.map { maxOf(1, it.length).toDouble() }
        val pauses = 0.25 * (textes.size - 1)
        var t = 0.0
        for (i in textes.indices) {
            p.phrases += (p.debutS + fins[i]) to t
            t += (total - pauses).coerceAtLeast(0.0) * poids[i] / poids.sum() + 0.25
        }
    }

    /**
     * The chain played out on the measured times. Before: the recogniser (writing and translating), then one worker that
     * synthesises an over and plays it before the next (2 waiting at most, none older than 30 s). After: the recogniser, the
     * translator, the synthesis, the playing (a breath of 0.15 s between phrases), each its own worker.
     */
    private fun joue(pieces: List<Piece>, mode: String) {
        for ((_, l) in pieces.groupBy { it.flux }) {
            var libreStt = 0.0; var libreTrad = 0.0; var libreSynth = 0.0; var libreJoue = 0.0
            for (p in l) {
                p.finStt = maxOf(p.pretS, libreStt) + p.sttS; libreStt = p.finStt
                if (p.son == null) continue
                val fin = p.debutS + p.dureeS
                if (mode == "avant") {
                    val debutSynth = maxOf(p.finStt, libreJoue)
                    if (debutSynth - fin > 30.0) { p.ecarte = "perime"; continue }
                    p.finSynth = debutSynth + p.synthS + p.cloneS
                    p.joueS = p.finSynth
                } else {
                    p.finTrad = maxOf(p.finStt, libreTrad) + p.tradS; libreTrad = p.finTrad
                    p.finSynth = maxOf(p.finTrad, libreSynth) + p.synthS + p.cloneS; libreSynth = p.finSynth
                    p.joueS = maxOf(p.finSynth, libreJoue + 0.15)
                    if (p.joueS - fin > 30.0) { p.ecarte = "perime"; p.joueS = -1.0; continue }
                }
                libreJoue = p.joueS + p.son!!.size / p.rate.toDouble()
            }
        }
    }

    private fun q(l: List<Double>, x: Double) = if (l.isEmpty()) 0.0 else l.sorted()[((l.size - 1) * x).toInt()]
    private fun r2(x: Double) = Math.round(x * 100) / 100.0

    private fun rapport(pieces: List<Piece>): JSONObject {
        val dites = pieces.filter { it.joueS >= 0 }
        val lat = dites.flatMap { p -> p.phrases.map { (fin, dans) -> p.joueS + dans - fin } }
        val finPiece = dites.map { p -> p.joueS - (p.debutS + p.dureeS) }
        val o = JSONObject()
        o.put("pieces", pieces.size).put("dites", dites.size).put("phrasesDites", lat.size)
            .put("ecartees", JSONObject(pieces.filter { it.ecarte.isNotEmpty() }.groupingBy { it.ecarte }.eachCount()))
            .put("latencePhraseMed", r2(q(lat, 0.5))).put("latencePhraseP90", r2(q(lat, 0.9))).put("latencePhraseMax", r2(lat.maxOrNull() ?: 0.0))
            .put("latenceFinPieceMed", r2(q(finPiece, 0.5)))
            .put("attenteDecoupeMed", r2(q(pieces.map { it.pretS - (it.debutS + it.dureeS) }, 0.5)))
            .put("sttMoy", r2(pieces.map { it.sttS }.average())).put("sttParS", r2(pieces.sumOf { it.sttS } / pieces.sumOf { it.dureeS }))
            .put("tradMoy", r2(dites.map { it.tradS }.average())).put("synthMoy", r2(dites.map { it.synthS }.average()))
            .put("cloneMoy", r2(dites.map { it.cloneS }.average()))
            .put("dureePieceMed", r2(q(pieces.map { it.dureeS }, 0.5)))
            .put("jetonsSource", dites.sumOf { it.jetonsSource }).put("jetonsGardes", dites.sumOf { it.jetonsGardes })
            .put("jetonsTraduitsSource", dites.filter { it.langue != "fr" && it.traduction.isNotBlank() }.sumOf { it.jetonsSource })
        return o
    }

    /** What the station would hear: the stream, lowered to 25 % while the voice speaks, the voice where it is said (the first 5 minutes). */
    private fun ecoute(pieces: List<Piece>, corpus: File, sortie: File, mode: String) {
        for ((flux, l) in pieces.groupBy { it.flux }) {
            val (x, rate) = ParolePc.litWav(File(corpus, flux).readBytes())
            val n = minOf(x.size, rate * 300)
            val voix = FloatArray(n + rate * 40)
            val baisse = BooleanArray(voix.size)
            for (p in l) {
                val s = p.son ?: continue
                if (p.joueS < 0) continue
                val y = Reechantillonneur(p.rate, rate).let { r -> r.pousse(FloatArray(s.size) { s[it] / 32768f }) + r.pousse(FloatArray(p.rate / 5)) }
                val a = (p.joueS * rate).toInt()
                for (i in y.indices) if (a + i in voix.indices) { voix[a + i] += y[i]; baisse[a + i] = true }
            }
            val fin = minOf(voix.size, maxOf(n, voix.indexOfLast { it != 0f } + rate))
            val mix = FloatArray(fin) { i -> (if (i < n) x[i] * (if (baisse[i]) ParolePc.BAISSE else 1f) else 0f) + voix[i] }
            File(sortie, "ecoute-${flux.removePrefix("flux_").removeSuffix(".wav")}-$mode.wav").writeBytes(ParoleTraduite.wav(ParoleTraduite.enShorts(mix, 0.9f), rate))
        }
    }
}
