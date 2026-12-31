/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.DecodeursMultiples
import fr.f4ioz.satcombo.domain.Qo100
import fr.f4ioz.satcombo.plateforme.Stockage
import fr.f4ioz.satcombo.sdr.Dsp
import fr.f4ioz.satcombo.sstv.CibleAfc
import fr.f4ioz.satcombo.sstv.DecimateurIq
import fr.f4ioz.satcombo.sstv.RechercheLargeSstv
import fr.f4ioz.satcombo.sstv.RechercheTransponderSstv
import fr.f4ioz.satcombo.sstv.SstvMode
import fr.f4ioz.satcombo.sstv.TenueAllerSstv
import org.json.JSONObject
import kotlin.math.abs

/**
 * « Chercher le signal sur ±10 kHz » (SSTV QO-100): when the SSTV decoder
 * hears the receiver on QO-100 and nothing has been decoded for a while, the
 * receiver's raw IQ around where it listens is searched for SSTV's signature
 * ([RechercheLargeSstv]); a signal found twice in a row, several kHz off, is
 * recentred by the same way the fine tuning moves the receiver
 * ([SstvPc.cibleAfc]), then the fine tuning goes on from there.
 *
 * « Tout le transpondeur »: the whole narrow transponder searched at once
 * ([RechercheTransponderSstv]: the receiver's full IQ holds it), beacons and
 * the CW segment left out. A picture seen twice is proposed (« Aller
 * écouter »), or gone to when « y aller tout seul » is ticked: the QO-100
 * dial (or the SSTV channel's) put on it, as a proposed frequency — heard,
 * no uplink written; never on its own while QO-100 is on the rig.
 *
 * Never while a picture is being decoded; never onto the beacons; one
 * search a second at most, on a thread of low priority, and only while it
 * may act. Receive only: nothing here transmits.
 *
 * A picture gone to (or seen where the decoder listens already) is decoded:
 * joined after its header, a weak one's pulses never make a train the decoder
 * trusts alone, so it is started on it in the mode the search read
 * (« prise en route », [TenueAllerSstv]); and the receiver stays there — no
 * other move, nor the way back — while that picture comes, and at least one
 * picture's length of its mode.
 *
 * « Canaux SSTV simultanés » ([CanauxSstvPc], whole transponder only): the
 * transponder's stream also goes to the SSTV channels, and the search goes on
 * while the main decoder is busy, as long as a channel may open: every
 * picture confirmed away from the main decoder's tuning gets a channel of its
 * own (the receiver untouched); the main decoder is then never proposed a
 * picture a channel holds.
 */
