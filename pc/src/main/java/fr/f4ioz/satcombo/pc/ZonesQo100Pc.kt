/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.ZonesReceptionQo100
import fr.f4ioz.satcombo.domain.ZonesReceptionQo100.Sstv
import fr.f4ioz.satcombo.sstv.RechercheTransponderSstv
import org.json.JSONArray
import org.json.JSONObject

/**
 * The zones in reception on QO-100 for the analyser (`GET /api/qo100/zones`, read at its pace): the main SSTV
 * decoder on the receiver's passband, « QO-100 en parallèle », the SSTV channels, « Décodeurs multiples », the CW
 * skimmer, the SSTV search's zone and its last find. Read only: the states as they are, nothing started or moved.
 */
class ZonesQo100Pc(private val station: StationPc, private val sdr: SdrPc?, private val son: SonStation?,
                   private val canaux: () -> CanauxPc?, private val qo100: Qo100Pc?) {

    /** The zones now; none while QO-100 is not received. */
    fun etat(): Pair<Boolean, ZonesReceptionQo100.Etat> {
        val q = station.qo100.etat.value
        val d = sdr
        val recoit = d != null && d.etat.value.actif && q.aLaCle
        if (!recoit || d == null) return false to ZonesReceptionQo100.Etat(emptyList(), null, null)
        val cadran = q.descenteHz
        val mode = d.modeEffectif()
        val largeur = d.largeurEffective()
        val z = mutableListOf<ZonesReceptionQo100.Zone>()
        val s = son
        if (s != null) {
            val x = s.sstv
            val parSdr = x.sourceActive == SstvPc.SDR || (x.sourceActive == SstvPc.CARTE && s.son.etat.value.appareil == SdrPc.NOM_SOURCE)
            if (x.paralleleEcoute()) z += ZonesReceptionQo100.parallele(cadran, mode, largeur, sstv(s.sstvQo100))
            else if (x.actif && parSdr) z += ZonesReceptionQo100.principal(cadran, mode, largeur, sstv(x))
            // The SSTV channels as their own cards read them.
            runCatching { s.canauxSstv.json().optJSONArray("canaux") }.getOrNull()?.let { a ->
                for (i in 0 until a.length()) {
                    val c = a.optJSONObject(i) ?: continue
                    val st = Sstv(c.optString("mode"), c.optInt("lignes"), c.optInt("hauteur"), if (c.isNull("note")) null else c.optInt("note"))
                    z += ZonesReceptionQo100.canalSstv(c.optInt("id"), c.optLong("hz"), st, c.optString("modeVu"))
                }
            }
        }
        canaux()?.takeIf { it.actif }?.liste?.forEach { c -> z += ZonesReceptionQo100.multiple(c.id, c.cadranHz, c.decodeur, c.mode.name, c.ecoute) }
        if (qo100?.skimmerCw?.actif == true) z += ZonesReceptionQo100.skimmerCw(SkimmerQo100Pc.BAS_HZ, SkimmerQo100Pc.HAUT_HZ)
        var fouille: ZonesReceptionQo100.Fouille? = null
        var trouvaille: ZonesReceptionQo100.Trouvaille? = null
        s?.rechercheLarge?.let { r -> runCatching { r.json() }.getOrNull() }?.let { l ->
            if (l.optBoolean("actif") && l.optBoolean("cherche")) fouille = ZonesReceptionQo100.fouille(cadran, l.optInt("largeurHz"), l.optBoolean("transpondeur"),
                RechercheTransponderSstv.ZONE_HZ.first, RechercheTransponderSstv.ZONE_HZ.last + 1)
            l.optJSONObject("retrouve")?.let { t ->
                trouvaille = ZonesReceptionQo100.trouvaille(cadran, if (t.has("hz")) t.optLong("hz") else null,
                    if (t.has("decalageHz")) t.optLong("decalageHz") else null, t.optString("mode"), t.optLong("depuisS", Long.MAX_VALUE))
            }
        }
        return true to ZonesReceptionQo100.Etat(ZonesReceptionQo100.ordonne(z), fouille, trouvaille)
    }

    fun json(): JSONObject = etat().let { (r, e) -> json(r, e) }

    companion object {
        /** A picture decoder's state, its live mark when it hears something. */
        private fun sstv(x: SstvPc): Sstv {
            val e = x.etat.value
            return Sstv(e.mode, e.lignes, e.hauteur, x.qualite()?.noteEstimee)
        }

        /** The answer: [recoit], the zones in drawing order, the search's zone and find (null when none). */
        fun json(recoit: Boolean, e: ZonesReceptionQo100.Etat): JSONObject {
            val a = JSONArray()
            for (z in e.zones) {
                val o = JSONObject().put("type", z.type.cle).put("bas", z.basHz).put("haut", z.hautHz).put("cadran", z.cadranHz)
                    .put("couleur", z.couleur).put("etiquette", z.etiquette).put("court", z.court).put("nom", z.nom).put("mode", z.mode)
                    .put("principal", z.principal).put("enCours", z.enCours).put("id", z.id).put("ecoute", z.ecoute)
                z.sstv?.let { s ->
                    o.put("lignes", s.lignes).put("hauteur", s.hauteur).put("progres", s.pourcent ?: JSONObject.NULL).put("note", s.note ?: JSONObject.NULL)
                }
                a.put(o)
            }
            return JSONObject().put("recoit", recoit).put("zones", a)
                .put("fouille", e.fouille?.let { JSONObject().put("bas", it.basHz).put("haut", it.hautHz).put("transpondeur", it.transpondeur) } ?: JSONObject.NULL)
                .put("trouvaille", e.trouvaille?.let { JSONObject().put("hz", it.hz).put("mode", it.mode).put("ageS", it.ageS) } ?: JSONObject.NULL)
                .put("dureeTrouvailleS", ZonesReceptionQo100.TROUVAILLE_S)
        }
    }
}
