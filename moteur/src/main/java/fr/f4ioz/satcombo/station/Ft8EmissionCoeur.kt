/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.domain.Ft8Montee
import fr.f4ioz.satcombo.domain.Ft8Occupation
import fr.f4ioz.satcombo.domain.Ft8Calage
import fr.f4ioz.satcombo.domain.Ft8CalageFreq
import fr.f4ioz.satcombo.domain.Ft8Onde
import fr.f4ioz.satcombo.domain.Ft8Pliage
import fr.f4ioz.satcombo.domain.Ft8Qso
import fr.f4ioz.satcombo.domain.Ft8Signal
import fr.f4ioz.satcombo.domain.Ft8Veille
import fr.f4ioz.satcombo.domain.Pileup
import fr.f4ioz.satcombo.domain.LocatorPartenaire
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * FT8 and FT4 on the air, the shared core (SatMe-PC, SatMe Android, TellusMe): it knows only
 * the decoder that listens ([Ft8Ecoute]) and the rig's TX ([Ft8Poste]: its PTT, its
 * guards, its way to the rig's sound path), never a platform. What belongs to a satellite
 * (the [Liaison], the time left before LOS, the start set by our own signal coming back)
 * stays optional: a terrestrial station leaves it at its defaults. The PC's cockpit sends
 * through it with `Ft8EmissionPc`.
 *
 * **One click, one message** (attended, never robotic — the condition
 * attached to the names FT8 and FT4): each click — a decoded line answered,
 * « Appeler CQ », « Envoyer le message choisi » — sends exactly one message,
 * in the next suitable slot, then the transmitter is disarmed. Nothing is
 * chained: no sequence that goes on by itself, no CQ repeated, no automatic
 * answer. What the other station sends only changes the message *proposed*
 * ([Ft8Qso]); the operator decides whether to send it. The page must also
 * say it is there ([vie]): closed or unreachable, the transmitter stops.
 *
 * Every rule of the rig's TX applies, being its PTT: the demonstration
 * (the [simule] flag) never keys anything — it simulates, the audio made and
 * counted, fake stations answering (`Ft8DemoPc`); QO-100's beacons and
 * LEILA, the network link's authorisation, the TX time-out, the power cap,
 * the other transmitters are the rig TX's. Here on top: the PC's
 * clock read from the stations (refused beyond ±0.5 s in FT4, ±1 s in FT8),
 * the decoder listening, a satellite with an uplink and the signal inside
 * its passband.
 */
