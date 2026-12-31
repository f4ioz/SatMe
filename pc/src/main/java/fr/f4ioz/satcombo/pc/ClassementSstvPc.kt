/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.SatPass
import fr.f4ioz.satcombo.demo.ApiClassementSstv
import fr.f4ioz.satcombo.domain.CampagneSstv
import fr.f4ioz.satcombo.sstv.Appris
import fr.f4ioz.satcombo.sstv.ClassementGalerie
import fr.f4ioz.satcombo.sstv.LectureIa
import fr.f4ioz.satcombo.sstv.LectureIaFile
import fr.f4ioz.satcombo.sstv.PauseIa
import fr.f4ioz.satcombo.sstv.StyleGenerique
import fr.f4ioz.satcombo.sstv.ZonesSstv
import fr.f4ioz.satcombo.sstv.EvenementSstv
import fr.f4ioz.satcombo.sstv.SerieSstv
import org.json.JSONObject
import java.io.File
import javax.imageio.ImageIO

/**
 * The SSTV gallery sorted on the PC (« Images reçues » by slide, the
 * sheet's « Remplir »), and the series under way: its window from
 * « Activités à venir » (else an Agenda › SSTV campaign), its passes from
 * the station's predictor (worked out again every 10 minutes).
 */
class ClassementSstvPc(
    private val sstv: SstvPc,
    private val station: StationPc,
    private val activites: () -> ActivitesPc?,
    private val autopilote: () -> AutoPiloteSstvPc?,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    /** Reglages of the AI reading (cut, URL, model): set by Main from the SSTV options. */
    @Volatile var reglagesIa: () -> Triple<Boolean, String, String> = { Triple(true, LectureIa.URL_DEFAUT, LectureIa.MODELE_DEFAUT) }

    /** Another decoder receiving a picture now (the second one on QO-100): set by Main. */
    @Volatile var autreRecoit: () -> Boolean = { false }

    val galerie = ClassementGalerie(::pixels)

    /** What this station learnt of the footers, and the AI readings: private files beside the gallery, never published. */
    val appris = Appris(File(sstv.dossier.parentFile ?: sstv.dossier, "sstv-appris.json"))
    val ia = LectureIaFile(LectureIa({ reglagesIa().second }, { reglagesIa().third }), ::pixels,
        File(sstv.dossier.parentFile ?: sstv.dossier, "sstv-ia.json"), coupe = { !reglagesIa().first },
        pause = PauseIa(horloge, ::fenetresDePassage, { occupationRaison() }, { sstv.recoit() || autreRecoit() }, ::charge))
    /** What holds the station now (the auto-pilot, the rig, the rotor), "" free: set by Main. */
    @Volatile var occupationRaison: () -> String = { "" }
    /** The passes of the series' satellite and the followed pass: (AOS, LOS), set by Main for the followed one. */
    @Volatile var fenetresSuivies: () -> List<Pair<Long, Long>> = { emptyList() }

    private fun fenetresDePassage(): List<Pair<Long, Long>> {
        val t = horloge()
        val l = ArrayList(fenetresSuivies())
        serie(t)?.let { s -> val (avenir, faits) = passes(s, t); (avenir + faits).forEach { l += it.aosEpochMs to it.losEpochMs } }
        return l
    }
    init { galerie.iaDans = { s -> serie(horloge())?.let { SerieSstv.dans(it, s) } == true }; galerie.horloge = horloge; galerie.appris = appris; galerie.ia = ia; galerie.registre = StyleGenerique.Registre(File(sstv.dossier.parentFile ?: sstv.dossier, "sstv-styles.json")) }

    /** The processor is busy (a decode, a recording, anything): the AI waits. */
    private fun charge(): Double {
        val b = java.lang.management.ManagementFactory.getOperatingSystemMXBean()
        val l = b.systemLoadAverage
        return if (l < 0) 0.0 else l / b.availableProcessors
    }

    @Volatile private var apprendEn = 0L
    @Volatile private var apprendEnCours = false

    /** Learning from the slides known without being read, in the background, at most once a minute. */
    private fun apprendsEnFond(e: ClassementGalerie.Etat, p: SerieSstv.Prevision?, t: Long) {
        if (apprendEnCours || t - apprendEn < 60_000L || e.restent > 0) return
        apprendEn = t; apprendEnCours = true
        Thread({
            try {
                val m = p?.modele
                val fiable = m != null && m.reperes >= 2 && m.residuS <= 20.0
                val gr = p?.groupes ?: e.groupes
                galerie.decouvre(sstv.dossier, e, gr, fiable)
                galerie.apprends(sstv.dossier, e, gr, fiable)
            } catch (_: Throwable) {} finally { apprendEnCours = false }
        }, "apprentissage-sstv").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    /** `GET /api/sstv/lecture-ia`: the AI reading and the learning, for Settings. */
    fun jsonIa(): JSONObject {
        val e = ia.etat(); val (actif, url, modele) = reglagesIa()
        return JSONObject().put("active", ia.actif()).put("autorisee", actif).put("url", url).put("modele", modele)
            .put("joignable", e.joignable).put("modelePresent", e.modelePresent).put("version", e.version)
            .put("enAttente", ia.enAttente()).put("pause", ia.raisonPause()).put("enCours", ia.enCours).put("lues", ia.toutes().values.count { it.diapo > 0 })
            .put("lot", ia.lot().let { l -> JSONObject().put("total", l.total).put("faits", l.faits).put("moyS", l.moyS).put("etaS", l.etaS).put("debutMs", l.debutMs).put("enCoursDepuisMs", l.enCoursDepuisMs) })
            .put("appris", appris.resume())
    }

    val zones = ZonesSstv(File(sstv.dossier.parentFile ?: sstv.dossier, "sstv-zones.json")).also { galerie.zones = it }

    /** `GET /api/sstv/zones`: the framed zones and what was learnt on each. */
    fun jsonZones(): JSONObject = JSONObject().put("zones", org.json.JSONArray(zones.toutes().map { (k, z) ->
        JSONObject().put("cle", k).put("x", z.x).put("y", z.y).put("w", z.w).put("h", z.h)
            .put("appris", appris.resume().optJSONObject(ZonesSstv.style(k)) ?: JSONObject()) }))

    /**
     * `POST /api/sstv/zone`: the owner framed the number of [nom] (x, y, w, h in the picture's 320-wide
     * coordinates) and says its value [n] of [sur] (0: only the zone): kept for the series, the number set on
     * the picture (« confirmed »), a first example learnt; the other pictures read again.
     */
    fun zoneDefinit(p: (String) -> String): JSONObject {
        val nom = p("nom"); val s = images().firstOrNull { it.fileName == nom } ?: return JSONObject().put("ok", false).put("erreur", "image introuvable")
        val z = ZonesSstv.Zone(p("x").toIntOrNull() ?: -1, p("y").toIntOrNull() ?: -1, p("w").toIntOrNull() ?: 0, p("h").toIntOrNull() ?: 0)
        val n = p("n").toIntOrNull() ?: 0; val sur = p("sur").toIntOrNull() ?: 12
        val serie = p("serie").toIntOrNull() ?: etat().analyses[nom]?.serie ?: 0
        if (!zones.definit(s.satName, serie, z)) return JSONObject().put("ok", false).put("erreur", "zone refusée")
        val k = ZonesSstv.cle(s.satName, serie)
        if (n in 1..99) {
            galerie.numerote(sstv.dossier, images(), nom, n, sur)
            pixels(File(sstv.dossier, nom))?.let { px ->
                appris.apprend(ZonesSstv.style(k), n, appris.zone(fr.f4ioz.satcombo.sstv.LectureDiapo.gris(px.px, px.w, px.h), z.x + z.w, z.y, z.h, z.w), z.h, nom, z.w)
            }
        }
        galerie.relisNonLues()
        return JSONObject().put("ok", true).put("cle", k)
    }

    /** `POST /api/sstv/zone/efface`: a series' zone forgotten (and what was learnt on it). */
    fun zoneEfface(cle: String): JSONObject {
        val r = zones.efface(cle); if (r) { appris.oublie(ZonesSstv.style(cle)); galerie.relisNonLues() }
        return JSONObject().put("ok", r)
    }

    /** `POST /api/sstv/lecture-ia/historique`: the old pictures read by the AI too (on request only). */
    fun lireHistorique(): JSONObject = JSONObject().put("ok", true).put("n", galerie.lireHistorique(sstv.dossier, images()))

    /** `POST /api/sstv/lecture-ia/oublier`: forgets what was learnt (and the AI readings). */
    fun oubliApprentissage(): JSONObject { appris.oublie(); ia.oublie(); galerie.registre?.oublie(); galerie.relance(sstv.dossier, images()); return JSONObject().put("ok", true) }

    /** Its pictures corrected and its copies put together ([CorrectionsSstvPc]). */
    val corrections by lazy { CorrectionsSstvPc(sstv, this) }

    private fun pixels(f: File): ClassementGalerie.Pixels? = runCatching {
        val b = ImageIO.read(f) ?: return null
        ClassementGalerie.Pixels(b.getRGB(0, 0, b.width, b.height, null, 0, b.width), b.width, b.height)
    }.getOrNull()

    private fun images() = sstv.images().filter { it.source != SstvPc.ESSAI }

    /** The gallery sorted now (measures still missing done in the background). */
    fun etat(attendre: Boolean = false): ClassementGalerie.Etat = galerie.etat(sstv.dossier, images(), attendre)

    private var passes: Triple<String, Long, Pair<List<SatPass>, List<SatPass>>>? = null

    /** The series' passes: to come (to its end) and done (since its start), kept 10 minutes. */
    @Synchronized private fun passes(s: SerieSstv.Serie, t: Long): Pair<List<SatPass>, List<SatPass>> {
        val cle = s.catnum.toString() + ":" + s.debutMs + ":" + s.finMs
        passes?.let { (k, quand, l) -> if (k == cle && t - quand < 10 * 60_000L) return l }
        val avenir = if (s.finMs > t) runCatching { station.passagesDe(s.catnum, t - 15 * 60_000L, s.finMs) }.getOrDefault(emptyList()) else emptyList()
        val faits = runCatching { station.passagesDe(s.catnum, s.debutMs - 3_600_000L, minOf(t, s.finMs + 3_600_000L)) }.getOrDefault(emptyList())
        val l = avenir to faits
        passes = Triple(cle, t, l)
        return l
    }

    fun serie(t: Long = horloge()): SerieSstv.Serie? = SerieSstv.choisit(
        runCatching { activites()?.liste() }.getOrNull().orEmpty(), autopilote()?.campagnes.orEmpty(), t)

    /** The events a sheet may be about: the autopilot's campaigns, the SSTV activities announced. */
    fun evenements(): List<EvenementSstv.Evenement> = EvenementSstv.liste(
        runCatching { activites()?.liste() }.getOrNull().orEmpty(), autopilote()?.campagnes.orEmpty())

    /** The autopilot's history, its campaigns. */
    fun traces(): List<CampagneSstv.Trace> = autopilote()?.historique.orEmpty()
    fun campagne(id: String): CampagneSstv.Campagne? = autopilote()?.campagnes?.firstOrNull { it.id == id }

    /** `GET /api/sstv/classement`. */
    fun json(): JSONObject {
        val t = horloge()
        val e = etat()
        val p = prevision(e, t)
        apprendsEnFond(e, p, t)
        return ApiClassementSstv.json(e, p, t) { g -> corrections.api.pourGroupe(g) }
    }

    /** The series under way as the page sees it (its slides, the passes to come); null none. */
    fun prevision(e: ClassementGalerie.Etat = etat(), t: Long = horloge()): SerieSstv.Prevision? = serie(t)?.let {
        val (avenir, faits) = passes(it, t)
        SerieSstv.prevision(it, e, avenir, faits, SerieSstv.elMin(station.settings.minElevDeg.toDouble()), t)
    }

    /** `POST /api/sstv/diapo`, `/api/sstv/groupe`; null when not one of them. */
    fun action(route: String, p: (String) -> String): JSONObject? =
        ApiClassementSstv.action(route, p, sstv.dossier, galerie, images())
}
