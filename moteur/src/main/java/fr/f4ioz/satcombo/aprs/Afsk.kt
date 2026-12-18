/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import fr.f4ioz.satcombo.visu.SondeSignal
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bell 202 AFSK at 1200 baud: mark 1200 Hz, space 2200 Hz — APRS on
 * 144.800 MHz and on the ISS digipeater (145.825 MHz).
 */
object Afsk {
    const val BAUD = 1200
    const val MARQUE = 1200.0
    const val ESPACE = 2200.0

    /**
     * Frames as 16-bit PCM at [frequence] Hz, phase-continuous, [niveau] of
     * full scale. Used by the tests, and later to transmit.
     */
    fun module(trames: List<ByteArray>, frequence: Int, niveau: Double = 0.5,
               drapeauxAvant: Int = 32, marque: Double = MARQUE, espace: Double = ESPACE, baud: Int = BAUD): ShortArray =
        moduleTons(Hdlc.bits(trames, drapeauxAvant), frequence, niveau, marque, espace, baud)

    /** Tones (true = mark) as PCM, phase-continuous. */
    internal fun moduleTons(tons: BooleanArray, frequence: Int, niveau: Double = 0.5,
                            marque: Double = MARQUE, espace: Double = ESPACE, baud: Int = BAUD): ShortArray {
        val parBit = frequence.toDouble() / baud
        val n = (tons.size * parBit).roundToInt()
        val out = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val ton = tons[minOf((i / parBit).toInt(), tons.lastIndex)]
            phase += 2 * PI * (if (ton) marque else espace) / frequence
            if (phase > 2 * PI) phase -= 2 * PI
            out[i] = (sin(phase) * niveau * 32767).roundToInt().toShort()
        }
        return out
    }
}

/** How many received bits a frame whose FCS failed may have had wrong, to be mended ([CorrecteurHdlc]). */
/** The tone changes weighed for the carrier detect, and how many of them must be on time. */
private const val FENETRE_PORTEUSE = 32
private const val SEUIL_PORTEUSE = 27
/** A quarter of the clock's half turn: an eighth of a bit either side of the edge. */
private const val QUART_HORLOGE = 1 shl 29
/** The discriminator's thresholds (1 = the mark): a tone pair some 100 Hz off moves its middle by 0.2. */
private val SEUILS_PHASE = floatArrayOf(-0.2f, 0f, 0.2f)
/** Failed frames kept for mending, and how many different ones are tried (each costs up to 36 guesses). */
private const val MAX_CANDIDATS = 96
private const val ESSAIS_CORRECTION = 12

enum class CorrectionBits(val bits: Int) { AUCUNE(0), UN_BIT(1), DEUX_BITS(2) }

/**
 * What the AFSK demodulator listens for: the tones and speed, and what it
 * tries besides plain AX.25. [APRS] (the default) is 1200/2200 Hz at 1200
 * baud; [HF_300] the HF packet of 300 baud, 1600/1800 Hz.
 */
