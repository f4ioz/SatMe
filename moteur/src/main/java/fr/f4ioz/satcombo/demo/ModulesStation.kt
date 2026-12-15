/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.plateforme.Stockage

/**
 * The station's modules: whole areas the owner switches on or off in
 * Réglages › Modules (dish reception, SSTV, the functions not about
 * satellites…). A module switched off leaves the menu: its tabs, the
 * workspace left empty, its settings cards and status-bar items; what it
 * would start is refused where the server can say so cheaply.
 *
 * Kept by the server as the set switched OFF ([CLE]), so a module added
 * later comes on by itself. The core (passes, CAT, rotor, Doppler, log,
 * journal, sound, settings) is always there.
 *
 * The functions not about satellites ([FonctionsNonSat]) are modules too:
 * their own key is kept in step ([pose]), the first start reading it
 * ([migre]) so nothing ticked or unticked changes.
 *
 * Some modules are switched on by the owner only ([Module.surDemande]: the
 * « Publication web », which sends things out of the station): off on a
 * new install, never on through a profile, and decided once for a station
 * that existed before them ([migre]: on only where already set up).
 */
object ModulesStation {

    /**
     * A module: [onglets] its tabs, [masques] the page's elements that only
     * concern it (CSS selectors), [utilise] the modules it works through
     * (advice only), [avis] a hint shown beside it; [surDemande] off until
     * the owner switches it on (never by default, never by a profile).
     */
    data class Module(
        val id: String,
        val nom: String,
        val quoi: String,
        val onglets: List<String> = emptyList(),
        val masques: List<String> = emptyList(),
        val utilise: List<String> = emptyList(),
        val avis: String = "",
        val surDemande: Boolean = false,
    )

    /** A ready-made choice: the modules on (all others off). */
    data class Profil(val id: String, val nom: String, val quoi: String, val modules: Set<String>)

    /** What is always there, said under the list. */
    const val COEUR = "Suivi et passages (Suivi, Agenda, Frise, Locators, Sked, Carte), poste, rotor et Doppler, Carnet, Journal, Son, Réglages, accès à distance, mises à jour"

