/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.i18n.t
import fr.f4ioz.satcombo.i18n.tf
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.awt.image.BufferedImage

/** The box is not plugged in. */
class BoitierAbsent : Exception("absent")
/** The box is there but its node cannot be opened (udev rule missing). */
class BoitierSansDroits(message: String) : Exception(message)

/** Another process (TellusMe, another SatMe-PC) already holds the box. */
class BoitierOccupe : Exception("occupé")

/** The box kept under a lock file: released with it. */
private class BoitierVerrouille(private val b: BoitierTouches, private val verrou: java.nio.channels.FileLock, private val canal: java.nio.channels.FileChannel) : BoitierTouches by b {
    override fun close() { runCatching { b.close() }; runCatching { verrou.release() }; runCatching { canal.close() } }
}

/** Finds and opens the box: Linux hidraw today, Windows later. */
fun interface OuvreurBoitier {
    /** @throws BoitierAbsent @throws BoitierSansDroits */
    fun ouvre(luminosite: Int): BoitierTouches
}

/** The Mirabox N3 on Linux (hidraw). */
object OuvreurMiraboxLinux : OuvreurBoitier {
    val disponible: Boolean get() = System.getProperty("os.name").orEmpty().startsWith("Linux") && java.io.File("/sys/class/hidraw").isDirectory
    /** One process at a time holds the box: SatMe-PC, or TellusMe when SatMe-PC is not running. */
    var fichierVerrou: java.io.File = java.io.File(System.getProperty("user.home"), ".satme/boitier.lock")
    override fun ouvre(luminosite: Int): BoitierTouches {
        val n = HidrawLinux.cherche(ProtocoleMirabox.VENDEUR, ProtocoleMirabox.PRODUIT).firstOrNull { it.canalConstructeur } ?: throw BoitierAbsent()
        HidrawLinux.diagnostic(n)?.let { if (it == "droits") throw BoitierSansDroits(n.chemin.path) }
        fichierVerrou.parentFile?.mkdirs()
        val canal = java.nio.channels.FileChannel.open(fichierVerrou.toPath(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE)
        val verrou = try { canal.tryLock() } catch (e: java.nio.channels.OverlappingFileLockException) { null } catch (e: Exception) { canal.close(); throw e }
        if (verrou == null) { canal.close(); throw BoitierOccupe() }
        try {
            val transport = try { HidrawLinux.ouvre(n) } catch (e: HidrawLinux.Refus) {
                if (e.message == "droits") throw BoitierSansDroits(n.chemin.path) else throw e
            }
            return try { BoitierVerrouille(BoitierMiraboxN3(transport, luminosite), verrou, canal) } catch (e: Exception) { runCatching { transport.close() }; throw e }
        } catch (e: Exception) { runCatching { verrou.release() }; runCatching { canal.close() }; throw e }
    }
}

/**
 * What the box acts on: the station's own functions, safe ones only — choosing and following a satellite,
 * reading its pass, and the receive tuning (the same path as the USB knob). Nothing here keys the rig, nothing transmits.
 */
interface MondeBoitier {
    data class Sat(val catnum: Int, val nom: String)
    data class Passage(val aosMs: Long, val losMs: Long, val elevMaxDeg: Int)
    /** The favourites (★), else every satellite known. */
    fun satellites(): List<Sat>
    fun suivi(): Int?
    fun suis(catnum: Int): Boolean
    fun neSuisRien()
    /** The followed satellite's pass: now or next. */
    fun passage(): Passage?
    /** Its elevation now, null when not computed. */
    fun elevation(): Double?
    /** True when the rig is on CAT, receiving (never while the station transmits): the fine RX offset may move. */
    fun reposPossible(): Boolean
    /** The fine RX offset moved by [dHz] (receive only); false when refused. */
    fun deplaceRx(dHz: Long): Boolean
    fun zeroRx(): Boolean
    /** The fine RX offset now (Hz), null when none. */
    fun decalageRxHz(): Long?
    fun maintenant(): Long = System.currentTimeMillis()
    /** The stations calling now in FT4/FT8, best first: callsign and the seconds left with the satellite (null: unknown). */
    fun appelants(): List<Pair<String, Long?>> = emptyList()
    /** Picks a caller as a look (its row lit on the page): nothing is armed or sent. False when it is gone. */
    fun choisitAppelant(indicatif: String): Boolean = false
}

/**
 * TellusMe (the terrestrial HF/VHF station, port 8093) as the box sees it: its dial and its receive-side
 * controls only. Never arm, never PTT, never a transmit command: the box has no such call.
 */
interface MondeTellus {
    data class Etat(val hz: Long, val mode: String, val bande: String, val modes: List<String>, val bandes: List<String>, val connecte: Boolean)
    /** Its dial now, null when TellusMe does not answer. */
    fun etat(): Etat?
    fun accorde(hz: Long): Boolean
    fun regleMode(mode: String): Boolean
    /** The start of band [nom] (its calling frequency), null if unknown. */
    fun accordBande(nom: String): Long?
    /** Shows one of the page's cards ([CARTES] ids: spectrum, skimmer, digital modes, SSTV) : only the page's tab changes. */
    fun carte(id: String): Boolean = false
    /** The CW skimmer's strongest trace chosen for fine decoding (a reading choice); false when none. */
    fun traceSkimmer(): Boolean = false
    /** The callsign decoded by the most active trace of the skimmer, null when none. */
    fun indicatifActif(): String? = null

