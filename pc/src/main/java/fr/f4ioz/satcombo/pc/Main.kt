/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.station.Ft8EmissionCoeur
import fr.f4ioz.satcombo.horloge.PassageHorloge
import fr.f4ioz.satcombo.horloge.ContexteHorloge
import fr.f4ioz.satcombo.i18n.I18n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * SatMe on a PC: `satme [--port 8090] [--reseau] [--dossier DIR]`, then the
 * page at http://localhost:8090/.
 *
 * `--reseau` opens the page to the other machines of the network (a station
 * at the foot of the mast, driven from the house); without it, this PC only.
 * The same three options can be kept in the launcher file (Réglages ›
 * Démarrage, [FichierLanceur]): the command line wins over it, it wins over
 * the defaults.
 */
fun main(args: Array<String>) {
    val a = ArgumentsPc.lit(args)
    if (a.version) { println("SatMe-PC " + versionPc()); return }
    if (a.aide) {
        println("SatMe-PC " + versionPc())
        println("satme [--port 8090] [--reseau|--local] [--noeud] [--dossier DIR] [--bureau|--console] [--demo [--demo-reset]] [--version]")
        println("  --port     port de la page (8090)")
        println("  --reseau   page ouverte aux autres machines du réseau (sinon ce PC seulement) ; --local : ce PC seulement")
        println("  --noeud    SatMe-Node : seulement le MiniTiouner, piloté par le réseau (Raspberry Pi près de l'antenne)")
        println("  --dossier  où ranger réglages et éléments (${dossierParDefaut()})")
        println("  --bureau   ouvrir la page dans le navigateur, icône près de l'horloge (d'origine sous Windows)")
        println("  --demo     démonstration : station et données fictives, matériel virtuel, rien de réel ouvert (${ModeDemo.dossierParDefaut()})")
        println("  --demo-reset  la démonstration remise à neuf")
        println("  options de démarrage aussi dans ${FichierLanceur.emplacement()} (Réglages › Démarrage) ;")
        println("  la ligne de commande passe avant ce fichier")
        return
    }
    // Started again by « Redémarrer SatMe-PC »: the previous one gone first (its port, its files).
    a.apres?.let { RedemarragePc.attend(it) }
    if (a.demo && a.noeud) { println("SatMe-PC : --demo et --noeud ne vont pas ensemble"); kotlin.system.exitProcess(2) }
    // The demonstration: before anything opens; its own folder, its own start options in it, never the station's.
    if (a.demo) ModeDemo.active()
    val dossierDemo = if (a.demo) (a.dossier ?: ModeDemo.dossierParDefaut()).absoluteFile else null
    // Installed by the MSI with a `donnees` folder beside the program: an update empties that folder, the data copied out first.
    val releveMsi = if (dossierDemo != null) null else runCatching {
        DonneesMsiPc.auDemarrage(DonneesMsiPc.jar(), System.getenv("APPDATA")?.takeIf { it.isNotBlank() }?.let(::File))
    }.getOrNull()
    releveMsi?.let { println("  " + it.message) }
    // Portable (a `donnees` folder beside the program): its start options kept there too, nothing on the PC.
    val portable = releveMsi?.takeIf { !it.copie }?.dossier ?: dossierPortable()
    val fichierLanceur = FichierLanceur(dossierDemo?.let { File(it, FichierLanceur.NOM) }
        ?: portable?.let { File(it, FichierLanceur.NOM) } ?: FichierLanceur.emplacement())
    val optionsLanceur = fichierLanceur.lit().let { if (dossierDemo != null) it.copy(dossier = null, copieDepuis = null) else it }
    val lanceur = LanceurPc.resout(if (dossierDemo != null) a.copy(dossier = dossierDemo) else a, optionsLanceur, fichierLanceur.fichier, dossierDemo ?: dossierParDefaut(portable))
    val port = lanceur.port
    val reseau = lanceur.reseau
    val noeud = a.noeud
    // Started from the desktop (Windows): the browser opened, an icon by the clock.
    val bureau = a.bureau ?: OutilsPc.windows
    val dossier = lanceur.dossier
    // « Copier mes données » chosen with a new data folder: copied now, before anything opens; the old folder kept as it is.
    optionsLanceur.copieDepuis?.let { depuis ->
        if (lanceur.sourceDossier == LanceurPc.Source.FICHIER) {
            val fait = runCatching { LanceurPc.copieDonnees(java.io.File(depuis), dossier) }.getOrDefault(false)
            println(if (fait) "  données copiées de $depuis vers $dossier (l'ancien dossier est gardé)" else "  données non copiées vers $dossier (dossier déjà rempli ou source absente)")
        }
        runCatching { fichierLanceur.ecrit(fichierLanceur.lit().copy(copieDepuis = null)) }
    }
    // The demonstration's made-up data: made the first time, begun again when asked, its dates kept recent.
    val ligneDemo = if (!a.demo) null else runCatching { ModeDemo.prepare(dossier, a.demoReset) }.getOrElse {
        println("SatMe-PC (démonstration) : " + (it.message ?: it.toString())); kotlin.system.exitProcess(2)
    }
    dossier.mkdirs()
    // No console on Windows's desktop: what SatMe-PC says goes to a file, read when something goes wrong.
    if (bureau && OutilsPc.windows) runCatching {
        val journal = java.io.PrintStream(java.io.FileOutputStream(File(dossier, "satme-pc.log")), true, "UTF-8")
        System.setOut(journal); System.setErr(journal)
    }
    if (noeud) { mainNoeud(port, dossier); return }
    // Already running: its page, and nothing started twice on the same files.
    if (bureau && BureauPc.dejaLance(port)) { BureauPc.ouvre("http://localhost:$port/"); return }
    // A backup received last time: put back now, before anything reads the settings.
    val sauvegarde = SauvegardePc(dossier)
    if (runCatching { sauvegarde.appliqueSiPrete() }.getOrDefault(false)) println("  sauvegarde restaurée (les réglages remplacés sont dans avant-restauration-…)")
    // The settings of a deployment file imported: put in now too (those replaced kept in avant-deploiement-…).
    if (runCatching { DeploiementPc.appliqueSiPret(dossier) }.getOrDefault(false)) println("  réglages du fichier de déploiement repris (les réglages remplacés sont dans avant-deploiement-…)")
    // No settings yet: a new install, « Configuration rapide » offered on the page.
    val neuf = !File(dossier, "reglages.properties").exists()
    val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val reglages = StockageFichier(File(dossier, "reglages.properties"))
    val station = StationPc(reglages,
        Catalogue(File(dossier, "cache")), PortsSeriePc(), portee,
        stockageSat = StockageFichier(File(dossier, "satellites.properties")),
        stockageAgenda = StockageFichier(File(dossier, "agenda.properties")))
    // The demonstration: the simulated mast whatever is chosen, no IC-9700 by the network.
    if (ModeDemo.actif) {
        station.stationRotor.simulationSeule = true
        station.icomReseau.interdit = ModeDemo.refus("l'IC-9700 par le réseau")
    }
    I18n.apply(station.settings.language, java.util.Locale.getDefault().language)
    fr.f4ioz.satcombo.data.AgentHttp.version = "pc-" + versionPc()
    fr.f4ioz.satcombo.data.AgentHttp.plateforme = System.getProperty("os.name") ?: "PC"
    // The Doppler/CAT logs (when switched on), beside the journal of passes.
    station.dossierDoppler = File(dossier, "doppler")
    station.demarre()
    val carnet = CarnetPc(station, fr.f4ioz.satcombo.data.LogStore(File(dossier, "qso_log.json")))
    carnet.qsl = QslPc(station, carnet, fr.f4ioz.satcombo.data.StatutsQsl.Store(File(dossier, "qsl_statuts.json")))
    // The satellite link (a local WebSocket for other programs): only when chosen in Réglages.
    val lien = LienSatellitePc(station, reseau)
    carnet.ecouteurs += { lien.qso(it) }
    lien.demarreSiActif()
    val son = SonStation(SonPc(), station, File(dossier, "enregistrements"), File(dossier, "sstv"))
    // A USB sound card that drops out is opened again by itself (same device, no restart); the log says so.
    son.son.lanceSurveillance()
    // The demonstration's sound card: the made-up series' SSTV pictures now and then, nothing opened.
    if (ModeDemo.actif) son.son.virtuelles += SonDemo().source()
    // The sound card used last time, started again: listening opens nothing on the rig.
    // The IC-9700 by the network: its receive audio listed as a source, nothing opened until chosen.
    val icomReseau = IcomReseauPc(station, son.son, dossier)
    son.carte.takeIf { it.isNotBlank() }?.let { c ->
        // The network source logs in to the rig: in the background, the page does not wait for it.
        if (c == fr.f4ioz.satcombo.cat.icomreseau.PosteIcomReseau.NOM_SOURCE)
            Thread({ son.son.demarre(c) }, "satme-icom-audio").apply { isDaemon = true; start() }
        else son.son.demarre(c)
    }
    val journal = JournalPc(station, carnet, son, File(dossier, "journal"))
    // Each FT8/FT4 slot decoded kept for the journal's passes too (after PSK Reporter's, which it does not replace).
    son.ft8.auDecode.let { avant ->
        son.ft8.auDecode = { l -> avant?.invoke(l); journal.ft.recoit(l, station.etat.value.suivi?.catalogNumber ?: 0) }
    }
    // The CW decoder knows the log's callsigns: one of them decoded is right.
    son.cw.connus = { carnet.contacts().mapNotNull { fr.f4ioz.satcombo.cw.AnalyseCw.base(it.callsign) }.toSet() }
    // FT8/FT4 hashed callsigns: those heard in clear (kept between two starts), the log's, ours.
    fr.f4ioz.satcombo.domain.Ft8Indicatifs.commun.apply {
        branche(StockageFichier(File(dossier, "ft8-indicatifs.properties")))
        runCatching { amorce(carnet.contacts().map { it.callsign }) }
        moi = { station.etat.value.indicatif }
    }
    // A KISS radio on a serial port: nothing opened until asked.
    val kiss = KissPc(station, son.aprs)
    // The receive-only iGate: off until switched on in the APRS tab; frames heard on the air only.
    val igate = IGatePc(station.stockage, { station.settings.callsign }, version = versionPc())
    son.aprs.surRecue = { t, quand -> igate.recoit(t, quand) }
    // The frames heard, for other programs (KISS TCP, AGWPE): listening only, off until ticked, 127.0.0.1 by default.
    val partage = PartageTramesPc(station.stockage)
    son.aprs.surAx25 = { o -> partage.diffuse(o) }
    kiss.lien.surOctets = { o -> partage.diffuse(o) }
    runCatching { partage.demarre() }
    // The SDR dongle: nothing opened until asked (rtl_tcp started then, stopped with it).
    val meteor = MeteorPc(station, File(dossier, "meteor"))
    val sdr = SdrPc(station, son.son, station.stockage, portee, dossierSondes = File(dossier, "sondes"), meteor = meteor)
    // The raw I/Q kept and played back; nothing heard from a recording or the generator goes to PSK Reporter.
    val iqSdr = IqPc(sdr, station, dossier, journal)
    // The rig's IF as a receiver (« IC-9700 FI »): centred on its dial as the CAT reads it; « recentrer le poste »
    // moves its RX by the satellite's RX shift (the CAT loop writes it; receive only).
    icomReseau.sonStation = son
    sdr.ouvreFi = { icomReseau.ouvreSourceFi() }
    sdr.cadranPoste = { if (station.etat.value.catConnecte) station.stationCat.etat.value.descenteHz else null }
    sdr.deplacePoste = { d ->
        if (station.etat.value.catConnecte && station.emetteurChoisi() != null) { station.reglageSat(calibHz = station.etat.value.calibHz + d); true } else false
    }
    son.psk.bloque = { sdr.fictif || ModeDemo.actif }
    // Nor do pictures and frames from them pass for real receptions (generator: never kept; recording: marked).
    val horsAntenneSdr = { sdr.generateur?.let { SstvPc.HorsAntenne(SstvPc.ESSAI) }
        ?: sdr.lecture?.let { SstvPc.HorsAntenne(SstvPc.RELECTURE, it.momentMs(), it.donnees.name) } }
    son.horsAntenne = { when (son.son.etat.value.appareil) {
        SdrPc.NOM_SOURCE -> horsAntenneSdr()
        // The demonstration's test card: seen while it comes, never kept.
        SonDemo.NOM -> SstvPc.HorsAntenne(SstvPc.ESSAI)
        else -> null
    } }
    son.sstv.horsAntenne = { src -> if (src == SstvPc.SDR) horsAntenneSdr() else son.horsAntenne() }
    // A picture is named after the satellite its sound came from (QO-100 by the dongle on QO-100, not the LEO followed).
    son.sstv.satelliteDe = { src -> satelliteSstv(src, son, sdr, station) }
    // SSTV's own source on QO-100: the receiver's sound while it is on QO-100 and the rig's satellite is not up.
    son.sstv.stationQo100 = { SstvPc.StationQo100(sdr.etat.value.actif && station.qo100.etat.value.aLaCle,
        station.etat.value.let { e -> e.suivi != null && (e.position?.elevationDeg ?: -1.0) >= 0.0 }, station.qo100.etat.value.auPoste) }
    // QO-100 with the dongle: the beacon followed, the calibration held on it when chosen.
    val qo100 = Qo100Pc(station, sdr)
    son.son.auditeurs += { pcm, n, rate -> qo100.ecouteCarte(pcm, n, rate) }
    // QO-100 from one screen; the log on QO-100 from its form or while the rig is on it.
    val trafic = TraficQo100Pc(station, sdr, qo100)
    // « Niveau dans le temps » and the Sun noise: read from the receiver's spectra; the Sun's raster moves the rotor only when asked and confirmed.
    val niveaux = NiveauxPc(sdr, qo100, station.stockage)
    val soleil = SoleilPc(station, sdr, station.stockage)
    carnet.choix = { d, cockpit -> trafic.choixCarnet(d, cockpit) }
    carnet.qo100 = { trafic.qo100Carnet() }
    // « Phonie → texte »: off unless chosen; the engine (a Python helper) started only then.
    val phonie = PhoniePc(station.stockage, InstallPhoniePc(dossier), File(dossier, "phonie"))
    phonie.connus = { carnet.contacts().mapNotNull { fr.f4ioz.satcombo.cw.AnalyseCw.base(it.callsign) }.toSet() }
    phonie.moi = { station.settings.callsign }
    phonie.locator = { station.settings.manualLocator }
    phonie.contexte = { src -> contextePhonie(station, sdr, src) }
    son.son.auditeurs += { pcm, n, rate -> phonie.ecouteCarte(pcm, n, rate) }
    sdr.ecouteVoix = { pcm, n, sq -> phonie.ecouteSdr(pcm, n, fr.f4ioz.satcombo.sdr.Dsp.AUDIO_RATE, sq) }
    // SSTV hears the dongle directly (« auto »: while it plays), not only through the Son tab.
    sdr.ecouteSstv = { pcm, n -> son.sstv.ecouteSdr(pcm, n, fr.f4ioz.satcombo.sdr.Dsp.AUDIO_RATE) }
    sdr.ecouteHamDrm = { pcm, n -> son.hamdrm.ecouteSdr(pcm, n, fr.f4ioz.satcombo.sdr.Dsp.AUDIO_RATE) }
    // FT8/FT4 with « SDR » as its source: the receiver's sound straight, the decoders' common input left as it is.
    sdr.ecouteFt8 = { pcm, n -> son.sourceFt8.deSdr(pcm, n, fr.f4ioz.satcombo.sdr.Dsp.AUDIO_RATE) }
    // The SSTV automatic tuning: the dongle's fine offset when it feeds the decoder, else the rig through the CAT loop.
    son.sstv.cibleAfc = { src -> cibleAfcSstv(src, son, sdr, station) }
    // Where the receiver listens for each block: its steps under a picture followed by the decoder (receive only).
    son.sstv.accordSon = { src -> accordSonSstv(src, son, sdr, station) }
    // SSTV QO-100 far off tune: searched in the receiver's wide IQ after a silence, recentred the same way (receive only).
    son.rechercheLarge = RechercheLargeSstvPc(sdr, son.sstv, station.stockage,
        { son.sstv.sourceActive == SstvPc.SDR || son.son.etat.value.appareil == SdrPc.NOM_SOURCE || son.sstv.paralleleEcoute() }).also { rl ->
        rl.journal = { son.sstv.journal(it) }
        // « QO-100 en parallèle » holding QO-100's sound: the search watches that decoder.
        rl.ecoutant = { if (son.sstv.paralleleEcoute()) son.sstvQo100 else son.sstv }
        // « Tout le transpondeur » › « Aller écouter »: QO-100's dial set as a proposed frequency (heard; never an uplink on a beacon or the emergency segment).
        rl.cadranQo100 = { station.qo100.etat.value.descenteHz }
        rl.accordeQo100 = { hz -> station.qo100.descente(hz, fr.f4ioz.satcombo.domain.GardeQo100.Origine.PROPOSEE) }
        rl.qo100AuPoste = { station.qo100.etat.value.auPoste }
        // « Canaux SSTV simultanés »: the transponder's stream to the SSTV channels; never on the main decoder's picture.
        rl.canauxSstv = son.canauxSstv
        rl.calageHz = { station.qo100.etat.value.calageHz.toLong() }
        son.canauxSstv.principalHz = { rl.principalCiel() }
        // Its decoder busy (a picture under way): no channel under it; idle, a picture seen there was missed.
        son.canauxSstv.principalDecode = { rl.ecoutant().decodeMaintenant() }
        // A picture whose sound jumped (recentred, retuned by more than 60 Hz) decoded again from its start from the IQ kept.
        val reprises = listOf(son.sstv, son.sstvQo100).associateWith { x ->
            RepriseIqPc(son.canauxSstv, x).also { r ->
                r.principalHz = { rl.principalCiel() }
                r.calageHz = { station.qo100.etat.value.calageHz.toLong() }
                x.reprise = r
            }
        }
        rl.surRecentrage = { hz -> reprises[rl.ecoutant()]?.signaleSaut(hz) }
        val avant = sdr.iqQo100
        sdr.iqQo100 = { b8, b16, n, pll -> avant?.invoke(b8, b16, n, pll); rl.recoit(b8, b16, n, pll) }
    }
    // « Décodeurs multiples » on QO-100: off unless chosen; a channel's voice written with its own dial.
    val canaux = CanauxPc(station.stockage, son.sstv, phonie)
    canaux.indicatif = { station.etat.value.indicatif }
    canaux.reglagesRtty = { son.clavier.reglagesRtty }
    sdr.canaux = canaux
    // The QO-100 calibration moves only between FT8/FT4 transmissions while they decode the dongle's sound.
    qo100.creneauMs = {
        val f = son.ft8.takeIf { it.enMarche && son.sourceFt8.decision.cle == fr.f4ioz.satcombo.domain.SourceFt8.SDR }
        listOfNotNull(f?.let { if (it.mode == "FT4") 7_500L else 15_000L }, if (sdr.etat.value.actif) canaux.creneauMs() else null).maxOrNull()
    }
    // Nothing steps the receiver's tuning under an SSTV picture heard from it: the calibration and the beacon lock wait.
    val imageSstvSurLaCle = { son.sstv.imageSurLaCle() || son.sstvQo100.imageSurLaCle() }
    qo100.imageSstv = imageSstvSurLaCle
    sdr.imageSstv = imageSstvSurLaCle
    // BPSK telemetry: the QO-100 beacon through its channel, FUNcube-like satellites by the main receiver (off by default).
    val telemesure = TelemesurePc(station.stockage, dossier, canaux)
    telemesure.satellite = { station.etat.value.suivi?.name.orEmpty() }
    sdr.ecouteTelemesure = { pcm, n -> telemesure.ecouteSdr(pcm, n) }
    // 1200–9600 bit/s packets (FSK, GMSK, G3RUH) and SSDV on the dongle's raw I/Q (off by default); SiDS sharing off unless ticked.
    sdr.iqPaquets = { iq, iq16, n, dec, essai -> telemesure.iqSdr(iq, iq16, n, dec, essai) }
    telemesure.contextePaquets = { essai ->
        val e = sdr.etat.value
        val s = station.etat.value.suivi
        fr.f4ioz.satcombo.telemesure.RecepteurPaquets.Contexte(if (essai) e.satellite else s?.name.orEmpty(), if (essai) 0 else s?.catalogNumber ?: 0,
            e.cielHz, e.reposHz, essai)
    }
    // Or from the TS-2000's 9600 output on a sound card (ACC2, its external TNC speed at 9600 bps): the frequency is the CAT's.
    telemesure.contextePaquetsSon = { essai ->
        val e = station.etat.value
        val s = e.suivi
        val tx = station.emetteurChoisi()
        val repos = e.repos ?: tx?.downlinkLowHz?.let { lo -> (lo + (tx.downlinkHighHz ?: lo)) / 2 } ?: 0L
        fr.f4ioz.satcombo.telemesure.RecepteurPaquets.Contexte(if (essai) "Essai" else s?.name.orEmpty(), if (essai) 0 else s?.catalogNumber ?: 0,
            station.stationCat.etat.value.descenteHz ?: 0L, if (essai) 0L else repos, essai)
    }
    telemesure.cartes = { son.son.appareils().map { it.nom } }
    telemesure.ouvreCarte = { nom, recoit -> son.son.capture(nom, recoit).let { (r, err) -> r?.second to err } }
    telemesure.emetteurPaquets = {
        val e = station.etat.value
        val choisi = station.emetteurChoisi()
        val t = choisi?.takeIf { fr.f4ioz.satcombo.telemesure.RecepteurPaquets.debitPour(it.mode, it.baud) != null }
            ?: e.emetteurs.firstOrNull { it.alive && fr.f4ioz.satcombo.telemesure.RecepteurPaquets.debitPour(it.mode, it.baud) != null }
        t?.let { Triple(fr.f4ioz.satcombo.telemesure.RecepteurPaquets.debitPour(it.mode, it.baud)!!, it.description, it.mode.orEmpty()) }
    }
    // SSDV in USB (SO-127's GENESIS FSK): the card's sound (the rig in USB-D) or the SDR's, off unless chosen.
    telemesure.emetteurGenesis = {
        val e = station.etat.value
        val choisi = station.emetteurChoisi()
        val t = choisi?.takeIf { fr.f4ioz.satcombo.telemesure.RecepteurGenesis.Profil.pour(it.mode, it.baud) != null }
            ?: e.emetteurs.firstOrNull { it.alive && fr.f4ioz.satcombo.telemesure.RecepteurGenesis.Profil.pour(it.mode, it.baud) != null }
        t?.let { fr.f4ioz.satcombo.telemesure.RecepteurGenesis.Profil.pour(it.mode, it.baud)!! to it.description }
    }
    telemesure.suiviGenesis = { station.etat.value.suivi?.let { it.name to it.catalogNumber } }
    telemesure.contexteDirect = {
        val e = station.etat.value
        val s = e.suivi
        val pos = e.position
        val ps = e.passage
        val sd = sdr.etat.value
        val cat = station.stationCat.etat.value.descenteHz
        val (rx, src) = if (sd.actif && sd.cielHz > 0) sd.cielHz to "sdr" else if (cat != null && cat > 0) cat to "poste" else 0L to ""
        fr.f4ioz.satcombo.pc.DirectTlmPc.Contexte(s?.name.orEmpty(), s?.catalogNumber ?: 0, pos?.azimuthDeg, pos?.elevationDeg,
            ps?.aosEpochMs ?: 0L, ps?.losEpochMs ?: 0L, rx, if (src == "sdr") sd.reposHz else (e.repos ?: 0L), src)
    }
    // The telemetry automatic tuning moves the RX fine tuning only (the SDR's offset, or the rig through the Doppler loop's RX writes), never a TX.
    telemesure.cibleCalage = { src -> cibleCalageTlm(src, sdr, station) }
    telemesure.demarreDirect()
    telemesure.suiviEnVue = { (station.etat.value.position?.elevationDeg ?: -90.0) > -1.0 }
    telemesure.sonFictif = { son.horsAntenne() != null }
    telemesure.enregistrement = { nom -> son.fichierEnregistrement(nom) }
    telemesure.enregistrements = { son.enregistrements().filter { it.name.endsWith(".wav") }.map { it.name } }
    son.son.auditeurs += { pcm, n, rate -> runCatching { telemesure.ecouteCarte(pcm, n, rate) } }
    // The packets' sound card, when chosen (nothing opened otherwise).
    runCatching { telemesure.appliqueSonPaquets() }
    // SSDV through an FM repeater in AFSK 1200 (IO-86): the APRS decoder's frames searched.
    son.aprs.surOctets = { o -> runCatching { telemesure.trameAfsk(o) } }
    telemesure.sondeAfsk = { son.aprs.sonde }
    telemesure.station = {
        val e = station.etat.value
        e.observateur?.let { Triple(e.indicatif, it.latDeg, it.lonDeg) }
    }
    phonie.demarre()
    portee.launch {
        while (true) {
            runCatching { son.tic() }
            runCatching { journal.tic() }
            runCatching { carnet.ticEnvoi() }
            runCatching { carnet.ticAmsat() }
            runCatching { kiss.tic() }
            runCatching { sdr.ticMeteor() }
            runCatching { iqSdr.tic() }
            runCatching { qo100.tic() }
            runCatching { trafic.tic() }
            runCatching { niveaux.tic() }
            kotlinx.coroutines.delay(1000)
        }
    }
    // The sound heard here, to the browsers listening (the dongle; the sound card).
    val diffusion = DiffusionSon()
    sdr.diffusion = diffusion
    son.son.auditeurs += { pcm, n, rate -> diffusion.ajoute("carte", pcm, n, rate) }
    val journalWeb = JournalWebPc(journal, station, dossier)
    // « Journal détaillé »: the spectrum around the downlink and the decoders' text noted per pass (off unless chosen).
    val ft8Recents = { son.ft8.entendus.map { Triple(it.tranche, it.texte, listOfNotNull(it.mode, "${it.rapportDb} dB", "${it.frequenceHz} Hz").joinToString(" · ")) } }
    val spectreJournal = SpectreJournalPc(station.stockage, File(dossier, "journal/spectres"),
        passage = {
            val e = station.etat.value; val s = e.suivi; val p = e.position
            if (s != null && p != null && p.elevationDeg > -1.0 && sdr.etat.value.actif && !sdr.fictif && sdr.suitSatellite) s.catalogNumber to s.name else null
        },
        spectre = { sdr.spectre?.let { sp -> sdr.etat.value.let { e -> Triple(sp, sdr.trames, (e.fineHz + e.decalageHz).toDouble()) } } },
        cw = { son.cw.texte() }, ft8 = ft8Recents)
    portee.launch { while (true) { runCatching { spectreJournal.tic() }; kotlinx.coroutines.delay(250) } }
    // A sked as a video, on the journal's map tiles.
    val videoSked = VideoSked(File(dossier, "exports")) { z, x, y -> journalWeb.tuile(z, x, y)?.let { f -> runCatching { javax.imageio.ImageIO.read(f) }.getOrNull() } }
    // SatMe on the phone: its passes, their contacts and pictures, to the PC.
    val telephone = TelephonePc(carnet, journal, File(dossier, "enregistrements"), File(dossier, "sstv"), File(dossier, "tmp"))
    // The phone joining by a QR code: a door of its own next to the page's port, open only while the code is shown.
    val appairage = AppairagePc(telephone, port + 1)
    // DATV with a MiniTiouner, through LongMynd: nothing started until asked.
    val datv = DatvPc(station.stockage, File(dossier, "enregistrements"))
    // The SatMe-Node joined: its SDR as the receiver « SDR du Node », its transmitter when chosen (off by default).
    val noeudDistant = NoeudDistantPc(station.stockage, datv.client, recepteurDatv = { datv.recepteur }, choisitRecepteurDatv = { datv.recepteur = it })
    sdr.ouvreNoeud = { noeudDistant.ouvreSdr(0L, station.settings.sdrGainTenthDb.takeIf { it >= 0 }, station.settings.sdrPpm) }
    // Its sound subtitled, the callsigns written in its picture: each off unless chosen in the DATV tab.
    val textesDatv = TextesDatvPc(station.stockage, TextesDatvPc.Source.de(datv), phonie,
        carnet = { carnet.contacts().map { it.callsign } }, moi = { station.settings.callsign })
    datv.ecouteSon = { pcm, n, rate -> phonie.ecouteDatv(pcm, n, rate) }
    phonie.contexte = { src ->
        val k = if (src == "sdr") canaux.cadranPhonie() else null
        if (k != null) k to fr.f4ioz.satcombo.domain.TraficQo100.NOM
        else if (src != "datv") contextePhonie(station, sdr, src)
        else datv.reglage.cielKhz.let { k -> k * 1000L to (if (fr.f4ioz.satcombo.datv.IndicatifsImage.qo100(k)) "QO-100" else "DATV") }
    }
    portee.launch { while (true) { runCatching { textesDatv.tic() }; kotlinx.coroutines.delay(1000) } }
    // QO-100's wide band spectrum from the ground station: off unless chosen, connected only while the DATV tab is open.
    val large = SpectreLargePc(station.stockage, datv)
    large.indicatifImage = {
        val t = System.currentTimeMillis()
        textesDatv.confirmes().filter { t - it.dernierMs < 30_000L }.maxByOrNull { it.dernierMs }?.indicatif
    }
    large.demarre()
    portee.launch { while (true) { runCatching { large.tic() }; kotlinx.coroutines.delay(1000) } }
    // QO-100's beacons watched and « Balayage auto » (DATV tab): each off unless chosen, receive only. They tune the
    // receiver only while the DATV module is on; the wide band spectrum kept connected while either is on.
    val recoisDatv: (fr.f4ioz.satcombo.datv.ReglageDatv) -> String? = { r ->
        if (!fr.f4ioz.satcombo.demo.ModulesStation.actif(station.stockage, "datv")) "module DATV coupé" else datv.demarre(r)
    }
    val balises = BalisesQo100Pc(station.stockage, datv, large, File(dossier, "balises-qo100.json"), recois = recoisDatv)
    balises.etroites = {
        if (!sdr.surQo100 || !sdr.etat.value.actif) null else {
            sdr.demandePanorama()
            val p = sdr.panorama; val a = sdr.axeQo100()
            if (p == null || a == null) null else fr.f4ioz.satcombo.datv.BalisesQo100.ecoutes(p, a.first, a.second)
        }
    }
    val secours = SecoursDatvPc(station.stockage, datv, large, recois = recoisDatv)
    secours.bloque = { if (balises.sondeEnCours()) "contrôle de la balise en cours" else null }
    large.garde = { balises.on || secours.on }
    portee.launch { while (true) { runCatching { balises.tic() }; runCatching { secours.tic() }; kotlinx.coroutines.delay(1000) } }
    // DATV transmission with the Pluto: nothing sent until the operator asks and confirms on the page.
    val emission = EmissionDatvPc(station.stockage, File(dossier, "tmp"), indicatif = { station.settings.callsign },
        locator = { station.settings.manualLocator }, plutoHote = { sdr.plutoHote }, plutoPort = { sdr.plutoPort },
        plutoOccupe = { if (sdr.plutoEnReception) "l'ADALM-PLUTO reçoit (onglet SDR) : arrêter cette réception d'abord"
            else if (sdr.adsbTient() == SdrPc.PLUTO) SdrPc.ADSB_TIENT_PLUTO
            else if (datv.sdrTenu == fr.f4ioz.satcombo.datv.Datv.PLUTO) "l'ADALM-PLUTO reçoit la DATV : arrêter cette réception d'abord" else null },
        bladerfOccupe = { if (sdr.bladerfEnReception) "le bladeRF reçoit (onglet SDR) : arrêter cette réception d'abord"
            else if (datv.sdrTenu == fr.f4ioz.satcombo.datv.Datv.BLADERF) "le bladeRF reçoit la DATV : arrêter cette réception d'abord" else null },
        bladerfProgramme = { sdr.programmeBladerf() },
        reception = { datv.etat.let { e ->
            if (!e.actif) null else {
                // The station card received lately, and packets lost now (the quality panel's figures).
                val carte = datv.carte.carte?.takeIf { System.currentTimeMillis() - datv.carte.carteMs < 15_000 }?.indicatif.orEmpty()
                val q = datv.qualite()
                val pertes = q != null && (q.optDouble("cc", 0.0) >= 0.2 || q.optDouble("tei", 0.0) > 0)
                EmissionDatvPc.Reception(e.verrouille, e.merDb, datv.reglage.cielKhz, e.service, carte, pertes)
            }
        } },
        nom = { station.settings.plancheNom }, logiciel = "SatMe-PC " + versionPc(),
        // Talkback by default: where the rig is on QO-100's narrow band, when SatMe may propose it.
        retourParDefaut = { station.qo100.etat.value.let { q ->
            q.descenteHz.takeIf { q.auPoste && q.transpondeur == fr.f4ioz.satcombo.domain.Qo100.NB.cle && fr.f4ioz.satcombo.domain.GardeQo100.proposable(it) } } },
        noeudTx = { noeudDistant.fabriqueTx { station.stockage.getFloat("datv_tx_gain_max", -10f).toDouble() } })
    // The transmitters' I/Q correction (Réglages › Émission): kept per board, used by DATV and SSTV; calibrated indoors only.
    val corrections = fr.f4ioz.satcombo.sdr.CorrectionsIq(station.stockage)
    emission.corrections = corrections
    var sstvRef: EmissionSstvPc? = null
    var beRef: EmissionBandeEtroitePc? = null
    val beEnCours = "une émission BLU par le Pluto est en cours (onglet QO-100) : la relâcher d'abord"
    val iq = CalibrationIqPc(station.stockage, corrections,
        MaterielIqPc(sdr, emission, { sstvRef }, datv, { trafic.reprend() }, { station.settings.qo100EnCours }))
    val iqEnCours = "une correction I/Q est en cours (Réglages › Émission) : l'arrêter d'abord"
    // SSTV on the air with the Pluto or the bladeRF: as DATV, nothing sent until asked and confirmed on the page.
    val planche = PlancheWebPc(station, son, dossier)
    val emissionSstv = EmissionSstvPc(station.stockage, indicatif = { station.settings.callsign }, locator = { station.settings.manualLocator },
        plutoHote = { sdr.plutoHote }, plutoPort = { sdr.plutoPort },
        plutoOccupe = { if (sdr.plutoEnReception) "l'ADALM-PLUTO reçoit (onglet SDR) : arrêter cette réception d'abord"
            else if (sdr.adsbTient() == SdrPc.PLUTO) SdrPc.ADSB_TIENT_PLUTO
            else if (datv.sdrTenu == fr.f4ioz.satcombo.datv.Datv.PLUTO) "l'ADALM-PLUTO reçoit la DATV : arrêter cette réception d'abord" else null },
        bladerfOccupe = { if (sdr.bladerfEnReception) "le bladeRF reçoit (onglet SDR) : arrêter cette réception d'abord"
            else if (datv.sdrTenu == fr.f4ioz.satcombo.datv.Datv.BLADERF) "le bladeRF reçoit la DATV : arrêter cette réception d'abord" else null },
        bladerfProgramme = { sdr.programmeBladerf() },
        autreEmission = { if (emission.etat.emet) "une émission DATV est en cours : l'arrêter d'abord" else if (iq.enCours) iqEnCours
            else if (beRef?.emet == true) beEnCours else null },
        gainMaxDb = { emission.gainMaxDb },
        planche = { planche.image(it) }, planches = { planche.modeles() },
        signauxQo100 = { qo100.signaux.recents() },
        noeudTx = { noeudDistant.fabriqueTx { emission.gainMaxDb } })
    sstvRef = emissionSstv
    emissionSstv.corrections = corrections
    emission.autreEmission = { if (emissionSstv.etat.emet) "une émission SSTV est en cours : l'arrêter d'abord" else if (iq.enCours) iqEnCours
        else if (beRef?.emet == true) beEnCours else null }
    // DATV received with the Pluto or the bladeRF: the SDR tab's board lent, given back afterwards; never while it transmits.
    datv.materiel = MaterielSdrPc(sdr, { trafic.reprend() }, { station.settings.qo100EnCours }) { r ->
        val qui = if (r == fr.f4ioz.satcombo.datv.Datv.PLUTO) fr.f4ioz.satcombo.datv.Emetteur.PLUTO else fr.f4ioz.satcombo.datv.Emetteur.BLADERF
        if (iq.enCours) iqEnCours
        else if ((emission.etat.emet && emission.etat.emetteur == qui && !emission.etat.parNoeud) || emissionSstv.emetAvec(qui) ||
            (qui == fr.f4ioz.satcombo.datv.Emetteur.PLUTO && beRef?.emet == true))
            (if (qui == fr.f4ioz.satcombo.datv.Emetteur.PLUTO) "l'ADALM-PLUTO" else "le bladeRF") + " émet : arrêter l'émission d'abord" else null
    }
    sdr.emissionPluto = { (emission.etat.emet && !emission.etat.parNoeud) || emissionSstv.emetAvec(fr.f4ioz.satcombo.datv.Emetteur.PLUTO) || iq.tient(fr.f4ioz.satcombo.datv.Emetteur.PLUTO) ||
        beRef?.emet == true }
    sdr.emissionBladerf = { (emission.etat.emet && emission.etat.emetteur == fr.f4ioz.satcombo.datv.Emetteur.BLADERF && !emission.etat.parNoeud) ||
        emissionSstv.emetAvec(fr.f4ioz.satcombo.datv.Emetteur.BLADERF) || iq.tient(fr.f4ioz.satcombo.datv.Emetteur.BLADERF) }
    // Text and the mark over the transmitted picture; its pictures and videos chosen from the page.
    emission.incrustation = IncrustationDatvPc(station.stockage)
    val fichiersDatv = FichiersDatvPc(File(dossier, "datv-sources"), File(dossier, "tmp/vignettes"))
    portee.launch { while (true) { runCatching { emission.tic() }; runCatching { emissionSstv.tic() }; kotlinx.coroutines.delay(1000) } }
    val serveur = ServeurPc(station, port, reseau, carnet, son, journalWeb, ImportPc(station, carnet, journal), sdr, videoSked, telephone, appairage, datv,
        planche, kiss, sauvegarde, MirePc(File(dossier, "exports")), diffusion, qo100, lien, phonie, emission, trafic)
    serveur.emissionSstv = emissionSstv
    serveur.noeudDistant = noeudDistant
    JsonPc.noeudMateriel = { noeudDistant.materiel }
    serveur.iq = iq
    serveur.textesDatv = textesDatv
    serveur.journalFt = journal.ft
    serveur.icomReseau = icomReseau
    // Windows only: the rig's USB driver found missing, installed on the operator's click.
    serveur.piloteUsb = PiloteUsbPc(dossier).also { it.rafraichis() }
    // The online log when it is a LogMe: « Noter dans LogMe » links in the page, and its contacts read back
    // (every 25 s during a pass, 5 min otherwise). Reading only.
    val logme = LogMePc(station, carnet, ImportPc(station, carnet, journal))
    logme.passageEnCours = { serveur.occupation().passageEnCours }
    serveur.logme = logme
    portee.launch { while (true) { runCatching { logme.tic() }; kotlinx.coroutines.delay(1000) } }
    serveur.fichiersDatv = fichiersDatv
    serveur.qrzDatv = QrzDatvPc(dossier, { station.settings.qrzUser.isNotBlank() && station.settings.qrzMdp.isNotBlank() },
        { c -> kotlinx.coroutines.runBlocking { carnet.ficheQrz(c) } })
    serveur.qrzFiche = QrzFichePc({ station.settings.qrzUser.isNotBlank() && station.settings.qrzMdp.isNotBlank() },
        { c -> kotlinx.coroutines.runBlocking { carnet.ficheQrz(c) } })
    serveur.large = large
    serveur.balises = balises
    serveur.secours = secours
    balises.occupe = { emission.etat.emet }
    // The wide band from our own SDR on the same LNB: off unless chosen, the receiver held only while the DATV tab shows it.
    val spectreSdr = SpectreSdrDatvPc(station.stockage, datv, sdr, { k, sr -> large.noms.nom(k, sr, System.currentTimeMillis()) })
    spectreSdr.demarre()
    serveur.spectreSdr = spectreSdr
    serveur.montage = MontagePc(dossier, { serveur.lecturesMontage() }, { serveur.fonctionsMontage.instantane(it) }, serveur.fonctionsMontage)
    serveur.memoiresSdr = MemoiresSdrPc(dossier)
    // The SDR tab's scan (run here until stopped) and band stack (noted every second); receive only.
    val balayage = BalayagePc(sdr, serveur.memoiresSdr, station.stockage, dossier)
    serveur.balayage = balayage
    portee.launch { while (true) { runCatching { balayage.ticPile() }; kotlinx.coroutines.delay(1000) } }
    serveur.niveaux = niveaux
    serveur.soleil = soleil
    serveur.canaux = canaux
    serveur.telemesure = telemesure
    serveur.igate = igate
    serveur.partage = partage
    telemesure.surAx25 = { o -> partage.diffuse(o) }
    // ADS-B on 1090 MHz (Avions tab): off until asked; the SDR tab's dongle taken only when the owner chooses.
    val adsb = AdsbPc(station, sdr, station.stockage, carnet)
    sdr.adsbTient = { if (adsb.tientCleSdr) SdrPc.RTL else if (adsb.tientPluto) SdrPc.PLUTO else null }
    serveur.adsb = adsb
    // AIS on 161.975 / 162.025 MHz (Navires tab): off until asked; the SDR tab's dongle taken only when the owner chooses, never from ADS-B.
    val ais = AisPc(station, sdr, station.stockage)
    ais.adsbTientCle = { adsb.tientCleSdr }
    adsb.aisTientCle = { ais.tientCleSdr }
    sdr.aisTient = { ais.tientCleSdr }
    serveur.ais = ais
    // The functions not about satellites: their tabs only when ticked in Réglages; decided once, those the station has used kept.
    fr.f4ioz.satcombo.demo.FonctionsNonSat.migre(station.stockage) { id ->
        fun ecrit(l: List<String>) = l.any { fr.f4ioz.satcombo.demo.FonctionsNonSat.present(station.stockage, it) }
        when (id) {
            "avions" -> adsb.actif || ecrit(AdsbPc.REGLAGES)
            "ais" -> ais.actif || ecrit(AisPc.REGLAGES)
            "sondes" -> (sdr.pourSonde && sdr.etat.value.actif) || ecrit(listOf("sonde_freq", "sonde_model")) || sdr.sondes.journaux().isNotEmpty()
            else -> false
        }
    }
    // The modules (Réglages › Modules): decided once too, everything on but the functions above left unticked;
    // « Publication web » on only for a station whose site was already set (address and token), else off.
    fr.f4ioz.satcombo.demo.ModulesStation.migre(station.stockage) { it == fr.f4ioz.satcombo.demo.ModulesStation.SITE && SitePc.regle(station.stockage) }
    // The demonstration's virtual hardware plugged in; its data kept recent; « Remettre à neuf » from its band.
    if (ModeDemo.actif) {
        ModeDemo.branche(station, sdr, adsb, ais)
        portee.launch(kotlinx.coroutines.Dispatchers.IO) {
            while (true) {
                kotlinx.coroutines.delay(3_600_000L)
                runCatching { if (ModeDemo.rafraichit(dossier)) carnet.oublieMemoire() }
            }
        }
        serveur.demoReset = { ModeDemo.remetANeuf(dossier, RedemarragePc(args)).also { carnet.oublieMemoire() } }
    }
    // Space weather: nothing asked from the Internet until ticked in its tab; the copies kept are shown meanwhile.
    serveur.espace = MeteoSpatialePc(station, station.stockage, File(dossier, "espace")).also { it.demarre() }
    // The satellites' cards (Orbites): their photo and summary asked from Wikipedia when first shown, then kept.
    serveur.fiches = FichesSatPc(File(dossier, "fiches-sat"), emetteurs = { station.emetteursDe(it) })
    // The ISS's live video: which one NASA streams today, asked only when the window opens (at most hourly).
    serveur.issDirect = IssDirectPc()
    // The pass report (Journal › Rapport): read from the data folder, the levels and the space weather kept.
    journalWeb.rapport = RapportPc(journal, station, dossier,
        niveaux = { niveaux.series.getValue(NiveauxPc.CANAL).points(86_400_000L, System.currentTimeMillis()).map { it.t to it.moy } },
        kp = { serveur.espace?.etat()?.kp.orEmpty() }, ft8 = ft8Recents)
    // The reception summary of each pass (signal, time heard, decodes, against the same satellite's earlier passes): a small bounded file.
    journalWeb.bilans = journalWeb.rapport?.let { r -> BilanReceptionPc(File(dossier, "journal/bilans-reception.jsonl")) { e -> r.rapport(e, RapportPc.Forme.FICHIER) } }
    // Its SSTV pictures as the journal chose them for the pass (as received unless chosen).
    journalWeb.rapport?.montre = { e -> journalWeb.sstv.montrees(e).mapValues { it.value.fichier } }
    // What a GENESIS satellite sent during the pass: its frames read, its voice written down, its SSDV pictures.
    journalWeb.rapport?.genesis = { e -> journalWeb.rapportGenesis(e) }
    journalWeb.sstvPc = son.sstv
    // The GENESIS voice messages of a pass: heard (made into sound by libcodec2), written down by « Phonie → texte » when asked.
    journalWeb.voixWav = { nom -> telemesure.voixWav(nom) }
    // The films' subtitles: what a pass's recordings say, written down offline by « Phonie → texte »'s engine (a copy of its own, at the lowest priority).
    // The optional music engine never runs in the demo mode.
    journalWeb.musiqueIa.autorise = dossierDemo == null
    journalWeb.moteurSt = { sens -> phonie.moteurSousTitres(sens) }
    journalWeb.reglagesSt = { traduire, epel -> phonie.reglagesSousTitres(traduire, epel) }
    fun transcritVoix(o: org.json.JSONObject, seul: Boolean): String? {
        val w = telemesure.voixWav(o.optString("nom"))?.let { fr.f4ioz.satcombo.sstv.SstvSon.litWav(it) }
        return if (w == null) "son du message introuvable (libcodec2 absente ?)"
        else phonie.transcritMessage(w.first, w.second, o.optLong("debut"), o.optString("sat"), seulPermis = seul)
    }
    journalWeb.transcritVoix = { o -> transcritVoix(o, false) }
    // What a GENESIS satellite sent during a pass (telemetry made readable, SSDV pictures put together over the passes),
    // and its recordings read again on a gesture (receive only: a WAV through the decoder).
    journalWeb.genesis = telemesure.journalGenesis
    journalWeb.ssdvImage = { c -> telemesure.jpegSsdv(mapOf("cle" to c)) }
    journalWeb.relireGenesis = { e ->
        val fs = e.enregistrements.mapNotNull { n -> son.fichierEnregistrement(File(n).name) ?: File(n).takeIf { it.isFile } }
            .filter { it.name.endsWith(".wav", true) }.distinctBy { it.absolutePath }
        when {
            fs.isEmpty() -> "aucun enregistrement WAV pour ce passage"
            telemesure.relitFichiers(fs, e.satName, e.catnum) -> null
            else -> "une relecture est déjà en cours"
        }
    }
    journalWeb.etatRelecture = { telemesure.etatRelecture() }
    // A recording's satellite (its key in the file name) when it is a GENESIS one (its SatNOGS transmitter says so).
    telemesure.genesisDe = { cle ->
        station.etat.value.satellites.firstOrNull { it.name.replace(Regex("[^A-Za-z0-9-]"), "-").trim('-') == cle }
            ?.takeIf { s -> station.emetteursDe(s.catalogNumber).any { fr.f4ioz.satcombo.telemesure.RecepteurGenesis.Profil.pour(it.mode, it.baud) != null } }
            ?.let { it.name to it.catalogNumber }
    }
    // A journal pass's satellite sends GENESIS (its SatNOGS transmitter says so): its digital zones are its frames, not FT4.
    journalWeb.satelliteGenesis = { e ->
        // Those already known (nothing downloaded: the list asks it of every pass).
        e.catnum > 0 && station.emetteursConnus()[e.catnum].orEmpty().any { fr.f4ioz.satcombo.telemesure.RecepteurGenesis.Profil.pour(it.mode, it.baud) != null }
    }
    // Each live message written down by itself when it ends (the engine for it alone when « Phonie → texte » is off).
    telemesure.transcritVoix = { o -> transcritVoix(o, true) }
    kotlin.concurrent.thread(isDaemon = true, name = "satme-genesis-voix", priority = Thread.MIN_PRIORITY) {
        while (true) { Thread.sleep(5_000L); runCatching { telemesure.verifieVoix() } }
    }
    serveur.spectreJournal = spectreJournal
    serveur.carte = CartePc(station, son, sdr, adsb, datv, { textesDatv }, { serveur.qrzDatv }, ais = ais)
    serveur.iqSdr = iqSdr
    // Open to the network: a password for every other machine (drawn the first time, said in the log).
    val acces = AccesDistantPc(dossier, reseau)
    val ligneAcces = runCatching { acces.initialise() }.getOrNull()
    serveur.acces = acces
    datv.diffusion = diffusion
    // The wide band chat, tune requests by UDP: each off unless chosen in the DATV tab.
    serveur.chatLarge = ChatLargePc(station.stockage, { station.settings.callsign }).also { it.demarre() }
    serveur.accordUdp = AccordUdpPc(station.stockage, reseau, { datv.reglage },
        { r -> large.veilleArrete("arrêtée : accord reçu par UDP"); secours.manuel(r); balises.manuel(); datv.demarre(r) }, { datv.etat.actif }).also { it.relance() }
    // The DATV reception running when SatMe-PC stopped (not stopped by hand): taken up again, with its LNB supply.
    if (datv.voulue) kotlin.concurrent.thread(isDaemon = true, name = "satme-datv-reprise") {
        Thread.sleep(3_000L)
        if (!datv.etat.actif) recoisDatv(datv.reglage)?.let { println("DATV : reprise au lancement impossible : $it") }
    }
    // The IC-9700 transmitting (PTT held by a page's button, its microphone, the power): nothing keyed until asked.
    val emissionPoste = EmissionPostePc(station, { son.carteDuPoste() })
    emissionPoste.leila = { qo100.leilaEntendue() }
    emissionPoste.signauxQo100 = { qo100.signaux.recents() }
    emissionPoste.demarre()
    serveur.emissionPoste = emissionPoste
    // The SSTV cockpit: pictures composed, queued and sent one click at a time, by the Pluto (above) or by this rig.
    val sstvPoste = EmissionSstvPostePc(station.stockage, EmissionSstvPostePc.DuPc(emissionPoste), { station.settings.callsign },
        { station.stationCat.etat.value.monteeHz?.let { station.posteTxCat(it) } ?: station.stationCat.etat.value.descenteHz })
    sstvPoste.demarreBoucle()
    val cockpitSstv = CockpitSstvPc(station.stockage, File(dossier, "sstv-emission"), { station.settings.callsign }, { station.settings.manualLocator },
        emissionSstv, sstvPoste, recues = { son.sstv.images() }, fichierRecu = { son.fichierImage(it) }, planche = { planche.image(it) })
    portee.launch { while (true) { runCatching { cockpitSstv.tic() }; kotlinx.coroutines.delay(1000) } }
    serveur.sstvPoste = sstvPoste; serveur.cockpitSstv = cockpitSstv
    // What goes with each rig (its sound cards, its Icom link): kept at each connection, brought back when it is chosen again.
    val memoirePoste = MemoirePostePc(station, { son }, { emissionPoste }, { icomReseau })
    son.surCarte = { memoirePoste.carteEntree(it) }
    emissionPoste.surCarte = { memoirePoste.carteSortie(it) }
    icomReseau.surReglage = { memoirePoste.icomChange() }
    station.apresConnexionCat = { memoirePoste.apresConnexion() }
    // Gentle retry (lot « carteoccupee »): the rig's card held by another program is opened again, receive only, once it is free.
    memoirePoste.lanceReessai()
    serveur.memoirePoste = memoirePoste
    // FT8 / FT4 on the air from the FT8 tab: through the PTT above, in the decoder's slots; a contact is started by
    // the operator only, one click for one message (never chained). The demonstration simulates, its fake stations answer.
    val ft8Tx = Ft8EmissionPc(station.stockage, son.ft8, emissionPoste, { station.settings.callsign }, { station.etat.value.locator },
        liaison = { liaisonFt8(station) },
        noteur = { f, mode, note, origine ->
            val l = liaisonFt8(station)
            carnet.ajouteNumerique(f.indicatif, f.carre, f.rapportEnvoye, f.rapportRecu, note, mode, l.satellite != null,
                station.stationCat.etat.value.descenteHz, origine).also { err ->
                // As a contact typed in phone: the name, the town, and the locator when none was heard, asked of QRZ in the background (if it is set up).
                if (err == null) carnet.completeParQrz(f.indicatif)
            }
        },
        // « Mode données (USB-D) »: the IC-9700's data flags switched by the station between two Doppler rounds.
        modeDonnees = object : Ft8EmissionCoeur.ModeDonnees {
            override fun possible() = station.donneesPossibles()
            override fun pret() = station.donneesPretes()
            override fun modePoste() = station.modePoste()
            override fun remis() = station.donneesRemises()
        })
    ft8Tx.locatorCarnet = { carnet.locatorConnu(it) }
    // « Régler le niveau » and the menu warning: the IC-9700's DATA MOD / USB MOD Level, ALC and Po read by CI-V (read only).
    ft8Tx.mesuresPoste = object : Ft8EmissionCoeur.MesuresPoste {
        override fun menus() = kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(3_000L) { station.menusModulationPoste() } }
        override fun metres() = kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(1_500L) { station.metresEmissionPoste() } }
        override fun surVoieTx(bloc: () -> Unit) { kotlinx.coroutines.runBlocking { station.surVoieTxPoste { bloc() } } }
        override fun reseau() = station.catParReseau
        override fun donneesTx() = kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(1_500L) { station.donneesTxPoste() } }
        // The one menu write: USB MOD Level to 50 %, only after the operator's click in the « Régler le niveau » dialog.
        override fun usbModEcrivable() = station.usbModEcrivablePoste()
        override fun ecritUsbModLevel(valeur: Int) = kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(3_000L) { station.ecritUsbModLevelPoste(valeur) } } == true
        // Read by the PTT's own loop while keyed: never blocking here.
        override fun metresRecents() = emissionPoste.metresRecents()
        override fun pttVu() = emissionPoste.pttVuOver
    }
    // « Pourquoi pas de modulation ? »: the output card and its ALSA volume (read only; changed on a click or by « Tester en émission »).
    ft8Tx.coteCarte = ChaineSonPc({ emissionPoste }, { if (ModeDemo.actif) emptyList() else runCatching { CartesJava.noms() }.getOrDefault(emptyList()) },
        { son.carteDuPoste() }, { station.catParReseau && !station.etat.value.catSimule }, { station.etat.value.catSimule || ModeDemo.actif })
    // The TH-D72's APRS (its KISS TNC keys itself) under the same guard: a valid callsign, one frame per click.
    kiss.armement = emissionPoste.armement
    // « Puissance max »: the TH-D72's own TNC under the same limit, when the CAT drives that rig and reads its power.
    kiss.gardePuissance = { if (station.etat.value.catModele == "THD72") station.refusPuissance() else null }
    // CW from the CW tab: its own session log (not the APRS KISS's), one message per click, the rig's own keyer by CI-V 17 over USB or the simulation (default).
    val cwTx = CwEmissionPc(station.stockage, ArmementSession({ station.settings.callsign }, manuel = false),
        { simulation -> if (simulation) CwEmissionPc.CleSimulee() else CwEmissionPc.ClePoste(station) { emissionPoste.refus() ?: (if (emissionPoste.poste.etat.emet) "le poste émet déjà (PTT tenu)" else null) } },
        { station.etat.value.locator }, { station.stationCat.etat.value.monteeHz?.let { station.posteTxCat(it) } ?: station.stationCat.etat.value.descenteHz },
        poste = CwEmissionPc.PosteStation(station))
    // The keyer's speed goes to the rig at the connection and when the operator changes it or the keyer's box, never otherwise.
    station.cwManipActif = { cwTx.manipPoste }; station.cwVitesseVoulue = { cwTx.wpm }
    cwTx.apresReglageManip = { kotlin.concurrent.thread(isDaemon = true, name = "satme-cw-vitesse") { runCatching { kotlinx.coroutines.runBlocking { station.poseVitesseCwAuPoste() } } } }
    cwTx.demarre()
    serveur.cwTx = cwTx
    val manipCw = ManipCwPc(station.stockage)
    serveur.manipCw = manipCw; son.manipCw = manipCw; manipCw.demarre()
    // « Aligner la montée »: the echo of an own CW message (or of a Tune asked by a click) measured, a shift proposed, applied or taken back by a click.
    var echoCwRef: EchoCwPc? = null
    val sessionAlign = ArmementSession({ station.settings.callsign }, manuel = false)
    val alignement = AlignementMonteePc(station.stockage,
        txHz = { station.etat.value.txShiftHz }, poseTx = { station.reglageSat(txHz = it) },
        satellite = { station.etat.value.suivi?.catalogNumber ?: 0 },
        inverse = { station.etat.value.let { e -> fr.f4ioz.satcombo.domain.IndicateurBande.transpondeur(e.emetteurs.getOrNull(e.emetteur), e.emetteurs)?.invert } },
        modeRx = { station.stationCat.etat.value.mode },
        cibleCw = { cwTx.tonHz },
        dernierMessageCw = { cwTx.dernierEnvoiReel() },
        tune = { s -> ft8Tx.tune(s) }, tuneEnCours = { ft8Tx.tuneEnCours() }, tonTune = { ft8Tx.tonTuneHz() }, finTune = { ft8Tx.raison },
        arreteTune = { ft8Tx.arrete(it, pauseAuto = false) },
        journalise = { sessionAlign.journalise("ALIGNEMENT", it) },
        echoCw = { echoCwRef?.dernierEchoRecu(station.etat.value.suivi?.catalogNumber ?: 0) })
    serveur.alignement = alignement; son.alignement = alignement
    kotlin.concurrent.thread(isDaemon = true, name = "satme-alignement") { while (true) { runCatching { alignement.tic() }; Thread.sleep(200) } }
    // « Écho de soi »: my own CW searched in the downlink while a message goes out and just after it (listening only), counted pass by pass.
    val echoCw = EchoCwPc({ alignement.audio(it) }, { cwTx.dernierEnvoi() }, { cwTx.tonHz },
        passage = {
            // « Direct (sans satellite) »: no satellite brings my own note back, the echo is not looked for.
            station.etat.value.takeUnless { it.direct }?.suivi?.let { s ->
                val p = station.passageEnCours(s.catalogNumber, System.currentTimeMillis())
                EchoCwPc.Passage(s.name, s.catalogNumber, p?.first ?: 0L, p?.second ?: 0L)
            }
        }, txHz = { station.etat.value.txShiftHz },
        satelliteAuDessus = {
            station.etat.value.takeUnless { it.direct }?.suivi?.let { s -> (station.positionSatellite(s.catalogNumber, System.currentTimeMillis())?.elevationDeg ?: -1.0) >= 0.0 } ?: false
        })
    echoCwRef = echoCw
    serveur.echoCw = echoCw
    kotlin.concurrent.thread(isDaemon = true, name = "satme-echo-cw") {
        var stationsMs = 0L
        while (true) {
            runCatching { echoCw.tic() }
            // The stations the skimmer validated, noted in the pass every 5 s (read only) for the CW pass summary.
            val t = System.currentTimeMillis()
            if (t - stationsMs >= 5_000L && son.skimmer.actif) {
                stationsMs = t
                runCatching {
                    val a = son.skimmer.json(null).optJSONArray("stations")
                    if (a != null && a.length() > 0) {
                        val p = station.etat.value.suivi?.let { s -> station.passageEnCours(s.catalogNumber, t).let { EchoCwPc.Passage(s.name, s.catalogNumber, it?.first ?: 0L, it?.second ?: 0L) } }
                        for (i in 0 until a.length()) a.optJSONObject(i)?.takeIf { it.optString("statut") == "VALIDE" }?.let { o -> echoCw.entendu(o.optString("call"), o.optInt("snr"), o.optInt("wpm"), p) }
                    }
                }
            }
            Thread.sleep(400)
        }
    }
    // EME: JT65 heard on this PC's sound (off until switched on) and sent through the same rig, disarmed, simulated, one click one message.
    val jt65 = Jt65Pc(station.stockage)
    son.jt65 = jt65
    jt65.contacts = { carnet.contacts() }
    jt65.moi = { station.settings.callsign }; jt65.carre = { station.etat.value.locator }
    val jt65Tx = Jt65EmissionPc(station.stockage, ArmementSession({ station.settings.callsign }, manuel = false), emissionPoste, { station.settings.callsign }, { station.etat.value.locator },
        { station.stationCat.etat.value.monteeHz?.let { station.posteTxCat(it) } ?: station.stationCat.etat.value.descenteHz },
        satelliteSuivi = { liaisonFt8(station).satellite != null }, decalageHorloge = { jt65.decalageHorloge() })
    jt65Tx.demarreBoucle()
    serveur.jt65 = jt65; serveur.jt65Tx = jt65Tx
    // The Moon's Doppler on the rig (split, written by the CAT loop, never while keyed) and the echo test's receiving side.
    val dopplerEme = DopplerEmePc(station.stockage, { station.etat.value.observateur }, { station.emeCible = it }, { station.emeEtat }, { station.emeAppliquee })
    dopplerEme.demarreBoucle()
    val echoEme = EchoPc(station.stockage,
        delaiAttendu = { station.etat.value.observateur?.let { o -> fr.f4ioz.satcombo.domain.EmeLune.delaiEcho(fr.f4ioz.satcombo.domain.EmeLune.point(o.latDeg, o.lonDeg, o.altMeters, System.currentTimeMillis(), 144.0).distKm) } ?: 2.55 },
        decalageAttendu = { if (dopplerEme.actif) 0.0 else dopplerEme.dopplerMaintenant() })
    son.echo = echoEme
    jt65Tx.auDebutEcho = { echoEme.debutCycle(it) }
    serveur.dopplerEme = dopplerEme; serveur.echoEme = echoEme
    station.donneesFt8 = { ft8Tx.veutDonnees || jt65Tx.veutDonnees }
    // The operator's own PTT (the rig keyed, neither FT8/FT4 nor the CW doing it): the page asks « tu parles ? » when the rig is held in data mode.
    ft8Tx.pttManuel = { station.pttALaMain() && !ft8Tx.emet && cwTx.etat() != CwEmissionPc.Etat.EN_EMISSION }
    // FT8/FT4 listening: the CAT's Doppler by 4 Hz steps, not 20 (a 20 Hz sawtooth in the audio kills FT8, hurts FT4).
    station.dopplerFinFt8 = { son.ft8.enMarche }
    // The steps the CAT still leaves (the loop's round) taken out of the decoder's copy of each slot.
    son.ft8.ecartDoppler = { t -> station.stationCat.decalageAudioHz(t) }
    // No mode written while the rig is keyed, by FT8/FT4 or anyone else's PTT.
    station.posteEmet = { emissionPoste.poste.etat.emet || ft8Tx.emet || cwTx.etat() == CwEmissionPc.Etat.EN_EMISSION }
    ft8Tx.demarreBoucle()
    serveur.ft8Tx = ft8Tx
    // The pile-up: what the log knows, and the seconds a caller has left with the satellite followed.
    // Terrestrial (no satellite link), « new country / new square » counts the terrestrial contacts of the rig's band only (Pileup.connuDe).
    ft8Tx.connu = {
        val c = carnet.contacts().map { fr.f4ioz.satcombo.domain.Pileup.Contact(it.callsign, it.theirLocator, it.satName, it.downlinkMhz, it.timeMs) }
        val terrestre = liaisonFt8(station).satellite == null
        val bande = station.stationCat.etat.value.descenteHz?.let { fr.f4ioz.satcombo.data.Adif.band(it / 1e6) }
        fr.f4ioz.satcombo.domain.Pileup.connuDe(c, terrestre, bande, { fr.f4ioz.satcombo.domain.Dxcc.entite(it)?.nom }, System.currentTimeMillis())
    }
    // Terrestrial, « already worked » counts per band and UTC day (option C, 14/12): the rig's band, as the pile-up reads the log.
    ft8Tx.bande = { station.stationCat.etat.value.descenteHz?.let { fr.f4ioz.satcombo.data.Adif.band(it / 1e6) } }
    // « Already worked on this pass »: the pass of the satellite followed (AOS to LOS); none (QO-100, terrestrial): the coeur's 30-minute window.
    // « Direct (sans satellite) »: « never the same station twice on a pass » becomes « not twice within the hour » (a window that began an hour ago).
    ft8Tx.passage = { station.etat.value.let { e -> if (e.direct) System.currentTimeMillis().let { t -> fr.f4ioz.satcombo.station.ModeDirect.dejaDepuis(t) to (t + 1L) } else e.suivi?.let { sat -> e.passage?.takeIf { it.catalogNumber == sat.catalogNumber }?.let { it.aosEpochMs to it.losEpochMs } } ?: (null to null) } }
    val prioritePile = fr.f4ioz.satcombo.domain.PrioriteFt()
    ft8Tx.restantLos = { a ->
        val sat = station.etat.value.suivi; val loc = a.locator
        if (sat == null || loc == null) null else System.currentTimeMillis().let { now -> prioritePile.vue(sat, loc, now)?.restantS(now) }
    }
    // « Trafic satellite » (module off until switched on): presets, SO-50's arming, CW and voice memories, APRS by
    // satellite, through the same PTT; every over from an operator's click, no beacon; a position only when chosen for the frame.
    val traficLeo = TraficLeoPc(station.stockage, emissionPoste, File(dossier, "trafic"), { TraficLeoPc.situation(station) },
        { station.settings.callsign }, { station.etat.value.locator },
        sourceAprs = { fr.f4ioz.satcombo.aprs.EmissionKiss.source(station.settings) },
        positionAprs = { choix -> station.etat.value.observateur?.let { o -> fr.f4ioz.satcombo.aprs.EmissionKiss.positionChoisie(station.settings, choix, o.latDeg, o.lonDeg) } },
        aprsEmis = { t, quand -> son.aprs.ajouteEmis(t, quand) },
        rearme = { station.stationCat.oublieArmement() },
        tonArme = { station.stationCat.tonArme to station.stationCat.armements })
    station.ctcssVoulu = { traficLeo.ctcssVoulu() }
    // « Direct (sans satellite) »: the APRS of the ground goes on the rig's own dial, read as the dial of the « Poste » tab reads it.
    traficLeo.direct = { station.etat.value.direct }
    traficLeo.posteDirect = { station.stationCat.etat.value.let { ce -> (ce.monteeHz ?: ce.descenteHz)?.let { station.posteTxCat(it) } } to station.modePoste() }
    emissionPoste.gardeTrafic = { traficLeo.garde() }
    station.posteEmet = { emissionPoste.poste.etat.emet || ft8Tx.emet || traficLeo.emet || cwTx.etat() == CwEmissionPc.Etat.EN_EMISSION }
    traficLeo.demarreBoucle()
    serveur.traficLeo = traficLeo
    // Automatic APRS by the ISS (behind its lock): through the KISS radio when it is connected and armed, else the IC-9700's APRS transmitter.
    val aprsAuto = aprsAutomatique(station, son, kiss, traficLeo)
    serveur.aprsAuto = aprsAuto
    // APRS OTA (aprsota.org): the bot's messages read from the APRS tab's inbox, each frame one click through the KISS radio or the satellite path.
    val ota = AprsOtaPc(station.stockage, { station.settings.callsign }, { station.etat.value.locator },
        { fr.f4ioz.satcombo.aprs.MessagesAprs.boite(son.aprs.paquets, station.settings.callsign) },
        envoieMessage = { voie, texte, chemin, confirme ->
            if (voie == "satellite") traficLeo.envoieAprs("message", fr.f4ioz.satcombo.domain.AprsOta.BOT, texte, null, true)
            else kotlinx.coroutines.runBlocking { kiss.emet("message", fr.f4ioz.satcombo.domain.AprsOta.BOT, texte, true, chemin, confirme, null, geste = true) }
        },
        envoiePosition = { voie, choix, texte, chemin, confirme ->
            if (voie == "satellite") traficLeo.envoieAprs("position", "", texte, choix, false)
            else kotlinx.coroutines.runBlocking { kiss.emet("position", "", texte, false, chemin, confirme, choix, geste = true) }
        },
        note = { q, satellite ->
            carnet.ajouteNumerique(q.indicatif, q.carre, "", "", q.commentaire, q.mode, satellite, null)
        })
    serveur.aprsOta = ota
    kotlin.concurrent.thread(isDaemon = true, name = "satme-aprs-ota") { while (true) { runCatching { ota.maj() }; Thread.sleep(2_000) } }
    // The Ulanzi TC001 clock (AWTRIX 3) as the station's display: off until ticked, display only, its own thread.
    var horlogeEmetMs = 0L; var horlogeEmet = false
    val horloge = HorlogeAwtrixPc(station.stockage, dossier, contexte = {
        val e = station.etat.value; val now = System.currentTimeMillis()
        val suivi = e.suivi
        val favoris = e.favoris
        val pass = e.passages.filter { it.losEpochMs > now }.let { l ->
            (if (suivi != null) l.filter { it.catalogNumber == suivi.catalogNumber } else l.filter { it.catalogNumber in favoris }.ifEmpty { l }).minByOrNull { it.aosEpochMs }
        }
        val ce = station.stationCat.etat.value
        val duJour = now - Math.floorMod(now, 86_400_000L)
        val contacts = carnet.contacts().filter { it.timeMs >= duJour }
        val entendus = son.ft8.entendus.filter { now - it.tranche < 30 * 60_000L }
        // « On the air » read at most every two seconds (it builds the transmit states' JSON).
        if (now - horlogeEmetMs >= 2_000L) {
            horlogeEmetMs = now
            horlogeEmet = ft8Tx.emet || runCatching { emissionPoste.json(null).optBoolean("emet") || jt65Tx.json().optBoolean("emet") || cwTx.json().optBoolean("emet") }.getOrDefault(false)
        }
        val r = station.stationRotor.etat.value
        ContexteHorloge(
            maintenantMs = now, demo = ModeDemo.actif,
            passage = pass?.let { PassageHorloge(it.satName, it.aosEpochMs, it.losEpochMs) },
            elevationDeg = if (pass != null && suivi != null && pass.catalogNumber == suivi.catalogNumber && now in pass.aosEpochMs..pass.losEpochMs) e.position?.elevationDeg else null,
            rxHz = ce.descenteHz, txHz = ce.monteeHz, mode = ce.mode,
            qsoJour = contacts.size, dernierQso = contacts.maxByOrNull { it.timeMs }?.callsign,
            stationsFt = entendus.mapNotNull { it.appelant }.toSet().size, cqFt = entendus.count { it.texte.startsWith("CQ ") },
            appelants = ft8Tx.appelantsPourBoitier(),
            emission = horlogeEmet, autoActive = ft8Tx.autoMarche || aprsAuto.marche,
            probleme = (e.catModele.isNotBlank() && !e.catConnecte) || (r.rotorEnabled && !r.rotorConnected),
            stops = serveur.stopsVus.get(),
            azimutDeg = if (pass != null && suivi != null && pass.catalogNumber == suivi.catalogNumber && now in pass.aosEpochMs..pass.losEpochMs) e.position?.azimuthDeg else null,
            dopplerHz = e.position?.takeIf { it.elevationDeg > 0.0 }?.let { p -> ce.descenteHz?.let { dl -> Math.round(-p.rangeRateKmS / 299_792.458 * dl) } },
            indicatif = station.settings.callsign, locator = e.locator,
        )
    }, moduleActif = { "horloge" !in fr.f4ioz.satcombo.demo.ModulesStation.coupes(station.stockage) })
    serveur.horloge = horloge
    horloge.demarreBoucle()
    // The Yeelight light strip as a mood light: off until ticked, each effect its own box, display only, its own thread (nothing waits for it).
    var ledEmetMs = 0L; var ledEmet = false; var ledConnusMs = 0L; var ledConnus: Set<String> = emptySet()
    val bandeLed = BandeYeelightPc(station.stockage, contexte = {
        val e = station.etat.value; val now = System.currentTimeMillis()
        val suivi = e.suivi
        val pass = if (suivi == null) null else e.passages.filter { it.catalogNumber == suivi.catalogNumber && it.losEpochMs > now }.minByOrNull { it.aosEpochMs }
        val enPassage = pass != null && now in pass.aosEpochMs..pass.losEpochMs
        if (now - ledEmetMs >= 500L) {
            ledEmetMs = now
            ledEmet = ft8Tx.emet || runCatching { emissionPoste.json(null).optBoolean("emet") || jt65Tx.json().optBoolean("emet") || cwTx.json().optBoolean("emet") || emission.etat.emet || emissionSstv.etat.emet }.getOrDefault(false)
        }
        if (now - ledConnusMs >= 5_000L) {
            ledConnusMs = now
            ledConnus = runCatching {
                val k = HashSet<String>()
                for (c in carnet.contacts()) {
                    fr.f4ioz.satcombo.domain.Dxcc.entite(c.callsign)?.let { k += "P:" + it.nom }
                    c.theirLocator.trim().uppercase().takeIf { it.length >= 4 }?.let { k += "C:" + it.take(4) }
                }
                k
            }.getOrDefault(ledConnus)
        }
        fr.f4ioz.satcombo.led.ContexteLed(now, emission = ledEmet, aosMs = pass?.aosEpochMs, losMs = pass?.losEpochMs,
            elevationDeg = if (enPassage) e.position?.elevationDeg else null, auSoleil = if (enPassage) e.position?.sunlit else null,
            appelants = ft8Tx.appelantsPourBoitier().map { it.first }.toSet(), connus = ledConnus)
    }, enDemo = { ModeDemo.actif })
    serveur.bandeLed = bandeLed
    bandeLed.demarreBoucle()
    // The ISS beacon announces a dummy point: its real position, from the orbit, at the time each frame was heard.
    son.aprs.positionIss = { t -> station.positionSatellite(25544, t)?.let { it.latDeg to it.lonDeg } }
    Thread({ while (true) { runCatching { aprsAuto.tic() }; runCatching { son.aprs.corrigeIss() }; Thread.sleep(3_000) } }, "satme-aprs-auto").apply { isDaemon = true; start() }
    ft8Tx.journalTx = { t, ligne -> journal.ft.ecritTx(t, ligne) }
    ft8Tx.dialHz = { station.stationCat.etat.value.let { it.descenteHz to it.monteeHz } }
    if (ModeDemo.actif) {
        val ft8Demo = Ft8DemoPc(son.ft8, { station.settings.callsign })
        ft8Tx.auEnvoi = { tx, debut, hz -> ft8Demo.envoye(tx, debut, hz) }
        kotlin.concurrent.thread(isDaemon = true, name = "satme-ft8-demo") { while (true) { runCatching { ft8Demo.tic() }; Thread.sleep(20) } }
    }
    // QO-100's narrow band by the Pluto (SSB, CW, digital) and the uplink profiles: nothing keyed until a button is held,
    // every start back into the dummy load; LEILA heard while transmitting cuts it.
    val pontVara = fr.f4ioz.satcombo.pc.vara.PontSonVara()
    val emissionBe = EmissionBandeEtroitePc(station.stockage, indicatif = { station.settings.callsign },
        plutoHote = { sdr.plutoHote }, plutoPort = { sdr.plutoPort },
        plutoOccupe = { if (sdr.plutoEnReception) "l'ADALM-PLUTO reçoit (onglet SDR) : arrêter cette réception d'abord"
            else if (sdr.adsbTient() == SdrPc.PLUTO) SdrPc.ADSB_TIENT_PLUTO
            else if (datv.sdrTenu == fr.f4ioz.satcombo.datv.Datv.PLUTO) "l'ADALM-PLUTO reçoit la DATV : arrêter cette réception d'abord" else null },
        autreEmission = {
            if (emission.etat.emet) "une émission DATV est en cours : l'arrêter d'abord"
            else if (emissionSstv.etat.emet) "une émission SSTV est en cours : l'arrêter d'abord"
            else if (iq.enCours) iqEnCours
            else if (emissionPoste.poste.etat.emet) "l'IC-9700 émet : relâcher son PTT d'abord"
            else if (ft8Tx.arme) "FT8/FT4 en émission par l'IC-9700 (onglet FT8/FT4) : l'arrêter d'abord" else null
        },
        gainMaxDb = { emission.gainMaxDb }, reseauAutorise = { station.txReseauEffectif },
        descenteCockpit = { station.qo100.etat.value.descenteHz },
        signauxQo100 = { qo100.signaux.recents() }, leila = { qo100.leilaEntendue() },
        cartes = { son.son.appareils().map { it.nom } },
        // VARA SAT's modem output (its virtual card's monitor): read by the bridge, never by a sound-card name lookup.
        ouvreCarte = { nom, recoit ->
            if (nom == fr.f4ioz.satcombo.pc.vara.PontSonVara.CARTE_TX) pontVara.captureTx(recoit)
            else son.son.capture(nom, recoit).let { (r, err) -> r?.second to err } },
        locator = { station.settings.manualLocator }, dossierVoix = java.io.File(dossier, "voix-qo100"))
    beRef = emissionBe
    emissionPoste.autreEmission = { if (emissionBe.emet) beEnCours else null }
    emissionBe.demarre()
    serveur.emissionBe = emissionBe
    // The antenna polarisation switch (an ESP32 on USB, or the virtual one): nothing opened until a port is chosen;
    // never a command to an antenna SatMe transmits through (the band from the frequency, both when unknown).
    val polarisation = PolarisationPc(station, dossier)
    polarisation.emissions = {
        buildList {
            // FT8/FT4 armed: keyed in its next slot, so its antenna is held between overs too.
            if (emissionPoste.poste.etat.emet || ft8Tx.arme) add(station.stationCat.etat.value.monteeHz)
            if (emissionBe.emet) add(emissionBe.cadranHz)
            if (emissionSstv.etat.emet) add(emissionSstv.etat.frequenceHz.takeIf { it > 0 })
            if (emission.etat.emet) add(emission.etat.frequenceKhz.takeIf { it > 0 }?.let { it * 1000L })
        }
    }
    polarisation.sstvEnCours = { son.sstv.etat.value.mode.isNotEmpty() }
    polarisation.niveauSdr = { sdr.etat.value.takeIf { it.actif && !sdr.fictif && sdr.suitSatellite }?.niveauDb?.toDouble() }
    polarisation.demarre()
    serveur.polarisation = polarisation
    // VARA SAT (module, off unless ticked): the modem under Wine fed by the QO-100 receiver's sound; lot 1, reception only.
    val varaSat = fr.f4ioz.satcombo.pc.vara.VaraSatPc(java.io.File(dossier, "vara"), station.stockage, { station.settings.callsign }, diffusion,
        simule = { ModeDemo.actif || System.getProperty("satme.varaSimule") == "1" }, demo = { ModeDemo.actif },
        chaine = fr.f4ioz.satcombo.pc.vara.ChaineBePluto(emissionBe), reseauAutorise = { station.txReseauEffectif }, pont = pontVara,
        recus = java.io.File(dossier, "vara-sat/recus"), winlink = java.io.File(dossier, "vara-sat/winlink"))
    serveur.varaSat = varaSat
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { varaSat.arrete() } })
    // HTTPS for the remote page (its microphone needs it): off unless chosen on this PC.
    serveur.certificat = CertificatPc(dossier)
    // The station's frequency for logging programs (rigctld protocol): off unless chosen in Réglages › Interfaces.
    val rigctld = RigctldPc(station, sdr, reseau) { emission.etat.emet || emissionSstv.etat.emet || iq.enCours || emissionPoste.poste.etat.emet || emissionBe.emet }
    rigctld.demarreSiActif()
    serveur.rigctld = rigctld
    // The USB volume knob as a VFO (Linux): off unless chosen in Réglages › Interfaces; receive tuning only.
    val molette = MoletteUsbPc(station.stockage, station.settings, mondeMolette(station, sdr))
    // Or relayed to another station (Réglages › Molette › Relais): its session kept here, never its password.
    val relaisMolette = RelaisMolettePc(File(dossier, "relais-molette.properties"))
    molette.relais = relaisMolette
    molette.demarre()
    serveur.molette = molette
    serveur.relaisMolette = relaisMolette
    // The box of keys on the desk (Mirabox N3, Linux): off unless chosen in Réglages › Interfaces; safe, receive-side actions only.
    val boitier = GestionnaireBoitierPc(station.stockage, mondeBoitier(station, ft8Tx),
        tellusMonde = ClientTellusBoitier({ station.stockage.getString("pc_boitier_tellus_url", "http://127.0.0.1:8093") ?: "http://127.0.0.1:8093" }))
    if (!ModeDemo.actif) boitier.demarre()
    serveur.boitier = boitier
    serveur.boitierProg = ProgrammationBoitier(boitier, IconesUtilisateur(File(dossier, "boitier/icones")))
    // Spoken announcements: off unless chosen in Réglages › Annonces; read from the objects above, said by the browser or this PC.
    // The SDR speaker lowered while either speaks: the lowest level asked wins.
    val baisseSdr = BaisseSon { sdr.gainHautParleur = it }
    var annoncesRef: AnnoncesPc? = null
    val suiviCw = AnnoncesPc.SuiviCw()
    val annonces = AnnoncesPc(station.stockage, {
        val a = annoncesRef ?: return@AnnoncesPc null
        instantaneAnnonces(station, son, sdr, qo100, datv, textesDatv, adsb, suiviCw,
            avions = a.reglages.veut(fr.f4ioz.satcombo.annonces.Annonces.Sorte.AVION),
            emissions = buildMap {
                if (emission.etat.emet) put("DATV", emission.etat.frequenceKhz.takeIf { it > 0 }?.let { it * 1000L })
                if (emissionSstv.etat.emet) put("SSTV", null)
                if (iq.enCours) put("correction I Q", null)
                if (emissionPoste.poste.etat.emet) put("IC-9700", null)
                if (emissionBe.emet) put("BLU Pluto", emissionBe.cadranHz)
            })
    }, { station.settings.callsign }, gainSdr = { baisseSdr.regle("annonces", it) })
    annoncesRef = annonces
    // « Traduction parlée »: each over translated said by a synthetic voice (off unless chosen; never transmitted).
    val parole = ParolePc(station.stockage, phonie.install, { phonie.install.python(phonie.python) }, { if (phonie.cible == PhoniePc.WHISPER) "en" else phonie.cible },
        baisse = { baisseSdr.regle("parole", it) }, flux = true)
    phonie.ecouteParole = { parole.entendu(it) }
    // Said aloud: the overs cut at each phrase's end, translated apart (the voice starts sooner).
    phonie.parPhrase = { parole.actif }
    // The DATV's overs said where its sound is heard, that sound lowered here meanwhile.
    parole.sortiesDatv = { datv.sorties() }
    datv.gainParole = { parole.gainDatv }
    textesDatv.parole = { parole.datvActif }
    if (parole.actif) parole.demarre()
    serveur.parole = parole
    portee.launch { while (true) { runCatching { annonces.tic() }; kotlinx.coroutines.delay(1000) } }
    serveur.annonces = annonces
    // « Agenda › SSTV »: the campaigns kept; the auto-pilot receives their passes once its master switch is on (off by default).
    val autopilote = AutoPiloteSstvPc(station, dossier)
    autopilote.son = son
    autopilote.sdr = sdr
    autopilote.montage = serveur.montage
    autopilote.telemesure = telemesure
    autopilote.prendSource = { nom -> serveur.prendSource(son, nom) }
    autopilote.emissionEnCours = {
        if (emission.etat.emet) "émission DATV" else if (emissionSstv.etat.emet) "émission SSTV" else if (iq.enCours) "correction I/Q"
        else if (emissionPoste.poste.etat.emet) "émission IC-9700" else if (emissionBe.emet) "émission BLU Pluto" else null
    }
    autopilote.annonce = { t ->
        val r = annonces.reglages
        if (r.on && r.veut(fr.f4ioz.satcombo.annonces.Annonces.Sorte.AOS)) annonces.file.propose(fr.f4ioz.satcombo.annonces.Annonces.Sorte.AOS, t)
    }
    serveur.autopilote = autopilote
    // The automatic mode and the appointments: never a contact, a picture or a campaign's pass cut by another satellite.
    val retient = RetientSuiviPc({ serveur.emetEnCeMoment() || station.pttALaMain() },
        { son.sstv.recoit() && (station.etat.value.position?.elevationDeg ?: -90.0) >= 0.0 }, { autopilote.pilote.enCours?.campagne?.nom })
    station.retientSuivi = retient::raison
    station.reservesVeille = autopilote::reserves
    // The GENESIS recordings of the last days read again once, in the background, never near a pass of the auto-pilot.
    telemesure.occupe = { autopilote.occupe() }
    if (!ModeDemo.actif) telemesure.rejoueAnciens()
    portee.launch { while (true) { runCatching { autopilote.tic() }; retient.tic(); kotlinx.coroutines.delay(1000) } }
    // « Agenda › Activités à venir »: the online sources (on by default, each one can be turned off), read at their own pace.
    val activites = if (ModeDemo.actif) ActivitesPc(station, dossier, fictives = GenerateurDemo::activites) else ActivitesPc(station, dossier)
    // « Activer l'auto-pilote » on an SSTV activity: its campaign made, kept and switched on here.
    activites.autopilote = autopilote
    serveur.activites = activites
    // « Agenda › Calendrier »: what is planned, month by month (read only).
    serveur.calendrier = CalendrierPc(station, { autopilote }, { activites })
    // The SSTV gallery sorted by slide (marks, groups, the footer read) and the series' timetable.
    val classement = ClassementSstvPc(son.sstv, station, { activites }, { autopilote })
    // The AI reading waits for a picture under way on either decoder.
    classement.autreRecoit = { son.sstvQo100.recoit() }
    serveur.classement = classement
    planche.classement = classement
    planche.montage = serveur.montage
    // The journal's SSTV versions and report panels read through the sheet's events, corrections and montage.
    journalWeb.planche = planche
    // The SSTV options: the missing slide's notice, each pass's sound and how long it is kept, the QSL, the ARISS pack.
    val optionsSstv = OptionsSstvPc(station, son, classement, { activites }, dossier)
    optionsSstv.annonce = { t ->
        val r = annonces.reglages
        if (r.on && r.veut(fr.f4ioz.satcombo.annonces.Annonces.Sorte.AOS)) annonces.file.propose(fr.f4ioz.satcombo.annonces.Annonces.Sorte.AOS, t)
    }
    son.enregistreSerie = { optionsSstv.enregistreSerie() }
    // « Toujours enregistrer le son pendant le décodage SSTV »: the sound kept, the pulses of pictures left undecoded found in it.
    son.toujoursEnregistrer = { optionsSstv.options.toujoursEnregistrer }
    ZonesEnregPc(son) { serveur.occupation().passageEnCours }.also { optionsSstv.zonesEnreg = it; journalWeb.zonesEnreg = it }
    // « Re-décoder chaque image à la fin »: each picture kept live, decoded again from its sound in the background.
    // A better version kept: its IA made too when the picture has it (the automatic IA, below).
    var iaApresCorrection: (String) -> Unit = {}
    val redecodageAuto = fr.f4ioz.satcombo.sstv.RedecodageAuto(classement.corrections.api.corrections, { optionsSstv.options.redecodeFin },
        fini = { png, issue -> if (issue.fiche != null) iaApresCorrection(png) })
    son.sstv.imageGardee = { d, s -> redecodageAuto.demande(d, s, force = fr.f4ioz.satcombo.sstv.RedecodageAuto.horlogeAFaire(s)) }
    // A picture joined late, decoded again from its true start (its header, its first rows): kept when it marks better.
    son.sstv.rattrapage = { d, s, v -> classement.corrections.api.corrections.gardeSiMieux(d, s, v).fiche != null && run { iaApresCorrection(s.fileName); true } }
    // « Réunir »: two partial pictures put together from the pass recording when their own sounds are gone.
    son.sstv.enregistrementDe = { son.fichierEnregistrement(it) }
    serveur.optionsSstv = optionsSstv
    classement.occupationRaison = { runCatching { serveur.occupation().raisonPourIa }.getOrDefault("") }
    classement.fenetresSuivies = { runCatching { serveur.occupation().let { o -> if (o.debutMs != null && o.finMs != null) listOf(o.debutMs to o.finMs) else emptyList() } }.getOrDefault(emptyList()) }
    classement.reglagesIa = { optionsSstv.options.let { Triple(it.iaLecture, it.iaLectureUrl, it.iaLectureModele) } }
    // The pictures' finish: their colour set right (SSTV › Réglages' defaults, picture by picture), and the « IA » once
    // its model is installed (ia/, downloaded only when asked).
    val iaSstv = IaSstvPc(dossier) { optionsSstv.options.iaFils }
    val retouches = classement.corrections.retouches { optionsSstv.options.defautsRetouche }
    if (iaSstv.installe()) retouches.ia = iaSstv
    optionsSstv.ia = iaSstv
    optionsSstv.retouches = retouches
    optionsSstv.iaPrete = { pret -> retouches.ia = if (pret) iaSstv else null }
    // The optional AI engines installed in one click (the page) or by installe-satme.sh, through /api/moteurs-ia: Ollama and
    // its vision model, ACE-Step (music), FLUX (illustration), and the older ones seen through the same door. Installs made by
    // hand are found and left as they are. SATME_MOTEURS_IA_SIMULE=1: nothing downloaded (fake files), to try the page.
    val simuleIa = System.getenv("SATME_MOTEURS_IA_SIMULE") == "1"
    val moteursIa = MoteursIaPc(System.getenv("SATME_MOTEURS_IA_DOSSIER")?.takeIf { it.isNotBlank() }?.let { File(it) } ?: dossier,
        if (simuleIa) OutilsInstallIaSimules(lenteurMs = 400) else OutilsInstallIaReels(), simuleIa,
        { station.stockage.getString("pc_musique_script", null)?.trim()?.takeIf { it.isNotEmpty() }?.let { File(it) } ?: File(dossier, "musique/genere.sh") },
        { station.stockage.getString("pc_image_script", null)?.trim()?.takeIf { it.isNotEmpty() }?.let { File(it) } ?: File(dossier, "image-ia/genere.sh") },
        { optionsSstv.options.iaLectureUrl }, { optionsSstv.options.iaLectureModele })
    moteursIa.refusDemo = { if (simuleIa) null else ModeDemo.refus("l'installation des moteurs d'IA") }
    moteursIa.occupe = {
        val maintenant = System.currentTimeMillis(); val e = station.etat.value
        (listOfNotNull(e.passage) + e.passagesSuivi).firstOrNull { it.aosEpochMs - 10 * 60_000L <= maintenant && maintenant <= it.losEpochMs + 60_000L }
            ?.let { fr.f4ioz.satcombo.i18n.tf("mia_passage_de", it.satName, maxOf(0L, (it.aosEpochMs - maintenant) / 60_000L)) }
            ?: runCatching { serveur.occupation().raisonPourIa }.getOrDefault("").ifBlank { null }
    }
    fun suiviIa(i: InstallPhoniePc.Installation) = org.json.JSONObject().put("enCours", i.enCours).put("etape", i.etape).put("erreur", i.erreur)
    moteursIa.externes += MoteurExterneIa("whisper", fr.f4ioz.satcombo.i18n.t("mia_x_whisper"), "1,6 Go", "MIT",
        { phonie.install.python(phonie.python) != null && phonie.install.modeles.listFiles()?.isNotEmpty() == true },
        { phonie.action("/api/phonie/moteur", mapOf("installe" to "1")); null }, { suiviIa(phonie.install.installation) })
    moteursIa.externes += MoteurExterneIa("traduction", fr.f4ioz.satcombo.i18n.t("mia_x_traduction"), "0,3 Go", "MIT, CC0, CC-BY",
        { val c = if (phonie.cible == PhoniePc.WHISPER) "fr" else phonie.cible
          phonie.install.pairesInstallees().containsAll(InstallPhoniePc.pairesPour(phonie.languesTraduction, c)) },
        { if (phonie.install.python(phonie.python) == null) fr.f4ioz.satcombo.i18n.t("mia_x_whisper_dabord")
          else { phonie.action("/api/phonie/moteur", mapOf("installeTraduction" to "1")); null } }, { suiviIa(phonie.install.installationTraduction) })
    moteursIa.externes += MoteurExterneIa("voix", fr.f4ioz.satcombo.i18n.t("mia_x_voix"), "0,3 Go", "CC0, CC-BY 4.0, domaine public",
        { phonie.install.voixPresentes().containsAll(VOIX_IA) },
        { if (phonie.install.python(phonie.python) == null) fr.f4ioz.satcombo.i18n.t("mia_x_whisper_dabord")
          else { parole.action(mapOf("installeVoix" to VOIX_IA.joinToString(","))); null } }, { suiviIa(phonie.install.installationVoix) })
    moteursIa.externes += MoteurExterneIa("clonage", fr.f4ioz.satcombo.i18n.t("mia_x_clonage"), "0,5 Go", "MIT",
        { phonie.install.clonageInstalle() }, { parole.action(mapOf("installeClone" to "1")); null }, { suiviIa(phonie.install.installationClone) })
    moteursIa.externes += MoteurExterneIa("scunet", fr.f4ioz.satcombo.i18n.t("mia_x_scunet"), "0,2 Go", "Apache-2.0 (SCUNet), MIT (ONNX Runtime)",
        { iaSstv.installe() }, { if (iaSstv.installe { optionsSstv.iaPrete(true) }) null else fr.f4ioz.satcombo.i18n.t("mia_deja_en_cours") },
        { org.json.JSONObject().put("enCours", iaSstv.enCours).put("etape", iaSstv.etape).put("erreur", iaSstv.erreur)
            .put("progres", iaSstv.recus.toDouble() / IaSstvPc.FICHIERS.sumOf { it.octets }) })
    serveur.moteursIa = moteursIa
    // SatMe's own Ollama (installed by SatMe, nothing answering): started beside SatMe-PC, stopped with it.
    if (!ModeDemo.actif) kotlin.concurrent.thread(isDaemon = true, name = "satme-ollama") { moteursIa.ollama.demarreSiBesoin() }
    // « Débruitage IA automatique » (off by default): each noisy picture received, in the background; the site told when done.
    var siteIa: (String) -> Unit = {}
    val iaAuto = fr.f4ioz.satcombo.sstv.IaAuto(retouches, { optionsSstv.options.regleIaAuto },
        fini = { png, issue -> if (issue == fr.f4ioz.satcombo.sstv.IaAuto.FAITE) siteIa(png) },
        corrigee = { g, png -> classement.corrections.api.corrections.corrigee(g, png)?.let { File(fr.f4ioz.satcombo.sstv.CorrectionsGalerie.dossier(g), it.fichier) } })
    optionsSstv.iaAuto = iaAuto
    iaApresCorrection = { png -> iaAuto.apresCorrection(son.sstv.dossier, png) }
    // « Réglages › Envoyer vers un site web »: the SSTV pictures, planches, reports, contacts and videos sent to the owner's site (or a folder),
    // each kind by itself, at a click or never; a queue on disk sent again until the site takes it.
    val site = SitePc(station.stockage, dossier)
    val sourcesSite = SourcesSitePc(son.sstv, planche, carnet, station, File(dossier, "exports"),
        telemesure.paquets.assemblage, File(dossier, "telemesure/ssdv"))
    // An SSDV picture growing: sent again (Automatique, or Sur clic once sent by hand) when quiet or complete.
    telemesure.paquets.assemblage.surAjout = { ph -> site.nouveauPaquetSsdv(ph.id, ph.complete) }
    site.sources = { g, ref -> sourcesSite.contenu(g, ref) }
    site.planchesRemplies = { planche.planches().filter { it.images.isNotEmpty() }.map { it.id } }
    // The site gets the version chosen as it is now (as received while the IA is still to come), then the IA's once made.
    sourcesSite.versionSstv = { site.versionSstv }
    siteIa = { png -> runCatching { site.iaFaite(png) } }
    classement.corrections.api.iaFaite = { png -> siteIa(png) }
    // What is written in each picture (its sender, the one called, the square), read on this PC once its models are installed;
    // the site gets the picture with its sender.
    val lectureSstv = LectureSstvPc(station.stockage, dossier, { son.sstv.dossier }, { carnet.contacts().map { it.callsign } }, { station.settings.callsign },
        occupe = { son.sstv.recoit() || son.sstvQo100.recoit() || serveur.occupation().passageEnCours })
    lectureSstv.gardeMoteur = { iaSstv.installe() }
    iaSstv.gardeMoteur = { lectureSstv.lecteur.installe() }
    optionsSstv.lecture = lectureSstv
    sourcesSite.emetteurLu = { lectureSstv.emetteurSur(it) }
    cockpitSstv.lecture = { nom -> lectureSstv.elements(nom)?.let { lectureSstv.emetteurSur(nom) to it.locators.firstOrNull().orEmpty() } }
    lectureSstv.demarre()
    moteursIa.externes += MoteurExterneIa("lecture", fr.f4ioz.satcombo.i18n.t("mia_x_lecture"), "31 Mo", "Apache-2.0 (PP-OCRv6), MIT (ONNX Runtime)",
        { lectureSstv.lecteur.installe() }, { lectureSstv.action("installer") { "" }?.let { fr.f4ioz.satcombo.i18n.t("mia_deja_en_cours") } },
        { lectureSstv.lecteur.etat().let { e -> org.json.JSONObject().put("enCours", e.getBoolean("enCours")).put("etape", e.getString("etape")).put("erreur", e.getString("erreur"))
            .put("progres", e.getLong("recus").toDouble() / maxOf(1L, e.getLong("total"))) } })
    son.sstv.nouvelleImage = { nom, _ -> lectureSstv.recue(nom) { site.nouvelleImage(nom) }; iaAuto.demande(son.sstv.dossier, nom) }
    carnet.ecouteurs += { c -> site.nouveauContact(c.timeMs) }
    serveur.relectureAprs = RelectureAprsPc(son.aprs, { son.enregistrements() }, { f -> journal.debutPrecis(f) }, { serveur.occupation().passageEnCours }, dossier)
    serveur.lieuxStation = LieuxPc(station, carnet, ImportPc(station, carnet, journal), File(dossier, "lieux.json"))
    serveur.cheminsAprs = CheminsAprsPc(station.stockage, { son.aprs.paquets }, { station.etat.value.suivi?.name ?: "" }).also { c ->
        kiss.cheminSatellite = c::parCle; traficLeo.cheminAprs = c::chemin
    }
    serveur.preuveAprs = PreuveEcoutePc(station.stockage, { station.settings.callsign }, { son.aprs.paquets },
        passageProche = { son.aprsActif && (station.positionSatellite(25544, System.currentTimeMillis())?.elevationDeg ?: -90.0) > -3.0 },
        dossier = dossier, version = versionPc())
    val wsjtx = DiffusionWsjtxPc(station, versionPc()).also { it.demarre() }
    serveur.wsjtx = wsjtx
    carnet.ecouteurs += { c -> wsjtx.contact(c) }
    Runtime.getRuntime().addShutdownHook(Thread { wsjtx.ferme() })
    journalWeb.videoFaite = { f -> site.nouvelleVideo(f.name) }
    // A pass's FT8/FT4 (its digital zones read again in the journal) to the site, by hand, as the FT8 tab's 🌐.
    journalWeb.publieFt = { id -> site.publie(SitePc.Genre.FT8, id, true) }
    journalWeb.siteFtPret = { site.configure && site.mode(SitePc.Genre.FT8) != SitePc.Mode.JAMAIS }
    serveur.site = site
    site.demarre()
    // « Télémétrie » (Sur clic by default): the decoded telemetry, a pass a document, by the Télémesure tab's « Publier maintenant » or by itself.
    val publicationTlm = PublicationTelemetrie.pour(station.stockage, site, telemesure, dossier, passageTlm(station), extrait = { s, de, a -> extraitTlm(telemesure, s, de, a) })
    sourcesSite.telemetrie = { ref -> publicationTlm.contenu(ref) }
    site.telemetrie = publicationTlm
    publicationTlm.demarre()
    // The live parts: the auto-pilot, QO-100's spectrum and the DATV picture pushed live (each off unless chosen).
    val directSite = DirectSitePc(station.stockage, site)
    directSite.pilote = { runCatching { autopilote.etatSite() }.getOrNull() }
    directSite.derniereImage = {
        runCatching { son.images().filter { !SstvPc.horsAntenne(it) }.maxByOrNull { it.timeMs } }.getOrNull()?.let { Triple(it.satName, it.timeMs, it.mode) }
    }
    // The pass's SSTV picture: the one arriving, else the last received since AOS.
    directSite.imageSstv = { aos ->
        son.sstv.imageEnCours() ?: son.images().filter { it.timeMs >= aos - 60_000L && !SstvPc.horsAntenne(it) }.maxByOrNull { it.timeMs }
            ?.let { son.sstv.fichier(it.fileName)?.readBytes() }
    }
    // QO-100's SSTV picture coming in, on whichever decoder hears QO-100 (the main one, the second, a channel): the one furthest on.
    directSite.sstvQo100 = { son.imageQo100EnCours() }
    // « Réception numérique »: the SSDV picture growing (the assembly's hook, kept beside the « Publication web » one) and the voice messages of the journal.
    val surAjoutSite = telemesure.paquets.assemblage.surAjout
    telemesure.paquets.assemblage.surAjout = { ph -> surAjoutSite?.invoke(ph); directSite.ssdvRecu(ph) }
    directSite.voixJournal = { fr.f4ioz.satcombo.telemesure.AssemblageVoix.liste(dossier, 12) }
    directSite.voixWav = { nom -> telemesure.voixWav(nom) }
    directSite.contexteNum = {
        val g = telemesure.genesis.etat; val p = telemesure.paquets.etat; val t = System.currentTimeMillis()
        val o = org.json.JSONObject()
        val sat = directSite.station()?.sat
        sat?.aos?.takeIf { it > 0 }?.let { o.put("aos", it) }; sat?.los?.takeIf { it > 0 }?.let { o.put("los", it) }
        if (t - g.derniereMs < 120_000L && g.derniereMs > 0) {
            o.put("mode", "GENESIS"); g.recoit.toIntOrNull()?.let { o.put("debit", it) }
            if (g.snrDb != 0.0) o.put("snrDb", g.snrDb)
            if (g.niveauDb > -119.0) o.put("niveauDb", g.niveauDb)
        } else if (t - p.derniereMs < 120_000L && p.derniereMs > 0) {
            o.put("mode", "AX.25").put("debit", p.debit)
            if (p.niveauDb > -119.0) o.put("niveauDb", p.niveauDb)
        }
        directSite.station()?.sdr?.frequenceHz?.takeIf { it > 0 }?.let { o.put("freqHz", it) }
        // The latest decoded telemetry frames (Genesis), newest first, one line a kind.
        val tele = runCatching { telemesure.genesis.trames.filter { !it.essai && it.trame.type != fr.f4ioz.satcombo.telemesure.Genesis.TYPE_CODEC2 }.take(40).mapNotNull { f ->
            fr.f4ioz.satcombo.telemesure.TelemesureGenesis.lis(f.trame.type, f.trame.donnees)?.let { l ->
                fr.f4ioz.satcombo.telemesure.TelemesureGenesis.nomType(l.type, false) to fr.f4ioz.satcombo.telemesure.TelemesureGenesis.resume(l, false) }
        } }.getOrDefault(emptyList())
        NumeriqueSitePc.tele(tele).takeIf { it.length() > 0 }?.let { o.put("tele", it) }
        o
    }
    directSite.datv = {
        // The station watched: the signal selected on the wide band spectrum, else (locked) the best callsign confirmed;
        // its QRZ record asked for the site too (the DATV tab's cache and pace), only while « Image DATV » is sent.
        val st = runCatching {
            val (l, sp) = serveur.indicatifsDatv(datv)
            val z = serveur.qrzDatv
            val c = sp.ifEmpty { if (datv.etat.verrouille) l.firstOrNull().orEmpty() else "" }
            if (c.isEmpty()) null else {
                z?.suit(listOf(c) + l)
                DirectSitePc.StationDatv(c, sp.isNotEmpty(), z?.fiche(c), station.etat.value.observateur)
            }
        }.getOrNull()
        // The « Balayage auto »: which signal, the countdown to the next, the last switch (only while it is on).
        DirectSitePc.Datv(datv.etat, datv.reglage, datv.marge(), datv.image, st, if (secours.on) secours.machine.json(System.currentTimeMillis()) else null)
    }
    directSite.panorama = {
        if (!sdr.surQo100) null else sdr.panorama?.let { p -> sdr.axeQo100()?.let { (c, w) -> DirectSitePc.Panorama(p, c, w) } }
    }
    directSite.demandePanorama = { if (sdr.surQo100) sdr.demandePanorama() }
    // The satellites marked ★, with their names (null until the catalogue is read).
    directSite.favoris = {
        val e = station.etat.value
        if (e.favoris.isNotEmpty() && e.satellites.isEmpty()) null
        else e.favoris.map { n -> (e.satellites.firstOrNull { it.catalogNumber == n }?.name ?: "") to n }
    }
    // « Station »: the satellite worked, where the antennas really point, the receivers and the rig (names, angles,
    // frequencies; never a port or an address).
    directSite.station = {
        stationSite(station, sdr, datv, son,
            enEmission = emission.etat.emet || emissionSstv.etat.emet || emissionPoste.poste.etat.emet || emissionBe.emet || ft8Tx.emet,
            passageSstv = { runCatching { autopilote.etatSite()?.optJSONObject("enCours")?.optString("phase") == "EN_COURS" }.getOrDefault(false) },
            // « Description du montage » on: the site also learns which of its pieces are in use now (their ids only).
            montage = { if (!directSite.on(DirectSitePc.Canal.MONTAGE)) null else runCatching { serveur.montage?.enOeuvrePourSite() }.getOrNull()
                ?.let { (en, tx) -> DirectSitePc.MontageVif(en, tx) } })
    }
    // « Sous-titres de la phonie » (off by default): the overs « Phonie → texte » wrote out, text only, none while SatMe-PC transmits
    // (any of its transmitters, a voice message of « Trafic », the rig keyed by hand when that is read) nor while « Phonie → texte » is off.
    directSite.phonie = PhonieSitePc({ phonie.sousTitres() }, {
        emission.etat.emet || emissionSstv.etat.emet || emissionPoste.poste.etat.emet || emissionBe.emet || ft8Tx.emet ||
            cwTx.etat() == CwEmissionPc.Etat.EN_EMISSION || traficLeo.emet || station.pttALaMain()
    })
    // With « Balises QO-100 » on: the Sun outage under way too (`soleil`, its end and its words), so the site does not read it as a fault.
    directSite.balises = { balises.siteJson()?.also { o -> serveur.eblouissement.siteJson()?.let { o.put("soleil", it) } } }
    // « Bande large QO-100 (DATV) »: the ground station's strip and our reception on it, while the DATV receiver is on; the
    // spectrum kept connected for it then (one connection, SatMe-PC's own: the site's visitors never reach the ground station).
    directSite.large = { large.pourSite() }
    val gardeLarge = large.garde
    large.garde = { gardeLarge() || (site.actif && directSite.on(DirectSitePc.Canal.LARGE) && datv.etat.actif) }
    site.direct = directSite
    // « Spectre rapide » (off by default): QO-100's spectrum streamed to the site, 1 to 20 lines a second, over one connection.
    val spectreRapide = SpectreRapidePc(station.stockage, site)
    spectreRapide.panorama = directSite.panorama
    spectreRapide.trames = { sdr.panoramaTrames }
    spectreRapide.demandePanorama = { ms -> if (sdr.surQo100) sdr.demandePanorama(ms) }
    directSite.rapide = spectreRapide
    spectreRapide.demarre()
    // « Vidéo DATV en direct » (off by default): the received DATV as HLS, its subtitles and the translated voice's track.
    val videoSite = VideoSitePc(station.stockage, site)
    videoSite.source = if (ModeDemo.actif) SourceTsDemo().also { d -> d.voix = { pcm, r -> videoSite.parle(pcm, r) } } else object : VideoSitePc.SourceTs {
        override fun branche(f: ((ByteArray) -> Unit)?) { datv.versSite = f }
        override fun verrouille(): Boolean = datv.etat.actif && datv.etat.verrouille
        override fun service(): String = datv.etat.service
        override fun kbps(): Int = datv.etat.kbps
    }
    videoSite.repliques = { depuis -> phonie.bulles(depuis).filter { it.source == "datv" } }
    videoSite.derniereReplique = { phonie.dernierId() }
    videoSite.paroleDatv = { if (parole.datvActif) (if (phonie.cible == PhoniePc.WHISPER) "en" else phonie.cible) else "" }
    videoSite.traductionDatv = { if (phonie.traduire) (if (phonie.cible == PhoniePc.WHISPER) "en" else phonie.cible) else "" }
    videoSite.imageDatv = { directSite.on(DirectSitePc.Canal.DATV) }
    parole.versSiteDatv = { pcm, r -> videoSite.parle(pcm, r) }
    directSite.video = videoSite
    videoSite.demarre()
    // « Lecture fluide » of the DATV tab: the picture and its sound together in the browser (fragmented MP4); the
    // demonstration's test picture in the demonstration.
    val fluide = LecteurFluideDatvPc()
    fluide.demo = ModeDemo.actif
    fluide.source = if (ModeDemo.actif) SourceTsDemo().let { d -> object : VideoSitePc.SourceTs {
        override fun branche(f: ((ByteArray) -> Unit)?) { d.voulue = f != null; d.branche(f) }
        override fun verrouille(): Boolean = d.verrouille()
        override fun service(): String = d.service()
        override fun kbps(): Int = d.kbps()
    } } else object : VideoSitePc.SourceTs {
        override fun branche(f: ((ByteArray) -> Unit)?) { datv.versFluide = f }
        override fun verrouille(): Boolean = datv.etat.actif && datv.etat.verrouille
        override fun service(): String = datv.etat.service
        override fun kbps(): Int = datv.etat.kbps
    }
    fluide.tolerant = { datv.decodageTolerant }
    // « Son sur ce PC » unticked: no DATV sound from the fluid player either (the stream made without it).
    fluide.sonPermis = { datv.reglage.son }
    fluide.sonNavigateur = { ici, page -> datv.sonNavigateur(ici, page) }
    serveur.fluideDatv = fluide
    // The JPEG stream at each browser's « Qualité », its re-encoded levels counted with the fluid playing's (two at most).
    serveur.imagesDatv = ImagesDatvPc({ datv.image }, { datv.etat.actif }, { datv.etat.images.toLong() }, fluide.partage)
    fluide.demarre()
    // « FT8/FT4 » (off by default): each slot decoded sent live (direct-ft8), a journal's pass with its messages (ft8-passage).
    val ft8Site = Ft8SitePc()
    ft8Site.entendus = { son.ft8.entendus }
    ft8Site.ecoute = { son.ft8.enMarche }
    ft8Site.mode = { son.ft8.mode }
    ft8Site.cascade = { son.ft8.cascade }
    ft8Site.derniereLigneMs = { son.ft8.derniereLigneMs }
    ft8Site.moi = { station.settings.callsign }
    ft8Site.contexte = { contexteFt8Site(station, sdr) }
    // The slots come from the main decoder (never a channel of « Décodeurs multiples »): main only when the listening is FT8/FT4.
    ft8Site.principal = { trafic.contexte().let { c ->
        Ft8SitePc.estPrincipale(son.ft8.enMarche, false, c.qo100, c.modeCarnet, c.demod, null, false) } }
    ft8Site.passages = { journal.passages() }
    ft8Site.decodesDe = { e -> journal.ft.duPassage(e) }
    directSite.ft8 = ft8Site
    site.ft8 = ft8Site
    sourcesSite.ft8 = { ref -> ft8Site.contenu(ref) }
    // A pass closed with messages: published by itself when « Passages FT8/FT4 » is Automatique.
    journal.apresPassage = { e ->
        journalWeb.bilans?.demande(e, force = true)
        if (site.actif && site.mode(SitePc.Genre.FT8) == SitePc.Mode.AUTO)
            Thread({ runCatching { if (journal.ft.duPassage(e).isNotEmpty()) site.publie(SitePc.Genre.FT8, e.id, false) } }, "satme-site-ft8").apply { isDaemon = true; start() }
    }
    directSite.demarre()
    // « Assistant et domotique »: one door for the voice assistant, Home Assistant and the site's remote commands — questions
    // and safe actions only (receive, sound), never a transmission or a rotor move (CommandesPc). Each module off by default.
    val commandes = CommandesPc(MondeCommandesPc(station, son, datv, qo100, carnet, autopilote, textesDatv,
        baisseSdr = { baisseSdr.regle("commande", it) }, avantDatv = { large.veilleArrete() }))
    val assistant = AssistantVocalPc(station.stockage, phonie.install, commandes, { phonie.install.python(phonie.python) },
        dit = AssistantVocalPc.parSynthese(parole) { baisseSdr.regle("assistant", it) })
    val domotique = DomotiquePc(station.stockage, commandes)
    val commandesSite = CommandesSitePc(station.stockage, site, commandes, autres = {
        listOfNotNull(station.etat.value.suivi?.catalogNumber).toSet() + runCatching { autopilote.catnums() }.getOrDefault(emptySet())
    })
    serveur.commandesWeb = CommandesWebPc(station.stockage, commandes, assistant, domotique, commandesSite)
    assistant.revise()
    domotique.demarre()
    commandesSite.demarre()
    portee.launch { while (true) { runCatching { assistant.tic() }; runCatching { assistant.revise() }; kotlinx.coroutines.delay(1000) } }
    // « Agenda › Diplômes »: the standing awards, those announced online, the ARISS sessions; the gallery and the log matched.
    val diplomes = DiplomesPc(station, dossier,
        images = {
            val notes = runCatching { classement.etat().groupes.flatMap { g -> g.notes.entries } }.getOrDefault(emptyList()).associate { it.key to it.value }
            son.images().filter { it.source != SstvPc.ESSAI }.map { s ->
                fr.f4ioz.satcombo.domain.Diplomes.Image(s.fileName, s.satName, s.timeMs, s.complete, notes[s.fileName] ?: -1, s.mode, s.traitement.isNotEmpty())
            }
        },
        contacts = { carnet.contacts() },
        confirmations = { carnet.qsl.associes() },
        activites = { runCatching { activites.liste() }.getOrDefault(emptyList()) },
        infosImage = { optionsSstv.infosImage(it) },
        fictifs = if (ModeDemo.actif) GenerateurDemo::diplomes else { _ -> emptyList() }, enLigneAutorise = !ModeDemo.actif)
    serveur.diplomes = diplomes
    // « Publication web › Diplômes » (off by default): the awards and, on the owner's click, the picture of one received.
    diplomes.site = DiplomesSitePc(File(dossier, "diplomes-site.json"), site)
    directSite.diplomes = { diplomes.pourSite() }
    // « Description du montage »: the Montage page's plan drawing QO-100, the uplink profile, the QO-100 converters
    // (names and characteristics only).
    directSite.montage = {
        serveur.montage?.planPourSite()?.let { plan ->
            val pr = emissionBe.profil
            val montee = fr.f4ioz.satcombo.station.PublicationMontage.Montee(pr.chaine.libelle, pr.antenne.libelle, pr.antenne.montage,
                when (pr.antenne) { fr.f4ioz.satcombo.domain.ProfilMontee.Antenne.PARABOLE_80 -> 80; fr.f4ioz.satcombo.domain.ProfilMontee.Antenne.PARABOLE_35 -> 35; else -> null },
                pr.gainDbi, pr.ampliW, pr.pertesDb, pr.pireMaxDbw)
            val bandes = station.bandes()
            val rx = fr.f4ioz.satcombo.domain.TableConversion.bande(bandes, fr.f4ioz.satcombo.domain.Convertisseur.BALISE_MEDIANE_HZ, fr.f4ioz.satcombo.domain.UsageConversion.SDR)
                ?: fr.f4ioz.satcombo.domain.TableConversion.bande(bandes, fr.f4ioz.satcombo.domain.Convertisseur.BALISE_MEDIANE_HZ, fr.f4ioz.satcombo.domain.UsageConversion.CAT_RX)
            val tx = fr.f4ioz.satcombo.domain.TableConversion.bande(bandes, fr.f4ioz.satcombo.domain.TableConversion.QO100_UL_BAS + 50_000L, fr.f4ioz.satcombo.domain.UsageConversion.CAT_TX)
            val conv = listOfNotNull(rx?.let { "rx" to it }, tx?.let { "tx" to it }).map { (k, b) ->
                fr.f4ioz.satcombo.station.PublicationMontage.Conversion(k, b.olHz, b.inverse, b.fenetreFi().first, b.fenetreFi().last)
            }
            fr.f4ioz.satcombo.station.PublicationMontage.json(plan.nom, plan.chaine, montee, conv)
        }
    }
    portee.launch(kotlinx.coroutines.Dispatchers.IO) {
        kotlinx.coroutines.delay(25_000)
        while (true) { runCatching { diplomes.tic() }; repeat(60) { if (!diplomes.rafraichissementDemande) kotlinx.coroutines.delay(1000) } }
    }
    portee.launch(kotlinx.coroutines.Dispatchers.IO) {
        kotlinx.coroutines.delay(30_000)
        while (true) { runCatching { optionsSstv.tic() }; kotlinx.coroutines.delay(30_000) }
    }
    portee.launch(kotlinx.coroutines.Dispatchers.IO) {
        kotlinx.coroutines.delay(20_000)
        while (true) { runCatching { activites.tic() }; repeat(60) { if (!activites.rafraichissementDemande) kotlinx.coroutines.delay(1000) } }
    }
    // Start-up: « Configuration rapide » on a new install, « Quoi de neuf » after an update, Réglages › Démarrage,
    // the check for a new version (GitHub, once a day, off in Réglages), « Déploiement ».
    val demarrage = DemarragePc(station, lanceur, fichierLanceur,
        MiseAJourPc(station.stockage, File(dossier, "mise-a-jour.json"), versionPc(),
            api = System.getProperty("satme.maj.api")?.takeIf { it.startsWith("http") } ?: MiseAJourPc.API),
        NouveautesPc.duJar(),
        DeploiementPc(dossier, lanceur, { reglages.brutes() }),
        RedemarragePc(args),
        occupe = {
            if (emission.etat.emet || emissionSstv.etat.emet || iq.enCours || emissionPoste.poste.etat.emet || emissionBe.emet)
                "une émission est en cours : l'arrêter d'abord" else null
        },
        motDePasse = { acces.defini },
        exeWindows = ProcessHandle.current().info().command().orElse(null)?.takeIf { it.lowercase().endsWith(".exe") && !it.lowercase().endsWith("java.exe") && !it.lowercase().endsWith("javaw.exe") },
        portable = portable?.takeIf { it.absoluteFile == dossier.absoluteFile && !DonneesMsiPc.installeParMsi() },
        avisDonnees = releveMsi?.message)
    demarrage.auDemarrage(neuf)
    serveur.demarrage = demarrage
    portee.launch(kotlinx.coroutines.Dispatchers.IO) { while (true) { runCatching { demarrage.maj.tic() }; kotlinx.coroutines.delay(10_000) } }
    serveur.demarre()
    // The rig and the mast connected for real last time are opened again (by the adapter's identity), unless switched off.
    station.reconnecteAuDemarrage()
    // QO-100 received when SatMe-PC stopped: taken back only when chosen in Réglages (reception only).
    Thread({ runCatching { trafic.repriseAuDemarrage() } }, "satme-qo100-reprise").apply { isDaemon = true; start() }
    println("SatMe-PC " + versionPc() + if (ModeDemo.actif) "  — DÉMONSTRATION (données fictives, matériel virtuel)" else "")
    ligneDemo?.let { println(it) }
    println("  page      : http://localhost:${serveur.portReel}/" + if (reseau) "  (ouverte au réseau)" else "")
    if (serveur.portHttpsReel > 0) println("  https     : port ${serveur.portHttpsReel} (certificat de ce PC, empreinte dans Réglages › Accès à distance)")
    else if (serveur.erreurHttps.isNotBlank()) println("  https     : " + serveur.erreurHttps)
    if (reseau) println(ligneAcces ?: if (acces.defini) "  accès à distance : mot de passe demandé aux autres machines"
        else "  accès à distance : aucun mot de passe, les autres machines n'ont rien (Réglages › Accès à distance)")
    println("  réglages  : ${dossier.absolutePath}")
    if (fichierLanceur.fichier.isFile) println("  démarrage : ${fichierLanceur.fichier.path}")
    println("  Ctrl+C pour arrêter")
    // Started again by « Redémarrer SatMe-PC »: the page already open comes back by itself, no new tab.
    if (bureau && a.apres == null) {
        val url = "http://localhost:${serveur.portReel}/"
        BureauPc.icone(url, dossier)
        BureauPc.ouvre(url)
    }
    Runtime.getRuntime().addShutdownHook(Thread {
        // Each part given 5 s at most (30 s in all): one stuck (a lock never let go) does not keep SatMe-PC from stopping.
        val a = ArretBorne(5_000L, 30_000L)
        // The rig's PTT released first, while the CAT still reaches it.
        a.fais("ft8Tx.arrete") { ft8Tx.arrete("SatMe-PC fermé") }
        a.fais("emissionPoste.arreteTout") { emissionPoste.arreteTout("SatMe-PC fermé") }
        // The Pluto's narrow band: its LO powered down.
        a.fais("emissionBe.arreteTout") { emissionBe.arreteTout("SatMe-PC fermé") }
        // The transmitter first: its LO powered down before anything else.
        a.fais("iq.arrete") { iq.arrete() }
        a.fais("adsb.arrete") { adsb.arrete() }
        a.fais("ais.arrete") { ais.arrete() }
        a.fais("emission.arrete") { emission.arrete("SatMe-PC fermé") }
        // The DATV PTT output at rest at once (no delay to wait: the RF is off), its port let go.
        a.fais("emission.ptt") { emission.ptt.ferme() }
        // No hackrf_transfer outlives SatMe-PC.
        a.fais("HackrfEmission.arreteTout") { fr.f4ioz.satcombo.sdr.HackrfEmission.arreteTout() }
        a.fais("journal.ferme") { journal.ferme() }
        a.fais("spectreJournal.ferme") { spectreJournal.ferme() }
        // The KISS radio put back as it was.
        a.fais("kiss.deconnecte") { kiss.deconnecte() }
        a.fais("igate.arrete") { igate.arrete() }
        a.fais("partage.arrete") { partage.arrete() }
        a.fais("polarisation.arrete") { polarisation.arrete() }
        a.fais("sdr.arrete") { sdr.arrete() }
        // Nor any bladeRF-cli (the receiver's stopped just above, gently).
        a.fais("Bladerf.arreteTout") { fr.f4ioz.satcombo.sdr.Bladerf.arreteTout() }
        a.fais("datv.arrete") { datv.arrete() }
        a.fais("son.arreteEnregistrement") { son.arreteEnregistrement(); son.arreteContinu(); son.sourceFt8.arrete(); son.son.arrete() }
        a.fais("station.deconnecteCat") { station.deconnecteCat() }
        // The IC-9700's one network session handed back, or the owner is locked out a while.
        a.fais("station.icomReseau") { station.icomReseau.ferme() }
        a.fais("station.stationRotor") { station.stationRotor.disconnectRotor() }
        a.fais("lien.arrete") { lien.arrete() }
        a.fais("rigctld.arrete") { rigctld.arrete() }
        a.fais("molette.arrete") { molette.arrete() }
        a.fais("boitier.arrete") { boitier.arrete() }
        a.fais("phonie.arrete") { phonie.arrete() }
        a.fais("parole.arrete") { parole.arrete() }
        a.fais("assistant.arrete") { assistant.arrete() }
        a.fais("domotique.arrete") { domotique.arrete() }
        a.fais("serveur") { serveur.arrete() }
    })
    // The server and the loops run on their own threads; this one waits.
    Thread.currentThread().join()
}

