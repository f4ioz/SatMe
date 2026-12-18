/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cw.DecodeurCw
import fr.f4ioz.satcombo.cw.RelectureCw
import fr.f4ioz.satcombo.cw.emission.RegleCw
import fr.f4ioz.satcombo.domain.MacrosCw
import fr.f4ioz.satcombo.plateforme.Stockage
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * **CW on the air from the CW tab**, behind every guard of the emission decisions (plan « émission FT4, APRS et CW »):
 *
 * - **No arming by hand** ([ArmementSession]): ready as soon as the settings hold a valid callsign (no word to type, no automatic
 *   disarming after a pause); the callsign used is always the settings' current one.
 * - **One gesture, one message**: a click or a key of this PC's own page ([ServeurPc.estUnGesteLocal]); nothing repeats, nothing
 *   answers, no CQ in a loop, no spot; a message that is under way refuses another one.
 * - **Bounded**: the speed ([RegleCw.WPM_MIN]..[RegleCw.WPM_MAX]), the text (200 characters, what can be keyed), the duration
 *   computed from the text ([RegleCw.dureeMs]) against the maximum set, the band of the rig, the other transmitters' rules.
 * - **STOP** from anywhere, always accepted: the rig's CW message cut, the PTT released, the message forgotten.
 * - **The way**: the rig's own keyer by CI-V 17 over USB ([ClePoste]), never RTS/DTR; or the **simulation** ([CleSimulee], the
 *   default): no byte goes to any rig, the keying is only counted and drawn.
 *
 * The side tone is the page's own (a software oscillator following [json]'s plan): nothing to do with the rig's.
 *
 * **The rig's break-in** ([PosteCw]): the IC-9700's keyer only sounds its side tone unless BK-IN is on (semi or full), and
 * takes a CW message only in CW. So the break-in and the uplink's mode are read while the panel is open and before each
 * message — unless the panel's own reading is young and says « CW, break-in on » ([lectureFraiche]): then the message goes
 * at once; a message for a rig that is not in CW is refused in so many words; a break-in found off is switched on for that one
 * message ([breakInCw], semi by default), said in the log, and put back as it was once the message is over and the panel
 * closed, or on STOP (unless [breakInLaisse]). Always inside a message the operator asked for by a gesture — never by itself. When the rig refuses the
 * setting or does not confirm it, the message is refused: nothing is « sent » that would not go on the air.
 */
