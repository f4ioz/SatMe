/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.domain.Ft8Signal
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The engine bench: what a terrestrial station hears that [Ft8Banc] does not build — fading (QSB), flutter (aircraft
 * scatter, aurora, 2 m tropo), drifts of a 2 m rig or an aircraft's Doppler, transmissions that start early or late
 * (the period's edges), weak stations already heard (a priori from the list of recent callsigns), a CQ repeated
 * period after period, and plenty of pure noise to count false decodes.
 *
 * Everything is seeded: the same slots on every run, so a number that moves is the decoder moving.
 */
object Ft8BancMoteur {

    /** One transmission, with what the path does to it. */
    data class Emission(
        val message: BooleanArray,
        /** What the decoder must print, or null when it must not be shown. */
        val attendu: String?,
        val frequenceHz: Double,
        val rapportDb: Double,
        /** Offset from the nominal start (0.5 s into the period), seconds. */
        val dtS: Double = 0.0,
        /** Linear drift, Hz/s, zero mid-transmission. */
        val penteHzS: Double = 0.0,
        /** Fading depth, 0 (none) to 1 (down to nothing), and its period, seconds. */
        val qsb: Double = 0.0,
        val qsbPeriodeS: Double = 6.0,
        /** Flutter: random frequency wander, RMS Hz, and how fast (Hz of its bandwidth). */
        val flutterHz: Double = 0.0,
        val flutterVitesseHz: Double = 10.0,
    )

    data class Tranche(val emissions: List<Emission>, val graine: Long, val porteuses: List<Double> = emptyList()) {
        val attendus: Set<String> get() = emissions.mapNotNull { it.attendu }.toSet()
    }

    /** A case: one period or several in a row (same station repeating), what is known at the station. */
    data class Cas(
        val nom: String,
        val famille: String,
        val tranches: List<Tranche>,
        val mode: Ft8Signal.Mode = Ft8Signal.FT8,
        /** Callsigns heard in the last hours (a priori without a QSO). */
        val entendus: List<String> = emptyList(),
        val moi: String? = null,
        /** The grid each heard callsign sent last. */
        val carres: Map<String, String> = emptyMap(),
    )

    private const val SIGMA = 1.0

    /** The audio of one period at the mode's rate: noise, then each transmission through its path. */
    fun audio(t: Tranche, mode: Ft8Signal.Mode): FloatArray {
        val duree = if (mode.tons == 4) 7.5 else 15.0
        val cadence = mode.cadenceHz
        val n = (duree * cadence).toInt()
        val alea = java.util.Random(t.graine)
        val sortie = FloatArray(n) { (SIGMA * alea.nextGaussian()).toFloat() }
        val bruit2500 = SIGMA * SIGMA * 2500.0 / (cadence / 2.0)
        for ((k, e) in t.emissions.withIndex()) {
            val amplitude = sqrt(2.0 * bruit2500 * 10.0.pow(e.rapportDb / 10.0))
            val freq = Ft8Signal.trajectoire(Ft8Banc.tons(e.message, mode), mode, e.frequenceHz, mode.lissageBT, e.penteHzS)
            val r = java.util.Random(t.graine * 1000 + k)
            // Flutter: white noise through a one-pole low-pass, scaled to the RMS asked.
            val fl = DoubleArray(freq.size)
            if (e.flutterHz > 0.0) {
                val a = kotlin.math.exp(-2 * PI * e.flutterVitesseHz / cadence)
                var y = 0.0
                for (i in fl.indices) { y = a * y + (1 - a) * r.nextGaussian(); fl[i] = y }
                val rms = sqrt(fl.sumOf { it * it } / fl.size).coerceAtLeast(1e-12)
                for (i in fl.indices) fl[i] *= e.flutterHz / rms
            }
            val phiQsb = r.nextDouble() * 2 * PI
            // Mean power held to the SNR asked: the envelope is normalized to unit mean square.
            val env = DoubleArray(freq.size) { i ->
                if (e.qsb <= 0.0) 1.0 else 1.0 - e.qsb * (0.5 + 0.5 * sin(2 * PI * i / cadence / e.qsbPeriodeS + phiQsb))
            }
            val ms = sqrt(env.sumOf { it * it } / env.size).coerceAtLeast(1e-12)
            val debut = Math.round((0.5 + e.dtS) * cadence).toInt()
            var phase = r.nextDouble() * 2 * PI
            for (i in freq.indices) {
                val j = debut + i
                if (j in 0 until n) sortie[j] += (amplitude * env[i] / ms * sin(phase)).toFloat()
                phase += 2 * PI * (freq[i] + fl[i]) / cadence
                if (phase > 2 * PI) phase -= 2 * PI
            }
        }
        for (f in t.porteuses) {
            val a = sqrt(2.0 * bruit2500 * 10.0)
            for (i in 0 until n) sortie[i] += (a * sin(2 * PI * f * i / cadence)).toFloat()
        }
        return sortie
    }

    // ------------------------------------------------------------ cases

    private val APPELANTS = listOf(
        "F4IOZ", "F5RRO", "G0ABC", "DL1XYZ", "EA4AB", "ON4KST", "PA3GAN", "I2ABC", "OK1DEF", "SP9XYZ", "HB9ABC", "W1AW",
        "K9AN", "JA1XYZ", "VK2ABC", "ZL1AB", "LU1ABC", "PY2XYZ", "UA3ABC", "OH2BH", "SM5ABC", "LA9XYZ", "OZ1ABC", "EI2AB",
        "CT1ABC", "IK0XYZ", "S51AB", "9A2XYZ", "YO3ABC", "LZ1AB", "SV1ABC", "4X1AB")
    private val CARRES = listOf("JN18", "IN77", "JO22", "IO91", "KN45", "FN31", "EM10", "JN47", "JO65", "KP20")

    /** A list of recently heard callsigns as a station keeps it: [combien] made-up ones plus [en] (they are in it). */
    fun liste(combien: Int, graine: Long, en: Collection<String> = emptyList()): List<String> {
        val r = java.util.Random(graine)
        val lettres = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val prefixes = listOf("F", "G", "DL", "EA", "ON", "PA", "I", "OK", "SP", "HB9", "OE", "LA", "SM", "OH", "OZ", "EI", "CT", "S5", "9A", "YO")
        val l = LinkedHashSet<String>(en)
        while (l.size < combien + en.size) {
            val p = prefixes[r.nextInt(prefixes.size)]
            val chiffre = if (p.last().isDigit()) "" else r.nextInt(10).toString()
            val suf = (1..(1 + r.nextInt(3))).map { lettres[r.nextInt(26)] }.joinToString("")
            l += p + chiffre + suf
        }
        return l.toList()
    }

    private fun em(appele: String, appelant: String, bout: String, f: Double, snr: Double, dt: Double = 0.0,
                   pente: Double = 0.0, qsb: Double = 0.0, qsbPeriode: Double = 6.0, flutter: Double = 0.0, vitesse: Double = 10.0,
                   montre: Boolean = true): Emission {
        val m = Ft8Banc.message(appele, appelant, bout)
        return Emission(m, if (montre) Ft8Banc.texte(m) else null, f, snr, dt, pente, qsb, qsbPeriode, flutter, vitesse)
    }

    /** [combien] transmissions spread over the band, each drawn by [fabrique] (index, random, frequency). */
    private fun bande(graine: Long, combien: Int, basse: Double = 300.0, haute: Double = 2700.0,
                      fabrique: (Int, java.util.Random, Double) -> Emission): List<Emission> {
        val r = java.util.Random(graine)
        val pas = (haute - basse) / combien
        return List(combien) { i -> fabrique(i, r, basse + i * pas + r.nextDouble() * (pas - 60.0).coerceAtLeast(0.0)) }
    }

    private fun bout(r: java.util.Random): String = when (r.nextInt(5)) {
        0 -> CARRES[r.nextInt(CARRES.size)]
        1 -> "%+03d".format(-24 + r.nextInt(30))
        2 -> "R" + "%+03d".format(-24 + r.nextInt(30))
        3 -> "RR73"
        else -> "73"
    }

    private fun uniforme(r: java.util.Random, a: Double, b: Double) = a + r.nextDouble() * (b - a)

    /** The bench. Names are stable. */
    fun cas(): List<Cas> {
        val l = ArrayList<Cas>()
        // --- reference: weak, clean stations at the threshold ---
        for (g in 1..3) l += Cas("seuil_$g", "seuil", listOf(Tranche(bande(10L + g, 10) { i, r, f ->
            val a = APPELANTS[(i + g) % APPELANTS.size]
            if (r.nextBoolean()) em("CQ", a, CARRES[r.nextInt(CARRES.size)], f, uniforme(r, -22.0, -17.0), uniforme(r, -0.3, 0.6))
            else em(APPELANTS[(i + 9) % APPELANTS.size], a, bout(r), f, uniforme(r, -22.0, -17.0), uniforme(r, -0.3, 0.6))
        }, 1000L + g)))
        // --- the period's edges: started late (end cut off) or early (beginning cut off) ---
        for (g in 1..3) l += Cas("bord_tard_$g", "bords", listOf(Tranche(bande(20L + g, 8) { i, r, f ->
            em("CQ", APPELANTS[(i + 3 * g) % APPELANTS.size], CARRES[r.nextInt(CARRES.size)], f, uniforme(r, -16.0, -4.0), uniforme(r, 1.6, 2.7))
        }, 1100L + g)))
        for (g in 1..2) l += Cas("bord_tot_$g", "bords", listOf(Tranche(bande(30L + g, 8) { i, r, f ->
            em(APPELANTS[(i + 5) % APPELANTS.size], APPELANTS[(i + 2 * g) % APPELANTS.size], bout(r), f, uniforme(r, -16.0, -4.0), uniforme(r, -1.5, -0.6))
        }, 1200L + g)))
        // --- fading ---
        for (g in 1..2) l += Cas("qsb_$g", "qsb", listOf(Tranche(bande(40L + g, 10) { i, r, f ->
            em("CQ", APPELANTS[(i + g) % APPELANTS.size], CARRES[r.nextInt(CARRES.size)], f, uniforme(r, -19.0, -12.0),
                uniforme(r, -0.2, 0.5), qsb = uniforme(r, 0.7, 0.95), qsbPeriode = uniforme(r, 3.0, 9.0))
        }, 1300L + g)))
        // --- 2 m: flutter (aircraft scatter, aurora), aircraft Doppler, a drifting rig ---
        for (g in 1..2) l += Cas("flutter_$g", "2m", listOf(Tranche(bande(50L + g, 8) { i, r, f ->
            em("CQ", APPELANTS[(i + 4 * g) % APPELANTS.size], CARRES[r.nextInt(CARRES.size)], f, uniforme(r, -16.0, -6.0),
                uniforme(r, -0.2, 0.8), flutter = uniforme(r, 0.8, 2.5), vitesse = uniforme(r, 2.0, 15.0))
        }, 1400L + g)))
        for (g in 1..2) l += Cas("avion_$g", "2m", listOf(Tranche(bande(60L + g, 8) { i, r, f ->
            val signe = if (r.nextBoolean()) 1.0 else -1.0
            em(APPELANTS[(i + 6) % APPELANTS.size], APPELANTS[(i + g) % APPELANTS.size], bout(r), f, uniforme(r, -14.0, -4.0),
                uniforme(r, -0.2, 1.0), pente = signe * uniforme(r, 7.0, 16.0), flutter = 0.4)
        }, 1500L + g)))
        // --- a priori without a QSO: weak stations whose callsign was heard earlier ---
        for (g in 1..3) {
            val ems = bande(70L + g, 8) { i, r, f ->
                val a = APPELANTS[(i + 7 * g) % APPELANTS.size]
                when (i % 3) {
                    0 -> em("CQ", a, CARRES[r.nextInt(CARRES.size)], f, uniforme(r, -24.5, -22.0), uniforme(r, -0.2, 0.6))
                    1 -> em("F4IOZ", a, "%+03d".format(-24 + r.nextInt(30)), f, uniforme(r, -24.5, -22.0), uniforme(r, -0.2, 0.6))
                    else -> em(APPELANTS[(i + 11) % APPELANTS.size], a, bout(r), f, uniforme(r, -24.5, -22.0), uniforme(r, -0.2, 0.6))
                }
            }
            // Heard earlier: the calling stations (and their partners), among 120 others.
            val connus = ems.flatMap { e -> Ft8Banc.texte(e.message)?.split(" ")?.take(2).orEmpty() }.filter { it != "CQ" && it != "F4IOZ" }
            // Their grids too, from their CQs heard earlier.
            val carres = ems.mapNotNull { e -> Ft8Banc.texte(e.message)?.split(" ")?.takeIf { it[0] == "CQ" && it.size == 3 }?.let { it[1] to it[2] } }.toMap()
            l += Cas("ap_passif_$g", "ap_passif", listOf(Tranche(ems, 1600L + g)), entendus = liste(120, 90L + g, connus), moi = "F4IOZ",
                carres = carres)
        }
        // --- the same CQ three times (every other period), mostly too weak for one period ---
        for (g in 1..3) {
            val r = java.util.Random(80L + g)
            val ems = List(6) { i ->
                em("CQ", APPELANTS[(i + 5 * g) % APPELANTS.size], CARRES[r.nextInt(CARRES.size)], 400.0 + i * 370 + r.nextDouble() * 100,
                    uniforme(r, -23.0, -20.0), uniforme(r, -0.1, 0.4))
            }
            // Each time a little later or earlier and a hertz or two off (a rig is not a lab).
            fun encore() = ems.map { it.copy(frequenceHz = it.frequenceHz + uniforme(r, -1.5, 1.5), dtS = it.dtS + uniforme(r, -0.05, 0.05)) }
            l += Cas("repete_$g", "repetes", listOf(Tranche(ems, 1700L + g), Tranche(encore(), 1750L + g), Tranche(encore(), 1780L + g)))
        }
        // --- FT4 at the edges and fading ---
        l += Cas("ft4_bords", "ft4", listOf(Tranche(bande(91, 8) { i, r, f ->
            em("CQ", APPELANTS[(i + 2) % APPELANTS.size], CARRES[r.nextInt(CARRES.size)], f, uniforme(r, -14.0, -4.0),
                if (i % 2 == 0) uniforme(r, 0.9, 1.4) else uniforme(r, -0.9, -0.5))
        }, 1800L)), mode = Ft8Signal.FT4)
        l += Cas("ft4_faibles", "ft4", listOf(Tranche(bande(92, 8) { i, r, f ->
            em(APPELANTS[(i + 9) % APPELANTS.size], APPELANTS[(i + 4) % APPELANTS.size], bout(r), f, uniforme(r, -18.0, -12.0), uniforme(r, -0.1, 0.4),
                qsb = 0.5)
        }, 1801L)), mode = Ft8Signal.FT4, entendus = liste(120, 93))
        // --- noise: nothing must come out, with the longest a priori list and my callsign ---
        val grosseListe = liste(200, 99, APPELANTS)
        // Two periods each: what the sum of periods could invent out of noise is counted too.
        for (g in 1..30) l += Cas("bruit_$g", "bruit", List(2) { k -> Tranche(emptyList(), 3000L + g + 500L * k,
            porteuses = if (g % 5 == 0) listOf(700.0, 1503.1, 2250.0) else emptyList()) },
            entendus = grosseListe, moi = "F4IOZ")
        for (g in 1..10) l += Cas("bruit_ft4_$g", "bruit", List(2) { k -> Tranche(emptyList(), 3100L + g + 500L * k) }, mode = Ft8Signal.FT4,
            entendus = grosseListe, moi = "F4IOZ")
        // Noise with three of the list's stations faintly present: what can the list wrongly pull out around them?
        for (g in 1..10) l += Cas("bruit_proches_$g", "bruit", listOf(Tranche(bande(3200L + g, 3) { i, r, f ->
            em("CQ", APPELANTS[(i + g) % APPELANTS.size], CARRES[r.nextInt(CARRES.size)], f, -30.0, montre = false)
        }, 3200L + g)), entendus = grosseListe, moi = "F4IOZ")
        return l
    }

    // ------------------------------------------------------------ running

    /** A way to decode the periods of one case in order (state may be kept between them). */
    fun interface Lecteur { fun lit(cas: Cas, indice: Int, audio: FloatArray): List<Ft8Decodeur.Decode> }

    data class Mesure(val cas: Cas, val trouves: Int, val attendus: Int, val faux: List<String>, val ms: Long, val pireMs: Long, val ap: Int)

    fun mesure(cas: Cas, lecteur: Lecteur): Mesure {
        var trouves = 0; var attendus = 0; var ms = 0L; var pire = 0L; var ap = 0
        val faux = ArrayList<String>()
        for ((k, t) in cas.tranches.withIndex()) {
            val audio = audio(t, cas.mode)
            val t0 = System.nanoTime()
            val r = lecteur.lit(cas, k, audio)
            val d = (System.nanoTime() - t0) / 1_000_000
            ms += d; pire = maxOf(pire, d)
            val lus = r.map { it.message.brut }.toSet()
            trouves += lus.count { it in t.attendus }; attendus += t.attendus.size
            faux += lus.filter { it !in t.attendus }
            ap += r.count { it.ap && it.message.brut in t.attendus }
        }
        return Mesure(cas, trouves, attendus, faux, ms, pire, ap)
    }

    /** The table by family, and the totals. */
    fun tableau(titre: String, m: List<Mesure>): String {
        val s = StringBuilder("\n$titre\nfamille      décodés/attendus  faux  dont AP   ms total  pire tranche\n")
        for ((f, l) in m.groupBy { it.cas.famille }) s.append("%-12s %5d/%-5d       %4d   %5d   %8d   %6d\n".format(f,
            l.sumOf { it.trouves }, l.sumOf { it.attendus }, l.sumOf { it.faux.size }, l.sumOf { it.ap }, l.sumOf { it.ms }, l.maxOf { it.pireMs }))
        s.append("%-12s %5d/%-5d       %4d   %5d   %8d   %6d\n".format("TOTAL", m.sumOf { it.trouves }, m.sumOf { it.attendus },
            m.sumOf { it.faux.size }, m.sumOf { it.ap }, m.sumOf { it.ms }, m.maxOf { it.pireMs }))
        m.filter { it.faux.isNotEmpty() }.forEach { s.append("  faux dans ${it.cas.nom} : ${it.faux.joinToString(" | ")}\n") }
        return s.toString()
    }
}
