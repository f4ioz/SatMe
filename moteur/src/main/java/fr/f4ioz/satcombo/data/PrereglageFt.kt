/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.data

import fr.f4ioz.satcombo.domain.Doppler
import org.json.JSONArray
import org.json.JSONObject

/**
 * « Fréquences FT4/FT8 » by satellite: where the operator puts the rig (receive and transmit) to work FT4 or FT8 through one satellite.
 * A preset is a satellite, a mode, a downlink, an uplink (typed, or **worked out from the satellite's linear transponder** when left empty)
 * and the rig's mode. Those delivered (RS-44 FT4) can be changed and put back; the operator adds, copies and removes his own. A preset
 * joins its satellite's transmitter list ([transmitters]) as one more entry, Doppler corrected on both legs like the others.
 */
object PrereglageFt {
    /** The type of the list entries made from a preset. */
    const val TYPE = "Prereglage"

    val MODES = listOf("FT4", "FT8")

    /** [monteeHz] null: the uplink is read off the satellite's linear transponder ([resout]); [inverse] only counts for a typed uplink. */
    data class Prereglage(
        val id: String, val norad: Int, val nom: String, val mode: String, val descenteHz: Long, val monteeHz: Long?,
        val modePoste: String, val note: String = "", val inverse: Boolean = false,
        /** Delivered with the program / changed from what was delivered (set by [fusion], not kept). */
        val livre: Boolean = false, val modifie: Boolean = false,
    )

    /** What is delivered. RS-44's FT4 downlink was confirmed by the operator (15 Nov. 2026); nothing else is guessed. */
    val LIVRES = listOf(
        Prereglage("rs44-ft4", 44909, "RS-44", "FT4", 435_611_000L, null, "USB-D",
            "Descente FT4 de l'usage (435,611 MHz, celle d'autre logiciel) depuis le 20/11/2026 ; la montée se déduit du transpondeur inverseur.", livre = true))

    /** What is kept: the presets added, those delivered and changed (by id), those delivered and removed. */
    data class Fichier(val ajoutes: List<Prereglage> = emptyList(), val modifies: Map<String, Prereglage> = emptyMap(), val supprimes: Set<String> = emptySet())

    /** Delivered (minus removed, changed as kept) then added. */
    fun fusion(f: Fichier): List<Prereglage> =
        LIVRES.filter { it.id !in f.supprimes }.map { l -> f.modifies[l.id]?.copy(id = l.id, livre = true, modifie = true) ?: l } +
            f.ajoutes.map { it.copy(livre = false, modifie = false) }

    /** Why [p] cannot be kept, or null. */
    fun verifie(p: Prereglage): String? {
        if (!Regex("^[a-z0-9-]{1,40}$").matches(p.id)) return "identifiant illisible"
        if (p.norad !in 1..999_999_999) return "numéro NORAD à donner (le satellite doit être connu du catalogue ou saisi dans Mes satellites)"
        if (p.mode !in MODES) return "mode FT4 ou FT8"
        if (p.descenteHz !in EmetteurPerso.PLAGE_HZ) return "descente invalide (en MHz, de 20 à 12000)"
        if (p.monteeHz != null && p.monteeHz !in EmetteurPerso.PLAGE_HZ) return "montée invalide (en MHz, de 20 à 12000, ou vide : calculée par le transpondeur)"
        if (p.modePoste !in EmetteurPerso.MODES) return "mode du poste inconnu (" + EmetteurPerso.MODES.joinToString(", ") + ")"
        if (p.nom.length > 40 || p.note.length > 200 || Regex("[<>\"]").containsMatchIn(p.nom + p.note)) return "nom ou note trop long (40 / 200 caractères) ou avec des signes interdits"
        return null
    }

    /** What a preset comes to for a satellite whose transmitters are [emetteurs]: the uplink, whether it inverts, and where it comes from. */
    data class Resolution(val monteeHz: Long, val inverse: Boolean, val calculee: Boolean, val transpondeur: String?)

