/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.station.ModeDirect
import org.json.JSONArray
import org.json.JSONObject

/**
 * « Direct (sans satellite) » for the page (`/api/direct`): the state, the rig's frequency and mode as the manual dial
 * reads them ([CadranPostePc]: one reading for both), the pass that comes ([ModeDirect.avis] — said, never acted upon),
 * and each module's usual frequencies as shortcuts of the dial. Taking and leaving it are [StationPc.prendDirect] and
 * [StationPc.quitteDirect]; the frequencies are set by the dial's own route, one click each.
 *
 * Nothing here transmits, and nothing is written to the rig by reading it.
 */
class ModeDirectPc(
    private val station: StationPc,
    private val cadran: CadranPostePc,
    private val occupation: () -> OccupationPc.Resultat,
    /** Where the decoders' sound comes from now: "sdr" (the dongle), "carte" (a sound card), "" (nothing runs). */
    private val sourceSon: () -> String = { "" },
    /** The filter assumed for the rig's mode (audio Hz, low and high), null when unknown. */
    private val filtre: () -> Pair<Double, Double>? = { null },
    /** The pitch a CW note is brought to (Hz): the CW tab's own. */
    private val tonCw: () -> Int = { 700 },
    /** The APRS path of the ground, as set. */
    private val cheminAprs: () -> String = { ModeDirect.CHEMIN_DEFAUT },
    /** The path typed, kept: null when kept, else why not. */
    private val regleChemin: (String) -> String? = { "pas d'émission APRS sur cette station" },
    /** Why no APRS frame can leave on the ground now, null when one can. */
    private val refusAprs: () -> String? = { null },
    /** The APRS tab's line about the rig's mode (text, done), and whether the APRS decoder listens. */
    private val avisAprs: () -> Pair<String, Boolean>? = { null },
    private val aprsEcoute: () -> Boolean = { false },
) {
    private fun maintenant(): Long = station.etat.value.maintenant.takeIf { it > 0L } ?: System.currentTimeMillis()

    private fun reperes(l: List<fr.f4ioz.satcombo.station.CadranPoste.Repere>) =
        JSONArray(l.map { JSONObject().put("nom", it.nom).put("hz", it.hz).put("mode", it.mode).put("quoi", it.quoi) })

    fun json(): JSONObject {
        val e = station.etat.value
        val o = JSONObject().put("ok", true).put("direct", e.direct).put("connecte", e.catConnecte)
        if (!e.direct) {
            // Out of it only what the button needs: why it could not be taken now (nothing is read off the rig for this).
            ModeDirect.refus(emet = runCatching { station.posteEmet() }.getOrDefault(true) || station.texteCwTenu(),
                qo100 = station.qo100.etat.value.auPoste)?.let { o.put("refus", it) }
            return o
        }
        val c = cadran.json()
        val m = e.catModele
        val oc = occupation()
        val t = maintenant()
        val hz = if (c.isNull("hz")) null else c.optLong("hz")
        val mode = if (c.isNull("mode")) null else c.optString("mode")
        o.put("hz", hz ?: JSONObject.NULL).put("mode", mode ?: JSONObject.NULL)
            .put("modele", m).put("libelle", c.optString("libelle")).put("simule", e.catSimule)
            .put("modeSatellite", c.opt("modeSatellite") ?: JSONObject.NULL).put("emettrait", c.opt("emettrait") ?: JSONObject.NULL)
            .put("alerte", c.optString("alerte")).put("dit", station.directDitRecent())
            .put("satellite", e.suivi?.name.orEmpty())
            .put("son", sourceSon()).put("tonCw", tonCw()).put("cheminAprs", cheminAprs()).put("refusAprs", refusAprs() ?: "")
            .put("motFiltre", ModeDirect.motFiltre(filtre()?.let { (bas, haut) -> Math.round(haut - bas).toInt() }))
            .put("aprsEcoute", aprsEcoute())
            .put("posteAprs", avisAprs()?.let { (texte, fait) -> JSONObject().put("texte", texte).put("fait", fait) } ?: JSONObject.NULL)
            .put("raccourcis", JSONObject().also { r -> ModeDirect.Module.values().forEach { r.put(it.cle, reperes(ModeDirect.raccourcis(it, m))) } })
        ModeDirect.avis(oc.passage?.let { ModeDirect.Passage(it.nom, it.aosMs, it.losMs) }, t)?.let {
            o.put("avis", JSONObject().put("texte", it.texte).put("urgent", it.urgent).put("enCours", it.enCours))
        }
        return o
    }

    /** `on` = 1 takes the direct mode, 0 leaves it (the hand back to the pilot); `note` (audio Hz): the dial that brings that CW note to the pitch. */
    fun action(q: Map<String, String>): JSONObject {
        q["on"]?.let { v ->
            if (v == "1") station.prendDirect()?.let { return json().put("ok", false).put("erreur", it) }
            else station.quitteDirect()
            return json()
        }
        q["chemin"]?.let { c -> return regleChemin(c)?.let { json().put("ok", false).put("erreur", it) } ?: json() }
        q["note"]?.toDoubleOrNull()?.let { note ->
            val o = json()
            if (!o.optBoolean("direct")) return o.put("ok", false).put("erreur", "hors du mode direct")
            val hz = o.optLong("hz", 0L)
            val vers = ModeDirect.cadranPourNote(hz, o.optString("mode"), note, tonCw())
            return o.put("note", JSONObject().put("hz", note).put("vers", vers ?: JSONObject.NULL).put("ton", tonCw()))
        }
        return json().put("ok", false).put("erreur", "geste inconnu")
    }
}
