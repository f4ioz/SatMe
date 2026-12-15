/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The skimmer's settings, kept with the others (keys `skimmer.*`). */
class ReglagesSkimmer(private val s: Stockage, private val maxParDefaut: () -> Int = { 64 }) {
    /** At most so many traces decoded at once (the machine's profile proposes; 0 = that). */
    var maxTraces: Int get() = s.getInt("skimmer.max", 0).takeIf { it > 0 } ?: maxParDefaut()
        set(v) = put { putInt("skimmer.max", v.coerceIn(0, MAX_TRACES)) }
    /** "cw": only the CW segments of the IARU Region 1 band plan in the span; "tout": the whole span. */
    var largeur: String get() = s.getString("skimmer.largeur", "cw")!!.takeIf { it == "tout" } ?: "cw"
        set(v) = put { putString("skimmer.largeur", if (v == "tout") "tout" else "cw") }
    /** A trace is seen when its peak stands so many dB over the bin's noise. */
    var seuilDb: Int get() = s.getInt("skimmer.seuil", 9); set(v) = put { putInt("skimmer.seuil", v.coerceIn(4, 30)) }
    /** Where a carrier on the dial is heard in the IC-9700's CW audio (its « CW pitch », 300 to 900 Hz; 600 by default). */
    var tonaliteHz: Int get() = s.getInt("skimmer.tonalite", 600); set(v) = put { putInt("skimmer.tonalite", v.coerceIn(300, 900)) }
    var spotsActif: Boolean get() = s.getBoolean("skimmer.spots", false); set(v) = put { putBoolean("skimmer.spots", v) }
    var spotsPort: Int get() = s.getInt("skimmer.spots.port", PORT_SPOTS); set(v) = put { putInt("skimmer.spots.port", v.coerceIn(1024, 65535)) }
    var spotsReseau: Boolean get() = s.getBoolean("skimmer.spots.reseau", false); set(v) = put { putBoolean("skimmer.spots.reseau", v) }
    /** The neural second stage (« CW neuronale », [DecodeurNeuronal]): off by default. */
    var neurones: Boolean get() = s.getBoolean("skimmer.neurones", false); set(v) = put { putBoolean("skimmer.neurones", v) }
    /** The neural reading by beam search with the language model and the context ([FaisceauCtc]); off: the greedy one. */
    var faisceau: Boolean get() = s.getBoolean("skimmer.neurones.faisceau", true); set(v) = put { putBoolean("skimmer.neurones.faisceau", v) }
    /** How many traces it reads again at once (the one followed first, then the QSOs under way, then the weak ones). */
    var neuronesTraces: Int get() = s.getInt("skimmer.neurones.traces", 2).coerceIn(1, NEURONES_MAX_GPU)
        set(v) = put { putInt("skimmer.neurones.traces", v.coerceIn(1, NEURONES_MAX_GPU)) }
    /** Whether the number of traces was ever chosen (else the card reads more than the processor does). */
    val neuronesTracesChoisi: Boolean get() = s.getInt("skimmer.neurones.traces", -1) > 0
    /** Where the network runs: « auto » (the graphics card when it can be used), « gpu », « cpu » ([MaterielIa]). */
    var materielIa: String get() = MaterielIa.choixValide(s.getString("skimmer.neurones.materiel", "auto")); set(v) = put { putString("skimmer.neurones.materiel", MaterielIa.choixValide(v)) }
    /** A trace weaker than so many dB is noise (its text is not shown, no call comes of it); 0: off. The detection already asks [seuilDb]. */
    var snrMiniDb: Int get() = s.getInt("skimmer.snr.mini", 0); set(v) = put { putInt("skimmer.snr.mini", v.coerceIn(0, 40)) }
    private inline fun put(f: Stockage.Edition.() -> Unit) { s.edit().apply { f(); apply() } }

    fun json(): JSONObject = JSONObject().put("maxTraces", maxTraces).put("maxDefaut", maxParDefaut()).put("maxBorne", MAX_TRACES).put("largeur", largeur).put("seuilDb", seuilDb).put("snrMiniDb", snrMiniDb).put("tonaliteHz", tonaliteHz)
        .put("spots", JSONObject().put("actif", spotsActif).put("port", spotsPort).put("reseau", spotsReseau))
        .put("neurones", JSONObject().put("actif", neurones).put("traces", neuronesTraces).put("max", NEURONES_MAX).put("maxGpu", NEURONES_MAX_GPU).put("materiel", materielIa).put("modele", ModeleCw.disponible).put("faisceau", faisceau))

    companion object {
        /** The traces the network reads again at once: on the processor, on a graphics card. */
        const val NEURONES_MAX = 6
        const val NEURONES_MAX_GPU = 24
        /** The local spot server's port by default (the cluster's telnet 7300). */
        const val PORT_SPOTS = 7300
        /** The most traces the setting allows (the machine's profile proposes fewer on a Pi). */
        const val MAX_TRACES = 128
    }
}

/**
 * How a trace is found and kept (what the bench of the traces compares): a trace is **born** when its level stands
 * [verrouDb] over the bin's noise [confirmations] times within [fenetreMs], **lives** while it stands [relacheDb] over
 * it (hysteresis: born higher than it dies), and **goes** [oubliMs] after the last time it was seen. Null levels: the
 * detection threshold ([ReglagesSkimmer.seuilDb]), as before.
 */
data class ReglagesSuivi(val verrouDb: Int? = null, val relacheDb: Int? = null, val confirmations: Int = 3, val fenetreMs: Long = 3000, val oubliMs: Long = SkimmerCw.OUBLI_MS,
    /** A trace still reading marks is not forgotten (as before); false: only its level counts (noise read as marks keeps no ghost alive). */
    val marquesProlongent: Boolean = true)

/**
 * **The CW skimmer**: every CW signal of the Brick2's span heard at once.
 * One instance for the whole TellusMe, shared by every client — the
 * operator's page, a second screen, later a listener at a distance: they
 * all read the same traces, text, spots and waterfall rows ([json],
 * [cascade]); none costs a decoder more.
 *
 * - **One FFT** ([CanaliseurCw]) on the wide I/Q: its spectrum finds the
 *   traces (a peak standing [ReglagesSkimmer.seuilDb] over its bin's
 *   noise, narrow, keyed: a steady carrier is dropped) and feeds the
 *   waterfall; each trace gets its narrow 3 kHz channel from the same
 *   transform.
 * - **Two stages**: a [DecodeurRapide] on every trace, a [DecodeurFin]
 *   on the traces a client chose ([choisis], two at most), started on the
 *   trace's last ten seconds, its speed searched on them first.
 * - **Callsigns** through [ValidationIndicatifs]; the stations heard, their
 *   status (validated or doubtful, CQ, QRL?, a report, dupe, new DXCC),
 *   their moves (QSY) and their age; a spot for each validated one
 *   ([surSpot]: the local telnet server, never anywhere else).
 * - **Bounded**: at most [ReglagesSkimmer.maxTraces] traces; its own
 *   thread at low priority, fed through a bounded queue (the radio's
 *   thread only copies); the load measured, the traces trimmed when it
 *   climbs; nothing runs when nobody looks ([touche]) and no spot server
 *   listens, or when its module is off ([actif]).
 */