data class ReglagesAfsk(
    val marque: Double = Afsk.MARQUE,
    val espace: Double = Afsk.ESPACE,
    val baud: Int = Afsk.BAUD,
    val correction: CorrectionBits = CorrectionBits.DEUX_BITS,
    /** Frames wrapped in FX.25 (Reed-Solomon around AX.25). */
    val fx25: Boolean = true,
    /** IL2P frames (NinoTNC and others). */
    val il2p: Boolean = true,
    /** The band-pass reaches this fraction of the baud rate beyond each tone (narrower keeps more noise out)... */
    val margeFiltre: Double = 0.155,
    /** ... over this many bits (longer is sharper). */
    val longueurFiltreBits: Double = 8.0,
    /**
     * The band-pass's taps tapered by a Blackman window (smooth, but its edges then slope over some
     * 1.5 kHz at 8 bits: hardly narrower than the tones) or left bare (edges ~300 Hz wide, what a narrow
     * band-pass needs; its far rejection, some 20 dB, is plenty for a radio's audio).
     */
    val fenetreBlackman: Boolean = false,
    /**
     * The tone detectors' low-pass: a raised-cosine pulse this many bits long (with [arrondi] roll-off),
     * which lets less noise through than a plain one-bit sum and keeps the bits apart; 0 = the one-bit sum.
     */
    val detecteurBits: Double = 2.8,
    val arrondi: Double = 0.2,
    /**
     * The tone pairs listened to, as shifts from the nominal tones (Hz): 0 alone, or the nominal pair and
     * pairs on either side, for a station whose tones are off (the nominal pair copes with some ±60 Hz, the others ±120 Hz).
     */
    val decalages: List<Double> = listOf(0.0),
    /** Each tone pair also read by a phase discriminator (how fast the phase turns), sliced at a few thresholds. */
    val discriminateur: Boolean = false,
    /** A few more slicers on the nominal pair whose clock holds firmer: steadier deep in the noise. */
    val horlogeLente: Boolean = false,
    /**
     * The audio first brought to some [frequenceInterne] Hz: decimated from 44.1 or 48 kHz (the tones lie under 3 kHz,
     * the filters after cost less), doubled from 8 to 12 kHz (the clocks and filters do better with some 20 samples a bit).
     */
    val decimation: Boolean = false,
    val frequenceInterne: Int = 22_050,
    /**
     * The shifted pairs' band-pass reaches this fraction of the baud rate beyond each tone: wider than the
     * nominal pair's, so that each covers the tones some ±125 Hz either side of its own (for a little more noise).
     */
    val margeDecalages: Double = 0.25,
    /**
     * One more pair on the nominal tones, its band-pass tilted up some 6 dB an octave (the treble a radio's
     * de-emphasis took away, given back across each tone's sidebands, not only between the two tones).
     */
    val preaccentuation: Boolean = false,
) {
    companion object {
        /** APRS and the ISS: the nominal tones and six pairs up to ±500 Hz, discriminator, firm clocks, audio at some 22 kHz. */
        val APRS = ReglagesAfsk(decalages = listOf(0.0, -160.0, 160.0, -330.0, 330.0, -500.0, 500.0),
            discriminateur = true, horlogeLente = true, decimation = true, preaccentuation = true)
        /** The 1200-baud receiver as it was up to 2026.12 (one tone pair, amplitude slicers only): for comparisons. */
        val APRS_SIMPLE = ReglagesAfsk()
        val HF_300 = ReglagesAfsk(marque = 1600.0, espace = 1800.0, baud = 300,
            margeFiltre = 0.25, longueurFiltreBits = 3.84, fenetreBlackman = true, detecteurBits = 0.0)
    }
}

/** How a frame was received. */
enum class OrigineTrame { AX25, FX25, IL2P }

/**
 * One frame received, with how: plain AX.25, mended ([bitsCorriges] received
 * bits turned over), FX.25 or IL2P ([octetsCorriges] bytes the Reed-Solomon
 * code mended). [octets] is the frame with its FCS; [trame] when it is an
 * APRS (UI) frame.
 */
class Reception(
    val octets: ByteArray,
    val trame: Trame?,
    val origine: OrigineTrame,
    val bitsCorriges: Int = 0,
    val octetsCorriges: Int = 0,
    /** IL2P: its trailing CRC was there and right. */
    val crcIl2p: Boolean = false,
) {
    /** A word for the operator, or null for a plain frame heard clean: « corrigée 1 bit », « FX.25 (3 octets corrigés) ». */
    val marque: String? get() = when (origine) {
        OrigineTrame.AX25 -> if (bitsCorriges > 0) "corrigée $bitsCorriges bit" + (if (bitsCorriges > 1) "s" else "") else null
        OrigineTrame.FX25 -> "FX.25" + octets(octetsCorriges)
        OrigineTrame.IL2P -> "IL2P" + octets(octetsCorriges)
    }
    private fun octets(n: Int) = if (n == 0) "" else " ($n octet${if (n > 1) "s" else ""} corrigé${if (n > 1) "s" else ""})"
}

/** Frames heard since the start, by how. */
data class StatsAfsk(
    /** AX.25 frames heard clean. */
    val ax25: Int = 0,
    val corrigees1: Int = 0,
    val corrigees2: Int = 0,
    val fx25: Int = 0,
    val il2p: Int = 0,
    /** Bytes mended by FX.25 and IL2P together. */
    val octetsRs: Int = 0,
) {
    val total: Int get() = ax25 + corrigees1 + corrigees2 + fx25 + il2p
    /** "justes 9 · corrigées 2 (1 bit : 1, 2 bits : 1) · FX.25 1 · IL2P 0". */
    fun ligne(): String = "justes $ax25 · corrigées ${corrigees1 + corrigees2}" +
        (if (corrigees2 > 0) " (1 bit : $corrigees1, 2 bits : $corrigees2)" else "") + " · FX.25 $fx25 · IL2P $il2p"
}