    val MODULES: List<Module> = listOf(
        Module("sdr", "SDR", "Le récepteur SDR : écoute, spectre, cascade, balayage", listOf("sdr"), listOf("#sb-sdr", "#sb-bal", "#af-carte"),
            avis = "La base de METEOR, des sondes, des avions et des navires (ou un SatMe-Node)"),
        Module("qo100", "QO-100", "Le cockpit du transpondeur étroit géostationnaire", listOf("qo100"), listOf("#rq-carte"),
            avis = "Une parabole, un LNB, un poste ou le SDR"),
        Module("datv", "DATV", "Télévision numérique : réception MiniTiouner, émission DVB-S2", listOf("datv"), listOf("#sb-datv"),
            avis = "Un MiniTiouner ; l’émission par un ADALM-PLUTO ou un bladeRF"),
        Module("ft8", "FT8 / FT4", "Décodage, messages, radar", listOf("ft8")),
        Module("hamdrm", "HamDRM", "Images numériques HamDRM (2,3 ou 2,5 kHz en BLU) : réception seule, QO-100 bande étroite d’abord", listOf("hamdrm"),
            avis = "N’écoute que si l’interrupteur de l’onglet est mis ; JPEG 2000 : aperçu avec OpenJPEG (opj_decompress) s’il est installé"),
        Module("cw", "CW", "L’onglet CW (réception, skimmer, émission gardée) et le décodeur CW du Carnet et de QO-100", listOf("cw"), masques = listOf("#cw-carte")),
        Module("eme", "EME / Lune", "L'EME tout-en-un : le suivi de la Lune (fenêtres, distance et dégradation, Doppler de l'écho, graphiques), le sked avec un correspondant, le JT65 entendu et émis", listOf("eme"), listOf("#cg-lune-l", "#p-lune-l"),
            avis = "Désactivé par défaut. L'émission JT65 est simulée d'origine (un clic par message, STOP) ; la Lune et le sked sont de simples calculs",
            surDemande = true),
        Module("horloge", "Horloge AWTRIX (Ulanzi TC001)", "Une horloge de bureau à matrice de LED comme afficheur de la station : passage, fréquence, contacts, mascottes", masques = listOf("#hz-carte"),
            avis = "Désactivé par défaut. Affichage seul (aucun son, rien n'est envoyé au poste) ; l'horloge doit tourner sous AWTRIX 3 sur le réseau local",
            surDemande = true),
        Module("phonie", "Phonie → texte", "La voix entendue écrite", masques = listOf("#ph-carte", "#phr-carte")),
        Module("annonces", "Annonces vocales", "Passages, émission, appels dits à voix haute", masques = listOf("#ann-carte")),
        Module("aprs", "APRS / KISS", "Les trames APRS entendues, la carte, les trophées", listOf("aprs")),
        Module("tlm", "Télémesure", "Paquets 1200 à 9600 bit/s, images SSDV, FUNcube", listOf("tlm")),
        Module("sstv", "SSTV", "Réception, émission, images, planche, auto-pilote de l’Agenda", listOf("sstv", "planche"),
            avis = "La Planche en fait partie"),
        Module("orbites", "Orbites", "Le globe 3D, les empreintes, un passage animé", listOf("orbites")),
        Module("espace", "Météo spatiale", "Kp, flux solaire, éruptions, aurore", listOf("espace")),
        Module("activites", "Activités à venir", "SSTV, ARISS, SSDV, METEOR annoncés en ligne (Agenda)",
            masques = listOf("#v-agenda .st-nav button[data-p=\"ag-p-act\"]")),
        Module("meteor", "METEOR", "Les images LRPT des satellites METEOR", listOf("meteor"), utilise = listOf("sdr"), avis = "Utilise le SDR"),
        Module("sondes", "Sondes", "Les radiosondes, 400 à 406 MHz", listOf("sondes"), utilise = listOf("sdr"), avis = "Utilise le SDR ou un SatMe-Node"),
        Module("avions", "Avions", "ADS-B 1090 MHz, la diffusion par avions", listOf("avions"), utilise = listOf("sdr"), avis = "Une clé SDR ou l’ADALM-PLUTO"),
        Module("ais", "Navires", "AIS 162 MHz : navires et balises", listOf("ais"), utilise = listOf("sdr"), avis = "Une clé SDR"),
        Module("montage", "Montage", "La chaîne de la station : antennes, convertisseurs, câbles", listOf("montage"), listOf("#sb-mt")),
        Module("noeud", "SatMe-Node", "Le Raspberry Pi près de l’antenne", listOf("noeud"), listOf("#sb-noeud")),
        Module("telephone", "Téléphone", "SatMe sur le téléphone : réglages et contacts", masques = listOf("#carteTelephone")),
        Module("polar", "Polarisation", "Le commutateur de polarisation d’antenne (V, H, circulaires) : boîtier ESP32 en USB", masques = listOf("#pol-carte", "#polr-carte"),
            avis = "Un boîtier ESP32 et un WiMo ; ne fait rien tant qu’aucun port n’est choisi (l’ESP32 virtuel pour essayer)"),
        Module(SITE, "Publication web", "Envoyer images SSTV, planches, rapports, contacts et vidéos (et en option des données en direct) vers votre site web, par HTTPS, ou dans un dossier. Votre site les reçoit comme il veut (API documentée). Rien n’est envoyé tant que ce module n’est pas activé et testé.",
            masques = listOf("#site-carte", ".site-b"), avis = "Désactivé par défaut ; aucun profil ne l’active", surDemande = true),
        Module(ASSISTANT, "Assistant vocal", "Poser une question à la station au micro de ce PC (« SatMe, prochain passage de l’ISS »), réponse dite et affichée ; reconnaissance Whisper sur ce PC, rien n’est envoyé. Jamais d’émission à la voix.",
            masques = listOf("#asv-carte", "#asv-flottant"), avis = "Désactivé par défaut ; installe un petit modèle Whisper (75 à 485 Mo)", surDemande = true),
        Module(DOMOTIQUE, "Home Assistant", "L’état de la station et quelques gestes sans émission (auto-pilote, réception SSTV et DATV, son) dans Home Assistant par MQTT, puis Alexa ou Google Home par Home Assistant",
            masques = listOf("#ha-carte"), avis = "Désactivé par défaut ; un broker MQTT sur votre réseau", surDemande = true),
        Module(TRAFIC, "Trafic satellite (émission)", "Émettre par les satellites en orbite basse avec l’IC-9700 : préréglages par satellite (tonalité, élévation minimale, puissance), armement de SO-50, mémoires CW et vocales, APRS par digipeater (ARISS), assistant de QSO. Chaque émission part d’un clic de l’opérateur.",
            masques = listOf("#leo-slot", "#leo-carte"), avis = "Désactivé par défaut ; aucun profil ne l’active. Un IC-9700 connecté par CAT", surDemande = true),
        Module(VARA, "VARA SAT", "Le modem VARA SAT (Winlink) sous Wine, nourri par le récepteur QO-100 : état du modem, stations entendues, chat en lecture, dans l’onglet QO-100. Lot 1 : réception seule, rien n’est émis",
            masques = listOf("#vara-carte"), avis = "Désactivé par défaut ; aucun profil ne l’active. Wine et l’archive « VARA SAT … setup.zip » de l’auteur (non redistribuable) ; VARA est un logiciel fermé", surDemande = true),
        Module(MissionJs.MODULE, "Mission d’initiation", "« Premier contact par l’ISS » : une mission en sept étapes guidée par Gamma, Kepler et Doppler (le passage, l’effet Doppler, le relais APRS de l’ISS, écouter, répondre, noter au carnet), avec trois questions corrigées et un badge. Les personnages expliquent et montrent : ils ne cliquent sur aucune commande.",
            masques = listOf("#mn-lance", "#mn-reglage"), avis = "Désactivé par défaut ; aucun profil ne l’active. Les gestes se jouent en démonstration (satme --demo) ; n’émet jamais. Une fois coché : bouton « Mission » en bas de la page, et Réglages › Aide et affichage", surDemande = true),
    )

