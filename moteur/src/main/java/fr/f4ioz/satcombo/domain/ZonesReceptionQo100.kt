/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.roundToInt

/**
 * What receives on QO-100 now, as zones of the narrow-band transponder for the
 * analyser (spectrum and waterfall): the main SSTV decoder on the receiver's
 * passband, the « QO-100 en parallèle » one, each SSTV channel open, each
 * channel of « Décodeurs multiples », the CW skimmer's segment; and the SSTV
 * search's zone with its last find. Each zone has its decoder's colour, a
 * short label and its detail. Pure: the PC side gathers the states.
 *
 * Frequencies are QO-100 nominal sky Hz (the dials, as the waterfall's axis).
 * Nothing here receives or transmits: it only describes.
 */
object ZonesReceptionQo100 {

    /** The kinds of zone, one colour each (the decoders' colours of SatMe-PC, [DecodeursMultiples.Decodeur] for the channels). */
    enum class Type(val cle: String, val couleur: String) {
        PRINCIPAL("principal", DecodeursMultiples.Decodeur.SSTV.couleur),
        PARALLELE("parallele", "#FF6FB5"),
        CANAL_SSTV("canal", "#FF7F50"),
        MULTIPLE("multiple", DecodeursMultiples.Decodeur.AUCUN.couleur),
        SKIMMER_CW("skimmer", DecodeursMultiples.Decodeur.CW.couleur),
    }

    /** A picture decoder's state: the mode under way ("" between pictures), its lines, the live mark (0..100, null unknown). */
    data class Sstv(val mode: String = "", val lignes: Int = 0, val hauteur: Int = 0, val note: Int? = null) {
        val enCours: Boolean get() = mode.isNotEmpty()
        /** The picture's progress in percent, null between pictures. */
        val pourcent: Int? get() = if (!enCours || hauteur <= 0) null else (100.0 * lignes / hauteur).roundToInt().coerceIn(0, 100)
    }

    /** A zone: [basHz]..[hautHz] in the sky, the dial [cadranHz] it is tuned on. */
    data class Zone(
        val type: Type, val basHz: Long, val hautHz: Long, val cadranHz: Long, val couleur: String,
        /** The label on the band, and its short form where the band is narrow. */
        val etiquette: String, val court: String,
        /** The decoder named in full (the bubble). */
        val nom: String,
        val mode: String = "", val sstv: Sstv? = null,
        /** The SSTV channel's number (a click listens to it), or the multiple decoder's channel. */
        val id: Int = 0,
        /** The channel replaces the main sound (« Décodeurs multiples »). */
        val ecoute: Boolean = false,
    ) {
        /** The main decoder: its band stands out. */
        val principal: Boolean get() = type == Type.PRINCIPAL
        /** A picture under way: its band pulses. */
        val enCours: Boolean get() = sstv?.enCours == true
    }

    /** The SSTV search's zone ([transpondeur]: the whole of it). */
    data class Fouille(val basHz: Long, val hautHz: Long, val transpondeur: Boolean)

    /** The SSTV search's last find: where the picture sits, its mode, how old. */
    data class Trouvaille(val hz: Long, val mode: String, val ageS: Long)

    /** What the analyser draws. */
    data class Etat(val zones: List<Zone>, val fouille: Fouille?, val trouvaille: Trouvaille?)

    /** The main receiver's passband for [mode] [largeurHz] wide over its dial (USB above, LSB below, else around it; 0 the usual 2.7 kHz). */
    fun bandeRecepteur(cadranHz: Long, mode: String, largeurHz: Int): LongRange {
        val w = (if (largeurHz <= 0) LARGEUR_DEFAUT_HZ else largeurHz).coerceIn(100, 12_000).toLong()
        // The audio a decoder hears starts some 300 Hz above the carrier (less on a narrow filter).
        val bas = minOf(300L, w / 4)
        return when (mode.uppercase()) {
            "USB" -> (cadranHz + bas)..(cadranHz + w)
            "LSB" -> (cadranHz - w)..(cadranHz - bas)
            else -> (cadranHz - w / 2)..(cadranHz + w / 2)
        }
    }

    /** An SSTV picture's audio over its USB dial: the VIS and sync from 1 100 Hz, the picture up to 2 300 Hz. */
    fun bandeSstv(cadranHz: Long): LongRange = (cadranHz + SSTV_BAS_HZ)..(cadranHz + SSTV_HAUT_HZ)

    /** The audio of a « Décodeurs multiples » channel over its dial, by decoder and mode (as the page's markers). */
    fun bandeMultiple(cadranHz: Long, decodeur: DecodeursMultiples.Decodeur, mode: String): LongRange {
        val (a, b) = when {
            decodeur == DecodeursMultiples.Decodeur.PSK31 -> 940 to 1_060
            decodeur == DecodeursMultiples.Decodeur.RTTY -> 1_350 to 1_650
            mode.uppercase() == "CW" -> 450 to 950
            mode.uppercase() == "FM" -> -6_000 to 6_000
            decodeur == DecodeursMultiples.Decodeur.SSTV -> SSTV_BAS_HZ.toInt() to SSTV_HAUT_HZ.toInt()
            else -> 200 to 3_000
        }
        return (cadranHz + a)..(cadranHz + b)
    }

