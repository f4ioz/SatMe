/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.demo.ApiQo100
import fr.f4ioz.satcombo.demo.ApiSon
import fr.f4ioz.satcombo.demo.FonctionsNonSat
import fr.f4ioz.satcombo.demo.ModulesStation
import fr.f4ioz.satcombo.demo.PagePc

import fr.f4ioz.satcombo.datv.Datv
import fr.f4ioz.satcombo.datv.ReglageDatv
import fr.f4ioz.satcombo.demo.RequeteHttp
import org.json.JSONArray
import org.json.JSONObject
import fr.f4ioz.satcombo.domain.JournalPaquet
import fr.f4ioz.satcombo.domain.Convertisseur
import fr.f4ioz.satcombo.domain.TableConversion
import fr.f4ioz.satcombo.domain.UsageConversion
import fr.f4ioz.satcombo.sdr.Dsp
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * The PC station's page and its API, on `http://localhost:8090/` by default.
 *
 * Hand-written like the phone's server (a handful of routes). **On this PC
 * only** unless asked ([reseau]): the page drives a rig and a mast, and
 * nobody else on the network should. What changes the station is a POST,
 * never a GET a browser could fetch ahead by itself.
 */
class ServeurPc(private val station: StationPc, private val port: Int, private val reseau: Boolean = false,
                private val carnet: CarnetPc? = null, private val son: SonStation? = null,
                private val journal: JournalWebPc? = null, private val importPc: ImportPc? = null,
                private val sdr: SdrPc? = null, private val videoSked: VideoSked? = null,
                private val telephone: TelephonePc? = null, private val appairage: AppairagePc? = null,
                private val datv: DatvPc? = null, private val planche: PlancheWebPc? = null,
    /** The KISS radio on a serial port (APRS tab). */
    private val kiss: KissPc? = null,
    /** The whole station in one file, and put back at the next start. */
    private val sauvegarde: SauvegardePc? = null,
    /** The SSTV test card, played or written. */
    private val mire: MirePc? = null,
    /** The sound to the browsers that listen. */
    private val diffusion: DiffusionSon? = null,
    /** QO-100's beacon followed, the stations heard. */
    private val qo100: Qo100Pc? = null,
    /** The satellite link (local WebSocket), set in Réglages. */
    private val lien: LienSatellitePc? = null,
    /** « Phonie → texte »: the voice written out (off unless chosen). */
    private val phonie: PhoniePc? = null,
    /** DATV transmission with the ADALM-PLUTO (DATV tab). */
    private val emission: EmissionDatvPc? = null,
    /** QO-100 operated from one screen: the reception in one gesture, the session kept. */
    private val trafic: TraficQo100Pc? = null) {

    /**
     * The transponder's signals with their kind of transmission and what the
     * decoders made of them (the channels of « Décodeurs multiples », the main
     * FT8 decoder and voice to text when they hear the receiver on QO-100);
     * « Décoder tout le transpondeur » placed from the same list.
     */
    private fun signauxQo100(sig: SignauxQo100Pc): JSONObject {
        val decodes = ArrayList<fr.f4ioz.satcombo.domain.TypeEmissionQo100.Decode>()
        val k = canaux
        k?.let { runCatching { decodes += it.decodes() } }
        val recoit = trafic?.recoit == true
        val cadran = station.qo100.etat.value.descenteHz
        if (recoit) {
            val maintenant = System.currentTimeMillis()
            // The main FT8 decoder, when it hears the receiver: its lines at the dial plus their tone.
            val sn = son
            sn?.ft8?.takeIf { it.enMarche && sn.son.etat.value.appareil == SdrPc.NOM_SOURCE && sn.son.etat.value.actif }?.let { f ->
                val g = if (f.mode == "FT4") fr.f4ioz.satcombo.domain.TypeEmissionQo100.Genre.FT4 else fr.f4ioz.satcombo.domain.TypeEmissionQo100.Genre.FT8
                f.entendus.asSequence().takeWhile { maintenant - it.tranche < 60_000L }.forEach { e ->
                    decodes += fr.f4ioz.satcombo.domain.TypeEmissionQo100.Decode(cadran + e.frequenceHz + (if (f.mode == "FT4") 41 else 22), g, e.texte, e.tranche, e.appelant)
                }
            }
            // Voice to text on the main receiver: the last over, around 1.5 kHz above its dial.
            if (k?.tientPhonie() != true) phonie?.takeIf { it.actif }?.derniere()?.takeIf { it.source == "sdr" && it.freqHz != null }?.let { b ->
                decodes += fr.f4ioz.satcombo.domain.TypeEmissionQo100.Decode(b.freqHz!! + 1_500, fr.f4ioz.satcombo.domain.TypeEmissionQo100.Genre.PHONIE,
                    b.texte, b.t, null, b.langue, b.probaLangue)
            }
        }
        // The CW segment skimmed: every station there at once, its call validated, its speed, its last line.
        val sk = qo100?.skimmerCw
        sk?.actif = k?.tout == true && recoit
        val spotsCw = sk?.let { runCatching { it.lu() }.getOrNull() }?.let { (d, s) -> decodes += d; s } ?: JSONArray()
        val o = sig.json(decodes)
        o.put("spotsCw", spotsCw)
        sk?.let { o.put("skimmerCw", it.json()) }
        if (k != null && recoit) {
            val corr = o.optLong("correction")
            val l = o.optJSONArray("signaux") ?: JSONArray()
            val vus = (0 until l.length()).mapNotNull { l.optJSONObject(it) }.filter { it.optDouble("typeConfiance") >= 0.3 }
                .map { fr.f4ioz.satcombo.domain.DecodeursMultiples.Vu(it.optLong("hz") + corr, it.optString("type"), it.optDouble("snrBandeDb", it.optDouble("snrDb"))) }
                // The CW segment is the skimmer's: no single-note channel spent there.
                .filter { v -> !(sk?.actif == true && v.type == "cw" && v.hz in SkimmerQo100Pc.BAS_HZ..SkimmerQo100Pc.HAUT_HZ) }
            runCatching { k.ajusteAuto(vus, phonie?.actif == true) }
        }
        if (k != null) o.put("tout", k.tout).put("plafond", k.plafond).put("chargeCanaux", k.charge?.let { Math.round(it * 1000) / 10.0 } ?: JSONObject.NULL)
        return o
    }

    /** « Pourquoi rien ? »: why each receiver decodes nothing, from what SatMe-PC holds (GET /api/pourquoi). */
    private val pourquoi by lazy { PourquoiRienPc(station, son, sdr, datv, { telemesure }, qo100, { large }, { balises }, soleilFin = { t -> eblouissement.finEnCours(t) }) }

    /** QO-100's Sun outages from here, the dish typed in Mesures › Bruit solaire (GET /api/qo100/soleil). */
    val eblouissement by lazy { EblouissementPc({ station.etat.value.observateur }, { soleil?.diametreCm ?: 0 }) }

    /** Réglages › « Fréquences : SatPC32 et Gpredict »: export and import of Doppler.SQF and .trsp files. */
    val frequences: FrequencesPc = FrequencesPc(station.stockage, { station.etat.value.satellites }, { station.emetteursConnus() },
        { station.etat.value.favoris }, { station.etat.value.suivi?.catalogNumber }, { station.relisEmetteurs(it) }).also { f ->
        station.frequencesImportees = { f.pour(it) }
        // The satellite followed before this was set: its list read again with its imported frequencies.
        if (f.satellitesImportes().isNotEmpty()) station.relisEmetteurs(f.satellitesImportes())
    }

    /** « L'ISS visible à l'œil nu » (GET /api/iss/visible?jours=3). */
    val issVisible by lazy { IssVisiblePc({ station.etat.value.observateur }, { station.etat.value.satellites }) }

    /** « Soleil » / « Lune » in the rotor card: pointed only on the page's click (POST /api/rotor/astre), followed until stopped. */
    val astre by lazy {
        val r = station.stationRotor
        AstreRotorPc({ station.etat.value.observateur }, { r.etat.value.rotorConnected }, { maxOf(0, r.etat.value.rotorMinEl).toDouble() },
            { az, el -> kotlinx.coroutines.runBlocking { r.vers(az, el) } })
    }

    /**
     * The S.A.T. (CSN Technologies) read on its `/track` while the rotor link is one; asked before each move so that SatMe does not
     * fight the box when it tracks a satellite by itself (GET /api/rotor/sat). Read only.
     */
    val satCsn by lazy {
        val r = station.stationRotor
        SatCsnPc({ val e = r.etat.value; if (e.rotorSat && e.rotorLink == "ROTCTLD" && !e.rotorSim) e.rotorHost else null }).also { s -> r.rotorGarde = { s.conflit() } }
    }

    /** The DATV picture's subtitles and callsigns read in it (set before [demarre]). */
    @Volatile var textesDatv: TextesDatvPc? = null
    /** The FT4/FT8 messages' and transmissions' journals: « Bilan du passage » (read only). */
    @Volatile var journalFt: JournalFtPc? = null

    /** « Lecture fluide » of the DATV tab: the picture and its sound as fragmented MP4 (set before [demarre]). */
    @Volatile var fluideDatv: LecteurFluideDatvPc? = null
    /** The DATV tab's JPEG stream at each browser's « Qualité » (Main gives one sharing the fluid playing's levels). */
    @Volatile var imagesDatv: ImagesDatvPc? = datv?.let { d -> ImagesDatvPc({ d.image }, { d.etat.actif }, numeroSource = { d.etat.images.toLong() }) }

    /** The IC-9700 by the network: settings, status, scope (set before [demarre]). */
    @Volatile var icomReseau: IcomReseauPc? = null
    /** The contacts logged told on UDP, as WSJT-X does (Réglages). */
    @Volatile var wsjtx: DiffusionWsjtxPc? = null
    /** « Seconde chance »: the recordings read again for APRS. */
    @Volatile var relectureAprs: RelectureAprsPc? = null
    /** « Preuve d'écoute »: which iGate passed my frames on (APRS-IS, read only). */
    @Volatile var preuveAprs: PreuveEcoutePc? = null
    /** The satellites' APRS paths (`api/aprs/chemins`). */
    @Volatile var cheminsAprs: CheminsAprsPc? = null
    /** The station's places (`api/lieux`). */
    @Volatile var lieuxStation: LieuxPc? = null
    /** The online log when it is a LogMe (its links in `/api/etat`, its contacts read back). */
    @Volatile var logme: LogMePc? = null

    /** The rig's USB driver on Windows: found missing, installed on a click (set before [demarre]). */
    @Volatile var piloteUsb: PiloteUsbPc? = null

    /** QO-100's wide band spectrum from the ground station, its signals and the « veille » (set before [demarre]). */
    @Volatile var large: SpectreLargePc? = null
    /** The wide band from our own SDR (DATV tab), off unless chosen. */
    @Volatile var spectreSdr: SpectreSdrDatvPc? = null
    /** QO-100's beacons watched (DATV tab), off unless chosen. */
    @Volatile var balises: BalisesQo100Pc? = null
    /** « Balayage auto » (DATV tab), off unless chosen. */
    @Volatile var secours: SecoursDatvPc? = null
    /** The wide band chat (off unless chosen). */
    @Volatile var chatLarge: ChatLargePc? = null
    /** Tune requests by UDP (off unless chosen). */
    @Volatile var accordUdp: AccordUdpPc? = null

    /** The DATV transmission's pictures and videos: the folder browser and the files sent (set before [demarre]). */
    @Volatile var fichiersDatv: FichiersDatvPc? = null

    /** SSTV on the air with the Pluto or the bladeRF (set before [demarre]). */
    @Volatile var emissionSstv: EmissionSstvPc? = null
    /** The SSTV cockpit (compose, queue, send one click at a time) and its way through the rig. */
    @Volatile var cockpitSstv: CockpitSstvPc? = null
    /** The sound's state for the page; « lusV » changes when more is known of what is written in the pictures: it asks for it then. */
    private fun etatSon() = JsonPc.son(son, sdr, phonie?.actif == true).put("lusV", optionsSstv?.lecture?.version ?: 0L)
    @Volatile var sstvPoste: EmissionSstvPostePc? = null
    /** The SatMe-Node joined, beyond DATV: its SDR, its transmitter. */
    @Volatile var noeudDistant: NoeudDistantPc? = null

    /** The transmitters' I/Q correction and its calibration (set before [demarre]). */
    @Volatile var iq: CalibrationIqPc? = null

    /** The station's frequency for logging programs, rigctld protocol (set before [demarre]). */
    @Volatile var rigctld: RigctldPc? = null

    /** The USB volume knob as a VFO, Linux (set before [demarre]). */
    @Volatile var molette: MoletteUsbPc? = null
    /** The box of keys on the desk (set before [demarre]). */
    @Volatile var boitier: GestionnaireBoitierPc? = null
    /** The box's programming routes (`/api/boitier/profil…`, previews, icons): this PC only. */
    @Volatile var boitierProg: ProgrammationBoitier? = null
    /** The VARA SAT modem and its card in the QO-100 tab (module « VARA SAT », off unless ticked). */
    @Volatile var varaSat: fr.f4ioz.satcombo.pc.vara.VaraSatPc? = null
    /** The antenna polarisation switch (module « Polarisation »). */
    @Volatile var polarisation: PolarisationPc? = null
    /** This PC relaying its knob to another station. */
    @Volatile var relaisMolette: RelaisMolettePc? = null

    /** The IC-9700 transmitting: PTT, microphone, power (set before [demarre]). */
    @Volatile var emissionPoste: EmissionPostePc? = null
    /** What goes with each rig: its sound cards and Icom link, kept and brought back at the connection. */
    @Volatile var memoirePoste: MemoirePostePc? = null
    /** FT8/FT4 on the air from the FT8 tab (through [emissionPoste]'s PTT). */
    @Volatile var ft8Tx: Ft8EmissionPc? = null
    @Volatile var aprsAuto: AprsAutoPc? = null
    /** How many STOPs the operator gave (FT8/FT4, APRS, CW, EME): the clock's notification watches it. */
    val stopsVus = java.util.concurrent.atomic.AtomicInteger()
    @Volatile var aprsOta: AprsOtaPc? = null
    @Volatile var horloge: HorlogeAwtrixPc? = null
    @Volatile var bandeLed: BandeYeelightPc? = null
    /** CW from the CW tab: the session's arming, one message per gesture, STOP (set before [demarre]). */
    @Volatile var cwTx: CwEmissionPc? = null
    /** « Écho de soi » of the CW tab (listening only). */
    @Volatile var echoCw: EchoCwPc? = null
    @Volatile var alignement: AlignementMonteePc? = null
    @Volatile var manipCw: ManipCwPc? = null
    @Volatile var jt65: Jt65Pc? = null
    @Volatile var jt65Tx: Jt65EmissionPc? = null
    @Volatile var dopplerEme: DopplerEmePc? = null
    @Volatile var echoEme: EchoPc? = null
    /** « Trafic satellite »: presets, memories, APRS by satellite (set before [demarre]). */
    @Volatile var traficLeo: TraficLeoPc? = null
    /** QO-100's narrow band by the Pluto: SSB, CW, digital; the uplink profiles (set before [demarre]). */
    @Volatile var emissionBe: EmissionBandeEtroitePc? = null

    /** HTTPS for the remote page: its certificate (set before [demarre]); on only when chosen, on this PC. */
    @Volatile var certificat: CertificatPc? = null
    private var socketHttps: ServerSocket? = null
    @Volatile var erreurHttps = ""; private set
    var httpsActif: Boolean
        get() = station.stockage.getBoolean("pc_https", false)
        set(v) { station.stockage.edit().putBoolean("pc_https", v).apply() }
    var httpsPort: Int
        get() = station.stockage.getInt("pc_https_port", 8443).coerceIn(1, 65535)
        set(v) { station.stockage.edit().putInt("pc_https_port", v.coerceIn(1, 65535)).apply() }
    val portHttpsReel: Int get() = socketHttps?.takeIf { !it.isClosed }?.localPort ?: 0

    /** Spoken announcements (set before [demarre]); their sentences ride the live stream. */
    @Volatile var annonces: AnnoncesPc? = null
    /** « Traduction parlée » (off unless chosen). */
    @Volatile var parole: ParolePc? = null

    /** The « Montage » page: the station's chain, its drawing lit by what happens (set before [demarre]). */
    @Volatile var montage: MontagePc? = null
    @Volatile var memoiresSdr: MemoiresSdrPc? = null
    /** The SDR tab's scan and band stack (set before [demarre]). */
    @Volatile var balayage: BalayagePc? = null
    /** « Niveau dans le temps » (set before [demarre]). */
    @Volatile var niveaux: NiveauxPc? = null
    /** The Sun's noise and the raster around it (set before [demarre]). */
    @Volatile var soleil: SoleilPc? = null
    /** « Décodeurs multiples » in the QO-100 cockpit (set before [demarre]). */
    @Volatile var canaux: CanauxPc? = null
    @Volatile var telemesure: TelemesurePc? = null
    /** The receive-only iGate (APRS tab): RF → APRS-IS, off by default. */
    @Volatile var igate: IGatePc? = null
    /** The frames heard offered to other programs (KISS TCP, AGWPE): listening only. */
    @Volatile var partage: PartageTramesPc? = null
    /** ADS-B (Avions tab) and the shared map (set before [demarre]). */
    @Volatile var adsb: AdsbPc? = null
    @Volatile var ais: AisPc? = null
    @Volatile var espace: MeteoSpatialePc? = null
    /** The satellites' cards: a photo and a summary (Wikipedia, Commons, kept on disk), SatMe's facts. */
    @Volatile var fiches: FichesSatPc? = null
    /** The ISS's live video: NASA's live of the moment (Orbites › ISS en direct). */
    @Volatile var issDirect: IssDirectPc? = null
    /** « Journal détaillé » (spectra and decodes per pass, for the report). */
    @Volatile var spectreJournal: SpectreJournalPc? = null
    @Volatile var carte: CartePc? = null
    /** The SDR's raw I/Q kept and played back (set before [demarre]). */
    @Volatile var iqSdr: IqPc? = null
    /** « Agenda › SSTV »: the campaigns and their auto-pilot (set before [demarre]). */
    @Volatile var autopilote: AutoPiloteSstvPc? = null
    @Volatile var activites: ActivitesPc? = null
    /** « Agenda › Calendrier »: the items between two instants. */
    @Volatile var calendrier: CalendrierPc? = null
    /** The SSTV gallery sorted by slide, the series' timetable (set before [demarre]). */
    @Volatile var classement: ClassementSstvPc? = null
    /** The SSTV options (missing slide's notice, retention, QSL, ARISS pack). */
    @Volatile var optionsSstv: OptionsSstvPc? = null
    /** The optional AI engines' installers (`/api/moteurs-ia`). */
    @Volatile var moteursIa: MoteursIaPc? = null
    /** « Agenda › Diplômes »: the awards, matched with the gallery and the log. */
    @Volatile var diplomes: DiplomesPc? = null
    /** « Réglages › Envoyer vers un site web »: what is sent to the owner's web site (or a folder) (set before [demarre]). */
    @Volatile var site: SitePc? = null
    /** « Assistant et domotique »: the voice assistant, Home Assistant, the site's remote commands (set before [demarre]). */
    @Volatile var commandesWeb: CommandesWebPc? = null

    /** What the « Montage » page lights: the same state the other tabs read. */
    fun lecturesMontage(): fr.f4ioz.satcombo.station.ActiviteMontage.Lectures = lecturesSimulees() ?: lecturesVives()

    /**
     * To try the page without the hardware: SATME_MONTAGE_LECTURES=a JSON file whose keys (etat, sdr, datv, qo100,
     * conversion…) stand for the routes of the same names. Read only, never set in the real station.
     */
    private fun lecturesSimulees(): fr.f4ioz.satcombo.station.ActiviteMontage.Lectures? {
        val f = System.getenv("SATME_MONTAGE_LECTURES")?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }?.takeIf { it.isFile } ?: return null
        val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return null
        return fr.f4ioz.satcombo.station.ActiviteMontage.Lectures(etat = o.optJSONObject("etat"), sdr = o.optJSONObject("sdr"), datv = o.optJSONObject("datv"),
            qo100 = o.optJSONObject("qo100"), conversion = o.optJSONObject("conversion"), icom = o.optJSONObject("icom"))
    }

    private fun lecturesVives(): fr.f4ioz.satcombo.station.ActiviteMontage.Lectures = fr.f4ioz.satcombo.station.ActiviteMontage.Lectures(
        etat = runCatching { JsonPc.etat(station, carnet) }.getOrNull(),
        sdr = sdr?.let { s -> runCatching { JsonPc.sdr(s) }.getOrNull() },
        datv = datv?.let { d -> runCatching { JsonPc.datv(d) }.getOrNull() },
        emissionDatv = emission?.let { e -> runCatching { e.json().put("ok", true) }.getOrNull() },
        emissionSstv = emissionSstv?.let { e -> runCatching { e.json().put("ok", true) }.getOrNull() },
        iq = iq?.let { i -> runCatching { i.json().put("ok", true) }.getOrNull() },
        qo100 = runCatching { JsonPc.qo100(station, false, sdr?.gammeHz) }.getOrNull(),
        lien = lien?.let { l -> JSONObject().put("on", l.actif).put("ecoute", l.ecoute).put("clients", l.nbClients) },
        boites = runCatching { boitesMontage() }.getOrNull(),
        icom = icomReseau?.let { i -> runCatching { i.json() }.getOrNull() },
        molette = molette?.let { m -> runCatching { m.json() }.getOrNull() },
        conversion = runCatching { JsonPc.tableConversion(station, sdr) }.getOrNull())

    /** What the montage's functions add to the parts' state: the tabs not about satellites, ADS-B, AIS, QO-100's channels, the scan, the listeners. */
    private fun extrasMontage(): JSONObject = JSONObject()
        .put("nonSat", JSONArray(FonctionsNonSat.choisis(station.stockage).orEmpty().toList()))
        .put("adsb", adsb?.let { a -> runCatching { a.json() }.getOrNull()?.let { j -> JSONObject().put("actif", j.optBoolean("actif")).put("source", j.optString("source")) } } ?: JSONObject.NULL)
        .put("ais", ais?.let { a -> runCatching { a.json() }.getOrNull()?.let { j -> JSONObject().put("actif", j.optBoolean("actif")).put("source", j.optString("source")) } } ?: JSONObject.NULL)
        .put("canaux", canaux?.let { k -> runCatching { k.json().optJSONArray("canaux") }.getOrNull() } ?: JSONArray())
        .put("balayage", balayage?.let { b -> runCatching { b.json().optBoolean("actif") }.getOrNull() } ?: false)
        .put("auditeurs", diffusion?.nombre() ?: 0)

    /** The programs and services beside the computer, as this PC knows them (settings, services on): nothing asked of them. */
    private fun boitesMontage(): JSONObject {
        val s = station.settings
        val o = JSONObject()
            .put("wavelog", JSONObject().put("url", s.carnetUrl.isNotBlank()).put("cle", s.carnetCle.isNotBlank()))
            .put("qrz", JSONObject().put("configure", s.qrzUser.isNotBlank() && s.qrzMdp.isNotBlank()))
            .put("psk", JSONObject().put("on", son?.psk?.actif ?: s.pskReporter).put("etat", son?.psk?.etat().orEmpty()))
            .put("telephone", JSONObject().put("connecte", telephone?.connecte == true).put("adresse", telephone?.adresse.orEmpty()))
            .put("ecoute", JSONObject().put("on", diffusion?.ecoute("sdr") == true || diffusion?.ecoute("datv") == true).put("clients", diffusion?.nombre() ?: 0))
        chatLarge?.let { c -> o.put("chat", JSONObject().put("on", c.on).put("etat", c.etat)) }
        rigctld?.let { r -> runCatching { r.json() }.getOrNull()?.let { j -> o.put("carnets", JSONObject().put("on", j.optBoolean("on")).put("clients", j.optInt("clients")).put("port", j.optInt("port"))) } }
        lien?.let { l -> o.put("lien", JSONObject().put("on", l.actif).put("clients", l.nbClients).put("port", l.port)) }
        datv?.let { d -> o.put("noeud", JSONObject().put("nom", d.nomNoeud.ifBlank { d.noeud }).put("actif", d.noeud.isNotBlank() && d.etat.actif)) }
        espace?.let { e -> runCatching { e.json() }.getOrNull()?.let { j ->
            o.put("espace", JSONObject().put("on", j.optBoolean("actif")).put("erreur", if ((j.optJSONObject("erreurs")?.length() ?: 0) > 0) "lecture en erreur" else "")
                .put("texte", j.optJSONObject("kp")?.optString("texte")?.takeIf { it.isNotBlank() }?.let { "Kp " + it } ?: ""))
        } }
        return o
    }

    /** The « Montage » page's functions: their state, and its receive gestures through the page's own routes. */
    val fonctionsMontage: FonctionsPc by lazy { FonctionsPc(station, sdr, son, datv, phonie, diffusion, { c, q -> action(c, q) }, { lecturesMontage() }, { extrasMontage() }) }

    /** The password asked of other machines when the page is open to the network (set before [demarre]). */
    @Volatile var acces: AccesDistantPc? = null

    /** This PC asking (free, as before the password); another machine needs a session. */
    @Volatile internal var estLocal: (InetAddress) -> Boolean = { it.isLoopbackAddress }

    /** « Configuration rapide », « Quoi de neuf », Réglages › Démarrage, the update check, « Déploiement » (set before [demarre]). */
    @Volatile var demarrage: DemarragePc? = null
    /** The demonstration's « Remettre à neuf » (set by Main with `--demo`): what it did. */
    @Volatile var demoReset: (() -> JSONObject)? = null

    /** QRZ.com records of the callsigns seen in DATV, and their photos (set before [demarre]). */
    @Volatile var qrzDatv: QrzDatvPc? = null
    @Volatile var qrzFiche: QrzFichePc? = null

    private val sonDistant: SonDistantPc? by lazy { diffusion?.let { SonDistantPc(it) } }
    /** The audio waterfall's rows (`/api/son/chute`), from the same sound broadcast. */
    private val chuteAudio: ChuteAudioPc? by lazy { diffusion?.let { ChuteAudioPc(it) } }
    /** Each SSTV stream's own waterfall (`/api/sstv/chutes`): the main decoder, QO-100 in parallel, the channels. */
    private val chutesSstv: ChutesSstvPc by lazy {
        ChutesSstvPc({
            val s = son
            if (s == null) emptyList() else listOf<Pair<String, ChutesSstvPc.Flux>>("p" to s.sstv, "q" to s.sstvQo100) +
                s.canauxSstv.decodeurs().map { (id, d) -> id.toString() to d }
        })
    }

    private var socket: ServerSocket? = null
    val portReel: Int get() = socket?.localPort ?: port

    /** Who drives the transmissions now, for every client ([fr.f4ioz.satcombo.datv.ControleEmission]). */
    val controle = fr.f4ioz.satcombo.datv.ControleEmission().also { it.chienLocal = station.txChienLocal }

    /** Another program sharing the rig and the mast through SatMe-PC ([partage]). */
    init { station.lecturePermise = { occupation().poste == null } }

    /** « Prise en main complète à distance » needs the remote access password ([acces]): none, it stays inactive. */
    init { station.priseEnMain.accesDefini = { acces?.defini == true } }

    /**
     * `GET /api/poste/lecture` and `/api/poste/spectre`: what the IC-9700's CI-V line says, read only, for TellusMe & co. Asking is
     * what makes SatMe-PC read (for 6 s after each request); nothing is read while a pass, the Doppler loop, QO-100, a
     * transmission, an agenda entry or the autopilot has the rig. The spectrum has the shape of `/api/icomreseau/spectre`
     * (`bas`, `haut`, `points` 0…255, `ms`, `n`) plus `modeScope`; `?cadence=` sweeps a second (1…5).
     */
    private fun lecturePoste(spectre: Boolean, q: Map<String, String>): JSONObject {
        q["cadence"]?.toIntOrNull()?.let { station.scopeParSeconde = it.coerceIn(1, 5) }
        val l = station.demandeLecture(spectre)
        val oc = occupation()
        val ic = station.posteIc9700()
        val o = JSONObject().put("ok", ic).put("ic9700", ic).put("occupe", oc.poste != null).put("raison", oc.poste ?: "")
        if (!ic) return o.put("erreur", "SatMe-PC n'a pas d'IC-9700 en CAT")
        if (!spectre) {
            val ageMs = l?.let { System.currentTimeMillis() - it.ms }
            return o.put("hz", l?.hz ?: JSONObject.NULL).put("mode", l?.mode ?: JSONObject.NULL).put("smetre", l?.smetre ?: JSONObject.NULL)
                .put("emet", l?.emet ?: JSONObject.NULL).put("ageMs", ageMs ?: JSONObject.NULL).put("bande", "MAIN")
                .put("filtre", l?.filtre ?: JSONObject.NULL).put("infos", JSONObject(station.infosRecentes().mapValues { it.value }))
        }
        val b = station.balayageRecent()
        o.put("actif", true).put("n", station.balayagesLus()).put("erreur", station.refusScope())
        if (b == null) return o.put("points", org.json.JSONArray()).also { if (oc.poste == null) it.put("raison", station.raisonSansBalayage()) }
        return o.put("bas", b.basHz).put("haut", b.hautHz).put("hors", b.horsBande).put("sub", b.sub).put("ms", b.ms)
            .put("modeScope", b.modeScope).put("points", org.json.JSONArray(b.points.map { Math.round(it * 255) }))
    }

    /** The rig's CAT functions ([FonctionsPostePc]): one cache for every page, local or remote. */
    val fonctionsPoste = FonctionsPostePc(station)

    /** The manual dial of the « Poste » tab ([CadranPostePc]). */
    val cadranPoste = CadranPostePc(station, ::occupation) { emetQuelqueChose() }

    /** « Direct (sans satellite) » ([ModeDirectPc]): the state for every tab, the pass that comes, the modules' usual frequencies. */
    val modeDirect = ModeDirectPc(station, cadranPoste, ::occupation,
        sourceSon = { son?.son?.etat?.value?.let { e -> if (!e.actif) "" else if (e.appareil == SdrPc.NOM_SOURCE) "sdr" else "carte" }.orEmpty() },
        filtre = { son?.skimmer?.filtre?.invoke() }, tonCw = { cwTx?.tonHz ?: 700 },
        cheminAprs = { traficLeo?.cheminDirect ?: fr.f4ioz.satcombo.station.ModeDirect.CHEMIN_DEFAUT },
        regleChemin = { traficLeo?.regleCheminDirect(it) ?: if (traficLeo == null) "pas d'émission APRS sur cette station" else null },
        refusAprs = { traficLeo.let { f -> if (f == null) "pas d'émission APRS sur cette station" else f.refus() ?: f.refusAprsDirect() } },
        avisAprs = { station.avisModeAprsPage(son?.aprsActif == true) }, aprsEcoute = { son?.aprsActif == true })

    private val ROUTES_PARTAGE = setOf("/api/cat/accord", "/api/rotor/pointer", "/api/rotor/pointer/stop")

    private val ROUTES_TX = setOf("/api/datv/emission/demarre", "/api/datv/emission/vie", "/api/datv/emission/arrete",
        "/api/sstv/emission/demarre", "/api/sstv/emission/vie", "/api/sstv/emission/arrete",
        "/api/sstv/cockpit/demarre", "/api/sstv/cockpit/arrete",
        "/api/poste/emission/demarre", "/api/poste/emission/vie", "/api/poste/emission/arrete",
        "/api/be/emission/demarre", "/api/be/emission/vie", "/api/be/emission/arrete")

    /** This start of SatMe-PC (`api/lancement`). */
    private val lancement = java.lang.Long.toString(System.currentTimeMillis(), 36)

    private fun emetQuelqueChose() = emission?.etat?.emet == true || emissionSstv?.etat?.emet == true || emissionPoste?.poste?.etat?.emet == true ||
        emissionBe?.emet == true || ft8Tx?.arme == true || cwTx?.etat() == CwEmissionPc.Etat.EN_EMISSION ||
        traficLeo?.emet == true || varaSat?.sessionOuverte == true || sstvPoste?.emet == true

    /** On the air at this instant (an armed but silent FT8/FT4 does not count, unlike [emetQuelqueChose]). */
    fun emetEnCeMoment(): Boolean = emission?.etat?.emet == true || emissionSstv?.etat?.emet == true || emissionPoste?.poste?.etat?.emet == true ||
        emissionBe?.emet == true || ft8Tx?.emet == true || cwTx?.etat() == CwEmissionPc.Etat.EN_EMISSION ||
        traficLeo?.emet == true || varaSat?.sessionOuverte == true || sstvPoste?.emet == true

    /**
     * The countdown to the next SSTV picture ([fr.f4ioz.satcombo.sstv.ProchaineImageSstv]) of the
     * satellite followed, while it is up (and a few minutes after its LOS, « fin du passage »);
     * `visible` false otherwise.
     */
    private fun prochaineSstv(): JSONObject {
        val x = son?.sstv ?: return JSONObject().put("visible", false)
        val e = station.etat.value
        val s = e.suivi ?: return JSONObject().put("visible", false)
        val t = System.currentTimeMillis()
        val p = e.passage?.takeIf { it.aosEpochMs <= t && t < it.losEpochMs }
            ?: e.dernierPassage?.takeIf { t >= it.losEpochMs && t - it.losEpochMs < 5 * 60_000L }
            ?: return JSONObject().put("visible", false)
        val (horaire, mode) = autopilote?.horaireDe(s.name, s.catalogNumber) ?: ("" to "")
        val etat = x.prochaine(s.name, p.aosEpochMs, p.losEpochMs, horaire, mode)
        // Nothing yet to count from, after the pass: nothing to say.
        if (etat.phase == fr.f4ioz.satcombo.sstv.ProchaineImageSstv.Phase.FIN_PASSAGE && x.images().none { it.timeMs >= p.aosEpochMs }) return JSONObject().put("visible", false)
        return fr.f4ioz.satcombo.sstv.ProchaineImageSstv.json(etat, t).put("visible", true).put("sat", s.name).put("los", p.losEpochMs)
            .put("horaire", horaire)
    }

    /** The Pluto's narrow-band PTT routes: hold (demarre, ?confirme=1 on the air), still holding (vie), release (arrete). */
    private fun actionBe(chemin: String, q: Map<String, String>, cl: fr.f4ioz.satcombo.datv.ControleEmission.Client): JSONObject {
        val b = emissionBe ?: return JSONObject().put("ok", false).put("absent", true)
        return when {
            chemin.endsWith("/demarre") -> b.appuie(cl.id, cl.distant, cl.adresse, q["confirme"] == "1", q["voix"]?.toIntOrNull())?.let { JSONObject().put("ok", false).put("erreur", it) }
                ?: b.json(cl.id).put("local", !cl.distant)
            chemin.endsWith("/vie") -> if (b.vie(cl.id)) b.json(cl.id).put("local", !cl.distant) else JSONObject().put("ok", false).put("erreur", "PTT non tenu par ce client")
            else -> { b.relache("relâché"); b.json(cl.id).put("local", !cl.distant) }
        }
    }

    /** The rig's PTT routes: hold (demarre), still holding (vie), release (arrete). */
    private fun actionPoste(chemin: String, cl: fr.f4ioz.satcombo.datv.ControleEmission.Client): JSONObject {
        val p = emissionPoste ?: return JSONObject().put("ok", false).put("absent", true)
        return when {
            chemin.endsWith("/demarre") -> p.appuie(cl.id, cl.distant, cl.adresse)?.let { JSONObject().put("ok", false).put("erreur", it) } ?: p.json(cl.id)
            chemin.endsWith("/vie") -> if (p.vie(cl.id)) p.json(cl.id) else JSONObject().put("ok", false).put("erreur", "PTT non tenu par ce client")
            else -> { p.relache("relâché"); p.json(cl.id) }
        }
    }

    /**
     * The KISS radio's transmitting: arming, disarming and one frame. Arming
     * and sending are a **gesture**: a POST from this PC itself (its own
     * address) and from this page's own origin, never from another machine,
     * another site's page or a program without the page's origin header
     * ([estUnGesteLocal]). Disarming is always allowed (the safe direction).
     */
    private fun kissTx(chemin: String, r: RequeteHttp.Requete, q: Map<String, String>, local: Boolean): JSONObject {
        fun non(m: String) = JSONObject().put("ok", false).put("erreur", m)
        val k = kiss ?: return non("pas de poste KISS")
        val a = k.armement ?: return non("garde d'émission absente")
        val geste = estUnGesteLocal(r, local)
        if (r.methode != "POST") return non("POST seulement")
        if (!geste) {
            a.journalise("APRS (TH-D72)", "refusé : pas un clic de la page de ce PC")
            return non("seulement par un clic sur la page de ce PC (pas depuis un autre appareil, ni un autre site, ni un programme)")
        }
        val err = kotlinx.coroutines.runBlocking {
            k.emet(q["type"].orEmpty(), q["dest"].orEmpty(), q["texte"].orEmpty(), q["numero"] == "1",
                q["chemin"].orEmpty(), q["confirme"] == "1", q["pos"], geste = true)
        }
        return (if (err != null) non(err) else JSONObject().put("ok", true).put("message", k.envoi)).put("tx", a.json())
    }

    /**
     * The CW tab's transmitting: arming and sending are a **gesture** (see [estUnGesteLocal]); STOP and disarming are the safe
     * direction and accepted from anyone, any time. Settings (speed, maximum duration, simulation, memories) from this PC only.
     * GET reads the state.
     */
    /** An EME contact noted into the log: a click of this PC's page, the frequency read from the rig. */
    /** « Fréquences FT4/FT8 »: action = applique (id), enregistre (id, norad, nom, mode, descente, montee, modePoste, note, inverse), duplique, supprime, retablis. */
    /** Why the rig's module (and so its mode) may not be switched now: it transmits (anyone's PTT, FT4, a CW text). Null: it may. */
    private fun refusBascule(): String? =
        (if (runCatching { station.posteEmet() }.getOrDefault(true) || station.texteCwTenu())
            "le poste émet : pas de changement de mode pendant une émission ; réessaie à la fin" else null)
            ?.also { station.annonce("Changement de mode refusé", it, alerte = true) }

    /**
     * The decoders on the rig's sound that cannot work in the mode [active] asks for, stopped ([fr.f4ioz.satcombo.station.ModuleTrafic]).
     * This lot: CW and FT4/FT8 (FT8 and FT4 together stay one decoder). The stopped ones, for the page's line.
     */
    private fun arreteIncompatibles(s: SonStation, active: fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur): List<fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur> {
        val cw = fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.CW
        val ft = fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.FT
        // « Direct (sans satellite) »: the APRS of the ground is a module of the rig too (FM), stopped for CW or FT4/FT8 and the other way round.
        val aprs = fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.APRS
        val actifs = buildList { if (s.cw.actif) add(cw); if (s.ft8.enMarche) add(ft); if (station.etat.value.direct && s.aprsActif) add(aprs) }
        val stop = fr.f4ioz.satcombo.station.ModuleTrafic.aArreter(active, actifs)
        if (cw in stop) { s.cw.actif = false; s.skimmer.actif = false }
        if (ft in stop) s.ft8.arrete()
        if (aprs in stop) s.aprsActif = false
        return stop
    }

    private fun prereglagesFtRoute(q: Map<String, String>): JSONObject {
        val m = station.catalogueFt()
        val id = q["id"].orEmpty()
        when (q["action"]) {
            "applique" -> {
                refusBascule()?.let { return JSONObject().put("ok", false).put("erreur", it) }
                // « Direct (sans satellite) »: a preset is a satellite's pair of frequencies; nothing of it is followed or written on the ground.
                if (station.etat.value.direct) return JSONObject().put("ok", false)
                    .put("erreur", "mode direct : un préréglage FT4/FT8 est celui d'un satellite ; quitte le mode direct, ou règle la fréquence au cadran")
                // The transmitter followed now, kept to come back to when FT4/FT8 stops (module-frequence-popup).
                station.noteRetourAvantFt()
                val (ok, dit) = station.appliquePrereglage(id)
                // An FT4/FT8 preset chosen (RS-44's FT4): the FT4/FT8 module activated, as its decoder would be.
                if (ok) son?.let { s -> station.ft8ChoisiParLOperateur(m.trouve(id)?.mode ?: s.ft8.mode, arreteIncompatibles(s, fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.FT)) }
                return JSONObject().put("ok", ok).put(if (ok) "dit" else "erreur", dit)
            }
            "enregistre" -> {
                val dl = fr.f4ioz.satcombo.data.EmetteurPerso.hz(q["descente"]) ?: return JSONObject().put("ok", false).put("erreur", "descente invalide (en MHz, ex. 435,612)")
                val ulTexte = q["montee"].orEmpty()
                val ul = if (ulTexte.isBlank()) null else (fr.f4ioz.satcombo.data.EmetteurPerso.hz(ulTexte) ?: return JSONObject().put("ok", false).put("erreur", "montée invalide (en MHz, ou vide : calculée par le transpondeur)"))
                val p = fr.f4ioz.satcombo.data.PrereglageFt.Prereglage(id, q["norad"]?.trim()?.toIntOrNull() ?: 0, q["nom"].orEmpty().trim(),
                    q["mode"].orEmpty().uppercase(), dl, ul, fr.f4ioz.satcombo.data.EmetteurPerso.mode(q["modePoste"]) ?: "", q["note"].orEmpty().trim(), q["inverse"] == "1")
                m.enregistre(p)?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "duplique" -> if (m.duplique(id) == null) return JSONObject().put("ok", false).put("erreur", "préréglage inconnu")
            "supprime" -> if (!m.supprime(id)) return JSONObject().put("ok", false).put("erreur", "préréglage inconnu")
            "retablis" -> if (!m.retablis(id)) return JSONObject().put("ok", false).put("erreur", "seul un préréglage livré se rétablit")
            else -> return JSONObject().put("ok", false).put("erreur", "action inconnue")
        }
        station.persoChange()
        // The satellite followed has its transmitter list read again: the presets are in it.
        station.etat.value.suivi?.catalogNumber?.let { station.relisEmetteurs(setOf(it)) }
        return JSONObject().put("ok", true)
    }

    /**
     * APRS OTA: GET reads the card's state. POST: action = commande (cmd, hote, texte, quand, voie « kiss » or « satellite », chemin, confirme) sends ONE
     * frame (a click of this PC's page, the frame senders' own guards), position (voie, pos « floue » or « exacte », texte) the beacon the bot awaits,
     * noter (i, voie) logs a finished QSO, reglage (auto), repos.
     */
    /** `api/aprs/chemins`: the satellites' paths, read by anyone, set from this PC's own page only (a path is part of what is sent). */
    private fun cheminsRoute(r: RequeteHttp.Requete, q: Map<String, String>, local: Boolean): JSONObject {
        val c = cheminsAprs ?: return JSONObject().put("absent", true)
        if (r.methode != "POST") return c.json()
        val refus = if (!local) "le chemin se règle depuis la page de ce PC" else c.regle(q["cle"].orEmpty(), q["chemin"].orEmpty())
        return c.json().put("ok", refus == null).put("erreur", refus ?: JSONObject.NULL)
    }

    /**
     * `api/lieux`: the station's places. Read by anyone; changed (`action` =
     * releve, marque, choisir, ajouter, supprimer, importer) from this PC's
     * own page only — a place moves the station and brings contacts in.
     */
    private fun lieuxRoute(r: RequeteHttp.Requete, q: Map<String, String>, local: Boolean): JSONObject {
        val l = lieuxStation ?: return JSONObject().put("absent", true)
        if (r.methode != "POST") return l.json()
        if (!local) return l.json().put("ok", false).put("erreur", "les lieux se règlent depuis la page de ce PC")
        if (q["action"] == "importer") {
            val b = kotlinx.coroutines.runBlocking { l.importeMarques() }
            return l.json().put("ok", b.optBoolean("ok")).put("erreur", b.optString("erreur")).put("bilan", b.optString("bilan"))
        }
        val refus = when (q["action"]) {
            "releve" -> kotlinx.coroutines.runBlocking { l.releve() }
            "marque" -> l.marque(q["cle"].orEmpty(), q["actif"] == "1")
            "choisir" -> l.choisit(q["cle"].orEmpty())
            "ajouter" -> l.ajoute(q["nom"].orEmpty(), q["carres"].orEmpty(), q["indicatif"].orEmpty())
            "supprimer" -> l.supprime(q["cle"].orEmpty())
            else -> "action inconnue"
        }
        return l.json().put("ok", refus == null).put("erreur", refus ?: "")
    }

    /** `api/aprs/album`: the passes heard over a year as an album ([fr.f4ioz.satcombo.aprs.AlbumPassages]); read only. */
    private fun albumRoute(): JSONObject {
        val e = station.etat.value
        return fr.f4ioz.satcombo.demo.ApiDefisAprs.album(son?.aprs?.archives(365).orEmpty(), station.settings.callsign, e.observateur?.latDeg, e.observateur?.lonDeg)
    }

    /** `api/aprs/defis`: the goals of the ISS's next pass, the last pass heard, the tally ([fr.f4ioz.satcombo.aprs.DefisPassage]); read only. */
    private fun defisRoute(): JSONObject {
        val maintenant = System.currentTimeMillis()
        val e = station.etat.value
        val iss = e.passages.firstOrNull { it.catalogNumber == 25544 && it.losEpochMs > maintenant - 120_000L }
        return fr.f4ioz.satcombo.demo.ApiDefisAprs.json(son?.aprs?.archives(30).orEmpty(), station.settings.callsign, e.observateur?.latDeg, e.observateur?.lonDeg,
            maintenant, iss?.aosEpochMs, iss?.losEpochMs, iss?.maxElevationDeg) { t -> station.positionSatellite(25544, t)?.azimuthDeg }
    }

    /** `api/aprs/telemesure`: the stations that send telemetry, or (`id`) one station's channels and points; read only. */
    private fun telemesureRoute(q: Map<String, String>): JSONObject {
        val p = son?.aprs?.archives(30).orEmpty()
        val id = q["id"].orEmpty().trim()
        return if (id.isEmpty()) fr.f4ioz.satcombo.demo.ApiTelemesureAprs.stations(p) else fr.f4ioz.satcombo.demo.ApiTelemesureAprs.serie(id, p)
    }

    private fun otaRoute(r: RequeteHttp.Requete, q: Map<String, String>, local: Boolean): JSONObject {
        fun non(m: String) = JSONObject().put("ok", false).put("erreur", m)
        val o = aprsOta ?: return JSONObject().put("ok", false).put("absent", true)
        o.maj()
        if (r.methode != "POST") return o.json()
        val geste = estUnGesteLocal(r, local)
        val voie = if (q["voie"] == "satellite") "satellite" else "kiss"
        val erreur: String? = when (q["action"]) {
            "commande" -> o.envoie(q["cmd"].orEmpty(), q, voie, geste)
            "position" -> o.position(voie, q["pos"].orEmpty(), q["texte"].orEmpty(), q["chemin"].orEmpty(), q["confirme"] == "1", geste)
            "noter" -> if (!local) "seulement depuis la page de ce PC" else o.noter(q["i"]?.toIntOrNull() ?: -1, voie)
            "reglage" -> if (!local) "seulement depuis la page de ce PC" else { o.auto = q["auto"] == "1"; null }
            "repos" -> { o.repos(); null }
            else -> "action inconnue"
        }
        return (if (erreur != null) non(erreur) else JSONObject().put("ok", true)).put("ota", o.json())
    }

    /** « Mes satellites » (Réglages › Satellites): action = ajoute (nom, norad, source, texte, url, emetteurs), supprime (norad) or actualise. */
    private fun mesSatellitesRoute(q: Map<String, String>): JSONObject {
        val m = station.mesSatellites()
        when (q["action"]) {
            "ajoute" -> {
                val r = m.ajoute(q["nom"].orEmpty(), q["norad"]?.trim()?.toIntOrNull(), q["source"].orEmpty().ifBlank { "elements" },
                    q["texte"].orEmpty(), q["url"].orEmpty().trim(), q["emetteurs"].orEmpty())
                if (r.erreur != null) return JSONObject().put("ok", false).put("erreur", r.erreur)
                station.persoChange()
                return JSONObject().put("ok", true).put("dit", r.dit)
            }
            "supprime" -> {
                if (!m.supprime(q["norad"]?.trim()?.toIntOrNull() ?: -1)) return JSONObject().put("ok", false).put("erreur", "satellite inconnu")
                station.persoChange()
            }
            "actualise" -> { val n = m.actualise(); if (n > 0) station.persoChange(); return JSONObject().put("ok", true).put("dit", "$n mis à jour") }
            else -> return JSONObject().put("ok", false).put("erreur", "action inconnue")
        }
        return JSONObject().put("ok", true)
    }

    private fun emeQsoRoute(r: RequeteHttp.Requete, q: Map<String, String>, local: Boolean): JSONObject {
        fun non(m: String) = JSONObject().put("ok", false).put("erreur", m)
        if (r.methode != "POST") return non("POST seulement")
        if (!estUnGesteLocal(r, local)) return non("seulement par un clic sur la page de ce PC")
        val c = carnet ?: return non("carnet indisponible")
        val e = station.stationCat.etat.value
        val err = c.ajouteEme(q["c"].orEmpty(), q["l"].orEmpty(), q["rs"].orEmpty(), q["rr"].orEmpty(), q["n"].orEmpty(), e.monteeHz?.let { station.posteTxCat(it) } ?: e.descenteHz)
        return if (err == null) JSONObject().put("ok", true) else non(err)
    }

    /** The Moon's Doppler on the rig: settings from this PC only, started by a click of this PC's page, stopped from this PC. */
    private fun emeDopplerRoute(r: RequeteHttp.Requete, q: Map<String, String>, local: Boolean): JSONObject {
        val dp = dopplerEme ?: return JSONObject().put("ok", false).put("absent", true)
        if (r.methode != "POST") return dp.json()
        if (!local) return JSONObject().put("ok", false).put("interdit", true).put("erreur", "ce réglage se change seulement sur le PC de la station")
        q["mode"]?.let { dp.mode = it }
        q["nominal"]?.toLongOrNull()?.let { dp.nominalHz = it }
        q["dx"]?.let { dp.dx = it }
        val err = when (q["actif"]) {
            "1" -> if (!estUnGesteLocal(r, local)) "le suivi du poste se démarre par un clic sur la page de ce PC" else dp.demarre()
            "0" -> { dp.arrete("arrêté par l'opérateur"); null }
            else -> null
        }
        val o = dp.json()
        return if (err != null) o.put("ok", false).put("erreur", err) else o
    }

    /** The echo test's reading: the tone and the average cleared from this PC only. */
    private fun emeEchoRoute(r: RequeteHttp.Requete, q: Map<String, String>, local: Boolean): JSONObject {
        val ec = echoEme ?: return JSONObject().put("ok", false).put("absent", true)
        if (r.methode == "POST") {
            if (!local) return JSONObject().put("ok", false).put("interdit", true).put("erreur", "ce réglage se change seulement sur le PC de la station")
            q["ton"]?.toIntOrNull()?.let { ec.tonHz = it }
            if (q["efface"] == "1") ec.efface()
        }
        return ec.json()
    }

    /** EME JT65 on the air: arming and sending are a gesture of this PC's page; STOP and disarming are the safe direction, from anyone. */
    private fun emeTxRoute(r: RequeteHttp.Requete, q: Map<String, String>, local: Boolean): JSONObject {
        fun non(m: String) = JSONObject().put("ok", false).put("erreur", m)
        val tx = jt65Tx ?: return non("pas d'émission EME").put("absent", true)
        if (r.methode != "POST") return tx.json()
        val geste = estUnGesteLocal(r, local)
        when (q["action"]) {
            "stop" -> { stopsVus.incrementAndGet(); tx.arrete("STOP"); return tx.json() }
            "envoie" -> {
                val err = tx.envoie(q["type"].orEmpty(), q["dx"].orEmpty(), q["texte"].orEmpty(), q["paire"] != "0", q["fois"]?.toIntOrNull() ?: 1, geste)
                return (if (err != null) non(err) else JSONObject().put("ok", true)).put("tx", tx.json())
            }
            "reglage" -> {
                if (!local) return non("ce réglage se change seulement sur le PC de la station")
                q["niveau"]?.toIntOrNull()?.let { tx.niveauDb = it }
                q["df"]?.toIntOrNull()?.let { tx.dfHz = it }
                q["sousMode"]?.toIntOrNull()?.let { tx.sousMode = it }
                q["donnees"]?.let { tx.donnees = it == "1" }
                // The real way is chosen only by a gesture of the page, never by a script.
                q["simulation"]?.let { v -> if (v == "0" && !geste) return non("la voie réelle se choisit par un clic sur la page de ce PC") else tx.simulation = v != "0" }
                return tx.json()
            }
        }
        return non("action inconnue")
    }

    /**
     * `/api/alignement`: GET reads. POST with one action: `cw` (measure the echo of the CW message just sent), `tune` (one short carrier,
     * through the FT8/FT4 Tune and its guards, then measure), `applique`, `annule`, `plafond=` (the setting, this PC only). Every action
     * needs a click of this PC's own page ([estUnGesteLocal]); `stop` (from anyone) stops a Tune under way and releases the PTT.
     */
    private fun alignementRoute(r: RequeteHttp.Requete, q: Map<String, String>, local: Boolean, hote: String, ici: Boolean = local): JSONObject {
        fun non(m: String) = JSONObject().put("ok", false).put("erreur", m)
        val a = alignement ?: return non("pas d'alignement").put("absent", true)
        if (r.methode != "POST") return a.json()
        if (q["stop"] == "1") { stopsVus.incrementAndGet(); ft8Tx?.arrete("arrêt demandé"); return a.json() }
        val geste = estUnGesteLocal(r, local)
        q["plafond"]?.toIntOrNull()?.let { if (!local) return non("ce réglage se change seulement sur le PC de la station"); a.plafondHz = it }
        val err: String? = when {
            q["cw"] == "1" -> a.mesureCw(geste)
            q["tune"] == "1" -> {
                // The same rules as the FT8/FT4 Tune: nothing over another transmission, and the controller's say for another device.
                val cl = fr.f4ioz.satcombo.datv.ControleEmission.Client(q["client"].orEmpty().take(40).ifBlank { "ip:$hote" }, !ici, hote)
                controle.refus(cl, emetQuelqueChose()) ?: a.tuneEtMesure(geste).also { if (it == null) controle.prend(cl, "Alignement") }
            }
            q["applique"] == "1" -> a.applique(geste)
            // « Se caler sur le correspondant »: a frequency set by a click, nothing keyed.
            q["cale"] != null -> q["cale"]?.toDoubleOrNull()?.let { a.caleSur(it, geste) } ?: "note inconnue"
            q["annule"] == "1" -> a.annule(geste)
            else -> null
        }
        return a.json().also { if (err != null) it.put("ok", false).put("erreur", err) }
    }

    private fun cwTxRoute(chemin: String, r: RequeteHttp.Requete, q: Map<String, String>, local: Boolean): JSONObject {
        fun non(m: String) = JSONObject().put("ok", false).put("erreur", m)
        val cw = cwTx ?: return non("pas d'émission CW").put("absent", true)
        // The preview sends nothing: GET or POST, from anyone who may read the page.
        if (chemin == "/api/cw/tx/apercu") return cw.apercu(q["texte"].orEmpty(), q["wpm"]?.toIntOrNull())
        // The CW panel's own poll says it is shown: the rig's break-in is read again while it is (never for the header's pill).
        if (r.methode != "POST") { if (q["panneau"] == "1") cw.vuPanneau(); return cw.json() }
        val geste = estUnGesteLocal(r, local)
        when (chemin) {
            "/api/cw/tx/stop" -> { stopsVus.incrementAndGet(); cw.stop(); return cw.json() }
            "/api/cw/tx/envoie" -> {
                val err = cw.envoie(q["m"]?.toIntOrNull()?.minus(1), q["texte"], geste, q["confirme"] == "1", q["wpm"]?.toIntOrNull())
                return (if (err != null) non(err) else JSONObject().put("ok", true)).put("tx", cw.json())
            }
            "/api/cw/tx/reglage" -> {
                if (!local) return non("ce réglage se change seulement sur le PC de la station")
                q["wpm"]?.toIntOrNull()?.let { cw.wpm = it }
                // « Même vitesse »: the speed measured on the station chosen, taken for mine (a setting, nothing sent).
                q["wpmComme"]?.let { m -> fr.f4ioz.satcombo.cw.emission.VitesseCw.memeVitesse(m.toDoubleOrNull())?.let { cw.wpm = it } ?: return non("pas de vitesse mesurée sur cette station") }
                q["manip"]?.let { cw.manipPoste = it == "1" }
                q["duree"]?.toIntOrNull()?.let { cw.dureeMaxS = it }
                // The CW keyed as a tone (the rig's sound, the Pluto): edges and weight, this PC's.
                q["rampe"]?.toDoubleOrNull()?.let { cw.rampeSonMs = it }
                q["poids"]?.toIntOrNull()?.let { cw.poidsSon = it }
                // The paddles from the page (the tone ways): iambic A/B or a straight key, swapped, the break-in's hold.
                q["palettes"]?.let { cw.palettes = it }
                q["inverse"]?.let { cw.palettesInverse = it == "1" }
                q["maintien"]?.toIntOrNull()?.let { cw.maintienMs = it }
                q["ton"]?.toIntOrNull()?.let { cw.tonHz = it }
                q["sidetone"]?.let { cw.sidetone = it == "1" }
                q["lui"]?.let { cw.lui = fr.f4ioz.satcombo.domain.MacrosCw.indicatif(it) }
                // A decoded word clicked: {CALL}/{LUI} when it is shaped like a callsign, and the report from its signal ([ChampsCw]).
                q["appel"]?.let { m ->
                    val c = fr.f4ioz.satcombo.cw.emission.ChampsCw.indicatif(m) ?: return non("« " + m.take(16) + " » n'est pas un indicatif").put("tx", cw.json())
                    cw.lui = c
                    q["snr"]?.toDoubleOrNull()?.let { cw.rst = fr.f4ioz.satcombo.cw.emission.ChampsCw.rst(it) }
                }
                q["nom"]?.let { cw.nom = it }
                q["qth"]?.let { cw.qth = it }
                q["nr"]?.toIntOrNull()?.let { cw.nr = it }
                q["rst"]?.let { cw.rst = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(3).ifBlank { "599" } }
                // The real keyer is chosen only by a gesture of the page, never by a script.
                q["simulation"]?.let { v -> if (v == "0" && !geste) return non("la voie réelle se choisit par un clic sur la page de ce PC") else cw.simulation = v != "0" }
                q["memoire"]?.toIntOrNull()?.let { n -> cw.changeMemoire(n - 1, q["nom"].orEmpty(), q["texteMemoire"].orEmpty()) }
                // « Break-in pour la CW » (semi, full, ne pas toucher) and « le laisser activé »: this PC's preferences.
                q["bkcw"]?.toIntOrNull()?.let { cw.breakInCw = it }
                q["bklaisse"]?.let { cw.breakInLaisse = it == "1" }
                // The rig's own settings, by a click of this page only: its break-in, the mode of the leg that transmits.
                q["breakin"]?.toIntOrNull()?.let { n -> cw.regleBreakIn(n, geste)?.let { return non(it).put("tx", cw.json()) } }
                q["monteecw"]?.let { v -> cw.monteeCw(v == "1", geste)?.let { return non(it).put("tx", cw.json()) } }
                return cw.json()
            }
        }
        return non("route inconnue")
    }

    /**
     * True for a click on this PC's own page: the request comes from this
     * machine (loopback) — or from a logged-in remote page under « Prise en
     * main complète à distance » ([PriseEnMainPc], what [local] says) —,
     * carries the page's own `Origin` (a browser always sends it on a POST;
     * a script without it is refused) and the page's marker header.
     */
    internal fun estUnGesteLocal(r: RequeteHttp.Requete, local: Boolean): Boolean {
        if (!local || r.methode != "POST") return false
        val origine = r.entetes["origin"]
        if (origine.isNullOrBlank() || !SonDistantPc.origineAdmise(origine, r.entetes["host"])) return false
        return r.entetes["x-satme-geste"] == "clic"
    }

    /** A transmission route through the controller's rules, then as before. */
    private fun controleTx(chemin: String, methode: String, q: Map<String, String>, cl: fr.f4ioz.satcombo.datv.ControleEmission.Client, geste: Boolean = false): JSONObject {
        fun etat() = controle.json(cl).put("ok", true)
            .put("datv", emission?.etat?.let { e -> JSONObject().put("emet", e.emet).put("khz", e.frequenceKhz).put("parNoeud", e.parNoeud).put("emetteur", e.emetteur.libelle) } ?: JSONObject.NULL)
            .put("sstv", emissionSstv?.etat?.let { e -> JSONObject().put("emet", e.emet).put("hz", e.frequenceHz).put("parNoeud", e.parNoeud).put("emetteur", e.emetteur.libelle) } ?: JSONObject.NULL)
        if (chemin == "/api/emission/controle") {
            if (methode == "POST" && q["confirme"] == "1") controle.confirme(cl)
            return etat()
        }
        val poste = chemin.startsWith("/api/poste/")
        val be = chemin.startsWith("/api/be/")
        val quoi = if (poste) "IC-9700" else if (be) "BLU Pluto" else if (chemin.startsWith("/api/datv/")) "DATV" else "SSTV"
        fun faire() = if (poste) actionPoste(chemin, cl) else if (be) actionBe(chemin, q, cl)
            else if (chemin.startsWith("/api/sstv/cockpit/")) actionCockpit(chemin, q, geste, cl) else action(chemin, q)
        return when {
            chemin.endsWith("/demarre") -> {
                controle.refus(cl, emetQuelqueChose())?.let { return JSONObject().put("ok", false).put("erreur", it).put("controle", controle.json(cl)) }
                val r = runCatching { faire() }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                if (r.optBoolean("ok", true)) controle.prend(cl, quoi)
                r
            }
            // Only the controller's « still there » keeps the transmission.
            chemin.endsWith("/vie") -> if (controle.vie(cl)) faire() else JSONObject().put("ok", false).put("erreur", "un autre client pilote l'émission")
            // STOP: always, from anyone.
            else -> faire().also { if (!emetQuelqueChose()) controle.libere() }
        }
    }

    /**
     * « Créneau qui semble libre / occupé » for the DATV uplink set now, from
     * the ground station's spectrum: a hint for the page, never a permission.
     */
    private fun indiceDatv(e: EmissionDatvPc): JSONObject {
        val l = large
        val notre = if (e.etat.emet && !e.etat.chargeFictive && !e.etat.interieur) e.etat.frequenceKhz + fr.f4ioz.satcombo.datv.PlanQo100.DECALAGE_KHZ else null
        val k = if (e.etat.emet) e.etat.frequenceKhz else e.frequenceKhz
        val c = l?.indice(k, e.srKs, e.rolloffEffectif.alpha, notre, station.settings.callsign)
            ?: fr.f4ioz.satcombo.datv.CreneauxDatv.indice(k, e.srKs, e.rolloffEffectif.alpha, null, notreDescenteKhz = notre, indicatif = station.settings.callsign)
        return fr.f4ioz.satcombo.datv.CreneauxDatv.json(c)
    }

    /** The decoded line the page answers (double-click): its text, callsigns, grid, SNR, frequency and slot. */
    private fun recuFt8(q: Map<String, String>, mode: String): fr.f4ioz.satcombo.domain.Ft8Qso.Recu {
        val t = q["t"]?.toLongOrNull() ?: error("créneau de la ligne manquant")
        val ft4 = mode == "FT4"
        return fr.f4ioz.satcombo.domain.Ft8Qso.Recu(q["repond"].orEmpty(), q["de"]?.ifBlank { null }, q["a"]?.ifBlank { null },
            q["loc"]?.ifBlank { null }, q["db"]?.toIntOrNull() ?: -10, q["hz"]?.toIntOrNull() ?: 0, t,
            fr.f4ioz.satcombo.domain.Ft8Qso.estPaire(fr.f4ioz.satcombo.domain.Ft8Qso.tranche(t, ft4)))
    }

    /**
     * A measurement on our own downlink: the Pluto's error ([quoi] "pluto"),
     * or the IC-9700 chain's uplink oscillator ("poste": the rig keyed in CW
     * by SatMe, its carrier heard) — the latter stored in the chain.
     */
    private fun mesureBe(b: EmissionBandeEtroitePc, quoi: String): JSONObject {
        if (quoi != "poste") return b.mesureCorrection()
        val p = emissionPoste
        if (p == null || !p.poste.etat.emet) return JSONObject().put("ok", false).put("erreur", "mettre l'IC-9700 en émission (CW, porteuse) par SatMe d'abord")
        val q = station.qo100.etat.value
        val f = station.stationCat.etat.value.monteeHz?.let { station.posteTxCat(it) }
            ?: return JSONObject().put("ok", false).put("erreur", "fréquence d'émission du poste inconnue")
        val (ol, msg) = b.mesureOlPoste(f, q.descenteHz)
        if (ol == null) return JSONObject().put("ok", false).put("erreur", msg)
        station.qo100.poseOl(false, ol)
        return JSONObject().put("ok", true).put("ol", ol).put("message", "$msg — gardé dans la chaîne « " + q.chaine + " »")
    }

    fun demarre() {
        satCsn   // the S.A.T. watch begins (it asks nothing unless the rotor link is one)
        // A remote controller gone silent: the transmissions stopped within its watchdog; nobody holds once all stopped.
        thread(isDaemon = true, name = "satme-controle-tx") {
            while (socket?.isClosed != true) {
                runCatching {
                    if (!emetQuelqueChose()) controle.libere()
                    else controle.perdu()?.let { r -> ft8Tx?.arrete(r); emission?.arrete(r); emissionSstv?.arrete(r); cockpitSstv?.arrete(r); emissionPoste?.relache(r); emissionBe?.relache(r); varaSat?.stop(r); controle.libere() }
                }
                Thread.sleep(200)
            }
        }
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(if (reseau) InetSocketAddress(port) else InetSocketAddress(InetAddress.getLoopbackAddress(), port))
        socket = s
        ecoute(s, "satme-web")
        relanceHttps()
    }

    private fun ecoute(s: ServerSocket, nom: String) {
        thread(isDaemon = true, name = nom) {
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: continue
                thread(isDaemon = true, name = "$nom-client") { runCatching { sert(c) }; runCatching { c.close() } }
            }
        }
    }

    /**
     * The HTTPS port opened, closed or moved as the settings say: the same
     * page and routes, the same password, over TLS with this PC's
     * self-signed certificate. Plain http stays as it was.
     */
    @Synchronized fun relanceHttps() {
        runCatching { socketHttps?.close() }
        socketHttps = null
        erreurHttps = ""
        val cert = certificat ?: return
        if (!httpsActif || socket?.isClosed != false) return
        try {
            val ss = cert.contexte().serverSocketFactory.createServerSocket() as javax.net.ssl.SSLServerSocket
            ss.reuseAddress = true
            ss.bind(if (reseau) InetSocketAddress(httpsPort) else InetSocketAddress(InetAddress.getLoopbackAddress(), httpsPort))
            socketHttps = ss
            ecoute(ss, "satme-https")
        } catch (e: Exception) {
            erreurHttps = "port " + httpsPort + " : " + (e.message ?: e.javaClass.simpleName)
        }
    }

    /** Réglages › Accès à distance › HTTPS: its state; [local] sees the settings it may change. */
    private fun jsonHttps(local: Boolean, r: RequeteHttp.Requete): JSONObject {
        val c = certificat ?: return JSONObject().put("ok", false).put("absent", true)
        val o = JSONObject().put("ok", true).put("on", httpsActif).put("port", httpsPort).put("ecoute", portHttpsReel).put("reseau", reseau)
            .put("erreur", erreurHttps).put("local", local).put("ici", r.entetes["host"].orEmpty())
        if (httpsActif || c.fichier.exists()) runCatching { val x = c.certificat()
            o.put("empreinte", CertificatPc.empreinte(x)).put("jusqua", x.notAfter.time)
                .put("noms", JSONArray(runCatching { x.subjectAlternativeNames.map { it[1].toString() } }.getOrDefault(emptyList()))) }
        return o
    }

    private fun reglageHttps(q: Map<String, String>): String? {
        q["port"]?.let { t ->
            val v = t.toIntOrNull() ?: return "port non reconnu"
            if (v !in 1024..65535 || v == portReel) return "port 1024 à 65535, autre que celui de la page"
            httpsPort = v
        }
        q["on"]?.let { httpsActif = it == "1" }
        relanceHttps()
        return null
    }

    fun arrete() { runCatching { socket?.close() }; runCatching { socketHttps?.close() } }

    /**
     * The page kept up to date as things change (server-sent events): the
     * station, the sound, the dongle and its spectrum, each sent when it
     * changed — no more waiting for the page's next question. Topics in ?t=
     * (etat, son, sdr, spectre; span and n for the spectrum). The stream
     * ends when the page goes.
     */
    private fun flux(c: Socket, sortie: java.io.OutputStream, q: Map<String, String>) {
        c.soTimeout = 0
        val sujets = q["t"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val span = q["span"]?.toIntOrNull() ?: 48_000
        val n = q["n"]?.toIntOrNull() ?: 512
        val dx = q["dx"]?.toIntOrNull() ?: 0
        // « Mode distant »: the spectrum at most [fps] times a second, its levels in one byte each (q=8).
        val spectreMs = q["fps"]?.toIntOrNull()?.takeIf { it in 1..60 }?.let { 1000L / it } ?: 0L
        val octets = q["q"] == "8"
        runCatching { sortie.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream; charset=utf-8\r\nCache-Control: no-store\r\nConnection: close\r\nX-Accel-Buffering: no\r\n\r\nretry: 2000\n\n".toByteArray()); sortie.flush() }
            .onFailure { return }
        val envoyes = HashMap<String, String>()
        fun envoie(sujet: String, json: String): Boolean {
            if (envoyes[sujet] == json) return true
            envoyes[sujet] = json
            return runCatching { sortie.write("event: $sujet\ndata: $json\n\n".toByteArray(Charsets.UTF_8)); sortie.flush() }.isSuccess
        }
        // What the station's state is made of: built again when one of them moved, else each second.
        var refs: List<Any?> = emptyList()
        var etatMs = 0L; var sonMs = 0L; var sdrMs = 0L; var spectreTrames = -1L; var veilleMs = 0L; var spectreVu = 0L
        var refSon: Any? = null
        var cwVersion = -1L; var cwMs = 0L
        // The page reconnecting (a tab changed) says the last one it had: none lost between two streams.
        var annonceVu = q["an"]?.toLongOrNull()?.takeIf { it >= 0 } ?: annonces?.dernierSeq ?: -1L
        var paroleVu = q["pa"]?.toLongOrNull()?.takeIf { it >= 0 } ?: parole?.dernierSeq ?: -1L
        while (true) {
            val maintenant = System.currentTimeMillis()
            if ("etat" in sujets) {
                val r = listOf(station.etat.value, station.stationCat.etat.value, station.stationRotor.etat.value)
                if (r.indices.any { r[it] !== refs.getOrNull(it) } || maintenant - etatMs >= 1000L) {
                    refs = r; etatMs = maintenant
                    if (!envoie("etat", JsonPc.etat(station, carnet).toString())) return
                }
            }
            if ("son" in sujets && son != null) {
                val r = son.etat.value to son.sstv.etat.value
                @Suppress("UNCHECKED_CAST")
                val avant = refSon as? Pair<SonStation.Etat, SstvPc.Etat>
                // A recording starting or stopping, a picture beginning: at once; the rest (level, seconds,
                // lines of a picture) at most twice a second — the sound's state moves with every block.
                val net = avant == null || r.first.enregistrement != avant.first.enregistrement || r.second.mode != avant.second.mode ||
                    r.second.derniere != avant.second.derniere
                val bouge = avant == null || r.first !== avant.first || r.second !== avant.second
                if (net || (bouge && maintenant - sonMs >= 500L) || maintenant - sonMs >= 1000L) {
                    refSon = r; sonMs = maintenant
                    if (!envoie("son", etatSon().toString())) return
                }
            }
            // CW: each letter as it comes, the key's light a few times a second.
            if ("cw" in sujets && son != null && (son.cw.version != cwVersion || (son.cw.actif && maintenant - cwMs >= 150L) || maintenant - cwMs >= 2000L)) {
                cwVersion = son.cw.version; cwMs = maintenant
                if (!envoie("cw", JsonPc.cw(son).toString())) return
            }
            if ("sdr" in sujets && sdr != null && maintenant - sdrMs >= 200L) {
                sdrMs = maintenant
                if (!envoie("sdr", JsonPc.sdr(sdr).toString())) return
            }
            if ("spectre" in sujets && sdr != null && sdr.trames.toLong() != spectreTrames && maintenant - spectreVu >= spectreMs) {
                spectreTrames = sdr.trames.toLong(); spectreVu = maintenant
                val j = JsonPc.spectre(sdr, span, n, dx = dx)
                if (!envoie("spectre", (if (octets) fr.f4ioz.satcombo.demo.ApiSdr.octets(j) else j).toString())) return
            }
            // Spoken announcements: each sentence once, those handed out since this page joined.
            val an = annonces
            if ("annonce" in sujets && an != null && an.dernierSeq != annonceVu) {
                if (annonceVu < 0) annonceVu = an.dernierSeq
                for (a in an.depuis(annonceVu)) {
                    annonceVu = a.getLong("seq")
                    // Old news is not said.
                    if (maintenant - a.getLong("ms") > 20_000L) continue
                    if (!envoie("annonce", a.toString())) return
                }
            }
            // « Traduction parlée »: each over said once, for the pages that play it.
            val pa = parole
            if ("parole" in sujets && pa != null && pa.dernierSeq != paroleVu) {
                for (a in pa.depuis(paroleVu)) {
                    paroleVu = a.getLong("seq")
                    if (maintenant - a.getLong("ms") > ParolePc.PERIME_MS) continue
                    if (!envoie("parole", a.toString())) return
                }
            }
            // A comment now and then: a page gone is noticed.
            if (maintenant - veilleMs >= 15_000L) {
                veilleMs = maintenant
                if (runCatching { sortie.write(": \n\n".toByteArray()); sortie.flush() }.isFailure) return
            }
            Thread.sleep(40)
        }
    }

    private fun sert(c: Socket) {
        c.soTimeout = 15_000
        val r = RequeteHttp.lit(c.getInputStream()) ?: return
        val chemin = r.chemin.substringBefore('?')
        val q = parametres(r.chemin.substringAfter('?', ""))
        val sortie = c.getOutputStream()
        // Another machine: a session first, whatever it asks (page, API, streams, files).
        val ici = estLocal(c.inetAddress)
        if (garde(c, r, chemin, q, sortie, ici)) return
        // « Prise en main complète à distance »: a logged-in remote page may do what this PC's own page does ([PriseEnMainPc]).
        // `local` below means « allowed as this PC »; `ici` stays « this PC itself » (who holds a transmission, its dead man).
        val session = !ici && acces?.session(r.cookie(AccesDistantPc.COOKIE)) == true
        val pem = station.priseEnMain
        val local = pem.autorise(ici, session)
        if (session && pem.active) pem.vu(c.inetAddress?.hostAddress.orEmpty())
        if (chemin == "/api/acces" || chemin.startsWith("/api/acces/")) { acces(c, r, chemin, sortie, ici); return }
        if (chemin == "/api/prise-en-main") { envoie(sortie, "200 OK", "application/json; charset=utf-8", priseEnMain(r, q, ici, session).toString().toByteArray()); return }
        // The demonstration made new (its band's button): from this page's own origin only.
        if (chemin == "/api/demo/reset" && r.methode == "POST") {
            val o = when {
                !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]) -> JSONObject().put("ok", false).put("erreur", "origine refusée")
                else -> demoReset?.invoke() ?: JSONObject().put("ok", false).put("erreur", "pas une démonstration")
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/flux") { flux(c, sortie, q); return }
        if (chemin == "/api/son/ws" && sonDistant != null) {
            // « Mode distant »: the low-latency sound, a WebSocket from this page's own origin.
            val d = WebSocketPc.Demande(r.methode, r.chemin, r.entetes)
            when {
                !d.valide -> SonDistantPc.refusHttp(sortie, "400 Bad Request", "WebSocket attendu")
                !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]) -> SonDistantPc.refusHttp(sortie, "403 Forbidden", "origine refusée")
                else -> {
                    sortie.write(WebSocketPc.reponse(d.cle!!)); sortie.flush()
                    sonDistant!!.sert(c, fr.f4ioz.satcombo.demo.SonDistant.Config.de(q["source"], q["rate"], q["codec"]))
                }
            }
            return
        }
        if (chemin == "/api/son/flux" && diffusion != null) {
            // The dongle's or the sound card's sound, to the browser asking (the page open on another PC).
            c.soTimeout = 0
            diffusion.sert(when (q["source"]) { "carte" -> "carte"; "datv" -> "datv"; else -> "sdr" }, sortie)
            return
        }
        fluideDatv?.takeIf { chemin.startsWith("/api/datv/fluide") }?.let { f -> fluideDatv(c, r, chemin, q, sortie, ici, f); return }
        imagesDatv?.takeIf { datv != null }?.let { im ->
            // The DATV pictures as they come, one JPEG after the other (an <img> shows them as a video), at the page's « Qualité ».
            if (chemin == "/api/datv/video.mjpeg") { c.soTimeout = 0; im.sert(sortie, q["id"].orEmpty(), NiveauDatvPc.de(q["q"])); return }
            if (chemin == "/api/datv/video/mesure") { envoie(sortie, "200 OK", "application/json; charset=utf-8", im.mesure(q["id"].orEmpty()).toString().toByteArray()); return }
        }
        if (chemin == "/api/datv/emission/vue.mjpeg" && emission != null) {
            // The picture being transmitted, decoded here from a copy of the stream (display only), while transmitting.
            c.soTimeout = 0
            sortie.write(("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=satme\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
            var vu: ByteArray? = null
            var calme = 0
            while (true) {
                val img = emission.vue.demande()
                if (img != null && img !== vu) {
                    vu = img; calme = 0
                    val ok = runCatching {
                        sortie.write(("--satme\r\nContent-Type: image/jpeg\r\nContent-Length: ${img.size}\r\n\r\n").toByteArray())
                        sortie.write(img); sortie.write("\r\n".toByteArray()); sortie.flush()
                    }.isSuccess
                    if (!ok) return
                } else {
                    // The transmission over (2 s), or nothing new for 30 s: the page asks again when it wants.
                    calme++
                    if ((!emission.etat.emet && calme > 50) || calme > 750) return
                    Thread.sleep(40)
                }
            }
        }
        if (chemin == "/api/datv/emission/vue.jpg" && emission != null) {
            val img = emission.vue.demande()
            if (img == null) envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", "pas d'image émise".toByteArray())
            else envoie(sortie, "200 OK", "image/jpeg", img)
            return
        }
        // The key box's programming (editor, previews, own icons): this PC only, checked inside.
        // Programming is for this PC (its loopback or its own addresses) and the trusted networks (the local VPN) only: Réglages › Boîtier de touches.
        boitierProg?.let { p ->
            val peut = boitier?.peutProgrammer(local, c.inetAddress, r.entetes) == true
            if (chemin.startsWith("/api/boitier/")) {
                p.sert(r.methode, chemin.removePrefix("/api/boitier/"), q, { RequeteHttp.corps(c.getInputStream(), r, IconesUtilisateur.MAX_OCTETS + 4096L) }, peut)
                    ?.let { rep -> envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return }
            }
            if (chemin == "/api/boitier" && r.methode == "POST" && !peut) {
                envoie(sortie, "403 Forbidden", "application/json; charset=utf-8", JSONObject().put("ok", false).put("local", false).put("erreur", "réservé à l'opérateur sur place").toString().toByteArray()); return
            }
        }
        // The SSTV sheet: its page, and its routes (some POST a template or a picture).
        if (planche != null && (chemin == "/planche" || chemin == "/planche/")) {
            envoie(sortie, "200 OK", "text/html; charset=utf-8", planche.page().toByteArray()); return
        }
        if (planche != null && chemin.startsWith("/planche/")) {
            val rep = planche.sert(chemin.removePrefix("/planche"), r.methode, { q[it].orEmpty() }) {
                RequeteHttp.corps(c.getInputStream(), r, PlancheWebPc.IMPORT_MAX)
            }
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // Start-up options, update check, deployment: their own guard (this PC or a session) and their own origin check.
        demarrage?.let { d ->
            val rep = d.sert(chemin, r.methode, q, ici, acces?.session(r.cookie(AccesDistantPc.COOKIE)) == true,
                r.entetes["origin"], r.entetes["host"]) { max -> RequeteHttp.corps(c.getInputStream(), r, max) }
            if (rep != null) { envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return }
        }
        if (r.methode == "POST" && chemin == "/api/sauvegarde/restaure") {
            // A backup, read as it comes (it may hold the recordings): laid aside for the next start.
            val s = sauvegarde
            val b = if (s == null || r.longueur <= 0 || r.longueur > SauvegardePc.MAX_OCTETS) SauvegardePc.Bilan(false, erreur = "fichier trop gros ou vide")
                else s.recoit(Borne(c.getInputStream(), r.longueur))
            envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().put("ok", b.ok).put("erreur", b.erreur)
                .put("fichiers", b.fichiers).put("octets", b.octets).put("date", b.date).put("version", b.version).toString().toByteArray())
            return
        }
        if (r.methode == "GET" && chemin == "/mire.wav" && mire != null) {
            val m = fr.f4ioz.satcombo.sstv.SstvMode.byName(q["mode"].orEmpty()) ?: fr.f4ioz.satcombo.sstv.SstvMode.ALL.first()
            val f = mire.wav(m, MirePc.conditions(q["bruit"]?.toIntOrNull() ?: 0, q["fading"].orEmpty(), q["coupures"] == "1", q["profil"] == "1"),
                station.settings.callsign, station.settings.manualLocator)
            envoieFichier(sortie, r, f, "audio/wav", "Content-Disposition: attachment; filename=\"${f.name}\"\r\n")
            return
        }
        if (r.methode == "GET" && chemin == "/sauvegarde.zip" && sauvegarde != null) {
            val f = sauvegarde.fabrique(q["medias"] == "1")
            envoieFichier(sortie, r, f, "application/zip", "Content-Disposition: attachment; filename=\"${f.name}\"\r\n")
            return
        }
        if (r.methode == "POST" && chemin == "/api/telephone/zip") {
            // A pass file from the phone (up to 300 MB with its sound): read as it comes, never held whole.
            val t = telephone
            val b = if (t == null || r.longueur <= 0 || r.longueur > JournalPaquet.MAX_OCTETS) null
                else runCatching { t.importeZip(Borne(c.getInputStream(), r.longueur), q["enLigne"] != "0") }.getOrNull()
            envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.bilanTelephone(b).toString().toByteArray())
            return
        }
        if (r.methode == "POST" && chemin == "/api/molette/relais") {
            // The other station's password: in the body, never in an address, never kept.
            val f = RequeteHttp.corps(c.getInputStream(), r, 4096)?.let { b -> runCatching { parametres(String(b, Charsets.UTF_8)) }.getOrNull() }.orEmpty()
            val rl = relaisMolette
            val err = if (rl == null) "absent" else rl.connecte(f["adresse"].orEmpty(), f["mdp"].orEmpty())
            envoie(sortie, "200 OK", "application/json; charset=utf-8", (if (err == null) JSONObject().put("ok", true) else JSONObject().put("ok", false).put("erreur", err))
                .put("relais", rl?.json()).toString().toByteArray())
            return
        }
        if (r.methode == "POST" && chemin == "/api/sked/video/navigateur") {
            // The sked's video the page recorded itself (« Globe animé »): from this page's own origin, laid on disk as it comes, made an MP4 here.
            val v = videoSked
            val err = when {
                v == null -> "absent"
                !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]) -> "origine refusée"
                else -> v.recoitNavigateur(r.entetes["content-type"], r.longueur, VideoSked.navigateur { q[it].orEmpty() }) { f ->
                    RequeteHttp.versFichier(c.getInputStream(), r, VideoSked.MAX_NAVIGATEUR, f) }
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (if (err == null) JSONObject().put("ok", true) else JSONObject().put("ok", false).put("erreur", err)).toString().toByteArray())
            return
        }
        // A SatPC32 Doppler.SQF or a Gpredict .trsp sent by the page (its name in « nom »): imported into the transmitter lists.
        if (r.methode == "POST" && chemin == "/api/frequences/import") {
            val corps = RequeteHttp.corps(c.getInputStream(), r, 4L * 1024 * 1024)
            val res = if (corps == null) JSONObject().put("ok", false).put("erreur", "fichier trop gros ou coupé")
                else {
                    // SatPC32 writes in Windows' code page; a file that reads as UTF-8 is taken as such.
                    val t = String(corps, Charsets.UTF_8).takeIf { !it.contains('\uFFFD') } ?: String(corps, charset("windows-1252"))
                    frequences.importe(q["nom"].orEmpty(), t, q["catnum"]?.toIntOrNull())
                }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", res.toString().toByteArray())
            return
        }
        if (r.methode == "POST" && chemin == "/api/import/adif") {
            val corps = RequeteHttp.corps(c.getInputStream(), r, 50L * 1024 * 1024)
            val b = if (corps == null || importPc == null) null else importPc.depuisAdif(String(corps, Charsets.UTF_8), q["enLigne"] == "1")
            envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.bilan(b).toString().toByteArray())
            return
        }
        if (r.methode == "POST" && chemin == "/api/import") {
            // The phone's backup, sent as the request's body (a few hundred kilobytes with the log).
            val corps = RequeteHttp.corps(c.getInputStream(), r, 20L * 1024 * 1024)
            val res = if (corps == null) JSONObject().put("ok", false).put("erreur", "fichier trop gros ou coupé")
                else station.importeTelephone(String(corps, Charsets.UTF_8), carnet?.store).fold(
                    { JSONObject().put("ok", true).put("n", it.first).put("contacts", it.second) },
                    { JSONObject().put("ok", false).put("erreur", it.message ?: "fichier illisible") })
            envoie(sortie, "200 OK", "application/json; charset=utf-8", res.toString().toByteArray())
            return
        }
        // The phone's journal page, from the PC's passes.
        if (journal != null && (chemin == "/journal" || chemin == "/journal/")) {
            envoie(sortie, "200 OK", "text/html; charset=utf-8", journal.page().toByteArray()); return
        }
        if (journal != null && chemin.startsWith("/journal/")) {
            val rep = journal.sert(chemin.removePrefix("/journal"), { q[it].orEmpty() }, r.methode) { f ->
                // A pass's recording or picture, written to disk as it comes.
                r.methode == "POST" && RequeteHttp.versFichier(c.getInputStream(), r, fr.f4ioz.satcombo.domain.NouveauPassage.OCTETS_MAX, f)
            }
            val f = rep.fichier
            if (f != null) envoieFichier(sortie, r, f, rep.type, rep.entetes)
            else envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes)
            return
        }
        if (phonie != null && (chemin.startsWith("/api/phonie") || chemin.startsWith("/phonie/"))) { phonie(r, chemin, q, sortie, phonie); return }
        // The owner's capture of a login: read into memory, learnt from, wiped; never written to disk.
        if (r.methode == "POST" && chemin == "/api/icomreseau/trace") {
            val ir = icomReseau
            val o = when {
                ir == null -> JSONObject().put("ok", false).put("absent", true)
                r.longueur <= 0 -> JSONObject().put("ok", false).put("erreur", "fichier vide")
                else -> RequeteHttp.corps(c.getInputStream(), r, IcomReseauPc.TRACE_MAX)?.let { ir.apprendsTrace(it) }
                    ?: JSONObject().put("ok", false).put("erreur", "fichier trop gros (50 Mo au plus) ou coupé")
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/icomreseau" || chemin.startsWith("/api/icomreseau/")) {
            val ir = icomReseau
            val o = when {
                ir == null -> JSONObject().put("ok", false).put("absent", true)
                chemin == "/api/icomreseau/spectre" -> ir.spectre()
                chemin == "/api/icomreseau/cartes" -> ir.cartes()
                r.methode == "POST" -> runCatching { ir.action(chemin, q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                else -> ir.json()
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The rig's USB driver (Windows): what is missing; installing only from this PC, on a click, from this page.
        if (chemin == "/api/pilote-usb" || chemin.startsWith("/api/pilote-usb/")) {
            val pu = piloteUsb
            val o = when {
                pu == null || !pu.actif -> JSONObject().put("windows", false)
                r.methode != "POST" -> pu.json()
                chemin == "/api/pilote-usb/rechercher" -> { pu.rafraichis(force = true); pu.json() }
                // Windows asks its own permission on this PC's screen: never from afar, even under the full remote control.
                !ici -> JSONObject().put("ok", false).put("erreur", "seulement depuis le PC de la station (Windows y demande l'autorisation)")
                !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]) -> JSONObject().put("ok", false).put("erreur", "origine refusée")
                chemin == "/api/pilote-usb/installer" -> pu.installe()?.let { JSONObject().put("ok", false).put("erreur", it) } ?: pu.json().put("ok", true)
                chemin == "/api/pilote-usb/zip" -> {
                    val b = if (r.longueur <= 0) null else RequeteHttp.corps(c.getInputStream(), r, DetectionPiloteUsb.ZIP_MAX)
                    if (b == null) JSONObject().put("ok", false).put("erreur", "fichier vide ou trop gros")
                    else pu.installeZip(b)?.let { JSONObject().put("ok", false).put("erreur", it) } ?: pu.json().put("ok", true)
                }
                else -> JSONObject().put("ok", false).put("erreur", "inconnu")
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The SatMe-Node joined: its devices and roles; its SDR's settings, « émettre par le node » (off by default).
        if (chemin == "/api/noeud" || chemin == "/api/noeud/reglage") {
            val n = noeudDistant
            val o = when {
                n == null -> JSONObject().put("ok", false).put("absent", true)
                r.methode == "POST" -> runCatching { n.action(q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                else -> n.jsonPage()
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        textesDatv?.takeIf { chemin == "/api/datv/textes" }?.let { t ->
            val o = if (r.methode == "POST") runCatching { t.action(q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") } else t.json()
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/datv/balises" || chemin == "/api/datv/secours") {
            val o = runCatching {
                if (chemin == "/api/datv/balises") balises.let { b -> when { b == null -> JSONObject().put("ok", false); r.methode == "POST" -> b.action(q)
                    else -> b.json(q["depuis"]?.toLongOrNull() ?: 0L, q["court"] == "1") } }
                else secours.let { b -> when { b == null -> JSONObject().put("ok", false); r.methode == "POST" -> b.action(q); else -> b.json() } }
            }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/datv/large" || chemin.startsWith("/api/datv/large/")) {
            val l = large
            // A click on a signal: a tuning by hand (the scan pauses, the beacons' check gives way).
            if (r.methode == "POST" && chemin == "/api/datv/large/accorde") {
                val k = q["khz"]?.trim()?.toLongOrNull(); val sr = q["sr"]?.trim()?.toIntOrNull()
                datv?.let { d -> if (k != null && sr != null) secours?.manuel(d.reglage.copy(cielKhz = k, srKs = sr)) }
                balises?.manuel()
            }
            val o = when {
                l == null -> JSONObject().put("ok", false)
                r.methode == "POST" -> runCatching { l.action(chemin, q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                else -> l.json(q["depuis"]?.toLongOrNull() ?: -1L, q["vu"] != "0")
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/datv/sdr" || chemin == "/api/datv/sdr/reglage") {
            val l = spectreSdr
            val o = when {
                l == null -> JSONObject().put("ok", false)
                r.methode == "POST" -> runCatching { l.action(q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                else -> l.json(q["depuis"]?.toLongOrNull() ?: -1L, q["vu"] != "0")
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/datv/chat" || chemin.startsWith("/api/datv/chat/")) {
            val l = chatLarge
            val o = when {
                l == null -> JSONObject().put("ok", false)
                r.methode == "POST" -> runCatching { l.action(chemin, q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                else -> l.json(q["depuis"]?.toLongOrNull() ?: -1L).put("rapport", rapportDatv())
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The DATV transmission's PTT/sequencer output: its settings and a one-second test (no RF), from this PC only.
        if (chemin == "/api/datv/emission/ptt") {
            val e = emission
            val o = when {
                e == null -> JSONObject().put("ok", false).put("absent", true)
                r.methode != "POST" -> e.ptt.json(e.etat.emet)
                !local -> JSONObject().put("ok", false).put("erreur", "seulement depuis le PC de la station")
                q["test"] == "1" -> e.ptt.teste(e.etat.emet)?.let { JSONObject().put("ok", false).put("erreur", it) } ?: e.ptt.json(false)
                else -> e.ptt.regle(q, e.etat.emet)?.let { JSONObject().put("ok", false).put("erreur", it) } ?: e.ptt.json(false)
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin.startsWith("/api/datv/sources/") || chemin.startsWith("/api/datv/emission/apercu") || chemin == "/api/datv/emission/incrustation") {
            sourcesDatv(r, c, chemin, q, sortie); return
        }
        // PSK31 / RTTY on the main sound (receive only): its state and text, its settings, the text as a file.
        if (chemin == "/api/clavier" || chemin == "/api/clavier/texte") {
            val k = son?.clavier
            if (chemin == "/api/clavier/texte") {
                val nom = "SatMe_" + (k?.mode ?: "PSK31") + "_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss'Z'", java.util.Locale.ROOT)
                    .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date()) + ".txt"
                envoie(sortie, "200 OK", "text/plain; charset=utf-8", (k?.journal?.texte() ?: "").toByteArray(),
                    "Content-Disposition: attachment; filename=\"$nom\"\r\n"); return
            }
            val o = when {
                k == null -> JSONObject().put("present", false)
                r.methode == "POST" -> k.action(q)
                else -> k.json(station.settings.callsign).put("carte", son?.son?.etat?.value?.actif == true)
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // HamDRM images (receive only): the state, the gallery (GET), the switch, the source, a deletion (POST), a file of the gallery.
        if (chemin == "/api/hamdrm" || chemin == "/api/hamdrm/fichier") {
            val h = son?.hamdrm
            if (chemin == "/api/hamdrm/fichier") {
                val f = h?.fichier(q["nom"].orEmpty())
                if (f == null) { envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", "introuvable".toByteArray()); return }
                val type = when (f.extension.lowercase()) { "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "json" -> "application/json"
                    "jp2" -> "image/jp2"; else -> "application/octet-stream" }
                envoieFichier(sortie, r, f, type, if (q["dl"] == "1") "Content-Disposition: attachment; filename=\"${f.name}\"\r\n" else ""); return
            }
            val o = when {
                h == null -> JSONObject().put("present", false)
                r.methode == "POST" -> h.action(q)
                else -> h.json().put("galerie", h.galerie()).put("descenteQo100Hz", HamDrmPc.DESCENTE_QO100_HZ)
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The receive-only iGate: its state (GET) and its settings (POST). The passcode is never given back.
        if (chemin == "/api/igate") {
            val k = igate
            val o = when {
                k == null -> JSONObject().put("present", false)
                r.methode == "POST" -> runCatching { k.action(q) }.getOrElse { JSONObject().put("ok", false).put("erreur", "réglage refusé") }
                else -> k.json()
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The KISS TCP and AGWPE servers (listening only): their state (GET) and settings (POST).
        if (chemin == "/api/partage") {
            val k = partage
            val o = when {
                k == null -> JSONObject().put("present", false)
                r.methode == "POST" -> runCatching { k.action(q) }.getOrElse { JSONObject().put("ok", false).put("erreur", "réglage refusé") }
                else -> k.json()
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // « Décodeurs multiples »: the channels taken from the receiver's IQ besides the main one (receive only).
        if (chemin == "/api/canaux" || chemin.startsWith("/api/canaux/")) {
            val k = canaux
            val o = when {
                k == null -> JSONObject().put("absent", true)
                r.methode == "POST" -> runCatching { k.action(chemin, q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                else -> k.json()
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // BPSK telemetry: the QO-100 beacon's panel, the LEO decoder, the test mode (receive only).
        // An SSDV picture as it stands (missing blocks grey), or a saved one.
        if (chemin == "/api/telemesure/ssdv.jpg" || chemin == "/api/telemesure/ssdv.png") {
            val png = chemin.endsWith(".png")
            val t = telemesure
            val j = if (png) t?.pngSsdv(q) else t?.jpegSsdv(q)
            // dl=1: « Exporter », as a file.
            val dl = if (q["dl"] == "1" && t != null) "Content-Disposition: attachment; filename=\"" + t.nomSsdv(q, if (png) "png" else "jpg") + "\"\r\n" else ""
            if (j == null) envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", "absente".toByteArray())
            else envoie(sortie, "200 OK", if (png) "image/png" else "image/jpeg", j, dl)
            return
        }
        // SSDV packets from a file (raw packets, KISS, SatMe's frame log): put with the pictures.
        if (chemin == "/api/telemesure/ssdv/importe" && r.methode == "POST") {
            val t = telemesure
            val b = RequeteHttp.corps(c.getInputStream(), r, 32 * 1024 * 1024)
            val o = when {
                t == null -> JSONObject().put("ok", false).put("erreur", "absent")
                b == null -> JSONObject().put("ok", false).put("erreur", "fichier trop gros ou illisible")
                else -> runCatching { t.importeSsdv(b, q["nom"].orEmpty()) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // A recording (WAV of the USB audio, or a capture of bits) sent from the page, read by the GENESIS receiver (SO-127).
        if (chemin == "/api/telemesure/genesis/fichier" && r.methode == "POST") {
            val t = telemesure
            val b = RequeteHttp.corps(c.getInputStream(), r, TelemesurePc.MAX_RELECTURE)
            val o = when {
                t == null -> JSONObject().put("ok", false).put("erreur", "absent")
                b == null -> JSONObject().put("ok", false).put("erreur", "fichier trop gros ou illisible")
                else -> runCatching { t.relitGenesis(b, q["nom"].orEmpty()) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // A GENESIS voice message (HADES-SA's Codec2): the WAV made from it, or its .c2 (receive only).
        if (chemin == "/api/telemesure/genesis/voix" && r.methode == "GET") {
            val nom = q["nom"].orEmpty()
            val f = if (q["format"] == "c2") telemesure?.voixC2(nom) else telemesure?.voixWav(nom)
            if (f == null) { envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", "message introuvable ou libcodec2 absente".toByteArray()); return }
            if (q["format"] == "c2") envoieFichier(sortie, r, f, "application/octet-stream", "Content-Disposition: attachment; filename=\"${f.name}\"\r\n")
            else envoieFichier(sortie, r, f, "audio/wav")
            return
        }
        if (chemin == "/api/telemesure" || chemin.startsWith("/api/telemesure/")) {
            val k = telemesure
            val o = when {
                k == null -> JSONObject().put("absent", true)
                r.methode == "POST" -> runCatching { k.action(chemin, q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                // The common « Images » gallery: the SSDV and Geoscan pictures, in one list (read only).
                chemin == "/api/telemesure/images" -> k.galerie()
                // The signal views (eye, constellation, tones, bits): their taps subscribed while read.
                chemin == "/api/telemesure/visu" -> k.visu(q)
                // The live view: counters of the pass, log, pictures' progress (light, read every second).
                chemin == "/api/telemesure/direct" -> k.jsonDirect()
                else -> k.json()
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The SDR's raw I/Q: « Remonter le temps », the recordings, their replay, the test generator (receive only).
        if (chemin == "/api/sdr-iq" || chemin.startsWith("/api/sdr-iq/")) {
            val rep = iqSdr?.sert(chemin, r.methode) { q[it].orEmpty() }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // The receiver's memories and the band plans (display and receive only).
        if (chemin == "/api/plan-bandes" || chemin == "/api/memoires-sdr" || chemin.startsWith("/api/memoires-sdr/")) {
            val m = memoiresSdr
            val rep = m?.sert(chemin, r.methode, { q[it].orEmpty() }) { max -> RequeteHttp.corps(c.getInputStream(), r, max) }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // The scan and the band stack (receive only).
        if (chemin == "/api/balayage" || chemin.startsWith("/api/balayage/") || chemin == "/api/pile-bandes" || chemin.startsWith("/api/pile-bandes/")) {
            val rep = balayage?.sert(chemin, r.methode) { q[it].orEmpty() }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // Levels over time and the Sun's noise (receive only; the raster moves the rotor only once confirmed).
        if (chemin == "/api/niveaux" || chemin == "/api/niveaux.csv" || chemin.startsWith("/api/niveaux/")) {
            val rep = niveaux?.sert(chemin, r.methode) { q[it].orEmpty() }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        if (chemin == "/api/soleil" || chemin.startsWith("/api/soleil/")) {
            val rep = soleil?.sert(chemin, r.methode) { q[it].orEmpty() }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // The rotor calibration assistant: a GET reads; a POST acts (the controller's own calibration only once confirmed).
        if (fr.f4ioz.satcombo.demo.ApiEtalonnageRotor.pourMoi(chemin)) {
            val o = if (r.methode == "POST") runCatching { fr.f4ioz.satcombo.demo.ApiEtalonnageRotor.action(station.stationRotor, chemin) { q[it].orEmpty() } }
                .getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
            else fr.f4ioz.satcombo.demo.ApiEtalonnageRotor.etat(station.stationRotor)
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // A module switched off in Réglages › Modules: nothing of it starts.
        if (r.methode == "POST") moduleRefuse(chemin)?.let { id ->
            val o = JSONObject().put("ok", false).put("module", id).put("erreur", "Module « ${ModulesStation.module(id)?.nom ?: id} » désactivé — l'activer dans Réglages › Modules")
            if (id in FonctionsNonSat.ONGLETS) o.put("nonSat", id)
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // VARA SAT's own page (/vara-sat) and its script: read only; its gestures go to the routes below.
        if (chemin == fr.f4ioz.satcombo.pc.vara.PageVaraSat.CHEMIN || chemin.startsWith(fr.f4ioz.satcombo.pc.vara.PageVaraSat.CHEMIN + "/")) {
            val p = fr.f4ioz.satcombo.pc.vara.PageVaraSat.sert(r.methode, chemin)
            if (p == null) envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", ByteArray(0)) else envoie(sortie, "200 OK", p.type, p.corps)
            return
        }
        // VARA SAT: a GET reads; a POST acts. Opening or lengthening an emission session is a click, through the controller's rules
        // (one transmission holder, a remote client confirming); STOP is open to anyone.
        // An attachment of a Winlink message kept here: read only, always saved as a file.
        if (chemin == "/api/vara/winlink/piece" && r.methode == "GET") {
            val f = varaSat?.pieceWinlink(q["d"].orEmpty(), q["mid"].orEmpty(), q["n"]?.toIntOrNull() ?: -1)
            if (f == null) envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", ByteArray(0))
            else envoie(sortie, "200 OK", "application/octet-stream", f.second, "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nContent-Disposition: attachment; filename=\"${fr.f4ioz.satcombo.pc.vara.Tm1.propre(f.first)}\"\r\n")
            return
        }
        // A file of a VARA link (a picture shows while it comes; « telecharge » saves it): read only.
        if (chemin == "/api/vara/fichier" && r.methode == "GET") {
            val f = varaSat?.fichier(q["id"].orEmpty())
            if (f == null) envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", ByteArray(0))
            else envoie(sortie, "200 OK", if (q["telecharge"] == "1") "application/octet-stream" else f.first, f.second,
                "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n" + (if (q["telecharge"] == "1" || f.first != "image/jpeg") "Content-Disposition: attachment; filename=\"${f.third.filter { it.code in 32..126 && it != '"' }}\"\r\n" else ""))
            return
        }
        if (chemin == "/api/vara" || chemin.startsWith("/api/vara/")) {
            val v = varaSat
            val cl = fr.f4ioz.satcombo.datv.ControleEmission.Client(q["client"].orEmpty().take(40).ifBlank { "ip:" + c.inetAddress?.hostAddress }, !ici, c.inetAddress?.hostAddress.orEmpty())
            val o = if (v == null) JSONObject().put("ok", false).put("absent", true) else runCatching {
                val emi = r.methode == "POST" && chemin in fr.f4ioz.satcombo.pc.vara.VaraSatPc.ROUTES_EMISSION
                val refus = if (emi) controle.refus(cl, emetQuelqueChose() && !v.sessionOuverte) else null
                if (refus != null) JSONObject().put("ok", false).put("erreur", refus)
                else v.sert(chemin, r.methode, q, cl.distant, cl.adresse) { RequeteHttp.corps(c.getInputStream(), r, fr.f4ioz.satcombo.pc.vara.VaraSatPc.CORPS_MAX) }.also { j ->
                    if (j.optBoolean("ok") && (chemin.endsWith("/session/ouvre") || chemin.endsWith("/winlink/connecte"))) controle.prend(cl, "VARA SAT")
                    if (chemin.endsWith("/session/stop") && !emetQuelqueChose()) controle.libere()
                }
            }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The antenna polarisation switch: a GET reads, a POST acts (relays only, never a transmission).
        if (chemin == "/api/polar" || chemin.startsWith("/api/polar/")) {
            val o = polarisation?.let { p -> runCatching { p.sert(chemin, r.methode, q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") } }
                ?: JSONObject().put("ok", false).put("absent", true)
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // ADS-B (receive only) and the shared map's layers.
        if (chemin == "/api/adsb" || chemin.startsWith("/api/adsb/")) {
            val rep = adsb?.sert(chemin, r.methode) { q[it].orEmpty() }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // AIS (receive only) and space weather (fetched only once opted in).
        if (chemin == "/api/ais" || chemin.startsWith("/api/ais/")) {
            val rep = ais?.sert(chemin, r.methode) { q[it].orEmpty() }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        if ((chemin == "/api/satfiche" || chemin == "/api/satfiche/photo") && r.methode != "POST") {
            val rep = fiches?.sert(chemin) { q[it].orEmpty() }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        if (chemin == "/api/iss-direct/source" && r.methode != "POST") {
            val rep = issDirect?.sert()
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // A QR code of a short text (the Vitrine's link to the club), drawn here: nothing asked elsewhere.
        if (chemin == "/api/qr" && r.methode != "POST") {
            val t = q["t"].orEmpty().take(300)
            if (t.isBlank()) envoie(sortie, "404 Not Found", "text/plain", ByteArray(0))
            else envoie(sortie, "200 OK", "image/svg+xml", AppairagePc.svg(t).toByteArray())
            return
        }
        if (chemin == "/api/espace" || chemin.startsWith("/api/espace/")) {
            val rep = espace?.sert(chemin, r.methode) { q[it].orEmpty() }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        if (chemin.startsWith("/api/carte/") && r.methode != "POST") {
            val rep = carte?.sert(chemin)
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // « Agenda › SSTV »: the campaigns, their auto-pilot, a flyer read (its picture in a POST's body).
        if (chemin == "/api/autopilote" || chemin.startsWith("/api/autopilote/")) {
            val rep = autopilote?.sert(chemin, r.methode, { q[it].orEmpty() }) { max -> RequeteHttp.corps(c.getInputStream(), r, max) }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // « Réglages › Envoyer vers un site web »: its settings and its queue; a POST from this page's own origin only, its fields in the body
        // (the token never in an address).
        if (chemin == "/api/site" || chemin.startsWith("/api/site/")) {
            val rep = site?.let { st ->
                if (r.methode == "POST" && !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]))
                    fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"erreur\":\"origine refusée\"}".toByteArray())
                else {
                    val f = if (r.methode == "POST") RequeteHttp.corps(c.getInputStream(), r, 8192)?.let { b -> runCatching { parametres(String(b, Charsets.UTF_8)) }.getOrNull() }.orEmpty() else emptyMap()
                    st.sert(chemin, r.methode) { k -> f[k] ?: q[k].orEmpty() }
                }
            } ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // « Assistant et domotique »: settings and the commands given; a POST from this page's own origin only, its fields in the body
        // (the broker's password never in an address). Nothing here can transmit (CommandesPc).
        if (chemin == "/api/commandes" || chemin.startsWith("/api/commandes/")) {
            val rep = commandesWeb?.let { cw ->
                if (r.methode == "POST" && !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]))
                    fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"erreur\":\"origine refusée\"}".toByteArray())
                else {
                    val f = if (r.methode == "POST") RequeteHttp.corps(c.getInputStream(), r, 8192)?.let { b -> runCatching { parametres(String(b, Charsets.UTF_8)) }.getOrNull() }.orEmpty() else emptyMap()
                    cw.sert(chemin, r.methode) { k -> f[k] ?: q[k].orEmpty() }
                }
            } ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // The optional AI engines: their state, installing, cancelling, uninstalling (a POST from this page's origin or a local
        // tool without one, e.g. installe-satme.sh's curl).
        if (chemin == "/api/moteurs-ia" || chemin.startsWith("/api/moteurs-ia/")) {
            val rep = when {
                moteursIa == null -> fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
                r.methode == "POST" && !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]) ->
                    fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"erreur\":\"origine refusée\"}".toByteArray())
                else -> moteursIa!!.sert(chemin, r.methode) { q[it].orEmpty() }
            }
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // The SSTV options: the settings, the live quality, a picture's QSL, the ARISS award pack (downloads only).
        if (chemin == "/api/sstv-options" || chemin.startsWith("/api/sstv-options/")) {
            val rep = optionsSstv?.sert(chemin, r.methode) { q[it].orEmpty() }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // « Agenda › Diplômes »: the awards, what the station has for each, the request prepared (nothing sent).
        if (chemin == "/api/diplomes" || chemin.startsWith("/api/diplomes/")) {
            val rep = diplomes?.sert(chemin, r.methode, { q[it].orEmpty() }) { max -> RequeteHttp.corps(c.getInputStream(), r, max) }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // « Agenda › Calendrier »: the appointments, campaigns, passes and activities between two instants (read only).
        if (chemin == "/api/calendrier" && r.methode != "POST") {
            val rep = calendrier?.sert { q[it].orEmpty() }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // « Agenda › Activités à venir »: what the online sources announce, the passes during it, the notices.
        if (chemin == "/api/activites" || chemin.startsWith("/api/activites/")) {
            val rep = activites?.sert(chemin, r.methode) { q[it].orEmpty() }
                ?: fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray())
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // The « Montage » page: its chain (a POST saves it, a drawing only), its photos.
        if (chemin == "/api/montage" || chemin.startsWith("/api/montage/")) {
            val m = montage
            val rep = if (m == null) ReponseMontageAbsente else m.sert(chemin.removePrefix("/api/montage"), r.methode, { q[it].orEmpty() }) { max ->
                RequeteHttp.corps(c.getInputStream(), r, max)
            }
            envoie(sortie, rep.statut, rep.type, rep.corps, rep.entetes); return
        }
        // The IC-9700's microphone from the page: its own WebSocket, the PTT holder's frames only to the rig.
        if (chemin == "/api/poste/micro/ws") {
            val p = emissionPoste
            val d = WebSocketPc.Demande(r.methode, r.chemin, r.entetes)
            when {
                p == null -> SonDistantPc.refusHttp(sortie, "404 Not Found", "absent")
                !d.valide -> SonDistantPc.refusHttp(sortie, "400 Bad Request", "WebSocket attendu")
                !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]) -> SonDistantPc.refusHttp(sortie, "403 Forbidden", "origine refusée")
                else -> {
                    sortie.write(WebSocketPc.reponse(d.cle!!)); sortie.flush()
                    p.sertMicro(c, q["client"].orEmpty().take(40).ifBlank { "ip:" + c.inetAddress?.hostAddress })
                }
            }
            return
        }
        // The Pluto's narrow-band microphone: its own WebSocket, the PTT holder's frames only to the transmitter.
        if (chemin == "/api/be/micro/ws") {
            val b = emissionBe
            val d = WebSocketPc.Demande(r.methode, r.chemin, r.entetes)
            when {
                b == null -> SonDistantPc.refusHttp(sortie, "404 Not Found", "absent")
                !d.valide -> SonDistantPc.refusHttp(sortie, "400 Bad Request", "WebSocket attendu")
                !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]) -> SonDistantPc.refusHttp(sortie, "403 Forbidden", "origine refusée")
                else -> {
                    sortie.write(WebSocketPc.reponse(d.cle!!)); sortie.flush()
                    b.sertMicro(c, q["client"].orEmpty().take(40).ifBlank { "ip:" + c.inetAddress?.hostAddress })
                }
            }
            return
        }
        // The QO-100 analyser's lines: a WebSocket from this page's own origin, a byte a column; reading only.
        if (chemin == "/api/qo100/analyseur/ws") {
            val a = qo100?.analyseur
            val d = WebSocketPc.Demande(r.methode, r.chemin, r.entetes)
            when {
                a == null -> SonDistantPc.refusHttp(sortie, "404 Not Found", "absent")
                !d.valide -> SonDistantPc.refusHttp(sortie, "400 Bad Request", "WebSocket attendu")
                !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]) -> SonDistantPc.refusHttp(sortie, "403 Forbidden", "origine refusée")
                else -> {
                    sortie.write(WebSocketPc.reponse(d.cle!!)); sortie.flush()
                    a.sert(c)
                }
            }
            return
        }
        // The narrow band's voice memories: one recorded from the page (POST, 16-bit mono, ?n=&nom=&taux=); never played here.
        if (chemin == "/api/be/voix" && r.methode == "POST") {
            val b = emissionBe
            val o = when {
                b == null -> JSONObject().put("ok", false).put("absent", true)
                b.emet -> JSONObject().put("ok", false).put("erreur", "relâcher le PTT d'abord")
                else -> RequeteHttp.corps(c.getInputStream(), r, 8L * 1024 * 1024 /* 30 s of 16-bit mono up to 96 kHz */)?.let { corps ->
                    b.voix.enregistre(q["n"]?.toIntOrNull() ?: 0, q["nom"].orEmpty(), corps, q["taux"]?.toIntOrNull() ?: 48_000)
                        ?.let { JSONObject().put("ok", false).put("erreur", it) } ?: b.json(q["client"].orEmpty().take(40)).put("local", local)
                } ?: JSONObject().put("ok", false).put("erreur", "enregistrement trop gros ou coupé")
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // A voice memory to listen to here (nothing transmitted).
        if (chemin == "/api/be/voix.wav") {
            val w = emissionBe?.voix?.wav(q["n"]?.toIntOrNull() ?: 0)
            if (w == null) envoie(sortie, "404 Not Found", "text/plain", ByteArray(0)) else envoie(sortie, "200 OK", "audio/wav", w)
            return
        }
        // The narrow band's journal of overs, as CSV.
        if (chemin == "/api/be/journal.csv") {
            val t = emissionBe?.journal?.csv() ?: ""
            envoie(sortie, "200 OK", "text/csv; charset=utf-8", t.toByteArray()); return
        }
        // The Pluto's narrow-band panel: its state, its settings (POST, the guards from this PC only), CW, the measurements.
        if (chemin == "/api/be/emission" || chemin == "/api/be/emission/reglage" || chemin == "/api/be/cw" || chemin == "/api/be/mesure") {
            val b = emissionBe
            val client = q["client"].orEmpty().take(40)
            val o = when {
                b == null -> JSONObject().put("ok", false).put("absent", true)
                r.methode != "POST" -> b.json(client).put("local", local)
                // Direct keying (key, paddles) only by a gesture of this PC's own page: never from afar.
                chemin == "/api/be/cw" -> b.cw(client, q, estUnGesteLocal(r, local))
                chemin == "/api/be/mesure" -> mesureBe(b, q["quoi"].orEmpty())
                else -> b.reglage(q, local, distant = !ici).let { res -> if (res.optBoolean("ok")) b.json(client).put("local", local) else res }
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The rig's CAT functions (lot « postes-pc »): the table of the rig in use read economically, a setting written and read back. The session gate above
        // decides who may ask (this PC, or a logged-in remote). Transmit-side ones (power, microphone…) have their own route, a ceiling and a journal; none keys.
        if (chemin == "/api/poste/profils" && r.methode == "GET") {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().put("ok", true).put("modele", station.etat.value.catModele)
                .put("profils", station.profilsCatJson()).put("son", memoirePoste?.versJson() ?: JSONObject()).toString().toByteArray()); return
        }
        // « Oublier » a rig's memory (its port, speed and sound): from this PC's page or a logged-in session, nothing else changes.
        if (chemin == "/api/poste/oublie" && r.methode == "POST") {
            val m = q["modele"].orEmpty()
            val o = if (m !in StationPc.MODELES) JSONObject().put("ok", false).put("erreur", "poste inconnu")
                else { memoirePoste?.oublie(m) ?: station.oublieProfilCat(m); JSONObject().put("ok", true) }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // « Associer » a rig and its sound cards on purpose, connected or not: written in its memory; applied now only when it is the rig connected.
        if (chemin == "/api/poste/son" && r.methode == "POST") {
            val o = memoirePoste?.associe(q["modele"].orEmpty(), q["entree"].orEmpty(), q["sortie"].orEmpty())
                ?: JSONObject().put("ok", false).put("erreur", "mémoire des postes indisponible")
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/poste/fonctions" || chemin == "/api/poste/fonction" || chemin == "/api/poste/fonction/emission" || chemin == "/api/poste/fonctions/journal") {
            val o = when {
                chemin == "/api/poste/fonctions/journal" -> fonctionsPoste.journalJson()
                r.methode == "GET" && chemin == "/api/poste/fonctions" ->
                    fonctionsPoste.json(q["g"]?.split(',')?.mapNotNull { fr.f4ioz.satcombo.cat.fonctions.Groupe.de(it.trim()) }?.toSet()?.takeIf { it.isNotEmpty() },
                        q["compact"] == "1", q["frais"] == "1")
                r.methode != "POST" || chemin == "/api/poste/fonctions" -> JSONObject().put("ok", false).put("erreur", "méthode refusée")
                !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]) -> JSONObject().put("ok", false).put("erreur", "origine refusée")
                else -> fonctionsPoste.ecris(q["id"], q["v"], chemin.endsWith("/emission"), ici, if (ici) "ici" else if (local) "réseau (prise en main)" else "réseau", surPlacePermis = local)
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The manual dial: its state (GET); a receive tuning, the hand taken or given back, the memories (POST, this page's own origin).
        if (chemin == "/api/poste/cadran") {
            val o = when {
                r.methode == "GET" -> cadranPoste.json()
                r.methode != "POST" -> JSONObject().put("ok", false).put("erreur", "méthode refusée")
                !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]) -> JSONObject().put("ok", false).put("erreur", "origine refusée")
                else -> runCatching { cadranPoste.action(q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // « Direct (sans satellite) »: its state (GET); taken or left (POST, this page's own origin). Nothing here transmits.
        if (chemin == "/api/direct") {
            val o = when {
                r.methode == "GET" -> modeDirect.json()
                r.methode != "POST" -> JSONObject().put("ok", false).put("erreur", "méthode refusée")
                !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"]) -> JSONObject().put("ok", false).put("erreur", "origine refusée")
                else -> runCatching { modeDirect.action(q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The IC-9700's TX panel: its state, its settings and power (POST), a TX capture to learn from (this PC only).
        if (chemin == "/api/poste/emission" || chemin == "/api/poste/emission/reglage" || chemin == "/api/poste/emission/trace") {
            val p = emissionPoste
            val o = when {
                p == null -> JSONObject().put("ok", false).put("absent", true)
                chemin == "/api/poste/emission/trace" && r.methode == "POST" ->
                    if (!local) JSONObject().put("ok", false).put("erreur", "seulement depuis le PC de la station")
                    else RequeteHttp.corps(c.getInputStream(), r, IcomReseauPc.TRACE_MAX)?.let { p.apprendsTrace(it) }
                        ?: JSONObject().put("ok", false).put("erreur", "fichier trop gros (50 Mo au plus) ou coupé")
                r.methode == "POST" -> p.reglage(q, local, distant = !ici).let { res -> if (res.optBoolean("ok")) p.json(q["client"]).put("local", local) else res }
                // « Sorties vues » (read only): the playback mixers and their formats, to copy when the sound to the rig does not open.
                "sorties" in q -> JSONObject().put("ok", true).put("texte", p.diagnosticSorties())
                else -> p.json(q["client"]).put("local", local)
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/https" || chemin == "/api/https/reglage" || chemin == "/api/https/regenere") {
            val o = when {
                certificat == null -> JSONObject().put("ok", false).put("absent", true)
                r.methode != "POST" -> jsonHttps(local, r)
                !local -> JSONObject().put("ok", false).put("erreur", "seulement depuis le PC de la station")
                chemin == "/api/https/regenere" -> { runCatching { certificat?.regenere() }; relanceHttps(); jsonHttps(local, r) }
                else -> reglageHttps(q)?.let { JSONObject().put("ok", false).put("erreur", it) } ?: jsonHttps(local, r)
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // FT8/FT4 on the air: its state (GET; the page's « still there » with vie=1), its settings and actions (POST).
        // A contact started (CQ, an answer, enable) goes through the controller's rules; STOP (arret) from anyone.
        // Automatic APRS (the lock, its options, STOP): ticked from this PC's own page only, locked again by anyone.
        // The clock's screen for the page's emulation (32×8 colours).
        if (chemin == "/api/horloge/ecran") {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", (horloge?.ecran() ?: "[]").toByteArray()); return
        }
        // The Yeelight light strip: its settings and orders, this PC's own page only (reading is open).
        if (chemin == "/api/led") {
            val b = bandeLed
            val o = when {
                b == null -> JSONObject().put("present", false)
                r.methode == "POST" -> runCatching { b.action(q, local) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                else -> b.json()
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The Ulanzi TC001 clock (AWTRIX 3): its settings and orders, this PC's own page only (reading is open).
        if (chemin == "/api/horloge") {
            val h = horloge
            val o = when {
                h == null -> JSONObject().put("present", false)
                r.methode == "POST" -> runCatching { h.action(q, local) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                else -> h.json()
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // APRS OTA (aprsota.org): its session read from the bot's messages; every frame it sends is one click of this PC's page.
        if (chemin == "/api/aprs/ota") {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", otaRoute(r, q, local).toString().toByteArray()); return
        }
        if (chemin == "/api/aprs/chemins") {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", cheminsRoute(r, q, local).toString().toByteArray()); return
        }
        if (chemin == "/api/lieux") {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", lieuxRoute(r, q, local).toString().toByteArray()); return
        }
        if (chemin == "/api/aprs/album") {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", albumRoute().toString().toByteArray()); return
        }
        if (chemin == "/api/aprs/defis") {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", defisRoute().toString().toByteArray()); return
        }
        if (chemin == "/api/aprs/telemesure") {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", telemesureRoute(q).toString().toByteArray()); return
        }
        if (chemin == "/api/aprs/preuve") {
            val p = preuveAprs
            if (p != null && r.methode == "POST") q["actif"]?.let { p.actif = it == "1" }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", (p?.json() ?: JSONObject().put("absent", true)).toString().toByteArray()); return
        }
        if (chemin == "/api/aprs/assistant") {
            val o = if (r.methode == "POST" && q["noter"] != null) aprsAssistantNote(q["noter"].orEmpty(), q["force"] == "1") else aprsAssistant()
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/aprs/relecture") {
            val a = relectureAprs
            val o = when {
                a == null -> JSONObject().put("ok", false).put("absent", true)
                r.methode != "POST" -> a.json()
                q["arret"] == "1" -> { a.arrete(); a.json() }
                else -> {
                    val h = q["h"]?.toIntOrNull()?.coerceIn(0, 24 * 366) ?: 0
                    val sat = q["sat"].orEmpty().ifBlank { "*" }
                    val refus = if (h == 0) a.lanceDernier(sat) else a.lance(sat, System.currentTimeMillis() - h * 3_600_000L, q["tout"] == "1")
                    a.json().also { if (refus != null) it.put("ok", false).put("erreur", refus) }
                }
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/aprs/auto") {
            val a = aprsAuto
            val o = when {
                a == null -> JSONObject().put("ok", false).put("absent", true)
                r.methode != "POST" -> a.json()
                else -> { if (q["arret"] == "1") stopsVus.incrementAndGet(); a.applique(q, local) }
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/ft8/tx") {
            val f = ft8Tx
            val cl = fr.f4ioz.satcombo.datv.ControleEmission.Client(q["client"].orEmpty().take(40).ifBlank { "ip:" + c.inetAddress?.hostAddress },
                !ici, c.inetAddress?.hostAddress.orEmpty())
            val o = when {
                f == null -> JSONObject().put("ok", false).put("absent", true)
                r.methode != "POST" && q["conv"] == "1" -> f.conversationsJson(q["miens"] == "1")
                // The bargraph's level (ten times a second while sending): never counts as the page being there.
                r.methode != "POST" && q["niv"] == "1" -> f.niveauJson()
                // « Vérifier la chaîne son »: read only, from anyone (the same page over the network).
                r.methode == "POST" && q["verifieSon"] == "1" -> { f.lanceDiagnostic("vérification demandée"); f.json() }
                // A fix of the PC's card or mixer, « Remettre comme avant »: this PC's page only (they change this PC's sound settings).
                r.methode == "POST" && q["corrigeSon"] != null -> if (!local) JSONObject().put("ok", false).put("erreur", "cette correction se fait sur le PC de la station")
                    else { val err = f.corrigeSon(q["corrigeSon"].orEmpty()); f.json().also { if (err != null) it.put("ok", false).put("erreur", err) } }
                r.methode != "POST" -> { if (q["vie"] == "1" && (f.arme || f.attend || f.autoActif || f.reglageEnCours || f.testSon.actif) && controle.vie(cl)) f.vie(); f.json().put("controle", controle.json(cl)) }
                q["arret"] == "1" -> {
                    stopsVus.incrementAndGet()
                    val pq = if (cl.distant) "arrêt demandé depuis un autre appareil" else "arrêt demandé"
                    // « bouton »: the FT8/FT4 card's own stop, which may leave the automation on (its option); Échap and the TX light never send it.
                    if (q["bouton"] == "1") f.arreteBouton(pq) else f.arrete(pq)
                    f.json()
                }
                q["reste"] == "1" && !local -> f.json().put("ok", false).put("erreur", "« Rester en auto » se coche depuis la page de ce PC, pas à distance")
                q["actif"] == "0" -> { f.active(false); f.json() }
                // « Abandonner »: the contact dropped, nothing armed (the safe direction, from anyone).
                q["abandon"] == "1" -> { f.abandonne(); f.json() }
                // Where our transmission starts (read from our own signal heard again): a value in ms, « mesure » (the whole measure), « 0 »; and « auto ». This PC's page only.
                q["calage"] != null || q["calageAuto"] != null || q["calageFreqAuto"] != null || q["calageFreq"] != null -> {
                    if (!local) JSONObject().put("ok", false).put("erreur", "ce réglage se fait depuis la page de ce PC, pas à distance")
                    else {
                        q["calageAuto"]?.let { f.calageAuto = it == "1" }
                        q["calageFreqAuto"]?.let { f.calageFreqAuto = it == "1" }
                        if (q["calageFreq"] == "0") f.remetCalageFreq()
                        val err = q["calage"]?.let { v -> if (v == "mesure") f.appliqueMesure(true) else f.poseCalageTx(v.toLongOrNull() ?: 0L, true) }
                        f.json().also { if (err != null) it.put("ok", false).put("erreur", err) }
                    }
                }
                // « Appeler tout seul un CQ d'un nouveau pays / locator »: ticked from this PC's own page only, as the automation's box; unticked by anyone.
                (q["acp"] == "1" || q["acc"] == "1") && !local -> f.json().put("ok", false).put("erreur", "l'appel automatique d'un CQ se coche depuis la page de ce PC, pas à distance")
                // The « Émission automatique » box: ticked from this PC's own page only, unticked by anyone.
                q["auto"] != null -> { val err = f.metAuto(q["auto"] == "1", local); f.json().also { if (err != null) it.put("ok", false).put("erreur", err) } }
                // « Tester en émission »: keys the rig (through « Régler le niveau ») and may change this PC's card and volume: this PC's page only.
                q["testeSon"] == "1" && !local -> JSONObject().put("ok", false).put("erreur", "le test en émission se lance depuis la page du PC de la station")
                q["cq"] == "1" || q["repond"] != null || q["appelle"] != null || q["suivant"] == "1" || q["actif"] == "1" || q["tune"] == "1" || q["regleNiveau"] == "1" || q["testeSon"] == "1" -> controle.refus(cl, emetQuelqueChose())
                    ?.let { JSONObject().put("ok", false).put("erreur", it).put("controle", controle.json(cl)) } ?: run {
                    val err = runCatching {
                        when {
                            q["cq"] == "1" -> f.appelleCq()
                            q["actif"] == "1" -> f.active(true)
                            q["tune"] == "1" -> f.tune()
                            q["regleNiveau"] == "1" -> f.regleNiveau(usbMod50 = q["usbMod50"] == "1")
                            q["testeSon"] == "1" -> f.demarreTestSon()
                            q["appelle"] != null -> f.appelleStation(q["appelle"].orEmpty(), q["loc"].orEmpty())
                            q["suivant"] == "1" -> f.suivant()
                            else -> f.repond(recuFt8(q, son?.ft8?.mode ?: "FT8"))
                        }
                    }.getOrElse { it.message ?: "erreur" }
                    if (err == null) controle.prend(cl, "FT8/FT4")
                    f.json().also { if (err != null) it.put("ok", false).put("erreur", err) }
                }
                else -> f.reglage(q)
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // « Trafic satellite »: its state (GET; the page's « still there » with vie=1), a voice memory recorded (POST body),
        // its settings (POST, nothing keyed), an over (POST joue=1, through the controller's rules), STOP from anyone.
        if (chemin == "/api/trafic-sat" || chemin == "/api/trafic-sat/voix") {
            val f = traficLeo
            val cl = fr.f4ioz.satcombo.datv.ControleEmission.Client(q["client"].orEmpty().take(40).ifBlank { "ip:" + c.inetAddress?.hostAddress },
                !ici, c.inetAddress?.hostAddress.orEmpty())
            val o = when {
                f == null -> JSONObject().put("ok", false).put("absent", true)
                chemin == "/api/trafic-sat/voix" && r.methode == "POST" -> {
                    val n = q["n"]?.toIntOrNull() ?: 0
                    val corps = RequeteHttp.corps(c.getInputStream(), r, 8L * 1024 * 1024)
                    val err = if (corps == null) "fichier trop gros ou coupé" else f.enregistreVoix(n, q["nom"], corps)
                    f.json().also { if (err != null) it.put("ok", false).put("erreur", err) }
                }
                r.methode != "POST" -> {
                    if (q["vie"] == "1" && (!f.emet || controle.vie(cl))) f.vie()
                    f.json().put("controle", controle.json(cl))
                }
                q["arret"] == "1" -> { f.arrete(if (cl.distant) "arrêt demandé depuis un autre appareil" else "arrêt demandé")
                    if (!emetQuelqueChose()) controle.libere(); f.json() }
                // « Direct (sans satellite) »: a frame on the ground leaves from a click on this PC's own page only.
                q["joue"] == "1" && q["aprsDirect"] != null && !estUnGesteLocal(r, local) ->
                    JSONObject().put("ok", false).put("erreur", "APRS terrestre : seulement par un clic sur la page du PC de la station")
                q["joue"] == "1" -> controle.refus(cl, emetQuelqueChose())
                    ?.let { JSONObject().put("ok", false).put("erreur", it).put("controle", controle.json(cl)) } ?: run {
                    f.vie()
                    val err = runCatching { f.action(q) }.getOrElse { it.message ?: "erreur" }
                    if (err == null) controle.prend(cl, "Trafic satellite")
                    f.json().also { if (err != null) it.put("ok", false).put("erreur", err) }
                }
                else -> f.reglage(q)
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // The transmissions: one controller at a time, its heartbeat, STOP from anyone ([ControleEmission]).
        if (chemin == "/api/emission/controle" || (r.methode == "POST" && chemin in ROUTES_TX)) {
            val cl = fr.f4ioz.satcombo.datv.ControleEmission.Client(q["client"].orEmpty().take(40).ifBlank { "ip:" + c.inetAddress?.hostAddress },
                !ici, c.inetAddress?.hostAddress.orEmpty())
            envoie(sortie, "200 OK", "application/json; charset=utf-8", controleTx(chemin, r.methode, q, cl, estUnGesteLocal(r, local)).toString().toByteArray()); return
        }
        // The SSTV cockpit's other routes: read, preview, templates, queue, pasted pictures (nothing transmitted here).
        if (chemin == "/api/sstv/cockpit" || chemin.startsWith("/api/sstv/cockpit/")) {
            val k = cockpitSstv
            if (k == null) { envoie(sortie, "200 OK", "application/json; charset=utf-8", "{\"ok\":false,\"absent\":true}".toByteArray()); return }
            if (r.methode == "POST" && !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"])) {
                envoie(sortie, "403 Forbidden", "application/json; charset=utf-8", JSONObject().put("ok", false).put("erreur", "origine refusée").toString().toByteArray()); return
            }
            fun json(o: JSONObject) = envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            fun non(m: String) = json(JSONObject().put("ok", false).put("erreur", m))
            fun compo(): fr.f4ioz.satcombo.sstv.CompositionSstv.Composition? =
                runCatching { fr.f4ioz.satcombo.sstv.CompositionSstv.lis(JSONObject(q["c"].orEmpty())) }.getOrNull()
            when (chemin.removePrefix("/api/sstv/cockpit")) {
                "" -> json(k.json(q["mode"], q["fsk"] == "1"))
                "/apercu.png" -> {
                    val b = compo()?.let { c -> runCatching { k.apercuPng(c) }.getOrNull() }
                    if (b == null) envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", "pas d'image".toByteArray())
                    else envoie(sortie, "200 OK", "image/png", b)
                }
                "/repondre" -> k.repondre(q["nom"].orEmpty(), q["note"]?.toIntOrNull())
                    ?.let { json(JSONObject().put("ok", true).put("c", fr.f4ioz.satcombo.sstv.CompositionSstv.json(it))) } ?: non("image reçue introuvable")
                "/envoyee.png" -> {
                    val f = k.envoyee(q["nom"].orEmpty())
                    if (f == null) envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", "introuvable".toByteArray()) else envoieFichier(sortie, r, f, "image/png")
                }
                else -> when {
                    r.methode != "POST" -> non("POST seulement")
                    chemin == "/api/sstv/cockpit/colle" -> {
                        val b = RequeteHttp.corps(c.getInputStream(), r, CockpitSstvPc.OCTETS_MAX.toLong())
                        if (b == null) non("image trop grosse ou coupée")
                        else k.colle(b).fold({ json(JSONObject().put("ok", true).put("src", it)) }, { non(it.message ?: "image illisible") })
                    }
                    chemin == "/api/sstv/cockpit/file/ajoute" -> {
                        val cc = compo() ?: return non("composition illisible")
                        val id = k.ajoute(cc) ?: return non("la file est pleine (" + CockpitSstvPc.FILE_MAX + " images prêtes au plus)")
                        json(JSONObject().put("ok", true).put("id", id))
                    }
                    chemin == "/api/sstv/cockpit/file/retire" -> { k.retire(q["id"].orEmpty()); json(JSONObject().put("ok", true)) }
                    chemin == "/api/sstv/cockpit/file/vide" -> { k.videEnvoyees(); json(JSONObject().put("ok", true)) }
                    chemin == "/api/sstv/cockpit/modele" -> {
                        if (q["supprime"] == "1") { k.supprimeModele(q["nom"].orEmpty()); json(JSONObject().put("ok", true)) }
                        else { val cc = compo() ?: return non("composition illisible"); k.enregistreModele(q["nom"].orEmpty(), cc)?.let { non(it) } ?: json(JSONObject().put("ok", true)) }
                    }
                    chemin == "/api/sstv/cockpit/reglage" -> {
                        if (k.emet) return non("en émission : rien ne change")
                        q["voie"]?.let { k.voie = it }
                        q["niveau"]?.toIntOrNull()?.let { sstvPoste?.niveauDb = it }
                        json(JSONObject().put("ok", true))
                    }
                    else -> non("route inconnue")
                }
            }
            return
        }
        // The modules switched from another site's page open in the same browser: refused, as Démarrage's settings are.
        if (r.methode == "POST" && (chemin == "/api/modules" || chemin == "/api/nonsat") && !SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"])) {
            envoie(sortie, "403 Forbidden", "application/json; charset=utf-8", JSONObject().put("ok", false).put("erreur", "origine refusée").toString().toByteArray()); return
        }
        // EME: JT65 heard (settings from this PC only) and sent (disarmed, simulated, a click for a message, STOP from anyone).
        if (chemin == "/api/eme/jt65") {
            val rx = jt65
            val o = if (rx == null) JSONObject().put("ok", false).put("absent", true) else {
                if (r.methode == "POST") {
                    if (!local) { envoie(sortie, "403 Forbidden", "application/json; charset=utf-8", JSONObject().put("ok", false).put("erreur", "ce réglage se change seulement sur le PC de la station").toString().toByteArray()); return }
                    q["actif"]?.let { rx.actif = it == "1"; if (it == "1") son?.assureSource() }
                    q["sousMode"]?.toIntOrNull()?.let { rx.sousMode = it }
                    q["dx"]?.let { rx.dxDemande = it.trim().uppercase().take(12) }
                }
                rx.json()
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/eme/doppler" || chemin == "/api/eme/echo" || chemin == "/api/eme/qso" || chemin == "/api/eme/liaison") {
            val o = when (chemin) { "/api/eme/doppler" -> emeDopplerRoute(r, q, local); "/api/eme/echo" -> emeEchoRoute(r, q, local)
                "/api/eme/liaison" -> fr.f4ioz.satcombo.demo.ApiEme.liaison(q); else -> emeQsoRoute(r, q, local) }
            envoie(sortie, if (o.optBoolean("interdit")) "403 Forbidden" else "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (chemin == "/api/eme/tx") {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", emeTxRoute(r, q, local).toString().toByteArray()); return
        }
        // The CW keyed on the rig (read only: its side tone, or the key on a serial line): settings from this PC only.
        if (chemin == "/api/cw/cle") {
            val m = manipCw
            val o = if (m == null) JSONObject().put("ok", false).put("absent", true) else {
                if (r.methode == "POST") {
                    if (!local) { envoie(sortie, "403 Forbidden", "application/json; charset=utf-8", JSONObject().put("ok", false).put("erreur", "ce réglage se change seulement sur le PC de la station").toString().toByteArray()); return }
                    q["source"]?.let { m.source = it }
                    q["port"]?.let { m.port = it }
                    q["ligne"]?.let { m.ligne = it }
                    q["inverse"]?.let { m.inverse = it == "1" }
                    q["ton"]?.toIntOrNull()?.let { m.tonHz = it }
                    if (q["efface"] == "1") m.efface()
                }
                m.json(q["ports"] != "0")
            }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        // CW on the air (the CW tab): the same arming, one message per gesture, STOP from anyone.
        if (chemin.startsWith("/api/cw/tx")) {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", cwTxRoute(chemin, r, q, local).toString().toByteArray()); return
        }
        // « Aligner la montée »: the echo measured, a shift proposed. Every action is a click of this PC's own page; reading it is free.
        if (chemin == "/api/alignement") {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", alignementRoute(r, q, local, c.inetAddress?.hostAddress.orEmpty(), ici).toString().toByteArray()); return
        }
        // The TH-D72's APRS (its KISS TNC keys itself): one frame per click on this PC's own page.
        if (chemin == "/api/kiss/emet") {
            envoie(sortie, "200 OK", "application/json; charset=utf-8", kissTx(chemin, r, q, local).toString().toByteArray()); return
        }
        // Another program on this PC sharing the rig and the mast through SatMe-PC: its own routes, refused near a pass.
        if (r.methode == "POST" && chemin in ROUTES_PARTAGE) {
            val (statut, o) = runCatching { partage(chemin, q, r) }.getOrElse { "200 OK" to JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
            envoie(sortie, statut, "application/json; charset=utf-8", o.toString().toByteArray()); return
        }
        if (r.methode == "POST") {
            val res = runCatching { action(chemin, q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
            envoie(sortie, "200 OK", "application/json; charset=utf-8", res.toString().toByteArray())
            return
        }
        if (chemin.startsWith("/api/guide/image/")) {
            val b = fr.f4ioz.satcombo.demo.GuidePagePc.image(chemin.substringAfterLast('/'))
            if (b != null) envoie(sortie, "200 OK", "image/webp", b) else envoie(sortie, "404 Not Found", "text/plain", ByteArray(0))
            return
        }
        when (chemin) {
            "/", "/index.html", "/pc" -> envoie(sortie, "200 OK", "text/html; charset=utf-8", PagePc.HTML.toByteArray())
            "/api/police-drapeaux" -> PagePc.POLICE_DRAPEAUX?.let { envoie(sortie, "200 OK", "font/woff2", it) } ?: envoie(sortie, "404 Not Found", "text/plain", ByteArray(0))
            "/api/lib/three.js", "/api/lib/satellite.js", "/api/lib/relief.png" -> PagePc.bibliotheque(chemin.substringAfterLast('/'))
                ?.let { envoie(sortie, "200 OK", if (chemin.endsWith(".png")) "image/png" else "text/javascript; charset=utf-8", it) }
                ?: envoie(sortie, "404 Not Found", "text/plain", ByteArray(0))
            // The built-in manual (F1): the guide's chapters, and its full-text search.
            "/api/manuel" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", fr.f4ioz.satcombo.demo.Manuel.REPONSE)
            "/api/manuel/cherche" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                fr.f4ioz.satcombo.demo.Manuel.chercheJson(q["q"].orEmpty().take(200)).toString().toByteArray())
            // Every tab here but the functions not about satellites left unticked; the phone offers some of them.
            "/api/capacites" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", capacites().toString().toByteArray())
            "/api/etat" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", etat().toString().toByteArray())
            // The last commands sent to the TS-2000 and what it answered (read only): to see what the real rig says.
            "/api/ts2000/trace" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().apply {
                val l = station.lienTs2000Cat()
                put("ouvert", l?.isOpen == true)
                put("dernierRefus", l?.dernierRefus ?: "")
                put("commandes", org.json.JSONArray(l?.trace() ?: emptyList<String>()))
            }.toString().toByteArray())
            // The IC-9700 read for another program on this PC, receive only: dial, mode, S-meter; the rig's scope (USB).
            "/api/poste/lecture", "/api/poste/spectre" -> {
                if (!SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"])) {
                    envoie(sortie, "403 Forbidden", "application/json; charset=utf-8", JSONObject().put("ok", false).put("erreur", "origine refusée").toString().toByteArray()); return
                }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", lecturePoste(chemin == "/api/poste/spectre", q).toString().toByteArray())
            }
            // This SatMe-PC's start: a page left open sees a new one (updated, restarted) and reloads, never while transmitting.
            "/api/lancement" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                JSONObject().put("id", lancement).put("emet", emetQuelqueChose()).toString().toByteArray())
            // The satellite link: on or not, its port, who listens.
            "/api/lien" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (lien?.let { l ->
                JSONObject().put("on", l.actif).put("port", l.port).put("ecoute", l.ecoute).put("clients", l.nbClients)
                    .put("erreur", l.erreur).put("reseau", reseau)
            } ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/rigctld" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (rigctld?.json() ?: JSONObject().put("absent", true)).toString().toByteArray())
            // The USB knob: its state; the page's tab told at each reading (the « Auto » target follows it).
            "/api/annonces" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (annonces?.json() ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/boitier" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (boitier?.let { b -> runCatching { b.json() }.getOrNull() } ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/molette" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (molette?.let { m -> m.contextePage(q["ctx"]); m.json() } ?: JSONObject().put("absent", true)).toString().toByteArray())
            // The Doppler/CAT log: on or not, the last files (downloaded from the journal's route).
            "/api/doppler" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().put("on", station.settings.journalDoppler)
                .put("detaille", spectreJournal?.actif ?: false)
                .put("fichiers", JSONArray(station.journauxDoppler().take(8).map { JSONObject().put("nom", it.name).put("taille", it.length()) }))
                .toString().toByteArray())
            // The Facile interface's badges (FM, SSB, CW, SSTV) of every satellite, from the transmitters already known; read only.
            "/api/modes" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", fr.f4ioz.satcombo.demo.FacilePagePc.modesJson(station.emetteursConnus()).toString().toByteArray())
            // The log is only read when a sked is announced: without one, no pass can be marked as worth it.
            "/api/passages" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.passages(station,
                carnet?.takeIf { station.etat.value.skeds.isNotEmpty() }
                    ?.let { c -> runCatching { fr.f4ioz.satcombo.domain.PassagesRecommandes.acquis(c.contacts()) }.getOrNull() }).toString().toByteArray())
            // The followed satellite's passes of the next 3 days, by day (read only; `decalage` = the browser's offset in minutes).
            "/api/suivi/passages" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                JsonPc.suiviPassages3j(station, q["decalage"]?.toIntOrNull() ?: 0).toString().toByteArray())
            // « Prêt pour le passage »: read only, nothing is started from here.
            "/api/passage/pret" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", pretPassage().toString().toByteArray())
            // One pass of the lists looked at before it happens (its sky path, its figures): read only, nothing is followed nor tuned.
            "/api/passage/apercu" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (station.apercuPassage(q["catnum"]?.toIntOrNull() ?: 0, q["aos"]?.toLongOrNull() ?: 0L)
                    ?: JSONObject().put("ok", false).put("erreur", "passage inconnu")).toString().toByteArray())
            // The mast's plan for the pass followed or next (a preview without a mast), and a contact's pass as the mast went.
            "/api/rotor/plan" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                fr.f4ioz.satcombo.demo.ApiRotorPlan.plan(station.stationRotor.apercuPlan(), station.stationRotor.etat.value).toString().toByteArray())
            "/api/carnet/rotor" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                fr.f4ioz.satcombo.demo.ApiRotorPlan.journal(journal?.passages() ?: emptyList(), q["t"]?.toLongOrNull() ?: 0L, q["sat"].orEmpty(),
                    fr.f4ioz.satcombo.demo.ApiRotorPlan.limites(station.stationRotor.etat.value),
                    station.stationRotor.etat.value.rotorMaxError.toDouble()).toString().toByteArray())
            "/api/satellites" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.satellites(station).toString().toByteArray())
            "/api/orbites" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.orbites(station).toString().toByteArray())
            "/api/ports" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.ports(station).toString().toByteArray())
            "/api/trace" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject()
                .put("catnum", station.etat.value.suivi?.catalogNumber ?: 0)
                // The track starts an eighth of an orbit ago: the point for now is the 20th of 160.
                .put("ici", 20)
                .put("points", JSONArray(station.traceAuSol().map { (la, lo) -> JSONArray(listOf(Math.round(la * 100) / 100.0, Math.round(lo * 100) / 100.0)) }))
                .toString().toByteArray())
            "/api/qo100/panorama" -> {
                val d = sdr
                val actif = d != null && d.etat.value.actif
                if (actif) d!!.demandePanorama()
                val o = ApiQo100.panorama(actif, d?.panorama, d?.axeQo100(), q["n"]?.toIntOrNull() ?: 512, d?.panoramaTrames ?: 0L, if (actif) d!!.mesureBalise() else null,
                    ApiQo100.fenetre(q["bas"], q["haut"]))
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            // The signals on the transponder, each judged (BLU, CW, FT8…): asking is what keeps the analysis on.
            "/api/qo100/analyseur" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (qo100?.analyseur?.json() ?: JSONObject().put("absent", true)).toString().toByteArray())
            // What receives on QO-100 now (decoders, channels, skimmer, the SSTV search): the analyser's zones, read only.
            "/api/qo100/zones" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", zonesQo100.json().toString().toByteArray(Charsets.UTF_8))
            "/api/qo100/signaux" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (qo100?.signaux?.let { it.demande(); signauxQo100(it) } ?: JSONObject().put("actif", false).put("absent", true)).toString().toByteArray())
            "/api/qo100/trafic" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (trafic?.json() ?: JSONObject().put("absent", true)).toString().toByteArray())
            // The Sun behind QO-100: the outages to come, the one under way (read only; for the page and a web site).
            // The APRS messages to the station's callsign (any SSID) and the bulletins: a reading list, nothing sent.
            "/api/aprs/messages" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (son?.aprs?.let { a ->
                val moi = station.settings.callsign
                fr.f4ioz.satcombo.aprs.MessagesAprs.json(fr.f4ioz.satcombo.aprs.MessagesAprs.boite(a.paquets, moi), moi)
            } ?: JSONObject().put("present", false).put("messages", JSONArray())).toString().toByteArray())
            // What the APRS transmit card needs: Thursday's net, its messages, the messages sent and their acknowledgements, the ISS pass.
            "/api/aprs/emission" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.aprsEmission(station, son?.aprs?.paquets.orEmpty()).toString().toByteArray())
            "/api/frequences" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", frequences.json().toString().toByteArray())
            "/api/frequences/doppler.sqf" -> envoie(sortie, "200 OK", "text/plain; charset=windows-1252", frequences.sqf(q["quoi"]).toByteArray(charset("windows-1252")),
                "Content-Disposition: attachment; filename=\"Doppler.SQF\"\r\n")
            "/api/frequences/trsp" -> {
                val n = q["catnum"]?.toIntOrNull() ?: station.etat.value.suivi?.catalogNumber ?: 0
                envoie(sortie, "200 OK", "text/plain; charset=utf-8", frequences.trsp(n).toByteArray(), "Content-Disposition: attachment; filename=\"$n.trsp\"\r\n")
            }
            "/api/frequences/trsp.zip" -> envoie(sortie, "200 OK", "application/zip", frequences.trspZip(q["quoi"]),
                "Content-Disposition: attachment; filename=\"satme-trsp.zip\"\r\n")
            "/api/iss/visible" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", issVisible.json(q["jours"]?.toIntOrNull() ?: 3).toString().toByteArray())
            // The EME tab: the Moon followed (a calculation only).
            "/api/eme" -> {
                val o = station.etat.value.observateur
                val j = if (o == null) fr.f4ioz.satcombo.demo.ApiEme.sansPosition()
                    else fr.f4ioz.satcombo.demo.ApiEme.json(o.latDeg, o.lonDeg, o.altMeters, System.currentTimeMillis(), q["bande"]?.toDoubleOrNull() ?: 144.0,
                        q["elmin"]?.toDoubleOrNull() ?: 10.0, station.etat.value.locator, q["dx"].orEmpty())
                envoie(sortie, "200 OK", "application/json; charset=utf-8", j.toString().toByteArray())
            }
            // The EME planner (14, 30 or 90 days, a tenth of a second to compute): a calculation only.
            "/api/eme/plan" -> {
                val o = station.etat.value.observateur
                val j = if (o == null) fr.f4ioz.satcombo.demo.ApiEme.sansPosition()
                    else fr.f4ioz.satcombo.demo.ApiEme.plan(o.latDeg, o.lonDeg, o.altMeters, System.currentTimeMillis(), q["jours"]?.toIntOrNull() ?: 30,
                        q["bande"]?.toDoubleOrNull() ?: 144.0, q["elmin"]?.toDoubleOrNull() ?: 10.0, q["dx"].orEmpty(), java.time.ZoneId.systemDefault(),
                        fr.f4ioz.satcombo.demo.ApiEme.stationLiaison(q))
                envoie(sortie, "200 OK", "application/json; charset=utf-8", j.toString().toByteArray())
            }
            // One EME schedule into a calendar (the passes' own writer).
            "/api/eme/sked.ics" -> {
                val o = station.etat.value.observateur
                val d = q["debut"]?.toLongOrNull(); val f = q["fin"]?.toLongOrNull()
                if (o == null || d == null || f == null) envoie(sortie, "400 Bad Request", "text/plain; charset=utf-8", "position ou fenêtre manquante".toByteArray())
                else envoie(sortie, "200 OK", fr.f4ioz.satcombo.domain.CalendrierPassages.TYPE,
                    fr.f4ioz.satcombo.demo.ApiEme.skedIcs(o.latDeg, o.lonDeg, o.altMeters, d, f, q["bande"]?.toDoubleOrNull() ?: 144.0, q["dx"].orEmpty(),
                        System.currentTimeMillis()).toByteArray(),
                    "Content-Disposition: attachment; filename=\"satme-sked-eme-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
                        .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(d)) + ".ics\"\r\n")
            }
            // The Moon's rises and sets beside the passes (information rows only: never a pass, a reminder or the agenda).
            "/api/eme/levers" -> {
                val o = station.etat.value.observateur
                val j = if (o == null) fr.f4ioz.satcombo.demo.ApiEme.sansPosition()
                    else fr.f4ioz.satcombo.demo.ApiEme.levers(o.latDeg, o.lonDeg, o.altMeters, System.currentTimeMillis(), q["elmin"]?.toDoubleOrNull() ?: 0.0)
                envoie(sortie, "200 OK", "application/json; charset=utf-8", j.toString().toByteArray())
            }
            // The Moon on the shared map (only fetched while its box is ticked).
            "/api/eme/carte" -> {
                val o = station.etat.value.observateur
                envoie(sortie, "200 OK", "application/json; charset=utf-8", fr.f4ioz.satcombo.demo.ApiEme.carte(o?.latDeg, o?.lonDeg, o?.altMeters ?: 0.0,
                    System.currentTimeMillis(), q["dx"].orEmpty()).toString().toByteArray())
            }
            "/api/rotor/astre" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", astre.json().toString().toByteArray())
            "/api/qo100/soleil" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", eblouissement.json().toString().toByteArray())
            "/api/qo100/qualite" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (qo100?.json() ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/qo100" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.qo100(station, q["plan"] == "1", sdr?.gammeHz).toString().toByteArray())
            "/api/sdr/nettoyage" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (sdr?.let { JsonPc.nettoyage(it) } ?: JSONObject().put("ok", false)).toString().toByteArray())
            "/api/sdr" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (sdr?.let { JsonPc.sdr(it) } ?: JSONObject().put("absent", true)).toString().toByteArray())
            // The waterfall's scale: the satellites' downlinks in the receiver's view, Doppler applied.
            "/api/sdr/echelle" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (sdr?.let { fr.f4ioz.satcombo.domain.EchelleSdr.json(it.echelle(), System.currentTimeMillis()) } ?: JSONObject().put("ok", false)).toString().toByteArray())
            "/api/conversion" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.tableConversion(station, sdr).toString().toByteArray())
            "/api/calibration" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", calibration.references().toString().toByteArray())
            "/api/calibration/fcch" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", calibration.fcch(q["arfcn"]?.trim()?.toIntOrNull() ?: -1).toString().toByteArray())
            "/api/calibration/mesure" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (q["hz"]?.toLongOrNull()?.let {
                calibration.mesure(it, q["fenetre"]?.toDoubleOrNull() ?: 20_000.0, q["maintien"] == "1", q["pic"]?.toLongOrNull(), q["lobes"] == "1")
            } ?: JSONObject().put("ok", false).put("erreur", "fréquence ?")).toString().toByteArray())
            "/api/sdr/spectre" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (sdr?.let { JsonPc.spectre(it, q["span"]?.toIntOrNull() ?: 48_000, q["n"]?.toIntOrNull() ?: 512, q["autour"] == "ecoute", q["dx"]?.toIntOrNull() ?: 0) } ?: JSONObject()).toString().toByteArray())
            "/api/sondes" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (sdr?.let { JsonPc.sondes(it) } ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/meteor" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (sdr?.let { JsonPc.meteor(it) } ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/meteor/apercu.png" -> {
                val png = sdr?.meteor?.apercuPng()
                if (png != null) envoie(sortie, "200 OK", "image/png", png) else envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", "pas d'aperçu".toByteArray())
            }
            "/api/sked/video" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (videoSked?.etat?.let { e ->
                JSONObject().put("enCours", e.enCours).put("progression", e.progression.toDouble()).put("nom", e.nom).put("erreur", e.erreur) }
                ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/telephone/liste" -> {
                val t = telephone
                val o = if (t == null || !t.connecte) JSONObject().put("ok", false)
                    else runCatching { t.liste().put("ok", true).put("adresse", t.adresse).put("version", t.version) }
                        .getOrElse { JSONObject().put("ok", false).put("erreur", "téléphone injoignable") }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            "/api/telephone/qr" -> {
                // The QR code's progress: waiting, the phone joined, or why not.
                val e = appairage?.verifie() ?: AppairagePc.Etat(erreur = "indisponible")
                val o = JSONObject().put("ouvert", e.ouvert).put("joint", e.joint).put("telephone", e.telephone).put("erreur", e.erreur)
                    .put("connecte", telephone?.connecte == true).put("adresse", telephone?.adresse.orEmpty()).put("version", telephone?.version.orEmpty())
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            "/api/telephone/etat" -> {
                val r2 = telephone?.rapatriement
                val o = JSONObject().put("enCours", r2?.enCours == true).put("fait", r2?.fait ?: 0).put("total", r2?.total ?: 0)
                    .put("bilans", JSONArray(r2?.bilans.orEmpty().map { JsonPc.bilanTelephone(it) }))
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            "/api/datv" -> {
                val d = datv
                d?.retrouveDeTempsEnTemps()
                val o = if (d == null) JSONObject().put("ok", false) else JsonPc.datv(d).put("carte", carteDatv(d)).put("verrouDepuis", d.verrouDepuisMs).also { o ->
                    qrzDatv?.let { z ->
                        val (l, sp) = indicatifsDatv(d)
                        z.suit(l)
                        // « spectre »: the station selected on the wide band spectrum (as the list writes it), locked or not.
                        o.put("qrz", z.json(l, station.etat.value.observateur)
                            .put("service", fr.f4ioz.satcombo.datv.QrzDatv.indicatifDans(d.etat.service))
                            .put("spectre", sp))
                    }
                }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            "/api/iq" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (iq?.json()?.put("ok", true) ?: JSONObject().put("ok", false)).toString().toByteArray())
            "/api/sstv/emission" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (emissionSstv?.json()?.put("ok", true) ?: JSONObject().put("ok", false)).toString().toByteArray())
            // The picture a start would send now, the callsign over it (nothing transmitted).
            "/api/sstv/emission/apercu.png" -> {
                val m = fr.f4ioz.satcombo.sstv.SstvMode.byName(q["mode"].orEmpty())
                val b = emissionSstv?.let { e -> e.apercuPng(m ?: e.mode) }
                if (b == null) envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", "pas d'image".toByteArray())
                else envoie(sortie, "200 OK", "image/png", b)
            }
            "/api/datv/emission" -> {
                val o = emission?.json()?.put("ok", true)?.put("coupeTx", sdr?.coupeTxEnReception == true)
                    ?.put("plutoHote", sdr?.plutoHote.orEmpty())?.put("plutoPort", sdr?.plutoPort ?: 0) ?: JSONObject().put("ok", false)
                // The band plan's channels free or busy on the ground station's spectrum (« Créneaux »).
                emission?.let { e ->
                    val l = large
                    val notre = if (e.etat.emet && !e.etat.chargeFictive && !e.etat.interieur) e.etat.frequenceKhz + fr.f4ioz.satcombo.datv.PlanQo100.DECALAGE_KHZ else null
                    val cr = l?.creneaux(e.srKs, e.rolloffEffectif.alpha, notre, station.settings.callsign)
                        ?: fr.f4ioz.satcombo.datv.CreneauxDatv.calcule(e.srKs, e.rolloffEffectif.alpha, null, notreDescenteKhz = notre, indicatif = station.settings.callsign)
                    o.put("creneaux", fr.f4ioz.satcombo.datv.CreneauxDatv.json(cr)).put("creneauxSpectre", l != null && l.on && l.frais())
                    // The free-slot hint for the frequency set (indicative only), and who drives the transmission, for this tab.
                    o.put("indice", indiceDatv(e))
                    q["client"]?.takeIf { it.isNotBlank() }?.let { id ->
                        o.put("controle", controle.json(fr.f4ioz.satcombo.datv.ControleEmission.Client(id.take(40), !ici, c.inetAddress?.hostAddress.orEmpty())))
                    }
                }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            "/api/datv/qrz/photo" -> {
                val p = qrzDatv?.photo(q["c"].orEmpty())
                if (p == null) envoie(sortie, "404 Not Found", "text/plain", "pas de photo".toByteArray())
                else envoie(sortie, "200 OK", p.second, p.first)
            }
            "/api/datv/pointage" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (datv?.pointageJson() ?: JSONObject().put("ok", false)).toString().toByteArray())
            "/api/datv/historique" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (datv?.historique?.json(System.currentTimeMillis(), (q["fenetre"]?.toLongOrNull() ?: 3_600_000L).coerceIn(60_000L, 86_400_000L))
                    ?: JSONObject().put("ok", false)).toString().toByteArray())
            "/api/datv/son/niveaux" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (datv?.sonJson()?.put("ok", true) ?: JSONObject().put("ok", false)).toString().toByteArray())
            "/api/datv/accord-udp" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (accordUdp?.json()?.put("ok", true) ?: JSONObject().put("ok", false)).toString().toByteArray())
            "/api/datv/image.jpg" -> {
                val img = datv?.image
                if (img == null) envoie(sortie, "404 Not Found", "text/plain", "pas d'image".toByteArray())
                else envoie(sortie, "200 OK", "image/jpeg", img)
            }
            "/api/frise" -> {
                val (debut, lignes) = kotlinx.coroutines.runBlocking { station.frise((q["h"]?.toIntOrNull() ?: 12).coerceIn(2, 48), autopilote?.catnums().orEmpty()) }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", fr.f4ioz.satcombo.demo.ApiCalculs.friseJson(debut, lignes).toString().toByteArray())
            }
            "/api/sked" -> {
                val f = kotlinx.coroutines.runBlocking { station.sked(q["catnum"]?.toIntOrNull() ?: 0, q["loc"].orEmpty(), q["minEl"]?.toDoubleOrNull() ?: 0.0) }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", fr.f4ioz.satcombo.demo.ApiCalculs.skedJson(f).toString().toByteArray())
            }
            // Several satellites at once (the Sked tab, like the Planning): every window, each with its satellite.
            "/api/skeds" -> {
                val nums = q["catnums"].orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }
                val id = q["id"].orEmpty().take(40)
                val de = q["de"]?.toLongOrNull() ?: 0L; val a = q["a"]?.toLongOrNull() ?: 0L
                val rep = if (nums.isEmpty()) JSONObject().put("ok", false).put("erreur", "choisis au moins un satellite")
                else try {
                    val f = kotlinx.coroutines.runBlocking { station.skeds(nums, q["loc"].orEmpty(), q["minEl"]?.toDoubleOrNull() ?: 0.0, de, a) { id in recherchesSkedAnnulees } }
                    fr.f4ioz.satcombo.demo.ApiCalculs.skedJson(f).apply {
                        if (de > 0L && a > de && fr.f4ioz.satcombo.domain.PlanningSked.periodeLongue(de, a))
                            put("avertissement", "Période longue : les éléments orbitaux vieillissent, les fenêtres lointaines sont moins sûres.")
                    }
                } catch (x: java.util.concurrent.CancellationException) {
                    JSONObject().put("ok", false).put("annule", true).put("erreur", "recherche annulée")
                } finally { recherchesSkedAnnulees.remove(id) }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", rep.toString().toByteArray())
            }
            // The page's Cancel button: the search with this id stops at its next satellite.
            "/api/skeds/annule" -> {
                val id = q["id"].orEmpty().take(40)
                if (id.isNotEmpty()) { if (recherchesSkedAnnulees.size > 50) recherchesSkedAnnulees.clear(); recherchesSkedAnnulees.add(id) }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().put("ok", true).toString().toByteArray())
            }
            // One window told in full: the panel over the Sked tab.
            "/api/sked/detail" -> {
                val d = kotlinx.coroutines.runBlocking { station.detailSked(q["catnum"]?.toIntOrNull() ?: 0, q["loc"].orEmpty(), q["ind"].orEmpty(),
                    q["de"]?.toLongOrNull() ?: 0L, q["a"]?.toLongOrNull() ?: 0L) }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", fr.f4ioz.satcombo.demo.ApiCalculs.detailSkedJson(d).toString().toByteArray())
            }
            // The skeds chosen (?sel=catnum:de:a,…) as the Planning's outputs: its sheet (PDF, PNG), the texts to share, a calendar file.
            "/api/skeds/export", "/api/skeds/fiche.pdf", "/api/skeds/fiche.png", "/api/skeds.ics" -> {
                val choix = fr.f4ioz.satcombo.domain.PlanningSked.lisChoix(q["sel"].orEmpty())
                val zone = runCatching { java.time.ZoneId.of(q["tz"].orEmpty()) }.getOrDefault(java.time.ZoneId.systemDefault())
                val note = q["note"].orEmpty().trim().take(300)
                // The period searched (the tab's start and end), said on the sheet and in the texts.
                val periode = q["de"]?.toLongOrNull()?.let { de -> q["a"]?.toLongOrNull()?.takeIf { it > de }?.let { de to it } }
                val x = if (choix.isEmpty()) null else kotlinx.coroutines.runBlocking { station.exportSked(choix, q["loc"].orEmpty(), q["ind"].orEmpty()) }
                if (x == null || x.fenetres.isEmpty()) {
                    envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().put("ok", false).put("erreur",
                        if (choix.isEmpty()) "aucune fenêtre choisie" else if (x == null) "locator non reconnu (ou le mien inconnu)" else "ces fenêtres sont passées : relance la recherche").toString().toByteArray())
                } else {
                    val nom = "skeds-" + x.lui.locator + "-" + java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(zone).format(java.time.Instant.ofEpochMilli(x.fenetres.first().deMs))
                    val disp = { ext: String -> "Content-Disposition: ${if (q["dl"] == "1") "attachment" else "inline"}; filename=\"$nom.$ext\"\r\n" }
                    val ps = fr.f4ioz.satcombo.domain.PlanningSked
                    when (chemin) {
                        "/api/skeds/fiche.pdf" -> envoie(sortie, "200 OK", "application/pdf", FichePlanningPc.pdf(station.ficheSkeds(x, zone, note, q["minEl"]?.toDoubleOrNull() ?: 0.0, periode)), disp("pdf"))
                        "/api/skeds/fiche.png" -> envoie(sortie, "200 OK", "image/png", FichePlanningPc.pngUnique(FichePlanningPc.png(station.ficheSkeds(x, zone, note, q["minEl"]?.toDoubleOrNull() ?: 0.0, periode), 2f)), disp("png"))
                        "/api/skeds.ics" -> envoie(sortie, "200 OK", fr.f4ioz.satcombo.domain.CalendrierPassages.TYPE,
                            ps.ics(x.fenetres, x.lui, System.currentTimeMillis(), note).toByteArray(),
                            "Content-Disposition: attachment; filename=\"" + ps.nomFichier(x.lui, System.currentTimeMillis()) + ".ics\"\r\n")
                        else -> {
                            val wa = ps.texteWhatsApp(x.fenetres, x.lui, zone, x.indicatif, x.locator, x.distanceKm, x.emetteurs, note, periode = periode)
                            val tx = ps.texteX(x.fenetres, x.lui, zone, x.indicatif)
                            envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().put("ok", true).put("n", x.fenetres.size)
                                .put("texte", ps.texte(x.fenetres, x.lui, zone, x.indicatif, x.locator, x.distanceKm, x.emetteurs, note, periode))
                                .put("partage", JSONObject().put("wa", wa).put("x", tx).put("lienWa", fr.f4ioz.satcombo.domain.FichePlanning.lienWhatsApp(wa))
                                    .put("lienX", fr.f4ioz.satcombo.domain.FichePlanning.lienX(tx))).toString().toByteArray())
                        }
                    }
                }
            }
            "/api/planning/satellites" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONArray(station.satellitesPlanning().map { (n, c, f) ->
                JSONObject().put("nom", n).put("catnum", c).put("fav", f) }).toString().toByteArray())
            "/api/planning/fuseaux" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().put("ids", JSONArray(fr.f4ioz.satcombo.domain.FuseauPlanning.ids()))
                .put("choix", station.fuseauPlanning()).put("systeme", java.time.ZoneId.systemDefault().id).toString().toByteArray())
            "/api/planning/lieux" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", lieuxPlanningJson().toString().toByteArray())
            "/api/planning", "/api/planning/fiche.pdf", "/api/planning/fiche.png" -> {
                val de = q["de"]?.toLongOrNull() ?: 0L; val a = q["a"]?.toLongOrNull() ?: 0L
                val nums = q["sats"].orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
                val minEl = (q["minEl"]?.toDoubleOrNull() ?: 10.0).coerceIn(0.0, 89.0)
                val zone = runCatching { java.time.ZoneId.of(q["tz"].orEmpty()) }.getOrDefault(java.time.ZoneId.systemDefault())
                val e = station.etat.value
                // Another place than the usual station (a trip): never written to the settings.
                val lieuVide = fr.f4ioz.satcombo.domain.LieuxPlanning.vide(q["loc"], q["lat"], q["lon"])
                val lieu = if (lieuVide) null else fr.f4ioz.satcombo.domain.LieuxPlanning.depuisChamps(q["loc"], q["lat"], q["lon"], q["alt"], q["nom"], e.observateur?.altMeters ?: 0.0)
                if (a <= de || nums.isEmpty() || (e.observateur == null && lieuVide) || (!lieuVide && lieu == null)) {
                    envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().put("ok", false).put("erreur",
                        if (!lieuVide && lieu == null) "lieu invalide : locator de 4 ou 6 caractères, ou latitude et longitude en degrés"
                        else if (e.observateur == null && lieuVide) "renseigne ton locator ou choisis un autre lieu" else if (nums.isEmpty()) "choisis au moins un satellite" else "la fin doit suivre le début").toString().toByteArray())
                } else {
                    val fiche = kotlinx.coroutines.runBlocking { station.fichePlanning(nums, de, a, minEl, zone, lieu) }!!
                    val nom = "planning-" + java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(zone).format(java.time.Instant.ofEpochMilli(de))
                    when (chemin) {
                        "/api/planning/fiche.pdf" -> envoie(sortie, "200 OK", "application/pdf", FichePlanningPc.pdf(fiche),
                            "Content-Disposition: ${if (q["dl"] == "1") "attachment" else "inline"}; filename=\"$nom.pdf\"\r\n")
                        "/api/planning/fiche.png" -> {
                            val pages = FichePlanningPc.png(fiche, 2f)
                            if (q["page"] == null || q["page"] == "tout") {
                                // Every page of the sheet one under the other in one picture (the summary, then the passes with their polar plots and Doppler).
                                envoie(sortie, "200 OK", "image/png", FichePlanningPc.pngUnique(pages),
                                    "Content-Disposition: ${if (q["dl"] == "1") "attachment" else "inline"}; filename=\"$nom.png\"\r\n")
                            } else envoie(sortie, "200 OK", "image/png", pages[((q["page"]?.toIntOrNull() ?: 1) - 1).coerceIn(0, pages.size - 1)],
                                "Content-Disposition: ${if (q["dl"] == "1") "attachment" else "inline"}; filename=\"$nom.png\"\r\n")
                        }
                        else -> {
                            val texte = fr.f4ioz.satcombo.domain.PlanningDemo.texte(fiche.creneaux, fiche.deMs, fiche.aMs, minEl, fiche.noms, zone, e.indicatif, fiche.locator, fiche.lieuNom, fiche.lieuAutre)
                            envoie(sortie, "200 OK", "application/json; charset=utf-8", fr.f4ioz.satcombo.demo.ApiCalculs.planningJson(fiche.creneaux, texte, fiche).toString().toByteArray())
                        }
                    }
                }
            }
            "/api/sked/trace" -> {
                val tr = kotlinx.coroutines.runBlocking { station.traceSked(q["catnum"]?.toIntOrNull() ?: 0, q["loc"].orEmpty(),
                    q["de"]?.toLongOrNull() ?: 0L, q["a"]?.toLongOrNull() ?: 0L) }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", fr.f4ioz.satcombo.demo.ApiCalculs.traceSkedJson(tr).toString().toByteArray())
            }
            "/api/wavelog/profils" -> {
                val (l, err) = importPc?.let { kotlinx.coroutines.runBlocking { it.profils() } } ?: (emptyList<fr.f4ioz.satcombo.domain.ProfilsStation.Profil>() to "indisponible")
                envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().put("erreur", err ?: "")
                    .put("profils", JSONArray(l.map { JSONObject().put("id", it.id).put("carre", it.carre).put("indicatif", it.indicatif).put("nom", it.nom) })).toString().toByteArray())
            }
            "/api/carres" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                carnet.let { c -> val l = c?.contacts().orEmpty()
                    // Each grid's confirmations by source, once the QSL statuses were read from the online log.
                    val conf = c?.qsl?.takeIf { it.store.releveMs() > 0 }?.let { fr.f4ioz.satcombo.domain.Confirmations.bilan(l, it.associes(l)).parCarre }
                    fr.f4ioz.satcombo.demo.ApiCalculs.carres(l, station.etat.value.locator, station.etat.value.observateur, conf) }.toString().toByteArray())
            "/api/carnet/propositions" -> {
                val saisie = q["c"].orEmpty()
                val o = carnet?.let { c ->
                    val (etat, l) = c.propositions(saisie)
                    JSONObject().put("etat", etat.name).put("propositions", JSONArray(l.map { k ->
                        JSONObject().put("c", k.indicatif).put("nm", k.nom).put("n", k.contacts).put("sat", k.dernierSat)
                            .put("l", fr.f4ioz.satcombo.domain.Indicatifs.locatorPropose(k, k.indicatif)) }))
                } ?: JSONObject().put("etat", "VIDE").put("propositions", JSONArray())
                fr.f4ioz.satcombo.demo.ApiStation.lieuSaisi(o, saisie)
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            "/api/carnet/station" -> {
                val l = carnet?.historique(q["c"].orEmpty()) ?: emptyList()
                val o = fr.f4ioz.satcombo.demo.ApiStation.historiqueJson(l, station.etat.value.observateur, station.ficheQrz)
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            "/api/carnet/passages" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                fr.f4ioz.satcombo.demo.ApiCalculs.passagesFinisJson(station.passagesFinis(q["catnum"]?.toIntOrNull() ?: 0)).toString().toByteArray())
            "/api/carnet/records" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                fr.f4ioz.satcombo.demo.ApiStation.records(fr.f4ioz.satcombo.domain.RecordsCarnet.calcule(carnet?.contacts().orEmpty(), station.settings.manualLocator))
                    .toString().toByteArray())
            "/api/carnet" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.carnet(carnet).toString().toByteArray())
            // The log checked before export: what LoTW, eQSL or Wavelog would refuse, what looks wrong.
            "/api/carnet/controle" -> {
                val l = carnet?.contacts().orEmpty()
                envoie(sortie, "200 OK", "application/json; charset=utf-8",
                    fr.f4ioz.satcombo.domain.ControleAdif.json(fr.f4ioz.satcombo.domain.ControleAdif.controle(l), l.size).toString().toByteArray())
            }
            // The QSL statuses (eQSL, LoTW, paper) read from the online log: the summary.
            "/api/carnet/qsl" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (carnet?.qsl?.json() ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/reglages" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.reglages(station, son).put("wsjtxEtat", wsjtx?.etat().orEmpty()).toString().toByteArray())
            // The S.A.T. (CSN Technologies) as its /track last said: tracking by itself or idle, where the mast is, a reason not to aim it.
            "/api/rotor/sat" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", satCsn.json().toString().toByteArray())
            "/api/mes-satellites" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", station.mesSatellites().json().toString().toByteArray())
            "/api/prereglages-ft" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                station.catalogueFt().json { n -> station.emetteursConnus()[n].orEmpty() }.toString().toByteArray())
            "/api/sources" -> {
                // The orbital elements' choice, as on the phone.
                val c = station.choixSources()
                // The server's own groups (« osc »…), asked again at most every six hours.
                runCatching { station.actualiseGroupes(6 * 3_600_000L) }
                val o = fr.f4ioz.satcombo.demo.ApiStation.sources(c.serveur, c.seul, c.sources, station.etat.value.catalogue,
                    station.etat.value.satellites.size, celestrakParServeur = true)
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            // The guided tours in the station's language, the help texts, the two display options (GuidePagePc).
            "/api/guide" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", guide().toString().toByteArray())
            "/api/interface" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", interfaceJson().toString().toByteArray())
            "/api/apparence" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", apparenceJson(true).toString().toByteArray())
            // The FT8/FT4 contact card: the partner's QRZ record and photo (read only; the browser never contacts QRZ).
            "/api/qrz/fiche" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (qrzFiche?.json(q["indicatif"].orEmpty()) ?: JSONObject().put("ok", false).put("absente", true).put("raison", "indisponible")).toString().toByteArray())
            "/api/qrz/photo" -> {
                val p = qrzFiche?.photo(q["indicatif"].orEmpty())
                if (p == null) envoie(sortie, "404 Not Found", "text/plain", "pas de photo".toByteArray())
                else envoie(sortie, "200 OK", p.second, p.first)
            }
            "/api/qrz" -> {
                // Read only (a directory lookup), so a GET; nothing changes in the station.
                val f = carnet?.let { kotlinx.coroutines.runBlocking { it.ficheQrz(q["c"].orEmpty()) } }
                val o = fr.f4ioz.satcombo.demo.ApiStation.qrz(f, station.etat.value.observateur, station.ficheQrz)
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            "/api/ft8" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.ft8(son, station, carnet, ft8Tx).toString().toByteArray())
            "/api/thd72" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", fr.f4ioz.satcombo.demo.ApiStation.thd72(station.thd72.etat.value,
                station.etat.value.catModele == "THD72" && station.etat.value.catConnecte, station.thd72.bandeTx()).toString().toByteArray())
            "/api/kiss" -> {
                val k = kiss
                val o = if (k == null) JSONObject().put("absent", true) else {
                    val l = station.ports.liste()
                    val choisi = l.firstOrNull { it.cle == station.settings.aprsKissCle } ?: l.firstOrNull { it.cle == station.cleThd72 }
                    fr.f4ioz.satcombo.demo.ApiRadio.kiss(k.lien.etat.value, l.map { it.index to station.nomPort(it) },
                        choisi?.index, station.settings.aprsTravail, station.settings.aprsKissDoppler,
                        k.lignesPour(choisi?.cle), lignesAuChoix = true, voulue = k.frequenceVoulue()).let { o ->
                        val st = station.settings
                        // No beacon and no lasting position choice on the PC: the page asks for each frame (the fields stay for the phone's page).
                        fr.f4ioz.satcombo.demo.ApiRadio.kissEmission(o, fr.f4ioz.satcombo.aprs.EmissionKiss.source(st), k.chemin(""), k.envoi,
                            false, false, st.aprsSsid)
                            .put("tx", k.armement?.json() ?: JSONObject().put("armee", false).put("absent", true))
                    }
                }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            "/api/cw" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.cw(son)
                .put("posteCw", station.avisModeCwPage(son?.cw?.actif == true)?.let { (t, fait) -> JSONObject().put("texte", t).put("fait", fait) } ?: JSONObject.NULL).toString().toByteArray())
            // « Écho de soi » (read only): my own CW heard again on the downlink, and the count of the pass.
            // « Bilan CW du passage » (read only): messages, echoes, stations heard, contacts noted in CW, the likely cause.
            "/api/cw/bilan" -> {
                val ec = echoCw
                val o = if (ec == null) JSONObject().put("ok", false).put("erreur", "bilan CW absent") else runCatching {
                    ec.bilan(q["t"]?.toLongOrNull()) { de, a, cat ->
                        carnet?.contacts().orEmpty().filter { c -> c.timeMs in de..a && (cat == 0 || c.catnum == cat) &&
                            (c.mode.contains("CW", ignoreCase = true) || c.note.trimStart().startsWith("CW", ignoreCase = true)) }.map { it.callsign.uppercase() }
                    }
                }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            "/api/cw/echo" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (echoCw?.json() ?: JSONObject().put("ok", false).put("absent", true)).toString().toByteArray())
            // The CW skimmer (the TellusMe engine's shapes: /api/skimmer, /api/skimmer/cascade), read only.
            "/api/skimmer" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (son?.skimmer?.json(q["trace"]?.toIntOrNull()) ?: JSONObject().put("ok", false)).toString().toByteArray())
            // The statistics (24 h, 30 days, total) and the squares' map: counted on this computer, sent nowhere.
            "/api/skimmer/tours" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (son?.skimmer?.tours() ?: JSONObject().put("ok", false)).toString().toByteArray())
            "/api/skimmer/stats" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (son?.skimmer?.stats(q["periode"].orEmpty()) ?: JSONObject().put("ok", false)).toString().toByteArray())
            "/api/skimmer/cascade" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (son?.skimmer?.cascade(q["depuis"]?.toLongOrNull() ?: 0L, q["n"]?.toIntOrNull() ?: 1024) ?: JSONObject().put("ok", false)).toString().toByteArray())
            "/api/aprs/trophees" -> {
                val a = son?.aprs
                val o = if (a == null) JSONObject().put("present", false)
                    else fr.f4ioz.satcombo.demo.ApiRadio.trophees(a.trophees, a.paquets, station.settings.callsign, station.etat.value.observateur,
                        a.evenements, System.currentTimeMillis()).put("present", true)
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            // « Bilan du passage » FT4/FT8 (read only): the stretch of transmissions holding t (default: the latest), its echoes, the stations heard.
            "/api/ft8/bilan" -> {
                val jf = journalFt
                val o = if (jf == null) JSONObject().put("ok", false).put("erreur", "journal FT4/FT8 absent") else runCatching {
                    val e = station.etat.value
                    val cat = e.suivi?.catalogNumber ?: 0
                    val memoire = son?.ft8?.entendus.orEmpty().map { d -> fr.f4ioz.satcombo.domain.JournalFt.Decode(d.tranche, d.mode, d.rapportDb, d.decalageS, d.frequenceHz,
                        d.texte, d.appelant, d.appele, d.locator, d.ap, cat) }
                    jf.bilanPassage(e.indicatif, q["t"]?.toLongOrNull(), memoire) { s ->
                        e.satellites.firstOrNull { it.name == s.sat }?.let { sat -> station.passageEnCours(sat.catalogNumber, s.debutMs) }
                    }
                }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
            }
            "/api/ft8/cascade" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                fr.f4ioz.satcombo.demo.ApiRadio.ft8Cascade(son?.ft8?.cascade, q["depuis"]?.toLongOrNull() ?: 0L, son?.ft8?.derniereLigneMs ?: 0L).toString().toByteArray())
            "/api/aprs" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.aprs(son, station).toString().toByteArray())
            // « Pourquoi rien ? »: each receiver's one line, read only.
            "/api/pourquoi" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", pourquoi.json().toString().toByteArray())
            "/api/aprs/stations" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (son?.aprs?.let { a ->
                fr.f4ioz.satcombo.demo.ApiRadio.stationsAprs(a.fenetre, station.settings.callsign, station.etat.value.observateur,
                    System.currentTimeMillis(), q["heures"]?.toIntOrNull() ?: 48)
            } ?: JSONObject().put("present", false)).toString().toByteArray())
            "/api/son" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", etatSon().toString().toByteArray())
            // The audio waterfall's rows (read only): one FFT of the sound the decoders hear, shared by every page.
            "/api/son/chute" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", (chuteAudio?.let { c ->
                c.source(q["source"])?.let { src -> c.repond(src, q["depuis"]?.toLongOrNull() ?: 0L) } ?: JSONObject().put("ok", false).put("erreur", "source inconnue")
            } ?: JSONObject().put("ok", false).put("absent", true)).toString().toByteArray())
            // Each SSTV stream's waterfall at once (read only): the rows after the number given per stream (?p=N&q=N&1=N…).
            "/api/sstv/chutes" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                chutesSstv.repond(ChutesSstvPc.CLES.associateWith { k -> q[k]?.toLongOrNull() ?: 0L }).toString().toByteArray())
            // Sound lost: the capture's figures, and each recording's audio against the time it lasted (one by ?nom=). Read only.
            "/api/son/bilan" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.bilanSon(son, q["nom"]).toString().toByteArray())
            "/api/veille" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", JsonPc.veille(station, son).toString().toByteArray())
            "/api/mire" -> {
                val m = mire
                val e = m?.etat?.value
                envoie(sortie, "200 OK", "application/json; charset=utf-8", (if (m == null || e == null) JSONObject().put("present", false) else JSONObject().put("present", true)
                    .put("modes", JSONArray(fr.f4ioz.satcombo.sstv.SstvMode.ALL.map { JSONObject().put("nom", it.name).put("s", Math.round(fr.f4ioz.satcombo.sstv.SstvEncoder.seconds(it))).put("w", it.width).put("h", it.height) }))
                    .put("sorties", JSONArray(m.sorties().map { JSONObject().put("nom", it.first).put("desc", it.second) }))
                    .put("joue", e.joue).put("mode", e.mode).put("progres", e.progres).put("sortie", e.sortie).put("erreur", e.erreur)).toString().toByteArray())
            }
            "/api/mire/image.png" -> {
                val m = fr.f4ioz.satcombo.sstv.SstvMode.byName(q["mode"].orEmpty()) ?: fr.f4ioz.satcombo.sstv.SstvMode.ALL.first()
                val im = mire?.image(m, station.settings.callsign, station.settings.manualLocator)
                if (im == null) envoie(sortie, "404 Not Found", "text/plain", ByteArray(0))
                else envoie(sortie, "200 OK", "image/png", java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(im, "png", it) }.toByteArray())
            }
            "/api/sstv/zones" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (classement?.jsonZones() ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/sstv/lecture-ia" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (classement?.jsonIa() ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/sstv/classement" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (classement?.json() ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/sstv/correction" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (classement?.corrections?.api?.etat(q["nom"].orEmpty()) ?: JSONObject().put("absent", true)).toString().toByteArray())
            "/api/sstv/retouche" -> envoie(sortie, "200 OK", "application/json; charset=utf-8",
                (classement?.corrections?.api?.retouche(q["nom"].orEmpty(), q["version"].orEmpty()) { optionsSstv?.ia?.etat() ?: JSONObject() }
                    ?: JSONObject().put("ok", false).put("erreur", "absent")).toString().toByteArray())
            "/api/sstv/qo100" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", sstvQo100.json().toString().toByteArray(Charsets.UTF_8))
            "/api/sstv/qo100/encours.png" -> son?.sstvQo100?.imageEnCours()?.let { envoie(sortie, "200 OK", "image/png", it) }
                ?: envoie(sortie, "404 Not Found", "text/plain", ByteArray(0))
            // « Canaux SSTV simultanés »: a channel's picture arriving.
            "/api/sstv/canal/encours.png" -> son?.canauxSstv?.imageEnCours(q["id"]?.toIntOrNull() ?: 0)?.let { envoie(sortie, "200 OK", "image/png", it) }
                ?: envoie(sortie, "404 Not Found", "text/plain", ByteArray(0))
            "/api/sstv/prochaine" -> envoie(sortie, "200 OK", "application/json; charset=utf-8", prochaineSstv().toString().toByteArray(Charsets.UTF_8))
            "/api/sstv/encours.png" -> son?.imageEnCours()?.let { envoie(sortie, "200 OK", "image/png", it) }
                ?: envoie(sortie, "404 Not Found", "text/plain", ByteArray(0))
            "/api/sauvegarde" -> {
                val s = sauvegarde
                val (t, tm) = s?.taille() ?: (0L to 0L)
                val a = s?.enAttente()
                envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().put("present", s != null).put("taille", t).put("tailleMedias", tm)
                    .put("attente", a?.let { JSONObject().put("date", it.date).put("version", it.version) } ?: JSONObject.NULL).toString().toByteArray())
            }
            "/carnet.adi", "/api/carnet/adif" -> {
                // The contacts ticked (their times, ?t=…), else the whole log.
                val choisis = q["t"].orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
                val nom = (if (choisis.isEmpty()) "SatMe_carnet_" else "SatMe_selection_") +
                    java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(java.util.Date()) + ".adi"
                envoie(sortie, "200 OK", "text/plain; charset=utf-8", (carnet?.adif(choisis) ?: "").toByteArray(),
                    "Content-Disposition: attachment; filename=\"$nom\"\r\n")
            }
            // The contacts ticked (?t=…), else the whole log, as a Cabrillo file for a contest robot (?concours=).
            "/api/carnet/cabrillo" -> {
                val choisis = q["t"].orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
                val l = carnet?.contacts().orEmpty().filter { choisis.isEmpty() || it.timeMs in choisis }
                val entete = fr.f4ioz.satcombo.data.Cabrillo.Entete(station.settings.callsign, q["concours"].orEmpty().take(40),
                    creePar = "SatMe-PC")
                if (q["bilan"] == "1") envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject()
                    .put("contacts", l.count { fr.f4ioz.satcombo.data.Cabrillo.exportable(it) })
                    .put("sansEchange", fr.f4ioz.satcombo.data.Cabrillo.sansEchange(l)).toString().toByteArray())
                else envoie(sortie, "200 OK", "text/plain; charset=utf-8", fr.f4ioz.satcombo.data.Cabrillo.export(l, entete).toByteArray(),
                    "Content-Disposition: attachment; filename=\"SatMe_cabrillo_" +
                        java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(java.util.Date()) + ".log\"\r\n")
            }
            // The passes listed, as a calendar: the list's filters (?f=, fav=1, actifs=1) or one satellite (?catnum=).
            "/api/passages.ics" -> {
                val e = station.etat.value
                val maintenant = System.currentTimeMillis()
                val n = q["catnum"]?.toIntOrNull()
                val l = fr.f4ioz.satcombo.domain.CalendrierPassages.choisis(if (n != null) e.passagesSuivi + e.passages else e.passages,
                    maintenant, q["f"].orEmpty(), e.favoris.takeIf { q["fav"] == "1" }, n, q["heures"]?.toIntOrNull()?.takeIf { it in 1..48 }) {
                    q["actifs"] != "1" || station.statutAmsat(it.satName)?.recent?.name == "ACTIVE"
                }.distinctBy { fr.f4ioz.satcombo.domain.CalendrierPassages.uid(it) }
                envoie(sortie, "200 OK", fr.f4ioz.satcombo.domain.CalendrierPassages.TYPE,
                    fr.f4ioz.satcombo.domain.CalendrierPassages.ics(l, maintenant).toByteArray(),
                    "Content-Disposition: attachment; filename=\"" + fr.f4ioz.satcombo.domain.CalendrierPassages.nomFichier(maintenant) + "\"\r\n")
            }
            "/api/carnet/lot" -> {
                val choisis = q["t"].orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
                val nom = "satme-contacts-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date()) + ".json"
                envoie(sortie, "200 OK", "application/json; charset=utf-8", (carnet?.lot(choisis) ?: "").toByteArray(),
                    "Content-Disposition: attachment; filename=\"$nom\"\r\n")
            }
            else -> {
                // A recording (seekable, by parts) or an SSTV picture.
                val f = when {
                    chemin.startsWith("/enregistrements/") -> son?.fichierEnregistrement(java.net.URLDecoder.decode(chemin.removePrefix("/enregistrements/"), "UTF-8"))
                    // A corrected picture (kept apart from those received).
                    chemin.startsWith("/sstv/corrigees/") -> classement?.corrections?.api?.fichier(java.net.URLDecoder.decode(chemin.removePrefix("/sstv/corrigees/"), "UTF-8"))
                    chemin.startsWith("/sstv/") -> son?.fichierImage(java.net.URLDecoder.decode(chemin.removePrefix("/sstv/"), "UTF-8"))
                    // A sonde's log or track: only a plain name, inside its folder.
                    chemin.startsWith("/sked-video/") -> videoSked?.fichier(java.net.URLDecoder.decode(chemin.removePrefix("/sked-video/"), "UTF-8"))
                    chemin.startsWith("/meteor/") -> sdr?.meteor?.fichier(java.net.URLDecoder.decode(chemin.removePrefix("/meteor/"), "UTF-8"))
                    chemin.startsWith("/sdr-iq/") -> iqSdr?.fichier(java.net.URLDecoder.decode(chemin.removePrefix("/sdr-iq/"), "UTF-8"))
                    chemin.startsWith("/sondes/") -> java.net.URLDecoder.decode(chemin.removePrefix("/sondes/"), "UTF-8")
                        .takeIf { it.matches(Regex("[A-Za-z0-9._-]+")) }?.let { n -> sdr?.sondes?.journaux()?.firstOrNull { it.name == n } }
                    else -> null
                }
                if (f != null) envoieFichier(sortie, r, f, typeDonne = if (f.name.endsWith(".mp4")) "video/mp4" else null,
                    entetes = if (chemin.startsWith("/sondes/") || chemin.startsWith("/sked-video/") || chemin.startsWith("/sdr-iq/")) "Content-Disposition: attachment; filename=\"${f.name}\"\r\n" else "")
                else envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", "introuvable".toByteArray())
            }
        }
    }

    /**
     * The door for other machines: the application's files (no secret) and
     * the login page for anyone; everything else for this PC or a session
     * only. True when the request was answered here.
     */
    /**
     * « Lecture fluide »: the stream (`fluide.mp4`, held open while the page plays), its state, a page's sound on
     * or off (POST, from this page's own origin). Behind [garde] like every route.
     */
    private fun fluideDatv(c: Socket, r: RequeteHttp.Requete, chemin: String, q: Map<String, String>, sortie: OutputStream, local: Boolean, f: LecteurFluideDatvPc) {
        val json = "application/json; charset=utf-8"
        when {
            chemin == "/api/datv/fluide.mp4" && r.methode == "GET" -> { c.soTimeout = 0; f.sert(sortie, q["id"].orEmpty(), local, q["son"] == "1", NiveauDatvPc.de(q["q"])) }
            chemin == "/api/datv/fluide/son" && r.methode == "POST" -> {
                val o = if (!SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"])) JSONObject().put("ok", false).put("erreur", "origine refusée")
                    else JSONObject().put("ok", f.son(q["id"].orEmpty(), q["on"] == "1"))
                envoie(sortie, "200 OK", json, o.toString().toByteArray())
            }
            chemin == "/api/datv/fluide" -> envoie(sortie, "200 OK", json, f.json().toString().toByteArray())
            else -> envoie(sortie, "404 Not Found", json, JSONObject().put("ok", false).toString().toByteArray())
        }
    }

    private fun garde(c: Socket, r: RequeteHttp.Requete, chemin: String, q: Map<String, String>, sortie: OutputStream, local: Boolean): Boolean {
        when (chemin) {
            "/manifest.webmanifest" -> { envoie(sortie, "200 OK", "application/manifest+json; charset=utf-8", PagesAccesPc.MANIFESTE.toByteArray()); return true }
            "/sw.js" -> { envoie(sortie, "200 OK", "text/javascript; charset=utf-8", PagesAccesPc.SERVICE_WORKER.toByteArray()); return true }
            "/icone-192.png", "/icone-512.png" -> {
                val b = PagesAccesPc.icone(if (chemin == "/icone-192.png") 192 else 512)
                if (b == null) envoie(sortie, "404 Not Found", "text/plain", ByteArray(0)) else envoie(sortie, "200 OK", "image/png", b)
                return true
            }
        }
        val a = acces
        val jeton = r.cookie(AccesDistantPc.COOKIE)
        val ouverte = local || (a != null && a.session(jeton))
        val html = "text/html; charset=utf-8"
        if (chemin == "/connexion") {
            when {
                ouverte -> redirige(sortie, AccesDistantPc.suite(q["suite"]))
                a == null || !a.defini -> envoie(sortie, "403 Forbidden", html, PagesAccesPc.connexion("", "/", false).toByteArray())
                r.methode == "POST" -> {
                    val f = RequeteHttp.corps(c.getInputStream(), r, 4096)?.let { b -> runCatching { parametres(String(b, Charsets.UTF_8)) }.getOrNull() }.orEmpty()
                    val suite = AccesDistantPc.suite(f["suite"])
                    when (val res = a.connecte(c.inetAddress.hostAddress, f["mdp"].orEmpty())) {
                        is AccesDistantPc.Connexion.Ouverte -> redirige(sortie, suite, AccesDistantPc.cookie(res.jeton))
                        is AccesDistantPc.Connexion.Refusee -> envoie(sortie, "401 Unauthorized", html, PagesAccesPc.connexion(res.raison, suite, true).toByteArray())
                    }
                }
                else -> envoie(sortie, "200 OK", html, PagesAccesPc.connexion("", AccesDistantPc.suite(q["suite"]), true).toByteArray())
            }
            return true
        }
        if (chemin == "/deconnexion") {
            if (r.methode != "POST") { envoie(sortie, "405 Method Not Allowed", "text/plain", ByteArray(0)); return true }
            a?.sessions?.retire(jeton)
            envoie(sortie, "200 OK", "application/json; charset=utf-8", JSONObject().put("ok", true).toString().toByteArray(), AccesDistantPc.COOKIE_EFFACE)
            return true
        }
        if (ouverte) return false
        // A page asked by a browser: the login page, then back here; anything else: refused, said so.
        if (r.methode == "GET" && chemin in PAGES_NAVIGATEUR) {
            val ici = r.chemin.takeIf { it.length < 400 } ?: chemin
            redirige(sortie, "/connexion?suite=" + java.net.URLEncoder.encode(ici, "UTF-8"))
        } else envoie(sortie, "401 Unauthorized", "application/json; charset=utf-8",
            JSONObject().put("ok", false).put("erreur", "connexion requise").put("connexion", true).toString().toByteArray(), "X-SatMe-Connexion: 1\r\n")
        return true
    }

    /**
     * `/api/prise-en-main` ([PriseEnMainPc]): GET reads it (and who is connected from afar); POST `actif=1` switches it on — a click
     * of this PC's own page only ([estUnGesteLocal] with this PC itself), a password set first —, `actif=0` switches it off from
     * anywhere, and what a remote client holds then is released.
     */
    private fun priseEnMain(r: RequeteHttp.Requete, q: Map<String, String>, ici: Boolean, session: Boolean): JSONObject {
        val p = station.priseEnMain
        if (r.methode == "POST") {
            val err = when (q["actif"]) {
                "1" -> if (ici && !estUnGesteLocal(r, true)) "seulement par un clic sur la page du PC de la station" else p.regle(true, ici)
                "0" -> { p.regle(false, ici); coupeDistant("prise en main à distance coupée"); null }
                else -> "actif=1 ou actif=0"
            }
            if (err != null) return p.json(ici, p.autorise(ici, session) && !ici).put("ok", false).put("erreur", err)
        }
        return p.json(ici, p.autorise(ici, session) && !ici)
    }

    /** What a remote client holds, released (the full remote control switched off): its PTT, its contact, its keying. */
    private fun coupeDistant(raison: String) {
        runCatching { emissionBe?.let { b -> if (b.emet && b.poste.etat.distant) b.relache(raison) } }
        runCatching { emissionPoste?.let { p -> if (p.poste.etat.emet && p.poste.etat.distant) p.relache(raison) } }
        if (controle.tenue?.client?.distant == true) {
            runCatching { ft8Tx?.arrete(raison) }
            runCatching { cwTx?.stop() }
            runCatching { traficLeo?.arrete(raison) }
            controle.libere()
        }
    }

    /** Réglages › Accès à distance: the password (set from this PC or a session), the sessions. */
    private fun acces(c: Socket, r: RequeteHttp.Requete, chemin: String, sortie: OutputStream, local: Boolean) {
        val a = acces
        val jeton = r.cookie(AccesDistantPc.COOKIE)
        val o = when {
            a == null -> JSONObject().put("ok", false).put("present", false)
            r.methode != "POST" -> JSONObject().put("ok", true).put("present", true).put("reseau", reseau).put("local", local)
                .put("defini", a.defini).put("depuis", a.depuis).put("sessions", a.sessions.nombre)
                .put("connecte", !local && a.session(jeton)).put("initial", if (local) a.initial ?: "" else "")
            chemin == "/api/acces/mdp" -> {
                // In the body, not the address: a password never in a URL.
                val f = RequeteHttp.corps(c.getInputStream(), r, 4096)?.let { b -> runCatching { parametres(String(b, Charsets.UTF_8)) }.getOrNull() }.orEmpty()
                val err = a.regle(f["mdp"].orEmpty(), if (local) null else jeton)
                if (err == null) JSONObject().put("ok", true) else JSONObject().put("ok", false).put("erreur", err)
            }
            chemin == "/api/acces/retire" ->
                if (!local) JSONObject().put("ok", false).put("erreur", "seulement depuis le PC lui-même")
                else if (reseau && ModeDemo.actif) JSONObject().put("ok", false).put("erreur", ModeDemo.refus("le retrait du mot de passe (démonstration ouverte au réseau)"))
                else { a.retire(); JSONObject().put("ok", true) }
            chemin == "/api/acces/sessions" -> { a.sessions.retireTout(if (local) null else jeton); JSONObject().put("ok", true) }
            else -> JSONObject().put("ok", false).put("erreur", "inconnu")
        }
        envoie(sortie, "200 OK", "application/json; charset=utf-8", o.toString().toByteArray())
    }

    private fun redirige(s: OutputStream, ou: String, entetes: String = "") {
        s.write(("HTTP/1.1 303 See Other\r\nLocation: $ou\r\n" + entetes + "Content-Length: 0\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
        s.flush()
    }

    private fun origine(proposee: Boolean) =
        if (proposee) fr.f4ioz.satcombo.domain.GardeQo100.Origine.PROPOSEE else fr.f4ioz.satcombo.domain.GardeQo100.Origine.MAIN

    /**
     * The station's state (`GET /api/etat`), with what another program on
     * this PC needs to share the rig and the mast through SatMe-PC: the
     * pass window and what holds them now ([OccupationPc]), and the sound
     * card's stream (`/api/son/flux?source=carte`) running or not.
     */
    private fun etat(): JSONObject {
        val o = JsonPc.etat(station, carnet)
        val oc = occupation()
        o.put("passageEnCours", oc.passageEnCours).put("occupation", OccupationPc.json(oc))
        logme?.json()?.let { o.put("logme", it) }
        son?.let { s -> val c = s.son.etat.value
            o.put("sonCarte", JSONObject().put("actif", c.actif).put("rate", c.rate).put("carte", s.carte)
                .put("flux", if (diffusion != null) "/api/son/flux?source=carte" else "")) }
        return o
    }

    private fun dejaAuCarnet(indicatif: String, quandMs: Long): Boolean = carnet?.contacts().orEmpty().any {
        fr.f4ioz.satcombo.aprs.AprsJeu.base(it.callsign) == fr.f4ioz.satcombo.aprs.AprsJeu.base(indicatif) && kotlin.math.abs(it.timeMs - quandMs) < 30 * 60_000L }

    /** `GET /api/aprs/assistant`: the pass's stations and what to answer ([fr.f4ioz.satcombo.aprs.AssistantQso]); it sends nothing. */
    private fun aprsAssistant(): JSONObject {
        val a = son?.aprs ?: return JSONObject().put("present", false)
        val maintenant = System.currentTimeMillis()
        val moi = station.settings.callsign
        val paquets = a.fenetre
        val e = fr.f4ioz.satcombo.aprs.AssistantQso.monDernierEnvoi(paquets, moi, maintenant)
        // Who passed my last frame on to the Internet, when « preuve d'écoute » is on.
        val pr = preuveAprs
        val igates = if (pr != null && e != null) paquets.firstOrNull { it.emis && it.quand == e.quandMs }?.let { pr.pour(it) }.orEmpty() else emptyList()
        return JSONObject().put("present", true).put("maintenant", maintenant)
            .put("preuve", pr?.let { JSONObject().put("actif", it.actif).put("connecte", it.connecte).put("etat", it.etat) } ?: JSONObject.NULL)
            .put("igates", JSONArray(igates.map { JSONObject().put("igate", it.igate).put("sat", it.satellite ?: "").put("t", it.quandMs) }))
            .put("canal", JSONObject().put("ecoute", son.aprsActif && son.son.etat.value.actif).put("occupe", a.canalOccupe(2_500L)))
            .put("envoi", e?.let { JSONObject().put("texte", it.texte).put("t", it.quandMs).put("repete", it.repete).put("repeteT", it.repeteMs) } ?: JSONObject.NULL)
            .put("lignes", JSONArray(fr.f4ioz.satcombo.aprs.AssistantQso.lignes(paquets, moi, station.etat.value.locator, maintenant).map { x ->
                JSONObject().put("call", x.indicatif).put("etape", x.etape.name).put("t", x.quandMs).put("carre", x.carre ?: "").put("dernier", x.dernier)
                    .put("monDernier", x.monDernier ?: "").put("repete", x.monDernierRepete).put("aAccuser", x.aAccuser ?: "").put("reponse", x.reponse)
                    .put("note", dejaAuCarnet(x.indicatif, x.quandMs)) }))
    }

    /** The exchange with [indicatif] to the log, at the time of its last frame, on the satellite followed (the ISS when none is). */
    private fun aprsAssistantNote(indicatif: String, force: Boolean): JSONObject {
        fun refus(t: String) = JSONObject().put("ok", false).put("erreur", t)
        val a = son?.aprs ?: return refus("APRS absent")
        val c = carnet ?: return refus("carnet absent")
        val maintenant = System.currentTimeMillis()
        val l = fr.f4ioz.satcombo.aprs.AssistantQso.lignes(a.fenetre, station.settings.callsign, station.etat.value.locator, maintenant)
            .firstOrNull { it.indicatif.equals(indicatif.trim(), true) } ?: return refus("station absente du passage")
        if (l.etape != fr.f4ioz.satcombo.aprs.AssistantQso.Etape.ECHANGE && !force) return refus("l'échange avec ${l.indicatif} n'est pas confirmé dans les deux sens")
        if (dejaAuCarnet(l.indicatif, l.quandMs)) return refus("${l.indicatif} est déjà au carnet pour ce passage")
        val suivi = station.etat.value.suivi
        val catnum = suivi?.catalogNumber ?: 25544
        val e = c.ajouteApres(catnum, l.quandMs, l.indicatif, l.carre ?: "", "", "", "APRS par " + (suivi?.name ?: "l'ISS"), "APRS",
            dlHz = 145_825_000L, ulHz = 145_825_000L) ?: return refus("contact impossible à noter (satellite inconnu)")
        return JSONObject().put("ok", true).put("t", e.timeMs)
    }

    /** What holds the rig and the mast now (see [OccupationPc]). */
    fun occupation(): OccupationPc.Resultat {
        val e = station.etat.value
        val r = station.stationRotor.etat.value
        val t = e.maintenant.takeIf { it > 0L } ?: System.currentTimeMillis()
        fun pass(p: fr.f4ioz.satcombo.data.SatPass) = OccupationPc.Passage(p.satName, p.catalogNumber, p.aosEpochMs, p.losEpochMs)
        val veille = if (station.veille) runCatching { station.planVeille(t).firstOrNull { it.garde }?.passage }.getOrNull() else null
        val ap = autopilote?.pilote?.enCours
        return OccupationPc.calcule(OccupationPc.Entree(t, e.passage?.let(::pass), r.rotorPreAos, veille?.let(::pass),
            elevation = e.position?.elevationDeg, nomSuivi = e.suivi?.name.orEmpty(),
            rotorSuit = r.rotorEnabled, rotorAttente = r.rotorPrePositioning,
            pilotageDoppler = runCatching { station.pilotageDoppler() }.getOrDefault(false),
            qo100AuPoste = station.qo100.etat.value.auPoste, emet = emetQuelqueChose(),
            agenda = e.agenda.firstOrNull { it.enabled && it.activeAt(t, 0L) }?.title,
            autopilote = ap?.let { it.campagne.satNom.ifBlank { it.passage.satName } }))
    }

    /**
     * Another program on this PC (or a session) sharing SatMe-PC's rig and
     * mast: a receive tuning of the IC-9700 (`/api/cat/accord`), a direction
     * for the mast that leaves « Suivre » as it was (`/api/rotor/pointer`),
     * and its STOP (`/api/rotor/pointer/stop`). Behind the same guard as
     * every route (this PC, or a session), and from this page's own origin
     * only; the mast moves only on an explicit gesture (`X-SatMe-Geste: clic`,
     * a header a page of another site cannot send without asking first),
     * STOP always. Refused while SatMe-PC needs the part touched (a pass
     * near or under way, the autopilot, an agenda entry…); STOP never is.
     * Nothing here transmits.
     */
    private fun partage(chemin: String, q: Map<String, String>, r: RequeteHttp.Requete): Pair<String, JSONObject> {
        fun refus(raison: String, quoi: String, statut: String = "200 OK") =
            statut to JSONObject().put("ok", false).put("erreur", raison).put("refus", quoi)
        if (!SonDistantPc.origineAdmise(r.entetes["origin"], r.entetes["host"])) return refus("origine refusée", "origine", "403 Forbidden")
        val rotor = station.stationRotor
        val oc = occupation()
        val etatOccupation = OccupationPc.json(oc)
        return when (chemin) {
            "/api/rotor/pointer/stop" -> {
                // STOP: always. Outside a pass « Suivre » stays as it was; near or during one, a stop is a stop (« Suivre » off).
                astre.arrete()
                val coupe = oc.rotor != null && rotor.etat.value.rotorEnabled
                if (oc.rotor != null) rotor.rotorStopNow() else rotor.rotorStopGardantSuivi()
                "200 OK" to JSONObject().put("ok", true).put("suiviCoupe", coupe).put("occupation", etatOccupation)
            }
            "/api/rotor/pointer" -> {
                if (r.entetes["x-satme-geste"]?.trim()?.lowercase() != "clic")
                    return refus("geste requis : en-tête X-SatMe-Geste: clic (le rotor ne bouge que sur un geste)", "geste", "403 Forbidden")
                val u = rotor.etat.value
                val az = q["az"]?.trim()?.toIntOrNull() ?: return refus("azimut (az) manquant ou illisible", "parametre")
                val el = q["el"]?.trim()?.let { it.toIntOrNull() ?: return refus("élévation (el) illisible", "parametre") } ?: 0
                when {
                    !u.rotorConnected -> refus("le rotor n'est pas connecté dans SatMe-PC", "rotor")
                    u.rotorEtalonnage -> refus("étalonnage du rotor en cours dans SatMe-PC", "rotor")
                    oc.rotor != null -> refus(oc.rotor, "occupe").also { it.second.put("occupation", etatOccupation) }
                    az !in 0..u.rotorMaxAz -> refus("azimut hors de la course du rotor (0 à ${u.rotorMaxAz}°)", "parametre")
                    el !in 0..(if (u.rotorFlip) 180 else u.rotorMaxEl) -> refus("élévation hors de la course du rotor", "parametre")
                    else -> {
                        astre.arrete()
                        rotor.setRotorManualAz(az); rotor.setRotorManualEl(el)
                        rotor.rotorGotoGardantSuivi()
                        "200 OK" to JSONObject().put("ok", true).put("az", az).put("el", el)
                            .put("suit", u.rotorEnabled).put("pauseManuelle", u.rotorEnabled)
                    }
                }
            }
            "/api/cat/accord" -> {
                val d = AccordPostePc.lit(q).getOrElse { return refus(it.message ?: "demande illisible", "parametre") }
                if (oc.poste != null) return refus(oc.poste, "occupe").also { it.second.put("occupation", etatOccupation) }
                kotlinx.coroutines.runBlocking { station.accordePoste(d) }.fold(
                    { "200 OK" to it },
                    { refus(it.message ?: "erreur", "poste") })
            }
            else -> refus("inconnu : $chemin", "parametre", "404 Not Found")
        }
    }

    /** What a POST asks; the answer says whether it was done. */
    /**
     * The tabs offered (those of the modules switched off left out), the
     * modules and the profiles, what the page hides; [FonctionsNonSat]'s
     * choice as before (the phone's page and the montage read it).
     */
    private fun capacites(): JSONObject {
        val c = ModulesStation.coupes(station.stockage)
        val modules = JSONArray()
        ModulesStation.MODULES.forEach { m ->
            modules.put(JSONObject().put("id", m.id).put("nom", m.nom).put("quoi", m.quoi).put("avis", m.avis)
                .put("onglets", JSONArray(m.onglets)).put("utilise", JSONArray(m.utilise)).put("on", m.id !in c))
        }
        val profils = JSONArray()
        ModulesStation.PROFILS.forEach { p -> profils.put(JSONObject().put("id", p.id).put("nom", p.nom).put("quoi", p.quoi).put("modules", JSONArray(p.modules.toList()))) }
        val eteints = JSONObject()
        ModulesStation.MODULES.filter { it.id in c }.forEach { m -> m.onglets.forEach { eteints.put(it, m.nom) } }
        return JSONObject().put("onglets", JSONArray(ModulesStation.onglets(PagePc.TOUS, c))).put("serveur", "pc")
            .put("nonSat", JSONObject(FonctionsNonSat.ONGLETS.keys.associateWith { it !in c }))
            .put("modules", modules).put("profils", profils).put("profil", ModulesStation.profilDe(c) ?: JSONObject.NULL)
            .put("coeur", ModulesStation.COEUR).put("eteints", eteints).put("masques", JSONArray(ModulesStation.masques(c)))
    }

    /** Whether the module [id] holds a receiver or a transmitter now (what switching it off would stop). */
    private fun moduleTourne(id: String): Boolean = when (id) {
        "avions" -> adsb?.actif == true
        "ais" -> ais?.actif == true
        "sondes" -> sdr?.let { it.pourSonde && it.etat.value.actif } == true
        "meteor" -> sdr?.let { it.pourMeteor && it.etat.value.actif } == true
        "datv" -> datv?.etat?.actif == true || emission?.etat?.emet == true
        "vara" -> varaSat?.enMarche == true
        else -> false
    }

    private fun moduleArrete(id: String) {
        when (id) {
            "avions" -> adsb?.arrete()
            "ais" -> ais?.arrete()
            "sondes", "meteor" -> sdr?.arrete()
            "datv" -> { emission?.arrete(); datv?.arrete() }
            "vara" -> varaSat?.arrete()
        }
    }

    /** The module switched off that a POST to [chemin] would start, else null. */
    private fun moduleRefuse(chemin: String): String? = when (chemin) {
        "/api/adsb/demarre", "/api/adsb/essai" -> "avions"
        "/api/ais/demarre", "/api/ais/essai" -> "ais"
        "/api/sondes/demarrer" -> "sondes"
        "/api/meteor/demarrer" -> "meteor"
        "/api/datv/demarre", "/api/datv/emission/demarre" -> "datv"
        // Its settings stay open (to tick it again is elsewhere); every gesture on the box is refused.
        "/api/polar/pol", "/api/polar/test", "/api/polar/sim", "/api/polar/sonde" -> "polar"
        // « Publication web »: nothing set, tested, published or sent while it is off.
        else -> if (chemin.startsWith("/api/site/")) ModulesStation.SITE else if (chemin.startsWith("/api/vara/")) ModulesStation.VARA else null
    }?.takeIf { !ModulesStation.actif(station.stockage, it) }

    /**
     * [coupes] stored. Modules being switched off that receive or transmit
     * now: nothing changed, their names answered (enMarche), unless [force]
     * — then they are stopped first (the receiver given back).
     */
    private fun posModules(coupes: Set<String>, force: Boolean): JSONObject {
        val avant = ModulesStation.coupes(station.stockage)
        val tournent = (coupes - avant).filter { moduleTourne(it) }
        if (tournent.isNotEmpty() && !force) return JSONObject().put("ok", false).put("enMarche", true)
            .put("nom", tournent.joinToString(", ") { ModulesStation.module(it)?.nom ?: it })
        tournent.forEach { moduleArrete(it) }
        ModulesStation.pose(station.stockage, coupes)
        return capacites().put("ok", true)
    }

    /**
     * The decoders' source in one gesture: a card (started, receive only), the
     * receiver ([fr.f4ioz.satcombo.domain.SourceAudio.SDR]: given the input back
     * if it runs, else started), or none (blank: stopped, the recording closed).
     * Remembered for the satellite followed. Null when done, else why not.
     */
    internal fun prendSource(s: SonStation, nom: String): String? {
        if (nom.isBlank()) { s.arreteEnregistrement(); s.son.arrete(); return null }
        if (nom == fr.f4ioz.satcombo.domain.SourceAudio.SDR) {
            val d = sdr ?: return "pas de récepteur SDR ici"
            if (d.pourSonde || d.pourMeteor) return "le récepteur sert aux radiosondes ou à METEOR"
            if (d.etat.value.actif) s.son.prendPour(SdrPc.NOM_SOURCE, fr.f4ioz.satcombo.sdr.Dsp.AUDIO_RATE)
            else if (!d.demarre()) return d.etat.value.erreur.ifBlank { "le récepteur n'a pas démarré" }
            s.memoriseSourceSatellite(nom)
            return null
        }
        if (s.son.appareils().none { it.nom == nom }) return "carte son introuvable : $nom"
        s.prendCarte(nom)?.let { return it }
        s.memoriseSourceSatellite(nom)
        return null
    }

    /**
     * The followed satellite's pass made ready, receive side only: the source
     * that hears it, the decoders its transmitter calls for, the recording
     * (now if it is up, else at AOS, stopped 30 s after LOS). Never transmits.
     */
    /**
     * What « Préparer le passage » would find for the satellite followed: the rig, the mast, the source,
     * the decoders of its transmitter, the recording. Reads the state, changes nothing.
     */
    private fun pretPassage(): JSONObject {
        val e = station.etat.value
        val sat = e.suivi ?: return fr.f4ioz.satcombo.demo.ApiStation.pret("", emptyList())
        val s = son
        val r = station.stationRotor.etat.value
        val tx = station.emetteurChoisi()
        val l = s?.son?.appareils().orEmpty()
        val p = fr.f4ioz.satcombo.domain.SourceAudio.plan(tx?.mode.orEmpty(), tx?.description.orEmpty(), l.map { it.nom },
            s?.sourcePourSatellite(sat.catalogNumber), s?.derniereCarte, s?.sourceDuPoste(l), e.catConnecte && !e.catSimule,
            sdr?.etat?.value?.actif == true)
        val noms = s?.nomsCartes(l).orEmpty()
        fun nom(a: String?): String = when {
            a.isNullOrBlank() -> ""
            a == SdrPc.NOM_SOURCE || a == fr.f4ioz.satcombo.domain.SourceAudio.SDR -> "récepteur SDR"
            else -> noms[a]?.libelle ?: a
        }
        val actifs = buildSet {
            if (s?.sstvActif == true) add("SSTV")
            if (s?.aprsActif == true) add("APRS")
            if (s?.cw?.actif == true) add("CW")
            if (s?.ft8?.enMarche == true) add("FT8")
        }
        val sonActif = s?.son?.etat?.value?.actif == true
        return fr.f4ioz.satcombo.demo.ApiStation.pret(sat.name, fr.f4ioz.satcombo.domain.FichePret.lignes(fr.f4ioz.satcombo.domain.FichePret.Station(
            posteConnecte = e.catConnecte, posteSimule = e.catSimule, posteNom = e.catModele.replace(Regex("^([A-Z]+)(\\d)"), "\$1-\$2"),
            rotorConnecte = r.rotorConnected, rotorSuit = r.rotorEnabled,
            sonActif = sonActif, source = if (sonActif) nom(s?.son?.etat?.value?.appareil) else "", sourceVoulue = p.source?.let { nom(it) },
            decodeursVoulus = p.decodeurs, decodeursActifs = actifs,
            enregistre = s?.etat?.value?.enregistrement?.isNotBlank() == true,
            enregistrementArme = s != null && s.enregistrePassage == sat.catalogNumber, enregistrementAuto = s?.enregAuto == true)))
    }

    private fun preparePassage(s: SonStation, enregistrer: Boolean): JSONObject {
        val e = station.etat.value
        val sat = e.suivi ?: return JSONObject().put("ok", false).put("erreur", "aucun satellite suivi : en choisir un (Suivi)")
        val tx = station.emetteurChoisi()
        val l = s.son.appareils()
        val p = fr.f4ioz.satcombo.domain.SourceAudio.plan(tx?.mode.orEmpty(), tx?.description.orEmpty(), l.map { it.nom },
            s.sourcePourSatellite(sat.catalogNumber), s.derniereCarte, s.sourceDuPoste(l), e.catConnecte && !e.catSimule,
            sdr?.etat?.value?.actif == true, enregistrer)
        val fait = mutableListOf<String>()
        val noms = s.nomsCartes(l)
        val src = p.source
        val sdrNom = fr.f4ioz.satcombo.domain.SourceAudio.SDR
        if (src != null && !(s.son.etat.value.actif && s.son.etat.value.appareil == (if (src == sdrNom) SdrPc.NOM_SOURCE else src)))
            prendSource(s, src)?.let { return JSONObject().put("ok", false).put("erreur", it) }
        else if (!s.son.etat.value.actif) s.assureSource()?.let { return JSONObject().put("ok", false).put("erreur", it) }
        // Said as it stands now: the source, the decoders on, the recording.
        val a = s.son.etat.value.appareil
        fait += "son : " + if (a == SdrPc.NOM_SOURCE) "récepteur SDR" else (noms[a]?.libelle ?: a)
        for (d in p.decodeurs) when (d) {
            "SSTV" -> s.sstvActif = true
            "APRS" -> s.aprsActif = true
            "CW" -> s.cw.actif = true
            "FT8" -> if (!s.ft8.enMarche) s.ft8.demarre(s.ft8.mode)
        }
        if (p.decodeurs.isNotEmpty()) fait += fr.f4ioz.satcombo.domain.SourceAudio.liste(p.decodeurs)
        if (p.enregistrer && s.etat.value.enregistrement.isBlank()) {
            val leve = (e.position?.elevationDeg ?: -1.0) >= 0
            if (leve) fait += s.demarreEnregistrement(auto = true)?.let { "pas d'enregistrement : $it" } ?: "enregistré jusqu'à la fin du passage"
            else { s.enregistrePassage = sat.catalogNumber; fait += "enregistrement armé pour l'AOS" }
        } else if (s.etat.value.enregistrement.isNotBlank()) fait += "enregistrement en cours"
        return JSONObject().put("ok", true).put("satellite", sat.name).put("fait", JSONArray(fait))
            .put("decodeurs", JSONArray(p.decodeurs))
    }

    /** SSTV off QO-100: the gesture and the receiving chain in words ([SstvQo100Pc]). */
    private val sstvQo100 by lazy { SstvQo100Pc(station, sdr, son, trafic, qo100) }
    private val zonesQo100 by lazy { ZonesQo100Pc(station, sdr, son, { canaux }, qo100) }

    /** The SDR calibration assistant (receive only). */
    private val calibration by lazy { CalibrationSdrPc(station) { sdr } }

    /**
     * The DATV presets: one applied (its parameters through the settings
     * route, never a gain, never while transmitting), the form kept as one,
     * one removed. Nothing here starts a transmission.
     */
    private fun prereglageDatv(chemin: String, q: Map<String, String>): JSONObject {
        val e = emission ?: return JSONObject().put("ok", false)
        val P = fr.f4ioz.satcombo.datv.PrereglagesDatv
        q["prereglage"]?.let { nom ->
            if (e.etat.emet) return JSONObject().put("ok", false).put("erreur", "préréglage : arrêter l'émission d'abord")
            val p = P.de(e.prereglagesPerso, nom) ?: return JSONObject().put("ok", false).put("erreur", "préréglage inconnu : $nom")
            P.refus(p)?.let { return JSONObject().put("ok", false).put("erreur", it) }
            return action(chemin, p.parametres()).put("prereglage", p.nom)
        }
        q["prereglageGarde"]?.let { nom ->
            if (nom.isBlank()) return JSONObject().put("ok", false).put("erreur", "un nom pour le préréglage")
            if (P.INTEGRES.any { it.nom.equals(nom.trim(), true) }) return JSONObject().put("ok", false).put("erreur", "nom d'un préréglage d'origine : en choisir un autre")
            val p = e.prereglageActuel(nom, q["avecFreq"] == "1")
            P.refus(p)?.let { return JSONObject().put("ok", false).put("erreur", it) }
            e.prereglagesPerso = P.range(e.prereglagesPerso, p)
            return JSONObject().put("ok", true).put("prereglage", p.nom)
        }
        q["prereglageRetire"]?.let { nom -> e.prereglagesPerso = e.prereglagesPerso.filter { !it.nom.equals(nom.trim(), true) } }
        return JSONObject().put("ok", true)
    }

    /** The two display options of Réglages › Aide et affichage, kept by SatMe-PC. */
    private fun interfaceJson(): JSONObject = JSONObject().put("ok", true)
        .put("assistant", station.assistant).put("allegee", station.interfaceAllegee)

    /** `api/apparence`: the theme, the corners, the density, the interface, the tabs' layouts; [textes]: the page's texts in the station's language. */
    private fun apparenceJson(textes: Boolean): JSONObject {
        val o = JSONObject().put("ok", true)
        fr.f4ioz.satcombo.demo.ApparencePagePc.CHOIX.keys.forEach { o.put(it, station.apparence(it)) }
        o.put("dispositions", station.dispositions)
        if (textes) o.put("textes", fr.f4ioz.satcombo.demo.ApparencePagePc.textes(fr.f4ioz.satcombo.i18n.I18n.current() == fr.f4ioz.satcombo.i18n.Lang.EN))
        return o
    }

    /** `api/guide`: the tours, the help texts (pcg_… of Strings.kt) in the station's language, the options. */
    private fun guide(): JSONObject {
        val anglais = fr.f4ioz.satcombo.i18n.I18n.current() == fr.f4ioz.satcombo.i18n.Lang.EN
        val textes = JSONObject()
        fr.f4ioz.satcombo.i18n.FR.keys.filter { it.startsWith("pcg_") }.forEach { textes.put(it, fr.f4ioz.satcombo.i18n.I18n.t(it)) }
        val v = fr.f4ioz.satcombo.demo.GuidePagePc.visites(anglais)
        return interfaceJson().put("langue", if (anglais) "en" else "fr").put("textes", textes)
            .put("groupes", v.getJSONArray("groupes")).put("visites", v.getJSONArray("visites"))
    }

    /** The places saved for the planning, and the usual station's (read only). */
    private fun lieuxPlanningJson(): JSONObject {
        val h = station.lieuHabituel()
        return JSONObject().put("lieux", JSONArray(station.lieuxPlanning().lieux.map {
            JSONObject().put("nom", it.nom).put("loc", it.locator).put("lat", it.latDeg).put("lon", it.lonDeg).put("alt", it.altM) }))
            .put("habituel", if (h == null) JSONObject.NULL else JSONObject().put("loc", h.locator).put("lat", h.latDeg).put("lon", h.lonDeg).put("alt", h.altM))
    }

    /**
     * The SSTV cockpit's start and stop, through the controller like every transmission: a picture of its queue sent by
     * the Pluto or the rig on a confirmed click of this PC's page ([estUnGesteLocal]); ARRÊT from anyone, any time.
     */
    private fun actionCockpit(chemin: String, q: Map<String, String>, geste: Boolean, cl: fr.f4ioz.satcombo.datv.ControleEmission.Client): JSONObject {
        val k = cockpitSstv ?: return JSONObject().put("ok", false).put("erreur", "pas de poste SSTV")
        return when (chemin) {
            "/api/sstv/cockpit/demarre" -> {
                if (!geste) return JSONObject().put("ok", false).put("erreur", "seulement par un clic sur la page de ce PC (pas depuis un autre appareil, ni un programme)")
                k.emet(q["id"].orEmpty(), q["voie"] ?: k.voie, q["confirme"] == "1", q["ctx"] ?: "air")
                    ?.let { JSONObject().put("ok", false).put("erreur", it) } ?: JSONObject().put("ok", true)
            }
            "/api/sstv/cockpit/arrete" -> { k.arrete(if (cl.distant) "arrêt demandé depuis un autre appareil" else "arrêt demandé"); JSONObject().put("ok", true) }
            else -> JSONObject().put("ok", false).put("erreur", "route inconnue")
        }
    }

    private fun action(chemin: String, q: Map<String, String>): JSONObject {
        if (chemin == "/api/datv/emission/reglage" && listOf("prereglage", "prereglageGarde", "prereglageRetire").any { it in q }) return prereglageDatv(chemin, q)
        val ok = JSONObject().put("ok", true)
        val rotor = station.stationRotor
        fun entier(k: String) = q[k]?.trim()?.toIntOrNull()
        when (chemin) {
            "/api/suivre" -> return ok.put("ok", entier("catnum")?.let { station.suis(it) } == true)
            // « Ne rien suivre »: no satellite followed (no Doppler, no tuning, no mast command for one).
            "/api/suivre/rien" -> station.neSuisRien()
            // The appearance: a setting, a tab's layout (json blank: its default), or every layout back to its default.
            "/api/apparence" -> {
                for (k in fr.f4ioz.satcombo.demo.ApparencePagePc.CHOIX.keys) q[k]?.let { if (!station.regleApparence(k, it)) return JSONObject().put("ok", false).put("erreur", "$k inconnu") }
                q["dispo"]?.let { if (!station.regleDisposition(it, q["json"])) return JSONObject().put("ok", false).put("erreur", "disposition refusée") }
                if (q["defaut"] == "1") station.oublieDispositions()
                return apparenceJson(false)
            }
            "/api/interface" -> {
                q["assistant"]?.let { station.assistant = it == "1" }
                q["allegee"]?.let { station.interfaceAllegee = it == "1" }
                return interfaceJson()
            }
            "/api/emetteur" -> station.choisitEmetteur(entier("i") ?: 0)
            // « Autre fréquence… » for the satellite followed: downlink MHz, optional uplink, the rig's mode; efface=1 forgets it.
            "/api/emetteur/perso" -> {
                val r = if (q["efface"] == "1") null else {
                    val (r, err) = fr.f4ioz.satcombo.data.EmetteurPerso.lis(q["dl"], q["ul"], q["mode"])
                    r ?: return JSONObject().put("ok", false).put("erreur", err)
                }
                if (!station.emetteurPerso(r)) return JSONObject().put("ok", false).put("erreur", "aucun satellite suivi")
            }
            "/api/favori" -> entier("catnum")?.let { station.favori(it, q["on"] == "1") }
            "/api/sat/reglage" -> {
                val e = station.etat.value
                station.reglageSat(calibHz = q["calib"]?.toLongOrNull()?.let { e.calibHz + it },
                    txHz = q["tx"]?.toLongOrNull()?.let { e.txShiftHz + it },
                    memorise = q["memorise"] == "1", retour = q["retour"] == "1")
            }
            "/api/agenda/passage" -> {
                val n = entier("catnum"); val aos = q["aos"]?.toLongOrNull()
                val p = station.etat.value.let { e -> (e.passages + e.passagesSuivi).firstOrNull { it.catalogNumber == n && it.aosEpochMs == aos } }
                    ?: return JSONObject().put("ok", false).put("erreur", "passage inconnu")
                return ok.put("ajoute", station.basculeAgenda(p))
            }
            "/api/agenda/sked" -> {
                station.skedAgenda(entier("catnum") ?: 0, q["loc"].orEmpty(), q["de"]?.toLongOrNull() ?: 0L, q["a"]?.toLongOrNull() ?: 0L, q["ind"].orEmpty(), q["note"].orEmpty())
            }
            // Several skeds planned at once (?sel=catnum:de:a,…): appointments of kind SKED with their reminder, those already there left.
            "/api/agenda/skeds" -> {
                val choix = fr.f4ioz.satcombo.domain.PlanningSked.lisChoix(q["sel"].orEmpty())
                if (choix.isEmpty()) return JSONObject().put("ok", false).put("erreur", "coche au moins un sked")
                val x = kotlinx.coroutines.runBlocking { station.exportSked(choix, q["loc"].orEmpty(), q["ind"].orEmpty()) }
                    ?: return JSONObject().put("ok", false).put("erreur", "locator non reconnu (ou le mien inconnu)")
                val n = station.skedsAgenda(x, q["note"].orEmpty(), q["avance"]?.toIntOrNull() ?: 10)
                return ok.put("ajoutes", n).put("deja", x.fenetres.size - n).put("perdus", choix.size - x.fenetres.size)
            }
            "/api/wavelog/importe" -> {
                val i = importPc ?: return JSONObject().put("ok", false)
                val ids = q["profils"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                return JsonPc.bilan(kotlinx.coroutines.runBlocking { i.depuisEnLigne(ids) })
            }
            // An appointment typed or changed in the page (its times as instants: the browser said them in its own clock).
            "/api/agenda/garde" -> return station.gardeAgenda(q["id"]?.toLongOrNull() ?: 0L, q["titre"].orEmpty(), q["de"]?.toLongOrNull() ?: 0L,
                q["a"]?.toLongOrNull() ?: 0L, q["sat"].orEmpty(), q["type"].orEmpty(), q["note"].orEmpty(), q["avance"]?.toIntOrNull() ?: 60,
                ((q["freq"]?.replace(',', '.')?.trim()?.toDoubleOrNull() ?: 0.0) * 1e6).toLong()).fold(
                { ok.put("id", it.id) }, { JSONObject().put("ok", false).put("erreur", it.message ?: "refusé") })
            "/api/planning/fuseau" -> {
                val id = q["id"].orEmpty().trim()
                if (id.isNotEmpty() && !fr.f4ioz.satcombo.domain.FuseauPlanning.valide(id)) return JSONObject().put("ok", false).put("erreur", "fuseau inconnu")
                station.enregistreFuseauPlanning(id)
                return ok.put("choix", id)
            }
            "/api/planning/lieu/ajoute" -> {
                val l = fr.f4ioz.satcombo.domain.LieuxPlanning.depuisChamps(q["loc"], q["lat"], q["lon"], q["alt"], q["nom"], station.etat.value.observateur?.altMeters ?: 0.0)
                    ?: return JSONObject().put("ok", false).put("erreur", "lieu invalide : locator de 4 ou 6 caractères, ou latitude et longitude en degrés")
                val c = station.lieuxPlanning().ajoute(l) ?: return JSONObject().put("ok", false).put("erreur", "donne un nom au lieu (50 lieux au plus)")
                station.enregistreLieuxPlanning(c)
                return lieuxPlanningJson().put("ok", true)
            }
            "/api/planning/lieu/renomme" -> {
                val c = station.lieuxPlanning().renomme(q["ancien"].orEmpty(), q["nouveau"].orEmpty())
                    ?: return JSONObject().put("ok", false).put("erreur", "renommage impossible (nom vide ou déjà pris)")
                station.enregistreLieuxPlanning(c)
                return lieuxPlanningJson().put("ok", true)
            }
            "/api/planning/lieu/supprime" -> {
                station.enregistreLieuxPlanning(station.lieuxPlanning().supprime(q["nom"].orEmpty()))
                return lieuxPlanningJson().put("ok", true)
            }
            "/api/agenda/retire" -> q["id"]?.toLongOrNull()?.let { station.retireAgenda(it) }
            "/api/agenda/active" -> q["id"]?.toLongOrNull()?.let { station.activeAgenda(it) }
            "/api/agenda/suivi" -> station.agendaSuivi(q["on"] == "1")
            "/api/agenda/entre-rien" -> station.entreRien(q["on"] == "1")
            "/api/skeds/reglages" -> station.regleSkeds(q["on"]?.let { it == "1" }, q["cle"])
            "/api/sauvegarde/annule" -> sauvegarde?.annule()
            "/api/mire/joue" -> {
                val m = fr.f4ioz.satcombo.sstv.SstvMode.byName(q["mode"].orEmpty()) ?: return JSONObject().put("ok", false).put("erreur", "mode inconnu")
                mire?.joue(m, MirePc.conditions(q["bruit"]?.toIntOrNull() ?: 0, q["fading"].orEmpty(), q["coupures"] == "1", q["profil"] == "1"),
                    q["sortie"].orEmpty(), station.settings.callsign, station.settings.manualLocator)
            }
            "/api/mire/stop" -> mire?.arrete()
            "/api/skimmer/on", "/api/skimmer/reglages", "/api/skimmer/choisis", "/api/skimmer/corrige" -> return son?.skimmer?.action(chemin, q) ?: JSONObject().put("ok", false)
            "/api/skimmer/stats/vide" -> { son?.skimmer?.videStats(); return JSONObject().put("ok", true) }
            // The notice's duration when SatMe-PC changes the rig's frequency or mode (Réglages › Apparence; 0: never shown).
            "/api/avis-poste" -> {
                q["duree"]?.toIntOrNull()?.let { station.dureeAvisPosteS = it }
                return JSONObject().put("ok", true).put("duree", station.dureeAvisPosteS)
            }
            "/api/cw" -> {
                val w = son?.cw ?: return JSONObject().put("ok", false)
                // CW activated: one module at a time on the rig (FT4/FT8 stopped), the rig in CW. Never while keyed.
                if (q["on"] == "1" && !w.actif) refusBascule()?.let { return JSONObject().put("ok", false).put("erreur", it) }
                val activeCw = q["on"] == "1" && !w.actif
                val arreteCw = q["on"] == "0" && w.actif
                q["on"]?.let { w.actif = it == "1" }
                if (activeCw) station.cwActiveParLOperateur(arreteIncompatibles(son, fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.CW))
                // CW stopped by the operator: the rig back in the transponder's own modes, said by the notice.
                if (arreteCw) station.cwArreteParLOperateur()
                // The CW tab and Facile: the skimmer follows the decoder (unless the IA setting is « aucune »).
                if (q["skimmer"] == "1" && q["on"] != null) son.skimmer.actif = q["on"] == "1" && son.skimmer.skimmerPermis
                if (q["on"] == "1") son.assureSource()
                q["ton"]?.toIntOrNull()?.let { w.tonChoisi = it }
                if (q["efface"] == "1") w.efface()
            }
            "/api/veille" -> fr.f4ioz.satcombo.demo.ApiVeille.action({ q[it] }, station.settings, station.etat.value.favoris, System.currentTimeMillis())
            "/api/amsat/rapport" -> {
                // Heard or not, on amsat.org's public page: the satellite followed, my callsign and square, now.
                ModeDemo.refus("le rapport à l'AMSAT (indicatif fictif)")?.let { return JSONObject().put("ok", false).put("erreur", it) }
                val e = station.etat.value
                val sat = e.suivi ?: return JSONObject().put("ok", false).put("erreur", "aucun satellite suivi")
                if (e.indicatif.isBlank()) return JSONObject().put("ok", false).put("erreur", "renseigne ton indicatif (Réglages)")
                val nom = station.statutAmsat(sat.name)?.name ?: sat.name
                val envoye = kotlinx.coroutines.runBlocking {
                    fr.f4ioz.satcombo.data.AmsatSubmit.send(nom, if (q["entendu"] == "1") fr.f4ioz.satcombo.data.AmsatSubmit.Report.HEARD
                        else fr.f4ioz.satcombo.data.AmsatSubmit.Report.NOT_HEARD, e.indicatif, e.locator)
                }
                if (envoye) station.rafraichisAmsat()
                return JSONObject().put("ok", envoye).put("nom", nom).put("erreur", if (envoye) "" else "amsat.org n'a pas pris le rapport")
            }
            "/api/repos" -> q["hz"]?.toLongOrNull()?.let { station.accordeRepos(it) } ?: station.deplaceRepos(q["d"]?.toLongOrNull() ?: 0L)
            "/api/maintien" -> station.maintien(q["on"] == "1")
            "/api/locator" -> return ok.put("ok", station.poseLocator(q["l"].orEmpty()))
            "/api/indicatif" -> station.poseIndicatif(q["c"].orEmpty())
            "/api/catalogue" -> station.rafraichisCatalogue()
            // The attempt's number: the page waits for « essaiFini » to reach it, then says why it failed.
            "/api/cat/connecter" -> return ok.put("essai", station.connecteCat(StationPc.ChoixCat(q["modele"].orEmpty(),
                port = entier("port") ?: -1, baud = entier("baud") ?: 0, portTx = entier("portTx") ?: -1,
                rxIc705 = q["rxIc705"] == "1", txIc705 = q["txIc705"] == "1", bandeTx = entier("bandeTx") ?: 0)))
            "/api/cat/deconnecter" -> station.deconnecteCatVoulu()
            // The rig tuned even below the horizon: asked with « on », read without.
            "/api/emission/chien-local" -> {
                q["on"]?.let { station.txChienLocal = it == "1"; controle.chienLocal = it == "1" }
                return JSONObject().put("ok", true).put("on", controle.chienLocal)
            }
            "/api/cat/sous-horizon" -> {
                q["on"]?.let { station.catSousHorizon = it == "1" }
                return JSONObject().put("ok", true).put("on", station.catSousHorizon)
            }
            "/api/rotor/connecter" -> {
                val lien = if (q["lien"] == "ROTCTLD") "ROTCTLD" else "GS232"
                rotor.setRotorSim(q["sim"] == "1")
                rotor.setRotorLink(lien)
                // « S.A.T. (CSN Technologies) »: a rotctld link that is a S.A.T. (sat=1): its name and its Hamlib port when none is given.
                val sat = lien == "ROTCTLD" && (if (q["sat"] != null) q["sat"] == "1" else rotor.etat.value.rotorSat)
                rotor.setRotorSat(sat)
                val hote = q["hote"]?.trim().orEmpty()
                if (hote.isNotEmpty()) rotor.setRotorHost(hote) else if (sat) rotor.setRotorHost(fr.f4ioz.satcombo.rotor.SatCsn.HOTE_DEFAUT)
                val tcp = entier("tcp")
                if (tcp != null) rotor.setRotorPort(tcp) else if (sat) rotor.setRotorPort(fr.f4ioz.satcombo.rotor.SatCsn.PORT_ROTOR)
                entier("port")?.let { rotor.setRotorUsbIndex(it) }
                entier("baud")?.let { rotor.setRotorBaud(it) }
                rotor.setRotorAutoPort(false)
                return ok.put("essai", rotor.connecteRotorNumero())
            }
            "/api/frequences/oublie" -> frequences.oublie()
            "/api/rotor/deconnecter" -> { astre.arrete(); rotor.disconnectRotor(); station.deconnecteRotorVoulu() }
            // « Reconnecter au démarrage » (Facile › Station): the switch for the rig and the mast remembered.
            "/api/reconnexion" -> { q["auto"]?.let { station.reconnexionAuto = it == "1" }; q["rotor"]?.let { station.reconnexionRotor = it == "1" }
                q["selection"]?.let { station.rotorAutoSelection = it == "1" }
                return ok.put("auto", station.reconnexionAuto).put("rotor", station.reconnexionRotor).put("selection", station.rotorAutoSelection) }
            "/api/rotor/suivre" -> { if (q["on"] == "1") astre.arrete("arrêté : le rotor suit le satellite"); rotor.setRotorEnabled(q["on"] == "1") }
            "/api/rotor/parquer" -> { astre.arrete(); rotor.rotorParkNow() }
            "/api/rotor/stop" -> { astre.arrete(); rotor.rotorStopNow() }
            // « Soleil » / « Lune »: the click itself (quoi, suivre=1 to keep on it; arreter=1 stops the follow, nothing moved).
            "/api/rotor/astre" -> return if (q["arreter"] == "1") { astre.arrete(); JSONObject().put("ok", true) } else astre.vise(q["quoi"], q["suivre"] == "1")
            "/api/sdr/demarrer" -> {
                val d = sdr ?: return JSONObject().put("ok", false)
                if (!d.demarre()) return JSONObject().put("ok", false).put("erreur", d.etat.value.erreur)
            }
            "/api/sdr/arreter" -> { trafic?.oublie(); sdr?.arrete() }
            // A tuning by hand stops the scan (as a dial turned on a scanner).
            "/api/sdr/decalage" -> q["hz"]?.toIntOrNull()?.let { balayage?.arrete("accord à la main", main = true); sdr?.decalageHz = it }
            // A click on the scale: a transmitter (n, tx), else what lies at hz (a transponder, or a plain frequency; tol: the click's reach).
            "/api/sdr/echelle/accorde" -> {
                val d = sdr ?: return JSONObject().put("ok", false)
                val hz = q["hz"]?.toLongOrNull() ?: return JSONObject().put("ok", false).put("erreur", "quelle fréquence ?")
                val n = q["n"]?.toIntOrNull(); val tx = q["tx"]
                val a = if (n != null && !tx.isNullOrEmpty()) fr.f4ioz.satcombo.domain.EchelleSdr.Accord.Emetteur(n, tx)
                    else fr.f4ioz.satcombo.domain.EchelleSdr.clic(hz, d.echelle(), (q["tol"]?.toLongOrNull() ?: 0L).coerceIn(0L, 20_000L))
                balayage?.arrete("accord à la main", main = true)
                d.accordeEchelle(a, hz)?.let { return JSONObject().put("ok", false).put("erreur", it) }
                return JSONObject().put("ok", true).put("accord", when (a) {
                    is fr.f4ioz.satcombo.domain.EchelleSdr.Accord.Emetteur -> "emetteur"
                    is fr.f4ioz.satcombo.domain.EchelleSdr.Accord.Bande -> "bande"
                    is fr.f4ioz.satcombo.domain.EchelleSdr.Accord.Terrestre -> "terrestre"
                })
            }
            // A satellite's « correction manuelle » from the scale (Ctrl + wheel or drag): moved by dhz, or set to hz.
            "/api/sdr/echelle/correction" -> {
                val n = q["n"]?.toIntOrNull() ?: return JSONObject().put("ok", false).put("erreur", "quel satellite ?")
                val v = station.correctionSat(n, q["dhz"]?.toLongOrNull(), q["hz"]?.toLongOrNull())
                return JSONObject().put("ok", true).put("corr", v)
            }
            "/api/sdr/pic" -> sdr?.calePic()
            "/api/sdr/voix" -> if (sdr?.caleVoix() != true) return JSONObject().put("ok", false).put("erreur", "le calage sur la voix sert en BLU (USB / LSB)")
            // The vernier: the listened frequency pushed by [hz] (the dongle's software offset, ±80 kHz).
            "/api/sdr/pas" -> q["hz"]?.toIntOrNull()?.let { h -> balayage?.arrete("accord à la main", main = true); sdr?.let { it.decalageHz = it.decalageHz + h } }
            "/api/sdr/accord" -> {
                val st = station.settings
                q["loupe"]?.let { st.sdrLoupe = it == "1" }
                q["loupeSpan"]?.toIntOrNull()?.takeIf { it in fr.f4ioz.satcombo.domain.AccordFin.LOUPES }?.let { st.sdrLoupeSpanHz = it }
                q["vernier"]?.let { st.sdrVernier = it == "1" }
                q["ratio"]?.toIntOrNull()?.takeIf { it in fr.f4ioz.satcombo.domain.AccordFin.RAPPORTS }?.let { st.sdrVernierHzParCm = it }
                q["voix"]?.let { st.sdrCalageVoix = it == "1" }
            }
            "/api/sdr/reglage" -> {
                val d = sdr ?: return JSONObject().put("ok", false)
                val st = station.settings
                q["gain"]?.toIntOrNull()?.let { d.gain(it.takeIf { g -> g >= 0 }) }
                q["agc"]?.let { d.agc(it == "1") }
                q["ppm"]?.toIntOrNull()?.let { d.ppm(it) }
                q["mode"]?.let { d.modeChoisi = it }
                q["bw"]?.toIntOrNull()?.let { st.sdrBandwidthHz = it.coerceIn(0, 24_000) }
                q["squelch"]?.toIntOrNull()?.let { st.sdrSquelchDb = it.coerceIn(-120, 0) }
                // The tone squelch: a standard CTCSS tone (Hz), anything else turns it off.
                q["tonSq"]?.replace(',', '.')?.toDoubleOrNull()?.let { st.sdrSilencieuxTon = Math.round(fr.f4ioz.satcombo.sdr.DetecteurSousTon.normalise(it) * 10).toInt() }
                q["son"]?.let { st.sdrAudio = it == "1" }
                q["deemph"]?.let { st.sdrDeemph = it == "1" }
                q["doppler"]?.let { st.sdrDopplerTrack = it == "1" }
                if (q["suit"] == "1" || q["mhz"] != null) balayage?.arrete("accord à la main", main = true)
                q["suit"]?.let { d.suitSatellite = it == "1" }
                q["mhz"]?.replace(',', '.')?.toDoubleOrNull()?.let { d.manuelleHz = Math.round(it * 1e6); d.decalageHz = 0 }
                q["hote"]?.let { d.hote = it }
                q["port"]?.toIntOrNull()?.let { d.port = it }
                q["lance"]?.let { d.lance = it == "1" }
                q["recepteur"]?.let { d.recepteur = it }
                q["plutoHote"]?.let { d.plutoHote = it }
                q["plutoPort"]?.toIntOrNull()?.let { d.plutoPort = it }
                q["bladerfOutil"]?.let { d.bladerfOutil = it }
                q["bb60Biblio"]?.let { d.bb60Biblio = it }
                q["bb60Serie"]?.toIntOrNull()?.let { d.bb60Serie = it }
                // The BB60's level: reference (dBm), gain and attenuation steps (−1: automatic); applied at once.
                if (q["bb60Ref"] != null || q["bb60Gain"] != null || q["bb60Atten"] != null) {
                    val r = d.reglagesBb60
                    d.reglagesBb60 = r.copy(referenceDbm = q["bb60Ref"]?.toDoubleOrNull() ?: r.referenceDbm,
                        gain = q["bb60Gain"]?.toIntOrNull() ?: r.gain, attenuation = q["bb60Atten"]?.toIntOrNull() ?: r.attenuation)
                }
                q["bias"]?.let { d.biasTee = it == "1" }
                q["fiRecentre"]?.let { d.recentrePoste = it == "1" }
            }
            // The sound cleaning of the mode demodulated (or of [mode]), kept per mode; receive only.
            "/api/sdr/nettoyage" -> {
                val d = sdr ?: return JSONObject().put("ok", false)
                val m = q["mode"]?.let { k -> fr.f4ioz.satcombo.sdr.RxMode.values().firstOrNull { it.name == k } }
                d.regleNettoyage(q, m)
                return JsonPc.nettoyage(d)
            }
            // bladeRF-cli -e info only (it opens the board, prints what it is, sends nothing).
            "/api/sdr/bladerf" -> {
                val d = sdr ?: return JSONObject().put("ok", false)
                val i = d.detecteBladerf()
                return ok.put("message", i.message).put("libelle", i.carte?.libelle ?: "")
            }
            // The BB60 read (its library loaded, the device opened, read, closed): receives nothing, sends nothing.
            "/api/sdr/bb60" -> {
                val d = sdr ?: return JSONObject().put("ok", false)
                val i = d.detecteBb60()
                return ok.put("message", i.message).put("libelle", i.libelle)
            }
            // A function not about satellites ticked or not; unticked while it runs: stopped once confirmed (the receiver given back).
            "/api/nonsat" -> {
                val id = q["o"].orEmpty().takeIf { it in FonctionsNonSat.ONGLETS } ?: return JSONObject().put("ok", false).put("erreur", "fonction inconnue")
                return posModules(ModulesStation.bascule(ModulesStation.coupes(station.stockage), id, q["on"] == "1"), q["force"] == "1")
            }
            // Réglages › Modules: one module on or off (m, on), or a profile (profil); switching off what runs: stopped once confirmed.
            "/api/modules" -> {
                val c = ModulesStation.coupes(station.stockage)
                val apres = q["profil"]?.let { ModulesStation.profil(it, c) ?: return JSONObject().put("ok", false).put("erreur", "profil inconnu") }
                    ?: q["m"]?.takeIf { ModulesStation.module(it) != null }?.let { ModulesStation.bascule(c, it, q["on"] == "1") }
                    ?: return JSONObject().put("ok", false).put("erreur", "module inconnu")
                return posModules(apres, q["force"] == "1")
            }
            "/api/sondes/demarrer" -> {
                val d = sdr ?: return JSONObject().put("ok", false)
                if (!d.demarreSondes()) return JSONObject().put("ok", false).put("erreur", d.etat.value.erreur)
            }
            "/api/sondes/arreter" -> sdr?.arrete()
            "/api/sondes/frequence" -> q["khz"]?.replace(',', '.')?.toDoubleOrNull()?.let { sdr?.frequenceSonde(Math.round(it * 1000)) }
            "/api/sondes/pas" -> q["n"]?.toIntOrNull()?.let { n -> sdr?.frequenceSonde(station.settings.sondeFreqHz + n * fr.f4ioz.satcombo.sonde.SondeSites.SCAN_STEP_HZ) }
            "/api/sondes/modele" -> q["m"]?.takeIf { m -> fr.f4ioz.satcombo.sonde.SondeModel.ALL.any { it.id == m } }?.let { sdr?.modeleSonde(it) }
            "/api/sondes/recentre" -> sdr?.recentre()
            "/api/sondes/auto" -> sdr?.recentreAuto = q["on"] == "1"
            "/api/sondes/oublie" -> sdr?.sondes?.oublieVol()
            "/api/sondes/export" -> {
                val f = sdr?.sondes?.exporte(q["kml"] == "1") ?: return JSONObject().put("ok", false).put("erreur", "Pas de vol à exporter.")
                return JSONObject().put("ok", true).put("nom", f.name)
            }
            "/api/meteor/demarrer" -> {
                val d = sdr ?: return JSONObject().put("ok", false)
                // The followed satellite if it is a METEOR, otherwise the one of the next pass.
                if (!station.estMeteor()) {
                    val (sat, _) = station.prochainPassageMeteor(48) ?: return JSONObject().put("ok", false).put("erreur", "Aucun METEOR-M LRPT dans le catalogue.")
                    station.suis(sat)
                }
                d.suitSatellite = true
                if (!d.demarre(pourImages = true)) return JSONObject().put("ok", false).put("erreur", d.etat.value.erreur)
            }
            "/api/meteor/arreter" -> sdr?.arrete()
            "/api/meteor/auto" -> station.settings.meteorAuto = q["on"] == "1"
            "/api/meteor/cotes" -> { station.settings.meteorCotes = q["on"] == "1"; sdr?.meteor?.recepteur?.cotes = station.settings.meteorCotes }
            "/api/meteor/enregistre" -> {
                val m = sdr?.meteor ?: return JSONObject().put("ok", false)
                val noms = m.ecrit(m.recepteur.imagesMaintenant())
                if (noms.isEmpty()) return JSONObject().put("ok", false).put("erreur", "Pas encore assez de lignes (80 au moins).")
            }
            "/api/meteor/fichier" -> {
                val m = sdr?.meteor ?: return JSONObject().put("ok", false)
                m.decodeFichier(q["chemin"].orEmpty())?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/meteor/annule" -> sdr?.meteor?.recepteur?.annuleFichier()
            "/api/meteor/supprime" -> sdr?.meteor?.supprime(q["nom"].orEmpty())
            "/api/sked/video" -> {
                val v = videoSked ?: return JSONObject().put("ok", false)
                fun l(k: String) = q[k]?.toLongOrNull() ?: 0L
                val catnum = entier("catnum") ?: 0
                val loc = q["loc"].orEmpty().trim().uppercase()
                val tr = kotlinx.coroutines.runBlocking { station.traceSked(catnum, loc, l("debutTrace"), l("finTrace")) }
                    ?: return JSONObject().put("ok", false).put("erreur", "sked introuvable")
                val sat = station.etat.value.satellites.firstOrNull { it.catalogNumber == catnum }?.name ?: "?"
                // The map or the globe as the page shows it (its look, camera, settings), 16:9 or a phone's 9:16.
                val rendu = VideoSked.rendu { q[it].orEmpty() }
                if (!v.lance(VideoSked.Sked(tr, l("de"), l("a"), sat, station.settings.callsign.ifBlank { station.etat.value.locator }.uppercase(), loc,
                        locMoi = station.etat.value.locator), rendu))
                    return JSONObject().put("ok", false).put("erreur", v.etat.erreur.ifBlank { "une vidéo est déjà en cours" })
            }
            "/api/telephone/qr" -> {
                // A QR code for the phone to scan: this PC's address and a fresh token.
                val a = appairage ?: return JSONObject().put("ok", false).put("erreur", "indisponible")
                val e = a.ouvre(q["adresse"])
                if (!e.ouvert) return JSONObject().put("ok", false).put("erreur", e.erreur)
                return ok.put("url", e.url).put("svg", AppairagePc.svg(e.url)).put("adresses", JSONArray(e.adresses))
                    .put("ip", e.url.substringAfter("://").substringBefore(':')).put("jusquA", e.jusquA)
            }
            "/api/telephone/qr/ferme" -> appairage?.ferme()
            "/api/datv/demarre" -> {
                val d = datv ?: return JSONObject().put("ok", false)
                val r0 = d.reglage
                fun khz(k: String) = q[k]?.replace(',', '.')?.toDoubleOrNull()?.let { Math.round(it * 1000.0) }
                val r = r0.copy(cielKhz = khz("ciel") ?: r0.cielKhz, srKs = q["sr"]?.toIntOrNull() ?: r0.srKs, olKhz = khz("ol") ?: r0.olKhz,
                    entreeB = q["entree"]?.let { it == "b" } ?: r0.entreeB, lnb = q["lnb"]?.takeIf { it in setOf("", "v", "h") } ?: r0.lnb,
                    son = q["son"]?.let { it == "1" } ?: r0.son, balayage = q["balayage"]?.let { Datv.balayageDe(it) } ?: r0.balayage,
                    demiLargeur = q["demi"]?.let { Datv.demiLargeurDe(it) } ?: r0.demiLargeur, attenteMs = q["attente"]?.let { Datv.attenteDe(it) } ?: r0.attenteMs)
                q["relance"]?.let { d.relanceAuto = it == "1" }
                q["recepteur"]?.takeIf { it in Datv.RECEPTEURS }?.let { d.recepteur = it }
                large?.veilleArrete()
                secours?.manuel(r); balises?.manuel()
                d.demarre(r)?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/datv/arrete" -> { large?.veilleArrete("arrêtée : réception arrêtée"); datv?.arrete(); datv?.voulue = false; balises?.arretDemande() }
            // Transmission: the parameters (kept), the start (confirmed on the page), the stop, the page's heartbeat, the gain.
            "/api/datv/emission/reglage" -> {
                val e = emission ?: return JSONObject().put("ok", false)
                // A symbol rate or a MODCOD not offered: refused, nothing changed (never kept silently at the old one).
                // The standard first: the MODCOD given is read in it (DVB-S: its code rates). Not while transmitting.
                val norme = q["norme"]?.let { fr.f4ioz.satcombo.datv.Norme.de(it) ?: return JSONObject().put("ok", false).put("erreur", "norme inconnue : $it") }
                if (norme != null && norme != e.norme && e.etat.emet) return JSONObject().put("ok", false).put("erreur", "norme : arrêter l'émission d'abord")
                val nrm = norme ?: e.norme
                EmissionDatvPc.refusReglage(q["sr"], q["modcod"], q["courtes"]?.let { it == "1" } ?: e.courtes, nrm)
                    ?.let { return JSONObject().put("ok", false).put("erreur", it) }
                norme?.let { e.norme = it }
                q["modcod"]?.let { if (nrm == fr.f4ioz.satcombo.datv.Norme.DVBS) e.tauxDvbsTexte = it else e.modcodTexte = it }
                entier("sr")?.let { e.srKs = it }
                q["ro"]?.replace(',', '.')?.toDoubleOrNull()?.let { a -> fr.f4ioz.satcombo.datv.s2.Rolloff.de(a)?.let { e.rolloff = it } }
                q["courtes"]?.let { e.courtes = it == "1" }
                q["pilotes"]?.let { e.pilotes = it == "1" }
                q["mhz"]?.replace(',', '.')?.toDoubleOrNull()?.let { e.frequenceKhz = Math.round(it * 1000.0) }
                // A click on the wide band spectrum (downlink kHz): the band plan's channel under it, else the frequency rounded. Nothing transmitted.
                q["clicDescenteKhz"]?.toLongOrNull()?.let { k ->
                    if (e.etat.emet) return JSONObject().put("ok", false).put("erreur", "fréquence : arrêter l’émission d’abord")
                    e.frequenceKhz = fr.f4ioz.satcombo.datv.CreneauxDatv.accroche(k, e.srKs, e.rolloffEffectif.alpha)
                    return ok.put("khz", e.frequenceKhz).put("indice", indiceDatv(e))
                }
                // The level: a gain set by the operator takes it off 0; « niveau 0 » puts it back; kept after a stop only when asked.
                q["gain"]?.replace(',', '.')?.toDoubleOrNull()?.let { e.regleGain(it) }
                if (q["niveauZero"] == "1" && !e.etat.emet) e.niveauZero()
                q["garderNiveau"]?.let { e.garderNiveau = it == "1" }
                // The sound against the picture (clamped), the folder of videos, the simulation (not while transmitting).
                q["decalageSon"]?.trim()?.toIntOrNull()?.let { if (!e.etat.emet) e.decalageSonMs = it }
                q["dossier"]?.let { if (!e.etat.emet) e.dossierVideos = it }
                q["simulation"]?.let { if (!e.etat.emet) e.simulation = it == "1" }
                entier("duree")?.let { e.dureeS = it * 60 }
                q["source"]?.let { e.source = it }
                q["image"]?.let { e.image = it }
                q["video"]?.let { e.video = it }
                q["camera"]?.let { if (it.isEmpty() || it in EmissionDatvPc.cameras()) e.camera = it }
                q["hevc"]?.let { e.hevc = it == "1" }
                q["son"]?.let { e.son = it == "1" }
                q["gainMax"]?.replace(',', '.')?.toDoubleOrNull()?.let { e.gainMaxDb = it }
                q["coupeTx"]?.let { sdr?.coupeTxEnReception = it == "1" }
                // The transmitter (not while transmitting), the HackRF's gain and tools, the indoor test.
                q["emetteur"]?.let { if (!e.etat.emet) e.emetteur = fr.f4ioz.satcombo.datv.Emetteur.de(it) }
                q["vga"]?.replace(',', '.')?.toDoubleOrNull()?.let { e.vgaHackrf = fr.f4ioz.satcombo.datv.ReglesEmission.vgaHackrf(it) }
                q["hackrfOutil"]?.let { e.hackrfOutil = it }
                q["hackrfDecalage"]?.let { if (!e.etat.emet) e.hackrfDecalage = it == "1" }
                // The MODCOD fitted to our reception: on, its range, its margin.
                q["adapt"]?.let { e.adaptOn = it == "1" }
                q["adaptMin"]?.let { e.adaptMin = it }
                q["adaptMax"]?.let { e.adaptMax = it }
                q["adaptMarge"]?.replace(',', '.')?.toDoubleOrNull()?.let { e.adaptMarge = it }
                q["intMhz"]?.replace(',', '.')?.toDoubleOrNull()?.let { e.frequenceInterieurKhz = Math.round(it * 1000.0) }
                entier("intDuree")?.let { e.dureeInterieurS = it * 60 }
                // The station card sent in the stream.
                q["carte"]?.let { e.carteOn = it == "1" }
                q["qth"]?.let { e.qth = it }
                q["puissance"]?.let { e.puissance = it }
                q["antenne"]?.let { e.antenne = it }
                q["message"]?.let { e.message = it }
                // Talkback (MHz on the page): empty clears it; a narrow band frequency, never the emergency one.
                q["retourMode"]?.let { e.retourMode = it }
                q["retour"]?.let { m ->
                    val hz = ApiQo100.mhz(m) ?: 0L
                    if (hz != 0L && hz !in fr.f4ioz.satcombo.domain.Qo100.NB.descenteBasHz..fr.f4ioz.satcombo.domain.Qo100.NB.descenteHautHz)
                        return JSONObject().put("ok", false).put("erreur", "fréquence de retour : une descente du transpondeur étroit, 10 489,505 à 10 489,997 MHz")
                    if (hz != 0L && fr.f4ioz.satcombo.domain.GardeQo100.urgence(hz))
                        return JSONObject().put("ok", false).put("erreur", "fréquence d'urgence : réservée au trafic d'urgence, pas un retour")
                    e.retourHz = hz
                }
            }
            "/api/datv/emission/demarre" -> {
                val e = emission ?: return JSONObject().put("ok", false)
                e.demarre(q["confirme"] == "1", q["charge"] == "1", q["interieur"] == "1")?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            // hackrf_info only (it lists the boards, sends nothing).
            "/api/datv/emission/hackrf" -> {
                val e = emission ?: return JSONObject().put("ok", false)
                val i = e.detecteHackrf()
                return ok.put("message", i.message).put("cartes", JSONArray(i.cartes.map { it.libelle }))
            }
            // The sound cleaning of the mode demodulated (or of [mode]), kept per mode; receive only.
            "/api/sdr/nettoyage" -> {
                val d = sdr ?: return JSONObject().put("ok", false)
                val m = q["mode"]?.let { k -> fr.f4ioz.satcombo.sdr.RxMode.values().firstOrNull { it.name == k } }
                d.regleNettoyage(q, m)
                return JsonPc.nettoyage(d)
            }
            // bladeRF-cli -e info only (it opens the board, prints what it is, sends nothing).
            "/api/datv/emission/bladerf" -> {
                val e = emission ?: return JSONObject().put("ok", false)
                val i = e.detecteBladerf()
                return ok.put("message", i.message).put("libelle", i.carte?.libelle ?: "")
            }
            "/api/datv/emission/arrete" -> emission?.arrete()
            // « Tester l'encodeur »: ffmpeg to nothing, never while transmitting.
            "/api/datv/emission/banc" -> {
                val e = emission ?: return JSONObject().put("ok", false)
                e.lanceBanc()?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            // The gain stepped while transmitting (the same clamps as a gain typed in).
            "/api/datv/emission/rampe" -> {
                val e = emission ?: return JSONObject().put("ok", false)
                e.lanceRampe(q["sens"].orEmpty(), q["gain"]?.replace(',', '.')?.toDoubleOrNull())?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            // The gain remembered per symbol rate: taken back (a setting, or a ramp while transmitting), or forgotten.
            "/api/datv/emission/calibration" -> {
                val e = emission ?: return JSONObject().put("ok", false)
                if (q["oublie"] == "1") e.oublieCalibration()
                else e.appliqueCalibration()?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            // SSTV on the air: the parameters (kept; « vers un satellite » never), the confirmed start, the stop, the page's heartbeat.
            "/api/sstv/emission/reglage" -> {
                val e = emissionSstv ?: return JSONObject().put("ok", false)
                if (e.etat.emet && (q.keys - setOf("gain")).isNotEmpty()) return JSONObject().put("ok", false).put("erreur", "en émission : seul le gain change")
                q["emetteur"]?.let { e.emetteur = fr.f4ioz.satcombo.datv.Emetteur.de(it) }
                q["modulation"]?.let { m -> e.modulation = fr.f4ioz.satcombo.sdr.ModulationAudio.de(m) ?: return JSONObject().put("ok", false).put("erreur", "modulation inconnue") }
                q["dev"]?.replace(',', '.')?.toDoubleOrNull()?.let { e.deviationHz = it }
                q["preacc"]?.let { e.preaccentuation = it == "1" }
                q["mhz"]?.replace(',', '.')?.toDoubleOrNull()?.let { e.frequenceKhz = Math.round(it * 1000.0) }
                q["intMhz"]?.replace(',', '.')?.toDoubleOrNull()?.let { e.frequenceInterieurKhz = Math.round(it * 1000.0) }
                q["mode"]?.let { m -> e.mode = fr.f4ioz.satcombo.sstv.SstvMode.byName(m) ?: return JSONObject().put("ok", false).put("erreur", "mode inconnu") }
                q["source"]?.let { if (it in EmissionSstvPc.SOURCES) e.source = it }
                q["planche"]?.let { e.plancheId = it }
                q["fichier"]?.let { e.fichier = it }
                entier("rep")?.let { e.repetitions = it }
                q["cw"]?.let { e.cwId = it == "1" }
                q["gain"]?.replace(',', '.')?.toDoubleOrNull()?.let { e.regleGain(it) }
            }
            "/api/sstv/emission/demarre" -> {
                val e = emissionSstv ?: return JSONObject().put("ok", false)
                e.demarre(q["confirme"] == "1", q["interieur"] == "1", q["charge"] == "1", q["satellite"] == "1")
                    ?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/sstv/emission/arrete" -> emissionSstv?.arrete()
            // The transmitters' I/Q correction: the sliders (kept, live), the test tone and the calibration (indoors, confirmed), the stop.
            "/api/iq/regle" -> {
                val c = iq ?: return JSONObject().put("ok", false)
                val e = fr.f4ioz.satcombo.datv.Emetteur.de(q["app"])
                fun d(k: String) = q[k]?.replace(',', '.')?.toDoubleOrNull()
                q["gainTx"]?.let { d("gainTx")?.let { g -> c.gainTxDb = g } }
                if (q.keys.any { it in setOf("dcI", "dcQ", "gain", "phase", "ppm", "raz") }) {
                    val p0 = c.correction(e, true)?.parametres ?: fr.f4ioz.satcombo.sdr.ParametresIq.NEUTRE
                    val p = if (q["raz"] == "1") fr.f4ioz.satcombo.sdr.ParametresIq.NEUTRE
                        else fr.f4ioz.satcombo.sdr.ParametresIq(d("dcI") ?: p0.dcI, d("dcQ") ?: p0.dcQ, d("gain") ?: p0.gain, d("phase") ?: p0.phaseDeg, d("ppm") ?: p0.ppm)
                    c.regle(e, p)?.let { return JSONObject().put("ok", false).put("erreur", it) }
                }
            }
            "/api/iq/demarre" -> {
                val c = iq ?: return JSONObject().put("ok", false)
                c.demarre(fr.f4ioz.satcombo.datv.Emetteur.de(q["app"]), q["auto"] == "1", q["mesure"] == "1", q["confirme"] == "1")
                    ?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/iq/arrete" -> iq?.arrete()
            "/api/sstv/emission/vie" -> emissionSstv?.vie()
            // A chat line in the stream being sent (refused when nothing is being sent: typing never transmits).
            "/api/datv/emission/chat" -> {
                val e = emission ?: return JSONObject().put("ok", false)
                e.dis(q["texte"].orEmpty())?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/datv/qso" -> {
                // The station whose card is received, into the log: QO-100 or terrestrial DATV, the MER we measure as our report.
                val c = carnet ?: return JSONObject().put("ok", false)
                // What the card leaves blank, from QRZ (its square never for a /P or /M: QRZ gives the home address).
                val f = qrzDatv?.fiche(q["c"].orEmpty())
                val l = q["l"].orEmpty().ifBlank { if (f != null && !q["c"].orEmpty().contains('/')) f.carre else "" }
                val e = c.ajouteDatv(q["c"].orEmpty(), l, q["rs"].orEmpty(), q["n"].orEmpty(),
                    q["qo100"] == "1", q["khz"]?.toLongOrNull() ?: 0L, q["nm"].orEmpty().ifBlank { f?.nom.orEmpty() },
                    q["qth"].orEmpty().ifBlank { f?.qth.orEmpty() })
                    ?: return JSONObject().put("ok", false).put("erreur", "il faut un indicatif")
                return ok.put("t", e.timeMs)
            }
            "/api/datv/emission/vie" -> emission?.vie()
            "/api/datv/enregistre" -> return ok.put("nom", datv?.enregistre(q["on"] == "1").orEmpty())
            "/api/datv/udp" -> datv?.regleUdp(q["on"]?.let { it == "1" }, q["dest"])?.let { return JSONObject().put("ok", false).put("erreur", it) }
            "/api/datv/son" -> datv?.coupeSon(q["on"] == "1")
            "/api/datv/relance" -> datv?.let { it.relanceAuto = q["on"] == "1" }
            // The pointing aid: its best forgotten, a mark in the history (a touch-up on the mast).
            "/api/datv/pointage/raz" -> datv?.pointage?.raz()
            "/api/datv/pointage/marque" -> datv?.let { d -> d.historique.marque(System.currentTimeMillis(), q["texte"].orEmpty().trim().ifEmpty { "retouche" }, "retouche") }
            // The options: the beacon's calibration, tolerant decoding (at once), LongMynd's -S and -r (kept, at the next start).
            "/api/datv/options" -> {
                val d = datv ?: return JSONObject().put("ok", false)
                q["caleAuto"]?.let { d.caleAuto = it == "1" }
                q["tolerant"]?.let { d.decodageTolerant = it == "1" }
                if (q.containsKey("demi") || q.containsKey("attente"))
                    d.regleLongMynd(q["demi"]?.let { Datv.demiLargeurDe(it) }, q["attente"]?.let { Datv.attenteDe(it) })
            }
            "/api/datv/son/local" -> datv?.regleSonLocal(q["reglable"]?.let { it == "1" }, q["volume"]?.trim()?.toIntOrNull())
            "/api/datv/accord-udp" -> {
                val a = accordUdp ?: return JSONObject().put("ok", false).put("erreur", "indisponible")
                val port = q["port"]?.let { it.trim().toIntOrNull() ?: return JSONObject().put("ok", false).put("erreur", "port : un nombre") }
                a.regle(q["on"]?.let { it == "1" }, port, q["reseau"]?.let { it == "1" })?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/datv/vlc" -> datv?.ouvreVlc()?.let { return JSONObject().put("ok", false).put("erreur", it) }
            "/api/datv/chemin" -> datv?.chemin = q["p"].orEmpty()
            "/api/datv/noeud" -> {
                // The MiniTiouner on a SatMe-Node (address and its code), or back on this PC (no address).
                val d = datv ?: return JSONObject().put("ok", false)
                d.rejoins(q["adresse"].orEmpty(), q["code"].orEmpty())?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/datv/cale" -> {
                // The beacon where the MiniTiouner found it: the LNB's oscillator corrected so that it falls where it is.
                val d = datv ?: return JSONObject().put("ok", false)
                val e = d.etat
                if (!e.verrouille || e.fiTrouveeKhz <= 0) return JSONObject().put("ok", false).put("erreur", "accrocher d'abord un signal (la balise)")
                val ecart = e.fiTrouveeKhz - d.reglage.fiKhz
                large?.veilleArrete()
                d.demarre(d.reglage.copy(olKhz = d.reglage.olKhz - ecart))?.let { return JSONObject().put("ok", false).put("erreur", it) }
                return ok.put("ecart", ecart)
            }
            "/api/telephone/connecte" -> {
                val t = telephone ?: return JSONObject().put("ok", false)
                t.connecte(q["adresse"].orEmpty(), q["code"].orEmpty())?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/telephone/rapatrie" -> {
                val t = telephone ?: return JSONObject().put("ok", false)
                val ids = q["ids"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                if (!t.lanceRapatriement(ids, q["enLigne"] != "0")) return JSONObject().put("ok", false).put("erreur", "rien à faire, ou déjà en cours")
            }
            // auto=1: a frequency SatMe proposed (a memory), not one tuned by hand.
            "/api/qo100/frequence" -> q["hz"]?.toLongOrNull()?.let { station.qo100.descente(it, origine(q["auto"] == "1")) }
            "/api/qo100/pas" -> q["hz"]?.toLongOrNull()?.let { station.qo100.pas(it) }
            "/api/qo100/balise" -> station.qo100.balise()
            "/api/qo100/centre" -> station.qo100.centre()
            "/api/qo100/transpondeur" -> station.qo100.transpondeur(q["cle"].orEmpty())
            "/api/qo100/balayage" -> station.qo100.sansBride(q["on"] == "1")
            "/api/qo100/poste" -> station.qo100AuPoste(q["on"] == "1")
            "/api/qo100/memoire" -> station.qo100.poseMemoire(q["nom"].orEmpty())
            "/api/qo100/oublie" -> q["hz"]?.toLongOrNull()?.let { station.qo100.retireMemoire(it) }
            "/api/qo100/chaine" -> station.qo100.chaine(q["nom"].orEmpty())
            "/api/qo100/nouvelle" -> station.qo100.ajouteChaine(q["nom"].orEmpty())
            "/api/qo100/ol" -> q["hz"]?.toLongOrNull()?.let { station.qo100.poseOl(q["sens"] == "descente", it) }
            "/api/qo100/mesure" -> {
                // MHz on the page.
                val (bon, message) = station.qo100.mesure(q["sens"] == "descente", ApiQo100.mhz(q["ciel"]) ?: 0L, ApiQo100.mhz(q["poste"]) ?: 0L)
                return JSONObject().put("ok", bon).put("message", message)
            }
            "/api/qo100/balise-entendue" -> {
                val hz = ApiQo100.baliseEntendue(q["mhz"]) ?: return JSONObject().put("ok", false).put("message", ApiQo100.BALISE_LOIN)
                station.qo100.caleSurLaBalise(hz)
            }
            "/api/qo100/cle" -> { if (q["on"] != "1") trafic?.oublie(); station.qo100.aLaCle(q["on"] == "1") }
            // The cockpit: one gesture to receive, a signal tuned in its mode, the session taken back or not.
            "/api/qo100/demarrer" -> {
                val t = trafic ?: return JSONObject().put("ok", false).put("erreur", "pas de récepteur ici")
                t.demarre()?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/qo100/arreter" -> trafic?.arrete()
            "/api/qo100/accorde" -> {
                val hz = q["hz"]?.toLongOrNull() ?: return JSONObject().put("ok", false)
                // A bare click on the analyser: the point clicked heard in the middle of the passband (USB: the dial below it).
                if (q["clic"] == "1" && q["classe"].isNullOrBlank()) trafic?.let { return ok.put("cadran", it.accordeClic(hz)) }
                val a = trafic?.accorde(hz, q["classe"]) ?: run { station.qo100.descente(hz, origine(true)); null }
                a?.let { return ok.put("cadran", it.cadranHz).put("mode", it.modeCarnet).put("decodeur", it.decodeur).put("ft8Mode", it.ft8Mode) }
            }
            "/api/qo100/mode" -> trafic?.mode(q["m"].orEmpty())
            "/api/qo100/reprise" -> {
                val t = trafic ?: return JSONObject().put("ok", false)
                if (q["on"] == "1") t.reprend()?.let { return JSONObject().put("ok", false).put("erreur", it) } else t.oublie()
            }
            "/api/qo100/reprise-auto" -> station.settings.qo100RepriseAuto = q["on"] == "1"
            "/api/qo100/caler-mesure" -> {
                // No measurement: nothing done — certainly not a calibration back to zero.
                val m = sdr?.mesureBalise() ?: return JSONObject().put("ok", false).put("erreur", "La balise n'est pas vue par la clé.")
                station.qo100.calage(station.qo100.etat.value.calageHz + m.ecartArrondiHz)
            }
            "/api/qo100/calage-zero" -> station.qo100.annuleCalage()
            "/api/qo100/auto" -> qo100?.auto = q["on"] == "1"
            "/api/qo100/verrou" -> qo100?.verrouBalise = q["on"] == "1"
            // The converter table, sent whole from the page (JSON lines); « Rétablir les préréglages ».
            "/api/conversion/table" -> {
                val a = runCatching { JSONArray(q["t"].orEmpty()) }.getOrNull() ?: return JSONObject().put("ok", false).put("erreur", "table illisible")
                val t = (0 until minOf(a.length(), TableConversion.MAX_LIGNES)).mapNotNull { i -> a.optJSONObject(i)?.let { o ->
                    fr.f4ioz.satcombo.domain.BandeConversion(o.optString("nom").trim().take(80).ifEmpty { "Bande " + (i + 1) },
                        o.optLong("bas"), o.optLong("haut"), o.optLong("ol"), o.optBoolean("inv"),
                        o.optBoolean("sdr"), o.optBoolean("catRx"), o.optBoolean("catTx"), o.optBoolean("actif", true),
                        o.optString("chaine").takeIf { it == TableConversion.CHAINE_RX || it == TableConversion.CHAINE_TX }.orEmpty()) } }
                station.poseBandes(t)
            }
            "/api/conversion/retablir" -> station.retablitBandes()
            // The calibration assistant: tune the SDR (receive only), save what was measured.
            "/api/calibration/accorde" -> return q["hz"]?.toLongOrNull()?.let { calibration.accorde(it) } ?: JSONObject().put("ok", false).put("erreur", "fréquence ?")
            "/api/calibration/ppm" -> return q["v"]?.trim()?.toIntOrNull()?.let { calibration.posePpm(it) } ?: JSONObject().put("ok", false).put("erreur", "ppm ?")
            "/api/calibration/ol" -> return calibration.poseOl(entier("i") ?: -1, q["nom"].orEmpty(), q["hz"]?.toLongOrNull() ?: 0L)
            "/api/convertisseurs" -> {
                // MHz on the page, Hz here; an empty field leaves it as it is.
                fun hz(k: String) = q[k]?.trim()?.replace(',', '.')?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.let { Math.round(it * 1e6) }
                station.poseConvertisseurs(hz("rxOl"), q["rxInv"]?.let { it == "1" }, hz("txOl"), q["txInv"]?.let { it == "1" })
            }
            "/api/carnet/ajoute" -> {
                val c = carnet ?: return JSONObject().put("ok", false)
                // From the DATV tab, the record already fetched there first (no second QRZ request).
                val fiche = q["c"]?.takeIf { it.isNotBlank() }?.let { cs ->
                    q["datv"]?.let { qrzDatv?.fiche(cs) } ?: kotlinx.coroutines.runBlocking { c.ficheQrz(cs) } }
                    ?.takeIf { it.erreur.isBlank() && !it.vide }
                // Afterwards: the satellite and the time given (a past pass), not the followed one now.
                val t = q["t"]?.toLongOrNull()
                // From the DATV tab: mode DATV, on QO-100 or terrestrial by the frequency received.
                q["datv"]?.toLongOrNull()?.let { k ->
                    val d = c.ajouteDatv(q["c"].orEmpty(), q["l"].orEmpty(), q["rs"].orEmpty(), q["rr"].orEmpty(), q["n"].orEmpty(), k, fiche)
                        ?: return JSONObject().put("ok", false).put("erreur", "il faut un indicatif et la fréquence reçue")
                    return ok.put("t", d.timeMs)
                }
                val e = if (t != null) {
                    if (!fr.f4ioz.satcombo.demo.ApiCalculs.heureApresValable(t, System.currentTimeMillis()))
                        return JSONObject().put("ok", false).put("erreur", "heure hors du dernier mois")
                    c.ajouteApres(q["catnum"]?.toIntOrNull() ?: 0, t, q["c"].orEmpty(), q["l"].orEmpty(), q["rs"].orEmpty(), q["rr"].orEmpty(),
                        q["n"].orEmpty(), q["md"].orEmpty(), fiche)
                        ?: return JSONObject().put("ok", false).put("erreur", "il faut un indicatif et un satellite")
                } else c.ajoute(q["c"].orEmpty(), q["l"].orEmpty(), q["rs"].orEmpty(), q["rr"].orEmpty(), q["n"].orEmpty(), fiche,
                    // The satellite chosen in the form; else the rig's, QO-100 from the cockpit's form.
                    fr.f4ioz.satcombo.domain.ChoixCarnet.Demande.de(q["sat"]), q["cockpit"] == "1")
                    ?: return JSONObject().put("ok", false).put("erreur", "il faut un indicatif et un satellite suivi")
                return ok.put("t", e.timeMs)
            }
            "/api/carnet/modifie" -> {
                val c = carnet ?: return JSONObject().put("ok", false)
                val t = q["t"]?.toLongOrNull() ?: return JSONObject().put("ok", false)
                val avant = c.contacts().firstOrNull { it.timeMs == t } ?: return JSONObject().put("ok", false)
                // Its date and time (UTC), when changed: checked before anything is written.
                val R = fr.f4ioz.satcombo.domain.RedateContact
                val nouveau = if (q["date"] != null || q["heure"] != null)
                    R.lis(q["date"].orEmpty(), q["heure"].orEmpty()) ?: return JSONObject().put("ok", false).put("erreur", "date ou heure illisible")
                else null
                nouveau?.let { R.pourquoiPas(it, System.currentTimeMillis()) }?.let { return JSONObject().put("ok", false).put("erreur", it) }
                // Its satellite (a name; its number when one of the list): what belongs to it follows.
                q["sat"]?.let { c.changeSatellite(t, it, q["satnum"]?.toIntOrNull() ?: 0) }
                c.modifie(t, avant.copy(callsign = q["c"] ?: avant.callsign, theirLocator = q["l"] ?: avant.theirLocator,
                    rstSent = q["rs"] ?: avant.rstSent, rstRcvd = q["rr"] ?: avant.rstRcvd, note = q["n"] ?: avant.note,
                    mode = q["md"] ?: avant.mode, nom = q["nm"] ?: avant.nom, qth = q["qth"] ?: avant.qth,
                    locatorOrigine = q["lo"] ?: avant.locatorOrigine)
                    // Contest and portable fields the form sends (x_TAG=…), the others kept.
                    .let { m -> fr.f4ioz.satcombo.data.ChampsAdif.avec(m, fr.f4ioz.satcombo.data.ChampsAdif.TAGS
                        .mapNotNull { k -> q["x_$k"]?.let { k to it } }.toMap()) })
                // The time last: it changes the key; az/el and the order follow.
                val r = if (nouveau != null && nouveau != t) c.redate(t, nouveau) else null
                val apres = r?.contact ?: c.contacts().firstOrNull { it.timeMs == t }
                return ok.put("t", apres?.timeMs ?: t).put("doublon", (r?.doublons ?: apres?.let { R.doublons(it, c.contacts()) }.orEmpty())
                    .let { R.avertissement(it) } ?: "")
            }
            "/api/carnet/supprime" -> {
                // One contact (t=…) or a selection (t=a,b,c).
                val l = q["t"].orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
                val c = carnet ?: return JSONObject().put("ok", false)
                return ok.put("n", if (l.isEmpty()) 0 else c.supprime(l))
            }
            "/api/carnet/renvoie" -> {
                // A selection sent to the online log although marked as sent already (the page asked first: Wavelog may duplicate).
                val l = q["t"].orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
                val c = carnet ?: return JSONObject().put("ok", false)
                return JsonPc.renvoi(kotlinx.coroutines.runBlocking { c.renvoie(l) }).put("ok", true)
            }
            "/api/carnet/depose" -> {
                val c = carnet ?: return JSONObject().put("ok", false)
                val t = q["t"]?.toLongOrNull()
                return ok.put("dit", kotlinx.coroutines.runBlocking { if (t != null) c.depose(t) else c.deposeTout() })
            }
            "/api/reglages" -> {
                val s = station.settings
                q["c"]?.let { station.poseIndicatif(it) }
                q["l"]?.takeIf { it.isNotBlank() }?.let { if (!station.poseLocator(it)) return JSONObject().put("ok", false).put("erreur", "locator non reconnu") }
                q["qrzUser"]?.let { s.qrzUser = it.trim() }
                q["qrzMdp"]?.takeIf { it.isNotEmpty() }?.let { s.qrzMdp = it }
                q["carnetUrl"]?.let { s.carnetUrl = it.trim() }
                q["carnetCle"]?.takeIf { it.isNotEmpty() }?.let { s.carnetCle = it.trim() }
                q["carnetJetonV2"]?.takeIf { it.isNotEmpty() }?.let { s.carnetJetonV2 = it.trim() }
                if (q["carnetJetonV2Efface"] == "1") s.carnetJetonV2 = ""
                q["carnetProfil"]?.let { s.carnetProfil = it.trim() }
                q["minEl"]?.toIntOrNull()?.let { s.minElevDeg = it.coerceIn(0, 45); kotlinx.coroutines.runBlocking { station.recalcule() } }
                q["fiche"]?.let { station.ficheQrz = it == "1" }
                q["carnetDelai"]?.toIntOrNull()?.let { s.carnetAutoDelaiS = it }
                q["carnetAuto"]?.let { carnet?.setAuto(it == "1") }
                q["amsatAuto"]?.let { s.amsatAuto = it == "1" }
                q["wsjtxUdp"]?.let { v -> wsjtx?.actif = v == "1" }
                q["nomsLotw"]?.let { s.nomsLotw = it == "1" }
                q["wsjtxCible"]?.let { v -> if (wsjtx?.pose(v) == false) return JSONObject().put("ok", false).put("erreur", "adresse non reconnue (attendu : hôte ou hôte:port)") }
                q["pskReporter"]?.let { v -> son?.psk?.let { it.actif = v == "1" } ?: run { s.pskReporter = v == "1" } }
            }
            "/api/doppler" -> q["detaille"]?.let { d -> spectreJournal?.actif = d == "1" } ?: station.journalDoppler(q["on"] == "1")
            "/api/lien" -> {
                lien?.regle(q["on"]?.let { it == "1" }, q["port"]?.trim()?.toIntOrNull())
                if (lien != null && lien.erreur.isNotEmpty()) return JSONObject().put("ok", false).put("erreur", lien.erreur)
            }
            "/api/boitier/focus" -> { boitier?.declareFocus(q["app"].orEmpty(), q["focus"] == "1", q["ui"]); return JSONObject().put("ok", true) }
            "/api/boitier" -> return (boitier ?: return JSONObject().put("ok", false).put("erreur", "absent")).regle(q).put("ok", true)
            "/api/molette" -> return (molette ?: return JSONObject().put("ok", false).put("erreur", "absent")).regle(q).put("ok", true)
            // The page's wheel or drag on a frequency: the knob's steps, its settings.
            // Another SatMe-PC's knob, relayed here (its keys, as this station's own knob would send them).
            "/api/molette/touches" -> {
                val m = molette ?: return JSONObject().put("ok", false).put("erreur", "absent")
                var g = ""
                q["l"].orEmpty().split(',').take(50).forEach { k ->
                    val (c, v) = k.split(':').let { (it.getOrNull(0)?.toIntOrNull() ?: return@forEach) to (it.getOrNull(1)?.toIntOrNull() ?: return@forEach) }
                    if (c in 1..0x2ff && v in 0..2) { m.recoit(c, v, distant = true); g = m.dernierGeste() }
                }
                return JSONObject().put("ok", true).put("geste", g)
            }
            "/api/molette/relais/coupe" -> { relaisMolette?.deconnecte(); return JSONObject().put("ok", true) }
            "/api/molette/tourne" -> {
                val m = molette ?: return JSONObject().put("ok", false).put("erreur", "absent")
                m.contextePage(q["ctx"])
                return JSONObject().put("ok", true).put("geste", m.tourne(q["n"]?.toIntOrNull() ?: 0, q["poste"] == "1"))
            }
            "/api/annonces" -> return (annonces ?: return JSONObject().put("ok", false).put("erreur", "absent")).regle(q)
            "/api/annonces/essai" -> return (annonces ?: return JSONObject().put("ok", false).put("erreur", "absent")).essai()
            "/api/rigctld" -> {
                val r = rigctld ?: return JSONObject().put("ok", false).put("erreur", "absent")
                fun b(k: String) = q[k]?.let { it == "1" }
                r.regle(b("on"), q["port"]?.trim()?.toIntOrNull(), b("reseau"), b("accord"), b("montee"))
                if (r.erreur.isNotEmpty()) return JSONObject().put("ok", false).put("erreur", r.erreur)
            }
            "/api/horizon" -> station.poseMasque(fr.f4ioz.satcombo.domain.MasqueHorizon.lis(q["m"]))
            "/api/mes-satellites" -> return mesSatellitesRoute(q)
            "/api/prereglages-ft" -> return prereglagesFtRoute(q)
            "/api/sources" -> station.regleSources(q["ids"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet(),
                q["serveur"], q["seul"]?.let { it == "1" })
            "/api/sources/essai" -> {
                // The server's groups and their counts, or why it does not answer.
                return fr.f4ioz.satcombo.demo.ApiStation.essaiServeurGp(q["serveur"].orEmpty().ifBlank { station.settings.serveurGp })
            }
            // The QSL statuses read again from the online log (tout=1: the whole log, for confirmations on old contacts).
            "/api/carnet/qsl/releve" -> {
                val c = carnet ?: return JSONObject().put("ok", false)
                return ok.put("dit", kotlinx.coroutines.runBlocking { c.qsl.releve(q["tout"] == "1") })
            }
            "/api/carnet/retiens" -> {
                val t = q["t"]?.toLongOrNull() ?: return JSONObject().put("ok", false)
                carnet?.retiens(t, q["on"] == "1")
            }
            // A contact changed since its upload: the change sent through Wavelog's APIv2 (never uploaded again),
            // or marked as corrected by hand there (main=1).
            "/api/carnet/metajour" -> {
                val c = carnet ?: return JSONObject().put("ok", false)
                val t = q["t"]?.toLongOrNull() ?: return JSONObject().put("ok", false)
                if (q["main"] == "1") return if (c.corrigeALaMain(t)) ok.put("dit", "noté : corrigé dans Wavelog") else JSONObject().put("ok", false)
                return ok.put("dit", kotlinx.coroutines.runBlocking { c.metAJour(t) })
            }
            "/api/carnet/profils" -> {
                // The online log's station locations, and which one each place of the log goes to (here first).
                val c = carnet ?: return JSONObject().put("ok", false)
                kotlinx.coroutines.runBlocking { c.releveProfils() }?.let { return JSONObject().put("ok", false).put("erreur", it) }
                if (c.profils.isEmpty()) return JSONObject().put("ok", false).put("erreur", "le carnet en ligne ne donne aucun profil (adresse ou clé ?)")
                return fr.f4ioz.satcombo.demo.ApiStation.profilsWavelog(c.profils, c.iciPrecis(), c.profilPourLieu(c.iciPrecis()), c.lieuxDuCarnet(),
                    { id, lieu -> c.couvre(id, lieu) }, station.settings.carnetProfil, station.settings.callsign)
            }
            "/api/carnet/profil" -> station.settings.carnetProfil = q["id"].orEmpty().trim()
            "/api/carnet/profils/cree" -> {
                val c = carnet ?: return JSONObject().put("ok", false)
                val lieux = q["lieux"].orEmpty().split('|').map { l -> l.split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet() }.filter { it.isNotEmpty() }
                if (lieux.isEmpty()) return JSONObject().put("ok", false).put("erreur", "aucun lieu")
                return ok.put("dit", kotlinx.coroutines.runBlocking { c.creeProfils(lieux, q["dxcc"].orEmpty(), q["pays"].orEmpty(), q["cq"].orEmpty(), q["itu"].orEmpty()) })
            }
            // The TH-D72 panel: each change the operator's own; reading never changes the rig.
            "/api/thd72/lire" -> station.thd72.lire()
            "/api/thd72/frequence" -> {
                val b = entier("b")?.coerceIn(0, 1) ?: return JSONObject().put("ok", false)
                val hz = fr.f4ioz.satcombo.demo.ApiQo100.mhz(q["mhz"]) ?: return JSONObject().put("ok", false).put("erreur", "une fréquence en MHz")
                station.thd72.frequence(b, hz)
            }
            "/api/thd72/pas" -> station.thd72.pas(entier("b")?.coerceIn(0, 1) ?: 0, if (q["sens"] == "-1") -1 else 1)
            "/api/thd72/puissance" -> station.thd72.puissance(entier("b")?.coerceIn(0, 1) ?: 0, (entier("p") ?: 0).coerceIn(0, 2))
            "/api/thd72/bandetx" -> station.thd72.setBandeTx((entier("b") ?: 0).coerceIn(0, 1))
            "/api/kiss/connecter" -> {
                val k = kiss ?: return JSONObject().put("ok", false)
                kotlinx.coroutines.runBlocking { k.connecte(entier("port") ?: -1, entier("vitesse") ?: 9600, q["lignes"] == "1") }
                    ?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/kiss/deconnecter" -> kiss?.deconnecte()
            "/api/kiss/reglage" -> {
                val st = station.settings
                // No ISS beacon and no lasting position choice here: an old stored setting is ignored.
                entier("ssid")?.let { st.aprsSsid = it.coerceIn(0, 15) }
                kiss?.let { k -> if (q["travail"] != null || q["doppler"] != null) kotlinx.coroutines.runBlocking { k.regle(q["travail"], q["doppler"]?.let { it == "1" }) } }
            }
            "/api/son/carte" -> {
                val s = son ?: return JSONObject().put("ok", false)
                val nom = q["nom"].orEmpty()
                if (nom.isBlank()) { s.arreteEnregistrement(); s.son.arrete(); s.carte = "" }
                else if (s.son.demarre(nom)) { s.carte = nom; s.memoriseSourceSatellite(nom) }
                else return JSONObject().put("ok", false).put("erreur", s.son.etat.value.erreur)
            }
            // Réglages › Poste › Son du poste, « Libérer la carte son »: the decoders' capture stopped and the rig's warm output line closed,
            // so another program can take the USB card. Refused while something is on the air (the card carries it).
            "/api/son/libere" -> {
                if (emetQuelqueChose()) return JSONObject().put("ok", false).put("erreur", "émission en cours : la carte sert à l'émission")
                son?.let { prendSource(it, "") }
                // FT8's own hold on the rig's card (source « Son du poste ») let go too.
                son?.sourceFt8?.libere()
                emissionPoste?.libereSortie()
            }
            // The header's « Son »: what feeds the decoders, in one gesture (receive only).
            "/api/son/source" -> {
                val s = son ?: return JSONObject().put("ok", false)
                prendSource(s, q["nom"].orEmpty())?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/son/enregistrer" -> {
                val s = son ?: return JSONObject().put("ok", false)
                // Asked with nothing feeding: the card it needs started first (receive only).
                if (q["on"] == "1") (s.assureSource() ?: s.demarreEnregistrement())?.let { return JSONObject().put("ok", false).put("erreur", it) }
                else s.arreteEnregistrement()
            }
            "/api/passage/preparer" -> {
                val s = son ?: return JSONObject().put("ok", false)
                return preparePassage(s, q["enregistrer"] != "0")
            }
            "/api/ft8" -> {
                // The stations waited for: settings, kept even without a sound card.
                q["guettees"]?.let { return JSONObject().put("ok", true).put("guettees", JSONArray(fr.f4ioz.satcombo.domain.Ft8Veille.ecrit(station.stockage, it))) }
                val son = son ?: return JSONObject().put("ok", false)
                val f = son.ft8
                when {
                    q["vide"] == "1" -> f.vide()
                    q["tranches"] != null -> f.enregistreTranches = q["tranches"] == "1"
                    q["deux"] != null -> f.deuxModes = q["deux"] == "1"
                    // Where FT8/FT4 takes its sound (« auto », « sdr », « poste »), apart from SSTV and QO-100: the receiver is never retuned by it.
                    q["source"] != null -> {
                        if (q["source"] !in fr.f4ioz.satcombo.domain.SourceFt8.CHOIX) return JSONObject().put("ok", false).put("erreur", "source inconnue")
                        son.sourceFt8.choix = q["source"]!!
                        return JSONObject().put("ok", true).put("source", son.sourceFt8.json())
                    }
                    // « Caler »: the slots cut later by the lateness read in the stations' DT (auto), a value in ms, or 0 to take it off.
                    q["calage"] != null -> {
                        val v = q["calage"]!!
                        if (v == "auto") {
                            val m = f.calageMesureMs() ?: return JSONObject().put("ok", false).put("erreur", "pas assez de décodages récents, ou les stations ne s'accordent pas (≥ 6 décodages d'au moins 2 tranches)")
                            f.calageMs = f.calageMs + m
                        } else f.calageMs = v.toLongOrNull() ?: 0L
                    }
                    // Nothing feeding: the card it needs started first (receive only), else why not.
                    // FT4/FT8 activated: one module at a time on the rig (the CW decoder stopped), the rig's mode follows. Never while keyed.
                    q["on"] == "1" -> {
                        refusBascule()?.let { return JSONObject().put("ok", false).put("erreur", it) }
                        // « Auto » only: a source of its own (the receiver, the rig's card opened for FT8) starts no card for the others.
                        if (son.sourceFt8.choix == fr.f4ioz.satcombo.domain.SourceFt8.AUTO) son.assureSource()?.let { return JSONObject().put("ok", false).put("erreur", it) }
                        f.demarre(q["mode"] ?: f.mode); station.ft8ChoisiParLOperateur(f.mode, arreteIncompatibles(son, fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.FT))
                        runCatching { son.sourceFt8.tic() }
                    }
                    // FT4/FT8 stopped by the operator: back to the transponder followed before its preset (module-frequence-popup).
                    q["on"] == "0" -> { val etait = f.enMarche; f.arrete(); if (etait) station.ft8ArreteParLOperateur(f.mode) }
                    q["mode"] != null -> {
                        refusBascule()?.let { return JSONObject().put("ok", false).put("erreur", it) }
                        if (f.enMarche) f.demarre(q["mode"]!!) else f.demarre(q["mode"]!!).also { f.arrete() }
                        station.ft8ChoisiParLOperateur(f.mode, arreteIncompatibles(son, fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.FT), ecoute = f.enMarche)
                    }
                }
            }
            "/api/son/options" -> {
                val s = son ?: return JSONObject().put("ok", false)
                q["auto"]?.let { s.enregAuto = it == "1" }
                q["coupe"]?.let { s.coupeLos = it == "1" }
                q["sstv"]?.let { s.sstvActif = it == "1" }
                q["alerteMuette"]?.let { s.alerteMuette = it == "1" }
                // « Direct (sans satellite) »: the APRS decoder switched on is the APRS module activated — one module at a time on the
                // rig (CW and FT4/FT8 stopped), the rig's mode follows (FM). Never while keyed.
                val aprsDirect = q["aprs"] == "1" && !s.aprsActif && station.etat.value.direct
                if (aprsDirect) refusBascule()?.let { return JSONObject().put("ok", false).put("erreur", it) }
                q["aprs"]?.let { s.aprsActif = it == "1" }
                if (aprsDirect) station.moduleDirectParLOperateur(fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.APRS,
                    arreteIncompatibles(s, fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur.APRS))
                // A decoder switched on: its sound started when a card is known (else its card says why).
                if (q["sstv"] == "1" || q["aprs"] == "1") s.assureSource()
            }
            // SSTV, as the phone's controls: source, forced mode, continuous, cleaning; start by hand, end.
            "/api/sstv/reglage" -> {
                val x = son?.sstv ?: return JSONObject().put("ok", false)
                q["source"]?.let { if (it in SstvPc.SOURCES) { x.source = it; x.gesteQo100 = false } else return JSONObject().put("ok", false).put("erreur", "source inconnue") }
                // A card chosen right here: the Sound tab's card, started (receive only).
                q["carte"]?.takeIf { it.isNotBlank() }?.let { nom ->
                    if (son.son.appareils().none { it.nom == nom }) return JSONObject().put("ok", false).put("erreur", "carte son introuvable : $nom")
                    son.prendCarte(nom)?.let { return JSONObject().put("ok", false).put("erreur", it) }
                }
                // « Auto » with nothing feeding: the rig's own card, when the rig is in CAT.
                if (q["source"] == SstvPc.AUTO && !son.son.etat.value.actif && son.catConnecte())
                    son.carteDuPoste()?.let { son.prendCarte(it) }
                q["force"]?.let { x.force = fr.f4ioz.satcombo.sstv.SstvMode.byName(it) }
                q["continu"]?.let { x.continu = it == "1" }
                q["nettoyage"]?.let { x.nettoyage = it == "1" }
                q["visCorrection"]?.let { x.visCorrection = it == "1" }
                q["afc"]?.let { x.afc = it == "1" }
                q["large"]?.let { v -> son.rechercheLarge?.actif = v == "1" }
                q["largeHz"]?.toIntOrNull()?.let { v -> son.rechercheLarge?.largeurHz = v }
                q["largeAuto"]?.let { v -> son.rechercheLarge?.auto = v == "1" }
                q["largePrise"]?.let { v -> son.rechercheLarge?.priseEnRoute = v == "1" }
                q["actif"]?.let { son.sstvActif = it == "1" }
                if (q["actif"] == "1" && x.source != SstvPc.SDR) son.assureSource()
            }
            // « SSTV QO-100 »: the cockpit's reception, the pictures' dial, the decoder on the receiver's sound (receive only).
            "/api/sstv/qo100/ecoute" -> return sstvQo100.ecoute()
            "/api/sstv/qo100/garde" -> return sstvQo100.garde(if (q["defaut"] == "1") 0L else q["hz"]?.toLongOrNull())
            // « QO-100 en parallèle » switched on or off (the card's switch; the same as Réglages › SSTV). Receive only.
            "/api/sstv/qo100/parallele" -> { son?.sstvQo100?.actif = q["on"] == "1" }
            "/api/sstv/afc/zero" -> son?.sstv?.remiseAZeroAfc() ?: return JSONObject().put("ok", false)
            // « Aller écouter » the picture seen on the transponder: QO-100's dial (or the SSTV channel's) on it. Receive only.
            "/api/sstv/large/aller" -> { if (son?.rechercheLarge?.aller() != true) return JSONObject().put("ok", false).put("erreur", son?.rechercheLarge?.tenuS()?.takeIf { it > 0 }?.let { "la réception reste sur l’image où elle est allée (encore $it s au moins)" } ?: "plus rien à proposer, ou une image est en cours") }
            // « Canaux SSTV simultanés »: the setting, the ring's seconds, a channel closed, a channel's picture given to the main decoder (receive only).
            "/api/sstv/canaux/limite" -> { val c = son?.canauxSstv ?: return JSONObject().put("ok", false); q["n"]?.toIntOrNull()?.let { c.limite = it } }
            "/api/sstv/canaux/tampon" -> { val c = son?.canauxSstv ?: return JSONObject().put("ok", false); q["s"]?.toIntOrNull()?.let { c.tamponS = it } }
            "/api/sstv/canaux/diag" -> { val c = son?.canauxSstv ?: return JSONObject().put("ok", false); c.diagIq = q["on"] == "1" }
            "/api/sstv/canaux/ferme" -> { if (son?.canauxSstv?.ferme(q["id"]?.toIntOrNull() ?: 0, "fermé à la main") != true) return JSONObject().put("ok", false).put("erreur", "canal inconnu") }
            "/api/sstv/canaux/ecoute" -> {
                val c = son?.canauxSstv ?: return JSONObject().put("ok", false)
                val id = q["id"]?.toIntOrNull() ?: 0
                val (hz, mode) = c.canal(id) ?: return JSONObject().put("ok", false).put("erreur", "canal inconnu")
                // Its picture under way: the channel finishes it whole, the main decoder goes there after (never two halves).
                if (son.rechercheLarge?.allerApres(hz, mode) == true) return JSONObject().put("ok", true).put("differe", true)
                if (son.rechercheLarge?.allerSur(hz, mode) != true) return JSONObject().put("ok", false).put("erreur", "le décodeur principal reçoit une image, ou ne peut pas aller sur QO-100")
                // The main decoder has it now: never two decoders on one picture.
                c.ferme(id, "écouté par le décodeur principal")
            }
            "/api/sstv/large/retour" -> { if (son?.rechercheLarge?.retour() != true) return JSONObject().put("ok", false).put("erreur",
                son?.rechercheLarge?.tenuS()?.takeIf { it > 0 }?.let { "une image est reçue là : retour à sa fin (encore $it s au moins)" } ?: "rien à défaire") }
            "/api/sstv/caler" -> {
                // The cockpit's: on the decoder hearing QO-100 (the second one while it does).
                val x = (if (q["qo100"] == "1") son?.sstvQo100 else son?.sstv) ?: return JSONObject().put("ok", false)
                x.cale(q["mode"]?.let { fr.f4ioz.satcombo.sstv.SstvMode.byName(it) } ?: son?.sstv?.force)?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/sstv/abandon" -> son?.sstv?.abandonne() ?: return JSONObject().put("ok", false)
            "/api/sstv/redecode" -> {
                val x = son?.sstv ?: return JSONObject().put("ok", false)
                // A recording by its name, or a picture's own sound (decoded again with what its sidecar says).
                val image = q["image"]?.let { x.fichier(it) }
                val f = if (image != null) fr.f4ioz.satcombo.sstv.SstvSon.fichier(image) else son.fichierEnregistrement(q["nom"].orEmpty())
                    ?: return JSONObject().put("ok", false).put("erreur", "enregistrement introuvable")
                val origine = image?.let { im -> x.images().firstOrNull { it.fileName == im.name } }
                x.redecode(f, origine)?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/sstv/annule" -> son?.sstv?.annuleRedecodage() ?: return JSONObject().put("ok", false)
            "/api/sstv/supprime" -> {
                val x = son?.sstv ?: return JSONObject().put("ok", false)
                if (!x.supprime(q["nom"].orEmpty())) return JSONObject().put("ok", false).put("erreur", "image introuvable")
                // Its « à garder » mark goes with it (a picture of the same name received later is not kept for it).
                optionsSstv?.oublieGarde(q["nom"].orEmpty())
            }
            "/api/sstv/reunir" -> {
                // Two partial pictures that are one ([fr.f4ioz.satcombo.sstv.ReunionSstv]): ?nom= (its other half found) or ?nom=&avec=.
                val x = son?.sstv ?: return JSONObject().put("ok", false)
                val nom = q["nom"].orEmpty()
                val avec = q["avec"]?.takeIf { it.isNotEmpty() } ?: x.partenaire(nom)?.fileName
                    ?: return JSONObject().put("ok", false).put("erreur", "pas_de_partenaire")
                return x.reunit(nom, avec).fold({ JSONObject().put("ok", true).put("nom", it) }, { JSONObject().put("ok", false).put("erreur", it.message ?: it.javaClass.simpleName) })
            }
            "/api/sstv/separer" -> {
                val x = son?.sstv ?: return JSONObject().put("ok", false)
                if (!x.separe(q["nom"].orEmpty())) return JSONObject().put("ok", false).put("erreur", "image introuvable")
            }
            "/api/sstv/lecture-ia/reglage" -> {
                val o = optionsSstv?.options ?: return JSONObject().put("ok", false).put("erreur", "absent")
                q["coupe"]?.let { o.iaLecture = it != "1" }
                q["url"]?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let { o.iaLectureUrl = it }
                q["modele"]?.takeIf { it.isNotBlank() && it.length < 80 }?.let { o.iaLectureModele = it }
                return JSONObject().put("ok", true)
            }
            "/api/sstv/zone" -> return classement?.zoneDefinit { q[it].orEmpty() } ?: JSONObject().put("ok", false).put("erreur", "absent")
            "/api/sstv/zone/efface" -> return classement?.zoneEfface(q["cle"].orEmpty()) ?: JSONObject().put("ok", false).put("erreur", "absent")
            "/api/sstv/lecture-ia/historique" -> return classement?.lireHistorique() ?: JSONObject().put("ok", false).put("erreur", "absent")
            "/api/sstv/lecture-ia/oublier" -> return classement?.oubliApprentissage() ?: JSONObject().put("ok", false).put("erreur", "absent")
            "/api/sstv/diapo", "/api/sstv/groupe", "/api/sstv/relance" ->
                return classement?.action(chemin) { q[it].orEmpty() } ?: JSONObject().put("ok", false).put("erreur", "absent")
            "/api/sstv/corriger", "/api/sstv/fusionner", "/api/sstv/correction/oublier", "/api/sstv/retouche/reglage", "/api/sstv/retouche/ia" ->
                return classement?.corrections?.api?.action(chemin) { q[it].orEmpty() } ?: JSONObject().put("ok", false).put("erreur", "absent")
            "/api/sstv/satellite" -> {
                val x = son?.sstv ?: return JSONObject().put("ok", false)
                if (!x.renommeSatellite(q["nom"].orEmpty(), q["sat"].orEmpty())) return JSONObject().put("ok", false).put("erreur", "image ou nom de satellite refusé")
            }
            "/api/sstv/gif" -> {
                val x = son?.sstv ?: return JSONObject().put("ok", false)
                x.gif(q["nom"].orEmpty())?.let { return JSONObject().put("ok", false).put("erreur", it) }
            }
            "/api/rotor/reglages" -> {
                entier("maxAz")?.let { rotor.setRotorMaxAz(it) }
                entier("maxEl")?.let { rotor.setRotorMaxEl(it) }
                q["butee"]?.takeIf { it == "NORTH" || it == "SOUTH" }?.let { rotor.setRotorAzStop(it) }
                q["depuisButee"]?.let { rotor.setRotorAzFromStop(it == "1") }
                q["flip"]?.let { rotor.setRotorFlip(it == "1") }
                q["azSeul"]?.let { rotor.setRotorAzOnly(it == "1") }
                entier("parkAz")?.let { rotor.setRotorParkAz(it) }
                entier("parkEl")?.let { rotor.setRotorParkEl(it) }
                entier("minEl")?.let { rotor.setRotorMinEl(it) }
                entier("ecart")?.let { rotor.setRotorDeadband(it) }
                entier("pause")?.let { rotor.setRotorPauseMs(it) }
                entier("avantAos")?.let { rotor.setRotorPreAos(it) }
                q["zones"]?.let { rotor.setRotorZones(it) }
            }
            "/api/rotor/aller" -> {
                astre.arrete()
                entier("az")?.let { rotor.setRotorManualAz(it) }
                entier("el")?.let { rotor.setRotorManualEl(it) }
                rotor.rotorGotoManual()
            }
            else -> return JSONObject().put("ok", false).put("erreur", "inconnu : $chemin")
        }
        return ok
    }

    /**
     * DATV transmission's sources: the folder browser (read only), the files
     * sent from the page, the overlay's settings and the preview (one frame
     * made by ffmpeg, nothing transmitted).
     */
    private fun sourcesDatv(r: RequeteHttp.Requete, c: Socket, chemin: String, q: Map<String, String>, sortie: OutputStream) {
        val json = "application/json; charset=utf-8"
        fun repond(o: JSONObject) = envoie(sortie, "200 OK", json, o.toString().toByteArray())
        val absent = JSONObject().put("ok", false).put("erreur", "émission DATV indisponible")
        val f = fichiersDatv
        val e = emission
        val post = r.methode == "POST"
        when {
            chemin == "/api/datv/sources/liste" -> repond(f?.liste(q["d"].orEmpty(), q["type"].orEmpty()) ?: absent)
            chemin == "/api/datv/sources/envois" -> repond(f?.envoisJson() ?: absent)
            chemin == "/api/datv/sources/vignette.jpg" -> {
                val b = f?.vignette(q["p"].orEmpty())
                if (b == null) envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", "pas de vignette".toByteArray())
                else envoie(sortie, "200 OK", "image/jpeg", b)
            }
            post && chemin == "/api/datv/sources/envoi" -> {
                if (f == null) return repond(absent)
                val res = f.recoit(q["nom"].orEmpty(), r.longueur, Borne(c.getInputStream(), r.longueur))
                repond(res.fold({ JSONObject().put("ok", true).put("chemin", it.path).put("nom", it.name) },
                    { JSONObject().put("ok", false).put("erreur", it.message ?: "envoi refusé") }))
            }
            post && chemin == "/api/datv/sources/supprime" -> repond(if (f != null && f.supprime(q["nom"].orEmpty())) JSONObject().put("ok", true)
                else JSONObject().put("ok", false).put("erreur", "fichier introuvable"))
            chemin == "/api/datv/emission/incrustation" -> {
                val i = e?.incrustation ?: return repond(absent)
                if (post) i.regle(q)
                repond(i.json())
            }
            post && chemin == "/api/datv/emission/apercu" -> {
                if (e == null) return repond(absent)
                val err = e.apercu()
                repond(if (err == null) JSONObject().put("ok", true).put("t", System.currentTimeMillis()) else JSONObject().put("ok", false).put("erreur", err))
            }
            chemin == "/api/datv/emission/apercu.jpg" -> {
                val a = e?.fichierApercu
                if (a == null || !a.isFile) envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", "pas d'aperçu".toByteArray())
                else envoie(sortie, "200 OK", "image/jpeg", a.readBytes())
            }
            else -> envoie(sortie, "404 Not Found", json, "{\"ok\":false}".toByteArray())
        }
    }

    /** A file as it is on disk, by parts when the browser asks (a sound it seeks in). */
    /** « Phonie → texte »: its state and overs, its settings, the day's transcript to download. */
    /** The station card received on DATV, with where it is from us and whether it is in the log. */
    /** The reception report the chat's habit writes, for what is received now ("" when nothing is locked). */
    private fun rapportDatv(): String {
        val d = datv ?: return ""
        val e = d.etat
        if (!e.actif || !e.verrouille) return ""
        val marge = d.qualite()?.opt("marge")?.let { (it as? Number)?.toDouble() }
        return fr.f4ioz.satcombo.datv.ChatLarge.rapport(large?.nomRecu() ?: e.service, marge, e.merDb, d.reglage.debitAccroche(e.srTrouveKs), d.reglage.cielKhz)
    }

    /**
     * The DATV station's callsigns, best first ([fr.f4ioz.satcombo.datv.QrzDatv.candidats]): the card's, the
     * service name's, the one of the signal selected on the wide band spectrum, those the picture's reading
     * confirmed; and the selected one as the list writes it (empty when none).
     */
    fun indicatifsDatv(d: DatvPc): Pair<List<String>, String> {
        val t = textesDatv
        val carteActuelle = d.carte.carte?.takeIf { d.carte.carteMs >= d.verrouDepuisMs }?.indicatif.orEmpty()
        val sel = large?.indicatifSelection().orEmpty()
        val l = fr.f4ioz.satcombo.datv.QrzDatv.candidats(carteActuelle, d.etat.service,
            if (t != null && t.ocr) t.confirmes().filter { it.dernierMs >= d.verrouDepuisMs }.map { it.indicatif } else emptyList(), spectre = sel)
        return l to fr.f4ioz.satcombo.datv.QrzDatv.parmi(l, sel)
    }

    private fun carteDatv(d: DatvPc): JSONObject = d.carte.json(System.currentTimeMillis(), station.etat.value.observateur,
        { c -> carnet?.historique(c)?.size ?: 0 }, d.reglage.cielKhz, d.verrouDepuisMs)

    private fun phonie(r: RequeteHttp.Requete, chemin: String, q: Map<String, String>, sortie: OutputStream, p: PhoniePc) {
        val json = "application/json; charset=utf-8"
        if (chemin == "/api/phonie/parole" || chemin.startsWith("/api/phonie/parole/")) {
            val pa = parole ?: return envoie(sortie, "200 OK", json, JSONObject().put("present", false).toString().toByteArray())
            if (r.methode == "POST") {
                val res = runCatching { pa.action(q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
                return envoie(sortie, "200 OK", json, res.toString().toByteArray())
            }
            when (chemin) {
                "/api/phonie/parole" -> envoie(sortie, "200 OK", json, pa.json().toString().toByteArray())
                "/api/phonie/parole/installation" -> envoie(sortie, "200 OK", json, pa.jsonInstall().toString().toByteArray())
                "/api/phonie/parole/son" -> {
                    val w = q["seq"]?.toLongOrNull()?.let { pa.son(it) } ?: return envoie(sortie, "404 Not Found", "text/plain", ByteArray(0))
                    envoie(sortie, "200 OK", "audio/wav", w)
                }
                else -> envoie(sortie, "404 Not Found", "text/plain", ByteArray(0))
            }
            return
        }
        if (r.methode == "POST") {
            val res = runCatching { p.action(chemin, q) }.getOrElse { JSONObject().put("ok", false).put("erreur", it.message ?: "erreur") }
            envoie(sortie, "200 OK", json, res.toString().toByteArray()); return
        }
        when (chemin) {
            "/api/phonie" -> envoie(sortie, "200 OK", json, p.json(q["depuis"]?.toLongOrNull() ?: 0L).toString().toByteArray())
            "/api/phonie/moteur" -> envoie(sortie, "200 OK", json, p.jsonMoteur().toString().toByteArray())
            "/api/phonie/jours" -> envoie(sortie, "200 OK", json, JSONObject().put("jours", JSONArray(p.jours())).toString().toByteArray())
            "/phonie/journal" -> {
                val rien = "rien de transcrit ce jour".toByteArray()
                val jour = q["jour"].orEmpty().takeIf { Regex("\\d{4}-\\d{2}-\\d{2}").matches(it) } ?: p.jours().firstOrNull()
                    ?: return envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", rien)
                if (q["format"] == "jsonl") {
                    val f = java.io.File(p.fichierJour(0L).parentFile, "$jour.jsonl")
                    if (!f.isFile) return envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", rien)
                    envoieFichier(sortie, r, f, "application/x-ndjson", "Content-Disposition: attachment; filename=\"SatMe_phonie_$jour.jsonl\"\r\n")
                } else {
                    val t = p.texteJour(jour) ?: return envoie(sortie, "404 Not Found", "text/plain; charset=utf-8", rien)
                    envoie(sortie, "200 OK", "text/plain; charset=utf-8", t.toByteArray(Charsets.UTF_8), "Content-Disposition: attachment; filename=\"SatMe_phonie_$jour.txt\"\r\n")
                }
            }
            else -> envoie(sortie, "404 Not Found", "text/plain", ByteArray(0))
        }
    }

    private fun envoieFichier(s: OutputStream, r: RequeteHttp.Requete, f: java.io.File, typeDonne: String? = null, entetes: String = "") {
        val type = typeDonne ?: when {
            f.name.endsWith(".png") -> "image/png"
            f.name.endsWith(".wav") -> "audio/wav"
            f.name.endsWith(".mp3") -> "audio/mpeg"
            f.name.endsWith(".gif") -> "image/gif"
            else -> "application/octet-stream"
        }
        val taille = f.length()
        val p = RequeteHttp.plage(r.plage, taille)
        val de = p?.first ?: 0L
        val n = if (p != null) p.last - p.first + 1 else taille
        s.write((("HTTP/1.1 " + (if (p != null) "206 Partial Content" else "200 OK")) + "\r\nContent-Type: $type\r\n" +
            "Content-Length: $n\r\nAccept-Ranges: bytes\r\n" + entetes +
            (if (p != null) "Content-Range: bytes ${p.first}-${p.last}/$taille\r\n" else "") +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
        java.io.RandomAccessFile(f, "r").use { raf ->
            raf.seek(de)
            val buf = ByteArray(64 * 1024)
            var reste = n
            while (reste > 0) {
                val k = raf.read(buf, 0, minOf(buf.size.toLong(), reste).toInt())
                if (k <= 0) break
                s.write(buf, 0, k); reste -= k
            }
        }
        s.flush()
    }

    private fun parametres(qs: String): Map<String, String> =
        qs.split('&').filter { '=' in it }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }

    private fun envoie(s: OutputStream, statut: String, type: String, corps0: ByteArray, entetes: String = "") {
        // The demonstration's band on every page.
        // The demonstration's band, and the full remote control's (shown only while it is on), on every page.
        val corps = if (!type.startsWith("text/html")) corps0
            else PriseEnMainPc.bandeau(if (ModeDemo.actif) ModeDemo.bandeau(corps0) else corps0)
        s.write(("HTTP/1.1 $statut\r\nContent-Type: $type\r\nContent-Length: ${corps.size}\r\n" + entetes +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
        s.write(corps)
        s.flush()
    }
}

/** The station as the page reads it. */
object JsonPc {
    /** The joined SatMe-Node's boards and roles as last read (set by Main), for the Montage's proposals. */
    @Volatile var noeudMateriel: () -> JSONObject? = { null }
    fun bilanTelephone(b: TelephonePc.Bilan?): JSONObject =
        if (b == null) JSONObject().put("ok", false).put("erreur", "fichier illisible ou trop gros")
        else JSONObject().put("ok", b.erreur.isEmpty()).put("erreur", b.erreur).put("sat", b.satellite).put("de", b.debutMs)
            .put("images", b.images).put("sons", b.sons).put("contacts", b.contacts).put("dejaLa", b.contactsDejaLa)
                .put("marques", JSONArray(b.marques))

    /** METEOR: the receiver, the next pass, the pictures. */
    fun meteor(d: SdrPc): JSONObject {
        val m = d.meteor ?: return JSONObject().put("absent", true)
        val e = m.recepteur.etat
        val st = d.station
        val r = fr.f4ioz.satcombo.demo.ApiMeteor.Recepteur(e.actif, e.source, e.satellite, e.qualiteDb, e.verrou, e.trames, e.tramesRatees,
            e.lignes, e.canaux, e.frequenceHz, e.perdus, e.progression, e.fichier ?: "", e.erreur ?: "", e.apercus)
        return fr.f4ioz.satcombo.demo.ApiMeteor.json(r, st.settings.meteorAuto, st.settings.meteorCotes, d.etat.value.actif, d.etat.value.erreur,
            st.estMeteor(), m.dernier ?: "", st.prochainPassageMeteor(48), m.images())
    }

    /** The radiosondes: the dongle on them, the decoder, the sites around, the flight. */
    fun sondes(d: SdrPc): JSONObject {
        val st = d.station.settings
        val e = d.sondes.etat
        val r = fr.f4ioz.satcombo.demo.ApiSondes.Recepteur(d.pourSonde && d.etat.value.actif, d.etat.value.actif && !d.pourSonde,
            d.etat.value.erreur, st.sondeFreqHz, d.etat.value.decalageHz, d.etat.value.niveauDb.toDouble(), st.sondeModel, d.recentreAuto,
            e.trames, e.rejetees, e.excursion, e.serie, e.type)
        return fr.f4ioz.satcombo.demo.ApiSondes.json(r, e.derniere, d.sondes.vol, d.station.etat.value.observateur, d.sondes.journaux())
    }

    /** The dongle's sound cleaning. */
    fun nettoyage(d: SdrPc): JSONObject = fr.f4ioz.satcombo.demo.ApiSdr.nettoyage(d.modeNettoyage(), d.nettoyages, d.notchesVus, d.tauxBlanc)

    /** The Signal Hound BB60: its settings, what « Détecter » read, and while it receives its live diagnostics. */
    fun bb60(d: SdrPc): JSONObject {
        val r = d.reglagesBb60
        val i = d.infoBb60
        val o = JSONObject().put("biblio", d.bb60Biblio).put("serie", d.bb60Serie).put("ref", Math.round(r.referenceDbm))
            .put("gain", r.gain).put("atten", r.attenuation).put("lu", i.lu).put("message", i.message).put("libelle", i.libelle).put("version", i.versionApi)
        val diag = { g: fr.f4ioz.satcombo.sdr.Bb60Sdr.Diagnostic? -> g?.let { JSONObject().put("temperature", Math.round(it.temperatureC * 10) / 10.0)
            .put("tension", Math.round(it.tensionV * 100) / 100.0).put("courant", Math.round(it.courantA * 100) / 100.0) } ?: JSONObject.NULL }
        o.put("diag", diag(i.diagnostic))
        d.bb60?.let { s ->
            val p = s.plan
            o.put("libelle", s.appareil.libelle).put("version", s.appareil.versionApi).put("diag", diag(s.diagnostic))
                .put("flux", JSONObject().put("decimation", p?.decimation ?: 0).put("debitApi", s.debitApi).put("bandeApi", s.bandeApi)
                    .put("sortie", p?.sortieHz ?: 0.0).put("pertesApi", s.pertesApi).put("pertesIci", s.pertesIci)
                    .put("saturations", s.saturations).put("reprises", s.reprises).put("horodatage", s.horodatageNs / 1_000_000L))
        }
        return o
    }

    /** The dongle: its state and its settings. */
    fun sdr(d: SdrPc): JSONObject {
        val e = d.etat.value
        val st = d.station.settings
        return JSONObject().put("actif", e.actif).put("statut", e.statut).put("erreur", e.erreur).put("tuner", e.tuner)
            .put("ciel", e.cielHz).put("repos", e.reposHz).put("pll", e.pllHz).put("fine", e.fineHz).put("decalage", e.decalageHz)
            .put("niveau", Math.round(e.niveauDb * 10) / 10.0).put("saturation", e.saturation.toDouble()).put("debit", e.debitKo).put("perdus", e.perdus)
            .put("satellite", e.satellite).put("datvTient", d.datvTient ?: "")
            .put("gain", st.sdrGainTenthDb).put("agc", st.sdrAgc).put("ppm", st.sdrPpm).put("mode", d.modeChoisi).put("bw", st.sdrBandwidthHz)
            .put("squelch", st.sdrSquelchDb).put("son", st.sdrAudio).put("deemph", st.sdrDeemph).put("doppler", st.sdrDopplerTrack)
            // CTCSS: the tone heard in NFM (receive only), and the tone squelch chosen (0: off).
            .put("ctcss", JSONObject().put("hz", e.ctcssHz).put("confiance", Math.round(e.ctcssConfiance * 100) / 100.0).put("dev", e.ctcssDevHz))
            .put("tonSq", st.sdrSilencieuxTon / 10.0).put("tonFerme", e.tonFerme)
            .put("suit", d.suitSatellite).put("manuelle", d.manuelleHz).put("hote", d.hote).put("port", d.port).put("lance", d.lance).put("bias", d.biasTee)
            .put("recepteur", d.recepteur).put("plutoHote", d.plutoHote).put("plutoPort", d.plutoPort)
            // The rig's IF (« IC-9700 FI »): its transport and the half-span usable; « recentrer le poste ».
            .put("fiRecentre", d.recentrePoste)
            .put("fi", d.fiPoste?.let { f -> JSONObject().put("transport", f.transport).put("demiHz", Math.round(f.plan.demiUtileHz)) } ?: JSONObject.NULL)
            .put("bladerfOutil", d.bladerfOutil).put("bladerfProgramme", d.programmeBladerf() ?: "").put("bladerfConseil", d.conseilBladerf())
            .put("bladerf", d.infoBladerf.let { i -> JSONObject().put("lu", i.lu).put("message", i.message).put("libelle", i.carte?.libelle ?: "") })
            .put("bb60", bb60(d))
            // Fine tuning, the phone's settings: the magnifier, the vernier, the voice netting.
            .put("modeEff", d.modeEffectif()).put("loupe", st.sdrLoupe).put("loupeSpan", st.sdrLoupeSpanHz)
            .put("vernier", st.sdrVernier).put("ratio", st.sdrVernierHzParCm).put("calageVoix", st.sdrCalageVoix)
            // No hardware: the recording played (its transport), the generator's signals and where to hear each.
            .put("fichierIq", java.io.File(d.fichierIq).name).put("fictif", d.fictif)
            .put("lecture", d.lecture?.let { l ->
                JSONObject().put("nom", l.donnees.name).put("pos", Math.round(l.positionS * 10) / 10.0).put("duree", Math.round(l.dureeS * 10) / 10.0)
                    .put("vitesse", l.vitesse).put("pause", l.enPause).put("boucle", l.boucle).put("cale", l.caleTranches)
                    .put("moment", l.momentMs() ?: 0L).put("debit", l.debit).put("essai", l.meta.essai)
                    .put("attente", if (l.attenteJusqua > 0) maxOf(0L, l.attenteJusqua - System.currentTimeMillis()) / 1000.0 else 0.0)
            } ?: JSONObject.NULL)
            .put("generateur", d.reglagesGenerateur.let { g ->
                g.plat().put("ecoutes", JSONArray(fr.f4ioz.satcombo.sdr.GenerateurIq.ecoutes(g).map {
                    JSONObject().put("cle", it.cle).put("nom", it.nom).put("mode", it.mode).put("hz", it.decalageHz).put("bw", it.largeurHz) }))
                    .put("modesSstv", JSONArray(fr.f4ioz.satcombo.sstv.SstvMode.ALL.map { it.name }))
            })
    }

    /**
     * The last spectrum, [n] values (dB, the strongest of the bins each one
     * covers) over [span] Hz around the Doppler target — the signal stays in
     * the middle while the satellite passes. Null values before the first.
     */
    fun spectre(d: SdrPc, span: Int, n: Int, autourEcoute: Boolean = false, dx: Int = 0): JSONObject {
        val sp = d.spectre ?: return JSONObject().put("trames", 0)
        val e = d.etat.value
        // The magnifier: around where we listen (the offset in), not around the Doppler target;
        // [dx]: the view panned, within what the receiver sees.
        val k = if (autourEcoute) 0 else fr.f4ioz.satcombo.demo.ApiSdr.decalageVue(span, dx)
        val centre = e.fineHz.toDouble() + (if (autourEcoute) e.decalageHz else 0) + k
        return fr.f4ioz.satcombo.demo.ApiSdr.spectre(sp, Dsp.RTL_RATE.toDouble() / Dsp.DECIM_1 / sp.size, centre, span, n, d.trames.toLong(), e.pllHz).put("dx", k)
    }

    /** QO-100: the pilot's state, the dish and the Sun; with [plan], the band plan and the presets (they never change). */
    fun qo100(st: StationPc, plan: Boolean, gammeCle: LongRange? = null): JSONObject {
        // The tab opened: what is stored read again (the Station tab sets the same calibration).
        if (plan) st.qo100.ouvre()
        val e = st.qo100.etat.value
        return ApiQo100.etat(e, st.etat.value.catConnecte, st.versCle(e.descenteHz + e.calageHz),
            st.cielQo100()?.let { k -> ApiQo100.Ciel(k.pointage, k.soleilAzimutMs, k.transits) }, st.etat.value.observateur != null, plan,
            gammeCle ?: ApiQo100.GAMME_CLE)
    }

    /**
     * What the rig is sent through the converter table: for each side the
     * sky, the IF actually sent and its line, or why nothing is sent ([avert]
     * when the CAT is connected: the status bar's warning).
     */
    fun conversionCat(st: StationPc, dl: Long?, ul: Long?, catDl: Long?, catUl: Long?, connecte: Boolean): JSONObject {
        val q = st.qo100.etat.value
        val cielDl = if (q.auPoste) q.descenteHz + q.calageHz else catDl ?: dl
        val cielUl = if (q.auPoste) q.monteeHz else catUl ?: ul
        val o = JSONObject()
        val refus = mutableListOf<String>()
        fun cote(k: String, ciel: Long?, u: UsageConversion) {
            if (ciel == null || ciel <= 0L) return
            val f = st.fiCat(ciel, u)
            o.put(k, JSONObject().put("ciel", f.cielHz).put("fi", f.fiHz).put("bande", f.bande ?: JSONObject.NULL).put("refus", f.refus ?: JSONObject.NULL))
            f.refus?.let { refus += it }
        }
        cote("dl", cielDl, UsageConversion.CAT_RX)
        cote("ul", cielUl, UsageConversion.CAT_TX)
        if (connecte && refus.isNotEmpty()) o.put("avert", refus.joinToString(" · "))
        return o
    }

    /** The converter table for the page: its lines, each one's IF window and problem, and what each device gets now. */
    fun tableConversion(st: StationPc, sdr: SdrPc?): JSONObject {
        val t = st.bandes()
        val a = JSONArray(t.map { b ->
            JSONObject().put("nom", b.nom).put("bas", b.basHz).put("haut", b.hautHz).put("ol", b.olHz).put("inv", b.inverse)
                .put("sdr", b.sdr).put("catRx", b.catRx).put("catTx", b.catTx).put("actif", b.actif).put("chaine", b.chaine)
                .put("probleme", b.probleme() ?: JSONObject.NULL)
                .put("fiBas", b.fenetreFi().first).put("fiHaut", b.fenetreFi().last)
        })
        val o = JSONObject().put("bandes", a).put("max", TableConversion.MAX_LIGNES)
            .put("presets", JSONArray(TableConversion.PRESETS.map { JSONObject().put("nom", it.nom) }))
        sdr?.let { d -> val e = d.etat.value
            if (e.actif && e.pllHz > 0) o.put("cle", JSONObject().put("ciel", d.cielDePll(e.pllHz)).put("fi", e.pllHz)) }
        return o
    }

    fun etat(st: StationPc, carnet: CarnetPc? = null): JSONObject {
        // The attempts finished, read before the states: a state never older than the attempt it is said to end.
        val essaiCat = st.essaiCatFini
        val essaiRotor = st.stationRotor.essaiConnexionFini
        val e = st.etat.value
        val r = st.stationRotor.etat.value
        val c = st.stationCat.etat.value
        val (dl, ul) = st.frequencesDuCiel()
        val o = JSONObject()
            .put("maintenant", e.maintenant)
            .put("locator", e.locator).put("indicatif", e.indicatif)
            .put("observateur", e.observateur?.let { JSONObject().put("lat", it.latDeg).put("lon", it.lonDeg) } ?: JSONObject.NULL)
            .put("catalogue", e.catalogue).put("nbSatellites", e.satellites.size)
            .put("calcul", e.calculEnCours)
        e.suivi?.let { s -> o.put("suivi", JSONObject().put("nom", s.name).put("catnum", s.catalogNumber)
            .put("fav", s.catalogNumber in e.favoris)
            .put("amsat", st.statutAmsat(s.name)?.let { r -> JSONObject().put("statut", r.recent.name).put("mode", r.mode).put("actifs", r.activeReports) } ?: JSONObject.NULL)) }
        e.position?.let { p -> o.put("position", fr.f4ioz.satcombo.demo.ApiStation.position(p)) }
        e.passage?.let { p -> o.put("passage", passage(p)) }
        o.put("arc", JSONArray(e.arc.map { JSONArray().put(it.first).put(it.second) }))
        o.put("emetteurs", fr.f4ioz.satcombo.demo.ApiStation.emetteurs(e.emetteurs))
        o.put("emetteur", e.emetteur)
        o.put("reglageSat", JSONObject().put("calib", e.calibHz).put("tx", e.txShiftHz)
            .put("refCalib", e.refCalibHz ?: JSONObject.NULL).put("refTx", e.refTxHz ?: JSONObject.NULL))
        o.put("passagesSuivi", JSONArray(e.passagesSuivi.map { passage(it, st) }))
        o.put("agendaSuivi", e.agendaSuivi).put("entreRien", e.entreRien)
        o.put("agenda", fr.f4ioz.satcombo.demo.ApiCalculs.agendaJson(e.agenda, e.maintenant))
        o.put("repos", e.repos ?: JSONObject.NULL)
        // What SatMe-PC last did to the rig (a module started or stopped), for the page's short notice.
        o.put("avisPoste", JSONObject().put("duree", st.dureeAvisPosteS).put("n", st.avisPoste?.n ?: 0L).also { a -> st.avisPoste?.let { v ->
            a.put("titre", v.titre).put("texte", v.texte).put("alerte", v.alerte).put("ageMs", System.currentTimeMillis() - v.ms)
                .put("ms", fr.f4ioz.satcombo.station.ModuleFrequence.dureeMs(st.dureeAvisPosteS, v.alerte)) } })
        o.put("bande", fr.f4ioz.satcombo.demo.ApiStation.bande(st.emetteurChoisi(), e.emetteurs, e.repos) ?: JSONObject.NULL)
        o.put("ciel", JSONObject().put("dl", dl ?: JSONObject.NULL).put("ul", ul ?: JSONObject.NULL))
        o.put("amsatAuto", st.settings.amsatAuto).put("amsatEtat", st.pushAmsat.etat)
        // QO-100's converters as the station chain reads them (the Montage tab): the table's lines for its beacon and uplink.
        val bandes = st.bandes()
        val rx = TableConversion.bande(bandes, Convertisseur.BALISE_MEDIANE_HZ, UsageConversion.SDR)
            ?: TableConversion.bande(bandes, Convertisseur.BALISE_MEDIANE_HZ, UsageConversion.CAT_RX)
        val tx = TableConversion.bande(bandes, TableConversion.QO100_UL_BAS + 50_000L, UsageConversion.CAT_TX)
        o.put("convertisseurs", JSONObject()
            .put("rxOl", rx?.olHz ?: 0).put("rxInv", rx?.inverse == true)
            .put("txOl", tx?.olHz ?: 0).put("txInv", tx?.inverse == true))
        o.put("conversion", conversionCat(st, dl, ul, c.descenteHz, c.monteeHz, e.catConnecte))
        o.put("cat", fr.f4ioz.satcombo.demo.ApiStation.cat(c, e.catModele, st.settings.civUsbIndex, e.catConnecte, e.catSimule, e.catStatut, e.maintienDoppler, e.catMuet, e.catLiaison).put("direct", e.direct)
            .put("essaiFini", essaiCat)
            .put("puissance", st.garde.json().put("ramener", st.ramenerMsg)))
        o.put("rotor", fr.f4ioz.satcombo.demo.ApiStation.rotor(r).put("essaiFini", essaiRotor))
        // The log's pass: the skeds announced for the pass under way or next, the contacts of the one under way
        // (or of the one just over, an hour after it).
        val s = e.suivi
        val p = e.passage
        if (s != null && p != null) {
            val maintenant = e.maintenant.takeIf { it > 0L } ?: System.currentTimeMillis()
            val c = if (p.aosEpochMs <= maintenant) p else e.dernierPassage?.takeIf { it.losEpochMs > maintenant - 3_600_000L } ?: p
            val contacts = fr.f4ioz.satcombo.domain.SkedsPassage.contacts(carnet?.contacts().orEmpty(), s.catalogNumber, s.name, c.aosEpochMs, c.losEpochMs)
            o.put("passageCarnet", fr.f4ioz.satcombo.demo.ApiStation.passageCarnet(p.aosEpochMs, p.losEpochMs, st.skedsDu(p),
                c.aosEpochMs, c.losEpochMs, contacts))
        }
        o.put("skedsOn", st.settings.skedsEnabled)
        // Facile › Station: what the next start opens again (the adapter, not its number), and where each reconnection stands.
        fun reco(m: fr.f4ioz.satcombo.domain.MemoireLiaison.Poste?, x: fr.f4ioz.satcombo.domain.MemoireLiaison.Etat) = JSONObject()
            .put("memo", m?.let { JSONObject().put("modele", it.modele).put("cle", it.cle).put("port", it.port) } ?: JSONObject.NULL)
            .put("etat", x.etat).put("texte", x.texte).put("essai", x.essai).put("sur", x.sur)
        o.put("reco", JSONObject().put("auto", st.reconnexionAuto).put("autoRotor", st.reconnexionRotor).put("autoSelection", st.rotorAutoSelection).put("selectionEtat", JSONObject().put("etat", st.rotorAutoEtat.etat).put("texte", st.rotorAutoEtat.texte)).put("cat", reco(st.catMemorise, st.recoCat)).put("rotor", reco(st.rotorMemorise, st.recoRotor)))
        return o
    }

    private fun passage(p: fr.f4ioz.satcombo.data.SatPass, st: StationPc? = null) = fr.f4ioz.satcombo.demo.ApiStation.passage(p,
        fav = st?.etat?.value?.favoris?.contains(p.catalogNumber) == true, agenda = st?.auAgenda(p) == true,
        amsat = st?.statutAmsat(p.satName)?.recent?.name ?: "", skeds = st?.skedsDu(p)?.size ?: 0,
        epoqueMs = st?.epoqueElements(p.catalogNumber))

    /** The automatic mode: its choices, its plan for 24 h, and what it waits for to work. */
    fun veille(st: StationPc, s: SonStation?): JSONObject {
        val e = st.etat.value
        val maintenant = e.maintenant.takeIf { it > 0L } ?: System.currentTimeMillis()
        val r = st.stationRotor.etat.value
        return fr.f4ioz.satcombo.demo.ApiVeille.json(st.settings, { n -> e.satellites.firstOrNull { it.catalogNumber == n }?.name },
            st.planVeille(maintenant, montres = true), maintenant,
            fr.f4ioz.satcombo.demo.ApiVeille.Pret(s?.son?.etat?.value?.actif == true, e.catConnecte, r.rotorConnected, r.rotorEnabled, e.calculEnCours),
            choix = true, attente = st.attenteVeille)
    }

    fun suiviPassages3j(st: StationPc, decalageMin: Int): JSONObject {
        val (n, jours) = st.passagesSuivi3j(decalageMin.coerceIn(-14 * 60, 14 * 60))
        val cat = st.etat.value.suivi?.catalogNumber ?: 0
        return JSONObject().put("ok", true).put("catnum", cat).put("maintenant", n)
            .put("jours", JSONArray(jours.map { j -> JSONObject().put("jour", j.indice)
                .put("passages", JSONArray(j.passages.map { p -> passage(p, st).put("catnum", p.catalogNumber) })) }))
    }

    fun passages(st: StationPc, acquis: fr.f4ioz.satcombo.domain.PassagesRecommandes.Acquis? = null): JSONObject {
        val e = st.etat.value
        val suivi = e.suivi?.catalogNumber
        val liste = gardePrioritaires(e.passages, 300) { p -> p.catalogNumber in e.favoris || p.catalogNumber == suivi || st.auAgenda(p) }
        val moi = st.settings.callsign
        return JSONObject().put("calcul", e.calculEnCours)
            .put("liste", JSONArray(liste.map { p ->
                // Worth it: a station announced on this pass from a square or a country the log lacks.
                val reco = if (acquis == null) emptyList() else st.skedsDu(p).takeIf { it.isNotEmpty() }
                    ?.let { fr.f4ioz.satcombo.domain.PassagesRecommandes.raisons(it, acquis, moi) }.orEmpty()
                if (reco.isEmpty()) passage(p, st) else passage(p, st).put("reco", JSONArray(reco))
            }))
    }

    /**
     * At most [max] passes, those of the favourites, the satellite followed and the agenda ([prioritaire]) all kept:
     * with SatNOGS' ~1700 satellites ticked, the first 300 passes in time cover two hours and the favourites'
     * later ones were gone from the list. The rest fills what is left, the soonest first; in time order.
     */
    internal fun gardePrioritaires(passes: List<fr.f4ioz.satcombo.data.SatPass>, max: Int,
                                   prioritaire: (fr.f4ioz.satcombo.data.SatPass) -> Boolean): List<fr.f4ioz.satcombo.data.SatPass> {
        if (passes.size <= max) return passes
        val prio = BooleanArray(passes.size) { prioritaire(passes[it]) }
        var place = (max - prio.count { it }).coerceAtLeast(0)
        val garde = BooleanArray(passes.size) { i -> prio[i] || (place > 0).also { if (it) place-- } }
        return passes.filterIndexed { i, _ -> garde[i] }
    }

    /** `GET /api/aprs/emission`: see [fr.f4ioz.satcombo.aprs.AprsJeudi], [fr.f4ioz.satcombo.aprs.SuiviEnvois]. */
    fun aprsEmission(st: StationPc, paquets: List<fr.f4ioz.satcombo.aprs.Paquet>, maintenant: Long = System.currentTimeMillis()): JSONObject {
        val e = st.etat.value
        val moi = st.settings.callsign
        val actif = fr.f4ioz.satcombo.aprs.AprsJeudi.estJeudi(maintenant)
        val iss = e.passages.firstOrNull { it.catalogNumber == 25544 && it.losEpochMs > maintenant }
        return JSONObject().put("moi", moi.trim().uppercase()).put("locator", e.locator.take(4)).put("maintenant", maintenant)
            .put("jeudi", JSONObject().put("actif", actif).put("finMs", if (actif) fr.f4ioz.satcombo.aprs.AprsJeudi.finJeudiMs(maintenant) else JSONObject.NULL)
                .put("debutSuivantMs", fr.f4ioz.satcombo.aprs.AprsJeudi.prochainDebutMs(maintenant)))
            .put("modeles", JSONArray(fr.f4ioz.satcombo.aprs.AprsJeudi.MODELES.map { m ->
                JSONObject().put("cle", m.cle).put("dest", m.dest).put("prefixe", m.prefixe).put("libre", m.libre)
                    .put("libreMax", fr.f4ioz.satcombo.aprs.AprsJeudi.longueurLibre(m)) }))
            .put("defaut", fr.f4ioz.satcombo.aprs.AprsJeudi.messageDefaut(e.locator, true))
            .put("envois", fr.f4ioz.satcombo.aprs.SuiviEnvois.json(fr.f4ioz.satcombo.aprs.SuiviEnvois.derive(paquets, moi, maintenant)))
            .put("iss", if (iss == null) JSONObject.NULL else JSONObject().put("aosMs", iss.aosEpochMs).put("losMs", iss.losEpochMs).put("elMax", iss.maxElevationDeg)
                .put("enCours", iss.aosEpochMs <= maintenant))
    }

    fun satellites(st: StationPc) = JSONArray(st.etat.value.satellites.map {
        JSONObject().put("nom", it.name).put("catnum", it.catalogNumber)
    })

    /** The Orbites tab and the Suivi globe: the station, the satellite followed, the favourites, every satellite's elements (worked out in the page). */
    fun orbites(st: StationPc): JSONObject {
        val e = st.etat.value
        val o = JSONObject().put("indicatif", e.indicatif).put("locator", e.locator).put("suivi", e.suivi?.catalogNumber ?: 0).put("favoris", JSONArray(e.favoris))
        e.observateur?.let { o.put("obs", JSONObject().put("lat", it.latDeg).put("lon", it.lonDeg).put("alt", it.altMeters)) }
        return o.put("sats", JSONArray(e.satellites.map { s ->
            JSONObject().put("nom", s.name).put("catnum", s.catalogNumber).put("l1", s.line1).put("l2", s.line2)
                .also { j -> s.downlinkHz?.let { j.put("dl", it / 1e6) } }
        }))
    }

    /** Each callsign's flag, worked out once (the log is sent every few seconds). */
    private val drapeaux = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()

    fun carnet(c: CarnetPc?): JSONObject {
        val l = c?.contacts().orEmpty()
        val maintenant = System.currentTimeMillis()
        // Each contact's confirmations (eQSL, LoTW, paper), as the online log last told them.
        val qsl = c?.qsl?.associes(l).orEmpty()
        return JSONObject().put("carres", c?.carres() ?: 0).put("nonDeposes", l.count { it.envoyeMs == 0L }).put("total", l.size)
            .put("modifies", l.count { fr.f4ioz.satcombo.domain.ModifEnvoi.ecartsMemo(it).isNotEmpty() })
            .put("auto", c?.autoEtat.orEmpty())
            .put("contacts", JSONArray(l.take(6000).map { e ->
                // The automatic upload: waiting (seconds left), held back (and why), or nothing to say.
                val etat = c?.etatEnvoi(e, maintenant)
                JSONObject().put("ea", etat?.name?.lowercase() ?: "hors")
                    .also { o -> if (etat == fr.f4ioz.satcombo.domain.EnvoiAuto.Etat.ATTENTE) o.put("reste", c?.resteEnvoiS(e, maintenant) ?: 0L) }
                    .also { o -> if (e.retenu) o.put("pause", true).put("refus", c?.refusEnvoi(e.timeMs).orEmpty()) }
                    .put("t", e.timeMs).put("c", e.callsign).put("l", e.theirLocator).put("sat", e.satName)
                    .put("md", e.mode).put("rs", e.rstSent).put("rr", e.rstRcvd).put("n", e.note).put("nm", e.nom)
                    .put("qth", e.qth).put("az", e.azimuthDeg).put("el", e.elevationDeg).put("dl", e.downlinkMhz)
                    .put("ul", e.uplinkMhz).put("envoye", e.envoyeMs > 0).put("ml", e.myLocator)
                    .also { o -> fr.f4ioz.satcombo.data.ChampsAdif.json(e)?.let { o.put("x", it) } }
                    .also { o -> qsl[e.timeMs]?.let { o.put("qsl", fr.f4ioz.satcombo.data.StatutsQsl.json(it)) } }
                    // Changed since the upload: what, and whether APIv2 can carry it (else by hand in Wavelog).
                    .also { o -> fr.f4ioz.satcombo.domain.ModifEnvoi.ecartsMemo(e).takeIf { it.isNotEmpty() }?.let { m ->
                        o.put("modif", fr.f4ioz.satcombo.domain.ModifEnvoi.texte(m)).put("modifMain", m.none { it.modifiable }) } }
                    .also { o -> drapeaux.getOrPut(e.callsign) { fr.f4ioz.satcombo.demo.ApiStation.drapeau(JSONObject(), e.callsign) }
                        .let { d -> d.optString("dr").takeIf { it.isNotEmpty() }?.let { o.put("dr", it) }; d.optString("py").takeIf { it.isNotEmpty() }?.let { o.put("py", it) } } }
            }))
    }

    /**
     * The squares worked (4 characters), from the log: how many contacts,
     * the first one, who, on which satellites; and mine with its neighbours.
     */
    /** The settings shown on the page; passwords and keys never come back, only whether they are set. */
    fun datv(d: DatvPc): JSONObject = Datv.json(d.etat, d.reglage, d.constellation()).put("qualite", d.qualite() ?: JSONObject.NULL)
        .put("noeud", d.noeud).put("nomNoeud", d.nomNoeud).put("noeudMateriel", noeudMateriel()?.takeIf { d.noeud.isNotBlank() } ?: JSONObject.NULL)
        .put("programme", d.programme() ?: JSONObject.NULL).put("chemin", d.chemin).put("windows", OutilsPc.windows)
        .put("debits", JSONArray(Datv.DEBITS)).put("canaux", JSONArray(Datv.CANAUX_KHZ)).put("balise", Datv.BALISE_KHZ)
        .put("sonReglable", d.sonReglable).put("volume", d.volume).put("relance", d.relanceAuto).put("relancesImage", d.relancesImage)
        .put("niveau", d.niveauDb() ?: JSONObject.NULL).put("caleAuto", d.caleAuto).put("tolerant", d.decodageTolerant)
        .put("calage", d.calage.json(d.reglage.olKhz, System.currentTimeMillis()))
        .put("udp", JSONObject().put("on", d.udpOn).put("dest", d.udpDestination).put("datagrammes", d.udpDatagrammes).put("erreur", d.udpErreur))
        .put("recepteur", d.recepteur).put("sdrTenu", d.sdrTenu ?: "").put("s2", d.logiciel?.let { l ->
            val e = l.etatS2()
            JSONObject().put("fs", l.fs).put("trames", e.tramesDonnees).put("vides", e.tramesVides).put("echecs", e.ldpcEchecs)
                .put("sautees", e.tramesSautees).put("iterations", Math.round(e.iterationsMoyennes * 10) / 10.0).put("paquets", e.paquets)
                .put("paquetsFaux", e.paquetsFaux).put("decalage", Math.round(e.decalageHz)).put("verrouillages", e.verrouillages)
        } ?: JSONObject.NULL)

    fun reglages(st: StationPc, son: SonStation? = null): JSONObject {
        val s = st.settings
        return JSONObject().put("c", s.callsign).put("l", s.manualLocator).put("qrzUser", s.qrzUser)
            .put("qrzMdp", s.qrzMdp.isNotEmpty()).put("carnetUrl", s.carnetUrl).put("carnetCle", s.carnetCle.isNotEmpty()).put("carnetJetonV2", s.carnetJetonV2.isNotEmpty())
            .put("carnetProfil", s.carnetProfil).put("minEl", s.minElevDeg).put("fiche", st.ficheQrz)
            .put("carnetAuto", s.carnetAuto).put("carnetDelai", s.carnetAutoDelaiS)
            .put("amsatAuto", s.amsatAuto).put("amsatEtat", st.pushAmsat.etat)
            .put("pskReporter", s.pskReporter).put("pskEtat", son?.psk?.etat().orEmpty())
            .put("wsjtxUdp", s.wsjtxUdp).put("nomsLotw", s.nomsLotw).put("wsjtxCible", s.wsjtxUdpCible)
            .put("delais", JSONArray(fr.f4ioz.satcombo.domain.EnvoiAuto.DELAIS_S))
            .put("horizon", JSONArray(s.masqueHorizon.elevationsDeg))
    }

    /**
     * Where a station is from mine: its place (QRZ's coordinates, else its
     * square's centre), the distance and the bearing (great circle).
     */
    /**
     * « Son perdu »: the capture's figures (holes, the card's buffer nearly
     * full, blocks dropped behind the decoders, the clock's ppm) and each
     * recording's verdict ([fr.f4ioz.satcombo.audio.BilanEnregistrement]), or [nom]'s alone.
     */
    fun bilanSon(s: SonStation?, nom: String?): JSONObject {
        if (s == null) return JSONObject().put("present", false)
        fun un(f: java.io.File): JSONObject {
            val o = JSONObject().put("nom", f.name)
            val b = fr.f4ioz.satcombo.demo.ApiSon.bilan(f) ?: return o.put("mesurable", false)
            return o.put("mesurable", true).put("sonMs", b.sonMs).put("murMs", b.murMs).put("manqueMs", b.perduMs).put("combleMs", b.combleMs)
                .put("trous", b.trous).put("pourcent", Math.round(b.pourcent * 10) / 10.0).put("perte", b.perte).put("parTemps", b.parTemps).put("texte", b.texte())
        }
        if (!nom.isNullOrBlank()) return s.fichierEnregistrement(nom)?.let { un(it) } ?: JSONObject().put("erreur", "enregistrement introuvable")
        val c = s.son.capture
        val tot = s.son.pertes.entre(s.son.debutMs)
        return JSONObject().put("present", true)
            .put("capture", c?.let { x -> JSONObject().put("rate", x.rate).put("blocs", x.blocs).put("trous", x.trous.trous).put("coupures", x.trous.coupures)
                .put("manquants", x.trous.manquantsTotal).put("combles", x.combles).put("tamponPlein", x.tamponPlein).put("blocsJetes", x.blocsJetes)
                .put("file", x.enFile).put("fileMax", x.fileMax).put("fileCapacite", x.fileCapacite).put("ppm", Math.round(x.trous.ppm * 10) / 10.0) } ?: JSONObject.NULL)
            .put("perdus", tot.n).put("perduMs", tot.ms).put("dernier", tot.derniereMs)
            .put("charge", SonPc.chargeSysteme() ?: JSONObject.NULL).put("coeurs", Runtime.getRuntime().availableProcessors())
            .put("enregistrements", org.json.JSONArray(s.enregistrements().take(50).map { un(it) }))
    }

    fun son(s: SonStation?, sdr: SdrPc? = null, phonieActif: Boolean = false): JSONObject {
        if (s == null) return JSONObject().put("present", false)
        val c = s.son.etat.value
        val e = s.etat.value
        val v = s.sstv.etat.value
        val appareils = s.son.appareils()
        val noms = s.nomsCartes(appareils)
        return ApiSon.json(ApiSon.Etat(appareils.map { it.nom to it.description }, s.carte, c.actif, c.rate, c.niveau, c.erreur,
            e.enregistrement, e.secondes, e.auto, s.enregAuto, s.sstvActif, s.aprsActif,
            v.mode, v.lignes, v.hauteur, v.version, v.derniere, s.enregistrements(), s.images(), s.coupeLos,
            detail = sstvDetail(s, sdr, noms), dossierImages = s.dossierSstv,
            libelles = noms.mapValues { it.value.libelle }, carteDuPoste = noms.entries.firstOrNull { it.value.poste.isNotBlank() }?.key.orEmpty(),
            sonPerdu = s.son.pertes.entre(s.son.debutMs).takeIf { s.son.debutMs > 0L }, bilans = true,
            alerte = s.son.alerteTexte(), alerteReglage = s.alerteMuette, reprise = s.son.messageReprise()))
            // What actually feeds the decoders (the dongle when it took the card's place), not only the card chosen.
            .put("appareil", c.appareil).put("occupee", c.occupee)
            .also { resumeSource(it, s, sdr, phonieActif, appareils, noms) }
    }

    /**
     * The header's « Son »: who listens, the source for the satellite
     * followed, and what to do when they hear nothing (one line, one button).
     */
    private fun resumeSource(o: JSONObject, s: SonStation, sdr: SdrPc?, phonieActif: Boolean,
                             appareils: List<SonPc.Appareil>, noms: Map<String, CartesSonLinux.Libelle>) {
        val c = s.son.etat.value
        val ecoutent = buildList {
            if (s.sstvActif) add("SSTV")
            if (s.ft8.enMarche) add(s.ft8.mode.ifBlank { "FT8" })
            if (s.cw.actif) add("CW")
            if (s.aprsActif) add("APRS")
            if (phonieActif) add("Phonie")
        }
        val sat = s.sourcePourSatellite(s.suiviCatnum())
        val duPoste = s.sourceDuPoste(appareils)
        val carte = fr.f4ioz.satcombo.domain.SourceAudio.carteAPrendre(appareils.map { it.nom }, sat, s.derniereCarte, duPoste)
        val lib = { n: String -> if (n == SdrPc.NOM_SOURCE) "la clé SDR" else noms[n]?.libelle ?: n }
        val silence = s.silenceDepuis.takeIf { it > 0L }?.let { System.currentTimeMillis() - it } ?: 0L
        val k = fr.f4ioz.satcombo.domain.SourceAudio.conseil(ecoutent.filter { it != "Phonie" }, c.actif, c.niveau.toDouble(), silence,
            carte, carte?.let(lib).orEmpty(), sdr != null, lib(c.appareil))
        o.put("ecoutent", JSONArray(ecoutent)).put("duPoste", duPoste.orEmpty()).put("pourSatellite", sat.orEmpty()).put("aPrendre", carte.orEmpty())
            .put("sdrPresent", sdr != null).put("sdrActif", sdr?.etat?.value?.actif == true)
            .put("armePassage", s.enregistrePassage != 0)
            .put("conseil", k?.let { JSONObject().put("texte", it.texte).put("action", it.action).put("bouton", it.bouton) } ?: JSONObject.NULL)
    }

    /** The SSTV decoder in detail: its source, what it hears, its settings, the work under way. */
    fun sstvDetail(s: SonStation, sdr: SdrPc?, noms: Map<String, CartesSonLinux.Libelle> = emptyMap()): ApiSon.Sstv {
        val x = s.sstv
        val v = x.etat.value
        val e = x.ecoute()
        val sdrActive = sdr?.etat?.value?.actif == true
        val carte = s.son.etat.value
        val src = when (x.sourceActive) {
            SstvPc.SDR -> if (sdr?.surQo100 == true) "clé SDR · QO-100" else "clé SDR"
            SstvPc.CARTE -> if (carte.appareil == SdrPc.NOM_SOURCE) "clé SDR (par l'onglet Son)" + (if (sdr?.surQo100 == true) " · QO-100" else "") else "carte son" + (carte.appareil.takeIf { it.isNotBlank() }?.let { " (" + (noms[it]?.libelle ?: it) + ")" } ?: "")
            else -> ""
        }
        return ApiSon.Sstv(source = x.source, sourceActive = if (e.depuisMs in 0..SstvPc.SON_VU_MS) src else "", depuisMs = e.depuisMs,
            niveau = e.niveau, ecartHz = e.ecartHz, ecartSyncHz = e.ecartSyncHz, spectre = e.spectre,
            spectreBasHz = fr.f4ioz.satcombo.sstv.SstvAccord.BASSE_HZ, spectrePasHz = fr.f4ioz.satcombo.sstv.SstvAccord.PAS_HZ,
            force = x.force?.name.orEmpty(), continu = x.continu, nettoyage = x.nettoyage, decodage = e.decodage, visCorrection = x.visCorrection, visNote = v.visNote,
            idFin = v.idFin, idFinImage = v.idFinImage, idEnCours = x.idEnCours(),
            progres = e.progres, gardees = v.gardees, erreur = v.erreur,
            conseil = x.conseil(carte.actif, sdrActive).orEmpty(),
            redecode = v.redecode, redecodeProgres = v.redecodeProgres, redecodeImages = v.redecodeImages, gif = v.gif,
            calage = calage(s, sdr), large = s.rechercheLarge?.json())
    }

    /** The SSTV automatic tuning for the page: what it moves (or why it does not), its numbers. */
    private fun calage(s: SonStation, sdr: SdrPc?): ApiSon.Calage {
        val x = s.sstv
        val parLaCle = x.sourceActive == SstvPc.SDR || s.son.etat.value.appareil == SdrPc.NOM_SOURCE
        val catConnecte = s.catConnecte()
        val c = x.calage("")
        val voie = when {
            x.sourceActive.isEmpty() -> ""
            parLaCle -> if (c.sens == 0) "clé SDR : en " + (sdr?.modeEffectif() ?: "FM") + " l'accord ne déplace pas les tons, rien à caler"
                else "décalage fin de la clé SDR"
            !catConnecte -> "poste sans CAT : conseil seulement"
            c.sens == 0 -> "poste : transpondeur hors BLU, rien à caler"
            !c.applique -> "poste par CAT : en attente (Doppler en maintien ou bouton tourné), conseil seulement"
            else -> "poste par CAT, avec les écritures du Doppler"
        }
        return ApiSon.Calage(c.actif, c.mesureHz, c.totalHz, c.actif && c.applique, voie, c.visHz, c.corrections, c.conseil)
    }

    /** The CW decoder: on or not, its text, the speed, the tone, the key's light. */
    fun cw(s: SonStation?): JSONObject {
        val w = s?.cw ?: return JSONObject().put("present", false)
        return JSONObject().put("present", true).put("on", w.actif).put("texte", w.texte()).put("wpm", w.wpm).put("ton", w.tonHz)
            .put("auto", w.tonChoisi == 0).put("marque", w.marque).put("ecart", Math.round(w.ecartDb)).put("version", w.version)
            .put("carte", s.son.etat.value.actif).put("suivi", w.suivi).put("moteur", s.skimmer.moteurJson())
            .put("mots", JSONArray(w.mots().map { m -> JSONObject().put("m", m.texte).put("g", m.genre.name).put("s", m.score).put("c", m.coherent) }))
    }

    /** The result of sending contacts again, one line each: sent, duplicate, error or no profile. */
    fun renvoi(l: List<CarnetPc.Renvoi>): JSONObject = JSONObject()
        .put("resultats", JSONArray(l.map { JSONObject().put("t", it.timeMs).put("c", it.indicatif).put("issue", it.issue.name.lowercase())
            .put("dit", it.dit).put("lieu", it.lieu) }))
        .put("envoyes", l.count { it.issue == CarnetPc.Issue.ENVOYE }).put("doublons", l.count { it.issue == CarnetPc.Issue.DOUBLON })
        .put("erreurs", l.count { it.issue == CarnetPc.Issue.ERREUR }).put("sansProfil", l.count { it.issue == CarnetPc.Issue.SANS_PROFIL })

    fun bilan(b: ImportPc.Bilan?): JSONObject = if (b == null) JSONObject().put("ok", false).put("erreur", "fichier illisible ou trop gros")
        else JSONObject().put("ok", b.message.isEmpty() || b.lus > 0).put("lus", b.lus).put("ajoutes", b.ajoutes).put("passages", b.passages)
            .put("inconnus", b.inconnus).put("erreur", b.message).put("marques", JSONArray(b.marques))

    /** FT8 heard: the decodes with what they mean here (CQ, for me, how far, already worked), the waterfall. */
    fun ft8(s: SonStation?, st: StationPc, c: CarnetPc?, tx: fr.f4ioz.satcombo.station.Ft8EmissionCoeur? = null): JSONObject {
        val f = s?.ft8 ?: return JSONObject().put("present", false)
        val contacts = c?.contacts().orEmpty()
        val faits = contacts.map { fr.f4ioz.satcombo.domain.Pileup.base(it.callsign) }.toHashSet()
        val paysFaits = contacts.mapNotNull { fr.f4ioz.satcombo.domain.Dxcc.entite(it.callsign)?.nom }.toHashSet()
        val carresFaits = contacts.mapNotNull { it.theirLocator.trim().uppercase().take(4).takeIf { l -> l.length == 4 } }.toHashSet()
        val recents = fr.f4ioz.satcombo.domain.Pileup.recents(contacts.map { it.callsign to it.timeMs }, System.currentTimeMillis())
        // Worked during this pass (the satellite followed, from its AOS to its LOS); off a pass, in the last 30 minutes (DoublonPassage).
        val maintenant = System.currentTimeMillis()
        val pa = st.etat.value.let { e -> e.suivi?.let { sat -> e.passage?.takeIf { it.catalogNumber == sat.catalogNumber } } }
        // « Direct (sans satellite) »: no pass on the ground, the same rule by the hour ([fr.f4ioz.satcombo.station.ModeDirect.DEJA_CONTACTE_MS]).
        val direct = st.etat.value.direct
        // Terrestrial FT8/FT4 (option C, 14/12): a station counts as « already worked » on the rig's band since the start of the UTC day; the
        // engine applies the same rule to its automatic calls ([fr.f4ioz.satcombo.station.Ft8EmissionCoeur.depuisDoublon]).
        val terreJour = tx?.terrestre() == true
        val bandeJour = if (terreJour) tx?.bande?.invoke() else null
        val depuisPassage = if (terreJour) fr.f4ioz.satcombo.domain.DoublonPassage.debutJourUtc(maintenant)
            else if (direct) fr.f4ioz.satcombo.station.ModeDirect.dejaDepuis(maintenant)
            else fr.f4ioz.satcombo.domain.DoublonPassage.depuis(maintenant, pa?.aosEpochMs, pa?.losEpochMs)
        val contactsDoublon = if (!terreJour) contacts else contacts.filter { it.satName.isBlank() && (bandeJour == null || fr.f4ioz.satcombo.data.Adif.band(it.downlinkMhz) == bandeJour) }
        val duPassage = contactsDoublon.filter { it.timeMs >= depuisPassage && it.timeMs <= maintenant + 60_000L }
            .groupBy { fr.f4ioz.satcombo.domain.Pileup.base(it.callsign) }.mapValues { (_, l) -> l.maxOf { it.timeMs } }
        // For the page's « déjà contacté sur ce passage » window: the log's contacts of the pass (with the report), and the stations called without reaching the log.
        val dejaPassage = JSONArray()
        val vuCarnet = HashSet<String>()
        contactsDoublon.filter { it.timeMs >= depuisPassage && it.timeMs <= maintenant + 60_000L }.sortedByDescending { it.timeMs }.forEach { c ->
            val b = fr.f4ioz.satcombo.domain.Pileup.base(c.callsign)
            if (vuCarnet.add(b)) dejaPassage.put(JSONObject().put("c", b).put("t", c.timeMs).put("rapport", c.rstRcvd.ifBlank { c.rstSent }).put("via", "carnet"))
        }
        tx?.appelesPassage(maintenant)?.forEach { (c, t) -> if (c !in vuCarnet) dejaPassage.put(JSONObject().put("c", c).put("t", t).put("rapport", "").put("via", "appel")) }
        val k = f.cascade
        // A new satellite: the list starts empty (the decodes of the satellite left are not shown).
        val depuisSat = listeFt8Sat.depuis(st.etat.value.suivi?.catalogNumber, maintenant)
        // FT8's own source: plays or not (and why), whatever the common input does; « auto » as before.
        val src = s.sourceFt8
        val auto = src.choix == fr.f4ioz.satcombo.domain.SourceFt8.AUTO
        val joue = if (auto) s.son.etat.value.actif else src.decision.voie != fr.f4ioz.satcombo.domain.SourceFt8.Voie.AUCUNE
        return fr.f4ioz.satcombo.demo.ApiRadio.ft8(f.enMarche, f.mode, f.avancement(), f.niveau, f.tranches, joue,
            Ft8Pc.BASSE_HZ, Ft8Pc.HAUTE_HZ, emptyList(), k?.dernierSpectre ?: FloatArray(0),
            f.entendus.filter { it.tranche >= depuisSat }.map { e -> fr.f4ioz.satcombo.demo.ApiRadio.Ligne(e.tranche, e.texte, e.appelant, e.appele, e.locator,
                e.frequenceHz, e.rapportDb, e.decalageS, e.mode) },
            st.etat.value.indicatif.uppercase(), st.etat.value.observateur, faits, paysFaits, carresFaits, recents, duPassage,
            guettees = fr.f4ioz.satcombo.domain.Ft8Veille.lit(st.stockage), sonDepuisMs = f.sonDepuisMs(), sansDecodage = f.sansDecodage,
            panne = if (auto) "" else src.decision.message)
            .put("source", src.json())
            .put("enregistreTranches", f.enregistreTranches).put("deuxModes", f.deuxModes).put("calage", f.calageMs)
            .put("priorites", priorites(f, st))
            .put("dejaPassage", dejaPassage).put("passageDepuis", depuisPassage).put("passageType", if (terreJour) "jour" else if (direct) "heure" else if (pa != null && depuisPassage == pa.aosEpochMs) "passage" else "fenetre")
            // The rig's mode at the operator's start of FT8/FT4 (put back, or why not), or the rig left in CW while it listens.
            .put("posteFt", st.avisModeFtPage(f.enMarche)?.let { (t, fait) -> JSONObject().put("texte", t).put("fait", fait) } ?: JSONObject.NULL)
    }

    private val priorite = fr.f4ioz.satcombo.domain.PrioriteFt()
    private val listeFt8Sat = ListeFt8Satellite()

    /**
     * Who to call first on the satellite followed: for each station heard with a locator, when it loses the satellite (LOS) or
     * when it rises (AOS), as UTC ms the page reads against its clock ([fr.f4ioz.satcombo.domain.PrioriteFt]). Nothing when no
     * satellite is followed. « moi »: the same for this station's own QTH.
     */
    private fun priorites(f: Ft8Pc, st: StationPc): JSONObject {
        val e = st.etat.value
        val sat = e.suivi ?: return JSONObject().put("sat", JSONObject.NULL).put("raison", "aucun satellite suivi (onglet Suivi)")
        val maintenant = System.currentTimeMillis()
        // The newest locator each station gave (the lines come newest first).
        val locators = LinkedHashMap<String, String>()
        for (x in f.entendus) {
            val de = x.appelant?.uppercase() ?: continue
            val loc = x.locator ?: continue
            if (de !in locators) locators[de] = loc
        }
        val o = JSONObject()
        for ((de, v) in priorite.vues(sat, locators, maintenant)) {
            o.put(de, JSONObject().put("los", v.losMs ?: JSONObject.NULL).put("aos", v.aosMs ?: JSONObject.NULL).put("perm", v.permanent))
        }
        val moi = e.observateur?.let { priorite.moi(sat, it, maintenant) }
        return JSONObject().put("sat", JSONObject().put("catnum", sat.catalogNumber).put("nom", sat.name))
            .put("moi", moi?.let { JSONObject().put("los", it.losMs ?: JSONObject.NULL).put("aos", it.aosMs ?: JSONObject.NULL).put("perm", it.permanent) } ?: JSONObject.NULL)
            .put("maintenant", maintenant).put("stations", o)
    }

    /** APRS heard: the frames (newest first) and what they add up to. */
    fun aprs(s: SonStation?, st: StationPc): JSONObject {
        if (s == null) return JSONObject().put("present", false)
        val d = s.aprs.statsDecodeur
        return fr.f4ioz.satcombo.demo.ApiRadio.aprs(s.aprs.paquets, s.aprsActif && s.son.etat.value.actif, s.aprs.recues, st.etat.value.observateur)
            .put("decodeur", JSONObject().put("justes", d.ax25).put("corrigees1", d.corrigees1).put("corrigees2", d.corrigees2)
                .put("fx25", d.fx25).put("il2p", d.il2p).put("octetsRs", d.octetsRs).put("ligne", d.ligne())
                .put("marquees", JSONArray(s.aprs.marquees.map { (t, l, m) -> JSONObject().put("t", t).put("trame", l).put("marque", m) })))
    }

    fun ports(st: StationPc) = JSONArray(st.ports.liste().map {
        JSONObject().put("index", it.index).put("libelle", st.nomPort(it)).put("vendor", it.vendorId)
            .put("cle", it.cle).put("port", it.port).put("nb", it.nbPorts).put("chemin", it.chemin).put("serie", it.serie ?: "")
    })
}

/** The pages a browser opens by their address: without a session, sent to the login page (else a 401). */
private val PAGES_NAVIGATEUR = setOf("/", "/index.html", "/pc", "/journal", "/journal/", "/planche", "/planche/", "/vara-sat", "/vara-sat/")

private val ReponseMontageAbsente =fr.f4ioz.satcombo.demo.ReponseWeb("200 OK", "application/json; charset=utf-8",
    "{\"ok\":false,\"erreur\":\"pas de montage ici\"}".toByteArray())

/** [n] bytes of [e] at most: a request's body read as a stream. */
private class Borne(private val e: java.io.InputStream, private var reste: Long) : java.io.InputStream() {
    override fun read(): Int { if (reste <= 0) return -1; val b = e.read(); if (b >= 0) reste--; return b }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (reste <= 0) return -1
        val n = e.read(b, off, minOf(len.toLong(), reste).toInt())
        if (n > 0) reste -= n
        return n
    }
}

/** Ids of the mutual-pass searches the page cancelled. */
private val recherchesSkedAnnulees: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
