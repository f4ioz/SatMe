/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.hamdrm

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Settings of one HamDRM picture transmission. The defaults are the usual
 * ones on the air (mode B, 2.3 kHz, 16-QAM, high protection, long
 * interleaving, .rs4 container), as the HamDRM programs send them.
 */
data class ReglageEmissionHamDrm(
    val mode: ModeHamDrm = ModeHamDrm.B,
    /** 0 = 2.3 kHz, 1 = 2.5 kHz. */
    val occupation: Int = 0,
    /** 4, 16 or 64. */
    val qam: Int = 16,
    /** 0 = high protection (lower rate), 1 = normal. */
    val protection: Int = 0,
    val entrelacementLong: Boolean = true,
    /** Reed-Solomon container: 0 none, 1 to 4 for .rs1 (K = 224) to .rs4 (K = 128, the strongest). */
    val reedSolomon: Int = 4,
    /** How many times the whole sequence (run-in, body, run-out) is sent. */
    val repetitions: Int = 1,
    /** Output sampling rate, Hz (any; multiples of 12 kHz are synthesised directly). */
    val fe: Int = 48000,
    /** Audio frequency of carrier 0 (the HamDRM "DC"), Hz: 350 like the amateur senders. */
    val dcHz: Double = 350.0,
    /** Highest sample value of the output (1 = full scale); never exceeded, without hard clipping. */
    val niveauCrete: Double = 0.7,
    /**
     * Envelope peak to mean power ratio aimed at, dB, by clipping then filtering
     * back into the band (only the MSC cells take the residue); null: none, the
     * soft limiter alone keeps the peaks under [niveauCrete].
     */
    val ecretageDb: Double? = 8.0,
    /** Silence before and after the signal, s. */
    val silenceS: Double = 0.0,
) {
    init {
        require(occupation in 0..1) { "occupation 0 ou 1" }
        require(qam == 4 || qam == 16 || qam == 64) { "MAQ 4, 16 ou 64" }
        require(protection in 0..1) { "protection 0 ou 1" }
        require(reedSolomon in 0..4) { "Reed-Solomon 0 à 4" }
        require(repetitions in 1..20) { "répétitions 1 à 20" }
        require(fe in 8000..192000) { "fréquence d'échantillonnage $fe" }
        require(dcHz in 100.0..1500.0) { "porteuse 0 à $dcHz Hz" }
        require(niveauCrete > 0 && niveauCrete <= 1.0) { "niveau crête dans ]0, 1]" }
        require(ecretageDb == null || ecretageDb in 4.0..14.0) { "écrêtage de 4 à 14 dB" }
        require(silenceS in 0.0..10.0)
    }

    val msc get() = ReglageMsc(mode, occupation, qam, protection, entrelacementLong)
    val texte get() = msc.texte + (if (reedSolomon > 0) "/rs$reedSolomon" else "") + (if (repetitions > 1) "/x$repetitions" else "")
}

/**
 * HamDRM sender: a file (usually a JPEG or JPEG 2000 picture) and a callsign
 * become the sound to put into the transmitter's audio input, in USB.
 *
 * Written from ETSI ES 201 980 V4.3.1 and the HamDRM differences measured on
 * real recordings by the receiver ([RecepteurHamDrm], reports HAMDRM-LOT1/2):
 * no SDC, a 45-cell FAC of its own carrying the callsign, frequency references
 * at half the standard's frequencies, carrier 0 near 350 Hz. The behaviour of
 * the amateur programs (MOT header parameters, transport id from the name,
 * .rsN containers, segment order with run-in and run-out, one packet per
 * frame) was read in their source to understand it, then written anew here.
 *
 * Chain: file → .rsN container (Reed-Solomon) → MOT header and body segments
 * → MSC data groups (CRC) → packets (CRC) → one packet per 400 ms frame →
 * energy dispersal → multilevel coding, puncturing, bit interleaving → QAM →
 * cell interleaving (short or long) → frame with FAC (callsign), frequency,
 * time and gain references → OFDM (guard interval, edges tapered) → peak
 * control → real sound with carrier 0 at [ReglageEmissionHamDrm.dcHz].
 *
 * The sound is all this object makes: keying the transmitter stays with the
 * caller and its safeguards.
 */
