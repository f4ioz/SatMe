/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.BandesPoste
import org.json.JSONArray
import org.json.JSONObject

/**
 * The manual dial of the « Poste » tab, its pure part: what the operator typed read as a frequency, a step up or
 * down (by the step chosen, or by one digit), what the connected rig offers (bands, modes, two receivers), the usual
 * frequencies and the operator's own memories, and **who has the rig** — the Doppler loop, QO-100, a transmission, or
 * the operator's hand — hence whether a frequency may be written now and why not.
 *
 * Receive side only: nothing in here keys a rig, and nothing is written while it transmits.
 */
object CadranPoste {

    /** The steps offered (Hz). */
    val PAS = listOf(10L, 100L, 1_000L, 5_000L, 12_500L, 25_000L)

    /** The weight of the dial's smallest digit shown (Hz) and of its largest (1 GHz). */
    const val POIDS_MIN = 10L
    const val POIDS_MAX = 1_000_000_000L

    // ------------------------------------------------------------------ what was typed

    private val FORME = Regex("""^([0-9]+(?:[.][0-9]+)*)(mhz|khz|hz|m|k)?$""")

    /**
     * What the operator typed, in Hz: « 145.500 », « 435,61 », « 145500 » (kHz), « 145500000 » (Hz), « 14074 kHz »,
     * « 1296.2 MHz », « 145.500.000 ». A whole number with no unit is read the way the rig can tune ([couvre]), megahertz
     * first, then kilohertz, then hertz; when none fits, megahertz for a number with a decimal part or below 3000, kilohertz
     * below 3 000 000, hertz above (the band check then says why not). Null when it is not a frequency.
     */
    fun analyse(saisie: String, couvre: (Long) -> Boolean = { true }): Long? {
        val s = saisie.lowercase().filterNot { it.isWhitespace() || it == ' ' || it == ' ' || it == '_' }.replace(',', '.')
        val m = FORME.matchEntire(s) ?: return null
        val nombre = m.groupValues[1]
        val unite = m.groupValues[2]
        val points = nombre.count { it == '.' }
        // Several separators: the digits were grouped by three (145.500.000), it is a count of hertz.
        if (points > 1) {
            if (unite.isNotEmpty() && unite != "hz") return null
            return nombre.replace(".", "").toLongOrNull()?.takeIf { it in 1..99_999_999_999L }
        }
        val v = nombre.toBigDecimalOrNull() ?: return null
        fun hz(facteur: Long): Long? = runCatching { v.multiply(java.math.BigDecimal(facteur)).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact() }
            .getOrNull()?.takeIf { it in 1..99_999_999_999L }
        when (unite) {
            "mhz", "m" -> return hz(1_000_000L)
            "khz", "k" -> return hz(1_000L)
            "hz" -> return if (points == 0) hz(1L) else null
        }
        // A decimal part with no unit is megahertz, always: only a whole number is tried as kilohertz or hertz.
        val candidats = if (points == 1) listOfNotNull(hz(1_000_000L)) else listOfNotNull(hz(1_000_000L), hz(1_000L), hz(1L))
        candidats.firstOrNull(couvre)?.let { return it }
        val entier = v.toLong()
        return when {
            points == 1 || entier < 3_000L -> hz(1_000_000L)
            entier < 3_000_000L -> hz(1_000L)
            else -> hz(1L)
        }
    }

    // ------------------------------------------------------------------ steps

    /** One notch of the step [pasHz] from [hz]: the next line of the step's grid above ([sens] > 0) or below. */
    fun pas(hz: Long, pasHz: Long, sens: Int): Long {
        if (pasHz <= 0L || sens == 0) return hz
        val bas = Math.floorDiv(hz, pasHz) * pasHz
        val r = if (sens > 0) bas + pasHz else if (bas == hz) hz - pasHz else bas
        return r.coerceAtLeast(0L)
    }

    /** One notch of one digit of the dial, of weight [poidsHz] (10 Hz … 1 GHz): the other digits stay as they are. */
    fun chiffre(hz: Long, poidsHz: Long, sens: Int): Long {
        if (poidsHz !in POIDS_MIN..POIDS_MAX || sens == 0) return hz
        return (hz + (if (sens > 0) poidsHz else -poidsHz)).coerceAtLeast(0L)
    }

