/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.abs
import kotlin.math.max

/** The kind of transmission shown on a QO-100 label: a pictogram, a word. */
enum class TypeEmission(val cle: String, val libelle: String, val picto: String) {
    CW("cw", "CW", "·–"),
    BLU("blu", "BLU/SSB", "🎙"),
    FT8("ft8", "FT8", "▦"),
    FT4("ft4", "FT4", "▥"),
    PSK("psk", "PSK", "∿"),
    RTTY("rtty", "RTTY", "⌨"),
    SSTV("sstv", "SSTV", "▣"),
    BALISE("balise", "balise", "◎"),
    PORTEUSE("porteuse", "porteuse", "│"),
    NUMERIQUE("numerique", "numérique inconnu", "▒"),
    /** Digital voice, named (not decoded). */
    FREEDV("freedv", "FreeDV", "🗣"),
    /** VARA (Winlink), named by its shape (not decoded here). */
    VARA("vara", "VARA (Winlink) ?", "✉"),
    INCONNU("inconnu", "inconnu", "?"),
}

/**
 * What a QO-100 signal is, from everything known about it: the analyser's
 * look at its spectrum ([ClassifieurQo100]), its shape when that look is in
 * doubt, its place in the band plan, and above all what a decoder made of
 * it. Pure: the same inputs, the same verdict (tests, phone, PC).
 *
 * The order of evidence:
 * 1. **a beacon's place**: the three CW/PSK beacons are where they are;
 * 2. **a decoder**: an FT8 line, CW or PSK text with a callsign, a voice
 *    transcript heard on that signal settles its kind and gives its text;
 * 3. **the analyser** when it is sure enough ([ClassifieurQo100.SEUIL]);
 * 4. **the shape** (width, steadiness, keying, tones), the band plan
 *    breaking a tie; what has energy and fits nothing is « numérique
 *    inconnu » when steady, « inconnu » otherwise.
 */
object TypeEmissionQo100 {

    /** A signal's shape, as measured (NaN: not measured). */
    data class Forme(
        /** Share of the time it is on (0 to 1). */
        val presence: Double = Double.NaN,
        /** On/off changes per second (keying). */
        val bascules: Double = Double.NaN,
        /** Spread of its level when on (dB): a voice moves, a data signal does not. */
        val enveloppeDb: Double = Double.NaN,
        /** Spread of its strongest tone (Hz), drift taken out: a carrier holds within a hertz. */
        val ecartTonHz: Double = Double.NaN,
        /** Distinct tones, and the span between the outer ones (Hz). */
        val tons: Int = 0,
        val etendueTonsHz: Double = Double.NaN,
        /** Separate lines in its mean spectrum, and the gap between the two strongest (Hz). */
        val raies: Int = 0,
        val ecartRaiesHz: Double = Double.NaN,
        /** History length (s). */
        val dureeS: Double = Double.NaN,
    ) {
        companion object {
            fun de(m: MesuresSignal) = Forme(m.presence, m.bascules, m.enveloppeDb, m.tonEcartHz, m.tonsDistincts, m.etendueTonsHz,
                m.raies, m.ecartRaiesHz, m.dureeS)
        }
    }

    /** A signal found on the waterfall: its centre (sky Hz), its width, what the analyser said. */
    data class Detecte(
        val hz: Long,
        val largeurHz: Int,
        val forme: Forme? = null,
        val classe: ClasseQo100? = null,
        val confiance: Double = 0.0,
        /** The analyser's few words (FreeDV's mode is in them). */
        val details: String = "",
    )

    enum class Genre { FT8, FT4, CW, PSK, RTTY, PHONIE }

    /**
     * Something a decoder wrote, placed at the centre of what it heard (sky
     * Hz, in the signals' frame): [indicatif] when the decoder knows it.
     */
    data class Decode(
        val hz: Long,
        val genre: Genre,
        val texte: String,
        val tMs: Long,
        val indicatif: String? = null,
        val langue: String = "",
        val probaLangue: Double = 0.0,
        /** A CW skimmer's speed (words per minute), 0 when not known. */
        val wpm: Int = 0,
    )

    enum class Source(val cle: String) { POSITION("position"), DECODEUR("decodeur"), ANALYSE("analyse"), FORME("forme"), PLAN("plan") }

    data class Verdict(
        val type: TypeEmission,
        /** 0 to 1. */
        val confiance: Double,
        val source: Source,
        /** The callsign (FT8, CW, PSK, RTTY) or a piece of the voice; empty when nothing was decoded. */
        val texte: String = "",
        val langue: String = "",
        val probaLangue: Double = 0.0,
        /** The label's word: the type's, or a closer one (« FreeDV 700D », « FreeDV ? »). */
        val nom: String = type.libelle,
        /** The last line a decoder read (the skimmer's), for the bubble; "" when none. */
        val ligne: String = "",
    )

    /** How long a decode still names its signal (ms). */
    fun duree(g: Genre): Long = when (g) {
        Genre.FT8 -> 47_000L
        Genre.FT4 -> 25_000L
        Genre.PHONIE -> 90_000L
        else -> 30_000L
    }

