/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.sstv.SstvMeta
import fr.f4ioz.satcombo.sstv.SstvMode
import fr.f4ioz.satcombo.sstv.SstvSon
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The station page's Sound and SSTV tabs, written once: SatMe-PC (its sound
 * card) and the phone (its recorder) say what they hear and keep; the
 * answers are the same, in the same words.
 */
object ApiSon {

    /** What the tabs show; a source to choose is a [cartes] entry (name, description). */
    class Etat(
        val cartes: List<Pair<String, String>>, val carte: String, val actif: Boolean, val rate: Int, val niveau: Float, val erreur: String,
        val enregistrement: String, val secondes: Long, val auto: Boolean, val enregAuto: Boolean, val sstv: Boolean, val aprs: Boolean,
        val sstvMode: String, val sstvLignes: Int, val sstvHauteur: Int, val sstvVersion: Long, val sstvDerniere: String,
        val enregistrements: List<File>, val images: List<SstvMeta.SstvShot>,
        /** A recording, even by hand, stopped after its pass; null where not offered. */
        val coupeLos: Boolean? = null,
        /** The SSTV decoder in detail (its settings, what it hears); null where not given. */
        val detail: Sstv? = null,
        /** Where the pictures are: each one says whether its sound and GIF are kept. */
        val dossierImages: File? = null,
        /** Each card's friendly name, by its own (« IC-9700 (USB Audio CODEC) »); the own name stays the id. */
        val libelles: Map<String, String> = emptyMap(),
        /** The rig's own card, when one is recognised ("" none). */
        val carteDuPoste: String = "",
        /** Sound the card lost since it started (an overloaded PC): holes, total ms, the last (UTC ms); null where not measured. */
        val sonPerdu: fr.f4ioz.satcombo.audio.SonPerdu.Bilan? = null,
        /** Each recording's audio against the time it lasted (« son perdu »), where it is measured. */
        val bilans: Boolean = false,
        /** « Carte son muette »: the warning in words ("" none), and whether the setting is on. */
        val alerte: String = "",
        val alerteReglage: Boolean = true,
        /** A card that dropped and is being opened again, in words ("" none). */
        val reprise: String = "",
    )

    /** The SSTV decoder: settings, what it hears, the work under way. */
    class Sstv(
        /** "auto", "carte", "sdr"; "" where the source is not chosen here. */
        val source: String = "",
        /** The source feeding it now, in words ("" when none). */
        val sourceActive: String = "",
        /** Time since its last sound (ms), -1 when never. */
        val depuisMs: Long = -1L,
        val niveau: Float = 0f,
        /** Tuning error measured by the decoder (Hz), when known. */
        val ecartHz: Int? = null,
        /** The sync tone seen away from 1200 Hz (Hz), when it stands out. */
        val ecartSyncHz: Int? = null,
        /** dB from [spectreBasHz] by [spectrePasHz]; null when not computed. */
        val spectre: FloatArray? = null,
        val spectreBasHz: Int = 0,
        val spectrePasHz: Int = 0,
        val force: String = "",
        val continu: Boolean = true,
        val nettoyage: Boolean = true,
        /** A picture under way (header heard or started by hand). */
        val decodage: Boolean = false,
        val progres: Float = 0f,
        val gardees: Int = 0,
        val erreur: String = "",
        /** What to do when nothing useful is heard. */
        val conseil: String = "",
        val redecode: String = "",
        val redecodeProgres: Float = -1f,
        val redecodeImages: Int = 0,
        val gif: String = "",
        /** What this side can do: decode a recording again, make a GIF. */
        val peutRedecoder: Boolean = true,
        val peutGif: Boolean = true,
        /** The automatic tuning; null where there is none. */
        val calage: Calage? = null,
        /** The wide search for a signal far off tune (QO-100), as the PC writes it; null where there is none. */
        val large: JSONObject? = null,
        /** A damaged header mended when the mode is expected for the satellite: on; the last note; the table. */
        val visCorrection: Boolean = true,
        val visNote: String = "",
        /** The callsign sent in FSK after the last picture ("" none), and that picture's file ("" not kept). */
        val idFin: String = "",
        val idFinImage: String = "",
        /** An end identifier is being received now. */
        val idEnCours: Boolean = false,
        val attendus: List<fr.f4ioz.satcombo.sstv.ModesAttendus.Ligne> = fr.f4ioz.satcombo.sstv.ModesAttendus.TABLE,
    )