    // ------------------------------------------------------------------ what the rig offers

    /** A place the dial goes to in one press: a band's button, a usual frequency, a memory. [mode] "" leaves the mode as it is. */
    data class Repere(val nom: String, val hz: Long, val mode: String = "", val quoi: String = "")

    /** Where a band's button goes when the operator has not been on that band yet: the band's usual meeting point. */
    private val ENTREES_VUSHF = listOf(
        Repere("2 m", 145_500_000L, "FM"), Repere("70 cm", 433_500_000L, "FM"), Repere("23 cm", 1_296_200_000L, "USB"))

    /** The HF bands of a rig that has them: the bottom of each band (IARU region 1), the mode left as it is. */
    private val ENTREES_HF = listOf(
        Repere("80 m", 3_500_000L), Repere("40 m", 7_000_000L), Repere("20 m", 14_000_000L), Repere("15 m", 21_000_000L),
        Repere("10 m", 28_000_000L), Repere("6 m", 50_000_000L))

    /** The band buttons of [modele]: only bands the rig covers, the optional ones (a 23 cm module) included. Empty for an unknown rig. */
    fun boutonsBande(modele: String): List<Repere> {
        BandesPoste.bandes(modele) ?: return emptyList()
        return (ENTREES_HF + ENTREES_VUSHF).filter { BandesPoste.couvre(modele, it.hz, satellite = false) }
    }

    /** The band button [hz] belongs to (the stretch of the rig's coverage that holds both), or null. */
    fun bandeDe(modele: String, hz: Long): String? {
        val l = BandesPoste.bandes(modele) ?: return null
        val boutons = boutonsBande(modele)
        // An HF button stands for its own amateur band, a V/U/SHF one for the rig's whole stretch.
        ENTREES_HF.firstOrNull { e -> boutons.contains(e) && hz in e.hz..finHf(e.hz) }?.let { return it.nom }
        return boutons.firstOrNull { b -> b !in ENTREES_HF && l.any { hz in it && b.hz in it && it.basHz >= 100_000_000L } }?.nom
    }

    private fun finHf(debut: Long): Long = when (debut) {
        3_500_000L -> 3_800_000L; 7_000_000L -> 7_200_000L; 14_000_000L -> 14_350_000L; 21_000_000L -> 21_450_000L
        28_000_000L -> 29_700_000L; else -> 52_000_000L
    }

    /** The modes the dial may set on [modele] ("" in the list never; an empty list: this rig's mode is not set from here). */
    fun modes(modele: String): List<String> = when (BandesPoste.cle(modele)) {
        "IC9700" -> listOf("FM", "USB", "LSB", "CW", "CW-R", "AM", "USB-D", "LSB-D", "FM-D")
        "IC9100" -> listOf("FM", "USB", "LSB", "CW", "CW-R", "AM", "USB-D", "LSB-D", "FM-D")
        "IC910" -> listOf("FM", "USB", "LSB", "CW")
        "TS2000", "PAIRE", "FT817", "IC705" -> listOf("FM", "USB", "LSB", "CW", "AM")
        else -> emptyList()
    }

    /** Two receivers the dial can choose between (MAIN and SUB): the IC-9700. */
    fun deuxBandes(modele: String): Boolean = BandesPoste.cle(modele) == "IC9700"