object EmetteurHamDrm {

    /**
     * Prepares the transmission of [fichier] named [nom] (its extension tells
     * the receivers what it is: .jpg, .jp2, .png…) from [indicatif].
     * [segments]: send only these body segments (the answer to a repeat
     * request), null for the whole file. Nothing is synthesised yet: the
     * duration is known before any sound is made.
     */
    fun prepare(
        fichier: ByteArray, nom: String, indicatif: String,
        reglage: ReglageEmissionHamDrm = ReglageEmissionHamDrm(),
        segments: Collection<Int>? = null,
    ): EmissionHamDrm {
        require(fichier.isNotEmpty()) { "fichier vide" }
        val propre = nom.substringAfterLast('/').substringAfterLast('\\').ifBlank { "image.jpg" }
        val point = propre.lastIndexOf('.')
        val base = (if (point > 0) propre.substring(0, point) else propre).take(72)
        val ext = if (point > 0) propre.substring(point + 1).take(3) else "bin"
        val (nomMot, corps) = if (reglage.reedSolomon > 0) {
            val k = FichierRs.k("rs${reglage.reedSolomon}")!!
            "$base.rs${reglage.reedSolomon}" to FichierRs.encode(fichier, ext, k)
        } else "$base.$ext" to fichier
        val msc = MscHamDrm(reglage.msc)
        val taille = msc.octetsParTrame
        require(taille >= 3 + MotEmission.SURCOUT_GROUPE + 16) { "trame trop petite ($taille octets)" }
        // A body segment and its data group fill one packet, which fills one frame.
        val tailleSegment = taille - 3 - MotEmission.SURCOUT_GROUPE
        val nSeg = (corps.size + tailleSegment - 1) / tailleSegment
        require(nSeg <= 0x7FFF) { "fichier trop grand : $nSeg segments" }
        val tid = MotEmission.transportId(nomMot)
        val enTete = MotEmission.enTete(corps.size, nomMot)
        val ordre = MotEmission.ordre(nSeg, reglage.repetitions, segments?.filter { it in 0 until nSeg }?.distinct()?.sorted())
        val paquets = ArrayList<ByteArray>()
        var ciPaquet = 0; var ciEnTete = 0; var ciCorps = 0
        for (o in ordre) {
            val g = if (o < 0) MotEmission.groupe(3, ciEnTete++, tid, 0, true, enTete)
            else MotEmission.groupe(4, ciCorps++, tid, o, o == nSeg - 1,
                corps.copyOfRange(o * tailleSegment, minOf(corps.size, (o + 1) * tailleSegment)))
            for (p in MotEmission.paquets(g, taille, ciPaquet)) { paquets += p; ciPaquet++ }
        }
        return EmissionHamDrm(reglage, msc, nomMot, tid, fichier.size, corps.size, nSeg, tailleSegment, ordre.count { it >= 0 }, paquets, indicatif.trim().take(9))
    }
}

/**
 * One prepared transmission: its figures (known before any sound) and its
 * sound, whole ([son]) or frame by frame ([morceaux], for a sound card).
 */
