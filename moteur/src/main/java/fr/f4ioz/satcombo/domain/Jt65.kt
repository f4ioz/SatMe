/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * **JT65**, the weak-signal mode of Earth-Moon-Earth work, written from its published specification (K1JT, « The JT65
 * Communications Protocol ») and checked against the three worked examples of that paper (message, packed symbols and
 * the 63 channel symbols): the message packed into 72 bits (two callsigns of 28 bits and a locator or report of 16),
 * the Reed-Solomon code RS(63,12) over GF(64) (primitive polynomial x⁶+x+1, 51 roots α¹⁰ to α⁶⁰, the 51 parity symbols
 * first), a 9-row by 7-column interleaver, a Gray code, and 65-tone FSK: 126 intervals of 4096/11025 s, the sync tone
 * at 1270.5 Hz wherever the pseudo-random vector has a one, the 63 data tones at 1270.5 + 2.6917·(N+2)·m Hz between
 * (m = 1, 2, 4 for sub-modes A, B, C), a transmission starting one second into the UTC minute.
 *
 * Reception: the sync vector is searched in time and frequency, each of the 63 data symbols is measured on its 64 tones,
 * and the Reed-Solomon decoder works on the hard decisions with the least reliable symbols declared erased (errors and
 * erasures, Berlekamp-Massey and Forney). That is less sensitive than the soft-decision decoder of WSJT-X (a few dB):
 * the signals decoded here are the readable ones, not the ones at the very bottom of the noise.
 */
object Jt65 {
    const val SYMBOLES = 126
    const val SYNC_HZ = 1270.5
    const val ECART_HZ = 2.6917
    /** One interval, seconds (4096 samples at 11025 Hz). */
    const val DUREE_SYMBOLE_S = 4096.0 / 11025.0
    /** Nominal start of a transmission, seconds after the start of the UTC minute. */
    const val DEBUT_S = 1.0
    const val NBASE = 262_177_560
    const val NGBASE = 32_400

    /** The pseudo-random synchronisation vector (one per interval), from the specification. */
    val SYNC: IntArray = intArrayOf(
        1, 0, 0, 1, 1, 0, 0, 0, 1, 1, 1, 1, 1, 1, 0, 1, 0, 1, 0, 0, 0, 1, 0, 1, 1, 0, 0, 1, 0, 0,
        0, 1, 1, 1, 0, 0, 1, 1, 1, 1, 0, 1, 1, 0, 1, 1, 1, 1, 0, 0, 0, 1, 1, 0, 1, 0, 1, 0, 1, 1,
        0, 0, 1, 1, 0, 1, 0, 1, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 1, 1, 0, 0, 0, 0, 0, 0, 0, 1, 1,
        0, 1, 0, 0, 1, 0, 1, 1, 0, 1, 0, 1, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 1, 1,
        1, 1, 1, 1, 1, 1)

    // ------------------------------------------------------------------- GF(64)

    private val EXP = IntArray(126)
    private val LOG = IntArray(64)
    init {
        var x = 1
        for (i in 0 until 63) { EXP[i] = x; LOG[x] = i; x = x shl 1; if (x and 64 != 0) x = x xor 0x43 }
        for (i in 63 until 126) EXP[i] = EXP[i - 63]
    }
    private fun mul(a: Int, b: Int) = if (a == 0 || b == 0) 0 else EXP[LOG[a] + LOG[b]]
    private fun inv(a: Int) = EXP[(63 - LOG[a]) % 63]
    private fun puissance(i: Int) = EXP[((i % 63) + 63) % 63]

    /** The first root of the generator: the roots are α^(FCR) … α^(FCR+50). */
    private const val FCR = 10
    private const val RACINES = 51

