/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.AfskDemodulateur
import fr.f4ioz.satcombo.aprs.Aprs
import fr.f4ioz.satcombo.aprs.Ax25
import fr.f4ioz.satcombo.aprs.Paquet
import fr.f4ioz.satcombo.aprs.Trame
import java.io.File
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * APRS heard through the PC's sound card (AFSK 1200 baud, the engine's
 * demodulator), kept as the phone keeps it: one file per UTC day
 * (`aprs/AAAA-MM-JJ.txt`, "ms⇥satellite⇥AX.25 in base64"), the same frame
 * heard twice within 5 s kept once, the last 7 days read back at start.
 * The map's window ([fenetre]: the last 48 hours, up to [MAX_FENETRE]
 * frames) is read back from the same files: the stations and their trails
 * survive a restart.
 */
class AprsPc(private val dossier: File, private val satellite: () -> String, private val horloge: () -> Long = System::currentTimeMillis,
             /** Who we are for the trophies: callsign, latitude, longitude (as the phone's AprsHub.joueur). */
             private val joueur: () -> Triple<String, Double?, Double?> = { Triple("", null, null) }) {

    @Volatile var paquets: List<Paquet> = emptyList()
        private set
    /** The last [FENETRE_MS] of frames, newest first, at most [MAX_FENETRE]: the map's stations and trails. */
    @Volatile var fenetre: List<Paquet> = emptyList()
        private set
    @Volatile private var demod: AfskDemodulateur? = null
    /** The AFSK decoder's tap for the signal views (eye, tones, bits); null until the card's sound has come. */
    val sonde: fr.f4ioz.satcombo.visu.SondeSignal? get() = demod?.sonde
    @Volatile private var rateDemod = 0
    /** Frames since the start: the page's "new" counter. */
    @Volatile var recues = 0
        private set

    private val jour = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    /** The frames found afterwards (their time and content), kept apart (declared before the first reading): the day files stay as the phone reads them. */
    private val fichierRetrouvees = File(dossier.parentFile ?: dossier, "aprs-retrouvees.txt")
    @Volatile private var retrouvees: Set<String> = emptySet()
    private fun cleRetrouvee(t: Trame, quand: Long) = quand.toString() + ":" + Ax25.encode(t).contentHashCode()

    init { charge() }

    // ------------------------------------------------------------ the game, as the phone's

    @Volatile private var _trophees: fr.f4ioz.satcombo.aprs.Trophees.Etat? = null
    /** Read (or worked out) the first time they are wanted: by then the station knows where it is. */
    @get:Synchronized var trophees: fr.f4ioz.satcombo.aprs.Trophees.Etat
        get() = _trophees ?: run { _trophees = fr.f4ioz.satcombo.aprs.Trophees.Etat(); chargeTrophees(); _trophees!! }
        private set(v) { _trophees = v }
    /** What deserves a cheer, newest first, with its time (the page shows the recent ones). */
    @Volatile var evenements: List<Pair<Long, fr.f4ioz.satcombo.aprs.Trophees.Evenement>> = emptyList()
        private set
    /** Kept apart from the 7-day history: the history going does not take the trophies away. */
    private val fichierTrophees = File(dossier.parentFile ?: dossier, "aprs-trophees.txt")
    private val pays: (String) -> String? = { c -> fr.f4ioz.satcombo.domain.Dxcc.entite(fr.f4ioz.satcombo.aprs.AprsJeu.base(c))?.nom }

    /** Read; the first time, worked out from the history already here, silently. */
    private fun chargeTrophees() {
        if (fichierTrophees.exists()) {
            trophees = runCatching { fr.f4ioz.satcombo.aprs.Trophees.lit(fichierTrophees.readText()) }.getOrDefault(trophees); return
        }
        if (paquets.isEmpty()) return
        val (moi, lat, lon) = joueur()
        var e = fr.f4ioz.satcombo.aprs.Trophees.Etat()
        val vus = ArrayList<Paquet>()
        paquets.sortedBy { it.quand }.forEach { p -> vus += p; e = fr.f4ioz.satcombo.aprs.Trophees.avec(e, p, vus, moi, lat, lon, pays).first }
        trophees = e
        runCatching { fichierTrophees.writeText(fr.f4ioz.satcombo.aprs.Trophees.ecrit(e)) }
    }

    @Synchronized private fun note(p: Paquet) {
        val (moi, lat, lon) = joueur()
        val (e, ev) = fr.f4ioz.satcombo.aprs.Trophees.avec(trophees, p, paquets, moi, lat, lon, pays)
        if (e != trophees) { trophees = e; runCatching { fichierTrophees.writeText(fr.f4ioz.satcombo.aprs.Trophees.ecrit(e)) } }
        if (ev.isNotEmpty()) evenements = (ev.map { horloge() to it } + evenements).take(50)
    }

    private fun charge() {
        retrouvees = runCatching { fichierRetrouvees.readLines().filter { it.isNotBlank() }.toSet() }.getOrDefault(emptySet())
        val maintenant = horloge()
        val depuis = maintenant - 7 * 86_400_000L
        // Only the files of the last 8 days are read (a day file is named after its UTC day).
        val premierJour = jour.format(Date(depuis - 86_400_000L))
        val tout = (dossier.listFiles { f -> f.name.endsWith(".txt") && f.name >= premierJour } ?: emptyArray())
            .flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()).mapNotNull { lit(it) } }
            .filter { it.quand >= depuis }.sortedByDescending { it.quand }
        paquets = tout.take(MAX)
        fenetre = tout.asSequence().filter { it.quand >= maintenant - FENETRE_MS }.take(MAX_FENETRE).toList()
    }

    @Volatile private var archive: Triple<Long, Int, List<Paquet>>? = null

    /**
     * The frames of the last [jours] days read again from the day files (kept a minute): what needs more than the
     * week in memory — a station's telemetry, whose definitions come rarely.
     */
    fun archives(jours: Int = 30): List<Paquet> {
        val maintenant = horloge()
        archive?.let { (t, j, l) -> if (j == jours && maintenant - t in 0..60_000L) return l }
        val depuis = maintenant - jours * 86_400_000L
        // Its own formatter: this one is called from the web server's threads.
        val premierJour = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(depuis - 86_400_000L))
        val l = (dossier.listFiles { f -> f.name.endsWith(".txt") && f.name >= premierJour } ?: emptyArray())
            .flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()).mapNotNull { lit(it) } }
            .filter { it.quand >= depuis }
        archive = Triple(maintenant, jours, l)
        return l
    }

    private fun lit(ligne: String): Paquet? = runCatching {
        val (ms, sat, b64) = ligne.split('\t', limit = 3)
        val t = Ax25.decode(Base64.getDecoder().decode(b64)) ?: return null
        Aprs.lit(t, ms.toLong()).copy(emis = sat == EMIS, satellite = if (sat == EMIS) "" else sat,
            retrouvee = retrouvees.isNotEmpty() && cleRetrouvee(t, ms.toLong()) in retrouvees)
    }.getOrNull()

    /** True while the sound is not on the air (the SDR's test generator, a recording played back). */
    @Volatile var horsAntenne: () -> Boolean = { false }
    /** Frames decoded off the air: counted only, never kept, cheered nor put in a pass's journal. */
    @Volatile var essais = 0
        private set

    /** Each HDLC frame heard on the air (AX.25 or bare, FCS removed): the SSDV packets looked for in them. */
    @Volatile var surOctets: ((ByteArray) -> Unit)? = null

    /** The same frames again, for the KISS TCP and AGWPE servers (listening only): on the air only. */
    @Volatile var surAx25: ((ByteArray) -> Unit)? = null

    /** The decoder's counts since it started: frames heard clean, mended (1 or 2 bits), FX.25, IL2P. */
    val statsDecodeur: fr.f4ioz.satcombo.aprs.StatsAfsk get() = demod?.statistiques ?: fr.f4ioz.satcombo.aprs.StatsAfsk()

    /** The last frames heard on the air that needed help, newest first: (ms, TNC2 line, « corrigée 1 bit », « FX.25 »…). */
    @Volatile var marquees: List<Triple<Long, String, String>> = emptyList()
        private set

    /** A block of the card's sound. */
    fun ecoute(pcm: ShortArray, n: Int, rate: Int) {
        val d = demod?.takeIf { rateDemod == rate } ?: AfskDemodulateur(rate) { t ->
            if (runCatching { horsAntenne() }.getOrDefault(false)) essais++ else ajoute(t, horloge())
        }.also { a ->
            a.surOctets = { o ->
                if (!runCatching { horsAntenne() }.getOrDefault(false)) {
                    surOctets?.invoke(o)
                    surAx25?.let { f -> runCatching { f(o) } }
                }
            }
            a.surReception = { r ->
                val m = r.marque
                if (m != null && !runCatching { horsAntenne() }.getOrDefault(false)) {
                    val ligne = r.trame?.tnc2() ?: Ax25.entete(r.octets.copyOf(r.octets.size - 2))?.ligne() ?: "?"
                    marquees = (listOf(Triple(horloge(), ligne, m)) + marquees).take(20)
                }
            }
            demod = a; rateDemod = rate
        }
        runCatching { d.traite(pcm, n) }
        if (d.occupe && !runCatching { horsAntenne() }.getOrDefault(false)) dernierOccupeMs = horloge()
    }

    @Volatile private var dernierOccupeMs = 0L
    /** A packet was on the channel within the last [depuisMs] (the decoder's carrier detect): the digipeater is sending, not listening. */
    fun canalOccupe(depuisMs: Long = 600L): Boolean = horloge() - dernierOccupeMs < depuisMs

    /**
     * Each frame heard on the air and kept (not the ones sent, not the test
     * generator's nor a recording's): the iGate's input.
     */
    @Volatile var surRecue: ((Trame, Long) -> Unit)? = null

    /** Where the ISS was at a time (latitude, longitude): set by Main, from the orbit; null until the satellites are known. */
    @Volatile var positionIss: ((Long) -> Pair<Double, Double>?)? = null

    /** The ISS beacon's dummy point replaced by the real position, for what is already here (the history, read before the orbits were). */
    fun corrigeIss() {
        val f = positionIss ?: return
        if (paquets.none { fr.f4ioz.satcombo.aprs.AprsIss.fictive(it) } && fenetre.none { fr.f4ioz.satcombo.aprs.AprsIss.fictive(it) }) return
        // A first look: no orbit yet, nothing changes (and nothing is worked out again for nothing).
        if (f(horloge()) == null) return
        synchronized(this) {
            paquets = paquets.map { fr.f4ioz.satcombo.aprs.AprsIss.corrige(it, f) }
            fenetre = fenetre.map { fr.f4ioz.satcombo.aprs.AprsIss.corrige(it, f) }
        }
    }

    @Synchronized fun ajoute(t: Trame, quand: Long): Boolean {
        if (paquets.any { it.trame == t && kotlin.math.abs(it.quand - quand) < 5_000 }) return false
        trophees   // read (or worked out from the history) before this frame joins it: this one is cheered
        val sat = satellite().replace('\t', ' ')
        val p = Aprs.lit(t, quand).copy(satellite = sat).let { q -> positionIss?.let { f -> fr.f4ioz.satcombo.aprs.AprsIss.corrige(q, f) } ?: q }
        runCatching {
            dossier.mkdirs()
            File(dossier, jour.format(Date(quand)) + ".txt").appendText(
                "$quand\t$sat\t" + Base64.getEncoder().encodeToString(Ax25.encode(t)) + "\n")
        }
        paquets = (listOf(p) + paquets).take(MAX)
        garde(p)
        recues++
        runCatching { note(p) }
        surRecue?.let { f -> runCatching { f(t, quand) } }
        return true
    }

    /**
     * A frame found afterwards in a recording ([RelectureAprsPc]): kept at its own time [quand] with the pass's
     * satellite [sat], marked « retrouvée ». Not counted as new on the air, never handed to the iGate (it is old).
     * False when the log already has it (the same frame within 20 s).
     */
    @Synchronized fun ajouteRetrouvee(t: Trame, quand: Long, sat: String): Boolean {
        if (paquets.any { it.trame == t && kotlin.math.abs(it.quand - quand) < 20_000 } ||
            fenetre.any { it.trame == t && kotlin.math.abs(it.quand - quand) < 20_000 }) return false
        trophees
        val nom = sat.replace('\t', ' ')
        val p = Aprs.lit(t, quand).copy(satellite = nom, retrouvee = true).let { q -> positionIss?.let { f -> fr.f4ioz.satcombo.aprs.AprsIss.corrige(q, f) } ?: q }
        runCatching {
            dossier.mkdirs()
            File(dossier, jour.format(Date(quand)) + ".txt").appendText("$quand\t$nom\t" + Base64.getEncoder().encodeToString(Ax25.encode(t)) + "\n")
            fichierRetrouvees.appendText(cleRetrouvee(t, quand) + "\n")
        }
        retrouvees = retrouvees + cleRetrouvee(t, quand)
        // Newest first: it takes its place among the frames of its time.
        if (quand >= horloge() - 7 * 86_400_000L) paquets = (paquets + p).sortedByDescending { it.quand }.take(MAX)
        if (quand >= horloge() - FENETRE_MS) fenetre = (fenetre + p).sortedByDescending { it.quand }.take(MAX_FENETRE)
        runCatching { note(p) }
        return true
    }

    /** The frames already kept around a time: what a second reading must not add twice. */
    fun connues(deMs: Long, aMs: Long): List<Pair<Trame, Long>> =
        (paquets.asSequence() + fenetre.asSequence()).filter { it.quand in deMs..aMs }.map { it.trame to it.quand }.distinct().toList()

    /** A frame this station has just sent: shown and kept with the others, marked as sent (as on the phone). */
    @Synchronized fun ajouteEmis(t: Trame, quand: Long) {
        trophees
        val p = Aprs.lit(t, quand).copy(emis = true)
        runCatching {
            dossier.mkdirs()
            File(dossier, jour.format(Date(quand)) + ".txt").appendText("$quand\t$EMIS\t" + Base64.getEncoder().encodeToString(Ax25.encode(t)) + "\n")
        }
        paquets = (listOf(p) + paquets).take(MAX)
        garde(p)
        runCatching { note(p) }
    }

    /** [p] at the head of the map's window, what is older than [FENETRE_MS] let go. */
    private fun garde(p: Paquet) {
        val limite = horloge() - FENETRE_MS
        val l = ArrayList<Paquet>(minOf(fenetre.size + 1, MAX_FENETRE))
        l += p
        for (q in fenetre) { if (l.size >= MAX_FENETRE || q.quand < limite) break; l += q }
        fenetre = l
    }

    companion object {
        const val MAX = 2000
        /** The map's window: 48 hours, 20 000 frames at most (a busy 144.800 MHz). */
        const val FENETRE_MS = 48 * 3_600_000L
        const val MAX_FENETRE = 20_000
        /** In the file's satellite column: this line was sent, not heard (the phone's mark). */
        const val EMIS = "↑"
    }
}