/**
 * What « Phonie → texte » writes beside an over: the sky frequency and the
 * satellite. QO-100 when it is set on the dongle or the rig; the dongle's
 * frequency; the rig's by CAT.
 */
/**
 * Where the rig is for FT8/FT4: on QO-100 (« Appliquer au poste »), on the
 * followed satellite while the Doppler loop drives its uplink (its
 * transponder, inverting or not), else terrestrial (the rig's own frequency).
 */
/** The automatic APRS, by the KISS radio when connected and armed, else by the IC-9700 (kept out of main(): the compiler chokes on its size). */
private fun aprsAutomatique(station: StationPc, son: SonStation, kiss: KissPc, traficLeo: TraficLeoPc): AprsAutoPc {
    val envoie = { type: String, dest: String, texte: String, numero: Boolean ->
        val kissPret = kiss.lien.etat.value.connecte && kiss.armement?.refus() == null
        if (kissPret) kotlinx.coroutines.runBlocking { kiss.emet(type, dest, texte, numero, "ARISS", true, null, geste = true) }
        else { traficLeo.vie(); traficLeo.envoieAprs(type, dest, texte, null, numero) }
    }
    return AprsAutoPc(station.stockage, { station.settings.callsign }, { station.etat.value.locator }, System::currentTimeMillis,
        { station.positionSatellite(25544, System.currentTimeMillis())?.elevationDeg }, { son.aprs.paquets }, envoie,
        canalOccupe = { son.aprs.canalOccupe(1_500L) })
}

