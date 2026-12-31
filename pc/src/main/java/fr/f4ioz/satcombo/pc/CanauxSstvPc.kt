/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.Stockage
import fr.f4ioz.satcombo.sstv.CanauxSstv
import fr.f4ioz.satcombo.sstv.ClassementSstv
import fr.f4ioz.satcombo.sstv.CibleAfc
import fr.f4ioz.satcombo.sstv.DemodCanalSstv
import fr.f4ioz.satcombo.sstv.RechercheTransponderSstv
import fr.f4ioz.satcombo.sstv.SstvMode
import org.json.JSONArray
import org.json.JSONObject
import fr.f4ioz.satcombo.sstv.SstvMeta
import java.io.File
import java.lang.management.ManagementFactory
import kotlin.math.abs

/**
 * Several SSTV pictures received at once on QO-100 (« Canaux SSTV
 * simultanés »): when the search over the whole transponder
 * ([RechercheLargeSstvPc]) confirms a picture away from the main decoder's
 * tuning, a channel opens on it ([CanauxSstv]'s rules), without touching the
 * receiver: a USB channel of 3 kHz taken from the transponder's stream
 * ([DemodCanalSstv]) and a decoder of its own ([SstvPc.pourCanal]: its own
 * picture, sound kept with it, live quality and fine tuning — which moves
 * only the channel's dial). Its pictures go to the same gallery, named as any
 * QO-100 picture, with their frequency and channel in the sidecar.
 *
 * « Garder les dernières secondes du transpondeur » ([tamponS]: non, 10 s
 * to 4 min, [TAMPONS_S]): the whole transponder's stream (529 200 S/s around
 * [RechercheTransponderSstv.CENTRE_HZ], the receiver's 1 058 400 brought down
 * by two: all of the transponder's 500 kHz) kept in one ring of 16-bit pairs
 * shared by every channel (2.1 MB a second), allocated once in pieces of
 * [BLOC] samples (never one array of 500 MB), let go when the setting is
 * lowered; only as much as this JVM's memory allows ([tamponEffectif]). A channel opening starts in it
 * far enough back ([recul]) for the picture's VIS header and first lines,
 * heard before the search confirmed it, then catches up with the live stream
 * faster than real time: nothing is lost to the time the search takes.
 * Without it (« non »), a ring of [MIN_S] s only: the channel starts live.
 *
 * A channel holds while its picture comes, and while the search still sees its
 * cadence on its frequency ([propose]: a picture seen again there, or a few kHz
 * off with a neighbouring cadence, is the same station — the channel is moved
 * onto the better estimate while no picture is under way, never a second one
 * opened). Closed, it says what it got: the pictures kept and their marks, or
 * why nothing was. Each picture of a channel whose header the ring still holds
 * is decoded again from the IQ in the background ([RepriseIqPc], « _r2 »).
 *
 * The receiver's thread only copies into the ring (no lock, no allocation:
 * one writer, the count published last; a reader checks it was not
 * overtaken). The channels are demodulated and decoded on one thread of the
 * lowest priority, never on the receiver's; a channel still behind real time
 * after its catch-up ([RETARD_MAX_S]) jumps to the live stream, with a note;
 * behind again, the most recent channel is closed.
 *
 * Receive only: nothing here moves the receiver, writes the rig or transmits.
 */