    private val GENERATEUR: IntArray = run {
        var g = intArrayOf(1)                    // low degree first
        for (i in 0 until RACINES) {
            val r = puissance(FCR + i)
            val ng = IntArray(g.size + 1)
            for ((j, c) in g.withIndex()) { ng[j] = ng[j] xor mul(c, r); ng[j + 1] = ng[j + 1] xor c }
            g = ng
        }
        g
    }

    /** The 63 transmitted symbols of 12 data symbols: the 51 parity symbols first, then the data. */
    fun rsEncode(d: IntArray): IntArray {
        require(d.size == 12)
        val rem = IntArray(RACINES)
        for (s in d) {
            val fb = s xor rem[RACINES - 1]
            for (k in RACINES - 1 downTo 1) rem[k] = rem[k - 1] xor mul(fb, GENERATEUR[k])
            rem[0] = mul(fb, GENERATEUR[0])
        }
        return IntArray(63) { if (it < RACINES) rem[RACINES - 1 - it] else d[it - RACINES] }
    }

    private fun syndromes(r: IntArray): IntArray = IntArray(RACINES) { j ->
        var s = 0
        for (i in 0 until 63) if (r[i] != 0) s = s xor mul(r[i], puissance((FCR + j) * (62 - i)))
        s
    }

    /**
     * The codeword nearest [recu] (63 symbols as transmitted) with the symbols at [effaces] taken as unknown, or null.
     * Errors and erasures: 2·errors + erasures must stay within 51.
     */
    fun rsDecode(recu: IntArray, effaces: Set<Int> = emptySet()): IntArray? {
        val r = recu.copyOf()
        for (e in effaces) r[e] = 0
        val rho = effaces.size
        if (rho > RACINES) return null
        val s = syndromes(r)
        if (s.all { it == 0 }) return r
        // The erasure locator and the modified syndromes.
        var gam = intArrayOf(1)
        for (e in effaces) gam = polyMul(gam, intArrayOf(1, puissance(62 - e)))
        val xi = polyMul(s, gam).copyOf(RACINES)
        // Berlekamp-Massey on the modified syndromes from rho on.
        val t = IntArray(RACINES - rho) { xi[rho + it] }
        var lam = intArrayOf(1)
        var b = intArrayOf(1)
        var l = 0
        var m = 1
        var bd = 1
        for (n in t.indices) {
            var d = t[n]
            for (i in 1..l) if (i < lam.size && n - i >= 0) d = d xor mul(lam[i], t[n - i])
            if (d == 0) { m++; continue }
            val corr = polyShift(polyScale(b, mul(d, inv(bd))), m)
            val nouveau = polyAdd(lam, corr)
            if (2 * l <= n) { b = lam; bd = d; l = n + 1 - l; m = 1 } else m++
            lam = nouveau
        }
        if (2 * l + rho > RACINES) return null
        val psi = polyMul(lam, gam)
        // Where Ψ vanishes: the positions in error or erased.
        val positions = ArrayList<Int>()
        for (i in 0 until 63) {
            val xinv = puissance(-(62 - i))
            var v = 0
            for ((k, c) in psi.withIndex()) if (c != 0) v = v xor mul(c, puissance(LOG[xinv] * k))
            if (v == 0) positions += i
        }
        val degre = psi.indexOfLast { it != 0 }
        if (positions.size != degre) return null
        // Forney.
        val omega = polyMul(s, psi).copyOf(RACINES)
        for (i in positions) {
            val x = puissance(62 - i)
            val xinv = inv(x)
            var num = 0
            for ((k, c) in omega.withIndex()) if (c != 0) num = num xor mul(c, puissance(LOG[xinv] * k))
            var den = 0
            var k = 1
            while (k < psi.size) { if (psi[k] != 0) den = den xor mul(psi[k], puissance(LOG[xinv] * (k - 1))); k += 2 }
            if (den == 0) return null
            val grandeur = mul(mul(num, puissance(LOG[x] * (1 - FCR))), inv(den))
            r[i] = r[i] xor grandeur
        }
        return if (syndromes(r).all { it == 0 }) r else null
    }