class EmissionHamDrm internal constructor(
    val reglage: ReglageEmissionHamDrm,
    internal val msc: MscHamDrm,
    /** Name in the MOT header (with .rsN when a container is used). */
    val nomMot: String,
    val transportId: Int,
    val tailleFichier: Int,
    /** Size of what is segmented (the container when there is one). */
    val tailleCorps: Int,
    /** Body segments of the object, and their size. */
    val segmentsCorps: Int,
    val tailleSegment: Int,
    /** Body segments sent in all (run-in and run-out repeats included). */
    val segmentsEnvoyes: Int,
    private val paquets: List<ByteArray>,
    val indicatif: String,
) {
    /** Multiplex frames (one packet each). */
    val tramesMultiplex get() = paquets.size
    /** Transmitted frames: the long interleaving needs four more to carry the last one whole. */
    val trames get() = paquets.size + msc.profondeur - 1
    val octetsParTrame get() = msc.octetsParTrame
    val repetitions get() = reglage.repetitions
    /** Signal duration (frames × 400 ms), silences included. */
    val dureeS get() = trames * 0.4 + 2 * reglage.silenceS
    /** Useful rate of the channel, bytes per second. */
    val debitOctetsS get() = msc.octetsParTrame / 0.4
    /** The figures to show before sending. */
    val resume get() = "%s, %d trames × 0,4 s = %.1f s, %d segment(s) de %d octets, %d répétition(s), %s".format(
        nomMot, trames, dureeS, segmentsCorps, tailleSegment, repetitions, reglage.texte)

    private val modulateur by lazy { ModulateurHamDrm(reglage, msc) }
    private val codees = arrayOfNulls<Pair<FloatArray, FloatArray>>(paquets.size)

    /** The cells of multiplex frame [m]; outside the sequence it wraps round (edges of the long interleaving). */
    internal fun multiplex(m: Int): Pair<FloatArray, FloatArray> {
        val i = Math.floorMod(m, paquets.size)
        return codees[i] ?: msc.code(paquets[i]).also { codees[i] = it }
    }

    /** The bytes of multiplex frame [m] (tests). */
    internal fun paquet(m: Int): ByteArray = paquets[m]

    /** Samples in all. */
    val echantillons: Int get() = modulateur.echantillons(trames)

    /** The whole sound (mono, ±[ReglageEmissionHamDrm.niveauCrete] at most). */
    fun son(): FloatArray {
        val out = FloatArray(echantillons)
        var o = 0
        for (m in morceaux()) { m.copyInto(out, o); o += m.size }
        return out
    }

    /**
     * The sound in pieces, as it would go to a sound card: the leading silence,
     * then one piece per frame, then the tail and the closing silence.
     */
    fun morceaux(): Sequence<FloatArray> = modulateur.morceaux(trames, this)
}

/**
 * The MOT and packet layers on the sending side (ETSI EN 301 234, EN 300 401
 * §5.3.3, ES 201 980 §6.6), with the choices of the HamDRM programs: header
 * with TriggerTime "now", VersionNumber 0 and ContentName; transport id made
 * from the name; data groups with CRC, segment field and transport id; one
 * packet id (0).
 */
internal object MotEmission {

    /** Data group bytes around a segment: header 2, segment field 2, user access 3, segmentation header 2, CRC 2. */
    const val SURCOUT_GROUPE = 11

    /**
     * Transport id the HamDRM programs derive from the name, so that a
     * repeat request finds the same object: a running xor of the characters
     * in the low byte, a running sum mixed with the position in the high byte.
     */
    fun transportId(nom: String): Int {
        val b = nom.toByteArray(Charsets.ISO_8859_1).let { if (it.size > 80) it.copyOf(80) else it }
        var x = 0; var a = 0
        for ((k, c) in b.withIndex()) {
            val v = c.toInt() and 0xFF
            x = x xor v
            a = ((a + v) and 0xFF) xor (k and 0xFF)
        }
        var t = 256 * a + x
        if (t <= 2) t += b.size
        return t
    }

    /** Content type 2 (image) and the subtype by the extension (JFIF 1 also for the containers and JPEG 2000). */
    private fun sousType(nom: String) = when (nom.substringAfterLast('.', "").lowercase()) {
        "gif" -> 0; "bmp" -> 2; "png" -> 3; else -> 1
    }

    /** MOT header: core (body size, header size, type, subtype), TriggerTime now, VersionNumber 0, ContentName. */
    fun enTete(tailleCorps: Int, nom: String): ByteArray {
        val n = nom.toByteArray(Charsets.ISO_8859_1).let { if (it.size > 80) it.copyOf(80) else it }
        val tailleEnTete = 7 + 5 + 2 + 3 + n.size
        val st = sousType(nom)
        val b = java.io.ByteArrayOutputStream()
        b.write(tailleCorps shr 20); b.write(tailleCorps shr 12); b.write(tailleCorps shr 4)
        b.write(((tailleCorps and 0xF) shl 4) or (tailleEnTete shr 9)); b.write(tailleEnTete shr 1)
        b.write(((tailleEnTete and 1) shl 7) or (2 shl 1) or (st shr 8)); b.write(st and 0xFF)
        b.write(0x80 or 0x05); b.write(0); b.write(0); b.write(0); b.write(0)   // TriggerTime: now
        b.write(0x40 or 0x06); b.write(0)                                       // VersionNumber 0
        b.write(0xC0 or 0x0C); b.write(n.size + 1); b.write(0); b.write(n)      // ContentName, Latin
        return b.toByteArray()
    }

