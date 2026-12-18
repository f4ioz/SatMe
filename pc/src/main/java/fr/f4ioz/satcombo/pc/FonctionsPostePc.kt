/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cat.CivController
import fr.f4ioz.satcombo.cat.PuissancePostes
import fr.f4ioz.satcombo.cat.Ts2000Lien
import fr.f4ioz.satcombo.cat.fonctions.Capacites
import fr.f4ioz.satcombo.cat.fonctions.CapacitesPoste
import fr.f4ioz.satcombo.cat.fonctions.CiblePoste
import fr.f4ioz.satcombo.cat.fonctions.Fonction
import fr.f4ioz.satcombo.cat.fonctions.LigneKenwood
import fr.f4ioz.satcombo.cat.fonctions.PilotageCat
import fr.f4ioz.satcombo.cat.fonctions.PilotageIcom
import fr.f4ioz.satcombo.cat.fonctions.PilotageKenwood
import fr.f4ioz.satcombo.cat.fonctions.ServiceFonctions
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * **The rig's CAT functions in SatMe-PC** (`GET /api/poste/fonctions`, `POST /api/poste/fonction`, `POST /api/poste/fonction/emission`): the same
 * tables, the same economical reading and the same write-then-read-back as TellusMe ([ServiceFonctions] lives in the engine, once), on the line SatMe-PC
 * already holds. **One owner of the port**: nothing here opens a port; every read and write runs as one turn of the CAT loop
 * ([StationPc.tourSurLaLigne]), between two of its rounds, so a Doppler sequence is never crossed.
 *
 * The rigs with a table here: the IC-9700 (CI-V, USB, network or simulated) and the TS-2000 (Kenwood, or simulated). The others (IC-9100, IC-910H,
 * the FT-817 / IC-705 pair, TH-D72) say so: no command is made up for a rig whose table is not written.
 *
 * Transmit-side settings (power, microphone, compressor, VOX, antenna…) follow the owner's decision of 16/11: no TX lock on SatMe-PC, so they are
 * allowed like the rest of the transmit section — but the power stays under the guard's ceiling of the band, every write is read back and written
 * in [journal], and **nothing here keys**: the tables hold no PTT, no CW message, no tuner start (tests).
 */
class FonctionsPostePc(private val station: StationPc, private val horloge: () -> Long = System::currentTimeMillis) {

    /** The last transmit-side writes (newest last), 200 at most: who, what, read back. */
    private val _journal = java.util.Collections.synchronizedList(ArrayList<JSONObject>())
    val journal: List<JSONObject> get() = synchronized(_journal) { _journal.toList() }
    private fun note(o: JSONObject) { synchronized(_journal) { _journal += o; if (_journal.size > 200) _journal.removeAt(0) } }

    /** A Kenwood line made of SatMe-PC's own [Ts2000Lien]: only the commands the table lists leave (the engine's `require(!emet)` stays behind it). */
    private class LigneTs2000(private val lien: Ts2000Lien, private val permis: Set<String>) : LigneKenwood {
        override fun commande(c: String, reponse: Boolean): String? {
            if (c.removeSuffix(";") !in permis) return null
            val r = runBlocking { lien.commande(c, if (reponse) 500 else 40) }
            // A setting answers nothing (""), a refusal « ?; » is no acknowledgement.
            return if (reponse) r else if (r == null || r.startsWith("?")) null else ""
        }
    }

    /**
     * The IC-9700's pilot: the table's, except the output power, which goes through the engine's own TX-band reading and writing
     * ([CivController.readRfPowerTxEtBande], [CivController.setRfPowerTx]): in satellite mode the band that transmits is SUB, not the one selected.
     */
    private class PilotageIc9700(private val civ: CivController) : PilotageCat {
        private val base = PilotageIcom(civ, CapacitesPoste.IC9700)
        override val capacites: Capacites get() = CapacitesPoste.IC9700
        override fun lis(f: Fonction): Int? = if (f.id == "puissance") runBlocking { civ.readRfPowerTxEtBande().first } else base.lis(f)
        override fun ecris(f: Fonction, v: Int): Boolean = if (f.id == "puissance") runBlocking { civ.setRfPowerTx(v) } else base.ecris(f, v)
    }