open class Ft8EmissionCoeur(
    private val stockage: Stockage,
    private val ft8: Ft8Ecoute,
    /** The rig's TX; null: nothing can be keyed (the tests of the sequence alone). */
    private val poste: Ft8Poste?,
    private val moi: () -> String,
    private val carre: () -> String,
    /** Where the rig is: a satellite and its transponder, or terrestrial. */
    private val liaison: () -> Liaison = { Liaison() },
    private val horloge: () -> Long = System::currentTimeMillis,
    /** True: simulated (the demonstration), never a key. */
    private val simule: () -> Boolean = { false },
    /** Notes a finished contact in the log; null when noted, else why not. */
    private val noteur: (Ft8Qso.Fin, String, String, String?) -> String? = { _, _, _, _ -> "carnet indisponible" },
    /** The rig's data mode (USB-D); null: not switched (the tests of the sequence alone). */
    private val modeDonnees: ModeDonnees? = null,
    val cadence: Int = 48_000,
    /** The demonstration is on (the PC's): the automation's start-up tick is never applied then. Distinct from [simule], which a test may force. */
    private val demo: () -> Boolean = { false },
) {
    /**
     * The rig's data mode as the station switches it (`StationPc.basculeDonnees`):
     * whether it can, whether it is on, the mode it shows.
     */
    interface ModeDonnees {
        /** The connected rig's data mode is switched by SatMe (an IC-9700). */
        fun possible(): Boolean
        /** Keying may go ahead: the data mode is on when wanted. */
        fun pret(): Boolean
        /** The rig's mode as read (« USB-D »), null when unknown. */
        fun modePoste(): String?
        /** The flags SatMe set are back as they were (nothing to put back, or put back): the end of « Régler le niveau ». */
        fun remis(): Boolean = true
    }

    /** The rig's situation for an FT8/FT4 transmission. */
    data class Liaison(
        /** The satellite worked (null: terrestrial, the rig's own frequency). */
        val satellite: String? = null,
        /** The chosen transmitter has no uplink (a beacon, a downlink only): nothing to send to. */
        val sansMontee: Boolean = false,
        /** The rig's uplink and downlink dials (sky Hz) as the Doppler loop sets them. */
        val monteeHz: Long? = null,
        val descenteHz: Long? = null,
        /** An inverting transponder (LSB up, USB down). */
        val inverse: Boolean = false,
        val monteeBasHz: Long? = null,
        val monteeHautHz: Long? = null,
        val rangeRateKmS: Double = 0.0,
        /** A linear transponder (SSB through it); false: an FM satellite, where FT8/FT4 is not sent. */
        val lineaire: Boolean = true,
        /** When the pass of the satellite worked ends (UTC ms), null: not known. */
        val losMs: Long? = null,
    )

    val qso = Ft8Qso()

    // ------------------------------------------------------------ settings (this PC's)

    /** Our TX audio frequency, lowest tone (Hz). */
    var frequenceHz: Int
        get() = stockage.getInt("pc_ft8_tx_hz", 1500).coerceIn(BAS_HZ, HAUT_HZ)
        set(v) { stockage.edit().putInt("pc_ft8_tx_hz", v.coerceIn(BAS_HZ, HAUT_HZ)).apply() }
    /** « Garder la fréquence d'émission »: never moved by SatMe, even onto a clear spot. */
    var tient: Boolean
        get() = stockage.getBoolean("pc_ft8_tx_tient", false)
        set(v) { stockage.edit().putBoolean("pc_ft8_tx_tient", v).apply() }
    /**
     * « Aller sur la fréquence du correspondant »: during a contact, aim at the column where the partner was last heard.
     * Off (the default, 27/12/2026): we stay on our own frequency — the partner decodes the whole passband.
     */
    var suitPartenaire: Boolean
        get() = stockage.getBoolean("pc_ft8_tx_suit", false)
        set(v) { stockage.edit().putBoolean("pc_ft8_tx_suit", v).apply() }
    /** The audio level sent (dBFS of the peak), −30 to 0. */
    var niveauDb: Int
        get() = stockage.getInt("pc_ft8_tx_niveau", -12).coerceIn(-30, 0)
        set(v) { stockage.edit().putInt("pc_ft8_tx_niveau", v.coerceIn(-30, 0)).apply() }
    /** CQ in the even slots (« 1er » in WSJT-X) or the odd ones. */
    var pairCq: Boolean
        get() = stockage.getBoolean("pc_ft8_tx_pair", true)
        set(v) { stockage.edit().putBoolean("pc_ft8_tx_pair", v).apply() }
    var rrr: Boolean
        get() = stockage.getBoolean("pc_ft8_tx_rrr", false)
        set(v) { stockage.edit().putBoolean("pc_ft8_tx_rrr", v).apply(); qso.rrr = v }

    /**
     * « Mode données (USB-D) »: while transmitting is armed or FT4 is listened to, the rig goes to
     * USB-D / LSB-D (both bands in satellite mode) and takes its audio from
     * *DATA MOD*; its flags are put back after. On by default.
     */
    /** A finished contact is noted into the log on its own, once, as soon as the sequence ends (on by default; the card stays for a hand note when it fails). */
    var noterAuto: Boolean
        get() = stockage.getBoolean("pc_ft8_noter_auto", true)
        set(v) { stockage.edit().putBoolean("pc_ft8_noter_auto", v).apply() }
    @Volatile var dernierNote = ""; private set
    private var derniereNotee = ""

    /** A locator the log already holds for a callsign (or its bare callsign), null when none; set by Main. */
    @Volatile var locatorCarnet: (String) -> String? = { null }

    /** The sequence, for the tests. */
    val sequence: Ft8Qso get() = qso

    /** A contact that ended: noted at once (once per contact), the log's answer kept for the page. */
    private fun noteSiFini() {
        if (!noterAuto) return
        val f = qso.aNoter ?: return
        val cle = f.indicatif + "|" + ft8.mode + "|" + f.quandMs
        if (cle == derniereNotee) return
        derniereNotee = cle
        val err = note(null, null, null, null, "")
        dernierNote = if (err == null) f.indicatif + " noté au carnet (" + ft8.mode + ")" else f.indicatif + " : pas noté tout seul (" + err + ")"
    }

    var donnees: Boolean
        get() = stockage.getBoolean("pc_ft8_tx_donnees", true)
        set(v) { stockage.edit().putBoolean("pc_ft8_tx_donnees", v).apply() }

    init { qso.rrr = rrr; qso.departage = { c -> departage(c) } }

    // ------------------------------------------------------------ the pile-up (who to answer first)

    /** What the log knows (callsigns, countries, squares worked), set by Main from the log. */
    @Volatile var connu: () -> Pileup.Connu = { Pileup.Connu() }
        set(v) { field = v; connuLu = null }

    /**
     * [connu] read at most every [CONNU_MS], never in the first seconds of a slot (when an answer is being decided), the contacts noted here since
     * merged in at once. Main's [connu] reads and parses the whole log (4549 contacts, 1.7 MB: 140–400 ms measured on 14/12/2026) and it was
     * asked three to five times per 20 ms tick while a station called: the tick that had to answer ran past the 1.85 s a start is allowed,
     * the contact opened on the page and its first message left one slot late, or by the operator's click (F4LHZ, 144.174 MHz, 14/12).
     */
    @Volatile private var connuLu: Pair<Long, Pileup.Connu>? = null
    private val notesIci = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun connuVu(t: Long = horloge()): Pileup.Connu {
        val lu = connuLu
        val dans = Math.floorMod(t, duree())
        val c = if (lu != null && (t - lu.first < CONNU_MS || dans < CONNU_CALME_MS)) lu.second
            else runCatching { connu() }.getOrDefault(lu?.second ?: Pileup.Connu()).also { n ->
                connuLu = horloge() to n
                // What the log now holds needs no local copy any more (a contact since deleted from the log is not kept here).
                notesIci.keys.removeIf { it in n.recents }
            }
        if (notesIci.isEmpty()) return c
        return c.copy(indicatifs = c.indicatifs + notesIci.keys, recents = c.recents + notesIci.filterKeys { it !in c.recents })
    }
    /** Seconds before a station (its callsign, its locator) loses the satellite followed, null when none or not seen; set by Main. */
    @Volatile var restantLos: (Pileup.Appel) -> Long? = { null }

    /** The criteria ticked (default: a new country, the LOS, the strongest). */
    var pileCriteres: Set<Pileup.Critere>
        get() = stockage.getString("pc_ft8_pile_criteres", null)?.split(',')?.mapNotNull { Pileup.Critere.de(it) }?.toSet() ?: Pileup.DEFAUT
        set(v) { stockage.edit().putString("pc_ft8_pile_criteres", v.joinToString(",") { it.id }).apply() }
    /** Stations already worked are left out of the list (else they come last). */
    var pileIgnore: Boolean
        get() = stockage.getBoolean("pc_ft8_pile_ignore", false)
        set(v) { stockage.edit().putBoolean("pc_ft8_pile_ignore", v).apply() }
    /** Automatic, with « answer the first » ticked: once a contact is over, the best of those still calling is answered (off by default). */
    var pileSuivant: Boolean
        get() = stockage.getBoolean("pc_ft8_pile_suivant", false)
        set(v) { stockage.edit().putBoolean("pc_ft8_pile_suivant", v).apply() }
    /** A caller silent for this many slots has left the list. */
    var pilePurge: Int
        get() = stockage.getInt("pc_ft8_pile_purge", 4).coerceIn(1, 12)
        set(v) { stockage.edit().putInt("pc_ft8_pile_purge", v.coerceIn(1, 12)).apply() }

    // ------------------------------------------------------------ « already worked on this pass »

    /** AOS and LOS (UTC ms) of the satellite pass under way, null when none (QO-100, terrestrial, no satellite followed); set by Main. Off a pass the window is 30 minutes ([DoublonPassage]). */
    @Volatile var passage: () -> Pair<Long?, Long?> = { null to null }
    /**
     * The stations I really called (a message sent to them), « bare callsign|band » → when (UTC ms): « already called on this pass » (on this
     * band today, terrestrial) for the page, whether or not the contact reached the log. The band is empty on a satellite.
     */
    private val appeles = LinkedHashMap<String, Long>()
    private fun cleAppel(indicatif: String) = Pileup.base(indicatif) + "|" + (if (terrestre()) runCatching { bande() }.getOrNull().orEmpty() else "")

    /** The rig's band (ADIF, « 2m »), null when unknown; set by Main. Terrestrial, a station is « already worked » per band and UTC day. */
    @Volatile var bande: () -> String? = { null }

    /** Terrestrial: no satellite worked (the rig's own frequency, the direct mode). */
    fun terrestre(): Boolean = runCatching { liaison().satellite }.getOrNull() == null

    /**
     * Where « already worked / called » starts counting (option C chosen by the operator on 14/12): on a satellite, the pass under way
     * ([depuisPassage]: its AOS, else 30 minutes back); terrestrial, the start of the UTC day (with the contacts of the rig's band only,
     * [Pileup.connuDe]). A station noted on the previous pass is a new contact on this one; terrestrial, another band or the next day too.
     */
    fun depuisDoublon(t: Long = horloge()): Long =
        if (terrestre()) fr.f4ioz.satcombo.domain.DoublonPassage.debutJourUtc(t) else depuisPassage(t)

    /** The log as the pile-up uses it: only the contacts inside [depuisDoublon] take a station out of the calling lists (no 12-hour block). */
    private fun connuPile(t: Long): Pileup.Connu = connuVu(t).let { c -> val d = depuisDoublon(t); c.copy(recents = c.recents.filterValues { it >= d }) }
    /** The callsigns an automation skipped (bare callsign → when it was noted), so that the journal gets one line per station and pass, not one per slot. */
    private val sautes = HashMap<String, Long>()
    @Volatile var dernierSaut = ""; private set

    private fun notePartenaireAppele(partenaire: String, t: Long) {
        if (partenaire.isBlank()) return
        synchronized(appeles) { appeles[cleAppel(partenaire)] = t; while (appeles.size > 200) appeles.remove(appeles.keys.first()) }
    }

    /** Where this pass starts counting from (its AOS, else 30 minutes back). */
    fun depuisPassage(t: Long = horloge()): Long = passage().let { (aos, los) -> fr.f4ioz.satcombo.domain.DoublonPassage.depuis(t, aos, los) }

    /** The stations I called since [depuisDoublon] (bare callsign, when); terrestrial, on the rig's band only. */
    fun appelesPassage(t: Long = horloge()): List<Pair<String, Long>> {
        val d = depuisDoublon(t)
        val suffixe = cleAppel("X").substringAfter('|')
        return synchronized(appeles) { appeles.filter { it.value >= d && it.key.substringAfter('|') == suffixe }.map { it.key.substringBefore('|') to it.value } }
    }

    /** When [indicatif] was last written to the log on this pass (null: not). The log's recent contacts (12 h) are what [connu] holds. */
    fun contacteCePassage(indicatif: String, t: Long = horloge()): Long? =
        fr.f4ioz.satcombo.domain.DoublonPassage.quand(indicatif, connuVu(t).recents.map { it.key to it.value }, depuisDoublon(t), t)

    /** [indicatif] is the station of the contact under way or just ended (not yet replaced by another). */
    private fun partenaireDuContact(indicatif: String): Boolean =
        qso.etape != Ft8Qso.Etape.REPOS && Ft8Qso.memeStation(qso.partenaire, indicatif)

    /**
     * An automation (the answer to a caller) left [indicatif] alone because it was already worked on this pass: one journal line and a
     * word for the page, once per station and pass. Nothing is sent, nothing armed.
     */
    private fun noteSaut(indicatif: String, quand: Long, t: Long) {
        if (partenaireDuContact(indicatif)) return
        val b = Pileup.base(indicatif)
        // Once per station and pass: the pass's AOS when one is under way, else the 30-minute window.
        val deja = sautes[b]
        if (deja != null && deja >= depuisDoublon(t)) return
        sautes[b] = t
        if (sautes.size > 200) sautes.entries.removeAll { it.value < t - 3_600_000L }
        val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(quand))
        val ou = if (terrestre()) "aujourd'hui sur cette bande" else "sur ce passage"
        dernierSaut = "$indicatif laissé sans réponse automatique : déjà contacté $ou ($hm UTC)"
        val sat = runCatching { liaison().satellite }.getOrNull().orEmpty()
        ecritJournal(t, fr.f4ioz.satcombo.domain.JournalTx.ligneSaut(Ft8Qso.tranche(t, ft4()) * duree(), modeTx(), sat, indicatif, "déjà contacté $ou ($hm UTC)"))
    }

    /** The lines the pile-up and the automatic calls work from: read by the code only, a guessed line never starts a contact by itself. */
    private fun recus(t: Long, creneaux: Int): List<Ft8Qso.Recu> = ft8.entendus.asSequence().filter { !it.ap && it.mode == ft8.mode && t - it.tranche < creneaux * duree() }
        .map { Ft8Qso.Recu(it.texte, it.appelant, it.appele, it.locator, it.rapportDb, it.frequenceHz, it.tranche,
            Ft8Qso.estPaire(Ft8Qso.tranche(it.tranche, it.mode == "FT4"))) }.toList()

    private fun paysDe(c: String): String? = fr.f4ioz.satcombo.domain.Dxcc.entite(c)?.nom
    private fun kmDe(a: Pileup.Appel): Int? = a.locator?.let { fr.f4ioz.satcombo.domain.JournalPassage.distanceKm(carre(), it) }

    /** The stations calling now, as heard (nobody left out for what the log knows), not the partner of the contact under way. */
    private fun appelantsBruts(t: Long): List<Pileup.Appel> {
        val enQso = qso.etape != Ft8Qso.Etape.REPOS && qso.etape != Ft8Qso.Etape.FINI
        val lignes = recus(t, pilePurge + 2)
        // In a contact or a CQ, our own slots hold our own signal coming back: only the other slots count.
        return Pileup.appelants(lignes, moi()) { enQso && it.pair == qso.pair }
            .filter { a -> !enQso || qso.partenaire?.let { !Ft8Qso.memeStation(it, a.indicatif) } != false }
    }

    /** The stations calling now, best first (not the partner of the contact under way). */
    fun file(t: Long = horloge()): List<Pileup.Ligne> =
        Pileup.file(appelantsBruts(t), pileCriteres, connuPile(t), ::paysDe, ::kmDe, restantLos, t, duree(), pilePurge, pileIgnore)

    /** The caller picked by a key of the box (or the page): only shown selected in the list, nothing armed, nothing sent. */
    @Volatile private var appelantChoisi: String? = null

    /**
     * Picks [indicatif] among those calling now, as a look: the row is lit on the page and « Répondre » stays the operator's click.
     * False when it is not calling any more.
     */
    fun choisitAppelant(indicatif: String, t: Long = horloge()): Boolean {
        val b = Pileup.base(indicatif)
        if (file(t).none { Pileup.base(it.appel.indicatif) == b }) return false
        appelantChoisi = b; return true
    }

    /** The calls waiting, best first, as the box shows them: callsign and the seconds left with the satellite (null: unknown). */
    fun appelantsPourBoitier(t: Long = horloge()): List<Pair<String, Long?>> = file(t).map { it.appel.indicatif to it.restantS }

    /** Several answered my CQ in the same slots: the first of the list by the criteria. */
    private fun departage(toutes: List<Ft8Qso.Recu>): Ft8Qso.Recu? {
        val t = horloge()
        // Those already worked on this pass are left alone (journal line, no contact started): a CQ answered by the same station twice in a pass.
        val c = toutes.filter { r -> val d = contacteCePassage(r.appelant!!, t); if (d != null) noteSaut(r.appelant, d, t); d == null }
        if (c.isEmpty()) return null
        val par = c.groupBy { Pileup.base(it.appelant!!) }.mapValues { (_, l) -> l.maxByOrNull { it.tranche }!! }
        val appels = par.values.map { r -> Pileup.Appel(r.appelant!!, r.locator, r.snrDb, 0.0, r.frequenceHz, r.tranche, r.tranche, r.texte) }
        val premier = Pileup.file(appels, pileCriteres, connuPile(t), ::paysDe, ::kmDe, restantLos, t, duree(), 100, pileIgnore).firstOrNull() ?: return c.firstOrNull()
        return par[Pileup.base(premier.appel.indicatif)]
    }

    /** « Abandonner »: the contact dropped (the partner forgotten, nothing armed), from anyone, any time. */
    @Synchronized fun abandonne() {
        // Dropping a contact is not a stop of the automation: the message waiting goes, the station is left alone a few minutes, the rest goes on.
        arrete("contact abandonné", pauseAuto = false)
        qso.partenaire?.let { abandonnes[Ft8Qso.base(it)] = horloge() + 5 * 60_000L }
        qso.efface()
        departCq = false; departGuet = false; dernierTx = 0; essais = 0
    }

    /** « Passer au suivant »: the contact dropped and the best of those still calling answered (one message, armed, as a click). Null when armed, else why not. */
    @Synchronized fun suivant(): String? {
        val t = horloge()
        val ancien = qso.partenaire
        abandonne()
        val l = file(t).firstOrNull { ancien == null || Pileup.base(it.appel.indicatif) != Pileup.base(ancien) } ?: return "personne d'autre n'appelle"
        val r = recus(t, pilePurge + 2).filter { Pileup.base(it.appelant ?: "") == Pileup.base(l.appel.indicatif) }.maxByOrNull { it.tranche } ?: return "plus de ligne de ${l.appel.indicatif}"
        return repond(r)
    }

    private fun jsonPile(t: Long): JSONObject {
        val f = file(t)
        val lignes = JSONArray(f.map { l ->
            JSONObject().put("rang", l.rang).put("indicatif", l.appel.indicatif).put("locator", l.appel.locator ?: "").put("snr", l.appel.snrDb)
                .put("hz", l.appel.hz).put("texte", l.appel.texte).put("pays", l.pays ?: "").put("iso", fr.f4ioz.satcombo.domain.Dxcc.entite(l.appel.indicatif)?.iso ?: "")
                .put("km", l.km ?: JSONObject.NULL).put("nouveauPays", l.nouveauPays).put("nouveauCarre", l.nouveauCarre).put("deja", l.dejaContacte)
                .put("memePays", l.memePays).put("restantS", l.restantS ?: JSONObject.NULL).put("creneaux", l.creneaux)
                .put("depuisMs", t - l.appel.premiere).put("tranche", l.appel.derniere)
                .put("choisi", appelantChoisi == Pileup.base(l.appel.indicatif))
        })
        val fins = JSONArray(Pileup.fins(recus(t, 5), moi(), t, duree()).map { r ->
            JSONObject().put("indicatif", r.appelant ?: "").put("locator", r.locator ?: "").put("texte", r.texte).put("tranche", r.tranche)
                .put("pays", r.appelant?.let { paysDe(it) } ?: "")
        })
        return JSONObject().put("appelants", lignes).put("fins", fins)
            .put("criteres", JSONArray(pileCriteres.map { it.id })).put("ignore", pileIgnore).put("suivant", pileSuivant).put("purge", pilePurge)
            .put("tous", JSONArray(Pileup.Critere.values().map { JSONObject().put("id", it.id).put("libelle", it.libelle) }))
    }

    // ------------------------------------------------------------ automatic transmission

    /**
     * « Dérouler automatiquement » (WSJT-X's Auto Seq + Enable Tx): **ticked by default**, a setting of the station (the page's box, this
     * PC's page only). A click on a station starts the contact and the rest follows by itself (report, R-report, RR73, 73, noted); a call
     * addressed to me while nothing is under way is answered by itself, the best of the callers first. Only the operator's stop (STOP, Échap
     * while something is armed, « Annuler l'envoi », « Passer en phonie »), the PTT let go by another guard, a lost remote page and [autoMax]
     * pause it ([pause]) until his next click or « Reprendre l'auto »; the box stays ticked and the page says so in large. A guard of the
     * moment (a missed slot, the mode changed, the page gone, a refusal, an error) only drops the message it concerns (14/12, DF0FHK).
     * Unticked: one click, one message.
     */
    var autoMarche: Boolean
        get() = stockage.getBoolean(CLE_DEROULE, true)
        private set(v) { stockage.edit().putBoolean(CLE_DEROULE, v).apply() }
    /**
     * « Rester en auto après Arrêter »: **unticked by default** (the operator, 24/12/2026). The FT8/FT4 card's own stop ([arreteBouton]) cuts
     * the transmission and drops the contact, but does not pause the automation. Échap, the header's TX light and every guard pause as before.
     */
    var autoReste: Boolean
        get() = stockage.getBoolean("pc_ft8_tx_auto_reste", false)
        set(v) { stockage.edit().putBoolean("pc_ft8_tx_auto_reste", v).apply() }
    /** After [arreteBouton] with [autoReste]: the automation decides nothing before this instant (the slot under way stays silent). */
    private var autoPasAvantMs = 0L
    /** STOP or an error: nothing starts or goes on by itself until the operator's next click (or the box ticked again). */
    @Volatile var pause = false; private set
    /** Why the automation is paused and since when (ms), for the page's « AUTO EN PAUSE » and the journal; empty when not paused. */
    @Volatile var pauseRaison = ""; private set
    @Volatile var pauseMs = 0L; private set
    /** Stations the automation gave up on (silent): not answered again by itself for a while (base callsign → until, ms). */
    private val abandonnes = HashMap<String, Long>()
    /** Why the automation last stopped by itself, for the page. */
    @Volatile var autoRaison = ""; private set
    /** The messages the automation armed since the box was ticked. */
    @Volatile var autoCompte = 0; private set

    /** « Answer by itself »: the first station that answers my CQ, and the calls addressed to me while nothing is under way (best of the pile first). */
    /** The word of my directed CQ (« POTA », « DX »; empty: a plain CQ). */
    var motCq: String
        get() = stockage.getString("pc_ft8_tx_cq_mot", null) ?: ""
        set(v) { stockage.edit().putString("pc_ft8_tx_cq_mot", v.trim().uppercase().takeIf { Ft8Qso.MOT_CQ.matches(it) } ?: "").apply() }
    var autoReponse: Boolean
        get() = stockage.getBoolean("pc_ft8_tx_auto_rep", true)
        set(v) { stockage.edit().putBoolean("pc_ft8_tx_auto_rep", v).apply() }
    /** « Chain the contact's messages »: each answer of the partner brings the next message; no answer: the same again. */
    var autoEnchaine: Boolean
        get() = stockage.getBoolean("pc_ft8_tx_auto_seq", true)
        set(v) { stockage.edit().putBoolean("pc_ft8_tx_auto_seq", v).apply() }
    /** How many times a message is sent again when the partner does not answer (0 to 6). */
    var reessais: Int
        get() = stockage.getInt("pc_ft8_tx_auto_reessais", 3).coerceIn(0, 6)
        set(v) { stockage.edit().putInt("pc_ft8_tx_auto_reessais", v.coerceIn(0, 6)).apply() }
    /** « Repeat the CQ » until someone answers, at most [cqMax] times. */
    var cqRepete: Boolean
        get() = stockage.getBoolean("pc_ft8_tx_cq_rep", false)
        set(v) { stockage.edit().putBoolean("pc_ft8_tx_cq_rep", v).apply() }
    var cqMax: Int
        get() = stockage.getInt("pc_ft8_tx_cq_max", 10).coerceIn(1, 30)
        set(v) { stockage.edit().putInt("pc_ft8_tx_cq_max", v.coerceIn(1, 30)).apply() }
    /** The most messages the automation sends each time the box is ticked. */
    var autoMax: Int
        get() = stockage.getInt("pc_ft8_tx_auto_max", 20).coerceIn(1, 100)
        set(v) { stockage.edit().putInt("pc_ft8_tx_auto_max", v.coerceIn(1, 100)).apply() }
    /**
     * « Appeler tout seul un CQ d'un nouveau pays » / « d'un nouveau locator »: **unticked by default**. While nothing is under way (no contact,
     * no call waiting, no watch), the CQ of a station whose country (DXCC entity) or 4-character square is not in the log is answered by itself,
     * one station at a time, never one in a contact with another, never one already called or worked on this pass. Every bound of the
     * automation applies as it is ([autoMax], [reessais], the guards before keying, STOP, the page alive).
     */
    var autoCqPays: Boolean
        get() = stockage.getBoolean("pc_ft8_tx_auto_cq_pays", false)
        set(v) { stockage.edit().putBoolean("pc_ft8_tx_auto_cq_pays", v).apply() }
    var autoCqCarre: Boolean
        get() = stockage.getBoolean("pc_ft8_tx_auto_cq_carre", false)
        set(v) { stockage.edit().putBoolean("pc_ft8_tx_auto_cq_carre", v).apply() }
    /**
     * « Décodage anticipé » (FT4): the slot is read a first time before it ends, once every station on time has finished ([Ft8Ecoute.anticipe]),
     * so that its lines are on the page about 1.5 s sooner; the whole slot is read again at its end as before. Receive only. On by default.
     */
    var anticipe: Boolean
        get() = stockage.getBoolean("pc_ft8_anticipe", true)
        set(v) { stockage.edit().putBoolean("pc_ft8_anticipe", v).apply() }
    /** Tune's tone, seconds (1 to 10). */
    var tuneS: Int
        get() = stockage.getInt("pc_ft8_tx_tune_s", 3).coerceIn(1, 10)
        set(v) { stockage.edit().putInt("pc_ft8_tx_tune_s", v.coerceIn(1, 10)).apply() }

    /** « Watch »: a station (callsign) or a locator (2 or 4 characters) to answer once, as soon as it calls CQ or calls me. */
    data class Guet(val cible: String, val locator: Boolean, val depuisMs: Long)
    @Volatile var guet: Guet? = null; private set
    /** The automation was started by a CQ (the first answer moves to Tx2 with « answer the first »), not by an answer to a line. */
    private var departCq = false
    /** CQ messages still to send by repetition. */
    private var cqRestant = 0
    /** The contact's last message sent, its slot, and the times it was repeated. */
    private var dernierTx = 0
    private var dernierTxTranche = Long.MIN_VALUE
    private var essais = 0
    /** The message armed was armed by the automation: it may be changed for what the last slot brought. */
    private var armeAuto = false

    // ------------------------------------------------------------ a call that waits for the end of the station's contact

    /**
     * The operator clicked a station that is in a contact with another one: nothing is sent over that contact. The call waits, shown on the
     * page and cancellable, and goes (one message, as the click would have sent it) in the slot that follows the station's sign-off, or once
     * the pair has been silent for [Ft8Occupation.SILENCE] slots. Dropped after [ATTENTE_CRENEAUX] slots, at the pass's LOS, on STOP, when
     * the page is gone, the mode changed or the listening stopped. A second click on the same station calls it at once.
     */
    private class Attente(val indicatif: String, val locator: String?, var avec: String, val depuisMs: Long, val snrDb: Int, val hz: Int,
                          val tranche: Long, val pair: Boolean, val mode: String)
    @Volatile private var attente: Attente? = null
    /** A call is waiting for a station to finish its contact (the page must stay there). */
    val attend: Boolean get() = attente != null
    /** The station waited for, null when none. */
    val attenteDe: String? get() = attente?.indicatif

    /** The page's journal of what was decided without a click at that instant (a call that waited, an automatic call): newest last. */
    private val journalPage = ArrayDeque<Pair<Long, String>>()
    private fun dit(t: Long, texte: String) = synchronized(journalPage) { journalPage.addLast(t to texte); while (journalPage.size > 12) journalPage.removeFirst() }
    /** The journal's lines, oldest first (for the page and the tests). */
    fun journal(): List<String> = synchronized(journalPage) { journalPage.map { it.second } }

    /** The contact [indicatif] is in with another station than me, null when it is free. */
    private fun occupation(indicatif: String, t: Long): Ft8Occupation.Contact? =
        Ft8Occupation.contact(recus(t, Ft8Occupation.SILENCE + 3), indicatif, moi(), t, duree())

    /** « Annuler » the call that waits (from anyone: nothing is sent). */
    @Synchronized fun annuleAttente(pourquoi: String = "annulé") {
        val a = attente ?: return
        attente = null
        dit(horloge(), "appel en attente de ${a.indicatif} abandonné : $pourquoi")
    }

    /** Often: the call that waits is dropped when it must be, else sent once its station is free and nothing of mine is under way. */
    private fun attenteAuTic(t: Long) {
        val a = attente ?: return
        val fin = when {
            ft8.mode != a.mode -> "mode changé"
            !ft8.enMarche -> "écoute arrêtée"
            t - a.depuisMs > ATTENTE_CRENEAUX * duree() -> "toujours en contact après " + (ATTENTE_CRENEAUX * duree() / 1000) + " s"
            runCatching { liaison().losMs }.getOrNull()?.let { t >= it } == true -> "fin du passage"
            t - vieMs > VIE_MS -> "page SatMe fermée ou injoignable"
            else -> null
        }
        if (fin != null) { annuleAttente(fin); return }
        // A message of mine waits or goes, a contact of mine is under way or still to note: the call waits for that too.
        if (arme || enCours != null || qso.aNoter != null) return
        if (qso.partenaire != null && qso.etape != Ft8Qso.Etape.REPOS && qso.etape != Ft8Qso.Etape.FINI) return
        occupation(a.indicatif, t)?.let { a.avec = it.avec; return }
        attente = null
        // Its newest line gives the slots it sends in, its level and its column.
        val b = Pileup.base(a.indicatif)
        val der = recus(t, Ft8Occupation.SILENCE + 3).filter { it.appelant?.let { c -> Pileup.base(c) } == b }.maxByOrNull { it.tranche }
        val r = Ft8Qso.Recu("CQ " + a.indicatif + (a.locator?.let { " $it" } ?: ""), a.indicatif, null, a.locator, der?.snrDb ?: a.snrDb,
            der?.frequenceHz ?: a.hz, der?.tranche ?: a.tranche, der?.pair ?: a.pair)
        prepare(t)
        val err = qso.repond(r, t) ?: run {
            departOperateur()
            departCq = false; departGuet = false; dernierTx = 0; essais = 0; cqRestant = 0
            choisitFrequence()
            arme(t)
        }
        dit(t, if (err == null) "${a.indicatif} a fini son contact avec ${a.avec} : appel au prochain créneau" else "appel en attente de ${a.indicatif} abandonné : $err")
    }

    /** The page is alive and the automation has something to do (the PC page keeps asking). */
    val autoActif: Boolean get() = autoMarche && !pause && (guet != null || cqRestant > 0 || autoReponse ||
        (qso.etape != Ft8Qso.Etape.REPOS && qso.etape != Ft8Qso.Etape.FINI &&
            (if (qso.partenaire == null) autoReponse else autoEnchaine || autoReponse)))

    /** The « Dérouler automatiquement » box: [on] false switches it off. Only from the PC's own page ([locale]). */
    @Synchronized fun metAuto(on: Boolean, locale: Boolean): String? {
        if (!on) { autoMarche = false; coupeAuto("déroulement automatique arrêté"); return null }
        if (!locale) return "le déroulement automatique se coche depuis la page de ce PC, pas à distance"
        if (moi().isBlank()) return "indicatif de la station manquant (Réglages › Station)"
        val etaitEnPause = pause
        autoMarche = true; autoCompte = 0; autoRaison = ""; finPause(if (etaitEnPause) "reprise par l'opérateur" else null)
        return null
    }

    /** Everything automatic paused (the box stays ticked): the watch and the CQ repeats dropped; the operator's next click starts again. */
    @Synchronized private fun coupeAuto(pourquoi: String) {
        if (autoMarche || guet != null || cqRestant > 0) autoRaison = pourquoi
        if (autoMarche && !pause) {
            val t = horloge()
            pauseRaison = pourquoi; pauseMs = t
            dit(t, "émission automatique en pause : $pourquoi")
            ecritJournal(t, fr.f4ioz.satcombo.domain.JournalTx.lignePause(t, modeTx(), pourquoi))
        }
        pause = true; guet = null; cqRestant = 0; armeAuto = false
        // STOP, a refusal, an error: the call that waited is dropped too.
        if (attente != null) annuleAttente(pourquoi)
    }

    /** A new contact starts by the operator's hand: the pause ends and the count of automatic messages starts again. */
    private fun departOperateur() { finPause(if (pause && autoMarche) "clic de l'opérateur" else null); autoCompte = 0; autoRaison = "" }

    /** The pause over ([comment]: why, journalled; null: nothing to say). */
    private fun finPause(comment: String?) {
        if (pause && comment != null) {
            val t = horloge()
            dit(t, "émission automatique reprise : $comment")
            ecritJournal(t, fr.f4ioz.satcombo.domain.JournalTx.ligneReprise(t, modeTx(), comment))
        }
        pause = false; pauseRaison = ""; pauseMs = 0L
    }

    /** The contact given up on without any stop (the partner is silent): forgotten, its station left alone for a few minutes. */
    private fun fermeContact(raison: String) {
        qso.partenaire?.let { abandonnes[Ft8Qso.base(it)] = horloge() + 5 * 60_000L }
        qso.efface()
        departCq = false; departGuet = false; dernierTx = 0; essais = 0
        autoRaison = raison
    }

    /** Watch a station or a locator; null when watched, else why not. */
    @Synchronized fun guette(texte: String): String? {
        val c = texte.trim().uppercase()
        if (c.isEmpty()) { guet = null; return null }
        if (!autoMarche) return "guet : cocher « Dérouler automatiquement » d'abord"
        val loc = Regex("[A-R]{2}([0-9]{2})?").matches(c)
        if (!loc && !Regex("[A-Z0-9/]{3,12}").matches(c)) return "indicatif ou locator à deux ou quatre caractères attendu : « $texte »"
        if (!loc && Ft8Qso.base(c) == Ft8Qso.base(moi())) return "c'est ton propre indicatif"
        guet = Guet(c, loc, horloge())
        return null
    }

    private fun compteLimites(t: Long): Boolean {
        if (autoCompte >= autoMax) { coupeAuto("limite atteinte : $autoMax messages automatiques, un clic pour reprendre"); return true }
        return false
    }

    // ------------------------------------------------------------ state

    /** Armed by one click: exactly one message waits for its slot, then this goes false again. */
    @Volatile var arme = false; private set
    /** The message the click armed (text and Tx number), fixed at the click whatever is heard since. */
    private var texteArme: String? = null
    private var txArme = 0
    private var armeMs = 0L
    @Volatile var raison = ""; private set
    @Volatile var erreur = ""; private set
    /** The mode the transmitter was armed in: changed under it, it stops. */
    private var modeArme = "FT4"
    private var derniereTranche = Long.MIN_VALUE
    @Volatile private var vieMs = 0L
    @Volatile var envois = 0; private set
    /** The last messages sent (slot, text, partner), for the page's « Reprendre le QSO » (read only: nothing is ever sent from it). */
    private class EnvoiRecent(val tranche: Long, val texte: String, val partenaire: String, val hz: Int = 0, val mode: String = "")
    private val envoisRecents = ArrayDeque<EnvoiRecent>()
    private fun envoisRecentsJson(): JSONArray = synchronized(envoisRecents) {
        JSONArray(envoisRecents.map { JSONObject().put("tranche", it.tranche).put("texte", it.texte).put("partenaire", it.partenaire).put("hz", it.hz).put("mode", it.mode) })
    }
    /** The demonstration's fake stations, told what we « sent ». */
    /** The journal of the transmissions (a line of [fr.f4ioz.satcombo.domain.JournalTx], the slot's start): set by the PC, never allowed to disturb a transmission. */
    @Volatile var journalTx: ((Long, String) -> Unit)? = null
    /** The rig's dial (down, up) in Hz when known: for the journal. */
    @Volatile var dialHz: () -> Pair<Long?, Long?> = { null to null }
    /** The last message really sent, for the page and the journal's reader (additive key « dernierEnvoi »). */
    @Volatile private var dernierEnvoi: JSONObject? = null
    /** Our messages sent, waiting for their return to be decoded: the journal gets its RX line then. */
    private class Attendu(val tranche: Long, val texte: String, val tonHz: Int, val cibleHz: Int, val mode: String, val sat: String)
    private val attendus = ArrayDeque<Attendu>()

    /** Where the traffic sits against the window's middle ([fr.f4ioz.satcombo.domain.CentreActivite]); null: not enough stations. Display only. */
    private fun centreActiviteJson(): Any {
        val t = horloge()
        val c = fr.f4ioz.satcombo.domain.CentreActivite.calcule(ft8.entendus.filter { it.mode == ft8.mode }
            .map { fr.f4ioz.satcombo.domain.CentreActivite.Decode(it.appelant, it.tranche, it.frequenceHz) }, moi(), t, BAS_HZ, HAUT_HZ) ?: return JSONObject.NULL
        return JSONObject().put("medianeHz", c.medianeHz).put("q1", c.q1).put("q3", c.q3).put("n", c.n).put("ecartHz", c.ecartHz)
            .put("centreFenetreHz", c.centreFenetreHz).put("couleur", c.couleur)
    }

    private fun ecritJournal(t: Long, ligne: String) { runCatching { journalTx?.invoke(t, ligne) } }

    /** Sent: the TX line, the return awaited. */
    private fun journaliseEnvoi(e: Emission) = runCatching {
        runCatching { ft8.noteEmission(e.debutTrancheMs) }
        val sat = runCatching { liaison().satellite }.getOrNull().orEmpty()
        val (dl, ul) = runCatching { dialHz() }.getOrDefault(null to null)
        ecritJournal(e.debutTrancheMs, fr.f4ioz.satcombo.domain.JournalTx.ligneTx(e.debutTrancheMs, modeTx(), sat, e.texte, e.partenaire, e.hz, e.tonHz, e.cibleHz,
            e.source, e.appliqueHz, e.chaineHz, e.inatteignableHz, e.calageTxMs, dl, ul))
        dernierEnvoi = JSONObject().put("tranche", e.debutTrancheMs).put("texte", e.texte).put("partenaire", e.partenaire).put("choisiHz", e.hz).put("tonHz", e.tonHz)
            .put("cibleHz", e.cibleHz).put("source", e.source).put("calageFreqHz", e.appliqueHz).put("inatteignableHz", e.inatteignableHz).put("calageTxMs", e.calageTxMs)
            .put("anormal", Math.abs(e.appliqueHz - (e.cibleHz - e.hz)) > 500).put("chaineHz", e.chaineHz ?: JSONObject.NULL)
        if (sat.isNotEmpty()) { attendus.addLast(Attendu(e.debutTrancheMs, e.texte, e.tonHz, e.cibleHz, modeTx(), sat)); while (attendus.size > 20) attendus.removeFirst() }
    }

    /** Our returns decoded since: one RX line each (once). */
    private fun journaliseRetours() {
        if (attendus.isEmpty()) return
        val moiB = Ft8Qso.base(moi()); if (moiB.isBlank()) return
        val it = attendus.iterator()
        val vus = ft8.entendus
        while (it.hasNext()) {
            val a = it.next()
            val moi = vus.firstOrNull { x -> x.mode == a.mode && x.tranche == a.tranche && x.appelant?.let { c -> Ft8Qso.base(c) } == moiB && Ft8Calage.memeMessage(x.texte, a.texte) }
            if (moi != null) {
                ecritJournal(a.tranche, fr.f4ioz.satcombo.domain.JournalTx.ligneRx(a.tranche, a.mode, a.sat, a.texte, Math.round(moi.frequenceHz.toDouble()).toInt(), moi.decalageS, moi.rapportDb, a.tonHz, a.cibleHz))
                it.remove()
            } else if (horloge() - a.tranche > 60_000L) it.remove()
        }
    }

    @Volatile var auEnvoi: ((texte: String, debutTranche: Long, hz: Int) -> Unit)? = null

    // ------------------------------------------------------------ the start of our transmission, set by our own signal heard again

    /** Where the last message's sound was planned to start in its slot (ms): the nominal start plus the correction, or later when it had to wait. */
    @Volatile var dernierDepartMs = 0L; private set

    /** What we sent, for the measure: its mode, its slot, its text, how much later than the nominal start it was planned (ms). */
    private class Envoye(val mode: String, val tranche: Long, val texte: String, val planifieMs: Long, val hz: Int = 0, val appliqueHz: Int = 0, val satellite: Boolean = false,
                         val tonHz: Int = hz + appliqueHz, val cibleHz: Int = hz)
    private val envoyes = ArrayDeque<Envoye>()
    /** When the correction was last changed, by mode: only what was sent after counts for the next measure. */
    private val calageChangeMs = HashMap<String, Long>()
    @Volatile private var calageVerifieMs = 0L
    private val calageFreqChangeMs = HashMap<String, Long>()
    @Volatile private var calageFreqVerifieMs = 0L

    // ------------------------------------------------------------ the frequency's correction (twin of the time's)

    // Kept per receive chain (the receiver's offset is not the rig's); the rig's keeps the key used before the choice existed.
    private fun cleCalageFreq(mode: String, cle: String = ft8.sourceRx) = "pc_ft8_calage_freq_" + mode.lowercase() + fr.f4ioz.satcombo.domain.SourceFt8.suffixe(cle)
    private fun cleChaine() = CLE_CHAINE + fr.f4ioz.satcombo.domain.SourceFt8.suffixe(ft8.sourceRx)
    private fun cleChaineSat() = CLE_CHAINE_SAT + fr.f4ioz.satcombo.domain.SourceFt8.suffixe(ft8.sourceRx)

    /** The offset (audio Hz, inside ±[Ft8CalageFreq.BORNE_HZ]) added to the tone really keyed on a satellite, by mode; the chosen frequency is never touched. */
    var calageFreqHz: Int
        get() = stockage.getInt(cleCalageFreq(modeTx()), 0).coerceIn(-Ft8CalageFreq.BORNE_HZ, Ft8CalageFreq.BORNE_HZ)
        private set(v) { stockage.edit().putInt(cleCalageFreq(modeTx()), Ft8CalageFreq.borne(v)).apply() }

    /** « Caler la fréquence d'émission »: on unless the operator turns it off. */
    var calageFreqAuto: Boolean
        get() = stockage.getBoolean(CLE_CALAGE_FREQ_AUTO, true)
        set(v) { stockage.edit().putBoolean(CLE_CALAGE_FREQ_AUTO, v).apply() }

    /** Back to zero for both modes (the satellite or the transmitter changed, or the operator's button). */
    @Synchronized fun remetCalageFreq() {
        // Both chains: the satellite changed for each of them.
        for (m in listOf("FT4", "FT8")) {
            for (c in listOf(fr.f4ioz.satcombo.domain.SourceFt8.POSTE, fr.f4ioz.satcombo.domain.SourceFt8.SDR)) stockage.edit().putInt(cleCalageFreq(m, c), 0).apply()
            calageFreqChangeMs[m] = horloge()
        }
        for (c in listOf(fr.f4ioz.satcombo.domain.SourceFt8.POSTE, fr.f4ioz.satcombo.domain.SourceFt8.SDR))
            stockage.edit().remove(CLE_CHAINE + fr.f4ioz.satcombo.domain.SourceFt8.suffixe(c)).apply()
        cleCorrigee = null
    }

    /** The offset in force: only on a satellite (terrestrial: the tone is the chosen one). */
    private fun decalageFreqActif(): Int = if (runCatching { liaison().satellite }.getOrNull() != null) calageFreqHz else 0

    /** The audio tone to key now: the chosen frequency, plus the offset on a satellite. */
    private fun tonTxHz(): Int = Ft8CalageFreq.tonHz(frequenceHz, decalageFreqActif(), BAS_HZ, HAUT_HZ)

    fun bilanCalageFreq(t: Long = horloge()): Ft8CalageFreq.Bilan? = Ft8CalageFreq.bilan(mesuresCalageFreq(t))

    private fun mesuresCalageFreq(t: Long): List<Ft8CalageFreq.Mesure> {
        val mode = modeTx(); val moiB = Ft8Qso.base(moi())
        if (moiB.isBlank()) return emptyList()
        val entendus = ft8.entendus.filter { it.mode == mode }
        // Only what the chain heard now heard back: the other chain's returns sit at its own offset.
        val depuis = maxOf(calageFreqChangeMs[mode] ?: 0L, t - 40 * 60_000L, ft8.sourceDepuisMs)
        return Ft8CalageFreq.recentes(envoyes.filter { it.mode == mode && it.satellite && it.tranche >= depuis }.mapNotNull { e ->
            // Our own message, not another operator's with our callsign: the same slot, the same text.
            val moi = entendus.firstOrNull { it.tranche == e.tranche && it.appelant?.let { a -> Ft8Qso.base(a) } == moiB && Ft8Calage.memeMessage(it.texte, e.texte) } ?: return@mapNotNull null
            Ft8CalageFreq.Mesure(e.tranche, moi.frequenceHz, e.tonHz, e.cibleHz)
        })
    }

    /**
     * The audio column to land on: the frequency of the station answered (the partner of the contact under way, as last heard), else the
     * frequency chosen (a CQ, nothing heard of the partner yet).
     */
    fun colonneCibleHz(t: Long = horloge()): Int = colonne(t).first

    /** The column aimed at and where it comes from: « partenaire » (its latest line heard) or « choisie » (the red line). */
    private fun colonne(t: Long): Pair<Int, String> {
        if (!suitPartenaire || tient) return frequenceHz to "choisie"
        val p = qso.partenaire?.takeIf { qso.etape != Ft8Qso.Etape.REPOS && qso.etape != Ft8Qso.Etape.FINI }?.let { Ft8Qso.base(it) }
        val moiB = Ft8Qso.base(moi())
        if (p != null) {
            // Its column as last heard, its lines to us first (a CQ of the same station may sit elsewhere: the satellite's drift); the newest of them.
            val siens = ft8.entendus.filter { !it.ap && it.mode == ft8.mode && t - it.tranche < 8 * duree() && it.appelant?.let { a -> Ft8Qso.base(a) } == p && p != moiB }
            (siens.filter { it.appele?.let { a -> Ft8Qso.base(a) } == moiB }.maxByOrNull { it.tranche } ?: siens.maxByOrNull { it.tranche })
                ?.let { l ->
                    val c = l.frequenceHz.coerceIn(BAS_HZ, HAUT_CIBLE_HZ)
                    // Too high a tone for the rig's TX audio: our own frequency instead (the partner decodes the whole passband).
                    val chaine = Ft8CalageFreq.recentes(mesuresCalageFreq(t)).lastOrNull()?.chaineHz ?: 0
                    if (Ft8CalageFreq.suitColonne(c, chaine)) return c to "partenaire"
                }
        }
        return frequenceHz to "choisie"
    }

    private var satelliteCalage: String? = null
    /** What the offset was last worked out from (newest measure, target, chosen frequency, satellite): it moves once per new fact, never again on the same. */
    private var cleCorrigee: List<Any?>? = null
    /** The partner the offset was last aimed at: another one is a change of column, taken whole at once. */
    private var partenaireCalage: String? = null

    /** The chain offset last measured on this satellite (Hz, when), kept for a few minutes after a pause or a restart. */
    private fun chaineMemorisee(sat: String): Pair<Int, Long>? {
        if (stockage.getString(cleChaineSat(), null) != sat) return null
        val p = stockage.getString(cleChaine(), null)?.split(",") ?: return null
        if (p.size != 2) return null
        return (p[0].toIntOrNull() ?: return null) to (p[1].toLongOrNull() ?: return null)
    }

    /**
     * Often, never during a transmission (and once more at the very start of one, [force]): the offset goes toward the one that puts the next
     * return on the target column ([Ft8CalageFreq.correction]), once for each new fact (a message heard again, another target, another frequency);
     * reset when the satellite (or the transponder's sense) changes.
     */
    private fun calageFreqAuTic(t: Long, force: Boolean = false) {
        val sat = runCatching { liaison() }.getOrNull()?.let { l -> l.satellite?.let { it + (if (l.inverse) "|inv" else "") } }
        if (sat != null && sat != satelliteCalage) {
            if (satelliteCalage != null || stockage.getString(CLE_CALAGE_FREQ_SAT, null) != sat) remetCalageFreq()
            satelliteCalage = sat; stockage.edit().putString(CLE_CALAGE_FREQ_SAT, sat).apply()
        }
        if (sat == null || !calageFreqAuto || (enCours != null && !force) || (!force && t - calageFreqVerifieMs < 1_000L)) return
        calageFreqVerifieMs = t
        val mes = mesuresCalageFreq(t)
        mes.lastOrNull()?.let { stockage.edit().putString(cleChaineSat(), sat).putString(cleChaine(), it.chaineHz.toString() + "," + it.tranche).apply() }
        val cible = colonneCibleHz(t)
        val partenaire = qso.partenaire?.takeIf { qso.etape != Ft8Qso.Etape.REPOS && qso.etape != Ft8Qso.Etape.FINI }?.let { Ft8Qso.base(it) }
        val cle = listOf(mes.lastOrNull()?.tranche, cible, frequenceHz, sat, partenaire)
        if (cle == cleCorrigee) return
        cleCorrigee = cle
        // Before any measure: the satellite's last offset, remembered, stands in.
        val autre = partenaire != null && partenaire != partenaireCalage
        partenaireCalage = partenaire
        val nouveau = Ft8CalageFreq.correction(calageFreqHz, cible, frequenceHz, mes, t + duree(), BAS_HZ, HAUT_CIBLE_HZ, chaineMemorisee(sat), autre)
        if (nouveau != calageFreqHz) calageFreqHz = nouveau
    }

    /** What the page reads: additive keys. */
    private fun calageFreqJson(t: Long): JSONObject {
        val mes = mesuresCalageFreq(t); val b = Ft8CalageFreq.bilan(mes)
        val l = runCatching { liaison() }.getOrDefault(Liaison())
        val cible = colonneCibleHz(t)
        val o = JSONObject().put("hz", calageFreqHz).put("actif", decalageFreqActif()).put("auto", calageFreqAuto)
            .put("satellite", l.satellite != null).put("borne", Ft8CalageFreq.BORNE_HZ)
            .put("montee", Ft8CalageFreq.decalageMontee(decalageFreqActif(), l.inverse)).put("inverse", l.inverse)
            .put("tonHz", tonTxHz()).put("colonneHz", cible)
        // « Abnormal » is about the chain (the rig off frequency), not about the aim: answering a station far from the red line moves the
        // offset by that distance on purpose (seen on 2026-11-22: +813 and +1212 Hz while answering, the chain itself at 70 Hz).
        o.put("anormal", Math.abs(calageFreqHz - (cible - frequenceHz)) > 500)
        val der = mes.lastOrNull() ?: return o.put("mesure", false)
        o.put("inatteignableHz", Ft8CalageFreq.inatteignable(cible, der.chaineHz, BAS_HZ, HAUT_CIBLE_HZ))
        // Live: the newest return against the column it was aimed at, and where the next one should fall (the correction in force).
        return o.put("mesure", true).put("n", b!!.n).put("tranches", b.tranches).put("coherent", b.coherent)
            .put("erreurHz", der.erreurHz).put("retourHz", der.retourHz).put("dispersionHz", Math.round(b.dispersionHz * 10) / 10.0)
            .put("chaineHz", der.chaineHz).put("cibleHz", Ft8CalageFreq.ideal(cible, frequenceHz, der.chaineHz, BAS_HZ, HAUT_CIBLE_HZ))
    }

    private fun modeTx() = if (ft4()) "FT4" else "FT8"
    private fun cleCalage(mode: String) = "pc_ft8_calage_tx_" + mode.lowercase()

    /** The correction of the start (ms, < 0: earlier), kept by mode; inside [calageMinMs]..[Ft8Calage.MAX_MS]. */
    var calageTxMs: Long
        get() = stockage.getInt(cleCalage(modeTx()), 0).toLong().coerceIn(calageMinMs, Ft8Calage.MAX_MS)
        private set(v) {
            stockage.edit().putInt(cleCalage(modeTx()), Ft8Calage.borne(v, calageMinMs).toInt()).apply()
            calageChangeMs[modeTx()] = horloge()
        }
    /** Never earlier than the key can be pressed inside our own slot. */
    val calageMinMs: Long get() = Ft8Calage.min(Ft8Qso.DEBUT_MS, DELAI_PTT_MS)

    /** « Caler mon émission d'après mon propre signal reçu »: on unless the operator turns it off. */
    var calageAuto: Boolean
        get() = stockage.getBoolean(CLE_CALAGE_AUTO, true)
        set(v) { stockage.edit().putBoolean(CLE_CALAGE_AUTO, v).apply() }

    /** The correction set by the operator (a value, 0 takes it off), or by the measure whole ([appliqueMesure]). From this PC's page only. */
    @Synchronized fun poseCalageTx(ms: Long, locale: Boolean): String? {
        if (!locale) return "ce réglage se fait depuis la page de ce PC, pas à distance"
        calageTxMs = ms
        return null
    }

    /** What our messages heard again say, for the mode now: null while none came back. */
    fun bilanCalage(t: Long = horloge()): Ft8Calage.Bilan? = Ft8Calage.bilan(mesuresCalage(t))

    /** The measure applied whole (the manual button): null when done, else why not. */
    @Synchronized fun appliqueMesure(locale: Boolean, t: Long = horloge()): String? {
        if (!locale) return "ce réglage se fait depuis la page de ce PC, pas à distance"
        val c = Ft8Calage.cibleRapide(mesuresCalage(t), calageMinMs) ?: return "pas encore de mesure : mon signal doit d'abord être décodé en retour"
        calageTxMs = c
        return null
    }

    private fun mesuresCalage(t: Long): List<Ft8Calage.Mesure> {
        val mode = modeTx(); val moiB = Ft8Qso.base(moi())
        if (moiB.isBlank()) return emptyList()
        val entendus = ft8.entendus.filter { it.mode == mode }
        val depuis = maxOf(calageChangeMs[mode] ?: 0L, t - 40 * 60_000L, ft8.sourceDepuisMs)
        // The receiver's clock, from the others: the group's DT when no other station shares our slot.
        val horlogeS = Ft8Veille.horloge(entendus.filter { it.appelant?.let { a -> Ft8Qso.base(a) } != moiB }.map { it.tranche to it.decalageS }, t)?.decalageS ?: 0.0
        return envoyes.filter { it.mode == mode && it.tranche >= depuis }.mapNotNull { e ->
            val dans = entendus.filter { it.tranche == e.tranche }
            // Our own message, not another operator's with our callsign: the same slot, the same text.
            val moi = dans.firstOrNull { it.appelant?.let { a -> Ft8Qso.base(a) } == moiB && Ft8Calage.memeMessage(it.texte, e.texte) } ?: return@mapNotNull null
            val autres = dans.filter { it !== moi && it.appelant?.let { a -> Ft8Qso.base(a) } != moiB }.map { it.decalageS }
            Ft8Calage.Mesure(e.tranche, moi.decalageS, Ft8Calage.reference(autres, horlogeS), e.planifieMs / 1000.0)
        }
    }

    /** Every few seconds, never during a transmission: the correction moves toward what the measures say (when « auto » and coherent). */
    private fun calageAuTic(t: Long) {
        if (!calageAuto || enCours != null || t - calageVerifieMs < 1_000L) return
        calageVerifieMs = t
        val nouveau = Ft8Calage.correction(calageTxMs, mesuresCalage(t), calageMinMs)
        if (nouveau != calageTxMs) calageTxMs = nouveau
    }

    /** One transmission under way. */
    private class Emission(val texte: String, val tx: Int, val tranche: Long, val debutTrancheMs: Long, val pcm: ShortArray,
                           val debutSonMs: Long, val simule: Boolean, val hz: Int, val appliqueHz: Int = 0, val tonHz: Int = hz + appliqueHz, val cibleHz: Int = hz,
                           val source: String = "", val chaineHz: Int? = null, val inatteignableHz: Int = 0, val calageTxMs: Long = 0L, val partenaire: String = "",
                           /** « Régler le niveau »: the tone is made at full scale and the level applied as it is pushed ([gainDb]). */
                           val reglage: Boolean = false) {
        @Volatile var gainDb: Double = -30.0
        var pousses = 0
        var finSonMs = 0L
        /** What the rig said during this over (the « no modulation » diagnosis): highest ALC and Po, the TX state, the mode. */
        @Volatile var alcMax: Int? = null
        @Volatile var poMax: Int? = null
        @Volatile var mode: String? = null
        var observe = false
    }
    @Volatile private var enCours: Emission? = null
    /** The last transmission: what, when, at what frequency. */
    @Volatile var dernier: Triple<String, Long, Int>? = null; private set

    val emet: Boolean get() = enCours?.let { !it.simule } == true

    /**
     * The rig should be in its data modes now: « Mode données » ticked,
     * listening, and FT4 (the satellite FT4 channels are heard in USB-D too) or
     * transmitting armed or an over under way; never in the demonstration. False
     * again when disarmed (FT8), listening stopped, or the page gone (that
     * disarms): the flags are put back then. Only a mode write: nothing is keyed.
     * In FT8 also while the automation answers calls (box ticked, not paused, page alive): switching at the
     * last moment, once an answer was armed, could cost the answer its slot (14/12, terrestrial FT8).
     */
    val veutDonnees: Boolean get() = (donnees && !phonie && !simule() && ft8.enMarche &&
        (ft4() || arme || enCours != null || autoAttendAppels())) || reglageVeutDonnees

    private fun autoAttendAppels(): Boolean = autoMarche && !pause && autoReponse && horloge() - vieMs <= VIE_MS

    /**
     * « Phonie »: the operator talks (not FT4): the rig's data mode is let go (its flags put back), transmitting is stopped. Undone by « Reprendre FT4 »
     * or when listening stops; not kept across a restart.
     */
    @Volatile var phonie = false; private set
    fun passeEnPhonie(on: Boolean) { if (on) arrete("passage en phonie"); phonie = on }

    /** The rig is keyed by a hand PTT (not FT8/FT4's own, not the CW's): set by Main. */
    @Volatile var pttManuel: () -> Boolean = { false }
    private var pttManuelMs = Long.MIN_VALUE / 2
    private var vuSatelliteMs = Long.MIN_VALUE / 2

    /**
     * Why the page should ask « tu parles ? » : « ptt » (the rig is keyed by hand while the data mode is held for FT4: the voice would not go through the
     * microphone), « fin » (the pass is over, the rig stays in data mode), else empty.
     */
    private fun alertePhonie(t: Long, satellite: String?): String {
        if (satellite != null) vuSatelliteMs = t
        if (!veutDonnees || modeDonnees?.possible() != true) return ""
        if (runCatching { pttManuel() }.getOrDefault(false)) pttManuelMs = t
        return when {
            t - pttManuelMs < 20_000L -> "ptt"
            satellite == null && !arme && t - vuSatelliteMs < 10 * 60_000L -> "fin"
            else -> ""
        }
    }
    val emetSimule: Boolean get() = enCours?.simule == true

    private fun ft4() = ft8.mode == "FT4"
    private fun duree() = Ft8Qso.dureeTrancheMs(ft4())

    /** The page is there (each second while armed). */
    fun vie() { vieMs = horloge() }

    // ------------------------------------------------------------ the operator

    private fun prepare(t: Long) {
        qso.moi = moi(); qso.carre = carre(); qso.motCq = motCq; qso.ft4 = ft4(); qso.rrr = rrr
        vieMs = t
    }

    /** A clear frequency for a new contact, unless held; never a decoded station's own. */
    private fun choisitFrequence() {
        if (tient) return
        val t = horloge()
        // Our own signal heard back (a satellite) is not a station to avoid.
        val m = Ft8Qso.base(moi())
        val occupees = ft8.entendus.filter { it.mode == ft8.mode && t - it.tranche < 3 * duree() && it.appelant?.let { a -> Ft8Qso.base(a) } != m }
            .map { it.frequenceHz }
        Ft8Qso.frequenceLibre(occupees, frequenceHz, ft4(), BAS_HZ, HAUT_HZ)?.let { if (it != frequenceHz) frequenceHz = it }
    }

    /** Answer a decoded line (the operator's double-click); null when armed, else why not. */
    @Synchronized fun repond(r: Ft8Qso.Recu, sansAttente: Boolean = false): String? {
        val t = horloge()
        prepare(t)
        if (qso.moi.isBlank()) return "indicatif de la station manquant (Réglages › Station)"
        // The station is in a contact with another one: nothing is sent over it, the call waits for its end ([Attente]). Not for a line
        // addressed to me, nor for my own partner; a second click on the station that waits calls it now.
        val lui = r.appelant
        if (lui != null && !sansAttente && !qso.pourMoi(r) && Ft8Qso.base(lui) != Ft8Qso.base(qso.moi) &&
            attente?.let { Pileup.base(it.indicatif) == Pileup.base(lui) } != true &&
            !(Ft8Qso.memeStation(qso.partenaire, lui) && qso.etape != Ft8Qso.Etape.REPOS)) {
            occupation(lui, t)?.let { c ->
                attente = Attente(lui, r.locator?.take(4)?.takeIf { LocatorPartenaire.valide(it) }, c.avec, t, r.snrDb, r.frequenceHz, r.tranche, r.pair, ft8.mode)
                dit(t, "$lui est en contact avec ${c.avec} : appel en attente de la fin de son contact")
                return null
            }
        }
        if (attente != null) { val a = attente!!; attente = null; if (lui == null || Pileup.base(a.indicatif) != Pileup.base(lui)) dit(t, "appel en attente de ${a.indicatif} abandonné : autre station appelée") }
        qso.repond(r, t)?.let { return it }
        departOperateur()
        departCq = false; departGuet = false; dernierTx = 0; essais = 0; cqRestant = 0
        choisitFrequence()
        return arme(t)
    }

    /**
     * Call a station typed by hand (heard elsewhere: a sked, the cluster, the voice): it becomes the partner as if
     * its CQ had been answered, in the slots [pairCq] says; Tx1 is armed once. Null when armed, else why not.
     */
    @Synchronized fun appelleStation(indicatif: String, locator: String): String? {
        val c = indicatif.trim().uppercase()
        if (!Regex("[A-Z0-9/]{3,12}").matches(c)) return "indicatif à appeler invalide : « " + indicatif.trim() + " »"
        if (Ft8Qso.base(c) == Ft8Qso.base(moi())) return "c'est ton propre indicatif"
        val loc = locator.trim().uppercase().take(4).takeIf { Regex("[A-R]{2}[0-9]{2}").matches(it) }
        val t = horloge()
        val tranche = Ft8Qso.tranche(t, ft4()) * duree() - duree()
        return repond(Ft8Qso.Recu("CQ $c" + (loc?.let { " $it" } ?: ""), c, null, loc, 0, frequenceHz, tranche, !pairCq))
    }

    /** « Appeler CQ »; null when armed, else why not. */
    @Synchronized fun appelleCq(): String? {
        val t = horloge()
        prepare(t)
        if (qso.moi.isBlank()) return "indicatif de la station manquant (Réglages › Station)"
        qso.appelleCq(pairCq, t)
        annuleAttente("appel général lancé")
        departOperateur()
        departCq = true; departGuet = false; dernierTx = 0; essais = 0
        // Repeated by itself only when automatic and ticked: this first one is the click's.
        cqRestant = if (autoMarche && cqRepete) cqMax - 1 else 0
        choisitFrequence()
        return arme(t)
    }

    /**
     * « Envoyer le message choisi »: the message chosen (Tx1–Tx6), once, in
     * the next suitable slot. Off: cancels what waits for its slot.
     */
    @Synchronized fun active(on: Boolean): String? {
        val t = horloge()
        if (!on) { arrete("envoi annulé"); return null }
        prepare(t)
        if (qso.aEnvoyer() == null) return "rien à envoyer : double-cliquer une ligne ou « Appeler CQ »"
        departOperateur()
        return arme(t)
    }

    /** One message armed for its slot: the text is fixed now, sent once, then disarmed. */
    private fun arme(t: Long): String? {
        refusPermanent()?.let { arrete(it, true, pauseAuto = false); return it }
        val texte = qso.aEnvoyer() ?: return "rien à envoyer"
        arme = true; modeArme = ft8.mode; raison = ""; erreur = ""
        texteArme = texte; txArme = qso.prochain; armeMs = t
        ft8.presse = true
        return null
    }

    /** Halt: TX off now (an over under way cut, the PTT released first), from anyone. */
    @Synchronized fun arrete(pourquoi: String = "arrêt demandé", estErreur: Boolean = false, pauseAuto: Boolean = true) {
        // « Tester en émission » ends with any stop (it calls back here, once: the PTT is let go below).
        testSon.stop(pourquoi)
        // The operator's stop pauses the automation (the box stays ticked, the page shows the pause); a guard of the moment
        // ([pauseAuto] false) only drops the message it concerns: the automation decides again at the next slot.
        if (pauseAuto) coupeAuto(pourquoi)
        desarme(pourquoi, estErreur)
        // The PTT is let go above; the level setting (waiting for the mode or sounding) ends, the modes are put back.
        if (reglagePhase == PhaseReglage.DONNEES || reglagePhase == PhaseReglage.EMISSION) termineReglage("réglage interrompu ($pourquoi) : niveau inchangé", false)
    }

    /**
     * « Arrêter l'émission » of the FT8/FT4 page: TX off now, as [arrete]. With [autoReste] the automation stays on: the CQ repeats, the call that
     * waited and the contact under way are dropped (its station left alone a few minutes: else the same message would go again), nothing
     * is decided before the next slot, then the callers are answered as usual.
     */
    @Synchronized fun arreteBouton(pourquoi: String = "arrêt demandé") {
        if (!autoReste || !autoMarche || pause) { arrete(pourquoi); return }
        val t = horloge()
        arrete(pourquoi, pauseAuto = false)
        cqRestant = 0
        if (attente != null) annuleAttente(pourquoi)
        // A finished contact still to note stays there.
        if (qso.etape != Ft8Qso.Etape.FINI) fermeContact("")
        autoPasAvantMs = t - Math.floorMod(t, duree()) + duree()
        dit(t, "émission arrêtée : l'automatique reste en marche ($pourquoi)")
    }

    /** The message over or cancelled, the automation untouched (the end of a message is not a stop). */
    @Synchronized private fun desarme(pourquoi: String, estErreur: Boolean = false) {
        val e = enCours
        enCours = null
        if (e != null) finOver(e)
        if (e != null && !e.simule) runCatching { poste?.relache("FT8/FT4 : $pourquoi") }
        if (arme || e != null || estErreur) { raison = pourquoi; if (estErreur) erreur = pourquoi }
        arme = false; armeAuto = false
        texteArme = null
        ft8.presse = false
        // The contact stays where it is: sending again is another click (or the automation's next message).
    }

    @Synchronized fun choisit(n: Int) { qso.choisit(n) }
    @Synchronized fun edite(n: Int, texte: String): String? {
        if (texte.isNotBlank() && Ft8Pliage.plie(texte) == null) return "message impossible à coder en FT8/FT4 : « " + texte.trim() + " »"
        qso.edite(n, texte); return null
    }

    /** The finished contact to the log (confirmed by the operator); null when noted. */
    @Synchronized fun note(indicatif: String?, carre: String?, rs: String?, rr: String?, note: String): String? {
        val f = qso.aNoter ?: return "aucun QSO à noter"
        var g = f.copy(indicatif = indicatif?.trim()?.uppercase()?.ifBlank { null } ?: f.indicatif,
            carre = carre?.trim()?.uppercase() ?: f.carre, rapportEnvoye = rs?.trim() ?: f.rapportEnvoye, rapportRecu = rr?.trim() ?: f.rapportRecu)
        // A report missing (a contact restarted by a click, a sequence lost): taken from the lines heard since the station's last CQ, the
        // operator's own typing winning (and the contact's own, kept by the sequence).
        if (g.rapportEnvoye.isBlank() || g.rapportRecu.isBlank()) {
            val vus = ft8.entendus.filter { it.mode == ft8.mode }.map { Ft8Qso.Recu(it.texte, it.appelant, it.appele, it.locator, it.rapportDb, it.frequenceHz, it.tranche, true) }
            val (e, r) = Ft8Qso.rapportsRetrouves(vus, moi(), g.indicatif)
            g = g.copy(rapportEnvoye = g.rapportEnvoye.ifBlank { e.orEmpty() }, rapportRecu = g.rapportRecu.ifBlank { r.orEmpty() })
        }
        // No locator typed nor in the contact's own messages (a prefixed callsign has none): another message of the station, then the log.
        var origine: String? = null
        if (g.carre.isBlank()) {
            LocatorPartenaire.dansFlux(g.indicatif, ft8.entendus.map { it.appelant to it.locator })?.let { g = g.copy(carre = it); origine = LocatorPartenaire.ORIGINE_FLUX }
            if (g.carre.isBlank()) locatorCarnet(g.indicatif)?.takeIf { LocatorPartenaire.valide(it) }?.let { g = g.copy(carre = it.trim().uppercase()); origine = LocatorPartenaire.ORIGINE_CARNET }
        }
        noteur(g, ft8.mode, note, origine)?.let { return it }
        notesIci[Pileup.base(g.indicatif)] = horloge()
        qso.oublieFin()
        return null
    }

    @Synchronized fun oublieFin() { qso.oublieFin() }

    // ------------------------------------------------------------ the guards

    /** Our clock against the stations', read from the decodes' DT (null: not enough of them). */
    fun decalageHorloge(t: Long = horloge()): Double? =
        // Our own signal heard back (a satellite) says nothing of the PC's clock against the others': it never votes (audit DÉFAUT 5).
        Ft8Veille.horlogeStations(ft8.entendus.filter { it.mode == ft8.mode && !it.ap && it.appelant?.let { a -> Ft8Qso.base(a) } != Ft8Qso.base(moi()) }
            .map { Triple(it.tranche, it.decalageS, it.appelant?.let { a -> Ft8Qso.base(a) }) }, t)?.decalageS

    /** Why transmitting is refused whatever the slot (no key asked), or null. */
    fun refusPermanent(t: Long = horloge(), reglage: Boolean = false): String? {
        if (moi().isBlank()) return "indicatif de la station manquant (Réglages › Station)"
        // The level setting sends a plain tone, no slot: it needs neither the listening nor the PC's clock.
        if (!reglage) {
            if (!ft8.enMarche) return "écoute FT8/FT4 arrêtée : l'émission suit le décodage, démarrer l'écoute d'abord"
            Ft8Qso.refusHorloge(decalageHorloge(t), ft4())?.let { return it }
        }
        val l = runCatching { liaison() }.getOrDefault(Liaison())
        if (l.satellite != null && !l.sansMontee && !l.lineaire) return "« " + l.satellite + " » : satellite FM, FT8/FT4 seulement par un transpondeur linéaire"
        if (l.satellite != null && l.sansMontee) return "« " + l.satellite + " » : l'émetteur choisi n'a pas de montée (balise ou descente seule), rien à émettre"
        val m = l.monteeHz; val b = l.monteeBasHz; val h = l.monteeHautHz
        if (l.satellite != null && m != null && b != null && h != null)
            Ft8Montee.horsBande(m, tonTxHz(), Ft8Qso.largeurHz(ft4()), l.inverse, l.rangeRateKmS, b, h)?.let { return it }
        if (!simule()) {
            val p = poste ?: return "pas de poste pour émettre"
            p.refus()?.let { return it }
        }
        return null
    }

    // ------------------------------------------------------------ the loop

    // ------------------------------------------------------------ the guess (a priori)

    /** The satellite last worked and when: off a pass the link reads terrestrial, the guess still knows a satellite was worked. */
    private var satelliteDevin: String? = null
    private var satelliteDevinMs = 0L

    /** The satellite worked now, or in the last [SATELLITE_RECENT_MS]; null: terrestrial. */
    private fun satelliteRecent(t: Long): String? {
        val s = runCatching { liaison().satellite }.getOrNull()
        if (s != null) { satelliteDevin = s; satelliteDevinMs = t; return s }
        return satelliteDevin?.takeIf { t - satelliteDevinMs < SATELLITE_RECENT_MS }
    }

    /** Guessing allowed as far as the satellite goes: terrestrial, geostationary, or the pass under way. */
    private fun passageOuvert(t: Long): Boolean {
        val (aos, los) = runCatching { passage() }.getOrDefault(null to null)
        return fr.f4ioz.satcombo.domain.Ft8Hypothese.passageOuvert(t, ft4(), satelliteRecent(t), aos, los)
    }

    /** The partner's newest line read by the code alone (not guessed). */
    private fun dernierLuDe(partenaire: String): Ft8Entendu? {
        val b = Ft8Qso.base(partenaire)
        return ft8.entendus.asSequence().filter { !it.ap && it.mode == ft8.mode && it.appelant?.let { a -> Ft8Qso.base(a) } == b }.maxByOrNull { it.tranche }
    }

    /** The contact under way may have its partner guessed now (see Ft8Hypothese). */
    private fun devinPermis(t: Long): Boolean {
        val p = qso.partenaire ?: return false
        if (qso.etape == Ft8Qso.Etape.REPOS || qso.etape == Ft8Qso.Etape.FINI || qso.moi.isBlank()) return false
        val (aos, los) = runCatching { passage() }.getOrDefault(null to null)
        return fr.f4ioz.satcombo.domain.Ft8Hypothese.permise(t, ft4(), dernierLuDe(p)?.tranche, satelliteRecent(t), aos, los)
    }

    /** Often (every 20 ms): decodes read, guards, the slot's start, the audio paced to the rig. */
    @Synchronized fun tic(t: Long = horloge()) {
        qso.moi = moi(); qso.carre = carre(); qso.motCq = motCq; qso.ft4 = ft4()
        // The slot read before its end (early decode) is not the sequence's yet: it reads a slot once, when the whole of it is decoded.
        // Read before the lines themselves: the decoder clears it as it publishes the whole slot.
        val anticipee = ft8.trancheAnticipee
        // What the last slot brought, the sequence moved (only once something was started). A guessed line (a priori) counts only
        // from the partner and while guessing it is allowed (the pass under way, the partner read by the code lately): off a pass
        // the noise read into its expected messages moved an unfinished contact (RS-44, 13/12).
        // It must also sit at the partner's frequency (as last read by the code) and be the very message the contact waits for:
        // on 12/12 a guessed « R-21 » at another station's frequency, mid-pass, sent the RR73 and wrote a false contact to the log.
        val devin = devinPermis(t)
        val partenaireB = qso.partenaire?.let { Ft8Qso.base(it) }
        val luHz = if (devin) qso.partenaire?.let { dernierLuDe(it) }?.frequenceHz else null
        val lignes = ft8.entendus.asSequence().filter { it.mode == ft8.mode && t - it.tranche < 4 * duree() }
            .filter { !it.ap || (devin && luHz != null && it.appelant?.let { a -> Ft8Qso.base(a) } == partenaireB &&
                Math.abs(it.frequenceHz - luHz) <= fr.f4ioz.satcombo.domain.Ft8Decodeur.TOLERANCE_AP_HZ && qso.devinAttendu(it.texte)) }
            .map { Ft8Qso.Recu(it.texte, it.appelant, it.appele, it.locator, it.rapportDb, it.frequenceHz, it.tranche,
                Ft8Qso.estPaire(Ft8Qso.tranche(it.tranche, it.mode == "FT4"))) }.toList()
        // What was heard moves the message *proposed*; nothing is sent by it.
        (if (anticipee < 0) lignes else lignes.filter { it.tranche != anticipee }).let { if (it.isNotEmpty()) qso.recoit(it, true) }
        noteSiFini()
        calageAuTic(t)
        calageFreqAuTic(t)
        runCatching { journaliseRetours() }
        // The decoder hands over the slot's first lines at once when the automation waits for them (an answer is due in the next slot), the deep pass after.
        ft8.reponseRapide = autoMarche && !pause && moi().isNotBlank()
        // The early decode: only in FT4, while the page is there to show it.
        ft8.anticipe = anticipe && ft4() && moi().isNotBlank() && t - vieMs <= VIE_MS
        chauffeLaSortie(t)
        // The partner guessed by the decoder: only while a contact is under way, the partner read by the code in the last few slots,
        // and on a satellite while its pass lasts (see Ft8Hypothese); at the frequency it was last read at.
        ft8.aprioriPermis = passageOuvert(t)
        ft8.qsoEnCours = if (!devinPermis(t)) null else qso.partenaire?.let { p ->
            fr.f4ioz.satcombo.domain.Ft8Decodeur.Apriori(qso.moi, p, qso.rapportRecu != null || qso.etape.ordinal >= Ft8Qso.Etape.R_RAPPORT.ordinal, qso.sonCarre,
                dernierLuDe(p)?.frequenceHz?.toDouble())
        }

        val e = enCours
        if (e != null) { poursuit(e, t); return }
        attenteAuTic(t)
        // The page gone: the automation arms nothing (it is not paused for that: the page back, it goes on).
        if (autoMarche && !pause && t >= autoPasAvantMs && t - vieMs <= VIE_MS) { if (!arme) autoPrepare(t, lignes) else autoRemplaceCq(t, lignes) }
        if (!arme) return
        // The clock read again: the tick's own instant may be stale by what the decisions above took (the log read, a slow lambda), and a start
        // judged « on time » by it went out past the slot's limit.
        val t = maxOf(t, horloge())
        // Armed by the automation, and switched off or paused since: nothing goes.
        if (armeAuto && (!autoMarche || pause)) { desarme("déroulement automatique arrêté : envoi annulé"); return }
        // The pass over: nothing the automation armed goes to the satellite any more.
        if (armeAuto && horsPassage(t)) { desarme("fin du passage : envoi automatique annulé"); finDePassage(t); return }
        if (ft8.mode != modeArme) { arrete("mode changé (" + modeArme + " → " + ft8.mode + ")", pauseAuto = false); return }
        if (t - armeMs > 3 * duree()) { arrete("le message n'est pas parti à temps (créneau manqué) : un nouveau clic pour le renvoyer", pauseAuto = false); return }
        if (t - vieMs > VIE_MS) { arrete("page SatMe fermée ou injoignable : émission coupée", pauseAuto = false); return }
        val texte = texteArme
        if (texte == null) { arrete("plus rien à envoyer", pauseAuto = false); return }
        val n = Ft8Qso.tranche(t, ft4())
        if (n == derniereTranche || Ft8Qso.estPaire(n) != qso.pair) return
        val debutTranche = n * duree()
        val dans = t - debutTranche
        if (dans < Ft8Qso.DEBUT_MS + calageTxMs - AVANCE_PTT_MS) return
        // The key goes down DELAI_PTT_MS before the sound: a start later than [debutMaxMs] (1.3 s in FT4) never goes out, the sound included.
        val max = Ft8Qso.debutMaxMs(ft4()) - DELAI_PTT_MS
        if (dans > max) { derniereTranche = n; return }
        // A message the automation armed was decided after the last slot's decode (autoPrepare): nothing to wait for. A message the operator
        // armed by hand is fixed: waiting for the last slot's decode (0.3 to 0.6 s) changed nothing but made it start that much late: heard
        // at DT 0.8–1.0 s on RS-44 while the other stations were at 0.5 s. Only the automation's keeps a little wait, inside the time a start is allowed.
        val attente = max - MARGE_DECISION_MS
        if (armeAuto && ft8.derniereTrancheDecodee < debutTranche - duree() && dans < attente) return
        // The rig not yet in USB-D (switched between two Doppler rounds, a few tenths of a second): wait, or skip this slot.
        if (veutDonnees && modeDonnees?.pret() == false) return
        derniereTranche = n
        demarre(n, debutTranche, texte, t)
    }

    /**
     * The sound path to the rig kept warm (opened, silent: nothing is keyed) while a message waits for its slot or the automation is on with a
     * satellite link and the page open: opening a sound card at the key's press took a variable time (hundreds of ms under load) and the message
     * then started that much late (DT 1.4–1.6 s heard on RS-44, 16/11). Asked every second at most.
     */
    private var chaudMs = 0L
    private fun chauffeLaSortie(t: Long) {
        if (simule() || t - chaudMs < 1_000L) return
        val veut = arme || (autoMarche && !pause && t - vieMs <= VIE_MS && runCatching { liaison().satellite }.getOrNull() != null)
        if (!veut) return
        chaudMs = t
        runCatching { poste?.prechauffe() }
    }

    /** The guet's contact was started by the automation (its first message is its own), not by a click. */
    private var departGuet = false

    /**
     * The automation's decision, taken just in time: in one of our slots, once the last slot is decoded, the
     * message the sequence now proposes is armed (the guet's answer, the CQ again, the next message of the
     * contact, the same again when the partner is silent). Armed, the ordinary slot logic below sends it.
     */
    private fun autoPrepare(t: Long, lignes: List<Ft8Qso.Recu>) {
        if (compteLimites(t)) return
        if (!ft8.enMarche) return
        // The satellite's pass over (or not begun): nothing more by itself toward it; the contact under way is let go (DÉFAUT 7).
        if (horsPassage(t)) { finDePassage(t); return }
        // Our RR73 or 73 just went: the partner's next slot is read first, its repeated R-report or RR73 answered before anything new starts by itself.
        if (renvoiFin(t, lignes)) return
        // Nothing new starts by itself before the slot that follows our last message is decoded: the next caller was taken from lines a slot
        // old (its report, or a call since given up for another station) at the very end of our RR73 (DÉFAUT 10).
        val nouveauPermis = dernierTxTranche == Long.MIN_VALUE || ft8.derniereTrancheDecodee >= (dernierTxTranche + 1) * duree()
        // The guet: the first line of the station (or locator) that calls CQ or calls me.
        if (nouveauPermis) guet?.let { g ->
            if (qso.etape == Ft8Qso.Etape.REPOS || qso.etape == Ft8Qso.Etape.FINI) {
                val moiB = Ft8Qso.base(moi())
                val r = lignes.firstOrNull { l ->
                    val de = l.appelant?.let { Ft8Qso.base(it) } ?: return@firstOrNull false
                    l.tranche + duree() > g.depuisMs && de != moiB &&
                        (if (g.locator) (l.locator ?: "").startsWith(g.cible) else de == Ft8Qso.base(g.cible)) &&
                        (qso.estCq(l) || qso.pourMoi(l)) &&
                        // In a contact with another station since: the watch waits for its next CQ or call.
                        (qso.pourMoi(l) || occupation(l.appelant!!, t) == null) }
                if (r != null) {
                    guet = null
                    prepare(t)
                    qso.repond(r, t)?.let { autoRaison = it; return }
                    departCq = false; departGuet = true; dernierTx = 0; essais = 0; cqRestant = 0
                    choisitFrequence()
                    autoRaison = ""
                }
            }
        }
        // The contact just finished: its station is not answered again by itself (its last lines may still look like calls).
        if (qso.etape == Ft8Qso.Etape.FINI) qso.partenaire?.let { abandonnes[Ft8Qso.base(it)] = t + 5 * 60_000L }
        // Nothing under way (or the last contact noted): a call addressed to me is answered by itself, the best caller of the pile first.
        // Only while the page is there; a station given up on is left alone for a while.
        if (nouveauPermis && autoReponse && guet == null && (qso.etape == Ft8Qso.Etape.REPOS || (qso.etape == Ft8Qso.Etape.FINI && qso.aNoter == null)) &&
            t - vieMs <= VIE_MS) {
            // A station already worked on this pass is left alone (the journal says so, once): the operator may still call it by hand, after a question.
            // Not the partner of the contact that just ended: its last lines (R+08 before its 73) still read as a call, and the contact
            // just noted made it « already worked »: a false « déjà contacté » line at each end of contact (F5JRN, F4LHZ, 14/12).
            appelantsBruts(t).forEach { a -> if (!partenaireDuContact(a.indicatif)) contacteCePassage(a.indicatif, t)?.let { noteSaut(a.indicatif, it, t) } }
            val suite = file(t).firstOrNull { l ->
                val b = Pileup.base(l.appel.indicatif)
                if ((abandonnes[b] ?: 0L) >= t) return@firstOrNull false
                // It called me, then went into a contact with another station: not answered over that contact (it stays in the list).
                if (occupation(l.appel.indicatif, t) != null) return@firstOrNull false
                val deja = contacteCePassage(l.appel.indicatif, t)
                if (deja != null) { if (!partenaireDuContact(l.appel.indicatif)) noteSaut(l.appel.indicatif, deja, t); false } else true
            }
            val r = suite?.let { l -> recus(t, pilePurge + 2).filter { Pileup.base(it.appelant ?: "") == Pileup.base(l.appel.indicatif) }.maxByOrNull { it.tranche } }
            if (r != null) {
                prepare(t)
                qso.repond(r, t)?.let { autoRaison = it; return }
                // The count of automatic messages is not started again here: [autoMax] bounds a chain of contacts too (DÉFAUT 9).
                departCq = false; departGuet = true; dernierTx = 0; essais = 0; cqRestant = 0
                choisitFrequence()
                autoRaison = ""
            }
        }
        // Still nothing under way: the CQ of a new country or a new square is answered by itself, when ticked. Our own CQ that no one
        // answered counts as nothing under way (a series of CQ over leaves the step at CQ): on 14/12 CQ ON4WIY JO21 (21:16:45) and
        // CQ DK2YCT JO32 (21:18:45) went unanswered behind our silent CQ. An answer to our CQ, read above, always comes first.
        if (nouveauPermis && (autoCqPays || autoCqCarre) && guet == null && attente == null && t - vieMs <= VIE_MS &&
            (qso.etape == Ft8Qso.Etape.REPOS || (qso.etape == Ft8Qso.Etape.FINI && qso.aNoter == null) || cqSansReponse(lignes))) autoAppelCq(t)
        val p = qso.prochain
        if (qso.etape == Ft8Qso.Etape.REPOS || qso.etape == Ft8Qso.Etape.FINI) return
        val n = Ft8Qso.tranche(t, ft4())
        if (n == derniereTranche || Ft8Qso.estPaire(n) != qso.pair) return
        val dans = t - n * duree()
        val max = Ft8Qso.debutMaxMs(ft4()) - DELAI_PTT_MS
        // The decode of the last slot is waited for up to a little before the limit: a decode published after 650 ms (FT4) or 850 ms (FT8) left
        // the message of the step before armed and sent, one round lost at each step (DÉFAUT 4). Only then is it decided without it.
        val attente = max - MARGE_DECISION_MS
        // As for sending: the last slot decoded first (or the wait over), inside the time a start is still allowed.
        if (dans > max || (ft8.derniereTrancheDecodee < n * duree() - duree() && dans < attente)) return
        // One decision per slot: a message the automation armed and a guard dropped is not armed again in the same slot.
        if (n == autoTente) return
        val depuis = n - dernierTxTranche
        // The partner answered since our last message (the same answer again: it has not heard us yet): it is not silent, the tries count
        // again from zero. On 14/12 DF0FHK sent « F4IOZ DF0FHK -18 » eight times while our R-21 went four times, then the contact was
        // closed as « silent » (19:15:15) and only a click brought it back. Bounded all the same by [autoMax].
        if (p == dernierTx && qso.dernierRetourMs > (dernierTxTranche + 1) * duree()) essais = 0
        // The partner stays silent after every try: the contact is closed, and the next caller (if any) goes ahead.
        if (p == dernierTx && p in 1..3 && autoEnchaine && essais >= reessais && depuis >= 2) { fermeContact("la station ne répond plus : contact fermé"); return }
        val premierApresCq = departCq && p == 2 && dernierTx == 6
        val voulu = when {
            p == 6 -> qso.partenaire == null && cqRestant > 0 && dernierTx == 6 && depuis >= 2
            p !in 1..5 || qso.partenaire == null -> false
            p != dernierTx -> (departGuet && dernierTx == 0) || (premierApresCq && autoReponse) || (!premierApresCq && autoEnchaine)
            else -> autoEnchaine && p in 1..3 && essais < reessais && depuis >= 2
        }
        if (!voulu) return
        val repete = p == dernierTx
        autoTente = n
        arme(t)?.let { autoRaison = it; return }
        armeAuto = true; autoCompte++
        if (p == 6) cqRestant-- else if (repete) essais++ else essais = 0
        // The automatic call of a CQ is said once its first message is armed for its slot.
        autoAnnonce?.let { (b, pourquoi) ->
            autoAnnonce = null
            val lui = qso.partenaire
            if (lui != null && Pileup.base(lui) == b && p == 1) {
                dit(t, "appel automatique de $lui : $pourquoi")
                val sat = runCatching { liaison().satellite }.getOrNull().orEmpty()
                ecritJournal(t, fr.f4ioz.satcombo.domain.JournalTx.ligneAuto(n * duree(), modeTx(), sat, lui, pourquoi))
            }
        }
    }

    /**
     * Our CQ (by a click or repeated by the automation) that no station has answered: no partner, and no line addressed to me in the
     * other slots since it began. The automation may leave it for the CQ of a new country or square ([autoAppelCq]).
     */
    private fun cqSansReponse(lignes: List<Ft8Qso.Recu>): Boolean {
        if (qso.etape != Ft8Qso.Etape.CQ || qso.partenaire != null) return false
        val moiB = Ft8Qso.base(moi())
        return lignes.none { l -> l.pair != qso.pair && l.tranche + duree() > qso.debutMs && qso.pourMoi(l) &&
            l.appelant?.let { Ft8Qso.base(it) != moiB } == true }
    }

    /**
     * Our CQ armed for its slot and not gone yet (never one being sent), the automation on: the CQ of a new country or square heard
     * meanwhile takes its place. Decided like [autoPrepare] (the last slot read, the same guards); the CQ is dropped only once a station
     * is chosen, its call then armed in this same tick.
     */
    private fun autoRemplaceCq(t: Long, lignes: List<Ft8Qso.Recu>) {
        if (enCours != null || !arme || txArme != 6 || !(autoCqPays || autoCqCarre) || guet != null || attente != null) return
        if (!ft8.enMarche || horsPassage(t) || autoCompte >= autoMax) return
        if (dernierTxTranche != Long.MIN_VALUE && ft8.derniereTrancheDecodee < (dernierTxTranche + 1) * duree()) return
        val n = Ft8Qso.tranche(t, ft4())
        // Its slot begun: the CQ is about to start (or starts), it is not cut.
        if (Ft8Qso.estPaire(n) == qso.pair && t - n * duree() >= Ft8Qso.DEBUT_MS + calageTxMs - AVANCE_PTT_MS - MARGE_DECISION_MS) return
        if (ft8.derniereTrancheDecodee < n * duree() - duree()) return
        if (!cqSansReponse(lignes)) return
        if (autoAppelCq(t, remplace = true)) autoPrepare(t, lignes)
    }

    /** The last slot the automation tried to arm a message in (one try per slot). */
    private var autoTente = Long.MIN_VALUE

    /** The sign-offs (RR73 / RRR, 73) the automation sent again in the contact [renvois73De] (partner and start), and the contact whose sign-off is settled. */
    private var renvois73 = 0
    private var renvois73De = ""
    private var renvois73Fini = ""

    /**
     * The contact just ended by our sign-off. Our 73: when its partner repeats its RR73 (or RRR) in the slot that follows (it did not hear
     * our 73), the 73 goes again in our next slot, at most [RENVOIS_73_MAX] times. Our RR73 (or RRR): when it repeats its R-report, our RR73
     * goes again, at most [reessais] times (audit DÉFAUT 2; WSJT-X does the same). Before any new automatic start (the caller of the pile,
     * the CQ of a new country or square, the watch), each counted in [autoMax]. Anything else from it (its 73, another message, a call to
     * another station, silence): over, the automation goes on; after our RRR the contact is then closed ([Ft8Qso.clotApresRrr]). The contact
     * stays noted once. On 14/12 F4EGM repeated its RR73 at 19:58:15 and the automation called DJ8VW instead (19:58:30). True while it waits
     * for the partner's slot or has armed the message: nothing else is decided in this tick.
     */
    private fun renvoiFin(t: Long, lignes: List<Ft8Qso.Recu>): Boolean {
        val p = qso.partenaire ?: return false
        val de73 = qso.etape == Ft8Qso.Etape.FINI && dernierTx == 5 && qso.fin73
        val deRr73 = dernierTx == 4 && qso.rr73Envoye && !qso.fin73 &&
            (qso.etape == Ft8Qso.Etape.FINI || (qso.etape == Ft8Qso.Etape.RR73 && qso.rrr))
        if (!de73 && !deRr73) return false
        val tx = if (de73) 5 else 4
        val maxi = if (de73) RENVOIS_73_MAX else reessais
        val cle = Ft8Qso.base(p) + "|" + qso.debutMs
        if (cle != renvois73De) { renvois73De = cle; renvois73 = 0 }
        if (cle == renvois73Fini) return false
        // Its slot (the one after our message) and ours after it.
        val k = dernierTxTranche + 1
        val n = Ft8Qso.tranche(t, ft4())
        val dans = t - n * duree()
        val max = Ft8Qso.debutMaxMs(ft4()) - DELAI_PTT_MS
        fun fini(): Boolean { renvois73Fini = cle; qso.clotApresRrr(); return false }
        // Past the time a start is allowed in our slot after it: over.
        if (n > k + 1 || (n == k + 1 && dans > max)) return fini()
        // Its slot not read yet: nothing new starts by itself meanwhile.
        if (ft8.derniereTrancheDecodee < k * duree()) return true
        val b = Ft8Qso.base(p)
        val siens = lignes.filter { Ft8Qso.tranche(it.tranche, ft4()) == k && it.appelant?.let { a -> Ft8Qso.base(a) } == b }
        val redemande = siens.any { l -> qso.pourMoi(l) && Ft8Qso.bout(l.texte).let { x ->
                if (de73) (x as? Ft8Qso.Bout.Accuse)?.mot.let { m -> m == "RR73" || m == "RRR" } else x is Ft8Qso.Bout.RRapport } } &&
            siens.none { !qso.pourMoi(it) }
        val quoi = if (de73) "son RR73" else "son R-rapport"
        val nom = if (de73) "73" else if (qso.rrr) "RRR" else "RR73"
        if (!redemande || renvois73 >= maxi || qso.prochain != tx) {
            if (redemande && renvois73 >= maxi) dit(t, "$p répète encore $quoi : $nom déjà renvoyé $maxi fois, on passe à la suite")
            return fini()
        }
        if (n != k + 1 || Ft8Qso.estPaire(n) != qso.pair || n == autoTente) return true
        autoTente = n
        arme(t)?.let { autoRaison = it; renvois73Fini = cle; return false }
        armeAuto = true; autoCompte++; renvois73++
        dit(t, "$p répète $quoi : $nom renvoyé ($renvois73/$maxi)")
        return true
    }

    /** The pass of the satellite worked is not under way (over, or not begun), as [passage] gives it; false off a satellite or when not known. */
    private fun horsPassage(t: Long): Boolean {
        if (runCatching { liaison().satellite }.getOrNull() == null) return false
        val (aos, los) = runCatching { passage() }.getOrDefault(null to null)
        if (aos == null || los == null) return false
        return t < aos || t >= los
    }

    /** The pass said over for (its LOS), once. */
    private var finPassageDite: Long? = null

    /**
     * Off the pass, the automation sends nothing more toward the satellite: the CQ repeats stop, a contact under way is let go — noted only
     * when complete (its RR73 / 73 already sent or received: [Ft8Qso.aNoter] is then set, or it was noted already), never half-way. Nothing
     * is paused: the next pass, or a click, goes on.
     */
    private fun finDePassage(t: Long) {
        cqRestant = 0
        qso.clotApresRrr()
        val enCours = qso.etape != Ft8Qso.Etape.REPOS && qso.etape != Ft8Qso.Etape.FINI
        val los = runCatching { passage().second }.getOrNull()
        if (enCours && qso.partenaire != null && qso.aNoter == null) {
            val p = qso.partenaire
            fermeContact("fin du passage : contact avec $p incomplet, lâché sans être noté")
            dit(t, "fin du passage : contact avec $p incomplet, lâché sans être noté")
        } else if (qso.etape == Ft8Qso.Etape.CQ) qso.arrete()
        if (los != null && finPassageDite != los && t >= los) {
            finPassageDite = los
            dit(t, "fin du passage : plus d'émission automatique vers " + (runCatching { liaison().satellite }.getOrNull() ?: "le satellite"))
        }
    }

    /** The automatic call decided and not armed yet: the station (bare callsign) and why. */
    private var autoAnnonce: Pair<String, String>? = null

    /** A plain general call (« CQ F0XXX JN18 »): a directed one (« CQ DX », « CQ NA ») may not be for this station and is never answered by itself. */
    private fun cqSimple(r: Ft8Qso.Recu): Boolean {
        val mots = r.texte.trim().uppercase().split(Regex("\\s+"))
        val lui = r.appelant ?: return false
        return mots.size >= 2 && mots[0] == "CQ" && Ft8Qso.base(mots[1]) == Ft8Qso.base(lui)
    }

    /**
     * The CQ to answer by itself, if any: a station whose newest line (the last two slots) is a plain CQ, new by its country ([autoCqPays])
     * or its square ([autoCqCarre]) as [Pileup] reads them from the log, not given up on, not already called nor worked on this pass, not
     * written to the log lately. The best by the pile-up's criteria first. It becomes the partner; the ordinary automation arms its message.
     */
    private fun autoAppelCq(t: Long, remplace: Boolean = false): Boolean {
        val moiB = Pileup.base(moi())
        val cq = recus(t, 3).filter { it.appelant != null }.groupBy { Pileup.base(it.appelant!!) }
            .mapNotNull { (b, l) -> l.maxByOrNull { it.tranche }!!.takeIf { b != moiB && cqSimple(it) } }
        if (cq.isEmpty()) return false
        val appels = cq.map { r -> Pileup.Appel(r.appelant!!, r.locator, r.snrDb, 0.0, r.frequenceHz, r.tranche, r.tranche, r.texte) }
        val depuis = depuisDoublon(t)
        val choix = Pileup.file(appels, pileCriteres, connuPile(t), ::paysDe, ::kmDe, restantLos, t, duree(), 2, false).firstOrNull { l ->
            val b = Pileup.base(l.appel.indicatif)
            if (!((autoCqPays && l.nouveauPays) || (autoCqCarre && l.nouveauCarre))) return@firstOrNull false
            if ((abandonnes[b] ?: 0L) >= t) return@firstOrNull false
            // Called once on this pass already (answered or not): never a second automatic call.
            if (synchronized(appeles) { (appeles[cleAppel(b)] ?: Long.MIN_VALUE) >= depuis }) return@firstOrNull false
            contacteCePassage(l.appel.indicatif, t)?.let { noteSaut(l.appel.indicatif, it, t); return@firstOrNull false }
            occupation(l.appel.indicatif, t) == null
        } ?: return false
        val r = cq.first { Pileup.base(it.appelant!!) == Pileup.base(choix.appel.indicatif) }
        // Our CQ left: the armed one dropped (never one under way), the step back at rest so the call starts as from rest. Not resumed after.
        if (qso.etape == Ft8Qso.Etape.CQ) {
            if (remplace && arme) desarme("CQ remplacé : appel de " + r.appelant)
            qso.arrete()
        }
        prepare(t)
        qso.repond(r, t)?.let { autoRaison = it; return false }
        departCq = false; departGuet = true; dernierTx = 0; essais = 0; cqRestant = 0
        choisitFrequence()
        autoRaison = ""
        val carre = choix.appel.locator?.trim()?.uppercase()?.take(4).orEmpty()
        autoAnnonce = Pileup.base(r.appelant!!) to listOfNotNull(
            ("nouveau pays (" + (choix.pays ?: "") + ")").takeIf { autoCqPays && choix.nouveauPays },
            "nouveau locator ($carre)".takeIf { autoCqCarre && choix.nouveauCarre }).joinToString(" et ")
        return true
    }

    /**
     * « Tune »: a pure tone at the TX audio frequency for [tuneS] seconds, the PTT held, to set the power or find
     * one's own signal on the downlink. One click; the same guards as a message (power ceiling, link,
     * band); never over an armed message or a transmission.
     */
    @Synchronized fun tune(dureeMaxS: Int? = null): String? = tune(dureeMaxS, false)

    @Synchronized private fun tune(dureeMaxS: Int?, reglage: Boolean): String? {
        if (arme || enCours != null) return "une émission est déjà armée ou en cours"
        val t = horloge()
        prepare(t)
        refusPermanent(t, reglage)?.let { return it }
        val sim = simule()
        // [dureeMaxS]: a shorter tone asked by the caller (the alignment's), never a longer one than the setting's own bounds.
        val n = if (reglage) (DUREE_REGLAGE_MS * cadence / 1000).toInt()
            else (minOf(tuneS, dureeMaxS ?: tuneS).coerceAtLeast(1) * cadence).coerceAtLeast(cadence)
        val amp = if (reglage) 1.0 else Math.pow(10.0, niveauDb / 20.0)
        val omega = 2 * Math.PI * tonTxHz() / cadence
        val rampe = cadence / 50
        val pcm = ShortArray(n) { i ->
            val g = minOf(1.0, i.toDouble() / rampe, (n - 1 - i).toDouble() / rampe)
            (Math.sin(omega * i) * amp * g * 32767).toInt().toShort()
        }
        if (!sim) {
            val p = poste ?: return "pas de poste pour émettre"
            p.appuie(CLIENT, false, "")?.let { return "PTT refusé : $it" }
        }
        val debutSon = t + (if (sim) 0L else DELAI_PTT_MS)
        niveauEmis.debut()
        enCours = Emission("TUNE", 0, Ft8Qso.tranche(t, ft4()), t, pcm, debutSon, sim, frequenceHz, reglage = reglage).also { it.gainDb = ReglageNiveau.DEPART_DB.toDouble() }
        erreur = ""; raison = ""
        return null
    }

    // ------------------------------------------------------------ « Régler le niveau » (Réglages son)

    /** What the rig's meters and menus say (the IC-9700 by CI-V); null: no such rig (nothing to read, no level setting). Read only. */
    interface MesuresPoste {
        /** The modulation menus, blocking; null when not read. */
        fun menus(): MenusModulation?
        /** ALC and Po at once, blocking. */
        fun metres(): Mesure?
        /** Runs [bloc] with the leg that transmits selected for the readings (SUB in satellite mode), the receive side selected again after. */
        fun surVoieTx(bloc: () -> Unit)
        /** The sound goes by the network link (DATA MOD must be LAN) and not by the USB card. */
        fun reseau(): Boolean
        /** The data flag of the leg that transmits, read back from the rig (confirmation of USB-D), blocking; null when not read. */
        fun donneesTx(): Boolean? = null
        /** This rig takes the one menu write SatMe makes (USB MOD Level, IC-9700 by CAT only). */
        fun usbModEcrivable(): Boolean = false
        /** Writes USB MOD Level (0..255) by CI-V, blocking; true when the rig did not refuse. Only called on the operator's click in the dialog. */
        fun ecritUsbModLevel(valeur: Int): Boolean = false
        /** ALC and Po as the PTT's own loop last read them while SatMe keys the rig (about once a second), never blocking; null when none lately. */
        fun metresRecents(): Mesure? = null
        /** The rig's TX state during the over going or just ended: it said it transmits (true), never said so (false), not read (null). */
        fun pttVu(): Boolean? = null
    }

    /** The PC's side of the sound chain: the output card and its ALSA volume. Null: none (the tests of the sequence, Android). */
    interface CoteCarte {
        /** The output card as found now (read only). */
        fun carte(): ChaineSon.Carte?
        /** Its playback volume (read only), null when not read. */
        fun mixer(): ChaineSon.Mixer?
        /** The card as set (empty: the rig's, found by name). */
        fun carteReglee(): String
        /** The output set to [nom] (null: the present card the diagnosis proposes); null when done, else why not. Never keys anything. */
        fun prendCarte(nom: String?): String?
        /** The card's volume set (percent, unmuted or not); null when done, else why not. Never keys anything. */
        fun regleMixer(pourcent: Int, actif: Boolean): String?
    }

    @Volatile var coteCarte: CoteCarte? = null

    @Volatile var mesuresPoste: MesuresPoste? = null
    private enum class PhaseReglage { REPOS, DONNEES, EMISSION, REMISE }
    @Volatile private var reglagePhase = PhaseReglage.REPOS
    @Volatile private var reglage: ReglageNiveau? = null
    @Volatile private var reglageMessage = ""
    @Volatile private var reglageOk = true
    @Volatile private var reglageDebutMs = 0L
    @Volatile private var reglageFinMs = 0L
    /** The data flags were asked for by the setting (so they are put back, and waited for, at its end). */
    @Volatile private var reglageDonneesPris = false
    @Volatile private var reglageAlcLu: Int? = null
    /** How the last setting ended (null: refused, stopped or cut before a result). */
    @Volatile private var reglageFin: ReglageNiveau.Fin? = null
    @Volatile private var reglagePoLu: Int? = null
    private val reglageEtapes = java.util.concurrent.CopyOnWriteArrayList<String>()
    @Volatile private var menusLus: MenusModulation? = null
    @Volatile private var menusLusMs = Long.MIN_VALUE / 2
    @Volatile private var menusEnCours = false

    /** The setting wants the rig in its data mode now (waiting for it, or sounding): the station switches it between two Doppler rounds. */
    private val reglageVeutDonnees: Boolean get() =
        (reglagePhase == PhaseReglage.DONNEES || reglagePhase == PhaseReglage.EMISSION) && modeDonnees?.possible() == true && !simule()

    /** The setting is under way (the page keeps it alive, STOP is shown). */
    val reglageEnCours: Boolean get() = reglagePhase == PhaseReglage.DONNEES || reglagePhase == PhaseReglage.EMISSION

    /** The menus as last read (at most every 15 s, never while keyed, in the background): the page's warning. */
    private fun menusPourPage(t: Long): MenusModulation? {
        val m = mesuresPoste ?: return null
        if (simule() || emet || menusEnCours || t - menusLusMs < MENUS_MS) return menusLus
        menusEnCours = true; menusLusMs = t
        thread(isDaemon = true, name = "satme-menus-poste") {
            try { menusLus = runCatching { m.menus() }.getOrNull() ?: menusLus } finally { menusEnCours = false }
        }
        return menusLus
    }

    /**
     * « Régler le niveau », on the operator's click alone, from the transmit card, the Son du poste card or the sound assistant: SatMe takes the rig
     * for the time of the setting and gives it back as it was. The sequence: the guards (callsign, band plan, QO-100 beacons, power ceiling, the PTT's
     * own rules), the transmit leg to its data mode (USB-D / LSB-D / FM-D, SUB in satellite mode, as the FT8 data mode does) read back from the rig,
     * then a Tune tone while the rig's ALC and Po are read several times a second and SatMe's own level climbs; at the end, in any case (success,
     * failure, STOP, Escape, time-out, page gone), the PTT first, then the data flags put back as they were. The level is kept on success only.
     * Needs neither the FT8/FT4 listening nor an armed transmission. Never in the demonstration, never over a message.
     */
    fun regleNiveau(avecFil: Boolean = true, usbMod50: Boolean = false): String? {
        val m = mesuresPoste ?: return "réglage du niveau : poste non lisible (IC-9700 par le CAT seulement)"
        if (simule()) return "démonstration : rien n'est émis, le réglage du niveau se fait sur le vrai poste"
        reglageUsbModNote = ""
        var etapeUsbMod = ""
        if (usbMod50) {
            val r = mettreUsbMod50(m)
            if (r.second != null) return r.second
            etapeUsbMod = r.first
        }
        synchronized(this) {
            if (reglagePhase != PhaseReglage.REPOS) return "un réglage du niveau est déjà en cours"
            if (arme || enCours != null) return "une émission est déjà armée ou en cours"
            val t = horloge()
            prepare(t)
            refusPermanent(t, true)?.let { return "réglage du niveau refusé : $it" }
            reglageEtapes.clear(); reglageMessage = ""; reglageOk = true; reglageAlcLu = null; reglagePoLu = null; reglageFin = null
            reglageDebutMs = t; reglageDonneesPris = false
            reglageEtapes += "garde-fous vérifiés ✓ (indicatif, bande, puissance maximale, minuterie)"
            if (etapeUsbMod.isNotEmpty()) reglageEtapes += etapeUsbMod
            if (modeDonnees?.possible() == true) {
                reglageDonneesPris = true
                reglagePhase = PhaseReglage.DONNEES
                reglageEtapes += "passage en mode données (USB-D / LSB-D / FM-D)…"
            } else {
                demarreEmissionReglage()?.let { return it }
            }
        }
        if (avecFil) thread(isDaemon = true, name = "satme-regle-niveau") {
            try {
                // The mode first, outside the leg selection (the CAT loop switches it by its own selections).
                while (reglagePhase == PhaseReglage.DONNEES && pasReglage()) Thread.sleep(40)
                if (reglagePhase == PhaseReglage.EMISSION) m.surVoieTx { while (reglagePhase == PhaseReglage.EMISSION && pasReglage()) Thread.sleep(40) }
            } catch (e: Throwable) {
                synchronized(this) { termineReglage("lecture du poste impossible : ${e.message}", false) }
            }
            synchronized(this) { if (reglageEnCours) termineReglage("réglage interrompu", false) }
            // The modes put back by the CAT loop: waited for, to say it.
            while (reglagePhase == PhaseReglage.REMISE) { pasReglage(); Thread.sleep(100) }
        }
        return null
    }

    /**
     * The operator chose « Mettre à 50 % puis régler »: USB MOD Level written to 128 (50 %) by CI-V, then read back. Pair: the step to show
     * (and the note kept for the result) and the failure message, null on success. Nothing is written unless the guards of the setting pass
     * and the menus read say IC-9700 + USB (not the network link). A failure means the Tune is not started.
     */
    private fun mettreUsbMod50(m: MesuresPoste): Pair<String, String?> {
        fun echec(msg: String): Pair<String, String?> {
            val txt = "réglage du niveau : $msg"
            synchronized(this) { reglageMessage = txt; reglageOk = false; reglageEtapes.clear(); reglageEtapes += txt }
            return "" to txt
        }
        synchronized(this) {
            if (reglagePhase != PhaseReglage.REPOS) return "" to "un réglage du niveau est déjà en cours"
            if (arme || enCours != null) return "" to "une émission est déjà armée ou en cours"
            val t = horloge()
            prepare(t)
            refusPermanent(t, true)?.let { return "" to "réglage du niveau refusé : $it" }
        }
        if (!m.usbModEcrivable()) return echec("USB MOD Level ne se change que sur un IC-9700 piloté en CAT : rien n'a été écrit au poste")
        val reseauLien = runCatching { m.reseau() }.getOrDefault(false)
        val avant = runCatching { m.menus() }.getOrNull()
        val pct = avant?.pourcentUsb
        if (avant == null || pct == null) return echec("USB MOD Level n'a pas pu être lu : rien n'a été écrit au poste")
        if (reseauLien || (avant.dataMod != 3 && avant.dataMod != 4)) return echec("DATA MOD n'est pas sur USB : USB MOD Level n'a pas été touché")
        if (!runCatching { m.ecritUsbModLevel(USB_MOD_50) }.getOrDefault(false))
            return echec("le poste a refusé de mettre USB MOD Level à 50 % (il reste à $pct %) : réglage non lancé")
        val relu = runCatching { m.menus() }.getOrNull()
        if (relu != null) menusLus = relu
        if (relu?.usbModLevel != USB_MOD_50) {
            val lu = relu?.pourcentUsb?.let { "$it %" } ?: "non relu"
            return echec("USB MOD Level n'est pas à 50 % après l'écriture (poste : $lu) : réglage non lancé")
        }
        val note = "USB MOD Level passé de $pct % à 50 %"
        synchronized(this) { reglageUsbModNote = note }
        return "$note ✓ (relu sur le poste)" to null
    }

    /** « USB MOD Level passé de N % à 50 % », put before the result of the setting that follows the write. */
    @Volatile private var reglageUsbModNote = ""

    /** Starts the Tune tone of the setting (called with the lock); null once it sounds, else why not (the setting is then over). */
    private fun demarreEmissionReglage(): String? {
        val err = tune(null, true)
        if (err != null) {
            val msg = (if (reglageUsbModNote.isEmpty()) "" else "$reglageUsbModNote. ") + "réglage du niveau refusé : $err"
            // Before anything was taken (the direct start): only the message; else the normal end, the modes put back.
            if (reglagePhase == PhaseReglage.REPOS) { reglageMessage = msg; reglageOk = false; reglageEtapes += msg } else termineReglage(msg, false)
            return msg
        }
        reglage = ReglageNiveau()
        reglagePhase = PhaseReglage.EMISSION
        reglageEtapes += "émission du ton de réglage (PTT)…"
        return null
    }

    /** One step of the setting: the wait for the data mode, then one reading and one step of the level; false once the sounding is over. */
    fun pasReglage(): Boolean = when (reglagePhase) {
        PhaseReglage.REPOS -> false
        PhaseReglage.REMISE -> { pasRemise(); false }
        PhaseReglage.DONNEES -> pasDonnees()
        PhaseReglage.EMISSION -> pasEmission()
    }

    private fun pasDonnees(): Boolean {
        val t = horloge()
        synchronized(this) {
            if (reglagePhase != PhaseReglage.DONNEES) return false
            if (t - vieMs > VIE_REGLAGE_MS) { termineReglage("page SatMe fermée ou injoignable : réglage coupé", false); return false }
            if (t - t0Donnees() > DONNEES_MAX_MS) {
                termineReglage("le poste n'a pas confirmé le mode données (USB-D) au bout de ${DONNEES_MAX_MS / 1000} s : rien n'a été émis, niveau inchangé", false); return false
            }
        }
        val md = modeDonnees
        // « Confirmed »: the station's switch is done (flags written) and the rig says the transmit leg is in data mode.
        if (md == null || !md.pret()) return true
        val lu = runCatching { mesuresPoste?.donneesTx() }.getOrNull()
        if (lu != true) return true
        synchronized(this) {
            if (reglagePhase != PhaseReglage.DONNEES) return false
            val mode = md.modePoste().orEmpty()
            reglageEtapes += "mode données confirmé par le poste ✓" + (if (mode.endsWith("-D")) " ($mode)" else "")
            demarreEmissionReglage()?.let { return false }
        }
        return true
    }

    private fun t0Donnees() = reglageDebutMs

    private fun pasEmission(): Boolean {
        val r = reglage ?: return false
        val m = runCatching { mesuresPoste?.metres() }.getOrNull()
        synchronized(this) {
            if (reglage !== r) return false
            val e = enCours
            if (e == null || !e.reglage) { termineReglage("réglage interrompu (STOP, minuterie ou garde du poste) : niveau inchangé", false); return false }
            if (t0Vie()) { termineReglage("page SatMe fermée ou injoignable : réglage coupé", false); return false }
            m?.alc?.let { reglageAlcLu = it }; m?.po?.let { reglagePoLu = it }
            noteMetres(e, m)
            if (!r.demarre) r.demarre(e.debutSonMs)
            e.gainDb = r.pas(horloge(), m).toDouble()
            if (r.fin != ReglageNiveau.Fin.EN_COURS) {
                r.retenuDb?.let { niveauDb = it }
                val bon = r.fin == ReglageNiveau.Fin.ALC || r.fin == ReglageNiveau.Fin.MAX_SANS_ALC
                reglageFin = r.fin
                termineReglage(r.message, bon)
                // No power at the top level, or no ALC: the chain read at once (unless the test is at it, it reads it itself).
                if ((r.fin == ReglageNiveau.Fin.SANS_MODULATION || r.fin == ReglageNiveau.Fin.MAX_SANS_ALC) && !testSon.actif) lanceDiagnostic(r.message, true)
                return false
            }
        }
        return true
    }

    private fun t0Vie() = horloge() - vieMs > VIE_REGLAGE_MS

    /** The end, whatever the cause: the PTT first, then the data flags asked for are let go (the CAT loop puts them back, never while keyed). */
    private fun termineReglage(message: String, ok: Boolean) {
        val ph = reglagePhase
        if (ph == PhaseReglage.REPOS || ph == PhaseReglage.REMISE) return
        val etaitCle = enCours?.reglage == true
        if (etaitCle) desarme("Réglage du niveau terminé")
        if (etaitCle) reglageEtapes += "PTT relâché ✓"
        reglage = null; reglageMessage = (if (reglageUsbModNote.isEmpty()) "" else "$reglageUsbModNote. ") + message; reglageOk = ok
        reglageFinMs = horloge()
        if (reglageDonneesPris) { reglagePhase = PhaseReglage.REMISE; reglageEtapes += "remise des modes comme avant…" }
        else reglagePhase = PhaseReglage.REPOS
    }

    private fun pasRemise() {
        val t = horloge()
        synchronized(this) {
            if (reglagePhase != PhaseReglage.REMISE) return
            if (modeDonnees?.remis() != false) { reglageEtapes += "modes remis comme avant ✓"; reglagePhase = PhaseReglage.REPOS }
            else if (t - reglageFinMs > REMISE_MAX_MS) { reglageEtapes += "remise des modes pas confirmée : à vérifier sur le poste"; reglagePhase = PhaseReglage.REPOS }
        }
    }

    private fun reglageJson(t: Long): JSONObject {
        val r = reglage
        val ph = reglagePhase
        return JSONObject().put("possible", mesuresPoste != null).put("actif", reglageEnCours)
            .put("phase", ph.name.lowercase()).put("remise", ph == PhaseReglage.REMISE)
            .put("niveauDb", enCours?.takeIf { it.reglage }?.gainDb ?: niveauDb.toDouble())
            .put("message", reglageMessage).put("ok", reglageOk)
            .put("alc", r?.alcMaxVu ?: JSONObject.NULL)
            .put("alcLu", reglageAlcLu ?: JSONObject.NULL).put("po", reglagePoLu ?: JSONObject.NULL)
            .put("etapes", JSONArray(reglageEtapes.toList()))
    }

    private fun menusJson(t: Long): JSONObject {
        val mp = mesuresPoste
        val m = menusPourPage(t)
        val res = JSONObject().put("lus", m != null).put("dataMod", m?.dataMod ?: JSONObject.NULL).put("usbModLevel", m?.usbModLevel ?: JSONObject.NULL)
            .put("sortieSon", m?.sortieSon ?: JSONObject.NULL)
            .put("usbModEcrivable", runCatching { mp?.usbModEcrivable() }.getOrNull() ?: false)
            .put("sortieSonReseau", runCatching { mp?.reseau() }.getOrNull() ?: false)
        val av = if (mp == null) null else AvertissementNiveau.texte(m, runCatching { mp.reseau() }.getOrDefault(false))
        return res.put("avertissement", av ?: "")
    }

    // ------------------------------------------------------------ the sound sent, and « Pourquoi pas de modulation ? »

    /** The level SatMe hands to the sound path (peak and RMS dBFS, ten times a second while it sends). */
    val niveauEmis = NiveauEmis()

    /** What the last real over showed (the diagnosis's input). */
    private data class ObsOver(val echantillons: Long, val creteDb: Double?, val pttVu: Boolean?, val mode: String?, val alc: Int?, val po: Int?, val t: Long)
    @Volatile private var derniereObs: ObsOver? = null

    /** The diagnosis last made: its links, why it was made, when, whether by itself. */
    private class Diag(val maillons: List<ChaineSon.Maillon>, val raison: String, val auto: Boolean, val t: Long, val carte: ChaineSon.Carte?, val mixer: ChaineSon.Mixer?)
    @Volatile private var diag: Diag? = null
    @Volatile private var diagEnCours = false
    @Volatile private var diagAutoMs = Long.MIN_VALUE / 2

    private fun noteMetres(e: Emission, m: Mesure?) {
        m?.alc?.let { a -> e.alcMax = maxOf(e.alcMax ?: 0, a) }
        m?.po?.let { p -> e.poMax = maxOf(e.poMax ?: 0, p) }
    }

    /** An over ends (once): what it showed is kept; a real over that sent sound without the rig giving power has the chain read at once. */
    private fun finOver(e: Emission) {
        if (e.observe || e.simule) return
        e.observe = true
        val crete = NiveauEmis.arrondi(niveauEmis.creteMaxOverDb)
        val ptt = runCatching { mesuresPoste?.pttVu() }.getOrNull()
        val o = ObsOver(niveauEmis.echantillonsOver, crete, ptt, e.mode, e.alcMax, e.poMax, horloge())
        derniereObs = o
        if (e.reglage || testSon.actif) return
        val sansPuissance = o.po != null && o.po <= ChaineSon.PO_MUET
        if (crete != null && crete > -50.0 && (sansPuissance || ptt == false))
            lanceDiagnostic(if (ptt == false) "le poste n'a pas dit qu'il émettait" else "Po resté à 0 pendant l'émission alors que SatMe envoyait du son", true)
    }

    /** The chain read now, blocking (the rig's menus by CAT when not keyed, the card, its mixer); read only. */
    fun diagnostiqueSon(): List<ChaineSon.Maillon> = litChaine().first

    private fun litChaine(): Triple<List<ChaineSon.Maillon>, ChaineSon.Carte?, ChaineSon.Mixer?> {
        val mp = mesuresPoste
        val menus = if (emet || simule() || mp == null) menusLus
            else runCatching { mp.menus() }.getOrNull()?.also { menusLus = it; menusLusMs = horloge() } ?: menusLus
        val cc = coteCarte
        val carte = runCatching { cc?.carte() }.getOrNull()
        val mixer = runCatching { cc?.mixer() }.getOrNull()
        val o = derniereObs
        val e = ChaineSon.Entrees(emis = o != null, echantillons = o?.echantillons ?: 0L, creteDb = o?.creteDb, carte = carte, mixer = mixer,
            pttVu = o?.pttVu, modePoste = o?.mode, donneesCoche = donnees, menus = menus,
            reseau = runCatching { mp?.reseau() }.getOrNull() ?: false, alc = o?.alc, po = o?.po)
        return Triple(ChaineSon.diagnostique(e), carte, mixer)
    }

    /** The chain read in the background ([auto]: by itself after an over without power, at most once a minute); the page shows it. */
    fun lanceDiagnostic(raison: String, auto: Boolean = false) {
        val t = horloge()
        if (diagEnCours) return
        if (auto && t - diagAutoMs < 60_000L) return
        if (auto) diagAutoMs = t
        diagEnCours = true
        thread(isDaemon = true, name = "satme-chaine-son") {
            try {
                val (l, c, m) = litChaine()
                diag = Diag(l, raison, auto, horloge(), c, m)
            } catch (_: Throwable) {
            } finally { diagEnCours = false }
        }
    }

    /** « Tester en émission »: on the operator's click only, see [TestSonEmission]. */
    val testSon = TestSonEmission(object : TestSonEmission.Banc {
        override fun lance(usbMod50: Boolean) = regleNiveau(true, usbMod50)
        override fun enCours() = reglagePhase != PhaseReglage.REPOS
        override fun emet() = this@Ft8EmissionCoeur.enCours?.reglage == true && this@Ft8EmissionCoeur.emet
        override fun fin() = reglageFin
        override fun message() = reglageMessage
        override fun arrete(pourquoi: String) = this@Ft8EmissionCoeur.arrete(pourquoi, pauseAuto = false)
        override fun diagnostic(): List<ChaineSon.Maillon> {
            val (l, c, m) = litChaine()
            diag = Diag(l, "test en émission", false, horloge(), c, m)
            return l
        }
        override fun menus() = runCatching { mesuresPoste?.menus() }.getOrNull()?.also { menusLus = it; menusLusMs = horloge() }
        override fun usbModEcrivable() = runCatching { mesuresPoste?.usbModEcrivable() }.getOrNull() == true
        override fun ecritUsbMod(valeur: Int) = runCatching { mesuresPoste?.ecritUsbModLevel(valeur) }.getOrNull() == true
        override var niveauDb: Int
            get() = this@Ft8EmissionCoeur.niveauDb
            set(v) { this@Ft8EmissionCoeur.niveauDb = v }
        override fun carteReglee() = runCatching { coteCarte?.carteReglee() }.getOrNull()
        override fun prendCarte(nom: String?): String? { val cc = coteCarte ?: return "pas de carte son du PC"; return runCatching { cc.prendCarte(nom) }.getOrElse { e -> e.message ?: "erreur" } }
        override fun mixer() = runCatching { coteCarte?.mixer() }.getOrNull()
        override fun regleMixer(pourcent: Int, actif: Boolean): String? { val cc = coteCarte ?: return "pas de carte son du PC"; return runCatching { cc.regleMixer(pourcent, actif) }.getOrElse { e -> e.message ?: "erreur" } }
        override var donnees: Boolean
            get() = this@Ft8EmissionCoeur.donnees
            set(v) { this@Ft8EmissionCoeur.donnees = v }
    }, horloge)

    /** The operator's click on « Tester en émission » (the station's PC): null once started, else why not. */
    fun demarreTestSon(): String? {
        if (mesuresPoste == null) return "test en émission : poste non lisible (IC-9700 par le CAT seulement)"
        if (simule()) return "démonstration : rien n'est émis, le test se fait sur le vrai poste"
        synchronized(this) { if (arme || enCours != null) return "une émission est déjà armée ou en cours" }
        testSon.demarre()?.let { return it }
        thread(isDaemon = true, name = "satme-test-son") {
            while (testSon.actif) { runCatching { testSon.pas() }; Thread.sleep(50) }
        }
        return null
    }

    /** A fix asked on a click (never keys anything): « carte » the rig's card by name, « mixer » the card's volume, « remet » the test undone. */
    fun corrigeSon(action: String): String? {
        val cc = coteCarte
        val r = when (action) {
            "carte" -> if (cc == null) "pas de carte son du PC" else cc.prendCarte(null)
            "mixer" -> if (cc == null) "pas de carte son du PC" else cc.regleMixer(TestSonEmission.MIXER_CIBLE, true)
            "remet" -> testSon.remet()
            else -> "action inconnue"
        }
        lanceDiagnostic(if (r == null) "après correction" else "vérification")
        return r
    }

    /** The meters now: the setting's own readings while it sounds, else the PTT loop's. */
    private fun metresLive(): Mesure? = if (reglageEnCours) Mesure(reglageAlcLu, reglagePoLu).takeIf { it.alc != null || it.po != null }
        else if (emet) runCatching { mesuresPoste?.metresRecents() }.getOrNull() else null

    /** The live level for the page's bargraph (polled ten times a second while sending; cheap, never blocking). */
    fun niveauJson(t: Long = horloge()): JSONObject {
        val l = niveauEmis.lecture(t)
        val m = metresLive()
        return JSONObject().put("ok", true).put("emet", enCours != null).put("simule", simule()).put("reglage", reglageEnCours).put("test", testSon.actif)
            .put("creteDb", l?.let { NiveauEmis.arrondi(it.creteDb) } ?: JSONObject.NULL)
            .put("rmsDb", l?.let { NiveauEmis.arrondi(it.rmsDb) } ?: JSONObject.NULL)
            .put("alc", m?.alc ?: JSONObject.NULL).put("po", m?.po ?: JSONObject.NULL)
            .put("metresLisibles", mesuresPoste != null && !simule())
    }

    private fun sonTxJson(t: Long): JSONObject {
        val o = niveauJson(t)
        val d = diag
        val dj = JSONObject().put("enCours", diagEnCours)
        if (d != null) {
            val p = ChaineSon.premier(d.maillons)
            dj.put("raison", d.raison).put("auto", d.auto).put("t", d.t).put("premier", p?.id ?: "").put("resume", ChaineSon.resume(d.maillons))
                .put("maillons", JSONArray(d.maillons.map { m -> JSONObject().put("id", m.id).put("nom", m.nom).put("etat", m.etat.name.lowercase()).put("detail", m.detail).put("action", m.action) }))
            d.carte?.let { c -> dj.put("carte", JSONObject().put("nom", c.nom).put("etat", c.etat.name.lowercase()).put("index", c.index ?: JSONObject.NULL)) }
            d.mixer?.let { m -> dj.put("mixer", JSONObject().put("controle", m.controle).put("pourcent", m.pourcent ?: JSONObject.NULL)
                .put("db", m.db ?: JSONObject.NULL).put("actif", m.actif ?: JSONObject.NULL)) }
        }
        val ts = testSon
        val tj = JSONObject().put("phase", ts.phase.name.lowercase()).put("actif", ts.actif).put("ok", ts.ok ?: JSONObject.NULL).put("message", ts.message)
            .put("journal", JSONArray(ts.journal.toList())).put("essais", ts.essais).put("emisMs", ts.emisTotalMs).put("capMs", ts.capTotalMs)
            .put("changements", JSONArray(ts.changements.map { JSONObject().put("quoi", it.quoi).put("avant", it.avant).put("apres", it.apres) }))
        val obs = derniereObs
        return o.put("diag", dj).put("testSon", tj)
            .put("dernier", obs?.let { JSONObject().put("creteDb", it.creteDb ?: JSONObject.NULL).put("po", it.po ?: JSONObject.NULL).put("alc", it.alc ?: JSONObject.NULL)
                .put("ptt", it.pttVu ?: JSONObject.NULL).put("mode", it.mode ?: "").put("t", it.t) } ?: JSONObject.NULL)
    }

    /** A Tune tone is going out now (the alignment waits for its end). */
    @Synchronized fun tuneEnCours(): Boolean = enCours?.texte == "TUNE"

    /** The audio pitch Tune keys (Hz): where its echo is looked for. */
    fun tonTuneHz(): Int = tonTxHz()

    private fun demarre(n: Long, debutTranche: Long, texte: String, t: Long) {
        refusPermanent(t)?.let { arrete(it, true, pauseAuto = false); return }
        val tons = Ft8Onde.tons(texte, ft4()) ?: run { arrete("message impossible à coder : $texte", true, pauseAuto = false); return }
        val mode = if (ft4()) Ft8Signal.FT4 else Ft8Signal.FT8
        val amplitude = Math.pow(10.0, niveauDb / 20.0)
        // The offset worked out again at the very start: the target (the partner's column) and the last return are the freshest now.
        calageFreqAuTic(t, true)
        val applique = decalageFreqActif()
        val ton = tonTxHz()
        val cible = colonneCibleHz(t)
        val pcm = Ft8Onde.pcm(Ft8Onde.onde(tons, mode, ton.toDouble(), cadence.toDouble(), amplitude))
        val sim = simule()
        niveauEmis.debut()
        if (!sim) {
            val p = poste ?: run { arrete("pas de poste pour émettre", true, pauseAuto = false); return }
            val r = runCatching { p.appuie(CLIENT, false, "") }.getOrElse { it.message ?: "erreur" }
            if (r != null) { arrete("PTT refusé : $r", true, pauseAuto = false); return }
        }
        val maintenant = horloge()
        val debutSon = maxOf(debutTranche + Ft8Qso.DEBUT_MS + calageTxMs, maintenant + (if (sim) 0L else DELAI_PTT_MS))
        val chaine = Ft8CalageFreq.recentes(mesuresCalageFreq(t)).lastOrNull()?.chaineHz
        enCours = Emission(texte, txArme, n, debutTranche, pcm, debutSon, sim, frequenceHz, applique, ton, cible,
            colonne(t).second, chaine, chaine?.let { Ft8CalageFreq.inatteignable(cible, it, BAS_HZ, HAUT_CIBLE_HZ) } ?: 0, calageTxMs, qso.partenaire.orEmpty())
        dernierDepartMs = debutSon - debutTranche
        qso.partenaire?.let { notePartenaireAppele(it, t) }
        erreur = ""
    }

    private fun poursuit(e: Emission, t: Long) {
        if (!e.simule) {
            val p = poste!!
            p.vie(CLIENT)
            // Released by another guard (time-out, link lost, LEILA, STOP from the header): this over is over.
            if (!p.tenuPar(CLIENT)) {
                arrete("PTT relâché : " + p.raisonEtat().ifBlank { "garde du poste" }, true)
                return
            }
        }
        if (t >= e.debutSonMs && !e.simule) {
            if (e.mode == null) e.mode = runCatching { modeDonnees?.modePoste() }.getOrNull()?.takeIf { it.isNotBlank() }
            noteMetres(e, runCatching { mesuresPoste?.metresRecents() }.getOrNull())
        }
        if (t >= e.debutSonMs) {
            val voulu = (((t - e.debutSonMs + AVANCE_SON_MS) * cadence) / 1000).toInt().coerceAtMost(e.pcm.size)
            while (e.pousses < voulu) {
                val k = minOf(voulu - e.pousses, BLOC)
                val bloc = e.pcm.copyOfRange(e.pousses, e.pousses + k)
                if (e.reglage) { val g = Math.pow(10.0, e.gainDb / 20.0); for (i in bloc.indices) bloc[i] = (bloc[i] * g).toInt().toShort() }
                niveauEmis.pousse(bloc, k, t)
                if (!e.simule) poste!!.sonInterne(CLIENT, bloc, k, cadence)?.let { err ->
                    arrete("son vers le poste : $err", true, pauseAuto = false); return
                }
                e.pousses += k
            }
        }
        if (e.pousses >= e.pcm.size) {
            if (e.finSonMs == 0L) e.finSonMs = t
            // The card's cushion played out before the PTT is released.
            if (t - e.finSonMs >= QUEUE_MS && e.tx == 0) {
                // Tune's tone over: nothing noted, nothing to log, the contact untouched.
                finOver(e)
                enCours = null
                if (!e.simule) runCatching { poste?.relache("Tune terminé") }
                raison = "Tune terminé"; arme = false; ft8.presse = false
            } else if (t - e.finSonMs >= QUEUE_MS) {
                finOver(e)
                enCours = null
                if (!e.simule) runCatching { poste?.relache("fin du message FT8/FT4") }
                envois++
                synchronized(envoisRecents) { envoisRecents.addLast(EnvoiRecent(e.debutTrancheMs, e.texte, e.partenaire, e.tonHz, modeArme)); while (envoisRecents.size > 40) envoisRecents.removeFirst() }
                dernier = Triple(e.texte, e.debutTrancheMs, e.hz)
                if (!e.simule) { envoyes.addLast(Envoye(modeArme, e.debutTrancheMs, e.texte, e.debutSonMs - e.debutTrancheMs - Ft8Qso.DEBUT_MS, e.hz, e.appliqueHz, runCatching { liaison().satellite }.getOrNull() != null, e.tonHz, e.cibleHz)); while (envoyes.size > 40) envoyes.removeFirst() }
                qso.envoye(e.tx, t)
                if (!e.simule) journaliseEnvoi(e)
                dernierTx = e.tx; dernierTxTranche = e.tranche
                runCatching { auEnvoi?.invoke(e.texte, e.debutTrancheMs, e.hz) }
                // One click, one message: disarmed now, whatever the sequence proposes next (automatic: the automation decides).
                desarme(if (qso.etape == Ft8Qso.Etape.FINI) "message envoyé, QSO terminé : à noter au carnet" else
                    if (autoMarche) "message envoyé" else "message envoyé (un clic, un message)")
            }
        }
    }

    /** The loop (every 20 ms). */
    fun demarreBoucle() {
        thread(isDaemon = true, name = "satme-ft8-tx", priority = Thread.MAX_PRIORITY) {
            while (true) {
                runCatching { tic() }
                Thread.sleep(20)
            }
        }
    }

    // ------------------------------------------------------------ the page

    fun json(): JSONObject {
        val t = horloge()
        val e = enCours
        val l = runCatching { liaison() }.getOrDefault(Liaison())
        if (!ft8.enMarche) phonie = false
        val alerte = alertePhonie(t, l.satellite)
        val d = decalageHorloge(t)
        val msgs = qso.messages()
        val n = Ft8Qso.tranche(t, ft4())
        // When our next transmission starts, for the page's countdown.
        val prochaine = if (!arme || e != null) null else {
            var k = n
            while (!(Ft8Qso.estPaire(k) == qso.pair && (k > n || (t - k * duree() <= Ft8Qso.debutMaxMs(ft4()) && derniereTranche != k)))) k++
            k * duree() + Ft8Qso.DEBUT_MS
        }
        val o = JSONObject().put("ok", true)
            .put("arme", arme).put("armeTexte", if (arme) texteArme ?: "" else "").put("armeTx", if (arme) txArme else 0).put("emet", e != null).put("simule", simule()).put("emetReel", emet)
            .put("mode", ft8.mode).put("ecoute", ft8.enMarche)
            .put("raison", raison).put("erreur", erreur)
            .put("moi", moi()).put("carre", carre().take(4))
            .put("dernierEnvoi", dernierEnvoi ?: JSONObject.NULL)
            .put("centreActivite", centreActiviteJson())
            .put("etape", qso.etape.name).put("etapeTexte", qso.etape.libelle).put("dernier", qso.dernier)
            .put("partenaire", qso.partenaire ?: "").put("sonCarre", qso.sonCarre ?: "")
            .put("rapportEnvoye", qso.rapportEnvoye?.let { Ft8Qso.rapport(it) } ?: "").put("rapportRecu", qso.rapportRecu?.let { Ft8Qso.rapport(it) } ?: "")
            .put("prochain", qso.prochain).put("pair", qso.pair).put("pairCq", pairCq)
            .put("messages", JSONArray(msgs.mapIndexed { i, m -> JSONObject().put("n", i + 1).put("texte", m)
                .put("genere", qso.genere(i + 1)).put("type", Ft8Pliage.genre(m) ?: if (m.isBlank()) "" else "impossible") }))
            .put("son", poste?.sonVers() ?: JSONObject())
            .put("menusPoste", menusJson(t)).put("reglageNiveau", reglageJson(t)).put("sonTx", sonTxJson(t))
            .put("hz", frequenceHz).put("tient", tient).put("suit", suitPartenaire).put("niveau", niveauDb).put("rrr", rrr)
            .put("prochaineMs", prochaine ?: JSONObject.NULL)
            .put("horloge", d?.let { Math.round(it * 10) / 10.0 } ?: JSONObject.NULL).put("horlogeMax", Ft8Qso.horlogeMaxS(ft4()))
            .put("refus", if (arme && e == null) "" else refusPermanent(t) ?: "")
            .put("envois", envois).put("envoisRecents", envoisRecentsJson())
            // No satellite link (terrestrial, « Direct »): our own signal never comes back to the decoder, the page shows what we sent itself.
            .put("sansRetour", runCatching { liaison().satellite }.getOrNull() == null)
            .put("calageTx", calageJson(t)).put("calageFreq", calageFreqJson(t))
            .put("largeur", Ft8Qso.largeurHz(ft4()))
            .put("noterAuto", noterAuto).put("dernierNote", dernierNote)
            .put("notes", JSONArray(connuVu(t).recents.entries.sortedByDescending { it.value }.take(4).map { JSONObject().put("ind", it.key).put("t", it.value) }))
            .put("donnees", donnees).put("donneesPossible", modeDonnees?.possible() == true)
            .put("donneesActif", veutDonnees && modeDonnees?.possible() == true && modeDonnees.pret())
            .put("modePoste", modeDonnees?.modePoste() ?: "")
            .put("phonie", phonie).put("alertePhonie", alerte)
            .put("auto", JSONObject().put("marche", autoMarche).put("pause", pause).put("pauseRaison", pauseRaison).put("pauseMs", pauseMs).put("actif", autoActif).put("reponse", autoReponse).put("enchaine", autoEnchaine)
                .put("reessais", reessais).put("cqMot", motCq).put("cqRepete", cqRepete).put("cqMax", cqMax).put("cqRestant", cqRestant).put("compte", autoCompte)
                .put("max", autoMax).put("reste", autoReste).put("tuneS", tuneS).put("raison", autoRaison)
                .put("guet", guet?.cible ?: "").put("guetLocator", guet?.locator == true)
                .put("cqPays", autoCqPays).put("cqCarre", autoCqCarre))
        // The call that waits for the end of its station's contact, the stations in a contact with another one, the journal of what went by itself.
        o.put("attente", attente?.let { a -> JSONObject().put("indicatif", a.indicatif).put("avec", a.avec).put("depuisMs", a.depuisMs)
            .put("expireMs", a.depuisMs + ATTENTE_CRENEAUX * duree()) } ?: JSONObject.NULL)
        o.put("occupes", JSONObject(Ft8Occupation.occupees(recus(t, Ft8Occupation.SILENCE + 3), moi(), t, duree())))
        o.put("journal", synchronized(journalPage) { JSONArray(journalPage.map { JSONObject().put("t", it.first).put("texte", it.second) }) })
        o.put("anticipe", anticipe).put("departMaxMs", Ft8Qso.debutMaxMs(ft4()))
        o.put("losMs", l.losMs ?: JSONObject.NULL).put("dureeMs", duree())
        // The contact under way, for the page's card: how many times the same message went, when the partner last answered, who it is.
        o.put("essais", essais).put("dernierRetourMs", qso.dernierRetourMs).put("maintenantMs", t)
        // Read only, for the page's « QSO en cours » overlay: who began the contact and when.
        o.put("initiative", if (qso.jAppelle) "moi" else "lui").put("qsoDebutMs", qso.debutMs)
        qso.partenaire?.let { p ->
            val dx = fr.f4ioz.satcombo.domain.Dxcc.entite(p)
            val c = connuVu(t)
            val carreSien = qso.sonCarre?.takeIf { it.length == 4 }
            o.put("partenaireInfo", JSONObject().put("pays", dx?.nom ?: "").put("iso", dx?.iso ?: "")
                .put("km", carreSien?.let { fr.f4ioz.satcombo.domain.JournalPassage.distanceKm(carre(), it) } ?: JSONObject.NULL)
                .put("nouveauPays", dx != null && dx.nom !in c.pays).put("nouveauCarre", carreSien != null && carreSien !in c.carres)
                .put("deja", Pileup.base(p) in c.indicatifs))
        }
        o.put("pile", jsonPile(t))
        // Our own message decoded on the downlink (a satellite): proof the uplink works, and where it lands.
        val moiB = Ft8Qso.base(moi())
        dernier?.let { (_, tr, hz) ->
            ft8.entendus.firstOrNull { it.mode == ft8.mode && it.tranche == tr && it.appelant?.let { a -> Ft8Qso.base(a) } == moiB }?.let { x ->
                o.put("echo", JSONObject().put("texte", x.texte).put("db", x.rapportDb).put("hz", x.frequenceHz).put("ecartHz", x.frequenceHz - hz))
            }
        }
        if (e != null) o.put("enCours", JSONObject().put("texte", e.texte).put("tx", e.tx).put("hz", e.hz)
            .put("progres", if (e.pcm.isEmpty()) 1.0 else Math.round(e.pousses * 1000.0 / e.pcm.size) / 1000.0))
        dernier?.let { (tx, tr, hz) -> o.put("dernierEnvoi", JSONObject().put("texte", tx).put("t", tr).put("hz", hz)) }
        qso.aNoter?.let { f -> o.put("aNoter", JSONObject().put("indicatif", f.indicatif).put("carre", f.carre)
            .put("rs", f.rapportEnvoye).put("rr", f.rapportRecu).put("t", f.quandMs).put("satellite", l.satellite ?: "")) }
        // Where the signal goes: the uplink and where it comes back on the downlink.
        val ou = JSONObject().put("satellite", l.satellite ?: "").put("inverse", l.inverse)
        l.monteeHz?.let { ou.put("monteeHz", Ft8Montee.montee(it, frequenceHz, l.inverse)) }
        l.descenteHz?.let { ou.put("descenteHz", Ft8Montee.descente(it, frequenceHz)) }
        o.put("ou", ou)
        return o
    }

    /** The messages heard in the last half hour grouped by conversation (see [Ft8Conversations]), for the page's « Par conversations » view. */
    fun conversationsJson(seulementMiens: Boolean, t: Long = horloge()): JSONObject {
        val l = ft8.entendus.filter { it.mode == ft8.mode && t - it.tranche < 30 * 60_000L }.takeLast(600)
            .map { fr.f4ioz.satcombo.domain.Ft8Conversations.Ligne(it.tranche, it.appelant, it.appele, it.texte) }
        val g = fr.f4ioz.satcombo.domain.Ft8Conversations.groupe(l, moi(), qso.partenaire, seulementMiens)
        return JSONObject().put("ok", true).put("moi", moi()).put("conversations", JSONArray(g.map { c ->
            JSONObject().put("cle", c.cle).put("a", c.a).put("b", c.b).put("derniereMs", c.derniereMs).put("termine", c.etat == fr.f4ioz.satcombo.domain.Ft8Conversations.Etat.TERMINE)
                .put("miene", c.miene).put("lignes", JSONArray(c.lignes.takeLast(40).map { x -> JSONObject().put("t", x.tMs).put("de", x.de ?: "").put("a", x.a ?: "").put("texte", x.texte) }))
        }))
    }

    /** The page's settings and actions (POST). */
    fun reglage(q: Map<String, String>): JSONObject {
        fun ok() = json()
        fun non(m: String) = json().put("ok", false).put("erreur", m)
        q["hz"]?.toIntOrNull()?.let { synchronized(this) { frequenceHz = it } }
        q["tient"]?.let { tient = it == "1" }
        q["suit"]?.let { suitPartenaire = it == "1" }
        q["niveau"]?.toIntOrNull()?.let { niveauDb = it }
        q["noterAuto"]?.let { noterAuto = it == "1" }
        q["pair"]?.let { synchronized(this) { pairCq = it == "1"; if (qso.etape == Ft8Qso.Etape.CQ) qso.appelleCq(pairCq, horloge()) } }
        q["rrr"]?.let { rrr = it == "1" }
        q["donnees"]?.let { donnees = it == "1" }
        q["phonie"]?.let { passeEnPhonie(it == "1") }
        q["cqmot"]?.let { motCq = it; synchronized(this) { qso.motCq = motCq } }
        q["ar"]?.let { autoReponse = it == "1" }
        q["ae"]?.let { autoEnchaine = it == "1" }
        q["reste"]?.let { autoReste = it == "1" }
        q["re"]?.toIntOrNull()?.let { reessais = it }
        q["cqr"]?.let { cqRepete = it == "1" }
        q["acp"]?.let { autoCqPays = it == "1" }
        q["acc"]?.let { autoCqCarre = it == "1" }
        q["anticipe"]?.let { anticipe = it == "1" }
        if (q["attente"] == "0") annuleAttente("annulé par l'opérateur")
        q["cqmax"]?.toIntOrNull()?.let { cqMax = it }
        q["amax"]?.toIntOrNull()?.let { autoMax = it }
        q["tunes"]?.toIntOrNull()?.let { tuneS = it }
        q["pile"]?.let { v -> pileCriteres = v.split(',').mapNotNull { Pileup.Critere.de(it) }.toSet() }
        q["pileIgnore"]?.let { pileIgnore = it == "1" }
        q["pileSuivant"]?.let { pileSuivant = it == "1" }
        q["pilePurge"]?.toIntOrNull()?.let { pilePurge = it }
        q["guet"]?.let { g -> guette(g)?.let { m -> return non(m) } }
        q["tx"]?.toIntOrNull()?.let { choisit(it) }
        for (i in 1..6) q["msg$i"]?.let { edite(i, it)?.let { m -> return non(m) } }
        if (q["oublie"] == "1") oublieFin()
        if (q["noter"] == "1") note(q["c"], q["l"], q["rs"], q["rr"], q["n"].orEmpty())?.let { return non(it) }
        return ok()
    }

    /** The start's correction and what measures it: for the page. */
    private fun calageJson(t: Long): JSONObject {
        val b = bilanCalage(t)
        val o = JSONObject().put("ms", calageTxMs).put("min", calageMinMs).put("max", Ft8Calage.MAX_MS).put("auto", calageAuto).put("simule", simule())
        if (b == null) return o.put("mesure", false)
        return o.put("mesure", true).put("n", b.n).put("tranches", b.tranches).put("coherent", b.coherent)
            .put("dtMoi", Math.round(b.dtMoi * 100) / 100.0).put("reference", Math.round(b.reference * 100) / 100.0)
            .put("ecartMs", Math.round(b.ecartS * 1000)).put("latenceMs", Math.round(b.latenceS * 1000)).put("dispersionMs", Math.round(b.dispersionS * 1000))
            .put("cibleMs", Ft8Calage.cibleRapide(mesuresCalage(t), calageMinMs) ?: JSONObject.NULL)
    }

    companion object {
        const val CLE_DEROULE = "pc_ft8_deroule"
        const val CLE_CALAGE_AUTO = "pc_ft8_calage_tx_auto"
        const val CLE_CALAGE_FREQ_AUTO = "pc_ft8_calage_freq_auto"
        const val CLE_CALAGE_FREQ_SAT = "pc_ft8_calage_freq_sat"
        const val CLE_CHAINE = "pc_ft8_chaine_hz"
        const val CLE_CHAINE_SAT = "pc_ft8_chaine_sat"
        /** The audio band for the target column (the tone's body stays under the rig's 2.8 kHz). */
        const val HAUT_CIBLE_HZ = 2_800
        /** The PTT's client for SatMe's own FT8/FT4 audio. */
        const val CLIENT = "satme-ft8"
        const val BAS_HZ = 200
        const val HAUT_HZ = 2_900
        /** The PTT keyed this long before the audio (the rig's relay, its TX settling). */
        const val AVANCE_PTT_MS = 200L
        const val DELAI_PTT_MS = 150L
        /** The 73s sent again at most when the partner repeats its RR73 after ours. */
        const val RENVOIS_73_MAX = 2
        /** The automation waits for the last slot's decode until this long before the latest start (ms), then decides without it. */
        const val MARGE_DECISION_MS = 150L
        /** The audio pushed this far ahead of the clock (the card's cushion is 60 ms). */
        const val AVANCE_SON_MS = 80L
        /** After the last sample: the card's cushion played before the PTT goes. */
        const val QUEUE_MS = 200L
        const val BLOC = 960
        const val DUREE_REGLAGE_MS = 8_600L
        /** The wait for the rig's data mode, the page's silence that cuts the setting, the wait for the modes put back. */
        const val DONNEES_MAX_MS = 6_000L
        const val VIE_REGLAGE_MS = 2_500L
        const val REMISE_MAX_MS = 5_000L
        const val MENUS_MS = 15_000L
        /** USB MOD Level written by the dialog: 128 of 255, 50 %. */
        const val USB_MOD_50 = 128
        /** A call that waits for the end of its station's contact is dropped after this many slots (90 s in FT4, 3 min in FT8). */
        const val ATTENTE_CRENEAUX = 12
        /** The page silent longer than this: stopped. */
        const val VIE_MS = 15_000L
        /** The log read again at most this often ([connuVu]). */
        const val CONNU_MS = 10_000L
        /** … and never in this first part of a slot, when the answer to the slot just decoded is decided. */
        const val CONNU_CALME_MS = 3_000L
        /** How long after the last satellite link the guess still counts as a satellite one (then: terrestrial, the time bound alone). */
        const val SATELLITE_RECENT_MS = 10 * 60_000L
    }
}