    /** An MSC data group: header (CRC, segment, user access; type; continuity [ci]), segment field, transport id, segmentation header, data, CRC. */
    fun groupe(type: Int, ci: Int, transportId: Int, numero: Int, dernier: Boolean, segment: ByteArray): ByteArray {
        val b = java.io.ByteArrayOutputStream()
        b.write(0x40 or 0x20 or 0x10 or type); b.write((ci and 0xF) shl 4)
        b.write((if (dernier) 0x80 else 0) or ((numero shr 8) and 0x7F)); b.write(numero and 0xFF)
        b.write(0x12); b.write((transportId shr 8) and 0xFF); b.write(transportId and 0xFF)
        b.write((segment.size shr 8) and 0x1F); b.write(segment.size and 0xFF)
        b.write(segment)
        val g = b.toByteArray()
        val c = CodageDrm.crc16(g, 0, g.size)
        return g + byteArrayOf((c shr 8).toByte(), c.toByte())
    }

    /**
     * Cuts a data group into packets of [taille] bytes (§6.6.1: header byte,
     * data, CRC-16); a short last packet is padded, its length given (PPI).
     */
    fun paquets(g: ByteArray, taille: Int, ci0: Int): List<ByteArray> {
        val utile = taille - 3
        val n = maxOf(1, (g.size + utile - 1) / utile)
        return (0 until n).map { i ->
            val d = g.copyOfRange(i * utile, minOf(g.size, (i + 1) * utile))
            val p = ByteArray(taille)
            val ppi = d.size < utile
            p[0] = ((if (i == 0) 0x80 else 0) or (if (i == n - 1) 0x40 else 0) or (if (ppi) 0x08 else 0) or ((ci0 + i) and 7)).toByte()
            if (ppi) { p[1] = d.size.toByte(); d.copyInto(p, 2) } else d.copyInto(p, 1)
            val c = CodageDrm.crc16(p, 0, taille - 2)
            p[taille - 2] = (c shr 8).toByte(); p[taille - 1] = c.toByte()
            p
        }
    }

    private const val AMORCE = 24
    private const val FINALE = 10
    private const val RAPPEL = 50
    private const val RAPPEL_PARTIEL = 30

    /**
     * Order of the data groups: −1 the header, n ≥ 0 body segment n. As the
     * amateur programs do: a run-in (header, last segment, first segments,
     * [AMORCE] body groups) so that a receiver that locks late still gets
     * the start, the body with the header and the last segment again every
     * [RAPPEL] segments, a run-out of [FINALE]; all of it [repetitions] times.
     * [seuls]: only those segments in the body (repeat request).
     */
    fun ordre(nSeg: Int, repetitions: Int, seuls: List<Int>?): List<Int> {
        val l = ArrayList<Int>()
        fun tour(longueur: Int) {
            var c = 0
            while (c < longueur) {
                l += -1; l += nSeg - 1; c++
                var i = 0
                while (i < nSeg && c < longueur) { l += i++; c++ }
            }
        }
        repeat(repetitions) {
            tour(AMORCE)
            val corps = seuls ?: (0 until nSeg).toList()
            val pas = if (seuls == null) RAPPEL else RAPPEL_PARTIEL
            for ((c, s) in corps.withIndex()) {
                if (c % pas == 0) { l += -1; l += nSeg - 1 }
                l += s
            }
            tour(FINALE)
        }
        return l
    }
}

/**
 * The OFDM side: frames of cells (pilots, FAC, MSC), peak control, synthesis
 * at the output rate with tapered symbol edges, soft limiter.
 */
internal class ModulateurHamDrm(val reglage: ReglageEmissionHamDrm, val msc: MscHamDrm) {
    private val mode = reglage.mode
    private val kr = TablesHamDrm.porteuses(mode, reglage.occupation)
    private val nK = kr.last + 1
    private val facIdx = TablesHamDrm.cellulesFac(mode).withIndex().associate { (i, sk) -> sk to i }
    private val tu = mode.tu; private val tg = mode.tg

