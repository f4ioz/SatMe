/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.data.AgendaStore
import fr.f4ioz.satcombo.data.LogEntry
import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.domain.TraceSked
import fr.f4ioz.satcombo.location.Maidenhead
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the station page's Agenda, Squares, Timeline and Sked tabs compute,
 * written once: SatMe-PC and the phone give their satellites, position and
 * log; the answers are the same, in the same words.
 */
object ApiCalculs {

    // ------------------------------------------------------------ timeline

    /** One satellite on the timeline: its elevation each minute (negative: below the horizon). */
    class LigneFrise(val sat: TleEntry, val elevations: List<Double>)

    /** The satellites of the timeline: the favourites, the one followed, those of the agenda to come; 30 at most. */
    fun satellitesFrise(tous: List<TleEntry>, favoris: Set<Int>, suivi: TleEntry?, agenda: List<AgendaStore.AgendaEvent>, debut: Long): List<TleEntry> {
        val parNom = { n: String -> tous.firstOrNull { it.name.equals(n, true) } }
        val nums = (favoris + listOfNotNull(suivi?.catalogNumber) + agenda.filter { it.endOrStartMs >= debut }.mapNotNull { parNom(it.satName)?.catalogNumber }).distinct()
        return nums.mapNotNull { n -> tous.firstOrNull { it.catalogNumber == n } }.sortedBy { it.name.uppercase() }.take(30)
    }

    /** Their elevation over [heures] hours from [debut], one value a minute. */
    fun frise(p: PassPredictor, obs: Observer, sats: List<TleEntry>, debut: Long, heures: Int): List<LigneFrise> = sats.map { s ->
        LigneFrise(s, (0 until heures * 60).map { k -> runCatching { p.positionAt(s, obs, debut + k * 60_000L).elevationDeg }.getOrDefault(-90.0) })
    }

    fun friseJson(debut: Long, lignes: List<LigneFrise>): JSONObject = JSONObject().put("debut", debut)
        .put("lignes", JSONArray(lignes.map { l -> JSONObject().put("nom", l.sat.name).put("catnum", l.sat.catalogNumber)
            .put("el", JSONArray(l.elevations.map { Math.round(it * 10) / 10.0 })) }))

    // ---------------------------------------------------------------- skeds

    /** A window both stations see the satellite: when, and how high for each ([catnum], [sat]: whose, when several are asked). */
    class FenetreSked(val deMs: Long, val aMs: Long, val elMoi: Int, val elAutre: Int, val azMoi: Double, val azAutre: Double,
                      val debutTrace: Long, val finTrace: Long, val catnum: Int = 0, val sat: String = "")

    /**
     * The windows of the next 48 hours in which I (above [minElMoi]°) and the
     * station in square [locator] (above [minElAutre]°) both see [sat], a
     * minute at least; null when the square is not one.
     */
    fun sked(p: PassPredictor, sat: TleEntry, moi: Observer, locator: String, minElMoi: Double, minElAutre: Double, maintenant: Long): List<FenetreSked>? =
        skeds(p, listOf(sat), moi, locator, minElMoi, minElAutre, maintenant)

    /**
     * The same for several satellites at once ([fr.f4ioz.satcombo.domain.PlanningSked]), all in time order;
     * over the period [deMs]..[aMs] when given (90 days at most, a warning past 30), else the next 48 hours.
     */
    fun skeds(p: PassPredictor, sats: List<TleEntry>, moi: Observer, locator: String, minElMoi: Double, minElAutre: Double, maintenant: Long,
              deMs: Long = 0L, aMs: Long = 0L, annule: () -> Boolean = { false }): List<FenetreSked>? {
        val lui = fr.f4ioz.satcombo.domain.PlanningSked.correspondant(locator) ?: return null
        val ps = fr.f4ioz.satcombo.domain.PlanningSked
        val l = if (deMs > 0L && aMs > deMs) ps.fenetresPeriode(p, sats, moi, lui.obs, minElMoi, minElAutre, deMs, aMs, annule)
            else ps.fenetres(p, sats, moi, lui.obs, minElMoi, minElAutre, maintenant)
        return l.map { f ->
            FenetreSked(f.deMs, f.aMs, f.moi.maxElevationDeg.toInt(), f.lui.maxElevationDeg.toInt(), f.azMoi, f.azLui, f.debutTrace, f.finTrace, f.catnum, f.satName)
        }
    }

    fun skedJson(f: List<FenetreSked>?): JSONObject =
        if (f == null) JSONObject().put("ok", false).put("erreur", "locator non reconnu")
        else JSONObject().put("ok", true).put("fenetres", JSONArray(f.map { w -> JSONObject().put("de", w.deMs).put("a", w.aMs)
            .put("elMoi", w.elMoi).put("elAutre", w.elAutre).put("azMoi", Math.round(w.azMoi)).put("azAutre", Math.round(w.azAutre))
            .put("debutTrace", w.debutTrace).put("finTrace", w.finTrace)
            .apply { if (w.catnum != 0) put("catnum", w.catnum).put("sat", w.sat) } }))