    private fun polyMul(a: IntArray, b: IntArray): IntArray {
        val o = IntArray(a.size + b.size - 1)
        for (i in a.indices) if (a[i] != 0) for (j in b.indices) o[i + j] = o[i + j] xor mul(a[i], b[j])
        return o
    }
    private fun polyAdd(a: IntArray, b: IntArray): IntArray { val o = IntArray(maxOf(a.size, b.size)); for (i in a.indices) o[i] = a[i]; for (i in b.indices) o[i] = o[i] xor b[i]; return o }
    private fun polyScale(a: IntArray, k: Int): IntArray = IntArray(a.size) { mul(a[it], k) }
    private fun polyShift(a: IntArray, k: Int): IntArray = IntArray(a.size + k) { if (it < k) 0 else a[it - k] }

    // ------------------------------------------------------------------- message packing

    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ "

    /** A standard callsign as an integer below [NBASE], or null when it is not one (a prefix or suffix form, too long…). */
    fun packIndicatif(brut: String): Int? {
        var c = brut.trim().uppercase()
        if (c.isEmpty() || c.length > 6 || c.any { it !in ALPHABET || it == ' ' }) return null
        // The digit must be the third character: a one-letter prefix is shifted right by a space.
        if (c.length < 3 || !c[2].isDigit()) { if (c.length >= 2 && c[1].isDigit()) c = " $c" else return null }
        c = c.padEnd(6)
        if (!c[2].isDigit()) return null
        fun lettre(ch: Char): Int? = when { ch == ' ' -> 26; ch in 'A'..'Z' -> ch - 'A'; else -> null }
        val n1 = ALPHABET.indexOf(c[0]); val n2 = ALPHABET.indexOf(c[1])
        if (n2 > 35) return null
        val l4 = lettre(c[3]) ?: return null; val l5 = lettre(c[4]) ?: return null; val l6 = lettre(c[5]) ?: return null
        return ((((n1 * 36 + n2) * 10 + (c[2] - '0')) * 27 + l4) * 27 + l5) * 27 + l6
    }

    fun unpackIndicatif(nc: Int): String? {
        if (nc < 0 || nc >= NBASE) return null
        var n = nc
        val n6 = n % 27; n /= 27; val n5 = n % 27; n /= 27; val n4 = n % 27; n /= 27
        val n3 = n % 10; n /= 10; val n2 = n % 36; n /= 36; val n1 = n
        if (n1 > 36) return null
        fun l(k: Int) = if (k == 26) ' ' else 'A' + k
        return ("" + ALPHABET[n1] + ALPHABET[n2] + ('0' + n3) + l(n4) + l(n5) + l(n6)).trim()
    }

    /** A 4-character locator as an integer below [NGBASE], or null. */
    fun packLocator(g: String): Int? {
        val s = g.trim().uppercase()
        if (s.length != 4 || s[0] !in 'A'..'R' || s[1] !in 'A'..'R' || !s[2].isDigit() || !s[3].isDigit()) return null
        return (179 - 10 * (s[0] - 'A') - (s[2] - '0')) * 180 + 10 * (s[1] - 'A') + (s[3] - '0')
    }

    fun unpackLocator(ng: Int): String? {
        if (ng < 0 || ng >= NGBASE) return null
        val i = ng / 180; val j = ng % 180
        val a = 179 - i
        if (a < 0 || a > 179 || j > 179) return null
        return "" + ('A' + a / 10) + ('A' + j / 10) + ('0' + a % 10) + ('0' + j % 10)
    }

