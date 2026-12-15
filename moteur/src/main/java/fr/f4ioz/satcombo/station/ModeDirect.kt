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
import fr.f4ioz.satcombo.domain.AlignementMontee
import java.util.Locale

/**
 * « Direct (sans satellite) »: the rig worked on the ground from SatMe-PC, now and then — CW (decoder, skimmer, keying),
 * FT4/FT8 and APRS, on the rig's own frequency. The pure part of it: the rules, the words, the usual frequencies.
 *
 * **What the state is.** The station's own « Maintien » (the Doppler loop on hold: nothing is written to the rig for a
 * satellite), which says its name and is therefore kept across the passes: the hand the dial takes goes back to the loop
 * when a followed pass begins, the direct mode does not — it only warns ([avis]) and the operator leaves it himself.
 * Leaving it is « Rendre la main au pilote ». While it is on, what the modules work is the rig's dial, not the satellite
 * followed (which stays followed for the map and the times): contacts are terrestrial, the guard before a satellite
 * transmission expects nothing.
 *
 * **One module at a time** ([ModuleTrafic]) holds as on a satellite, and the rig's mode follows the module the operator
 * activates ([modeVoulu]): written only when the rig's mode cannot serve the module, never a frequency.
 */
object ModeDirect {

    /** The three ways of working offered in direct mode, each an option. */
    enum class Module(val cle: String, val decodeur: ModuleTrafic.Decodeur) {
        CW("cw", ModuleTrafic.Decodeur.CW), FT("ft", ModuleTrafic.Decodeur.FT), APRS("aprs", ModuleTrafic.Decodeur.APRS);
        companion object { fun de(cle: String?): Module? = values().firstOrNull { it.cle == cle?.trim()?.lowercase() } }
    }

    /**
     * The usual frequencies offered in each module's tab, as shortcuts of the dial (one press each, nothing set by itself).
     * IARU region 1 band plan: telegraphy 144,025–144,100 (calling 144,050) and 432,025–432,100 (centre of activity
     * 432,050); FT8 on 144,174 and FT4 on 144,170; APRS on 144,800 in Europe.
     */
    private val RACCOURCIS: Map<Module, List<CadranPoste.Repere>> = mapOf(
        Module.CW to listOf(
            CadranPoste.Repere("CW 2 m", 144_050_000L, "CW", "appel CW (segment 144,025–144,100)"),
            CadranPoste.Repere("CW 70 cm", 432_050_000L, "CW", "centre d'activité CW (segment 432,025–432,100)")),
        Module.FT to listOf(
            CadranPoste.Repere("FT8 2 m", 144_174_000L, "USB-D", "FT8"),
            CadranPoste.Repere("FT4 2 m", 144_170_000L, "USB-D", "FT4")),
        Module.APRS to listOf(
            CadranPoste.Repere("APRS 2 m", 144_800_000L, "FM", "APRS terrestre en Europe")),
    )

    /** Those [modele] can receive, the mode kept only when its dial sets it (USB-D falls back on USB), as [CadranPoste.usuelles]. */
    fun raccourcis(module: Module, modele: String): List<CadranPoste.Repere> {
        val m = CadranPoste.modes(modele)
        return RACCOURCIS.getValue(module).filter { BandesPoste.couvre(modele, it.hz, satellite = false) }.map {
            it.copy(mode = when { it.mode in m -> it.mode; it.mode.removeSuffix("-D") in m -> it.mode.removeSuffix("-D"); else -> "" })
        }
    }

    // ------------------------------------------------------------------ in and out

    /** Why the direct mode cannot be taken now, null when it can: never across a transmission, never from QO-100's hands. */
    fun refus(emet: Boolean, qo100: Boolean): String? = when {
        emet -> "le poste émet : le mode direct ne se prend pas pendant une émission"
        qo100 -> "QO-100 tient le poste : décoche « au poste » dans l'onglet QO-100 d'abord"
        else -> null
    }

    /** The dial's sentence about who has the rig, in direct mode. */
    fun phrase(satellite: String): String =
        "Mode direct (sans satellite) : SatMe-PC ne pilote pas le poste" + (if (satellite.isBlank()) "" else " et ne le reprendra pas tout seul pour $satellite") + "."

    /**
     * The IC-9700 still in satellite mode while in direct mode: SUB (the uplink's band) would transmit, not the dial shown.
     * Null when it is not (or did not say).
     */
    fun alerteSatellite(modeSatellite: Boolean?, bandeSub: String?): String? =
        if (modeSatellite == true) "Le poste est encore en mode satellite : une émission partirait de SUB" + (if (bandeSub.isNullOrBlank()) "" else " ($bandeSub)") +
            ", pas de la fréquence affichée. Quitte le mode satellite (onglet Poste, rang « Sat. ») avant d'émettre."
        else null

