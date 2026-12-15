/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import fr.f4ioz.satcombo.pc.DiffusionSon
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The module « VARA SAT » (off until the operator ticks it): the VARA SAT modem of EA5HVK under Wine, fed with
 * what the QO-100 receiver demodulates, and read on its command port: **reception**, installation, chat in reading (lot 1) and,
 * on the operator's click only, emission (lot 2). Nothing is transmitted: the modem's sound output goes to a virtual card nobody reads, and its `PTT ON`
 * is only noted unless a session is open (see below).
 *
 * **Emission (lot 2).** Only inside a **session** the operator opens by a click ([GardeSessionVara]): « Connecter à… »,
 * « CQ », « Balise » (one CQ frame, no schedule) or « Accepter les appels » (`LISTEN ON`: VARA then answers calls by
 * itself, for the session only). While it is open the modem drives its own PTT (the ARQ acknowledgements) and each
 * `PTT ON` keys the transmit chain ([ChaineVara]: the Pluto, with the band plan, the level guard against the beacons
 * and the journal); STOP, the end of the time, the end of the ARQ session, the modem closing or the link lost end the
 * session and release everything. Nothing is sent by SatMe without a click, no call is answered otherwise.
 *
 * The sound: the receiver the operator chose ([source]: « sdr », the dongle or the Node's, or « carte », the rig's
 * USB card) is copied to the modem's virtual input ([PontSonVara.RX]) by a spy on [DiffusionSon].
 *
 * [simule]: the made-up modem ([SimulateurVara]) instead of Wine and VARA: the demonstration, and the tests.
 */
