/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.demo.ReponseWeb
import fr.f4ioz.satcombo.domain.JournalPassage
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64

/**
 * « Publication web » of the telemetry (the kind `telemetrie`, [SitePc.Genre.TELEMETRIE]: « Sur clic » by default, or
 * « Automatique »): one JSON document a satellite and a pass — the satellite, its pass (AOS, LOS, highest elevation, its
 * track), the reception, the counters, every decoded value as a series (its unit, its times), the states, the SSDV
 * pictures as small JPEGs, the voice messages (Codec2 replayed, Ogg/Opus) and, as an option, a short excerpt of the
 * signal, the latest events. The format v1 is in docs/publication-web.md (« Télémétrie »), the same text as the site's.
 *
 * It rides « Publication web »'s queue ([SitePc]: on disk, sent again while the site does not answer, one waiting version
 * a pass — a newer one replaces it), never in the receivers' threads: the document is made by this class's own thread
 * (« Automatique »: at most once every [periodeS] s, and only when something new was decoded) or by the Télémesure tab's
 * « Publier maintenant » (a thread of its own too). Nothing about the station itself: no callsign, no position, no
 * address — only what the satellite sent and when.
 */
class PublicationTelemetrie(
    private val stockage: Stockage,
    private val site: SitePc,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    /** One decoded value: [v] a number (a curve) or [texte] a state; [t] when it was heard (or measured, for a satellite's own series). */
    data class Mesure(val cle: String, val nom: String, val nomEn: String, val groupe: String, val groupeEn: String, val unite: String,
                      val t: Long, val v: Double?, val texte: String? = null, val texteEn: String? = null)

    /** A frame decoded: its satellite (name, NORAD number when known) and its values. */
    data class Lecture(val t: Long, val satellite: String, val norad: Int, val mesures: List<Mesure>)

    /** An SSDV picture: [jpeg] made only when it goes (the missing blocks hatched). */
    class Photo(val cle: String, val satellite: String, val numero: Int, val miseAJour: Long, val pourcent: Int, val complete: Boolean, val jpeg: () -> ByteArray?)

    /** A voice message (Codec2): [son] its sound, Ogg/Opus or WAV, made only when it goes. */
    class Voix(val cle: String, val satellite: String, val debut: Long, val duree: Double, val paquets: Int, val son: () -> Pair<ByteArray, String>?)

    /** The pass of the satellite followed: AOS, LOS, highest elevation, track (az, el). */
    class Passage(val satellite: String, val norad: Int, val aos: Long, val los: Long, val elevationMax: Double?, val trace: List<Pair<Double, Double>>)

    // ------------------------------------------------------------------ what the station gives (set by Main, or the tests)

    @Volatile var lectures: () -> List<Lecture> = { emptyList() }
    @Volatile var photos: () -> List<Photo> = { emptyList() }
    @Volatile var voix: () -> List<Voix> = { emptyList() }
    @Volatile var passage: () -> Passage? = { null }
    /** The counters of the decoders now (`paquets`, `trames`, `crcFaux`, `ssdv`). */
    @Volatile var compteurs: () -> Map<String, Long> = { emptyMap() }
    /** The reception now: `mode`, `debit`, `snrDb`, `derniere` (each when known). */
    @Volatile var reception: () -> JSONObject? = { null }
    /** A short excerpt of the pass's recording (Ogg/Opus) for [satellite] between two times, null when none. */
    @Volatile var extrait: (satellite: String, de: Long, a: Long) -> ByteArray? = { _, _, _ -> null }
    /** Grows with what the decoders heard: something new to send when it moved. */
    @Volatile var signature: () -> Long = { 0L }

    // ------------------------------------------------------------------ settings

    var courbes: Boolean
        get() = stockage.getBoolean(CLE_COURBES, true)
        set(v) { stockage.edit().putBoolean(CLE_COURBES, v).apply() }
    var images: Boolean
        get() = stockage.getBoolean(CLE_IMAGES, true)
        set(v) { stockage.edit().putBoolean(CLE_IMAGES, v).apply() }
    var sons: Boolean
        get() = stockage.getBoolean(CLE_SONS, true)
        set(v) { stockage.edit().putBoolean(CLE_SONS, v).apply() }
    /** A few seconds of the signal itself (Opus): off unless ticked. */
    var extraits: Boolean
        get() = stockage.getBoolean(CLE_EXTRAITS, false)
        set(v) { stockage.edit().putBoolean(CLE_EXTRAITS, v).apply() }
    /** « Automatique »: one document at most every so many seconds. */
    var periodeS: Int
        get() = stockage.getInt(CLE_PERIODE, PERIODE_DEFAUT).coerceIn(PERIODE_MIN, PERIODE_MAX)
        set(v) { stockage.edit().putInt(CLE_PERIODE, v.coerceIn(PERIODE_MIN, PERIODE_MAX)).apply() }

    val mode: SitePc.Mode get() = site.mode(SitePc.Genre.TELEMETRIE)

    // ------------------------------------------------------------------ the document

    /** The satellite whose telemetry goes now: the latest one decoded in the last [FENETRE_MS] (or the pass's), null none. */
    fun satelliteCourant(t: Long = horloge()): Pair<String, Int>? {
        val l = runCatching { lectures() }.getOrDefault(emptyList()).filter { t - it.t <= FENETRE_MS }.maxByOrNull { it.t }
        if (l != null) return l.satellite to l.norad
        val ph = runCatching { photos() }.getOrDefault(emptyList()).filter { t - it.miseAJour <= FENETRE_MS }.maxByOrNull { it.miseAJour }
        return ph?.let { it.satellite to 0 }
    }

    /** The queue's name for [sat]'s document now: the satellite and its pass (its AOS minute, else the hour). */
    fun ref(sat: Pair<String, Int>, t: Long = horloge()): String {
        val (debut, _) = bornes(sat, t)
        return "tlm-" + (if (sat.second > 0) sat.second.toString() else DossierSitePc.sur(sat.first).take(30)) + "-" + debut / 60_000L
    }

    /** The pass the document is about: the satellite's predicted pass when it holds [t], else the session of frames around it. */
    private fun bornes(sat: Pair<String, Int>, t: Long): Pair<Long, Long> {
        val p = runCatching { passage() }.getOrNull()
        if (p != null && memeSat(p.satellite, p.norad, sat) && t >= p.aos - 15 * 60_000L && t <= p.los + 60 * 60_000L) return p.aos to p.los
        val l = runCatching { lectures() }.getOrDefault(emptyList()).filter { memeSat(it.satellite, it.norad, sat) && it.t <= t }.map { it.t }.sortedDescending()
        if (l.isEmpty()) return (t / 3_600_000L * 3_600_000L) to t
        var debut = l[0]
        for (x in l) { if (debut - x > SESSION_MS) break; debut = x }
        return debut to l[0]
    }

    private fun memeSat(nom: String, norad: Int, sat: Pair<String, Int>) =
        (norad > 0 && sat.second > 0 && norad == sat.second) || JournalPassage.memeSatellite(nom, sat.first)

    /** [ref]'s document for the queue ([SitePc.sources]), null when its satellite has nothing now. */
    fun contenu(ref: String): SitePc.Contenu? {
        val t = horloge()
        val sat = satelliteCourant(t)?.takeIf { ref(it, t) == ref } ?: satelliteDe(ref, t) ?: return null
        val doc = document(sat, t)
        return SitePc.Contenu(doc.toString().toByteArray(Charsets.UTF_8), null, SitePc.JSON,
            JSONObject().put("titre", "Télémétrie · " + sat.first).put("satellite", sat.first))
    }

    /** The satellite a [ref] names, among those decoded lately. */
    private fun satelliteDe(ref: String, t: Long): Pair<String, Int>? =
        runCatching { lectures() }.getOrDefault(emptyList()).filter { t - it.t <= FENETRE_MS }.map { it.satellite to it.norad }.distinct()
            .firstOrNull { s -> ref.startsWith("tlm-" + (if (s.second > 0) s.second.toString() else DossierSitePc.sur(s.first).take(30)) + "-") }

    /**
     * The document v1 for [sat] at [t]: what the settings send (the curves, the pictures, the sounds, the excerpt),
     * bounded (as the site takes it: [SERIES] series of [POINTS] points, [IMAGES] pictures, [SONS] sounds, [JOURNAL] events).
     */
    fun document(sat: Pair<String, Int>, t: Long = horloge()): JSONObject {
        val (aos, los) = bornes(sat, t)
        val depuis = t - FENETRE_MS
        val o = JSONObject().put("version", SitePc.VERSION_API).put("type", TYPE).put("t", t).put("logiciel", "SatMe-PC/" + versionPc())
        val pr = runCatching { passage() }.getOrNull()?.takeIf { memeSat(it.satellite, it.norad, sat) && it.aos == aos }
        val norad = sat.second.takeIf { it > 0 } ?: pr?.norad?.takeIf { it > 0 }
        o.put("satellite", JSONObject().put("nom", sat.first.take(40)).also { if (norad != null) it.put("norad", norad) })
        val pa = JSONObject().put("cle", "p" + aos / 60_000L).put("aos", aos).put("los", maxOf(los, aos))
        pr?.elevationMax?.let { pa.put("elevationMax", Math.round(it * 10) / 10.0) }
        pr?.trace?.takeIf { it.size >= 2 }?.let { tr ->
            val pas = maxOf(1, (tr.size + TRACE - 1) / TRACE)
            pa.put("trace", JSONArray(tr.filterIndexed { i, _ -> i % pas == 0 || i == tr.size - 1 }.take(TRACE)
                .map { JSONArray().put(Math.round(it.first * 10) / 10.0).put(Math.round(it.second * 10) / 10.0) }))
        }
        o.put("passage", pa)
        runCatching { reception() }.getOrNull()?.let { r ->
            val k = JSONObject()
            for (c in listOf("mode", "debit", "snrDb", "derniere")) if (r.has(c)) k.put(c, r.get(c))
            if (k.length() > 0) o.put("reception", k)
        }
        val lu = runCatching { lectures() }.getOrDefault(emptyList()).filter { it.t >= depuis && it.t <= t + 60_000L && memeSat(it.satellite, it.norad, sat) }.sortedBy { it.t }
        val phs = runCatching { photos() }.getOrDefault(emptyList()).filter { it.miseAJour >= depuis && JournalPassage.memeSatellite(it.satellite, sat.first) }
            .sortedByDescending { it.miseAJour }
        val vx = runCatching { voix() }.getOrDefault(emptyList()).filter { it.debut >= depuis && JournalPassage.memeSatellite(it.satellite, sat.first) }
            .sortedByDescending { it.debut }
        val c = LinkedHashMap<String, Long>(runCatching { compteurs() }.getOrDefault(emptyMap()))
        c["images"] = phs.count { it.miseAJour >= aos - 60_000L }.toLong()
        c["voix"] = vx.count { it.debut >= aos - 60_000L }.toLong()
        o.put("compteurs", JSONObject(c.filterKeys { it in COMPTEURS }))
        // The series: every value with a number, oldest first, the last [POINTS] of each.
        if (courbes) {
            val series = LinkedHashMap<String, Pair<Mesure, java.util.TreeMap<Long, Double>>>()
            for (l in lu) for (m in l.mesures) if (m.v != null && m.v.isFinite()) {
                val e = series.getOrPut(m.cle) { m to java.util.TreeMap() }
                e.second[m.t] = m.v
            }
            o.put("series", JSONArray(series.values.take(SERIES).map { (m, pts) ->
                JSONObject().put("cle", m.cle).put("nom", m.nom).put("nomEn", m.nomEn).put("groupe", m.groupe).put("groupeEn", m.groupeEn).put("unite", m.unite)
                    .put("points", JSONArray(pts.entries.toList().takeLast(POINTS).map { (x, v) -> JSONArray().put(x).put(arrondi(v)) }))
            }))
        }
        // The states: each text value as last heard.
        val etats = LinkedHashMap<String, Mesure>()
        for (l in lu) for (m in l.mesures) if (m.texte != null) etats[m.cle] = m
        o.put("etats", JSONArray(etats.values.take(ETATS).map { m ->
            JSONObject().put("cle", m.cle).put("nom", m.nom).put("nomEn", m.nomEn).put("texte", m.texte).put("texteEn", m.texteEn ?: m.texte)
                .put("niveau", niveau(m.texte.orEmpty() + " " + m.texteEn.orEmpty())).put("t", m.t)
        }))
        if (images) {
            val a = JSONArray()
            for (p in phs) {
                if (a.length() >= IMAGES) break
                val j = runCatching { p.jpeg() }.getOrNull()?.let { miniature(it) } ?: continue
                a.put(JSONObject().put("cle", p.cle).put("numero", p.numero).put("t", p.miseAJour).put("pourcent", p.pourcent.coerceIn(0, 100))
                    .put("complete", p.complete).put("jpeg", Base64.getEncoder().encodeToString(j)))
            }
            o.put("images", a)
        }
        if (sons) {
            val a = JSONArray()
            for (v in vx) {
                if (a.length() >= SONS) break
                val (b, type) = runCatching { v.son() }.getOrNull()?.takeIf { it.first.size in 64..SON_MAX } ?: continue
                a.put(JSONObject().put("cle", v.cle).put("genre", "voix").put("t", v.debut).put("duree", Math.round(v.duree * 10) / 10.0)
                    .put("titre", "Codec2 700C · " + v.paquets + " paquets").put("type", type).put("donnees", Base64.getEncoder().encodeToString(b)))
            }
            if (extraits && a.length() < SONS) runCatching { extrait(sat.first, aos, maxOf(los, aos)) }.getOrNull()?.takeIf { it.size in 64..SON_MAX }?.let { b ->
                a.put(JSONObject().put("cle", "extrait-" + aos / 60_000L).put("genre", "extrait").put("t", aos).put("duree", EXTRAIT_S.toDouble())
                    .put("titre", "Signal reçu").put("type", "audio/ogg").put("donnees", Base64.getEncoder().encodeToString(b)))
            }
            o.put("sons", a)
        }
        o.put("journal", JSONArray(journal(lu, phs, vx, aos, los, t).take(JOURNAL)))
        return o
    }

    /** The events of the pass: its first and last frames, each picture, each voice message, each state in alert. */
    private fun journal(lu: List<Lecture>, phs: List<Photo>, vx: List<Voix>, aos: Long, los: Long, t: Long): List<JSONObject> {
        val l = ArrayList<JSONObject>()
        fun ev(x: Long, fr: String, en: String, niveau: String = "info") { l += JSONObject().put("t", x).put("texte", fr).put("texteEn", en).put("niveau", niveau) }
        val ici = lu.filter { it.t >= aos - 60_000L }
        ici.firstOrNull()?.let { ev(it.t, "Première trame décodée", "First frame decoded", "ok") }
        if (ici.size > 1) ici.last().let { ev(it.t, "Dernière trame décodée (" + ici.size + " trames)", "Last frame decoded (" + ici.size + " frames)") }
        for (p in phs.take(IMAGES)) ev(p.miseAJour, if (p.complete) "Image SSDV n° ${p.numero} complète" else "Image SSDV n° ${p.numero} : ${p.pourcent} %",
            if (p.complete) "SSDV picture no. ${p.numero} complete" else "SSDV picture no. ${p.numero}: ${p.pourcent} %", if (p.complete) "ok" else "info")
        for (v in vx.take(SONS)) ev(v.debut, "Message vocal reçu (" + Math.round(v.duree) + " s)", "Voice message received (" + Math.round(v.duree) + " s)", "ok")
        val vus = HashSet<String>()
        for (x in lu.reversed()) for (m in x.mesures) if (m.texte != null && niveau(m.texte + " " + m.texteEn.orEmpty()) == "alerte" && vus.add(m.cle))
            ev(m.t, m.nom + " : " + m.texte, m.nomEn + ": " + (m.texteEn ?: m.texte), "alerte")
        if (t > los && los > aos) ev(los, "Fin du passage (LOS)", "End of the pass (LOS)")
        return l.sortedByDescending { it.optLong("t") }
    }

    // ------------------------------------------------------------------ automatic, and by hand

    @Volatile private var dernierEnvoiMs = 0L
    @Volatile private var derniereSignature = Long.MIN_VALUE
    @Volatile var dernierMessage = ""; private set
    @Volatile var dernierMessageMs = 0L; private set
    private val enCours = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * One tic of the automatic sending: with « Automatique », the site ready, something new decoded since the last
     * document and [periodeS] s gone since it, the current satellite's document goes into the queue. True when it went.
     */
    fun tic(): Boolean {
        if (!site.configure || mode != SitePc.Mode.AUTO) return false
        val t = horloge()
        if (t - dernierEnvoiMs < periodeS * 1000L) return false
        val sig = runCatching { signature() }.getOrDefault(0L)
        if (sig == derniereSignature) return false
        val sat = satelliteCourant(t) ?: return false
        val err = site.publie(SitePc.Genre.TELEMETRIE, ref(sat, t), false)
        dit(err ?: "envoi automatique : ${sat.first}")
        dernierEnvoiMs = t
        if (err == null) derniereSignature = sig
        return err == null
    }

    /** « Publier maintenant »: the current satellite's document into the queue, made in a thread of its own; why not, or null. */
    fun publieMaintenant(attendre: Boolean = false): String? {
        if (!site.actif) return SitePc.MODULE_COUPE
        if (mode == SitePc.Mode.JAMAIS) return "« Télémétrie » : jamais envoyée (Réglages › Services en ligne › Site web)"
        val sat = satelliteCourant() ?: return "aucune télémétrie décodée depuis 24 h"
        if (!enCours.compareAndSet(false, true)) return "une publication est déjà en préparation"
        val travail = Runnable {
            try {
                val err = site.publie(SitePc.Genre.TELEMETRIE, ref(sat), true)
                dit(err ?: "dans la file d'envoi : ${sat.first}")
                if (err == null) { dernierEnvoiMs = horloge(); derniereSignature = runCatching { signature() }.getOrDefault(0L) }
            } finally { enCours.set(false) }
        }
        if (attendre) travail.run() else Thread(travail, "satme-site-telemetrie-clic").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
        return null
    }

    private fun dit(s: String) { dernierMessage = s; dernierMessageMs = horloge() }

    @Volatile private var fil: Thread? = null

    /** The automatic sending's thread (low priority, a tic every [TIC_MS]): never in a receiver's way. */
    fun demarre() {
        if (fil != null) return
        fil = Thread({
            while (true) {
                runCatching { Thread.sleep(TIC_MS) }
                runCatching { tic() }
            }
        }, "satme-site-telemetrie").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    fun json(): JSONObject {
        val sat = runCatching { satelliteCourant() }.getOrNull()
        return JSONObject().put("ok", true).put("mode", mode.nom).put("courbes", courbes).put("images", images).put("sons", sons).put("extraits", extraits)
            .put("periode", periodeS).put("periodeMin", PERIODE_MIN).put("periodeMax", PERIODE_MAX)
            .put("pret", site.configure).put("module", site.actif).put("satellite", sat?.first ?: JSONObject.NULL)
            .put("enCours", enCours.get()).put("message", dernierMessage).put("messageMs", dernierMessageMs)
            .put("publie", sat?.let { site.publication(SitePc.Genre.TELEMETRIE, ref(it)) }?.let { JSONObject().put("url", it.url).put("t", it.quandMs) } ?: JSONObject.NULL)
    }

    /** `api/site/telemetrie…`: the settings (GET), `reglages`, `publie` (POST). */
    fun sert(route: String, methode: String, p: (String) -> String): ReponseWeb {
        fun rep(o: JSONObject) = ReponseWeb("200 OK", "application/json; charset=utf-8", o.toString().toByteArray(Charsets.UTF_8), "Cache-Control: no-store\r\n")
        if (methode != "POST") return rep(json())
        if (!site.actif) return rep(JSONObject().put("ok", false).put("erreur", SitePc.MODULE_COUPE))
        return when (route.trim('/')) {
            "reglages" -> {
                p("courbes").takeIf { it.isNotEmpty() }?.let { courbes = it == "1" }
                p("images").takeIf { it.isNotEmpty() }?.let { images = it == "1" }
                p("sons").takeIf { it.isNotEmpty() }?.let { sons = it == "1" }
                p("extraits").takeIf { it.isNotEmpty() }?.let { extraits = it == "1" }
                p("periode").toIntOrNull()?.let { periodeS = it }
                rep(json())
            }
            "publie" -> publieMaintenant().let { e -> rep(if (e == null) JSONObject().put("ok", true).put("message", "en préparation, puis dans la file d'envoi")
                else JSONObject().put("ok", false).put("erreur", e)) }
            else -> rep(JSONObject().put("ok", false).put("erreur", "inconnu"))
        }
    }

    companion object {
        const val TYPE = "telemetrie"
        const val CLE_COURBES = "site_tlm_courbes"
        const val CLE_IMAGES = "site_tlm_images"
        const val CLE_SONS = "site_tlm_sons"
        const val CLE_EXTRAITS = "site_tlm_extraits"
        const val CLE_PERIODE = "site_tlm_periode"
        const val PERIODE_DEFAUT = 60
        const val PERIODE_MIN = 30
        const val PERIODE_MAX = 900
        const val TIC_MS = 5_000L
        /** What a document holds: the last 24 hours. */
        const val FENETRE_MS = 24 * 3_600_000L
        /** Frames this far apart belong to two passes. */
        const val SESSION_MS = 20 * 60_000L
        const val SERIES = 64
        const val POINTS = 720
        const val ETATS = 40
        const val IMAGES = 6
        const val SONS = 6
        const val JOURNAL = 50
        const val TRACE = 120
        /** A picture's thumbnail: 320 px at most, 150 KB at most. */
        const val MINIATURE_PX = 320
        const val MINIATURE_MAX = 150 * 1024
        /** A sound sent up to this size (the site takes 400 KB). */
        const val SON_MAX = 380 * 1024
        const val EXTRAIT_S = 8
        val COMPTEURS = setOf("paquets", "trames", "crcFaux", "images", "voix", "ssdv")

        /** A state's level from its words: alert for a failure, a fault, not deployed, low; OK for OK, full, deployed. */
        fun niveau(texte: String): String {
            val t = texte.lowercase()
            return when {
                listOf("défaut", "failed", "fault", "non déployé", "not deployed", "faible", "low power", "erreur", "error", "vide", "empty").any { it in t } -> "alerte"
                listOf("ok", "pleine", "full", "déployées", "deployed", "chargée", "charged", "oui").any { Regex("\\b" + Regex.escape(it) + "\\b").containsMatchIn(t) } -> "ok"
                else -> "info"
            }
        }

        private fun arrondi(v: Double): Double = if (Math.abs(v) >= 1000) Math.round(v).toDouble() else Math.round(v * 1000) / 1000.0

        /** [jpeg] made small for the site: [MINIATURE_PX] px at most, JPEG; null when it cannot be read. */
        fun miniature(jpeg: ByteArray): ByteArray? = runCatching {
            val im = javax.imageio.ImageIO.read(jpeg.inputStream()) ?: return null
            val k = minOf(1.0, MINIATURE_PX.toDouble() / maxOf(im.width, im.height))
            val w = maxOf(1, Math.round(im.width * k).toInt()); val h = maxOf(1, Math.round(im.height * k).toInt())
            val out = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
            val g = out.createGraphics()
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(im, 0, 0, w, h, null); g.dispose()
            for (q in listOf(0.8f, 0.65f, 0.5f)) {
                val b = java.io.ByteArrayOutputStream()
                val ec = javax.imageio.ImageIO.getImageWritersByFormatName("jpg").next()
                val pa = ec.defaultWriteParam.apply { compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT; compressionQuality = q }
                javax.imageio.ImageIO.createImageOutputStream(b).use { s -> ec.output = s; ec.write(null, javax.imageio.IIOImage(out, null, null), pa) }
                ec.dispose()
                if (b.size() <= MINIATURE_MAX) return b.toByteArray()
            }
            null
        }.getOrNull()

        /** « 4810 mV », « 12,3 °C », « 37 » → the number and its unit; null for a text (« oui », « MPPT »). */
        fun nombre(valeur: String): Pair<Double, String>? {
            val m = Regex("^\\s*(-?[0-9]+(?:[.,][0-9]+)?)\\s*([^0-9\\s].{0,10})?\\s*$").find(valeur) ?: return null
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
            return v to m.groupValues[2].trim()
        }

        /**
         * What [telemesure] decoded, as this class reads it: GENESIS frames (HADES-SA…: their values, their own 87-minute
         * series), FUNcube frames; the SSDV pictures, the voice messages (Opus by [opus]); the counters, the reception.
         * The test signals are left out.
         */
        fun pour(stockage: Stockage, site: SitePc, telemesure: TelemesurePc, dossier: File, passage: () -> Passage?,
                 opus: (File) -> File? = { DirectSitePc.opus(it) },
                 extrait: (String, Long, Long) -> ByteArray? = { _, _, _ -> null }): PublicationTelemetrie {
            val p = PublicationTelemetrie(stockage, site)
            p.extrait = extrait
            val memoire = Memoire()
            p.lectures = {
                memoire.ajoute(lecturesGenesis(telemesure))
                if (telemesure.leoActif) memoire.ajoute(lecturesFuncube(telemesure.json().optJSONObject("leo"), telemesure.satellite()))
                memoire.liste(System.currentTimeMillis() - FENETRE_MS)
            }
            p.photos = {
                telemesure.paquets.assemblage.photos().filter { !it.essai }.map { ph ->
                    Photo(ph.id, ph.satellite.ifBlank { ph.indicatif }, ph.numero, ph.miseAJour, ph.pourcent(), ph.complete) {
                        if (ph.complete) ph.jpeg() else ph.apercu()?.let { GenesisJournalPc.hachure(it) } ?: ph.jpeg()
                    }
                }
            }
            p.voix = {
                fr.f4ioz.satcombo.telemesure.AssemblageVoix.liste(dossier, 12).map { m ->
                    val nom = m.optString("nom")
                    Voix(nom, m.optString("sat"), m.optLong("debut"), m.optDouble("duree", 0.0), m.optJSONArray("recus")?.length() ?: 0) {
                        telemesure.voixWav(nom)?.let { w ->
                            opus(w)?.takeIf { it.length() in 64..SON_MAX.toLong() }?.let { it.readBytes() to "audio/ogg" }
                                ?: w.takeIf { it.length() in 64..SON_MAX.toLong() }?.let { it.readBytes() to "audio/wav" }
                        }
                    }
                }
            }
            p.passage = passage
            p.compteurs = {
                val g = telemesure.genesis.etat; val k = telemesure.paquets.etat
                mapOf("paquets" to (g.trames + k.trames + g.crcFaux + k.crcFaux).toLong(), "trames" to (g.trames + k.trames).toLong(),
                    "crcFaux" to (g.crcFaux + k.crcFaux).toLong(), "ssdv" to g.ssdv.toLong())
            }
            p.reception = {
                val g = telemesure.genesis.etat; val k = telemesure.paquets.etat; val t = System.currentTimeMillis()
                val o = JSONObject()
                if (g.derniereMs > 0 && (k.derniereMs <= 0 || g.derniereMs >= k.derniereMs)) {
                    o.put("mode", "GENESIS").put("derniere", g.derniereMs); g.recoit.toIntOrNull()?.let { o.put("debit", it) }
                    if (g.snrDb != 0.0 && t - g.derniereMs < 600_000L) o.put("snrDb", Math.round(g.snrDb * 10) / 10.0)
                } else if (k.derniereMs > 0) o.put("mode", "AX.25").put("debit", telemesure.debitVoulu()).put("derniere", k.derniereMs)
                o
            }
            p.signature = {
                val g = telemesure.genesis.etat; val k = telemesure.paquets.etat
                g.trames.toLong() * 31 + k.trames + g.ssdv * 7L + telemesure.paquets.assemblage.photos().sumOf { it.recus.toLong() } * 13 +
                    fr.f4ioz.satcombo.telemesure.AssemblageVoix.liste(dossier, 12).size * 101L
            }
            return p
        }

        /** The GENESIS frames heard (right CRC, telemetry types) made into readings. */
        fun lecturesGenesis(telemesure: TelemesurePc): List<Lecture> = telemesure.genesis.trames.filter { !it.essai && it.trame.crcJuste &&
            it.trame.type != fr.f4ioz.satcombo.telemesure.Genesis.TYPE_CODEC2 && it.trame.type != 15 }.mapNotNull { f ->
            fr.f4ioz.satcombo.telemesure.TelemesureGenesis.lis(f.trame.type, f.trame.donnees)?.let { l -> lectureGenesis(f.t, f.satellite, l) }
        }

        /** One GENESIS reading: its values (the type's name as their group), its own series spread over its 87 minutes. */
        fun lectureGenesis(t: Long, sat: String, l: fr.f4ioz.satcombo.telemesure.TelemesureGenesis.Lecture): Lecture {
            val m = ArrayList<Mesure>()
            val serie = l.serie
            if (serie != null) {
                val n = serie.valeurs.size
                serie.valeurs.forEachIndexed { i, v -> if (v != null) m += Mesure("s" + serie.variable, serie.fr, serie.en, l.fr, l.en, serie.u, t - (n - 1 - i) * serie.pasS * 1000L, v) }
            } else for (c in l.champs) m += Mesure("g" + l.type + "_" + c.cle, c.fr, c.en, l.fr, l.en, c.u, t, c.v, c.x, c.xEn)
            return Lecture(t, sat, 0, m)
        }

        /** The FUNcube frames of the decoder's last list ([leo], TelemesurePc's « leo » part). */
        fun lecturesFuncube(leo: JSONObject?, sat: String): List<Lecture> {
            val a = leo?.optJSONArray("trames") ?: return emptyList()
            val l = ArrayList<Lecture>()
            for (i in 0 until a.length()) {
                val f = a.optJSONObject(i) ?: continue
                if (f.optBoolean("essai") || !f.optBoolean("valide")) continue
                val ms = f.optJSONArray("mesures") ?: continue
                val t = f.optLong("t")
                val nomSat = sat.ifBlank { f.optString("sat") }
                val m = ArrayList<Mesure>()
                for (k in 0 until ms.length()) {
                    val x = ms.optJSONObject(k) ?: continue
                    val g = x.optString("g"); val n = x.optString("n"); val v = x.optString("v")
                    val cle = "f_" + DossierSitePc.sur(n).take(40)
                    val nb = nombre(v)
                    m += if (nb != null) Mesure(cle, n, n, g, g, nb.second, t, nb.first) else Mesure(cle, n, n, g, g, "", t, null, v, v)
                }
                if (m.isNotEmpty()) l += Lecture(t, nomSat, 0, m)
            }
            return l
        }
    }

    /** The readings kept a day (the decoders' own lists are short): by time and kind, bounded. */
    class Memoire(private val max: Int = 4_000) {
        private val l = java.util.TreeMap<String, Lecture>()
        @Synchronized fun ajoute(x: List<Lecture>) {
            for (r in x) l[String.format("%015d", r.t) + "|" + r.satellite + "|" + (r.mesures.firstOrNull()?.groupe ?: "")] = r
            while (l.size > max) l.pollFirstEntry()
        }
        @Synchronized fun liste(depuis: Long): List<Lecture> { l.headMap(String.format("%015d", depuis)).clear(); return l.values.toList() }
    }
}

/** The satellite followed's pass as [PublicationTelemetrie] reads it (Main's [StationPc]). */
internal fun passageTlm(station: StationPc): () -> PublicationTelemetrie.Passage? = {
    station.etat.value.passage?.let { p -> PublicationTelemetrie.Passage(p.satName, p.catalogNumber, p.aosEpochMs, p.losEpochMs, p.maxElevationDeg, p.track) }
}

/**
 * A few seconds of the pass's recording of [sat] (the Son tab's, SatMe_<sat>_<date>_<time>Z.wav made between [de] and
 * [a]), from 20 s in, as Ogg/Opus (ffmpeg's libopus, 24 kb/s); null without a recording or without ffmpeg.
 */
internal fun extraitTlm(telemesure: TelemesurePc, sat: String, de: Long, a: Long): ByteArray? {
    val ff = RenduPc.ffmpeg() ?: return null
    val f = telemesure.enregistrementsDe(sat).mapNotNull { telemesure.enregistrement(it) }
        .filter { it.lastModified() in (de - 60_000L)..(a + 30 * 60_000L) }.maxByOrNull { it.lastModified() } ?: return null
    val sortie = File.createTempFile("satme-extrait", ".opus")
    return try {
        val pr = ProcessBuilder(ff, "-y", "-loglevel", "error", "-ss", "20", "-t", PublicationTelemetrie.EXTRAIT_S.toString(), "-i", f.absolutePath,
            "-ac", "1", "-c:a", "libopus", "-b:a", "24k", sortie.absolutePath).redirectErrorStream(true).start()
        pr.inputStream.readBytes()
        if (pr.waitFor(60, java.util.concurrent.TimeUnit.SECONDS) && pr.exitValue() == 0 && sortie.length() > 64) sortie.readBytes() else null
    } catch (e: Exception) { null } finally { sortie.delete() }
}