    /** How far from a signal's edge a decode may sit and still be its own (Hz). */
    private fun tolerance(g: Genre): Double = when (g) {
        Genre.PHONIE -> 400.0
        Genre.FT8, Genre.FT4 -> 40.0
        else -> 60.0
    }

    /** The decodes that fall on [s], most recent first. */
    fun decodesDe(s: Detecte, decodes: List<Decode>, maintenant: Long): List<Decode> {
        val demi = s.largeurHz / 2.0
        return decodes.filter { d ->
            maintenant - d.tMs in -2_000L..duree(d.genre) &&
                abs(d.hz - s.hz) <= max(demi, if (d.genre == Genre.PHONIE) 1_200.0 else 25.0) + tolerance(d.genre)
        }.sortedByDescending { it.tMs }
    }

    fun classe(s: Detecte, decodes: List<Decode> = emptyList(), maintenant: Long = 0L): Verdict {
        balise(s)?.let { return Verdict(TypeEmission.BALISE, 0.95, Source.POSITION, nom = it) }
        val miens = decodesDe(s, decodes, maintenant)
        parDecodeur(miens)?.let { return it }
        val c = s.classe
        if (c == ClasseQo100.FREEDV) return Verdict(TypeEmission.FREEDV, s.confiance, Source.ANALYSE, nom = "FreeDV " + FreeDv.modeDe(s.details))
        if (c == ClasseQo100.VARA) return Verdict(TypeEmission.VARA, s.confiance, Source.ANALYSE)
        if (c != null && c != ClasseQo100.INCONNU && s.confiance >= ClassifieurQo100.SEUIL) return Verdict(duClassifieur(c), s.confiance, Source.ANALYSE)
        return parForme(s)
    }

    /** The three beacons, at their place and of their width. */
    private fun balise(s: Detecte): String? = when {
        abs(s.hz - Qo100.BALISE_BASSE_HZ) <= 700 && s.largeurHz <= 600 -> "balise CW basse"
        abs(s.hz - Qo100.BALISE_HAUTE_HZ) <= 700 && s.largeurHz <= 600 -> "balise CW haute"
        abs(s.hz - Qo100.BALISE_MEDIANE_HZ) <= 1_500 && s.largeurHz in 150..2_000 -> "balise PSK 400 bit/s"
        s.classe == ClasseQo100.BALISE -> "balise"
        else -> null
    }

    /** The surest decoder's word: a callsign beats plain text, the most recent first. */
    private fun parDecodeur(l: List<Decode>): Verdict? {
        if (l.isEmpty()) return null
        // FT8 / FT4 and PSK/RTTY/CW need a callsign or some real text to count; a voice, words.
        val utiles = l.filter { d ->
            when (d.genre) {
                Genre.FT8, Genre.FT4 -> d.texte.isNotBlank()
                Genre.PHONIE -> d.texte.trim().length >= 3
                else -> indicatif(d) != null || d.texte.count { it.isLetterOrDigit() } >= 6
            }
        }
        val d = utiles.firstOrNull { indicatif(it) != null && it.genre != Genre.PHONIE } ?: utiles.firstOrNull() ?: return null
        val type = when (d.genre) {
            Genre.FT8 -> TypeEmission.FT8; Genre.FT4 -> TypeEmission.FT4; Genre.CW -> TypeEmission.CW
            Genre.PSK -> TypeEmission.PSK; Genre.RTTY -> TypeEmission.RTTY; Genre.PHONIE -> TypeEmission.BLU
        }
        val ind = indicatif(d)
        val texte = if (d.genre == Genre.PHONIE) extrait(d.texte) else (ind ?: extrait(d.texte, 16)) + if (d.wpm > 0) " · ${d.wpm} wpm" else ""
        return Verdict(type, if (ind != null || d.genre == Genre.PHONIE) 0.95 else 0.8, Source.DECODEUR, texte, d.langue, d.probaLangue,
            ligne = if (d.genre == Genre.PHONIE) "" else extrait(d.texte, 60))
    }

    fun duClassifieur(c: ClasseQo100): TypeEmission = when (c) {
        ClasseQo100.BLU -> TypeEmission.BLU
        ClasseQo100.CW -> TypeEmission.CW
        ClasseQo100.FT8 -> TypeEmission.FT8
        ClasseQo100.FT4 -> TypeEmission.FT4
        ClasseQo100.PSK31 -> TypeEmission.PSK
        ClasseQo100.RTTY -> TypeEmission.RTTY
        ClasseQo100.SSTV -> TypeEmission.SSTV
        ClasseQo100.PORTEUSE -> TypeEmission.PORTEUSE
        ClasseQo100.BALISE -> TypeEmission.BALISE
        ClasseQo100.NUMERIQUE_LARGE -> TypeEmission.NUMERIQUE
        ClasseQo100.FREEDV -> TypeEmission.FREEDV
        ClasseQo100.VARA -> TypeEmission.VARA
        ClasseQo100.INCONNU -> TypeEmission.INCONNU
    }