    /**
     * The usual frequencies worth one press, each a well-known one (IARU region 1 band plan, the ISS's published
     * frequencies): nothing doubtful in here.
     */
    val USUELLES = listOf(
        Repere("Appel FM 2 m", 145_500_000L, "FM", "fréquence d'appel FM"),
        Repere("Appel FM 70 cm", 433_500_000L, "FM", "fréquence d'appel FM"),
        Repere("Appel BLU 2 m", 144_300_000L, "USB", "fréquence d'appel BLU"),
        Repere("Appel BLU 70 cm", 432_200_000L, "USB", "fréquence d'appel BLU"),
        Repere("Appel BLU 23 cm", 1_296_200_000L, "USB", "centre d'activité BLU"),
        Repere("Appel CW 2 m", 144_050_000L, "CW", "fréquence d'appel CW"),
        Repere("FT8 2 m", 144_174_000L, "USB-D", "FT8"),
        Repere("APRS", 144_800_000L, "FM", "APRS terrestre en Europe"),
        Repere("APRS par satellite", 145_825_000L, "FM", "APRS par l'ISS et les satellites"),
        Repere("ISS voix et SSTV", 145_800_000L, "FM", "descente de l'ISS (voix, SSTV)"),
        Repere("ISS répéteur", 437_800_000L, "FM", "descente du répéteur de l'ISS"),
    )

    /** Those [modele] can receive; the mode kept only when the rig's dial sets it (USB-D falls back on USB). */
    fun usuelles(modele: String): List<Repere> {
        val m = modes(modele)
        return USUELLES.filter { BandesPoste.couvre(modele, it.hz, satellite = false) }.map {
            it.copy(mode = when {
                it.mode in m -> it.mode
                it.mode.removeSuffix("-D") in m -> it.mode.removeSuffix("-D")
                else -> ""
            })
        }
    }

    // ------------------------------------------------------------------ the operator's memories

    const val MEMOIRES_MAX = 24
    const val NOM_MAX = 24

    /** The memories kept in the settings (a JSON array), read leniently: what is not a memory is left out. */
    fun memoiresDe(json: String?): List<Repere> {
        val a = runCatching { JSONArray(json.orEmpty().ifBlank { "[]" }) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val hz = o.optLong("hz", 0L)
            val nom = nomPropre(o.optString("nom"))
            if (hz <= 0L || nom.isEmpty()) null else Repere(nom, hz, o.optString("mode"))
        }.take(MEMOIRES_MAX)
    }

    fun memoiresVers(l: List<Repere>): String =
        JSONArray().also { a -> l.forEach { a.put(JSONObject().put("nom", it.nom).put("hz", it.hz).put("mode", it.mode)) } }.toString()

    /** A name as it is kept: no control character, no markup, trimmed, [NOM_MAX] characters at most. */
    fun nomPropre(nom: String): String =
        nom.filter { it >= ' ' && it != '<' && it != '>' && it != '"' && it != '&' }.trim().replace(Regex("\\s+"), " ").take(NOM_MAX).trim()

    /** [l] with the memory added (the same name replaced), or why not. */
    fun ajouteMemoire(l: List<Repere>, nom: String, hz: Long, mode: String): Result<List<Repere>> {
        val n = nomPropre(nom)
        if (n.isEmpty()) return Result.failure(IllegalArgumentException("donne un nom à cette mémoire"))
        if (hz <= 0L) return Result.failure(IllegalArgumentException("pas de fréquence à garder : le cadran n'a pas encore lu le poste"))
        val sans = l.filterNot { it.nom.equals(n, ignoreCase = true) }
        if (sans.size >= MEMOIRES_MAX) return Result.failure(IllegalArgumentException("$MEMOIRES_MAX mémoires au plus : retires-en une d'abord"))
        return Result.success(sans + Repere(n, hz, mode))
    }

    fun retireMemoire(l: List<Repere>, nom: String): List<Repere> = l.filterNot { it.nom.equals(nomPropre(nom), ignoreCase = true) }

    // ------------------------------------------------------------------ who has the rig

    /** Who has the rig now, as the dial says it. */
    enum class Tenue { ABSENT, EMISSION, QO100, PILOTE, MAIN, LIBRE }

    /**
     * What the station says now. [occupe]: why SatMe-PC needs the rig (a pass near or under way, the Doppler loop, an
     * agenda entry, the SSTV autopilot…), null when it does not. [mainPrise]: the Doppler loop is on hold (« Maintien »),
     * by the dial's « Reprendre la main » or by the operator's own button.
     */
    data class Situation(
        val connecte: Boolean,
        val emet: Boolean = false,
        val qo100: Boolean = false,
        val pilote: Boolean = false,
        val occupe: String? = null,
        val mainPrise: Boolean = false,
        val satellite: String = "",
    )