    /** The 12 six-bit symbols of a standard message (« CQ K1ABC FN42 », « K1ABC G3LTF -12 », « … RRR »), or null. */
    fun pack(message: String): IntArray? {
        val mots = message.trim().uppercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (mots.size !in 2..4) return null
        var i = 0
        val nc1: Int
        if (mots[0] == "CQ" && mots.size >= 3 && mots[1].length == 3 && mots[1].all { it.isDigit() }) { nc1 = NBASE + 3 + mots[1].toInt(); i = 2 }
        else if (mots[0] == "CQ") { nc1 = NBASE + 1; i = 1 }
        else if (mots[0] == "QRZ") { nc1 = NBASE + 2; i = 1 }
        else { nc1 = packIndicatif(mots[0]) ?: return null; i = 1 }
        val nc2 = packIndicatif(mots.getOrNull(i) ?: return null) ?: return null
        val fin = mots.getOrNull(i + 1)
        if (mots.size > i + 2) return null
        val ng = when {
            fin == null -> NGBASE + 1
            fin == "RO" -> NGBASE + 62
            fin == "RRR" -> NGBASE + 63
            fin == "73" -> NGBASE + 64
            Regex("-\\d\\d").matches(fin) && fin.substring(1).toInt() in 1..30 -> NGBASE + 1 + fin.substring(1).toInt()
            Regex("R-\\d\\d").matches(fin) && fin.substring(2).toInt() in 1..30 -> NGBASE + 31 + fin.substring(2).toInt()
            else -> packLocator(fin) ?: return null
        }
        return intArrayOf((nc1 shr 22) and 63, (nc1 shr 16) and 63, (nc1 shr 10) and 63, (nc1 shr 4) and 63,
            ((nc1 and 15) shl 2) or ((nc2 shr 26) and 3), (nc2 shr 20) and 63, (nc2 shr 14) and 63, (nc2 shr 8) and 63, (nc2 shr 2) and 63,
            ((nc2 and 3) shl 4) or ((ng shr 12) and 15), (ng shr 6) and 63, ng and 63)
    }

    /** The text of 12 packed symbols, or null for what is not handled (free text, prefixed callsigns). */
    fun unpack(d: IntArray): String? {
        if (d.size != 12) return null
        val nc1 = (d[0] shl 22) or (d[1] shl 16) or (d[2] shl 10) or (d[3] shl 4) or (d[4] shr 2)
        val nc2 = ((d[4] and 3) shl 26) or (d[5] shl 20) or (d[6] shl 14) or (d[7] shl 8) or (d[8] shl 2) or (d[9] shr 4)
        val ng = ((d[9] and 15) shl 12) or (d[10] shl 6) or d[11]
        if (ng >= 32768) return null
        val a = when {
            nc1 == NBASE + 1 -> "CQ"
            nc1 == NBASE + 2 -> "QRZ"
            nc1 in NBASE + 3..NBASE + 1002 -> "CQ " + (nc1 - NBASE - 3).toString().padStart(3, '0')
            else -> unpackIndicatif(nc1) ?: return null
        }
        val b = unpackIndicatif(nc2) ?: return null
        val c = when {
            ng < NGBASE -> unpackLocator(ng) ?: return null
            ng == NGBASE + 1 -> ""
            ng in NGBASE + 2..NGBASE + 31 -> "-" + (ng - NGBASE - 1).toString().padStart(2, '0')
            ng in NGBASE + 32..NGBASE + 61 -> "R-" + (ng - NGBASE - 31).toString().padStart(2, '0')
            ng == NGBASE + 62 -> "RO"
            ng == NGBASE + 63 -> "RRR"
            ng == NGBASE + 64 -> "73"
            else -> return null
        }
        return "$a $b $c".trim()
    }

    // ------------------------------------------------------------------- channel symbols and waveform

    /** The 63 channel symbols of [message]: Reed-Solomon, interleaved (written by rows of a 9 × 7 matrix, read by columns), Gray coded. */
    fun symboles(message: String): IntArray? {
        val d = pack(message) ?: return null
        val cw = rsEncode(d)
        val sortie = IntArray(63)
        for (p in 0 until 63) { val r = p / 7; val c = p % 7; sortie[c * 9 + r] = cw[p] }
        return IntArray(63) { sortie[it] xor (sortie[it] shr 1) }
    }