    /** The automatic SSTV tuning: on, the offset measured, the correction applied, by what, and advice. */
    class Calage(
        val actif: Boolean = false,
        /** Hz, in the sound as it arrives; null when not measured. */
        val mesureHz: Int? = null,
        /** Hz of sound moved so far. */
        val totalHz: Int = 0,
        /** The receiver is being moved now (else advice only). */
        val applique: Boolean = false,
        /** What it moves, in words. */
        val voie: String = "",
        /** The last header's offset (Hz). */
        val visHz: Int? = null,
        val corrections: Int = 0,
        /** What to do by hand, "" when nothing. */
        val conseil: String = "",
    )

    private fun calage(c: Calage): JSONObject = JSONObject().put("actif", c.actif).put("mesureHz", c.mesureHz ?: JSONObject.NULL)
        .put("totalHz", c.totalHz).put("applique", c.applique).put("voie", c.voie).put("visHz", c.visHz ?: JSONObject.NULL)
        .put("corrections", c.corrections).put("conseil", c.conseil)

    fun sstv(d: Sstv): JSONObject = JSONObject().put("source", d.source).put("sourceActive", d.sourceActive)
        .put("depuisMs", d.depuisMs).put("niveau", Math.round(d.niveau * 1000.0) / 1000.0)
        .put("ecartHz", d.ecartHz ?: JSONObject.NULL).put("ecartSyncHz", d.ecartSyncHz ?: JSONObject.NULL)
        .put("spectre", d.spectre?.let { s -> JSONArray(s.map { Math.round(it).toInt() }) } ?: JSONObject.NULL)
        .put("spectreBas", d.spectreBasHz).put("spectrePas", d.spectrePasHz)
        .put("force", d.force).put("continu", d.continu).put("nettoyage", d.nettoyage)
        .put("decodage", d.decodage).put("progres", Math.round(d.progres * 1000.0) / 1000.0).put("gardees", d.gardees)
        .put("erreur", d.erreur).put("conseil", d.conseil)
        .put("redecode", d.redecode).put("redecodeProgres", Math.round(d.redecodeProgres * 1000.0) / 1000.0).put("redecodeImages", d.redecodeImages)
        .put("gif", d.gif).put("peutRedecoder", d.peutRedecoder).put("peutGif", d.peutGif)
        .put("idFin", d.idFin).put("idFinImage", d.idFinImage).put("idEnCours", d.idEnCours)
        .put("afc", d.calage?.let { calage(it) } ?: JSONObject.NULL)
        .put("large", d.large ?: JSONObject.NULL)
        .put("modes", JSONArray(SstvMode.ALL.map { it.name }))
        .put("visCorrection", d.visCorrection).put("visNote", d.visNote)
        .put("attendus", JSONArray(d.attendus.map { JSONObject().put("sat", it.satellite).put("modes", JSONArray(it.modes)).put("periode", it.periode).put("aVerifier", it.aVerifier) }))