    // ------------------------------------------------------------------ the pass that comes

    /** A followed pass, under way or next. */
    data class Passage(val nom: String, val aosMs: Long, val losMs: Long)

    /** What the direct mode says of a pass. [urgent]: near or under way (the question is asked); else only the time, for information. */
    data class Avis(val texte: String, val urgent: Boolean, val enCours: Boolean)

    /** From this long before the rise the question is asked. */
    const val AVANCE_MS = 10 * 60_000L

    /**
     * SatMe-PC does not take the rig back in direct mode: it says the pass and asks. « RS-44 se lève dans 3 min : quitter le
     * mode direct ? », « RS-44 passe en ce moment (jusqu'à 20:30 UTC)… »; before [avanceMs], the time only. Null with no pass known.
     */
    fun avis(p: Passage?, maintenant: Long, avanceMs: Long = AVANCE_MS): Avis? {
        p ?: return null
        val nom = p.nom.ifBlank { "Le satellite suivi" }
        return when {
            maintenant >= p.losMs -> null
            maintenant >= p.aosMs -> Avis("$nom passe en ce moment (jusqu'à ${heure(p.losMs)} UTC) : SatMe-PC ne touche pas au poste. Quitter le mode direct ?", urgent = true, enCours = true)
            p.aosMs - maintenant <= avanceMs -> {
                val s = (p.aosMs - maintenant + 999L) / 1000L
                val dans = if (s < 60L) "moins d'une minute" else "${(s + 30L) / 60L} min"
                Avis("$nom se lève dans $dans : quitter le mode direct ?", urgent = true, enCours = false)
            }
            else -> Avis("Prochain passage suivi : $nom à ${heure(p.aosMs)} UTC (SatMe-PC préviendra, sans reprendre le poste).", urgent = false, enCours = false)
        }
    }

    private fun heure(ms: Long): String = java.time.Instant.ofEpochMilli(ms).toString().substring(11, 16)

    // ------------------------------------------------------------------ the rig's mode follows the module

    /** The family of a rig's mode as it is read (« CW-R », « USB-D », « FM »), null when unknown. */
    fun famille(mode: String?): ModuleTrafic.Famille? {
        val m = mode?.trim()?.uppercase().orEmpty()
        return when {
            m.isEmpty() -> null
            m.startsWith("CW") -> ModuleTrafic.Famille.CW
            m.startsWith("FM") -> ModuleTrafic.Famille.FM
            (m.startsWith("USB") || m.startsWith("LSB")) && m.endsWith("-D") -> ModuleTrafic.Famille.BLU_DONNEES
            m.startsWith("USB") || m.startsWith("LSB") -> ModuleTrafic.Famille.BLU
            else -> null
        }
    }

    /** The mode a module asks of the rig on the ground: CW, USB (data mode when the rig's dial sets it), FM. */
    private fun modeDe(d: ModuleTrafic.Decodeur, modes: List<String>): String? = when (d.voulu) {
        ModuleTrafic.Famille.CW -> "CW"
        ModuleTrafic.Famille.BLU_DONNEES -> if ("USB-D" in modes) "USB-D" else "USB"
        ModuleTrafic.Famille.BLU -> "USB"
        ModuleTrafic.Famille.FM -> "FM"
    }.takeIf { it in modes }

    /** What activating a module does to the rig's mode in direct mode. */
    sealed class Bascule {
        /** The rig's mode already serves the module (or is not known and cannot be set): nothing written. */
        object Rien : Bascule()
        /** [mode] is to be written (the dial's own path). */
        data class Ecrit(val mode: String) : Bascule()
        /** This rig's mode is not set from SatMe-PC: said, nothing written. */
        data class Avertit(val texte: String) : Bascule()
    }

    /**
     * The operator activates the module of [d] in direct mode, the rig being in [actuel] (null: not read) and its dial setting
     * [modes]. A mode that serves the module is left as it is (a rig in LSB stays in LSB for FT8, CW-R stays CW-R).
     */
    fun bascule(d: ModuleTrafic.Decodeur, actuel: String?, modes: List<String>): Bascule {
        val f = famille(actuel)
        if (f != null && f in d.compatibles) return Bascule.Rien
        val voulu = modeDe(d, modes)
            ?: return if (actuel == null) Bascule.Rien
                else Bascule.Avertit("le poste est en $actuel : passe-le toi-même dans le mode qu'il faut pour ${pour(d)} (son mode ne se règle pas d'ici)")
        return Bascule.Ecrit(voulu)
    }