    /** One window told in full, for the page's panel over it ([fr.f4ioz.satcombo.domain.PlanningSked.Detail]). */
    fun detailSkedJson(d: fr.f4ioz.satcombo.domain.PlanningSked.Detail?): JSONObject {
        if (d == null) return JSONObject().put("ok", false).put("erreur", "fenêtre introuvable : relance la recherche")
        fun cote(c: fr.f4ioz.satcombo.domain.PlanningSked.Cote) = JSONObject().put("aos", c.aosMs).put("tca", c.tcaMs).put("los", c.losMs)
            .put("elMax", Math.round(c.elMax)).put("azAos", Math.round(c.azAos)).put("azTca", Math.round(c.azTca)).put("azLos", Math.round(c.azLos))
        fun ciel(l: List<DoubleArray>) = JSONArray(l.map { q -> JSONArray(listOf(q[0].toLong(), Math.round(q[1] * 10) / 10.0, Math.round(q[2] * 10) / 10.0)) })
        val f = d.f
        return JSONObject().put("ok", true).put("catnum", f.catnum).put("sat", f.satName).put("de", f.deMs).put("a", f.aMs)
            .put("debutTrace", f.debutTrace).put("finTrace", f.finTrace)
            .put("lui", JSONObject().put("locator", d.lui.locator).put("indicatif", d.lui.indicatif).put("lat", d.lui.obs.latDeg).put("lon", d.lui.obs.lonDeg))
            .put("moiCote", cote(d.moi)).put("luiCote", cote(d.luiCote)).put("commune", cote(d.commune))
            .put("elMoiFenetre", Math.round(d.elMaxMoiFenetre)).put("elLuiFenetre", Math.round(d.elMaxLuiFenetre))
            .put("distanceKm", Math.round(d.distanceKm))
            .put("refHz", d.refHz).put("refNom", d.refNom).put("exemple", d.exemple).put("refMonteeHz", d.refMonteeHz)
            .put("doppler", JSONArray(d.doppler.map { x -> JSONObject().put("nom", x.nom).put("t", x.tMs).put("moi", x.descenteMoiHz).put("lui", x.descenteLuiHz).put("montee", x.monteeMoiHz) }))
            .put("frequences", JSONArray(d.frequences))
            .put("cielMoi", ciel(d.cielMoi)).put("cielLui", ciel(d.cielLui))
            .put("courbe", JSONArray(d.courbe.map { JSONArray(listOf(it[0], it[1])) }))
    }

    /** The sked replayed: both skies and the satellite over the earth, every few seconds ([TraceSked]). */
    fun traceSked(p: PassPredictor, sat: TleEntry, moi: Observer, locator: String, deMs: Long, aMs: Long): TraceSked? {
        val ll = Maidenhead.centre(locator.trim()) ?: return null
        return TraceSked.calcule(p, sat, moi, Observer(ll.first, ll.second, 0.0, locator.trim().uppercase()), deMs, aMs)
    }

    fun traceSkedJson(tr: TraceSked?): JSONObject {
        fun r(x: Double, n: Int) = Math.round(x * n) / n.toDouble()
        return if (tr == null) JSONObject().put("ok", false)
        else JSONObject().put("ok", true)
            .put("moi", JSONObject().put("lat", tr.moi.latDeg).put("lon", tr.moi.lonDeg))
            .put("autre", JSONObject().put("lat", tr.autre.latDeg).put("lon", tr.autre.lonDeg))
            .put("points", JSONArray(tr.points.map { q -> JSONArray(listOf(q.t, r(q.azMoi, 10), r(q.elMoi, 10), r(q.azAutre, 10), r(q.elAutre, 10),
                r(q.lat, 100), r(q.lon, 100), Math.round(q.altKm))) }))
    }

    // ------------------------------------------------------- demo planning

