/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * The « FSK ID » some SSTV programs (MMSSTV first) send right after a
 * picture: the sender's callsign in slow FSK, inside the picture's own audio
 * band.
 *
 * The format, as slowrx's receiver documents it (the only public description
 * found; written here from that description, no code taken):
 * https://github.com/windytan/slowrx/blob/master/fsk.c
 *
 * - 45.45 baud: 22 ms a bit; 1900 Hz is a one, 2100 Hz a zero;
 * - six bits a character, least significant first, no start nor stop bit;
 * - two header characters, 0x20 then 0x2A (in time: 000001 010101);
 * - then the text, each character its ASCII code less 0x20 (so capitals,
 *   digits, « / » and « - », no lower case);
 * - then 0x01. There is **no checksum** (none in that description; MMSSTV's
 *   own transmitter was not read): what is decoded is kept only when it ends
 *   on 0x01 and reads as a callsign ([plausible]).
 *
 * Fed with the sound as it arrives ([ajoute]), beside the picture decoder and
 * never in its way. The two tones are weighed every quarter of a bit over one
 * bit (a matched filter: it holds in noise), at several tunings at once
 * ([DECALAGES_HZ]) since a station mistuned by 100 Hz in SSB — the usual case
 * on QO-100 — moves both tones together; the header found at the best
 * sampling instant wins.
 */
class FskId(private val rate: Int, private val trouve: (Id) -> Unit) {

    /** An identifier heard: its text, the tuning it was read at (Hz off nominal), how clear the tones were (0..1), when it ended. */
    class Id(val texte: String, val decalageHz: Int, val nettete: Double, val finEchantillon: Long)

    private val fenetre = Math.round(rate * BIT_S).toInt().coerceAtLeast(8)
    private val pas = rate * BIT_S / SUR
    private val tampon = FloatArray(fenetre)
    private var ecrits = 0L
    private var prochain = fenetre.toDouble()
    private var saut = 0L

    /** One tuning followed: its two tones, the last soft bits, the texts being read. */
    private inner class Voie(val decalageHz: Int) {
        val wUn = 2.0 * PI * (UN_HZ + decalageHz) / rate
        val wZero = 2.0 * PI * (ZERO_HZ + decalageHz) / rate
        /** Soft bits of the last hops: +1 a clear one, −1 a clear zero. */
        val doux = DoubleArray(HISTOIRE)
        val lectures = ArrayList<Lecture>()
    }

    /** A text being read after a header that ended at hop [depart]. */
    private class Lecture(val depart: Long) {
        val valeurs = ArrayList<Int>()
        var bits = 0; var n = 0; var somme = 0.0; var lus = 0
    }

    private val voies = DECALAGES_HZ.map { Voie(it) }
    /** Texts read whole, waiting a few hops for a better sampling instant. */
    private val candidats = ArrayList<Id>()
    private var candidatSaut = -1L
    private var dernier = ""; private var dernierSaut = -1L

    /** A header was heard and its text is being read now (a second and a half at most): « identifier coming in ». */
    @Volatile var enLecture: Boolean = false; private set

    /** [n] samples of sound. */
    fun ajoute(pcm: ShortArray, n: Int) {
        for (i in 0 until n) {
            tampon[(ecrits % fenetre).toInt()] = pcm[i] / 32768f
            ecrits++
            if (ecrits >= prochain) { prochain += pas; unSaut() }
        }
    }

    /** The power of one tone over the last bit (Goertzel on the ring, oldest sample first). */
    private fun puissance(w: Double): Double {
        val c = 2.0 * cos(w)
        var s1 = 0.0; var s2 = 0.0
        val debut = (ecrits % fenetre).toInt()
        for (k in 0 until fenetre) {
            val x = tampon[(debut + k) % fenetre]
            val s0 = x + c * s1 - s2
            s2 = s1; s1 = s0
        }
        return s1 * s1 + s2 * s2 - c * s1 * s2
    }