private fun liaisonFt8(station: StationPc): Ft8EmissionCoeur.Liaison {
    val e = station.etat.value
    val ce = station.stationCat.etat.value
    if (station.qo100.etat.value.auPoste) return Ft8EmissionCoeur.Liaison("QO-100", false, ce.monteeHz, ce.descenteHz, false)
    // « Direct (sans satellite) »: on the ground, on the rig's frequency, whatever satellite stays followed on the map.
    if (e.direct) return Ft8EmissionCoeur.Liaison()
    val sat = e.suivi ?: return Ft8EmissionCoeur.Liaison()
    val t = station.emetteurChoisi()
    if (!e.catConnecte || t == null || ce.monteeHz == null) return Ft8EmissionCoeur.Liaison()
    // An FT4/FT8 preset is one point of a linear transponder: its bands and inversion are the transponder's (the pair itself is fixed).
    val tp = fr.f4ioz.satcombo.data.PrereglageFt.transpondeurDe(t, station.emetteursDe(sat.catalogNumber))
    return Ft8EmissionCoeur.Liaison(sat.name, t.uplinkLowHz == null, ce.monteeHz, ce.descenteHz, tp?.invert ?: t.invert,
        tp?.uplinkLowHz ?: t.uplinkLowHz, tp?.uplinkHighHz ?: tp?.uplinkLowHz ?: t.uplinkHighHz ?: t.uplinkLowHz, e.position?.rangeRateKmS ?: 0.0, lineaire = tp != null || t.isTransponder,
        losMs = e.passage?.takeIf { it.catalogNumber == sat.catalogNumber && it.losEpochMs > System.currentTimeMillis() }?.losEpochMs)
}