    /** The uplink: the one typed, else the one the satellite's linear transponder holding the downlink gives (null: no such transponder known). */
    fun resout(p: Prereglage, emetteurs: List<Transmitter>): Resolution? {
        p.monteeHz?.let { return Resolution(it, p.inverse, false, null) }
        val marge = 5_000L
        val t = emetteurs.firstOrNull { x ->
            x.isTransponder && x.uplinkLowHz != null && x.downlinkLowHz != null && x.downlinkHighHz != null &&
                p.descenteHz in (minOf(x.downlinkLowHz, x.downlinkHighHz) - marge)..(maxOf(x.downlinkLowHz, x.downlinkHighHz) + marge)
        } ?: return null
        val ul = Doppler.transponderUplinkRest(p.descenteHz, t.downlinkLowHz!!, t.downlinkHighHz!!, t.uplinkLowHz!!, t.uplinkHighHz ?: t.uplinkLowHz, t.invert)
        return Resolution(ul, t.invert, true, t.description)
    }

    /** The mode of the other leg when the satellite inverts: USB goes up as LSB (and the reverse), a data mode staying one. */
    fun modeMontee(modePoste: String, inverse: Boolean): String = if (!inverse) modePoste else when {
        modePoste.startsWith("USB") -> "LSB" + modePoste.removePrefix("USB")
        modePoste.startsWith("LSB") -> "USB" + modePoste.removePrefix("LSB")
        else -> modePoste
    }

    fun estPrereglage(t: Transmitter?): Boolean = t != null && t.type == TYPE

    /**
     * The linear transponder a preset's downlink lies in (the preset is one point of it: the same fixed pair, Doppler on each leg): its
     * bands and its inversion are what FT8/FT4 transmitting checks. Null: [t] is not a preset, or no such transponder is known.
     */
    fun transpondeurDe(t: Transmitter?, emetteurs: List<Transmitter>): Transmitter? {
        if (t == null || t.type != TYPE) return null
        val d = t.downlinkLowHz ?: return null
        val marge = 5_000L
        return emetteurs.firstOrNull { x ->
            x.type != TYPE && x.isTransponder && x.uplinkLowHz != null && x.downlinkLowHz != null && x.downlinkHighHz != null &&
                d in (minOf(x.downlinkLowHz, x.downlinkHighHz) - marge)..(maxOf(x.downlinkLowHz, x.downlinkHighHz) + marge)
        }
    }

    /**
     * The list entries for the presets of [catnum], given [emetteurs] (what the catalogue holds for it): one each, the same fixed pair on
     * both legs (Doppler corrected on each), named « FT4 · préréglage » (numbered when a mode has several).
     */
    fun transmitters(catnum: Int, presets: List<Prereglage>, emetteurs: List<Transmitter>): List<Transmitter> {
        val siens = presets.filter { it.norad == catnum }
        val vus = HashMap<String, Int>()
        return siens.mapNotNull { p ->
            val r = resout(p, emetteurs) ?: return@mapNotNull null
            val n = (vus[p.mode] ?: 0) + 1; vus[p.mode] = n
            Transmitter(
                description = p.mode + " · préréglage" + if (siens.count { it.mode == p.mode } > 1) " $n" else "", mode = p.modePoste,
                uplinkLowHz = r.monteeHz, uplinkHighHz = null, downlinkLowHz = p.descenteHz, downlinkHighHz = null,
                invert = r.inverse, alive = true, type = TYPE)
        }
    }

    // ------------------------------------------------------------ the file

    private fun un(p: Prereglage) = JSONObject().put("id", p.id).put("norad", p.norad).put("nom", p.nom).put("mode", p.mode)
        .put("descenteHz", p.descenteHz).put("monteeHz", p.monteeHz ?: JSONObject.NULL).put("modePoste", p.modePoste)
        .put("note", p.note).put("inverse", p.inverse)

    fun json(f: Fichier): String = JSONObject().put("version", 1).put("ajoutes", JSONArray(f.ajoutes.map { un(it) }))
        .put("modifies", JSONArray(f.modifies.values.map { un(it) })).put("supprimes", JSONArray(f.supprimes.toList())).toString()

    private fun lisUn(o: JSONObject): Prereglage? = runCatching {
        Prereglage(o.getString("id"), o.getInt("norad"), o.optString("nom"), o.getString("mode"), o.getLong("descenteHz"),
            if (o.isNull("monteeHz")) null else o.getLong("monteeHz"), o.optString("modePoste", "USB-D"), o.optString("note"), o.optBoolean("inverse"))
    }.getOrNull()?.takeIf { verifie(it) == null }

    fun lis(texte: String): Fichier = runCatching {
        val o = JSONObject(texte)
        fun liste(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::lisUn) } }.orEmpty()
        Fichier(liste("ajoutes"), liste("modifies").associateBy { it.id },
            o.optJSONArray("supprimes")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty())
    }.getOrDefault(Fichier())
}