    /** The reverse: channel symbols (63 values 0..63) back to the transmitted codeword order. */
    private fun deSymboles(canal: IntArray): IntArray {
        val u = IntArray(63) { var n = canal[it]; var s = n shr 1; while (s != 0) { n = n xor s; s = s shr 1 }; n }
        val cw = IntArray(63)
        for (p in 0 until 63) { val r = p / 7; val c = p % 7; cw[p] = u[c * 9 + r] }
        return cw
    }

    /** The audio of [message]: sync tone at [syncHz], sub-mode [m], [rate] Hz, starting at t = 0 (add [DEBUT_S] of silence yourself). */
    fun onde(message: String, syncHz: Double = SYNC_HZ, m: Int = 1, rate: Int = 12_000, amplitude: Double = 0.5, ooo: Boolean = false): FloatArray? {
        val canal = symboles(message) ?: return null
        // « OOO »: the same message with the sync and data positions swapped.
        val sync = if (ooo) IntArray(SYMBOLES) { 1 - SYNC[it] } else SYNC
        val parSymbole = DUREE_SYMBOLE_S * rate
        val n = (SYMBOLES * parSymbole).roundToInt()
        val out = FloatArray(n)
        var phase = 0.0
        var k = 0
        for (i in 0 until SYMBOLES) {
            val f = if (sync[i] == 1) syncHz else syncHz + ECART_HZ * (canal[k] + 2) * m
            if (sync[i] == 0) k++
            val a = (i * parSymbole).roundToInt(); val b = (((i + 1) * parSymbole).roundToInt()).coerceAtMost(n)
            val w = 2 * PI * f / rate
            for (j in a until b) { out[j] = (amplitude * sin(phase)).toFloat(); phase += w; if (phase > 2 * PI) phase -= 2 * PI }
        }
        return out
    }

    /** The shorthand messages: two alternating tones, no sync vector, started at any time. */
    val COURTS = mapOf("RO" to 2, "RRR" to 3, "73" to 4)

    /** Seconds one shorthand tone lasts (16384 samples at 11025 Hz). */
    const val DUREE_COURT_S = 16384.0 / 11025.0

    /** The audio of a shorthand message ([court]: RO, RRR or 73): [syncHz] and the tone 26.917·n·m Hz above it, alternating, about 46.8 s. */
    fun ondeCourte(court: String, syncHz: Double = SYNC_HZ, m: Int = 1, rate: Int = 12_000, amplitude: Double = 0.5): FloatArray? {
        val n = COURTS[court.uppercase()] ?: return null
        val total = (SYMBOLES * DUREE_SYMBOLE_S * rate).roundToInt()
        val out = FloatArray(total)
        val parTon = DUREE_COURT_S * rate
        var phase = 0.0
        for (j in 0 until total) {
            val haut = ((j / parTon).toInt() % 2) == 1
            val f = if (haut) syncHz + 26.917 * n * m else syncHz
            out[j] = (amplitude * sin(phase)).toFloat()
            phase += 2 * PI * f / rate; if (phase > 2 * PI) phase -= 2 * PI
        }
        return out
    }

    // ------------------------------------------------------------------- reception

    /** A message read: [dtS] its start against the nominal one second into the minute, [dfHz] its sync tone against 1270.5 Hz. */
    data class Decode(val texte: String, val dtS: Double, val dfHz: Double, val snrDb: Double)

    /** The energy of the tone [hz] over [n] samples from [debut], a direct Fourier sum. */
    private fun energie(x: FloatArray, debut: Int, n: Int, hz: Double, rate: Int): Double {
        if (debut < 0 || debut + n > x.size) return 0.0
        val w = 2 * PI * hz / rate
        val c = 2 * cos(w)
        var s1 = 0.0; var s2 = 0.0
        for (i in 0 until n) { val s = x[debut + i] + c * s1 - s2; s2 = s1; s1 = s }
        return s1 * s1 + s2 * s2 - c * s1 * s2
    }