private fun contextePhonie(station: StationPc, sdr: SdrPc, source: String): Pair<Long?, String> {
    val q = station.qo100.etat.value
    val e = station.etat.value
    return if (source == "sdr") {
        if (q.aLaCle) q.descenteHz to "QO-100"
        else sdr.etat.value.cielHz.takeIf { it > 0 } to sdr.etat.value.satellite
    } else {
        if (q.auPoste) q.descenteHz to "QO-100"
        else (if (e.catConnecte) station.stationCat.etat.value.descenteHz else null) to (e.suivi?.name ?: "")
    }
}

/**
 * What FT8 / FT4 is heard through, for the site ([Ft8SitePc.Contexte]): QO-100 at the rig, else the satellite followed
 * while its pass is under way (AOS, LOS, highest elevation, the transponder chosen), else nothing but the dial.
 */
internal fun contexteFt8Site(station: StationPc, sdr: SdrPc): Ft8SitePc.Contexte {
    val e = station.etat.value
    val t = System.currentTimeMillis()
    val dial = runCatching { contextePhonie(station, sdr, "son").first }.getOrNull()
    if (station.qo100.etat.value.auPoste) return Ft8SitePc.Contexte("QO-100", fr.f4ioz.satcombo.domain.Qo100.NORAD, true, dialHz = dial)
    val s = e.suivi ?: return Ft8SitePc.Contexte(dialHz = dial)
    val p = e.passage?.takeIf { it.catalogNumber == s.catalogNumber && t in (it.aosEpochMs - 60_000L)..(it.losEpochMs + 60_000L) }
        ?: return Ft8SitePc.Contexte(dialHz = dial)
    return Ft8SitePc.Contexte(s.name, s.catalogNumber, false, p.aosEpochMs, p.losEpochMs, p.maxElevationDeg, dial, station.emetteurChoisi()?.description)
}