/**
 * Received audio → AX.25 frames.
 *
 * The audio is first brought to some 22 kHz ([ReglagesAfsk.decimation]): at 44.1 or 48 kHz a low-pass,
 * then one sample in two (the tones lie under 3 kHz, every filter after costs half); at 8 to 12 kHz each
 * sample made two (a zero between, the same low-pass), as the clocks and filters do better with some
 * 20 samples a bit.
 *
 * Then one or several tone channels ([ReglagesAfsk.decalages]): the nominal tones, and the same pair
 * shifted by so many hertz, for a station whose tones are off (an SSB receiver a little off tune, a
 * TNC badly set). Each channel has its own narrow band-pass eight bits long around its two tones, two
 * quadrature detectors that measure the mark and space tones through a raised-cosine low-pass some
 * three bits long, and (with [ReglagesAfsk.discriminateur]) a phase discriminator: the audio mixed to
 * the middle of the pair, and how fast its phase turns, +1 on the mark, -1 on the space. The
 * discriminator does not care how strong each tone is (de-emphasis) and a tone a little off moves its
 * threshold, not its level.
 *
 * The audio from a radio has lost treble on the way (FM de-emphasis): the space tone arrives weaker
 * than the mark, by an amount that depends on the rig. So several slicers run side by side, each
 * weighing space against mark differently (or reading the discriminator against its own threshold),
 * each with its own clock and HDLC decoder; a few hold their clock more firmly ([ReglagesAfsk.horlogeLente],
 * a small gain deep in the noise). Weighing the two tones does not undo the slope inside each tone's
 * sidebands, so one more pair on the nominal tones ([ReglagesAfsk.preaccentuation]) has its band-pass
 * tilted up some 6 dB an octave, with its own slicers and discriminator. A frame any of them gets right counts once.
 *
 * Beyond plain AX.25 ([reglages]): a frame no slicer got right is mended when one or two tones were
 * heard wrong ([CorrecteurHdlc], before NRZI, using how sure each slicer was of each tone; the guesses
 * heard by most slicers first); FX.25 and IL2P frames are found in the same bits and mended by their
 * Reed-Solomon code. All come out the same way.
 *
 * Works at any sample rate the recorder uses (8 to 48 kHz and beyond). Feed it the capture buffers as
 * they come; frames arrive through [surTrame].
 */
