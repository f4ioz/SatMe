/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.audio

/**
 * Which playback mixer and which format the sound to the rig is opened with, decided from what the system announces — no sound
 * API here, so that Windows is tested on Linux.
 *
 * Linux (ALSA) gives one name to both ways of a card (« CODEC [plughw:2,0] » records and plays). Windows (DirectSound) gives one
 * mixer per way: « Microphone (USB Audio CODEC) » records only, « Haut-parleurs (USB Audio CODEC) » plays only, and the « Port … »
 * mixers only hold volume controls. The card set for transmit is often the capture one (« same card for both »): asked for a
 * playback line, it answers « Line unsupported: interface SourceDataLine supporting format PCM_SIGNED 48000.0 Hz… ». [carte]
 * finds the playback mixer of the same physical card, by the device's name between the parentheses (the label before them changes
 * with the language of Windows). [formats] gives the formats to try, taken from what the mixer announces: mono, then stereo.
 */
object SortieSon {
    /** A PCM format; [taux] −1: any rate. */
    data class Format(val taux: Int, val canaux: Int, val bits: Int = 16, val signe: Boolean = true, val grosBoutiste: Boolean = false)

    /**
     * A mixer as the system shows it: the playback formats it announces ([sorties], empty: it plays nothing), whether it records.
     * [lu] false: its formats could not be read now (card held): nothing is concluded from the empty list.
     */
    data class Mixer(val nom: String, val description: String = "", val sorties: List<Format> = emptyList(),
                     val entree: Boolean = false, val lu: Boolean = true)

    sealed class Carte {
        /** [nom] plays; [dApres]: the card asked, when [nom] is the playback side found for it. */
        data class Trouvee(val nom: String, val dApres: String = "") : Carte()
        /** Nothing to open: [message] says why and what to choose; [proposees]: the outputs that could be chosen. */
        data class Refusee(val message: String, val proposees: List<String> = emptyList()) : Carte()
    }

    const val OU_CHOISIR = "Réglages › Poste › Son du poste, liste « Sortie »"

    /** The device's name between the last parentheses (« Microphone (2- USB Audio CODEC) » → « 2- USB Audio CODEC »), null when none. */
    fun appareil(nom: String): String? {
        val n = nom.trim()
        if (!n.endsWith(")")) return null
        // The parenthesis that opens the last group, the inner ones counted (« Haut-parleurs (Realtek(R) Audio) »).
        var p = 0
        for (i in n.indices.reversed()) {
            if (n[i] == ')') p++ else if (n[i] == '(' && --p == 0) return n.substring(i + 1, n.length - 1).trim().ifEmpty { null }
        }
        return null
    }