/** The satellite an SSTV picture's sound came from, by [source] (see [SstvPc.satelliteDuSon]). */
internal fun satelliteSstv(source: String, son: SonStation, sdr: SdrPc, station: StationPc): String {
    val q = station.qo100.etat.value
    return SstvPc.satelliteDuSon(source == SstvPc.SDR || son.son.etat.value.appareil == SdrPc.NOM_SOURCE,
        q.aLaCle, sdr.etat.value.satellite, q.auPoste, station.etat.value.suivi?.name.orEmpty())
}

/**
 * What the SSTV automatic tuning may move for [source]: the dongle's fine
 * offset when the dongle's sound feeds the decoder (moved between two of its
 * own blocks: coupled); otherwise the rig, through the CAT loop's own writes,
 * only while that loop drives the dial (connected, not on hold, nobody
 * turning it); otherwise nothing, advice only.
 */
internal fun cibleAfcSstv(source: String, son: SonStation, sdr: SdrPc, station: StationPc): fr.f4ioz.satcombo.sstv.CibleAfc {
    val parLaCle = source == SstvPc.SDR || son.son.etat.value.appareil == SdrPc.NOM_SOURCE
    // A channel of « Décodeurs multiples » feeds the picture: its dial is what moves, never the main receiver.
    val canal = sdr.canaux?.takeIf { parLaCle && it.tientSstv() }
    return if (canal != null) object : fr.f4ioz.satcombo.sstv.CibleAfc {
        override fun sens() = 1
        override fun disponible() = sdr.etat.value.actif
        override val couplee = true
        override fun position() = canal.cadranSstv() ?: 0L
        override fun deplace(hz: Int) { canal.decaleSstv(hz) }
    } else if (parLaCle) object : fr.f4ioz.satcombo.sstv.CibleAfc {
        override fun sens() = fr.f4ioz.satcombo.sstv.SstvAfc.sensDuMode(sdr.modeEffectif())
        override fun disponible() = sdr.etat.value.actif
        override val couplee = true
        override fun position() = sdr.decalageHz.toLong()
        override fun deplace(hz: Int) { sdr.decalageHz = sdr.decalageHz + hz }
    } else object : fr.f4ioz.satcombo.sstv.CibleAfc {
        override fun sens() = fr.f4ioz.satcombo.sstv.SstvAfc.sensDuMode(station.emetteurChoisi()?.mode)
        override fun disponible(): Boolean {
            val e = station.etat.value
            return e.catConnecte && !e.maintienDoppler && !station.qo100.etat.value.auPoste && station.stationCat.etat.value.rxPilote
        }
        override val couplee = false
        override fun position() = station.afcSstvHz
        override fun deplace(hz: Int) { station.afcSstvHz = station.afcSstvHz + hz }
    }
}

