/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.phonie.AnalysePhonie
import fr.f4ioz.satcombo.phonie.BullePhonie
import fr.f4ioz.satcombo.phonie.CapteurPhonie
import fr.f4ioz.satcombo.phonie.CheminTraduction
import fr.f4ioz.satcombo.phonie.EtageParole
import fr.f4ioz.satcombo.phonie.GlossaireRadio
import fr.f4ioz.satcombo.phonie.DecoupeVoix
import fr.f4ioz.satcombo.phonie.FilePhonie
import fr.f4ioz.satcombo.phonie.FiltrePhonie
import fr.f4ioz.satcombo.phonie.EpellationRadio
import fr.f4ioz.satcombo.phonie.IndicatifsPhonie
import fr.f4ioz.satcombo.phonie.LangageOm
import fr.f4ioz.satcombo.phonie.SourcePhonie
import fr.f4ioz.satcombo.phonie.ProtocolePhonie.Message
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread

/**
 * « Phonie → texte »: the voice heard (the sound card, or the SDR dongle)
 * cut into overs, written out by the speech-to-text engine (a Python
 * helper, one process, started only while this is on), with the callsigns,
 * squares and reports found in it. Off by default: nothing listens, nothing
 * starts.
 *
 * The overs wait in a short queue: when the engine lags, the oldest goes.
 * The day's transcript is kept in `phonie/AAAA-MM-JJ.jsonl`. The engine is
 * told ham radio's words before it listens, and its text is written as hams
 * write it ([LangageOm]: spellings in letters, reports in figures, the Q
 * code), with the user's own words from `phonie/vocabulaire.txt` (written
 * the first time, comments only); the engine's own text is kept beside.
 *
 * « Texte en direct » ([direct], off by default here): while an over goes
 * on, what was said so far is written out every [PAS_PROVISOIRE_MS] as a
 * provisional text ([provisoires]), behind the closed overs in the engine's
 * queue (one waiting at most: when the engine lags, one is skipped); the
 * over closed, its final text takes its place. A provisional text is only
 * shown: no callsign read for the log, nothing kept in the day's file.
 *
 * A GENESIS voice message ended may start the engine for itself while this
 * is off ([seul]): nothing is listened to, the engine runs at the lowest
 * priority and stops [SEUL_MS] after the last such message.
 *
 * « Traduction parlée » on ([parPhrase]): the overs are cut at the end of each phrase ([DecoupeVoix.parPhrase]) rather than
 * after 800 ms of silence or 25 s, the sound is lightly cleaned before the engine, and the translation is done apart — by a
 * second helper that translates only ([traducteurProcessus]), on its own thread ([EtageParole]) — so that the engine writes
 * the next phrase while this one is translated; ham radio's words are kept out of the translator's hands ([GlossaireRadio]).
 * Until that helper is ready (or when it fails), the engine translates as before.
 */
