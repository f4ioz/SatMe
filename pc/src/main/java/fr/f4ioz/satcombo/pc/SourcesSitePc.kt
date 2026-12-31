/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.Adif
import fr.f4ioz.satcombo.demo.ApiPlancheEvenement
import fr.f4ioz.satcombo.domain.CampagneSstv
import fr.f4ioz.satcombo.sstv.EvenementSstv
import fr.f4ioz.satcombo.sstv.Planche
import fr.f4ioz.satcombo.sstv.RapportEvenement
import fr.f4ioz.satcombo.sstv.SstvMeta
import org.json.JSONObject
import java.io.File
import java.time.Instant

/**
 * What [SitePc] sends for each kind (the API's `fichier` and `meta`, docs/publication-web.md), read where SatMe-PC keeps it: an SSTV
 * picture of the gallery (its PNG, its satellite, time and mode), a planche
 * drawn at 1600 px, its event's report as a PDF, a contact as an ADIF
 * record, a video of the journal's editor. The words that go with it are
 * what the site shows (satellite, UTC time, mode, event, station), and
 * what ties them together ([MetaSitePc]): the pass, the auto-pilot's
 * campaign, a planche's slides and passes, its report, the journal's videos.
 */
class SourcesSitePc(
    private val sstv: SstvPc,
    private val planche: PlancheWebPc,
    private val carnet: CarnetPc,
    private val station: StationPc,
    /** The journal's exports (`exports/`), where its videos are. */
    private val exports: File,
    /** The SSDV pictures (put together over the passes) and the folder of the finished ones. */
    private val ssdv: fr.f4ioz.satcombo.telemesure.AssemblageSsdv? = null,
    private val dossierSsdv: File? = null,
) {
    /** Which version of an SSTV picture goes ([SitePc.versionSstv]), set by Main. */
    @Volatile var versionSstv: () -> fr.f4ioz.satcombo.demo.ApiCorrectionSstv.VersionSite = { fr.f4ioz.satcombo.demo.ApiCorrectionSstv.VersionSite.RECUE }
    /** A telemetry document by its key ([PublicationTelemetrie.contenu]), set by Main. */
    @Volatile var telemetrie: (String) -> SitePc.Contenu? = { null }

    /** A journal's pass with its FT8 / FT4 messages, by its id ([Ft8SitePc.contenu]), set by Main. */
    @Volatile var ft8: (String) -> SitePc.Contenu? = { null }

    private fun ici(): String = listOf(station.settings.callsign, station.settings.manualLocator).filter { it.isNotBlank() }.joinToString(" · ")
    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()

    fun contenu(g: SitePc.Genre, ref: String): SitePc.Contenu? = when (g) {
        SitePc.Genre.SSTV -> {
            val f0 = sstv.fichier(ref)?.takeIf { it.name.endsWith(".png") }
            val s0 = sstv.images().firstOrNull { it.fileName == ref }
            // The version chosen for the site, when there is one (else as received): its colour set right, the « IA » (always said).
            val v = if (f0 == null || s0 == null) null
                else runCatching { src.corrections()?.pourSite(ref, f0 to s0, versionSstv()) }.getOrNull()
                    ?: fr.f4ioz.satcombo.demo.ApiCorrectionSstv.PourSite(f0, s0)
            if (v == null) null else SitePc.Contenu(v.fichier.readBytes(), null, "image/png", metaSstv(v.shot, v.retouche, v.modeleIa, runCatching { sstv.noteImage(ref) }.getOrNull()))
        }
        SitePc.Genre.PLANCHE -> planche.planches().firstOrNull { it.id == ref }?.let { m ->
            planche.image(ref, 1600)?.let { img ->
                val o = JSONObject().put("titre", m.nom).put("evenement", m.evenement?.nom.orEmpty()).put("utc", iso(System.currentTimeMillis())).put("station", ici())
                runCatching {
                    val r = rapportLeger(m)
                    MetaSitePc.planche(o, m, r, shots(), campagneDe(r?.evenement ?: m.evenement), traces(), videos())
                }
                runCatching { planche.imagesIa(ref) }.getOrDefault(0).takeIf { it > 0 && Planche.mentionIa }?.let { o.put("ia", true).put("imagesIa", it) }
                SitePc.Contenu(PlancheRenduPc.jpeg(PlancheRenduPc.rgb(img), 0.88f), null, "image/jpeg", o)
            }
        }
        SitePc.Genre.RAPPORT -> planche.planches().firstOrNull { it.id == ref }?.let { m ->
            val r = planche.sert("/rapport", "GET", { k -> when (k) { "id" -> ref; "format" -> "pdf"; else -> "" } }) { null }
            if (!r.statut.startsWith("200") || r.corps.isEmpty()) null
            else SitePc.Contenu(r.corps, null, "application/pdf", JSONObject().put("titre", "Rapport · " + (m.evenement?.nom ?: m.nom))
                .put("evenement", m.evenement?.nom.orEmpty()).put("utc", iso(System.currentTimeMillis())).put("station", ici())
                .also { o -> runCatching { MetaSitePc.rapport(o, m, rapportLeger(m), campagneDe(m.evenement)) } })
        }
        SitePc.Genre.QSO -> ref.toLongOrNull()?.let { t -> carnet.contacts().firstOrNull { it.timeMs == t } }?.let { e ->
            val adif = Adif.enregistrement(e, station.settings.callsign)
            if (adif.isBlank()) null else SitePc.Contenu(adif.toByteArray(Charsets.UTF_8), null, "text/plain; charset=utf-8", JSONObject()
                .put("titre", "QSO " + e.callsign + " · " + e.satName).put("indicatif", e.callsign).put("locator", e.theirLocator).put("satellite", e.satName).put("utc", iso(e.timeMs)).put("mode", e.mode).put("station", ici()))
        }
        SitePc.Genre.SSDV -> contenuSsdv(ref)
        SitePc.Genre.FT8 -> ft8(ref)
        SitePc.Genre.TELEMETRIE -> telemetrie(ref)
        SitePc.Genre.VIDEO -> File(exports, ref).takeIf { File(ref).name == ref && ref.endsWith(".mp4") && it.isFile }?.let { f ->
            // « SatMe_ISS_20261003_135119Z_passage.mp4 »: its satellite and its time.
            val p = ref.removeSuffix(".mp4").split('_')
            val quand = runCatching { java.time.LocalDateTime.parse(p[2] + p[3].removeSuffix("Z"), java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                .toInstant(java.time.ZoneOffset.UTC).toEpochMilli() }.getOrNull()
            val o = JSONObject().put("titre", "Vidéo · " + p.getOrElse(1) { "" } + " · " + p.getOrElse(4) { "" })
                .put("satellite", p.getOrElse(1) { "" }).also { o -> quand?.let { o.put("utc", iso(it)) } }.put("station", ici())
            runCatching { metaVideo(o, ref) }
            SitePc.Contenu(null, f, "video/mp4", o)
        }
    }

    private val src: ApiPlancheEvenement.Source get() = planche.source

    private fun shots(): Map<String, SstvMeta.SstvShot> = runCatching { src.images() }.getOrDefault(emptyList()).associateBy { it.fileName }
    private fun traces(): List<CampagneSstv.Trace> = runCatching { src.traces() }.getOrDefault(emptyList())

    /** The auto-pilot's campaign of an event, when it is one. */
    private fun campagneDe(ev: EvenementSstv.Evenement?): CampagneSstv.Campagne? =
        if (ev?.genre == EvenementSstv.Genre.CAMPAGNE) runCatching { src.campagne(ev.id.removePrefix("c:")) }.getOrNull() else null

    /** The journal's videos (the editor's exports), as their names say. */
    private fun videos(): List<MetaSitePc.Video> = exports.listFiles { f -> f.isFile && f.name.endsWith(".mp4") }.orEmpty().mapNotNull { MetaSitePc.video(it.name) }

    /** [m]'s event report without its pictures (no sheet, no thumbnails, the passes' own samples): its words only. */
    private fun rapportLeger(m: Planche.Modele): RapportEvenement.Rapport? {
        val ev = m.evenement ?: return null
        val leger = object : ApiPlancheEvenement.Source by src {
            override fun planche(m: Planche.Modele): ByteArray? = null
            override fun vignette(nom: String): ByteArray? = null
            override fun positions(catnum: Int, ts: List<Long>): List<Pair<Double, Double>>? = null
            override fun logo(): ByteArray? = null
        }
        return ApiPlancheEvenement.rapport(ev, m, leger, avecChaine = false, plan = "", dessin = false)
    }

    /** A video's pass, campaign and planches. */
    private fun metaVideo(o: JSONObject, nom: String) {
        val v = MetaSitePc.video(nom) ?: return
        val catnum = src.catnumDe(v.satellite)
        val passes = if (catnum > 0) src.passes(catnum, v.debutMs - 3 * 3_600_000L, v.debutMs + 3_600_000L) else emptyList()
        val planches = planche.planches().filter { m -> m.evenement?.let { e -> MetaSitePc.videoDuPassage(v, e.satNom, e.debutMs, e.finMs) } == true }.map { "planche:" + it.id }
        MetaSitePc.video(o, v, catnum, passes, traces(), planches)
    }

    /**
     * An SSDV picture by its key: as it stands now (missing blocks grey, JPEG)
     * with its words ([MetaSitePc.ssdv]); a finished one no longer in memory
     * from its saved JPEG.
     */
    private fun contenuSsdv(ref: String): SitePc.Contenu? {
        if (!fr.f4ioz.satcombo.telemesure.AssemblageSsdv.idValide(ref)) return null
        val ph = ssdv?.photo(ref)
        if (ph == null || ph.essai) {
            val f = dossierSsdv?.let { File(it, "$ref.jpg") }?.takeIf { it.isFile } ?: return null
            return SitePc.Contenu(f.readBytes(), null, "image/jpeg", JSONObject().put("titre", "SSDV · $ref").put("complete", true).put("station", ici()))
        }
        val jpeg = ph.jpeg() ?: return null
        val (attendus, estime) = ph.totalEstime()
        val i = MetaSitePc.ImageSsdv(ph.id, ph.satellite, ph.indicatif, ph.numero, ph.debut, ph.miseAJour, ph.recus, attendus, estime,
            if (estime) maxOf(0, attendus - ph.recus) else ph.manquants.size, ph.complete, ph.largeur, ph.hauteur,
            ph.passages.map { MetaSitePc.PartSsdv(it.debut, it.fin, it.paquets, it.source) })
        val o = JSONObject().put("titre", listOf(ph.satellite.ifBlank { ph.indicatif }, "image " + ph.numero).joinToString(" · ") +
            if (ph.complete) "" else " (" + ph.recus + "/" + (if (estime) "≈" else "") + attendus + " paquets)").put("station", ici())
        runCatching {
            val catnum = src.catnumDe(ph.satellite)
            val passes = if (catnum > 0) src.passes(catnum, ph.debut - 3 * 3_600_000L, ph.miseAJour + 3_600_000L) else emptyList()
            MetaSitePc.ssdv(o, i, catnum, passes, traces())
        }.onFailure { MetaSitePc.ssdv(o, i, 0, emptyList(), emptyList()) }
        return SitePc.Contenu(jpeg, null, "image/jpeg", o)
    }

    /** The sender read in a picture when it is sure, else "" ([LectureSstvPc]). */
    @Volatile var emetteurLu: (String) -> String = { "" }

    private fun metaSstv(s: SstvMeta.SstvShot, retouche: String = "", modeleIa: String = "", note: Int? = null): JSONObject {
        val o = JSONObject().put("satellite", s.satName).put("utc", iso(s.timeMs)).put("mode", s.mode)
            .put("station", listOf(s.callsign.ifBlank { station.settings.callsign }, s.locator.ifBlank { station.settings.manualLocator }).filter { it.isNotBlank() }.joinToString(" · "))
            .put("titre", listOf(s.satName, s.mode).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { s.fileName })
        // « Campagne : ARISS octobre 2026 »: the auto-pilot's note gives its event.
        Regex("^Campagne\\s*:\\s*(.+)$").find(s.note.trim())?.let { o.put("evenement", it.groupValues[1].trim().take(80)) }
        if (s.diapo > 0) o.put("description", "Diapo " + s.diapo + (if (s.diapos > 0) "/" + s.diapos else ""))
        if (!s.complete) o.put("incomplete", true)
        // Where it was received, its mark (0..100, the gallery's), its sender: each only when known.
        if (s.freqHz > 0L) o.put("freqHz", s.freqHz)
        if (note != null) o.put("note", note.coerceIn(0, 100))
        // The sender read in the picture first (it also corrects a misheard FSK callsign), else the one heard in FSK.
        runCatching { emetteurLu(s.fileName) }.getOrDefault("").ifBlank { s.idFin.trim() }.takeIf { it.isNotBlank() }?.let { o.put("indicatif", it.take(20)) }
        // Not as received: what was done (« couleur corrigée », « IA »), and the learnt denoiser said apart.
        if (s.traitement.isNotEmpty()) o.put("traitement", s.traitement)
        if (s.retoucheIa && Planche.mentionIa) o.put("ia", true)
        // The picture retouched: « couleurs » or « ia » (with its model), for the site to say so.
        MetaSitePc.retouche(o, retouche, modeleIa)
        // Its pass and the auto-pilot.
        runCatching {
            val catnum = src.catnumDe(s.satName)
            val passes = if (catnum > 0 && s.timeMs > 0) src.passes(catnum, s.timeMs - 3 * 3_600_000L, s.timeMs + 3_600_000L) else emptyList()
            MetaSitePc.sstv(o, s, catnum, passes, traces())
        }
        return o
    }
}
