/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cat.CivController
import fr.f4ioz.satcombo.cat.Ic9700Sim
import fr.f4ioz.satcombo.cat.ModeleIcom
import fr.f4ioz.satcombo.cat.PosteCat
import fr.f4ioz.satcombo.cat.PosteCatCiv
import fr.f4ioz.satcombo.data.AgendaStore
import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.data.SatPass
import fr.f4ioz.satcombo.data.SatPosition
import fr.f4ioz.satcombo.data.SettingsStore
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.domain.BandeConversion
import fr.f4ioz.satcombo.domain.Convertisseur
import fr.f4ioz.satcombo.domain.TableConversion
import fr.f4ioz.satcombo.domain.UsageConversion
import fr.f4ioz.satcombo.domain.Doppler
import fr.f4ioz.satcombo.domain.MemoireLiaison
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.location.Maidenhead
import fr.f4ioz.satcombo.plateforme.PortsSerie
import fr.f4ioz.satcombo.plateforme.Stockage
import fr.f4ioz.satcombo.station.MondeCat
import fr.f4ioz.satcombo.station.MondeRotor
import fr.f4ioz.satcombo.station.StationCat
import fr.f4ioz.satcombo.station.StationRotor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import fr.f4ioz.satcombo.domain.Qo100
import fr.f4ioz.satcombo.domain.SoleilQo100
import fr.f4ioz.satcombo.station.PiloteQo100
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the page shows of the station, one copy, changed only through `update {}`. */
data class EtatPc(
    val maintenant: Long = 0L,
    val satellites: List<TleEntry> = emptyList(),
    val catalogue: String = "",
    val locator: String = "",
    val observateur: Observer? = null,
    val indicatif: String = "",
    /** The next passes of every satellite, soonest first. */
    val passages: List<SatPass> = emptyList(),
    val calculEnCours: Boolean = false,
    /** The satellite followed. */
    val suivi: TleEntry? = null,
    val position: SatPosition? = null,
    /** Its pass now, or its next one; its (az, el) arc. */
    val passage: SatPass? = null,
    val arc: List<Pair<Double, Double>> = emptyList(),
    val emetteurs: List<Transmitter> = emptyList(),
    val emetteur: Int = 0,
    /** The rest frequency chosen (sky, Hz), null: the transmitter's centre. */
    val repos: Long? = null,
    // CAT
    val catModele: String = "IC9700",
    val catConnecte: Boolean = false,
    val catStatut: String = "",
    val catSimule: Boolean = false,
    /** Connected, but the rig no longer answers: the loop waits, a read is tried now and then (see [fr.f4ioz.satcombo.station.RepriseCat]). */
    val catMuet: Boolean = false,
    /** The link's state in words: silent since, next try, the last refusal (dated); "" when all is well. */
    val catLiaison: String = "",
    val maintienDoppler: Boolean = false,
    /** « Direct (sans satellite) »: the hold above, named and kept across the passes; the modules work the rig's dial ([fr.f4ioz.satcombo.station.ModeDirect]). */
    val direct: Boolean = false,
    /** The satellites marked ★ (catalog numbers). */
    val favoris: Set<Int> = emptySet(),
    /** amsat.org's status page: is each satellite heard these days (by AMSAT name). */
    val amsat: Map<String, fr.f4ioz.satcombo.data.AmsatReport> = emptyMap(),
    /** The satellite followed's own settings: RX calibration, TX shift, their reference. */
    val calibHz: Long = 0L,
    val txShiftHz: Long = 0L,
    val refCalibHz: Long? = null,
    val refTxHz: Long? = null,
    /** The satellite followed's next passes (3 days). */
    val passagesSuivi: List<SatPass> = emptyList(),
    /** The passes chosen ahead, as on the phone. */
    val agenda: List<fr.f4ioz.satcombo.data.AgendaStore.AgendaEvent> = emptyList(),
    /** Follow by itself the satellite an appointment names, from 5 min before it. */
    val agendaSuivi: Boolean = true,
    /** « Entre deux passages programmés : ne rien suivre » — after a campaign, appointment or automatic-mode pass, back to no satellite (off by default). */
    val entreRien: Boolean = false,
    /** The satellite followed's pass just over (its contacts still shown a while). */
    val dernierPassage: SatPass? = null,
    /** The skeds announced on hams.at (Réglages: off by default, as on the phone). */
    val skeds: List<fr.f4ioz.satcombo.data.SkedAlert> = emptyList(),
)

/**
 * The station on a PC: satellites and passes, the satellite followed, the
 * rig (CAT Doppler) and the mast — the engine's stations ([StationCat],
 * [StationRotor]), answered here as the phone's ViewModel answers them.
 *
 * Nothing opens by itself: the rig and the mast connect when asked, on the
 * port chosen. The settings are those of the phone, in a file.
 */