    fun json(e: Etat): JSONObject = JSONObject().put("present", true)
        .put("alerteSon", JSONObject().put("texte", e.alerte).put("reglage", e.alerteReglage)).put("reprise", e.reprise)
        .put("cartes", JSONArray(e.cartes.map { JSONObject().put("nom", it.first).put("desc", it.second)
            .put("lib", e.libelles[it.first] ?: it.first).put("poste", it.first == e.carteDuPoste) }))
        .put("carteDuPoste", e.carteDuPoste)
        .put("carte", e.carte).put("actif", e.actif).put("rate", e.rate).put("niveau", Math.round(e.niveau * 1000.0) / 1000.0).put("erreur", e.erreur)
        .put("enregistrement", e.enregistrement).put("secondes", e.secondes).put("auto", e.auto)
        .put("enregAuto", e.enregAuto).put("sstv", e.sstv).put("aprs", e.aprs).put("coupeLos", e.coupeLos ?: JSONObject.NULL)
        .put("sstvMode", e.sstvMode).put("sstvLignes", e.sstvLignes).put("sstvHauteur", e.sstvHauteur)
        .put("sstvVersion", e.sstvVersion).put("sstvDerniere", e.sstvDerniere)
        .put("enregistrements", JSONArray(e.enregistrements.take(50).map {
            val o = JSONObject().put("nom", it.name).put("taille", it.length()).put("date", it.lastModified())
            if (e.bilans) bilan(it)?.let { b -> o.put("bilan", b.texte()).put("perte", b.perte).put("perduPct", Math.round(b.pourcent * 10) / 10.0) }
            o
        }))
        .put("sonPerdu", e.sonPerdu?.let { b -> JSONObject().put("n", b.n).put("ms", b.ms).put("dernier", b.derniereMs).put("coupures", b.coupures) } ?: JSONObject.NULL)
        .put("images", JSONArray(e.images.take(200).let { l ->
            // « Réunir »: each partial picture's other half, when the two are one picture.
            val paires = fr.f4ioz.satcombo.sstv.ReunionSstv.paires(l.filter { it.source != "essai" })
            l.map { it to paires.firstNotNullOfOrNull { (a, b) -> if (a.fileName == it.fileName) b.fileName else if (b.fileName == it.fileName) a.fileName else null } }
        }.map { (it, avec) ->
            val o = JSONObject().put("nom", it.fileName).put("sat", it.satName).put("t", it.timeMs).put("mode", it.mode).put("complete", it.complete)
            if (it.trous.isNotEmpty()) o.put("trous", fr.f4ioz.satcombo.sstv.SstvMeta.trousTexte(it.trous))
            if (it.sonPerduMs > 0L) o.put("sonPerdu", it.sonPerduMs)
            if (it.idFin.isNotBlank()) o.put("idFin", it.idFin)
            if (it.horlogePpm != 0) o.put("horlogePpm", it.horlogePpm)
            if (it.note == fr.f4ioz.satcombo.sstv.SstvMeta.NOTE_ENREGISTREMENT) o.put("depuisEnreg", true)
            if (it.reunion.isNotEmpty()) o.put("reunion", JSONArray(it.reunion))
            if (avec != null) o.put("reunirAvec", avec)
            e.dossierImages?.let { d ->
                val png = File(d, it.fileName)
                o.put("son", SstvSon.fichier(png).isFile).put("gif", SstvSon.gif(png).isFile)
                    .put("source", it.source).put("enregistrement", it.recording).put("redecode", it.redecodeMs > 0L)
                // Its own finish (« IA », colour) for the gallery's badges.
                val r = fr.f4ioz.satcombo.sstv.RetouchesGalerie.reglageDe(d, it.fileName)
                // « IA » is shown only when the owner asked for the mention (SSTV › Réglages).
                if (fr.f4ioz.satcombo.sstv.Planche.mentionIa) {
                    if (r.iaVoulue) o.put("ia", true)
                    if (r.ia == null && r.iaAuto) o.put("iaAuto", true)
                }
                if (r.couleur != null) o.put("couleur", r.couleur)
            }
            o
        }))
        .put("sstvDetail", e.detail?.let { sstv(it) } ?: JSONObject.NULL)

    /** The recordings' verdicts, read again only when a file changed. */
    private val bilansVus = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, fr.f4ioz.satcombo.audio.BilanEnregistrement.Bilan?>>()

    /** [f]'s audio against the time it lasted ([fr.f4ioz.satcombo.audio.BilanEnregistrement]); null for an MP3 or one that cannot be told. */
    fun bilan(f: File): fr.f4ioz.satcombo.audio.BilanEnregistrement.Bilan? {
        if (!f.name.endsWith(".wav", ignoreCase = true)) return null
        val cle = f.length() * 31 + f.lastModified() + fr.f4ioz.satcombo.audio.BilanEnregistrement.fichierTemps(f).lastModified()
        bilansVus[f.path]?.takeIf { it.first == cle }?.let { return it.second }
        val b = fr.f4ioz.satcombo.audio.BilanEnregistrement.bilan(f, SstvMeta.debutEnregistrement(f.name))
        if (bilansVus.size > 500) bilansVus.clear()
        bilansVus[f.path] = cle to b
        return b
    }

    /** A file asked for by name: only a plain name, inside [dossier], ending in one of [suffixes]; else null. */
    fun fichier(dossier: File, nom: String, vararg suffixes: String): File? {
        val n = File(nom).name
        if (n != nom || n.startsWith('.')) return null
        return File(dossier, n).takeIf { f -> f.isFile && suffixes.any { n.endsWith(it, ignoreCase = true) } }
    }
}