    /** The demo planning for the page: the passes (instants in ms; the page puts them in its own zone) and the text to share. */
    fun planningJson(l: List<fr.f4ioz.satcombo.domain.PlanningDemo.Creneau>, texte: String, fiche: fr.f4ioz.satcombo.domain.FichePlanning.Donnees? = null): JSONObject =
        JSONObject().put("ok", true).put("texte", texte).apply {
            if (fiche != null) {
                val fp = fr.f4ioz.satcombo.domain.FichePlanning
                val wa = fp.texteWhatsApp(fiche); val x = fp.texteX(fiche)
                put("joursMax", fr.f4ioz.satcombo.domain.PlanningDemo.JOURS_MAX).put("fin", fiche.aMs).put("tronque", fiche.tronque)
                put("lieu", fiche.lieu).put("lieuAutre", fiche.lieuAutre).put("niveau", fiche.niveau.name).put("avertissement", fp.avertissement(fiche) ?: JSONObject.NULL)
                put("tle", JSONArray(fiche.ages.map { a -> JSONObject().put("sat", a.nom).put("epoch", a.epochMs ?: JSONObject.NULL)
                    .put("ageJ", a.ageMaintenantJ?.let { Math.round(it * 10) / 10.0 } ?: JSONObject.NULL).put("ageFinJ", a.ageFinJ?.let { Math.round(it * 10) / 10.0 } ?: JSONObject.NULL).put("niveau", a.niveau.name) }))
                put("partage", JSONObject().put("wa", wa).put("x", x).put("lienWa", fp.lienWhatsApp(wa)).put("lienX", fp.lienX(x)))
            }
        }.put("passages", JSONArray(l.map { c ->
            val x = c.pass
            JSONObject().put("sat", c.satName).put("catnum", c.catnum).put("aos", x.aosEpochMs).put("tca", c.tcaMs).put("los", x.losEpochMs)
                .put("el", Math.round(x.maxElevationDeg)).put("azAos", Math.round(x.aosAzimuthDeg)).put("azLos", Math.round(x.losAzimuthDeg))
                .put("freq", JSONArray(fr.f4ioz.satcombo.domain.PlanningDemo.resumeFrequences(c.emetteurs)))
                .put("chevauche", JSONArray(c.chevauche.map { JSONObject().put("sat", it.satName).put("de", it.deMs).put("a", it.aMs) }))
        }))

    // ------------------------------------------------------- squares worked

    /**
     * The squares worked (4 characters), from the log: how many contacts,
     * the first one, who, on which satellites, how far; and mine.
     */
    /** [conf]: each grid's confirmations by source ([fr.f4ioz.satcombo.domain.Confirmations]), absent when not read. */
    fun carres(contacts: List<LogEntry>, monLocator: String, obs: Observer?,
               conf: Map<String, Set<fr.f4ioz.satcombo.domain.Confirmations.Source>>? = null): JSONObject {
        val l = contacts.filter { it.theirLocator.length >= 4 && Maidenhead.centre(it.theirLocator.take(4)) != null }
        val parCarre = l.groupBy { it.theirLocator.take(4).uppercase() }
        return JSONObject().put("mon", monLocator.take(4).uppercase()).put("lat", obs?.latDeg ?: JSONObject.NULL).put("lon", obs?.lonDeg ?: JSONObject.NULL)
            .put("champs", parCarre.keys.map { it.take(2) }.distinct().size)
            .put("carres", JSONArray(parCarre.entries.sortedBy { it.key }.map { (k, q) ->
                val centre = Maidenhead.centre(k)
                JSONObject().put("c", k).put("n", q.size).put("premier", q.minOf { it.timeMs }).put("dernier", q.maxOf { it.timeMs })
                    .put("indicatifs", JSONArray(q.map { it.callsign }.distinct().take(12)))
                    .put("sats", JSONArray(q.map { it.satName }.distinct()))
                    .also { o -> conf?.let { m -> o.put("conf", fr.f4ioz.satcombo.domain.Confirmations.json(m[k].orEmpty())) } }
                    .put("km", if (obs != null && centre != null) Math.round(fr.f4ioz.satcombo.sonde.Geo.distanceKm(obs.latDeg, obs.lonDeg, centre.first, centre.second)) else JSONObject.NULL)
            }))
    }

    // ---------------------------------------------------------------- agenda

    /** The agenda as the page shows it: what is to come or under way (an hour back), a hundred at most. */
    fun agendaJson(l: List<AgendaStore.AgendaEvent>, maintenant: Long): JSONArray =
        JSONArray(l.filter { it.endOrStartMs >= maintenant - 3_600_000L }.take(100).map { a ->
            JSONObject().put("id", a.id).put("titre", a.title).put("sat", a.satName).put("de", a.timeMs).put("a", a.endOrStartMs)
                .put("actif", a.enabled).put("type", a.kind).put("note", a.note).put("freq", a.freqHz)
                .put("enCours", a.activeAt(maintenant, 0L))
        })

    /** A pass into the agenda, or out of it when already there; true when put in. */
    fun basculePassage(s: fr.f4ioz.satcombo.plateforme.Stockage, l: List<AgendaStore.AgendaEvent>, p: fr.f4ioz.satcombo.data.SatPass, id: Long): Boolean {
        val deja = l.firstOrNull { it.satName == p.satName && it.covers(p.aosEpochMs, p.losEpochMs, 0L) }
        if (deja != null) AgendaStore.remove(s, deja.id)
        else AgendaStore.put(s, AgendaStore.AgendaEvent(id = id, title = "Passage " + p.satName, timeMs = p.aosEpochMs,
            satName = p.satName, leadMin = 5, endMs = p.losEpochMs))
        return deja == null
    }