class RechercheLargeSstvPc(
    private val sdr: SdrPc,
    private val sstv: SstvPc,
    private val stockage: Stockage,
    /** The SSTV sound comes from the receiver (directly, or through the Sound tab). */
    private val parLaCle: () -> Boolean,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    var actif: Boolean
        get() = stockage.getBoolean(CLE, true)
        set(v) { stockage.edit().putBoolean(CLE, v).apply(); if (!v) armee = false }
    /** Hz either side of where the receiver listens, or [RechercheLargeSstv.TRANSPONDEUR_HZ]. */
    var largeurHz: Int
        get() = stockage.getInt(CLE_HZ, RechercheLargeSstv.LARGEUR_DEFAUT_HZ).takeIf { it in RechercheLargeSstv.LARGEURS_HZ } ?: RechercheLargeSstv.LARGEUR_DEFAUT_HZ
        set(v) { if (v in RechercheLargeSstv.LARGEURS_HZ) stockage.edit().putInt(CLE_HZ, v).apply() }
    /** « Tout le transpondeur »: a picture seen is gone to without asking (else proposed). */
    var auto: Boolean
        get() = stockage.getBoolean(CLE_AUTO, false)
        set(v) { stockage.edit().putBoolean(CLE_AUTO, v).apply() }
    private val transpondeur: Boolean get() = largeurHz == RechercheLargeSstv.TRANSPONDEUR_HZ
    /**
     * « Prise en route »: the decoder started on the picture gone to (or seen where it listens) without its header, in
     * the mode the search read. Off by default (QO-100, 27/12/2026: pictures shifted, a held one cut): the receiver is
     * still held there, the decoder left to find the picture itself.
     */
    var priseEnRoute: Boolean
        get() = stockage.getBoolean(CLE_PRISE, false)
        set(v) { stockage.edit().putBoolean(CLE_PRISE, v).apply() }

    /** QO-100's dial now (sky Hz), how it is set as a proposed frequency, whether QO-100 is on the rig: set at start-up. */
    @Volatile var cadranQo100: () -> Long = { 0L }
    @Volatile var accordeQo100: ((Long) -> Unit)? = null
    @Volatile var qo100AuPoste: () -> Boolean = { true }

    /**
     * Where the SSTV is heard in the raw IQ: the dial (Hz from the PLL), how sound follows it, how a move is asked of
     * [cible]. For the whole transponder ([entier]): [dialIq] is the stream's centre ([RechercheTransponderSstv.CENTRE_HZ]),
     * [ecouteCiel] where the decoder listens (sky Hz), [canal] whether an SSTV channel does.
     */
    private class Voie(val dialIq: Double, val sensIq: Int, val axe: Int, val cible: CibleAfc?, val entier: Boolean = false,
                       val ecouteCiel: Double = 0.0, val canal: Boolean = false,
                       /** The LNB calibration [dialIq] was worked out with. */
                       val calage: Long = 0L)

    /** A picture seen on the transponder: its dial (sky Hz), its cadence, its tops, when last confirmed. */
    private class Vue(val hz: Long, val mode: String, val tops: Int, val ms: Long)

    /** Where the receiver was before « Aller écouter »: QO-100's dial and the fine offset, or the SSTV channel's dial. */
    private class Origine(val cadran: Long, val decalage: Int, val canal: Boolean)

    // The receiver's thread writes the decimated stream here; the search's reads it.
    private val verrou = Any()
    private var anneauI = FloatArray(ANNEAU)
    private var anneauQ = FloatArray(ANNEAU)
    private var ecrits = 0L
    private var generation = 0
    private var decimateur: DecimateurIq? = null
    private var oi = FloatArray(0)
    private var oq = FloatArray(0)
    private var dialVu = Double.NaN
    private var sensVu = 0
    @Volatile private var entierVu = false

    @Volatile private var armee = false
    @Volatile private var voie: Voie? = null
    @Volatile private var vuMs = 0L
    @Volatile private var pll = 0L
    @Volatile private var fil: Thread? = null

    // What the page shows.
    @Volatile private var cherche = false
    @Volatile private var derniere: RechercheLargeSstv.Trouvaille? = null
    @Volatile private var retrouve: RechercheLargeSstv.Trouvaille? = null
    @Volatile private var retrouveMs = 0L
    /** The receiver moved by the search so far (in what [CibleAfc.deplace] takes), undone by [retour]. */
    @Volatile private var cumul = 0
    @Volatile private var suspenduJusqua = 0L
    private var dernierRecentrageMs = 0L
    @Volatile private var chargeMs = 0.0
    @Volatile private var vue: Vue? = null
    @Volatile private var allee: Vue? = null
    @Volatile private var origine: Origine? = null
    @Volatile private var oublier = false
    /** After a move onto a picture: the decoder started on it, the receiver held there until it is over. */
    private val tenue = TenueAllerSstv(horloge)
    /** « Écouter ce canal » while the channel decodes a picture: gone to once that picture is over (never two halves). */
    @Volatile private var differe: Vue? = null

    /**
     * The decoder hearing the receiver's QO-100 sound now: the main one, or the second kept on QO-100 while it has
     * the sound (set by whoever makes both). Its silence arms the search; its picture under way holds it.
     */
    @Volatile var ecoutant: () -> SstvPc = { sstv }

    /** Where a note is written (the PC's log). */
    @Volatile var journal: (String) -> Unit = { System.err.println(it) }

    /**
     * The receiver recentred on an SSTV found ([aller], [allerSur], the automatic recentring): where to (sky Hz; null:
     * where it listens now). The picture there is decoded again from the IQ kept ([RepriseIqPc]).
     */
    @Volatile var surRecentrage: (Long?) -> Unit = {}

    /** The LNB calibration now (Hz), the one the receiver's axis takes off ([SdrPc.axeQo100]). */
    @Volatile var calageHz: () -> Long = { 0L }

    /** « Canaux SSTV simultanés »: the SSTV channels fed by the transponder's stream (null: none). */
    @Volatile var canauxSstv: CanauxSstvPc? = null
    /** The stream goes to the channels now (the whole transponder, channels wanted). */
    @Volatile private var fluxCanaux = false

    /** The receiver's raw IQ on QO-100 (8-bit bytes or 16-bit shorts, the count of values, the PLL): copied down only while armed. */
    fun recoit(b8: ByteArray?, b16: ShortArray?, n: Int, pll: Long) {
        if (n <= 0 || !actif) return
        vuMs = horloge(); this.pll = pll
        if (fil?.isAlive != true) demarreFil()
        val v = voie
        if ((!armee && !fluxCanaux) || v == null) return
        if (v.entier != entierVu || decimateur == null) {
            // The whole transponder's stream (529 200 S/s) or the narrow one (33 075): its own decimator and ring.
            decimateur = if (v.entier) RechercheTransponderSstv.decimateur(Dsp.RTL_RATE.toDouble()) else DecimateurIq(Dsp.RTL_RATE.toDouble())
            val taille = if (v.entier) ANNEAU_ENTIER else ANNEAU
            synchronized(verrou) {
                if (anneauI.size != taille) { anneauI = FloatArray(taille); anneauQ = FloatArray(taille) }
                ecrits = 0L; generation++
            }
            entierVu = v.entier
        }
        val d = decimateur ?: return
        val paires = n / 2
        if (oi.size < paires / d.facteur + 1) { oi = FloatArray(paires / d.facteur + 1); oq = FloatArray(paires / d.facteur + 1) }
        if (abs(v.dialIq - dialVu) > 50.0 || v.sensIq != sensVu) {
            dialVu = v.dialIq; sensVu = v.sensIq
            // The transponder's stream moved by a new calibration: the pictures' IQ kept follows it.
            if (v.entier) canauxSstv?.marqueCalage(v.calage)
            synchronized(verrou) { generation++ }
        }
        val m = d.pousse(null, null, b16, b8, paires, dialVu, sensVu, oi, oq)
        if (v.entier && fluxCanaux) canauxSstv?.let { runCatching { it.flux(oi, oq, m) } }
        if (!armee) return
        synchronized(verrou) {
            val taille = anneauI.size
            var p = Math.floorMod(ecrits, taille.toLong()).toInt()
            for (k in 0 until m) { anneauI[p] = oi[k]; anneauQ[p] = oq[k]; if (++p == taille) p = 0 }
            ecrits += m
        }
    }

    private fun demarreFil() = synchronized(this) {
        if (fil?.isAlive == true) return@synchronized
        fil = Thread({ runCatching { boucle() }; armee = false; cherche = false }, "satme-sstv-recherche-large").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    /** The SSTV's way through the receiver now, or null when the search may not act (not the receiver, FM, a rig, unavailable). */
    private fun voieMaintenant(): Voie? {
        if (!parLaCle()) return null
        val c = runCatching { sstv.cibleAfc(SstvPc.SDR) }.getOrNull() ?: return null
        val s = runCatching { c.sens() }.getOrDefault(0)
        // Coupled: the receiver itself, the very IQ searched (a rig's dial is not in it).
        if (s == 0 || !c.couplee || !runCatching { c.disponible() }.getOrDefault(false)) return null
        val canal = sdr.canaux?.takeIf { it.tientSstv() }
        if (transpondeur) {
            val (centre, etendue) = runCatching { sdr.axeQo100(pll) }.getOrNull() ?: return null
            val sensAxe = if (etendue < 0) -1 else 1
            // The stream centred on the transponder, turned over behind an inverting converter: the sky's own sense.
            val ecoute = if (canal != null) (canal.cadranSstv() ?: return null).toDouble() else centre + sensAxe * sdr.ecouteIqHz
            return Voie(DecodeursMultiples.decalage(RechercheTransponderSstv.CENTRE_HZ, centre, sensAxe), sensAxe, sensAxe, c, true, ecoute, canal != null,
                runCatching { calageHz() }.getOrDefault(0L))
        }
        if (canal != null) {
            val cadran = canal.cadranSstv() ?: return null
            val (centre, etendue) = runCatching { sdr.axeQo100(pll) }.getOrNull() ?: return null
            val sensAxe = if (etendue < 0) -1 else 1
            // A channel demodulates the upper side of its IQ; its dial moves in the sky's sense.
            return Voie(DecodeursMultiples.decalage(cadran, centre, sensAxe), 1, sensAxe, c)
        }
        return Voie(sdr.ecouteIqHz, s, 1, c)
    }

    /** The whole transponder's stream for the SSTV channels alone (the main decoder elsewhere, or not on the receiver). */
    private fun voieTranspondeur(): Voie? {
        val (centre, etendue) = runCatching { sdr.axeQo100(pll) }.getOrNull() ?: return null
        val sensAxe = if (etendue < 0) -1 else 1
        return Voie(DecodeursMultiples.decalage(RechercheTransponderSstv.CENTRE_HZ, centre, sensAxe), sensAxe, sensAxe, null, true, Double.NaN,
            calage = runCatching { calageHz() }.getOrDefault(0L))
    }

    /**
     * Where the main decoder (or the second one, holding QO-100) listens on QO-100 (sky Hz): the receiver's dial (or
     * the SSTV channel of « Décodeurs multiples ») when it hears the receiver, the rig's QO-100 dial when the rig is
     * on QO-100; null when it does not listen to QO-100.
     */
    fun principalCiel(): Long? {
        if (runCatching { parLaCle() }.getOrDefault(false)) {
            sdr.canaux?.takeIf { it.tientSstv() }?.cadranSstv()?.let { return it }
            val (centre, etendue) = runCatching { sdr.axeQo100(pll) }.getOrNull() ?: return null
            return Math.round(centre + (if (etendue < 0) -1 else 1) * sdr.ecouteIqHz)
        }
        return if (runCatching { qo100AuPoste() }.getOrDefault(false)) runCatching { cadranQo100() }.getOrNull()?.takeIf { it > 0L } else null
    }

    /** The beacons (±1.5 kHz), in Hz of sound for [v]. */
    private fun interdites(v: Voie): List<ClosedFloatingPointRange<Double>> {
        val (centre, etendue) = runCatching { sdr.axeQo100(pll) }.getOrNull() ?: return emptyList()
        val sensAxe = if (etendue < 0) -1 else 1
        return listOf(Qo100.BALISE_BASSE_HZ, Qo100.BALISE_MEDIANE_HZ, Qo100.BALISE_HAUTE_HZ).map { b ->
            val son = (DecodeursMultiples.decalage(b, centre, sensAxe) - v.dialIq) * v.sensIq
            (son - BALISE_HZ)..(son + BALISE_HZ)
        }
    }

    /** Armed: on, the decoder hearing the receiver, silent for [SILENCE_MS], no picture under way, not just moved nor sent back. */
    private fun pret(t: Long): Boolean = ecoutant().let { d -> actif && d.actif && t - d.derniereMs < 3_000L && !d.decodeMaintenant() &&
        t - d.derniereActiviteMs >= SILENCE_MS && !tenue.tient(d.decodeMaintenant()) } && t - dernierRecentrageMs >= PAUSE_MS && t >= suspenduJusqua

    private fun boucle() {
        val d0 = DecimateurIq(Dsp.RTL_RATE.toDouble())
        val r = RechercheLargeSstv(d0.cadence, d0::gain)
        val conf = RechercheLargeSstv.Confirmation()
        // The whole transponder's (about 20 MB): made when first chosen, let go when another width is.
        var re: RechercheTransponderSstv? = null
        val confE = RechercheLargeSstv.Confirmation(seuilHz = 0.0)
        val confI = RechercheLargeSstv.Confirmation(seuilHz = 0.0)
        val confC = RechercheTransponderSstv.ConfirmationMultiple()
        val ci = FloatArray(MORCEAU); val cq = FloatArray(MORCEAU)
        var lus = 0L; var genVue = -1
        while (true) {
            Thread.sleep(1_000L)
            val t = horloge()
            if (t - vuMs > 3_000L || !actif) break
            if (!transpondeur) { re = null; vue = null }
            vue?.takeIf { t - it.ms > VUE_MS }?.let { vue = null }
            val v0 = voieMaintenant()
            // A picture gone to: the decoder started on it once the new dial's sound comes (unless it began on its own).
            if (v0 != null) priseSiBesoin()
            allerDiffere()
            // « Canaux SSTV simultanés »: the transponder's stream to the channels, whatever the main decoder does.
            val cs = canauxSstv
            if (cs != null) runCatching { cs.prepare(transpondeur) }
            val veutCanaux = cs != null && transpondeur && cs.veutFlux()
            val v = v0 ?: if (veutCanaux) voieTranspondeur() else null
            voie = v
            fluxCanaux = veutCanaux && v?.entier == true
            if (oublier) { oublier = false; r.vide(); conf.oublie(); re?.vide(); confE.oublie(); confC.oublie() }
            val pourPrincipal = v0 != null && pret(t)
            // Channels open: still searched, so that each one knows its station is still there (it stays open meanwhile).
            val pourCanaux = fluxCanaux && cs != null && (cs.places() > 0 || cs.nombre > 0)
            if (v == null || !(pourPrincipal || pourCanaux)) {
                if (armee) { armee = false; r.vide(); conf.oublie(); re?.vide(); confE.oublie(); confC.oublie(); confI.oublie() }
                cherche = false
                continue
            }
            armee = true; cherche = true
            val entier = v.entier
            val e = if (!entier) null else re ?: RechercheTransponderSstv.decimateur(Dsp.RTL_RATE.toDouble()).let { RechercheTransponderSstv(it.cadence, it::gain) }.also { re = it }
            val t0 = System.nanoTime()
            // What came since the last search, a piece at a time (the receiver keeps writing meanwhile).
            while (true) {
                var gen = 0
                val n = synchronized(verrou) {
                    gen = generation
                    val taille = anneauI.size
                    if (ecrits < lus || ecrits - lus > taille) lus = maxOf(0L, ecrits - taille)
                    val nouveaux = minOf(ecrits - lus, MORCEAU.toLong()).toInt()
                    val debut = Math.floorMod(lus, taille.toLong()).toInt()
                    val a = minOf(nouveaux, taille - debut)
                    System.arraycopy(anneauI, debut, ci, 0, a); System.arraycopy(anneauQ, debut, cq, 0, a)
                    if (a < nouveaux) { System.arraycopy(anneauI, 0, ci, a, nouveaux - a); System.arraycopy(anneauQ, 0, cq, a, nouveaux - a) }
                    lus += nouveaux
                    nouveaux
                }
                // The dial moved (the operator, a channel), the width changed: what was gathered no longer lines up.
                if (gen != genVue) { genVue = gen; r.vide(); conf.oublie(); re?.vide(); confE.oublie() }
                if (n == 0) break
                // The stream fits the search only once the receiver's thread follows the same width.
                if (entier == entierVu) { if (e != null) e.ajoute(ci, cq, n) else r.ajoute(ci, cq, n) }
            }
            if (e != null) {
                val tous = e.tous(RechercheTransponderSstv.interdites())
                chargeMs = (System.nanoTime() - t0) / 1e6
                derniere = tous.firstOrNull()
                // Each picture confirmed away from the main decoder: a channel of its own, when the rules allow.
                if (pourCanaux && cs != null) {
                    for (x in confC.observe(tous)) runCatching {
                        val hz = Math.round(RechercheTransponderSstv.CENTRE_HZ + x.decalageHz)
                        cs.propose(hz, x.mode, x.tops)
                    }
                } else confC.oublie()
                if (!pourPrincipal) { confE.oublie(); confI.oublie(); continue }
                // A picture where the decoder listens already: it stays there, and is started on it when the picture is
                // seen twice (its header gone by, its pulses too weak for the decoder alone); never moved away from it.
                val ici = tous.firstOrNull { !RechercheTransponderSstv.loin(RechercheTransponderSstv.CENTRE_HZ + it.decalageHz, v.ecouteCiel) }
                if (ici != null) {
                    confE.oublie()
                    val vu = confI.observe(ici) ?: continue
                    val d = ecoutant()
                    if (!d.decodeMaintenant() && !tenue.tient(false)) {
                        val ecart = RechercheTransponderSstv.CENTRE_HZ + vu.decalageHz - v.ecouteCiel
                        tenue.aller(SstvMode.byName(vu.mode), ecart)
                        runCatching { journal("SSTV : image vue où le décodeur écoute (${mhz(Math.round(RechercheTransponderSstv.CENTRE_HZ + vu.decalageHz))} MHz, cadence ${vu.mode}, ${vu.tops} tops)") }
                    }
                    continue
                }
                confI.oublie()
                // The main decoder is proposed only what no channel holds.
                val tr = tous.firstOrNull { cs?.tient(Math.round(RechercheTransponderSstv.CENTRE_HZ + it.decalageHz)) != true }
                val ok = confE.observe(tr) ?: continue
                if (ecoutant().decodeMaintenant()) { confE.oublie(); continue }
                val ciel = RechercheTransponderSstv.CENTRE_HZ + ok.decalageHz
                // Where the decoder listens already: it hears it.
                if (!RechercheTransponderSstv.loin(ciel, v.ecouteCiel)) continue
                val nouvelle = vue?.let { abs(it.hz - ciel) > 300.0 } ?: true
                vue = Vue(Math.round(ciel), ok.mode, ok.tops, horloge())
                if (nouvelle) runCatching { journal("SSTV : signal vu sur ${mhz(Math.round(ciel))} MHz (${RechercheTransponderSstv.zone(Math.round(ciel))}, cadence ${ok.mode}, ${ok.tops} tops)") }
                if (auto && !runCatching { qo100AuPoste() }.getOrDefault(true)) aller()
                continue
            }
            val tr = r.cherche(largeurHz.toDouble(), interdites(v))
            chargeMs = (System.nanoTime() - t0) / 1e6
            derniere = tr
            val ok = conf.observe(tr) ?: continue
            // A picture began meanwhile: it is not moved under it.
            if (ecoutant().decodeMaintenant()) { conf.oublie(); continue }
            synchronized(this) {
                val pas = Math.round(v.axe * v.sensIq * ok.decalageHz).toInt()
                val cible = v.cible ?: return@synchronized
                if (runCatching { cible.deplace(pas) }.isFailure) return@synchronized
                cumul += pas
                retrouve = ok; retrouveMs = horloge(); dernierRecentrageMs = retrouveMs
                runCatching { surRecentrage(null) }
                tenue.aller(SstvMode.byName(ok.mode))
            }
            r.vide(); conf.oublie()
            runCatching { journal("SSTV : signal retrouvé à ${khz(ok.decalageHz)} (cadence ${ok.mode}, ${ok.tops} tops), recentré") }
        }
    }

    /**
     * « Aller écouter »: the picture seen on the transponder becomes where the SSTV listens — the SSTV channel's dial,
     * or QO-100's dial (a proposed frequency: heard; no uplink written where the band plan forbids it) with the fine
     * offset and the automatic tuning's moves set back to nothing. Receive only.
     */
    fun aller(): Boolean = allerVers(vue)

    /**
     * « Écouter ce canal »: an SSTV channel's picture ([hz] its dial, sky; [mode] its cadence) becomes where the main
     * decoder listens, as « Aller écouter » does. Receive only.
     */
    fun allerSur(hz: Long, mode: String): Boolean = allerVers(Vue(hz, mode, 0, horloge()))

    /**
     * « Écouter ce canal » while channel's picture at [hz] is under way: the channel finishes it and keeps it whole;
     * the main decoder goes there once it is over ([allerDiffere]) and takes the next one. True when waiting.
     */
    fun allerApres(hz: Long, mode: String): Boolean {
        if (runCatching { canauxSstv?.occupe(hz) }.getOrNull() != true) return false
        differe = Vue(hz, mode, 0, horloge())
        runCatching { journal("SSTV : le décodeur principal ira sur ${mhz(hz)} MHz à la fin de l’image du canal") }
        return true
    }

    /** The channel's picture over: the main decoder goes onto it (given up after [DIFFERE_MS]). */
    internal fun allerDiffere() {
        val x = differe ?: return
        if (horloge() - x.ms > DIFFERE_MS) { differe = null; return }
        if (runCatching { canauxSstv?.occupe(x.hz) }.getOrNull() == true) return
        // Its picture over: nothing to start, the next one is the main decoder's.
        if (allerVers(x, prise = false)) differe = null
    }

    private fun allerVers(cible: Vue?, prise: Boolean = true): Boolean = synchronized(this) {
        val p = cible ?: return@synchronized false
        if (ecoutant().decodeMaintenant()) return@synchronized false
        // Held on the picture gone to before: nothing else until it is over.
        if (tenue.tient(false)) return@synchronized false
        // A channel decoding a picture there keeps it to its end: the main decoder takes the next one.
        if (runCatching { canauxSstv?.occupe(p.hz) }.getOrNull() == true) return@synchronized false
        val canal = sdr.canaux?.takeIf { it.tientSstv() }
        if (canal != null) {
            val avant = canal.cadranSstv() ?: return@synchronized false
            if (origine == null) origine = Origine(avant, 0, true)
            if (runCatching { canal.decaleSstv((p.hz - avant).toInt()) }.isFailure) return@synchronized false
        } else {
            val accorde = accordeQo100 ?: return@synchronized false
            if (voie?.canal == true) return@synchronized false
            if (origine == null) origine = Origine(cadranQo100(), sdr.decalageHz, false)
            runCatching { ecoutant().remiseAZeroAfc() }
            if (runCatching { accorde(p.hz) }.isFailure) return@synchronized false
            sdr.decalageHz = 0
        }
        cumul = 0
        allee = p; vue = null
        runCatching { surRecentrage(p.hz) }
        // The picture there is decoded (« prise en route » once its sound comes); the receiver held on it.
        tenue.aller(if (prise) SstvMode.byName(p.mode) else null)
        retrouveMs = horloge(); dernierRecentrageMs = retrouveMs
        oublier = true
        runCatching { journal("SSTV : réception déplacée sur ${mhz(p.hz)} MHz (${RechercheTransponderSstv.zone(p.hz)}), cadence ${p.mode}") }
        true
    }

    /**
     * « Revenir à l'accord d'origine »: the fine tuning's own moves undone,
     * then the search's; the search waits [SUSPENSION_MS] before looking again.
     */
    fun retour(): Boolean = synchronized(this) {
        // Not under the picture gone to: after its end, and a picture's length at least.
        if (runCatching { tenue.tient(ecoutant().decodeMaintenant()) }.getOrDefault(false)) return@synchronized false
        tenue.oublie()
        val o = origine
        if (o != null) {
            runCatching { ecoutant().remiseAZeroAfc() }
            if (o.canal) {
                val canal = sdr.canaux?.takeIf { it.tientSstv() } ?: return@synchronized false
                val c = canal.cadranSstv() ?: return@synchronized false
                runCatching { canal.decaleSstv((o.cadran - c).toInt()) }
            } else {
                val accorde = accordeQo100 ?: return@synchronized false
                runCatching { accorde(o.cadran) }
                sdr.decalageHz = o.decalage
            }
            origine = null; allee = null; retrouve = null; cumul = 0
            suspenduJusqua = horloge() + SUSPENSION_MS
            return@synchronized true
        }
        if (cumul == 0) return@synchronized false
        val c = runCatching { sstv.cibleAfc(SstvPc.SDR) }.getOrNull() ?: return@synchronized false
        runCatching { ecoutant().remiseAZeroAfc() }
        if (runCatching { c.deplace(-cumul) }.isFailure) return@synchronized false
        cumul = 0; retrouve = null
        suspenduJusqua = horloge() + SUSPENSION_MS
        true
    }

    /** Seconds the receiver stays where it was moved at least (a picture under way there: 1 or more); 0 when it may go. */
    fun tenuS(): Long = runCatching {
        val d = ecoutant().decodeMaintenant()
        if (!tenue.tient(d)) 0L else maxOf(1L, tenue.resteS())
    }.getOrDefault(0L)

    /** Each second: the decoder started on the picture gone to once its sound comes (« prise en route »). */
    internal fun priseSiBesoin() { runCatching { tenue.aPrendre(ecoutant().decodeMaintenant())?.let { if (priseEnRoute) prends(it) } } }

    /** The decoder started on the picture gone to (« prise en route »), in its mode, the tones [p] off. */
    private fun prends(p: TenueAllerSstv.Prise) {
        val d = ecoutant()
        val pourquoi = d.prendEnRoute(p.mode, p.ecartHz)
        runCatching { journal(if (pourquoi == null) "SSTV : décodage pris en route en ${p.mode.name}" + (if (abs(p.ecartHz) >= 1.0) " (tons à ${khz(p.ecartHz)})" else "")
            else "SSTV : prise en route en ${p.mode.name} impossible : $pourquoi") }
    }

    /** For the page: on, the width, what it does now, what it found (and, on the transponder, what it proposes). */
    fun json(): JSONObject {
        val t = horloge()
        val o = JSONObject().put("actif", actif).put("largeurHz", largeurHz).put("largeurs", org.json.JSONArray(RechercheLargeSstv.LARGEURS_HZ))
            .put("transpondeur", transpondeur).put("auto", auto).put("priseEnRoute", priseEnRoute)
            .put("cherche", cherche && armee && t - vuMs < 3_000L).put("cumul", cumul).put("suspendu", t < suspenduJusqua)
            .put("chargeMs", Math.round(chargeMs * 10) / 10.0).put("tenuS", tenuS())
        val a = allee
        if (a != null && origine != null) {
            o.put("retrouve", JSONObject().put("hz", a.hz).put("texte", mhz(a.hz) + " MHz (" + RechercheTransponderSstv.zone(a.hz) + ")").put("mode", a.mode)
                .put("tops", a.tops).put("depuisS", (t - retrouveMs) / 1000).put("entier", true))
        } else retrouve?.takeIf { cumul != 0 }?.let { f ->
            o.put("retrouve", JSONObject().put("decalageHz", Math.round(f.decalageHz)).put("texte", khz(f.decalageHz)).put("mode", f.mode)
                .put("tops", f.tops).put("depuisS", (t - retrouveMs) / 1000))
        }
        vue?.takeIf { t - it.ms <= VUE_MS }?.let { p ->
            o.put("vue", JSONObject().put("hz", p.hz).put("mhz", mhz(p.hz)).put("zone", RechercheTransponderSstv.zone(p.hz)).put("mode", p.mode)
                .put("tops", p.tops).put("depuisS", (t - p.ms) / 1000))
        }
        derniere?.takeIf { cherche && !transpondeur }?.let { o.put("vu", JSONObject().put("decalageHz", Math.round(it.decalageHz)).put("mode", it.mode)) }
        return o
    }

    companion object {
        const val CLE = "pc_sstv_large"
        const val CLE_HZ = "pc_sstv_large_hz"
        const val CLE_AUTO = "pc_sstv_large_auto"
        const val CLE_PRISE = "pc_sstv_prise_en_route"
        /** Two seconds of the decimated stream: what the receiver writes between two searches, and more. */
        const val ANNEAU = 1 shl 16
        /** The same for the whole transponder's stream (529 200 S/s): two seconds, 8 MB. */
        const val ANNEAU_ENTIER = 1 shl 20
        /** Read from the ring that much at a time. */
        const val MORCEAU = 1 shl 15
        /** Nothing decoded for that long before searching. */
        const val SILENCE_MS = 15_000L
        /** After a move: the decoder and the fine tuning take it from there. */
        const val PAUSE_MS = 20_000L
        /** After « Revenir à l'accord d'origine ». */
        const val SUSPENSION_MS = 10 * 60_000L
        /** A picture seen on the transponder stays proposed that long after it was last confirmed. */
        const val VUE_MS = 60_000L
        /** « Écouter ce canal » waits that long at most for the channel's picture to end. */
        const val DIFFERE_MS = 5 * 60_000L
        const val BALISE_HZ = 1_500.0

        /** « +3,4 kHz », « −750 Hz ». */
        fun khz(hz: Double): String {
            val s = if (hz < 0) "−" else "+"
            val a = abs(hz)
            return if (a >= 1000) s + String.format(java.util.Locale.FRANCE, "%.1f", a / 1000) + " kHz" else s + Math.round(a) + " Hz"
        }

        /** « 10 489,595 » (MHz, to the kHz). */
        fun mhz(hz: Long): String {
            val k = Math.round(hz / 1000.0)
            return String.format(java.util.Locale.ROOT, "%d %03d,%03d", k / 1_000_000, (k / 1000) % 1000, k % 1000)
        }
    }
}