    /** Is its page the one with the focus, and since when (ms of the epoch of the last sign of life); null: no answer. */
    fun focus(): Pair<Boolean, Long>?
}

/** The cards the box may show on TellusMe's page. */
val CARTES_TELLUS = mapOf(ActionBoitier.T_CARTE_SPECTRE to "c-spectre", ActionBoitier.T_CARTE_SKIMMER to "c-skimmer",
    ActionBoitier.T_CARTE_NUM to "c-num", ActionBoitier.T_CARTE_SSTV to "c-sstv")

/** Which application's page has the focus: each page signs « I have it » every ~2 s; silence over 6 s means none. */
class FocusBoitier(private val horloge: () -> Long = System::currentTimeMillis) {
    private val vu = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun declare(app: String, focus: Boolean, ms: Long = horloge()) { if (focus) vu[app] = ms else vu.remove(app) }
    /** The page that signed last, within [delaiMs]; null when none. */
    fun actuel(delaiMs: Long = 6000): String? = vu.entries.filter { horloge() - it.value <= delaiMs }.maxByOrNull { it.value }?.key
}

/** What a key can do: a closed list, receive-side and display only. */
enum class ActionBoitier(val id: String) {
    RIEN("rien"), SAT_PRECEDENT("sat_prec"), SAT_SUIVANT("sat_suiv"), SUIVRE_ARRETER("suivre"),
    PASSAGE("passage"), ETAT("etat"),
    RX_MOINS_10("rx-10"), RX_PLUS_10("rx+10"), RX_MOINS_50("rx-50"), RX_PLUS_50("rx+50"), RX_ZERO("rx0"),
    // TellusMe's profile (reception only): band, mode, tuning step, the dial shown.
    T_BANDE_PREC("t_bande-"), T_BANDE_SUIV("t_bande+"), T_MODE_PREC("t_mode-"), T_MODE_SUIV("t_mode+"),
    T_PAS("t_pas"), T_FREQ("t_freq"), T_ACCORD_MOINS("t_acc-"), T_ACCORD_PLUS("t_acc+"), T_LIAISON("t_liaison"),
    // The page's cards (shown, nothing more), and the CW skimmer's strongest trace read finely.
    T_CARTE_SPECTRE("t_c_spectre"), T_CARTE_SKIMMER("t_c_skimmer"), T_CARTE_NUM("t_c_num"), T_CARTE_SSTV("t_c_sstv"),
    T_INDICATIF("t_indicatif"), T_TRACE("t_trace"),
    // Programming: pages of keys, a macro (a short list of the actions above), the satellite shown validated, the RX step.
    PAGE_SUIVANTE("page+"), PAGE_PRECEDENTE("page-"), MACRO("macro"), VALIDER("valider"), PAS_RX("pas_rx"),
    // The stations calling in FT4/FT8, in the order of the pile-up: the key blinks with the callsign; pressed it only picks the station (nothing is sent).
    APPELANT_1("appelant1"), APPELANT_2("appelant2"), APPELANT_3("appelant3");

    /** Belongs to TellusMe's profile. */
    val tellus: Boolean get() = id.startsWith("t_")
    /** Pages and macros: in every profile. */
    val commun: Boolean get() = this == RIEN || this == PAGE_SUIVANTE || this == PAGE_PRECEDENTE || this == MACRO
    /** May this action be used in the profile of [contexte] (`tellus`, or a SatMe-PC one)? The list is closed: nothing else exists. */
    fun autorise(contexte: String) = commun || (tellus == (contexte == "tellus"))
    /** May a macro hold it (not another macro, not a page change)? */
    val dansMacro: Boolean get() = this != MACRO && this != PAGE_SUIVANTE && this != PAGE_PRECEDENTE