    /**
     * The messages found in one minute of audio [x] ([rate] Hz, the start of the array being the start of the UTC minute).
     * [dfMax]: how far from 1270.5 Hz the sync tone is looked for. Nothing is returned for noise.
     *
     * The search: one FFT of each quarter-symbol step (the spectrum of a window one symbol long), then the sync vector's
     * correlation at every time and frequency offset by table lookups; the best few offsets are refined, their 63 symbols
     * measured and read ([lisSymboles]).
     */
    fun decode(x: FloatArray, rate: Int = 12_000, m: Int = 1, dfMax: Double = 250.0, maxMessages: Int = 6): List<Decode> =
        decodeDetaille(x, rate, m, dfMax, maxMessages).decodes

    /** A sync candidate that did not decode: its measured energies (63 symbols × 64 tones), to be added to the next minutes'. */
    class Candidat(val dfHz: Double, val dtS: Double, val en: Array<DoubleArray>, val inverse: Boolean)

    class Resultat(val decodes: List<Decode>, val echecs: List<Candidat>)

    /**
     * Like [decode], and keeps the candidates that failed. [candidats]: messages worth looking for (the callsigns heard, worked, asked
     * for: the « deep search »), tried against the energies when the Reed-Solomon decoder gives nothing.
     */
    fun decodeDetaille(x: FloatArray, rate: Int = 12_000, m: Int = 1, dfMax: Double = 250.0, maxMessages: Int = 6, candidats: List<String> = emptyList()): Resultat {
        val echecs = ArrayList<Candidat>()
        val normaux = decodeAvec(x, rate, m, dfMax, maxMessages, false, candidats, echecs)
        // « OOO » signals have their sync and data positions swapped: a second look with the vector inverted.
        val ooo = decodeAvec(x, rate, m, dfMax, maxMessages, true, candidats, echecs).map { it.copy(texte = it.texte + " OOO") }
        return Resultat((normaux + ooo).distinctBy { it.texte }.take(maxMessages), echecs)
    }