    /** Synthesis rate: the output rate if it is a multiple of 12 kHz, else 48 kHz then resampled. */
    private val feSynth = if (reglage.fe % TablesHamDrm.FE == 0) reglage.fe else 48000
    private val r = feSynth / TablesHamDrm.FE
    private val ts = tu + tg
    /** Tapered overlap between symbols (12 kHz samples), at the start of the guard: the receivers' window sits after it. */
    private val w = tg / 4
    private val fenetre = DoubleArray(w) { 0.5 - 0.5 * cos(PI * (it + 0.5) / w) }

    // e^{j2πn/tu}: synthesis and peak control at 12 kHz.
    private val cosT = DoubleArray(tu) { cos(2 * PI * it / tu) }
    private val sinT = DoubleArray(tu) { sin(2 * PI * it / tu) }

    /** Kind of each cell of a frame: 0 MSC, 1 pilot or FAC (kept exactly), −1 unused. */
    private val fixe = Array(TablesHamDrm.SYMBOLES) { IntArray(nK) { -1 } }
    private val carte = HashMap<Pair<Int, Int>, Int>()

    init {
        for ((i, sk) in msc.cellules.withIndex()) carte[sk] = i
        for (s in 0 until TablesHamDrm.SYMBOLES) for (k in kr) if (k != 0) fixe[s][k] = if ((s to k) in carte) 0 else 1
    }

    /** Mean power of a symbol (Σ|X_k|²) of a typical frame: the scale of everything after. */
    private val p0: Double by lazy {
        val (re, im) = grille(0, null)
        var p = 0.0
        for (s in 0 until TablesHamDrm.SYMBOLES) for (k in kr) p += re[s][k] * re[s][k] + im[s][k] * im[s][k]
        p / TablesHamDrm.SYMBOLES
    }
    private val seuil get() = sqrt(p0) * 10.0.pow((reglage.ecretageDb ?: 0.0) / 20)
    /** Output gain: the envelope after peak control lands just under the knee of the limiter. */
    private val gain: Double by lazy {
        val pic = if (reglage.ecretageDb != null) seuil * 10.0.pow(0.5 / 20) else sqrt(p0) * 10.0.pow(10.0 / 20)
        reglage.niveauCrete * GENOU / pic
    }

    fun echantillons(trames: Int): Int {
        val signal = (trames * TablesHamDrm.SYMBOLES * ts + w) * r
        val n = if (feSynth == reglage.fe) signal.toLong() else signal.toLong() * reglage.fe / feSynth
        return (n + 2 * silence()).toInt()
    }

    private fun silence() = (reglage.silenceS * reglage.fe).toInt()

    /** Cells of transmitted frame [n] (re, im by symbol and carrier). */
    fun grille(n: Int, e: EmissionHamDrm?): Pair<Array<DoubleArray>, Array<DoubleArray>> {
        val re = Array(TablesHamDrm.SYMBOLES) { DoubleArray(nK) }
        val im = Array(TablesHamDrm.SYMBOLES) { DoubleArray(nK) }
        val z = if (e != null) msc.entrelace(n) { e.multiplex(it) } else null
        val fac = FacHamDrm.cellules(FacHamDrm.avecCrc(FacHamDrm.donneesEmission(n, reglage.msc, e?.indicatif ?: "")))
        val a = 1 / sqrt(2.0)
        for (s in 0 until TablesHamDrm.SYMBOLES) for (k in kr) {
            if (k == 0) continue
            val pf = mode.phaseFreq(k)
            val pt = if (s == 0) TablesHamDrm.phaseTemps(mode, k) else -1
            fun pilote(amp: Double, ph: Int) { val th = 2 * PI * ph / 1024; re[s][k] = amp * cos(th); im[s][k] = amp * sin(th) }
            when {
                pf >= 0 -> pilote(sqrt(2.0), pf)
                pt >= 0 -> pilote(sqrt(2.0), pt)
                mode.estGain(s, k, kr.first, kr.last) -> pilote(TablesHamDrm.amplitudeGain(mode, kr, k), mode.phaseGain(s, k))
                else -> {
                    val f = facIdx[s to k]
                    if (f != null) { re[s][k] = fac[2 * f] * a; im[s][k] = fac[2 * f + 1] * a }
                    else {
                        val i = carte[s to k]
                        if (i != null && z != null) { re[s][k] = z.first[i].toDouble(); im[s][k] = z.second[i].toDouble() }
                        else if (i != null) { re[s][k] = a; im[s][k] = a }   // typical power only (scale)
                    }
                }
            }
        }
        return re to im
    }