class AfskDemodulateur(
    private val frequence: Int,
    private val reglages: ReglagesAfsk = ReglagesAfsk.APRS,
    private val surTrame: (Trame) -> Unit,
) {
    /** One sample kept in [facteur] (2 at 44.1 and 48 kHz, 1 under 44 kHz)... */
    private val facteur = if (reglages.decimation) maxOf(1, frequence / reglages.frequenceInterne) else 1
    /** ... or each sample made two (at 8 to 12 kHz): the clocks and filters do better with some 20 samples a bit. */
    private val multiple = if (reglages.decimation && frequence * 2 <= reglages.frequenceInterne * 23 / 20) 2 else 1
    /** The rate everything after works at. */
    private val fi = frequence / facteur * multiple
    private val parBit = fi.toDouble() / reglages.baud

    /**
     * Every HDLC frame with a right FCS (the FCS removed), AX.25 or not: an
     * SSDV packet sent bare through an FM repeater (IO-86) has no address.
     */
    @Volatile var surOctets: ((ByteArray) -> Unit)? = null

    /** Every frame, with how it came (mended, FX.25, IL2P) — APRS or not. */
    @Volatile var surReception: ((Reception) -> Unit)? = null

    /** Frames since the start, by how they came. */
    @Volatile var statistiques = StatsAfsk()
        private set

    // The decimation's (or the doubling's) low-pass: flat to 3.1 kHz, the band that would fold onto the tones kept out.
    private val antiRepliement: FloatArray = if (facteur == 1 && multiple == 1) FloatArray(0) else {
        val fr = maxOf(frequence, fi).toDouble()
        val fc = minOf(frequence, fi) / 2.0 / fr
        val transition = (minOf(frequence, fi) - 6_200.0).coerceAtLeast(1_500.0) / fr
        val m = ((5.5 / transition).roundToInt() or 1).coerceAtLeast(15)
        val h = DoubleArray(m) { k ->
            val x = k - (m - 1) / 2.0
            (if (x == 0.0) 2 * fc else sin(2 * PI * fc * x) / (PI * x)) * blackman(k, m)
        }
        val somme = h.sum() / multiple  // the doubling puts a zero between two samples: twice the gain
        FloatArray(m) { (h[it] / somme).toFloat() }
    }
    private val entree = FloatArray(2 * antiRepliement.size)
    private var posEntree = 0
    private var rangDecimation = 0
    private var entrees = 0L

    // The tone detectors' low-pass: a raised-cosine pulse a few bits long, or a one-bit sum.
    private val passeBas: FloatArray =
        if (reglages.detecteurBits <= 0.0) FloatArray(parBit.roundToInt().coerceAtLeast(2)) { 1f }
        else cosinusSureleve(reglages.detecteurBits, reglages.arrondi)
    private val largeur = passeBas.size
    // The discriminator's: two bits, a wider roll-off (the tones sit ±500 Hz either side of the middle).
    private val passeBasPhase = cosinusSureleve(2.0, 0.4)

    private fun cosinusSureleve(bits: Double, a: Double): FloatArray {
        val m = (parBit * bits).roundToInt().let { if (it % 2 == 0) it + 1 else it }.coerceAtLeast(3)
        val c = (m - 1) / 2.0
        val h = DoubleArray(m) { k ->
            val t = (k - c) / parBit
            val sinc = if (abs(t) < 1e-9) 1.0 else sin(PI * t) / (PI * t)
            val d = 1 - (2 * a * t) * (2 * a * t)
            sinc * (if (abs(d) < 1e-6) PI / 4 else cos(PI * a * t) / d)
        }
        val somme = h.sum()
        return FloatArray(m) { (h[it] / somme).toFloat() }
    }

    /**
     * One tone pair, [decalage] Hz off the nominal one: its band-pass, its mark and space detectors,
     * and its phase discriminator ([ecart]: +1 on the mark, -1 on the space).
     */
    private inner class Canal(val decalage: Double, val discriminateur: Boolean, val preaccentue: Boolean = false) {
        private val m0 = reglages.marque + decalage
        private val e0 = reglages.espace + decalage
        // Band-pass around the tones (1014–2386 Hz for APRS): sinc low-pass minus low-pass.
        private val filtre: FloatArray = run {
            val marge = reglages.baud * (if (decalage == 0.0) reglages.margeFiltre else reglages.margeDecalages)
            val bas = minOf(m0, e0) - marge
            val haut = maxOf(m0, e0) + marge
            val m = (parBit * reglages.longueurFiltreBits).roundToInt()
                .let { if (it % 2 == 0) it + 1 else it }.coerceAtLeast(15)
            val c = (m - 1) / 2.0
            val h = DoubleArray(m) { k ->
                val x = k - c
                fun sinc(fc: Double) = if (x == 0.0) 2 * fc else sin(2 * PI * fc * x) / (PI * x)
                val h = sinc(haut / fi) - sinc(bas / fi)
                if (reglages.fenetreBlackman) h * blackman(k, m) else h
            }
            if (preaccentue) {
                // y[n] = x[n] - a·x[n-1], a corner near 300 Hz (some +5 dB from mark to space), folded into the taps.
                val a = kotlin.math.exp(-2 * PI * 300.0 / fi)
                for (k in m - 1 downTo 1) h[k] -= a * h[k - 1]
            }
            FloatArray(m) { h[it].toFloat() }
        }
        // The audio twice over, so that each filter reads its taps in one run (no wrap inside the loop).
        private val historique = FloatArray(2 * filtre.size)
        private var pos = 0
        val mI = FloatArray(2 * largeur); val mQ = FloatArray(2 * largeur)
        val sI = FloatArray(2 * largeur); val sQ = FloatArray(2 * largeur)
        var k = 0
        // Oscillators turned by a fixed rotation each sample (brought back to a unit length now and then).
        private val pm = 2 * PI * m0 / fi; private val cm = cos(pm); private val sm = sin(pm)
        private val pe = 2 * PI * e0 / fi; private val ce = cos(pe); private val se = sin(pe)
        private val pc = PI * (m0 + e0) / fi; private val cc = cos(pc); private val sc = sin(pc)
        private var mRe = 1.0; private var mIm = 0.0
        private var eRe = 1.0; private var eIm = 0.0
        private var cRe = 1.0; private var cIm = 0.0
        private var tours = 0
        private val lp = passeBasPhase.size
        private val cI = FloatArray(if (discriminateur) 2 * lp else 0); private val cQ = FloatArray(cI.size)
        private var kc = 0
        private var phaseAvant = 0.0
        // Radians per sample at half the tones' spacing → 1.
        private val echelle = fi / (PI * abs(e0 - m0))

        var y = 0f; private set
        var marque = 0f; private set
        var espace = 0f; private set
        var ecart = 0f; private set

        fun traite(x: Float) {
            val nf = filtre.size
            historique[pos] = x; historique[pos + nf] = x
            if (++pos == nf) pos = 0
            var v = 0f
            for (t in 0 until nf) v += filtre[t] * historique[pos + t]
            y = v

            var r = mRe * cm - mIm * sm; mIm = mRe * sm + mIm * cm; mRe = r
            r = eRe * ce - eIm * se; eIm = eRe * se + eIm * ce; eRe = r
            if (++tours and 255 == 0) {
                var g = 1.5 - 0.5 * (mRe * mRe + mIm * mIm); mRe *= g; mIm *= g
                g = 1.5 - 0.5 * (eRe * eRe + eIm * eIm); eRe *= g; eIm *= g
                g = 1.5 - 0.5 * (cRe * cRe + cIm * cIm); cRe *= g; cIm *= g
            }
            val a = (v * mRe).toFloat(); val b = (v * mIm).toFloat()
            val c = (v * eRe).toFloat(); val d = (v * eIm).toFloat()
            // Filtered afresh each sample (no running sum that would drift in Float over hours).
            mI[k] = a; mI[k + largeur] = a; mQ[k] = b; mQ[k + largeur] = b
            sI[k] = c; sI[k + largeur] = c; sQ[k] = d; sQ[k + largeur] = d
            if (++k == largeur) k = 0
            var fa = 0f; var fb = 0f; var fc = 0f; var fd = 0f
            for (t in 0 until largeur) {
                val h = passeBas[t]
                fa += h * mI[k + t]; fb += h * mQ[k + t]; fc += h * sI[k + t]; fd += h * sQ[k + t]
            }
            marque = sqrt(fa * fa + fb * fb)
            espace = sqrt(fc * fc + fd * fd)

            if (discriminateur) {
                r = cRe * cc - cIm * sc; cIm = cRe * sc + cIm * cc; cRe = r
                val i = (v * cRe).toFloat(); val q = (v * cIm).toFloat()
                cI[kc] = i; cI[kc + lp] = i; cQ[kc] = q; cQ[kc + lp] = q
                if (++kc == lp) kc = 0
                var zi = 0f; var zq = 0f
                for (t in 0 until lp) { val h = passeBasPhase[t]; zi += h * cI[kc + t]; zq += h * cQ[kc + t] }
                // The mark lies under the middle: mixed up by the middle, it turns forwards.
                val phi = kotlin.math.atan2(zq.toDouble(), zi.toDouble())
                var dphi = phi - phaseAvant
                if (dphi > PI) dphi -= 2 * PI else if (dphi < -PI) dphi += 2 * PI
                phaseAvant = phi
                ecart = (dphi * echelle).toFloat()
            }
        }
    }

    private val canaux: List<Canal> = (listOf(0.0) + reglages.decalages.filter { it != 0.0 }).distinct()
        .map { Canal(it, reglages.discriminateur) } +
        (if (reglages.preaccentuation) listOf(Canal(0.0, reglages.discriminateur, preaccentue = true)) else emptyList())
    private val centre = canaux[0]

    /**
     * One slicer: what it reads (mark against space × [poids], or the discriminator against [seuil]),
     * how firmly its clock holds once flags are seen ([ferme]) and while hunting ([chasse]), its decoders.
     * [principale]: the nominal pair's amplitude slicers, which also look for FX.25 and IL2P.
     */
    private inner class Tranche(val canal: Canal, val phase: Boolean, val poids: Float, val seuil: Float = 0f,
                                val ferme: Float = 0.74f, val chasse: Float = 0.5f, principale: Boolean = false) {
        var pll = 0
        var niveau = false
        var dernierBit = false
        // The last tone changes, each on time (near the bit's edge the clock expects) or not: a packet's fall on time, noise's anywhere.
        val aLHeure = BooleanArray(FENETRE_PORTEUSE)
        var rang = 0
        var bonnes = 0
        // The pre-emphasized pair's failed frames are not mended: on the bench they crowded out better guesses (one frame in a hundred lost).
        val hdlc = HdlcDecodeur(surEchec = if (reglages.correction != CorrectionBits.AUCUNE && !canal.preaccentue) ({ s -> candidat(s) }) else null) { octets ->
            recu(octets, OrigineTrame.AX25)
        }
        val fx25 = if (principale && reglages.fx25) Fx25Decodeur { o, c -> recu(o, OrigineTrame.FX25, octetsRs = c) } else null
        val il2p = if (principale && reglages.il2p) Il2pDecodeur { o, info -> recu(o, OrigineTrame.IL2P, octetsRs = info.corriges, crc = info.crc) } else null
    }

    private fun poidsNo(i: Int) = 0.5f * Math.pow(2.0, i * 3.0 / 8).toFloat()

    private val tranches: List<Tranche> = buildList {
        // Space weighed 0.5 to 4 times the mark, nine steps of 2^(3/8).
        for (i in 0..8) add(Tranche(centre, false, poidsNo(i), principale = true))
        if (reglages.horlogeLente) for (i in listOf(2, 4, 6)) add(Tranche(centre, false, poidsNo(i), ferme = 0.85f, chasse = 0.55f))
        for (c in canaux) {
            // The pre-emphasized pair's space comes some 5 dB up: weighed lighter.
            if (c.preaccentue) for (i in listOf(0, 2, 4)) add(Tranche(c, false, poidsNo(i)))
            else if (c !== centre) for (i in listOf(2, 4, 6)) add(Tranche(c, false, poidsNo(i)))
            if (c.discriminateur) for (s in SEUILS_PHASE) add(Tranche(c, true, 1f, seuil = s))
        }
    }
    /** The slicer the views follow: mark and space weighed nearly alike (space × 1.09). */
    private val centrale = tranches[3]

    /**
     * The views' tap: the tone difference's eye at the middle slicer's clock,
     * the audio's spectrum (the two tones), its NRZI bits with the HDLC flags.
     */
    val sonde = SondeSignal("afsk", "AFSK " + reglages.baud + " bauds", setOf(SondeSignal.Vue.OEIL, SondeSignal.Vue.TONS, SondeSignal.Vue.BITS),
        motifs = listOf(SondeSignal.DRAPEAU_HDLC), lsbDabord = true).also {
        it.regle(fi.toDouble(), reglages.baud.toDouble())
        val bas = minOf(reglages.marque, reglages.espace); val haut = maxOf(reglages.marque, reglages.espace)
        it.bandeTons = maxOf(100.0, bas - (haut - bas) * 0.6) to haut + (haut - bas) * 0.6
        it.ecartAttenduHz = haut - bas
    }
    private val pasPll = ((1L shl 32) * reglages.baud / fi).toInt()

    // One frame heard by several slicers counts once.
    private var echantillon = 0L
    private val recents = LinkedHashMap<Int, Long>()

    // Frames that failed, kept a few bits: mended only if no slicer got them right.
    private val candidats = ArrayList<SegmentHdlc>()
    private var echeance = Long.MAX_VALUE
    private var debutCandidats = 0L
    private var derniereBonne = Long.MIN_VALUE / 2

    /** Frames delivered since the start. */
    var nombre = 0
        private set

    /** Samples read since the start (at the rate given): where in the audio a frame was heard. */
    val position: Long get() = entrees

    // The last sample at which a slicer's clock was held by the signal (its tone changes falling on time).
    private var dernierePorteuse = Long.MIN_VALUE / 2

    /**
     * A packet is on the channel now (or was a tenth of a second ago): some slicer's clock is held by tone changes
     * that fall on time, as a 1200-baud signal's do and noise's do not. Not a squelch: it knows packets only.
     */
    val porteuse: Boolean get() = echantillon - dernierePorteuse < fi / 10
    private var debutPorteuse = 0L

    /** The channel is taken: the carrier has held for 150 ms (noise holds a clock by chance for a few bits, a packet for its whole length). */
    val occupe: Boolean get() = porteuse && dernierePorteuse - debutPorteuse >= fi * 15L / 100

    fun traite(pcm: ShortArray, n: Int = pcm.size) {
        if (facteur == 1 && multiple == 1) {
            for (i in 0 until n) { entrees++; echantillon(pcm[i] / 32768f) }
            return
        }
        val m = antiRepliement.size
        if (multiple > 1) {
            for (i in 0 until n) {
                entrees++
                for (r in 0 until multiple) {
                    val x = if (r == 0) pcm[i] / 32768f else 0f
                    entree[posEntree] = x; entree[posEntree + m] = x
                    if (++posEntree == m) posEntree = 0
                    var y = 0f
                    for (t in 0 until m) y += antiRepliement[t] * entree[posEntree + t]
                    echantillon(y)
                }
            }
            return
        }
        for (i in 0 until n) {
            entrees++
            val x = pcm[i] / 32768f
            entree[posEntree] = x; entree[posEntree + m] = x
            if (++posEntree == m) posEntree = 0
            if (++rangDecimation == facteur) {
                rangDecimation = 0
                var y = 0f
                for (t in 0 until m) y += antiRepliement[t] * entree[posEntree + t]
                echantillon(y)
            }
        }
    }

    private fun echantillon(x: Float) {
        echantillon++
        for (c in canaux) c.traite(x)
        val marque = centre.marque
        val espace = centre.espace

        val sd = sonde
        val vu = sd.actif
        if (vu) {
            sd.audio(x, fi.toDouble())
            // The view's own one-bit sums (only while someone looks): the tone measured by a phasor's turn needs a plain
            // one-bit window — the detectors' longer pulse blends neighbouring bits and pulls the reading towards the other tone.
            // Delayed to line up with the detectors' pulse (its centre lies later than a one-bit window's).
            val j = ((centre.k - 1 - retardVue) % largeur + largeur) % largeur
            val a2 = centre.mI[j]; val b2 = centre.mQ[j]; val c2 = centre.sI[j]; val d2 = centre.sQ[j]
            vMI += a2 - uMI[vk]; uMI[vk] = a2; vMQ += b2 - uMQ[vk]; uMQ[vk] = b2
            vSI += c2 - uSI[vk]; uSI[vk] = c2; vSQ += d2 - uSQ[vk]; uSQ[vk] = d2
            if (++vk == uMI.size) vk = 0
        }
        for (t in tranches) {
            val ecart: Float
            val confiance: Float
            if (t.phase) {
                ecart = t.canal.ecart - t.seuil
                confiance = minOf(1f, abs(ecart) * 0.5f)
            } else {
                val m = t.canal.marque
                val pese = t.canal.espace * t.poids
                ecart = m - pese
                confiance = abs(ecart) / (m + pese + 1e-12f)
            }
            val niveau = ecart > 0
            val avant = t.pll
            t.pll += pasPll
            if (vu && t === centrale) {
                val v = (marque - espace) / (marque + espace + 1e-12f)
                // The clock's wrap from positive to negative is the bit's middle: phase 0 there.
                val ph = ((t.pll.toLong() and 0xFFFFFFFFL) / 4294967296.0 + 0.5) % 1.0
                refAge++
                if (avant > 0 && t.pll < 0) {
                    sd.niveau(v); sd.symbole(echantillon.toDouble()); sd.bit(if (niveau == t.dernierBit) 1 else 0)
                    // Only inside a run of one tone: across a change the detectors hold both.
                    if (refPris && (marque > espace) == tonAvant) sd.frequence(tonMesure(marque > espace))
                    tonAvant = marque > espace
                    refPris = false
                } else if (!refPris && ph >= 0.75) {
                    refPris = true; refAge = 0
                    refMI = vMI.toFloat(); refMQ = vMQ.toFloat(); refSI = vSI.toFloat(); refSQ = vSQ.toFloat()
                }
                sd.oeil(ph, v)
            }
            if (avant > 0 && t.pll < 0) {
                // Middle of a bit: NRZI, same tone as before = 1.
                val bit = niveau == t.dernierBit
                t.hdlc.bit(bit, confiance)
                t.fx25?.bit(bit)
                t.il2p?.bit(niveau)  // IL2P: no NRZI, mark = 1
                t.dernierBit = niveau
            }
            if (niveau != t.niveau) {
                if (!t.phase) {
                    // On time: within an eighth of a bit of the edge the clock expects (noise is there one time in four).
                    val bonne = t.pll > -QUART_HORLOGE && t.pll < QUART_HORLOGE
                    if (t.aLHeure[t.rang]) t.bonnes--
                    t.aLHeure[t.rang] = bonne
                    if (bonne) t.bonnes++
                    if (++t.rang == FENETRE_PORTEUSE) t.rang = 0
                    if (t.bonnes >= SEUIL_PORTEUSE) {
                        if (echantillon - dernierePorteuse >= fi / 10) debutPorteuse = echantillon
                        dernierePorteuse = echantillon
                    }
                }
                // A tone change marks a bit edge: pull the clock towards it,
                // harder while hunting than once flags have been seen.
                t.pll = (t.pll * if (t.hdlc.synchro) t.ferme else t.chasse).toInt()
                t.niveau = niveau
            }
        }
        if (echantillon >= echeance) traiteCandidats()
    }

    // The views' tone measure: the detectors' phasors a quarter of a bit before the decision.
    private val uMI = FloatArray(parBit.roundToInt().coerceAtLeast(2)); private val uMQ = FloatArray(uMI.size)
    private val uSI = FloatArray(uMI.size); private val uSQ = FloatArray(uMI.size)
    private val retardVue = ((passeBas.size - uMI.size) / 2).coerceAtLeast(0)
    private var vMI = 0.0; private var vMQ = 0.0; private var vSI = 0.0; private var vSQ = 0.0; private var vk = 0
    private var refPris = false
    private var tonAvant = false
    private var refAge = 0
    private var refMI = 0f; private var refMQ = 0f; private var refSI = 0f; private var refSQ = 0f

    /**
     * The tone heard over the last quarter bit: how far the winning
     * detector's phasor turned (it stands still on its own tone).
     */
    private fun tonMesure(marque: Boolean): Float {
        if (refAge <= 0) return Float.NaN
        val (i, q, ri, rq) = if (marque) listOf(vMI.toFloat(), vMQ.toFloat(), refMI, refMQ) else listOf(vSI.toFloat(), vSQ.toFloat(), refSI, refSQ)
        val dphi = kotlin.math.atan2((q * ri - i * rq).toDouble(), (i * ri + q * rq).toDouble())
        return ((if (marque) reglages.marque else reglages.espace) - dphi * fi / (2 * PI * refAge)).toFloat()
    }

    private fun candidat(s: SegmentHdlc) {
        if (candidats.isEmpty()) { debutCandidats = echantillon; echeance = echantillon + (3 * parBit).toLong() }
        if (candidats.size < MAX_CANDIDATS) candidats += s
    }

    /** The slicers have all closed the frame: if none got it right, try mending what they heard. */
    private fun traiteCandidats() {
        // An FX.25 block under way may still give this frame, mended better.
        if (tranches.any { it.fx25?.enCours == true }) { echeance = echantillon + (8 * parBit).toLong(); return }
        // Several slicers often hear the same wrong bits: each guess tried once, the ones most slicers heard first,
        // and only a few (fewer tries, fewer frames right by chance).
        val l = candidats.groupBy { it.bits.contentHashCode() }.values
            .sortedWith(compareByDescending<List<SegmentHdlc>> { it.size }.thenByDescending { it[0].bits.size })
            .take(ESSAIS_CORRECTION).map { it[0] }
        candidats.clear()
        echeance = Long.MAX_VALUE
        if (derniereBonne >= debutCandidats - (2 * parBit).toLong()) return
        for (s in l) {
            val c = CorrecteurHdlc.corrige(s, reglages.correction.bits) ?: continue
            recu(c.octets, OrigineTrame.AX25, bits = c.bits)
            return
        }
    }

    private fun recu(octets: ByteArray, origine: OrigineTrame, bits: Int = 0, octetsRs: Int = 0, crc: Boolean = false) {
        derniereBonne = echantillon
        if (sonde.actif) { if (origine == OrigineTrame.AX25 && bits == 0) sonde.trameEntreReperes("trame AX.25") else sonde.trame(origine.name, octets.size * 8 + 16) }
        val cle = octets.contentHashCode()
        val deja = recents[cle]
        // An FX.25 block ends long after the frame inside it (up to 255 bytes later: 1.7 s at 1200 baud).
        val fenetre = if (origine == OrigineTrame.FX25) 3L * fi * Afsk.BAUD / reglages.baud else fi.toLong()
        if (deja != null && echantillon - deja < fenetre) return
        recents[cle] = echantillon
        if (recents.size > 64) recents.remove(recents.keys.first())
        val s = statistiques
        statistiques = when {
            origine == OrigineTrame.FX25 -> s.copy(fx25 = s.fx25 + 1, octetsRs = s.octetsRs + octetsRs)
            origine == OrigineTrame.IL2P -> s.copy(il2p = s.il2p + 1, octetsRs = s.octetsRs + octetsRs)
            bits == 1 -> s.copy(corrigees1 = s.corrigees1 + 1)
            bits >= 2 -> s.copy(corrigees2 = s.corrigees2 + 1)
            else -> s.copy(ax25 = s.ax25 + 1)
        }
        surOctets?.let { f ->
            if (Ax25.fcsJuste(octets)) runCatching { f(octets.copyOf(octets.size - 2)) }
        }
        val t = Ax25.decode(octets)
        surReception?.let { f -> runCatching { f(Reception(octets, t, origine, bits, octetsRs, crc)) } }
        if (t == null) return
        nombre++
        surTrame(t)
    }
}

/** A Blackman window's tap [k] of [m]. */
private fun blackman(k: Int, m: Int): Double = 0.42 - 0.5 * cos(2 * PI * k / (m - 1)) + 0.08 * cos(4 * PI * k / (m - 1))
