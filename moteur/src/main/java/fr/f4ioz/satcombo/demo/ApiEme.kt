/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.domain.EmeLibration
import fr.f4ioz.satcombo.domain.EmeLune
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the **EME tab** draws: the Moon now, 48 hours of it (elevation, azimuth, Doppler of the echo, the Sun), 30 days of it
 * (distance, path loss against the perigee, declination, the day's highest elevation), the windows of the next 7 days and the
 * next perigees, apogees and phases. A calculation only: nothing keys, nothing moves.
 */
object ApiEme {
    /** The bands of the EME world (MHz), the page's choice; the echo's Doppler goes with the frequency. */
    val BANDES = listOf(50.0, 144.0, 222.0, 432.0, 1296.0, 2320.0, 3400.0, 5760.0, 10368.0)

    private fun r(v: Double, n: Int = 1): Double { val k = Math.pow(10.0, n.toDouble()); return Math.round(v * k) / k }

    /** The meeting places for random digital EME (K1JT, « Recommended Procedures for Random Digital EME ») and the usual JT65 sub-mode. */
    private val PLAN = mapOf(
        50.0 to Triple("50,185 – 50,195 MHz", "50,190 MHz", "JT65A"),
        144.0 to Triple("144,115 – 144,135 MHz (JA : 144,085 ± 10 kHz)", "144,125 MHz", "JT65B"),
        432.0 to Triple("432,060 – 432,070 MHz", "432,065 MHz", "JT65B"),
        1296.0 to Triple("1296,060 – 1296,070 MHz", "1296,065 MHz", "JT65C"),
    )

    fun json(lat: Double, lon: Double, altM: Double, maintenant: Long, bandeMHz: Double, elMin: Double, locator: String = "", dxLocator: String = ""): JSONObject {
        val f = if (bandeMHz in 1.0..30_000.0) bandeMHz else 144.0
        val emin = elMin.coerceIn(-5.0, 60.0)
        val now = EmeLune.point(lat, lon, altM, maintenant, f)
        // The Moon's apparent libration at a station and the Doppler spread it gives at the band (J. Taylor K1JT, 2010; EmeLibration).
        fun lib(p: EmeLune.Point, la: Double, lo: Double, h: Double): JSONObject {
            val w = EmeLibration.tauxRadS(la, lo, h, p.t)
            return JSONObject().put("lib", r(EmeLibration.tauxArcsecS(w), 3)).put("largeur", r(EmeLibration.largeurHz(f, w), 2))
        }
        fun pt(p: EmeLune.Point) = JSONObject().put("az", r(p.az)).put("el", r(p.el)).put("dist", Math.round(p.distKm)).put("degrade", r(p.degradeDb, 2))
            .put("doppler", Math.round(p.dopplerHz)).put("dec", r(p.decDeg)).put("sep", r(p.sepSoleilDeg)).put("soleilAz", r(p.soleilAz)).put("soleilEl", r(p.soleilEl))
            .put("illum", r(p.illumination, 3)).put("leve", p.el >= 0.0).put("delai", r(EmeLune.delaiEcho(p.distKm), 2))
            .put("sepSgr", r(EmeLune.sepSgrA(lat, lon, altM, p.t))).also { o -> lib(p, lat, lon, altM).let { l -> o.put("lib", l.get("lib")).put("largeur", l.get("largeur")) } }
        // 48 hours around now: three hours of the past, the rest ahead, every ten minutes.
        val serie = EmeLune.serie(lat, lon, altM, maintenant - 3 * 3_600_000L, maintenant + 45 * 3_600_000L, 600_000L, f)
        val mois = ArrayList<EmeLune.Point>()
        var t = maintenant - 2 * 86_400_000L
        while (t <= maintenant + 28 * 86_400_000L) { mois += EmeLune.point(lat, lon, altM, t, f); t += 6 * 3_600_000L }
        // The day's highest elevation, the 30 days from the start of today (UTC).
        val jour0 = maintenant - Math.floorMod(maintenant, 86_400_000L)
        val jours = JSONArray()
        for (d in 0 until 30) {
            val debut = jour0 + d * 86_400_000L
            var pic = Double.NEGATIVE_INFINITY
            var k = 0L
            while (k < 86_400_000L) { val el = EmeLune.point(lat, lon, altM, debut + k, f).el; if (el > pic) pic = el; k += 1_800_000L }
            jours.put(JSONObject().put("t", debut).put("elMax", r(pic)).put("dec", r(EmeLune.point(lat, lon, altM, debut + 43_200_000L, f).decDeg)))
        }
        val fen = EmeLune.fenetres(lat, lon, altM, maintenant - 3_600_000L, 7, emin, f)
        val dxc = dxLocator.trim().uppercase().takeIf { it.length >= 4 }?.let { fr.f4ioz.satcombo.location.Maidenhead.centre(it) }
        val o0 = JSONObject()
        PLAN[f]?.let { o0.put("plage", it.first).put("centre", it.second).put("sousMode", it.third) }
        o0.put("largeurs", JSONObject().put("A", 178).put("B", 355).put("C", 711))
        val dxJson = dxc?.let { (dl, dn) ->
            val a = fr.f4ioz.satcombo.domain.Lune.azElDistance(dl, dn, 0.0, maintenant)
            val (dpol, perte) = EmeLune.decalagePolarisation(lat, lon, dl, dn, maintenant)
            val wMoi = EmeLibration.rotationApparente(lat, lon, altM, maintenant); val wDx = EmeLibration.rotationApparente(dl, dn, 0.0, maintenant)
            fun courbe(debut: Long, fin: Long): JSONArray {
                // Dpol, relative libration (µrad/s) and the pair's Doppler spread (Hz), every ten minutes over the window.
                val c = JSONArray(); var tt = debut
                while (tt <= fin) {
                    val a = EmeLibration.rotationApparente(lat, lon, altM, tt); val b = EmeLibration.rotationApparente(dl, dn, 0.0, tt)
                    c.put(JSONArray().put(tt).put(r(EmeLune.decalagePolarisation(lat, lon, dl, dn, tt).first)).put(r(EmeLibration.relatifRadS(a, b) * 1e6, 3))
                        .put(r(EmeLibration.largeurPaireHz(f, a, b), 2)))
                    tt += 600_000L
                }
                return c
            }
            JSONObject().put("loc", dxLocator.trim().uppercase()).put("lat", r(dl, 3)).put("lon", r(dn, 3))
                .put("libDx", r(EmeLibration.tauxArcsecS(EmeLibration.norme3(wDx)), 3)).put("largeurDx", r(EmeLibration.largeurHz(f, EmeLibration.norme3(wDx)), 2))
                .put("relLib", r(EmeLibration.relatifRadS(wMoi, wDx) * 1e6, 3)).put("largeurPaire", r(EmeLibration.largeurPaireHz(f, wMoi, wDx), 2))
                .put("az", r(a[0])).put("el", r(a[1] + fr.f4ioz.satcombo.domain.Astres.refraction(a[1]))).put("decalage", r(dpol)).put("perte", r(perte, 1))
                .put("communes", JSONArray(EmeLune.fenetresCommunes(lat, lon, altM, dl, dn, maintenant - 3_600_000L, 7, emin).filter { it.fin >= maintenant }.map {
                    JSONObject().put("debut", it.debut).put("fin", it.fin).put("tPic", it.tPic).put("elMoi", r(it.elMoi)).put("elDx", r(it.elDx)).put("degrade", r(it.degradeDb, 2))
                        .put("decalage", r(it.decalageDeg)).put("perte", r(it.perteDb, 1)).put("courbe", courbe(it.debut, it.fin)) }))
        }
        return JSONObject().put("plan", o0).put("dx", dxJson ?: JSONObject.NULL).put("ok", true).put("present", true).put("t", maintenant).put("bande", f).put("elMin", emin)
            .put("moi", JSONObject().put("lat", r(lat, 4)).put("lon", r(lon, 4)).put("loc", locator))
            .put("maintenant", pt(now))
            .put("serie", JSONArray(serie.map { JSONArray().put(it.t).put(r(it.az)).put(r(it.el)).put(Math.round(it.dopplerHz)).put(r(it.soleilAz)).put(r(it.soleilEl)) }))
            .put("mois", JSONArray(mois.map { JSONArray().put(it.t).put(Math.round(it.distKm)).put(r(it.degradeDb, 2)).put(r(it.decDeg)).put(r(it.sepSoleilDeg)).put(r(EmeLune.sepSgrA(lat, lon, altM, it.t))) }))
            .put("jours", jours)
            .put("fenetres", JSONArray(fen.filter { it.fin >= maintenant }.map {
                JSONObject().put("debut", it.debut).put("fin", it.fin).put("elMax", r(it.elMax)).put("tElMax", it.tElMax).put("degrade", r(it.degradeDb, 2))
                    .put("sep", r(it.sepSoleilDeg)).put("illum", r(it.illumination, 3)) }))
            .put("evenements", JSONArray(EmeLune.evenements(maintenant, 30).map { JSONObject().put("t", it.t).put("genre", it.genre).put("dist", Math.round(it.distKm)) }))
    }

    /**
     * The link budget of an EME echo (the radar equation for the Moon): what [q] (`bande` MHz, `p` W, `gt`/`gr` dBi, `tsys` K, `pertes` dB,
     * `dist` km) lets one expect for the echo's signal-to-noise ratio in 2500 Hz. [fr.f4ioz.satcombo.domain.LiaisonEme].
     */
    fun liaison(q: Map<String, String>): JSONObject {
        fun d(k: String, v: Double) = q[k]?.replace(',', '.')?.toDoubleOrNull() ?: v
        val r = fr.f4ioz.satcombo.domain.LiaisonEme.calcule(d("bande", 144.0), d("p", 500.0), d("gt", 20.0), d("gr", 20.0), d("tsys", 300.0), d("pertes", 1.0), d("dist", 384_400.0))
        return JSONObject().put("ok", true).put("echoDbm", Math.round(r.echoDbm * 10) / 10.0).put("bruitDbm", Math.round(r.bruitDbm * 10) / 10.0)
            .put("snrDb", Math.round(r.snr2500Db * 10) / 10.0).put("snrBinDb", Math.round(r.snrBinDb * 10) / 10.0)
            .put("snrJt65", Math.round(r.snr2500Db * 10) / 10.0).put("margeJt65Db", Math.round((r.snr2500Db + 25.0) * 10) / 10.0)
            .put("lisible", r.snr2500Db >= -25.0)
    }

    /** The local midnights of [jours] days from the day of [maintenant] in [zone] (the planner's days, as the page counts them). */
    fun debutsJours(maintenant: Long, jours: Int, zone: java.time.ZoneId): List<Long> {
        val j0 = java.time.Instant.ofEpochMilli(maintenant).atZone(zone).toLocalDate()
        return (0 until jours).map { j0.plusDays(it.toLong()).atStartOfDay(zone).toInstant().toEpochMilli() }
    }

    /** The link budget's figures the page sends (`p`, `gt`, `gr`, `tsys`, `pertes`), or none when it sends none. */
    fun stationLiaison(q: Map<String, String>): fr.f4ioz.satcombo.domain.EmePlanificateur.Station? {
        fun d(k: String) = q[k]?.replace(',', '.')?.toDoubleOrNull()
        val p = d("p") ?: return null
        return fr.f4ioz.satcombo.domain.EmePlanificateur.Station(p, d("gt") ?: 20.0, d("gr") ?: 20.0, d("tsys") ?: 300.0, d("pertes") ?: 1.0)
    }

    /**
     * The **EME planner** ([fr.f4ioz.satcombo.domain.EmePlanificateur]): [jours] (14, 30 or 90) days from today, each day's best score
     * (the heat map), the windows ranked best first (the first [n]), alone or in common with [dxLocator]. A calculation only.
     */
    fun plan(lat: Double, lon: Double, altM: Double, maintenant: Long, jours: Int, bandeMHz: Double, elMin: Double, dxLocator: String,
             zone: java.time.ZoneId, station: fr.f4ioz.satcombo.domain.EmePlanificateur.Station? = null, n: Int = 40,
             annule: () -> Boolean = { false }): JSONObject {
        val nj = if (jours in fr.f4ioz.satcombo.domain.EmePlanificateur.DUREES_JOURS) jours else 30
        val f = if (bandeMHz in 1.0..30_000.0) bandeMHz else 144.0
        val emin = elMin.coerceIn(-5.0, 60.0)
        val loc = dxLocator.trim().uppercase()
        val dx = loc.takeIf { it.length >= 4 }?.let { fr.f4ioz.satcombo.location.Maidenhead.centre(it) }
        val p = fr.f4ioz.satcombo.domain.EmePlanificateur.calcule(lat, lon, altM, dx, debutsJours(maintenant, nj, zone), emin, f, station, annule)
        fun fen(w: fr.f4ioz.satcombo.domain.EmePlanificateur.Fenetre) = JSONObject().put("debut", w.debut).put("fin", w.fin).put("tPic", w.tPic)
            .put("elMoi", r(w.elMoi)).put("elDx", w.elDx?.let { r(it) } ?: JSONObject.NULL).put("degrade", r(w.degradeDb, 2)).put("sep", r(w.sepSoleil))
            .put("sepSgr", r(w.sepSgr)).put("largeur", r(w.largeurHz, 1)).put("decalage", w.decalageDeg?.let { r(it) } ?: JSONObject.NULL)
            .put("perte", w.perteDb?.let { r(it, 1) } ?: JSONObject.NULL).put("snr", w.snrEchoDb?.let { r(it, 1) } ?: JSONObject.NULL).put("score", w.score)
            .put("parts", JSONObject().put("elevation", r(w.parts.elevation, 2)).put("degradation", r(w.parts.degradation, 2)).put("ciel", r(w.parts.ciel, 2))
                .put("doppler", r(w.parts.doppler, 2)).put("duree", r(w.parts.duree, 2)).put("polarisation", w.parts.polarisation?.let { r(it, 2) } ?: JSONObject.NULL))
        return JSONObject().put("ok", true).put("present", true).put("t", maintenant).put("jours", nj).put("bande", f).put("elMin", emin)
            .put("commun", p.commun).put("dx", if (dx != null) loc else JSONObject.NULL).put("annule", p.annule)
            .put("dxInvalide", loc.isNotEmpty() && dx == null)
            .put("parJour", JSONArray(p.jours.map { j -> JSONObject().put("t", j.debut).put("score", j.score).put("nb", j.nb)
                .put("ev", JSONArray(j.evenements)).put("tPic", j.meilleure?.tPic ?: JSONObject.NULL) }))
            .put("fenetres", JSONArray(p.classees.filter { it.fin >= maintenant }.take(n).map { fen(it) }))
    }

    /**
     * One EME schedule as a calendar file, the same writer as the passes' ([fr.f4ioz.satcombo.domain.CalendrierPassages]): from [debut]
     * to [fin], with [dxLocator] or alone, its figures worked out again here at the window's best moment.
     */
    fun skedIcs(lat: Double, lon: Double, altM: Double, debut: Long, fin: Long, bandeMHz: Double, dxLocator: String, maintenant: Long): String {
        val f = if (bandeMHz in 1.0..30_000.0) bandeMHz else 144.0
        val loc = dxLocator.trim().uppercase().filter { it.isLetterOrDigit() }.take(8)
        val dx = loc.takeIf { it.length >= 4 }?.let { fr.f4ioz.satcombo.location.Maidenhead.centre(it) }
        val d = minOf(debut, fin); val e = maxOf(debut, fin).coerceAtMost(d + 3 * 86_400_000L)
        val tp = fr.f4ioz.satcombo.domain.EmePlanificateur.meilleurMoment(lat, lon, altM, dx, d, e)
        val w = fr.f4ioz.satcombo.domain.EmePlanificateur.mesure(lat, lon, altM, dx, d, e, tp, f)
        val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        fun v(x: Double, n: Int = 0) = String.format(java.util.Locale.FRANCE, "%.${n}f", x)
        val desc = buildString {
            append("EME ").append(v(f)).append(" MHz").append(if (dx != null) " avec $loc" else "").append('\n')
            append("Au mieux à ").append(hm.format(java.util.Date(tp))).append(" UTC : la Lune à ").append(v(w.elMoi)).append("° chez moi")
            w.elDx?.let { append(", ").append(v(it)).append("° chez $loc") }
            append('\n').append("Dégradation ").append(v(w.degradeDb, 1)).append(" dB · Soleil à ").append(v(w.sepSoleil)).append("° de la Lune")
            if (f < 1000.0) append(" · Sgr A* à ").append(v(w.sepSgr)).append("°")
            append('\n').append("Largeur Doppler ").append(v(w.largeurHz, 1)).append(" Hz")
            w.decalageDeg?.let { append(" · décalage de polarisation ").append(v(it)).append("° (").append(v(w.perteDb ?: 0.0, 1)).append(" dB)") }
            append('\n').append("Note ").append(w.score).append("/100 (planificateur EME de SatMe)")
        }
        val ev = fr.f4ioz.satcombo.domain.CalendrierPassages.Evenement("satme-eme-" + (d / 600_000L) + "-" + (loc.ifEmpty { "seul" }) + "@f4ioz.fr", d, e,
            "EME " + v(f) + " MHz" + (if (dx != null) " · $loc" else "") + " · " + w.score + "/100", desc)
        return fr.f4ioz.satcombo.domain.CalendrierPassages.icsEvenements(listOf(ev), maintenant)
    }

    /**
     * The Moon on the shared map: its sublunar point, the radius of the cap that sees it, its height here and, when [dxLocator] is
     * given, at the correspondent's ([lat]/[lon] null: no station yet, the Moon alone). A calculation only.
     */
    fun carte(lat: Double?, lon: Double?, altM: Double, maintenant: Long, dxLocator: String): JSONObject {
        val s = EmeLune.sousLunaire(maintenant)
        val o = JSONObject().put("ok", true).put("t", maintenant).put("lat", r(s[0], 3)).put("lon", r(s[1], 3)).put("rayon", r(s[2], 3))
            .put("dist", Math.round(fr.f4ioz.satcombo.domain.Lune.equatoriale(maintenant)[2] * 6378.137))
        if (lat != null && lon != null) fr.f4ioz.satcombo.domain.Lune.azElDistance(lat, lon, altM, maintenant).let { a ->
            o.put("moi", JSONObject().put("az", r(a[0])).put("el", r(a[1] + fr.f4ioz.satcombo.domain.Astres.refraction(a[1]))))
        }
        val loc = dxLocator.trim().uppercase().filter { it.isLetterOrDigit() }.take(8)
        loc.takeIf { it.length >= 4 }?.let { fr.f4ioz.satcombo.location.Maidenhead.centre(it) }?.let { (dl, dn) ->
            val a = fr.f4ioz.satcombo.domain.Lune.azElDistance(dl, dn, 0.0, maintenant)
            o.put("dx", JSONObject().put("loc", loc).put("lat", r(dl, 3)).put("lon", r(dn, 3)).put("az", r(a[0]))
                .put("el", r(a[1] + fr.f4ioz.satcombo.domain.Astres.refraction(a[1]))))
        }
        return o
    }

    /**
     * The Moon's rises and sets for the pass list ([fr.f4ioz.satcombo.domain.LuneVisibilite]): every window overlapping the next
     * [heures] hours, with its **real** rise, set and peak even for a Moon already up, and its track in the sky (azimuth, elevation
     * every ten minutes) for the list's little sky. Information only: these rows are not passes (no reminder, no agenda, no tracking).
     */
    fun levers(lat: Double, lon: Double, altM: Double, maintenant: Long, elMin: Double, heures: Int = 24): JSONObject {
        val emin = elMin.coerceIn(-2.0, 60.0)
        val l = fr.f4ioz.satcombo.domain.LuneVisibilite.fenetres(lat, lon, altM, maintenant, maintenant + heures.coerceIn(1, 72) * 3_600_000L, emin)
            .filter { it.coucher > maintenant }
        return JSONObject().put("ok", true).put("t", maintenant).put("elMin", emin).put("fenetres", JSONArray(l.map { w ->
            val trace = JSONArray(); var t = w.lever
            while (true) {
                val a = fr.f4ioz.satcombo.domain.Lune.azElDistance(lat, lon, altM, t)
                trace.put(JSONArray().put(r(a[0])).put(r(a[1] + fr.f4ioz.satcombo.domain.Astres.refraction(a[1]))))
                if (t >= w.coucher) break
                t = minOf(w.coucher, t + 600_000L)
            }
            JSONObject().put("lever", w.lever).put("coucher", w.coucher).put("tPic", w.tPic).put("elPic", r(w.elPic))
                .put("azLever", r(w.azLever)).put("azCoucher", r(w.azCoucher)).put("trace", trace)
        }))
    }

    /** The page's answer when the station has no position yet. */
    fun sansPosition(): JSONObject = JSONObject().put("ok", true).put("present", false).put("raison", "position de la station inconnue (Réglages › Station)")
}