    private fun unSaut() {
        saut++
        for (v in voies) {
            val un = puissance(v.wUn); val zero = puissance(v.wZero)
            val d = if (un + zero > 1e-9) (un - zero) / (un + zero) else 0.0
            v.doux[(saut % HISTOIRE).toInt()] = d
            // The texts under way: one more bit each time a whole bit has gone by since their header.
            val iter = v.lectures.iterator()
            while (iter.hasNext()) {
                val l = iter.next()
                if ((saut - l.depart) % SUR != 0L) continue
                if (d > 0) l.bits = l.bits or (1 shl l.n)
                l.somme += abs(d); l.lus++
                if (++l.n < BITS) continue
                val valeur = l.bits; l.bits = 0; l.n = 0
                if (valeur >= PREMIER) {
                    l.valeurs += valeur
                    if (l.valeurs.size > MAX) iter.remove()
                    continue
                }
                iter.remove()
                if (valeur != FIN) continue
                val texte = String(CharArray(l.valeurs.size) { (l.valeurs[it] + 0x20).toChar() }).trim()
                if (plausible(texte)) {
                    if (candidats.isEmpty()) candidatSaut = saut
                    candidats += Id(texte, v.decalageHz, l.somme / l.lus, ecrits)
                }
            }
            // A header ending on this hop? Its twelve bits, one bit apart, all clear.
            var ok = true; var somme = 0.0
            for (k in 0 until ENTETE.size) {
                val x = v.doux[((saut - SUR.toLong() * (ENTETE.size - 1 - k)) % HISTOIRE + HISTOIRE).toInt() % HISTOIRE]
                if ((x > 0) != ENTETE[k] || abs(x) < NET_MIN) { ok = false; break }
                somme += abs(x)
            }
            if (ok && somme / ENTETE.size >= NET_ENTETE && saut > SUR.toLong() * ENTETE.size) v.lectures += Lecture(saut)
        }
        enLecture = voies.any { it.lectures.isNotEmpty() }
        // The same text comes out of neighbouring instants and tunings: the clearest, said once.
        if (candidats.isNotEmpty() && saut - candidatSaut >= ATTENTE) {
            val poids = candidats.groupBy { it.texte }.mapValues { (_, l) -> l.sumOf { it.nettete } }
            val texte = poids.maxByOrNull { it.value }!!.key
            val meilleur = candidats.filter { it.texte == texte }.maxByOrNull { it.nettete }!!
            candidats.clear()
            if (!(texte == dernier && saut - dernierSaut < REPETITION)) { dernier = texte; dernierSaut = saut; trouve(meilleur) }
        }
    }

    companion object {
        const val UN_HZ = 1900.0
        const val ZERO_HZ = 2100.0
        const val BIT_S = 0.022
        const val BITS = 6
        /** Header: 0x20 then 0x2A, least significant bit first. */
        private val ENTETE = booleanArrayOf(false, false, false, false, false, true, false, true, false, true, false, true)
        /** The end of the text. */
        const val FIN = 0x01
        /** Below this a six-bit value is no character (0x0D + 0x20 is « - », the lowest a callsign uses). */
        const val PREMIER = 0x0D
        /** Longest text kept (« EA8/DL1ABC/P »). */
        const val MAX = 12
        /** Decisions a bit. */
        private const val SUR = 4
        private const val HISTOIRE = 64
        /** The tunings tried, Hz off nominal: an SSB receiver off by that much. */
        val DECALAGES_HZ = listOf(-150, -100, -50, 0, 50, 100, 150)
        /** Each header bit at least this clear, and the header this clear on average. */
        private const val NET_MIN = 0.15
        private const val NET_ENTETE = 0.45
        /** Hops waited for a better instant; the same text not said again within this many hops (about 4 s). */
        private const val ATTENTE = 6L
        private const val REPETITION = 730L

        private val INDICATIF = Regex("[A-Z0-9]{1,4}[0-9][A-Z0-9]{0,3}[A-Z]")

        /**
         * Reads as a callsign, alone or with a prefix or a suffix (« F4XYZ »,
         * « EA8/DL1ABC », « F4XYZ/P »): with no checksum this is what tells a
         * text from a run of noise that happened to end on 0x01.
         */
        fun plausible(texte: String): Boolean {
            if (texte.length !in 3..MAX || !texte.all { it in 'A'..'Z' || it in '0'..'9' || it == '/' || it == '-' }) return false
            val parts = texte.split('/')
            if (parts.size > 3 || parts.any { it.isEmpty() }) return false
            return parts.any { INDICATIF.matches(it) }
        }

        /** The identifier as sound, for the tests and the test picture: [texte] in capitals, at [rate], tones moved by [decalageHz]. */
        fun signal(texte: String, rate: Int, decalageHz: Double = 0.0, amplitude: Double = 0.5): ShortArray {
            val valeurs = listOf(0x20, 0x2A) + texte.uppercase().map { (it.code - 0x20).coerceIn(0, 0x3F) } + FIN
            val parBit = rate * BIT_S
            val total = Math.round(valeurs.size * BITS * parBit).toInt()
            val s = ShortArray(total)
            var phase = 0.0
            for (i in 0 until total) {
                val bit = (i / parBit).toInt().coerceAtMost(valeurs.size * BITS - 1)
                val un = (valeurs[bit / BITS] shr (bit % BITS)) and 1 == 1
                phase += 2.0 * PI * ((if (un) UN_HZ else ZERO_HZ) + decalageHz) / rate
                s[i] = (Math.sin(phase) * amplitude * 32767).toInt().toShort()
            }
            return s
        }
    }
}