    fun tenue(s: Situation): Tenue = when {
        !s.connecte -> Tenue.ABSENT
        s.emet -> Tenue.EMISSION
        s.qo100 -> Tenue.QO100
        s.mainPrise -> Tenue.MAIN
        s.pilote || s.occupe != null -> Tenue.PILOTE
        else -> Tenue.LIBRE
    }

    /** May the operator take the rig back from here? Only from the Doppler loop and the pass it prepares: never from a transmission, never from QO-100. */
    fun peutReprendre(s: Situation): Boolean = tenue(s) == Tenue.PILOTE

    /** The one sentence the dial shows about who has the rig. */
    fun phrase(s: Situation): String = when (tenue(s)) {
        Tenue.ABSENT -> "Poste non connecté : le cadran attend la liaison CAT (Réglages › Poste et rotor)."
        Tenue.EMISSION -> "Le poste émet : le cadran ne change rien pendant une émission."
        Tenue.QO100 -> "QO-100 tient le poste : le cadran de l'onglet QO-100 le règle (« au poste » décoché, il revient ici)."
        Tenue.MAIN -> if (s.satellite.isBlank()) "Tu as la main : le pilotage Doppler est en pause."
            else "Tu as la main : le pilotage Doppler de ${s.satellite} est en pause."
        Tenue.PILOTE -> if (s.pilote) "SatMe-PC pilote le poste pour ${s.satellite.ifBlank { "le satellite suivi" }} (Doppler)."
            else "SatMe-PC garde le poste : ${s.occupe.orEmpty()}."
        Tenue.LIBRE -> "Le poste est libre : le cadran le règle."
    }

    /**
     * Why [hz] (null: the frequency stays) may not be written to [modele] now, null when it may. In that order: no rig,
     * a transmission, QO-100, the Doppler loop (take the rig back first), then the rig's own bands.
     */
    fun refus(s: Situation, modele: String, hz: Long?, mode: String?, sub: Boolean = false): String? {
        when (tenue(s)) {
            Tenue.ABSENT -> return "poste non connecté : rien n'est réglé"
            Tenue.EMISSION -> return "le poste émet : la fréquence et le mode ne se changent pas pendant une émission"
            Tenue.QO100 -> return "QO-100 tient le poste : règle la fréquence dans l'onglet QO-100"
            Tenue.PILOTE -> return (if (s.pilote) "SatMe-PC pilote le poste pour ${s.satellite.ifBlank { "le satellite suivi" }}" else "SatMe-PC garde le poste (${s.occupe.orEmpty()})") +
                " : « Reprendre la main » d'abord"
            Tenue.MAIN, Tenue.LIBRE -> {}
        }
        if (hz == null && mode.isNullOrBlank()) return "rien à régler : une fréquence ou un mode"
        if (sub && !deuxBandes(modele)) return "ce poste n'a qu'un récepteur : pas de bande secondaire"
        if (hz != null) {
            if (hz <= 0L) return "fréquence illisible"
            BandesPoste.refus(modele, hz, satellite = false)?.let { return it }
        }
        if (!mode.isNullOrBlank() && mode !in modes(modele))
            return if (modes(modele).isEmpty()) "le mode de ce poste ne se règle pas d'ici" else "mode $mode inconnu de ce poste (${modes(modele).joinToString(", ")})"
        return null
    }

    // ------------------------------------------------------------------ MAIN and SUB, satellite mode (IC-9700)

    /**
     * The three gestures on the rig's two receivers: satellite mode left or taken again, MAIN and SUB exchanged, the
     * other receiver moved to the free band. Each one changes **which VFO would transmit**: one click of the operator
     * each time, never by itself, never while the rig transmits or the Doppler loop drives it.
     */
    enum class Manoeuvre { SATELLITE, ECHANGE, DETOUR }