    /**
     * Peak control of one symbol: clip the envelope at the threshold, go back
     * to the carriers (what falls outside the band is dropped: the filtering),
     * keep the new values on the MSC cells only; twice.
     */
    private fun ecrete(s: Int, re: DoubleArray, im: DoubleArray) {
        val a = seuil
        val xr = DoubleArray(tu); val xi = DoubleArray(tu)
        repeat(ITERATIONS_ECRETAGE) {
            var trop = false
            for (n in 0 until tu) {
                var sr = 0.0; var si = 0.0
                for (k in kr) {
                    if (re[k] == 0.0 && im[k] == 0.0) continue
                    val j = (k * n) % tu
                    sr += re[k] * cosT[j] - im[k] * sinT[j]; si += re[k] * sinT[j] + im[k] * cosT[j]
                }
                val m = sqrt(sr * sr + si * si)
                if (m > a) { sr *= a / m; si *= a / m; trop = true }
                xr[n] = sr; xi[n] = si
            }
            if (!trop) return
            for (k in kr) {
                if (fixe[s][k] != 0) continue
                var sr = 0.0; var si = 0.0
                for (n in 0 until tu) {
                    val j = (k * n) % tu
                    sr += xr[n] * cosT[j] + xi[n] * sinT[j]; si += xi[n] * cosT[j] - xr[n] * sinT[j]
                }
                re[k] = sr / tu; im[k] = si / tu
            }
        }
    }

    fun morceaux(trames: Int, e: EmissionHamDrm): Sequence<FloatArray> = sequence {
        val sil = silence()
        val brut = if (feSynth == reglage.fe) null else Reechantillonneur(feSynth, reglage.fe)
        val sortie = Sortie()
        if (sil > 0) yield(FloatArray(sil))
        val qr = DoubleArray(w); val qi = DoubleArray(w)
        for (t in 0 until trames) {
            val (re, im) = grille(t, e)
            if (reglage.ecretageDb != null) for (s in 0 until TablesHamDrm.SYMBOLES) ecrete(s, re[s], im[s])
            val n = TablesHamDrm.SYMBOLES * ts + w
            val xr = DoubleArray(n); val xi = DoubleArray(n)
            for (s in 0 until TablesHamDrm.SYMBOLES) symbole(re[s], im[s], xr, xi, s * ts)
            for (i in 0 until w) { xr[i] += qr[i]; xi[i] += qi[i] }
            xr.copyInto(qr, 0, n - w, n); xi.copyInto(qi, 0, n - w, n)
            val m = sortie.pousse(xr, xi, n - w)
            yield(brut?.pousse(m) ?: m)
        }
        val fin = sortie.pousse(qr, qi, w) + sortie.termine()
        yield(brut?.let { it.pousse(fin) + it.termine() } ?: fin)
        if (sil > 0) yield(FloatArray(sil))
    }.let { seq -> ajuste(seq, echantillons(trames)) }

    /** Makes the pieces add up to exactly [total] samples (the resampler's rounding). */
    private fun ajuste(seq: Sequence<FloatArray>, total: Int): Sequence<FloatArray> = sequence {
        var n = 0
        val liste = seq.iterator()
        while (liste.hasNext()) {
            val m = liste.next()
            val garde = minOf(m.size, total - n)
            if (garde > 0) { yield(if (garde == m.size) m else m.copyOf(garde)); n += garde }
        }
        if (n < total) yield(FloatArray(total - n))
    }