class StationPc(
    val stockage: Stockage,
    private val catalogue: Catalogue,
    val ports: PortsSerie,
    private val portee: CoroutineScope,
    private val horloge: () -> Long = System::currentTimeMillis,
    /** Each satellite's settings (the phone's "satcombo_satconfig"). */
    val stockageSat: Stockage = fr.f4ioz.satcombo.plateforme.StockageMemoire(),
    /** The agenda (the phone's "satcombo_agenda"). */
    val stockageAgenda: Stockage = fr.f4ioz.satcombo.plateforme.StockageMemoire(),
) {
    private val satConfig = fr.f4ioz.satcombo.data.SatConfigStore(stockageSat)
    val settings = SettingsStore(stockage)
    /**
     * The rig tuned to the followed satellite even while it is below the
     * horizon (to be ready before AOS, or on the bench) — off unless chosen;
     * the phone's own setting has another default.
     */
    /** The page on this PC stops a transmission after 2 s without news too, like a remote one. */
    var txChienLocal: Boolean
        get() = stockage.getBoolean("tx_chien_local_pc", false)
        set(v) { stockage.edit().putBoolean("tx_chien_local_pc", v).apply() }

    var catSousHorizon: Boolean
        get() = stockage.getBoolean("cat_sous_horizon_pc", false)
        set(v) { stockage.edit().putBoolean("cat_sous_horizon_pc", v).apply() }
    private val predicteur = PassPredictor()

    private val _etat = MutableStateFlow(EtatPc())
    val etat: StateFlow<EtatPc> = _etat.asStateFlow()
    private fun change(f: EtatPc.() -> EtatPc) = _etat.update { it.f() }

    // ------------------------------------------------------------------ CAT

    private val civ = CivController(ports)
    private val posteCiv = PosteCatCiv(civ)
    /**
     * « Émission par le réseau autorisée » (Réglages › Émission du poste): off
     * by default, changed only from this PC (never from a remote page nor a
     * phone backup). Off, the network link refuses PTT and asks no TX audio.
     */
    var txReseauAutorise: Boolean
        get() = stockage.getBoolean(CLE_TX_RESEAU, false)
        set(v) { stockage.edit().putBoolean(CLE_TX_RESEAU, v).apply() }

    /** « Prise en main complète à distance » (Réglages › Accès à distance): a logged-in remote page does what this PC's page does. */
    val priseEnMain = PriseEnMainPc(stockage)

    /** Transmitting over the network allowed now: the box, or the full remote control switched on. */
    val txReseauEffectif: Boolean get() = txReseauAutorise || priseEnMain.active

    /** The IC-9700 on the network (Réglages › Poste › Liaison « Réseau »): the CAT's CI-V and a sound source. */
    val icomReseau = fr.f4ioz.satcombo.cat.icomreseau.PosteIcomReseau(settings, emissionAutorisee = { txReseauEffectif })
    /** The rigs driven as a pair, the phone's drivers: FT-817 / IC-705 (one each side), TS-2000, TH-D72. */
    private val paire = fr.f4ioz.satcombo.cat.Ft817Pair(ports)
    private val postePaire = fr.f4ioz.satcombo.cat.PosteCatPaire(paire)
    private val fil = Mutex()
    private var boucleCat: Job? = null
    /** The adapter the rig is on: the mast's search never opens it. */
    @Volatile private var clePoste: String = ""

    /**
     * The automatic SSTV tuning's share of the downlink (sky Hz), added to
     * the Doppler loop's own writes (see [SstvPc.afc]); 0 when off.
     */
    @Volatile var afcSstvHz: Long = 0L

    /** The telemetry automatic tuning's share (RX only, sky Hz), added beside the SSTV one ([TelemesurePc.calageActif]); 0 when off. */
    @Volatile var afcTlmHz: Long = 0L

    /**
     * The access tone the Doppler loop arms (tenths of Hz; 0: none; -1: from
     * the transmitter's description, as always). Set by « Trafic satellite »
     * ([TraficLeoPc]); -1 while it is off.
     */
    @Volatile var ctcssVoulu: () -> Int = { -1 }

    val stationCat = StationCat(object : MondeCat {
        override fun connecte() = _etat.value.catConnecte
        // Behind the converter table's guard: a frequency no rig band and no line's IF holds is not sent.
        override fun poste(): PosteCat = fr.f4ioz.satcombo.cat.PosteCatFiltre(if (_etat.value.catModele in PAIRES) postePaire else posteCiv) { hz ->
            atteignableCat(hz).also { if (!it) noteRefusBande(hz) } }
        override fun atteignable(posteHz: Long) = atteignableCat(posteHz)
        // A pair with only its TX rig: nothing to read back.
        override fun emetSeul() = _etat.value.catModele in PAIRES && !paire.rx.isOpen && paire.tx.isOpen
        override fun aprsEnEmission() = false
        override fun texteCwEnCours() = texteCwTenu()
        // In direct mode the loop is told of no satellite at all: it only reads the dial, as below the horizon.
        override fun satellite() = _etat.value.let { if (it.direct) null else it.position }
        override fun catnum() = _etat.value.let { if (it.direct) null else it.suivi?.catalogNumber }
        override fun transpondeur() = if (_etat.value.direct) null else emetteurChoisi()
        override fun sousHorizonAussi() = catSousHorizon && !_etat.value.direct
        override fun calibrationHz() = _etat.value.calibHz
        override fun decalageTxHz() = _etat.value.txShiftHz
        override fun poseDecalageTx(hz: Long) = reglageSat(txHz = hz)
        override fun decalageRxHz() = ecouteGenesisHz()
        override fun afcRxHz() = afcSstvHz + afcTlmHz
        // The CW module activated (the CW decoder switched on): a linear transponder's two legs in CW, until FT4/FT8 is activated.
        override fun modeCw() = moduleTrafic == fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.CW
        override fun monteeCw() = monteeCwTenue()
        // QO-100 drives the rig itself, when asked: the Doppler loop then holds.
        override fun maintienDoppler() = _etat.value.maintienDoppler || qo100.etat.value.auPoste
        override fun dopplerRx() = true
        override fun moletteTxDecalage() = false
        override fun txSuitVite() = false
        override fun modelePoste() = _etat.value.catModele
        override fun inversionForcee(): Boolean? = null
        // « Trafic satellite »: the satellite's preset tone, or SO-50's arming tone for a moment (automatic otherwise).
        override fun ctcssChoisi() = runCatching { ctcssVoulu() }.getOrDefault(-1).coerceAtLeast(0)
        override fun ctcssAuto() = runCatching { ctcssVoulu() }.getOrDefault(-1) < 0
        override fun repos() = _etat.value.repos
        override fun poseRepos(hz: Long) = change { copy(repos = hz) }
        // The converters (LNB, transverter): the table's first line for the rig's RX or TX side.
        override fun posteRx(satHz: Long) = posteRxCat(satHz)
        override fun satDepuisPoste(posteHz: Long): Long {
            val attendu = cielAttendu(descente = true) ?: return posteHz
            return TableConversion.depuisAppareil(bandes(), posteHz, UsageConversion.CAT_RX, rfAttendu = attendu)
        }
        override fun posteTx(satHz: Long) = posteTxCat(satHz)
        override fun satDepuisPosteTx(posteHz: Long): Long {
            val attendu = cielAttendu(descente = false) ?: return posteHz
            return TableConversion.depuisAppareil(bandes(), posteHz, UsageConversion.CAT_TX, rfAttendu = attendu)
        }
        override fun donnees() = runCatching { donneesFt8() }.getOrDefault(false)
        override fun emissionEnCours() = runCatching { posteEmet() }.getOrDefault(false)
        override fun dopplerFin() = runCatching { dopplerFinFt8() }.getOrDefault(false)
        // The range rate of the very instant the loop writes (the position above is a second old, more when the station is busy).
        override fun vitesseRadialeA(tMs: Long): Double? {
            val e = _etat.value
            return predicteur.positionAt(e.suivi ?: return null, e.observateur ?: return null, tMs).rangeRateKmS
        }
    }, horloge)

    // ---------------------------------------------------------------- data mode (USB-D) for FT8/FT4

    /** FT8/FT4 wants the rig in its data modes now (set by Main: armed, listening, « Mode données » ticked). */
    @Volatile var donneesFt8: () -> Boolean = { false }
    /** FT8/FT4 listens: the downlink's Doppler written by fine steps ([StationCat.pasDopplerHz]; set by Main). */
    @Volatile var dopplerFinFt8: () -> Boolean = { false }
    /** The rig is keyed (anyone's PTT): no mode written meanwhile (set by Main). */
    @Volatile var posteEmet: () -> Boolean = { false }
    /** The data flags switched for FT8/FT4 and what to put back. */
    val basculeDonnees = fr.f4ioz.satcombo.station.BasculeDonnees(horloge)

    private fun posteCourant(): PosteCat = if (_etat.value.catModele in PAIRES) postePaire else posteCiv

    /** Does SatMe switch the connected rig's data mode (an IC-9700)? */
    fun donneesPossibles(): Boolean = _etat.value.catConnecte && posteCourant().donneesPossibles

    /** May FT8/FT4 key now, as far as the data mode goes? */
    fun donneesPretes(): Boolean = !_etat.value.catConnecte || basculeDonnees.pret(posteCourant(), donneesFt8())

    /** The rig's mode read outside the Doppler loop (« USB-D »), when the FT8 tab asked; when. */
    @Volatile private var modeLu: String? = null
    @Volatile private var modeLuMs = 0L
    @Volatile private var modeDemandeMs = Long.MIN_VALUE / 2

    /**
     * The rig's mode for the FT8 tab (« USB-D »): the Doppler loop's reading
     * while it drives, else one of SatMe's own (every 2 s while the tab asks).
     */
    fun modePoste(): String? {
        if (!_etat.value.catConnecte) return null
        modeDemandeMs = horloge()
        val boucle = stationCat.etat.value.mode
        return if (pilotageDoppler() && boucle != null) boucle else modeLu ?: boucle
    }

    /** The rig seen keyed while SatMe held its data mode and was not keying it itself (the operator's own PTT, VOX): when. */
    @Volatile private var pttPosteMs = Long.MIN_VALUE / 2
    private var pttLuMs = Long.MIN_VALUE / 2

    /** The operator keys the rig by hand now (read every second, only while the data mode is held for FT8/FT4 on an IC-9700). */
    fun pttALaMain(): Boolean = horloge() - pttPosteMs < 3_000L

    /** Between two Doppler rounds: the data modes switched or put back, the mode read for the tab. */
    private suspend fun tourDonnees() {
        val poste = posteCourant()
        val emet = runCatching { posteEmet() }.getOrDefault(false)
        val voulu = runCatching { donneesFt8() }.getOrDefault(false)
        basculeDonnees.tour(poste, voulu, emet)
        val t = horloge()
        if (voulu && !emet && posteIc9700() && t - pttLuMs >= 1_000L) {
            pttLuMs = t
            if (civ.isTransmitting() == true) pttPosteMs = t
        }
        if (posteIc9700() && !emet && !pilotageDoppler() && t - modeDemandeMs < 3_000L && t - modeLuMs >= 2_000L) {
            modeLuMs = t
            val m = civ.readMode()
            val d = civ.readDataMode()
            modeLu = m?.let { fr.f4ioz.satcombo.cat.CatDecode.civModeName(it) + (if (d == true) "-D" else "") }
        }
    }

    // ---------------------------------------------------------------- the converter table

    /** The two converters as they were set before the table (and still are by the QO-100 chain). */
    private fun convRxAncien() = Convertisseur(actif = settings.convRxActif, olHz = settings.convRxOlHz,
        inverseur = settings.convRxInverseur, basHz = settings.convRxBasHz, hautHz = settings.convRxHautHz)
    private fun convTxAncien() = Convertisseur(actif = settings.convTxActif, olHz = settings.convTxOlHz,
        inverseur = settings.convTxInverseur, basHz = settings.convTxBasHz, hautHz = settings.convTxHautHz)

    @Volatile private var tableLue: Pair<String?, List<BandeConversion>>? = null

    /**
     * The converter table (Réglages › Poste et rotor). Made the first time
     * from the two older converters, which come first: nothing set before is
     * lost, nothing changes by itself.
     */
    fun bandes(): List<BandeConversion> {
        val texte = settings.convBandes
        tableLue?.let { (k, t) -> if (k == texte) return t }
        val t = TableConversion.lit(texte)
            ?: TableConversion.migre(convRxAncien(), settings.convRxCle, settings.convRxPoste, convTxAncien()).also { settings.convBandes = TableConversion.ecrit(it) }
        tableLue = settings.convBandes to t
        return t
    }

    /**
     * A new table from the page. The QO-100 chain's lines are written back to
     * its two converters, so its screen shows what is used.
     */
    fun poseBandes(t: List<BandeConversion>) {
        val table = t.take(TableConversion.MAX_LIGNES)
        settings.convBandes = TableConversion.ecrit(table)
        val rx = table.firstOrNull { it.chaine == TableConversion.CHAINE_RX }
        settings.convRxActif = rx?.actif == true
        rx?.let { settings.convRxOlHz = it.olHz; settings.convRxInverseur = it.inverse; settings.convRxBasHz = it.basHz
            settings.convRxHautHz = it.hautHz; settings.convRxCle = it.sdr; settings.convRxPoste = it.catRx }
        val tx = table.firstOrNull { it.chaine == TableConversion.CHAINE_TX }
        settings.convTxActif = tx?.actif == true
        tx?.let { settings.convTxOlHz = it.olHz; settings.convTxInverseur = it.inverse; settings.convTxBasHz = it.basHz; settings.convTxHautHz = it.hautHz }
        stationCat.oublieArmement()
    }

    /** The presets back, the QO-100 chain's lines kept on top. */
    fun retablitBandes() = poseBandes(TableConversion.migre(convRxAncien(), settings.convRxCle, settings.convRxPoste, convTxAncien()))

    /** The QO-100 chain was set elsewhere (its screen, the single LO fields): its lines follow. */
    private fun synchroniseChaine() {
        val t = TableConversion.avecChaine(bandes(), convRxAncien(), settings.convRxCle, settings.convRxPoste, convTxAncien())
        settings.convBandes = TableConversion.ecrit(t)
        stationCat.oublieArmement()
    }

    /** What the rig's RX is set to for the sky's [satHz]: the IF of its line, else [satHz]. */
    fun posteRxCat(satHz: Long): Long = TableConversion.versAppareil(bandes(), satHz, UsageConversion.CAT_RX)

    /** What the rig's TX is set to for the sky's [satHz]. */
    fun posteTxCat(satHz: Long): Long = TableConversion.versAppareil(bandes(), satHz, UsageConversion.CAT_TX)

    /** The dongle's line for the sky's [cielHz] as a converter ([Convertisseur.AUCUN] when none). */
    fun convSdr(cielHz: Long): Convertisseur =
        TableConversion.bande(bandes(), cielHz, UsageConversion.SDR)?.convertisseur() ?: Convertisseur.AUCUN

    /** The dongle's line producing [cleHz] as a converter ([Convertisseur.AUCUN] when none). */
    fun convSdrDeFi(cleHz: Long): Convertisseur =
        bandes().firstOrNull { it.sdr && it.accepteFi(cleHz) }?.convertisseur() ?: Convertisseur.AUCUN

    /**
     * May the rig be sent [posteHz]? One of its bands, or the IF of a line in
     * front of it (a 28 MHz transverter's, which no satellite rig band holds).
     */
    fun atteignableCat(posteHz: Long): Boolean =
        ((fr.f4ioz.satcombo.cat.BandPlan.band(posteHz) != fr.f4ioz.satcombo.cat.BandPlan.Band.AUTRE || bandeSatelliteDuPoste(posteHz)) && couvertParLePoste(posteHz)) ||
            TableConversion.fiConnue(bandes(), posteHz, UsageConversion.CAT_RX) || TableConversion.fiConnue(bandes(), posteHz, UsageConversion.CAT_TX)

    /**
     * A band outside 2 m / 70 cm / 23 cm that the rig's own satellite mode works on (the TS-2000's 10 m: AO-7 mode A
     * downlink at 29 MHz). Without it the guard dropped such a downlink, the loop saying « pilote » all the while.
     */
    private fun bandeSatelliteDuPoste(hz: Long): Boolean {
        val m = _etat.value.catModele
        return m != "PAIRE" && fr.f4ioz.satcombo.cat.BandesPoste.bandes(m)?.any { hz in it && it.satellite } == true
    }

    /** The rig's own coverage ([fr.f4ioz.satcombo.cat.BandesPoste]): a pair, either of its two rigs. */
    private fun couvertParLePoste(hz: Long): Boolean {
        val m = _etat.value.catModele
        if (m == "PAIRE") {
            val c = choixCat
            return fr.f4ioz.satcombo.cat.BandesPoste.couvre(fr.f4ioz.satcombo.cat.BandesPoste.modelePaire(c?.rxIc705 == true), hz) ||
                fr.f4ioz.satcombo.cat.BandesPoste.couvre(fr.f4ioz.satcombo.cat.BandesPoste.modelePaire(c?.txIc705 == true), hz)
        }
        return fr.f4ioz.satcombo.cat.BandesPoste.couvre(m, hz)
    }

    /** Why the rig is not sent [hz], in words: its bands, or no converter line. */
    fun refusBande(hz: Long): String {
        val m = _etat.value.catModele.let { if (it == "PAIRE") fr.f4ioz.satcombo.cat.BandesPoste.modelePaire(choixCat?.rxIc705 == true) else it }
        return fr.f4ioz.satcombo.cat.BandesPoste.refus(m, hz)
            ?: String.format(java.util.Locale.FRANCE, "%.3f MHz hors des bandes du poste et d'aucune ligne de conversion — commande non envoyée", hz / 1e6)
    }

    /** The last frequency the guard kept from the rig (in words) and when (ms). */
    @Volatile private var refusBandeTexte = ""
    @Volatile private var refusBandeMs = 0L
    @Volatile private var refusBandeHz = 0L

    private fun noteRefusBande(hz: Long) {
        if (hz != refusBandeHz || refusBandeTexte.isEmpty()) { refusBandeHz = hz; refusBandeTexte = refusBande(hz) }
        refusBandeMs = horlogeCat()
    }

    /** The sky frequency the rig should be near: QO-100's when its tab holds the rig, else the transmitter followed. */
    private fun cielAttendu(descente: Boolean): Long? {
        val q = qo100.etat.value
        if (q.auPoste) return if (descente) q.descenteHz else q.monteeHz
        // Direct mode: the dial is where the operator put it, no satellite's frequency is expected.
        if (_etat.value.direct) return null
        val t = emetteurChoisi() ?: return null
        return if (descente) t.downlinkLowHz else t.uplinkLowHz
    }

    /** What the rig is sent for one side: the sky, the IF, the line used, or why nothing is sent. */
    class FiCat(val cielHz: Long, val fiHz: Long, val bande: String?, val refus: String?)

    /** [cielHz] through the table for the rig's [usage] (CAT_RX or CAT_TX). */
    fun fiCat(cielHz: Long, usage: UsageConversion): FiCat {
        val b = TableConversion.bande(bandes(), cielHz, usage)
        val fi = b?.fi(cielHz) ?: cielHz
        val cote = if (usage == UsageConversion.CAT_TX) "émission" else "réception"
        val m = _etat.value.catModele
        // In a band SatMe drives, but not one this rig has: its own words; else the converter table's.
        val horsPoste = fr.f4ioz.satcombo.cat.BandPlan.band(cielHz) != fr.f4ioz.satcombo.cat.BandPlan.Band.AUTRE && m != "PAIRE"
        val refus = when {
            b != null || atteignableCat(cielHz) -> null
            horsPoste && fr.f4ioz.satcombo.cat.BandesPoste.refus(m, cielHz) != null -> fr.f4ioz.satcombo.cat.BandesPoste.refus(m, cielHz) + " ($cote)"
            else -> String.format(java.util.Locale.FRANCE,
                "%.3f MHz (%s) : aucune ligne de conversion pour le poste, commande non envoyée (Réglages › Poste et rotor › Convertisseurs)", cielHz / 1e6, cote)
        }
        return FiCat(cielHz, fi, b?.nom, refus)
    }

    /** The converters, set on the page (Hz; an LO of 0 turns one off): the QO-100 chain's lines. */
    fun poseConvertisseurs(rxOl: Long?, rxInverseur: Boolean?, txOl: Long?, txInverseur: Boolean?) {
        bandes()
        rxOl?.let { settings.convRxOlHz = it; settings.convRxActif = it > 0; settings.convRxPoste = it > 0 }
        rxInverseur?.let { settings.convRxInverseur = it }
        txOl?.let { settings.convTxOlHz = it; settings.convTxActif = it > 0 }
        txInverseur?.let { settings.convTxInverseur = it }
        synchroniseChaine()
    }

    /** The QRZ card in the log (photo, distance, map): the operator's choice, on by default. */
    var ficheQrz: Boolean
        get() = stockage.getBoolean("pc_qrz_fiche", true)
        set(v) { stockage.edit().putBoolean("pc_qrz_fiche", v).apply() }

    /** Réglages › Aide et affichage: the assistant (the next thing to do, shown on the page), off by default. */
    var assistant: Boolean
        get() = stockage.getBoolean("pc_assistant", false)
        set(v) { stockage.edit().putBoolean("pc_assistant", v).apply() }

    /** Réglages › Aide et affichage: the light interface (the explanation texts hidden), off by default. */
    var interfaceAllegee: Boolean
        get() = stockage.getBoolean("pc_interface_allegee", false)
        set(v) { stockage.edit().putBoolean("pc_interface_allegee", v).apply() }

    /** Réglages › Aide et affichage › Apparence: setting [cle] (theme, forme, densite, interface), its default when unknown. */
    fun apparence(cle: String): String =
        fr.f4ioz.satcombo.demo.ApparencePagePc.valeur(cle, stockage.getString("pc_apparence_$cle", null)) ?: fr.f4ioz.satcombo.demo.ApparencePagePc.defaut(cle)

    /** Sets [cle] to [v] if it is one of its values; false otherwise. */
    fun regleApparence(cle: String, v: String?): Boolean {
        val ok = fr.f4ioz.satcombo.demo.ApparencePagePc.valeur(cle, v) ?: return false
        stockage.edit().putString("pc_apparence_$cle", ok).apply()
        return true
    }

    /** The tabs' layouts (their tiles, columns, panels), each interface its own, keyed as the page names them. */
    val dispositions: org.json.JSONObject
        get() = runCatching { org.json.JSONObject(stockage.getString("pc_dispositions", null) ?: "{}") }.getOrDefault(org.json.JSONObject())

    /** Layout [cle] kept ([json] checked), or forgotten ([json] blank): false when either is refused. */
    fun regleDisposition(cle: String, json: String?): Boolean = synchronized(this) {
        if (!fr.f4ioz.satcombo.demo.ApparencePagePc.CLE_DISPOSITION.matches(cle)) return false
        val d = dispositions
        if (json.isNullOrBlank()) d.remove(cle)
        else {
            val o = fr.f4ioz.satcombo.demo.ApparencePagePc.disposition(json) ?: return false
            if (!d.has(cle) && d.length() >= 40) return false
            d.put(cle, o)
        }
        stockage.edit().putString("pc_dispositions", d.toString()).apply()
        true
    }

    /** « Disposition par défaut »: every layout forgotten. */
    fun oublieDispositions() { stockage.edit().remove("pc_dispositions").apply() }

    // ---------------------------------------------------------------- the SDR dongle

    /** What the dongle listens to: the transmitter's downlink at rest, with its Doppler now (sky, calibration in), its mode. */
    class EcouteSdr(val reposHz: Long, val cibleHz: Long, val mode: String, val satellite: String)

    fun ecouteSdr(): EcouteSdr? {
        val e = _etat.value
        // METEOR: the transmitter SatMe decodes (LRPT 72 k on 137.9 or 137.1), whichever is chosen.
        val t = if (estMeteor()) {
            val c = emetteurChoisi()
            if (c != null && fr.f4ioz.satcombo.meteor.RecepteurMeteor.voieDecodable(c.description, c.downlinkLowHz)) c
            else e.emetteurs.getOrNull(fr.f4ioz.satcombo.meteor.RecepteurMeteor.choisitVoie(e.emetteurs.map { it.description to it.downlinkLowHz })) ?: c
        } else emetteurChoisi()
        t ?: return null
        val lo = t.downlinkLowHz ?: return null
        val repos = e.repos ?: (lo + (t.downlinkHighHz ?: lo)) / 2
        // Below the horizon nothing is heard: the rest, not a Doppler that means nothing.
        val p = e.position
        val rr = if (p != null && p.elevationDeg >= 0) p.rangeRateKmS else 0.0
        // Narrow data heard in SSB (SSDV, GENESIS FSK, FSK under 1200 bit/s): the dongle in USB, as the rig in USB-D.
        val mode = if (!t.isTransponder && fr.f4ioz.satcombo.domain.ModeRadio.donnees(t.mode, t.baud)) "USB" else t.mode.orEmpty()
        return EcouteSdr(repos, Doppler.downlink(repos, rr) + e.calibHz + ecouteGenesisHz(), mode, e.suivi?.name.orEmpty())
    }

    /**
     * GENESIS FSK heard in USB (HADES-SA): the satellite's own oscillator
     * wanders 0 to 1.3 kHz above its frequency (low when cold, rising as it
     * sends), so tuned on it the lower tone grazes 0 Hz. Listening
     * [ECOUTE_GENESIS_HZ] lower keeps it clear, the upper tone under the
     * rig's 3 kHz filter. 0 for any other transmitter.
     */
    fun ecouteGenesisHz(): Long = emetteurChoisi()
        ?.takeIf { !it.isTransponder && fr.f4ioz.satcombo.telemesure.RecepteurGenesis.Profil.pour(it.mode, it.baud) != null }
        ?.let { ECOUTE_GENESIS_HZ } ?: 0L

    /** The satellite followed is a METEOR-M sending LRPT pictures. */
    fun estMeteor(): Boolean = _etat.value.suivi?.let { fr.f4ioz.satcombo.meteor.RecepteurMeteor.emetLrpt(it.catalogNumber, it.name) } == true

    /** Is the followed satellite going north now (the picture is turned so that north is up)? */
    fun monteVersLeNord(): Boolean {
        val sat = _etat.value.suivi ?: return false
        val obs = _etat.value.observateur ?: return false
        val t = horloge()
        return runCatching { predicteur.positionAt(sat, obs, t + 60_000).latDeg > predicteur.positionAt(sat, obs, t).latDeg }.getOrDefault(false)
    }

    /** The next METEOR LRPT pass (or the one under way) within [heures]: satellite and pass. */
    fun prochainPassageMeteor(heures: Int = 24): Pair<TleEntry, fr.f4ioz.satcombo.data.SatPass>? {
        val obs = _etat.value.observateur ?: return null
        val now = horloge()
        // Kept a minute: the page asks every second.
        cacheMeteor?.let { (h, t, r) -> if (h == heures && now - t < 60_000L && (r == null || r.second.losEpochMs > now)) return r }
        return calculeProchainMeteor(obs, now, heures).also { cacheMeteor = Triple(heures, now, it) }
    }
    @Volatile private var cacheMeteor: Triple<Int, Long, Pair<TleEntry, fr.f4ioz.satcombo.data.SatPass>?>? = null

    private fun calculeProchainMeteor(obs: Observer, now: Long, heures: Int): Pair<TleEntry, fr.f4ioz.satcombo.data.SatPass>? {
        return _etat.value.satellites.filter { fr.f4ioz.satcombo.meteor.RecepteurMeteor.emetLrpt(it.catalogNumber, it.name) }.mapNotNull { sat ->
            runCatching {
                predicteur.upcomingPasses(sat, obs, now - 20 * 60_000L, heures, settings.minElevDeg.toDouble())
                    .firstOrNull { it.losEpochMs > now }?.let { sat to it }
            }.getOrNull()
        }.minByOrNull { it.second.aosEpochMs }
    }

    /** A sky frequency as the dongle receives it: through the table's first line for it. */
    fun versCle(satHz: Long): Long = TableConversion.versAppareil(bandes(), satHz, UsageConversion.SDR)

    /** The dongle's frequency back to the sky. */
    fun depuisCle(cleHz: Long): Long = TableConversion.depuisAppareil(bandes(), cleHz, UsageConversion.SDR)

    // ---------------------------------------------------------------- QO-100

    /** [catnum]'s passes between [deMs] and [aMs] (any height: the caller sorts them out); empty when unknown. */
    fun passagesDe(catnum: Int, deMs: Long, aMs: Long): List<SatPass> {
        val e = _etat.value
        val sat = e.satellites.firstOrNull { it.catalogNumber == catnum } ?: return emptyList()
        val obs = e.observateur ?: return emptyList()
        if (aMs <= deMs || !PassPredictor.elementsUtilisables(sat)) return emptyList()
        val heures = ((aMs - deMs + 3_599_999L) / 3_600_000L).toInt().coerceIn(1, 24 * 15)
        return runCatching { predicteur.upcomingPasses(sat, obs, deMs, heures, 0.0, settings.masqueHorizon) }.getOrDefault(emptyList())
            .filter { it.aosEpochMs < aMs }
    }

    /** Where [catnum] was (az, el) at each of [ts], from the elements loaded; null when it is unknown. */
    fun positionsDe(catnum: Int, ts: List<Long>): List<Pair<Double, Double>>? {
        val e = _etat.value
        val sat = e.satellites.firstOrNull { it.catalogNumber == catnum } ?: return null
        val obs = e.observateur ?: return null
        if (!PassPredictor.elementsUtilisables(sat)) return null
        return runCatching { predicteur.samplePositions(sat, obs, ts).map { it.azimuthDeg to it.elevationDeg } }.getOrNull()
    }

    /**
     * The pass of [catnum] that begins at [aosMs] (one of the lists'), looked at before it happens: its path, its
     * culmination, the Doppler on its main downlink. Read only — nothing is followed, tuned or moved. Null when unknown.
     */
    fun apercuPassage(catnum: Int, aosMs: Long): org.json.JSONObject? {
        val e = _etat.value
        val p = fr.f4ioz.satcombo.domain.ApercuPassage.retrouve(listOfNotNull(e.passage) + e.passagesSuivi + suivi3j + e.passages, catnum, aosMs) ?: return null
        val sat = e.satellites.firstOrNull { it.catalogNumber == catnum } ?: return null
        val obs = e.observateur ?: return null
        if (!PassPredictor.elementsUtilisables(sat)) return null
        val a = runCatching { fr.f4ioz.satcombo.domain.ApercuPassage.calcule(predicteur, sat, obs, p) }.getOrNull() ?: return null
        // The downlink the Doppler is told for: the one chosen when the satellite is followed, else the one kept for it, else its first live one known (nothing downloaded).
        val emetteur = (if (e.suivi?.catalogNumber == catnum) emetteurChoisi() else null)?.takeIf { it.downlinkLowHz != null }
            ?: runCatching { emetteursConnus()[catnum].orEmpty().filter { it.alive && it.downlinkLowHz != null } }.getOrDefault(emptyList())
                .let { l -> val d = runCatching { emetteurChoisiPour(catnum) }.getOrNull(); l.firstOrNull { it.description == d } ?: l.firstOrNull() }
        return fr.f4ioz.satcombo.demo.ApiStation.apercuPassage(p, a, emetteur, skedsDu(p), auAgenda(p), settings.masqueHorizon.elevationsDeg, sat.epochMs)
    }

    /** The epoch of [catnum]'s elements, null unknown. */
    fun epoqueElements(catnum: Int): Long? = _etat.value.satellites.firstOrNull { it.catalogNumber == catnum }?.epochMs

    /** A satellite's NORAD number from its name (« ISS » for « ISS (ZARYA) »), 0 unknown. */
    fun catnumDe(nom: String): Int {
        fun n(s: String) = s.uppercase().replace(Regex("\\(.*?\\)"), "").replace(Regex("[^A-Z0-9]"), "")
        val k = n(nom)
        if (k.isEmpty()) return 0
        if (k == "ISS") return 25544
        val l = _etat.value.satellites
        return (l.firstOrNull { n(it.name) == k } ?: l.firstOrNull { n(it.name).startsWith(k) || k.startsWith(n(it.name)) && n(it.name).length >= 3 })?.catalogNumber ?: 0
    }

    /** The pass of [catnum] under way at [t] (AOS, LOS); null when it is down or unknown. */
    fun passageEnCours(catnum: Int, t: Long): Pair<Long, Long>? {
        val e = _etat.value
        val sat = e.satellites.firstOrNull { it.catalogNumber == catnum } ?: return null
        val obs = e.observateur ?: return null
        return runCatching { predicteur.currentPass(sat, obs, t) }.getOrNull()
    }

    /** Where satellite [catnum] is from here at [t] (elevation, range rate…); null when unknown. */
    fun positionSatellite(catnum: Int, t: Long): fr.f4ioz.satcombo.data.SatPosition? {
        val e = _etat.value
        val sat = e.satellites.firstOrNull { it.catalogNumber == catnum } ?: return null
        val obs = e.observateur ?: return null
        return runCatching { predicteur.positionAt(sat, obs, t) }.getOrNull()
    }

    /** [catnum]'s passes over in the last three days, newest first: where a contact typed afterwards goes. */
    fun passagesFinis(catnum: Int): List<fr.f4ioz.satcombo.data.SatPass> {
        val e = _etat.value
        val sat = e.satellites.firstOrNull { it.catalogNumber == catnum } ?: return emptyList()
        val obs = e.observateur ?: return emptyList()
        return fr.f4ioz.satcombo.demo.ApiCalculs.passagesFinis(predicteur, sat, obs, horloge(), 72, settings.minElevDeg.toDouble())
    }

    /** A contact typed afterwards, on [catnum] at [quandMs] (the engine's, as on the phone); null: unknown satellite. */
    fun contactApres(catnum: Int, quandMs: Long, indicatif: String, locator: String, rstEnvoye: String, rstRecu: String,
                     note: String, mode: String): fr.f4ioz.satcombo.data.LogEntry? {
        val e = _etat.value
        val sat = e.satellites.firstOrNull { it.catalogNumber == catnum } ?: return null
        return fr.f4ioz.satcombo.demo.ApiCalculs.contactApres(predicteur, sat, e.observateur, quandMs, indicatif, locator,
            rstEnvoye, rstRecu, note, mode, e.locator)
    }

    /** Each pass with a contact reported "Heard" to amsat.org, when chosen (the phone's, the same). */
    val pushAmsat = fr.f4ioz.satcombo.domain.PushAmsat(settings)

    /** QO-100 as the phone's screen drives it: written when moved, never by a loop. */
    val qo100: PiloteQo100 by lazy {
        PiloteQo100(settings, satConfig, object : PiloteQo100.Materiel {
            override fun posteRx(satHz: Long) = posteRxCat(satHz)
            override fun posteTx(satHz: Long) = posteTxCat(satHz)
            override fun atteignable(posteHz: Long) = stationCat.atteignableParLePoste(posteHz)
            override fun ecris(dlSat: Long, ulSat: Long) {
                if (!_etat.value.catConnecte) { qo100.erreur("Poste non connecté (onglet Station)."); return }
                portee.launch {
                    runCatching { stationCat.ecrireCouple(dlSat, ulSat, sameBand = false) }
                        .onFailure { qo100.erreur(it.message ?: "CAT ?") }
                }
            }
            override fun convertisseursChanges() = synchroniseChaine()
        }).apply { ouvre() }
    }

    /** The followed satellite's rest, kept while QO-100 has the rig. */
    @Volatile private var reposAvantQo100: Long? = null

    /**
     * The rig to QO-100, or back. While held, the loop reads the rig and takes
     * what it finds as the followed satellite's rest — QO-100's frequency: the
     * rest is kept on taking, put back on giving, and the satellite armed anew.
     */
    fun qo100AuPoste(on: Boolean) {
        if (on == qo100.etat.value.auPoste) return
        // QO-100 taken at the rig is the operator's later gesture: the direct mode ends (QO-100 then holds the rig itself).
        if (on && _etat.value.direct) quitteDirect()
        if (on) reposAvantQo100 = _etat.value.repos
        qo100.auPoste(on)
        if (!on) {
            change { copy(repos = reposAvantQo100) }
            stationCat.oublieArmement()
        }
    }

    /** The dish's aim and the Sun's dates, for a square: computed once (a year of Sun, a second or two). */
    class CielQo100(val locator: String, val pointage: Qo100.Pointage, val soleilAzimutMs: Long?, val transits: List<SoleilQo100.Transit>)
    @Volatile private var cielQo100: CielQo100? = null
    @Volatile private var cielQo100EnCours = false

    fun cielQo100(): CielQo100? {
        val obs = _etat.value.observateur ?: return null
        val loc = _etat.value.locator
        cielQo100?.takeIf { it.locator == loc }?.let { return it }
        if (!cielQo100EnCours) {
            cielQo100EnCours = true
            portee.launch(Dispatchers.Default) {
                try {
                    val p = Qo100.pointage(obs.latDeg, obs.lonDeg)
                    val now = horloge()
                    val az = if (p.visible) runCatching { SoleilQo100.prochainPassageEnAzimut(obs.latDeg, obs.lonDeg, now) }.getOrNull() else null
                    val tr = if (p.visible) runCatching { SoleilQo100.prochainsTransits(obs.latDeg, obs.lonDeg, now, maximum = 4) }.getOrDefault(emptyList()) else emptyList()
                    cielQo100 = CielQo100(loc, p, az, tr)
                } finally { cielQo100EnCours = false }
            }
        }
        return null
    }

    // ---------------------------------------------------------------- rotor

    val stationRotor = StationRotor(settings, ports, portee, object : MondeRotor {
        override fun satellite() = _etat.value.position
        override fun nomSatellite() = _etat.value.suivi?.name.orEmpty()
        override fun arcDuPassage() = _etat.value.arc
        override fun aosDuPassage() = _etat.value.passage?.aosEpochMs ?: 0L
        override fun enEmission() = false
        override fun imageEnCours(maintenant: Long): LongRange? = null
        override fun imagesRecues(nomSatellite: String, depuisMs: Long): List<LongRange> = emptyList()
        override fun adaptateursDesPostes() = listOf(clePoste).filter { it.isNotBlank() }
        override fun signale(ou: String, e: Throwable) { System.err.println("rotor : $ou : ${e.message}") }
    }, horloge)

    // ------------------------------------------------------------ the start

    /** Reads what is on disk, then keeps the station going: position every second, passes every ten minutes. */
    fun demarre() {
        // On a PC the mast's port is the one chosen, never searched among the others.
        stationRotor.setRotorAutoPort(false)
        runCatching { reprendVeille() }
        stationCat.regleMaintien(settings.catHoldMs.toLong())
        change { copy(agenda = AgendaStore.purge(stockageAgenda, nowMs = horloge()),
            agendaSuivi = stockage.getBoolean(CLE_AGENDA_SUIVI, true), entreRien = stockage.getBoolean(CLE_ENTRE_RIEN, false)) }
        catalogue.choix = choixSources()
        change { copy(favoris = lisFavoris(), satellites = this@StationPc.catalogue.satellites(), locator = settings.manualLocator,
            indicatif = settings.callsign, observateur = observateur(), catModele = modeleDe(settings.rigModel)) }
        stockage.getInt(CLE_SATELLITE, 0).takeIf { it > 0 }?.let { n -> _etat.value.satellites.firstOrNull { it.catalogNumber == n }?.let { suis(it) } }
        portee.launch(Dispatchers.IO) {
            val age = catalogue.age(horloge())
            if (age == null || age > 12 * 3_600_000L || catalogue.choixChange()) {
                change { copy(catalogue = "téléchargement des éléments…") }
                val dit = catalogue.rafraichis()
                change { copy(catalogue = dit, satellites = this@StationPc.catalogue.satellites()) }
            } else change { copy(catalogue = "éléments du disque (${age / 3_600_000L} h)") }
            recalcule()
        }
        portee.launch {
            while (true) {
                runCatching { tic() }
                delay(1000)
            }
        }
        portee.launch {
            while (true) {
                delay(10 * 60_000L)
                runCatching { recalcule() }
            }
        }
        // hams.at's announced skeds, when chosen: every 5 minutes.
        portee.launch(Dispatchers.IO) {
            while (true) {
                runCatching { rafraichisSkeds() }
                delay(5 * 60_000L)
            }
        }
        // AMSAT's status page: kept on disk, asked again once an hour.
        portee.launch(Dispatchers.IO) {
            change { copy(amsat = amsatRepo.loadCache()) }
            while (catalogue.enLigne) {
                runCatching { amsatRepo.get() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { r -> change { copy(amsat = r) } }
                delay(3_600_000L)
            }
        }
    }

    private val amsatRepo = fr.f4ioz.satcombo.data.AmsatStatusRepository(this.catalogue.dossierCache?.let { java.io.File(it, "amsat_status.json") })

    /** The status page asked again now (a report just sent). */
    fun rafraichisAmsat() {
        if (!catalogue.enLigne) return
        portee.launch(Dispatchers.IO) { runCatching { amsatRepo.get(force = true) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { r -> change { copy(amsat = r) } } }
    }

    /** amsat.org's report for a satellite, by its AMSAT name (letters and digits compared). */
    fun statutAmsat(nom: String): fr.f4ioz.satcombo.data.AmsatReport? {
        val r = _etat.value.amsat
        if (r.isEmpty()) return null
        fun n(s: String) = s.uppercase().replace(Regex("[^A-Z0-9]"), "")
        r[nom.uppercase().trim()]?.let { return it }
        val k = n(nom)
        return r.values.firstOrNull { n(it.name) == k } ?: if (k.contains("ISS")) r.values.firstOrNull { n(it.name).contains("ISS") } else null
    }

    // ------------------------------------------------------------ favourites

    private fun lisFavoris(): Set<Int> = stockage.getStringSet(CLE_FAVORIS, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()

    fun favori(catnum: Int, on: Boolean) {
        val f = if (on) _etat.value.favoris + catnum else _etat.value.favoris - catnum
        stockage.edit().putStringSet(CLE_FAVORIS, f.map { it.toString() }.toSet()).apply()
        change { copy(favoris = f) }
    }

    /** The phone's favourites (its backup), added to the PC's. */
    fun ajouteFavoris(l: Set<Int>) {
        if (l.isEmpty()) return
        val f = _etat.value.favoris + l
        stockage.edit().putStringSet(CLE_FAVORIS, f.map { it.toString() }.toSet()).apply()
        change { copy(favoris = f) }
    }

    @Volatile private var derniereRecherche = 0L

    /** A pass's track with its times, every 5 s from AOS to LOS (above the horizon only). */
    private fun traceTemps(sat: fr.f4ioz.satcombo.data.TleEntry, obs: fr.f4ioz.satcombo.data.Observer,
                           aos: Long, los: Long): List<Triple<Long, Double, Double>> {
        val n = ((los - aos) / 5_000L).toInt().coerceIn(2, 400)
        return (0..n).mapNotNull { i ->
            val t = aos + (los - aos) * i / n
            predicteur.positionAt(sat, obs, t).let { p -> if (p.elevationDeg >= 0) Triple(t, p.azimuthDeg, p.elevationDeg) else null }
        }
    }

    /** The satellite followed, now: where it is, its pass. */
    private suspend fun tic() {
        val maintenant = horloge()
        suitAgenda(maintenant)
        suitVeille(maintenant)
        relacheProgramme(maintenant)
        val e = _etat.value
        val sat = e.suivi
        val obs = e.observateur
        val pos = if (sat != null && obs != null) withContext(Dispatchers.Default) {
            runCatching { predicteur.positionAt(sat, obs, maintenant) }.getOrNull()
        } else null
        // The pass followed: the one under way, else the next; its arc for the mast and the sky.
        var passage = e.passage
        // Searched again when over, and at most once a minute when there is none (a satellite
        // that never rises, or never sets — QO-100): 48 hours of orbit each second would be a waste.
        val aChercher = passage?.let { it.losEpochMs < maintenant } ?: (maintenant - derniereRecherche >= 60_000L)
        if (sat != null && obs != null && aChercher) {
            derniereRecherche = maintenant
            passage = withContext(Dispatchers.Default) {
                runCatching { predicteur.upcomingPasses(sat, obs, maintenant - 30 * 60_000L, 48, 0.0) }.getOrNull()
                    ?.firstOrNull { it.losEpochMs >= maintenant }
            }
        }
        val nouveau = passage != null && passage != e.passage && sat != null && obs != null
        val arc = if (nouveau)
            runCatching { predicteur.passTrack(sat!!, obs!!, passage!!.aosEpochMs, passage.losEpochMs) }.getOrDefault(emptyList())
        else e.arc
        // The same pass with its times, every 5 s: the mast's whole-pass plan is made on it
        // (side of the stop, flip, unwind and when). Without it the PC only unwound as it came.
        if (nouveau) stationRotor.traceTemps = withContext(Dispatchers.Default) {
            runCatching { traceTemps(sat!!, obs!!, passage!!.aosEpochMs, passage.losEpochMs) }.getOrDefault(emptyList())
        } else if (passage == null && stationRotor.traceTemps.isNotEmpty()) stationRotor.traceTemps = emptyList()
        // Its next passes, again when they move on (one gone) or the satellite changed.
        val suivants = e.passagesSuivi
        val aRefaire = sat != null && obs != null && (suivants.isEmpty() || suivants.first().losEpochMs < maintenant ||
            suivants.first().catalogNumber != sat.catalogNumber) &&
            // Another satellite chosen: worked out at once (the 72 h list of the page waits for it), not after the minute between two tries.
            (maintenant - derniereSuite >= 60_000L || suiteCatnum != sat.catalogNumber)
        val nouveaux = if (aRefaire) {
            derniereSuite = maintenant
            suiteCatnum = sat!!.catalogNumber
            val masque = settings.masqueHorizon
            val tous = withContext(Dispatchers.Default) {
                runCatching { predicteur.upcomingPasses(sat!!, obs!!, maintenant - 30 * 60_000L, 72, settings.minElevDeg.toDouble(), masque) }
                    .getOrDefault(emptyList()).filter { it.losEpochMs >= maintenant }
            }
            // The whole 72 h kept as worked out (the state keeps 8 for /api/etat, polled every second); read on demand by /api/suivi/passages.
            suivi3j = tous
            tous.take(8)
        } else suivants
        val fini = e.passage?.takeIf { it.losEpochMs < maintenant && it != passage && it.catalogNumber == sat?.catalogNumber }
        change { copy(maintenant = maintenant, position = pos, passage = passage, arc = arc, passagesSuivi = nouveaux,
            dernierPassage = fini ?: dernierPassage) }
        runCatching { noteDoppler(maintenant) }
    }
    @Volatile private var derniereSuite = 0L
    /** The satellite the last 72 h were worked out for (0: none yet). */
    @Volatile private var suiteCatnum = 0
    @Volatile private var suivi3j: List<SatPass> = emptyList()

    /** The followed satellite's passes of the next 72 h (already worked out for the state: no new calculation), grouped by day. */
    fun passagesSuivi3j(decalageMin: Int): Pair<Long, List<fr.f4ioz.satcombo.domain.PassagesSuiviJours.Jour>> {
        val e = _etat.value
        val n = e.maintenant.takeIf { it > 0L } ?: System.currentTimeMillis()
        val l = suivi3j.filter { it.catalogNumber == e.suivi?.catalogNumber }
        return n to fr.f4ioz.satcombo.domain.PassagesSuiviJours.groupe(l, n, decalageMin * 60_000L)
    }

    // --------------------------------------------------------------- agenda

    /** An appointment's satellite among the known ones (names compared on letters and digits). */
    private fun satDe(nom: String): TleEntry? {
        val k = nomNormalise(nom)
        if (k.isEmpty()) return null
        val l = _etat.value.satellites
        val index = indexNoms(l)
        return index[k] ?: if (k.contains("ISS")) (index["ISS"] ?: l.firstOrNull { it.catalogNumber == 25544 }) else null
    }

    private fun nomNormalise(s: String) = s.uppercase().replace(NON_ALNUM, "")

    /**
     * The satellites by normalised name (the first of the list for a name), made once for each list: with SatNOGS' ~1700 satellites
     * ticked, comparing every name with a new Regex for each pass of each appointment took twenty seconds to fill the passes list.
     */
    @Volatile private var indexNomsCache: Pair<List<TleEntry>, Map<String, TleEntry>>? = null
    private fun indexNoms(l: List<TleEntry>): Map<String, TleEntry> {
        indexNomsCache?.let { (liste, m) -> if (liste === l) return m }
        val m = HashMap<String, TleEntry>(l.size * 2)
        for (e in l) m.putIfAbsent(nomNormalise(e.name), e)
        indexNomsCache = l to m
        return m
    }

    /** The appointments already followed by themselves: each once, the operator free to change after. */
    private val dejaSuivis = HashSet<Long>()

    /**
     * With automatic following on: from 5 minutes before an appointment
     * (the mast's time to go and wait), follow its satellite — once per
     * appointment, so a hand that picks another satellite is not overruled.
     */
    private fun suitAgenda(maintenant: Long) {
        val e = _etat.value
        if (!e.agendaSuivi) return
        val rdv = e.agenda.firstOrNull { it.enabled && it.satName.isNotBlank() && it.id !in dejaSuivis && it.activeAt(maintenant) } ?: return
        val sat = satDe(rdv.satName)
        if (sat != null && e.suivi?.catalogNumber != sat.catalogNumber && retientSuivi() != null) return
        dejaSuivis += rdv.id
        if (sat == null) return
        if (e.suivi?.catalogNumber != sat.catalogNumber) suis(sat)
        // Its end: the window's, else the satellite's pass under way at that instant (its LOS), else 5 min after.
        val fin = if (rdv.isWindow) rdv.endMs + 5 * 60_000L
            else e.passages.firstOrNull { it.catalogNumber == sat.catalogNumber && rdv.timeMs in it.aosEpochMs - 5 * 60_000L..it.losEpochMs }?.losEpochMs?.plus(60_000L)
                ?: (rdv.timeMs + 5 * 60_000L)
        prise = Prise(sat.catalogNumber, maxOf(fin, maintenant + 60_000L))
    }

    /** The satellite a programmed pass (appointment, automatic mode) took, and until when. */
    private data class Prise(val catnum: Int, val finMs: Long)
    @Volatile private var prise: Prise? = null

    /**
     * « Entre deux passages programmés : ne rien suivre »: the appointment's or
     * the automatic mode's pass over, its satellite still followed — nothing
     * followed any more. A hand that picked another satellite meanwhile wins.
     */
    private fun relacheProgramme(maintenant: Long) {
        val p = prise ?: return
        if (maintenant < p.finMs) return
        prise = null
        val e = _etat.value
        if (e.entreRien && e.suivi?.catalogNumber == p.catnum) neSuisRien()
    }

    /** « Entre deux passages programmés : ne rien suivre », kept. */
    fun entreRien(on: Boolean) {
        stockage.edit().putBoolean(CLE_ENTRE_RIEN, on).apply()
        change { copy(entreRien = on) }
    }

    /**
     * After a campaign's pass (the SSTV auto-pilot): the satellite followed
     * before ([catnum], its transmitter [emetteur]) back, or nothing followed
     * when nothing was before or « entre deux passages : ne rien suivre » is on.
     * What was done, for the auto-pilot's log; null when nothing changed.
     */
    fun reprendApresProgramme(catnum: Int?, emetteur: String): String? {
        val e = _etat.value
        if (catnum == null || e.entreRien) {
            if (e.suivi == null) return null
            neSuisRien()
            return "plus aucun satellite suivi"
        }
        val choix = { l: List<Transmitter> -> l to l.indexOfFirst { it.description == emetteur }.coerceAtLeast(0) }
        val avant = e.satellites.firstOrNull { it.catalogNumber == catnum }
        if (avant != null && catnum != e.suivi?.catalogNumber) { suis(avant, emetteurVoulu = choix); return avant.name + " suivi de nouveau" }
        // The same satellite (or one gone from the elements): its own transmitter back in place of the campaign's frequency.
        e.suivi?.let { sat -> suis(sat, emetteurVoulu = choix) }
        return null
    }

    /** A pass into the agenda (its window, AOS to LOS), or out of it when already there. */
    fun basculeAgenda(p: SatPass): Boolean {
        val mis = fr.f4ioz.satcombo.demo.ApiCalculs.basculePassage(stockageAgenda, _etat.value.agenda, p, horloge())
        change { copy(agenda = AgendaStore.load(stockageAgenda)) }
        return mis
    }

    fun retireAgenda(id: Long) { change { copy(agenda = AgendaStore.remove(stockageAgenda, id)) } }

    /**
     * An appointment typed in the page, new ([id] 0) or changed (its id kept, its reminder's state too):
     * a title, a start, an end (0 or not after the start: an instant), the satellite, the kind, a note.
     */
    fun gardeAgenda(id: Long, titre: String, deMs: Long, aMs: Long, sat: String, type: String, note: String, avanceMin: Int, freqHz: Long): Result<AgendaStore.AgendaEvent> {
        if (deMs <= 0L) return Result.failure(IllegalArgumentException("donner le début"))
        if (aMs > deMs && aMs - deMs > 62 * 86_400_000L) return Result.failure(IllegalArgumentException("deux mois au plus"))
        if (aMs in 1 until deMs) return Result.failure(IllegalArgumentException("la fin doit venir après le début"))
        val ancien = if (id > 0L) _etat.value.agenda.firstOrNull { it.id == id } ?: return Result.failure(IllegalArgumentException("rendez-vous introuvable")) else null
        val k = type.trim().uppercase().takeIf { it in AgendaStore.KINDS } ?: ""
        val e = AgendaStore.AgendaEvent(id = ancien?.id ?: maxOf(horloge(), (_etat.value.agenda.maxOfOrNull { it.id } ?: 0L) + 1),
            title = titre.trim().take(80).ifBlank { if (sat.isNotBlank()) "Rendez-vous " + sat.trim() else "Rendez-vous" }, timeMs = deMs,
            satName = sat.trim().take(40), leadMin = avanceMin.coerceIn(0, 24 * 60), note = note.trim().take(300), enabled = ancien?.enabled ?: true,
            endMs = if (aMs > deMs) aMs else 0L, kind = k, freqHz = freqHz.coerceIn(0L, 30_000_000_000L))
        change { copy(agenda = AgendaStore.put(stockageAgenda, e)) }
        return Result.success(e)
    }

    fun activeAgenda(id: Long) {
        val e = _etat.value.agenda.firstOrNull { it.id == id } ?: return
        change { copy(agenda = AgendaStore.put(stockageAgenda, e.copy(enabled = !e.enabled))) }
    }

    fun agendaSuivi(on: Boolean) {
        stockage.edit().putBoolean(CLE_AGENDA_SUIVI, on).apply()
        change { copy(agendaSuivi = on) }
    }

    // ------------------------------------------------------- automatic mode

    /** The automatic mode on: the chosen satellites' passes followed in turn (see [fr.f4ioz.satcombo.domain.VeilleAuto]). */
    val veille: Boolean get() = settings.veilleActive
    /** Each pass recorded too (the sound card running). */
    val veilleSon: Boolean get() = settings.veilleSon

    /** The first version's choices (13/10, "pc_veille…"), taken into the settings shared with the phone. */
    private fun reprendVeille() {
        val ancien = stockage.getStringSet("pc_veille_sats", null) ?: return
        if (settings.veilleSats.isEmpty()) settings.veilleSats = ancien.mapNotNull { it.toIntOrNull() }.toSet()
        if (stockage.getBoolean("pc_veille", false)) settings.veilleActive = true
        stockage.getInt("pc_veille_el", -1).takeIf { it >= 0 }?.let { settings.veilleElMin = it }
        if (!stockage.getBoolean("pc_veille_son", true)) settings.veilleSon = false
        stockage.getStringSet("pc_veille_ecartes", null)?.let { settings.veilleEcartes = it }
        stockage.edit().remove("pc_veille").remove("pc_veille_sats").remove("pc_veille_el").remove("pc_veille_son").remove("pc_veille_ecartes").apply()
    }

    /** The passes over the next 3 days, as the automatic mode takes them; [montres]: the favourites' too, to choose from. */
    fun planVeille(maintenant: Long = horloge(), montres: Boolean = false): List<fr.f4ioz.satcombo.domain.VeilleAuto.Ligne> {
        val choisis = settings.veilleChoisis
        return fr.f4ioz.satcombo.domain.VeilleAuto.plan(passagesVeille(choisis), settings.veilleSats, settings.veilleElMin.toDouble(), settings.veilleEcartes,
            maintenant, choisis, runCatching { reservesVeille() }.getOrDefault(emptyList()), if (montres) _etat.value.favoris else emptySet())
    }

    /** Times the automatic mode leaves alone: the SSTV campaigns' passes (set by Main). */
    @Volatile var reservesVeille: () -> List<fr.f4ioz.satcombo.domain.VeilleAuto.Reserve> = { emptyList() }
    /** Why the satellite followed must not change now — a transmission, a contact, a picture coming in (set by Main); null: free. */
    @Volatile var retientSuivi: () -> String? = { null }
    /** Why the automatic mode's pass waits now; null when it does not. */
    @Volatile var attenteVeille: String? = null; private set
    /** When a satellite was last chosen by hand. */
    @Volatile private var choisiALaMainMs = 0L

    /** The 3 days' passes of the satellites the plan is about, worked out in the background ([prepareVeille]). */
    @Volatile private var veille3j: List<SatPass> = emptyList()
    @Volatile private var veille3jCle: Any? = null
    @Volatile private var veille3jMs = 0L
    private val veille3jEnCours = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun satsVeille(): Set<Int> = settings.veilleSats + _etat.value.favoris + settings.veilleChoisis.mapNotNull { it.substringBefore(':').toIntOrNull() }

    /** The day's list, then what only the 3 days' has: later passes, and those chosen by hand it leaves out (lower than the least elevation). */
    private fun passagesVeille(choisis: Set<String>): List<SatPass> {
        val sats = satsVeille()
        val jour = _etat.value.passages.filter { it.catalogNumber in sats }
        val el = settings.minElevDeg.toDouble()
        val connus = jour.groupBy { it.catalogNumber }
        return jour + veille3j.filter { p ->
            p.catalogNumber in sats && connus[p.catalogNumber].orEmpty().none { kotlin.math.abs(it.aosEpochMs - p.aosEpochMs) <= fr.f4ioz.satcombo.domain.VeilleAuto.TOLERANCE_MS } &&
                (p.maxElevationDeg >= el || fr.f4ioz.satcombo.domain.VeilleAuto.ecarte(p, choisis))
        }
    }

    /** The 3 days worked out again every 10 minutes, or when the satellites, the place or the elements changed. */
    private fun prepareVeille(maintenant: Long) {
        val e = _etat.value
        val sats = satsVeille()
        val cle = Triple(sats, e.observateur, System.identityHashCode(e.satellites))
        if (e.observateur == null || (cle == veille3jCle && maintenant - veille3jMs < 10 * 60_000L)) return
        if (!veille3jEnCours.compareAndSet(false, true)) return
        portee.launch(Dispatchers.Default) {
            try {
                val l = sats.flatMap { passagesDe(it, maintenant - 30 * 60_000L, maintenant + 72 * 3_600_000L) }.sortedBy { it.aosEpochMs }
                veille3j = l; veille3jCle = cle; veille3jMs = maintenant
            } finally { veille3jEnCours.set(false) }
        }
    }

    /** The pass the automatic mode records now, when it is the satellite followed's; null otherwise. */
    fun passageVeilleAEnregistrer(maintenant: Long = horloge()): SatPass? {
        if (!veille || !veilleSon) return null
        val p = fr.f4ioz.satcombo.domain.VeilleAuto.aEnregistrer(planVeille(maintenant), maintenant) ?: return null
        return p.takeIf { _etat.value.suivi?.catalogNumber == it.catalogNumber }
    }

    /** The passes already followed by the automatic mode: each once, the operator free to change after. */
    private val veilleSuivis = HashSet<String>()

    private fun suitVeille(maintenant: Long) {
        prepareVeille(maintenant)
        attenteVeille = null
        if (!veille) return
        val plan = planVeille(maintenant)
        val p = fr.f4ioz.satcombo.domain.VeilleAuto.aSuivre(plan, maintenant) ?: return
        val k = fr.f4ioz.satcombo.domain.VeilleAuto.cle(p)
        // The same pass, its AOS moved a little by new elements: not followed again.
        if (fr.f4ioz.satcombo.domain.VeilleAuto.ecarte(p, veilleSuivis)) return
        if (_etat.value.suivi?.catalogNumber != p.catalogNumber) {
            // Never in the middle of a transmission, a contact, a picture or a campaign: tried again a second later.
            (retientSuivi() ?: mainTient(maintenant).takeIf { plan.none { it.choisi && it.passage === p } })?.let { attenteVeille = it; return }
            suis(p.catalogNumber); choisiALaMainMs = 0L
        }
        veilleSuivis += k
        prise = Prise(p.catalogNumber, p.losEpochMs + fr.f4ioz.satcombo.domain.VeilleAuto.APRES_MS)
    }

    /** A satellite chosen by hand for the pass now under way: kept to its LOS (a pass chosen by hand still takes over). */
    private fun mainTient(maintenant: Long): String? {
        val e = _etat.value
        val p = e.passage ?: return null
        val s = e.suivi ?: return null
        if (p.catalogNumber != s.catalogNumber || maintenant !in p.aosEpochMs..p.losEpochMs || choisiALaMainMs < p.aosEpochMs - 15 * 60_000L) return null
        return s.name + " choisi à la main, jusqu'à son LOS"
    }

    // ---------------------------------------------------------------- skeds

    private val skedRepo = fr.f4ioz.satcombo.data.SkedRepository()

    /** hams.at's announced skeds asked again (its key when given), or forgotten when the option is off. */
    suspend fun rafraichisSkeds(force: Boolean = false) {
        if (!settings.skedsEnabled || !catalogue.enLigne) { change { copy(skeds = emptyList()) }; return }
        val l = skedRepo.upcoming(settings.skedsToken, force)
        change { copy(skeds = l) }
    }

    fun regleSkeds(on: Boolean?, cle: String?) {
        on?.let { settings.skedsEnabled = it }
        cle?.let { settings.skedsToken = it }
        portee.launch(Dispatchers.IO) { runCatching { rafraichisSkeds(force = true) } }
    }

    /** The skeds announced for a pass. */
    fun skedsDu(p: SatPass): List<fr.f4ioz.satcombo.data.SkedAlert> =
        fr.f4ioz.satcombo.domain.SkedsPassage.duPassage(_etat.value.skeds, p.catalogNumber, p.aosEpochMs, p.losEpochMs)

    /** The agenda read again (the phone's taken from its backup). */
    fun rechargeAgenda() { change { copy(agenda = AgendaStore.load(stockageAgenda)) } }

    /** Is this pass in the agenda? */
    fun auAgenda(p: SatPass): Boolean = _etat.value.agenda.any { it.enabled && satDe(it.satName)?.catalogNumber == p.catalogNumber && it.covers(p.aosEpochMs, p.losEpochMs, 0L) }

    // ------------------------------------------------------------ timeline

    /**
     * The elevation of the favourites (and of the satellite followed, and of
     * the agenda's) over [heures] hours from now, one value a minute — the
     * engine's [fr.f4ioz.satcombo.demo.ApiCalculs], shared with the phone.
     */
    suspend fun frise(heures: Int = 12, aussi: Set<Int> = emptySet()): Pair<Long, List<fr.f4ioz.satcombo.demo.ApiCalculs.LigneFrise>> = withContext(Dispatchers.Default) {
        val e = _etat.value
        val obs = e.observateur ?: return@withContext horloge() to emptyList()
        val debut = horloge() / 60_000L * 60_000L
        // [aussi]: the SSTV campaigns' satellites, their passes marked on the timeline.
        val sats = fr.f4ioz.satcombo.demo.ApiCalculs.satellitesFrise(e.satellites, e.favoris + aussi, e.suivi, e.agenda, debut)
        debut to fr.f4ioz.satcombo.demo.ApiCalculs.frise(predicteur, obs, sats, debut, heures)
    }

    /**
     * The followed satellite's ground track over about one orbit, from an
     * eighth of it ago (as the phone's map): (lat, lon) points; empty for a
     * satellite too high for it to mean anything.
     */
    fun traceAuSol(): List<Pair<Double, Double>> {
        val sat = _etat.value.suivi ?: return emptyList()
        return runCatching { predicteur.groundTrack(sat, horloge(), 160) }.getOrDefault(emptyList())
    }

    // ---------------------------------------------------------------- skeds

    /** The windows of the next 48 hours both stations see [catnum] (the engine's, shared with the phone); null: not a square. */
    suspend fun sked(catnum: Int, locator: String, minElAutre: Double): List<fr.f4ioz.satcombo.demo.ApiCalculs.FenetreSked>? = withContext(Dispatchers.Default) {
        val e = _etat.value
        val sat = e.satellites.firstOrNull { it.catalogNumber == catnum } ?: return@withContext emptyList()
        val a = e.observateur ?: return@withContext emptyList()
        fr.f4ioz.satcombo.demo.ApiCalculs.sked(predicteur, sat, a, locator, settings.minElevDeg.toDouble(), minElAutre, horloge())
    }

    /** The sked replayed (the engine's [fr.f4ioz.satcombo.domain.TraceSked]). */
    suspend fun traceSked(catnum: Int, locator: String, deMs: Long, aMs: Long): fr.f4ioz.satcombo.domain.TraceSked? = withContext(Dispatchers.Default) {
        val e = _etat.value
        val sat = e.satellites.firstOrNull { it.catalogNumber == catnum } ?: return@withContext null
        val a = e.observateur ?: return@withContext null
        fr.f4ioz.satcombo.demo.ApiCalculs.traceSked(predicteur, sat, a, locator, deMs, aMs)
    }

    /** A sked into the agenda (its window), as an appointment of kind SKED. */
    fun skedAgenda(catnum: Int, locator: String, deMs: Long, aMs: Long, indicatif: String = "", note: String = "") {
        val sat = _etat.value.satellites.firstOrNull { it.catalogNumber == catnum } ?: return
        fr.f4ioz.satcombo.demo.ApiCalculs.skedAgenda(stockageAgenda, sat, locator, deMs, aMs, horloge(), indicatif, note)
        change { copy(agenda = AgendaStore.load(stockageAgenda)) }
    }

    /** The windows of the next 48 hours both stations see any of [catnums] (the engine's [fr.f4ioz.satcombo.domain.PlanningSked]); null: not a square. */
    suspend fun skeds(catnums: List<Int>, locator: String, minElAutre: Double, deMs: Long = 0L, aMs: Long = 0L, annule: () -> Boolean = { false }): List<fr.f4ioz.satcombo.demo.ApiCalculs.FenetreSked>? = withContext(Dispatchers.Default) {
        val e = _etat.value
        val sats = catnums.distinct().mapNotNull { n -> e.satellites.firstOrNull { it.catalogNumber == n } }
        val a = e.observateur ?: return@withContext emptyList()
        fr.f4ioz.satcombo.demo.ApiCalculs.skeds(predicteur, sats, a, locator, settings.minElevDeg.toDouble(), minElAutre, horloge(), deMs, aMs, annule)
    }

    private fun emetteursSked(): Map<Int, List<fr.f4ioz.satcombo.data.Transmitter>> = runCatching { catalogue.emetteursConnus(horloge()) }.getOrDefault(emptyMap())

    /** One window told in full (both passes, azimuths, Doppler, frequencies, distance): the Sked tab's panel. */
    suspend fun detailSked(catnum: Int, locator: String, indicatif: String, deMs: Long, aMs: Long): fr.f4ioz.satcombo.domain.PlanningSked.Detail? = withContext(Dispatchers.Default) {
        val e = _etat.value
        val sat = e.satellites.firstOrNull { it.catalogNumber == catnum } ?: return@withContext null
        val a = e.observateur ?: return@withContext null
        val lui = fr.f4ioz.satcombo.domain.PlanningSked.correspondant(locator, indicatif) ?: return@withContext null
        val f = fr.f4ioz.satcombo.domain.PlanningSked.retrouve(predicteur, sat, a, lui.obs, fr.f4ioz.satcombo.domain.PlanningSked.Choix(catnum, deMs, aMs)) ?: return@withContext null
        fr.f4ioz.satcombo.domain.PlanningSked.detail(predicteur, f, a, lui, emetteursSked()[catnum].orEmpty())
    }

    /** What the Sked tab's exports are made of: the windows chosen, computed again, with the other station. */
    class ExportSked(val obs: fr.f4ioz.satcombo.data.Observer, val lui: fr.f4ioz.satcombo.domain.PlanningSked.Correspondant,
                     val fenetres: List<fr.f4ioz.satcombo.domain.PlanningSked.Fenetre>, val emetteurs: Map<Int, List<fr.f4ioz.satcombo.data.Transmitter>>,
                     val indicatif: String, val locator: String, val distanceKm: Double)

    /** The windows [choix] stands for, with [locator]'s station; null when my place or its square is unknown. */
    suspend fun exportSked(choix: List<fr.f4ioz.satcombo.domain.PlanningSked.Choix>, locator: String, indicatif: String): ExportSked? = withContext(Dispatchers.Default) {
        val e = _etat.value
        val a = e.observateur ?: return@withContext null
        val lui = fr.f4ioz.satcombo.domain.PlanningSked.correspondant(locator, indicatif) ?: return@withContext null
        val l = fr.f4ioz.satcombo.domain.PlanningSked.retrouve(predicteur, e.satellites, a, lui.obs, choix)
        ExportSked(a, lui, l, emetteursSked(), e.indicatif, e.locator, fr.f4ioz.satcombo.sonde.Geo.distanceKm(a.latDeg, a.lonDeg, lui.obs.latDeg, lui.obs.lonDeg))
    }

    /** The planning sheet ([fr.f4ioz.satcombo.domain.FichePlanning]) of [x]'s skeds. */
    fun ficheSkeds(x: ExportSked, zone: java.time.ZoneId, note: String, minElAutre: Double, periode: Pair<Long, Long>? = null): fr.f4ioz.satcombo.domain.FichePlanning.Donnees =
        fr.f4ioz.satcombo.domain.PlanningSked.fiche(predicteur, x.obs, x.lui, x.fenetres, x.emetteurs, zone, horloge(), x.indicatif, x.locator, minElAutre, note, periode)

    /** Several skeds into the agenda (with their reminder); the number put in, those already there left. */
    fun skedsAgenda(x: ExportSked, note: String, avanceMin: Int): Int {
        val n = fr.f4ioz.satcombo.demo.ApiCalculs.skedsAgenda(stockageAgenda, _etat.value.agenda, x.fenetres.map { Triple(it.sat, it.deMs, it.aMs) },
            x.lui.locator, x.lui.indicatif, note, avanceMin, horloge())
        change { copy(agenda = AgendaStore.load(stockageAgenda)) }
        return n
    }

    // ------------------------------------------------------- demo planning

    /** The satellites to offer for the demo planning: name, catalogue number, favourite or not. */
    fun satellitesPlanning(): List<Triple<String, Int, Boolean>> = _etat.value.let { e -> e.satellites.map { Triple(it.name, it.catalogNumber, it.catalogNumber in e.favoris) } }

    /** The named places kept for the planning (a trip, a holiday): in the PC's settings file, shown by the page. */
    fun lieuxPlanning(): fr.f4ioz.satcombo.domain.LieuxPlanning.Carnet = fr.f4ioz.satcombo.domain.LieuxPlanning.Carnet.charge(stockage)
    fun enregistreLieuxPlanning(c: fr.f4ioz.satcombo.domain.LieuxPlanning.Carnet) = fr.f4ioz.satcombo.domain.LieuxPlanning.enregistre(stockage, c)

    /** The time zone chosen for the planning's local hours ("" = automatic, the browser's or the PC's). */
    fun fuseauPlanning(): String = fr.f4ioz.satcombo.domain.FuseauPlanning.charge(stockage)
    fun enregistreFuseauPlanning(id: String) = fr.f4ioz.satcombo.domain.FuseauPlanning.enregistre(stockage, id)

    /** The usual station as a place: the settings' (null when unknown). It is only read, never changed here. */
    fun lieuHabituel(): fr.f4ioz.satcombo.domain.LieuPlanning? = _etat.value.let { e ->
        e.observateur?.let { o -> fr.f4ioz.satcombo.domain.LieuPlanning("", e.locator.ifBlank { fr.f4ioz.satcombo.location.Maidenhead.fromLatLon(o.latDeg, o.lonDeg) }, o.latDeg, o.lonDeg, o.altMeters) }
    }

    /** Every pass of [catnums] between [deMs] and [aMs] above [minEl]°, the engine's [fr.f4ioz.satcombo.domain.PlanningDemo]; transmitters from what is already on disk. [lieu]: another place than the usual station. */
    suspend fun planning(catnums: Set<Int>, deMs: Long, aMs: Long, minEl: Double, lieu: fr.f4ioz.satcombo.domain.LieuPlanning? = null): List<fr.f4ioz.satcombo.domain.PlanningDemo.Creneau> = withContext(Dispatchers.Default) {
        val e = _etat.value
        val obs = lieu?.observer ?: e.observateur ?: return@withContext emptyList()
        val connus = runCatching { catalogue.emetteursConnus(horloge()) }.getOrDefault(emptyMap())
        // The horizon mask is the usual station's: it does not apply to another place.
        val masque = if (lieu == null || e.observateur?.let { fr.f4ioz.satcombo.domain.LieuxPlanning.estHabituel(lieu, it, e.locator) } == true) settings.masqueHorizon else null
        fr.f4ioz.satcombo.domain.PlanningDemo.calcule(predicteur, obs, e.satellites.filter { it.catalogNumber in catnums }, deMs, aMs, minEl, connus, masque)
    }

    /**
     * The planning sheet's data over [deMs]..[aMs] (cut at the longest window): the passes, their ages of
     * elements, their sky traces and Doppler curves. Null when the station's place is unknown.
     * [lieu]: compute for another place (a trip); the settings' place is left as it is.
     */
    suspend fun fichePlanning(catnums: Set<Int>, deMs: Long, aMs: Long, minEl: Double, zone: java.time.ZoneId,
                              lieu: fr.f4ioz.satcombo.domain.LieuPlanning? = null): fr.f4ioz.satcombo.domain.FichePlanning.Donnees? =
        withContext(Dispatchers.Default) {
            val e = _etat.value
            val obs = lieu?.observer ?: e.observateur ?: return@withContext null
            val fin = fr.f4ioz.satcombo.domain.PlanningDemo.finEffective(deMs, aMs)
            val l = planning(catnums, deMs, fin, minEl, lieu)
            val tles = e.satellites.filter { it.catalogNumber in catnums }
            val habituel = e.observateur?.let { q -> lieu == null || fr.f4ioz.satcombo.domain.LieuxPlanning.estHabituel(lieu, q, e.locator) } ?: true
            fr.f4ioz.satcombo.domain.FichePlanning.construit(predicteur, obs, tles, l, deMs, fin, minEl, zone, horloge(), e.indicatif,
                lieu?.locator ?: e.locator, tronque = aMs > fin, lieuNom = lieu?.nom.orEmpty(), lieuAutre = !habituel)
        }

    // ---------------------------------------------------- each satellite's own

    /**
     * The followed satellite's calibration and TX shift, changed by hand or
     * by the TX knob, kept for it; [memorise] keeps them as its reference,
     * [retour] goes back to it.
     */
    fun reglageSat(calibHz: Long? = null, txHz: Long? = null, memorise: Boolean = false, retour: Boolean = false) {
        val sat = _etat.value.suivi ?: return
        val n = sat.catalogNumber
        if (retour) {
            val c = satConfig.load(n)
            c.refCalibShiftHz?.let { satConfig.saveShift(n, it) }
            c.refTxShiftHz?.let { satConfig.saveTxShift(n, it) }
        }
        calibHz?.let { satConfig.saveShift(n, it) }
        txHz?.let { satConfig.saveTxShift(n, it) }
        if (memorise) satConfig.load(n).let { satConfig.memoriseReference(n, it.calibShiftHz, it.txShiftHz) }
        val c = satConfig.load(n)
        change { copy(calibHz = c.calibShiftHz, txShiftHz = c.txShiftHz, refCalibHz = c.refCalibShiftHz, refTxHz = c.refTxShiftHz) }
    }

    /** The next passes of every satellite, over 24 h. */
    suspend fun recalcule() {
        val obs = _etat.value.observateur ?: return
        val sats = _etat.value.satellites
        change { copy(calculEnCours = true) }
        val debut = horloge()
        val masque = settings.masqueHorizon
        val l = withContext(Dispatchers.Default) {
            sats.flatMap { s ->
                if (!PassPredictor.elementsUtilisables(s)) emptyList()
                else runCatching { predicteur.upcomingPasses(s, obs, debut - 15 * 60_000L, 24, settings.minElevDeg.toDouble(), masque) }
                    .getOrDefault(emptyList()).filter { it.losEpochMs >= debut }
            }.sortedBy { it.aosEpochMs }
        }
        change { copy(passages = l, calculEnCours = false) }
    }

    // ------------------------------------------------------- the Doppler/CAT log

    /** Where the Doppler/CAT logs go, one CSV per pass (set at start; null: none kept). */
    @Volatile var dossierDoppler: java.io.File? = null
    private var suiviDoppler: fr.f4ioz.satcombo.domain.JournalDoppler? = null

    /**
     * Each second: with the log on and the rig connected, the followed pass
     * noted — what the loop wrote and read, observed only.
     */
    private fun noteDoppler(t: Long) {
        val d = dossierDoppler ?: return
        val e = _etat.value
        val sat = e.suivi
        val actif = settings.journalDoppler && e.catConnecte && sat != null
        if (!actif && suiviDoppler?.enCours == null) return
        val j = suiviDoppler ?: fr.f4ioz.satcombo.domain.JournalDoppler(d).also { suiviDoppler = it }
        val p = e.position
        val ech = if (actif && p != null) {
            val tx = emetteurChoisi()
            val dl = e.repos ?: tx?.downlinkLowHz?.let { lo -> (lo + (tx.downlinkHighHz ?: lo)) / 2 }
            fr.f4ioz.satcombo.domain.JournalDoppler.Echantillon(t, p.azimuthDeg, p.elevationDeg, p.rangeKm, p.rangeRateKmS,
                dl, fr.f4ioz.satcombo.domain.JournalDoppler.reposMontee(tx, dl),
                stationCat.ecritDescenteHz.takeIf { it > 0 }, stationCat.ecritMonteeHz.takeIf { it > 0 },
                stationCat.luDescenteHz.takeIf { it > 0 })
        } else null
        j.tic(actif, sat?.name.orEmpty(), sat?.catalogNumber ?: 0, ech)
        // Each downlink write of the second, on its own row (dropped when no pass is logged).
        j.ecritures(stationCat.ecrituresAJournaliser())
    }

    /** The log switched on or off (off: the pass under way closes at the next second). */
    fun journalDoppler(on: Boolean) { settings.journalDoppler = on }

    /** The logs kept, newest first. */
    fun journauxDoppler(): List<java.io.File> = dossierDoppler?.let { fr.f4ioz.satcombo.domain.JournalDoppler.liste(it) }.orEmpty()

    /** The horizon mask set on the page: the lists computed again with it. */
    fun poseMasque(m: fr.f4ioz.satcombo.domain.MasqueHorizon) {
        settings.masqueHorizon = m
        derniereSuite = 0L
        change { copy(passagesSuivi = emptyList()) }
        portee.launch { runCatching { recalcule() } }
    }

    // ------------------------------------------------------------- choices

    /**
     * [sat] followed; [emetteurVoulu] picks its transmitter among those known
     * (the list it may add to, and the one chosen) — the SSTV auto-pilot's
     * frequency of its own; null: the one chosen last for it.
     */
    fun suis(sat: TleEntry, reposVoulu: Long? = null, emetteurVoulu: ((List<Transmitter>) -> Pair<List<Transmitter>, Int>)? = null) {
        // Chosen anew (by hand, or a programmed pass that marks itself after): no programmed pass holds it any more.
        prise = null
        // Another satellite: the uplink held in CW for the one left is given back (its arming writes the transponder's modes).
        if (_etat.value.suivi?.catalogNumber != sat.catalogNumber) rendMonteesCw()
        stockage.edit().putInt(CLE_SATELLITE, sat.catalogNumber).apply()
        stationCat.nouveauSatellite()
        // The SSTV tuning's share belonged to the old satellite.
        afcSstvHz = 0L
        afcTlmHz = 0L
        stationCat.oublieArmement()
        derniereRecherche = 0L
        val c = satConfig.load(sat.catalogNumber)
        derniereSuite = 0L
        change { copy(suivi = sat, position = null, passage = null, arc = emptyList(), emetteurs = emptyList(), dernierPassage = null,
            emetteur = 0, repos = null, passagesSuivi = emptyList(),
            calibHz = c.calibShiftHz, txShiftHz = c.txShiftHz, refCalibHz = c.refCalibShiftHz, refTxHz = c.refTxShiftHz) }
        portee.launch(Dispatchers.IO) {
            // Every live transmitter whatever its mode (« SSDV », « GENESIS FSK »…), those imported (SatPC32, Gpredict), then the frequency typed for this satellite.
            val l = fr.f4ioz.satcombo.data.EmetteurPerso.ajoute(
                catalogue.emetteurs(sat.catalogNumber).filter { it.alive && (it.downlinkLowHz != null || it.uplinkLowHz != null) } +
                    runCatching { frequencesImportees(sat.catalogNumber) }.getOrDefault(emptyList()), c.perso)
            // The transmitter chosen last time for this satellite, as on the phone.
            val i = c.txDescription?.let { d -> l.indexOfFirst { it.description == d } }?.takeIf { it >= 0 } ?: 0
            val (liste, choisi) = emetteurVoulu?.let { f -> runCatching { f(l) }.getOrNull() } ?: (l to i)
            change { if (suivi?.catalogNumber == sat.catalogNumber) copy(emetteurs = liste, emetteur = choisi.coerceIn(0, (liste.size - 1).coerceAtLeast(0)), repos = reposVoulu) else this }
        }
    }

    /**
     * [catnum]'s transmitter [description] followed (from the SDR scale), with
     * [repos] its rest frequency in a transponder (null: its middle). False
     * when the satellite or the transmitter is not known.
     */
    fun suisEmetteur(catnum: Int, description: String, repos: Long? = null): Boolean {
        val e = _etat.value
        if (e.suivi?.catalogNumber == catnum && e.emetteurs.isNotEmpty()) {
            val i = e.emetteurs.indexOfFirst { it.description == description }.takeIf { it >= 0 } ?: return false
            if (i != e.emetteur) choisitEmetteur(i)
            change { copy(repos = repos) }
            return true
        }
        val sat = e.satellites.firstOrNull { it.catalogNumber == catnum } ?: return false
        satConfig.saveTransmitter(catnum, description)
        suis(sat, reposVoulu = repos)
        rotorAuSuivi()
        return true
    }

    /**
     * [catnum]'s « correction manuelle » (RX calibration, Hz, kept for it as
     * the satellite panel keeps it): moved by [dHz] or set to [hz]. Returns it.
     */
    fun correctionSat(catnum: Int, dHz: Long? = null, hz: Long? = null): Long {
        val avant = satConfig.load(catnum).calibShiftHz
        val v = (hz ?: (avant + (dHz ?: 0L))).coerceIn(-CORRECTION_MAX_HZ, CORRECTION_MAX_HZ)
        if (v != avant) satConfig.saveShift(catnum, v)
        if (_etat.value.suivi?.catalogNumber == catnum) change { copy(calibHz = v) }
        return v
    }

    /**
     * The SDR scale: every downlink already known falling in [deHz]..[aHz]
     * (Doppler and correction applied) for the satellites of the catalogue;
     * [suivi]: what the receiver follows (catnum, transmitter), if anything.
     */
    fun echelleSdr(deHz: Long, aHz: Long, suivi: Pair<Int, String>?): List<fr.f4ioz.satcombo.domain.EchelleSdr.Marque> {
        val e = _etat.value
        val obs = e.observateur ?: return emptyList()
        val t = horloge()
        val connus = runCatching { catalogue.emetteursConnus(t) }.getOrDefault(emptyMap())
        val marge = fr.f4ioz.satcombo.domain.EchelleSdr.margeDoppler(aHz) + CORRECTION_MAX_HZ
        val l = ArrayList<Pair<fr.f4ioz.satcombo.domain.EchelleSdr.Sat, List<Transmitter>>>()
        for (sat in e.satellites) {
            val tx = connus[sat.catalogNumber]?.filter { x -> x.alive && x.downlinkLowHz?.let { lo -> (x.downlinkHighHz ?: lo) >= deHz - marge && lo <= aHz + marge } == true }
            if (tx.isNullOrEmpty()) continue
            val p = runCatching { predicteur.positionAt(sat, obs, t) }.getOrNull() ?: continue
            val p1 = runCatching { predicteur.positionAt(sat, obs, t + 1_000) }.getOrNull()
            val pas = e.passages.firstOrNull { it.catalogNumber == sat.catalogNumber && it.losEpochMs > t }
            l += fr.f4ioz.satcombo.domain.EchelleSdr.Sat(sat.catalogNumber, sat.name, p.elevationDeg, p.azimuthDeg, p.rangeRateKmS,
                p1?.rangeRateKmS ?: p.rangeRateKmS, pas?.geoAosEpochMs, pas?.geoLosEpochMs,
                satConfig.load(sat.catalogNumber).calibShiftHz, sat.catalogNumber in e.favoris) to tx
        }
        return fr.f4ioz.satcombo.domain.EchelleSdr.marques(l, deHz, aHz, t, suivi)
    }

    /** [catnum]'s transmitter chosen last (else its first): a contact moved onto it takes its frequencies. */
    fun emetteurDe(catnum: Int): Transmitter? {
        val l = runCatching { catalogue.emetteurs(catnum) }.getOrDefault(emptyList())
            .filter { it.alive && (it.downlinkLowHz != null || it.uplinkLowHz != null) }
        val d = satConfig.load(catnum).txDescription
        return l.firstOrNull { it.description == d } ?: l.firstOrNull()
    }

    /**
     * « Ne rien suivre »: no satellite followed — no Doppler, no tuning, no
     * mast command for one; the rig and the mast stay where they are. Kept
     * between two starts; choosing a satellite again follows it as before.
     */
    fun neSuisRien() {
        prise = null
        if (_etat.value.suivi != null) rendMonteesCw()
        stockage.edit().putInt(CLE_SATELLITE, 0).apply()
        stationCat.nouveauSatellite()
        afcSstvHz = 0L
        afcTlmHz = 0L
        stationCat.oublieArmement()
        derniereRecherche = 0L
        derniereSuite = 0L
        stationRotor.traceTemps = emptyList()
        change { copy(suivi = null, position = null, passage = null, arc = emptyList(), emetteurs = emptyList(), dernierPassage = null,
            emetteur = 0, repos = null, passagesSuivi = emptyList(), calibHz = 0L, txShiftHz = 0L, refCalibHz = null, refTxHz = null) }
    }

    fun suis(catnum: Int): Boolean {
        val s = _etat.value.satellites.firstOrNull { it.catalogNumber == catnum } ?: return false
        suis(s); choisiALaMainMs = horloge(); rotorAuSuivi(); return true
    }

    fun choisitEmetteur(i: Int) {
        stationCat.oublieArmement()
        change { copy(emetteur = i.coerceIn(0, (emetteurs.size - 1).coerceAtLeast(0)), repos = null) }
        _etat.value.let { e -> e.suivi?.let { s -> satConfig.saveTransmitter(s.catalogNumber, e.emetteurs.getOrNull(e.emetteur)?.description) } }
    }

    /** The transmitters imported from SatPC32 / Gpredict files for a satellite ([FrequencesPc], set by Main). */
    @Volatile var frequencesImportees: (Int) -> List<Transmitter> = { emptyList() }

    /** Every satellite's SatNOGS DB transmitters already known, nothing downloaded. */
    fun emetteursConnus(): Map<Int, List<Transmitter>> = catalogue.emetteursConnus()

    /** An import changed [catnums]' lists: the followed one's read again. */
    fun relisEmetteurs(catnums: Set<Int>) {
        val s = _etat.value.suivi ?: return
        if (s.catalogNumber in catnums) { val p = prise; suis(s); prise = p }
    }

    fun emetteurChoisi(): Transmitter? = _etat.value.let { it.emetteurs.getOrNull(it.emetteur) }

    /**
     * « Autre fréquence… »: [r] typed for the satellite followed, kept for it,
     * put at the end of its list and chosen; null forgets it (the first
     * transmitter chosen again). False without a satellite followed.
     */
    fun emetteurPerso(r: fr.f4ioz.satcombo.data.EmetteurPerso.Reglage?): Boolean {
        val s = _etat.value.suivi ?: return false
        satConfig.savePerso(s.catalogNumber, r)
        stationCat.oublieArmement()
        change {
            val l = fr.f4ioz.satcombo.data.EmetteurPerso.ajoute(emetteurs, r)
            copy(emetteurs = l, emetteur = if (r != null) l.size - 1 else 0, repos = null)
        }
        _etat.value.let { e -> satConfig.saveTransmitter(s.catalogNumber, e.emetteurs.getOrNull(e.emetteur)?.description) }
        return true
    }

    /** The frequency typed for the satellite followed, if any. */
    fun reglagePerso(): fr.f4ioz.satcombo.data.EmetteurPerso.Reglage? = _etat.value.suivi?.let { satConfig.load(it.catalogNumber).perso }

    /** The rest moved by [dHz] in the passband (a linear transponder), from where it is. */
    fun deplaceRepos(dHz: Long) {
        val t = emetteurChoisi() ?: return
        val lo = t.downlinkLowHz ?: return
        val hi = t.downlinkHighHz ?: lo
        change { copy(repos = fr.f4ioz.satcombo.domain.ReposPasseBande.deplace(lo, hi, repos, dHz)) }
    }

    /**
     * The rest set at [hzSat] (the satellite's frame) in the passband: the on-screen slider's absolute tune, which cannot stack on a
     * shift still on its way. The uplink follows through the Doppler loop (normal or inverting transponder), as for the dial.
     */
    fun accordeRepos(hzSat: Long) {
        val t = emetteurChoisi() ?: return
        val lo = t.downlinkLowHz ?: return
        val hi = t.downlinkHighHz ?: lo
        change { copy(repos = fr.f4ioz.satcombo.domain.ReposPasseBande.vers(lo, hi, hzSat)) }
    }

    fun maintien(on: Boolean) { if (!on && _etat.value.direct) quitteDirect() else change { copy(maintienDoppler = on) } }

    // ------------------------------------------------------------ « Direct (sans satellite) »

    /** What was said when the direct mode was last taken (satellite mode left on the IC-9700, or why not), and when. */
    @Volatile var directDit: String = ""; private set
    @Volatile private var directDitMs = Long.MIN_VALUE / 2
    fun directDitRecent(): String = directDit.takeIf { horloge() - directDitMs < 60_000L }.orEmpty()

    /**
     * **The operator takes the direct mode** ([fr.f4ioz.satcombo.station.ModeDirect]): the Doppler loop on hold (the station's
     * own « Maintien »), named, so that no pass takes the rig back; the loop is told of no satellite and only reads the dial.
     * The uplink held in CW for a satellite is given back. On the IC-9700 satellite mode is left (the dial's own gesture):
     * a transmission then leaves from the dial shown, not from the uplink's band. Null when taken, else why not.
     */
    fun prendDirect(): String? {
        if (_etat.value.direct) return null
        fr.f4ioz.satcombo.station.ModeDirect.refus(
            emet = runCatching { posteEmet() }.getOrDefault(true) || texteCwTenu(), qo100 = qo100.etat.value.auPoste)?.let { return it }
        rendMonteesCw()
        change { copy(maintienDoppler = true, direct = true) }
        // An FT4/FT8 preset of the satellite followed ends with the satellite work: the transmitter followed before it is taken
        // back now (the list only: the loop is on hold, nothing is written), so nothing comes back out of it after the direct mode.
        runCatching { retourneDuPrereglage() }
        retourFt = null
        stationCat.nouveauSatellite()
        lectureLibreMs = 0L
        directDit = ""
        if (posteIc9700()) portee.launch {
            val r = runCatching { manoeuvreCadran(ManoeuvrePoste(ManoeuvrePoste.Quoi.SATELLITE, on = false)) }.getOrElse { Result.failure(it) }
            if (!_etat.value.direct) return@launch
            directDit = r.fold({ "mode satellite quitté sur le poste : c'est MAIN (la fréquence affichée) qui émettrait" },
                { "le mode satellite n'a pas pu être quitté (" + it.message.orEmpty().ifBlank { "poste muet" } + ") : regarde le poste, SUB émettrait" })
            directDitMs = horloge()
        }
        return null
    }

    /**
     * The direct mode left: the hand goes back to the pilot as « Rendre la main au pilote » does — the hold lifted, the arming
     * forgotten, so the loop sets the rig up again (satellite mode, bands, modes) as soon as it drives.
     */
    fun quitteDirect() {
        if (!_etat.value.direct) return
        stationCat.nouveauSatellite()
        avisDirect = null
        change { copy(maintienDoppler = false, direct = false) }
    }

    /** What was said on a module's tab about the rig's mode when it was last activated in direct mode, and when. */
    @Volatile private var avisDirect: Triple<fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur, String, Boolean>? = null
    @Volatile private var avisDirectMs = Long.MIN_VALUE / 2

    /** The rig's mode read now, between two rounds (« CW », « USB-D »); null when this rig does not say. */
    private suspend fun lisModeDirect(): String? = entreDeuxTours {
        runCatching {
            val p = posteCourant()
            p.lisMode()?.let { fr.f4ioz.satcombo.cat.CatDecode.civModeName(it) + (if (p.donneesPossibles && p.lisDonnees() == true) "-D" else "") }
        }.getOrNull()
    } ?: modeLu ?: stationCat.etat.value.mode

    /**
     * **A module activated in direct mode** (the CW decoder switched on, FT4/FT8 started or chosen, the APRS of the ground):
     * one module at a time as on a satellite ([arretes]: the decoders stopped for it), and the rig's mode follows it — written
     * by the dial's own path, only when the mode the rig is in cannot serve the module, never a frequency, never while keyed.
     */
    fun moduleDirectParLOperateur(d: fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur, arretes: List<fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur> = emptyList()) {
        moduleTrafic = d
        portee.launch { runCatching { directRegleLeMode(d, arretes) } }
    }

    internal suspend fun directRegleLeMode(d: fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur,
                                           arretes: List<fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur> = emptyList()): fr.f4ioz.satcombo.station.ModeDirect.Bascule {
        moduleTrafic = d
        val pour = fr.f4ioz.satcombo.station.ModeDirect.pour(d)
        fun dit(texte: String?, fait: Boolean) {
            avisDirect = texte?.let { Triple(d, it, fait) }; avisDirectMs = horloge()
            // The same band as a module's change on a satellite (its own duration), for the rig's mode in direct mode.
            texte?.let { runCatching { annonce("Mode direct — " + d.nom, it, alerte = !fait) } }
        }
        val stop = arretes.takeIf { it.isNotEmpty() }?.let { fr.f4ioz.satcombo.station.ModuleTrafic.ligneArret(it, "", pour)!!.substringBefore(" : le poste") }
        val e = _etat.value
        if (!e.catConnecte) { dit(stop?.let { "$it pour $pour" }, true); return fr.f4ioz.satcombo.station.ModeDirect.Bascule.Rien }
        if (runCatching { posteEmet() }.getOrDefault(true) || texteCwTenu()) {
            dit("le poste émet : son mode n'est pas changé maintenant", false); return fr.f4ioz.satcombo.station.ModeDirect.Bascule.Rien
        }
        val actuel = lisModeDirect()
        val b = fr.f4ioz.satcombo.station.ModeDirect.bascule(d, actuel, fr.f4ioz.satcombo.station.CadranPoste.modes(e.catModele))
        when (b) {
            is fr.f4ioz.satcombo.station.ModeDirect.Bascule.Rien -> dit(stop?.let { it + " pour $pour" + (actuel?.let { m -> " (poste déjà en $m)" } ?: "") }, true)
            is fr.f4ioz.satcombo.station.ModeDirect.Bascule.Avertit -> dit(b.texte, false)
            is fr.f4ioz.satcombo.station.ModeDirect.Bascule.Ecrit -> {
                val r = regleCadran(AccordPostePc.Demande(null, AccordPostePc.MODES.getValue(b.mode), false))
                r.fold({ modeLu = b.mode; modeLuMs = horloge()
                         dit((stop?.let { "$it : " } ?: "") + "poste passé en ${b.mode} pour $pour (mode direct)", true) },
                    { dit("le poste n'a pas pris le mode ${b.mode} pour $pour : " + it.message.orEmpty().ifBlank { "pas de réponse" }, false) })
            }
        }
        return b
    }

    /** A module's tab line in direct mode: what was done at its activation (for [AVIS_MODE_FT_MS]), else a warning while it listens in a mode that does not serve it. */
    private fun avisDirectPage(d: fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur, enMarche: Boolean): Pair<String, Boolean>? {
        avisDirect?.let { (pour, texte, fait) -> if (pour == d && horloge() - avisDirectMs < AVIS_MODE_FT_MS) return texte to fait }
        if (!enMarche || !_etat.value.catConnecte) return null
        return fr.f4ioz.satcombo.station.ModeDirect.avertissement(d, modePoste())?.let { it to false }
    }

    /** The APRS tab's line about the rig's mode in direct mode (null out of it: the satellite's APRS is the loop's business). */
    fun avisModeAprsPage(enMarche: Boolean): Pair<String, Boolean>? =
        if (_etat.value.direct) avisDirectPage(fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.APRS, enMarche) else null

    /** My square (or exact place), then the passes again. */
    fun poseLocator(loc: String): Boolean {
        val l = loc.trim().uppercase()
        if (Maidenhead.centre(l) == null) return false
        settings.manualLocator = l
        settings.manualLat = Double.NaN; settings.manualLon = Double.NaN
        change { copy(locator = l, observateur = observateur(), passage = null) }
        portee.launch { recalcule() }
        return true
    }

    /** The exact point (degrees, from « Configuration rapide »): its 6-character locator, the passes computed from the point itself. Null when out of range. */
    fun posePosition(lat: Double, lon: Double): String? {
        if (lat.isNaN() || lon.isNaN() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        val l = Maidenhead.fromLatLon(lat, lon)
        settings.manualLocator = l
        settings.manualLat = lat; settings.manualLon = lon
        change { copy(locator = l, observateur = observateur(), passage = null) }
        portee.launch { recalcule() }
        return l
    }

    fun poseIndicatif(c: String) {
        settings.callsign = c.trim().uppercase()
        change { copy(indicatif = settings.callsign) }
    }

    /** The phone's settings (its backup file), then everything that reads them again. */
    fun importeTelephone(json: String, carnet: fr.f4ioz.satcombo.data.LogStore? = null): Result<Pair<Int, Int>> {
        val r = ImportTelephone.importe(json, stockage).map { it to (carnet?.let { c -> ImportTelephone.importeCarnet(json, c) } ?: 0) }
        if (r.isSuccess) {
            ajouteFavoris(ImportTelephone.favoris(json))
            // Each satellite's settings and the agenda, as the phone kept them.
            ImportTelephone.importeStore(json, fr.f4ioz.satcombo.data.SatConfigStore.PREFS, stockageSat)
            ImportTelephone.importeStore(json, AgendaStore.PREFS, stockageAgenda)
            rechargeAgenda()
            _etat.value.suivi?.let { s -> val c = satConfig.load(s.catalogNumber)
                change { copy(calibHz = c.calibShiftHz, txShiftHz = c.txShiftHz, refCalibHz = c.refCalibShiftHz, refTxHz = c.refTxShiftHz) } }
        }
        if (r.isSuccess) {
            stationRotor.rechargeReglages()
            stationRotor.setRotorAutoPort(false)
            stationCat.regleMaintien(settings.catHoldMs.toLong())
            change { copy(locator = settings.manualLocator, indicatif = settings.callsign, observateur = observateur(),
                catModele = if (catConnecte) catModele else modeleDe(settings.rigModel), passage = null) }
            portee.launch { recalcule() }
        }
        return r
    }

    /** The orbital elements' choice, as on the phone: its sources, the SatMe GP server, the server only. */
    val sourcesStore = fr.f4ioz.satcombo.data.SourcesStore(stockage)

    fun choixSources() = Catalogue.Choix(sourcesStore.load(), settings.serveurGp, settings.serveurGpSeul)

    /** A new choice of sources: kept, then the elements downloaded again with it. */
    fun regleSources(ids: Set<String>?, serveur: String?, seul: Boolean?) {
        ids?.let { l -> sourcesStore.save(l.filter { id -> fr.f4ioz.satcombo.data.Sources.ALL.any { it.id == id } }.toSet()) }
        serveur?.let { settings.serveurGp = it }
        seul?.let { settings.serveurGpSeul = it }
        catalogue.choix = choixSources()
        rafraichisCatalogue()
    }

    /**
     * A « Fréquences FT4/FT8 » preset ([PrereglageFt]): its satellite followed and its entry of the transmitter list chosen: the rig's
     * receive on the downlink, its transmit on the uplink (typed, or read off the satellite's linear transponder), Doppler corrected on both,
     * the uplink's mode mirrored when the satellite inverts. Only sets the rig's frequencies and modes: nothing is transmitted.
     * Returns whether it was done and the line to show (or why not).
     */
    fun appliquePrereglage(id: String): Pair<Boolean, String> {
        val p = catalogue.prereglages.trouve(id) ?: return false to "préréglage inconnu"
        val sat = _etat.value.satellites.firstOrNull { it.catalogNumber == p.norad }
            ?: return false to "satellite ${p.norad} inconnu du catalogue (Réglages › Satellites : Éléments orbitaux, ou Mes satellites)"
        val r = fr.f4ioz.satcombo.data.PrereglageFt.resout(p, catalogue.emetteurs(p.norad))
            ?: return false to "montée inconnue : aucun transpondeur linéaire connu pour ${sat.name} autour de cette descente (SatNOGS) ; saisir la montée dans le préréglage"
        suis(sat, emetteurVoulu = { l ->
            l to l.indexOfFirst { fr.f4ioz.satcombo.data.PrereglageFt.estPrereglage(it) && it.downlinkLowHz == p.descenteHz && it.uplinkLowHz == r.monteeHz }.coerceAtLeast(0)
        })
        val fin = System.currentTimeMillis() + 6_000L
        while (System.currentTimeMillis() < fin) {
            val e = _etat.value
            if (e.suivi?.catalogNumber == sat.catalogNumber && fr.f4ioz.satcombo.data.PrereglageFt.estPrereglage(e.emetteurs.getOrNull(e.emetteur))) break
            Thread.sleep(100)
        }
        val e = _etat.value
        if (!fr.f4ioz.satcombo.data.PrereglageFt.estPrereglage(e.emetteurs.getOrNull(e.emetteur))) return false to "la liste d'émetteurs de ${sat.name} n'est pas prête : réessayer"
        val mhz = fr.f4ioz.satcombo.domain.Doppler::formatMHzShort
        val miroir = fr.f4ioz.satcombo.data.PrereglageFt.modeMontee(p.modePoste, r.inverse)
        return true to "${sat.name} · RX ${mhz(p.descenteHz)} ${p.modePoste} · TX ${mhz(r.monteeHz)} $miroir" +
            (if (r.calculee) " (déduite du transpondeur" + (if (r.inverse) " inverseur" else "") + ")" else "") + " · Doppler"
    }

    /** « Mes satellites » (typed by hand, [MesSatellites]). */
    fun mesSatellites(): MesSatellites = catalogue.mes

    /** The « Fréquences FT4/FT8 » presets ([PrereglagesFtPc]). */
    fun catalogueFt(): PrereglagesFtPc = catalogue.prereglages

    /** « Mes satellites » changed: the list of satellites and the predictions are worked out again. */
    fun persoChange() {
        catalogue.persoChange()
        portee.launch(Dispatchers.IO) {
            change { copy(satellites = this@StationPc.catalogue.satellites()) }
            recalcule()
        }
    }

    /** The SatMe GP server's own groups, asked again when the copy is older than [ageMaxMs] ([Catalogue.actualiseGroupes]). */
    fun actualiseGroupes(ageMaxMs: Long) = catalogue.actualiseGroupes(ageMaxMs)

    fun rafraichisCatalogue() {
        portee.launch(Dispatchers.IO) {
            change { copy(catalogue = "téléchargement des éléments…") }
            val dit = catalogue.rafraichis()
            change { copy(catalogue = dit, satellites = this@StationPc.catalogue.satellites()) }
            recalcule()
        }
    }

    private fun observateur(): Observer? {
        val la = settings.manualLat; val lo = settings.manualLon
        if (!la.isNaN() && !lo.isNaN()) return Observer(la, lo, 0.0, settings.manualLocator)
        val c = Maidenhead.centre(settings.manualLocator) ?: return null
        return Observer(c.first, c.second, 0.0, settings.manualLocator)
    }

    /** What the sky gives now for the transmitter chosen: (downlink, uplink) with Doppler, Hz. */
    fun frequencesDuCiel(): Pair<Long?, Long?> {
        val e = _etat.value
        return fr.f4ioz.satcombo.demo.ApiStation.frequencesDuCiel(emetteurChoisi(), e.position?.rangeRateKmS ?: 0.0, e.repos, e.calibHz, e.txShiftHz)
    }

    // ---------------------------------------------------------- connecting

    /** How the operator wants the rig connected: the model and the port(s) chosen on the page. */
    data class ChoixCat(
        val modele: String,
        /** The rig's port (Icom, TS-2000, TH-D72), or the RX rig's in a pair; -1: none. */
        val port: Int = -1,
        val baud: Int = 0,
        /** A pair: the TX rig's port (-1: none), and which side is an IC-705. */
        val portTx: Int = -1,
        val rxIc705: Boolean = false,
        val txIc705: Boolean = false,
        /** TH-D72: the band that transmits (0 = A, 1 = B). */
        val bandeTx: Int = 0,
    )

    /**
     * Opens the rig on the port(s) chosen, nothing else tried: an Icom on
     * CI-V, a TS-2000, an FT-817 / IC-705 pair, a TH-D72 — or a simulated
     * IC-9700 or TS-2000, nothing opened.
     */
    fun connecteCat(modele: String, index: Int, baud: Int): Int = connecteCat(ChoixCat(modele, index, baud))

    /** The adapter that answered as a TH-D72: named so from then on (it says only "CP2102" itself). */
    var cleThd72: String
        get() = stockage.getString("pc_thd72_cle", "") ?: ""
        set(v) { stockage.edit().putString("pc_thd72_cle", v).apply() }

    /** A port as the lists show it: its own name, and "Kenwood TH-D72" once it answered as one. */
    fun nomPort(p: fr.f4ioz.satcombo.plateforme.PortSerie): String {
        if (cleThd72.isNotBlank() && p.cle == cleThd72) return p.libelle + " — Kenwood TH-D72"
        // An Icom's own USB ports carry its name in their serial number ("IC-9700 13012155 A").
        val icom = p.serie?.let { Regex("^(IC-?\\d{3,4}[A-Z]?)[ _]\\S+(?:[ _]([AB]))?$").find(it.trim()) }
        return p.libelle + (icom?.let { " — Icom " + it.groupValues[1] + it.groupValues[2].let { s -> if (s.isNotEmpty()) " ($s)" else "" } } ?: "")
    }

    /** A port that is an Icom's own (its serial number says so: "IC-9700 13012155 A") or a RigExpert's: never a TH-D72's. */
    fun portDAutrePoste(p: fr.f4ioz.satcombo.plateforme.PortSerie): Boolean =
        p.serie?.trim()?.let { Regex("^IC-?\\d{3,4}").containsMatchIn(it) } == true ||
            (fr.f4ioz.satcombo.cat.CatScan.nomAutrePoste(p.produit) && p.produit?.contains("TH-D7", true) != true) ||
            p.produit?.contains("RigExpert", true) == true

    /** [catnum]'s transmitters (SatNOGS, kept on disk), and the one chosen last for it: a contact typed afterwards on it. */
    fun emetteursDe(catnum: Int): List<Transmitter> = runCatching { catalogue.emetteurs(catnum) }.getOrDefault(emptyList())
    fun emetteurChoisiPour(catnum: Int): String? = satConfig.load(catnum).txDescription

    /** The adapters the connected rig holds (none when not connected). */
    fun clesPoste(): Set<String> = if (_etat.value.catConnecte) clePoste.split(',').filter { it.isNotBlank() }.toSet() else emptySet()

    /** The connected rig's port paths ("/dev/ttyUSB0"), to find its sound card by USB place; none when simulated or off. */
    @Volatile private var cheminsCat: List<String> = emptyList()
    fun cheminsPoste(): List<String> = if (_etat.value.catConnecte && !_etat.value.catSimule) cheminsCat else emptyList()

    /** The CAT asked last: the TH-D72 panel reconnects with it when the transmit band changes. */
    @Volatile private var derniereChoixCat: ChoixCat? = null

    /** The TH-D72 panel (each band's frequency and power, the transmit band): the phone's, the engine's. */
    val thd72 = fr.f4ioz.satcombo.cat.Thd72Panneau(settings, portee, { paire.lienThd72 },
        { _etat.value.catModele == "THD72" && _etat.value.catConnecte }) {
        // Bands are sides of the pair: reconnect with the new roles.
        derniereChoixCat?.let { connecteCat(it.copy(bandeTx = settings.thd72BandeTx)) }
    }

    /** The connection asked last, whatever the model (the pair's rigs for their bands). */
    @Volatile private var choixCat: ChoixCat? = null

    /** The USB port the CAT was opened on (adapter key, port number) and its speed: opened again there only. */
    @Volatile private var portCat: Triple<String, Int, Int>? = null

    /** The connections asked (numbered at the request) and the last one finished: the page waits for its own, then says why it failed. */
    private val essaisCat = java.util.concurrent.atomic.AtomicInteger()
    @Volatile var essaiCatFini = 0; private set

    /** Connects as [c] says (in the background); the attempt's number, for [essaiCatFini]. */
    fun connecteCat(c: ChoixCat): Int {
        if (c.modele == "THD72") { derniereChoixCat = c; settings.thd72BandeTx = c.bandeTx.coerceIn(0, 1) }
        val n = essaisCat.incrementAndGet()
        portee.launch {
            try { fil.withLock {
                deconnecteCatDedans()
                catParReseau = false
                choixCat = c
                portCat = null
                val m = modeleDe(c.modele)
                if (m !in SIMULES) settings.rigModel = m
                val liste = ports.liste()
                val p = liste.getOrNull(c.port)
                val pTx = liste.getOrNull(c.portTx)
                fun echec(pourquoi: String) = change { copy(catModele = m, catConnecte = false, catSimule = false, catStatut = "échec : $pourquoi") }
                // The demonstration: the simulated rigs only, no port nor network opened.
                if (m !in SIMULES) ModeDemo.refus("un vrai poste")?.let { echec(it); return@withLock }
                // An Icom by its LAN server (Réglages › Poste › Liaison « Réseau »): no serial port opened at all.
                if (settings.icomLiaison == "RESEAU" && m in ICOMS) {
                    if (m != "IC9700") { echec("la liaison réseau sert l'IC-9700 seulement (Liaison : USB pour les autres)"); return@withLock }
                    val mi = ModeleIcom.IC9700
                    civ.modele = mi
                    val err = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        icomReseau.prends(fr.f4ioz.satcombo.cat.icomreseau.PosteIcomReseau.Usage.CAT) }
                    if (err != null) { echec(err); return@withLock }
                    civ.radioAddr = icomReseau.statut().adresseCiv.takeIf { it > 0 } ?: mi.adresse
                    civ.pacingMs = 20L
                    civ.attach(icomReseau.lienCiv())
                    catParReseau = true
                    clePoste = ""
                    cheminsCat = emptyList()
                    change { copy(catModele = m, catConnecte = true, catSimule = false,
                        catStatut = "${mi.libelle} par le réseau (${settings.icomHote})") }
                    lanceBoucleCat()
                    return@withLock
                }
                when (m) {
                    "SIM" -> {
                        civ.modele = ModeleIcom.IC9700
                        civ.radioAddr = ModeleIcom.IC9700.adresse
                        civ.pacingMs = 0L
                        civ.attach(Ic9700Sim().also { posteSimule = it })
                        change { copy(catModele = "IC9700", catConnecte = true, catSimule = true,
                            catStatut = "IC-9700 simulé : rien n'est ouvert") }
                    }
                    "TS2000SIM" -> {
                        paire.configureTs2000()
                        paire.rx.attach(fr.f4ioz.satcombo.cat.Ts2000Sim())
                        paire.pacingMs = 0L
                        change { copy(catModele = "TS2000", catConnecte = true, catSimule = true,
                            catStatut = "TS-2000 simulé : rien n'est ouvert") }
                    }
                    "TS2000" -> {
                        paire.configureTs2000()
                        val l = paire.lienTs2000!!
                        l.pacingMs = 20L
                        if (p == null) { echec("aucun port choisi"); return@withLock }
                        if (!l.ouvrePort(p, if (c.baud > 0) c.baud else 57_600))
                            { echec("pas de TS-2000 qui réponde sur ${p.libelle} (vitesse : menu 56 ; RigExpert : port A)"); return@withLock }
                        clePoste = p.cle
                        portCat = Triple(p.cle, p.port, l.vitesse)
                        change { copy(catModele = m, catConnecte = true, catSimule = false,
                            catStatut = "Kenwood TS-2000 sur ${p.libelle} à ${l.vitesse} bauds") }
                    }
                    "THD72" -> {
                        paire.configureThd72(c.bandeTx.coerceIn(0, 1))
                        val l = paire.lienThd72!!
                        if (p == null) { echec("aucun port choisi"); return@withLock }
                        // Opened with RTS/DTR up, as its cable wants: never on another rig's interface.
                        if (portDAutrePoste(p)) { echec("${nomPort(p)} est l'interface d'un autre poste : jamais ouvert pour un TH-D72"); return@withLock }
                        if (!l.open(p.cle, if (c.baud > 0) c.baud else 9_600) || !l.estUnThd72())
                            { l.close(); echec("pas de TH-D72 qui réponde sur ${p.libelle}"); return@withLock }
                        clePoste = p.cle
                        cleThd72 = p.cle
                        change { copy(catModele = m, catConnecte = true, catSimule = false,
                            catStatut = "Kenwood TH-D72 sur ${p.libelle}, émission sur la bande " + (if (c.bandeTx == 0) "A" else "B")) }
                        thd72.lire()
                    }
                    "PAIRE" -> {
                        if (p == null && pTx == null) { echec("aucun port choisi"); return@withLock }
                        if (p != null && pTx != null && p.cle == pTx.cle) { echec("le même port des deux côtés"); return@withLock }
                        paire.configure(rxIc705 = c.rxIc705, txIc705 = c.txIc705)
                        paire.pacingMs = 25L
                        val vitesse = if (c.baud > 0) c.baud else settings.ft817Baud
                        val (a, b) = paire.open(p?.cle, pTx?.cle, vitesse)
                        if ((p != null && !a) || (pTx != null && !b)) {
                            paire.close()
                            echec("le poste " + (if (p != null && !a) "RX" else "TX") + " ne s'ouvre pas"); return@withLock
                        }
                        clePoste = listOfNotNull(p?.cle, pTx?.cle).joinToString(",")
                        fun nom(ic: Boolean) = if (ic) "IC-705" else "FT-817"
                        change { copy(catModele = m, catConnecte = true, catSimule = false,
                            catStatut = listOfNotNull(p?.let { "RX ${nom(c.rxIc705)} sur ${it.libelle}" },
                                pTx?.let { "TX ${nom(c.txIc705)} sur ${it.libelle}" }).joinToString(" · ")) }
                    }
                    else -> {
                        // The CI-V raises RTS/DTR: never on a cable named for another rig (a TS-2000's RigExpert).
                        if (p != null && fr.f4ioz.satcombo.cat.CatScan.nomAutrePoste(p.produit))
                            { echec("${p.libelle} est l'interface d'un autre poste : le CI-V le ferait émettre"); return@withLock }
                        val mi = ModeleIcom.de(m)
                        civ.modele = mi
                        civ.radioAddr = mi.adresse
                        civ.pacingMs = 40L
                        val ok = p != null && civ.open(c.port, if (c.baud > 0) c.baud else mi.baud)
                        if (ok) {
                            clePoste = p!!.cle
                            settings.civUsbIndex = c.port
                            portCat = Triple(p.cle, p.port, if (c.baud > 0) c.baud else mi.baud)
                        }
                        change { copy(catModele = m, catConnecte = ok, catSimule = false,
                            catStatut = if (ok) "${mi.libelle} sur ${p!!.libelle}" else "échec : ${civ.lastError.ifBlank { "port introuvable" }}") }
                    }
                }
                cheminsCat = listOfNotNull(p?.chemin, pTx?.chemin).filter { it.isNotBlank() }
                if (_etat.value.catConnecte) { memoriseCat(c, m, p, pTx); lanceBoucleCat(); runCatching { apresConnexionCat?.invoke() } }
            } } catch (x: kotlinx.coroutines.CancellationException) { throw x
            } catch (x: Exception) {
                // Whatever broke (a port list that fails…), the page is told: never a silent « disconnected ».
                change { copy(catConnecte = false, catSimule = false, catStatut = "échec : " + (x.message ?: x.javaClass.simpleName)) }
            } finally { essaiCatFini = maxOf(essaiCatFini, n) }
        }
        return n
    }

    fun deconnecteCat() { portee.launch { fil.withLock { deconnecteCatDedans() } } }

    // ---------------------------------------------------------- the last connections, opened again at the start

    /** « Reconnecter au démarrage » (Facile › Station): on unless switched off; never for a simulated rig or in the demonstration. */
    var reconnexionAuto: Boolean
        get() = stockage.getBoolean(CLE_RECO_AUTO, true)
        set(v) { stockage.edit().putBoolean(CLE_RECO_AUTO, v).apply() }

    /** The rig as last connected for real (the adapter's identity, not its number), and whether the operator wants it kept. */
    /** « Reconnecter le rotor au démarrage »: off unless asked (a mast never moves at the start by itself). */
    var reconnexionRotor: Boolean
        get() = stockage.getBoolean(CLE_RECO_ROTOR, false)
        set(v) { stockage.edit().putBoolean(CLE_RECO_ROTOR, v).apply() }

    /**
     * « Connecter le rotor automatiquement quand je sélectionne un passage / un satellite » (Réglages › Poste et rotor): on
     * unless switched off. Only the CONNECTION: nothing is moved, parked or disconnected, the pointing guards are unchanged.
     */
    var rotorAutoSelection: Boolean
        get() = stockage.getBoolean(CLE_ROTOR_AUTO_SELECTION, true)
        set(v) { stockage.edit().putBoolean(CLE_ROTOR_AUTO_SELECTION, v).apply() }

    /** Where the last automatic connection of the mast stands (« essai », « ok », « abandon » + the words), for the page. */
    @Volatile var rotorAutoEtat: MemoireLiaison.Etat = MemoireLiaison.Etat("", "")
    @Volatile private var rotorAutoEchecMs = 0L
    private val rotorAutoEnCours = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * A satellite or a pass has just been picked by the operator: the mast is opened once if it is set up and not connected.
     * Never a loop (a short pause after a failure), never a second connection over one under way, and a failure is only a
     * message: the tracking is not held back. Returns what was decided (for the tests).
     */
    fun rotorAuSuivi(maintenant: Long = System.currentTimeMillis()): fr.f4ioz.satcombo.domain.RotorAuto.Decision {
        val r = stationRotor.etat.value
        val configure = r.rotorSim || stationRotor.simulationSeule || (r.rotorLink == "ROTCTLD" && r.rotorHost.isNotBlank()) || rotorMemorise != null
        val d = fr.f4ioz.satcombo.domain.RotorAuto.decide(rotorAutoSelection, configure, r.rotorConnected,
            rotorAutoEnCours.get() || recoRotor.etat == "essai" || recoRotor.etat == "attente" || stationRotor.connexionEnCours,
            rotorAutoEchecMs, maintenant)
        if (d != fr.f4ioz.satcombo.domain.RotorAuto.Decision.CONNECTER) return d
        if (!rotorAutoEnCours.compareAndSet(false, true)) return fr.f4ioz.satcombo.domain.RotorAuto.Decision.EN_COURS
        portee.launch {
            try {
                rotorAutoEtat = MemoireLiaison.Etat("essai", fr.f4ioz.satcombo.i18n.t("rotor_auto_essai"))
                val refus = preparePourRotorMemorise()
                if (refus != null) { rotorAutoFini(refus); return@launch }
                val n = stationRotor.connecteRotorNumero()
                var t = 0
                while (stationRotor.essaiConnexionFini < n && t++ < 300) kotlinx.coroutines.delay(100)
                val u = stationRotor.etat.value
                rotorAutoFini(if (u.rotorConnected) null else u.rotorStatus.ifBlank { "?" })
            } catch (x: Exception) {
                rotorAutoFini(x.message ?: "?")
            } finally { rotorAutoEnCours.set(false) }
        }
        return d
    }

    private fun rotorAutoFini(raison: String?) {
        if (raison == null) { rotorAutoEchecMs = 0L; rotorAutoEtat = MemoireLiaison.Etat("ok", fr.f4ioz.satcombo.i18n.t("rotor_auto_ok")) }
        else { rotorAutoEchecMs = System.currentTimeMillis()
            rotorAutoEtat = MemoireLiaison.Etat("abandon", fr.f4ioz.satcombo.i18n.tf("rotor_auto_echec", raison)) }
    }

    /**
     * Before opening the mast of a previous run: the way it was opened (port found by its adapter's identity, never a rig's
     * cable) is set. Null when ready (or when the settings stand as they are: simulated, rotctld), else why not.
     */
    private fun preparePourRotorMemorise(): String? {
        val r = stationRotor.etat.value
        if (r.rotorSim || stationRotor.simulationSeule || (r.rotorLink == "ROTCTLD" && r.rotorHost.isNotBlank())) return null
        val m = rotorMemorise ?: return fr.f4ioz.satcombo.i18n.t("rotor_auto_absent")
        if (m.modele == "GS232") {
            val p = MemoireLiaison.retrouve(ports.liste(), m.cle, m.port) ?: return fr.f4ioz.satcombo.i18n.t("rotor_auto_absent")
            if (p.cle in clesPoste() || portDAutrePoste(p)) return "port d'un poste"
            stationRotor.setRotorSim(false); stationRotor.setRotorLink("GS232")
            stationRotor.setRotorAutoPort(false); stationRotor.setRotorUsbIndex(p.index)
            if (m.baud > 0) stationRotor.setRotorBaud(m.baud)
        } else { stationRotor.setRotorSim(false); stationRotor.setRotorLink("ROTCTLD") }
        return null
    }

    private fun memoCat(): MemoireLiaison.Poste? = MemoireLiaison.deJson(stockage.getString(CLE_CAT_MEMO, null))
    val catMemorise: MemoireLiaison.Poste? get() = memoCat()?.takeIf { stockage.getBoolean(CLE_CAT_VOULU, false) }
    val rotorMemorise: MemoireLiaison.Poste? get() = MemoireLiaison.deJson(stockage.getString(CLE_ROTOR_MEMO, null))?.takeIf { stockage.getBoolean(CLE_ROTOR_VOULU, false) }

    /** Where each automatic reconnection stands (« essai », « attente », « ok », « abandon »…), for the page. */
    @Volatile var recoCat: MemoireLiaison.Etat = MemoireLiaison.Etat("", "")
    @Volatile var recoRotor: MemoireLiaison.Etat = MemoireLiaison.Etat("", "")

    /** A real rig opened: its adapter and port kept (a simulated one, or one over the network, is not). */
    private fun memoriseCat(c: ChoixCat, m: String, p: fr.f4ioz.satcombo.plateforme.PortSerie?, pTx: fr.f4ioz.satcombo.plateforme.PortSerie?) {
        if (m in SIMULES || ModeDemo.actif || catParReseau || (p == null && pTx == null)) return
        val x = MemoireLiaison.Poste(m, p?.cle.orEmpty(), p?.port ?: 0, c.baud, pTx?.cle.orEmpty(), pTx?.port ?: 0, c.rxIc705, c.txIc705, c.bandeTx)
        stockage.edit().putString(CLE_CAT_MEMO, MemoireLiaison.versJson(x)).putBoolean(CLE_CAT_VOULU, true).apply()
        // And kept for this model alone: choosing it again later brings its port and speed back, whichever rig was used in between.
        val tous = profilsCat().put(m, org.json.JSONObject(MemoireLiaison.versJson(x)))
        stockage.edit().putString(CLE_CAT_PROFILS, tous.toString()).apply()
    }

    /** Called once a rig is connected (the sound kept for it is brought back). */
    @Volatile var apresConnexionCat: (() -> Unit)? = null

    /** The port and speed kept for [modele] forgotten (the next choice of it starts from nothing). */
    fun oublieProfilCat(modele: String) {
        stockage.edit().putString(CLE_CAT_PROFILS, profilsCat().also { it.remove(modele) }.toString()).apply()
    }

    private fun profilsCat(): org.json.JSONObject = runCatching { org.json.JSONObject(stockage.getString(CLE_CAT_PROFILS, "") ?: "") }.getOrDefault(org.json.JSONObject())

    /**
     * What each rig model had when it was last connected for real (its adapter, speed, the pair's sides), with the **port's number in the list now**
     * (found by the adapter's identity, never by its old number; -1 and `absent` when it is not plugged). The page fills the rig's form from it
     * when a model is chosen: one configuration per rig, kept.
     */
    fun profilsCatJson(): org.json.JSONObject {
        val liste = ports.liste()
        val o = org.json.JSONObject()
        val tous = profilsCat()
        for (m in tous.keys()) {
            val x = MemoireLiaison.deJson(tous.optJSONObject(m)?.toString()) ?: continue
            val p = if (x.cle.isBlank()) null else MemoireLiaison.retrouve(liste, x.cle, x.port)
            val pTx = if (x.cleTx.isBlank()) null else MemoireLiaison.retrouve(liste, x.cleTx, x.portTx)
            o.put(m, org.json.JSONObject().put("port", p?.index ?: -1).put("portTx", pTx?.index ?: -1).put("baud", x.baud).put("rxIc705", x.rxIc705).put("txIc705", x.txIc705)
                .put("bandeTx", x.bandeTx).put("absent", (x.cle.isNotBlank() && p == null) || (x.cleTx.isNotBlank() && pTx == null))
                .put("port_nom", p?.let { nomPort(it) } ?: ""))
        }
        return o
    }

    /** The operator disconnects the rig on purpose: it is not opened again at the next start. */
    fun deconnecteCatVoulu() { stockage.edit().putBoolean(CLE_CAT_VOULU, false).apply(); recoCat = MemoireLiaison.Etat("", ""); deconnecteCat() }

    /** Likewise for the mast. */
    fun deconnecteRotorVoulu() { stockage.edit().putBoolean(CLE_ROTOR_VOULU, false).apply(); recoRotor = MemoireLiaison.Etat("", "") }

    /** The mast opened for real (a port or rotctld): kept as the one to open again. */
    private fun memoriseRotor() {
        val r = stationRotor.etat.value
        if (r.rotorSim || stationRotor.simulationSeule || ModeDemo.actif) return
        val x = if (r.rotorLink == "ROTCTLD") MemoireLiaison.Poste("ROTCTLD") else {
            val q = ports.liste().getOrNull(r.rotorUsbIndex) ?: return
            MemoireLiaison.Poste("GS232", q.cle, q.port, r.rotorBaud)
        }
        stockage.edit().putString(CLE_ROTOR_MEMO, MemoireLiaison.versJson(x)).putBoolean(CLE_ROTOR_VOULU, true).apply()
    }

    /**
     * At the start: the rig and the mast that were connected for real are opened again, the way the operator did it (the same
     * code), nothing else: no transmission, no port but the remembered adapter's (found by its identity, never by its old number),
     * a few tries spaced out, a clean give-up when it is not plugged. A hand connection meanwhile stops it. [attend] is the clock.
     */
    fun reconnecteAuDemarrage(attend: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }) {
        portee.launch { runCatching { stationRotor.etat.map { it.rotorConnected }.distinctUntilChanged().collect { if (it) memoriseRotor() } } }
        if (ModeDemo.actif || fr.f4ioz.satcombo.pc.PortsSeriePc.sansSerie() || !reconnexionAuto) return
        catMemorise?.let { m ->
            portee.launch {
                var vu = essaisCat.get()
                MemoireLiaison.reconnecte(attend = attend, maj = { recoCat = it }, essai = { _ ->
                    if (_etat.value.catConnecte || essaisCat.get() != vu) return@reconnecte MemoireLiaison.Essai.Annule
                    val liste = ports.liste()
                    val p = if (m.cle.isBlank()) null else MemoireLiaison.retrouve(liste, m.cle, m.port)
                    val pTx = if (m.cleTx.isBlank()) null else MemoireLiaison.retrouve(liste, m.cleTx, m.portTx)
                    if ((m.cle.isNotBlank() && p == null) || (m.cleTx.isNotBlank() && pTx == null)) return@reconnecte MemoireLiaison.Essai.Absent
                    val n = connecteCat(ChoixCat(m.modele, p?.index ?: -1, m.baud, pTx?.index ?: -1, m.rxIc705, m.txIc705, m.bandeTx))
                    vu = n
                    var t = 0
                    while (essaiCatFini < n && t++ < 300) kotlinx.coroutines.delay(100)
                    if (_etat.value.catConnecte) MemoireLiaison.Essai.Connecte
                    else MemoireLiaison.Essai.Echec(_etat.value.catStatut.removePrefix("échec : "))
                })
            }
        }
        rotorMemorise?.takeIf { reconnexionRotor }?.let { m ->
            portee.launch {
                var vu = stationRotor.essaiConnexionFini
                MemoireLiaison.reconnecte(attend = attend, maj = { recoRotor = it }, essai = { _ ->
                    if (stationRotor.etat.value.rotorConnected || stationRotor.essaiConnexionFini != vu) return@reconnecte MemoireLiaison.Essai.Annule
                    if (m.modele == "GS232") {
                        val liste = ports.liste()
                        val p = MemoireLiaison.retrouve(liste, m.cle, m.port) ?: return@reconnecte MemoireLiaison.Essai.Absent
                        // Never the rig's own cable (its RTS/DTR may key it), nor an interface named for a rig.
                        if (p.cle in clesPoste() || portDAutrePoste(p)) return@reconnecte MemoireLiaison.Essai.Echec("port d'un poste")
                        stationRotor.setRotorSim(false); stationRotor.setRotorLink("GS232")
                        stationRotor.setRotorAutoPort(false); stationRotor.setRotorUsbIndex(p.index)
                        if (m.baud > 0) stationRotor.setRotorBaud(m.baud)
                    } else { stationRotor.setRotorSim(false); stationRotor.setRotorLink("ROTCTLD") }
                    val n = stationRotor.connecteRotorNumero()
                    var t = 0
                    while (stationRotor.essaiConnexionFini < n && t++ < 300) kotlinx.coroutines.delay(100)
                    vu = stationRotor.essaiConnexionFini
                    if (stationRotor.etat.value.rotorConnected) MemoireLiaison.Essai.Connecte
                    else MemoireLiaison.Essai.Echec(stationRotor.etat.value.rotorStatus)
                })
            }
        }
    }

    /** Called before the CAT closes (a disconnection, another connection): the PTT released while the rig still hears. */
    @Volatile var avantCoupureCat: (suspend () -> Unit)? = null

    private suspend fun deconnecteCatDedans() {
        if (_etat.value.catConnecte) avantCoupureCat?.let { f -> runCatching { kotlinx.coroutines.withTimeoutOrNull(1_500L) { f() } } }
        boucleCat?.cancel(); boucleCat = null
        // The data modes SatMe set for FT8/FT4 put back while the rig still hears (never while keyed).
        if (_etat.value.catConnecte && basculeDonnees.actif && !runCatching { posteEmet() }.getOrDefault(true))
            runCatching { kotlinx.coroutines.withTimeoutOrNull(1_500L) { basculeDonnees.tour(posteCourant(), voulu = false, emission = false) } }
        basculeDonnees.oublie()
        modeLu = null
        civ.close()
        paire.close()
        stationCat.deconnecte()
        reprise = null
        change { copy(catConnecte = false, catSimule = false, catMuet = false, catLiaison = "", catStatut = "poste déconnecté") }
    }

    /**
     * The Doppler loop, ten times a second, as on the phone; between two
     * rounds the knob's direct tuning and the RF power. Watched by
     * [RepriseCat]: a rig that stops answering is no longer written to, a
     * read is tried now and then (the port opened again), and once it
     * answers, it is set up again by itself.
     */
    private fun lanceBoucleCat() {
        boucleCat?.cancel()
        refusBandeTexte = ""; refusBandeMs = 0L
        gardeCat = fr.f4ioz.satcombo.cat.GardeLiaisonCat()
        gardeCat.ouvert(horlogeCat())
        garde.oublie(); puissanceRamener = false; ramenerMsg = ""
        txLu = null
        vitesseCwEcrite = null
        val r = repriseCat(gardeCat)
        reprise = r
        boucleCat = portee.launch {
            while (_etat.value.catConnecte) {
                val tourne = r == null || runCatching { r.avantTour() }.getOrDefault(true)
                if (tourne) {
                    runCatching { stationCat.tour() }
                    runCatching { demandesCatEnAttente() }
                    // A waiting sequence (a CW text above all) does not wait for the whole round: it takes the line
                    // between two of its steps, each of which leaves the rig on its receive side.
                    runCatching { tourDonnees() }
                    demandesEntreDeuxEtapes()
                    runCatching { tourPoste() }
                    demandesEntreDeuxEtapes()
                    runCatching { lisSmetre() }
                    demandesEntreDeuxEtapes()
                    runCatching { tourLecture() }
                    demandesEntreDeuxEtapes()
                    runCatching { tourLectureLibre() }
                    demandesEntreDeuxEtapes()
                }
                runCatching { etatLiaison() }
                pauseCat(100, tourne)
            }
        }
        // The keyer's speed brought to the rig once, now that the line is up (nothing when the keyer is not enabled here).
        portee.launch { runCatching { poseVitesseCwAuPoste() } }
    }

    /** Woken when a sequence is queued ([entreDeuxTours]): the loop's pause does not hold it back. */
    private val reveilCat = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    /** The sequences waiting, between two steps of a round: only when the rig is on its receive side (MAIN), as each step leaves it. */
    private suspend fun demandesEntreDeuxEtapes() {
        if (demandesCat.isEmpty() || civ.surLaSousBande) return
        runCatching { demandesCatEnAttente() }
    }

    /** The loop's pause between two rounds ([ms]); a sequence queued meanwhile runs at once ([tourne]: the rig may be asked now). */
    private suspend fun pauseCat(ms: Long, tourne: Boolean) {
        val fin = System.nanoTime() + ms * 1_000_000L
        while (true) {
            val reste = (fin - System.nanoTime()) / 1_000_000L
            if (reste <= 0) return
            kotlinx.coroutines.withTimeoutOrNull(reste) { reveilCat.receive() } ?: return
            if (tourne) demandesEntreDeuxEtapes()
        }
    }

    // ------------------------------------------------------- the link kept alive

    /** The rig's answers watched (silent since, next try): one per connection. */
    @Volatile var gardeCat = fr.f4ioz.satcombo.cat.GardeLiaisonCat(); private set
    /** What keeps the link alive for the connection made; null: not watched (simulated rigs, FT-817 pairs, TH-D72). */
    @Volatile internal var reprise: fr.f4ioz.satcombo.station.RepriseCat? = null; private set

    /**
     * When the rig last answered (PC clock, ms): what its dial and mode shown
     * are as old as. The simulated rigs and the pairs, not watched: now.
     */
    fun reponduCatMs(): Long {
        val e = _etat.value
        if (!e.catConnecte) return 0L
        if (e.catSimule) return System.currentTimeMillis()
        return when {
            e.catModele in ICOMS -> civ.derniereReponseMs
            e.catModele == "TS2000" -> paire.lienTs2000?.derniereReponseMs ?: 0L
            else -> System.currentTimeMillis()
        }
    }

    /** The link's watch runs on the PC's clock, the one the drivers date the rig's answers with (not [horloge], fixed in tests). */
    private val horlogeCat: () -> Long = System::currentTimeMillis

    /** The rig as named in the status line. */
    private fun nomPosteCat(): String = fr.f4ioz.satcombo.cat.BandesPoste.libelle(_etat.value.catModele)

    /** Is the port still there? Asked at most once a second (listing the ports is not free). */
    private fun portPresentCache(cle: String, port: Int): () -> Boolean {
        var vuMs = Long.MIN_VALUE / 2
        var present = true
        return {
            val t = horlogeCat()
            if (t - vuMs >= 1_000L || t < vuMs) { vuMs = t; present = runCatching { ports.liste().any { it.cle == cle && it.port == port } }.getOrDefault(true) }
            present
        }
    }

    /**
     * The watch for the rig connected: Icom on CI-V (USB or network) and
     * TS-2000. The read is a frequency read; reopening uses the very port it
     * was on (never another adapter), **always with RTS and DTR low** — the
     * Icom's manual connection raises them for its CI-V bridge, an
     * unattended reopening never does (a rig keyed by DTR/RTS must not go on
     * the air by itself); once back, the Doppler loop sets the rig up again.
     * None of it keys the transmitter.
     */
    private fun repriseCat(g: fr.f4ioz.satcombo.cat.GardeLiaisonCat): fr.f4ioz.satcombo.station.RepriseCat? {
        val e = _etat.value
        if (e.catSimule) return null
        val revient: suspend () -> Unit = {
            stationCat.relache()
            puissanceARelire = true
            modeLu = null
        }
        val usb = portCat
        // The manual connection raises RTS/DTR on an Icom's CI-V; the automatic one never does: a bridge that
        // needs them up stays silent, and says so.
        g.noteReouverture = if (e.catModele in ICOMS && !catParReseau)
            "reconnexion automatique sans lignes RTS/DTR : si le poste reste muet, le reconnecter à la main" else ""
        return when {
            e.catModele in ICOMS && catParReseau -> fr.f4ioz.satcombo.station.RepriseCat(g,
                reponduMs = { civ.derniereReponseMs },
                sonde = { civ.readFrequency() != null },
                // The session reconnects by itself (PosteIcomReseau): its being up stands for the port.
                portPresent = { icomReseau.session?.connecte == true },
                rouvre = null, repris = revient, horloge = horlogeCat)
            e.catModele in ICOMS && usb != null -> {
                val (cle, port, baud) = usb
                // Three writes in a row refused by the port: it was closed; the guard asks for its reopening at once.
                civ.surPortFerme = { g.portFerme(horlogeCat(), fr.f4ioz.satcombo.i18n.t("cat_port_ferme_note")) }
                fr.f4ioz.satcombo.station.RepriseCat(g,
                    reponduMs = { civ.derniereReponseMs },
                    sonde = { civ.readFrequency() != null },
                    portPresent = portPresentCache(cle, port),
                    // RTS and DTR low: an Icom with « USB SEND » on DTR or RTS would key on a line raised unattended.
                    rouvre = { rouvreCat { p -> civ.ouvrePort(p, baud, fr.f4ioz.satcombo.plateforme.Lignes.BASSES) } },
                    repris = revient, horloge = horlogeCat)
            }
            e.catModele == "TS2000" && usb != null -> {
                val (cle, port, baud) = usb
                val l = paire.lienTs2000 ?: return null
                l.surPortFerme = { g.portFerme(horlogeCat(), fr.f4ioz.satcombo.i18n.t("cat_port_ferme_note")) }
                fr.f4ioz.satcombo.station.RepriseCat(g,
                    reponduMs = { l.derniereReponseMs },
                    sonde = { l.commande("FA;") != null },
                    portPresent = portPresentCache(cle, port),
                    rouvre = { rouvreCat { p -> l.ouvrePort(p, baud) } },
                    repris = revient, horloge = horlogeCat)
            }
            else -> null
        }
    }

    /**
     * Opens the CAT's own port again (same adapter key, same port number),
     * under the connection's lock; false when it is not there, or is now an
     * interface named for another rig.
     */
    private suspend fun rouvreCat(ouvre: suspend (fr.f4ioz.satcombo.plateforme.PortSerie) -> Boolean): Boolean {
        val (cle, port, _) = portCat ?: return false
        return fil.withLock {
            if (!_etat.value.catConnecte) return@withLock false
            val p = ports.liste().firstOrNull { it.cle == cle && it.port == port } ?: return@withLock false
            if (fr.f4ioz.satcombo.cat.CatScan.nomAutrePoste(p.produit) && _etat.value.catModele in ICOMS) return@withLock false
            kotlinx.coroutines.withContext(Dispatchers.IO) { ouvre(p) }
        }
    }

    /** The link's words for the status line: silent, the guard's refusal, the rig's refusal (dated, recent only). */
    private fun etatLiaison() {
        val t = horlogeCat()
        val g = gardeCat
        val m = _etat.value.catModele
        val (rq, rms) = when {
            m in ICOMS -> civ.dernierRefus to civ.dernierRefusMs
            m == "TS2000" -> (paire.lienTs2000?.dernierRefus ?: "") to (paire.lienTs2000?.dernierRefusMs ?: 0L)
            else -> "" to 0L
        }
        if (rq.isNotBlank() && rms != g.dernierRefusMs) g.refus(rq, rms)
        val texte0 = g.message(t, nomPosteCat()).ifBlank {
            if (refusBandeTexte.isNotBlank() && t - refusBandeMs <= 30_000L) refusBandeTexte + " (" + fr.f4ioz.satcombo.cat.GardeLiaisonCat.ilYa(t - refusBandeMs) + ")"
            else g.messageRefus(t)
        }
        val muet = g.muet
        val boucle = stationCat.etat.value
        val incertaine = if (boucle.lectureIncertaine || boucle.modeIncertain) fr.f4ioz.satcombo.i18n.t("cat_lecture_incertaine") else ""
        val texte = if (incertaine.isBlank()) texte0 else if (texte0.isBlank()) incertaine else "$texte0 · $incertaine"
        if (_etat.value.catLiaison != texte || _etat.value.catMuet != muet) change { copy(catLiaison = texte, catMuet = muet) }
    }

    // ------------------------------------------------------- the rig's dial, its power, its PTT

    /** The simulated IC-9700 when that is the rig (the tests read it back). */
    @Volatile internal var posteSimule: Ic9700Sim? = null; private set

    /** The knob's steps on the rig's own dial (terrestrial SSB, nothing else driving it). */
    val accordDirect = fr.f4ioz.satcombo.station.AccordDirect()

    /**
     * Is the Doppler loop writing the rig now? The conditions of its round
     * ([StationCat.tour]): connected, a transmitter, the satellite up (or
     * « sous l'horizon »), not on hold (QO-100 holding the rig counts).
     */
    fun pilotageDoppler(): Boolean {
        val e = _etat.value
        if (!e.catConnecte || emetteurChoisi() == null || e.suivi == null) return false
        if ((e.position?.elevationDeg ?: -1.0) < 0.0 && !catSousHorizon) return false
        return !(e.maintienDoppler || qo100.etat.value.auPoste)
    }

    /** The knob on the rig's dial when the loop does not drive it: true when taken. */
    fun accordeDirect(dHz: Long): Boolean {
        if (!_etat.value.catConnecte || pilotageDoppler()) return false
        accordDirect.ajoute(dHz)
        return true
    }

    /** The RF power level to write (0..255) on the band that transmits, null: nothing to write. */
    @Volatile var puissanceAEcrire: Int? = null
    /** The level read last, and when (ms); null: not read. */
    @Volatile var puissanceLue: Int? = null; private set
    @Volatile var puissanceLueMs = 0L; private set
    /** Read again soon (the page opened its panel, a level written). */
    @Volatile var puissanceARelire = true

    /**
     * « Puissance max »: what the rig says it is set to (read only, [tourPoste]) against the limit of Réglages; every
     * way of transmitting asks [refusPuissance] ([EmissionPostePc]). See [fr.f4ioz.satcombo.station.GardePuissance].
     */
    val garde = fr.f4ioz.satcombo.station.GardePuissance(fr.f4ioz.satcombo.station.ReglagePuissance(stockage), horloge)
    /** « Ramener le poste à Y W » asked: done by the CAT loop, then this says how it went. */
    @Volatile private var puissanceRamener = false
    @Volatile var ramenerMsg = ""; private set
    private var puissanceTentativeMs = 0L

    /** Why the power forbids transmitting now (CAT connected only: no rig, nothing to check), or null. */
    fun refusPuissance(): String? = if (_etat.value.catConnecte) garde.refus() else null

    /** The rig whose power is watched: the one that transmits (a pair's TX side), "" when none. */
    private fun modelePuissance(): String {
        val m = _etat.value.catModele
        return when (m) {
            "PAIRE" -> fr.f4ioz.satcombo.cat.BandesPoste.modelePaire(choixCat?.txIc705 == true)
            "SIM" -> "IC9700"
            else -> m
        }
    }

    /**
     * The RIG's frequency on the band that TRANSMITS (its own Hz, converters applied), for an Icom's full power by band
     * (VHF 100 W, UHF 75 W): the uplink, never the downlink. With a satellite followed and the uplink unknown it is null
     * (« TX band unknown »): the guard then takes the highest full power, the unfavourable case. Terrestrial (no satellite
     * followed): the rig's dial is the TX.
     */
    private fun frequenceTxPoste(): Long? {
        bandeTxLue()?.let { return it }
        val ce = stationCat.etat.value
        return fr.f4ioz.satcombo.cat.PuissancePostes.frequenceTx(ce.monteeHz?.let { posteTxCat(it) }, _etat.value.let { it.suivi != null && !it.direct }, ce.descenteHz?.let { posteRxCat(it) })
    }

    /** The TX band's frequency read off the IC-9700 (rig Hz), with the time of the reading. */
    @Volatile private var bandeTxLueHz: Long? = null

    /** What the rig said about its TX band, while the IC-9700 is connected and the reading is fresh (3 periods). */
    fun bandeTxLue(): Long? =
        if (posteIc9700() && horloge() - puissanceLueMs < 3 * periodePuissance()) bandeTxLueHz else null

    // ------------------------------------------------------------ the rig read before a satellite transmission

    /** What the rig last said of the leg that transmits ([relisTx]), and the loop's arming count then: an arming since makes it void. */
    @Volatile private var txLu: fr.f4ioz.satcombo.station.GardeBandeTx.Lu? = null
    @Volatile private var txLuArmements = -1L
    private var armementsVus = -1L
    /** Loop rounds since a reading that deviates from the uplink: read again soon, not ten seconds later. */
    private var toursEcartTx = 0

    /** The reading the guard may use: none once the loop armed the rig again (what was read is no longer what it is set to). */
    fun etatTxLu(): fr.f4ioz.satcombo.station.GardeBandeTx.Lu? = txLu?.takeIf { txLuArmements == stationCat.armements }

    /**
     * What a transmission towards the satellite followed expects of the IC-9700 ([fr.f4ioz.satcombo.station.GardeBandeTx]):
     * the uplink the loop computed, on the rig's side of the converters, while the conditions of the loop's round hold
     * (a transmitter with an uplink the rig reaches, the satellite up or « sous l'horizon »), on hold or not. Null when
     * nothing is expected: no satellite, QO-100 or the EME holding the rig, a beacon, another rig.
     */
    fun attenduTx(): fr.f4ioz.satcombo.station.GardeBandeTx.Attendu? {
        val e = _etat.value
        if (!posteIc9700() || qo100.etat.value.auPoste || emeCible != null) return null
        // Direct mode: no satellite is transmitted to, whatever is followed on the map.
        if (e.direct) return null
        val sat = e.suivi ?: return null
        val t = emetteurChoisi() ?: return null
        if ((e.position?.elevationDeg ?: -1.0) < 0.0 && !catSousHorizon) return null
        val bas = t.uplinkLowHz?.takeIf { it > 0L } ?: return null
        val disposition = stationCat.dispositionPour(t)
        if (disposition == fr.f4ioz.satcombo.cat.DispositionSat.BEACON) return null
        val montee = stationCat.etat.value.monteeHz ?: return null
        val poste = posteTxCat(montee)
        if (!stationCat.atteignableParLePoste(poste)) return null
        return fr.f4ioz.satcombo.station.GardeBandeTx.Attendu(sat.name, poste, fr.f4ioz.satcombo.station.GardeBandeTx.tolerance(bas, t.uplinkHighHz),
            disposition == fr.f4ioz.satcombo.cat.DispositionSat.CROSS_BAND, e.maintienDoppler)
    }

    /** The guard's verdict now, from the loop's last reading: nothing is asked of the rig here (the PTT's path, FT4 on its half second). */
    fun verdictBandeTx(): fr.f4ioz.satcombo.station.GardeBandeTx.Verdict =
        fr.f4ioz.satcombo.station.GardeBandeTx.decide(attenduTx(), etatTxLu(), horloge())

    /**
     * The leg that transmits read off the rig (CAT loop only): its satellite mode, its power level, its frequency. A
     * reading that deviates from the uplink expected would refuse a transmission: the rig is asked a second time at
     * once, and believed only when it says the same.
     */
    private suspend fun relisTx() {
        val g = fr.f4ioz.satcombo.station.GardeBandeTx
        val a = runCatching { attenduTx() }.getOrNull()
        val n = stationCat.armements
        var e = civ.readEtatTx()
        var niveau = e.niveau
        var l = fr.f4ioz.satcombo.station.GardeBandeTx.Lu(e.satellite, e.split, e.txHz?.takeIf { it > 0 }, horloge())
        if (g.ecart(a, l) != null) {
            e = civ.readEtatTx()
            niveau = e.niveau ?: niveau
            val l2 = fr.f4ioz.satcombo.station.GardeBandeTx.Lu(e.satellite, e.split, e.txHz?.takeIf { it > 0 }, horloge())
            l = if (g.memeEtat(l, l2)) l2.copy(confirme = true) else l2
        }
        niveau?.let { puissanceLue = it }
        // The band that really transmits (SUB in satellite mode), read off the rig: not the dial (MAIN = receive).
        bandeTxLueHz = e.hz?.takeIf { it > 0 }
        puissanceLueMs = horloge()
        txLu = l; txLuArmements = n
        garde.note(niveau?.let { fr.f4ioz.satcombo.cat.PuissancePostes.deIcom(garde.modele, it, frequenceTxPoste()) })
    }

    /** « satellite followed, uplink unknown »: the TX band is not guessed. */
    private fun bandeTxInconnue(): Boolean = frequenceTxPoste() == null

    /** Asks to bring the rig's power down to the limit (the CAT loop does it, never a PTT). */
    fun ramenePuissance(): String? {
        val w = garde.cibleW() ?: return "aucune puissance max réglée"
        if (!_etat.value.catConnecte) return "poste non connecté"
        if (!fr.f4ioz.satcombo.cat.PuissancePostes.lisible(modelePuissance())) return "ce poste ne peut pas être réglé par la CAT"
        ramenerMsg = ""; puissanceARelire = true
        if (posteIc9700()) {
            // The IC-9700's level goes through the panel's own writer (read back by the loop).
            val n = fr.f4ioz.satcombo.cat.PuissancePostes.niveauIcom(modelePuissance(), w, frequenceTxPoste()) ?: return "bande inconnue : puissance non réglée"
            puissanceAEcrire = n
            ramenerMsg = "poste ramené à " + fr.f4ioz.satcombo.cat.PuissancePostes.texteW(w, false) + " au plus (demandé)"
        } else puissanceRamener = true
        return null
    }

    /** The CAT connected through the rig's network server (not its USB cable): set at connection. */
    @Volatile var catParReseau = false; private set

    /** The IC-9700 on CI-V (USB, network or simulated): what the TX panel drives. */
    fun posteIc9700(): Boolean = _etat.value.let { it.catConnecte && it.catModele == "IC9700" }

    /** A receive tuning waiting for the CAT loop, and who waits for its answer (null: done, else why not). */
    private class AccordAttente(val d: AccordPostePc.Demande, val fait: kotlinx.coroutines.CompletableDeferred<Result<org.json.JSONObject>>)
    private val accordsPoste = java.util.concurrent.ConcurrentLinkedQueue<AccordAttente>()

    /**
     * A receive tuning of the IC-9700 asked by another program on this PC
     * (`POST /api/cat/accord`): applied by the CAT loop between two Doppler
     * rounds (never in the middle of one), the rig read back; the answer
     * (what the rig shows now), or why not. Refused while the Doppler loop
     * drives the rig, while it transmits, and on SUB in satellite mode (SUB
     * is the uplink there). Keys nothing, never turns satellite mode on.
     * Whoever calls it checks first that no pass is near (SatMe-PC's route does).
     */
    suspend fun accordePoste(d: AccordPostePc.Demande): Result<org.json.JSONObject> {
        refusAccord()?.let { return Result.failure(IllegalStateException(it)) }
        val a = AccordAttente(d, kotlinx.coroutines.CompletableDeferred())
        accordsPoste += a
        return kotlinx.coroutines.withTimeoutOrNull(5_000L) { a.fait.await() }
            ?: run { accordsPoste.remove(a); Result.failure(IllegalStateException("le poste n'a pas répondu à temps : rien d'accordé")) }
    }

    /** Why the rig may not be tuned for another program now, null when it may. */
    private fun refusAccord(): String? = when {
        !posteIc9700() -> "l'IC-9700 n'est pas connecté en CAT dans SatMe-PC"
        _etat.value.catMuet -> "l'IC-9700 ne répond plus à SatMe-PC"
        pilotageDoppler() -> "SatMe-PC pilote le poste (Doppler de ${_etat.value.suivi?.name ?: "satellite"})"
        qo100.etat.value.auPoste -> "QO-100 tient le poste dans SatMe-PC"
        runCatching { posteEmet() }.getOrDefault(true) -> "SatMe-PC émet avec le poste"
        else -> null
    }

    /**
     * The manual dial of the « Poste » tab ([CadranPostePc]): a receive tuning asked by the operator. The IC-9700 goes through
     * [accordePoste] (MAIN or SUB, the same refusals); another rig's receive side is written by the CAT loop between two rounds
     * and read back. Never while the Doppler loop drives the rig, QO-100 holds it or it is keyed. Keys nothing.
     */
    suspend fun regleCadran(d: AccordPostePc.Demande): Result<org.json.JSONObject> {
        if (posteIc9700()) return accordePoste(d)
        refusCadran()?.let { return Result.failure(IllegalStateException(it)) }
        return entreDeuxTours { runCatching { appliqueCadran(d) } }
            ?: Result.failure(IllegalStateException("le poste n'a pas répondu à temps : rien de réglé"))
    }

    private fun refusCadran(): String? = when {
        !_etat.value.catConnecte -> "poste non connecté"
        _etat.value.catMuet -> "le poste ne répond plus à SatMe-PC"
        pilotageDoppler() -> "SatMe-PC pilote le poste (Doppler de ${_etat.value.suivi?.name ?: "satellite"})"
        qo100.etat.value.auPoste -> "QO-100 tient le poste dans SatMe-PC"
        runCatching { posteEmet() }.getOrDefault(true) -> "SatMe-PC émet avec le poste"
        else -> null
    }

    /** The receive side of a rig other than the IC-9700 (CAT loop only): frequency, mode, read back. */
    private suspend fun appliqueCadran(d: AccordPostePc.Demande): org.json.JSONObject {
        refusCadran()?.let { error(it) }
        val enPaire = _etat.value.catModele in PAIRES
        // Keyed (by hand, VOX, another program): a frequency or mode written now would move the transmission.
        if (enPaire) {
            if (listOf(paire.rx, paire.tx).any { it.isOpen && it.isTransmitting() == true }) error("le poste émet : rien de réglé")
        } else when (civ.isTransmitting()) {
            null -> error("le poste ne dit pas s'il émet : rien de réglé")
            true -> error("le poste émet : rien de réglé")
            false -> {}
        }
        val poste: PosteCat = if (enPaire) postePaire else posteCiv
        // From here the rig is touched: SatMe sets it up again for its next pass (bands, modes).
        stationCat.oublieArmement()
        poste.oublieBandes()
        modeLu = null
        d.hz?.let { poste.ecrisDescente(it) }
        d.mode?.let { m ->
            if (enPaire) { if (!paire.rx.setMode(m.nom)) error("le poste refuse le mode ${m.nom}") }
            else poste.ecrisMode(m.civ, m.donnees)
        }
        val f = poste.lisDescente(false)
        if (d.hz != null && f != null && Math.abs(f - d.hz) > 10L) error("le poste est resté sur $f Hz : ${d.hz} Hz refusé")
        val mo = if (enPaire) d.mode?.nom else poste.lisMode()?.let { fr.f4ioz.satcombo.cat.CatDecode.civModeName(it) + (if (poste.donneesPossibles && poste.lisDonnees() == true) "-D" else "") }
        return org.json.JSONObject().put("ok", true).put("bande", "MAIN").put("satellite", false)
            .put("hz", f ?: org.json.JSONObject.NULL).put("mode", mo ?: org.json.JSONObject.NULL)
    }

    /** The tunings waiting, applied one after the other (CAT loop only). */
    private suspend fun accordsEnAttente() {
        while (true) {
            val a = accordsPoste.poll() ?: return
            a.fait.complete(runCatching { appliqueAccord(a.d) })
        }
    }

    private suspend fun appliqueAccord(d: AccordPostePc.Demande): org.json.JSONObject {
        refusAccord()?.let { error(it) }
        // Keyed (by hand, VOX, another program): a frequency or mode written now would move the transmission.
        when (civ.isTransmitting()) {
            null -> error("l'IC-9700 ne dit pas s'il émet : rien d'accordé")
            true -> error("l'IC-9700 émet : rien d'accordé")
            false -> {}
        }
        val sat = civ.readSatelliteMode() ?: error("l'IC-9700 ne dit pas s'il est en mode satellite : rien d'accordé")
        if (sat && d.sub) error("l'IC-9700 est en mode satellite : SUB y est la montée (l'émission) ; seule MAIN (réception) s'accorde")
        // From here the rig is touched: SatMe sets it up again for its next pass (satellite mode, bands, modes).
        stationCat.oublieArmement()
        civ.forgetBands()
        modeLu = null
        try {
            if (!civ.selectMainSub(d.sub)) error("l'IC-9700 refuse de passer sur ${if (d.sub) "SUB" else "MAIN"}")
            d.hz?.let { if (!civ.setFrequency(it)) error("l'IC-9700 refuse ${it} Hz sur ${if (d.sub) "SUB" else "MAIN"} (bande déjà prise par l'autre côté ?)") }
            d.mode?.let { m ->
                if (!civ.setMode(m.civ)) error("l'IC-9700 refuse le mode ${m.nom}")
                if (civ.modele.donnees && (m.donnees || m.civ in fr.f4ioz.satcombo.cat.CivController.MODES_DONNEES))
                    if (!civ.setDataMode(m.donnees)) error("l'IC-9700 refuse le mode données de ${m.nom}")
            }
            val f = civ.readFrequency()
            val mo = civ.readMode()
            val dd = if (civ.modele.donnees) civ.readDataMode() else null
            return org.json.JSONObject().put("ok", true).put("bande", if (d.sub) "SUB" else "MAIN").put("satellite", sat)
                .put("hz", f ?: org.json.JSONObject.NULL)
                .put("mode", mo?.let { fr.f4ioz.satcombo.cat.CatDecode.civModeName(it) + (if (dd == true) "-D" else "") } ?: org.json.JSONObject.NULL)
        } finally {
            // The operator's dial (and SatMe's reads) back on MAIN.
            if (d.sub) runCatching { civ.selectMainSub(false) }
            // The leg that transmits may have moved: what the guard before a transmission knows is read again now.
            runCatching { relisTx() }
        }
    }

    /**
     * A gesture of the manual dial on the IC-9700's two receivers ([CadranPostePc], [ManoeuvrePoste]): its state read, satellite
     * mode left or taken again, MAIN and SUB exchanged (07 B0), or the other receiver moved to the free band. Done by the
     * CAT loop between two rounds, both receivers read back. Each one changes which VFO would transmit, so: on the
     * operator's click only, with the refusals of [accordePoste] (never while the Doppler loop drives the rig, QO-100
     * holds it or it is keyed). Keys nothing, touches neither power nor tone; the arming is forgotten, so the loop sets
     * the rig up again (satellite mode, bands, modes) as soon as it drives.
     */
    suspend fun manoeuvreCadran(m: ManoeuvrePoste): Result<org.json.JSONObject> {
        refusAccord()?.let { return Result.failure(IllegalStateException(it)) }
        return entreDeuxTours(8_000L) { runCatching { appliqueManoeuvre(m) } }
            ?: Result.failure(IllegalStateException("le poste n'a pas répondu à temps : regarde le poste avant de recommencer"))
    }

    private class Recepteur(val hz: Long?, val mode: Int?, val donnees: Boolean?)

    /** The band selected now, read: frequency, mode, data flag. */
    private suspend fun lisRecepteur(): Recepteur {
        val m = civ.readMode()
        return Recepteur(civ.readFrequency(), m, if (m != null && civ.modele.donnees) civ.readDataMode() else null)
    }

    /** MAIN then SUB read (SUB selected for its reading, MAIN again after). */
    private suspend fun lisDeuxRecepteurs(): Pair<Recepteur, Recepteur> {
        civ.selectMainSub(false)
        val main = lisRecepteur()
        civ.selectMainSub(true)
        val sub = try { lisRecepteur() } finally { civ.selectMainSub(false) }
        return main to sub
    }

    private fun jsonRecepteur(r: Recepteur) = org.json.JSONObject().put("hz", r.hz ?: org.json.JSONObject.NULL)
        .put("mode", r.mode?.let { fr.f4ioz.satcombo.cat.CatDecode.civModeName(it) + (if (r.donnees == true) "-D" else "") } ?: org.json.JSONObject.NULL)

    private suspend fun ecrisMode(mode: Int?, donnees: Boolean?) {
        mode ?: return
        if (!civ.setMode(mode)) return
        if (civ.modele.donnees && (donnees == true || mode in fr.f4ioz.satcombo.cat.CivController.MODES_DONNEES)) civ.setDataMode(donnees == true)
    }

    private suspend fun appliqueManoeuvre(m: ManoeuvrePoste): org.json.JSONObject {
        refusAccord()?.let { error(it) }
        // Keyed (by hand, VOX, another program): never while it transmits.
        when (civ.isTransmitting()) {
            null -> error("l'IC-9700 ne dit pas s'il émet : rien de changé")
            true -> error("l'IC-9700 émet : rien de changé")
            false -> {}
        }
        var sat = civ.readSatelliteMode() ?: error("l'IC-9700 ne dit pas s'il est en mode satellite : rien de changé")
        val bandes = fr.f4ioz.satcombo.cat.BandPlan.Band.entries.filter { it != fr.f4ioz.satcombo.cat.BandPlan.Band.AUTRE }
        fun code(b: fr.f4ioz.satcombo.cat.BandPlan.Band) = bandes.indexOf(b) + 1
        fun nom(sub: Boolean) = if (sub) "SUB" else "MAIN"
        val presentes = org.json.JSONArray()
        try {
            when (m.quoi) {
                ManoeuvrePoste.Quoi.ETAT -> {
                    // The bands the rig confirms it has: those whose own register answers a frequency of that band. Reads only.
                    for (b in bandes) if (civ.lisRegistreBande(code(b))?.let { fr.f4ioz.satcombo.cat.BandPlan.band(it.hz) == b } == true) presentes.put(b.name)
                }
                ManoeuvrePoste.Quoi.SATELLITE -> {
                    stationCat.oublieArmement(); civ.forgetBands(); modeLu = null
                    if (!civ.setSatelliteMode(m.on)) error("l'IC-9700 refuse de ${if (m.on) "passer en" else "quitter le"} mode satellite")
                    sat = civ.readSatelliteMode() ?: error("l'IC-9700 ne dit plus s'il est en mode satellite : regarde le poste")
                    if (sat != m.on) error("l'IC-9700 est resté ${if (sat) "en" else "hors du"} mode satellite")
                }
                ManoeuvrePoste.Quoi.ECHANGE -> {
                    val (main, sub) = lisDeuxRecepteurs()
                    stationCat.oublieArmement(); civ.forgetBands(); modeLu = null
                    if (!civ.echangeMainSub()) error("l'IC-9700 refuse l'échange MAIN ⇄ SUB : rien de changé")
                    civ.selectMainSub(false)
                    val f = civ.readFrequency()
                    if (f != null && main.hz != null && sub.hz != null && fr.f4ioz.satcombo.cat.BandPlan.band(f) != fr.f4ioz.satcombo.cat.BandPlan.band(sub.hz))
                        error("l'IC-9700 a pris l'échange mais MAIN est resté sur $f Hz : rien n'a bougé")
                }
                ManoeuvrePoste.Quoi.DETOUR -> {
                    val cible = m.bande ?: error("bande à libérer inconnue")
                    if (sat) error("l'IC-9700 est en mode satellite : SUB y est la montée (l'émission), il ne se déplace pas d'ici ; échange MAIN ⇄ SUB, ou quitte le mode satellite")
                    val (main, sub) = lisDeuxRecepteurs()
                    val moi = if (m.sub) sub else main
                    val autre = if (m.sub) main else sub
                    val hzAutre = autre.hz ?: error("l'IC-9700 ne dit pas la fréquence de ${nom(!m.sub)} : rien de changé")
                    val hzMoi = moi.hz ?: error("l'IC-9700 ne dit pas la fréquence de ${nom(m.sub)} : rien de changé")
                    if (fr.f4ioz.satcombo.cat.BandPlan.band(hzAutre) != cible) error("${nom(!m.sub)} ne tient pas cette bande : rien à libérer")
                    val libre = bandes.firstOrNull { it != cible && it != fr.f4ioz.satcombo.cat.BandPlan.band(hzMoi) } ?: error("pas de bande libre")
                    // Where the other receiver goes: what the rig itself keeps for that band, which also proves the band is there.
                    val reg = civ.lisRegistreBande(code(libre))?.takeIf { fr.f4ioz.satcombo.cat.BandPlan.band(it.hz) == libre }
                        ?: error("l'IC-9700 ne confirme pas sa troisième bande (registre de bande muet) : échange MAIN ⇄ SUB seulement")
                    stationCat.oublieArmement(); civ.forgetBands(); modeLu = null
                    if (!civ.selectMainSub(!m.sub)) error("l'IC-9700 refuse de passer sur ${nom(!m.sub)}")
                    if (!civ.setFrequency(reg.hz)) error("l'IC-9700 refuse ${reg.hz} Hz sur ${nom(!m.sub)} : rien de changé")
                    ecrisMode(reg.mode, reg.donnees)
                    // The band is free: this receiver takes it where the other one just was (the rig's own last word on that band).
                    if (!civ.selectMainSub(m.sub)) error("l'IC-9700 refuse de passer sur ${nom(m.sub)} (${nom(!m.sub)} est déjà déplacé)")
                    if (!civ.setFrequency(hzAutre)) error("l'IC-9700 refuse $hzAutre Hz sur ${nom(m.sub)} (${nom(!m.sub)} est déjà déplacé)")
                    ecrisMode(autre.mode, autre.donnees)
                }
            }
            val (main, sub) = lisDeuxRecepteurs()
            return org.json.JSONObject().put("ok", true).put("satellite", sat).put("main", jsonRecepteur(main)).put("sub", jsonRecepteur(sub)).put("presentes", presentes)
        } finally {
            // The operator's dial (and SatMe's reads) back on MAIN.
            runCatching { civ.selectMainSub(false) }
            // Which receiver would transmit changed: what the guard before a transmission knows is read again now.
            if (m.quoi != ManoeuvrePoste.Quoi.ETAT) runCatching { relisTx() }
        }
    }

    // ------------------------------------------------------------ EME: the Moon's Doppler on the rig (split, never while keyed)

    /** The frequencies the EME tab wants (RX on VFO A, TX on VFO B, Hz): null when nothing is asked. Written by the CAT loop only. */
    @Volatile var emeCible: Pair<Long, Long>? = null
    @Volatile var emeEtat: String = ""
    @Volatile var emeAppliquee: Pair<Long, Long>? = null
    private var emeInit = false

    private suspend fun emeTour() {
        val c = emeCible ?: run { emeInit = false; emeAppliquee = null; return }
        val refus = refusAccord()
        if (refus != null) { emeEtat = refus; emeInit = false; return }
        // Keyed (by SatMe, by hand, VOX): a frequency written now would move the transmission.
        when (civ.isTransmitting()) {
            null -> { emeEtat = "le poste ne dit pas s'il émet : fréquences non touchées"; return }
            true -> { emeEtat = "le poste émet : fréquences non touchées"; return }
            false -> {}
        }
        val a = emeAppliquee
        if (emeInit && a != null && Math.abs(a.first - c.first) < 2 && Math.abs(a.second - c.second) < 2) { emeEtat = ""; return }
        if (!emeInit) {
            // Once: out of the satellite mode, split on (A receives, B sends).
            stationCat.oublieArmement(); civ.forgetBands()
            civ.setSatelliteMode(false); civ.setSplitOn(true)
            emeInit = true
            txLu = null; puissanceARelire = true
        }
        civ.setSplitPair(c.first, c.second)
        emeAppliquee = c; emeEtat = ""
    }

    private suspend fun tourPoste() {
        accordsEnAttente()
        runCatching { emeTour() }.onFailure { emeEtat = it.message ?: "erreur" }
        val poste: PosteCat = if (_etat.value.catModele in PAIRES) postePaire else posteCiv
        if (accordDirect.attente != 0L) {
            if (pilotageDoppler()) accordDirect.applique({ null }, {})
            else accordDirect.applique({ poste.lisDescente(false) }, { poste.ecrisDescente(it) })
        }
        garde.modele = modelePuissance()
        garde.bande = fr.f4ioz.satcombo.cat.PuissancePostes.nomBande(frequenceTxPoste())
        tourPuissance(poste)
        if (!posteIc9700()) return
        puissanceAEcrire?.let { v ->
            puissanceAEcrire = null
            if (civ.setRfPowerTx(v)) { puissanceLue = v; puissanceLueMs = horloge(); puissanceARelire = true }
        }
        // The periodic read selects SUB: not during the calm that follows a dial gesture (an explicit read, before a key-down or a setting, goes on).
        // The loop armed the rig again (satellite mode, bands): what was read before says nothing of it, read again now.
        stationCat.armements.let { if (it != armementsVus) { armementsVus = it; txLu = null; puissanceARelire = true } }
        // A reading that deviates from the uplink (it refuses the transmissions): read again within two seconds, so a rig put right is seen at once.
        if (fr.f4ioz.satcombo.station.GardeBandeTx.ecart(runCatching { attenduTx() }.getOrNull(), etatTxLu()) != null && !stationCat.calmeActif()) toursEcartTx++ else toursEcartTx = 0
        if (puissanceARelire || toursEcartTx >= TOURS_RELECTURE_ECART || (horloge() - puissanceLueMs > periodePuissance() && !stationCat.calmeActif())) {
            puissanceARelire = false; toursEcartTx = 0
            relisTx()
        }
    }

    /** Reads again every 10 s, every 5 s under a limit (an over-limit rig is seen within seconds, keyed or not). */
    private fun periodePuissance(): Long = if (garde.limite() != null) 5_000L else 10_000L

    /**
     * The power of the rigs other than the IC-9700 (the IC-9700 is read just below, with the panel's own level): read only,
     * slowly, never while SatMe keys. A rig whose CAT cannot say ([fr.f4ioz.satcombo.cat.PuissancePostes.NON_LISIBLE]) is not asked.
     * « Ramener » writes the power setting (never a PTT), read back.
     */
    private suspend fun tourPuissance(poste: PosteCat) {
        val m = garde.modele
        if (m.isBlank() || posteIc9700() || !fr.f4ioz.satcombo.cat.PuissancePostes.lisible(m)) return
        val hz = frequenceTxPoste()
        if (puissanceRamener) {
            puissanceRamener = false
            val w = garde.cibleW()
            ramenerMsg = if (w == null) "" else if (runCatching { poste.ramenePuissance(w, hz) }.getOrDefault(false)) "poste ramené à " + fr.f4ioz.satcombo.cat.PuissancePostes.texteW(w, false) + " au plus"
                else "le poste n'a pas pu être ramené à " + fr.f4ioz.satcombo.cat.PuissancePostes.texteW(w, false) + " (réglage refusé ou trop bas pour ce poste)"
            puissanceARelire = true
        }
        val t = horloge()
        if (!puissanceARelire && t - puissanceTentativeMs < periodePuissance()) return
        if (runCatching { posteEmet() }.getOrDefault(false)) return
        puissanceARelire = false
        puissanceTentativeMs = t
        garde.note(runCatching { poste.lisPuissance(hz) }.getOrNull())
    }

    /** Keys or unkeys the IC-9700 (CI-V 1C 00 01/00, behind the network link's guard); true when it took it. */
    suspend fun pttPoste(on: Boolean): Boolean = if (_etat.value.catModele in ICOMS && _etat.value.catConnecte) civ.setTransmit(on) else false

    /**
     * CW by the rig's own keyer (CI-V 17), USB only: why it cannot be used now (null: it can). Never on the network link
     * (refused there anyway), never on the simulated rig (nothing real to key), only the IC-9700.
     */
    fun refusCwPoste(): String? {
        val e = _etat.value
        return when {
            !e.catConnecte -> "poste non connecté (Réglages › Poste)"
            e.catSimule -> "poste simulé : pas de vraie manipulation"
            catParReseau -> "CW par CI-V 17 : liaison USB seulement (refusée par le réseau)"
            e.catModele != "IC9700" -> "CW par le poste : IC-9700 seulement"
            else -> null
        }
    }

    /** Until when (PC clock, ms) the rig's settings are held for its CW text; 0 = not held. A hold never outlives its limit. */
    @Volatile private var dopplerTenuJusquaMs = 0L

    /**
     * The rig's CW text is going out: the CAT loop goes on with the Doppler (frequencies) but writes no setting that would
     * cut the text (arming, mode put back), see [fr.f4ioz.satcombo.station.MondeCat.texteCwEnCours].
     */
    fun texteCwTenu(): Boolean { val j = dopplerTenuJusquaMs; return j != 0L && horlogeCat() < j }

    /**
     * Holds ([on]) or gives back the rig's settings around its CW text (the Doppler frequencies go on). The hold carries a
     * limit ([limiteMs]) so that a caller that never comes back to release it cannot hold them for good.
     */
    fun tientDopplerPourTexteCw(on: Boolean, limiteMs: Long = 200_000L) {
        dopplerTenuJusquaMs = if (on) horlogeCat() + limiteMs else 0L
    }

    /**
     * One CW message (30 characters at most) keyed by the rig; the speed first. True when the rig took them. Called only by
     * the CW emission's guards.
     *
     * The speed and the text go together **between two Doppler rounds** ([entreDeuxTours]), never inside one: a round on the
     * IC-9700 selects SUB to write the uplink (07 D1 … 07 D0), and a frame of ours slipped in there would land on the band
     * the round left selected. Not taken within [DELAI_TEXTE_CW_MS] (rig silent, loop stuck): refused, and dropped from the
     * queue — never sent late, where an immediate STOP would clip it.
     */
    suspend fun cwPosteEnvoie(texte: String, wpm: Int?): Boolean {
        if (refusCwPoste() != null) return false
        return texteCwEntreDeuxTours(texte, wpm)
    }

    /** The frames of [cwPosteEnvoie], its guards passed: only it calls this (and the tests, on a simulated rig). */
    internal suspend fun texteCwEntreDeuxTours(texte: String, wpm: Int?): Boolean =
        entreDeuxTours(DELAI_TEXTE_CW_MS) {
            // The speed only when the rig's keyer is enabled here and it is not the one already written on this connection
            // ([VitesseManipPoste]): never refreshed by the clock, so the rig's own knob is not overruled between two messages.
            if (wpm != null && fr.f4ioz.satcombo.cw.emission.VitesseManipPoste.aEcrire(cwManipActif(), wpm, vitesseCwEcrite))
                vitesseCwEcrite = if (civ.reglevitesseCw(wpm)) fr.f4ioz.satcombo.cw.emission.RegleCw.wpm(wpm) else null
            civ.envoieMessageCw(texte)
        } == true

    /** The CW speed SatMe wrote last ([texteCwEntreDeuxTours], [poseVitesseCwAuPoste]); forgotten on each connection. */
    @Volatile private var vitesseCwEcrite: Int? = null

    /** Whether the rig's own keyer is enabled here (the CW tab's box), and the speed chosen (WPM): set by the CW emission. */
    @Volatile var cwManipActif: () -> Boolean = { true }
    @Volatile var cwVitesseVoulue: () -> Int = { fr.f4ioz.satcombo.cw.emission.RegleCw.WPM_DEFAUT }

    /**
     * The keyer's speed brought to the rig, between two rounds: at the connection, and when the operator changes the speed or
     * enables the keyer — and only then ([VitesseManipPoste]). Nothing when the keyer is not enabled, the speed is already the
     * rig's, the rig cannot be keyed from here ([refusCwPoste]) or a text is going out. A setting: it keys nothing.
     */
    suspend fun poseVitesseCwAuPoste(): Boolean {
        if (refusCwPoste() != null || texteCwTenu()) return false
        return vitesseCwAuPosteDedans()
    }

    /** The write of [poseVitesseCwAuPoste], its guards passed (the tests, on a simulated rig, come here). */
    internal suspend fun vitesseCwAuPosteDedans(): Boolean {
        val v = cwVitesseVoulue()
        if (!fr.f4ioz.satcombo.cw.emission.VitesseManipPoste.aEcrire(cwManipActif(), v, vitesseCwEcrite)) return false
        return entreDeuxTours(DELAI_TEXTE_CW_MS) {
            if (civ.reglevitesseCw(v)) { vitesseCwEcrite = fr.f4ioz.satcombo.cw.emission.RegleCw.wpm(v); true } else false
        } == true
    }

    /** STOP: the rig's CW message cut, then the PTT released. Always tried, never refused. */
    suspend fun cwPosteArrete() {
        try {
            if (_etat.value.catModele !in ICOMS || !_etat.value.catConnecte || _etat.value.catSimule) return
            runCatching { civ.arreteMessageCw() }
            runCatching { civ.setTransmit(false) }
        } finally {
            // After the stop, never before: no Doppler write may land between the two. Given back whatever happened.
            tientDopplerPourTexteCw(false)
        }
    }

    // ------------------------------------------------------------ CW by the rig's keyer: the break-in, the uplink's mode

    /** The satellites (catalogue numbers; 0: none followed) whose uplink the operator put in CW and has not taken back. This session's. */
    private val monteeCwPour = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    /** The uplink's mode read just before each of those switches (a CI-V byte): what is put back when no transponder says better. */
    private val modeMonteeAvant = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    private fun cleMonteeCw(): Int = _etat.value.suivi?.catalogNumber ?: 0

    /** The uplink is held in CW for the satellite followed now (the Doppler loop's armings write CW there, see [MondeCat.monteeCw]). */
    fun monteeCwTenue(): Boolean = cleMonteeCw() in monteeCwPour

    /** A change of satellite: no uplink stays held in CW (the hold was for the satellite left; it never survives to another pass of another one). */
    private fun rendMonteesCw() { monteeCwPour.clear(); modeMonteeAvant.clear() }

    /**
     * Why SatMe-PC neither reads nor sets this rig's break-in (null: it does). Icom rigs whose manual documents `16 47` with
     * off/semi/full ([fr.f4ioz.satcombo.cat.ModeleIcom.breakIn]); the others are said « non piloté », never guessed.
     */
    fun refusBreakIn(): String? {
        val e = _etat.value
        return when {
            !e.catConnecte -> "poste non connecté"
            e.catModele !in ICOMS -> "non piloté pour ce poste"
            !civ.modele.breakIn -> "non piloté pour ce poste (" + civ.modele.libelle + " : pas de break-in semi/full par CI-V dans son manuel)"
            else -> null
        }
    }

    /** Why a setting of the rig (break-in, uplink mode) cannot be written now, null when it can. */
    private fun refusReglageCw(): String? = refusBreakIn() ?: when {
        catParReseau -> "réglage par la liaison USB seulement (pas par le réseau)"
        runCatching { posteEmet() }.getOrDefault(true) -> "le poste émet : pas de réglage maintenant"
        else -> null
    }

    /** A few frames for the rig waiting for the CAT loop, and who waits for their result. */
    private class DemandeCat(val bloc: suspend () -> Any?, val fait: kotlinx.coroutines.CompletableDeferred<Any?>) { @Volatile var abandonnee = false }
    private val demandesCat = java.util.concurrent.ConcurrentLinkedQueue<DemandeCat>()

    /**
     * Runs [bloc] in the CAT loop **between two Doppler rounds**, never in the middle of one: a sequence that selects the
     * transmit band (07 D1 … 07 D0) must not be crossed by the loop's own reads and writes, which would then land on the
     * wrong band. Null when the loop did not take it in time (rig silent, not connected).
     */
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> entreDeuxTours(delaiMs: Long = 4_000L, bloc: suspend () -> T): T? {
        if (!_etat.value.catConnecte) return null
        val d = DemandeCat(bloc, kotlinx.coroutines.CompletableDeferred())
        demandesCat += d
        reveilCat.trySend(Unit)
        return kotlinx.coroutines.withTimeoutOrNull(delaiMs) { d.fait.await() }.also { if (it == null) { d.abandonnee = true; demandesCat.remove(d) } } as T?
    }

    /**
     * The functions page's turn on the rig's line ([FonctionsPostePc]): [bloc] (blocking reads and writes of the function tables) runs between
     * two rounds of the CAT loop, which stays the line's one owner. Null when the loop did not take it in time or [bloc] failed.
     */
    fun <T : Any> tourSurLaLigne(delaiMs: Long = 12_000L, bloc: () -> T): T? =
        kotlinx.coroutines.runBlocking { entreDeuxTours(delaiMs) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { bloc() } } }

    /** The Icom's CI-V controller and the TS-2000's line, for the function tables ([FonctionsPostePc]); only used inside [tourSurLaLigne]. */
    internal val civCat: CivController get() = civ
    internal fun lienTs2000Cat(): fr.f4ioz.satcombo.cat.Ts2000Lien? = paire.lienTs2000
    /** The frequency of the band that transmits (rig Hz), null when unknown: for the power ceiling of the functions. */
    fun frequenceTxFonctions(): Long? = frequenceTxPoste()

    /** The sequences waiting, one after the other (CAT loop only). */
    private suspend fun demandesCatEnAttente() {
        while (true) {
            val d = demandesCat.poll() ?: return
            // Whoever waited gave up (timed out): not run late, a CW text then an immediate stop would be clipped.
            if (d.abandonnee) { d.fait.cancel(); continue }
            d.fait.complete(runCatching { d.bloc() }.getOrNull())
        }
    }

    /** The mode and the break-in of the leg that transmits, read now (null: this rig is not read, see [refusBreakIn], or did not answer in time). */
    suspend fun cwPosteLis(): fr.f4ioz.satcombo.cat.CivController.EtatCwTx? =
        if (refusBreakIn() != null) null else entreDeuxTours { civ.readEtatCwTx() }

    /** Sets the break-in (0 off, 1 semi, 2 full) and reads it back: (taken by the rig, what it says after). Called on a gesture, or by the CW emission around one message. */
    suspend fun cwPosteBreakIn(n: Int): Pair<Boolean, Int?> {
        if (refusBreakIn() != null || catParReseau) return false to null
        return entreDeuxTours { civ.setBreakInTx(n) } ?: (false to null)
    }

    /**
     * **The operator's gesture**: the uplink in CW ([on]), held for the satellite followed until he takes it back (off: the
     * transponder's mode again, or the mode read before the switch). Only the leg that transmits is written — SUB in
     * satellite mode — the receive side keeps its mode. Null when done, else why not.
     */
    suspend fun cwPosteMonteeCw(on: Boolean): String? {
        refusReglageCw()?.let { return it }
        val r = entreDeuxTours { monteeCwDansLaBoucle(on) ?: "" } ?: return "le poste n'a pas répondu à temps : rien de changé"
        return r.ifEmpty { null }
    }

    private suspend fun monteeCwDansLaBoucle(on: Boolean): String? {
        val cle = cleMonteeCw()
        if (on) {
            val avant = civ.readEtatCwTx().mode
            val (ok, relu) = civ.setModeTx(0x03)
            if (!ok || (relu != null && relu != 0x03)) return "le poste a refusé le mode CW sur la voie d'émission"
            if (avant != null && avant != 0x03 && avant != 0x07) modeMonteeAvant[cle] = avant
            monteeCwPour += cle
            return null
        }
        monteeCwPour -= cle
        // While the loop drives the rig: the transponder's mode; else (nothing followed, satellite below the horizon) the mode read before the switch.
        val voulu = if (pilotageDoppler()) stationCat.modeMonteeVoulu() else null
        val civMode = voulu?.civ ?: modeMonteeAvant.remove(cle) ?: 0x01
        val (ok, _) = civ.setModeTx(civMode, voulu?.donnees == true)
        return if (ok) null else "le poste a refusé de remettre le mode de la voie d'émission"
    }

    // ------------------------------------------------------------ FT8/FT4 started: the rig out of CW (the operator's last gesture)

    /** What was said on the FT8/FT4 tab about the rig's mode when the operator last started it, and when (PC clock, ms). */
    @Volatile private var avisModeFt: Pair<String, Boolean>? = null
    @Volatile private var avisModeFtMs = Long.MIN_VALUE / 2

    private fun nomModePoste(m: fr.f4ioz.satcombo.cat.ModePoste): String = fr.f4ioz.satcombo.cat.CatDecode.civModeName(m.civ) + (if (m.donnees) "-D" else "")

    /** The downlink's mode of the transponder followed, when it is a linear one (USB or LSB), else null (FM, a CW beacon, nothing followed). */
    private fun descenteLineaire(): fr.f4ioz.satcombo.cat.ModePoste? =
        stationCat.modeDescenteVoulu()?.takeIf { it.civ == 0x00 || it.civ == 0x01 }

    /** The transponder's modes said for the page: « USB », or « USB (montée en LSB) » on an inverting one. */
    private fun texteVoulu(): String {
        val d = descenteLineaire() ?: return "USB"
        val m = stationCat.modeMonteeVoulu()?.takeIf { !monteeCwTenue() && it.civ != d.civ }
        return nomModePoste(d) + (m?.let { " (montée en " + nomModePoste(it) + ")" } ?: "")
    }

    /**
     * **The operator started FT8/FT4** (the decoder switched on, or FT8/FT4 chosen in its tab: a gesture on the page, never
     * the restart of SatMe-PC): the rig is put back in the transponder's modes in the CAT loop's own time. See [ft8RemetLePoste].
     */
    fun ft8ChoisiParLOperateur(modeFt: String, arretes: List<fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur> = emptyList(), ecoute: Boolean = true) {
        // Direct mode: no transponder to arm and no satellite's preset to go to, the rig's own mode follows the module (the dial's path).
        if (_etat.value.direct) { moduleDirectParLOperateur(fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.FT, arretes); return }
        // The module chosen at once (the loop's next look at the mode already wants the transponder's), the rig in the loop's own time.
        val avant = moduleTrafic
        moduleTrafic = fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.FT
        // Listening started: the satellite's FT4/FT8 preset followed (module-frequence-popup), then the notice once the rig is armed.
        val armementsAvant = stationCat.armements
        val raison = raisonSansEcriture()
        val frequence = if (ecoute && raison == null) ftVaAuPrereglage(modeFt) else null
        portee.launch {
            val dec = runCatching { ft8RemetLePoste(modeFt, arretes, avant) }.getOrNull()
            if (!ecoute) return@launch
            val sat = _etat.value.suivi?.name ?: return@launch
            val arrete = fr.f4ioz.satcombo.station.ModuleTrafic.ligneArret(arretes, "", "")?.substringBefore(" :")
            runCatching {
                annonceApresEcriture("$modeFt sur $sat", armementsAvant, raison?.let { r -> "$r : fréquence $modeFt et mode du poste non changés" },
                    attendArmement = frequence?.second == true || dec?.action == fr.f4ioz.satcombo.station.ModePosteFt.Action.REMET,
                    avant = listOfNotNull(arrete, frequence?.first).joinToString(" · ").ifEmpty { null })
            }
        }
    }

    /**
     * The module working the rig now (the operator's last activation: the CW decoder, or FT4/FT8), null before any. Kept across
     * satellites: the next satellite is worked the same way until another module is activated.
     */
    @Volatile var moduleTrafic: fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur? = null; private set

    /** A linear transponder followed (not FM, not a CW beacon): the one kind of satellite whose rig mode a module changes. */
    private fun transpondeurLineaire(): Boolean = emetteurChoisi()?.let { t ->
        val m = t.mode?.uppercase().orEmpty()
        (t.isTransponder && !fr.f4ioz.satcombo.domain.ModeRadio.surFm(t.mode, t.baud)) || ((t.uplinkLowHz ?: 0L) > 0L && (m.contains("USB") || m.contains("LSB")))
    } == true

    /** What was said on the CW tab when the CW module was last activated, and when. */
    @Volatile private var avisModeCw: Pair<String, Boolean>? = null
    @Volatile private var avisModeCwMs = Long.MIN_VALUE / 2

    /**
     * **The operator activated the CW module** (the CW decoder switched on; [arretes]: the decoders stopped for it): on a linear
     * transponder both legs go to CW at the loop's next arming, when SatMe-PC drives the rig; on the operator's hold, nothing is
     * written and the page says what to do. The arming itself waits for the end of any transmission (never a mode while keyed).
     */
    fun cwActiveParLOperateur(arretes: List<fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur> = emptyList()): Pair<String, Boolean>? {
        if (_etat.value.direct) { moduleDirectParLOperateur(fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.CW, arretes); return null }
        moduleTrafic = fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.CW
        val armementsAvant = stationCat.armements
        // FT4/FT8 stopped for the CW: off its preset, back to the transponder followed before (module-frequence-popup).
        val raison = raisonSansEcriture()
        val repris = if (fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.FT in arretes && raison == null) retourneDuPrereglage() else null
        val avis = cwActiveAvis(arretes)
        if (_etat.value.catConnecte) _etat.value.suivi?.let { s ->
            val lineaire = transpondeurLineaire()
            val alerte = raison?.let { "$it : le poste passera en CW à la fin de l'émission" }?.takeIf { lineaire && raison.startsWith("le poste émet") && !_etat.value.maintienDoppler && !qo100.etat.value.auPoste }
                ?: raison ?: avis?.takeIf { !it.second }?.first
            portee.launch { runCatching {
                annonceApresEcriture("CW sur ${s.name}", armementsAvant, alerte, attendArmement = lineaire,
                    avant = listOfNotNull(avis?.first?.takeIf { avis.second }, repris,
                        if (lineaire) "fréquence inchangée (aucun segment CW connu pour ${s.name})" else "pas de transpondeur linéaire suivi : mode du poste inchangé")
                        .joinToString(" · "))
            } }
        }
        return avis
    }

    private fun cwActiveAvis(arretes: List<fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur>): Pair<String, Boolean>? {
        val e = _etat.value
        val avis: Pair<String, Boolean>? = when {
            !e.catConnecte || e.suivi == null || !transpondeurLineaire() ->
                fr.f4ioz.satcombo.station.ModuleTrafic.ligneArret(arretes, "CW", "la CW")?.let { it.substringBefore(" : le poste") + " pour la CW" to true }
            e.maintienDoppler || qo100.etat.value.auPoste ->
                "le poste n'est pas piloté par SatMe-PC : passe-le en CW, ou rends la main au pilote" to false
            else -> {
                stationCat.oublieArmement()
                (fr.f4ioz.satcombo.station.ModuleTrafic.ligneArret(arretes, "CW", "la CW") ?: "poste passé en CW pour la CW") to true
            }
        }
        avisModeCw = avis; avisModeCwMs = horloge()
        return avis
    }

    /**
     * The CW tab's line about the rig's mode: what was done at the activation (for [AVIS_MODE_FT_MS]), else a warning while the
     * CW decoder runs ([enMarche]) on a linear transponder and the downlink is not in CW (an SSB filter: the CW is there, but
     * wide and noisy; the rig is then not driven, or another module was activated).
     */
    fun avisModeCwPage(enMarche: Boolean): Pair<String, Boolean>? {
        val e = _etat.value
        if (e.direct) return avisDirectPage(fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.CW, enMarche)
        if (!e.catConnecte || e.suivi == null || !enMarche) return null
        avisModeCw?.let { if (horloge() - avisModeCwMs < AVIS_MODE_FT_MS) return it }
        if (!transpondeurLineaire()) return null
        val lu = stationCat.etat.value.mode ?: return null
        if (fr.f4ioz.satcombo.station.ModePosteFt.estCw(lu)) return null
        return if (moduleTrafic == fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.CW)
            "le poste est en $lu : passe-le en CW, ou rends la main au pilote" to false
        else "le poste est en $lu (pour le FT4/FT8) : le décodeur CW écoute quand même" to false
    }

    /**
     * The rule ([fr.f4ioz.satcombo.station.ModePosteFt]): on a linear satellite, an uplink held in CW by the CW tab is given back
     * and the rig armed again in the transponder's modes (USB/LSB, -D when FT8/FT4 transmits in data mode) when SatMe-PC drives it;
     * the operator's own hold (« Maintien », QO-100 at the rig) or a transmission: nothing written, said on the page. Returns the
     * decision, for the tests.
     */
    internal suspend fun ft8RemetLePoste(modeFt: String, arretes: List<fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur> = emptyList(),
                                         avant: fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur? = moduleTrafic): fr.f4ioz.satcombo.station.ModePosteFt.Decision {
        moduleTrafic = fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.FT
        val e = _etat.value
        val rien = fr.f4ioz.satcombo.station.ModePosteFt.Decision(fr.f4ioz.satcombo.station.ModePosteFt.Action.RIEN)
        if (!e.catConnecte || e.suivi == null) return rien
        val lineaire = descenteLineaire() != null
        val tenueParOperateur = e.maintienDoppler || qo100.etat.value.auPoste
        val emission = runCatching { posteEmet() }.getOrDefault(true) || texteCwTenu()
        // The CW module was the last one: its armings wrote CW on both legs, as a held uplink does on one.
        val tenue = monteeCwTenue() || avant == fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.CW
        val pilote = pilotageDoppler()
        var descente = stationCat.etat.value.mode
        var montee: String? = null
        // Both legs read now, between two Doppler rounds (the uplink by selecting SUB, as the CW tab does): only while SatMe drives.
        if (lineaire && pilote && !emission && e.catModele in ICOMS) {
            entreDeuxTours { civ.readMode() to civ.readEtatCwTx().mode }?.let { (d, m) ->
                d?.let { descente = fr.f4ioz.satcombo.cat.CatDecode.civModeName(it) }
                montee = m?.let { fr.f4ioz.satcombo.cat.CatDecode.civModeName(it) }
            }
        }
        val dec = fr.f4ioz.satcombo.station.ModePosteFt.auDemarrage(lineaire, !tenueParOperateur, emission, tenue, descente, montee, texteVoulu(), modeFt)
        when (dec.action) {
            fr.f4ioz.satcombo.station.ModePosteFt.Action.REMET -> {
                // The CW tab's hold given back (its last gesture is older than this one), then the arming written again by the loop.
                val cle = cleMonteeCw()
                monteeCwPour -= cle; modeMonteeAvant.remove(cle)
                stationCat.oublieArmement()
                val texte = if (pilote) (fr.f4ioz.satcombo.station.ModuleTrafic.ligneArret(arretes, texteVoulu(), "le $modeFt")
                        ?: ("poste remis en " + texteVoulu() + " pour le " + modeFt))
                    else "montée en CW rendue : le poste sera en " + texteVoulu() + " au lever du satellite, pour le " + modeFt
                avisModeFt = texte to true
            }
            fr.f4ioz.satcombo.station.ModePosteFt.Action.AVERTIT -> avisModeFt = dec.texte!! to false
            fr.f4ioz.satcombo.station.ModePosteFt.Action.RIEN -> {
                // Nothing to change on the rig; what was stopped for FT4/FT8 is still said.
                avisModeFt = arretes.takeIf { it.isNotEmpty() }?.let { fr.f4ioz.satcombo.station.ModuleTrafic.ligneArret(it, texteVoulu(), "le $modeFt")!!
                    .replace(" : le poste passe en ", " : le poste est déjà en ") to true }
                if (avisModeFt == null) return dec
            }
        }
        avisModeFtMs = horloge()
        return dec.copy(texte = avisModeFt?.first)
    }

    /**
     * The FT8/FT4 tab's line about the rig's mode: what was done at the operator's start (for [AVIS_MODE_FT_MS]), else a
     * warning while the decoder runs ([enMarche]) and the rig stays in CW — a CW filter lets no FT4 through, and an uplink in
     * CW would key FT4 in CW. (text, done) or null.
     */
    fun avisModeFtPage(enMarche: Boolean): Pair<String, Boolean>? {
        val e = _etat.value
        if (e.direct) return avisDirectPage(fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.FT, enMarche)
        if (!e.catConnecte || e.suivi == null) return null
        avisModeFt?.let { if (horloge() - avisModeFtMs < AVIS_MODE_FT_MS) return it }
        val texte = fr.f4ioz.satcombo.station.ModePosteFt.avertissement(enMarche, descenteLineaire() != null, monteeCwTenue(),
            stationCat.etat.value.mode, null, texteVoulu()) ?: return null
        return texte to false
    }

    // ------------------------------------------------------------ a module's frequency, and the page's short notice (ModuleFrequence)

    /** The page's short notice about what SatMe-PC did to the rig: numbered (the page shows each new one once), wall-clock time. */
    data class AvisPoste(val n: Long, val titre: String, val texte: String, val alerte: Boolean, val ms: Long)

    @Volatile var avisPoste: AvisPoste? = null; private set
    private val compteAvisPoste = java.util.concurrent.atomic.AtomicLong()

    /** A notice for the page ([avisPoste]). */
    fun annonce(titre: String, texte: String, alerte: Boolean = false) {
        avisPoste = AvisPoste(compteAvisPoste.incrementAndGet(), titre, texte, alerte, System.currentTimeMillis())
    }

    /** How long the page shows the notice, seconds (Réglages › Apparence; 0: never). */
    var dureeAvisPosteS: Int
        get() = fr.f4ioz.satcombo.station.ModuleFrequence.borneDuree(stockage.getInt(CLE_DUREE_AVIS_POSTE, fr.f4ioz.satcombo.station.ModuleFrequence.DUREE_DEFAUT_S))
        set(v) { stockage.edit().putInt(CLE_DUREE_AVIS_POSTE, fr.f4ioz.satcombo.station.ModuleFrequence.borneDuree(v)).apply() }

    /** The transmitter followed before an FT4/FT8 preset, to come back to at the stop. */
    @Volatile private var retourFt: fr.f4ioz.satcombo.station.ModuleFrequence.Retour? = null

    /** Why SatMe-PC does not write to the rig now (the operator holds it, QO-100 drives it, it transmits); null: it may. */
    private fun raisonSansEcriture(): String? {
        val e = _etat.value
        return when {
            !e.catConnecte -> null
            e.maintienDoppler -> "« Maintien » : le poste est à l'opérateur, SatMe-PC n'y écrit rien"
            qo100.etat.value.auPoste -> "QO-100 tient le poste : SatMe-PC n'y écrit rien pour le satellite"
            runCatching { posteEmet() }.getOrDefault(true) || texteCwTenu() -> "le poste émet : rien n'y est écrit pendant une émission"
            else -> null
        }
    }

    /** Before a preset is applied by hand (« Fréquences FT4/FT8 › Appliquer »): the transmitter followed now, kept to come back to. */
    fun noteRetourAvantFt() {
        val e = _etat.value
        val t = emetteurChoisi() ?: return
        val s = e.suivi ?: return
        if (!fr.f4ioz.satcombo.data.PrereglageFt.estPrereglage(t)) retourFt = fr.f4ioz.satcombo.station.ModuleFrequence.Retour(s.catalogNumber, t.description, e.repos)
    }

    /**
     * FT4/FT8 listening started in [modeFt]: the satellite's preset of that mode followed (the one left kept for the stop). Returns
     * what to say and whether the transmitter followed changed (the rig armed again), or null when nothing changed.
     */
    private fun ftVaAuPrereglage(modeFt: String): Pair<String, Boolean>? {
        val e = _etat.value
        val sat = e.suivi ?: return null
        val actuel = emetteurChoisi()
        val i = fr.f4ioz.satcombo.station.ModuleFrequence.indexPrereglage(e.emetteurs, modeFt)
        if (i == null) {
            // Another mode's preset followed (FT4 then FT8): back to the transponder; no preset of this mode: the frequency stays.
            val repris = if (fr.f4ioz.satcombo.station.ModuleFrequence.modePrereglage(actuel) != null) retourneDuPrereglage() else null
            return ("pas de préréglage $modeFt pour ${sat.name} (Réglages › Satellites › Fréquences FT4/FT8) : " +
                (repris ?: "fréquence inchangée")) to (repris != null)
        }
        if (i == e.emetteur) return null
        if (actuel != null && !fr.f4ioz.satcombo.data.PrereglageFt.estPrereglage(actuel))
            retourFt = fr.f4ioz.satcombo.station.ModuleFrequence.Retour(sat.catalogNumber, actuel.description, e.repos)
        choisitEmetteur(i)
        return "préréglage $modeFt de ${sat.name}" to true
    }

    /** Off an FT4/FT8 preset, back to the transmitter followed before it (at its rest). What was taken back, said; null: nothing. */
    private fun retourneDuPrereglage(): String? {
        val r = retourFt ?: return null
        retourFt = null
        val e = _etat.value
        if (e.suivi?.catalogNumber != r.catnum || !fr.f4ioz.satcombo.data.PrereglageFt.estPrereglage(emetteurChoisi())) return null
        val i = fr.f4ioz.satcombo.station.ModuleFrequence.indexRetour(e.emetteurs, r) ?: return null
        choisitEmetteur(i)
        r.reposHz?.let { h -> change { copy(repos = h) } }
        return "« ${r.description} » repris " + (r.reposHz?.let { "à " + fr.f4ioz.satcombo.station.ModuleFrequence.mhz(it) + " (où tu étais)" } ?: "au milieu de sa bande")
    }

    /**
     * **The operator stopped FT4/FT8 listening**: back to the transmitter followed before its preset (where the operator was in the
     * passband, else its middle), the rig armed again in the transponder's ordinary modes (no -D: the data mode is FT4/FT8's).
     */
    fun ft8ArreteParLOperateur(modeFt: String) {
        if (moduleTrafic == fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.FT) moduleTrafic = null
        val e = _etat.value
        // « Direct (sans satellite) »: no preset to leave, no transponder to go back to; the rig stays where the operator put it.
        if (e.direct) return
        val sat = e.suivi ?: run { retourFt = null; return }
        val armementsAvant = stationCat.armements
        val raison = raisonSansEcriture()
        val repris = if (raison == null) retourneDuPrereglage() else null
        // No preset left: the same transmitter armed again, its modes written without the data flag.
        if (raison == null && repris == null && transpondeurLineaire() && pilotageDoppler()) stationCat.oublieArmement()
        if (!e.catConnecte) return
        portee.launch { runCatching {
            annonceApresEcriture("Écoute $modeFt arrêtée", armementsAvant, raison?.let { "$it : le poste reste où il est" },
                attendArmement = transpondeurLineaire(), avant = repris ?: "${sat.name} : fréquence inchangée", sansDonnees = true,
                titreLu = { d, m -> "Écoute $modeFt arrêtée — retour en " + listOfNotNull(d, m).distinct().joinToString(" / ") })
        } }
    }

    /**
     * **The operator stopped the CW decoder**: the CW module off, the uplink held in CW given back, a linear transponder's legs back
     * in its own SSB modes (USB / LSB on an inverting one, USB / USB otherwise).
     */
    fun cwArreteParLOperateur() {
        val tenue = monteeCwTenue()
        if (moduleTrafic != fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.CW && !tenue) return
        if (moduleTrafic == fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.CW) moduleTrafic = null
        val e = _etat.value
        // « Direct (sans satellite) »: no transponder's modes to go back to; the rig stays in the mode it is in.
        if (e.direct) return
        val sat = e.suivi ?: return
        if (!e.catConnecte || !transpondeurLineaire()) return
        val armementsAvant = stationCat.armements
        val raison = raisonSansEcriture()
        if (raison == null && pilotageDoppler()) {
            // The CW tab's hold given back with the module (its arming wrote CW on the uplink).
            val cle = cleMonteeCw()
            monteeCwPour -= cle; modeMonteeAvant.remove(cle)
            stationCat.oublieArmement()
        }
        portee.launch { runCatching {
            annonceApresEcriture("CW arrêtée", armementsAvant, raison?.let { "$it : le poste reste en CW, à repasser à la main" },
                attendArmement = true, avant = "${sat.name} : fréquence inchangée",
                titreLu = { d, m -> "CW arrêtée — retour en " + listOfNotNull(d, m).distinct().joinToString(" / ") })
        } }
    }

    /**
     * The notice, from what the rig was given: [raison] (nothing written) at once, as a warning; else, once the loop armed the
     * rig again ([attendArmement]) and wrote its frequencies, the frequencies written and the modes read back on each leg.
     */
    private suspend fun annonceApresEcriture(titre: String, armementsAvant: Long, raison: String?, attendArmement: Boolean, avant: String?,
                                             sansDonnees: Boolean = false, titreLu: ((String?, String?) -> String)? = null) {
        if (raison != null) { annonce(titre, listOfNotNull(avant, raison).joinToString(" · "), alerte = true); return }
        if (!_etat.value.catConnecte) return
        val p = _etat.value.position
        if ((p?.elevationDeg ?: -1.0) < 0.0 && !catSousHorizon) {
            annonce(titre, listOfNotNull(avant, "satellite sous l'horizon : rien écrit au poste avant son lever").joinToString(" · "))
            return
        }
        if (attendArmement) {
            val fin = System.currentTimeMillis() + 4_000L
            while (stationCat.armements == armementsAvant && System.currentTimeMillis() < fin) kotlinx.coroutines.delay(100)
            if (stationCat.armements == armementsAvant) {
                annonce(titre, listOfNotNull(avant, "le poste n'a pas été réglé (pas d'armement dans les 4 s) : regarde-le").joinToString(" · "), alerte = true)
                return
            }
        }
        // The frequencies written in the rounds after the arming, the data flag switched by its own look.
        kotlinx.coroutines.delay(if (attendArmement) 700L else 1_200L)
        if (raisonSansEcriture() != null) return
        // FT4/FT8 stopped: the data flag taken off both legs (the arming writes the mode only, and the flag put back by
        // [basculeDonnees] is the one read after the arming had already set it), unless something still wants it.
        if (sansDonnees && !runCatching { donneesFt8() }.getOrDefault(true) && _etat.value.catModele in ICOMS && pilotageDoppler())
            entreDeuxTours {
                civ.setDataMode(false)
                if ((emetteurChoisi()?.uplinkLowHz ?: 0L) > 0L) civ.surVoieTx { civ.setDataMode(false) }
            }
        val (md, mm) = modesLus()
        val sc = stationCat
        val aMontee = (emetteurChoisi()?.uplinkLowHz ?: 0L) > 0L
        val dl = sc.ecritDescenteHz.takeIf { it > 0 } ?: sc.etat.value.descenteHz
        val ul = if (aMontee) sc.ecritMonteeHz.takeIf { it > 0 } ?: sc.etat.value.monteeHz else null
        val voies = fr.f4ioz.satcombo.station.ModuleFrequence.voies(dl, md, ul, if (aMontee) mm else null)
        annonce(titreLu?.invoke(md, mm.takeIf { aMontee }) ?: titre,
            listOfNotNull(avant, voies.ifEmpty { null }?.let { it + if (dl != null) " (Doppler compris)" else "" }).joinToString(" · "))
    }

    /** The modes on the downlink and the uplink (« USB-D », « LSB-D »): read back on an Icom between two rounds, else what was written. */
    private suspend fun modesLus(): Pair<String?, String?> {
        val nom = { m: Int?, d: Boolean? -> m?.let { fr.f4ioz.satcombo.cat.CatDecode.civModeName(it) + if (d == true) "-D" else "" } }
        if (_etat.value.catModele in ICOMS && pilotageDoppler()) {
            entreDeuxTours {
                val d = nom(civ.readMode(), civ.readDataMode())
                val m = if ((emetteurChoisi()?.uplinkLowHz ?: 0L) > 0L) civ.surVoieTx { nom(civ.readMode(), civ.readDataMode()) } else null
                d to m
            }?.let { return it }
        }
        return (stationCat.etat.value.mode ?: stationCat.modeDescenteVoulu()?.let { nomModePoste(it) }) to stationCat.modeMonteeVoulu()?.let { nomModePoste(it) }
    }

    /** The rig's ALC meter (CI-V 15 13), read while it is keyed; null when not an IC-9700 or not answered. */
    suspend fun alcMetrePoste(): Int? = if (_etat.value.catModele == "IC9700" && _etat.value.catConnecte) civ.readAlcMeter() else null

    /** The rig's own output meter (CI-V 15 11), read while it is keyed; null when not an Icom or not answered. */
    suspend fun poMetrePoste(): Int? = if (_etat.value.catModele in ICOMS && _etat.value.catConnecte) civ.readPoMeter() else null

    /** The IC-9700's menus (DATA MOD, USB MOD Level, the sound output's AF/IF), read only; null when not an IC-9700 or not answered. */
    suspend fun menusModulationPoste(): fr.f4ioz.satcombo.station.MenusModulation? {
        if (_etat.value.catModele != "IC9700" || !_etat.value.catConnecte) return null
        val d = civ.readDataMod(); val u = civ.readUsbModLevel(); val o = civ.readOutputSelect(catParReseau)
        return if (d == null && u == null && o == null) null else fr.f4ioz.satcombo.station.MenusModulation(d, u, o)
    }

    /** The rig takes the USB MOD Level write: an IC-9700 answering by CAT. */
    fun usbModEcrivablePoste(): Boolean = _etat.value.catModele == "IC9700" && _etat.value.catConnecte

    /** USB MOD Level written (0..255), the operator's click in « Régler le niveau » only; false when not an IC-9700 or refused. */
    suspend fun ecritUsbModLevelPoste(valeur: Int): Boolean = usbModEcrivablePoste() && civ.writeUsbModLevel(valeur)

    /** ALC and Po meters of the rig, read while it is keyed; null when not an IC-9700 or not answered. */
    suspend fun metresEmissionPoste(): fr.f4ioz.satcombo.station.Mesure? {
        if (_etat.value.catModele != "IC9700" || !_etat.value.catConnecte) return null
        val a = civ.readAlcMeter(); val p = civ.readPoMeter()
        return if (a == null && p == null) null else fr.f4ioz.satcombo.station.Mesure(a, p)
    }

    /** The data flag of the leg that transmits, read back from the rig (SUB in satellite mode); null when not an IC-9700 or not answered. */
    suspend fun donneesTxPoste(): Boolean? {
        if (_etat.value.catModele != "IC9700" || !_etat.value.catConnecte) return null
        return civ.surVoieTx { civ.readDataMode() }
    }

    /** The data flags SatMe switched are back (or none was asked for, or FT8/FT4 still wants them): the end of « Régler le niveau ». */
    fun donneesRemises(): Boolean = !_etat.value.catConnecte || !basculeDonnees.actif || runCatching { donneesFt8() }.getOrDefault(false)

    /** [bloc] with the leg that transmits selected (SUB in satellite mode), the receive side selected again after. */
    suspend fun <T> surVoieTxPoste(bloc: suspend () -> T): T = civ.surVoieTx { bloc() }

    /** The rig's TX state read back (CI-V 1C 00), null when it does not answer. */
    suspend fun etatTxPoste(): Boolean? = if (_etat.value.catModele in ICOMS && _etat.value.catConnecte) civ.isTransmitting() else null

    // ------------------------------------------------------- the rig read for another program (receive only)

    /** What the rig's dial says now (MAIN), read for TellusMe & co: frequency, mode (with « -D »), S-meter, TX state. */
    class LecturePoste(val hz: Long?, val mode: String?, val smetre: Int?, val emet: Boolean?, val ms: Long, val filtre: Int? = null,
                       /** Satellite mode as the rig said it with the dial (16 5A), null when not read. */
                       val satellite: Boolean? = null)

    @Volatile var lecturePoste: LecturePoste? = null; private set
    @Volatile private var lectureDemandeeMs = Long.MIN_VALUE / 2
    @Volatile private var scopeDemandeMs = Long.MIN_VALUE / 2
    private var lectureCadreMs = 0L; private var lectureSmetreMs = 0L; private var scopeLuMs = 0L; private var scopeDureeMs = 0L
    private var permisMs = Long.MIN_VALUE / 2; private var permis = false
    private var infoMs = 0L; private var infoIndice = 0; private var scopeBonMs = 0L
    private val infosLues = java.util.concurrent.ConcurrentHashMap<String, Pair<Any, Long>>()

    /** The receiver settings read in the last 30 s (a full round takes about 10 s), by key ([fr.f4ioz.satcombo.cat.InfosIcom]). */
    fun infosRecentes(): Map<String, Any> { val t = horlogeCat(); return infosLues.filterValues { t - it.second < 30_000L }.mapValues { it.value.first } }

    /** Scope sweeps per second at most (1..5): the line's volume, not the rig's rate. */
    @Volatile var scopeParSeconde = 3

    /** Set by the server: the rig is not SatMe-PC's now (no pass, no Doppler, no QO-100, no transmission, no agenda…). */
    @Volatile var lecturePermise: () -> Boolean = { !pilotageDoppler() }

    /** Someone reads the dial (and the S-meter) now; with [scope] the scope too. Returns the last reading. */
    fun demandeLecture(scope: Boolean): LecturePoste? {
        val t = horlogeCat()
        lectureDemandeeMs = t
        if (scope) scopeDemandeMs = t
        return lecturePoste
    }

    /** How old a reading is (ms), on the CAT loop's own clock. */
    fun ageLecture(l: LecturePoste): Long = horlogeCat() - l.ms

    /** The last scope sweep read, null when none lately (3 s). */
    fun balayageRecent(): fr.f4ioz.satcombo.cat.icomreseau.SpectrePoste.Balayage? =
        civ.spectre.dernier?.takeIf { horlogeCat() - it.ms <= 3_000L }

    fun refusScope(): String = civ.refusScope

    /** Why no sweep is there now, in words (blank when one is recent): nothing asked yet, the rig is taken, the rig says nothing, waiting. */
    fun raisonSansBalayage(): String {
        if (balayageRecent() != null) return ""
        val t = horlogeCat()
        return when {
            t - scopeDemandeMs > 6_000L -> "le scope n'est lu que sur demande : en attente d'une requête"
            civ.refusScope.isNotBlank() -> civ.refusScope
            scopeLuMs == 0L -> "en attente du premier balayage"
            else -> "dernier balayage il y a ${(System.currentTimeMillis() - (civ.spectre.dernier?.ms ?: 0L)) / 1000} s : le poste n'en envoie plus (scope éteint ou autre réglage ?)"
        }
    }
    fun balayagesLus(): Long = civ.spectre.balayages

    /**
     * One unit of work per round, only while somebody asks (within 6 s) and
     * the rig is free of SatMe-PC's own needs: the dial and the mode (1.2 s),
     * the S-meter (0.7 s), a scope sweep (a few a second at most, never
     * more than a third of the line's time). Receive only — reads, and the
     * scope's data output switched on and off around one sweep.
     */
    private suspend fun tourLecture() {
        val t = horlogeCat()
        val voulu = t - lectureDemandeeMs < 6_000L
        val scopeVoulu = t - scopeDemandeMs < 6_000L
        if (!voulu && !scopeVoulu) return
        if (!posteIc9700() || accordsPoste.isNotEmpty()) return
        // Direct mode: the rig is the operator's whatever pass goes by, its dial is read.
        if (t - permisMs > 1_000L) { permisMs = t; permis = _etat.value.direct || runCatching { lecturePermise() }.getOrDefault(false) }
        if (!permis || pilotageDoppler()) return
        val dernier = lecturePoste
        // The scope first: a sweep is what the waterfall lives on. The dial, the S-meter and the settings take the rounds it leaves
        // (the settings wait while sweeps come in; a rig that answers a question late must not starve them: seen on the real rig).
        val recent = civ.spectre.dernier?.let { t - it.ms < 2_000L } == true
        if (scopeVoulu && dernier?.emet != true && t - scopeLuMs >= maxOf(1_000L / scopeParSeconde.coerceIn(1, 5), 2 * scopeDureeMs)) {
            val d0 = System.currentTimeMillis()
            val b = civ.lisBalayage()
            scopeDureeMs = System.currentTimeMillis() - d0
            scopeLuMs = horlogeCat()
            if (b != null) scopeBonMs = scopeLuMs
            return
        }
        if (voulu && t - lectureCadreMs >= 1_200L) {
            lectureCadreMs = t
            val tx = civ.isTransmitting()
            val hz = civ.readFrequency()
            val mf = civ.readModeFiltre()
            val m = mf?.first
            val d = if (m != null) civ.readDataMode() else null
            val mode = m?.let { fr.f4ioz.satcombo.cat.CatDecode.civModeName(it) + (if (d == true) "-D" else "") }
            val sat = civ.readSatelliteMode()
            lecturePoste = LecturePoste(hz ?: dernier?.hz, mode ?: dernier?.mode, dernier?.smetre, tx, horlogeCat(), mf?.second ?: dernier?.filtre, sat)
            return
        }
        if (voulu && t - lectureSmetreMs >= 700L && dernier?.emet != true) {
            lectureSmetreMs = t
            val v = civ.readSMeter()
            lecturePoste = LecturePoste(dernier?.hz, dernier?.mode, v, dernier?.emet, horlogeCat(), dernier?.filtre, dernier?.satellite)
            return
        }
        // The receiver's settings, one question at a time in a slow round (a few a second at most, never while it transmits).
        if (voulu && dernier?.emet != true && t - infoMs >= 450L && (recent || !scopeVoulu || t - scopeBonMs > 30_000L)) {
            infoMs = t
            val l = fr.f4ioz.satcombo.cat.InfosIcom.LECTEURS[infoIndice++ % fr.f4ioz.satcombo.cat.InfosIcom.LECTEURS.size]
            val v = civ.lisInfo(l)
            if (v != null) infosLues[l.cle] = v to horlogeCat() else infosLues.remove(l.cle)
            return
        }
    }

    private var lectureLibreMs = 0L

    /**
     * No satellite followed: where the rig stands (its dial, the TX VFO in split), once a second, READ ONLY ([StationCat.lisLibre]), so the
     * top bar, FT4 on the ground and the EME know the frequency. Never while a satellite is followed (the Doppler loop owns the state), a
     * knob tuning is under way, the rig is keyed or another operation holds it.
     */
    private suspend fun tourLectureLibre() {
        val e = _etat.value
        // Direct mode: a satellite may stay followed (the map, the times), the rig is read as with none.
        if (!e.catConnecte || e.catModele !in ICOMS || (e.suivi != null && !e.direct)) return
        val t = horlogeCat()
        if (t - lectureLibreMs < 1_000L) return
        if (accordsPoste.isNotEmpty() || runCatching { posteEmet() }.getOrDefault(false)) return
        if (!e.direct && !runCatching { lecturePermise() }.getOrDefault(false)) return
        lectureLibreMs = t
        stationCat.lisLibre()
    }

    /** The S-meter, read once a second for the journal (0..241, the Icom scale); when it was read. */
    @Volatile private var smetre: Int? = null
    @Volatile private var smetreMs = 0L

    /**
     * As on the phone: an Icom alone (CI-V) or a TS-2000, not the simulated
     * rig nor a pair of two rigs, a satellite up, never while transmitting
     * (the meter shows power then). Read only.
     */
    private suspend fun lisSmetre() {
        val e = _etat.value
        if (!e.catConnecte || e.catSimule || (e.position?.elevationDeg ?: -1.0) < 0.0) return
        val maintenant = horloge()
        if (maintenant - smetreMs < 1_000L) return
        smetreMs = maintenant
        smetre = when (e.catModele) {
            "TS2000" -> paire.lienTs2000?.let { l -> if (l.emission() == true) null else l.smetre() }
            "IC9700", "IC9100", "IC910" -> if (civ.isTransmitting() == true) null else civ.readSMeter()
            else -> null
        }
    }

    /** The S-meter read less than 3 s ago, else null. */
    fun smetreRecent(): Int? = smetre.takeIf { _etat.value.catConnecte && horloge() - smetreMs <= 3_000L }

    /** The last S-meter reading and when it was made (a probe takes only those after its switch), null when none lately. */
    fun smetreLu(): Pair<Int, Long>? {
        val v = smetre ?: return null
        val ms = smetreMs
        return if (_etat.value.catConnecte && horloge() - ms <= 3_000L) v to ms else null
    }

    companion object {
        private val NON_ALNUM = Regex("[^A-Z0-9]")
        /** How long the FT8/FT4 tab shows what was done to the rig's mode when the operator started it ([avisModeFtPage]). */
        const val AVIS_MODE_FT_MS = 20_000L
        /** The page's short notice's duration, seconds ([dureeAvisPosteS]). */
        const val CLE_DUREE_AVIS_POSTE = "pc_avis_poste_s"
        /** Where the rig listens below a GENESIS transmitter's frequency ([ecouteGenesisHz]). */
        const val ECOUTE_GENESIS_HZ = -300L
        /** How long a piece of CW text waits for its turn between two Doppler rounds before it is refused ([cwPosteEnvoie]). */
        const val DELAI_TEXTE_CW_MS = 2_000L
        /** The rigs the PC drives: the Icom family on CI-V, the pairs (TS-2000, FT-817 / IC-705, TH-D72), and simulators. */
        val MODELES = listOf("IC9700", "IC9100", "IC910", "TS2000", "PAIRE", "THD72", "SIM", "TS2000SIM")
        /** Driven as a pair: each leg its own rig or VFO. */
        val PAIRES = setOf("TS2000", "PAIRE", "THD72")
        /** Loop rounds (about 100 ms each) between two readings of the leg that transmits while it deviates from the uplink. */
        const val TOURS_RELECTURE_ECART = 20
        val SIMULES = setOf("SIM", "TS2000SIM")
        /** The Icom family on CI-V. */
        val ICOMS = setOf("IC9700", "IC9100", "IC910")
        /** The satellite followed, kept between two starts. */
        const val CLE_SATELLITE = "pc_satellite"
        const val CLE_FAVORIS = "pc_favoris"
        /** The scale's « correction manuelle » stays within this (Hz). */
        const val CORRECTION_MAX_HZ = 50_000L
        const val CLE_AGENDA_SUIVI = "pc_agenda_suivi"
        /** « Entre deux passages programmés : ne rien suivre ». */
        const val CLE_ENTRE_RIEN = "pc_entre_passages_rien"
        /** « Émission par le réseau autorisée »: this PC's alone, never taken from a phone's backup. */
        const val CLE_TX_RESEAU = "pc_tx_poste_reseau"
        /** The last real connections (adapter identity), whether they are wanted back, and the switch. */
        const val CLE_CAT_MEMO = "pc_cat_memo"
        const val CLE_CAT_VOULU = "pc_cat_voulu"
        /** One saved configuration per rig model (adapter, speed, sides of a pair): the rig's form is filled from it when the model is chosen. */
        const val CLE_CAT_PROFILS = "pc_cat_profils"
        const val CLE_ROTOR_MEMO = "pc_rotor_memo"
        const val CLE_ROTOR_VOULU = "pc_rotor_voulu"
        const val CLE_RECO_AUTO = "pc_reconnexion_auto"
        const val CLE_RECO_ROTOR = "pc_reconnexion_rotor"
        const val CLE_ROTOR_AUTO_SELECTION = "pc_rotor_auto_selection"
        fun modeleDe(id: String): String = id.takeIf { it in MODELES } ?: "IC9700"
    }
}