    private val PAR_ID = MODULES.associateBy { it.id }

    /** The modules switched on by the owner only. */
    val SUR_DEMANDE: Set<String> = MODULES.filter { it.surDemande }.map { it.id }.toSet()

    val PROFILS: List<Profil> = listOf(
        Profil("fm", "Satellites FM/SSB", "Les satellites en phonie, CW et numérique",
            setOf("ft8", "cw", "phonie", "annonces", "aprs", "tlm", "orbites", "espace", "activites", "telephone", "polar")),
        Profil("sstv", "SSTV ARISS", "Les images de l’ISS et des satellites SSTV (le SDR peut être décoché)",
            setOf("sstv", "sdr", "orbites", "activites", "annonces", "telephone", "polar")),
        Profil("qo100", "Parabole QO-100 / DATV", "Le transpondeur géostationnaire et la télévision numérique",
            setOf("sdr", "qo100", "datv", "ft8", "cw", "phonie", "annonces", "noeud", "montage", "telephone")),
        Profil("meteo", "Météo et non-sat", "Images METEOR, radiosondes, avions, navires, météo spatiale",
            setOf("sdr", "meteor", "sondes", "avions", "ais", "espace", "annonces", "telephone")),
        Profil("tout", "Tout", "Tous les modules (sauf ceux à activer soi-même, comme Publication web)", MODULES.filter { !it.surDemande }.map { it.id }.toSet()),
    )

    /** The modules switched off (a set of [MODULES]' ids); absent until [migre] or a first choice. */
    const val CLE = "pc_modules_coupes"

    /** The modules [surDemande] already decided (by [migre] or a choice): the others are off. */
    const val CLE_DECIDES = "pc_modules_decides"

    /** « Publication web », sending to the owner's web site (SitePc): off until switched on. Its id stays « site » (the stations' settings). */
    const val SITE = "site"

    /** « Assistant vocal » (AssistantVocalPc): the PC's microphone, off until switched on. */
    const val ASSISTANT = "assistant"

    /** « Home Assistant » (DomotiquePc): the station's state to an MQTT broker, off until switched on. */
    const val DOMOTIQUE = "domotique"
    /** « Trafic satellite » (TraficLeoPc): transmitting through low-orbit satellites; off until switched on. */
    const val TRAFIC = "trafic"
    /** « VARA SAT » (VaraSatPc): the modem of EA5HVK fed by the QO-100 receiver; off until switched on. */
    const val VARA = "vara"

    fun module(id: String): Module? = PAR_ID[id]