class PhoniePc(
    private val stockage: Stockage,
    val install: InstallPhoniePc,
    private val dossierJournal: File,
    private val horloge: () -> Long = System::currentTimeMillis,
    /** The engine for the settings now (a child process; a fake in the tests). */
    private val fabrique: (PhoniePc) -> MoteurPhonie = { p -> p.moteurProcessus() },
    /** The translating helper for « Traduction parlée » (null: none, the engine translates). */
    private val fabriqueTraducteur: (PhoniePc) -> MoteurPhonie? = { p -> p.traducteurProcessus() },
    /** The longest over (s) before it is cut at its quietest moment: SatMe-PC's 25 s; shorter where the text should come sooner. */
    private val maxPassageS: Double = 25.0,
    /** « Texte en direct » until the user chooses: off for SatMe-PC. */
    private val directDefaut: Boolean = false,
) {
    // ------------------------------------------------------------------ settings

    var actif: Boolean
        get() = stockage.getBoolean("pc_phonie", false)
        set(v) { stockage.edit().putBoolean("pc_phonie", v).apply(); if (v) demarre() else if (!datv) arrete() }
    var python: String
        get() = stockage.getString("pc_phonie_python", "") ?: ""
        set(v) { stockage.edit().putString("pc_phonie_python", v.trim()).apply(); redemarre() }
    var modele: String
        get() = (stockage.getString("pc_phonie_modele", "turbo") ?: "turbo").takeIf { it in InstallPhoniePc.TAILLES } ?: "turbo"
        set(v) { if (v in InstallPhoniePc.TAILLES && v != modele) { stockage.edit().putString("pc_phonie_modele", v).apply(); redemarre() } }
    /** "auto", "cuda", "cpu". */
    var calcul: String
        get() = (stockage.getString("pc_phonie_calcul", "auto") ?: "auto").takeIf { it in CALCULS } ?: "auto"
        set(v) { if (v in CALCULS && v != calcul) { stockage.edit().putString("pc_phonie_calcul", v).apply(); repliCpu = false; redemarre() } }
    /** The language said ("" = found by the engine). */
    var langue: String
        get() = stockage.getString("pc_phonie_langue", "") ?: ""
        set(v) { stockage.edit().putString("pc_phonie_langue", v.trim().lowercase().take(3)).apply() }
    /**
     * « Rapide »: with the language left to the engine, the language of the last over (sure of it, heard less than [LANGUE_RECENTE_MS]
     * ago) is given as a guess, so the engine skips its detection pass (about 0.3 s of 0.7 s on the card); it redoes the detection by itself
     * when it is not sure of what it wrote, and one over in [LANGUE_REVERIFIE] is detected anyway. Off by default.
     */
    var rapide: Boolean
        get() = stockage.getBoolean("pc_phonie_rapide", false)
        set(v) { stockage.edit().putBoolean("pc_phonie_rapide", v).apply() }
    @Volatile private var langueVue = ""
    @Volatile private var langueVueMs = 0L
    @Volatile private var depuisDetection = 0
    /** The language guessed for the over in the engine now ("" when it detects). */
    @Volatile private var langueEssayee = ""
    /** The language to guess for the next over ("" = detect): the last one, if sure and recent. */
    internal fun langueSupposee(): String {
        // Cut by phrase (« Traduction parlée »), a short phrase alone often fools the detection: the guess is used then too.
        if (!(rapide || decoupeParPhrase) || langue.isNotBlank() || langueVue.isBlank() || horloge() - langueVueMs > LANGUE_RECENTE_MS) return ""
        if (++depuisDetection >= LANGUE_REVERIFIE) { depuisDetection = 0; return "" }
        return "~$langueVue"
    }
    /** [langueSupposee] for a provisional over: the same guess, the count of overs since a detection left alone. */
    private fun langueProvisoire(): String =
        if (!(rapide || decoupeParPhrase) || langue.isNotBlank() || langueVue.isBlank() || horloge() - langueVueMs > LANGUE_RECENTE_MS) "" else "~$langueVue"
    var traduire: Boolean
        get() = stockage.getBoolean("pc_phonie_traduire", false)
        set(v) { stockage.edit().putBoolean("pc_phonie_traduire", v).apply() }
    /** The language translated into (offline, Argos Translate's pairs); "whisper": Whisper's own English (large-v3). */
    var cible: String
        get() = (stockage.getString("pc_phonie_cible", "fr") ?: "fr").takeIf { it in InstallPhoniePc.CIBLES || it == WHISPER } ?: "fr"
        set(v) { if (v in InstallPhoniePc.CIBLES || v == WHISPER) stockage.edit().putString("pc_phonie_cible", v).apply() }
    /** The languages whose pairs the installer fetches. */
    var languesTraduction: List<String>
        get() = (stockage.getString("pc_phonie_trad_langues", null) ?: LANGUES_DEFAUT).split(",").filter { it in InstallPhoniePc.LANGUES }
        set(v) { stockage.edit().putString("pc_phonie_trad_langues", v.filter { it in InstallPhoniePc.LANGUES }.distinct().joinToString(",")).apply() }
    /** The DATV subtitles in the translation only (« sous-titres en français »), the words heard set aside. */
    var stTraduction: Boolean
        get() = stockage.getBoolean("pc_phonie_st_traduction", false)
        set(v) { stockage.edit().putBoolean("pc_phonie_st_traduction", v).apply() }
    /** Why the last translation asked is missing ("" when it came). */
    @Volatile var traductionErreur = ""
        private set
    /** « Texte en direct (provisoire) »: the over written out while it goes on, its final text when it ends. */
    var direct: Boolean
        get() = stockage.getBoolean("pc_phonie_direct", directDefaut)
        set(v) { stockage.edit().putBoolean("pc_phonie_direct", v).apply(); if (!v) oublieProvisoires() }
    /** "auto" (the dongle while it plays, else the card), "carte", "sdr". */
    var source: String
        get() = (stockage.getString("pc_phonie_source", "auto") ?: "auto").takeIf { it in SOURCES } ?: "auto"
        set(v) { if (v in SOURCES) { stockage.edit().putString("pc_phonie_source", v).apply(); carte.reinitialise(); sdr.reinitialise() } }

    // ------------------------------------------------------------------ what the station says

    /** The log's callsigns (their base), read again each minute. */
    @Volatile var connus: () -> Set<String> = { emptySet() }
    /** The station's callsign: suggested to the engine, spelt. */
    @Volatile var moi: () -> String = { "" }
    /** The station's grid square (its spelling goes in the engine's prompt). */
    @Volatile var locator: () -> String = { "" }
    /** « Reconnaître indicatifs et locators épelés » ([EpellationRadio]): on by default. */
    @Volatile var epelRadio = true
    /** The sky frequency and the satellite for a source ("carte", "sdr"), when known. */
    @Volatile var contexte: (String) -> Pair<Long?, String> = { null to "" }
    /** Each over kept, with its sound (« Traduction parlée »). */
    @Volatile var ecouteParole: ((ParolePc.Entendu) -> Unit)? = null
    /** « Traduction parlée » is on: the overs cut by phrase, the translation apart (see above). */
    @Volatile var parPhrase: () -> Boolean = { false }

    // ------------------------------------------------------------------ the sound in

    /** The cutter now: by phrase while « Traduction parlée » is on (not the DATV's: its subtitles want whole lines). */
    private fun decoupe(): DecoupeVoix = if (decoupeParPhrase) DecoupeVoix.parPhrase(minOf(12.0, maxPassageS)) else DecoupeVoix(maxS = maxPassageS)
    @Volatile private var decoupeParPhrase = false
    private val carte = CapteurPhonie { decoupe() }
    private val sdr = CapteurPhonie { decoupe() }
    private val capteurDatv = CapteurPhonie { DecoupeVoix(maxS = maxPassageS) }

    /** « Traduction parlée » turned on or off: the cutters made again for it (the piece open is lost, as on a change of source). */
    private fun suisDecoupe() {
        val p = runCatching(parPhrase).getOrDefault(false)
        if (p == decoupeParPhrase) return
        decoupeParPhrase = p
        carte.reinitialise(); sdr.reinitialise()
    }
    @Volatile private var sdrVuMs = 0L

    /**
     * The DATV subtitles on: the received picture's sound alone feeds, and
     * the engine runs even when « Phonie → texte » is off. The source chosen
     * is untouched, so it comes back when they stop.
     */
    @Volatile var datv = false
        private set

    /**
     * The engine runs for GENESIS voice messages alone ([transcritMessage] with `seulPermis`), « Phonie → texte »
     * off: no sound listened to, the lowest priority, stopped [SEUL_MS] after the last.
     */
    @Volatile var seul = false
        private set
    @Volatile private var seulMs = 0L
    /** The engine running was started for [seul] alone (at the lowest priority). */
    @Volatile private var moteurBas = false

    /** Engine running: chosen, for the DATV subtitles, or for GENESIS messages alone. */
    val enService: Boolean get() = actif || datv || seul

    @Synchronized fun prendsDatv(on: Boolean) {
        if (on == datv) return
        datv = on
        capteurDatv.reinitialise(); carte.reinitialise(); sdr.reinitialise(); sourceActive = ""
        if (on) demarre() else if (!actif && !seul) arrete()
    }

    /** The DATV reception's sound, while its subtitles are on. */
    fun ecouteDatv(pcm: ShortArray, n: Int, rate: Int) {
        if (!SourcePhonie.admise("datv", source, datv, false)) return
        if (sourceActive != "datv") { sourceActive = "datv"; capteurDatv.reinitialise() }
        capteurDatv.pousse(pcm, n, rate, horloge()).forEach { ajoute(it, "datv") }
        proposeProvisoire(capteurDatv, "datv")
    }
    /** The source feeding now ("carte", "sdr", "datv", "" before any sound). */
    @Volatile var sourceActive = ""
        private set

    /** The sound card's blocks (the dongle's too when it is the card's source). */
    fun ecouteCarte(pcm: ShortArray, n: Int, rate: Int) {
        if (!actif || !SourcePhonie.admise("carte", source, datv, horloge() - sdrVuMs < 1500L)) return
        suisDecoupe()
        if (sourceActive != "carte") { sourceActive = "carte"; carte.reinitialise() }
        carte.pousse(pcm, n, rate, horloge()).forEach { ajoute(it, "carte") }
        proposeProvisoire(carte, "carte")
    }

    /** The dongle's demodulated sound; [squelch]: its gate when one is set. */
    fun ecouteSdr(pcm: ShortArray, n: Int, rate: Int, squelch: Boolean?) {
        if (!actif || !SourcePhonie.admise("sdr", source, datv, true)) return
        sdrVuMs = horloge()
        suisDecoupe()
        if (sourceActive != "sdr") { sourceActive = "sdr"; sdr.reinitialise() }
        sdr.pousse(pcm, n, rate, horloge(), squelch).forEach { ajoute(it, "sdr") }
        proposeProvisoire(sdr, "sdr")
    }

    /**
     * A GENESIS voice message (HADES-SA's Codec2, made into sound) to write out: queued as an over heard, kept with
     * the day's under the source « genesis » at the message's start ([debutMs]); written again, it takes the place
     * of what was written of it. Asked from the journal, only while « Phonie → texte » is on: nothing starts for it.
     * With [seulPermis] (a message ended, written down by itself), « Phonie → texte » off: the engine starts for it
     * alone ([seul]), when installed. Null when queued, else why not.
     */
    fun transcritMessage(pcm: ShortArray, rate: Int, debutMs: Long, satellite: String, seulPermis: Boolean = false): String? {
        if (!actif && !seulPermis) return "« Phonie → texte » est coupé : le cocher (onglets SDR, QO-100 ou Carnet), puis Transcrire."
        if (!actif && install.python(python) == null) return "le moteur de « Phonie → texte » n'est pas installé (Réglages › Phonie → texte)"
        if (pcm.isEmpty() || rate <= 0) return "message vide"
        val r = fr.f4ioz.satcombo.phonie.Reechantillonneur(rate)
        // A little silence after: the resampler gives its last samples out.
        val x = r.pousse(pcm) + r.pousse(FloatArray(rate / 5))
        synchronized(this) {
            file.ajoute(Attente(CapteurPhonie.Piece(DecoupeVoix.Segment(0L, x, 0.0, 1.0), debutMs),
                fr.f4ioz.satcombo.telemesure.VoixGenesis.SOURCE_PHONIE, null, satellite))
            if (!actif) { seul = true; seulMs = horloge(); demarre() }
        }
        return null
    }

    /** True while a voice is being heard. */
    val enVoix: Boolean get() = when (sourceActive) { "carte" -> carte.enVoix; "sdr" -> sdr.enVoix; "datv" -> capteurDatv.enVoix; else -> false }

    /** An over for the engine; [provisoire]: the part said so far of one still open (« Texte en direct »). */
    private class Attente(val piece: CapteurPhonie.Piece, val source: String, val freqHz: Long?, val satellite: String, val provisoire: Boolean = false) {
        val cle: String get() = cle(source, piece.debutMs)
    }

    private val file = FilePhonie<Attente>(MAX_FILE)
    val perdus: Long get() = file.perdus
    val enFile: Int get() = file.taille()

    private fun ajoute(p: CapteurPhonie.Piece, source: String) {
        val (f, sat) = runCatching { contexte(source) }.getOrDefault(null to "")
        file.ajoute(Attente(p, source, f, sat))
        // Its provisional text waiting is worth nothing now: the final one comes first.
        synchronized(provisoires) { if (provAttente?.cle == cle(source, p.debutMs)) provAttente = null }
    }

    // ------------------------------------------------------------------ « Texte en direct »

    /** The one provisional over waiting (a newer one takes its place: the older is skipped). */
    private var provAttente: Attente? = null
    /** Per source: the open over last asked for (its start, epoch ms) and when. */
    private val provDemande = HashMap<String, LongArray>()
    /** The provisional texts shown, by over ([cle]); guarded by [provisoires] itself. Not counted in [version] (the bubbles kept). */
    private val provisoires = LinkedHashMap<String, BullePhonie>()
    /** The overs whose final text came (a late provisional one is not shown again). */
    private val finies = ArrayDeque<String>()
    private var idProvisoire = 0L

    /**
     * After each block heard: the over still open given to the engine as a provisional one, first when it is [PREMIER_PROVISOIRE_S]
     * long, then every [PAS_PROVISOIRE_MS] — never while closed overs wait for the engine.
     */
    private fun proposeProvisoire(c: CapteurPhonie, source: String) {
        if (!direct || etat != "prêt" || !c.enVoix || file.taille() > 0) return
        val maintenant = horloge()
        val debut = c.debutEnCoursMs() ?: return
        synchronized(provisoires) {
            val d = provDemande[source]
            if (d != null && d[0] == debut && maintenant - d[1] < PAS_PROVISOIRE_MS) return
        }
        val p = c.enCours() ?: return
        if (p.segment.dureeS < PREMIER_PROVISOIRE_S) return
        val (f, sat) = runCatching { contexte(source) }.getOrDefault(null to "")
        synchronized(provisoires) {
            provDemande[source] = longArrayOf(p.debutMs, maintenant)
            provAttente = Attente(p, source, f, sat, provisoire = true)
        }
    }

    private fun prendProvisoire(): Attente? = synchronized(provisoires) {
        val a = provAttente ?: return null
        provAttente = null
        a.takeIf { it.cle !in finies }
    }

    /** The provisional texts of the overs neither open nor waiting nor being written any more (one dropped as noise) let go. */
    private fun nettoieProvisoires() {
        val vivantes = HashSet<String>()
        listOf("carte" to carte, "sdr" to sdr, "datv" to capteurDatv).forEach { (s, c) -> c.debutEnCoursMs()?.let { vivantes += cle(s, it) } }
        (listOfNotNull(enCours) + file.tous()).forEach { vivantes += it.cle }
        synchronized(provisoires) { provisoires.keys.retainAll(vivantes) }
    }

    private fun oublieProvisoires() = synchronized(provisoires) { provAttente = null; provDemande.clear(); provisoires.clear() }

    /** The provisional texts now, oldest first (cleared of the overs gone). */
    fun provisoires(): List<BullePhonie> {
        nettoieProvisoires()
        return synchronized(provisoires) { provisoires.values.toList() }
    }

    /** A provisional over written out: shown in its bubble (the same one each time), its words as hams write them; nothing else. */
    private fun recoitProvisoire(a: Attente, r: Message.Reponse) {
        val gardes = FiltrePhonie.garde(r.morceaux).filterNot { LangageOm.recopieDuPrompt(it.texte, promptEnvoye) }
        if (gardes.isEmpty()) return
        val brut = gardes.joinToString(" ") { it.texte.trim() }.trim()
        val ctx = if (epelRadio) EpellationRadio.Contexte(runCatching(moi).getOrDefault(""), connusCache) else null
        val texte = runCatching { LangageOm.corrige(brut, r.langue, vocabulaire(), ctx) }.getOrDefault(brut)
        synchronized(provisoires) {
            if (a.cle in finies) return
            val id = provisoires[a.cle]?.id ?: -(++idProvisoire)
            provisoires[a.cle] = BullePhonie(id, a.piece.debutMs, a.piece.segment.dureeS, a.source, a.freqHz, a.satellite, r.langue, r.proba,
                texte, "", BullePhonie.confiance(gardes), r.calculS, emptyList())
        }
        notePremier(a)
    }

    /** An over's final text came (or none will): its provisional one goes, a late one is not shown again. */
    private fun finit(a: Attente) = synchronized(provisoires) {
        provisoires.remove(a.cle)
        finies.addLast(a.cle)
        while (finies.size > 30) finies.removeFirst()
    }

    // How long from an over's start until its first text is shown: the last [MESURES_APPARITION].
    private val premiers = ArrayDeque<String>()
    private val apparitions = ArrayDeque<Double>()

    private fun notePremier(a: Attente) {
        if (a.source != "carte" && a.source != "sdr" && a.source != "datv") return
        synchronized(apparitions) {
            if (a.cle in premiers) return
            premiers.addLast(a.cle); while (premiers.size > 40) premiers.removeFirst()
            apparitions.addLast((horloge() - a.piece.debutMs) / 1000.0); while (apparitions.size > MESURES_APPARITION) apparitions.removeFirst()
        }
    }

    /** The mean time (s) from an over's start (its 300 ms before the voice included) to its first text shown; 0 before any. */
    fun apparitionMoyenneS(): Double = synchronized(apparitions) { if (apparitions.isEmpty()) 0.0 else apparitions.average() }

    /** The last over's final text per source and where it ended (epoch ms): told to the engine when the over goes on. */
    private val precedent = HashMap<String, Pair<Long, String>>()

    /** The prompt for [a]: ham radio's words; an over cut at its longest goes on from what its first part said. */
    private fun promptPour(a: Attente, base: String): String {
        if (!a.piece.segment.suite) return base
        val (fin, t) = synchronized(precedent) { precedent[a.source] } ?: return base
        if (Math.abs(fin - a.piece.debutMs) > 2_000L || t.isBlank()) return base
        val suite = t.takeLast(240)
        return (base.take((LangageOm.MAX_PROMPT - suite.length - 1).coerceAtLeast(0)) + " " + suite).trim()
    }

    /** How late the transcript is (s): the oldest over waiting, or the one being written. */
    fun retardS(): Double {
        val maintenant = horloge()
        val plusVieux = (listOfNotNull(enCours?.takeUnless { it.provisoire }) + file.tous()).minOfOrNull { it.piece.debutMs + (it.piece.segment.dureeS * 1000).toLong() }
        return if (plusVieux == null) 0.0 else ((maintenant - plusVieux) / 1000.0).coerceAtLeast(0.0)
    }

    // ------------------------------------------------------------------ the engine

    /** "coupé", "démarrage", "prêt", "erreur". */
    @Volatile var etat = "coupé"
        private set
    @Volatile var erreur = ""
        private set
    @Volatile var info = ""
        private set
    @Volatile private var moteur: MoteurPhonie? = null
    @Volatile private var travail: Thread? = null
    @Volatile private var enCours: Attente? = null
    @Volatile private var generation = 0
    /** CUDA crashed the engine twice while loading: the processor for this session. */
    @Volatile private var repliCpu = false
    private var echecs = 0
    @Volatile var calculMoyenS = 0.0
        private set

    fun moteurProcessus(): MoteurPhonie {
        val py = install.python(python) ?: throw IllegalStateException("moteur non installé : Réglages › Phonie → texte › Installer le moteur")
        val c = install.commande(py, modele, if (repliCpu) "cpu" else calcul)
        return MoteurProcessus(if (moteurBas) prioriteBasse(c) else c, install.environnement())
    }

    /** The translating helper (« --traduction-seule »), at the lowest priority; null when the engine is not installed. */
    fun traducteurProcessus(): MoteurPhonie? {
        val py = install.python(python) ?: return null
        return MoteurProcessus(prioriteBasse(install.commandeTraduction(py)), install.environnement(), delaiChargementMs = 60_000L)
    }

    /**
     * The engine for the journal's film subtitles: a copy of its own at the lowest priority (the station's sound keeps its
     * share), offline like the other, stopped by whoever asked for it; the settings as « Phonie → texte »'s (model, compute).
     */
    fun moteurSousTitres(sensibilite: Double = 0.5): MoteurPhonie {
        val py = install.python(python) ?: throw IllegalStateException("moteur non installé : Réglages › Phonie → texte › Installer le moteur")
        return MoteurProcessus(prioriteBasse(install.commande(py, modele, if (repliCpu) "cpu" else calcul)), install.environnement(), horodateMots = true, sensibilite = sensibilite)
    }

    /** What the subtitles tell that engine: the language said, the translation's ([cible], « whisper » or blank: none here), the prompt, the user's words. */
    fun reglagesSousTitres(traduire: Boolean, epel: Boolean = epelRadio): SousTitresPc.Reglages {
        val v = vocabulaire(); val ind = runCatching(moi).getOrDefault("")
        val ctx = if (epel) EpellationRadio.Contexte(ind, runCatching(connus).getOrDefault(emptySet())) else null
        val loc = runCatching(locator).getOrDefault("")
        return SousTitresPc.Reglages(langue, if (traduire) cible.takeIf { it != WHISPER } ?: "fr" else "", LangageOm.prompt(langue, ind, v, epel, loc), LangageOm.motsCles(ind, v)) { t, l -> LangageOm.corrige(t, l, v, ctx) }
    }

    /** Starts the worker (when on, at SatMe-PC's start too). */
    @Synchronized fun demarre() {
        if (!enService || travail?.isAlive == true) return
        val g = ++generation
        etat = "démarrage"; erreur = ""
        travail = thread(isDaemon = true, name = "satme-phonie") { boucle(g) }
    }

    @Synchronized fun arrete() {
        generation++
        travail = null
        runCatching { moteur?.arrete() }
        moteur = null
        arreteTraduction()
        seul = false
        file.vide(); enCours = null
        oublieProvisoires()
        carte.reinitialise(); sdr.reinitialise(); capteurDatv.reinitialise(); sourceActive = ""
        etat = "coupé"; erreur = ""; info = ""; echecs = 0
    }

    /** A setting that the engine reads at start changed: started again (when on). */
    fun redemarre() { if (!enService) return; arrete(); demarre() }

    private fun boucle(g: Int) {
        while (g == generation) {
            val m: MoteurPhonie = moteur ?: (try {
                etat = "démarrage"
                moteurBas = !actif && !datv
                val nouveau = fabrique(this)
                val p = nouveau.demarre()
                if (g != generation) { nouveau.arrete(); return }
                moteur = nouveau
                echecs = 0
                etat = "prêt"; erreur = ""
                info = "${p.modele} · " + (if (p.calcul == "cuda") "carte graphique (${p.type})" else "processeur (${p.type})") +
                    " · chargé en ${"%.1f".format(Locale.FRANCE, p.chargeS)} s" + (if (p.repli.isNotBlank() && p.calcul == "cpu") " · CUDA indisponible : ${p.repli.take(160)}" else "")
                nouveau
            } catch (e: Exception) {
                echecs++
                if (calcul == "auto" && !repliCpu && echecs >= 2 && (e.message ?: "").contains("arrêté")) repliCpu = true
                // For GENESIS messages alone: not tried again and again.
                if (seul && !actif && !datv && echecs >= 3) { arrete(); return }
                attend(g, e.message ?: e.toString())
                null
            }) ?: continue
            // Started low for GENESIS messages alone, then « Phonie → texte » or the subtitles came: again at its usual priority.
            if (moteurBas && (actif || datv)) { runCatching { m.arrete() }; moteur = null; continue }
            // The closed overs first; a provisional one only when none waits.
            val a = file.prend(0) ?: prendProvisoire() ?: file.prend(if (direct) 150 else 500)
            if (a == null) { finSeul(g); continue }
            if (g != generation) return
            enCours = a
            try {
                val pcm = DecoupeVoix.normalise(a.piece.segment.pcm)
                val v = vocabulaire()
                val ind = runCatching(moi).getOrDefault("")
                // A provisional over guesses the language as the final one would, without counting towards the next detection.
                val supposee = if (a.provisoire) langueProvisoire() else langueSupposee()
                if (!a.provisoire) langueEssayee = supposee.removePrefix("~")
                // « Traduction parlée »: the light cleaning; the translation by the other helper when it is ready.
                val phrase = decoupeParPhrase && (a.source == "carte" || a.source == "sdr")
                if (phrase != optionsLegeres) { m.options(OptionsStt(leger = phrase)); optionsLegeres = phrase }
                val apart = traduire && !a.provisoire && phrase && cible != WHISPER && traducteurPret()
                val tr = traduire && !a.provisoire && !apart
                val r = m.transcrit(++numero, pcm, supposee.ifEmpty { langue }, tr, if (tr && cible != WHISPER) cible else "",
                    // What the over's first part said is not checked against: a station repeating its call is no prompt said back.
                    promptPour(a, LangageOm.prompt(langue, ind, v, epelRadio, runCatching(locator).getOrDefault("")).also { promptEnvoye = it }), LangageOm.motsCles(ind, v))
                if (g != generation) return
                if (a.provisoire) { if (r is Message.Reponse) recoitProvisoire(a, r) }
                else when (r) {
                    is Message.Reponse -> if (apart) recoitApart(a, r, pcm) else recoit(a, r, pcm)
                    is Message.Erreur -> erreur = "dernier passage non transcrit : " + r.texte.take(200)
                    else -> {}
                }
                if (!a.provisoire) finit(a)
            } catch (e: Exception) {
                runCatching { m.arrete() }
                moteur = null
                echecs++
                attend(g, e.message ?: e.toString())
            } finally { enCours = null; if (seul) seulMs = horloge() }
        }
    }

    /** Running for GENESIS messages alone, none left for [SEUL_MS]: stopped. */
    @Synchronized private fun finSeul(g: Int) {
        if (g != generation || !seul || actif || datv || file.taille() > 0 || horloge() - seulMs < SEUL_MS) return
        arrete()
    }

    private var numero = 0L
    @Volatile private var optionsLegeres = false
    /** The last prompt given to the engine: said back on silence, it was not heard. */
    @Volatile private var promptEnvoye = ""

    // ------------------------------------------------------------------ the personal vocabulary

    /** The user's words and corrections (see [LangageOm.MODELE]); written the first time, comments only. */
    val fichierVocabulaire: File get() = File(dossierJournal, "vocabulaire.txt")
    @Volatile private var vocabulaireLu = LangageOm.Vocabulaire.VIDE
    @Volatile private var vocabulaireMs = -1L

    /** The personal vocabulary, read again when the file changed. */
    fun vocabulaire(): LangageOm.Vocabulaire {
        val f = fichierVocabulaire
        if (!f.isFile) runCatching { f.parentFile.mkdirs(); f.writeText(LangageOm.MODELE, Charsets.UTF_8) }
        val ms = f.lastModified()
        if (ms != vocabulaireMs) {
            vocabulaireLu = runCatching { LangageOm.litVocabulaire(f.readText(Charsets.UTF_8)) }.getOrDefault(LangageOm.Vocabulaire.VIDE)
            vocabulaireMs = ms
        }
        return vocabulaireLu
    }

    /** The engine failed: said, then tried again after 2, 4, 8… s (a minute at most). */
    private fun attend(g: Int, raison: String) {
        val s = minOf(60, 1 shl echecs.coerceAtMost(6))
        etat = "erreur"
        erreur = "$raison — nouvel essai dans $s s"
        val fin = horloge() + s * 1000L
        while (g == generation && horloge() < fin) Thread.sleep(200)
    }

    // ------------------------------------------------------------------ what was said

    private val bulles = ArrayDeque<BullePhonie>()
    @Volatile var version = 0L
        private set
    @Volatile private var idBulle = 0L
    @Volatile private var connusCache: Set<String> = emptySet()
    @Volatile private var connusMs = 0L
    private var charge = false

    /** The last over written out, or null. */
    fun derniere(): BullePhonie? = synchronized(bulles) { bulles.lastOrNull() }

    // ------------------------------------------------------------------ the translation apart (« Traduction parlée »)

    @Volatile private var traducteur: MoteurPhonie? = null
    @Volatile private var traducteurEtat = ""      // "", "démarrage", "prêt", "échec"
    @Volatile private var traducteurEchecMs = 0L
    private var numeroTraduction = 1_000_000_000L

    /** An over written out, waiting for its translation: everything [recoit] needs. */
    private class ATraduire(val a: Attente, val r: Message.Reponse, val pcm: FloatArray, val prompt: String)

    private val etageTraduction = EtageParole<ATraduire, Unit>("traduction", 4, { t -> traduisPuisRecois(t) },
        perime = { t -> horloge() - (t.a.piece.debutMs + (t.a.piece.segment.dureeS * 1000).toLong()) > ParolePc.PERIME_MS })

    /** The translating helper is ready; started (in the background) when it is not, again a minute after a failure. */
    private fun traducteurPret(): Boolean {
        if (traducteurEtat == "prêt" && traducteur != null) return true
        if (traducteurEtat == "démarrage" || (traducteurEtat == "échec" && horloge() - traducteurEchecMs < 60_000L)) return false
        traducteurEtat = "démarrage"
        thread(isDaemon = true, name = "satme-phonie-traducteur") {
            val t = runCatching { fabriqueTraducteur(this) }.getOrNull()
            val ok = t != null && runCatching { t.demarre() }.isSuccess
            if (ok) { traducteur = t; traducteurEtat = "prêt" } else { runCatching { t?.arrete() }; traducteurEtat = "échec"; traducteurEchecMs = horloge() }
        }
        return false
    }

    private fun arreteTraduction() {
        etageTraduction.vide()
        runCatching { traducteur?.arrete() }
        traducteur = null; traducteurEtat = ""
    }

    /** An over written out without its translation: handed to the translation stage (the engine goes on with the next). */
    private fun recoitApart(a: Attente, r: Message.Reponse, pcm: FloatArray) {
        etageTraduction.pousse(ATraduire(a, r, pcm, promptEnvoye))
    }

    /**
     * The translation stage: each segment kept, in ham radio's writing, its ham words marked ([GlossaireRadio.protege]),
     * translated by the helper into [cible] (nothing when the language heard is already that one), its words put back;
     * then the over goes on as any other ([recoit]).
     */
    private fun traduisPuisRecois(t: ATraduire): Unit? {
        val r = t.r
        val gardes = FiltrePhonie.garde(r.morceaux).filterNot { LangageOm.recopieDuPrompt(it.texte, t.prompt) }
        val c = cible
        if (gardes.isEmpty() || r.langue.isBlank() || CheminTraduction.memeLangue(r.langue, c)) { recoit(t.a, r, t.pcm, t.prompt); return Unit }
        val v = vocabulaire()
        val ctx = if (epelRadio) EpellationRadio.Contexte(runCatching(moi).getOrDefault(""), connusCache) else null
        val proteges = gardes.map { m -> GlossaireRadio.protege(runCatching { LangageOm.corrige(m.texte, r.langue, v, ctx) }.getOrDefault(m.texte), r.langue) }
        val debut = System.nanoTime()
        val tr = traducteur
        val traduits = if (tr == null) null else try { tr.traduit(++numeroTraduction, proteges.map { it.texte }, r.langue, c) } catch (e: Exception) { null }
        if (tr != null && traduits == null && !(tr as? MoteurProcessus).let { it == null || it.vivant() }) {
            // The helper died: the engine translates again until it is back.
            runCatching { tr.arrete() }; traducteur = null; traducteurEtat = "échec"; traducteurEchecMs = horloge()
        }
        val s = (System.nanoTime() - debut) / 1e9
        val avec = if (traduits == null) {
            traductionErreur = "traduction ${r.langue} → $c non installée (Réglages › Phonie → texte › Installer la traduction)"
            r
        } else {
            traductionErreur = ""
            val parMorceau = gardes.zip(proteges.zip(traduits)).associate { (m, pt) -> m to GlossaireRadio.restaure(pt.second, pt.first.jetons) }
            r.copy(morceaux = r.morceaux.map { m -> parMorceau[m]?.let { m.copy(traduction = it) } ?: m },
                traduction = parMorceau.values.joinToString(" ").trim(), langueCible = c, traductionErreur = "", traductionS = s)
        }
        recoit(t.a, avec, t.pcm, t.prompt)
        return Unit
    }

    private fun recoit(a: Attente, r: Message.Reponse, pcm: FloatArray, promptDonne: String? = null) {
        val prompt = promptDonne ?: promptEnvoye
        val gardes = FiltrePhonie.garde(r.morceaux).filterNot { LangageOm.recopieDuPrompt(it.texte, prompt) }
        calculMoyenS = if (calculMoyenS == 0.0) r.calculS else calculMoyenS * 0.8 + r.calculS * 0.2
        if (gardes.isNotEmpty()) {
            val essai = langueEssayee
            if (essai.isNotEmpty()) { if (r.langue != essai) langueVue = "" else langueVueMs = horloge() }
            else if (r.proba >= 0.9 && r.langue.isNotBlank()) { langueVue = r.langue; langueVueMs = horloge() }
            else if (r.proba < 0.6) langueVue = ""
        }
        if (traduire) traductionErreur = r.traductionErreur
        if (gardes.isEmpty()) return
        val brut = gardes.joinToString(" ") { it.texte.trim() }.trim()
        synchronized(precedent) { precedent[a.source] = (a.piece.debutMs + (a.piece.segment.dureeS * 1000).toLong()) to brut }
        // Ham radio's writing: spellings in letters, reports in figures, the Q code.
        val v = vocabulaire()
        if (horloge() - connusMs > 60_000L) { connusCache = runCatching(connus).getOrDefault(emptySet()); connusMs = horloge() }
        val ctx = if (epelRadio) EpellationRadio.Contexte(runCatching(moi).getOrDefault(""), connusCache) else null
        val texte = runCatching { LangageOm.corrige(brut, r.langue, v, ctx) }.getOrDefault(brut)
        // Translated segment by segment: the kept ones only; else the whole over's (Whisper's).
        val traduit = if (r.morceaux.any { it.traduction.isNotBlank() }) gardes.joinToString(" ") { it.traduction.trim() }.trim() else r.traduction.trim()
        val traduction = runCatching { LangageOm.corrige(traduit, r.langueCible.ifBlank { "en" }, v) }.getOrDefault(traduit)
        val maintenant = horloge()
        val vus = synchronized(bulles) {
            bulles.filter { maintenant - it.t < 30 * 60_000L }.flatMap { b -> b.elements.filter { it.genre == AnalysePhonie.Genre.INDICATIF }.map { AnalysePhonie.base(it.valeur) } }.toSet()
        }
        val b = BullePhonie(0, a.piece.debutMs, a.piece.segment.dureeS, a.source, a.freqHz, a.satellite, r.langue, r.proba,
            texte, traduction, BullePhonie.confiance(gardes), r.calculS, AnalysePhonie.analyse(texte, r.langue, connusCache, vus),
            if (traduction.isNotEmpty()) r.langueCible else "", if (brut != texte) brut else "")
        val c = synchronized(bulles) {
            chargeJour()
            // A GENESIS message written down again (packets came to it since): this text takes the place of the last.
            if (a.source == fr.f4ioz.satcombo.telemesure.VoixGenesis.SOURCE_PHONIE) remplace(a.source, b.t)
            val c = b.copy(id = ++idBulle)
            bulles.addLast(c)
            while (bulles.size > MAX_BULLES) bulles.removeFirst()
            version++
            runCatching { fichierJour(c.t).also { it.parentFile.mkdirs() }.appendText(c.json().toString() + "\n", Charsets.UTF_8) }
            c
        }
        notePremier(a)
        ecouteParole?.let { f -> runCatching { f(ParolePc.Entendu(c, pcm, gardes, r.traduction, runCatching { qui(c) }.getOrNull().orEmpty())) } }
    }

    /** The overs of [source] at [t] taken out, of the window and of the day's file. */
    private fun remplace(source: String, t: Long) {
        if (bulles.removeAll { it.source == source && it.t == t }) version++
        val f = fichierJour(t)
        if (!f.isFile) return
        runCatching {
            val l = f.readLines(Charsets.UTF_8)
            val k = l.filterNot { li -> runCatching { JSONObject(li).let { it.optString("src") == source && it.optLong("t") == t } }.getOrDefault(false) }
            if (k.size != l.size) f.writeText(k.joinToString("") { it + "\n" }, Charsets.UTF_8)
        }
    }

    /** Today's overs (from the file) at the first look, so a restart shows them. */
    private fun chargeJour() {
        if (charge) return
        charge = true
        val f = fichierJour(horloge())
        if (!f.isFile) return
        val l = runCatching { f.readLines(Charsets.UTF_8).takeLast(MAX_BULLES).mapNotNull { runCatching { BullePhonie.depuis(JSONObject(it)) }.getOrNull() } }.getOrDefault(emptyList())
        l.forEach { bulles.addLast(it.copy(id = ++idBulle)) }
        if (l.isNotEmpty()) version++
    }

    /** The overs after [depuis] (an id), oldest first. */
    fun bulles(depuis: Long = 0L): List<BullePhonie> = synchronized(bulles) { chargeJour(); bulles.filter { it.id > depuis } }

    fun dernierId(): Long = synchronized(bulles) { chargeJour(); idBulle }

    // ------------------------------------------------------------------ how sure the callsigns are

    private var lecturesVersion = -1L
    private val lecturesLues = HashMap<Long, List<IndicatifsPhonie.Lecture>>()

    /**
     * An over's elements as they are shown: each callsign judged ([IndicatifsPhonie.juge]) — against the overs within
     * [VOISINS_MS] heard on the same satellite and frequency, the logbook and the station's own callsign (which is what it
     * is: sure) — with what was said for it. Worked out once an over, again when another one comes (it may confirm this one).
     */
    fun lectures(b: BullePhonie): List<IndicatifsPhonie.Lecture> {
        if (b.elements.none { it.genre == AnalysePhonie.Genre.INDICATIF }) return b.elements.map { IndicatifsPhonie.Lecture(it, null, null) }
        val tous = synchronized(bulles) {
            if (lecturesVersion != version) { lecturesLues.clear(); lecturesVersion = version }
            lecturesLues[b.id]?.let { return it }
            bulles.toList()
        }
        val autour = tous.filter { o -> o.id != b.id && Math.abs(o.t - b.t) <= VOISINS_MS && o.satellite == b.satellite &&
            (b.freqHz == null || o.freqHz == null || Math.abs(o.freqHz!! - b.freqHz!!) <= TOLERANCE_HZ) }
            .flatMap { o -> o.elements.filter { it.genre == AnalysePhonie.Genre.INDICATIF }.map { AnalysePhonie.base(it.valeur) } }
        val mien = AnalysePhonie.base(runCatching(moi).getOrDefault("").trim().uppercase())
        val su = IndicatifsPhonie.Savoir(if (mien.length >= 3) setOf(mien) else emptySet(), connusCache)
        val l = runCatching { IndicatifsPhonie.lectures(b.elements, b.texte, b.brut, b.langue, autour, su) }
            .getOrElse { b.elements.map { IndicatifsPhonie.Lecture(it, null, null) } }
        synchronized(bulles) { if (lecturesVersion == version && b.id > 0) lecturesLues[b.id] = l }
        return l
    }

    /**
     * The station heard speaking in an over: the callsign after « de », « this is », « ici »… when there is one, else the last
     * said (« F5SIM QA1ABC »: QA1ABC calls F5SIM) — never the station's own.
     */
    fun qui(b: BullePhonie): String? {
        val mien = AnalysePhonie.base(runCatching(moi).getOrDefault("").trim().uppercase())
        val l = b.elements.filter { it.genre == AnalysePhonie.Genre.INDICATIF && AnalysePhonie.base(it.valeur) != mien }
        if (l.isEmpty()) return null
        return (l.lastOrNull { e -> PRESENTE.containsMatchIn(b.texte.substring(0, e.debut.coerceIn(0, b.texte.length)).takeLast(14)) } ?: l.last()).valeur
    }

    /**
     * « Sous-titres de la phonie » ([PhonieSitePc]): the latest overs heard on the air (the sound card, the dongle — not the DATV's
     * sound, which has its own subtitles, nor a digital voice message), each as the analysis left it. Null while « Phonie → texte »
     * is switched off: then nothing is read and nothing goes.
     */
    fun sousTitres(): List<PhonieSitePc.Replique>? {
        if (!actif) return null
        return bulles().filter { it.source == "carte" || it.source == "sdr" }.takeLast(6).map { b ->
            val lus = lectures(b)
            PhonieSitePc.Replique(b.id, b.t, (b.dureeS * 1000).toLong(), b.satellite, b.langue, b.confiance, b.texte,
                lus.map { l -> PhonieSitePc.Marque(l.element.genre.name, l.element.valeur, l.element.debut, l.element.fin, l.jugement?.certitude?.cle.orEmpty(), l.dit, l.jugement?.propose) },
                // Who spoke: only a callsign that is not doubtful.
                qui(b)?.takeIf { q -> lus.none { it.element.valeur == q && it.jugement?.certitude == IndicatifsPhonie.Certitude.INCERTAIN } })
        }
    }

    /** Clears the window (the day's file stays). */
    fun efface() { synchronized(bulles) { chargeJour(); bulles.clear(); version++ }; oublieProvisoires() }

    fun fichierJour(t: Long): File = File(dossierJournal, jour(t) + ".jsonl")

    /** The days kept, newest first. */
    fun jours(): List<String> = (dossierJournal.listFiles { f -> f.name.matches(Regex("\\d{4}-\\d{2}-\\d{2}\\.jsonl")) } ?: emptyArray())
        .map { it.name.removeSuffix(".jsonl") }.sortedDescending()

    /** A day as text: one line per over (UTC time, frequency, language, text, translation, what was found). */
    fun texteJour(jour: String): String? {
        val f = File(dossierJournal, File(jour).name + ".jsonl").takeIf { it.isFile } ?: return null
        val heure = SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return f.readLines(Charsets.UTF_8).mapNotNull { runCatching { BullePhonie.depuis(JSONObject(it)) }.getOrNull() }.joinToString("") { b ->
            val trouves = b.elements.joinToString(" ") { it.valeur }
            heure.format(Date(b.t)) + " UTC" + (b.freqHz?.let { " · %.4f MHz".format(Locale.US, it / 1e6) } ?: "") +
                (if (b.satellite.isNotBlank()) " · ${b.satellite}" else "") + " · ${b.langue}" + "\n" + b.texte + "\n" +
                (if (b.brut.isNotBlank() && b.brut != b.texte) "  (entendu) ${b.brut}\n" else "") +
                (if (b.traduction.isNotBlank()) "  (${b.langueCible.ifBlank { "en" }}) ${b.traduction}\n" else "") + (if (trouves.isNotBlank()) "  → $trouves\n" else "") + "\n"
        }
    }

    // ------------------------------------------------------------------ the page

    fun json(depuis: Long): JSONObject = JSONObject().put("present", true).put("on", actif).put("seul", seul).put("etat", if (enService) etat else "coupé")
        .put("erreur", if (enService) erreur else "").put("datv", datv).put("info", info).put("modele", modele).put("langue", langue).put("rapide", rapide).put("traduire", traduire)
        .put("cible", cible).put("stTraduction", stTraduction).put("traductionErreur", if (traduire) traductionErreur else "")
        .put("parPhrase", decoupeParPhrase).put("traducteur", traducteurEtat)
        .put("paires", JSONArray(install.pairesInstallees()))
        .put("source", source).put("sourceActive", sourceActive).put("voix", enService && enVoix).put("file", enFile).put("perdus", perdus)
        .put("retard", Math.round(retardS() * 10) / 10.0).put("calcul", Math.round(calculMoyenS * 100) / 100.0)
        // From an over's start to its first text shown (provisional or final), the mean of the last ones.
        .put("apparition", Math.round(apparitionMoyenneS() * 10) / 10.0).put("direct", direct)
        .put("installe", install.python(python) != null).put("version", version).put("dernier", dernierId())
        .put("premier", bulles().firstOrNull()?.id ?: (dernierId() + 1))
        .put("bulles", JSONArray(bulles(depuis).takeLast(80).map { b ->
            // Each callsign with how sure it is (`c`), another reading proposed (`p`), what was said for it (`dit`).
            b.json().put("elements", JSONArray(lectures(b).map { l ->
                val e = l.element
                l.json().also { j -> if (e.genre == AnalysePhonie.Genre.INDICATIF) fr.f4ioz.satcombo.domain.Dxcc.entite(e.valeur)?.let { d -> j.put("pays", d.nom).put("drapeau", d.drapeau) } }
            }))
        }))
        // « Texte en direct »: the overs still being said, their text so far (no callsign read, nothing kept), each in its own bubble.
        .put("provisoires", JSONArray(provisoires().map { it.json().put("provisoire", true) }))

    /** The settings card: the interpreter, the check, the installation. */
    fun jsonMoteur(): JSONObject {
        val i = install.installation
        return JSONObject().put("python", python).put("pythonUtilise", install.python(python) ?: "").put("venv", install.venv.absolutePath)
            .put("venvExiste", install.pythonVenv().isFile).put("gpu", install.gpu ?: JSONObject.NULL).put("modele", modele).put("calcul", calcul).put("rapide", rapide)
            .put("verification", install.verification ?: JSONObject.NULL).put("verificationEnCours", install.verificationEnCours)
            .put("modeles", JSONArray(InstallPhoniePc.TAILLES.map { (k, v) -> JSONObject().put("nom", k).put("taille", v) }))
            .put("installation", JSONObject().put("enCours", i.enCours).put("etape", i.etape).put("lignes", JSONArray(i.lignes.takeLast(30)))
                .put("erreur", i.erreur).put("fini", i.fini).put("mo", i.mo))
            .put("traduction", jsonTraduction())
    }

    /** The translation's part of the settings card: the languages, their pairs and sizes, what is there. */
    private fun jsonTraduction(): JSONObject {
        val t = install.installationTraduction
        val presentes = install.pairesInstallees()
        val choisies = languesTraduction
        val c = if (cible == WHISPER) "fr" else cible
        val voulues = InstallPhoniePc.pairesPour(choisies, c)
        val manquent = voulues.filter { it !in presentes }
        return JSONObject().put("cible", cible).put("choisies", JSONArray(choisies)).put("paires", JSONArray(presentes))
            .put("manquent", JSONArray(manquent)).put("mo", manquent.sumOf { InstallPhoniePc.TAILLES_PAIRES[it] ?: 80 })
            .put("sentencepiece", install.verification?.optJSONObject("traduction")?.optString("sentencepiece") ?: JSONObject.NULL)
            .put("langues", JSONArray(InstallPhoniePc.LANGUES.map { (k, v) ->
                val p = InstallPhoniePc.pairesPour(listOf(k), c)
                // The pivot (English → the language written) is shared: counted on English's line only.
                JSONObject().put("code", k).put("nom", v).put("mo", p.filter { k == "en" || it != "en_$c" }.sumOf { InstallPhoniePc.TAILLES_PAIRES[it] ?: 80 })
                    .put("installee", p.all { it in presentes }).put("paires", JSONArray(p))
                    // Translated directly, through English, or not at all (the same language) with the pairs there now.
                    .put("chemin", CheminTraduction.genre(k, c, presentes))
            }))
            .put("cibles", JSONArray(InstallPhoniePc.CIBLES.map { (k, v) -> JSONObject().put("code", k).put("nom", v) }))
            .put("installation", JSONObject().put("enCours", t.enCours).put("etape", t.etape).put("lignes", JSONArray(t.lignes.takeLast(30)))
                .put("erreur", t.erreur).put("fini", t.fini).put("mo", t.mo))
    }

    /** The page's settings and actions (POST /api/phonie…). */
    fun action(chemin: String, q: Map<String, String>): JSONObject {
        when (chemin) {
            "/api/phonie" -> {
                q["langue"]?.let { langue = it }
                q["traduire"]?.let { traduire = it == "1"; traductionErreur = "" }
                q["rapide"]?.let { rapide = it == "1" }
                q["direct"]?.let { direct = it == "1" }
                q["cible"]?.let { cible = it; traductionErreur = "" }
                q["stTraduction"]?.let { stTraduction = it == "1" }
                q["source"]?.let { source = it }
                if (q["efface"] == "1") efface()
                q["on"]?.let { v ->
                    if (v == "1" && install.python(python) == null) return JSONObject().put("ok", false)
                        .put("erreur", "Le moteur n'est pas installé : Réglages › Phonie → texte › Installer le moteur.")
                    actif = v == "1"
                }
            }
            "/api/phonie/moteur" -> {
                q["python"]?.let { python = it }
                q["modele"]?.let { modele = it }
                q["calcul"]?.let { calcul = it }
                if (q["verifie"] == "1") { if (install.gpu == null) thread(isDaemon = true) { install.detecteGpu() }; install.verifie(install.python(python)) }
                if (q["installe"] == "1") install.installe(modele) { redemarre() }
                q["cible"]?.let { cible = it; traductionErreur = "" }
                q["tradLangues"]?.let { languesTraduction = it.split(",").map { l -> l.trim() } }
                // New pairs are read by the engine at each over: nothing to restart.
                if (q["installeTraduction"] == "1") install.installeTraduction(install.python(python),
                    InstallPhoniePc.pairesPour(languesTraduction, if (cible == WHISPER) "fr" else cible)) {
                    traductionErreur = ""; install.verifie(install.python(python))
                }
                q["retirePaire"]?.let { install.retirePaire(it) }
            }
            else -> return JSONObject().put("ok", false).put("erreur", "inconnu : $chemin")
        }
        return JSONObject().put("ok", true)
    }

    companion object {
        const val MAX_FILE = 6
        /** « Texte en direct »: the first provisional text of an over this long (s), then one every [PAS_PROVISOIRE_MS]. */
        const val PREMIER_PROVISOIRE_S = 1.5
        const val PAS_PROVISOIRE_MS = 2_000L
        /** The overs the mean time to the first text is taken over. */
        const val MESURES_APPARITION = 20
        /** The key of an over: its source and its start. */
        private fun cle(source: String, debutMs: Long) = "$source:$debutMs"
        const val LANGUE_RECENTE_MS = 90_000L
        const val LANGUE_REVERIFIE = 5
        /** The overs that count as « around » one, to judge its callsigns: this long before and after, this far in frequency. */
        const val VOISINS_MS = 3 * 60_000L
        const val TOLERANCE_HZ = 2_000L
        private val PRESENTE = Regex("""(?i)\b(de|this is|here is|ici|from|von|hier ist)\s*[,:]?\s*$""")
        /** The engine started for GENESIS messages alone stops this long after the last (a pass's next one reuses it). */
        const val SEUL_MS = 120_000L

        /** [c] at the lowest priority (CPU and disk), where the system allows it: the station's sound keeps its share. */
        fun prioriteBasse(c: List<String>): List<String> {
            if (OutilsPc.windows) return c
            return listOfNotNull(OutilsPc.trouve("nice")?.let { listOf(it, "-n", "19") }, OutilsPc.trouve("ionice")?.let { listOf(it, "-c3") }).flatten() + c
        }
        const val MAX_BULLES = 300
        val CALCULS = setOf("auto", "cuda", "cpu")
        val SOURCES = setOf("auto", "carte", "sdr")
        /** The translation by Whisper itself (English only, large-v3), as before. */
        const val WHISPER = "whisper"
        /** The languages heard most on QO-100. */
        const val LANGUES_DEFAUT = "pl,de,en,es,it,nl,pt,ru,uk,cs"
        private fun jour(t: Long) = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(t))
    }
}