    /** « 42 % », the mode, or « à l'écoute »: a decoder's state in a few words. */
    private fun suite(s: Sstv, modeVu: String = ""): String = when {
        s.enCours -> s.mode + (s.pourcent?.let { " · $it %" }.orEmpty())
        modeVu.isNotEmpty() -> modeVu
        else -> "à l'écoute"
    }

    /** The main SSTV decoder on the receiver's passband. */
    fun principal(cadranHz: Long, mode: String, largeurHz: Int, s: Sstv): Zone {
        val b = bandeRecepteur(cadranHz, mode, largeurHz)
        return Zone(Type.PRINCIPAL, b.first, b.last, cadranHz, Type.PRINCIPAL.couleur, "SSTV · " + suite(s), "SSTV",
            "Décodeur SSTV principal", s.mode, s)
    }

    /** « QO-100 en parallèle »: the second decoder on the same passband while the main one is kept for the passes. */
    fun parallele(cadranHz: Long, mode: String, largeurHz: Int, s: Sstv): Zone {
        val b = bandeRecepteur(cadranHz, mode, largeurHz)
        return Zone(Type.PARALLELE, b.first, b.last, cadranHz, Type.PARALLELE.couleur, "SSTV ∥ · " + suite(s), "SSTV ∥",
            "Décodeur SSTV « QO-100 en parallèle »", s.mode, s)
    }

    /** An SSTV channel open by the search ([modeVu] the cadence it was opened on). */
    fun canalSstv(id: Int, cadranHz: Long, s: Sstv, modeVu: String): Zone {
        val b = bandeSstv(cadranHz)
        return Zone(Type.CANAL_SSTV, b.first, b.last, cadranHz, Type.CANAL_SSTV.couleur, "canal $id · " + suite(s, modeVu), "canal $id",
            "Canal SSTV $id", s.mode.ifEmpty { modeVu }, s, id = id)
    }

    /** A channel of « Décodeurs multiples » (FT8, CW, PSK31…), in its decoder's colour. */
    fun multiple(id: Int, cadranHz: Long, decodeur: DecodeursMultiples.Decodeur, mode: String, ecoute: Boolean): Zone {
        val b = bandeMultiple(cadranHz, decodeur, mode)
        val e = decodeur.nom + if (ecoute) " 🔈" else ""
        return Zone(Type.MULTIPLE, b.first, b.last, cadranHz, decodeur.couleur, e, decodeur.nom,
            "Décodeurs multiples · " + decodeur.nom, if (mode.uppercase() == "USB") "BLU" else mode, id = id, ecoute = ecoute)
    }

    /** The CW skimmer over its segment. */
    fun skimmerCw(basHz: Long, hautHz: Long): Zone =
        Zone(Type.SKIMMER_CW, basHz, hautHz, (basHz + hautHz) / 2, Type.SKIMMER_CW.couleur, "CW skimmer", "CW",
            "Skimmer CW (tout le segment CW)", "CW")

    /**
     * The SSTV search's zone: the sync looked for within ±[demiLargeurHz] of 1 200 Hz over the dial, the picture up to
     * 2 300 Hz over it; [transpondeur] the whole stream ([basTpHz]..[hautTpHz]).
     */
    fun fouille(cadranHz: Long, demiLargeurHz: Int, transpondeur: Boolean, basTpHz: Long, hautTpHz: Long): Fouille =
        if (transpondeur) Fouille(basTpHz, hautTpHz, true)
        else Fouille(cadranHz + SYNC_HZ - demiLargeurHz, cadranHz + SSTV_HAUT_HZ + demiLargeurHz, false)

    /**
     * The search's last find, null once [TROUVAILLE_S] old: on its own dial ([hz]) when it found it over the whole
     * transponder, else [decalageHz] from the main dial; the mark sits in the middle of the picture's audio.
     */
    fun trouvaille(cadranHz: Long, hz: Long?, decalageHz: Long?, mode: String, ageS: Long): Trouvaille? {
        if (ageS > TROUVAILLE_S || ageS < 0) return null
        val d = hz ?: (cadranHz + (decalageHz ?: return null))
        return Trouvaille(d + MILIEU_SSTV_HZ, mode, ageS)
    }

    /** The zones in drawing order: the wide ones first, the main decoder last (on top). */
    fun ordonne(l: List<Zone>): List<Zone> =
        l.sortedWith(compareBy<Zone> { it.principal }.thenByDescending { it.hautHz - it.basHz })

    const val LARGEUR_DEFAUT_HZ = 2_700
    const val SSTV_BAS_HZ = 1_100L
    const val SSTV_HAUT_HZ = 2_300L
    const val SYNC_HZ = 1_200L
    /** The middle of a picture's audio over its dial. */
    const val MILIEU_SSTV_HZ = (SSTV_BAS_HZ + SSTV_HAUT_HZ) / 2
    /** A find stays marked for two minutes. */
    const val TROUVAILLE_S = 120L
}