    /** A sked into the agenda (its window), as an appointment of kind SKED; with the other station's [indicatif] and a [note] when given. */
    fun skedAgenda(s: fr.f4ioz.satcombo.plateforme.Stockage, sat: TleEntry, locator: String, deMs: Long, aMs: Long, id: Long,
                   indicatif: String = "", note: String = "", avanceMin: Int = 10) {
        val loc = locator.trim().uppercase(); val ind = indicatif.trim().uppercase()
        AgendaStore.put(s, AgendaStore.AgendaEvent(id = id, title = (if (ind.isEmpty()) "Sked $loc" else "Sked $ind ($loc)").take(80),
            timeMs = deMs, satName = sat.name, leadMin = avanceMin.coerceIn(0, 24 * 60), note = note.trim().take(300), endMs = aMs, kind = "SKED"))
    }

    /**
     * Several skeds into the agenda at once (the Sked tab's « Planifier »): each window an
     * appointment of kind SKED with its reminder, the ones already there (same satellite, a
     * sked covering the window) left as they are. Ids follow [id0]. The number put in.
     */
    fun skedsAgenda(s: fr.f4ioz.satcombo.plateforme.Stockage, existants: List<AgendaStore.AgendaEvent>, l: List<Triple<TleEntry, Long, Long>>,
                    locator: String, indicatif: String, note: String, avanceMin: Int, id0: Long): Int {
        var id = maxOf(id0, (existants.maxOfOrNull { it.id } ?: 0L) + 1)
        var n = 0
        for ((sat, de, a) in l) {
            if (existants.any { it.kind == "SKED" && it.satName == sat.name && it.covers(de, a, 0L) }) continue
            skedAgenda(s, sat, locator, de, a, id++, indicatif, note, avanceMin); n++
        }
        return n
    }

    // ------------------------------------------------- a contact afterwards

    /** The modes a contact typed afterwards can carry (the log's, the ADIF's). */
    val MODES_APRES = listOf("FM", "USB", "LSB", "CW", "DATA")

    /** [sat]'s passes over in the last [heures] hours, the newest first: where a contact typed afterwards belongs. */
    fun passagesFinis(p: PassPredictor, sat: TleEntry, obs: Observer, maintenant: Long, heures: Int, minEl: Double): List<fr.f4ioz.satcombo.data.SatPass> =
        runCatching { p.upcomingPasses(sat, obs, maintenant - heures * 3_600_000L, heures, minEl) }.getOrDefault(emptyList())
            .filter { it.aosEpochMs <= maintenant }.sortedByDescending { it.aosEpochMs }

    fun passagesFinisJson(l: List<fr.f4ioz.satcombo.data.SatPass>): JSONObject =
        JSONObject().put("passages", JSONArray(l.map { JSONObject().put("aos", it.aosEpochMs).put("los", it.losEpochMs).put("elMax", Math.round(it.maxElevationDeg)) }))
            .put("modes", JSONArray(MODES_APRES))

    /** When a contact typed afterwards may be: the past, a month back at most (a minute ahead for clocks). */
    fun heureApresValable(t: Long, maintenant: Long): Boolean = t in (maintenant - 31L * 86_400_000L)..(maintenant + 60_000L)

    /**
     * A contact typed afterwards (a paper log, a pass without the keyboard):
     * at [quandMs], on [sat], its az/el where the satellite was then; the
     * mode given, no frequency (the rig said nothing of it then).
     */
    fun contactApres(p: PassPredictor, sat: TleEntry, obs: Observer?, quandMs: Long, indicatif: String, locator: String,
                     rstEnvoye: String, rstRecu: String, note: String, mode: String, monLocator: String): LogEntry {
        val pos = obs?.let { runCatching { p.positionAt(sat, it, quandMs) }.getOrNull() }
        return LogEntry(timeMs = quandMs, satName = sat.name, catnum = sat.catalogNumber,
            azimuthDeg = pos?.azimuthDeg ?: 0.0, elevationDeg = pos?.elevationDeg ?: 0.0,
            myLocator = monLocator, callsign = indicatif.trim().uppercase(), theirLocator = locator.trim().uppercase(),
            rstSent = rstEnvoye.trim(), rstRcvd = rstRecu.trim(), note = note.trim(), mode = mode.trim().uppercase(),
            locatorOrigine = if (locator.isBlank()) "INCONNU" else "SAISI")
    }
}