class SkimmerCw(
    val reglages: ReglagesSkimmer,
    val validation: ValidationIndicatifs = ValidationIndicatifs(),
    private val horloge: () -> Long = System::currentTimeMillis,
    /** The module is on (a module off costs nothing: [recoit] returns at once). */
    private val actif: () -> Boolean = { true },
    /** A spot for the local server (validated calls only). */
    private val surSpot: (SpotCw) -> Unit = {},
    /** Worked on that band already (the logbook): « doublon ». */
    private val travaille: (String, Long) -> Boolean = { _, _ -> false },
    /** A DXCC entity the logbook lacks: « nouveau DXCC ». */
    private val nouveauDxcc: (String, Long) -> Boolean = { _, _ -> false },
    /** Keeps the radio's stream going while the skimmer works (the Brick2's session). */
    private val entretient: () -> Unit = {},
    /** Its own thread (false: the tests call [traite] themselves). */
    private val fil: Boolean = true,
    /** The CW segments of the band plan (low, high in Hz) that [ReglagesSkimmer.largeur] « cw » keeps in the span; empty: the whole span. */
    private val segmentsCw: () -> List<Pair<Long, Long>> = { emptyList() },
    /** The amateur bands (low, high in Hz): with [ReglagesSkimmer.largeur] « tout », the span is kept inside them (nothing decoded outside,
     *  e.g. a broadcaster just below 7 MHz); empty: the whole span, as before. */
    private val bandesAmateur: () -> List<Pair<Long, Long>> = { emptyList() },
    /** A reader on a graphics card, made on first use (throws, with the reason in words, when there is none to use). */
    private val fabriqueGpu: (() -> LecteurCw)? = null,
    /** How the traces are born, live and go (the bench of the traces tries other values; the default is the habit). */
    private val suivi: ReglagesSuivi = ReglagesSuivi(),
) {
    /** This station's call (the operator's): the conversations know when somebody calls you. */
    @Volatile var monIndicatif: () -> String = { "" }

    /** What the operator corrected by hand and asked to remember: local to this computer, sent nowhere ([CorrectionsCw]). */
    val corrections = CorrectionsCw(horloge)

    /** What was heard, counted for the statistics page: the validated stations only, kept on this computer ([StatistiquesCw]). */
    val stats = StatistiquesCw(horloge)

    /** The conversations the overs make: who speaks to whom, the QSOs' state and what they gave ([ConversationsCw]). */
    val conversations = ConversationsCw(
        estAppel = { ValidationIndicatifs.forme(it) && runCatching { validation.entite(it) }.getOrNull() != null },
        pays = { runCatching { validation.entite(it) }.getOrNull() ?: "" },
        nouveauDxcc = { c, hz -> nouveauDxcc(c, hz) },
        monIndicatif = { monIndicatif() },
        voisins = { hz -> synchronized(stations) { stations.values.filter { kotlin.math.abs(it.hz - hz) < 5000 && it.statut == ValidationIndicatifs.Statut.VALIDE }.map { it.indicatif } } },
        fiable = { c -> synchronized(stations) { stations[c]?.statut == ValidationIndicatifs.Statut.VALIDE } },
        appris = { corrections.bonPour(it) },
        appelsAppris = { corrections.appels { c -> ValidationIndicatifs.forme(c) } })

    // ------------------------------------------------------------------ the samples in

    private class Bloc(val iq: FloatArray, val n: Int, val hz: Long, val debit: Int)
    private val file = ArrayBlockingQueue<Bloc>(400)
    val perdus = AtomicLong()
    @Volatile private var dernierClient = 0L
    @Volatile private var travailleur: Thread? = null
    @Volatile private var rejeu: Thread? = null
    @Volatile var rejeuNom: String = ""; private set
    @Volatile private var arret = false

    /** A client looked (the page, the API): the skimmer works for the next [CLIENT_MS]. */
    fun touche() {
        dernierClient = horloge()
        // The radio's stream started (or kept) for the skimmer, even with no spectrum on the screen.
        if (actif() && dernierClient - dernierEntretien > 2000) { dernierEntretien = dernierClient; runCatching { entretient() } }
    }
    @Volatile private var dernierEntretien = 0L

    /** Working now: its module on, and someone looking or the spot server listening. */
    fun enService(spotsEcoutent: Boolean = false): Boolean = actif() && (horloge() - dernierClient < CLIENT_MS || spotsEcoutent || reglages.spotsActif)

    /** From the radio's thread: [n] complex samples at [hz], [debit] (only copied; dropped when the skimmer lags). */
    fun recoit(iq: FloatArray, n: Int, hz: Long, debit: Int) {
        if (!enService() || rejeu != null || arret) return
        demarreFil()
        if (!file.offer(Bloc(iq.copyOf(2 * n), n, hz, debit))) perdus.incrementAndGet()
    }

    private fun demarreFil() {
        if (!fil || travailleur != null) return
        synchronized(this) {
            if (travailleur != null) return
            travailleur = Thread({
                PrioriteBasse.abaisse()
                var dernierEntretien = 0L
                while (!arret) {
                    val b = try { file.poll(500, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { null }
                    if (b != null) runCatching { traite(b.iq, b.n, b.hz, b.debit) }.onFailure { erreur = (it.message ?: it.javaClass.simpleName).take(120) }
                    val t = horloge()
                    if (enService() && t - dernierEntretien > 2000) { dernierEntretien = t; runCatching { entretient() } }
                }
            }, "tellus-skimmer-cw").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
        }
    }

    fun ferme() { arret = true; travailleur?.interrupt(); rejeu?.interrupt(); filNeur?.interrupt(); runCatching { stats.ecris() } }

    @Volatile var erreur: String = ""; private set

    // ------------------------------------------------------------------ the shared FFT and the traces

    private var canaliseur: CanaliseurCw? = null
    @Volatile var centreHz = 0L; private set
    @Volatile var debit = 0; private set
    private var court = FloatArray(0)
    private var plancher = FloatArray(0)
    private var pic = FloatArray(0)
    private var blocs = 0L
    /** The bins watched (fftshifted, [de] to [a) ), as the settings and the band plan say. */
    @Volatile private var de = 0
    @Volatile private var a = 0
    private val canal = FloatArray(CanaliseurCw.N_CANAL)
    private var compteur = 0
    /**
     * The last [PREROLL] blocks' spectrum around what is watched (a slot: its bins from [anneauDe], its block number):
     * a trace is found only after its first marks, so a new one reads them again from here — its first letters (the
     * « CQ », the call at the start of an answer) are not lost.
     */
    private val anneau = arrayOfNulls<FloatArray>(PREROLL)
    private val anneauDe = IntArray(PREROLL)
    private val anneauBloc = LongArray(PREROLL)
    private var anneauN = 0L
    private val listes = Any()

    /** One trace: a signal on a frequency, its channel, its decoders, what it said. */
    inner class TraceCw(val id: Int, @Volatile var hz: Double, val creeMs: Long) {
        val canal = CanalCw()
        val lecture = validation.Trace()
        /** Its note followed through drift, silences and fades, never onto a neighbour ([SuiviNoteCw]). */
        val suiveur = SuiviNoteCw(hz)
        private val decaleur = SuiviNoteCw.Decaleur()

        private val accorde = FloatArray(CanaliseurCw.N_CANAL)

        /**
         * This block's channel ([x]: [CanaliseurCw.N_CANAL] / 2 complex samples, cut on the bin nearest the note) to
         * the decoders. The fast and fine ones read it turned by what the bin missed ([resteHz]: the note on 0 Hz, a
         * narrower running mean loses nothing); the network reads it as cut, as it was taught (turned, it read a
         * little worse on the real corpus).
         */
        fun canal(x: FloatArray, resteHz: Double) {
            System.arraycopy(x, 0, accorde, 0, CanaliseurCw.N_CANAL)
            decaleur.decale(accorde, CanaliseurCw.N_CANAL / 2, resteHz)
            canal.echantillons(accorde, 0, CanaliseurCw.N_CANAL / 2) { trame(it) }
            canal.suisPoint(rapide.pointTrames, rapide.verrouille)
            neur?.echantillons(x, 0, CanaliseurCw.N_CANAL / 2)
        }
        val texte = Texte(TEXTE_MAX)
        val texteFin = Texte(TEXTE_FIN_MAX)
        val rapide = DecodeurRapide({ c, k -> caractere(c, k, RAPIDE) })
        @Volatile var fin: DecodeurFin? = null
        /** The neural stage's reader (the module on: every trace keeps its features), its text, whether it reads now. */
        @Volatile var neur: DecodeurNeuronal? = null
        val texteNeur = Texte(TEXTE_FIN_MAX)
        /** The network's raw (greedy) text, beside the beam's. */
        val texteNeurBrut = Texte(TEXTE_FIN_MAX)
        /** Read by the network now (one of the [ReglagesSkimmer.neuronesTraces] chosen); [neurAval]: its text goes on. */
        @Volatile var neurLit = false
        @Volatile var neurAval = false
        /** A window being read on the neural thread. */
        @Volatile var neurEnCours = false
        /** The channel's time (ms, the neural reader's clock) of the last mark. */
        @Volatile var marqueLuMs = 0.0
        @Volatile var finDepuisMs = 0L
        val histo = FloatArray(HISTO)
        var nHisto = 0L
        @Volatile var snrDb = 0.0
        /** Noise read as letters (speed, dash/dot, text): no text shown, no call. [fiab]: how far the trace can be trusted. */
        @Volatile var bruit = false
        @Volatile var fiab = QualiteCw.Fiabilite.DOUTEUX
        /** Outside the rig's filter ([filtreHz]): heard on the waterfall, not by the rig. */
        @Volatile var hors = false
        @Volatile var vueMs = creeMs
        @Volatile var marqueMs = 0L

        private fun caractere(c: String, k: Float, source: Int) {
            val t = horloge()
            when (source) { RAPIDE -> texte; FIN -> texteFin; else -> texteNeur }.ajoute(c, k)
            // The callsigns and the overs from the best decoder there is: the network's, the fine one's, the fast one's
            // (the fine one tells the silence before each letter: a hint for the word gaps).
            if (source == meilleure && !bruit) { val e = if (source == FIN) fin?.ecartPoints ?: Double.NaN else Double.NaN; lecture.caractere(c, k, t, e); auTour(c, k, t, e) }
        }

        /** Whose text goes on to the calls and the conversations now. */
        val meilleure: Int get() = if (neurLit && neurAval) NEUR else if (fin != null && fin?.evanouissement != true) FIN else RAPIDE

        /** The network's reader made (the module on), fed from now. */
        fun neurPret(modele: LecteurCw) {
            if (neur == null) neur = DecodeurNeuronal(modele, { c, k -> caractere(c, k, NEUR) }, { c, k -> texteNeurBrut.ajoute(c, k) }).also { d ->
                d.contexte = { contexteNeur(this) }
            }
            neur?.faisceau = faisceauNeur()
        }

        /** Read by the network from now: what it reads of the last seconds is only shown, its text goes on after. */
        fun neurDemarre() { if (neurLit) return; texteNeur.vide(); texteNeurBrut.vide(); neurAval = false; neurLit = true }
        fun neurArrete() { neurLit = false; neurAval = false }

        // The over under way: its characters and their confidence, when it began, the levels heard (its fist).
        private val tourT = StringBuilder()
        private val tourC = StringBuilder()
        private val tourE = ArrayList<Double>()
        private var tourDebutMs = 0L
        private var tourCarMs = 0L
        private val niveaux = FloatArray(48)
        private var nNiveaux = 0

        private fun auTour(c: String, k: Float, t: Long, ecart: Double) {
            if (c == " " && (tourT.isEmpty() || tourT.last() == ' ')) return
            if (tourT.isEmpty()) { tourDebutMs = t; nNiveaux = 0 }
            tourT.append(c); repeat(c.length) { tourC.append('0' + (k * 9).roundToInt().coerceIn(0, 9)); tourE += ecart }
            tourCarMs = t
            if (nNiveaux < niveaux.size) niveaux[nNiveaux++] = rapide.ecartDb.toFloat()
            // A very long over (a rag-chew) is handed on in pieces.
            if (tourT.length >= TOUR_MAX && c == " ") finTour(t, true)
        }

        /**
         * The over ends after a silence longer than a word gap (13 dots, 1.3 s at least) once the decoder has said
         * its last letter; [force]: now (the trace goes, the over is too long). It goes to the conversations.
         */
        fun finTour(m: Long, force: Boolean) {
            if (tourT.isEmpty()) return
            if (bruit) { tourT.setLength(0); tourC.setLength(0); tourE.clear(); return }
            val point = 1200.0 / max(5.0, (fin?.wpm ?: rapide.wpm))
            if (!force && (m - marqueMs < max(1300.0, 13 * point) || m - tourCarMs < 400)) return
            // The network's text comes a second or three behind: the over waits for it to reach its last mark.
            val nn = neur
            if (!force && meilleure == NEUR && nn != null && nn.faitMs < marqueLuMs + 200 && m - marqueMs < 8000) return
            // The word gaps the decoder missed put back (the language model, the fine decoder's silences).
            val (txt, conf) = DecoupeMots.texte(tourT.toString(), tourC.toString(), tourE.toDoubleArray())
            tourT.setLength(0); tourC.setLength(0); tourE.clear()
            if (txt.isBlank()) return
            // The fist: the level over the last two thirds of the over (the first letters still carry the one before).
            val a = nNiveaux / 3
            val niveau = if (nNiveaux > a) (a until nNiveaux).sumOf { niveaux[it].toDouble() } / (nNiveaux - a) else snrDb
            val l = lecture.indicatif()?.takeIf { validation.statut(it) == ValidationIndicatifs.Statut.VALIDE }?.indicatif
            runCatching { conversations.tour(id, hz, tourDebutMs, tourCarMs, txt, conf, fin?.wpm ?: rapide.wpm, niveau, l) }
        }

        fun trame(p: Float) {
            histo[(nHisto % HISTO).toInt()] = p; nHisto++
            rapide.trame(p)
            fin?.trame(p)
            if (rapide.marque) { marqueMs = horloge(); neur?.let { marqueLuMs = it.luMs } }
        }

        /** The fine decoder on: its speed searched on the last seconds, its levels primed, those seconds decoded again. */
        fun demarreFin() {
            if (fin != null) return
            val n = min(nHisto, HISTO.toLong()).toInt()
            val h = FloatArray(n) { histo[((nHisto - n + it) % HISTO).toInt()] }
            val point = DecodeurFin.choisisPoint(h, indice = if (rapide.fiable) rapide.pointTrames else null)
            val d = DecodeurFin({ c, k -> caractere(c, k, FIN) }, point)
            d.amorce(h)
            texteFin.vide()
            for (p in h) d.trame(p)
            fin = d; finDepuisMs = horloge()
        }

        fun arreteFin() { fin?.purge(); fin = null }
        /** The trace judged now: speed, dash/dot, text, level; then how far it is to be trusted. */
        fun evalue() {
            val wpm = fin?.wpm ?: rapide.wpm
            val tx = texteAffiche().texte(TEXTE_MAX)
            val trait = if (rapide.marquesLues >= 20) rapide.poing().traitPoint else 0.0
            val mini = reglages.snrMiniDb
            bruit = QualiteCw.vitesseHors(wpm) || QualiteCw.rythmeIncoherent(trait) || QualiteCw.texteBruit(tx) || (mini > 0 && snrDb < mini)
            val l = if (bruit) null else lecture.indicatif()
            fiab = when {
                bruit -> QualiteCw.Fiabilite.BRUIT
                l == null || validation.statut(l) != ValidationIndicatifs.Statut.VALIDE -> QualiteCw.Fiabilite.DOUTEUX
                l.total >= 3 && l.corrigeDe.isEmpty() && wpm > 0 && QualiteCw.contexteIndicatif(tx, l.indicatif) -> QualiteCw.Fiabilite.SUR
                else -> QualiteCw.Fiabilite.PROBABLE
            }
            val f = filtreActuel()
            hors = f != null && (hz < f.first || hz > f.second)
        }

        /** The text shown: the network's when it reads this trace, else the fine decoder's, else the fast one's. */
        fun texteAffiche(): Texte = if (neurLit) texteNeur else if (fin != null && fin?.evanouissement != true) texteFin else texte
        val emet: Boolean get() = horloge() - marqueMs < 1500
    }

    /** A rolling text with each character's confidence (a digit 0–9, for the page). */
    class Texte(private val max: Int) {
        private val t = StringBuilder(); private val c = StringBuilder()
        /** Every character ever added (the rolling text forgets the old ones: this counts them, for the benches). */
        @Volatile var total = 0L; private set
        @Synchronized fun ajoute(s: String, k: Float) {
            if (s == " " && (t.isEmpty() || t.last() == ' ')) return
            total += s.length
            t.append(s); repeat(s.length) { c.append(('0' + (k * 9).roundToInt().coerceIn(0, 9))) }
            if (t.length > max) { t.delete(0, t.length - max); c.delete(0, c.length - max) }
        }
        @Synchronized fun vide() { t.setLength(0); c.setLength(0) }
        @Synchronized fun texte(n: Int = max): String = t.substring(max(0, t.length - n))
        @Synchronized fun confiance(n: Int = max): String = c.substring(max(0, c.length - n))
    }

    @Volatile private var traces: List<TraceCw> = emptyList()
    private val listeNoire = HashMap<Long, Long>()
    /** Peaks seen but not yet a trace: how many times, since when (by 47 Hz cell). */
    private val vus = HashMap<Long, Pair<Int, Long>>()
    /** The traces now (read only). */
    fun traces(): List<TraceCw> = traces

    /** The traces decoded finely (a client chose them): two at most, the oldest choice leaves. */
    private val choisies = ArrayDeque<Int>()

    /** A client chose the trace [id] (or the one nearest [hz]): its fine decoder on. Null, or why not. */
    fun choisis(id: Int?, hz: Double? = null): TraceCw? {
        val t = traces.firstOrNull { it.id == id } ?: hz?.let { f -> traces.minByOrNull { kotlin.math.abs(it.hz - f) }?.takeIf { kotlin.math.abs(it.hz - f) < 300 } } ?: return null
        synchronized(listes) {
            choisies.remove(t.id); choisies.addLast(t.id)
            while (choisies.size > MAX_FINS) { val v = choisies.removeFirst(); traces.firstOrNull { it.id == v }?.arreteFin() }
            t.demarreFin()
        }
        return t
    }

    // ------------------------------------------------------------------ the waterfall

    private val lignes = arrayOfNulls<ByteArray>(LIGNES)
    private val lignesMs = LongArray(LIGNES)
    @Volatile private var seq = 0L
    /** The waterfall's bins (fftshifted) and how many are pooled into one column. */
    @Volatile private var cascadeDe = 0
    @Volatile private var cascadePas = 1

    // ------------------------------------------------------------------ the stations

    /** A station heard: its call, where, how strong, how fast, its status. */
    class StationCw(val indicatif: String) {
        @Volatile var hz = 0.0; @Volatile var snrDb = 0.0; @Volatile var wpm = 0.0
        @Volatile var premiereMs = 0L; @Volatile var derniereMs = 0L
        @Volatile var statut = ValidationIndicatifs.Statut.DOUTEUX
        @Volatile var cq = false; @Volatile var qrl = false; @Volatile var rapport = false
        @Volatile var doublon = false; @Volatile var nouveauDxcc = false; @Volatile var pays = ""
        @Volatile var qsyDeHz = 0.0; @Volatile var qsyMs = 0L
        @Volatile var spotMs = 0L; @Volatile var spotHz = 0.0
        @Volatile var traceId = -1; @Volatile var corrigeDe = ""
        /** Readings of the call on its trace (its variants' included). */
        @Volatile var lectures = 0
        @Volatile var poing: DecodeurRapide.Poing? = null
    }
    private val stations = LinkedHashMap<String, StationCw>()
    /** Every station shown since the start (for the developer's comparison with the RBN: [JournalSkimmer]). */
    val journal = JournalSkimmer()

    /** The stations heard now (a copy), for the spots on the main waterfall. */
    fun stationsVues(): List<StationCw> = synchronized(stations) { stations.values.toList() }
    private val spots = ArrayDeque<SpotCw>()

    // ------------------------------------------------------------------ the load

    private var nanosTraitement = 0L
    private var debutMesure = 0L
    @Volatile var chargePct = 0.0; private set
    /** Traces allowed now (trimmed when the load climbs above [BUDGET_PCT] of one core). */
    @Volatile var limite = ReglagesSkimmer.MAX_TRACES; private set
    /** Signals left without a trace at the last detection because the ceiling was reached (« 64/64 traces »). */
    @Volatile var ignores = 0; private set

    // ------------------------------------------------------------------ processing

    /** [n] complex samples at [hz], [debit]: the FFT, the traces, the decoders, the waterfall (the skimmer's thread, or a test). */
    fun traite(iq: FloatArray, n: Int, hz: Long, debit: Int) {
        val t0 = System.nanoTime()
        if (canaliseur == null || debit != this.debit) {
            canaliseur = CanaliseurCw(debit); this.debit = debit; centreHz = hz; reinitialiseSpectre()
        } else if (hz != centreHz) { centreHz = hz; reinitialiseSpectre() }
        val c = canaliseur!!
        c.echantillons(iq, n) { bloc(c) }
        nanosTraitement += System.nanoTime() - t0
        val m = horloge()
        if (debutMesure == 0L) debutMesure = m
        if (m - debutMesure >= 5000) {
            chargePct = nanosTraitement / 1e6 / (m - debutMesure) * 100
            nanosTraitement = 0; debutMesure = m
            // Too heavy: fewer traces (the weakest go first); light again: back up slowly.
            limite = if (chargePct > BUDGET_PCT) max(4, (traces.size * 0.8).toInt()) else min(ReglagesSkimmer.MAX_TRACES, limite + 2)
        }
    }

    private fun reinitialiseSpectre() {
        val c = canaliseur ?: return
        court = FloatArray(c.n); plancher = FloatArray(c.n); pic = FloatArray(c.n); blocs = 0
        anneauN = 0; anneau.fill(null)
        // The traces keep their frequency; those now outside the span go.
        val bord = debit * 0.47
        synchronized(listes) { traces = traces.filter { kotlin.math.abs(it.hz - centreHz) < bord } }
        // The waterfall's rows were of another span: forgotten.
        synchronized(lignes) { lignes.fill(null) }
        regardee()
    }

    /** The bins watched: the CW segments of the band plan within the span (or the whole span), its edges left out. */
    private fun regardee() {
        val c = canaliseur ?: return
        val bas = centreHz - debit * 0.47; val haut = centreHz + debit * 0.47
        var f0 = bas; var f1 = haut
        val rel = fenetreRel
        if (rel != null) {
            // The rig's audio ([SkimmerPoste]): only the half-band of the sideband it demodulated, from its low cut to its filter's end.
            f0 = max(bas, centreHz + rel.first); f1 = min(haut, centreHz + rel.second)
        } else if (reglages.largeur != "tout") {
            val tous = segmentsCw()
            // No band plan given (the sound of a sound card, say): the whole span, as « tout ».
            if (tous.isNotEmpty()) {
                val segs = tous.filter { it.second > bas && it.first < haut }
                if (segs.isEmpty()) { de = 0; a = 0; return }
                f0 = max(bas, segs.minOf { it.first }.toDouble()); f1 = min(haut, segs.maxOf { it.second }.toDouble())
            }
        } else {
            val bandes = bandesAmateur()
            if (bandes.isNotEmpty()) {
                val bs = bandes.filter { it.second > bas && it.first < haut }
                if (bs.isEmpty()) { de = 0; a = 0; return }
                f0 = max(bas, bs.minOf { it.first }.toDouble()); f1 = min(haut, bs.maxOf { it.second }.toDouble())
            }
        }
        de = ((f0 - centreHz) / c.binHz + c.n / 2).toInt().coerceIn(0, c.n)
        a = ((f1 - centreHz) / c.binHz + c.n / 2).toInt().coerceIn(de, c.n)
        cascadePas = max(1, (a - de + COLONNES - 1) / COLONNES)
        cascadeDe = de
    }

    /**
     * What is watched, as offsets from the centre (Hz), when the sound is the rig's audio ([SkimmerPoste]); null: the
     * Brick2's I/Q, where the settings and the band plan say. Set before the samples that go with it.
     */
    /** The rig's filter on the air ([low, high] Hz): the traces outside are « hors du filtre » (null: unknown). */
    @Volatile var filtreHz: Pair<Double, Double>? = null
    /** The same, asked each time (the mode and the dial change): wins over [filtreHz] when it answers. */
    @Volatile var filtreFn: () -> Pair<Double, Double>? = { null }
    fun filtreActuel(): Pair<Double, Double>? = runCatching { filtreFn() }.getOrNull() ?: filtreHz
    @Volatile var fenetreRel: Pair<Double, Double>? = null
        set(v) { if (field != v) { field = v; if (canaliseur != null) regardee() } }

    /** The CW segments of the span that the skimmer watches, Hz (for the page's band-plan strip). */
    fun regardeHz(): Pair<Double, Double> {
        val c = canaliseur ?: return 0.0 to 0.0
        return centreHz + (de - c.n / 2) * c.binHz to centreHz + (a - c.n / 2) * c.binHz
    }

    private fun hzDe(c: CanaliseurCw, k: Int) = centreHz + (k - c.n / 2) * c.binHz

    private fun bloc(c: CanaliseurCw) {
        blocs++
        val s = c.spectreDb
        // The bins' short level, their noise (slow, kept off the signals) and their peak (held, 6 dB/s down).
        for (k in de until a) {
            val p = Math.pow(10.0, s[k] / 10.0).toFloat()
            court[k] = if (blocs == 1L) p else 0.6f * court[k] + 0.4f * p
            // The noise: a running median (down a little when below, up a little when above, hardly at all on a
            // signal), started from the first half second's mean.
            plancher[k] = when {
                blocs <= 24L -> (plancher[k] * (blocs - 1) + court[k]) / blocs
                court[k] < plancher[k] -> plancher[k] * 0.97f
                court[k] < 4f * plancher[k] -> plancher[k] * 1.01f
                else -> plancher[k] * 1.0005f
            }
            pic[k] = max(court[k], pic[k] * 0.97f)
        }
        // The waterfall: this block's spectrum, pooled to at most [COLONNES] columns.
        val pas = cascadePas
        val nc = (a - de + pas - 1) / pas
        if (nc > 0) {
            val l = ByteArray(nc)
            for (j in 0 until nc) {
                var m = -1e9f
                for (k in de + j * pas until min(a, de + (j + 1) * pas)) m = max(m, s[k])
                l[j] = ((m + 20f) * 1.5f).roundToInt().coerceIn(0, 255).toByte()
            }
            synchronized(lignes) { val i = (seq % LIGNES).toInt(); lignes[i] = l; lignesMs[i] = horloge(); seq++ }
        }
        if (blocs % 4 == 0L && blocs > 20) detecte(c)
        // The overs that ended go to the conversations.
        if (blocs % 8 == 0L) { val m = horloge(); for (t in traces) t.finTour(m, false) }
        // Each trace's channel from this block.
        for (t in traces) {
            c.canal(c.bin(t.hz - centreHz), canal)
            t.canal(canal, SuiviNoteCw.Decaleur.reste(t.hz - centreHz, c.binHz))
        }
        neurones()
        // This block kept, around what is watched, for the traces found later.
        val deS = max(0, de - CanaliseurCw.N_CANAL / 2); val aS = min(c.n, a + CanaliseurCw.N_CANAL / 2)
        if (aS > deS) {
            val i = (anneauN % PREROLL).toInt()
            val taille = 2 * (aS - deS)
            val f = anneau[i]?.takeIf { it.size == taille } ?: FloatArray(taille).also { anneau[i] = it }
            c.copie(deS, aS, f); anneauDe[i] = deS; anneauBloc[i] = c.blocs; anneauN++
        }
    }

    /** A new trace reads the blocks kept (the oldest first): its decoders start on the marks sent before it was found. */
    private fun relit(c: CanaliseurCw, t: TraceCw) {
        val k0 = c.bin(t.hz - centreHz)
        val reste = SuiviNoteCw.Decaleur.reste(t.hz - centreHz, c.binHz)
        val n = min(anneauN, PREROLL.toLong()).toInt()
        for (j in 0 until n) {
            val i = ((anneauN - n + j) % PREROLL).toInt()
            val f = anneau[i] ?: continue
            // Only consecutive blocks of this span (a change of span forgets them).
            if (anneauBloc[i] != c.blocs - n + j) continue
            c.canal(k0, f, anneauDe[i], anneauBloc[i], canal)
            t.canal(canal, reste)
        }
    }

    private fun detecte(c: CanaliseurCw) {
        val m = horloge()
        val seuil = Math.pow(10.0, (suivi.relacheDb ?: reglages.seuilDb) / 10.0).toFloat()
        val verrou = Math.pow(10.0, (suivi.verrouDb ?: reglages.seuilDb) / 10.0).toFloat()
        val candidats = ArrayList<Pair<Int, Float>>()
        for (k in max(de, 2) until min(a, c.n - 2)) {
            if (plancher[k] <= 0f) continue
            val r = pic[k] / plancher[k]
            if (r < min(seuil, verrou)) continue
            if (pic[k] < pic[k - 1] || pic[k] < pic[k + 1] || pic[k] < pic[k - 2] || pic[k] < pic[k + 2]) continue
            // A wide signal (voice, data): too many bins over the threshold around it — and within 15 dB of its peak: the skirts of a
            // strong carrier with hard edges (key clicks) lie far below it and are no reason to ignore it.
            val bas = max(seuil, r * LARGE_SOUS_PIC)
            var large = 0
            for (j in max(de, k - 8)..min(a - 1, k + 8)) if (plancher[j] > 0 && pic[j] / plancher[j] >= bas) large++
            if (large > 9) continue
            candidats += k to r
        }
        var ignores = 0
        // Each trace's note followed (only while its key is down, its drift bounded: [SuiviNoteCw]).
        for (t in traces) { t.suiveur.regarde(m, court, plancher, centreHz.toDouble(), de, a); t.hz = t.suiveur.hz }
        synchronized(listes) {
            val l = traces.toMutableList()
            for ((k, r) in candidats.sortedByDescending { it.second }) {
                // Sub-bin: the parabola through the peak and its neighbours.
                val y0 = pic[k - 1]; val y1 = pic[k]; val y2 = pic[k + 1]
                val d = (y0 - y2) / (2f * (y0 - 2 * y1 + y2)).let { if (it == 0f) 1f else it }
                val f = hzDe(c, k) + d.coerceIn(-0.5f, 0.5f) * c.binHz
                val snr = 10 * log10(r.toDouble())
                // The trace this peak is: the nearest within 2.2 bins — but a peak further than a signal's width from it
                // and about as strong is a neighbour, a trace of its own (the trace does not jump to it).
                val t = l.filter { kotlin.math.abs(it.hz - f) <= 2.2 * c.binHz }.minByOrNull { kotlin.math.abs(it.hz - f) }
                    ?.takeUnless { kotlin.math.abs(it.hz - f) > LARGEUR_BINS * c.binHz && snr > it.snrDb - VOISIN_DB }
                // The key clicks of a strong neighbour (within 250 Hz, 12 dB stronger) are not a station.
                if (t == null && l.any { kotlin.math.abs(it.hz - f) < 250 && it.snrDb > snr + 12 }) continue
                if (t != null) { if (r >= seuil) { t.vueMs = m; t.snrDb = 0.8 * t.snrDb + 0.2 * snr } }
                else if (r < verrou) continue
                else if (l.size >= min(reglages.maxTraces, limite)) { if (court[k] / plancher[k] >= verrou && (listeNoire[Math.round(f / 50)] ?: 0L) < m) ignores++ }
                else if ((listeNoire[Math.round(f / 50)] ?: 0L) < m) {
                    // A new trace only once its level stood over the threshold afresh (not the held peak) three times
                    // within three seconds: a hiss peak does not.
                    if (court[k] / plancher[k] < verrou) continue
                    // A broadband burst (an impulse, a crash, the clicks of a strong neighbour) lifts every bin around at once: it counts for no one.
                    if (explosion(k, verrou)) continue
                    val cle = Math.round(f / (2 * c.binHz))
                    val (n, depuis) = vus[cle]?.takeIf { m - it.second < suivi.fenetreMs } ?: (0 to m)
                    if (n + 1 >= suivi.confirmations) { vus.remove(cle); l += TraceCw(++compteur, f, m).also { it.snrDb = snr; modeleNeur()?.let { mo -> it.neurPret(mo) }; relit(c, it) } } else vus[cle] = (n + 1) to depuis
                }
            }
            // A trace gone quiet for long goes; a steady carrier (nothing keyed after 12 s) goes for a minute.
            l.removeAll { t ->
                val vieux = m - t.vueMs > suivi.oubliMs && (!suivi.marquesProlongent || m - t.marqueMs > suivi.oubliMs)
                val porteuse = m - t.creeMs > 12_000 && t.rapide.marquesLues == 0 && m - t.vueMs < 2000
                if (porteuse) listeNoire[Math.round(t.hz / 50)] = m + 60_000
                if (vieux || porteuse) { t.lecture.finMot(m); choisies.remove(t.id); if (vieux) t.finTour(m, true) }
                vieux || porteuse
            }
            // Two traces on one note (a fade, a drift brought them together): the younger goes.
            val doublons = l.filter { t -> l.any { o -> o.id < t.id && kotlin.math.abs(o.hz - t.hz) < DOUBLON_BINS * c.binHz } }.toSet()
            for (t in doublons) { t.lecture.finMot(m); choisies.remove(t.id); t.finTour(m, true) }
            l.removeAll(doublons)
            // Over the limit (the load, a smaller setting): the weakest go.
            val max = min(reglages.maxTraces, limite)
            if (l.size > max) { val garde = l.sortedByDescending { it.snrDb }.take(max).toSet(); l.retainAll(garde) }
            traces = l
        }
        this.ignores = ignores
        if (blocs % 24 == 0L) { stationsAJour(m); listeNoire.entries.removeAll { it.value < m }; vus.entries.removeAll { m - it.value.second > suivi.fenetreMs } }
    }

    /** This block lifts at least [EXPLOSION_PART] of the bins within ±[EXPLOSION_BINS] of [k] over the threshold: broadband, not a signal. */
    private fun explosion(k: Int, verrou: Float): Boolean {
        var n = 0; var tot = 0
        for (j in max(de, k - EXPLOSION_BINS)..min(a - 1, k + EXPLOSION_BINS)) { tot++; if (plancher[j] > 0 && court[j] / plancher[j] >= verrou) n++ }
        return tot >= 8 && n >= EXPLOSION_PART * tot
    }

    /** The stations from the traces' calls; spots for the validated ones (once per 10 min and frequency). */
    private fun stationsAJour(m: Long) {
        val liste = validation.liste()
        for (t in traces) {
            t.evalue()
            if (t.bruit) { synchronized(stations) { stations.values.removeAll { it.traceId == t.id } }; continue }
            val l = t.lecture.indicatif() ?: continue
            val statut = validation.statut(l)
            // The variants merged on this trace: their stations go (one label, the call's).
            if (l.variantes.isNotEmpty()) synchronized(stations) {
                for (v in l.variantes) stations[v]?.takeIf { it.traceId == t.id || kotlin.math.abs(it.hz - t.hz) <= FUSION_HZ }?.let { stations.remove(v); journal.fusionne(v, l.indicatif) }
            }
            // One letter off a call believed within ±200 Hz (another trace on the same signal, a busted reading): that call.
            val fort = synchronized(stations) {
                stations.values.firstOrNull { o ->
                    o.indicatif != l.indicatif && o.statut == ValidationIndicatifs.Statut.VALIDE && kotlin.math.abs(o.hz - t.hz) <= FUSION_HZ && m - o.derniereMs < 120_000 &&
                        ValidationIndicatifs.distance1(o.indicatif, l.indicatif) && !(liste?.invoke(o.indicatif) == true && liste(l.indicatif)) &&
                        (statut != ValidationIndicatifs.Statut.VALIDE || o.lectures > l.total)
                }
            }
            if (fort != null) {
                synchronized(stations) { stations[l.indicatif]?.takeIf { it.traceId == t.id || kotlin.math.abs(it.hz - t.hz) <= FUSION_HZ }?.let { stations.remove(l.indicatif) } }
                journal.fusionne(l.indicatif, fort.indicatif)
                // Its own trace gone: this one carries it on.
                if (traces.none { it.id == fort.traceId }) { fort.traceId = t.id; fort.hz = t.hz; fort.derniereMs = m }
                continue
            }
            // A doubtful call stays on its trace, marked so, and goes nowhere else: no station, no spot, no conversation.
            if (statut != ValidationIndicatifs.Statut.VALIDE) { synchronized(stations) { stations[l.indicatif]?.takeIf { it.traceId == t.id }?.let { stations.remove(l.indicatif) } }; continue }
            val s = synchronized(stations) { stations.getOrPut(l.indicatif) { StationCw(l.indicatif).also { it.premiereMs = m; it.hz = t.hz } } }
            if (s.traceId != t.id && kotlin.math.abs(s.hz - t.hz) > 300 && s.derniereMs > 0) { s.qsyDeHz = s.hz; s.qsyMs = m }
            s.hz = t.hz; s.snrDb = t.snrDb; s.wpm = (t.fin?.wpm ?: t.rapide.wpm); s.derniereMs = m; s.traceId = t.id
            s.statut = statut; s.corrigeDe = l.corrigeDe; s.lectures = l.total
            journal.vu(s, m)
            s.cq = m - t.lecture.cqMs < 60_000; s.qrl = m - t.lecture.qrlMs < 30_000; s.rapport = m - t.lecture.rapportMs < 60_000
            s.doublon = runCatching { travaille(s.indicatif, t.hz.toLong()) }.getOrDefault(false)
            s.nouveauDxcc = runCatching { nouveauDxcc(s.indicatif, t.hz.toLong()) }.getOrDefault(false)
            s.pays = runCatching { validation.entite(s.indicatif) }.getOrNull() ?: ""
            s.poing = t.rapide.poing()
            runCatching { stats.note(s.indicatif, s.hz / 1000.0, s.snrDb.roundToInt(), s.wpm.roundToInt(), s.cq, s.pays, m) }
            if (t.fiab == QualiteCw.Fiabilite.SUR && (m - s.spotMs > SPOT_MS || kotlin.math.abs(s.spotHz - s.hz) > 1000)) {
                s.spotMs = m; s.spotHz = s.hz
                val sp = SpotCw(Math.round(s.hz / 100.0) / 10.0, s.indicatif, s.snrDb.roundToInt(), s.wpm.roundToInt(), s.cq, m)
                synchronized(spots) { spots.addLast(sp); while (spots.size > 100) spots.removeFirst() }
                runCatching { surSpot(sp) }
            }
        }
        // Forgotten after [STATION_MS] without a word.
        synchronized(stations) { stations.values.removeAll { m - it.derniereMs > STATION_MS } }
        conversations.menage(m)
    }

    // ------------------------------------------------------------------ replay of a recording

    /**
     * A recording of « Remonter le temps » (SigMF, ci16) played into the skimmer at its own pace instead of the
     * radio: the traces and the text of that moment. Null, or why not.
     */
    fun rejoue(meta: java.io.File): String? {
        val m = runCatching { fr.f4ioz.satcombo.sdr.SigMF.litMeta(meta.readText()) }.getOrNull() ?: return "enregistrement illisible"
        if (m.format != fr.f4ioz.satcombo.sdr.SigMF.Format.CI16) return "format ${m.format.sigmf} : seulement ci16"
        val data = fr.f4ioz.satcombo.sdr.SigMF.data(meta)
        if (!data.isFile) return "données absentes"
        arreteRejeu()
        val hz = m.captures.firstOrNull()?.frequenceHz ?: 0L
        val deb = m.debit.toInt()
        rejeuNom = meta.name
        rejeu = Thread({
            PrioriteBasse.abaisse()
            try {
                data.inputStream().buffered(1 shl 16).use { e ->
                    val paires = 4096
                    val b = ByteArray(paires * 4); val iq = FloatArray(paires * 2)
                    val debut = System.nanoTime(); var lu = 0L
                    while (!Thread.currentThread().isInterrupted) {
                        val k = e.readNBytes(b, 0, b.size); if (k < 4) break
                        val np = k / 4
                        for (i in 0 until np * 2) iq[i] = ((b[2 * i].toInt() and 0xFF) or (b[2 * i + 1].toInt() shl 8)).toShort() * 256f
                        traite(iq, np, hz, deb)
                        lu += np
                        // At the recording's own pace (so the decoders' clocks and the page follow).
                        val attente = lu * 1000L / deb - (System.nanoTime() - debut) / 1_000_000
                        if (attente > 0) Thread.sleep(attente)
                    }
                }
            } catch (_: InterruptedException) {
            } catch (e: Exception) { erreur = (e.message ?: "relecture").take(120) }
            rejeu = null; rejeuNom = ""
        }, "tellus-skimmer-rejeu").apply { isDaemon = true; start() }
        return null
    }

    fun arreteRejeu() { rejeu?.interrupt(); rejeu = null; rejeuNom = "" }

    // ------------------------------------------------------------------ for the clients

    /**
     * What every client reads: the state, the traces (their text and confidence, their call and status), the
     * stations, the last spots, the load. [trace]: a trace whose fine text is wanted in full.
     */
    fun json(trace: Int? = null, raison: String = ""): JSONObject {
        touche()
        val m = horloge()
        val (f0, f1) = regardeHz()
        val o = JSONObject().put("actif", actif()).put("enService", enService()).put("raison", raison).put("erreur", erreur)
            .put("centre", centreHz).put("debit", debit).put("binHz", canaliseur?.binHz ?: CanaliseurCw.BIN_HZ)
            .put("de", f0).put("a", f1).put("rejeu", rejeuNom).put("seq", seq)
            .put("charge", JSONObject().put("pct", Math.round(chargePct * 10) / 10.0).put("traces", traces.size).put("limite", min(limite, reglages.maxTraces))
                .put("plafond", traces.size >= min(limite, reglages.maxTraces) && ignores > 0).put("ignores", ignores)
                .put("perdus", perdus.get()).put("fins", traces.count { it.fin != null })
                .put("neurones", JSONObject().put("actif", neuronesActifs).put("traces", traces.count { it.neurLit }).put("pct", Math.round(chargeNeurPct * 10) / 10.0)
                    .put("pctTrace", Math.round(chargeNeurParTrace * 100) / 100.0).put("ms", Math.round(msNeurFenetre * 10) / 10.0).put("modele", modeleNeur() != null).put("materiel", materiel?.etat() ?: JSONObject()).put("max", neuronesMax())
                    .put("faisceau", reglages.faisceau).put("msFaisceau", Math.round(msFaisceauFenetre * 100) / 100.0))
                .put("qsoMs", Math.round(conversations.nanos / 1e5) / 10.0).put("tours", conversations.toursLus))
            .put("filtre", filtreActuel()?.let { JSONObject().put("bas", Math.round(it.first)).put("haut", Math.round(it.second)) } ?: JSONObject.NULL)
            .put("reglages", reglages.json())
        o.put("traces", JSONArray(traces.sortedBy { it.hz }.map { t ->
            val l = t.lecture.indicatif()
            val f = t.fin != null
            t.evalue()
            val tx = if (t.bruit) Texte(1) else t.texteAffiche()
            JSONObject().put("id", t.id).put("hz", Math.round(t.hz)).put("snr", Math.round(t.snrDb)).put("wpm", Math.round(t.fin?.wpm ?: t.rapide.wpm))
                .put("emet", t.emet).put("fin", f).put("neur", t.neurLit).put("fiab", t.fiab.id).put("bruit", t.bruit).put("hors", t.hors)
                .put("txt", tx.texte(64)).put("conf", tx.confiance(64))
                .put("call", l?.indicatif ?: "").put("statut", l?.let { validation.statut(it).name } ?: "")
                .put("cq", m - t.lecture.cqMs < 60_000).put("qrl", m - t.lecture.qrlMs < 30_000).put("rapport", m - t.lecture.rapportMs < 60_000)
                .also { j -> conversations.deTrace(t.id)?.let { (q, c) -> j.put("qso", q).put("qcall", c) } }
                .also { j -> l?.indicatif?.let { c -> synchronized(stations) { stations[c] }?.let { s -> j.put("dup", s.doublon).put("ndxcc", s.nouveauDxcc).put("pays", s.pays) } } }
        }))
        o.put("stations", JSONArray(synchronized(stations) { stations.values.toList() }.sortedByDescending { it.derniereMs }.map { s ->
            JSONObject().put("call", s.indicatif).put("hz", Math.round(s.hz)).put("snr", Math.round(s.snrDb)).put("wpm", Math.round(s.wpm))
                .put("lectures", s.lectures).put("vu", s.derniereMs).put("premiere", s.premiereMs).put("statut", s.statut.name).put("cq", s.cq).put("qrl", s.qrl).put("rapport", s.rapport)
                .put("dup", s.doublon).put("ndxcc", s.nouveauDxcc).put("pays", s.pays).put("trace", s.traceId).put("corrigeDe", s.corrigeDe).put("fiab", traces.firstOrNull { it.id == s.traceId }?.fiab?.id ?: "probable")
                .put("qsyDe", if (m - s.qsyMs < 600_000) Math.round(s.qsyDeHz) else 0)
                .put("poing", s.poing?.let { p -> JSONObject().put("wpm", Math.round(p.wpm)).put("trait", Math.round(p.traitPoint * 10) / 10.0)
                    .put("espace", Math.round(p.espacePoint * 100) / 100.0).put("lettre", Math.round(p.lettrePoint * 10) / 10.0)
                    .put("poids", Math.round(p.poids)).put("regularite", Math.round(p.regularite * 100)) } ?: JSONObject.NULL)
        }))
        o.put("qsos", conversations.resumes(m)).put("annonces", conversations.annonces())
        o.put("spots", JSONArray(synchronized(spots) { spots.toList() }.takeLast(30).reversed().map { JSONObject().put("khz", it.khz).put("call", it.indicatif)
            .put("snr", it.snrDb).put("wpm", it.wpm).put("cq", it.cq).put("t", it.tMs) }))
        trace?.let { id -> traces.firstOrNull { it.id == id } }?.let { t ->
            val tx = t.texteAffiche()
            o.put("selection", JSONObject().put("id", t.id).put("hz", Math.round(t.hz)).put("fin", t.fin != null).put("neur", t.neurLit).put("texte", tx.texte()).put("conf", tx.confiance())
                .put("brut", if (t.neurLit) t.texteNeurBrut.texte() else "")
                .put("rapide", t.texte.texte()).put("confRapide", t.texte.confiance()).put("snrCanal", t.fin?.snrDb?.let { Math.round(it * 10) / 10.0 } ?: JSONObject.NULL))
        }
        return o
    }

    /**
     * The waterfall rows since [depuis] (the last ones if older than the ring), pooled to at most [n] columns over
     * [deHz]..[aHz] (default: all that is watched): `lignes` base64, one byte a column (dB + 20) × 1.5.
     */
    fun cascade(depuis: Long, n: Int = 1024, deHz: Double? = null, aHz: Double? = null): JSONObject {
        touche()
        val c = canaliseur
        val o = JSONObject().put("seq", seq).put("lignes", JSONArray())
        if (c == null) return o
        val pas0 = cascadePas
        val col0Hz = hzDe(c, cascadeDe)
        val colHz = c.binHz * pas0
        val nTot = ((a - de + pas0 - 1) / pas0).coerceAtLeast(0)
        val j0 = deHz?.let { ((it - col0Hz) / colHz).toInt() }?.coerceIn(0, max(0, nTot - 1)) ?: 0
        val j1 = aHz?.let { ((it - col0Hz) / colHz).toInt() + 1 }?.coerceIn(j0 + 1, max(j0 + 1, nTot)) ?: nTot
        val pas = max(1, (j1 - j0 + n - 1) / n.coerceIn(16, 4096))
        val lignesJ = JSONArray()
        synchronized(lignes) {
            val debut = max(depuis, seq - LIGNES + 1).coerceAtLeast(0)
            for (s in debut until seq) {
                val l = lignes[(s % LIGNES).toInt()] ?: continue
                val k = (min(j1, l.size) - j0 + pas - 1) / pas
                if (k <= 0) continue
                val r = ByteArray(k)
                for (i in 0 until k) { var mx = 0; for (j in j0 + i * pas until min(min(j1, l.size), j0 + (i + 1) * pas)) mx = max(mx, l[j].toInt() and 0xFF); r[i] = mx.toByte() }
                lignesJ.put(Base64.getEncoder().encodeToString(r))
            }
        }
        return o.put("lignes", lignesJ).put("de", col0Hz + j0 * colHz).put("colHz", colHz * pas).put("parS", debit / (c.n / 2.0))
    }

    // ------------------------------------------------------------------ the neural stage

    /** Where the network runs (made on first use; null when its weights are not shipped). */
    val materiel: MaterielIa? by lazy { runCatching { ModeleCw.embarque() }.getOrNull()?.let { MaterielIa(it, fabriqueGpu) } }
    private fun modeleNeur(): MaterielIa? = if (reglages.neurones) materiel?.also { it.choix = reglages.materielIa } else null
    /** How many traces the network reads again at once now: the setting, bounded by what the reader in use can bear. */
    private fun neuronesMax(): Int {
        val gpu = materiel?.utiliseGpu == true
        val n = if (!gpu) min(reglages.neuronesTraces, ReglagesSkimmer.NEURONES_MAX)
            else if (reglages.neuronesTracesChoisi) reglages.neuronesTraces else GPU_DEFAUT
        return n
    }
    @Volatile private var neuronesActifs = false
    private class TacheNeur(val t: TraceCw, val d: DecodeurNeuronal, val f: DecodeurNeuronal.Fenetre, val ctx: ContexteCw?)
    private class ResultatNeur(val t: TraceCw, val d: DecodeurNeuronal, val f: DecodeurNeuronal.Fenetre, val p: FloatArray?, val ch: DecodeurNeuronal.Chemins?)
    private val tachesNeur = ArrayBlockingQueue<TacheNeur>(2 * ReglagesSkimmer.NEURONES_MAX_GPU)
    private val resultatsNeur = java.util.concurrent.ConcurrentLinkedQueue<ResultatNeur>()
    @Volatile private var filNeur: Thread? = null
    private val nanosNeur = AtomicLong()
    private val fenetresNeur = AtomicLong()
    private var debutNeur = 0L
    /** The neural stage's load: share of one core, per trace read, and the mean window's time (ms). */
    @Volatile var chargeNeurPct = 0.0; private set
    @Volatile var chargeNeurParTrace = 0.0; private set
    @Volatile var msNeurFenetre = 0.0; private set
    /** The beam's share of a window (ms). */
    @Volatile var msFaisceauFenetre = 0.0; private set
    private val nanosFaisceau = AtomicLong()

    /**
     * Each block: the network's results given out (here, on the skimmer's thread, like every decoder's), every second
     * the traces it reads chosen again, and the windows due handed to its own thread (low priority; in the tests, read
     * here). Off: nothing at all.
     */
    private fun neurones() {
        val modele = modeleNeur()
        if (modele == null) {
            if (neuronesActifs) { neuronesActifs = false; for (t in traces) { t.neurArrete(); t.neur = null; t.neurEnCours = false }; resultatsNeur.clear() }
            // No network (absent, or off): the fine decoder reads the traces that are sending, as many as the machine can bear.
            if (blocs % 47 == 0L) choisisFins()
            return
        }
        if (!neuronesActifs) { neuronesActifs = true; for (t in traces) t.neurPret(modele) }
        while (true) {
            val r = resultatsNeur.poll() ?: break
            r.t.neurEnCours = false
            if (r.p == null || r.t.neur !== r.d || !r.t.neurLit) continue
            r.d.applique(r.f, r.p, r.ch ?: r.d.chemins(r.p, null))
            r.t.neurAval = true
        }
        if (blocs % 47 == 0L) choisisNeurones()
        for (t in traces) {
            if (!t.neurLit || t.neurEnCours) continue
            val d = t.neur ?: continue
            val f = d.fenetre() ?: continue
            d.faisceau = faisceauNeur()
            if (!fil) { val p = d.lis(f); d.applique(f, p, d.chemins(p)); compteNeur(d); t.neurAval = true; continue }
            t.neurEnCours = true
            demarreFilNeur()
            // The context made here (the stations, the conversations live on this thread), read there.
            val ctx = if (d.faisceau != null) runCatching { contexteNeur(t) }.getOrNull() else null
            if (!tachesNeur.offer(TacheNeur(t, d, f, ctx))) t.neurEnCours = false
        }
        val m = horloge()
        if (debutNeur == 0L) debutNeur = m
        if (m - debutNeur >= 5000) {
            val ns = nanosNeur.getAndSet(0); val nf = fenetresNeur.getAndSet(0); val nfx = nanosFaisceau.getAndSet(0)
            chargeNeurPct = ns / 1e6 / (m - debutNeur) * 100
            val n = traces.count { it.neurLit }
            chargeNeurParTrace = if (n > 0) chargeNeurPct / n else 0.0
            if (nf > 0) { msNeurFenetre = ns / 1e6 / nf; msFaisceauFenetre = nfx / 1e6 / nf }
            debutNeur = m
        }
    }

    private fun compteNeur(d: DecodeurNeuronal) {
        val fx = if (d.faisceau != null) d.nanosDerniereFaisceau else 0L
        nanosNeur.addAndGet(d.nanosDerniere + fx); nanosFaisceau.addAndGet(fx); fenetresNeur.incrementAndGet()
    }

    private val faisceauPartage by lazy { FaisceauCtc() }
    /** The beam search when the setting wants it (one for every trace: it keeps nothing between windows). */
    private fun faisceauNeur(): FaisceauCtc? = if (reglages.faisceau) faisceauPartage else null

    /**
     * What the network may expect on [t]: the calls believed on the band in the last ten minutes (±30 kHz), the calls
     * of its conversation, this station's call; MASTER.SCP and the logbook for the calls' shape.
     */
    fun contexteNeur(t: TraceCw): ContexteCw {
        val m = horloge()
        val mots = HashSet<String>()
        synchronized(stations) {
            for (s in stations.values) if (s.statut == ValidationIndicatifs.Statut.VALIDE && m - s.derniereMs < 600_000 && kotlin.math.abs(s.hz - t.hz) < 30_000) mots += s.indicatif
        }
        runCatching { conversations.deTrace(t.id)?.let { (q, _) -> conversations.qso(q, m)?.stations?.keys?.let { mots += it } } }
        monIndicatif().trim().uppercase().takeIf { it.length >= 3 }?.let { mots += it }
        return ContexteCw(mots, validation.liste())
    }

    /**
     * The traces the network reads: the one a client follows first, then those of a QSO under way, then the weak or
     * doubtful ones still sending (low SNR, pale letters) — [ReglagesSkimmer.neuronesTraces] at most; a trace already
     * read keeps a little advantage (no flapping).
     */
    private fun choisisNeurones() {
        val m = horloge()
        val n = neuronesMax()
        val suivies = synchronized(listes) { choisies.toSet() }
        fun score(t: TraceCw): Double {
            val actif = m - t.marqueMs < 15_000
            if (t.id in suivies) return 1000.0
            if (!actif) return -1.0
            var s = 0.0
            if (conversations.deTrace(t.id) != null) s += 300
            val c = t.texte.confiance(40)
            val pale = if (c.isEmpty()) 0.0 else c.count { it < '7' }.toDouble() / c.length
            s += 100 + (20 - t.snrDb).coerceIn(0.0, 30.0) * 3 + pale * 100
            if (t.neurLit) s += 40
            return s
        }
        val garde = traces.map { it to score(it) }.filter { it.second >= 0 }.sortedByDescending { it.second }.take(n).map { it.first }.toSet()
        for (t in traces) if (t in garde) t.neurDemarre() else t.neurArrete()
    }

    /**
     * Without the network the fast decoder alone reads every trace but the two a client follows, and it is the weakest
     * reader (weak, fading or crowded signals: twice the errors of the fine one). The fine decoder is taken for the traces
     * that are sending, the weak or doubtful ones first, up to [finsAutoMax]; the others keep the fast one.
     */
    private fun choisisFins() {
        val m = horloge()
        val suivies = synchronized(listes) { choisies.toSet() }
        fun score(t: TraceCw): Double {
            if (t.id in suivies) return 1000.0
            if (m - t.marqueMs > 15_000 || t.bruit) return -1.0
            var s = 100 + (20 - t.snrDb).coerceIn(0.0, 30.0) * 3
            if (conversations.deTrace(t.id) != null) s += 300
            if (t.fin != null) s += 40
            return s
        }
        val garde = traces.map { it to score(it) }.filter { it.second >= 0 }.sortedByDescending { it.second }.take(finsAutoMax()).map { it.first }.toSet()
        for (t in traces) {
            if (t in garde) t.demarreFin()
            else if (t.id !in suivies && t.fin != null) t.arreteFin()
        }
    }

    private fun demarreFilNeur() {
        if (filNeur != null) return
        synchronized(this) {
            if (filNeur != null) return
            filNeur = Thread({
                PrioriteBasse.abaisse(15)
                while (!arret) {
                    val premier = try { tachesNeur.poll(500, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { null } ?: continue
                    // The windows due together are read together (a graphics card reads them in one go).
                    val lot = ArrayList<TacheNeur>(); lot += premier
                    if (materiel?.utiliseGpu == true) tachesNeur.drainTo(lot, ReglagesSkimmer.NEURONES_MAX_GPU - 1)
                    for ((t, groupe) in lot.groupBy { it.f.t }) {
                        val lecteur = materiel
                        val ps: List<FloatArray?> = try {
                            val t0 = System.nanoTime()
                            val r = if (lecteur != null && groupe.size > 1) lecteur.probabilitesLot(groupe.map { it.f.x }, t) else groupe.map { it.d.lis(it.f) }
                            if (lecteur != null && groupe.size > 1) { val dt = (System.nanoTime() - t0) / groupe.size; groupe.forEach { it.d.noteLecture(dt) } }
                            r
                        } catch (e: Exception) {
                            erreur = ("CW neuronale : " + (e.message ?: e.javaClass.simpleName)).take(120); groupe.map { null }
                        }
                        for ((i, j) in groupe.withIndex()) {
                            val p = ps[i]
                            val ch = p?.let { pp -> runCatching { j.d.chemins(pp, j.ctx) }.getOrNull() }
                            compteNeur(j.d)
                            resultatsNeur.add(ResultatNeur(j.t, j.d, j.f, p, ch))
                        }
                    }
                }
            }, "tellus-skimmer-neurones").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
        }
    }

    companion object {
        /** A character's source: the fast decoder, the fine one, the network. */
        /** Skirts lower than this share of a peak (15 dB) do not make it a wide signal. */
        const val LARGE_SOUS_PIC = 0.0316f
        /** A peak further than this from a trace's note (bins: a keyed note's width in the spectrum) is another signal… */
        const val LARGEUR_BINS = 1.4
        /** …unless it is this much weaker than the trace (its skirt, its clicks). */
        const val VOISIN_DB = 10.0
        /** Two traces closer than this are one note. */
        const val DOUBLON_BINS = 0.6
        const val EXPLOSION_BINS = 40
        const val EXPLOSION_PART = 0.2
        const val RAPIDE = 0
        const val FIN = 1
        const val NEUR = 2
        const val CLIENT_MS = 30_000L
        const val TEXTE_MAX = 200
        const val TEXTE_FIN_MAX = 600
        /** An over longer than this (characters) goes to the conversations in pieces. */
        const val TOUR_MAX = 360
        /** Blocks kept for a new trace to read again: 1.4 s. */
        const val PREROLL = 64
        /** A trace's last frames (10 s), read again when its fine decoder starts. */
        const val HISTO = 2500
        const val MAX_FINS = 2
        /** How many traces the fine decoder reads on its own when no network does (about 0.5 % of a core each): by the cores, 4 to 24. */
        fun finsAutoMax(coeurs: Int = Runtime.getRuntime().availableProcessors()): Int = (coeurs * 4).coerceIn(MAX_FINS, 24)
        const val LIGNES = 400
        const val COLONNES = 4096
        const val OUBLI_MS = 25_000L
        const val STATION_MS = 20 * 60_000L
        const val SPOT_MS = 10 * 60_000L
        /** A call one letter off a believed one within so many Hz is that one. */
        const val FUSION_HZ = 200.0
        /** The share of one core the skimmer allows itself before trimming its traces. */
        const val BUDGET_PCT = 30.0
        /** Traces the network reads again by default when a graphics card does it. */
        const val GPU_DEFAUT = 8
    }
}

/**
 * The calling thread at a lower priority — on Linux the thread's own
 * niceness (renice on its id: raising it needs no right), elsewhere
 * nothing more than Java's priority. So the skimmer yields to SatMe-PC's
 * sound and to the rest of TellusMe.
 */
object PrioriteBasse {
    fun abaisse(nice: Int = 10) {
        Thread.currentThread().priority = Thread.MIN_PRIORITY
        runCatching {
            val p = java.nio.file.Files.readSymbolicLink(java.nio.file.Paths.get("/proc/thread-self")).toString()
            val tid = p.substringAfterLast('/').toIntOrNull() ?: return
            ProcessBuilder("renice", "-n", nice.toString(), "-p", tid.toString()).redirectErrorStream(true).start().apply { inputStream.readBytes(); waitFor() }
        }
    }
}