/**
 * Where SatMe has the receiver feeding [source] listen, for the SSTV decoder to follow its steps under a picture
 * ([fr.f4ioz.satcombo.sstv.SuiviVfoSstv]); read only, nothing is moved here.
 * - The dongle's sound (directly, or through the card that is the dongle): what its loop applied to the block just
 *   given ([SdrPc.accordSonHz]), at once; or the SSTV channel's dial of « Décodeurs multiples ».
 * - The rig's sound through its card: QO-100 driven at the rig, its dial; a satellite whose Doppler the CAT loop
 *   drives, its rest and offsets (the Doppler out), heard [fr.f4ioz.satcombo.sstv.SstvAfc.ATTENTE_MS] later; otherwise
 *   the dial read back, heard before it is read.
 */
internal fun accordSonSstv(source: String, son: SonStation, sdr: SdrPc, station: StationPc): fr.f4ioz.satcombo.sstv.SuiviVfoSstv.Accord? {
    val parLaCle = source == SstvPc.SDR || son.son.etat.value.appareil == SdrPc.NOM_SOURCE
    if (parLaCle) {
        if (!sdr.etat.value.actif) return null
        sdr.canaux?.takeIf { it.tientSstv() }?.let { c -> return c.cadranSstv()?.let { fr.f4ioz.satcombo.sstv.SuiviVfoSstv.Accord(it, 1, base = 1) } }
        return fr.f4ioz.satcombo.sstv.SuiviVfoSstv.Accord(sdr.accordSonHz, fr.f4ioz.satcombo.sstv.SstvAfc.sensDuMode(sdr.modeEffectif()),
            base = 10 + sdr.accordSonBase)
    }
    val e = station.etat.value
    if (!e.catConnecte) return null
    val q = station.qo100.etat.value
    val attente = fr.f4ioz.satcombo.sstv.SstvAfc.ATTENTE_MS
    if (q.auPoste) return fr.f4ioz.satcombo.sstv.SuiviVfoSstv.Accord(q.descenteHz + q.calageHz, 1, attente, base = 2)
    val sens = fr.f4ioz.satcombo.sstv.SstvAfc.sensDuMode(station.emetteurChoisi()?.mode)
    val cat = station.stationCat.etat.value
    if (cat.rxPilote && !e.maintienDoppler) {
        val repos = e.repos ?: return null
        return fr.f4ioz.satcombo.sstv.SuiviVfoSstv.Accord(repos + e.calibHz + station.ecouteGenesisHz() + station.afcSstvHz + station.afcTlmHz, sens, attente, base = 3)
    }
    // Turned by hand, read back by the CAT loop: its sound came before (up to a read or two).
    return cat.descenteHz?.let { fr.f4ioz.satcombo.sstv.SuiviVfoSstv.Accord(it, sens, 0, retardMs = 1_500, base = 4) }
}