    /**
     * The modules switched off: those stored, else (never chosen) the
     * functions not about satellites left unticked, so the menu stays as it was;
     * and the modules [surDemande] never decided.
     */
    fun coupes(st: Stockage): Set<String> =
        (st.getStringSet(CLE, null)?.filter { it in PAR_ID }?.toSet()
            ?: FonctionsNonSat.ONGLETS.keys.filter { it !in FonctionsNonSat.choisis(st).orEmpty() }.toSet()) +
            (SUR_DEMANDE - st.getStringSet(CLE_DECIDES, null).orEmpty())

    /**
     * Decided once (after [FonctionsNonSat.migre]): everything on but the functions not about satellites left unticked;
     * a module [surDemande] not yet decided on only when [pret] says it is already set up (the owner's own site), else off.
     */
    fun migre(st: Stockage, pret: (String) -> Boolean = { false }): Set<String> {
        val nouveaux = SUR_DEMANDE - st.getStringSet(CLE_DECIDES, null).orEmpty()
        if (st.getStringSet(CLE, null) != null && nouveaux.isEmpty()) return coupes(st)
        return pose(st, coupes(st) - nouveaux.filter { runCatching { pret(it) }.getOrDefault(false) }.toSet())
    }

    /** [coupes] stored, the functions not about satellites' own key kept in step (the modules [surDemande] decided). */
    fun pose(st: Stockage, coupes: Set<String>): Set<String> {
        val l = coupes.filter { it in PAR_ID }.toSet()
        st.edit().putStringSet(CLE, l).putStringSet(CLE_DECIDES, SUR_DEMANDE)
            .putStringSet(FonctionsNonSat.CLE, FonctionsNonSat.ONGLETS.keys.filter { it !in l }.toSet()).apply()
        return l
    }

    /** What switching [id] on or off would leave off (unchanged for an unknown id). */
    fun bascule(coupes: Set<String>, id: String, on: Boolean): Set<String> =
        if (id !in PAR_ID) coupes else if (on) coupes - id else coupes + id

    /**
     * What [profil] leaves off; null for an unknown profile. A profile never switches a module [surDemande] on:
     * those stay as they are in [avant] (off when not given).
     */
    fun profil(profil: String, avant: Set<String>? = null): Set<String>? =
        PROFILS.firstOrNull { it.id == profil }?.let { p ->
            MODULES.filter { !it.surDemande && it.id !in p.modules }.map { it.id }.toSet() + (avant?.intersect(SUR_DEMANDE) ?: SUR_DEMANDE)
        }

    /** The profile that leaves exactly [coupes] off (the modules [surDemande] aside), if any. */
    fun profilDe(coupes: Set<String>): String? = PROFILS.firstOrNull { profil(it.id, coupes) == coupes }?.id

    fun actif(st: Stockage, id: String): Boolean = id !in coupes(st)

    /** The module owning tab [onglet], if any (the core's tabs have none). */
    fun proprietaire(onglet: String): Module? = MODULES.firstOrNull { onglet in it.onglets }

    /** [tous] without the tabs of the modules off; « Images » (SSTV, SSDV and Geoscan pictures) without both SSTV and Télémesure. */
    fun onglets(tous: List<String>, coupes: Set<String>): List<String> = tous.filter { o -> proprietaire(o)?.let { it.id in coupes } != true }
        .filter { o -> o != IMAGES || !coupes.containsAll(MODULES_IMAGES) }

    /** The common gallery's tab, and the modules whose pictures it shows. */
    const val IMAGES = "images"
    val MODULES_IMAGES = setOf("sstv", "tlm")

    /**
     * Agenda › « SSTV · auto-pilote »: its campaigns are SSTV or SSDV ones (the SSDV pictures being Télémesure's), so
     * the sub-tab leaves only when both modules are off.
     */
    const val AUTOPILOTE = "#v-agenda .st-nav button[data-p=\"ag-p-sstv\"]"

    /** The page's elements to hide: those of the modules off; the auto-pilot's sub-tab without both SSTV and Télémesure. */
    fun masques(coupes: Set<String>): List<String> = MODULES.filter { it.id in coupes }.flatMap { it.masques } +
        (if (coupes.containsAll(MODULES_IMAGES)) listOf(AUTOPILOTE) else emptyList())
}