    /**
     * What the rig said of its two receivers: the band each holds (a band button's name, null when not read), satellite
     * mode (null: not read), and the bands the rig **confirmed** it has ([presentes]: its own band register answered).
     */
    data class DeuxRecepteurs(val main: String?, val sub: String?, val satellite: Boolean?, val presentes: Set<String> = emptySet())

    /** One way out offered when the band asked is held by the other receiver. [libre]: where the other receiver goes (DETOUR). */
    data class Proposition(val manoeuvre: Manoeuvre, val texte: String, val libre: String? = null)

    /** « le 2 m », « le 70 cm ». */
    fun le(bande: String?): String = if (bande.isNullOrBlank()) "une autre bande" else "le $bande"

    /** Does the other receiver hold [bande], asked for the receiver [sub] (false: MAIN)? */
    fun bandePrise(r: DeuxRecepteurs, sub: Boolean, bande: String): Boolean = (if (sub) r.main else r.sub) == bande

    /**
     * [bande] is asked for one receiver ([sub]: SUB, else MAIN) on a rig that never has both on one band. Empty when the
     * other receiver does not hold it: the band is simply tuned. Else what the dial offers, the default first:
     *
     *  1. **the exchange** of MAIN and SUB: it always puts the band asked on the receiver that asked;
     *  2. **the other receiver moved to the free band** (with 2 m, 70 cm and 23 cm one is always free), which keeps the
     *     asking receiver's own… receiver: offered only out of satellite mode (there SUB is the uplink: it is not sent
     *     to a third band from here), only when this receiver's own band is known, and only towards a band the rig
     *     confirmed it has (a rig without its 23 cm module is offered the exchange alone).
     */
    fun propositions(r: DeuxRecepteurs, sub: Boolean, bande: String, ordre: List<String> = listOf("2 m", "70 cm", "23 cm")): List<Proposition> {
        if (!bandePrise(r, sub, bande)) return emptyList()
        val moi = if (sub) "SUB" else "MAIN"
        val autre = if (sub) "MAIN" else "SUB"
        val mienne = if (sub) r.sub else r.main
        val l = ArrayList<Proposition>()
        l += Proposition(Manoeuvre.ECHANGE, "Échanger MAIN ⇄ SUB ($moi prend ${le(bande)}" + (if (mienne != null) ", $autre ${le(mienne)})" else ")"))
        val libre = if (r.satellite == false && mienne != null) ordre.firstOrNull { it != bande && it != mienne && it in r.presentes } else null
        if (libre != null) l += Proposition(Manoeuvre.DETOUR, "Déplacer $autre sur ${le(libre)} (libère ${le(bande)} pour $moi)", libre)
        return l
    }

    /** The sentence that goes with the offers: why the band was not simply tuned. */
    fun pourquoiPrise(sub: Boolean, bande: String): String =
        "${if (sub) "MAIN" else "SUB"} tient déjà ${le(bande)}, et l'IC-9700 n'a jamais ses deux récepteurs sur la même bande."

    /** The receiver that would transmit, as far as the rig said: SUB (the uplink) in satellite mode, MAIN out of it. Null when not read. */
    fun emettrait(satellite: Boolean?): String? = when (satellite) { true -> "SUB"; false -> "MAIN"; null -> null }

    /**
     * Why a gesture on the two receivers is refused now, null when it may be done: a rig with two receivers, connected,
     * not transmitting, not QO-100's, and not driven by the Doppler loop (« Reprendre la main » first).
     */
    fun refusManoeuvre(s: Situation, modele: String): String? {
        if (!deuxBandes(modele)) return "ce poste n'a ni MAIN et SUB ni mode satellite à régler d'ici"
        return when (tenue(s)) {
            Tenue.ABSENT -> "poste non connecté : rien n'est changé"
            Tenue.EMISSION -> "le poste émet : MAIN, SUB et le mode satellite ne se touchent pas pendant une émission"
            Tenue.QO100 -> "QO-100 tient le poste : rien n'est changé d'ici"
            Tenue.PILOTE -> (if (s.pilote) "SatMe-PC pilote le poste pour ${s.satellite.ifBlank { "le satellite suivi" }}" else "SatMe-PC garde le poste (${s.occupe.orEmpty()})") +
                " : « Reprendre la main » d'abord"
            Tenue.MAIN, Tenue.LIBRE -> null
        }
    }