    /**
     * One symbol as complex baseband at 12 kHz into [xr]/[xi] from [o]:
     * guard + useful part + [w] samples more, the first and last [w] tapered
     * (they overlap the neighbours).
     */
    private fun symbole(re: DoubleArray, im: DoubleArray, xr: DoubleArray, xi: DoubleArray, o: Int) {
        val ks = kr.filter { re[it] != 0.0 || im[it] != 0.0 }
        for (n in 0 until ts + w) {
            var ur = 0.0; var ui = 0.0
            val t = Math.floorMod(n - tg, tu)
            for (k in ks) {
                val idx = (k * t) % tu
                val c = cosT[idx]; val sn = sinT[idx]
                ur += re[k] * c - im[k] * sn; ui += re[k] * sn + im[k] * c
            }
            val f = if (n < w) fenetre[n] else if (n >= ts) fenetre[w - 1 - (n - ts)] else 1.0
            xr[o + n] += ur * f; xi[o + n] += ui * f
        }
    }

    /**
     * From the 12 kHz complex baseband to the real output at the synthesis
     * rate, as a stream: band filter (complex FIR centred on the occupied
     * carriers: the edges of the symbols spill no further), interpolation by
     * r, mixing up to carrier 0 at dcHz, gain, soft limiter. The delay of the
     * two filters is taken out: the output lines up with the input.
     */
    private inner class Sortie {
        private val ecart = mode.ecart
        private val bandeFiltre: Pair<DoubleArray, DoubleArray> = run {
            val l = LONGUEUR_FILTRE
            val centre = (kr.first + kr.last) / 2.0 * ecart
            val demi = (kr.last - kr.first) / 2.0 * ecart + MARGE_FILTRE_HZ
            val fc = demi / TablesHamDrm.FE
            val hr = DoubleArray(l); val hi = DoubleArray(l)
            for (i in 0 until l) {
                val d = i - (l - 1) / 2.0
                val x = 2 * fc * d
                val sinc = if (abs(x) < 1e-12) 1.0 else sin(PI * x) / (PI * x)
                val bl = 0.42 - 0.5 * cos(2 * PI * i / (l - 1)) + 0.08 * cos(4 * PI * i / (l - 1))
                val v = 2 * fc * sinc * bl
                val ph = 2 * PI * centre * d / TablesHamDrm.FE
                hr[i] = v * cos(ph); hi[i] = v * sin(ph)
            }
            hr to hi
        }
        private val l = LONGUEUR_FILTRE
        private val br = DoubleArray(l); private val bi = DoubleArray(l)
        private var pos = 0
        // Interpolator by r: prototype low-pass at the synthesis rate, 2·DEMI_INTERP taps per phase.
        private val hInterp: DoubleArray = DoubleArray(2 * DEMI_INTERP * r + 1) { i ->
            val d = (i - DEMI_INTERP * r).toDouble() / r
            val fc = 4500.0 / TablesHamDrm.FE
            val x = 2 * fc * d
            val sinc = if (abs(x) < 1e-12) 1.0 else sin(PI * x) / (PI * x)
            val u = i.toDouble() / (2 * DEMI_INTERP * r)
            2 * fc * sinc * (0.42 - 0.5 * cos(2 * PI * u) + 0.08 * cos(4 * PI * u))
        }
        private val ir = DoubleArray(2 * DEMI_INTERP + 1); private val ii = DoubleArray(2 * DEMI_INTERP + 1)
        /** 12 kHz samples still to drop at the start (the two filters' delay). */
        private var aJeter = (l - 1) / 2 + DEMI_INTERP
        private var nAbs = 0L
        private val pas = reglage.dcHz / feSynth

        fun pousse(xr: DoubleArray, xi: DoubleArray, n: Int): FloatArray {
            val out = FloatArray(n * r)
            var o = 0
            for (j in 0 until n) o = un(xr[j], xi[j], out, o)
            val res = if (o == out.size) out else out.copyOf(o)
            limite(res)
            return res
        }

        /** The filters' delay worth of zeros: the end of the signal comes out. */
        fun termine(): FloatArray {
            val n = (l - 1) / 2 + DEMI_INTERP
            return pousse(DoubleArray(n), DoubleArray(n), n)
        }

        private fun un(x: Double, y: Double, out: FloatArray, o0: Int): Int {
            var o = o0
            br[pos] = x; bi[pos] = y
            pos = (pos + 1) % l
            var fr = 0.0; var fi = 0.0
            val (hr, hi) = bandeFiltre
            for (j in 0 until l) {
                val idx = (pos + j) % l   // oldest first
                val a = br[idx]; val b = bi[idx]
                val c = hr[l - 1 - j]; val d = hi[l - 1 - j]
                fr += a * c - b * d; fi += a * d + b * c
            }
            // Interpolation: shift the band-filtered sample in, then r outputs.
            ir.copyInto(ir, 0, 1, ir.size); ii.copyInto(ii, 0, 1, ii.size)
            ir[ir.size - 1] = fr; ii[ii.size - 1] = fi
            for (p in 0 until r) {
                if (aJeter > 0) continue
                var ur = 0.0; var ui = 0.0
                // Output at time (newest − DEMI_INTERP) + p/r.
                for (q in ir.indices) {
                    val hIdx = (ir.size - 1 - q) * r + p
                    if (hIdx < 0 || hIdx >= hInterp.size) continue
                    ur += ir[q] * hInterp[hIdx]; ui += ii[q] * hInterp[hIdx]
                }
                val ph = 2 * PI * frac(pas * nAbs)
                out[o++] = ((ur * cos(ph) - ui * sin(ph)) * gain).toFloat()
                nAbs++
            }
            if (aJeter > 0) aJeter--
            return o
        }
    }