    private fun norme(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim()
    /** Without the number Windows puts before a second identical device (« 2- »). */
    private fun sansNumero(s: String) = norme(s).replace(Regex("^\\d+\\s*-\\s*"), "")

    /** A mixer that is not a card: Windows's « primary driver » (whatever card is the default one) and the « Port » ones. */
    fun generique(nom: String): Boolean = nom.startsWith("Port ") || appareil(nom) == null &&
        Regex("primary sound|pilote (de )?son principal|périphérique audio principal|primärer sound", RegexOption.IGNORE_CASE).containsMatchIn(nom)

    /**
     * The playback mixer for the card [voulue] among [mixers]: itself when it plays (or when its formats are not known), else the
     * only playback mixer of the same device; refused, in plain words, when the card is absent, has no playback side, or has several.
     */
    fun carte(voulue: String, mixers: List<Mixer>): Carte {
        val m = mixers.firstOrNull { it.nom == voulue }
            ?: return Carte.Refusee("carte son « $voulue » introuvable : la choisir dans $OU_CHOISIR", sortiesProposees(mixers))
        if (m.sorties.isNotEmpty() || !m.lu) return Carte.Trouvee(voulue)
        val jouent = mixers.filter { it.sorties.isNotEmpty() && it.nom != voulue && !generique(it.nom) }
        val cle = appareil(voulue)
        var soeurs = if (cle == null) emptyList() else jouent.filter { a -> appareil(a.nom)?.let { norme(it) == norme(cle) } == true }
        // Windows cuts long names (31 characters) and numbers twin devices: compared again without the number, one a prefix of the other.
        if (soeurs.isEmpty() && cle != null) soeurs = jouent.filter { a ->
            val b = appareil(a.nom)?.let { sansNumero(it) } ?: return@filter false
            val c = sansNumero(cle)
            b == c || (minOf(b.length, c.length) >= 8 && (b.startsWith(c) || c.startsWith(b)))
        }
        val quoi = if (m.entree) "est une entrée (elle enregistre) : elle n'a pas de sortie son" else "n'a pas de sortie son"
        return when (soeurs.size) {
            1 -> Carte.Trouvee(soeurs[0].nom, voulue)
            0 -> {
                val p = sortiesProposees(mixers)
                Carte.Refusee("la carte « $voulue » $quoi. " +
                    (if (p.isEmpty()) "Aucune sortie son n'est vue sur ce PC."
                     else "Choisissez la sortie reliée au poste (" + p.take(4).joinToString(", ") { "« $it »" } + ") dans $OU_CHOISIR."), p)
            }
            else -> Carte.Refusee("la carte « $voulue » $quoi, et plusieurs sorties portent son nom : " +
                soeurs.joinToString(", ") { "« ${it.nom} »" } + ". Choisissez celle du poste dans $OU_CHOISIR.", soeurs.map { it.nom })
        }
    }

    /** The mixers that play and are a card (what the « Sortie » list may offer). */
    fun sortiesProposees(mixers: List<Mixer>): List<String> = mixers.filter { it.sorties.isNotEmpty() && !generique(it.nom) }.map { it.nom }

    private fun utilisable(f: Format) = f.bits == 16 && f.signe && !f.grosBoutiste && f.canaux in 1..2

    /**
     * The formats to try on a playback mixer announcing [annonces], best first — all 16-bit signed little-endian: mono then stereo
     * (the same signal on both channels) at [taux], then at 44.1 kHz, then at the other rates the card announces (the closest to
     * [taux] first; the sound is resampled). When nothing is announced (formats unknown), the four usual ones are tried blind.
     * Empty when the card announces formats but none of ours.
     */
    fun formats(annonces: List<Format>, taux: Int = 48_000): List<Format> {
        val usuels = listOf(taux, 44_100).distinct().flatMap { t -> listOf(Format(t, 1), Format(t, 2)) }
        if (annonces.isEmpty()) return usuels
        val bons = annonces.filter(::utilisable)
        fun offre(f: Format) = bons.any { it.canaux == f.canaux && (it.taux <= 0 || it.taux == f.taux) }
        val autres = bons.filter { it.taux >= 8_000 }.map { it.taux }.distinct()
            .sortedWith(compareBy({ Math.abs(it - taux) }, { -it }))
            .flatMap { t -> listOf(Format(t, 1), Format(t, 2)) }
        return (usuels + autres).distinct().filter(::offre)
    }

    /** The sound to the rig cannot be opened, said in plain words (the message is shown as it is). */
    class Refus(message: String) : Exception(message)

    /** A line opened: on mixer [nom] in [format]; [dApres]: the card asked, when [nom] was found for it. */
    data class Ouverte<L>(val ligne: L, val nom: String, val format: Format, val dApres: String = "")

    /**
     * Opens the playback line for the card [voulue]: the mixer by [carte] — from [seul] (the card asked alone, cheap) and, when
     * that is not enough, from [tous] (every mixer) —, then each of [formats] in turn with [essaie] (which throws when the system
     * refuses). [Refus] when there is nothing to open; the system's own last exception when every format announced was refused.
     */
    fun <L> ouvre(voulue: String, taux: Int, seul: () -> List<Mixer>, tous: () -> List<Mixer>, essaie: (nom: String, f: Format) -> L): Ouverte<L> =
        ouvre(voulue, taux, seul, tous, false, essaie)

    fun <L> ouvre(voulue: String, taux: Int, seul: () -> List<Mixer>, tous: () -> List<Mixer>, monoSeul: Boolean,
                  essaie: (nom: String, f: Format) -> L): Ouverte<L> {
        var mixers = seul()
        var c = carte(voulue, mixers)
        if (c is Carte.Refusee) { mixers = tous(); c = carte(voulue, mixers) }
        val t = when (c) { is Carte.Trouvee -> c; is Carte.Refusee -> throw Refus(c.message) }
        val annonces = mixers.firstOrNull { it.nom == t.nom }?.sorties.orEmpty()
        // [monoSeul]: for a caller that writes mono frames at [taux] itself — the card is still found, the format is not negotiated.
        val f = if (monoSeul) listOf(Format(taux, 1)) else formats(annonces, taux)
        if (f.isEmpty()) throw Refus("la carte « ${t.nom} » n'offre aucune sortie en 16 bits mono ou stéréo (elle annonce : " +
            annonces.map { libelle(it) }.distinct().take(6).joinToString(", ") + "). Choisissez une autre sortie dans $OU_CHOISIR.")
        var dernier: Exception? = null
        for (x in f) try { return Ouverte(essaie(t.nom, x), t.nom, x, t.dApres) } catch (e: Exception) { dernier = e }
        throw dernier!!
    }

    /** « 48 kHz 16 bits stéréo », « toute fréquence 16 bits mono », « 44,1 kHz 8 bits non signé mono ». */
    fun libelle(f: Format): String {
        val t = if (f.taux <= 0) "toute fréquence" else (if (f.taux % 1000 == 0) "${f.taux / 1000}" else "${f.taux / 1000},${(f.taux % 1000) / 100}") + " kHz"
        val c = when (f.canaux) { 1 -> "mono"; 2 -> "stéréo"; else -> "${f.canaux} voies" }
        return "$t ${f.bits} bits" + (if (!f.signe) " non signé" else "") + (if (f.grosBoutiste && f.bits > 8) " gros-boutiste" else "") + " $c"
    }

    /**
     * What the system shows, for the operator to copy when the sound to the rig does not open: each mixer, what it is (output,
     * input, volume port), its playback formats; and for [voulue] (the card set for transmit) what would be opened.
     */
    fun diagnostic(mixers: List<Mixer>, voulue: String = "", systeme: String = ""): String {
        val l = ArrayList<String>()
        l += "Sorties son vues par SatMe-PC" + (if (systeme.isNotBlank()) " ($systeme)" else "") + " : ${mixers.size} mixers"
        if (voulue.isBlank()) l += "Carte d'émission réglée : aucune"
        else {
            l += "Carte d'émission réglée : « $voulue »"
            l += when (val c = carte(voulue, mixers)) {
                is Carte.Trouvee -> "→ sortie ouverte : « ${c.nom} »" + (if (c.dApres.isNotEmpty()) " (trouvée d'après « ${c.dApres} »)" else "") + " ; formats essayés : " +
                    formats(mixers.firstOrNull { it.nom == c.nom }?.sorties.orEmpty()).joinToString(", ") { libelle(it) }.ifEmpty { "aucun (pas de 16 bits signé mono ou stéréo)" }
                is Carte.Refusee -> "→ refusée : ${c.message}"
            }
        }
        for (m in mixers) {
            val role = when {
                !m.lu -> "formats non lus (carte en cours d'utilisation)"
                m.sorties.isNotEmpty() && m.entree -> "sortie et entrée"
                m.sorties.isNotEmpty() -> "sortie"
                m.entree -> "entrée seule"
                else -> "ni entrée ni sortie (réglage de volume)"
            }
            val f = m.sorties.filter { it.bits == 16 }.ifEmpty { m.sorties }.map { libelle(it) }.distinct()
            l += "- « ${m.nom} » : $role" + (if (f.isNotEmpty()) " : " + f.take(8).joinToString(", ") + (if (f.size > 8) ", … (${f.size})" else "") else "") +
                (if (m.description.isNotBlank() && m.description != m.nom) " [${m.description}]" else "")
        }
        return l.joinToString("\n")
    }
}
