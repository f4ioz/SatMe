/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cat.PuissanceRf
import fr.f4ioz.satcombo.cat.icomreseau.AnalyseTraceTx
import fr.f4ioz.satcombo.cat.icomreseau.FormatTxReseau
import fr.f4ioz.satcombo.demo.SonDistant
import fr.f4ioz.satcombo.station.EmissionPoste
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * The IC-9700 transmitting from SatMe-PC, here or from the remote page:
 * the PTT held by a button ([EmissionPoste]: one client, its 2 s watchdog,
 * the time-out, the link), the page's microphone to the rig (its USB sound
 * card, or the network link's TX stream), the RF power and its cap.
 *
 * **Nothing transmits by itself**: no PTT at start, none from a stored
 * setting, none after a reconnection. Over the network, PTT passes only
 * while « émission par le réseau autorisée » is ticked — on this PC
 * alone. The microphone reaches the rig only while its own client holds
 * the PTT; the rest of the time its frames are dropped.
 */
class EmissionPostePc(
    private val station: StationPc,
    /** The rig's USB sound card (Java's name), null when not found. */
    private val carteDuPoste: () -> String? = { null },
    private val horloge: () -> Long = System::currentTimeMillis,
    /** Where the microphone goes ([reseau]: the network link's TX stream); replaced by the tests. */
    private val fabriqueSortie: ((reseau: Boolean, carte: String?) -> Sortie?)? = null,
    /** The playback cards present now (Java's names): the card set is found again by its name when its number changed. */
    private val cartesPresentes: () -> List<String> = { if (fabriqueSortie != null) emptyList() else runCatching {
        CartesJava.noms() }.getOrDefault(emptyList()) },
) {
    /** The microphone's way to the rig while keyed. */
    interface Sortie {
        /** [n] samples of [pcm] at [taux]; null when taken, else why not. */
        fun pousse(pcm: ShortArray, n: Int, taux: Int): String?
        fun ferme()
        val nom: String
    }

    private val stockage = station.stockage

    /**
     * The session's arming, for the transmitters that have no PTT of ours to
     * hold (the TH-D72's own KISS TNC keys itself): see [ArmementSession].
     */
    val armement = ArmementSession({ station.settings.callsign }, horloge, manuel = false)

    // ------------------------------------------------------------ settings (this PC's, see ImportTelephone)

    /** The time-out, minutes (1 to 10, 3 by default). */
    var totMin: Int
        get() = stockage.getInt("pc_tx_poste_tot_min", 3).coerceIn(1, 10)
        set(v) { stockage.edit().putInt("pc_tx_poste_tot_min", v.coerceIn(1, 10)).apply(); poste.totMs = v.coerceIn(1, 10) * 60_000L }
    /** The highest RF power ever written, percent of the knob (100: none). */
    var plafondPct: Int
        get() = stockage.getInt("pc_tx_poste_plafond", 100).coerceIn(1, 100)
        set(v) { stockage.edit().putInt("pc_tx_poste_plafond", v.coerceIn(1, 100)).apply() }
    /** The rig's USB card for the microphone (Java's name); empty: the one recognised as the rig's. */
    var carte: String
        get() = stockage.getString("pc_tx_poste_carte", "") ?: ""
        set(v) { stockage.edit().putString("pc_tx_poste_carte", v.trim().take(200)).apply(); surCarte?.invoke(v.trim().take(200)) }
    /** Told when the output card is chosen (the memory of the rig connected keeps it). */
    @Volatile var surCarte: ((String) -> Unit)? = null

    /**
     * QO-100's level guard (opt-in, off by default): keyed on QO-100, our
     * signal heard stronger than the beacon lowers the RF power (or cuts),
     * never raises it ([fr.f4ioz.satcombo.domain.GardeNiveauQo100]).
     */
    var gardeNiveau: Boolean
        get() = stockage.getBoolean("pc_tx_poste_garde_niveau", false)
        set(v) { stockage.edit().putBoolean("pc_tx_poste_garde_niveau", v).apply() }
    var gardeSeuilDb: Double
        get() = stockage.getFloat("pc_tx_poste_garde_seuil", 0f).toDouble().let { s -> fr.f4ioz.satcombo.domain.GardeNiveauQo100.SEUILS.minByOrNull { kotlin.math.abs(it - s) } ?: 0.0 }
        set(v) { stockage.edit().putFloat("pc_tx_poste_garde_seuil", v.coerceIn(-10.0, 0.0).toFloat()).apply() }
    @Volatile private var gardeNiv = fr.f4ioz.satcombo.domain.GardeNiveauQo100(gardeSeuilDb)
    @Volatile private var gardeMessage = ""

    /** LEILA heard lately on QO-100's downlink (set by the station): keyed on QO-100, released at once. */
    @Volatile var leila: () -> Boolean = { false }
    /** QO-100's narrow band signals while SatMe hears it, or null: our level against the beacon's. */
    @Volatile var signauxQo100: () -> List<fr.f4ioz.satcombo.domain.SignalQo100>? = { null }
    /** Our level against the beacon's while keyed on QO-100 (dB), when both are seen. */
    @Volatile var niveauQo100 = fr.f4ioz.satcombo.sstv.NiveauSstvQo100.Mesure(null, null); private set

    /** Another transmitter SatMe drives that excludes the rig (the Pluto's narrow band), or null. */
    @Volatile var autreEmission: () -> String? = { null }

    /**
     * « Trafic satellite »'s guards for the satellite followed (its lowest
     * elevation, the uplink inside its passband), or null: checked before
     * every keying, and while keyed (released when one fails).
     */
    @Volatile var gardeTrafic: () -> String? = { null }

    /** On QO-100 (« Appliquer au poste »): why the rig may not be keyed where the cockpit is, or null. */
    private fun refusQo100(): String? {
        autreEmission()?.let { return it }
        val q = station.qo100.etat.value
        if (!q.auPoste || q.transpondeur != fr.f4ioz.satcombo.domain.Qo100.NB.cle) return null
        if (!q.emissionPermise) return "QO-100 : l'accord est sur une balise ou hors du plan de bande, écoute seule"
        if (q.monteeRetenue) return "QO-100 : fréquence d'urgence proposée par SatMe, montée non écrite au poste"
        if (leila()) return "LEILA entendue à l'instant : attendre et baisser la puissance"
        return null
    }

    /** What the band guard said at the last keying it let go unverified (journal: once per reason, and again after a minute). */
    @Volatile private var nonVerifieDit = ""
    @Volatile private var nonVerifieMs = Long.MIN_VALUE / 2
    @Volatile private var refusBandeDit = ""

    /**
     * The rig as the CAT loop last read it against the uplink of the satellite followed
     * ([fr.f4ioz.satcombo.station.GardeBandeTx]), **before keying only** (once keyed nothing here releases): the
     * refusal when the rig said twice that it would transmit elsewhere, else null. No CAT read here — every transmission
     * by the rig passes this way (the PTT of the page, FT8/FT4, « Trafic satellite » and its APRS, JT65, and CW by the
     * rig's keyer, which asks [refus]). A state that cannot be told lets the transmission go as before; [noter]: said in
     * the journal (a real keying, not the page asking whether the rig is ready).
     */
    private fun gardeBande(noter: Boolean): String? {
        if (poste.etat.emet) return null
        when (val v = runCatching { station.verdictBandeTx() }.getOrNull()) {
            is fr.f4ioz.satcombo.station.GardeBandeTx.Verdict.Refus -> {
                // A real keying refused: the next reading comes at once (the page merely asking is served by the loop's own fast reading).
                if (noter) station.puissanceARelire = true
                if (noter && v.message != refusBandeDit) { refusBandeDit = v.message; armement.journalise("PTT", "refusé : " + v.message) }
                return v.message
            }
            is fr.f4ioz.satcombo.station.GardeBandeTx.Verdict.NonVerifie -> if (noter) {
                val t = horloge()
                if (v.raison != nonVerifieDit || t - nonVerifieMs > 60_000L) {
                    nonVerifieDit = v.raison; nonVerifieMs = t
                    armement.journalise("PTT", "poste non vérifié avant l'émission (" + v.raison + ") : émission non bloquée")
                }
            }
            else -> if (noter) refusBandeDit = ""
        }
        return null
    }

    /** The band guard's state for the page: "" (nothing expected), "ok", "non_verifie" or "refus", and its sentence. */
    fun gardeBandeJson(): JSONObject {
        val v = runCatching { station.verdictBandeTx() }.getOrNull() ?: fr.f4ioz.satcombo.station.GardeBandeTx.Verdict.SansAttente
        val sat = station.etat.value.suivi?.name.orEmpty()
        return JSONObject().put("etat", when (v) {
            is fr.f4ioz.satcombo.station.GardeBandeTx.Verdict.Refus -> "refus"
            is fr.f4ioz.satcombo.station.GardeBandeTx.Verdict.NonVerifie -> "non_verifie"
            is fr.f4ioz.satcombo.station.GardeBandeTx.Verdict.Conforme -> "ok"
            else -> ""
        }).put("texte", fr.f4ioz.satcombo.station.GardeBandeTx.ligne(v, sat))
            .put("refus", (v as? fr.f4ioz.satcombo.station.GardeBandeTx.Verdict.Refus)?.message ?: "")
    }

    /** The CAT went through the network server (as connected, whatever the setting says since). */
    private val reseau: Boolean get() = station.catParReseau

    // ------------------------------------------------------------ the PTT

    val poste = EmissionPoste(object : EmissionPoste.Lien {
        override fun pret(): String? {
            val e = station.etat.value
            if (!e.catConnecte) return "poste non connecté (Réglages › Poste)"
            if (e.catModele != "IC9700") return "émission par SatMe : IC-9700 seulement"
            if (perteLien) return "le poste ne répond plus"
            if (reseau && !e.catSimule && !station.txReseauEffectif)
                return "émission par le réseau non autorisée (Réglages › Émission, sur le PC de la station)"
            // The power: over the limit (or unverifiable with the box ticked) → refused, and released while keyed (aCouper asks again).
            return station.refusPuissance() ?: refusQo100() ?: runCatching { gardeTrafic() }.getOrNull() ?: gardeBande(noter = true)
        }
        override fun joignable(): Boolean {
            val e = station.etat.value
            if (!e.catConnecte || perteLien) return false
            return !reseau || e.catSimule || station.icomReseau.session?.connecte == true
        }
        override suspend fun ptt(on: Boolean): Boolean = station.pttPoste(on)
    }, horloge).also { it.totMs = totMin * 60_000L }

    /** The rig silent while keyed (its TX state unread for 3 s): the link counts as lost. */
    @Volatile private var perteLien = false
    @Volatile private var reponduMs = 0L
    @Volatile private var lectureTxMs = 0L
    @Volatile private var lecturePoMs = 0L
    /** The rig's own TX state as read while SatMe keys it (null: unread). */
    @Volatile var posteEmet: Boolean? = null; private set
    /** The over going or just ended: the rig said it transmits at least once (true), was read but never said so (false), unread (null). */
    @Volatile var pttVuOver: Boolean? = null; private set
    /** The rig's ALC and Po (its scale, 0..255) as last read while keyed, and when. */
    @Volatile var alcLu: Int? = null; private set
    @Volatile var poLu: Int? = null; private set
    @Volatile var metresLusMs = Long.MIN_VALUE / 2; private set
    @Volatile private var lectureAlcMs = 0L

    @Volatile private var sortie: Sortie? = null
    @Volatile private var sortieErreur = ""
    private val echantillons = AtomicLong()
    private val trames = AtomicLong()
    private val ignorees = AtomicLong()
    @Volatile private var crete = 0.0
    @Volatile private var creteMs = 0L
    @Volatile private var microClient = ""
    @Volatile private var microDepuis = 0L

    /** The CAT disconnecting: the PTT released first, while the rig can still hear it. */
    init {
        station.avantCoupureCat = { if (poste.etat.emet || poste.offEnAttente) poste.relache("poste déconnecté") }
    }

    /**
     * Keys for [client]; null once keyed, else why not. Under a cap, the
     * level read must be under it first (written and read back by the CAT
     * loop, 1.5 s at most) — no keying at an unknown power.
     */
    fun appuie(client: String, distant: Boolean, adresse: String): String? {
        val nouveau = !poste.etat.emet
        if (nouveau) {
            poste.totMs = totMin * 60_000L
            perteLien = false
            puissanceAvant()?.let { return it }
            plafondAvant()?.let { return it }
        }
        val r = runBlocking { poste.appuie(client, distant, adresse) }
        if (r == null && nouveau) { pttVuOver = null; alcLu = null; poLu = null; metresLusMs = Long.MIN_VALUE / 2 }
        if (r == null) { reponduMs = horloge(); lectureTxMs = 0L; posteEmet = null; ouvreSortie() }
        // A new over: the level guard starts afresh.
        if (r == null && nouveau) { gardeNiv = fr.f4ioz.satcombo.domain.GardeNiveauQo100(gardeSeuilDb); gardeMessage = "" }
        return r
    }

    /**
     * « Puissance max » (watts, Réglages): the rig's power read again right before keying (the CAT loop, 1.5 s at most), then the
     * guard's verdict. No limit set: nothing asked of the rig. Over the limit, or unverifiable with « Bloquer si non vérifiable »
     * ticked: the PTT is refused with the reason.
     */
    private fun puissanceAvant(): String? {
        if (station.garde.limite() == null) return null
        val t0 = System.currentTimeMillis()
        station.puissanceARelire = true
        while (System.currentTimeMillis() < t0 + 1_500L && station.garde.tentativeMs < t0) Thread.sleep(50)
        return station.refusPuissance()
    }

    private fun plafondAvant(): String? {
        val cap = plafondPct
        if (cap >= 100) return null
        val max = PuissanceRf.niveau(cap)
        val lu = station.puissanceLue
        if (lu != null && lu <= max && horloge() - station.puissanceLueMs < 30_000L) return null
        station.puissanceAEcrire = minOf(lu ?: max, max)
        val fin = horloge() + 1_500L
        while (horloge() < fin) {
            Thread.sleep(50)
            val v = station.puissanceLue
            if (v != null && v <= max && station.puissanceAEcrire == null) return null
        }
        return "puissance non confirmée sous le plafond (" + cap + " %) : PTT refusé"
    }

    fun vie(client: String): Boolean = poste.vie(client)

    fun relache(raison: String) = runBlocking { poste.relache(raison) }

    /** Everything released now, waited for at most 1.5 s (SatMe-PC closing). */
    fun arreteTout(raison: String) {
        runBlocking { withTimeoutOrNull(1_500L) { poste.relache(raison) } }
        fermeSortie()
    }

    /** A few times a second: the guards, the rig's TX state read back, the microphone's way closed after an over. */
    fun tic() {
        val t = horloge()
        // LEILA while SatMe keys the rig on QO-100: released before anything else.
        if (poste.etat.emet && station.qo100.etat.value.auPoste && leila()) { relache("LEILA détectée : émission coupée"); return }
        // The satellite set below its lowest elevation (or the uplink gone out of it) while keyed: released.
        if (poste.etat.emet) runCatching { gardeTrafic() }.getOrNull()?.let { relache(it); return }
        if (poste.etat.emet && station.qo100.etat.value.auPoste) {
            val q = station.qo100.etat.value
            niveauQo100 = signauxQo100()?.let { fr.f4ioz.satcombo.sstv.NiveauSstvQo100.mesure(it, q.monteeHz + 300, q.monteeHz + 2_800) }
                ?: fr.f4ioz.satcombo.sstv.NiveauSstvQo100.Mesure(null, null)
            if (gardeNiveau) gardeTic(t)?.let { relache("garde de niveau : $it"); return }
        } else niveauQo100 = fr.f4ioz.satcombo.sstv.NiveauSstvQo100.Mesure(null, null)
        if (poste.etat.emet && t - lectureTxMs >= 500L) {
            lectureTxMs = t
            val lu = runBlocking { withTimeoutOrNull(1_000L) { runCatching { station.etatTxPoste() }.getOrNull() } }
            if (lu != null) { reponduMs = t; posteEmet = lu; pttVuOver = lu || pttVuOver == true } else if (t - reponduMs > 3_000L) perteLien = true
        }
        // The rig's own output meter while keyed (Icom 15 11, its scale), every 2 s: shown, never decisive.
        if (poste.etat.emet && t - lecturePoMs >= 2_000L) {
            lecturePoMs = t
            val po = runBlocking { withTimeoutOrNull(1_000L) { runCatching { station.poMetrePoste() }.getOrNull() } }
            station.garde.noteEmis(po)
            if (po != null) { poLu = po; metresLusMs = t }
        } else if (!poste.etat.emet) station.garde.noteEmis(null)
        // The ALC too (one more CI-V read every 2 s, between two Po readings): the « no modulation » diagnosis and the page's bargraph.
        if (poste.etat.emet && t - lectureAlcMs >= 2_000L && t - lecturePoMs >= 900L) {
            lectureAlcMs = t
            runBlocking { withTimeoutOrNull(1_000L) { runCatching { station.alcMetrePoste() }.getOrNull() } }?.let { alcLu = it; metresLusMs = t }
        }
        runBlocking { poste.tic() }
        if (!poste.etat.emet) {
            perteLien = false
            // The line kept warm for the next message (see [prechauffeSortie]) stays open while it is asked for; closed a few seconds after.
            if (sortie != null && horloge() > chaudJusquaMs) fermeSortie()
        }
    }

    /**
     * The level guard's look, keyed on QO-100: the RF power (the knob's
     * level, as dB under full) lowered by the guard's step; a cut's reason,
     * or null. The power known only once read back.
     */
    private fun gardeTic(t: Long): String? {
        val lu = station.puissanceLue ?: return null
        val gainDb = 10 * kotlin.math.log10(lu.coerceAtLeast(1) / PuissanceRf.MAX.toDouble())
        val minDb = 10 * kotlin.math.log10(1.0 / PuissanceRf.MAX)
        val d = gardeNiv.tic(niveauQo100.ecartDb, gainDb, minDb, t) ?: return null
        d.coupe?.let { gardeMessage = it; return it }
        val g = d.gainDb ?: return null
        val niveau = Math.round(PuissanceRf.MAX * Math.pow(10.0, g / 10)).toInt().coerceIn(1, lu)
        station.puissanceAEcrire = niveau
        gardeMessage = d.message.substringBefore(" : ") + " : puissance baissée à " + PuissanceRf.pourcent(niveau) + " %"
        return null
    }

    // ------------------------------------------------------------ the microphone

    private fun ouvreSortie() {
        if (sortie != null) return
        val e = station.etat.value
        // The card set is looked for by its name among those present: its number changes when it is plugged again (« CODEC [plughw:1,0] » → « [plughw:2,0] »).
        val nomCarte = carte.ifBlank { runCatching { carteDuPoste() }.getOrNull().orEmpty() }.ifBlank { null }
            ?.let { n -> fr.f4ioz.satcombo.audio.RepriseCarte.retrouve(n, runCatching { cartesPresentes().distinct() }.getOrDefault(emptyList())) ?: n }
        sortie = runCatching {
            fabriqueSortie?.invoke(reseau && !e.catSimule, nomCarte) ?: when {
                // The simulated rig: the samples counted, no card ever opened.
                e.catSimule -> SortieComptee("poste simulé")
                reseau -> SortieReseau(station)
                nomCarte != null -> SortieCarte(nomCarte)
                else -> null
            }
        }.getOrNull()
        sortieErreur = when {
            sortie != null -> ""
            reseau -> "son par le réseau indisponible"
            else -> "carte son du poste introuvable : le micro ne part pas (Réglages › Émission)"
        }
        if (reseau && !e.catSimule && !station.icomReseau.sonTxDemande)
            sortieErreur = "son d'émission non demandé à la connexion : reconnecter le poste après avoir autorisé l'émission par le réseau"
    }

    @Volatile private var chaudJusquaMs = 0L
    private val CHAUD_MS = 8_000L

    /**
     * Opens the sound path to the rig now, silent and unkeyed, and keeps it open [CHAUD_MS] after the last call: the card's line is then running
     * (and its 60 ms cushion primed) when the first samples of the next message come. Opened at the key's press instead, it started at the
     * time the card took to open (variable, long under load) and the whole message came out late.
     */
    fun prechauffeSortie() {
        // The sound card only: the network path (the rig's own LAN stream) opens with the key.
        if (reseau && !station.etat.value.catSimule) return
        chaudJusquaMs = horloge() + CHAUD_MS
        if (sortie == null && !poste.etat.emet) ouvreSortie()
    }

    /** « Libérer la carte son »: the warm line given up now; [tic] closes it within 200 ms when nothing is on the air. */
    fun libereSortie() { chaudJusquaMs = 0L }

    private fun fermeSortie() {
        val s = sortie ?: return
        sortie = null
        runCatching { s.ferme() }
    }

    /**
     * Samples made by SatMe itself (FT8/FT4) for [client], the PTT holder:
     * to the rig as the microphone's are; null when taken, else why not.
     */
    fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String? {
        if (!poste.tenuPar(client)) return "PTT non tenu"
        poste.vie(client)
        val s = sortie ?: return sortieErreur.ifBlank { "pas de sortie son vers le poste" }
        val err = s.pousse(pcm, n, taux)
        if (err != null) { sortieErreur = err; return err }
        echantillons.addAndGet(n.toLong())
        // The level that goes to the rig, as for the microphone: the page shows it, so that « no modulation » is seen at once.
        var c = 0.0
        for (i in 0 until n) { val a = kotlin.math.abs(pcm[i].toInt()) / 32768.0; if (a > c) c = a }
        val t = horloge()
        if (t - creteMs > 300L || c > crete) { crete = c; creteMs = t }
        return null
    }

    /** The meters read lately while keyed (3 s), for the FT8 page; null when none. */
    fun metresRecents(): fr.f4ioz.satcombo.station.Mesure? =
        if (poste.etat.emet && horloge() - metresLusMs < 3_000L) fr.f4ioz.satcombo.station.Mesure(alcLu, poLu) else null

    /** The output card switched to [nom] by the sound diagnosis: kept as the setting, the path opened again at the next over. */
    fun prendCarte(nom: String) {
        carte = nom
        if (!poste.etat.emet) fermeSortie()
    }

    /** The output card as it will be opened (the setting, else the rig's card), found again by its name among [presentes]. */
    fun carteVoulue(): String = carte.ifBlank { runCatching { carteDuPoste() }.getOrNull().orEmpty() }

    /**
     * What the page says under « Sortie » when the sound does not go to the card set as it is: the playback side found for a card
     * that only records (Windows: « Émission : Haut-parleurs (USB Audio CODEC) — trouvée d'après… »), or why none can be opened.
     * Empty on Linux (one name for both ways), by the network, simulated, and in the tests.
     */
    fun sortieNote(): String {
        if (fabriqueSortie != null || reseau || station.etat.value.catSimule) return ""
        (sortie as? SortieCarte)?.takeIf { it.nom != it.mixer }?.let { return "Émission : ${it.nom} — ${it.note}" }
        return runCatching { SortiesSonPc.prevue(carteVoulue())?.second }.getOrNull().orEmpty()
    }

    /** The playback mixers Java shows and their formats, for the operator to copy (read only: nothing is opened). */
    fun diagnosticSorties(): String = SortiesSonPc.diagnostic(carteVoulue())

    /** The error of the sound path, empty when none. */
    val erreurSortie: String get() = sortieErreur

    /** The sound sent to the rig by SatMe itself (FT8/FT4): the card, the level of the last second, the samples so far. */
    fun sonVers(): JSONObject {
        val t = horloge()
        return JSONObject().put("carte", sortie?.nom ?: carte.ifBlank { runCatching { carteDuPoste() }.getOrNull().orEmpty() })
            .put("creteDb", if (t - creteMs < 1_000L && crete > 0) Math.round(20 * Math.log10(crete) * 10) / 10.0 else JSONObject.NULL)
            .put("echantillons", echantillons.get()).put("erreur", sortieErreur)
    }

    /** Why the rig cannot be keyed now (not connected, not allowed, QO-100's rules), or null. */
    fun refus(): String? = posteLienPret() ?: (if (perteLien) "le poste ne répond plus" else null)

    /** A frame of microphone from [client]: to the rig while it holds the PTT, else dropped. */
    fun micro(client: String, l: SonDistant.Lue) {
        trames.incrementAndGet()
        var c = 0.0
        for (v in l.pcm) { val a = kotlin.math.abs(v.toInt()) / 32768.0; if (a > c) c = a }
        val t = horloge()
        if (t - creteMs > 300L || c > crete) { crete = c; creteMs = t }
        microClient = client
        if (!poste.tenuPar(client)) { ignorees.incrementAndGet(); return }
        poste.vie(client)
        val s = sortie ?: return
        s.pousse(l.pcm, l.pcm.size, l.rate)?.let { sortieErreur = it } ?: run { echantillons.addAndGet(l.pcm.size.toLong()) }
    }

    /**
     * Serves the microphone's WebSocket (the opening already answered): its
     * frames to [micro]; the socket closed while its client holds the PTT
     * releases it at once.
     */
    fun sertMicro(c: Socket, client: String) {
        runCatching { c.tcpNoDelay = true; c.soTimeout = 0 }
        val e = c.getInputStream()
        val s = c.getOutputStream()
        val verrou = Any()
        fun ecrit(b: ByteArray) = synchronized(verrou) { runCatching { s.write(b); s.flush() }.isSuccess }
        if (!ecrit(WebSocketPc.texte(JSONObject().put("t", "bonjour").put("micro", true).put("taux", 48_000).toString()))) return
        microDepuis = horloge()
        try {
            while (true) {
                val t = WebSocketPc.litTrame(e) ?: break
                when (t.opcode) {
                    WebSocketPc.BINAIRE -> SonDistant.litAmont(t.donnees)?.let { micro(client, it) }
                    WebSocketPc.TEXTE -> runCatching { JSONObject(String(t.donnees, Charsets.UTF_8)) }.getOrNull()?.let { m ->
                        if (m.optString("t") == "ping") ecrit(WebSocketPc.texte(JSONObject().put("t", "pong").put("c", m.optDouble("c"))
                            .put("emet", poste.tenuPar(client)).toString()))
                    }
                    WebSocketPc.PING -> ecrit(WebSocketPc.trame(WebSocketPc.PONG, t.donnees))
                    WebSocketPc.FERMETURE -> { ecrit(WebSocketPc.trame(WebSocketPc.FERMETURE, t.donnees.copyOf(minOf(2, t.donnees.size)))); break }
                }
            }
        } finally {
            if (poste.tenuPar(client)) relache("micro coupé")
        }
    }

    // ------------------------------------------------------------ RF power

    /** A new power, percent of the knob, held under the cap; the level asked (0..255). */
    fun reglePuissance(pct: Int): Int {
        val n = PuissanceRf.plafonne(PuissanceRf.niveau(pct), plafondPct)
        station.puissanceAEcrire = n
        return n
    }

    // ------------------------------------------------------------ the page

    /** The rig's TX frequency now (its uplink when the loop drives it, else the dial read), for the watts. */
    private fun frequenceTx(): Long? {
        station.bandeTxLue()?.let { return it }
        val ce = station.stationCat.etat.value
        return ce.monteeHz?.let { station.posteTxCat(it) } ?: ce.descenteHz
    }

    fun json(client: String?): JSONObject {
        val e = poste.etat
        val t = horloge()
        val ee = station.etat.value
        val lu = station.puissanceLue
        val f = frequenceTx()
        val o = JSONObject().put("ok", true)
            .put("poste", station.posteIc9700()).put("modele", ee.catModele).put("connecte", ee.catConnecte).put("simule", ee.catSimule)
            .put("liaison", if (reseau) "reseau" else "usb")
            .put("pret", posteLienPret() == null).put("pourquoi", posteLienPret() ?: "")
            .put("emet", e.emet).put("raison", e.raison).put("erreur", e.erreur).put("offEnAttente", poste.offEnAttente)
            .put("restant", poste.restantS(t) ?: JSONObject.NULL).put("tot", totMin)
            .put("posteEmet", posteEmet ?: JSONObject.NULL)
            .put("plafond", plafondPct).put("presets", JSONArray(PuissanceRf.PRESETS))
            .put("puissance", lu ?: JSONObject.NULL).put("pct", lu?.let { PuissanceRf.pourcent(it) } ?: JSONObject.NULL)
            .put("watts", if (lu != null && f != null) PuissanceRf.watts("IC9700", lu, f)?.let { Math.round(it * 10) / 10.0 } ?: JSONObject.NULL else JSONObject.NULL)
            .put("maxWatts", f?.let { PuissanceRf.maxWatts("IC9700", it) } ?: JSONObject.NULL)
            .put("hzTx", f ?: JSONObject.NULL)
            .put("puissanceMax", station.garde.json()).put("gardeBande", gardeBandeJson())
            .put("sortie", sortie?.nom ?: "").put("sortieErreur", sortieErreur)
            .put("sortieNote", sortieNote())
            .put("microDb", if (t - creteMs < 1_000L && crete > 0) Math.round(20 * Math.log10(crete) * 10) / 10.0 else JSONObject.NULL)
            .put("echantillons", echantillons.get()).put("trames", trames.get()).put("ignorees", ignorees.get())
            .put("reseauAutorise", station.txReseauAutorise).put("sonTxDemande", station.icomReseau.sonTxDemande)
            .put("carte", carte).put("carteDuPoste", runCatching { carteDuPoste() }.getOrNull() ?: "")
            .put("chienS", poste.chienMs / 1000.0)
            .put("txMarque", station.settings.icomTxMarque).put("txOctets", station.settings.icomTxOctets)
            .put("txMarqueDefaut", FormatTxReseau.MARQUE_DEFAUT)
            .put("qo100", JSONObject().put("ecart", niveauQo100.ecartDb ?: JSONObject.NULL).put("tropFort", (niveauQo100.ecartDb ?: -99.0) > 0.0)
                .put("refus", refusQo100() ?: "")
                .put("garde", JSONObject().put("on", gardeNiveau).put("seuil", gardeSeuilDb).put("message", gardeMessage)
                    .put("seuils", JSONArray(fr.f4ioz.satcombo.domain.GardeNiveauQo100.SEUILS))))
        if (e.emet) o.put("client", if (e.distant) "un autre appareil" + (if (e.adresse.isNotBlank()) " (" + e.adresse + ")" else "") else "la page de ce PC")
            .put("moi", client != null && client == e.client).put("depuisS", (t - e.depuisMs) / 1000)
        return o
    }

    private fun posteLienPret(): String? {
        val ee = station.etat.value
        if (!ee.catConnecte) return "poste non connecté (Réglages › Poste)"
        if (ee.catModele != "IC9700") return "émission par SatMe : IC-9700 seulement"
        if (reseau && !ee.catSimule && !station.txReseauEffectif) return "émission par le réseau non autorisée (Réglages › Émission, sur le PC de la station)"
        return station.refusPuissance() ?: refusQo100() ?: runCatching { gardeTrafic() }.getOrNull() ?: gardeBande(noter = false)
    }

    /**
     * The page's settings and power. [local]: asked from this PC, or from afar under « Prise en main complète à distance »
     * ([PriseEnMainPc]) — only then may the guards change. [distant]: from another machine: a guard is never switched off
     * from there (the level guard, the power limit, the « inverifiable » lock); the time-out and the cap stay clamped above zero.
     */
    fun reglage(q: Map<String, String>, local: Boolean, distant: Boolean = false): JSONObject {
        // The guards (network allowed, time-out, cap) and the rig's card: from this PC only; the power, from anyone.
        if (!local && listOf("reseau", "tot", "plafond", "carte", "garde", "gardeSeuil", "pwmax", "pwposte", "pwbloque", "pwramene").any { it in q })
            return JSONObject().put("ok", false).put("erreur", "ce réglage se change seulement sur le PC de la station")
        if (distant) PriseEnMainPc.refusGardeFou(q, sansZero = listOf("pwmax", "pwposte"), sansArret = listOf("garde", "pwbloque"))
            ?.let { return JSONObject().put("ok", false).put("erreur", it) }
        q["reseau"]?.let { v ->
            station.txReseauAutorise = v == "1"
            // Withdrawn: whatever is keyed is released at once.
            if (v != "1" && reseau) relache("émission par le réseau retirée")
        }
        q["tot"]?.toIntOrNull()?.let { totMin = it }
        q["plafond"]?.toIntOrNull()?.let { p ->
            plafondPct = p
            val max = PuissanceRf.niveau(plafondPct)
            station.puissanceLue?.takeIf { it > max }?.let { station.puissanceAEcrire = max }
        }
        q["carte"]?.let { carte = it }
        q["garde"]?.let { gardeNiveau = it == "1" }
        q["gardeSeuil"]?.toDoubleOrNull()?.let { gardeSeuilDb = it }
        q["pct"]?.toIntOrNull()?.let { reglePuissance(it) }
        // « Puissance max (W) »: empty = no limit. A value for the connected rig comes on top (the lower counts).
        q["pwmax"]?.let { station.garde.reglage.maxW = it.trim().replace(',', '.').toDoubleOrNull(); station.puissanceARelire = true }
        q["pwposte"]?.let { v -> station.garde.modele.takeIf { it.isNotBlank() }?.let { m -> station.garde.reglage.reglePoste(m, v.trim().replace(',', '.').toDoubleOrNull()) } }
        q["pwbloque"]?.let { station.garde.reglage.bloqueSiInverifiable = it == "1" }
        q["pwramene"]?.let { station.ramenePuissance()?.let { e -> return JSONObject().put("ok", false).put("erreur", e) } }
        q["lire"]?.let { station.puissanceARelire = true }
        return JSONObject().put("ok", true)
    }

    /** A capture of the radio's own software transmitting: analysed, its mark and size learnt when clear. */
    fun apprendsTrace(trace: ByteArray): JSONObject {
        val s = station.settings
        try {
            val b = AnalyseTraceTx.analyse(trace, s.icomPortControle, s.icomPortAudio)
            val o = JSONObject().put("ok", b.ok).put("message", b.message).put("paquets", b.paquets)
            if (!b.ok) return o.put("erreur", b.message)
            val taux = fr.f4ioz.satcombo.cat.icomreseau.CodecReseau.de(s.icomCodec).taux
            o.put("marques", JSONObject(b.marques.mapKeys { "%04x".format(it.key) })).put("tailles", JSONObject(b.tailles.mapKeys { it.key.toString() }))
                .put("longueurCoherente", b.longueurCoherente).put("compteSuit", b.compteSuit)
                .put("format", b.format?.name?.lowercase() ?: "").put("conforme", b.conforme(taux))
            b.demande?.let { d -> o.put("demande", JSONObject().put("actif", d.actif).put("codec", d.codec).put("taux", d.taux).put("tamponMs", d.tamponMs)) }
            val marque = b.marque; val octets = b.octets
            if (marque != null && octets != null && b.longueurCoherente) {
                s.icomTxMarque = marque; s.icomTxOctets = octets
                o.put("appris", true).put("marque", "%04x".format(marque)).put("octets", octets)
            }
            return o
        } catch (e: Exception) {
            return JSONObject().put("ok", false).put("erreur", "trace illisible")
        } finally { trace.fill(0) }
    }

    /** Starts the guards' loop (5 times a second). */
    fun demarre() {
        thread(isDaemon = true, name = "satme-tx-poste") {
            while (true) {
                runCatching { tic() }
                Thread.sleep(200)
            }
        }
    }

    // ------------------------------------------------------------ the ways to the rig

    /** Nothing opened: the samples counted (the simulated rig). */
    class SortieComptee(override val nom: String) : Sortie {
        val recus = AtomicLong()
        override fun pousse(pcm: ShortArray, n: Int, taux: Int): String? { recus.addAndGet(n.toLong()); return null }
        override fun ferme() {}
    }

    /** The rig's USB sound card, 48 kHz, a 60 ms cushion. */
    class SortieCarte(val mixer: String) : Sortie {
        /** The mixer really opened: the playback side found for [mixer] when that one only records (Windows). */
        @Volatile private var ouverte: fr.f4ioz.satcombo.audio.SortieSon.Ouverte<javax.sound.sampled.SourceDataLine>? = null
        /** Why nothing can be opened for [mixer], in plain words (no playback side, several): shown as it is. */
        @Volatile private var refus: String? = null
        override val nom: String get() = ouverte?.nom ?: mixer
        /** « stéréo 48 kHz, trouvée d'après … »: what was opened when it is not [mixer] in mono at 48 kHz; empty otherwise. */
        val note: String get() = ouverte?.let { o ->
            listOfNotNull(if (o.dApres.isNotEmpty()) "trouvée d'après la carte « ${o.dApres} »" else null,
                if (o.format.canaux != 1 || o.format.taux != TAUX) fr.f4ioz.satcombo.audio.SortieSon.libelle(o.format) else null).joinToString(", ")
        }.orEmpty()
        private val hp = HautParleurPc(TAUX, 0.06) {
            if (ModeDemo.actif) null else try {
                SortiesSonPc.ouvre(mixer, TAUX).also { o ->
                    ouverte = o
                    if (o.nom != mixer || o.format.canaux != 1 || o.format.taux != TAUX)
                        SortiesSonPc.journal("son d'émission : « ${o.nom} » ouverte en ${fr.f4ioz.satcombo.audio.SortieSon.libelle(o.format)}" +
                            (if (o.dApres.isNotEmpty()) " (carte réglée : « ${o.dApres} »)" else ""))
                }.ligne
            } catch (e: Exception) {
                if (e is fr.f4ioz.satcombo.audio.SortieSon.Refus) refus = e.message
                SortiesSonPc.journal("son d'émission : « $mixer » ne s'ouvre pas : ${e.message}\n" + SortiesSonPc.diagnostic(mixer))
                throw e
            }
        }
        private var reech: fr.f4ioz.satcombo.phonie.Reechantillonneur? = null
        override fun pousse(pcm: ShortArray, n: Int, taux: Int): String? {
            refus?.let { return it }
            // The card did not open (gone, renumbered, held): said at once, not played into nothing (« pas de modulation »).
            hp.echec?.let { if (!ModeDemo.actif) return "carte « " + fr.f4ioz.satcombo.domain.MemoirePoste.nomCourt(mixer) + " » : $it" }
            if (taux == TAUX) { hp.pousse(pcm, n); return null }
            val r = reech?.takeIf { it.entree == taux } ?: fr.f4ioz.satcombo.phonie.Reechantillonneur(taux, TAUX).also { reech = it }
            val y = r.pousse(pcm, n)
            hp.pousse(ShortArray(y.size) { (y[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }, y.size)
            return null
        }
        override fun ferme() = hp.ferme()
        companion object { const val TAUX = 48_000 }
    }

    /** The network link's TX stream. */
    class SortieReseau(private val station: StationPc) : Sortie {
        override val nom = "réseau (" + station.settings.icomHote + ")"
        override fun pousse(pcm: ShortArray, n: Int, taux: Int): String? = station.icomReseau.sonTx(pcm, n, taux)
        override fun ferme() = station.icomReseau.finSonTx()
    }
}

/** The arming lives in the engine (shared with Android, where it stays mandatory); the PC builds it with [manuel] = false: no word to type, ready as soon as the settings hold a valid callsign. */
typealias ArmementSession = fr.f4ioz.satcombo.station.ArmementSession