    /**
     * The shape alone (the analyser in doubt, or not run): a few plain
     * rules, then the band plan for what fits none.
     */
    fun parForme(s: Detecte): Verdict {
        val f = s.forme ?: Forme()
        val bw = s.largeurHz.toDouble()
        fun ok(x: Double, test: (Double) -> Boolean) = !x.isNaN() && test(x)
        val stable = ok(f.ecartTonHz) { it <= 2.0 }
        val continu = ok(f.presence) { it >= 0.9 }
        val manipule = ok(f.bascules) { it >= 0.5 } && ok(f.presence) { it in 0.1..0.9 }
        val plat = ok(f.enveloppeDb) { it <= 2.5 }
        val r: Pair<TypeEmission, Double>? = when {
            bw <= 60 && continu && stable && plat -> TypeEmission.PORTEUSE to 0.7
            bw <= 160 && manipule && ok(f.ecartTonHz) { it <= 8.0 } -> TypeEmission.CW to 0.65
            bw in 30.0..80.0 && f.tons in 6..10 && ok(f.etendueTonsHz) { it in 30.0..60.0 } -> TypeEmission.FT8 to 0.6
            bw in 60.0..170.0 && f.tons in 3..5 && ok(f.etendueTonsHz) { it in 45.0..80.0 } -> TypeEmission.FT4 to 0.55
            bw in 150.0..450.0 && f.raies >= 2 && ok(f.ecartRaiesHz) { it in 150.0..220.0 } -> TypeEmission.RTTY to 0.6
            bw in 25.0..120.0 && continu && plat && !stable && ok(f.ecartTonHz) { it >= 2.0 } -> TypeEmission.PSK to 0.5
            bw in 1_500.0..3_600.0 && (ok(f.enveloppeDb) { it >= 3.0 } || ok(f.presence) { it < 0.85 }) -> TypeEmission.BLU to 0.55
            bw >= 200 && plat && continu -> TypeEmission.NUMERIQUE to 0.5
            else -> null
        }
        if (r != null) return Verdict(r.first, r.second, Source.FORME)
        // Nothing fits: the band plan says what is likely there.
        val usage = Qo100.segment(s.hz)?.usage
        return when {
            usage == Qo100.Usage.PHONIE && bw in 1_500.0..3_600.0 -> Verdict(TypeEmission.BLU, 0.35, Source.PLAN)
            usage == Qo100.Usage.CW && bw <= 160 -> Verdict(TypeEmission.CW, 0.35, Source.PLAN)
            usage == Qo100.Usage.NUMERIQUE && bw <= 3_000 -> Verdict(TypeEmission.NUMERIQUE, 0.35, Source.PLAN)
            plat && bw >= 150 -> Verdict(TypeEmission.NUMERIQUE, 0.3, Source.FORME)
            else -> Verdict(TypeEmission.INCONNU, 0.0, Source.FORME)
        }
    }

    /** The callsign of a decode: the one the decoder knows, else the first plausible word (the sender in an FT8 line). */
    fun indicatif(d: Decode): String? {
        d.indicatif?.trim()?.uppercase()?.takeIf { plausible(it) }?.let { return it }
        val mots = d.texte.uppercase().split(Regex("[^A-Z0-9/]+")).filter { it.isNotEmpty() }
        if (d.genre == Genre.FT8 || d.genre == Genre.FT4) {
            // « CQ X Y », « A B report »: the sender is the second callsign, else the only one.
            val l = mots.filter { plausible(it) }
            return if (mots.firstOrNull() == "CQ") l.firstOrNull() else l.getOrNull(1) ?: l.firstOrNull()
        }
        // CW / PSK: after « DE » first, else the last one written.
        val i = mots.indexOf("DE")
        if (i >= 0) mots.drop(i + 1).firstOrNull { plausible(it) }?.let { return it }
        return mots.lastOrNull { plausible(it) }
    }

    private val LOCATOR = Regex("^[A-R]{2}[0-9]{2}([A-X]{2})?$")

    /** A callsign's shape: letters and figures, a figure followed by letters at the end, a letter before that figure. */
    fun plausible(brut: String): Boolean {
        val b = brut.substringBefore('/').let { if (brut.contains('/') && it.length <= 3 && brut.substringAfter('/').length > it.length) brut.substringAfter('/').substringBefore('/') else it }
        if (b.length !in 3..8 || LOCATOR.matches(b)) return false
        if (!Indicatifs.plausible(b)) return false
        val dernier = b.indexOfLast { it.isDigit() }
        return b.take(dernier).any { it.isLetter() }
    }

    /** A piece of text for a label: the end of it, whole words. */
    fun extrait(t: String, max: Int = 40): String {
        val s = t.trim().replace(Regex("\\s+"), " ")
        if (s.length <= max) return s
        val fin = s.takeLast(max)
        val esp = fin.indexOf(' ')
        return "…" + (if (esp in 1..max / 2) fin.substring(esp + 1) else fin)
    }
}