/**
 * What the telemetry automatic tuning may move (receive only): the SDR's fine offset when the SDR feeds the decoder;
 * otherwise the rig, through the CAT loop's RX share ([StationPc.afcTlmHz]), only while that loop drives the dial.
 */
internal fun cibleCalageTlm(source: String, sdr: SdrPc, station: StationPc): fr.f4ioz.satcombo.sstv.CibleAfc =
    if (source == TelemesurePc.CALAGE_IQ || source == TelemesurePc.CALAGE_BPSK || source == TelemesurePc.CALAGE_GENESIS_SDR) object : fr.f4ioz.satcombo.sstv.CibleAfc {
        override fun sens() = if (source == TelemesurePc.CALAGE_IQ) 1 else fr.f4ioz.satcombo.sstv.SstvAfc.sensDuMode(sdr.modeEffectif())
        override fun disponible() = sdr.etat.value.actif
        override val couplee = true
        override fun position() = sdr.decalageHz.toLong()
        override fun deplace(hz: Int) { sdr.decalageHz = sdr.decalageHz + hz }
    } else object : fr.f4ioz.satcombo.sstv.CibleAfc {
        override fun sens() = if (source == TelemesurePc.CALAGE_GENESIS_CARTE) 1 else fr.f4ioz.satcombo.sstv.SstvAfc.sensDuMode(station.emetteurChoisi()?.mode)
        override fun disponible(): Boolean {
            val e = station.etat.value
            return e.catConnecte && !e.maintienDoppler && !station.qo100.etat.value.auPoste && station.stationCat.etat.value.rxPilote
        }
        override val couplee = false
        override fun position() = station.afcTlmHz
        override fun deplace(hz: Int) { station.afcTlmHz = station.afcTlmHz + hz }
    }