class CwEmissionPc(
    private val stockage: Stockage,
    private val armement: ArmementSession,
    private val fabriqueCle: (simulation: Boolean) -> Cle,
    /** The callsign, the locator of the station (the fields of the memories). */
    private val locator: () -> String = { "" },
    /** The TX frequency of the rig (Hz) when known. */
    private val frequenceTx: () -> Long? = { null },
    private val horloge: () -> Long = System::currentTimeMillis,
    /** The rig's break-in and uplink mode (null: nothing of the kind to read, as in the tests of the other guards). */
    private val poste: PosteCw? = null,
) {
    /** The way the keying goes: the simulation, or the rig's own keyer. */
    interface Cle {
        val nom: String
        val simulee: Boolean
        /** Why the rig cannot be keyed now (the simulation: never), or null. */
        fun refus(): String?
        /** One piece (30 characters at most) at [wpm]; true when taken. */
        suspend fun envoie(texte: String, wpm: Int): Boolean
        /** Cuts everything, always tried. */
        suspend fun arrete()
    }

    /** Nothing is sent anywhere: the pieces are only kept (for the tests and the page). */
    class CleSimulee : Cle {
        override val nom = "simulation (aucun octet vers un poste)"
        override val simulee = true
        val envoyes = java.util.concurrent.CopyOnWriteArrayList<String>()
        @Volatile var arrets = 0; private set
        override fun refus(): String? = null
        override suspend fun envoie(texte: String, wpm: Int): Boolean { envoyes += texte; return true }
        override suspend fun arrete() { arrets++ }
    }

    /** The IC-9700's own keyer by CI-V 17, USB only ([StationPc.refusCwPoste]). */
    class ClePoste(private val station: StationPc, private val autre: () -> String?) : Cle {
        override val nom = "poste IC-9700 (manipulateur du poste, CI-V 17, USB)"
        override val simulee = false
        override fun refus(): String? = station.refusCwPoste() ?: autre()
        // The rig spells a prosign with a caret (^AR), not with angle brackets.
        override suspend fun envoie(texte: String, wpm: Int) = station.cwPosteEnvoie(texte.replace(Regex("<([A-Z]{2})>"), "^$1"), wpm)
        override suspend fun arrete() = station.cwPosteArrete()
    }

    /** What the rig says for CW: the mode of the leg that transmits (« CW », « USB »…), its break-in (0 off, 1 semi, 2 full); null: not read. */
    data class Lecture(val mode: String?, val breakIn: Int?, val satellite: Boolean = false)

    /** The rig's CW settings: the break-in and the uplink's mode. Settings only: nothing here keys. */
    interface PosteCw {
        /** Why this rig's break-in is neither read nor set (« non piloté pour ce poste »…), null when it is. */
        fun refus(): String?
        suspend fun lis(): Lecture?
        /** Sets the break-in and reads it back: (taken by the rig, what it says after). */
        suspend fun regleBreakIn(n: Int): Pair<Boolean, Int?>
        /** The operator's gesture: the uplink in CW, held ([on]) or given back; null when done, else why not. */
        suspend fun monteeCw(on: Boolean): String?
        fun monteeCwTenue(): Boolean
        /** The rig is keyed now (anyone's PTT): no reading that selects a band meanwhile. */
        fun emet(): Boolean = false
        /** The rig's CW text goes out ([on]) or is over: the Doppler writes held, then given back. Nothing by default. */
        fun tientDoppler(on: Boolean) {}
        /** How many times the CAT loop armed the rig (satellite mode, bands, modes): a reading made before the last one says nothing of it. */
        fun armements(): Long = 0L
    }

    /** The station's rig ([StationPc.cwPosteLis] and the like). */
    class PosteStation(private val station: StationPc) : PosteCw {
        override fun refus(): String? = station.refusBreakIn()
        override suspend fun lis(): Lecture? = station.cwPosteLis()?.let {
            Lecture(it.mode?.let { m -> fr.f4ioz.satcombo.cat.CatDecode.civModeName(m) }, it.breakIn, it.satellite) }
        override suspend fun regleBreakIn(n: Int) = station.cwPosteBreakIn(n)
        override suspend fun monteeCw(on: Boolean) = station.cwPosteMonteeCw(on)
        override fun monteeCwTenue() = station.monteeCwTenue()
        override fun emet() = runCatching { station.posteEmet() }.getOrDefault(false)
        override fun tientDoppler(on: Boolean) = station.tientDopplerPourTexteCw(on, RegleCw.DUREE_BORNE_S * 1000L + 20_000L)
        override fun armements() = station.stationCat.armements
    }

    /** What is being sent. */
    private class Message(val id: Long, val texte: String, val wpm: Int, val debutMs: Long, var finMs: Long, val morceaux: List<String>,
                          val departs: LongArray, val cle: Cle) {
        var envoyes = 0
        /**
         * The first piece was taken by the rig ([envoie] waits for it): until then [tic] leaves the message alone — it would
         * key that piece a second time (the rig then sends the text twice) or end a short message before it went out.
         */
        @Volatile var premierPris = false
        /** When the rig took the first piece (ms, [horloge]); null until it did. The page's own side tone starts from here, not from [debutMs]. */
        @Volatile var prisMs: Long? = null
        /**
         * Piece [i] was taken by the rig only at [prisMs] (it waited for its turn between two Doppler rounds): the pieces
         * after it and the end move by as much, so the next one never reaches the rig while this one is still keyed.
         */
        fun decale(i: Int, prisMs: Long) {
            val retard = prisMs - departs[i]
            if (retard <= 0) return
            for (k in i + 1 until departs.size) departs[k] += retard
            finMs += retard
        }
    }

    // ------------------------------------------------------------ settings (this PC's, never armed by them)

    /** Simulation: on by default; off only by an explicit choice, and then only a rig that can be keyed by CI-V 17 over USB. */
    var simulation: Boolean
        get() = stockage.getBoolean("pc_cw_tx_simulation", true)
        set(v) { stockage.edit().putBoolean("pc_cw_tx_simulation", v).apply(); if (v != cleCourante.simulee) arreteTout("voie changée") }
    var wpm: Int
        get() = RegleCw.wpm(stockage.getInt("pc_cw_tx_wpm", RegleCw.WPM_DEFAUT))
        set(v) {
            val avant = wpm
            stockage.edit().putInt("pc_cw_tx_wpm", RegleCw.wpm(v)).apply()
            if (wpm != avant) apresReglageManip?.invoke()
        }
    /**
     * The rig's own keyer enabled here (default: yes, as before). Off: the speed is never written to the rig, whose own setting
     * rules; [wpm] then only sizes the duration and the side tone.
     */
    var manipPoste: Boolean
        get() = stockage.getBoolean("pc_cw_manip_poste", true)
        set(v) {
            val avant = manipPoste
            stockage.edit().putBoolean("pc_cw_manip_poste", v).apply()
            if (v != avant) apresReglageManip?.invoke()
        }
    /** Called when the operator changes the speed or the keyer's box (never otherwise): the speed is brought to the rig then. */
    @Volatile var apresReglageManip: (() -> Unit)? = null
    /** The longest message, seconds. */
    var dureeMaxS: Int
        get() = stockage.getInt("pc_cw_tx_duree_max", RegleCw.DUREE_DEFAUT_S).coerceIn(5, RegleCw.DUREE_BORNE_S)
        set(v) { stockage.edit().putInt("pc_cw_tx_duree_max", v.coerceIn(5, RegleCw.DUREE_BORNE_S)).apply() }
    /** The sidetone's pitch (Hz), the page's. */
    var tonHz: Int
        get() = stockage.getInt("pc_cw_tx_ton", 700).coerceIn(300, 1000)
        set(v) { stockage.edit().putInt("pc_cw_tx_ton", v.coerceIn(300, 1000)).apply() }
    var sidetone: Boolean
        get() = stockage.getBoolean("pc_cw_tx_sidetone", true)
        set(v) { stockage.edit().putBoolean("pc_cw_tx_sidetone", v).apply() }
    @Volatile var lui: String = ""
    @Volatile var rst: String = "599"
    /** The fields `{NOM}` and `{QTH}`: this PC's, typed once. */
    var nom: String
        get() = stockage.getString("pc_cw_tx_nom", "") ?: ""
        set(v) { stockage.edit().putString("pc_cw_tx_nom", MacrosCw.nettoie(v).replace("{", "").take(16)).apply() }
    var qth: String
        get() = stockage.getString("pc_cw_tx_qth", "") ?: ""
        set(v) { stockage.edit().putString("pc_cw_tx_qth", MacrosCw.nettoie(v).replace("{", "").take(20)).apply() }
    /** `{NR}`: the number of the next contact; it moves on after a message that used it was sent. */
    var nr: Int
        get() = stockage.getInt("pc_cw_tx_nr", 1).coerceIn(1, 9999)
        set(v) { stockage.edit().putInt("pc_cw_tx_nr", v.coerceIn(1, 9999)).apply() }

    /** CW keyed as a tone (the rig's sound, the Pluto): the edges' raised cosine (ms, 2 to 10) and the weight (30 to 70, 50 = 1:1). */
    var rampeSonMs: Double
        get() = rampeSon(stockage)
        set(v) { stockage.edit().putFloat(CLE_RAMPE, fr.f4ioz.satcombo.cw.emission.FormeCw.rampe(v).toFloat()).apply() }
    var poidsSon: Int
        get() = poidsSon(stockage)
        set(v) { stockage.edit().putInt(CLE_POIDS, fr.f4ioz.satcombo.cw.emission.FormeCw.poids(v)).apply() }

    /**
     * The paddles from the page (the tone ways only: the rig's keyer takes text, not edges): iambic « A » or « B », or « pioche »
     * (one straight key); swapped or not; the break-in's hold after the last mark (ms). This PC's, read by every tone keyer.
     */
    var palettes: String
        get() = palettes(stockage)
        set(v) { stockage.edit().putString(CLE_PALETTES, if (v in MODES_PALETTES) v else "B").apply() }
    var palettesInverse: Boolean
        get() = stockage.getBoolean(CLE_INVERSE, false)
        set(v) { stockage.edit().putBoolean(CLE_INVERSE, v).apply() }
    var maintienMs: Int
        get() = maintien(stockage)
        set(v) { stockage.edit().putInt(CLE_MAINTIEN, v.coerceIn(MAINTIEN_MIN_MS, fr.f4ioz.satcombo.cw.emission.Manipulateur.MAINTIEN_MAX_MS)).apply() }

    /** « Break-in pour la CW »: what a break-in found off is set to for the time of a message — 1 semi (default), 2 full, 0 « ne pas toucher ». */
    var breakInCw: Int
        get() = stockage.getInt("pc_cw_tx_bkin", 1).coerceIn(0, 2)
        set(v) { stockage.edit().putInt("pc_cw_tx_bkin", v.coerceIn(0, 2)).apply() }
    /** « Le laisser activé »: the break-in switched on for a message is not put back afterwards. */
    var breakInLaisse: Boolean
        get() = stockage.getBoolean("pc_cw_tx_bkin_laisse", false)
        set(v) { stockage.edit().putBoolean("pc_cw_tx_bkin_laisse", v).apply(); if (v) synchronized(verrouPoste) { aRemettre = null } }

    // ------------------------------------------------------------ the memories (F1..F8)

    val memoires: List<MacrosCw.Memoire>
        get() = runCatching {
            val a = JSONArray(stockage.getString("pc_cw_tx_macros", null) ?: return@runCatching PAR_DEFAUT)
            (0 until NOMBRE).map { i ->
                val o = a.optJSONObject(i) ?: return@map PAR_DEFAUT[i]
                MacrosCw.Memoire(o.optString("nom").trim().take(16).ifBlank { "F" + (i + 1) }, MacrosCw.nettoie(o.optString("texte")))
            }
        }.getOrDefault(PAR_DEFAUT)

    fun changeMemoire(n: Int, nom: String, texte: String) {
        if (n !in 0 until NOMBRE) return
        val l = memoires.toMutableList()
        l[n] = MacrosCw.Memoire(nom.trim().take(16).ifBlank { "F" + (n + 1) }, MacrosCw.nettoie(texte))
        stockage.edit().putString("pc_cw_tx_macros", JSONArray(l.map { it.json() }).toString()).apply()
    }

    // ------------------------------------------------------------ state

    @Volatile private var cleCourante: Cle = fabriqueCle(simulation)
    @Volatile private var message: Message? = null
    @Volatile private var sequence = 0L
    /** The messages sent (« my station » view): when, text, speed, simulated or not. The newest last. */
    private val historique = java.util.concurrent.CopyOnWriteArrayList<JSONObject>()
    @Volatile var dernierRefus = ""; private set
    /** The last message that closed a contact (TU, 73, SK) with the other station's callsign: the page offers to note it, never notes it. */
    @Volatile var finQso: JSONObject? = null; private set
    @Volatile var dernierEvenement = ""; private set

    // ------------------------------------------------------------ the rig's break-in and uplink mode

    /** The break-in this class switched on for a message: what it was ([valeur]) and when to put it back ([quandMs], null while the message runs). */
    private class Remise(val valeur: Int, @Volatile var quandMs: Long?)
    private val verrouPoste = Any()
    @Volatile private var aRemettre: Remise? = null
    @Volatile private var lecture: Lecture? = null
    @Volatile private var lectureMs = Long.MIN_VALUE / 2
    @Volatile private var panneauVuMs = Long.MIN_VALUE / 2
    /** When the mode was last read off the rig ([relis] only: a break-in write does not make the mode younger), on which TX frequency, after how many armings. */
    @Volatile private var modeLuMs = Long.MIN_VALUE / 2
    @Volatile private var lectureHz: Long? = null
    @Volatile private var lectureArmements = -1L

    /** The rig is read again so often while the panel is shown: slowly in satellite mode (each reading selects SUB), more often else. */
    private fun periodeLecture(): Long = if (lecture?.satellite != false) PERIODE_LECTURE_MS else PERIODE_LECTURE_LIBRE_MS

    /**
     * The last reading, when it says « CW, break-in on » and is young enough to send on without asking the rig again: read less
     * than [periodeLecture] + [MARGE_FRAICHEUR_MS] ago, on the same band, the CAT loop having armed nothing since. Anything else
     * (older, another band, not CW, break-in off or unread) is null: the rig is read again before the message.
     */
    private fun lectureFraiche(p: PosteCw): Lecture? {
        val l = lecture ?: return null
        if (horloge() - modeLuMs > periodeLecture() + MARGE_FRAICHEUR_MS) return null
        if (l.mode != "CW" && l.mode != "CW-R") return null
        if (l.breakIn != 1 && l.breakIn != 2) return null
        if (!memeBande(lectureHz, frequenceTx())) return null
        if (runCatching { p.armements() }.getOrNull() != lectureArmements) return null
        return l
    }

    /** The CW panel is on a screen (its own poll says so): the rig is read again every [PERIODE_LECTURE_MS] while it is. */
    fun vuPanneau() { panneauVuMs = horloge() }

    /** Reads the rig now (null and nothing kept when this rig is not read). */
    private fun relis(): Lecture? {
        val p = poste ?: return null
        if (p.refus() != null) { lecture = null; return null }
        val hz = frequenceTx(); val n = runCatching { p.armements() }.getOrDefault(-1L)
        val l = runCatching { runBlocking { p.lis() } }.getOrNull()
        lecture = l; lectureMs = horloge(); modeLuMs = lectureMs; lectureHz = hz; lectureArmements = n
        return l
    }

    /** The break-in's value written and read back: null when the rig says [n] afterwards, else what went wrong. */
    private fun ecrisBreakIn(p: PosteCw, n: Int): String? {
        val (ok, relu) = runCatching { runBlocking { p.regleBreakIn(n) } }.getOrDefault(false to null)
        lecture = Lecture(lecture?.mode, relu, lecture?.satellite ?: false); lectureMs = horloge()
        return when {
            !ok -> "le poste a refusé le réglage"
            relu == null -> "le poste ne dit plus son break-in après le réglage"
            relu != n -> "la relecture ne confirme pas le réglage (" + texteBreakIn(relu) + " sur le poste)"
            else -> null
        }
    }

    /**
     * Before a message by the rig's keyer: the leg that transmits must be in CW (else a refusal that says it), and the break-in
     * on — a break-in found off is switched on as [breakInCw] says and remembered to be put back. Null when the message may go.
     */
    private fun preparePoste(): String? {
        val p = poste ?: return null
        if (p.refus() != null) return null
        // Young, CW, break-in on, nothing to put back now (none, or the panel shown, which holds it back): not even waiting
        // behind the panel's own reading under way — the break-in cannot be put back meanwhile.
        // (aRemettre first: [remetBreakIn] makes the reading old before it forgets what to put back.)
        val r = aRemettre
        if ((r == null || horloge() - panneauVuMs < PANNEAU_MS) && lectureFraiche(p) != null) { r?.quandMs = null; return null }
        synchronized(verrouPoste) {
            // Read a moment ago by the panel's own reading and fit to send: not asked again (the message goes at once).
            val l = lectureFraiche(p) ?: relis()
            val mode = l?.mode
            if (mode != null && mode != "CW" && mode != "CW-R")
                return "le poste est en $mode : la CW par le manipulateur du poste demande le mode CW sur la voie d'émission"
            val bk = l?.breakIn
            if (bk == 1 || bk == 2) { aRemettre?.quandMs = null; return null }
            val voulu = breakInCw
            if (voulu == 0) {
                if (bk == 0) return "break-in coupé sur le poste : l'activer (BK-IN), ou choisir « Break-in pour la CW : semi »"
                armement.journalise("CW", "break-in non lisible sur le poste : pas vérifié (« ne pas toucher »)")
                return null
            }
            // Never written blind: a break-in the rig does not say could not be confirmed, nor put back as it was.
            if (bk == null) return "break-in non lisible sur le poste : l'activer (BK-IN) à la main et choisir « Break-in pour la CW : ne pas toucher », ou vérifier la liaison"
            ecrisBreakIn(p, voulu)?.let { pourquoi ->
                // Nothing half done: a break-in that was off is asked off again before the refusal.
                if (lecture?.breakIn != 0) runCatching { runBlocking { p.regleBreakIn(0) } }
                return "break-in coupé sur le poste : l'activer (BK-IN) — $pourquoi"
            }
            armement.journalise("CW", "break-in mis en " + NOMS_BREAK_IN[voulu])
            if (aRemettre == null) aRemettre = Remise(0, null)
            aRemettre?.quandMs = null
            return null
        }
    }

    /** The break-in put back as it was before the message (now, or [dansMs] later: the rig finishes its last element first). */
    private fun remetBreakIn(dansMs: Long) {
        synchronized(verrouPoste) {
            val r = aRemettre ?: return
            if (breakInLaisse) { aRemettre = null; return }
            if (dansMs > 0) { r.quandMs = horloge() + dansMs; return }
            // The break-in is about to change: no message may go on the last reading from now on.
            modeLuMs = Long.MIN_VALUE / 2
            aRemettre = null
            val p = poste ?: return
            val pourquoi = ecrisBreakIn(p, r.valeur)
            if (pourquoi == null) armement.journalise("CW", "break-in remis comme avant : " + NOMS_BREAK_IN[r.valeur])
            else armement.journalise("CW", "break-in pas remis comme avant : $pourquoi")
        }
    }

    /** **The operator's own setting** (the selector of the panel): off, semi or full, written and read back. Null when the rig says it, else why not. */
    fun regleBreakIn(n: Int, geste: Boolean): String? {
        if (!geste) return "le break-in se règle par un clic sur la page de ce PC"
        if (n !in 0..2) return "break-in : coupé, semi ou full"
        val p = poste ?: return "break-in : pas de poste"
        p.refus()?.let { return "break-in : $it" }
        synchronized(verrouPoste) {
            // His choice now: nothing to put back behind him (and no message on the reading before it).
            modeLuMs = Long.MIN_VALUE / 2
            aRemettre = null
            ecrisBreakIn(p, n)?.let { return "le poste n'a pas pris le break-in " + NOMS_BREAK_IN[n] + " : $it" }
            armement.journalise("CW", "break-in réglé à la main : " + NOMS_BREAK_IN[n])
        }
        return null
    }

    /** **The operator's gesture**: the uplink in CW (held for the satellite followed), or given back. Null when done. */
    fun monteeCw(on: Boolean, geste: Boolean): String? {
        if (!geste) return "le mode de la voie d'émission se change par un clic sur la page de ce PC"
        if (message != null) return "un message part : STOP, ou attendre sa fin"
        val p = poste ?: return "pas de poste"
        val err = runCatching { runBlocking { p.monteeCw(on) } }.getOrElse { "le poste n'a pas répondu" }
        if (err == null) { armement.journalise("CW", if (on) "voie d'émission passée en CW (tenue jusqu'au retrait)" else "voie d'émission : mode d'origine remis"); dernierRefus = "" }
        relis()
        return err
    }

    private fun texteBreakIn(n: Int?): String = if (n == null) "non lisible" else NOMS_BREAK_IN.getOrElse(n) { "non lisible" }

    enum class Etat(val id: String) { DESARMEE("desarmee"), ARMEE("armee"), EN_EMISSION("emission") }

    /** The state shown: no callsign (DESARMEE), ready (ARMEE) or on the air. */
    fun etat(): Etat {
        if (armement.refus() != null) return Etat.DESARMEE
        return if (message != null) Etat.EN_EMISSION else Etat.ARMEE
    }

    /** **STOP** of the operator (button, Escape): the keying cut now, the message forgotten. From anyone, any time. */
    fun stop() {
        arreteTout("STOP")
        dernierEvenement = "STOP : coupé"
    }

    // ------------------------------------------------------------ sending

    /**
     * **One message** for one gesture. [memoire] (0-based) or [texte] (free text: [confirmeLibre] must be true, the page asks).
     * Null when the message started, else why not (also logged).
     */
    fun envoie(memoire: Int?, texte: String?, geste: Boolean, confirmeLibre: Boolean, wpmDemande: Int? = null): String? {
        fun refuse(m: String): String { armement.journalise("CW", "refusé : $m"); dernierRefus = m; return m }
        if (!geste) return refuse("l'émission CW part d'un clic ou d'une touche de la page de ce PC, pas d'une autre origine")
        armement.refus()?.let { return refuse(it) }
        if (message != null) return refuse("un message part déjà : STOP, ou attendre sa fin")
        val moi = armement.indicatif.orEmpty()
        val brut = when {
            memoire != null -> memoires.getOrNull(memoire)?.texte ?: return refuse("mémoire inconnue")
            texte != null -> { if (!confirmeLibre) return refuse("texte libre : confirmer le texte avant l'envoi"); texte }
            else -> return refuse("quoi envoyer ?")
        }
        val (t, err) = MacrosCw.developpe(brut, moi, lui, locator(), rst, nom, qth, nr)
        if (t == null) return refuse(err ?: "texte vide")
        if (t.length > MacrosCw.TEXTE_MAX) return refuse("texte trop long (" + MacrosCw.TEXTE_MAX + " caractères au plus)")
        val v = RegleCw.wpm(wpmDemande ?: wpm)
        val duree = RegleCw.dureeMs(t, v)
        if (duree <= 0) return refuse("rien à manipuler dans ce texte")
        if (duree > dureeMaxS * 1000L) return refuse("message trop long : " + (duree / 1000) + " s pour " + dureeMaxS + " s au plus (durée maximale par message)")
        val cle = fabriqueCle(simulation)
        cleCourante = cle
        cle.refus()?.let { return refuse(it) }
        RegleCw.refusFrequence(frequenceTx(), inconnuePermise = cle.simulee)?.let { return refuse(it) }
        // The rig's keyer: its uplink in CW, its break-in on (switched on for this message when it is off).
        if (!cle.simulee) preparePoste()?.let { return refuse(it) }
        val morceaux = RegleCw.morceaux(t)
        val debut = horloge()
        // Each piece starts when the previous one's elements are done (the rig takes one message at a time).
        val departs = ArrayList<Long>()
        var cumul = debut
        for (m in morceaux) { departs += cumul; cumul += Math.round(DecodeurCw.manipulation(m, v).sumOf { it.second }) + Math.round(7 * 1200.0 / v) }
        val msg = Message(++sequence, t, v, debut, debut + duree, morceaux, departs.toLongArray(), cle)
        message = msg
        // The rig's own text shares the CAT line with the Doppler loop: the Doppler goes on, the rig's settings (arming, mode)
        // wait until the message is over or cut.
        if (!cle.simulee) poste?.tientDoppler(true)
        val ok = runCatching { runBlocking { cle.envoie(morceaux[0], v) } }.getOrDefault(false)
        if (!ok) {
            message = null; rendDoppler(); remetBreakIn(0)
            return refuse("le poste n'a pas pris le message" + (if (!cle.simulee && lecture?.mode == null) " (le mode CW est-il mis sur la voie d'émission ?)" else ""))
        }
        msg.decale(0, horloge())
        msg.prisMs = horloge()
        msg.envoyes = 1
        msg.premierPris = true
        // The keying read back by the band's own decoder: the page shows whether it says what was typed.
        val relu = runCatching { RelectureCw.relis(t, v, tonHz) }.getOrDefault("")
        historique += JSONObject().put("t", debut).put("texte", t).put("wpm", v).put("simule", cle.simulee).put("duree", duree)
            .put("relu", relu).put("identique", relu == RelectureCw.normalise(t))
        if (MacrosCw.utiliseNumero(brut)) nr = nr + 1
        // A closing message: the contact is offered to the log (one click of the operator), never noted here.
        val l = MacrosCw.indicatif(lui)
        if (l.isNotBlank() && fr.f4ioz.satcombo.cw.emission.ChampsCw.estFin(t))
            finQso = JSONObject().put("t", debut).put("lui", l).put("rst", rst).put("wpm", v).put("simule", cle.simulee)
        while (historique.size > 30) historique.removeAt(0)
        dernierRefus = ""
        armement.journalise("CW" + (if (cle.simulee) " (simulation)" else " (poste)"), "message de " + t.length + " car., " + v + " mots/min, " + (duree / 1000) + " s : " + t.take(60))
        return null
    }

    /** A few times a second: the next piece when due, the end of the message, the maximum duration. */
    fun tic() {
        val t = horloge()
        val m = message
        if (m == null) {
            // Between two messages: the break-in put back when due, the rig read again while the panel is shown.
            // Not while the panel is shown: the next message finds it on, nothing written and read back each time.
            val panneau = t - panneauVuMs < PANNEAU_MS
            aRemettre?.quandMs?.let { if (t >= it && !panneau) remetBreakIn(0) }
            val p = poste
            if (p != null && panneau && t - modeLuMs >= periodeLecture() && !p.emet()) synchronized(verrouPoste) { if (message == null) relis() }
            return
        }
        if (armement.refus() != null) { arreteTout("indicatif manquant"); return }
        if (t - m.debutMs > dureeMaxS * 1000L) { arreteTout("durée maximale par message"); return }
        if (!m.premierPris) return
        while (m.envoyes < m.morceaux.size && t >= m.departs[m.envoyes]) {
            val ok = runCatching { runBlocking { m.cle.envoie(m.morceaux[m.envoyes], m.wpm) } }.getOrDefault(false)
            if (!ok) { arreteTout("le poste n'a pas pris la suite du message"); return }
            m.decale(m.envoyes, horloge())
            m.envoyes++
        }
        if (t >= m.finMs) {
            message = null
            rendDoppler()
            armement.journalise("CW", "message terminé")
            dernierEvenement = "message terminé"
            remetBreakIn(MARGE_REMISE_MS)
        }
    }

    /**
     * The last message really keyed on the rig (not simulated): when it began (ms) and how long it lasts (ms); null when there is none.
     * What the alignment measures the echo of: only a message the operator sent himself.
     */
    fun dernierEnvoiReel(): Pair<Long, Long>? =
        historique.toList().lastOrNull { !it.optBoolean("simule") }?.let { it.optLong("t") to it.optLong("duree") }

    /** The last message sent (`t`, `texte`, `wpm`, `simule`, `duree`…), simulated or not; null when none yet. */
    fun dernierEnvoi(): JSONObject? = historique.toList().lastOrNull()

    /** The Doppler writes given back (after the stop or the end of the text, whatever happened to the rig). */
    private fun rendDoppler() { runCatching { poste?.tientDoppler(false) } }

    /** What a text would send now: the fields filled (or why not), the time it takes at [wpmDemande]; nothing is sent. */
    fun apercu(texte: String, wpmDemande: Int?): JSONObject {
        val v = RegleCw.wpm(wpmDemande ?: wpm)
        val (t, err) = MacrosCw.developpe(texte, armement.indicatif ?: armement.indicatifPrevu(), lui, locator(), rst, nom, qth, nr)
        val o = JSONObject().put("ok", true).put("wpm", v).put("nettoye", MacrosCw.nettoie(texte))
        if (t == null) return o.put("texte", JSONObject.NULL).put("raison", err ?: "")
        val duree = RegleCw.dureeMs(t, v)
        o.put("texte", t).put("caracteres", t.length).put("dureeMs", duree).put("tropLong", duree > dureeMaxS * 1000L || t.length > MacrosCw.TEXTE_MAX)
        return o
    }

    /** The messages sent since the start, in numbers: the dashboard's. */
    private fun statistiques(): JSONObject {
        val l = historique.toList()
        val reels = l.filter { !it.optBoolean("simule") }
        return JSONObject().put("messages", l.size).put("reels", reels.size).put("caracteres", l.sumOf { it.optString("texte").length })
            .put("secondes", l.sumOf { it.optLong("duree") } / 1000)
            .put("relusIdentiques", l.count { it.optBoolean("identique") })
            .put("wpmMoyen", if (l.isEmpty()) 0 else l.sumOf { it.optInt("wpm") } / l.size)
    }

    /** **STOP**: whatever keys is cut now (the rig's CW message, the PTT), the message forgotten. From anyone, at any time. */
    fun arreteTout(pourquoi: String = "STOP") {
        val m = message
        message = null
        val cle = m?.cle ?: cleCourante
        try { runCatching { runBlocking { cle.arrete() } } } finally { rendDoppler() }
        if (m != null || pourquoi == "STOP") armement.journalise("CW", "arrêt : $pourquoi")
        remetBreakIn(0)
        dernierEvenement = "arrêt : $pourquoi"
    }

    fun demarre() {
        thread(isDaemon = true, name = "satme-tx-cw") {
            while (true) { runCatching { tic() }; Thread.sleep(100) }
        }
    }

    // ------------------------------------------------------------ the page

    fun json(): JSONObject {
        val et = etat()
        val m = message
        val t = horloge()
        val cle = if (m != null) m.cle else fabriqueCle(simulation).also { cleCourante = it }
        val o = JSONObject().put("ok", true).put("etat", et.id).put("armee", et != Etat.DESARMEE).put("emet", et == Etat.EN_EMISSION)
            .put("indicatif", armement.indicatif ?: JSONObject.NULL)
            .put("simulation", simulation).put("voie", cle.nom).put("voieSimulee", cle.simulee)
            .put("pourquoiPas", cle.refus() ?: "")
            .put("wpm", wpm).put("manipPoste", manipPoste).put("wpmMin", RegleCw.WPM_MIN).put("wpmMax", RegleCw.WPM_MAX).put("dureeMaxS", dureeMaxS).put("dureeBorneS", RegleCw.DUREE_BORNE_S)
            .put("ton", tonHz).put("sidetone", sidetone)
            .put("son", JSONObject().put("rampe", rampeSonMs).put("rampeMin", fr.f4ioz.satcombo.cw.emission.FormeCw.RAMPE_MIN_MS).put("rampeMax", fr.f4ioz.satcombo.cw.emission.FormeCw.RAMPE_MAX_MS)
                .put("poids", poidsSon).put("poidsMin", fr.f4ioz.satcombo.cw.emission.FormeCw.POIDS_MIN).put("poidsMax", fr.f4ioz.satcombo.cw.emission.FormeCw.POIDS_MAX)
                .put("rapport", Math.round(fr.f4ioz.satcombo.cw.emission.FormeCw.rapport(poidsSon) * 100) / 100.0)).put("lui", lui).put("rst", rst)
            .put("palettes", JSONObject().put("mode", palettes).put("inverse", palettesInverse).put("maintien", maintienMs)
                .put("maintienMin", MAINTIEN_MIN_MS).put("maintienMax", fr.f4ioz.satcombo.cw.emission.Manipulateur.MAINTIEN_MAX_MS))
            .put("nom", nom).put("qth", qth).put("nr", nr).put("nrTexte", MacrosCw.numero(nr)).put("locator", locator())
            .put("champs", JSONArray(MacrosCw.CHAMPS_AIDE.map { JSONObject().put("nom", it.first).put("aide", it.second) }))
            .put("modeles", JSONArray(MacrosCw.MODELES.map { JSONObject().put("nom", it.nom).put("texte", it.texte).put("aide", it.aide) }))
            .put("stats", statistiques())
            .put("memoires", JSONArray(memoires.map { it.json() }))
            .put("dernierRefus", dernierRefus).put("dernierEvenement", dernierEvenement)
            .put("finQso", finQso ?: JSONObject.NULL)
            .put("journal", armement.json().getJSONArray("journal"))
            .put("historique", JSONArray(historique.toList()))
        // The rig's break-in and the mode of the leg that transmits, as last read (never a value made up).
        val p = poste
        val pasLu = p?.refus() ?: if (p == null) "pas de poste" else null
        val l = if (pasLu == null) lecture else null
        o.put("breakIn", JSONObject().put("pilote", pasLu == null).put("pourquoiPas", pasLu ?: "")
            .put("valeur", l?.breakIn ?: JSONObject.NULL)
            .put("texte", if (pasLu != null) (if (pasLu.startsWith("non piloté")) pasLu else "non lisible ($pasLu)") else texteBreakIn(l?.breakIn))
            .put("ageS", if (l == null) JSONObject.NULL else ((t - lectureMs) / 1000).coerceAtLeast(0))
            .put("pourCw", breakInCw).put("laisse", breakInLaisse).put("aRemettre", aRemettre != null))
        o.put("montee", JSONObject().put("mode", l?.mode ?: JSONObject.NULL).put("cw", l?.mode == "CW" || l?.mode == "CW-R")
            .put("satellite", l?.satellite ?: false).put("tenue", p?.monteeCwTenue() ?: false))
        if (m != null) {
            o.put("message", JSONObject().put("id", m.id).put("texte", m.texte).put("wpm", m.wpm).put("ecouleMs", t - m.debutMs).put("dureeMs", m.finMs - m.debutMs)
                // The page's side tone follows the rig: its plan starts when the rig took the first piece (null before), never at the click.
                .put("prisMs", m.prisMs ?: JSONObject.NULL).put("depuisPriseMs", m.prisMs?.let { (t - it).coerceAtLeast(0) } ?: JSONObject.NULL)
                .put("fait", RelectureCw.fait(m.texte, m.wpm, t - m.debutMs))
                .put("plan", JSONArray(DecodeurCw.manipulation(m.texte, m.wpm).map { JSONArray().put(it.first).put(Math.round(it.second)) })))
        }
        return o
    }

    companion object {
        const val NOMBRE = 12
        /** This PC's shape of CW keyed as a tone, read by every tone keyer ([TraficLeoPc], [EmissionBandeEtroitePc]). */
        const val CLE_RAMPE = "pc_cw_son_rampe"
        const val CLE_POIDS = "pc_cw_son_poids"
        fun rampeSon(s: Stockage): Double = fr.f4ioz.satcombo.cw.emission.FormeCw.rampe(s.getFloat(CLE_RAMPE, fr.f4ioz.satcombo.cw.emission.FormeCw.RAMPE_DEFAUT_MS.toFloat()).toDouble())
        fun poidsSon(s: Stockage): Int = fr.f4ioz.satcombo.cw.emission.FormeCw.poids(s.getInt(CLE_POIDS, fr.f4ioz.satcombo.cw.emission.FormeCw.POIDS_DEFAUT))
        const val CLE_PALETTES = "pc_cw_palettes"
        const val CLE_INVERSE = "pc_cw_palettes_inverse"
        const val CLE_MAINTIEN = "pc_cw_palettes_maintien"
        val MODES_PALETTES = setOf("A", "B", "pioche")
        const val MAINTIEN_MIN_MS = 50
        fun palettes(s: Stockage): String = s.getString(CLE_PALETTES, "B").takeIf { it in MODES_PALETTES } ?: "B"
        fun maintien(s: Stockage): Int = s.getInt(CLE_MAINTIEN, fr.f4ioz.satcombo.cw.emission.Manipulateur.MAINTIEN_DEFAUT_MS)
            .coerceIn(MAINTIEN_MIN_MS, fr.f4ioz.satcombo.cw.emission.Manipulateur.MAINTIEN_MAX_MS)
        /** This PC's keyer settings (shape, paddles, break-in) given to a tone keyer [m]: taken at once. */
        fun regle(m: fr.f4ioz.satcombo.cw.emission.Manipulateur, s: Stockage) {
            m.rampeMs = rampeSon(s); m.poids = poidsSon(s)
            m.iambique = fr.f4ioz.satcombo.cw.emission.Manipulateur.Iambique.de(palettes(s))
            m.inverse = s.getBoolean(CLE_INVERSE, false)
            m.maintienMs = maintien(s)
        }
        /** The break-in's three values, as the operator reads them. */
        val NOMS_BREAK_IN = listOf("coupé", "semi", "full")
        /** The rig is read again so often while the panel is shown (each reading selects the transmit band for an instant). */
        const val PERIODE_LECTURE_MS = 4_000L
        /** The same, the rig out of satellite mode: a reading selects nothing then, so it is made more often (a message finds one young). */
        const val PERIODE_LECTURE_LIBRE_MS = 1_500L
        /** A reading is trusted for a message this much longer than the period of the readings ([lectureFraiche]). */
        const val MARGE_FRAICHEUR_MS = 1_000L
        /** Two TX frequencies this close (Hz) are on the same band of the rig (its bands lie hundreds of MHz apart). */
        const val ECART_BANDE_HZ = 20_000_000L
        /** Both known and on the same band. */
        fun memeBande(a: Long?, b: Long?): Boolean = a != null && b != null && Math.abs(a - b) < ECART_BANDE_HZ
        /** The panel counts as shown this long after its last poll. */
        const val PANNEAU_MS = 6_000L
        /** After the computed end of a message, the break-in is put back this much later: the rig finishes its last element. */
        const val MARGE_REMISE_MS = 2_000L
        /** Disarmed by itself after so long without a gesture. */
        val PAR_DEFAUT: List<MacrosCw.Memoire> = MacrosCw.PAR_DEFAUT + listOf(
            MacrosCw.Memoire("AGN ?", "AGN? <BK>"),
            MacrosCw.Memoire("QRL ?", "QRL? DE {MOI} K"),
            MacrosCw.Memoire("CQ SAT", "CQ SAT DE {MOI} {LOC} K"),
            MacrosCw.Memoire("CQ POTA", "CQ POTA DE {MOI} K"),
            MacrosCw.Memoire("Échange", "{LUI} {RST} {NR}"),
            MacrosCw.Memoire("QSL", "{LUI} QSL TU <SK>"))
    }
}