    private fun frac(x: Double) = x - floor(x)

    /** Soft limiter: unchanged up to the knee, then a tanh bend that never reaches [niveauCrete]. */
    private fun limite(x: FloatArray) {
        val l = reglage.niveauCrete; val g = l * GENOU
        for (i in x.indices) {
            val v = abs(x[i].toDouble())
            if (v <= g) continue
            val y = g + (l - g) * tanh((v - g) / (l - g))
            x[i] = (if (x[i] < 0) -y else y).toFloat()
        }
    }

    companion object {
        const val GENOU = 0.9
        const val ITERATIONS_ECRETAGE = 2
        /** Band filter: 241 taps at 12 kHz (20 ms), cut-off this far beyond the edge carriers. */
        const val LONGUEUR_FILTRE = 241
        const val MARGE_FILTRE_HZ = 110.0
        /** Interpolator: taps per side, in 12 kHz samples. */
        const val DEMI_INTERP = 12
    }
}

/**
 * Rate change by windowed sinc (Blackman, ±[DEMI] input samples), for the
 * output rates that are not multiples of 12 kHz (44.1 kHz…). Works on a
 * stream: [pousse] the pieces, [termine] at the end.
 */
internal class Reechantillonneur(private val feIn: Int, private val feOut: Int) {
    private val ratio = feIn.toDouble() / feOut
    /** Cut-off well above the HamDRM band, well under both Nyquist frequencies. */
    private val fc = minOf(feIn, feOut) * 0.4 / feIn
    private val tampon = ArrayList<Float>()
    private var base = 0L       // input index of tampon[0]
    private var sortie = 0L     // next output index
    private var total = 0L      // input samples received

    fun pousse(x: FloatArray): FloatArray {
        for (v in x) tampon += v
        total += x.size
        return produit(false)
    }

    fun termine(): FloatArray = produit(true)

    private fun produit(fin: Boolean): FloatArray {
        val res = ArrayList<Float>()
        while (true) {
            val p = sortie * ratio
            val c = floor(p).toLong()
            if (!fin && c + DEMI >= total) break
            if (fin && p >= total) break
            var acc = 0.0
            for (j in c - DEMI + 1..c + DEMI) {
                if (j < 0 || j >= total) continue
                val d = p - j
                val x = 2 * fc * d
                val sinc = if (abs(x) < 1e-12) 1.0 else sin(PI * x) / (PI * x)
                val u = (d + DEMI) / (2.0 * DEMI)
                val bl = if (u <= 0 || u >= 1) 0.0 else 0.42 - 0.5 * cos(2 * PI * u) + 0.08 * cos(4 * PI * u)
                acc += tampon[(j - base).toInt()] * 2 * fc * sinc * bl
            }
            res += acc.toFloat()
            sortie++
        }
        // Drop what no output needs any more.
        val garde = floor(sortie * ratio).toLong() - DEMI - 1
        if (garde > base) {
            val n = (garde - base).toInt().coerceAtMost(tampon.size)
            tampon.subList(0, n).clear(); base += n
        }
        return res.toFloatArray()
    }

    companion object { const val DEMI = 24 }
}