    /** The rig in use as the tables see it: its id ("IC9700", "TS2000", or the model's own id when it has no table). */
    fun posteId(): String = station.etat.value.catModele

    private val sansTable = mapOf(
        "IC9100" to ("Icom IC-9100" to "pas de table de fonctions pour l'IC-9100 dans cette version : aucune commande n'est écrite sans sa documentation"),
        "IC910" to ("Icom IC-910H" to "pas de table de fonctions pour l'IC-910H dans cette version : aucune commande n'est écrite sans sa documentation"),
        "PAIRE" to ("FT-817 / IC-705" to "pas de table de fonctions pour le FT-817 ni l'IC-705 dans cette version : aucune commande n'est écrite sans sa documentation"),
        "THD72" to ("Kenwood TH-D72" to "pas de table de fonctions pour le TH-D72 dans cette version : son panneau (bandes A et B) garde ses commandes"),
    )

    private fun capacitesDe(id: String): Capacites = when (id) {
        "IC9700", "TS2000" -> CapacitesPoste.de(id)
        else -> sansTable[id]?.let { (nom, pourquoi) -> Capacites(id, nom, emptyList(), pourquoi) } ?: CapacitesPoste.AUCUN
    }

    private val cible = object : CiblePoste {
        override val pilotage: PilotageCat?
            get() = when (posteId()) {
                "IC9700" -> PilotageIc9700(station.civCat)
                "TS2000" -> station.lienTs2000Cat()?.let { PilotageKenwood(LigneTs2000(it, CapacitesPoste.TS2000.autorisesKw)) }
                else -> null
            }
        override val connecte: Boolean get() = station.etat.value.catConnecte
        override val frequence: Long? get() = station.frequenceTxFonctions()
        override fun <T> tour(bloc: () -> T): T {
            // `tourSurLaLigne` needs a non-null result to tell a refused turn from a made one.
            val r = station.tourSurLaLigne { arrayOf<Any?>(bloc()) } ?: throw IllegalStateException("la boucle CAT n'a pas pris la demande")
            @Suppress("UNCHECKED_CAST") return r[0] as T
        }
    }

    /**
     * What the power function may be set to on the band that transmits: the guard's ceiling (Réglages › Émission) or, with none set, the rig's full
     * power there — in the function's own unit (watts for the TS-2000, the 0–255 knob of an Icom). Null when the band is not known.
     */
    private fun plafond(poste: String, hz: Long?): Int? {
        val modele = if (poste == "TS2000") "TS2000" else "IC9700"
        val rig = PuissancePostes.maxWatts(modele, hz) ?: return null
        val w = minOf(station.garde.limite() ?: rig, rig)
        return if (poste == "TS2000") Math.floor(w + 1e-9).toInt() else PuissancePostes.niveauIcom(modele, w, hz)
    }

    val service = ServiceFonctions({ if (posteId() in setOf("IC9700", "TS2000")) cible else null }, ::posteId, ::plafond, ::note, horloge,
        capacitesDe = ::capacitesDe, sansLigne = "ce poste n'est pas piloté par une ligne que SatMe-PC tient")

    /** `GET /api/poste/fonctions`: the table of the rig in use and its state ([groupes] null: every group). */
    fun json(groupes: Set<fr.f4ioz.satcombo.cat.fonctions.Groupe>?, compact: Boolean, frais: Boolean): JSONObject =
        service.json(groupes, compact, frais).put("simule", station.etat.value.catSimule)
            // The ceiling of the power function on the band that transmits (its own unit): the page keeps the slider under it.
            .put("plafonds", JSONObject().also { o -> if (posteId() in setOf("IC9700", "TS2000")) plafond(posteId(), station.frequenceTxFonctions())?.let { o.put("puissance", it) } })

    /** The journal of the transmit-side writes, newest last. */
    fun journalJson(): JSONObject = JSONObject().put("ok", true).put("journal", JSONArray(journal))

    /** `POST /api/poste/fonction[/emission]`. [local]: this PC's own page (the VOX and break-in stay on this PC). [qui]: for the journal. */
    fun ecris(id: String?, v: String?, emission: Boolean, local: Boolean, qui: String, surPlacePermis: Boolean = local): JSONObject =
        service.ecris(id, v, emission, local, qui, surPlacePermis)
}