    private fun decodeAvec(x: FloatArray, rate: Int, m: Int, dfMax: Double, maxMessages: Int, inverse: Boolean, candidats: List<String>, echecs: MutableList<Candidat>): List<Decode> {
        val SYNC = if (inverse) IntArray(SYMBOLES) { 1 - Jt65.SYNC[it] } else Jt65.SYNC
        val parSymbole = DUREE_SYMBOLE_S * rate
        val n = parSymbole.roundToInt()
        val hop = (parSymbole / 4).toInt()
        val taille = 8192
        val dfBin = rate.toDouble() / taille
        val lignes = (x.size - n) / hop
        if (lignes < SYMBOLES * 4) return emptyList()
        // The window of each step: its power in the bins around the sync tone's range.
        val b0 = ((SYNC_HZ - dfMax - 10) / dfBin).toInt().coerceAtLeast(1)
        val b1 = ((SYNC_HZ + dfMax + 10) / dfBin).toInt().coerceAtMost(taille / 2 - 1)
        val table = Array(lignes) { FloatArray(b1 - b0 + 1) }
        val re = FloatArray(taille); val im = FloatArray(taille)
        for (k in 0 until lignes) {
            java.util.Arrays.fill(re, 0f); java.util.Arrays.fill(im, 0f)
            System.arraycopy(x, k * hop, re, 0, n)
            Ft8Signal.fft(re, im)
            val t = table[k]
            for (b in b0..b1) t[b - b0] = re[b] * re[b] + im[b] * im[b]
        }
        data class Cand(val dt: Double, val df: Double, val score: Double)
        val dts = ArrayList<Double>(); var dt = -3.0; while (dt <= 4.0) { dts += dt; dt += hop.toDouble() / rate }
        val ndf = (dfMax / dfBin).toInt()
        val coarse = ArrayList<Cand>()
        for (d in dts) {
            val t0 = (DEBUT_S + d) * rate
            if (t0 < 0 || t0 + SYMBOLES * parSymbole + n > x.size) continue
            val rangs = IntArray(SYMBOLES) { ((t0 + it * parSymbole) / hop).roundToInt().coerceIn(0, lignes - 1) }
            for (o in -ndf..ndf) {
                val bin = Math.round(SYNC_HZ / dfBin).toInt() + o - b0
                if (bin < 0 || bin >= b1 - b0 + 1) continue
                var sc = 0.0
                for (i in 0 until SYMBOLES) sc += if (SYNC[i] == 1) table[rangs[i]][bin] else -table[rangs[i]][bin]
                coarse += Cand(d, o * dfBin, sc)
            }
        }
        if (coarse.isEmpty()) return emptyList()
        val tri = coarse.sortedByDescending { it.score }
        val choisis = ArrayList<Cand>()
        for (c in tri) {
            if (choisis.size >= maxMessages * 2) break
            if (choisis.any { abs(it.df - c.df) < 8.0 && abs(it.dt - c.dt) < 0.8 }) continue
            choisis += c
        }
        val resultats = ArrayList<Decode>()
        val deja = ArrayList<Double>()
        for (c0 in choisis) {
            if (resultats.size >= maxMessages) break
            if (deja.any { abs(it - c0.df) < 8.0 }) continue
            // Refined on the exact energy of the sync tone.
            var meilleur = c0; var ms = Double.NEGATIVE_INFINITY
            var d = c0.dt - 0.1
            while (d <= c0.dt + 0.1) {
                var f = c0.df - 1.5
                while (f <= c0.df + 1.5) {
                    var s = 0.0
                    for (i in 0 until SYMBOLES) {
                        val deb = ((DEBUT_S + d) * rate + i * parSymbole).roundToInt()
                        val en = energie(x, deb, n, SYNC_HZ + f, rate); s += if (SYNC[i] == 1) en else -en
                    }
                    if (s > ms) { ms = s; meilleur = Cand(d, f, s) }
                    f += 0.75
                }
                d += 0.025
            }
            val en = energies(x, rate, m, meilleur.dt, meilleur.df, n, parSymbole, SYNC)
            val r = lisEnergies(en, m, candidats)
            deja += meilleur.df
            if (r == null) { echecs += Candidat(meilleur.df, meilleur.dt, en, inverse); continue }
            resultats += Decode(r.first, meilleur.dt, meilleur.df, r.second)
        }
        return resultats
    }

    /** Measures the 63 data symbols at (dt, df) on their 64 tones each. */
    private fun energies(x: FloatArray, rate: Int, m: Int, dt: Double, df: Double, n: Int, parSymbole: Double, sync: IntArray): Array<DoubleArray> {
        val en = Array(63) { DoubleArray(64) }
        var k = 0
        for (i in 0 until SYMBOLES) {
            if (sync[i] == 1) continue
            val deb = ((DEBUT_S + dt) * rate + i * parSymbole).roundToInt()
            for (t in 0 until 64) en[k][t] = energie(x, deb, n, SYNC_HZ + df + ECART_HZ * (t + 2) * m, rate)
            k++
        }
        return en
    }