    /**
     * What was done, in one line, [r] being the rig **after** the gesture. [bande]: the band that was asked (DETOUR),
     * [sub]: for which receiver. Always ends with the receiver that would transmit now.
     */
    fun dit(m: Manoeuvre, r: DeuxRecepteurs, sub: Boolean = false, bande: String? = null): String {
        val quoi = when (m) {
            Manoeuvre.SATELLITE -> if (r.satellite == true) "Mode satellite repris" else "Mode satellite quitté"
            Manoeuvre.ECHANGE -> "MAIN et SUB échangés : MAIN est sur ${le(r.main)}, SUB sur ${le(r.sub)}"
            Manoeuvre.DETOUR -> "${if (sub) "MAIN" else "SUB"} déplacé sur ${le(if (sub) r.main else r.sub)} pour libérer ${le(bande)}"
        }
        return quoi + when (r.satellite) {
            true -> " ; en mode satellite c'est SUB (${r.sub ?: "bande non lue"}) qui émettrait."
            false -> " ; c'est MAIN (${r.main ?: "bande non lue"}) qui émettrait."
            null -> "."
        }
    }

    /**
     * The warning shown while a satellite is followed. [garde]: what the guard before a satellite transmission says now
     * ([GardeBandeTx], the rig read by the CAT loop) — its refusal is the warning, whoever moved the rig, and a rig it read
     * where the uplink is needs none. Else (nothing read yet, or nothing expected below the horizon), once the dial left
     * satellite mode or moved the receivers ([change], until the loop drives again) and the loop does not drive: what a
     * transmission would do. Null: nothing to warn about.
     */
    fun alerteSatellite(s: Situation, satellite: Boolean?, bandeMain: String?, change: Boolean = false, garde: GardeBandeTx.Verdict? = null): String? {
        if (garde is GardeBandeTx.Verdict.Refus && s.connecte) return garde.message
        if (garde is GardeBandeTx.Verdict.Conforme) return null
        if (!change || s.satellite.isBlank() || tenue(s) !in setOf(Tenue.MAIN, Tenue.LIBRE)) return null
        val suite = if (tenue(s) == Tenue.MAIN) " SatMe-PC relit le poste avant d'émettre vers ${s.satellite} et refuse tant qu'il n'est pas en ordre : rends la main au pilote (il remet le poste en ordre)."
            else " Sous l'horizon, SatMe-PC ne vérifie pas le poste : le pilote le remettra en ordre au prochain passage suivi ; d'ici là, regarde le poste avant d'émettre vers ${s.satellite}."
        return if (satellite == false) "Le poste n'est plus en mode satellite : une émission partirait de MAIN" + (if (bandeMain != null) " ($bandeMain)" else "") +
            ", pas de la montée de ${s.satellite}." + suite
        else "MAIN et SUB ne sont plus ceux que SatMe-PC avait réglés pour ${s.satellite} : une émission partirait d'une autre bande que la montée calculée." + suite
    }

    // ------------------------------------------------------------------ the hand given back

    /** The dial took the rig at [ms], the satellite followed then being [catnum] (null: none). */
    data class Prise(val ms: Long, val catnum: Int?)

    /**
     * The hand the dial took is given back to the Doppler loop — as it would have run with no dial — when a followed
     * pass begins (its window opened after the hand was taken) or another satellite is followed. What is said then, or
     * null when the operator keeps the hand. A hand taken during a pass is kept until that pass is over.
     */
    fun rend(p: Prise, catnumSuivi: Int?, passageEnCours: Boolean, debutMs: Long?, nomPassage: String): String? = when {
        catnumSuivi != null && catnumSuivi != p.catnum -> "Un autre satellite est suivi : SatMe-PC a repris le pilotage du poste."
        passageEnCours && debutMs != null && debutMs > p.ms ->
            "Le passage de ${nomPassage.ifBlank { "le satellite suivi" }} commence : SatMe-PC a repris le pilotage du poste."
        else -> null
    }
}