    companion object {
        fun de(id: String?) = values().firstOrNull { it.id == id } ?: RIEN
        /** Strict: null when [id] is not in the list. */
        fun parId(id: String?) = values().firstOrNull { it.id == id }
        /** Keys 0-5 (screens) then 6-8 (plain buttons). */
        val DEFAUT = listOf(SAT_PRECEDENT, SAT_SUIVANT, SUIVRE_ARRETER, PASSAGE, ETAT, RX_ZERO, RX_MOINS_10, RX_PLUS_10, RX_PLUS_50)
        val DEFAUT_TELLUS = listOf(T_FREQ, T_BANDE_PREC, T_BANDE_SUIV, T_MODE_PREC, T_MODE_SUIV, T_INDICATIF, T_ACCORD_MOINS, T_ACCORD_PLUS, T_PAS)
    }
}

/**
 * The box of keys on the desk, as a station accessory: detected when plugged (and again after an unplug),
 * its keys and knobs tied to safe actions, its screens kept up to date. Off by default (Réglages › Boîtier de touches).
 * Knobs: the left one browses the satellites, the middle one tunes the RX offset (press: 10 ↔ 50 Hz per click),
 * the right one validates (press: follow the satellite shown) and sets the light (turn).
 */
class GestionnaireBoitierPc(
    private val stockage: Stockage,
    private val monde: MondeBoitier,
    private val ouvreur: OuvreurBoitier? = if (OuvreurMiraboxLinux.disponible) OuvreurMiraboxLinux else null,
    private val sondeMs: Long = 2000,
    private val rafraichitMs: Long = 400,
    /** TellusMe's side, when its profile is wanted (null: SatMe's profile only). */
    var tellusMonde: MondeTellus? = null,
    val focus: FocusBoitier = FocusBoitier(),
) {
    val dispo: Boolean get() = ouvreur != null

    var actif: Boolean
        get() = stockage.getBoolean("pc_boitier_on", false)
        set(v) { stockage.edit().putBoolean("pc_boitier_on", v).apply(); relance() }
    var luminosite: Int
        get() = stockage.getInt("pc_boitier_lum", 60).coerceIn(5, 100)
        set(v) { stockage.edit().putInt("pc_boitier_lum", v.coerceIn(5, 100)).apply(); boitier?.let { b -> runCatching { b.luminosite(luminosite) } } }
    /** Hz per click of the middle knob: 10 or 50. */
    var pasRxHz: Int
        get() = stockage.getInt("pc_boitier_pas", 10).let { if (it == 50) 50 else 10 }
        set(v) { stockage.edit().putInt("pc_boitier_pas", if (v == 50) 50 else 10).apply() }

    /** TellusMe's profile wanted (off by default, like the box). */
    var profilTellus: Boolean
        get() = stockage.getBoolean("pc_boitier_tellus", false)
        set(v) { stockage.edit().putBoolean("pc_boitier_tellus", v).apply() }
    /** Hz per click of the middle knob in TellusMe's profile: 10, 100 or 1000. */
    var pasTellusHz: Int
        get() = stockage.getInt("pc_boitier_pas_t", 100).let { if (it in PAS_TELLUS) it else 100 }
        set(v) { stockage.edit().putInt("pc_boitier_pas_t", if (v in PAS_TELLUS) v else 100).apply() }

    // ------------------------------------------------------------------ the waiting screen (no page has the focus)
    var attenteActive: Boolean
        get() = stockage.getBoolean("pc_boitier_att", true)
        set(v) { stockage.edit().putBoolean("pc_boitier_att", v).apply() }
    var attenteAnimee: Boolean
        get() = stockage.getBoolean("pc_boitier_att_anim", true)
        set(v) { stockage.edit().putBoolean("pc_boitier_att_anim", v).apply() }
    /** How often a scene plays: `rare`, `normal` or `souvent`. */
    var attenteFrequence: String
        get() = stockage.getString("pc_boitier_att_freq", "normal").let { if (it in setOf("rare", "normal", "souvent")) it!! else "normal" }
        set(v) { stockage.edit().putString("pc_boitier_att_freq", if (v in setOf("rare", "normal", "souvent")) v else "normal").apply() }
    var attenteLuminosite: Int
        get() = stockage.getInt("pc_boitier_att_lum", 25).coerceIn(5, 100)
        set(v) { stockage.edit().putInt("pc_boitier_att_lum", v.coerceIn(5, 100)).apply() }
    var attenteAttenueMin: Int
        get() = stockage.getInt("pc_boitier_att_dim", 30).coerceIn(0, 1440)
        set(v) { stockage.edit().putInt("pc_boitier_att_dim", v.coerceIn(0, 1440)).apply() }
    var attenteEteintMin: Int
        get() = stockage.getInt("pc_boitier_att_off", 60).coerceIn(0, 2880)
        set(v) { stockage.edit().putInt("pc_boitier_att_off", v.coerceIn(0, 2880)).apply() }
    /** The waiting screen, drawn and timed here; shown when [contexteActif] is null. */
    val attente: EcranAttente = EcranAttente(object : ReglagesAttente {
        override val actif get() = attenteActive
        override val anime get() = attenteAnimee
        override val frequence get() = attenteFrequence
        override val luminosite get() = attenteLuminosite
        override val attenueApresMin get() = attenteAttenueMin
        override val eteintApresMin get() = attenteEteintMin
    }, { t(it) })
    @Volatile private var enAttente = false

    /** The networks trusted to program the box besides this machine itself (default: the local VPN). */
    var reseauxConfiance: List<String>
        get() = stockage.getString("pc_boitier_reseaux", null)?.let { runCatching { ReseauxConfiance.parse(it) }.getOrNull() } ?: listOf(ReseauxConfiance.DEFAUT)
        set(v) { stockage.edit().putString("pc_boitier_reseaux", ReseauxConfiance.valide(v).joinToString(",")).apply() }

    /** May the connection from [source] program the box (profile, pictures, preview, trial, this panel's settings)? */
    fun peutProgrammer(loopback: Boolean, source: java.net.InetAddress?, entetes: Map<String, String>): Boolean =
        ReseauxConfiance.peutProgrammer(loopback, source, entetes, reseauxConfiance)

    // ------------------------------------------------------------------ the programmed profiles (pages, macros, looks)
    private val profils = java.util.concurrent.ConcurrentHashMap<String, ProfilDef>()
    /** The SatMe-PC page's interface in front (`satme`, `satme-simple`, `satme-facile`), told by its focus beat. */
    @Volatile var contexteSatme = "satme"
    /** Icons the operator imported (null: none, built-in ones only). */
    @Volatile var icones: IconesUtilisateur? = null

    /** The profile of [contexte]: the one kept, else the default. */
    fun profilDe(contexte: String): ProfilDef = profils.getOrPut(contexte) {
        stockage.getString("pc_boitier_prof_$contexte", "")?.takeIf { it.isNotEmpty() }
            ?.let { runCatching { ProfilDef.de(it, contexte) }.getOrNull() } ?: ProfilDef.defaut(contexte)
    }
    fun enregistreProfil(p: ProfilDef) {
        profils[p.contexte] = p
        stockage.edit().putString("pc_boitier_prof_" + p.contexte, p.json().toString()).apply()
        pages.remove(p.contexte)
    }
    fun reinitialiseProfil(contexte: String) {
        profils.remove(contexte); pages.remove(contexte)
        stockage.edit().putString("pc_boitier_prof_$contexte", "").apply()
    }
    /** Page 1 of the profile (the keys as they were before pages existed): the short action of key [touche]. */
    fun action(touche: Int, tellus: Boolean = false): ActionBoitier =
        profilDe(if (tellus) "tellus" else "satme").pages[0].touches.getOrNull(touche)?.court?.id?.let { ActionBoitier.parId(it) } ?: ActionBoitier.RIEN
    fun regleAction(touche: Int, a: ActionBoitier, tellus: Boolean = false) {
        val ctx = if (tellus) "tellus" else "satme"
        if (touche !in 0 until 9 || !a.autorise(ctx) || a == ActionBoitier.MACRO) return
        val p = profilDe(ctx)
        val t = p.pages[0].touches.toMutableList(); t[touche] = t[touche].copy(court = ActBoitier(a.id))
        enregistreProfil(p.copy(pages = listOf(p.pages[0].copy(touches = t)) + p.pages.drop(1)))
    }
    private val pages = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** Index of the page in front for [contexte]. */
    fun page(contexte: String) = pages[contexte]?.coerceIn(0, profilDe(contexte).pages.size - 1) ?: 0
    /** The profile in front now (`satme`…, `tellus`), null when no page has the focus. */
    fun contexteActif(): String? = when (profil()) { "satme" -> contexteSatme; "tellus" -> "tellus"; else -> null }

    /** The profile now: the application whose page has the focus, else « neutre » (screens dark). */
    fun profil(): String = when (focus.actuel()) {
        "satme" -> "satme"
        "tellus" -> if (profilTellus && tellusMonde != null) "tellus" else "neutre"
        else -> "neutre"
    }

    private companion object { val PAS_TELLUS = setOf(10, 100, 1000) }
    @Volatile var etat = "coupe"; private set
    @Volatile var detail = ""; private set
    @Volatile private var boitier: BoitierTouches? = null
    @Volatile private var generation = 0
    @Volatile private var dernier = ""
    @Volatile private var dernierMs = 0L
    @Volatile private var selection: Int? = null
    private val verrou = Object()
    @Volatile private var fil: Thread? = null

    fun demarre() {
        if (ouvreur == null || fil != null) return
        fil = Thread({ while (!arretDemande) runCatching { tour() }.onFailure { etat = "erreur"; detail = it.message ?: "erreur"; attends(3000) } },
            "satme-boitier").apply { isDaemon = true; start() }
    }
    @Volatile private var arretDemande = false

    fun arrete() { arretDemande = true; relance() }

    private fun relance() { generation++; synchronized(verrou) { verrou.notifyAll() } }
    private fun attends(ms: Long) = synchronized(verrou) { verrou.wait(ms) }

    /** One round: closed or waiting for the box, or serving it until it goes. */
    internal fun tour() {
        val gen = generation
        val o = ouvreur ?: return
        if (!actif) { fermeBoitier(); etat = "coupe"; detail = ""; attends(2000); return }
        val b = try { o.ouvre(luminosite) }
        catch (e: BoitierAbsent) { etat = "absent"; detail = ""; attends(sondeMs); return }
        catch (e: BoitierOccupe) { etat = "occupe"; detail = ""; attends(sondeMs); return }
        catch (e: BoitierSansDroits) { etat = "droits"; detail = e.message.orEmpty(); attends(sondeMs); return }
        boitier = b; etat = "ouvert"; detail = ""
        try {
            var dernierRendu = 0L
            while (gen == generation && b.connecte && actif) {
                sondeFocusTellus()
                verifieLongs()
                val e = b.prochain(100)
                if (contexteActif() == null) {
                    // No application has the focus: the waiting screen. A key pressed wakes it (the scene stops, the timers begin again).
                    if (!enAttente) { enAttente = true; attente.reveil() }
                    else if (e != null) attente.reveil()
                    runCatching { rendAttente(b) }
                    continue
                }
                if (enAttente) { enAttente = false; attente.arret(); runCatching { b.luminosite(luminosite) }; dernierRendu = 0L }
                if (e != null) runCatching { recoit(e) }
                val t = System.currentTimeMillis()
                if (e != null || t - dernierRendu >= rafraichitMs) { runCatching { rend(b) }; dernierRendu = t }
            }
        } finally {
            enAttente = false; attente.arret()
            val perdu = !b.connecte
            fermeBoitier()
            if (perdu && gen == generation && actif) { etat = "absent"; detail = ""; attends(sondeMs) }
        }
    }

    private fun fermeBoitier() {
        val b = boitier ?: return
        boitier = null
        runCatching { b.close() }
    }

    private fun liste() = monde.satellites()

    private fun voisin(delta: Int): MondeBoitier.Sat? {
        val l = liste(); if (l.isEmpty()) return null
        val ici = selection ?: monde.suivi()
        val i = l.indexOfFirst { it.catnum == ici }
        return l[((if (i < 0) (if (delta > 0) -1 else 0) else i) + delta).mod(l.size)]
    }

    /** What the screen shows for the satellite chosen (not yet followed). */
    private fun choisi(): MondeBoitier.Sat? = (selection ?: monde.suivi())?.let { c -> liste().firstOrNull { it.catnum == c } }

    private fun sondeFocusTellus() {
        val m = tellusMonde ?: return
        if (!profilTellus) { focus.declare("tellus", false); return }
        val f = m.focus()
        if (f == null) focus.declare("tellus", false) else focus.declare("tellus", f.first, f.second)
    }

    /** A page signs its focus (POST from the SatMe-PC page itself). */
    fun declareFocus(app: String, aLeFocus: Boolean, interfaceUi: String? = null) {
        if (app != "satme") return
        focus.declare(app, aLeFocus)
        if (aLeFocus) contexteSatme = when (interfaceUi) { "simple" -> "satme-simple"; "facile" -> "satme-facile"; else -> "satme" }
    }

    /** Milliseconds a key is held for its long action. */
    @Volatile var appuiLongMs = 600L
    private val enfonce = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private val longFait = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()

    /** A key or knob event → a safe action of the profile in front. */
    fun recoit(e: BoitierTouches.Evenement) {
        val ctx = contexteActif() ?: return
        val prof = profilDe(ctx)
        when (e) {
            is BoitierTouches.Evenement.Touche -> {
                val def = prof.pages[page(ctx)].touches.getOrNull(e.index) ?: return
                if (e.appuyee) {
                    if (def.long.id == "rien") execute(def.court, ctx) else { enfonce[e.index] = System.currentTimeMillis(); longFait.remove(e.index) }
                } else if (enfonce.remove(e.index) != null && !longFait.remove(e.index)) execute(def.court, ctx)
            }
            is BoitierTouches.Evenement.Rotation -> if (ctx == "tellus") when (e.rotatif) {
                0 -> faisTellus(if (e.crans > 0) ActionBoitier.T_BANDE_SUIV else ActionBoitier.T_BANDE_PREC)
                1 -> accordeTellus(Integer.signum(e.crans).toLong() * pasTellusHz * Math.abs(e.crans))
                2 -> faisTellus(if (e.crans > 0) ActionBoitier.T_MODE_SUIV else ActionBoitier.T_MODE_PREC)
            } else when (e.rotatif) {
                0 -> if (e.crans != 0) { voisin(Integer.signum(e.crans))?.let { selection = it.catnum; note("sat", it.nom) } }
                1 -> rx((if (e.crans > 0) 1 else -1).toLong() * pasRxHz * Math.abs(e.crans))
                2 -> luminosite = luminosite + 10 * Integer.signum(e.crans)
            }
            is BoitierTouches.Evenement.Appui -> if (e.appuye) prof.molettes.getOrNull(e.rotatif)?.let { execute(it, ctx) }
        }
    }

    /** Keys held long enough fire their long action once (called by the loop). */
    internal fun verifieLongs() {
        if (enfonce.isEmpty()) return
        val ctx = contexteActif() ?: run { enfonce.clear(); longFait.clear(); return }
        val maintenant = System.currentTimeMillis()
        for ((i, t0) in enfonce.entries.toList()) if (maintenant - t0 >= appuiLongMs && longFait.add(i))
            profilDe(ctx).pages[page(ctx)].touches.getOrNull(i)?.let { execute(it.long, ctx) }
    }

    // ------------------------------------------------------------------ actions, pages, macros
    private val macros = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "satme-boitier-macro").apply { isDaemon = true } }
    @Volatile private var macroEnCours = false

    /** Runs what a key was programmed to do. Only the closed list of [ActionBoitier] exists; anything else is ignored. */
    internal fun execute(a: ActBoitier, ctx: String) {
        val id = ActionBoitier.parId(a.id) ?: return
        if (!id.autorise(ctx)) return
        if (id == ActionBoitier.MACRO) { lanceMacro(a.pas, ctx); return }
        faisId(id, ctx)
    }

    private fun faisId(id: ActionBoitier, ctx: String) {
        if (!id.autorise(ctx)) return
        when {
            id == ActionBoitier.RIEN -> {}
            id == ActionBoitier.PAGE_SUIVANTE || id == ActionBoitier.PAGE_PRECEDENTE -> {
                val n = profilDe(ctx).pages.size
                val d = if (id == ActionBoitier.PAGE_SUIVANTE) 1 else -1
                pages[ctx] = (page(ctx) + d).mod(n); note("page", (page(ctx) + 1).toString() + "/" + n)
            }
            id == ActionBoitier.VALIDER -> valide()
            id == ActionBoitier.PAS_RX -> {
                if (ctx == "tellus") faisTellus(ActionBoitier.T_PAS) else { pasRxHz = if (pasRxHz == 10) 50 else 10; note("pas", "$pasRxHz Hz") }
            }
            id.tellus -> faisTellus(id)
            else -> fais(id)
        }
    }

    /** A macro: its steps in order, each followed by its wait; one at a time, stopped when the profile in front changes or the box closes. */
    private fun lanceMacro(pas: List<PasMacro>, ctx: String) {
        if (macroEnCours || pas.isEmpty()) return
        macroEnCours = true
        val gen = generation
        macros.execute {
            try {
                var total = 0
                for (p in pas.take(ProfilDef.PAS_MAX)) {
                    if (gen != generation || contexteActif() != ctx) break
                    val id = ActionBoitier.parId(p.action)?.takeIf { it.dansMacro } ?: continue
                    runCatching { faisId(id, ctx) }
                    val d = p.delaiMs.coerceIn(0, ProfilDef.DELAI_MAX_MS)
                    total += d
                    if (total > ProfilDef.TOTAL_MAX_MS) break
                    if (d > 0) Thread.sleep(d.toLong())
                }
            } catch (_: InterruptedException) {
            } finally { macroEnCours = false }
        }
    }

    /** TellusMe's dial; the first reading is asked in the background, so a key pressed right at the switch waits a moment for it. */
    private fun etatTellus(m: MondeTellus): MondeTellus.Etat? {
        m.etat()?.let { return it }
        repeat(10) { Thread.sleep(50); m.etat()?.let { e -> return e } }
        return null
    }

    private fun accordeTellus(dHz: Long) {
        val m = tellusMonde ?: return
        val et = etatTellus(m) ?: return
        if (dHz == 0L || !et.connecte) return
        note("t_accord", if (m.accorde(et.hz + dHz)) (if (dHz > 0) "+" else "−") + Math.abs(dHz) + " Hz" else "refusé")
    }

    internal fun faisTellus(a: ActionBoitier) {
        val m = tellusMonde ?: return
        val et = etatTellus(m) ?: return
        fun voisinListe(l: List<String>, ici: String, d: Int) = if (l.isEmpty()) null else l[((l.indexOf(ici).let { if (it < 0) (if (d > 0) -1 else 0) else it }) + d).mod(l.size)]
        when (a) {
            ActionBoitier.T_BANDE_PREC, ActionBoitier.T_BANDE_SUIV -> {
                val n = voisinListe(et.bandes, et.bande, if (a == ActionBoitier.T_BANDE_SUIV) 1 else -1) ?: return
                val hz = m.accordBande(n) ?: return
                note("t_bande", n + if (m.accorde(hz)) "" else " (refusé)")
            }
            ActionBoitier.T_MODE_PREC, ActionBoitier.T_MODE_SUIV -> {
                val n = voisinListe(et.modes, et.mode, if (a == ActionBoitier.T_MODE_SUIV) 1 else -1) ?: return
                note("t_mode", n + if (m.regleMode(n)) "" else " (refusé)")
            }
            ActionBoitier.T_PAS -> { pasTellusHz = when (pasTellusHz) { 10 -> 100; 100 -> 1000; else -> 10 }; note("t_pas", "$pasTellusHz Hz") }
            ActionBoitier.T_CARTE_SPECTRE, ActionBoitier.T_CARTE_SKIMMER, ActionBoitier.T_CARTE_NUM, ActionBoitier.T_CARTE_SSTV ->
                note("t_carte", CARTES_TELLUS[a].orEmpty() + if (m.carte(CARTES_TELLUS[a]!!)) "" else " (refusé)")
            ActionBoitier.T_TRACE, ActionBoitier.T_INDICATIF -> note("t_trace", if (m.traceSkimmer()) "ok" else "aucune trace")
            ActionBoitier.T_ACCORD_MOINS -> accordeTellus(-pasTellusHz.toLong())
            ActionBoitier.T_ACCORD_PLUS -> accordeTellus(pasTellusHz.toLong())
            else -> {}
        }
    }

    private fun valide() {
        val c = choisi() ?: return
        if (monde.suivi() != c.catnum) { monde.suis(c.catnum); note("suivre", c.nom) }
        selection = null
    }

    private fun rx(dHz: Long) {
        if (dHz == 0L) return
        note("rx", if (monde.deplaceRx(dHz)) (if (dHz > 0) "+" else "−") + Math.abs(dHz) + " Hz" else "refusé")
    }

    internal fun fais(a: ActionBoitier) {
        when (a) {
            ActionBoitier.RIEN, ActionBoitier.PASSAGE, ActionBoitier.ETAT -> {}
            ActionBoitier.SAT_PRECEDENT -> voisin(-1)?.let { selection = it.catnum; note("sat", it.nom) }
            ActionBoitier.SAT_SUIVANT -> voisin(1)?.let { selection = it.catnum; note("sat", it.nom) }
            ActionBoitier.SUIVRE_ARRETER -> {
                val c = choisi()
                if (c != null && monde.suivi() != c.catnum) { monde.suis(c.catnum); selection = null; note("suivre", c.nom) }
                else if (monde.suivi() != null) { monde.neSuisRien(); selection = null; note("arret", "") }
            }
            ActionBoitier.RX_MOINS_10 -> rx(-10); ActionBoitier.RX_PLUS_10 -> rx(10)
            ActionBoitier.RX_MOINS_50 -> rx(-50); ActionBoitier.RX_PLUS_50 -> rx(50)
            ActionBoitier.RX_ZERO -> note("rx", if (monde.zeroRx()) "0 Hz" else "refusé")
            ActionBoitier.APPELANT_1, ActionBoitier.APPELANT_2, ActionBoitier.APPELANT_3 ->
                monde.appelants().getOrNull(a.ordinal - ActionBoitier.APPELANT_1.ordinal)?.let { note("appelant", it.first); monde.choisitAppelant(it.first) }
            else -> {}
        }
    }

    private fun note(quoi: String, v: String) { dernier = if (v.isEmpty()) quoi else "$quoi : $v"; dernierMs = monde.maintenant() }

    private val essais = java.util.concurrent.ConcurrentHashMap<Int, Pair<ToucheDef, Long>>()

    /** The programmed look [def] tried now on screen [i] of the box for [ms]; false when no box is open. */
    fun essai(i: Int, def: ToucheDef, ms: Long = 8000): Boolean {
        val b = boitier ?: return false
        if (i !in 0 until b.description.touchesEcran) return false
        essais[i] = def to (System.currentTimeMillis() + ms)
        return true
    }

    /** Can a trial be shown (a box open and [i] a screen)? */
    fun essaiPossible(i: Int) = boitier?.let { i in 0 until it.description.touchesEcran } == true

    /** The values of the day a label may hold, resolved. */
    fun resous(libelle: String, ctx: String): String {
        if ('{' !in libelle) return libelle
        return Regex("\\{([a-z]+)\\}").replace(libelle) { m ->
            val et = if (ctx == "tellus") tellusMonde?.etat() else null
            when (m.groupValues[1]) {
                "sat" -> (if (ctx == "tellus") "" else choisi()?.nom).orEmpty().ifEmpty { "—" }
                "compte" -> monde.passage()?.let { p -> val n = monde.maintenant(); hms(if (n in p.aosMs..p.losMs) p.losMs - n else p.aosMs - n) } ?: "—"
                "elev" -> monde.elevation()?.let { Math.round(it).toString() + "°" } ?: "—"
                "freq" -> et?.let { mhz(it.hz) } ?: "—"
                "bande" -> et?.bande?.ifEmpty { null } ?: "—"
                "mode" -> et?.mode?.ifEmpty { null } ?: "—"
                "indicatif" -> (if (ctx == "tellus") tellusMonde?.indicatifActif() else null).orEmpty().ifEmpty { "—" }
                "pas" -> (if (ctx == "tellus") "$pasTellusHz Hz" else "$pasRxHz Hz")
                else -> m.value
            }
        }
    }

    private fun mhz(hz: Long) = if (hz >= 1_000_000L) "%.3f".format(hz / 1e6).replace('.', ',') else "%.1f k".format(hz / 1e3)

    /** A programmed key's picture: its own look, or its action's live one. Same drawing on the box and in the editor's preview. */
    fun imageDe(def: ToucheDef, ctx: String): BufferedImage? {
        if (def.personnalisee) {
            val u = def.icone.takeIf { it.startsWith("user:") }?.let { icones?.image(it) }
            return IconesBoitier.personnalisee(def, resous(def.libelle, ctx), u)
        }
        val a = ActionBoitier.parId(def.court.id) ?: return null
        val ic = IconesBoitier
        return when (a) {
            ActionBoitier.RIEN -> null
            ActionBoitier.PAGE_SUIVANTE -> ic.touche(IconesBoitier.Glyphe.SUIVANT, t("bn3_page"), ctx.let { c -> (page(c) + 1).toString() + "/" + profilDe(c).pages.size }, ic.CYAN)
            ActionBoitier.PAGE_PRECEDENTE -> ic.touche(IconesBoitier.Glyphe.PRECEDENT, t("bn3_page"), ctx.let { c -> (page(c) + 1).toString() + "/" + profilDe(c).pages.size }, ic.CYAN)
            ActionBoitier.MACRO -> ic.touche(IconesBoitier.Glyphe.LECTURE, "macro", "${def.court.pas.size}", ic.AMBRE)
            ActionBoitier.VALIDER -> ic.touche(IconesBoitier.Glyphe.LECTURE, t("bn3_valider"), choisi()?.nom.orEmpty(), ic.VERT, choisi() != null)
            ActionBoitier.PAS_RX -> ic.touche(IconesBoitier.Glyphe.AUCUN, if (ctx == "tellus") "$pasTellusHz Hz" else "$pasRxHz Hz", t("bn3_t_pas"), ic.CYAN)
            else -> if (ctx == "tellus") imageTellus(a) else imageSatme(a)
        }
    }

    /** The picture of key [i] now; null: dark. */
    internal fun image(i: Int): BufferedImage? {
        val ctx = contexteActif() ?: return null
        essais[i]?.let { (d, jusqua) -> if (System.currentTimeMillis() < jusqua) return imageDe(d, ctx) else essais.remove(i) }
        val def = profilDe(ctx).pages[page(ctx)].touches.getOrNull(i) ?: return null
        return imageDe(def, ctx)
    }

    private fun imageTellus(a: ActionBoitier): BufferedImage? {
        val ic = IconesBoitier
        val et = tellusMonde?.etat()
        fun mhz(hz: Long) = if (hz >= 1_000_000L) "%.3f".format(hz / 1e6).replace('.', ',') else "%.1f k".format(hz / 1e3)
        return when (a) {
            ActionBoitier.T_FREQ -> if (et == null || !et.connecte) ic.touche(IconesBoitier.Glyphe.AUCUN, "—", t("bn3_t_poste"), ic.GRIS, false) else ic.touche(IconesBoitier.Glyphe.AUCUN, mhz(et.hz), et.bande + " " + et.mode, ic.VERT)
            ActionBoitier.T_BANDE_PREC -> ic.touche(IconesBoitier.Glyphe.PRECEDENT, t("bn3_t_bande"), et?.let { b -> b.bandes.let { l -> l.getOrNull((l.indexOf(b.bande) - 1).mod(maxOf(l.size, 1))) } }.orEmpty(), ic.CYAN, et != null)
            ActionBoitier.T_BANDE_SUIV -> ic.touche(IconesBoitier.Glyphe.SUIVANT, t("bn3_t_bande"), et?.let { b -> b.bandes.let { l -> l.getOrNull((l.indexOf(b.bande) + 1).mod(maxOf(l.size, 1))) } }.orEmpty(), ic.CYAN, et != null)
            ActionBoitier.T_MODE_PREC -> ic.touche(IconesBoitier.Glyphe.PRECEDENT, t("bn3_t_mode"), et?.mode.orEmpty(), ic.AMBRE, et != null)
            ActionBoitier.T_MODE_SUIV -> ic.touche(IconesBoitier.Glyphe.SUIVANT, t("bn3_t_mode"), et?.mode.orEmpty(), ic.AMBRE, et != null)
            ActionBoitier.T_ACCORD_MOINS -> ic.touche(IconesBoitier.Glyphe.MOINS, "$pasTellusHz Hz", t("bn3_t_accord"), ic.CYAN, et?.connecte == true)
            ActionBoitier.T_ACCORD_PLUS -> ic.touche(IconesBoitier.Glyphe.PLUS, "$pasTellusHz Hz", t("bn3_t_accord"), ic.CYAN, et?.connecte == true)
            ActionBoitier.T_PAS -> ic.touche(IconesBoitier.Glyphe.AUCUN, if (pasTellusHz >= 1000) "1 kHz" else "$pasTellusHz Hz", t("bn3_t_pas"), ic.CYAN)
            ActionBoitier.T_CARTE_SPECTRE -> ic.touche(IconesBoitier.Glyphe.AUCUN, t("bn3_t_spectre"), t("bn3_t_carte"), ic.CYAN, et != null)
            ActionBoitier.T_CARTE_SKIMMER -> ic.touche(IconesBoitier.Glyphe.AUCUN, "Skimmer", t("bn3_t_carte"), ic.CYAN, et != null)
            ActionBoitier.T_CARTE_NUM -> ic.touche(IconesBoitier.Glyphe.AUCUN, t("bn3_t_num"), t("bn3_t_carte"), ic.CYAN, et != null)
            ActionBoitier.T_CARTE_SSTV -> ic.touche(IconesBoitier.Glyphe.AUCUN, "SSTV", t("bn3_t_carte"), ic.CYAN, et != null)
            ActionBoitier.T_TRACE -> ic.touche(IconesBoitier.Glyphe.AUCUN, t("bn3_t_trace"), "CW", ic.AMBRE, et != null)
            ActionBoitier.T_INDICATIF -> tellusMonde?.indicatifActif().let { c -> if (c.isNullOrEmpty()) ic.touche(IconesBoitier.Glyphe.AUCUN, "—", "CW", ic.GRIS, false) else ic.touche(IconesBoitier.Glyphe.AUCUN, c, t("bn3_t_trace"), ic.VERT) }
            ActionBoitier.T_LIAISON -> if (et == null) ic.touche(IconesBoitier.Glyphe.SATELLITE, t("bn3_t_absent"), "TellusMe", ic.ROUGE) else if (!et.connecte) ic.touche(IconesBoitier.Glyphe.SATELLITE, t("bn3_t_horsposte"), "TellusMe", ic.AMBRE) else ic.touche(IconesBoitier.Glyphe.SATELLITE, "OK", "TellusMe", ic.VERT)
            else -> null
        }
    }

    private fun imageSatme(a: ActionBoitier): BufferedImage? {
        val ic = IconesBoitier
        return when (a) {
            ActionBoitier.RIEN -> null
            ActionBoitier.APPELANT_1, ActionBoitier.APPELANT_2, ActionBoitier.APPELANT_3 -> {
                val c = monde.appelants().getOrNull(a.ordinal - ActionBoitier.APPELANT_1.ordinal)
                if (c == null) ic.touche(IconesBoitier.Glyphe.AUCUN, "—", t("bn3_appelant_vide") + " " + (a.ordinal - ActionBoitier.APPELANT_1.ordinal + 1), ic.GRIS, false)
                else {
                    // Blinks while it calls (the picture is drawn again every ~0.4 s): red, then amber; the time it has left with the satellite under the callsign.
                    val allume = (monde.maintenant() / 450L) % 2L == 0L
                    val reste = c.second?.let { "%d:%02d".format(it / 60, it % 60) } ?: t("bn3_appelle")
                    ic.touche(IconesBoitier.Glyphe.AUCUN, c.first, reste, if (allume) ic.ROUGE else ic.AMBRE, true)
                }
            }
            ActionBoitier.SAT_PRECEDENT -> ic.touche(IconesBoitier.Glyphe.PRECEDENT, voisin(-1)?.nom.orEmpty(), t("bn3_prec"), ic.CYAN, liste().isNotEmpty())
            ActionBoitier.SAT_SUIVANT -> ic.touche(IconesBoitier.Glyphe.SUIVANT, voisin(1)?.nom.orEmpty(), t("bn3_suiv"), ic.CYAN, liste().isNotEmpty())
            ActionBoitier.SUIVRE_ARRETER -> {
                val c = choisi()
                if (c != null && monde.suivi() == c.catnum) ic.touche(IconesBoitier.Glyphe.ARRET, t("bn3_arreter"), c.nom, ic.ROUGE)
                else ic.touche(IconesBoitier.Glyphe.LECTURE, t("bn3_suivre"), c?.nom.orEmpty(), ic.VERT, c != null)
            }
            ActionBoitier.PASSAGE -> {
                val p = monde.passage(); val n = monde.maintenant()
                when {
                    monde.suivi() == null || p == null -> ic.touche(IconesBoitier.Glyphe.HORLOGE, "—", t("bn3_passage"), ic.GRIS, false)
                    n in p.aosMs..p.losMs -> ic.touche(IconesBoitier.Glyphe.HORLOGE, hms(p.losMs - n), t("bn3_en_cours") + " " + p.elevMaxDeg + "°", ic.VERT)
                    else -> ic.touche(IconesBoitier.Glyphe.HORLOGE, hms(p.aosMs - n), t("bn3_lever") + " " + p.elevMaxDeg + "°", ic.AMBRE)
                }
            }
            ActionBoitier.ETAT -> {
                val el = monde.elevation(); val p = monde.passage(); val n = monde.maintenant()
                if (monde.suivi() == null || el == null) ic.touche(IconesBoitier.Glyphe.SATELLITE, "—", t("bn3_etat"), ic.GRIS, false)
                else if (el < 0) ic.touche(IconesBoitier.Glyphe.BAS, t("bn3_sous"), t("bn3_horizon"), ic.GRIS, false)
                else {
                    val monte = p == null || n < (p.aosMs + p.losMs) / 2
                    ic.touche(if (monte) IconesBoitier.Glyphe.HAUT else IconesBoitier.Glyphe.BAS, Math.round(el).toInt().toString() + "°", t(if (monte) "bn3_monte" else "bn3_descend"), if (monte) ic.VERT else ic.AMBRE)
                }
            }
            ActionBoitier.RX_MOINS_10 -> ic.touche(IconesBoitier.Glyphe.MOINS, "10 Hz", "RX", ic.CYAN, monde.reposPossible())
            ActionBoitier.RX_PLUS_10 -> ic.touche(IconesBoitier.Glyphe.PLUS, "10 Hz", "RX", ic.CYAN, monde.reposPossible())
            ActionBoitier.RX_MOINS_50 -> ic.touche(IconesBoitier.Glyphe.MOINS, "50 Hz", "RX", ic.CYAN, monde.reposPossible())
            ActionBoitier.RX_PLUS_50 -> ic.touche(IconesBoitier.Glyphe.PLUS, "50 Hz", "RX", ic.CYAN, monde.reposPossible())
            ActionBoitier.RX_ZERO -> {
                val d = monde.decalageRxHz()
                ic.touche(IconesBoitier.Glyphe.ZERO, if (d == null) "—" else (if (d > 0) "+" else "") + d, t("bn3_rx_hz") + " · " + pasRxHz, ic.CYAN, monde.reposPossible())
            }
            else -> null
        }
    }

    /** The waiting screen's next picture, if there is one (the box hears nothing for a still picture). */
    private fun rendAttente(b: BoitierTouches) {
        val c = attente.cadre() ?: return
        b.luminosite(if (c.phase == EcranAttente.Phase.ETEINT || c.phase == EcranAttente.Phase.DESACTIVE) luminosite else c.luminosite)
        c.tuiles.forEachIndexed { i, im -> if (im != null) b.afficher(i, im) else b.efface(i) }
    }

    private fun rend(b: BoitierTouches) {
        for (i in 0 until b.description.touchesEcran) {
            val im = image(i)
            if (im != null) b.afficher(i, im) else b.efface(i)
        }
    }

    private fun hms(ms: Long): String {
        val s = Math.max(0L, ms / 1000)
        return if (s >= 3600) "%dh%02d".format(s / 3600, s / 60 % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** The card's settings (POST); the answer is the state. */
    fun regle(q: Map<String, String>): JSONObject {
        var erreurReseaux: String? = null
        q["reseaux"]?.let { try { reseauxConfiance = ReseauxConfiance.parse(it) } catch (e: ReseauxConfiance.Refus) { erreurReseaux = e.message } }
        q["on"]?.let { actif = it == "1" }
        q["lum"]?.toIntOrNull()?.let { luminosite = it }
        q["pas"]?.toIntOrNull()?.let { pasRxHz = it }
        q["tellus"]?.let { profilTellus = it == "1" }
        q["att"]?.let { attenteActive = it == "1" }
        q["att_anim"]?.let { attenteAnimee = it == "1" }
        q["att_freq"]?.let { attenteFrequence = it }
        q["att_lum"]?.toIntOrNull()?.let { attenteLuminosite = it }
        q["att_dim"]?.toIntOrNull()?.let { attenteAttenueMin = it }
        q["att_off"]?.toIntOrNull()?.let { attenteEteintMin = it }
        q["pas_t"]?.toIntOrNull()?.let { pasTellusHz = it }
        for (i in 0 until 9) {
            q["touche$i"]?.let { ActionBoitier.parId(it)?.let { a -> regleAction(i, a) } }
            q["touchet$i"]?.let { ActionBoitier.parId(it)?.let { a -> regleAction(i, a, true) } }
        }
        return json().also { j -> erreurReseaux?.let { j.put("erreur_reseaux", it) } }
    }

    fun json(): JSONObject {
        val o = JSONObject().put("dispo", dispo)
        if (!dispo) return o.put("message", t("bn3_nd"))
        val d = boitier?.description
        val message = when (etat) {
            "coupe" -> t("bn3_coupe")
            "absent" -> t("bn3_absent")
            "occupe" -> t("bn3_occupe")
            "droits" -> tf("bn3_droits", detail)
            "ouvert" -> tf("bn3_ouvert", d?.nom.orEmpty())
            else -> detail
        }
        return o.put("on", actif).put("etat", etat).put("message", message).put("lum", luminosite).put("pas", pasRxHz)
            .put("appareil", d?.let { JSONObject().put("nom", it.nom).put("ecrans", it.touchesEcran).put("boutons", it.boutons).put("rotatifs", it.rotatifs).put("taille", it.tailleImage) })
            .put("profil", profil()).put("tellus_dispo", tellusMonde != null).put("tellus", profilTellus).put("pas_tellus", pasTellusHz)
            .put("touches", JSONArray((0 until 9).map { JSONObject().put("index", it).put("action", action(it).id) }))
            .put("touches_tellus", JSONArray((0 until 9).map { JSONObject().put("index", it).put("action", action(it, true).id) }))
            .put("actions", JSONArray(ActionBoitier.values().filter { !it.tellus }.map { JSONObject().put("id", it.id).put("nom", t("bn3_a_" + it.id.replace("+", "p").replace("-", "m"))) }))
            .put("actions_tellus", JSONArray(ActionBoitier.values().filter { it.tellus || it == ActionBoitier.RIEN }.map { JSONObject().put("id", it.id).put("nom", t("bn3_a_" + it.id.replace("+", "p").replace("-", "m"))) }))
            .put("reseaux", reseauxConfiance.joinToString(", "))
            .put("att", attenteActive).put("att_anim", attenteAnimee).put("att_freq", attenteFrequence).put("att_lum", attenteLuminosite)
            .put("att_dim", attenteAttenueMin).put("att_off", attenteEteintMin).put("att_phase", attente.phase().name)
            .put("contexte", contexteActif() ?: JSONObject.NULL).put("page", contexteActif()?.let { page(it) + 1 } ?: 0)
            .put("choisi", choisi()?.nom.orEmpty())
            .put("dernier", dernier).put("dernier_ms", dernierMs)
            .put("udev", if (etat == "droits") HidrawLinux.regleUdev() else JSONObject.NULL)
    }
}