class CanauxSstvPc(
    private val stockage: Stockage,
    private val dossier: File,
    /** Who receives (QO-100, the locator, the callsign). */
    private val contexte: () -> SstvPc.Contexte,
    private val horloge: () -> Long = System::currentTimeMillis,
    /** False (the tests): no thread, [pompe] and [tic] called by hand. */
    private val filAuto: Boolean = true,
) {
    /** « Canaux SSTV simultanés », 0..[CanauxSstv.MAX] ([CanauxSstv.DEFAUT] when never chosen). */
    var limite: Int
        get() = CanauxSstv.borne(stockage.getInt(CLE, CanauxSstv.DEFAUT))
        set(v) {
            stockage.edit().putInt(CLE, CanauxSstv.borne(v)).apply()
            for (id in CanauxSstv.enTrop(ouverts(), CanauxSstv.borne(v))) ferme(id, "réglage abaissé")
        }

    /** « QO-100 en parallèle » listens now (a pass): it takes one of the tab's places, the channels one less. */
    @Volatile var paralleleEcoute: () -> Boolean = { false }

    /** The channels allowed now ([CanauxSstv.limiteEffective]). */
    fun limiteEffective(): Int = CanauxSstv.limiteEffective(limite, runCatching { paralleleEcoute() }.getOrDefault(false))

    /** Where the main decoder listens on QO-100 (sky Hz), null when it does not (set by whoever knows it). */
    @Volatile var principalHz: () -> Long? = { null }

    /**
     * The decoder listening there (the main one, or « QO-100 en parallèle ») has a picture under way, or the wait it
     * may still read one from its own sound (true: the old rule, no channel under it). Set by whoever knows it.
     */
    @Volatile var principalDecode: () -> Boolean = { true }

    /** Each new channel's decoder wired as the main one's (gallery's hooks, test generator, log): set by [SonStation]. */
    @Volatile var configure: (SstvPc) -> Unit = {}

    /** Where a note is written (the PC's log). */
    @Volatile var journal: (String) -> Unit = { System.err.println(it) }

    // ------------------------------------------------------------ the ring, written by the receiver's thread

    private val demodRef = DemodCanalSstv()
    /** The stream's rate (529 200 S/s). */
    val cadence = demodRef.cadence

    /**
     * « Garder les dernières secondes du transpondeur »: 0 (non) or one of [TAMPONS_S]. Never chosen: [DEFAUT_S] when
     * this JVM may take it and still keep [MARGE_OCTETS] free, else the longest that fits ([tamponParDefaut]).
     */
    var tamponS: Int
        get() = stockage.getInt(CLE_TAMPON, -1).takeIf { it in TAMPONS_S } ?: tamponParDefaut()
        set(v) { if (v in TAMPONS_S) stockage.edit().putInt(CLE_TAMPON, v).apply() }

    /** This JVM's memory ceiling (bytes), the test's own when set. */
    internal var memoireMax: () -> Long = { Runtime.getRuntime().maxMemory() }

    /** [s] s of the ring fit this JVM's memory, [MARGE_OCTETS] kept free for the rest of SatMe-PC. */
    fun tient(s: Int): Boolean = s <= 0 || memoireMax() - octets(s) >= MARGE_OCTETS

    /** [DEFAUT_S] when it fits, else the longest of [TAMPONS_S] that does (0: none). */
    fun tamponParDefaut(): Int = if (tient(DEFAUT_S)) DEFAUT_S else TAMPONS_S.filter { it > 0 && tient(it) }.maxOrNull() ?: 0

    /** What is really kept: the setting, or the longest below it this JVM's memory allows. */
    fun tamponEffectif(): Int { val v = tamponS; return TAMPONS_S.filter { it in 1..v && tient(it) }.maxOrNull() ?: 0 }

    /** The note shown when the memory keeps less than the setting asks ("" when it keeps it all). */
    fun conseilTampon(): String {
        val v = tamponS; val e = tamponEffectif()
        if (e >= v) return ""
        val mo = memoireMax() / (1L shl 20)
        return "PC puissant conseillé : la mémoire de Java ($mo Mo) ne permet de garder que " + (if (e > 0) "$e s" else "quelques secondes") + " du transpondeur, pas $v s"
    }

    /** The ring's samples for [s] s (at least [MIN_S]), in whole pieces of [BLOC]. */
    private fun echantillons(s: Int): Int {
        val n = (maxOf(s.toDouble(), MIN_S) * cadence).toLong()
        return (((n + BLOC - 1) / BLOC) * BLOC).toInt()
    }

    /** The ring's bytes for [s] s. */
    fun octets(s: Int): Long = 4L * echantillons(s)

    /** How far back a channel opening starts (s): the ring less a second's margin, at most [RECUL_MAX_S]; 0 without it. */
    fun recul(): Double { val e = tamponEffectif(); return if (e <= 0) 0.0 else minOf(e - 1.0, RECUL_MAX_S) }

    /** The ring: pieces of [BLOC] complex samples (16-bit I, Q), [n] samples in all. */
    private class Anneau(val blocs: Array<ShortArray>, val n: Int)

    // One writer ([flux]); [ecrits] published after the samples.
    @Volatile private var anneau: Anneau? = null
    @Volatile private var ecrits = 0L
    // When the stream was last seen moving ([tic]'s clock): no clock read on the receiver's thread.
    @Volatile private var fluxMs = 0L
    private var ecritsVus = -1L

    /** The stream is wanted: channels may open or are open, the transponder is to be kept, a picture's IQ is kept. */
    fun veutFlux(): Boolean = limite > 0 || tamponS > 0 || canaux.isNotEmpty() || ombres.isNotEmpty()

    /**
     * The ring made (or let go) as the settings want: called once a second by the search's thread, never by the
     * receiver's — a new one only when the setting changed (the channels open are closed then).
     */
    fun prepare(permis: Boolean = true) {
        repere()
        val voulu = if (permis && veutFlux()) echantillons(tamponEffectif()) else 0
        if ((anneau?.n ?: 0) == voulu) return
        for (c in canaux) ferme(c.id, "mémoire du transpondeur changée")
        // The old one let go before the new one is taken: never both at once.
        anneau = null
        if (voulu > 0) {
            val a = runCatching { Anneau(Array(voulu / BLOC) { ShortArray(2 * BLOC) }, voulu) }.getOrNull()
            ecrits = 0L; anneau = a
            if (a == null) note("mémoire du transpondeur impossible à prendre (${octets(tamponEffectif()) / 1_000_000} Mo)")
        }
    }

    // Where the stream was at given moments (one a second, the last [REPERES]): a moment's place in the ring.
    private val reperesMs = LongArray(REPERES)
    private val reperesE = LongArray(REPERES)
    private var reperes = 0
    private fun repere() = synchronized(reperesMs) {
        if (anneau == null) { reperes = 0; return@synchronized }
        val t = horloge(); val e = ecrits
        if (reperes > 0 && reperesE[(reperes - 1) % REPERES] == e) return@synchronized
        reperesMs[reperes % REPERES] = t; reperesE[reperes % REPERES] = e; reperes++
    }

    /** The stream's place (samples written) at moment [ms]: from the nearest landmark, at the stream's rate. */
    fun position(ms: Long): Long = synchronized(reperesMs) {
        if (reperes == 0) return@synchronized ecrits - ((horloge() - ms) * cadence / 1000).toLong()
        var k = 0; var mieux = Long.MAX_VALUE
        for (j in 0 until minOf(reperes, REPERES)) { val d = kotlin.math.abs(reperesMs[j] - ms); if (d < mieux) { mieux = d; k = j } }
        reperesE[k] + ((ms - reperesMs[k]) * cadence / 1000).toLong()
    }

    // Where the stream's frequencies moved (a new LNB calibration applied to it): the place, the calibration from there.
    private val calagesPos = LongArray(CALAGES)
    private val calagesHz = LongArray(CALAGES)
    @Volatile private var calages = 0

    /**
     * The calibration the stream is brought down with from now on ([c], Hz), told by the receiver's thread when it
     * changes it: a picture kept ([ombre]) follows it. No lock, nothing allocated.
     */
    fun marqueCalage(c: Long) {
        val k = calages
        if (k > 0 && calagesHz[(k - 1) % CALAGES] == c) return
        calagesPos[k % CALAGES] = ecrits; calagesHz[k % CALAGES] = c
        calages = k + 1
    }

    /** The calibration the stream had at place [pos] (0 before any). */
    private fun calageA(pos: Long): Long {
        val k = calages
        var c = 0L
        for (j in maxOf(0, k - CALAGES) until k) if (calagesPos[j % CALAGES] <= pos) c = calagesHz[j % CALAGES]
        return c
    }

    /** The ring's samples (complex), 0 without one. */
    val tailleAnneau: Int get() = anneau?.n ?: 0

    /**
     * [m] samples of the transponder's stream (as [RechercheTransponderSstv.decimateur] gives them, centred on
     * [RechercheTransponderSstv.CENTRE_HZ], the sky's sense): into the ring. The receiver's thread: a copy, no lock,
     * nothing allocated.
     */
    fun flux(i: FloatArray, q: FloatArray, m: Int) {
        val a = anneau ?: return
        val n = a.n
        if (m <= 0 || n == 0) return
        val e = ecrits
        var p = Math.floorMod(e, n.toLong()).toInt()
        val bl = a.blocs
        for (k in 0 until m) {
            val b = bl[p ushr BLOC_LOG]; val j = (p and (BLOC - 1)) shl 1
            b[j] = court(i[k]); b[j + 1] = court(q[k])
            if (++p == n) p = 0
        }
        ecrits = e + m
    }

    private fun court(x: Float): Short = (x * ECHELLE).coerceIn(-32767f, 32767f).toInt().toShort()

    /** [n] samples of [a] from stream place [de] into [lot] (pairs). */
    private fun copie(a: Anneau, de: Long, n: Int) {
        var p = Math.floorMod(de, a.n.toLong()).toInt()
        val bl = a.blocs
        for (k in 0 until n) {
            val b = bl[p ushr BLOC_LOG]; val j = (p and (BLOC - 1)) shl 1
            lot[2 * k] = b[j]; lot[2 * k + 1] = b[j + 1]
            if (++p == a.n) p = 0
        }
    }

    // ------------------------------------------------------------ the channels

    private inner class Canal(val id: Int, @Volatile var cadranHz: Long, @Volatile var modeVu: String, val ouvertMs: Long, @Volatile var lus: Long,
                              /** The search's tops when it was seen: a later estimate with as many moves it while no picture comes. */
                              @Volatile var topsVus: Int) {
        val demod = DemodCanalSstv(cadence)
        val sstv: SstvPc = SstvPc.pourCanal(stockage, dossier, contexte, id, horloge)
        var pcm = ShortArray(0)
        /** When the search last saw its cadence on its frequency (ms). */
        @Volatile var vuMs = ouvertMs
        /** The pictures it kept (file names), the most lines a picture of it reached and its mode. */
        val gardees = java.util.concurrent.CopyOnWriteArrayList<String>()
        @Volatile var lignesMax = 0
        @Volatile var modeDecode = ""
        /** Its pictures decoded again from the IQ kept ([RepriseIqPc]). */
        val reprise = RepriseIqPc(this@CanauxSstvPc, sstv, horloge)
        /** « Garder l'IQ du dernier canal »: its baseband from its start, written to a file when it closes. */
        @Volatile var diag: Ombre? = null
        /** Where its last picture kept ended in the stream: a channel moved never hears it twice. */
        @Volatile var finGardee = 0L
        /** Asked to hear the stream again from there (moved onto its station: its header back in the ring), -1 none. */
        @Volatile var rembobine = -1L
        /** Since when it catches up with the live stream (opened, or heard again from further back). */
        @Volatile var departMs = ouvertMs
        /** The demonstration's ([ModeDemo]): its sound made up ([demo]), no stream. */
        @Volatile var demo = false
        /** How far back in the ring it started (s), shown; the mark of its last picture kept (-1 none). */
        @Volatile var reprisS = 0
        @Volatile var derniereNote = -1
        /** Where the search places its station: what the rules compare. */
        val cadranRecherche: Long get() = cadranHz
        @Volatile var ferme = false
        /**
         * Its last picture kept sat this far off its dial (Hz, the decoder's tuning error at its end: its station is
         * there): its dial is moved onto it before the next block ([pompe]), 0 nothing to do.
         */
        @Volatile var recentrage = 0
        /** Its last picture kept (name, partial or not, its pixels' place): a partial one followed by its whole copy is filed inside it. */
        @Volatile var precedente: SstvMeta.SstvShot? = null
        /** CPU spent on it (ns) and the stream it took (samples): its load. */
        @Volatile var cpuNs = 0L
        @Volatile var traites = 0L
        /** Jumped to the live stream once already (behind real time after its catch-up). */
        @Volatile var saute = false
        /** When it caught up with the live stream (ms), 0 not yet; the CPU it took to. */
        @Volatile var rattrapeMs = 0L
        @Volatile var rattrapageCpuNs = 0L
        /**
         * Opened on the very picture the main decoder listens to, which missed its header (started before its sound
         * came, « prise en route » off): it takes it whole from the ring, header included, then closes.
         */
        @Volatile var souslePrincipal = false
        init {
            val c = this
            runCatching { configure(sstv) }
            sstv.frequenceCanal = { c.cadranHz }
            // Decoding behind the live stream (its catch-up): its pictures' times are the stream's, not the clock's.
            sstv.retardMs = { Math.round(c.retardS() * 1000) }
            val suite = sstv.nouvelleImage
            sstv.nouvelleImage = { n, x ->
                c.gardees += n; c.finGardee = c.lus; c.derniereNote = runCatching { c.sstv.noteImage(n) }.getOrNull() ?: noteDe(n) ?: -1
                // The station of this picture is where the channel listens from now on: its next header comes centred.
                if (abs(x.accordHz) in SUIVI_MIN_HZ..SUIVI_MAX_HZ) c.recentrage = x.accordHz
                // Whoever sends next, the search's estimate may move the channel again (no longer held by the opening's tops).
                c.topsVus = 0
                runCatching { doublon(c, x) }
                c.precedente = x
                suite(n, x)
            }
            reprise.principalHz = { c.cadranHz }
            reprise.calageHz = { calageA(ecrits) }
            runCatching { repriseExecute?.let { reprise.execute = it } }
            sstv.reprise = reprise
            // Its fine tuning moves its own dial, between two of its own blocks: never the receiver.
            val cible = object : CibleAfc {
                override fun sens() = 1
                override fun disponible() = !c.ferme
                override val couplee = true
                override fun position() = c.cadranHz
                override fun deplace(hz: Int) { c.cadranHz += hz }
            }
            sstv.cibleAfc = { cible }
            // Its dial, read with each block (the thread that moves it): a step under a picture is followed.
            sstv.accordSon = { fr.f4ioz.satcombo.sstv.SuiviVfoSstv.Accord(c.cadranHz, 1) }
        }
        fun ouvert(): CanauxSstv.Ouvert {
            val d = sstv.decodeMaintenant()
            // Its picture under way: its station is where the decoder hears it (its dial and its tuning error).
            val st = if (d) sstv.correctionHz()?.let { cadranHz + Math.round(it) } else null
            return CanauxSstv.Ouvert(id, cadranRecherche, ouvertMs, sstv.derniereActiviteMs, d, modeVu, vuMs, st)
        }
        /** Seconds of the stream not yet taken. */
        fun retardS(): Double = (ecrits - lus) / cadence
    }

    /**
     * A picture's IQ kept from its start ([ombre]): the stream brought down around [cadranHz] to a baseband of 11 025
     * complex samples a second, so that it can be heard again from its start at the dial found at its end
     * ([ombreFin]) — the receiver retuned or recentred meanwhile, the sound's jump is not in it.
     */
    private inner class Ombre(val id: Int, val cadranHz: Long, val debutMs: Long, @Volatile var lus: Long,
                              /** The ring held all that was asked for (a picture's header included). */
                              val entiere: Boolean = true) {
        val debutPos = lus
        val demod = DemodCanalSstv(cadence).also { it.decalageHz = (cadranHz - RechercheTransponderSstv.CENTRE_HZ).toDouble() }
        var bi = FloatArray(60 * demod.cadenceSon); var bq = FloatArray(60 * demod.cadenceSon)
        var n = 0
        @Volatile var ferme = false
        var oI = FloatArray(0); var oQ = FloatArray(0)
    }

    /**
     * What [ombreFin] gives: the baseband (its dial [cadranHz] at 0 Hz, [rate] S/s) from [debutMs]; the stream's
     * calibration [calage0] at its start, and where it changed in it (baseband samples [ruptures], new [calagesApres]).
     */
    class Bande(val bi: FloatArray, val bq: FloatArray, val n: Int, val rate: Int, val cadranHz: Long, val debutMs: Long,
                val calage0: Long = 0L, val ruptures: IntArray = IntArray(0), val calagesApres: LongArray = LongArray(0))

    @Volatile private var ombres: List<Ombre> = emptyList()
    private var ombreSuivante = 1

    /**
     * Keeps the IQ around [hz] (sky) from moment [depuisMs] on (as far back as the ring still holds), for a picture
     * that may have to be decoded again from its start. Its number, or null without the ring.
     */
    fun ombre(hz: Long, depuisMs: Long): Int? = synchronized(this) {
        val tl = tailleAnneau
        if (tl == 0) return@synchronized null
        val e = ecrits
        val voulu = position(depuisMs)
        val plusVieux = maxOf(0L, e - tl + cadence.toLong())
        val de = voulu.coerceIn(plusVieux, e)
        // Its start as really kept (the ring held less than asked: later), for a moment's place in it ([Bande.debutMs]).
        val o = Ombre(ombreSuivante++, hz, depuisMs + ((de - voulu) * 1000.0 / cadence).toLong(), de, voulu >= plusVieux)
        ombres = ombres + o
        if (filAuto) demarreFil()
        o.id
    }

    /** Shadow [id] holds all it was asked for, from its start (null: unknown). */
    fun ombreEntiere(id: Int): Boolean? = ombres.firstOrNull { it.id == id }?.entiere

    /** Shadow [id] dropped. */
    fun ombreAnnule(id: Int) { synchronized(this) { ombres.firstOrNull { it.id == id }?.let { it.ferme = true; ombres = ombres - it } } }

    /** Shadow [id] taken (caught up with the stream first, [attenteMs] at most) and dropped; null when unknown. */
    fun ombreFin(id: Int, attenteMs: Long = 5_000L): Bande? {
        val o = synchronized(this) { ombres.firstOrNull { it.id == id } } ?: return null
        val fin = System.nanoTime() + attenteMs * 1_000_000L
        while (ecrits - o.lus > MORCEAU && System.nanoTime() < fin) { if (!filAuto) pompe() else Thread.sleep(20L) }
        ombreAnnule(id)
        return bande(o)
    }

    private fun bande(o: Ombre): Bande {
        return synchronized(o) {
            val f = cadence / o.demod.cadenceSon
            val fin = o.debutPos + (o.n * f).toLong()
            val k = calages
            val r = ArrayList<Pair<Int, Long>>()
            for (j in maxOf(0, k - CALAGES) until k) {
                val p = calagesPos[j % CALAGES]
                if (p > o.debutPos && p < fin) r += ((p - o.debutPos) / f).toInt() to calagesHz[j % CALAGES]
            }
            Bande(o.bi, o.bq, o.n, o.demod.cadenceSon, o.cadranHz, o.debutMs, calageA(o.debutPos),
                r.map { it.first }.toIntArray(), r.map { it.second }.toLongArray())
        }
    }

    @Volatile private var canaux: List<Canal> = emptyList()
    private val notes = ArrayDeque<Pair<Long, String>>()
    @Volatile private var fil: Thread? = null

    private fun ouverts(): List<CanauxSstv.Ouvert> = canaux.map { it.ouvert() }

    /** The channels open now. */
    val nombre: Int get() = canaux.size

    /** Channels that may still open. */
    fun places(): Int = (limiteEffective() - canaux.size).coerceAtLeast(0)

    /** A channel listens within [CanauxSstv.ECART_HZ] of [hz] (sky). */
    fun tient(hz: Long): Boolean = canaux.any { kotlin.math.abs(it.cadranRecherche - hz) <= CanauxSstv.ECART_HZ }

    /** « Canal occupé sur hz »: a channel within [CanauxSstv.ECART_HZ] of [hz] (sky) has a picture under way (never taken from it). */
    fun occupe(hz: Long): Boolean = canaux.any { kotlin.math.abs(it.cadranHz - hz) <= CanauxSstv.ECART_HZ && it.ouvert().decode }

    /**
     * A picture confirmed on the transponder, its dial at [hz] (sky), its cadence [mode], [tops] sync pulses seen: a
     * channel opens on it when the rules allow ([CanauxSstv.refus]), started [recul] s back in the ring. The same
     * station as an open channel ([CanauxSstv.meme]): that channel is told it is still there (it stays open), and
     * moved onto this estimate when no picture is under way on it and the search is as sure as when it opened.
     * The refusal, or null when opened.
     */
    fun propose(hz: Long, mode: String, tops: Int = 0): CanauxSstv.Refus? = synchronized(this) {
        CanauxSstv.meme(hz, mode, ouverts())?.let { m -> canaux.firstOrNull { it.id == m.id } }?.let { c ->
            c.vuMs = horloge()
            if (kotlin.math.abs(c.cadranRecherche - hz) > RECALE_HZ && tops >= c.topsVus && !c.sstv.decodeMaintenant()) {
                val avant = c.cadranHz
                c.cadranHz = hz; c.modeVu = mode
                // Heard again from as far back as when it opened (its header in the ring), never a picture it kept twice.
                val e = ecrits
                c.rembobine = maxOf(e - tailleAnneau + cadence.toLong(), e - (recul() * cadence).toLong(), c.finGardee, 0L)
                c.departMs = horloge(); c.rattrapeMs = 0L; c.saute = false
                note("canal ${c.id} recalé de ${RechercheLargeSstvPc.mhz(avant)} sur ${RechercheLargeSstvPc.mhz(c.cadranHz)} MHz (cadence $mode, $tops tops)" +
                    (if (e - c.rembobine > cadence) ", repris ${Math.round((e - c.rembobine) / cadence)} s en arrière" else ""))
            }
            c.topsVus = maxOf(c.topsVus, tops)
            return@synchronized CanauxSstv.Refus.DEJA
        }
        val p0 = runCatching { principalHz() }.getOrNull()
        // A picture seen on the main decoder's own dial while it decodes nothing: its header went by before the decoder
        // heard it (QO-100, 27/12/2026 20:25: QO-100 switched off and on again under a Martin M1, the parallel decoder
        // listening on 10 489,615 but idle for minutes, the search seeing the picture there all along). Not left lost:
        // a channel takes it from the ring, header included.
        val sous = p0 != null && kotlin.math.abs(hz - p0) <= CanauxSstv.LOIN_PRINCIPAL_HZ && !runCatching { principalDecode() }.getOrDefault(true)
        val principal = if (sous) null else p0
        val q = horloge().let { now -> synchronized(quarantaine) { quarantaine.entries.removeIf { it.value <= now }; quarantaine.keys.toList() } }
        CanauxSstv.refus(hz, ouverts(), principal, limiteEffective(), mode, q)?.let { return@synchronized it }
        val tl = tailleAnneau
        if (tl == 0) return@synchronized CanauxSstv.Refus.COUPE
        val id = (1..CanauxSstv.MAX).first { k -> canaux.none { it.id == k } }
        val e = ecrits
        val de = maxOf(e - tl + cadence.toLong(), e - (recul() * cadence).toLong(), 0L)
        val c = Canal(id, hz, mode, horloge(), de, tops)
        c.souslePrincipal = sous
        c.reprisS = Math.round((e - de) / cadence).toInt()
        if (diagIq) synchronized(this) { val o = Ombre(ombreSuivante++, hz, horloge() - ((e - de) * 1000 / cadence).toLong(), de); c.diag = o; ombres = ombres + o }
        if (ecritsVus != e) { ecritsVus = e; fluxMs = horloge() }
        canaux = canaux + c
        note("canal $id ouvert sur ${RechercheLargeSstvPc.mhz(hz)} MHz (${RechercheTransponderSstv.zone(hz)}, cadence $mode" +
            (if (e - de > cadence) ", repris ${Math.round((e - de) / cadence)} s en arrière" else "") + ")" +
            (if (sous) " : l’image en cours sur le cadran du décodeur principal, sans son en-tête, reprise depuis le tampon" else ""))
        if (filAuto) demarreFil()
        null
    }

    /**
     * « Garder l'IQ du dernier canal » (diagnosis, off by default): each channel's baseband (11 025 complex samples a
     * second around its dial, from where it started in the ring) written when it closes, the last one only, in
     * `sstv-canal-iq/` beside the gallery: `canal-iq.cf32` (float32 I, Q little-endian) and `canal-iq.txt`.
     */
    var diagIq: Boolean
        get() = stockage.getBoolean(CLE_DIAG_IQ, false)
        set(v) { stockage.edit().putBoolean(CLE_DIAG_IQ, v).apply() }

    /** Where [diagIq] writes. */
    val dossierDiag: File get() = File(dossier.absoluteFile.parentFile ?: dossier, "sstv-canal-iq")

    /** Its pictures' work, for the tests: run where given (null: [RepriseIqPc]'s own low-priority queue). */
    internal var repriseExecute: ((Runnable) -> Unit)? = null

    /** Closes channel [id] ([raison] noted): its picture under way kept when it has enough lines. */
    fun ferme(id: Int, raison: String): Boolean {
        val c = synchronized(this) {
            val c = canaux.firstOrNull { it.id == id } ?: return false
            canaux = canaux - c
            c
        }
        synchronized(c) {
            // The picture under way ended here: kept when it has enough lines (its frequency and channel with it).
            runCatching { c.sstv.abandonne() }
            c.ferme = true
            runCatching { c.sstv.actif = false }
        }
        c.diag?.let { o -> runCatching { ecritDiag(c, o) }; ombreAnnule(o.id) }
        // Nothing decodable at all (no picture begun): a false find, its frequency left alone for a while.
        val faux = c.gardees.isEmpty() && c.lignesMax == 0 && horloge() - c.ouvertMs >= CanauxSstv.SILENCE_MS
        if (faux) synchronized(quarantaine) { quarantaine[c.cadranRecherche] = horloge() + CanauxSstv.QUARANTAINE_MS }
        note("canal $id (${RechercheLargeSstvPc.mhz(c.cadranHz)} MHz) fermé : $raison — ${bilan(c)}" +
            (if (faux) " ; ${RechercheLargeSstvPc.mhz(c.cadranRecherche)} MHz en quarantaine ${CanauxSstv.QUARANTAINE_MS / 60_000} min" else ""))
        return true
    }

    /** Frequencies (sky Hz) a channel found nothing decodable on, and until when no channel opens there again. */
    private val quarantaine = HashMap<Long, Long>()

    /** The frequencies in quarantine now (sky Hz). */
    fun quarantaines(): List<Long> = horloge().let { now -> synchronized(quarantaine) { quarantaine.filterValues { it > now }.keys.sorted() } }

    /** What a channel closing got: its pictures kept and their marks, or why nothing was. */
    private fun bilan(c: Canal): String {
        val g = c.gardees.toList()
        if (g.isNotEmpty()) return g.joinToString(", ") { n -> "image gardée" + (noteDe(n)?.let { " (note $it)" } ?: "") }
        val vu = if (c.vuMs > c.ouvertMs) ", la recherche y voyait pourtant une cadence ${c.modeVu}" else ""
        if (c.lignesMax > 0) return "rien de gardé : image commencée (${c.modeDecode}, ${c.lignesMax} lignes) trop courte pour être gardée$vu"
        return "fausse alerte : aucun top exploitable, rien de décodable sur ${RechercheLargeSstvPc.mhz(c.cadranHz)} MHz (ni en-tête ni tops de synchro assez nets)$vu"
    }

    /** Picture [n]'s mark in the gallery's ranking ([ClassementSstv], its lost rows counted: [SstvPc.noteImage]'s), null when it cannot be read. */
    private fun noteDe(n: String): Int? = runCatching {
        val x = fr.f4ioz.satcombo.sstv.SstvMeta.decode(n, File(dossier, fr.f4ioz.satcombo.sstv.SstvMeta.sidecarName(n)).readText())
        val img = javax.imageio.ImageIO.read(File(dossier, n))
        val px = IntArray(img.width * img.height); img.getRGB(0, 0, img.width, img.height, px, 0, img.width)
        ClassementSstv.analyse(px, img.width, img.height, SstvMode.byName(x.mode)?.height ?: img.height, x.complete, x.trous).note
    }.getOrNull()

    /** [diagIq]: channel [c]'s baseband [o] written (the last channel's only). */
    private fun ecritDiag(c: Canal, o: Ombre) {
        val b = bande(o)
        val d = dossierDiag.apply { mkdirs() }
        val bb = java.nio.ByteBuffer.allocate(8 * b.n).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (k in 0 until b.n) { bb.putFloat(b.bi[k]); bb.putFloat(b.bq[k]) }
        File(d, "canal-iq.cf32").writeBytes(bb.array())
        File(d, "canal-iq.txt").writeText("canal=${c.id}\ncadranHz=${b.cadranHz}\ndebutMs=${b.debutMs}\ncadence=${b.rate}\nformat=cf32_le (I, Q float32, bande de base, le cadran à 0 Hz, BLU haute 200–3000 Hz)\n" +
            "modeVu=${c.modeVu}\nimages=${c.gardees.joinToString(" ")}\n", Charsets.UTF_8)
    }

    /**
     * Picture [x] just kept by channel [c] whole: the partial one it kept just before, when it is this picture's start
     * (heard twice: the channel moved and heard the ring again from further back, or the station began again), filed
     * inside it ([SstvPc.rangeDoublon]) — one picture in the gallery, not two.
     */
    private fun doublon(c: Canal, x: SstvMeta.SstvShot) {
        val p = c.precedente ?: return
        if (!x.complete || p.complete || p.mode != x.mode) return
        val m = SstvMode.byName(x.mode) ?: return
        // Kept just before it: at most a picture and a minute before its end.
        if (x.timeMs - p.timeMs > Math.round(m.frameSeconds * 1000) + 60_000L || x.timeMs <= p.timeMs) return
        fun px(n: String): Pair<IntArray, Int>? = runCatching {
            val img = javax.imageio.ImageIO.read(File(dossier, n))
            IntArray(img.width * img.height).also { img.getRGB(0, 0, img.width, img.height, it, 0, img.width) } to img.width
        }.getOrNull()
        val (a, w) = px(p.fileName) ?: return
        val (b, wb) = px(x.fileName) ?: return
        if (w != wb) return
        if (!ClassementSstv.memeDebut(a, b, w, a.size / w)) return
        if (c.sstv.rangeDoublon(p.fileName, x.fileName))
            note("canal ${c.id} : image partielle ${p.fileName} rangée dans ${x.fileName} (la même image, reçue entière juste après)")
    }

    /** Where channel [id] listens (sky Hz) and the mode it was opened on; null when it is not open. */
    fun canal(id: Int): Pair<Long, String>? = canaux.firstOrNull { it.id == id }?.let { it.cadranHz to it.modeVu }

    /** The picture arriving on channel [id], as PNG; null when none. */
    fun imageEnCours(id: Int): ByteArray? = canaux.firstOrNull { it.id == id }?.sstv?.imageEnCours()

    /** Each open channel's dial (sky Hz) and decoder. */
    fun ecoutes(): List<Pair<Long, SstvPc>> = canaux.map { it.cadranHz to it.sstv }

    /** Channel [id]'s decoder (the tests). */
    internal fun decodeur(id: Int): SstvPc? = canaux.firstOrNull { it.id == id }?.sstv

    /** Each open channel's number and decoder (its SSTV waterfall, [ChutesSstvPc]). */
    fun decodeurs(): List<Pair<Int, SstvPc>> = canaux.map { it.id to it.sstv }

    /** Channel [id]'s load (share of one core, null before a second) and the CPU its catch-up took (ns, 0 not caught up). */
    internal fun mesure(id: Int): Pair<Double?, Long>? = canaux.firstOrNull { it.id == id }?.let { charge(it) to it.rattrapageCpuNs }

    /** The last notes, newest last. */
    fun notes(): List<String> = synchronized(notes) { notes.map { it.second } }

    private fun note(t: String) {
        synchronized(notes) { notes.addLast(horloge() to t); while (notes.size > 6) notes.removeFirst() }
        runCatching { journal("SSTV QO-100 : $t") }
    }

    // ------------------------------------------------------------ the channels' thread

    private val mx = runCatching { ManagementFactory.getThreadMXBean().takeIf { it.isCurrentThreadCpuTimeSupported } }.getOrNull()
    private fun cpu(): Long = mx?.currentThreadCpuTime ?: System.nanoTime()
    private val bi = FloatArray(MORCEAU)
    private val bq = FloatArray(MORCEAU)
    private val lot = ShortArray(2 * MORCEAU)
    private var dernierTic = 0L

    /**
     * The channels' work: each one's share of the stream still to take, a piece at a time, demodulated and decoded.
     * True when something was done (called again at once), false when all are up to date.
     */
    fun pompe(): Boolean {
        var fait = false
        for (c in canaux) {
            synchronized(c) {
                if (c.ferme) return@synchronized
                val a = anneau ?: return@synchronized
                val tl = a.n
                c.rembobine.takeIf { it >= 0L }?.let { r -> c.rembobine = -1L; if (!c.sstv.decodeMaintenant()) c.lus = minOf(r, ecrits) }
                // Onto the station of its last picture, between two pictures: its tones arrive that much higher, the
                // decoder's correction goes with them (QO-100, 27/12/2026 16:28–16:35: left on PA5DJ's dial, OM4ATC's
                // headers 100 to 170 Hz low were missed and its pictures joined late, their tops grey).
                c.recentrage.takeIf { it != 0 }?.let { r ->
                    c.recentrage = 0
                    if (c.sstv.sonDecale(r.toDouble())) {
                        val avant = c.cadranHz
                        c.cadranHz = avant + r
                        note("canal ${c.id} recentré de ${if (r > 0) "+" else ""}$r Hz sur la station de sa dernière image (${RechercheLargeSstvPc.mhz(avant)} → ${RechercheLargeSstvPc.mhz(c.cadranHz)} MHz)")
                    }
                }
                val marge = cadence.toLong()
                var e = ecrits
                // Overtaken (held up longer than the ring): what was lost is lost.
                if (e - c.lus > tl - marge) c.lus = maxOf(0L, e - tl + marge)
                val n = minOf(e - c.lus, MORCEAU.toLong()).toInt()
                if (n <= 0) return@synchronized
                copie(a, c.lus, n)
                // The writer went past what was copied meanwhile: dropped, taken again from where it now is.
                e = ecrits
                if (e - c.lus > tl) { c.lus = e - tl + marge; return@synchronized }
                c.lus += n
                fait = true
                val t0 = cpu()
                for (j in 0 until n) { bi[j] = lot[2 * j] / ECHELLE; bq[j] = lot[2 * j + 1] / ECHELLE }
                c.demod.decalageHz = (c.cadranHz - RechercheTransponderSstv.CENTRE_HZ).toDouble()
                val m = c.demod.maxSortie(n)
                if (c.pcm.size < m) c.pcm = ShortArray(m)
                val s = c.demod.traite(bi, bq, n, c.pcm)
                if (s > 0) runCatching { c.sstv.ecouteCanal(c.pcm, s, c.demod.cadenceSon) }
                val et = c.sstv.etat.value
                if (et.lignes > c.lignesMax || (et.mode.isNotEmpty() && c.modeDecode.isEmpty())) { c.lignesMax = maxOf(c.lignesMax, et.lignes); if (et.mode.isNotEmpty()) c.modeDecode = et.mode }
                c.cpuNs += cpu() - t0
                c.traites += n
                if (c.rattrapeMs == 0L && ecrits - c.lus <= MORCEAU) { c.rattrapeMs = horloge(); c.rattrapageCpuNs = c.cpuNs }
            }
        }
        for (o in ombres) {
            synchronized(o) {
                if (o.ferme) return@synchronized
                val a = anneau ?: return@synchronized
                val tl = a.n
                var e = ecrits
                if (e - o.lus > tl - cadence.toLong()) o.lus = maxOf(0L, e - tl + cadence.toLong())
                val n = minOf(e - o.lus, MORCEAU.toLong()).toInt()
                if (n <= 0) return@synchronized
                copie(a, o.lus, n)
                e = ecrits
                if (e - o.lus > tl) { o.lus = e - tl + cadence.toLong(); return@synchronized }
                o.lus += n
                fait = true
                for (j in 0 until n) { bi[j] = lot[2 * j] / ECHELLE; bq[j] = lot[2 * j + 1] / ECHELLE }
                val m = o.demod.maxSortie(n)
                if (o.oI.size < m) { o.oI = FloatArray(m); o.oQ = FloatArray(m) }
                val k = o.demod.traiteBase(bi, bq, n, o.oI, o.oQ)
                if (o.n + k > o.bi.size) {
                    // Longer than kept so far: twice the room (at most [OMBRE_MAX_S]; beyond, nothing more is kept).
                    val t = minOf(o.bi.size * 2, (OMBRE_MAX_S * o.demod.cadenceSon).toInt())
                    if (t > o.bi.size) { o.bi = o.bi.copyOf(t); o.bq = o.bq.copyOf(t) }
                }
                val r = minOf(k, o.bi.size - o.n)
                System.arraycopy(o.oI, 0, o.bi, o.n, r); System.arraycopy(o.oQ, 0, o.bq, o.n, r)
                o.n += r
            }
        }
        return fait
    }

    /**
     * Once a second: the channels whose picture is over and nothing followed for a minute closed, those the main
     * decoder now listens to, those beyond the setting; one behind real time after its catch-up jumps to the live
     * stream, behind again the most recent one goes.
     */
    fun tic() {
        repere()
        val t = horloge()
        val e0 = ecrits
        if (e0 != ecritsVus) { ecritsVus = e0; fluxMs = t }
        val p = runCatching { principalHz() }.getOrNull()
        // One opened under the main decoder for its missed picture stays while it catches up and decodes it, no longer.
        val gardes = canaux.filter { it.souslePrincipal && (it.rattrapeMs == 0L || it.sstv.decodeMaintenant()) }.map { it.id }.toSet()
        for (id in CanauxSstv.sousPrincipal(ouverts().filter { it.id !in gardes }, p)) ferme(id,
            if (canaux.firstOrNull { it.id == id }?.souslePrincipal == true) "image reprise, le décodeur principal garde la suite" else "le décodeur principal l’écoute")
        // Never before it has heard what the ring held for it (its catch-up done).
        val rattrapes = canaux.filter { it.rattrapeMs > 0L }.map { it.id }.toSet()
        for (id in CanauxSstv.aFermer(ouverts().filter { it.id in rattrapes }, t)) ferme(id,
            (if (canaux.firstOrNull { it.id == id }?.gardees?.isNotEmpty() == true) "image finie, " else "") +
                "plus rien depuis ${CanauxSstv.SILENCE_MS / 1000} s (ni image ni signal vu par la recherche)")
        for (id in CanauxSstv.enTrop(ouverts(), limite)) ferme(id, "réglage abaissé")
        // The parallel decoder took a place (a pass): one channel too many closes, never during its picture.
        val eff = limiteEffective()
        if (eff < limite) for (id in CanauxSstv.enTrop(ouverts().filter { !it.decode }, eff - ouverts().count { it.decode }))
            ferme(id, "le décodeur « QO-100 en parallèle » prend sa place")
        // Seen again and again but nothing at all decoded for that long (a narrow mode's regular bursts, noise): a false find.
        for (c in canaux.filter { it.rattrapeMs > 0L && it.lignesMax == 0 && it.gardees.isEmpty() && !it.sstv.decodeMaintenant() && t - it.departMs >= CanauxSstv.FAUSSE_ALERTE_MS })
            ferme(c.id, "rien décodé en ${CanauxSstv.FAUSSE_ALERTE_MS / 1000} s malgré la cadence ${c.modeVu} vue par la recherche")
        for (c in canaux.filter { t - it.departMs > rattrapageMs() && it.retardS() > RETARD_MAX_S }) {
            if (!c.saute) {
                c.saute = true
                val r = c.retardS()
                synchronized(c) { c.lus = ecrits }
                note("canal ${c.id} : rattrapage trop lent (${"%.1f".format(r)} s de retard), saut au direct")
            } else CanauxSstv.plusRecent(ouverts())?.let { ferme(it, "ce PC ne suit pas (${"%.1f".format(c.retardS())} s de retard)") }
        }
        // The receiver's stream gone (stopped, left QO-100): no picture can come.
        if (canaux.any { !it.demo } && t - fluxMs > SANS_FLUX_MS) for (c in canaux.filter { !it.demo }) ferme(c.id, "plus de signal du récepteur")
    }

    private fun demarreFil() = synchronized(this) {
        if (fil?.isAlive == true) return@synchronized
        fil = Thread({
            runCatching {
                while (true) {
                    // The last channel closed: the thread ends (a channel opening meanwhile finds it gone and starts another).
                    if (canaux.isEmpty() && ombres.isEmpty()) synchronized(this) { if (canaux.isEmpty() && ombres.isEmpty()) { fil = null; return@runCatching } }
                    if (!pompe()) Thread.sleep(40L)
                    val t = horloge()
                    if (t - dernierTic >= 1_000L) { dernierTic = t; tic() }
                }
            }
        }, "satme-sstv-canaux").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    /** How long a channel may take to catch up with the live stream: [RATTRAPAGE_MS], more for a longer way back. */
    fun rattrapageMs(): Long = RATTRAPAGE_MS + Math.round(recul() * 100)

    /** One channel's load: share of one core over the stream it took (null before a second). */
    private fun charge(c: Canal): Double? = if (c.traites < cadence) null else c.cpuNs / 1e9 / (c.traites / cadence)

    // ------------------------------------------------------------ the demonstration

    @Volatile private var demoFil: Thread? = null

    /**
     * The demonstration ([ModeDemo], no receiver): two made-up channels at a time, each one's decoder given the test
     * card in another mode at real time, as a channel's sound — the cards, notes and gallery as on the air. Started
     * when the page first asks. Nothing else: no stream, no search.
     */
    private fun demo() {
        if (!ModeDemo.actif || demoFil != null) return
        synchronized(this) {
            if (demoFil != null) return
            demoFil = Thread({ runCatching { boucleDemo() } }, "satme-sstv-canaux-demo").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
        }
    }

    private fun boucleDemo() {
        val paires = listOf("Martin M1" to "Scottie S1", "Robot 36" to "PD 90")
        var tour = 0
        while (ModeDemo.actif) {
            val (a, b) = paires[tour++ % paires.size]
            val ctx = runCatching { contexte() }.getOrDefault(SstvPc.Contexte())
            val l = listOf(10_489_596_000L to a, 10_489_663_000L to b).take(limiteEffective().coerceAtMost(2)).mapIndexedNotNull { k, (hz, m) ->
                val mode = SstvMode.byName(m) ?: return@mapIndexedNotNull null
                val px = MirePc.carte(mode.width, mode.height, ctx.indicatif.ifBlank { "F0DEM" }, ctx.locator, mode.name)
                    .let { it.getRGB(0, 0, it.width, it.height, null, 0, it.width) }
                // The second one starts a little later: never two cards in step.
                Triple(ouvreDemo(hz, mode.name) ?: return@mapIndexedNotNull null, fr.f4ioz.satcombo.sstv.SstvEncoder.Source(mode, px, 11_025), k * 8_000L)
            }
            if (l.isEmpty()) { Thread.sleep(5_000L); continue }
            val t0 = System.currentTimeMillis()
            val buf = ShortArray(1_103)
            var reste = l.size
            while (reste > 0 && ModeDemo.actif) {
                reste = 0
                for ((c, src, decale) in l) {
                    if (c.ferme || System.currentTimeMillis() - t0 < decale) { if (!c.ferme) reste++; continue }
                    val n = src.read(buf)
                    val m = if (n > 0) n else buf.size.also { buf.fill(0) }
                    synchronized(c) {
                        if (c.ferme) return@synchronized
                        runCatching { c.sstv.ecouteCanal(buf, m, 11_025) }
                        val et = c.sstv.etat.value
                        if (et.lignes > c.lignesMax) { c.lignesMax = et.lignes; if (et.mode.isNotEmpty()) c.modeDecode = et.mode }
                    }
                    if (!c.ferme) reste++
                }
                Thread.sleep(100L)
            }
            Thread.sleep(20_000L)
        }
    }

    /** A made-up channel opened ([demo]); null when the setting leaves no room. */
    private fun ouvreDemo(hz: Long, mode: String): Canal? = synchronized(this) {
        if (canaux.size >= limiteEffective()) return@synchronized null
        val id = (1..CanauxSstv.MAX).first { k -> canaux.none { it.id == k } }
        val c = Canal(id, hz, mode, horloge(), 0L, 19)
        c.demo = true; c.reprisS = 12; c.rattrapeMs = horloge()
        canaux = canaux + c
        note("canal $id ouvert sur ${RechercheLargeSstvPc.mhz(hz)} MHz (${RechercheTransponderSstv.zone(hz)}, cadence $mode, repris 12 s en arrière — démonstration)")
        if (filAuto) demarreFil()
        c
    }

    /** For the page: the settings, each channel (where, mode, progress, live mark, load), the last notes. */
    fun json(): JSONObject {
        if (ModeDemo.actif && limite > 0) demo()
        val t = horloge()
        val a = JSONArray()
        for (c in canaux) {
            val s = c.sstv
            val e = s.etat.value
            val q = s.qualite()
            a.put(JSONObject().put("id", c.id).put("hz", c.cadranHz).put("mhz", RechercheLargeSstvPc.mhz(c.cadranHz))
                .put("zone", RechercheTransponderSstv.zone(c.cadranHz)).put("modeVu", c.modeVu)
                .put("mode", e.mode).put("lignes", e.lignes).put("hauteur", e.hauteur).put("version", e.version)
                .put("note", q?.noteEstimee ?: JSONObject.NULL).put("noteFinale", q?.noteFinale ?: JSONObject.NULL)
                .put("noteDecodeur", q?.noteDecodeur ?: JSONObject.NULL).put("reprise", s.repriseJson() ?: JSONObject.NULL)
                .put("derniere", e.derniere).put("gardees", e.gardees).put("depuisS", (t - c.ouvertMs) / 1000)
                .put("retardS", Math.round(c.retardS() * 10) / 10.0).put("reprisS", c.reprisS)
                .put("derniereNote", if (c.derniereNote >= 0) c.derniereNote else JSONObject.NULL)
                .put("resteS", SstvMode.byName(e.mode)?.let { m -> if (e.hauteur > 0) Math.round(m.frameSeconds * (e.hauteur - e.lignes).coerceAtLeast(0) / e.hauteur) else null } ?: JSONObject.NULL)
                .put("cpu", charge(c)?.let { Math.round(it * 1000) / 10.0 } ?: JSONObject.NULL))
        }
        val n = synchronized(notes) { notes.toList() }
        val ts = tamponS
        return JSONObject().put("limite", limite).put("max", CanauxSstv.MAX).put("limiteEffective", limiteEffective()).put("canaux", a)
            .put("tamponS", ts).put("tampons", JSONArray(TAMPONS_S)).put("tamponMo", Math.round(octets(ts) / 1e6))
            .put("quarantaine", JSONArray(quarantaines().map { RechercheLargeSstvPc.mhz(it) }))
            .put("tamponEffectifS", tamponEffectif()).put("memoireMaxMo", memoireMax() / (1L shl 20)).put("diagIq", diagIq)
            .put("moParS", Math.round(4 * cadence / 1e5) / 10.0).put("conseilTampon", conseilTampon()).put("reculS", recul())
            .put("notes", JSONArray(n.reversed().map { (ms, x) -> JSONObject().put("t", ms).put("texte", x) }))
    }

    companion object {
        const val CLE = "pc_sstv_canaux"
        const val CLE_TAMPON = "pc_sstv_tampon_s"
        const val CLE_DIAG_IQ = "pc_sstv_canal_iq"
        /** « Garder les dernières secondes du transpondeur »: non, 10 s … 4 min (a whole PD 180 is 187 s). */
        val TAMPONS_S = listOf(0, 10, 30, 60, 120, 180, 240)
        /** The setting when never chosen, when the memory allows it: a whole picture of the long modes. */
        const val DEFAUT_S = 180
        /** The ring's pieces: [BLOC] complex samples (1 MB) each. */
        private const val BLOC_LOG = 18
        const val BLOC = 1 shl BLOC_LOG
        /**
         * A channel is moved onto a new estimate of its station only farther than this from its dial: closer, its decoder
         * reads the header itself (±250 Hz) and the channel follows its pictures' station ([SUIVI_MIN_HZ]).
         */
        const val RECALE_HZ = 250L
        /** A picture kept this far off its channel's dial (its decoder's tuning error, Hz) moves the channel onto its station. */
        const val SUIVI_MIN_HZ = 40
        /** Beyond this, a tuning error is not believed (Hz). */
        const val SUIVI_MAX_HZ = 600
        /** The ring without that setting: the channels start live. */
        const val MIN_S = 4.0
        /** A channel opening goes back this far at most: a whole picture of the long modes, header included. */
        const val RECUL_MAX_S = 200.0
        /** What must stay free in the JVM beside the ring (SatMe-PC holds ~180 MB at rest, a journal video more). */
        const val MARGE_OCTETS = 800L shl 20
        /** Read from the ring that much at a time. */
        const val MORCEAU = 8_192
        /** Floats to 16 bits: the stream stays well within ±1. */
        private const val ECHELLE = 16_384f
        /** Behind real time by more than this, after [RATTRAPAGE_MS]: to the live stream, then the most recent channel goes. */
        const val RETARD_MAX_S = 3.0
        const val RATTRAPAGE_MS = 20_000L
        const val SANS_FLUX_MS = 10_000L
        /** Calibration changes remembered. */
        private const val CALAGES = 64
        /** Landmarks kept (one a second). */
        private const val REPERES = 128
        /** A picture's IQ kept that long at most (PD 290 lasts 289 s). */
        const val OMBRE_MAX_S = 300.0
    }
}
