package fr.f4ioz.satcombo

import android.app.Application
import fr.f4ioz.satcombo.data.SettingsStore
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.i18n.t
import fr.f4ioz.satcombo.i18n.tf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The APRS station, out of the view model: its settings (mode, SSID, level,
 * work), the sender and the message numbers, the position sent, the frame's
 * audio checked by decoding it back, the test on the speaker, the KISS radio
 * (TH-D72…) and the FT3D. Sending through the IC-9700 (CAT, keying) and its
 * listening stay with the view model, which drives the rig.
 */
class AprsStation(
    private val app: Application,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val predictor: PassPredictor,
    private val ui: () -> UiState,
    private val iss: () -> TleEntry?,
    /** The work mode changed: the IC-9700's listening follows (view model). */
    private val travailChange: suspend () -> Unit
) {
    /** What the last transmit or test gave, for the APRS page (not in `UiState`). */
    val envoi = kotlinx.coroutines.flow.MutableStateFlow("")
    /** The arming of the session, shared by every way of transmitting (audio, KISS, beacon): off at every start. */
    val garde = fr.f4ioz.satcombo.aprs.GardeAprs(fr.f4ioz.satcombo.station.ArmementSession({ settings.callsign }, manuel = false))

    /** The last frame sent (any way): the rate limit is shared. */
    var derniereMs = 0L

    fun ft3dCle(): String = settings.aprsFt3dCle
    fun ft3dVitesse(): Int = settings.aprsFt3dVitesse
    fun ft3dConnecte(cle: String, vitesse: Int) {
        settings.aprsFt3dCle = cle; settings.aprsFt3dVitesse = vitesse
        scope.launch { fr.f4ioz.satcombo.aprs.RecepteurWaypoints.connecte(app, cle, vitesse) }
    }
    fun ft3dDeconnecte() { fr.f4ioz.satcombo.aprs.RecepteurWaypoints.deconnecte() }

    fun mode(): String = settings.aprsMode
    fun setMode(m: String) { settings.aprsMode = m }

    fun ssid(): Int = settings.aprsSsid
    fun setSsid(v: Int) { settings.aprsSsid = v }
    fun niveau(): Float = settings.aprsNiveau
    fun setNiveau(v: Float) { settings.aprsNiveau = v }

    /** The sender: the callsign from the settings, with the chosen SSID. */
    fun source(): String = fr.f4ioz.satcombo.aprs.EmissionKiss.source(settings)

    /** Next message number (1..999), so an ack can be matched. */
    fun numeroSuivant(): String = fr.f4ioz.satcombo.aprs.EmissionKiss.numeroSuivant(settings)

    /**
     * The frame's audio, checked by decoding it back before anything is
     * played: a frame that does not come out of our own decoder does not go
     * on the air either.
     */
    fun audio(t: fr.f4ioz.satcombo.aprs.Trame): ShortArray? {
        val octets = fr.f4ioz.satcombo.aprs.Ax25.encode(t)
        val pcm = fr.f4ioz.satcombo.aprs.Afsk.module(listOf(octets),
            fr.f4ioz.satcombo.aprs.SortieAudio.FREQUENCE, settings.aprsNiveau.toDouble(), drapeauxAvant = 40)
        // 150 ms of silence on each side: a glitch as playback starts or stops
        // (common on Android) falls there, not in the frame.
        val marge = ShortArray(fr.f4ioz.satcombo.aprs.SortieAudio.FREQUENCE * 15 / 100)
        val complet = marge + pcm + marge
        val relues = ArrayList<fr.f4ioz.satcombo.aprs.Trame>()
        fr.f4ioz.satcombo.aprs.AfskDemodulateur(fr.f4ioz.satcombo.aprs.SortieAudio.FREQUENCE) { relues += it }.traite(complet)
        return complet.takeIf { relues.singleOrNull() == t }
    }

    /** Test without transmitting: on the phone's speaker, or as a WAV to share. */
    fun essai(trame: fr.f4ioz.satcombo.aprs.Trame, fichier: Boolean, partage: (java.io.File) -> Unit) {
        scope.launch {
            val pcm = withContext(Dispatchers.Default) { audio(trame) }
            if (pcm == null) { envoi.value = t("aprs_tx_controle"); return@launch }
            if (fichier) {
                // With the SSTV test cards (shared the same way, reachable over USB).
                val f = withContext(Dispatchers.IO) {
                    val d = app.getExternalFilesDir("mires")!!.apply { mkdirs() }
                    fr.f4ioz.satcombo.aprs.SortieAudio.wav(pcm, java.io.File(d, "SatMe_APRS_essai.wav"))
                }
                envoi.value = t("aprs_tx_wav")
                partage(f)
            } else {
                envoi.value = t("aprs_tx_hp_en_cours")
                val ok = fr.f4ioz.satcombo.aprs.SortieAudio.joue(pcm, null)
                envoi.value = if (ok) t("aprs_tx_hp_fini") else t("aprs_tx_audio")
            }
        }
    }

    // ------------------------------------------------ KISS radio (TH-D72…)

    fun kissCle(): String = settings.aprsKissCle
    fun kissVitesse(): Int = settings.aprsKissVitesse

    /**
     * Connects and switches straight to KISS, tuned as chosen: without KISS
     * the radio decodes for itself and nothing reaches the phone.
     */
    fun kissConnecte(cle: String, vitesse: Int) {
        settings.aprsKissCle = cle
        settings.aprsKissVitesse = vitesse
        scope.launch {
            if (fr.f4ioz.satcombo.aprs.TncKiss.connecte(app, cle, vitesse)) {
                fr.f4ioz.satcombo.aprs.TncKiss.passeEnKiss(kissFrequenceVoulue())
                kissChangeMs = System.currentTimeMillis()
            }
        }
    }

    fun kissPasseEnKiss() {
        scope.launch { fr.f4ioz.satcombo.aprs.TncKiss.passeEnKiss(kissFrequenceVoulue()) }
    }

    fun travail(): String = settings.aprsTravail
    /** A new choice is applied at once: KISS radio retuned, IC-9700 listening moved. */
    fun setTravail(v: String) {
        settings.aprsTravail = v
        scope.launch { runCatching { travailChange() } }
        val hz = kissFrequenceVoulue() ?: return
        if (!fr.f4ioz.satcombo.aprs.TncKiss.etat.value.connecte) return
        scope.launch {
            fr.f4ioz.satcombo.aprs.TncKiss.regleFrequence(hz)
            kissChangeMs = System.currentTimeMillis()
        }
    }

    /** The ISS is up, or rises within a minute. */
    fun issEnVue(): Boolean {
        val sat = iss() ?: return false
        val obs = ui().observer ?: return false
        val now = System.currentTimeMillis()
        return listOf(now, now + 60_000L).any {
            (runCatching { predictor.positionAt(sat, obs, it).elevationDeg }.getOrNull() ?: -90.0) > 0.0
        }
    }

    /** Where the KISS radio should be now, or null to leave it. */
    private fun kissFrequenceVoulue(): Long? {
        val p = iss()?.let { sat -> ui().observer?.let { obs -> runCatching { predictor.positionAt(sat, obs, System.currentTimeMillis()) }.getOrNull() } }
        return fr.f4ioz.satcombo.aprs.FrequenceKiss.voulue(settings.aprsTravail, issEnVue(), settings.aprsKissDoppler, p?.elevationDeg, p?.rangeRateKmS)
    }

    fun kissDoppler(): Boolean = settings.aprsKissDoppler
    fun setKissDoppler(v: Boolean) { settings.aprsKissDoppler = v }

    private var kissChangeMs = 0L

    /**
     * Automatic frequency: 145.825 MHz while the ISS is up, 144.800 MHz
     * otherwise. A switch costs some 5 s of deafness, so at most one a minute.
     */
    suspend fun kissTic() {
        if (settings.aprsMode != "KISS") return
        if (!fr.f4ioz.satcombo.aprs.FrequenceKiss.suivie(settings.aprsTravail, settings.aprsKissDoppler)) return
        val k = fr.f4ioz.satcombo.aprs.TncKiss.etat.value
        if (!k.connecte || !k.initialise || k.frequenceHz == null) return
        val hz = kissFrequenceVoulue() ?: return
        if (k.frequenceHz == hz) return
        if (System.currentTimeMillis() - kissChangeMs < fr.f4ioz.satcombo.aprs.FrequenceKiss.INTERVALLE_MS) return
        kissChangeMs = System.currentTimeMillis()
        fr.f4ioz.satcombo.aprs.TncKiss.regleFrequence(hz)
    }

    fun kissDeconnecte() {
        scope.launch(Dispatchers.IO) { fr.f4ioz.satcombo.aprs.TncKiss.deconnecte() }
    }

    /**
     * One frame to the KISS radio, which keys and returns to receive by
     * itself. SatMe cannot read its frequency in KISS mode: the operator
     * confirms it; the rest of the checks are the same as for the IC-9700.
     */
    fun emetKiss(trame: fr.f4ioz.satcombo.aprs.Trame, frequenceConfirmee: Boolean, origine: String = "") {
        scope.launch {
            // The arming first (refused and journaled when not armed), then the way's own checks.
            val r = garde.emet("KISS", origine, trame.tnc2()) {
                if (!fr.f4ioz.satcombo.aprs.TncKiss.etat.value.connecte)
                    return@emet fr.f4ioz.satcombo.aprs.GardeAprs.Resultat(false, t("aprs_kiss_non_connecte"))
                // Its frequency (read by SatMe, else vouched for), then the rules of any transmission: the engine's.
                val k = fr.f4ioz.satcombo.aprs.TncKiss.etat.value
                fr.f4ioz.satcombo.aprs.EmissionKiss.refus(k, frequenceConfirmee, trame.source.indicatif, derniereMs, System.currentTimeMillis())?.let {
                    return@emet fr.f4ioz.satcombo.aprs.GardeAprs.Resultat(false, fr.f4ioz.satcombo.aprs.EmissionKiss.texte(it, k))
                }
                if (fr.f4ioz.satcombo.aprs.TncKiss.envoie(trame)) {
                    derniereMs = System.currentTimeMillis()
                    fr.f4ioz.satcombo.aprs.AprsHub.ajouteEmis(app, trame)
                    fr.f4ioz.satcombo.aprs.GardeAprs.Resultat(true, t("aprs_kiss_ok"))
                } else fr.f4ioz.satcombo.aprs.GardeAprs.Resultat(false, t("aprs_kiss_echec"))
            }
            envoi.value = r.texte
        }
    }

    /** The path for what we send now: the ISS digipeater, or the terrestrial network. */
    fun cheminParDefaut(): List<String> = fr.f4ioz.satcombo.aprs.EmissionKiss.chemin(settings.aprsTravail, issEnVue())

    /** Working the ISS right now (by choice, or in Auto while it is up). */
    fun surIss(): Boolean = when (settings.aprsTravail) {
        "ISS" -> true; "TERRE" -> false; else -> issEnVue()
    }

    /**
     * Where a position is sent from: the QTH, or — with the approximate
     * position option — the QTH shifted by a fixed random offset under 500 m.
     */
    fun positionEmise(): Pair<Double, Double>? {
        val o = ui().observer ?: return null
        return fr.f4ioz.satcombo.aprs.EmissionKiss.position(settings, o.latDeg, o.lonDeg)
    }

    fun positionFloue(): Boolean = settings.aprsPositionFloue
    fun setPositionFloue(v: Boolean) { settings.aprsPositionFloue = v }
    /** Draws a new offset (the next position sent uses it). */
    fun nouveauFlou() { settings.aprsFlouNordM = Float.NaN; settings.aprsFlouEstM = Float.NaN }
}