    /**
     * Reads measured energies (one minute's, or several minutes' added: the signal adds up faster than the noise): the text and the
     * signal-to-noise ratio, or null. First the Reed-Solomon decoder on the hard decisions with the least sure symbols erased, then, when
     * there are [candidats], the deep search: the messages worth looking for compared with the energies, the best kept only when it stands
     * well above what noise gives.
     */
    fun lisEnergies(en: Array<DoubleArray>, m: Int, candidats: List<String> = emptyList()): Pair<String, Double>? {
        val dur = IntArray(63) { s -> var b = 0; for (t in 1 until 64) if (en[s][t] > en[s][b]) b = t; b }
        // The noise: the median of every energy (the 63 signal tones are too few to move it), as an exponential variate's median is
        // ln 2 times its mean. A plain mean would count the signal itself in the noise and read a strong signal 4 dB weak.
        val tous = DoubleArray(63 * 64); var q = 0
        for (r in en) for (v in r) tous[q++] = v
        tous.sort()
        val bruitMoy = tous[tous.size / 2] / 0.6931
        if (bruitMoy <= 0.0) return null
        // How far each symbol's best tone stands above the rest.
        val fiab = DoubleArray(63) { s -> var second = 0.0; for (t in 0 until 64) if (t != dur[s] && en[s][t] > second) second = en[s][t]; (en[s][dur[s]] - second) / bruitMoy }
        val ordre = (0 until 63).sortedBy { fiab[it] }
        val recu = deSymboles(IntArray(63) { dur[it] })
        // The erased ones go with the transmitted order of the codeword: position of a channel symbol in it.
        val posCodeword = IntArray(63)
        for (p in 0 until 63) { val r = p / 7; val c = p % 7; posCodeword[c * 9 + r] = p }
        // At most 40 erasures: beyond, the 23 symbols left leave too few checks and noise would decode now and then.
        for (effaces in intArrayOf(0, 8, 16, 22, 28, 32, 36, 40)) {
            val ens = HashSet<Int>(); for (j in 0 until effaces) ens += posCodeword[ordre[j]]
            val cw = rsDecode(recu, ens) ?: continue
            val texte = unpack(IntArray(12) { cw[RACINES + it] }) ?: continue
            // The agreement of what was decoded with what was measured: a true signal agrees on a good part of the symbols.
            var accord = 0
            for (p in 0 until 63) if (cw[p] == recu[p]) accord++
            if (accord < 12) continue
            // The decoded tones must stand above the noise where they were not used to choose (the erased symbols, or all of them):
            // a signal does, noise decoded by chance does not.
            val canal = symboles(texte) ?: continue
            val jugees = if (effaces == 0) (0 until 63).toList() else (0 until effaces).map { ordre[it] }
            val moyenne = jugees.sumOf { en[it][canal[it]] } / jugees.size
            if (moyenne / bruitMoy < 2.0) continue
            // The SNR on the usual scale (2500 Hz): the decoded tones against the noise in one tone bin.
            var somme = 0.0
            for (s in 0 until 63) somme += en[s][canal[s]]
            val rapport = ((somme / 63) - bruitMoy).coerceAtLeast(bruitMoy * 0.01) / bruitMoy
            val snr = 10 * log10(rapport) - 10 * log10(2500.0 / ECART_HZ)
            return texte to Math.round(snr * 10) / 10.0
        }
        return profondeur(en, m, candidats, bruitMoy)
    }

    /** The deep search: each message's tones against the energies; the best must reach 1.9 times the noise on average (noise reaches about 1.4). */
    private fun profondeur(en: Array<DoubleArray>, m: Int, candidats: List<String>, bruitMoy: Double): Pair<String, Double>? {
        if (candidats.isEmpty()) return null
        var meilleur: String? = null; var ms = 0.0; var second = 0.0
        for (c in candidats.distinct()) {
            val canal = symboles(c) ?: continue
            var somme = 0.0
            for (s in 0 until 63) somme += en[s][canal[s]]
            val sc = somme / 63 / bruitMoy
            if (sc > ms) { second = ms; ms = sc; meilleur = c } else if (sc > second) second = sc
        }
        if (meilleur == null || ms < 1.9 || ms < second * 1.2) return null
        val snr = 10 * log10(maxOf(ms - 1.0, 0.01)) - 10 * log10(2500.0 / ECART_HZ)
        return meilleur to Math.round(snr * 10) / 10.0
    }
}