/**
 * What the USB knob tunes, through the page's own paths: the satellite's
 * rest and shifts (the CAT loop writes them; nothing keys the rig), the
 * dongle's fine offset, QO-100's downlink.
 */
internal fun mondeMolette(station: StationPc, sdr: SdrPc) = object : MoletteUsbPc.Monde {
    override fun contexte(page: String?): fr.f4ioz.satcombo.domain.MoletteUsb.Contexte {
        val q = station.qo100.etat.value
        return fr.f4ioz.satcombo.domain.MoletteUsb.Contexte(page, station.etat.value.catConnecte, sdr.etat.value.actif, q.auPoste, q.aLaCle)
    }
    override fun vfo(dHz: Long) {
        // The rig on CAT and nothing driving it (terrestrial SSB, Doppler on hold, the satellite down): its own dial.
        if (station.accordeDirect(dHz)) return
        // As on the phone: off a transponder there is no uplink to follow, the RX shift is the control.
        if (station.emetteurChoisi()?.isTransponder == true) station.deplaceRepos(dHz) else shiftRx(dHz)
    }
    override fun shiftRx(dHz: Long) = station.reglageSat(calibHz = station.etat.value.calibHz + dHz)
    override fun shiftTx(dHz: Long) = station.reglageSat(txHz = station.etat.value.txShiftHz + dHz)
    override fun zeroRx() = station.reglageSat(calibHz = 0L)
    override fun zeroTx() = station.reglageSat(txHz = 0L)
    override fun sdr(dHz: Long) { sdr.decalageHz = sdr.decalageHz + dHz.toInt() }
    override fun qo100(dHz: Long) = station.qo100.pas(dHz)
}

/**
 * What the box of keys acts on: choosing and following a satellite, reading its pass, the receive tuning by the
 * knob's own path (a transponder's rest, else the RX shift). Never the PTT, never a transmission, never the mast.
 */
internal fun mondeBoitier(station: StationPc, ft8Tx: Ft8EmissionPc? = null) = object : MondeBoitier {
    override fun appelants() = ft8Tx?.appelantsPourBoitier().orEmpty()
    override fun choisitAppelant(indicatif: String) = ft8Tx?.choisitAppelant(indicatif) ?: false
    override fun satellites(): List<MondeBoitier.Sat> {
        val e = station.etat.value
        val tous = e.satellites.map { MondeBoitier.Sat(it.catalogNumber, it.name) }
        val fav = tous.filter { it.catnum in e.favoris }
        return (fav.ifEmpty { tous }).sortedBy { it.nom.lowercase() }
    }
    override fun suivi() = station.etat.value.suivi?.catalogNumber
    override fun suis(catnum: Int) = station.suis(catnum)
    override fun neSuisRien() = station.neSuisRien()
    override fun passage() = station.etat.value.passage?.let { MondeBoitier.Passage(it.aosEpochMs, it.losEpochMs, Math.round(it.maxElevationDeg).toInt()) }
    override fun elevation() = station.etat.value.position?.elevationDeg
    override fun reposPossible(): Boolean {
        val e = station.etat.value
        return e.suivi != null && e.catConnecte && !station.qo100.etat.value.auPoste
    }
    private fun transpondeur() = station.emetteurChoisi()?.takeIf { it.isTransponder }
    override fun deplaceRx(dHz: Long): Boolean {
        if (!reposPossible()) return false
        if (transpondeur() != null) station.deplaceRepos(dHz) else station.reglageSat(calibHz = station.etat.value.calibHz + dHz)
        return true
    }
    override fun zeroRx(): Boolean {
        if (!reposPossible()) return false
        if (transpondeur() != null) station.choisitEmetteur(station.etat.value.emetteur) else station.reglageSat(calibHz = 0L)
        return true
    }
    override fun decalageRxHz(): Long? {
        val e = station.etat.value
        val t = transpondeur() ?: return e.calibHz.takeIf { e.suivi != null }
        val lo = t.downlinkLowHz ?: return null
        val hi = t.downlinkHighHz ?: lo
        return (e.repos ?: return 0L) - (lo + hi) / 2
    }
}

/** What the spoken announcements compare from one second to the next: the states the tabs show. */
internal fun instantaneAnnonces(station: StationPc, son: SonStation, sdr: SdrPc, qo100: Qo100Pc, datv: DatvPc, textesDatv: TextesDatvPc,
                                adsb: AdsbPc, cw: AnnoncesPc.SuiviCw, avions: Boolean, emissions: Map<String, Long?>): fr.f4ioz.satcombo.annonces.DetecteurAnnonces.Instantane {
    val t = System.currentTimeMillis()
    val e = station.etat.value
    val moi = station.settings.callsign
    val passage = e.suivi?.let { s -> e.passage?.let { p -> fr.f4ioz.satcombo.annonces.DetecteurAnnonces.Passage(s.name, p.aosEpochMs, p.losEpochMs, Math.round(p.maxElevationDeg).toInt()) } }
    val ft8 = son.ft8.entendus.takeLast(60).filter { it.appele != null && it.appelant != null }.map {
        fr.f4ioz.satcombo.annonces.DetecteurAnnonces.Decode(it.mode + ":" + it.tranche + ":" + it.texte, it.appelant!!, it.appele!!, it.mode, it.rapportDb)
    } + son.aprs.paquets.asSequence().takeWhile { t - it.quand < 120_000L }
        // An APRS message for me, heard in the last two minutes (not one found afterwards in a recording): « mon indicatif décodé ».
        .filter { !it.emis && !it.retrouvee && it.type == fr.f4ioz.satcombo.aprs.TypeAprs.MESSAGE && !it.destinataire.isNullOrBlank() }
        .map { fr.f4ioz.satcombo.annonces.DetecteurAnnonces.Decode("aprs:" + it.quand + ":" + it.source, it.source, it.destinataire!!, "APRS") }.toList()
    val d = datv.etat
    val lu = textesDatv.confirmes().filter { t - it.dernierMs < 30_000L }.maxByOrNull { it.dernierMs }?.indicatif.orEmpty()
    val r = station.stationRotor.etat.value
    val s = sdr.etat.value
    val fenetres = if (!avions || !adsb.actif) emptyMap() else adsb.reglageDiffusion()?.let { rg ->
        fr.f4ioz.satcombo.adsb.DiffusionAvions.fenetres(rg, adsb.table.liste(), t).filter { it.ouverte }
            .associate { f -> f.indicatif.ifBlank { f.icao } to (if (f.finConnue) Math.max(1, ((f.finMs - t) / 60_000L).toInt()) else null) }
    } ?: emptyMap()
    return fr.f4ioz.satcombo.annonces.DetecteurAnnonces.Instantane(
        ms = t, moi = moi, passage = passage, emissions = emissions, leila = qo100.leilaEntendue(),
        sstvGardees = son.sstv.etat.value.gardees, sstvMode = son.sstv.etat.value.mode,
        decodes = ft8 + cw.nouveaux(son.cw.texte(), moi),
        datvActif = d.actif, datvVerrou = d.verrouille, datvHz = datv.reglage.cielKhz.takeIf { it > 0 }?.let { it * 1000L },
        datvMerDb = d.merDb?.let { Math.round(it).toInt() }, datvIndicatif = lu, avions = fenetres,
        rotorConnecte = r.rotorConnected, rotorButee = r.rotorConnected && r.rotorOutOfRange, rotorStatut = r.rotorStatus,
        // A recording come to its end, the generator stopped: not a receiver lost.
        sdrActif = s.actif, sdrErreur = s.erreur.takeUnless { it.startsWith("lecture terminée") || it.startsWith("générateur") }.orEmpty(),
        molettePasHz = station.settings.molettePasHz.takeIf { station.settings.moletteVfo })
}

/**
 * A portable SatMe-PC (on a USB stick): a `donnees` folder beside the program (next to `bin` and `lib`, or to
 * SatMe.exe) holds its settings and files, nothing written elsewhere on the PC. [jar]: where this program runs from.
 * Never in an MSI install: an update empties its folder ([DonneesMsiPc]).
 */
fun dossierPortable(jar: File? = DonneesMsiPc.jar()): File? {
    val ici = jar?.parentFile ?: return null
    if (DonneesMsiPc.installeParMsi(jar)) return null
    val racine = if (ici.name == "lib" || ici.name == "app") ici.parentFile ?: return null else ici
    return File(racine, DonneesMsiPc.PORTABLE).takeIf { it.isDirectory }
}

/** The portable folder when there is one, else ~/.satme on Linux and macOS, %APPDATA%\SatMe on Windows. */
fun dossierParDefaut(portable: File? = dossierPortable()): File {
    portable?.let { return it }
    val appdata = System.getenv("APPDATA")
    return if (System.getProperty("os.name").orEmpty().startsWith("Windows") && !appdata.isNullOrBlank())
        File(appdata, "SatMe") else File(System.getProperty("user.home"), ".satme")
}

/**
 * SatMe-Node: the MiniTiouner only, driven over the network — nothing else
 * loaded (no elements, no passes), so that a Raspberry Pi 3 does it.
 */
private fun mainNoeud(port: Int, dossier: File) {
    val stockage = StockageFichier(File(dossier, "reglages.properties"))
    val datv = DatvPc(stockage, File(dossier, "enregistrements"), lecteursLocaux = false)
    // Each board one role at a time: DATV reception, the SDR lent to SatMe-PC, the transmitter.
    var sdr: SdrNoeudPc? = null
    var tx: EmissionNoeudPc? = null
    fun datvTient(a: String) = if (datv.etat.actif && datv.recepteur == a) SdrNoeudPc.nomAppareil(a) + " reçoit la DATV sur le node : arrêter cette réception d'abord" else null
    val materiel = MaterielNoeud(stockage) { a ->
        if (sdr?.tient == a) SdrNoeudPc.nomAppareil(a) + " sert de SDR à SatMe-PC : l'arrêter d'abord"
        else if (tx?.tient == a) SdrNoeudPc.nomAppareil(a) + " émet" else null
    }
    datv.materiel = materiel
    val sdrN = SdrNoeudPc(stockage, ouvre = { materiel.ouvreLibre(it) }, occupe = { a -> datvTient(a) ?: if (tx?.tient == a) SdrNoeudPc.nomAppareil(a) + " émet" else null })
    val txN = EmissionNoeudPc(stockage, EmissionNoeudPc.reels(stockage),
        occupe = { a -> datvTient(a) ?: if (sdr?.tient == a) SdrNoeudPc.nomAppareil(a) + " sert de SDR à SatMe-PC : l'arrêter d'abord" else null })
    sdr = sdrN; tx = txN
    JournalNoeud.capture()
    val n = NoeudPc(datv, stockage, port, sdr = sdrN, tx = txN, sante = SanteNoeudPc(datv, sdrN, txN), synchronise = { stockage.synchronise() })
    n.demarre()
    println("SatMe-Node ${versionPc()} « ${n.nom} » : port ${n.portReel}")
    println("  LongMynd   : " + (datv.programme() ?: "INTROUVABLE (le compiler, ou --dossier/chemin)"))
    println("  SDR prêté  : " + SdrNoeudPc.nomAppareil(sdrN.appareil) + " · émetteur : " + SdrNoeudPc.nomAppareil(txN.appareil) +
        (if (txN.autorisee) " (émission AUTORISÉE)" else " (émission non autorisée)"))
    println("  Code à donner à SatMe-PC ou au téléphone : ${n.code}")
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { txN.arrete("SatMe-Node arrêté") }; runCatching { datv.arrete() }; n.arrete() })
    while (true) Thread.sleep(3_600_000L)
}

/** SatMe-PC's version, from its jar (a release's date), "dev" when built by hand. */
fun versionPc(): String = Main::class.java.`package`?.implementationVersion ?: "dev"

private object Main

/**
 * The station for the site's live page ([DirectSitePc.Station]): the satellite followed — or QO-100 while the station
 * works it (the SDR or the DATV receiver on it, the QO-100 tab at the rig) and the satellite followed is below the
 * horizon —, the mast as it reads back, the fixed dish's pointing for QO-100, the receivers and the rig in use, the
 * mode. Names, angles and frequencies only.
 */
/** The mast's last reading, to tell it moving between two looks ([stationSite], every few seconds). */
internal object MouvementRotor {
    private var az: Double? = null
    private var el: Double? = null
    private var ms = 0L
    /** [a], [e] read at [t]: did it move by half a degree or more since the reading of up to 12 s before? */
    @Synchronized fun bouge(a: Double?, e: Double?, t: Long): Boolean {
        val avant = if (t - ms <= 12_000L) az to el else null to null
        az = a; el = e; ms = t
        val da = if (a != null && avant.first != null) Math.abs(((a - avant.first!!) % 360.0 + 540.0) % 360.0 - 180.0) else 0.0
        val de = if (e != null && avant.second != null) Math.abs(e - avant.second!!) else 0.0
        return da >= 0.5 || de >= 0.5
    }
}

internal fun stationSite(station: StationPc, sdr: SdrPc, datv: DatvPc, son: SonStation, enEmission: Boolean, passageSstv: () -> Boolean,
                         montage: () -> DirectSitePc.MontageVif? = { null }): DirectSitePc.Station {
    val Q = fr.f4ioz.satcombo.domain.Qo100
    val e = station.etat.value
    val t = System.currentTimeMillis()
    val suivi = e.suivi
    val pos = e.position
    val datvQo = datv.etat.actif && fr.f4ioz.satcombo.datv.IndicatifsImage.qo100(datv.reglage.cielKhz)
    val surQo = suivi?.catalogNumber == Q.NORAD || (sdr.etat.value.actif && sdr.surQo100) || datvQo || station.qo100.etat.value.auPoste
    val pointage = e.observateur?.let { Q.pointage(it.latDeg, it.lonDeg) }
    fun emetteurs(l: List<fr.f4ioz.satcombo.data.Transmitter>) = l.filter { it.alive }.take(6).map {
        DirectSitePc.Emetteur(it.description, it.mode, it.downlinkLowHz, it.uplinkLowHz) }
    val sat = if (surQo && (suivi == null || suivi.catalogNumber == Q.NORAD || (pos?.elevationDeg ?: -90.0) < 0.0)) {
        val p = pos?.takeIf { suivi?.catalogNumber == Q.NORAD }
        DirectSitePc.Sat("QO-100", Q.NORAD, true, p?.azimuthDeg ?: pointage?.azDeg, p?.elevationDeg ?: pointage?.elDeg, p?.rangeKm,
            emetteurs = emetteurs(if (suivi?.catalogNumber == Q.NORAD) e.emetteurs else station.emetteursDe(Q.NORAD)),
            choisi = if (suivi?.catalogNumber == Q.NORAD) station.emetteurChoisi()?.description else null)
    } else if (suivi != null) {
        val pas = e.passage?.takeIf { it.losEpochMs > t && it.catalogNumber == suivi.catalogNumber }
            ?: e.passagesSuivi.firstOrNull { it.losEpochMs > t && it.catalogNumber == suivi.catalogNumber }
        DirectSitePc.Sat(suivi.name, suivi.catalogNumber, false, pos?.azimuthDeg, pos?.elevationDeg, pos?.rangeKm, pos?.rangeRateKmS,
            pas?.aosEpochMs, pas?.losEpochMs, pas?.maxElevationDeg, emetteurs(e.emetteurs), station.emetteurChoisi()?.description)
    } else null
    val r = station.stationRotor.etat.value
    val rotor = if (!r.rotorEnabled) null else {
        val az = r.rotorAimAz ?: r.rotorActualAz
        val el = if (r.rotorAzOnly) null else r.rotorAimEl ?: r.rotorActualEl
        val ecartAz = if (az != null && r.rotorTargetAz != null) Math.abs(((r.rotorTargetAz!! - az) % 360.0 + 540.0) % 360.0 - 180.0) else 0.0
        val ecartEl = if (el != null && r.rotorTargetEl != null) Math.abs(r.rotorTargetEl!! - el) else 0.0
        val seuil = maxOf(2.0, r.rotorDeadband.toDouble())
        // Moving: far from where it is sent, or read somewhere else than a moment ago.
        val bouge = MouvementRotor.bouge(az, el, t)
        DirectSitePc.Rotor(r.rotorConnected, az, el, r.rotorTargetAz, if (r.rotorAzOnly) null else r.rotorTargetEl,
            r.rotorConnected && (ecartAz > seuil || ecartEl > seuil || bouge), r.rotorOutOfRange, r.rotorAzOnly)
    }
    val parabole = if (sat?.geo == true && pointage != null && pointage.visible) pointage.azDeg to pointage.elDeg else null
    val es = sdr.etat.value
    val sdrC = DirectSitePc.Sdr(es.actif, DirectSitePc.nomSdr(sdr.recepteur), es.cielHz.takeIf { it > 0 })
    val de = datv.etat
    val datvC = DirectSitePc.DatvCourt(de.actif, de.verrouille, de.merDb, runCatching { datv.marge() }.getOrNull(), de.service, datv.reglage.cielKhz,
        when (datv.reglage.lnb) { "v" -> "V"; "h" -> "H"; else -> null })
    val cat = station.stationCat.etat.value
    val poste = if (!e.catConnecte) null else DirectSitePc.Poste(DirectSitePc.nomPoste(e.catModele), true, cat.descenteHz, cat.monteeHz, cat.mode)
    val modePoste = cat.mode?.uppercase().orEmpty()
    val mode = when {
        de.actif -> "DATV"
        son.ft8.enMarche -> son.ft8.mode
        son.sstv.etat.value.mode.isNotEmpty() || passageSstv() -> "SSTV"
        !e.catConnecte -> null
        modePoste.startsWith("CW") -> "CW"
        cat.donnees == true || modePoste.contains("DATA") || modePoste.endsWith("-D") -> "numérique"
        modePoste.startsWith("FM") || modePoste.startsWith("USB") || modePoste.startsWith("LSB") || modePoste.startsWith("AM") -> "phonie"
        else -> null
    }
    return DirectSitePc.Station(sat, rotor, parabole, sdrC, datvC, poste, enEmission, mode, montage())
}

/** The voices installed with « voix » by installe-satme.sh / the engines' door: French and English, a man and a woman each. */
val VOIX_IA = listOf("fr_FR-siwis-medium", "fr_FR-gilles-low", "en_US-ljspeech-medium", "en_US-john-medium")