class VaraSatPc(
    dossier: File,
    private val stockage: Stockage,
    private val indicatif: () -> String,
    private val diffusion: DiffusionSon? = null,
    private val sys: SystemeVara = SystemeReel(),
    private val serveurSon: ServeurSon = ServeurSonReel(),
    private val simule: () -> Boolean = { false },
    /** The demonstration (`--demo`): the made-up modem then has a made-up correspondent who answers a call. */
    private val demo: () -> Boolean = { false },
    private val horloge: () -> Long = System::currentTimeMillis,
    /** The transmit chain the modem's PTT keys during a session (null: no emission possible here). */
    private val chaine: ChaineVara? = null,
    /** « émission par le réseau autorisée » (Réglages › Émission, this PC only): a remote click may open a session. */
    private val reseauAutorise: () -> Boolean = { false },
    val pont: PontSonVara = PontSonVara(serveurSon),
    val garde: GardeSessionVara = GardeSessionVara(horloge),
    /** Where the files received are kept (SatMe's settings folder: `vara-sat/recus`). */
    val recus: File = File(dossier, "recus"),
    /** What « HELLO » says of this program's version (TM1). */
    private val versionLogiciel: String = "pc",
    /** Winlink mail's folders (SatMe's settings folder: `vara-sat/winlink`). */
    winlink: File = File(dossier, "winlink"),
) {
    /** Winlink mail: folders, gateway, password ([CourrierWinlink]); its exchange is a session like the others ([connecteWinlink]). */
    val courrier = CourrierWinlink(winlink, stockage, horloge)
    val install = InstallVara(dossier, sys, horloge = horloge)
    @Volatile var lien: LienVara? = null; private set
    @Volatile private var faux: SimulateurVara? = null
    /** The made-up modem, when [simule] (the tests join two of them). */
    internal val simulateur: SimulateurVara? get() = faux
    @Volatile var message = ""; private set
    @Volatile private var demarrage = false
    @Volatile private var ticLance = false

    /** Something heard: a CQ, a link, a call being decoded. */
    class Entendu(val ms: Long, val genre: String, val station: String, val texte: String) {
        fun json(): JSONObject = JSONObject().put("ms", ms).put("genre", genre).put("station", station).put("texte", texte)
    }
    private val entendus = ArrayDeque<Entendu>()
    private val chat = ArrayDeque<JSONObject>()
    /** The conversation of the full page (/vara-sat): « tx » what the operator wrote, « rx » what the linked station sent, « etat » what happened. */
    private val dialogue = ArrayDeque<JSONObject>()
    /** The waterfall of the full page: the spectrum of the sound given to the modem. */
    val spectre = SpectreVara()

    /** Where the receiver's sound comes from: « sdr » or « carte ». */
    var source: String
        get() = stockage.getString("vara_source", "sdr").takeIf { it in setOf("sdr", "carte") } ?: "sdr"
        set(v) { if (v in setOf("sdr", "carte")) { stockage.edit().putString("vara_source", v).apply(); abonne.source = v } }
    var port: Int
        get() = stockage.getInt("vara_sat_port", PORT_SAT).coerceIn(1024, 65_000)
        set(v) { stockage.edit().putInt("vara_sat_port", v.coerceIn(1024, 65_000)).apply() }

    private val abonne = DiffusionSon.Abonne("sdr") { pcm, n, rate -> if (pont.ouvert || lien?.ouvert == true) { if (!demo()) pont.recoit16(pcm, n, rate); spectre.recoit(pcm, n, rate) } }

    init { abonne.source = source }

    private fun note(m: String) { message = m; install.note(m) }
    /** Null when [p] (and the data port after it) can be taken on this PC; else what holds it, in plain words. */
    private fun portOccupe(p: Int): String? {
        for (q in listOf(p, p + 1)) {
            val libre = runCatching { java.net.ServerSocket().use { it.reuseAddress = true; it.bind(java.net.InetSocketAddress("0.0.0.0", q)) }; true }.getOrDefault(false)
            if (!libre) return "Le port $q est déjà pris par un autre programme (le modem de TellusMe ?) : VARA SAT ne pourrait pas l'ouvrir."
        }
        return null
    }
    private fun ajoute(e: Entendu) = synchronized(entendus) { entendus.addFirst(e); while (entendus.size > 60) entendus.removeLast() }
    /** A line of the conversation ([sens]: « tx », « rx » or « etat »). */
    private fun dit(sens: String, texte: String, de: String = "") = synchronized(dialogue) {
        dialogue.addLast(JSONObject().put("ms", horloge()).put("sens", sens).put("de", de).put("texte", texte.take(TEXTE_MAX)))
        while (dialogue.size > 300) dialogue.removeFirst()
    }
    /** The other station of the link (the one that is not this station), or "". */
    private fun autre(l: LienVara? = lien): String = l?.liaison?.let { if (it.source.equals(indicatif().trim(), true)) it.destination else it.source }.orEmpty()

    // ------------------------------------------------------------------ the installation
    fun etape(): String? = install.prepare()

    fun choisisArchive(chemin: String): String? {
        val f = File(chemin.trim())
        if (!f.isFile || !InstallVara.estArchive(f.name)) return "ce n'est pas l'archive « VARA SAT … setup.zip »"
        install.archiveChoisie = f
        return null
    }

    // ------------------------------------------------------------------ the modem
    /** Starts the modem and opens the link, in the background; null when started. */
    @Synchronized fun demarre(): String? {
        if (demarrage || lien?.ouvert == true) return "déjà en marche"
        if (indicatif().isBlank()) return "indicatif manquant : le donner dans Réglages › Station"
        val faux = simule()
        if (!faux && install.etape() != "pret") return "VARA SAT n'est pas installé : suivre l'assistant"
        // The demonstration touches no sound card of this PC (the station's own VARA SAT may be using the virtual ones).
        if (!demo()) pont.prepare()?.let { return it }
        demarrage = true
        message = "démarrage du modem…"
        Thread({
            try {
                var p = port
                if (faux) { this.faux?.close(); this.faux = SimulateurVara(1_200, correspondant = demo()).also { p = it.port } }
                else {
                    // The port must be free before the modem starts: another program on it (TellusMe's modem) is said, not talked to.
                    portOccupe(p)?.let { note(it); return@Thread }
                    install.lance(PontSonVara.ENTREE, PontSonVara.TX, p)?.let { note(it); return@Thread }
                }
                // The modem takes a while to open its port: the real link is tried again, never a probe
                // (closing a probe connection on the command port may make VARA quit).
                val fin = horloge() + 60_000L
                val l = LienVara("127.0.0.1", p, indicatif().trim().uppercase(), horloge)
                var err: String? = "pas encore"
                while (horloge() < fin && err != null) {
                    err = l.ouvre()
                    if (err != null) { if (!faux && !install.enMarche()) break; Thread.sleep(1_000) }
                }
                if (err != null) { note(err); if (!faux) install.arrete(); return@Thread }
                // The one answering must be VARA SAT: its VERSION says so (« VARA SAT v4.4.5 »).
                if (!faux) {
                    val finV = horloge() + 5_000L
                    while (l.version.isEmpty() && horloge() < finV) Thread.sleep(100)
                    val v = l.version
                    if (v.isNotEmpty() && !modemSat(v)) { runCatching { l.ferme() }; note("Un autre modem répond sur le port $p (« $v ») : ce n'est pas VARA SAT. Arrête l'autre (TellusMe ?) ou change le port."); install.arrete(); return@Thread }
                }
                branche(l)
                lien = l
                if (!ticLance) { ticLance = true; Thread({ while (true) { runCatching { tic() }; Thread.sleep(250) } }, "satme-vara-tic").apply { isDaemon = true; start() } }
                diffusion?.espionne(abonne)
                message = "modem en marche"
            } finally { demarrage = false }
        }, "satme-vara-demarre").apply { isDaemon = true; start() }
        return null
    }

    private fun branche(l: LienVara) {
        l.surPtt = { on -> pttDuModem(on) }
        l.surCq = { s -> ajoute(Entendu(horloge(), "CQ", s, "CQ")) }
        l.surLiaison = { c ->
            // A new link: TM1 is asked again (the other station may not speak it); a link ended stops what was coming or going.
            decodeur = Tm1.Decodeur(); pairTm1 = null; bonjourDit = false
            if (c == null) for (f in boite.tous()) if (f.etat == "cours") { f.etat = "arret"; boite.touche() }
            if (c != null && modeSession == "winlink" && garde.ouverte) demarreB2f(l)
            if (c == null) fluxB2f?.close()
            if (c != null) { aEuLiaison = true; ajoute(Entendu(horloge(), "LIAISON", c.source, "${c.source} ↔ ${c.destination}")); dit("etat", "liaison établie : ${c.source} ↔ ${c.destination}") }
            else {
                ajoute(Entendu(horloge(), "FIN", "", "liaison terminée")); dit("etat", "liaison terminée")
                // The ARQ session is over: everything is closed (a session opened to listen only goes on until its end).
                if (garde.ouverte && modeSession != "ecoute") finSession("session ARQ terminée")
                else if (garde.ouverte) runCatching { chaine?.relache("liaison terminée") }
            }
        }
        // A Winlink session's bytes go to its B2F exchange; else they are text, or TM1.
        l.surOctets = { b, n -> val f = fluxB2f; if (f != null) f.recoit(b, n) else for (e in decodeur.recoit(b, n)) recoitTm1(l, e) }
        l.surFin = { ajoute(Entendu(horloge(), "MODEM", "", "liaison au modem fermée")); finSession("modem fermé") }
    }

    /** A line of text from the linked station: the card's chat, the page's bubble. */
    private fun ligneRecue(t: String) {
        val de = autre()
        synchronized(chat) { chat.addLast(JSONObject().put("ms", horloge()).put("texte", t.take(TEXTE_MAX)).put("de", de)); while (chat.size > 200) chat.removeFirst() }
        dit("rx", t, de)
    }

    /** Stops everything: the link first (closing the port ends VARA), then the modem, the sound. */
    @Synchronized fun arrete() {
        finSession("arrêt de SatMe ou du modem")
        diffusion?.desespionne(abonne)
        lien?.ferme(); lien = null
        install.arrete()
        faux?.close(); faux = null
        pont.ferme()
        message = "arrêté"
    }

    val enMarche: Boolean get() = demarrage || lien?.ouvert == true || install.enMarche()

    // ------------------------------------------------------------------ the emission session
    /** What the session was opened for: « connecte », « cq », « balise » or « ecoute ». */
    @Volatile private var modeSession = ""
    @Volatile private var appelSession = ""
    @Volatile private var distantSession = false
    @Volatile private var adresseSession = ""
    @Volatile private var confirmeSession = false
    @Volatile private var accepteAppels = false
    @Volatile private var aEuLiaison = false
    @Volatile private var cleSansLiaisonMs = 0L
    @Volatile private var fermetureProgrammeeMs = 0L
    @Volatile private var cle = false
    @Volatile private var sessionOuverteMs = 0L

    val emet: Boolean get() = chaine?.emet == true

    /** Is a session open now? */
    val sessionOuverte: Boolean get() = garde.ouverte

    /**
     * Opens a session on the operator's click: [mode] « connecte » ([appel] the station to call), « cq », « balise » or « ecoute ».
     * [distant]: the click comes from another machine (only with « émission par le réseau autorisée »). Null when open, else why not.
     */
    @Synchronized fun ouvreSession(mode: String, appel: String, distant: Boolean, adresse: String, confirme: Boolean, dureeMs: Long = garde.dureeDefautMs): String? {
        val ch = chaine ?: return "pas de chaîne d'émission ici"
        if (distant && !reseauAutorise()) return "émission par le réseau non autorisée (Réglages › Émission, sur le PC de la station)"
        val moi = indicatif().trim().uppercase()
        if (moi.isBlank()) return "indicatif manquant : le donner dans Réglages › Station"
        val l = lien?.takeIf { it.ouvert } ?: return "le modem n'est pas en marche"
        val a = appel.trim().uppercase()
        val commande = when (mode) {
            "connecte" -> if (!APPEL.matches(a)) return "indicatif de la station à appeler illisible" else "CONNECT $moi $a"
            // A Winlink gateway (RMS) the operator chose: the same call, then the B2F exchange once linked.
            "winlink" -> if (!APPEL.matches(a)) return "indicatif de la passerelle Winlink illisible" else if (!courrier.mdpEnregistre) return "mot de passe Winlink à enregistrer d'abord (onglet Winlink)" else "CONNECT $moi $a"
            "cq", "balise" -> "CQFRAME $moi"
            "ecoute" -> "LISTEN ON"
            else -> return "geste inconnu"
        }
        if (garde.ouverte) return "une session est déjà ouverte : STOP d'abord"
        ch.refus()?.let { return it }
        ch.prepare()?.let { return it }
        garde.ouvre(GardeSessionVara.Geste.CLIC, mode + (if (a.isNotEmpty() && (mode == "connecte" || mode == "winlink")) " " + a else ""), dureeMs)?.let { return it }
        modeSession = mode; appelSession = a; distantSession = distant; adresseSession = adresse; confirmeSession = confirme
        accepteAppels = false; aEuLiaison = false; fermetureProgrammeeMs = 0L; sessionOuverteMs = horloge(); cleSansLiaisonMs = 0L
        ajoute(Entendu(horloge(), "SESSION", "", "session ouverte (" + garde.quoi + ", " + garde.restantMs() / 60_000 + " min)"))
        dit("etat", "session ouverte : " + garde.quoi)
        val err = l.envoieEmission(commande)
        if (err != null) { finSession("commande refusée : $err"); return err }
        if (mode == "ecoute") accepteAppels = true
        return null
    }

    fun prolonge(): String? = garde.prolonge(GardeSessionVara.Geste.CLIC)

    /** « +10 min » of the full page: [ajoutMs] more than what is left, on a click (never beyond the guard's maximum). */
    fun prolongeDe(ajoutMs: Long): String? = garde.prolonge(GardeSessionVara.Geste.CLIC, garde.restantMs() + ajoutMs.coerceIn(60_000L, garde.dureeMaxMs))

    /** Why the operator cannot write to the linked station now, or null: a session he opened, and a link made. */
    fun pourquoiPasDeTexte(): String? {
        val l = lien
        return when {
            l == null || !l.ouvert -> "le modem n'est pas en marche"
            !garde.ouverte -> "aucune session ouverte : « Connecter à… » ou « Accepter les appels » d'abord"
            modeSession == "winlink" -> "session Winlink en cours : la passerelle n'attend que du B2F"
            l.liaison == null -> "pas encore de liaison : le texte part une fois la station reliée"
            else -> null
        }
    }

    /**
     * A line of text to the linked station, on the operator's click (the page's « Envoyer »): only inside a session he opened, in a
     * link made; it goes by the modem's data port, which sends it on its next turn (its PTT still followed by the session's guard).
     */
    fun ditTexte(texte: String): String? {
        val t = texte.replace(Regex("[\\r\\n]+"), " ").trim().take(TEXTE_MAX)
        if (t.isEmpty()) return "rien à envoyer"
        pourquoiPasDeTexte()?.let { return it }
        lien!!.ecrisTexte(t + "\r")?.let { return it }
        dit("tx", t, indicatif().trim().uppercase())
        return null
    }

    /** STOP, from anyone, at any time: the PTT released, the modem told to stop, the session closed. */
    fun stop(raison: String = "STOP") = finSession(raison)

    @Synchronized private fun finSession(raison: String) {
        val ouverte = garde.ferme(raison)
        fluxB2f?.close()
        // The chain first: nothing may stay keyed whatever the modem does next.
        runCatching { chaine?.relache(raison) }
        cle = false
        if (ouverte || accepteAppels || lien?.liaison != null) {
            val l = lien
            if (l?.ouvert == true) {
                // These stop things (the modem leaves the air, hangs up, no longer answers calls); none of them calls or answers.
                l.envoieEmission("ABORT"); l.envoieEmission("CLEANTXBUFFER")
                if (l.liaison != null) l.envoieEmission("DISCONNECT")
                l.envoieEmission("LISTEN OFF")
            }
        }
        accepteAppels = false
        if (ouverte) { ajoute(Entendu(horloge(), "SESSION", "", "session fermée : $raison")); dit("etat", "session fermée : $raison") }
    }

    /** The modem's PTT line: followed only inside a session, by keying the transmit chain. */
    private fun pttDuModem(on: Boolean) {
        if (!on) {
            if (cle) { cle = false; runCatching { chaine?.relache("PTT du modem relâché") } }
            if (garde.ouverte && modeSession in setOf("cq", "balise") && !aEuLiaison) fermetureProgrammeeMs = horloge() + 4_000L
            return
        }
        val ch = chaine
        val refus = garde.pttAutorise() ?: if (ch == null) "pas de chaîne d'émission" else null
        if (refus != null) {
            ajoute(Entendu(horloge(), "PTT", "", "le modem demande l'émission : refusé ($refus)"))
            // The modem is told to stop asking; nothing was keyed.
            runCatching { lien?.envoieEmission("ABORT") }
            return
        }
        fermetureProgrammeeMs = 0L
        val err = ch!!.appuie(distantSession, adresseSession, confirmeSession)
        if (err != null) {
            ajoute(Entendu(horloge(), "PTT", "", "émission refusée par la chaîne : $err"))
            finSession("chaîne : $err")
            return
        }
        cle = true
    }

    /** A few times a second: the session's end, the watchdog, the chain cutting out, the modem going quiet. */
    fun tic() {
        garde.tic()?.let { finSession(it) }
        if (!garde.ouverte) { if (cle || chaine?.emet == true) finSession("plus de session : PTT relâché"); return }
        val l = lien
        if (l == null || !l.ouvert) { finSession("modem fermé"); return }
        if (cle) {
            if (chaine?.emet != true) { finSession("la chaîne d'émission s'est coupée (garde de niveau, minuterie, LEILA…)"); return }
            chaine?.vie()
        }
        if (fermetureProgrammeeMs > 0 && horloge() >= fermetureProgrammeeMs && l.liaison == null && !l.enAttente) { finSession("trame envoyée, pas de liaison"); return }
        if ((modeSession == "connecte" || modeSession == "winlink") && !aEuLiaison && horloge() - sessionOuverteMs > ATTENTE_LIAISON_MS) { finSession("pas de liaison après ${ATTENTE_LIAISON_MS / 1000} s"); return }
        if (horloge() - l.vivantMs > SILENCE_MODEM_MS) finSession("le modem ne donne plus signe de vie")
    }

    private fun emissionJson(): JSONObject {
        val ch = chaine ?: return JSONObject().put("disponible", false).put("pourquoi", "pas de chaîne d'émission ici")
        val o = JSONObject().put("disponible", true).put("emet", ch.emet).put("cle", cle)
            .put("session", JSONObject().put("ouverte", garde.ouverte).put("quoi", garde.quoi).put("restantS", garde.restantMs() / 1000)
                .put("accepte", accepteAppels).put("liaison", aEuLiaison).put("raison", garde.raison)
                .put("dureeMin", garde.dureeDefautMs / 60_000).put("maxMin", garde.dureeMaxMs / 60_000))
            .put("chaine", ch.etat())
        if (!garde.ouverte && lien?.ouvert == true) o.put("refus", ch.refus() ?: "")
        return o
    }

    // ------------------------------------------------------------------ files and pictures (TM1, TransfertVara.kt: TellusMe's format, the same on both sides)
    @Volatile private var decodeur = Tm1.Decodeur()
    val boite = BoiteVara(horloge)
    /** What the linked station said it is (« TellusMe 2026.11 », « SatMe pc »), null while it has not said it speaks TM1. */
    @Volatile var pairTm1: String? = null; private set
    @Volatile private var bonjourDit = false
    /** A short wait between two blocks (the modem's « BUFFER » report needs a moment to come). */
    internal var pauseBlocMs = 150L
    internal var attenteBonjourMs = ATTENTE_BONJOUR_MS

    private fun recoitTm1(l: LienVara, e: Tm1.Evenement) {
        when (e) {
            is Tm1.Evenement.Texte -> ligneRecue(e.texte)
            is Tm1.Evenement.Bonjour -> {
                pairTm1 = "${e.logiciel} ${e.version}"
                dit("etat", "la station reliée est un ${e.logiciel} : fichiers et images possibles")
                // Answered once, inside the session already open (the modem transmits for this link anyway).
                if (!bonjourDit && garde.ouverte) { bonjourDit = true; l.ecrisOctets(Tm1.bonjour(versionLogiciel)) }
            }
            else -> {
                if (e is Tm1.Evenement.Debut) dit("etat", "réception de ${e.nom} (${e.taille} octets)")
                val reponse = boite.recoit(e, autre(l))
                if (reponse != null && garde.ouverte) l.ecrisOctets(reponse)
                if (e is Tm1.Evenement.Bloc) boite.trouve(e.id, "rx")?.takeIf { it.etat != "cours" }?.let { f ->
                    if (f.etat == "ok") range(f)
                    dit("etat", if (f.etat == "ok") "${f.nom} reçu, vérifié" else "${f.nom} : réception abandonnée (contrôle faux)")
                }
                if (e is Tm1.Evenement.Verdict) boite.trouve(e.id, "tx")?.let { dit("etat", if (e.ok) "${it.nom} : bien reçu par ${it.pair}" else "${it.nom} : arrivé abîmé chez ${it.pair}") }
                if (e is Tm1.Evenement.Arret) boite.trouve(e.id)?.let { dit("etat", "${it.nom} : arrêté par ${it.pair}") }
            }
        }
    }

    /** A file received whole and checked: kept in [recus], under a name of its own (never a path the other station chose). */
    private fun range(f: FichierVara) = runCatching {
        recus.mkdirs()
        val base = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + "-" + f.pair.filter { it.isLetterOrDigit() } + "-"
        var nom = base + Tm1.propre(f.nom); var k = 2
        while (File(recus, nom).exists()) nom = base + (k++) + "-" + Tm1.propre(f.nom)
        File(recus, nom).writeBytes(f.octets.copyOf(f.fait))
        fichiersRanges[f.id] = nom
    }
    private val fichiersRanges = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * A file or a picture to the linked station, on the operator's click: only in a session he opened, the link made. A picture goes
     * as a progressive JPEG ([jpegProgressif]); the other station must speak TM1 (asked once, « HELLO », before the first file only:
     * a station that is neither SatMe nor TellusMe never gets a TM1 frame it did not ask for, but that one line).
     */
    fun envoieFichier(nom: String, octets: ByteArray): String? {
        pourquoiPasDeTexte()?.let { return it }
        val l = lien!!
        if (octets.isEmpty()) return "fichier vide"
        if (boite.tous().any { it.sens == "tx" && it.etat == "cours" && it.fait < it.taille }) return "un envoi est déjà en cours"
        val image = jpegProgressif(octets)
        val corps = image ?: octets
        if (corps.size > ENVOI_MAX) return "trop gros : ${(corps.size + 1023) / 1024} ko (au plus ${ENVOI_MAX / 1024} ko par cette liaison)"
        val propre = Tm1.propre(nom).let { if (image != null) it.substringBeforeLast('.') + ".jpg" else it }
        val f = FichierVara(java.lang.Long.toString(horloge() % 1_679_616L, 36).padStart(4, '0'), propre, corps.size, Tm1.crc(corps), image != null, "tx", horloge(), autre(l))
        System.arraycopy(corps, 0, f.octets, 0, corps.size)
        boite.ajoute(f)
        dit("tx", "📎 ${f.nom} (${f.taille} octets)", indicatif().trim().uppercase())
        Thread({ runCatching { envoie(l, f) }.onFailure { f.etat = "arret"; boite.touche() } }, "satme-vara-envoi").apply { isDaemon = true; start() }
        return null
    }

    private fun envoie(l: LienVara, f: FichierVara) {
        fun tient() = garde.ouverte && l.ouvert && l.liaison != null && f.etat == "cours"
        fun abandonne(pourquoi: String) { if (f.etat == "cours") f.etat = "arret"; if (l.liaison != null && garde.ouverte) l.ecrisOctets(Tm1.arret(f.id)); boite.touche(); dit("etat", "${f.nom} : envoi arrêté ($pourquoi)") }
        if (pairTm1 == null) {
            if (!bonjourDit) { bonjourDit = true; l.ecrisOctets(Tm1.bonjour(versionLogiciel)) }
            val fin = horloge() + attenteBonjourMs
            val finReelle = System.currentTimeMillis() + attenteBonjourMs
            while (pairTm1 == null && tient() && horloge() < fin && System.currentTimeMillis() < finReelle) Thread.sleep(100)
            if (pairTm1 == null) { f.etat = "arret"; boite.touche(); dit("etat", "${f.nom} non envoyé : la station reliée n'a pas répondu comme un SatMe ou un TellusMe"); return }
        }
        l.ecrisOctets(Tm1.debut(f.id, f.octets, f.image, f.nom))?.let { return abandonne(it) }
        var o = 0
        while (o < f.taille) {
            // The modem's own buffer is kept short: the transfer can be stopped, and stops with the session.
            var attente = 0
            while (l.tampon > TAMPON_PLEIN && tient() && attente < 600) { Thread.sleep(200); attente++ }
            if (!tient()) return abandonne(if (f.etat != "cours") "à votre demande" else "liaison ou session terminée")
            val n = minOf(Tm1.BLOC, f.taille - o)
            l.ecrisOctets(Tm1.bloc(f.id, o, f.octets, o, n))?.let { return abandonne(it) }
            o += n; f.fait = o; boite.touche()
            Thread.sleep(pauseBlocMs)
        }
    }

    /** Stops a transfer under way (ours, or one coming in): the other station is told while the session is open. */
    fun arreteFichier(id: String): String? {
        val f = boite.trouve(id)?.takeIf { it.etat == "cours" } ?: return "aucun transfert de ce nom en cours"
        f.etat = "arret"; boite.touche()
        if (f.sens == "rx") lien?.takeIf { it.ouvert && it.liaison != null && garde.ouverte }?.ecrisOctets(Tm1.arret(f.id))
        return null
    }

    /** What is there of a file (a picture shows while it comes): its type, its bytes, its name; null when unknown. */
    fun fichier(id: String): Triple<String, ByteArray, String>? {
        val f = boite.trouve(id) ?: return null
        val n = if (f.sens == "tx") f.taille else f.fait
        return Triple(if (f.image) "image/jpeg" else "application/octet-stream", f.octets.copyOf(n), f.nom)
    }

    // ------------------------------------------------------------------ Winlink mail (B2F, B2f.kt), a session opened by the operator's click
    @Volatile private var fluxB2f: FluxB2f? = null
    @Volatile var b2fEnCours = false; private set
    @Volatile var b2fResultat = ""; private set
    private val journalB2f = ArrayDeque<String>()
    private fun noteB2f(l: String) = synchronized(journalB2f) { journalB2f.addLast(java.time.LocalTime.now().withNano(0).toString() + " " + l.take(160)); while (journalB2f.size > 200) journalB2f.removeFirst() }

    /** The operator's click: a session towards the gateway he chose ([CourrierWinlink.passerelle], or [appel]); no other way in. */
    fun connecteWinlink(appel: String, distant: Boolean, adresse: String, confirme: Boolean): String? {
        val p = appel.trim().uppercase().ifEmpty { courrier.passerelle }
        if (p.isEmpty()) return "choisir d'abord la passerelle Winlink (son indicatif)"
        if (b2fEnCours) return "un échange Winlink est déjà en cours"
        synchronized(journalB2f) { journalB2f.clear() }
        noteB2f("appel de la passerelle $p")
        return ouvreSession("winlink", p, distant, adresse, confirme)
    }

    /** The link to the gateway is made: the B2F exchange runs on its own thread, then the link is ended (DISCONNECT). */
    private fun demarreB2f(l: LienVara) {
        if (b2fEnCours) return
        val flux = FluxB2f(); fluxB2f = flux; b2fEnCours = true; b2fResultat = ""
        val moi = indicatif().trim().uppercase(); val cible = appelSession
        val sortie = object : java.io.OutputStream() {
            private val t = java.io.ByteArrayOutputStream()
            override fun write(b: Int) { t.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) { t.write(b, off, len) }
            override fun flush() { if (t.size() > 0) { val o = t.toByteArray(); t.reset(); if (!garde.ouverte) throw java.io.IOException("session fermée"); l.ecrisOctets(o)?.let { throw java.io.IOException(it) } } }
        }
        dit("etat", "Winlink : échange B2F avec $cible")
        Thread({
            val r = runCatching {
                SessionB2f(moi, cible, { courrier.mdp() }, flux, sortie, courrier.boiteEnvoi(), courrier::dejaRecu,
                    { m -> courrier.recu(m); dit("etat", "Winlink : reçu « ${m.sujet} » de ${m.de}") },
                    { mid -> courrier.envoye(mid) }, ::noteB2f, "SatMe-$versionLogiciel").deroule()
            }.getOrElse { it.message ?: "erreur" }
            b2fResultat = r ?: "échange terminé"
            noteB2f(if (r == null) "échange terminé" else "échange interrompu : $r")
            dit("etat", "Winlink : " + b2fResultat)
            fluxB2f = null; b2fEnCours = false
            // The exchange is over: the link is ended (DISCONNECT stops things; the session then closes with the link).
            if (l.liaison != null) runCatching { l.envoieEmission("DISCONNECT") }
        }, "satme-vara-b2f").apply { isDaemon = true; start() }
    }

    private fun winlinkJson(): JSONObject = courrier.json().put("enCours", b2fEnCours).put("resultat", b2fResultat)
        .put("journal", JSONArray(synchronized(journalB2f) { journalB2f.toList() }))
        .put("session", garde.ouverte && modeSession == "winlink")

    /** The routes of Winlink mail (everything but the connection keeps to this PC's files and settings). */
    private fun sertWinlink(chemin: String, q: Map<String, String>, corps: () -> ByteArray?): String? = when (chemin) {
        // The password: in the request's body, never in its address; kept, never given back.
        "/api/vara/winlink/compte" -> corps().let { b -> if (b == null) "mot de passe manquant" else courrier.regleMdp(parametres(String(b, Charsets.UTF_8))["mdp"]) }
        "/api/vara/winlink/oublie" -> { courrier.oublieMdp(); null }
        "/api/vara/winlink/passerelle" -> courrier.reglePasserelle(q["indicatif"], q["khz"])
        "/api/vara/winlink/depose" -> {
            val o = corps()?.let { b -> runCatching { JSONObject(String(b, Charsets.UTF_8)) }.getOrNull() }
            if (o == null) "message illisible ou trop gros (pièce jointe : au plus ${CourrierWinlink.PIECE_MAX / 1024} ko)"
            else {
                val piece = o.optJSONObject("piece")?.let { p -> runCatching { p.getString("nom") to java.util.Base64.getDecoder().decode(p.getString("b64")) }.getOrNull() }
                courrier.depose(indicatif().trim().uppercase(), o.optString("a"), o.optString("sujet"), o.optString("texte"), piece).second
            }
        }
        "/api/vara/winlink/efface" -> courrier.efface(q["mid"].orEmpty())
        else -> "inconnu"
    }

    private fun parametres(s: String): Map<String, String> = s.split('&').filter { '=' in it }.associate {
        java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    /** A Winlink message of a folder, read in full (its attachments' names), or one attachment's bytes. */
    fun messageWinlink(dossier: String, mid: String): JSONObject = courrier.message(dossier, mid)?.let { courrier.detail(it).put("ok", true) } ?: JSONObject().put("ok", false).put("erreur", "message inconnu")
    fun pieceWinlink(dossier: String, mid: String, n: Int): Pair<String, ByteArray>? = courrier.message(dossier, mid)?.fichiers?.getOrNull(n)

    // ------------------------------------------------------------------ the page
    fun json(): JSONObject {
        val l = lien
        return JSONObject().put("ok", true).put("indicatif", indicatif().trim().uppercase()).put("simule", simule())
            .put("source", source).put("port", port).put("message", message).put("demarrage", demarrage)
            .put("installation", install.json())
            .put("modem", l?.json() ?: JSONObject.NULL)
            .put("audio", JSONObject().put("ouvert", pont.ouvert).put("blocs", pont.blocs).put("erreur", pont.erreur))
            .put("entendus", JSONArray(synchronized(entendus) { entendus.map { it.json() } }))
            .put("chat", JSONArray(synchronized(chat) { chat.toList() }))
            .put("dialogue", JSONArray(synchronized(dialogue) { dialogue.toList() }))
            .put("texte", JSONObject().put("possible", pourquoiPasDeTexte() == null).put("pourquoi", pourquoiPasDeTexte() ?: "").put("max", TEXTE_MAX))
            .put("autre", autre(l))
            .put("fichiers", JSONArray(boite.tous().map { f -> f.json().also { o -> fichiersRanges[f.id]?.takeIf { f.sens == "rx" }?.let { o.put("range", it) } } }))
            .put("winlink", winlinkJson())
            .put("tm1", pairTm1 ?: JSONObject.NULL).put("envoiMax", ENVOI_MAX).put("recus", recus.path)
            .put("emission", emissionJson())
    }

    /** The routes of the card (the server calls this for « /api/vara… »). A GET reads; a POST acts, never an emission in this lot. */
    fun sert(chemin: String, methode: String, q: Map<String, String>, distant: Boolean = false, adresse: String = "", corps: () -> ByteArray? = { null }): JSONObject {
        if (chemin == "/api/vara" && methode == "GET") return json()
        if (chemin == "/api/vara/winlink/message" && methode == "GET") return messageWinlink(q["d"].orEmpty(), q["mid"].orEmpty())
        if (chemin == "/api/vara/spectre" && methode == "GET") return spectre.json(simule() && lien?.ouvert == true, lien?.occupe == true || lien?.ptt == true)
        if (methode != "POST") return JSONObject().put("ok", false).put("erreur", "inconnu")
        val err: String? = when (chemin) {
            "/api/vara/etape" -> etape()
            "/api/vara/archive" -> choisisArchive(q["chemin"].orEmpty())
            "/api/vara/demarre" -> demarre()
            "/api/vara/arrete" -> { arrete(); null }
            "/api/vara/source" -> q["v"]?.takeIf { it == "sdr" || it == "carte" }.let { if (it == null) "source inconnue" else { source = it; null } }
            // The emission: a click each (the page calls them from onclick only; the guard test reads it).
            "/api/vara/session/ouvre" -> ouvreSession(q["mode"].orEmpty(), q["appel"].orEmpty(), distant, adresse, q["confirme"] == "1")
            "/api/vara/session/prolonge" -> q["min"]?.toLongOrNull().let { if (it != null) prolongeDe(it * 60_000L) else prolonge() }
            // A line to the linked station: inside the session the operator opened, the link made (the full page's « Envoyer »).
            "/api/vara/texte" -> ditTexte(q["t"].orEmpty())
            // A file to the linked station (its bytes in the request's body): the same conditions as the text.
            "/api/vara/fichier/envoie" -> pourquoiPasDeTexte() ?: corps().let { b -> if (b == null) "fichier trop gros ou coupé (au plus ${CORPS_MAX / 1024} ko avant réduction)" else envoieFichier(q["nom"].orEmpty(), b) }
            "/api/vara/fichier/stop" -> arreteFichier(q["id"].orEmpty())
            // Winlink: one click opens a session towards the gateway; the rest keeps to this PC.
            "/api/vara/winlink/connecte" -> connecteWinlink(q["passerelle"].orEmpty(), distant, adresse, q["confirme"] == "1")
            "/api/vara/winlink/compte", "/api/vara/winlink/oublie", "/api/vara/winlink/passerelle", "/api/vara/winlink/depose", "/api/vara/winlink/efface" -> sertWinlink(chemin, q, corps)
            "/api/vara/session/stop" -> { stop(); null }
            else -> "inconnu"
        }
        return if (err == null) JSONObject().put("ok", true) else JSONObject().put("ok", false).put("erreur", err)
    }

    companion object {
        /** VARA SAT's own command port (data on the next): 8300/8301 stay TellusMe's modem's. */
        const val PORT_SAT = 8400
        /** The modem answering is VARA SAT (« VARA SAT v4.4.5 »), not VARA HF or another modem on the same port. */
        fun modemSat(version: String): Boolean = version.uppercase().contains("SAT")

        private val APPEL = Regex("[A-Z0-9]{3,7}(-(1[0-5]|[1-9]|T|R|X|L))?")
        const val ATTENTE_LIAISON_MS = 120_000L
        const val SILENCE_MODEM_MS = 150_000L
        const val TEXTE_MAX = 400
        /** What one file may weigh on this link, once a picture is made a progressive JPEG (TellusMe's limit too). */
        const val ENVOI_MAX = 45 * 1024
        /** What the page may hand over before that (a picture the page could not make small). */
        const val CORPS_MAX = 4L * 1024 * 1024
        const val ATTENTE_BONJOUR_MS = 60_000L
        const val TAMPON_PLEIN = 1_024
        /** The routes that never transmit (the guard tests call them all). */
        val ROUTES = listOf("/api/vara", "/api/vara/spectre", "/api/vara/etape", "/api/vara/archive", "/api/vara/demarre", "/api/vara/arrete", "/api/vara/source", "/api/vara/session/stop", "/api/vara/fichier/stop",
            "/api/vara/winlink/message", "/api/vara/winlink/compte", "/api/vara/winlink/oublie", "/api/vara/winlink/passerelle", "/api/vara/winlink/depose", "/api/vara/winlink/efface")
        /** The routes that open or lengthen a session, or give the modem something to send in it: a click each, from the pages' onclick only. */
        val ROUTES_EMISSION = listOf("/api/vara/session/ouvre", "/api/vara/session/prolonge", "/api/vara/texte", "/api/vara/fichier/envoie", "/api/vara/winlink/connecte")
    }
}