    /** « la CW », « le FT4/FT8 », « l'APRS ». */
    fun pour(d: ModuleTrafic.Decodeur): String = when (d) {
        ModuleTrafic.Decodeur.CW -> "la CW"
        ModuleTrafic.Decodeur.FT -> "le FT4/FT8"
        ModuleTrafic.Decodeur.APRS -> "l'APRS"
        else -> "le module " + d.nom
    }

    /** The tab's line while the module listens and the rig's mode does not serve it; null when it does, or is not read. */
    fun avertissement(d: ModuleTrafic.Decodeur, actuel: String?): String? {
        val f = famille(actuel) ?: return null
        if (f in d.compatibles) return null
        return "le poste est en $actuel : ${pour(d)} n'y passe pas ; change le mode au cadran (onglet Poste), ou relance l'écoute"
    }

    // ------------------------------------------------------------------ the skimmer on the rig's sound

    /** What the skimmer sees through the rig: said once, with the filter's width when the rig told it. */
    fun motFiltre(largeurHz: Int?): String =
        if (largeurHz != null && largeurHz > 0) "Le skimmer ne voit que ce que le filtre du poste laisse passer (ici environ $largeurHz Hz) : élargis le filtre pour voir plus de stations."
        else "Le skimmer ne voit que ce que le filtre du poste laisse passer : un filtre CW étroit montre une station, un filtre large (ou la BLU) toute une tranche de bande."

    /**
     * The dial that brings a note heard at [noteHz] (audio) to the pitch [tonHz], the rig being on [cadranHz] in [mode]: the
     * receive sideband's sign ([AlignementMontee.signeReception]: USB and CW +1, LSB and CW-R −1). Null in a mode where the
     * audio does not follow the dial (FM), or when the note is already there (within [SEUIL_NOTE_HZ]).
     */
    fun cadranPourNote(cadranHz: Long, mode: String?, noteHz: Double, tonHz: Int): Long? {
        val signe = AlignementMontee.signeReception(mode?.removeSuffix("-D")) ?: return null
        val ecart = Math.round(noteHz - tonHz)
        if (Math.abs(ecart) < SEUIL_NOTE_HZ || cadranHz <= 0L) return null
        // The dial moves by ten hertz at the finest.
        return Math.round((cadranHz + signe * ecart) / 10.0) * 10L
    }

    const val SEUIL_NOTE_HZ = 30L

    // ------------------------------------------------------------------ FT4/FT8 on the ground: the same station again

    /**
     * On a satellite an automatic answer never goes twice to the same station in one pass. On the ground there is no pass:
     * the same rule by the hour — a station worked less than [DEJA_CONTACTE_MS] ago (in this mode) is not answered again
     * by itself, and is marked as already worked. The operator's own click is never refused.
     */
    const val DEJA_CONTACTE_MS = 3_600_000L

    /** Since when a contact counts as « already worked » on the ground, [maintenant] being now. */
    fun dejaDepuis(maintenant: Long): Long = maintenant - DEJA_CONTACTE_MS

    // ------------------------------------------------------------------ APRS on the ground

    /**
     * The digipeater path of an APRS frame sent in direct mode until the operator sets another: « WIDE1-1,WIDE2-1 », the
     * convention SatMe already has for the ground ([fr.f4ioz.satcombo.aprs.EmissionKiss.chemin], « TERRE », the TH-D72's TNC).
     * An empty path (direct reach only) is allowed.
     */
    const val CHEMIN_DEFAUT = "WIDE1-1,WIDE2-1"

    /**
     * The path typed, cleaned: at most [CHEMIN_MAX] digipeaters, each a callsign or an alias with an SSID 0–15; satellite
     * aliases (ARISS, RS0ISS…) are refused in direct mode in so many words. (path, null) or (null, why not).
     */
    fun chemin(saisi: String?): Pair<List<String>?, String?> {
        val l = saisi.orEmpty().uppercase(Locale.ROOT).split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        if (l.size > CHEMIN_MAX) return null to "$CHEMIN_MAX relais au plus dans le chemin"
        for (d in l) {
            if (!FORME_RELAIS.matches(d)) return null to "« $d » n'est pas un relais APRS (exemple : WIDE1-1)"
            val ssid = d.substringAfter('-', "0").toIntOrNull() ?: 0
            if (ssid !in 0..15) return null to "« $d » : le SSID va de 0 à 15"
            if (d.substringBefore('-') in ALIAS_SATELLITE) return null to "« $d » est un relais de satellite : pas en mode direct"
        }
        return l to null
    }

    const val CHEMIN_MAX = 2
    private val FORME_RELAIS = Regex("^[A-Z0-9]{1,6}(-[0-9]{1,2})?$")
    private val ALIAS_SATELLITE = setOf("ARISS", "RS0ISS", "APRSAT", "SGATE", "NA1SS")
}
