/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.hamdrm.AnalyseHamDrm
import fr.f4ioz.satcombo.hamdrm.AssembleurMot
import fr.f4ioz.satcombo.hamdrm.FichierRecu
import fr.f4ioz.satcombo.hamdrm.FluxHamDrm
import fr.f4ioz.satcombo.hamdrm.FormatImage
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/**
 * HamDRM (digital images in a 2.3 / 2.5 kHz SSB channel) on the PC's sound: the sound card's, or the dongle's when
 * it is the source. **Receive only.** Off until the page's switch is turned on; nothing listens before.
 *
 * The engine ([FluxHamDrm], shared with TellusMe) works on sliding windows of 40 s every 30 s: the sound is only
 * copied into a queue here, and a thread of the lowest priority does the arithmetic, so the card's thread (SSTV, FT4)
 * never waits for it; a late machine loses the oldest sound, not the card's rhythm. Each file received goes to
 * [dossier] (`~/.satme/hamdrm/`): the file as received (`.jp2`, `.jpg`…), its JSON sidecar and, when it can be
 * decoded, a PNG. JPEG and PNG are read by the JDK; **JPEG 2000 only through `opj_decompress` of OpenJPEG when the
 * machine has it** (an external, optional program: nothing of it is bundled, SatMe stays free of any JPEG 2000
 * library). Without it, the `.jp2` is kept and offered for download.
 */
class HamDrmPc(
    private val stockage: Stockage,
    val dossier: File,
    private val horloge: () -> Long = System::currentTimeMillis,
    /** A worker thread (true) or the caller's own thread (tests). */
    private val fil: Boolean = true,
    /** JPEG 2000 → PNG; null when it cannot be done here. */
    private val jp2: (File, File) -> Boolean = ::opjDecompress,
) {
    var actif: Boolean
        get() = stockage.getBoolean(CLE_ON, false)
        set(v) { stockage.edit().putBoolean(CLE_ON, v).apply(); if (!v) arrete() else reprend() }

    /** "auto" (the card, which carries the dongle when it is its source, else the dongle), "carte", "sdr". */
    var source: String
        get() = (stockage.getString(CLE_SOURCE, AUTO) ?: AUTO).takeIf { it in setOf(AUTO, CARTE, SDR) } ?: AUTO
        set(v) { if (v in setOf(AUTO, CARTE, SDR)) stockage.edit().putString(CLE_SOURCE, v).apply() }

    /** True while the dongle's sound already reaches the card's listeners (it is the card's source): not fed twice. */
    @Volatile var sdrDansCarte: () -> Boolean = { false }

    private class Bloc(val son: FloatArray, val rate: Int, val src: String)

    private val file = ArrayBlockingQueue<Bloc>(MAX_BLOCS)
    @Volatile private var travail: Thread? = null
    @Volatile private var flux: FluxHamDrm? = null
    private var fluxRate = 0
    private var fluxSrc = ""
    private var resteRe = 0.0
    private var dernierEch = 0f

    @Volatile private var sonDepuisMs = 0L
    @Volatile private var perdus = 0
    @Volatile private var derniereAnalyse: AnalyseHamDrm? = null
    @Volatile private var derniereFenetreMs = 0L
    @Volatile private var erreur = ""
    @Volatile private var enCours: AssembleurMot.Objet? = null
    @Volatile private var version = 0L
    @Volatile private var dernierNom = ""
    @Volatile private var sourceVue = ""
    private val noms = HashMap<Int, String>()
    private val essaiJp2 = HashMap<String, Long>()

    // ------------------------------------------------------------------ sound in

    /** The card's blocks (the dongle's too when it is the card's source). */
    fun ecouteCarte(pcm: ShortArray, n: Int, rate: Int) {
        if (!actif || source == SDR) return
        pousse(pcm, n, rate, CARTE)
    }

    /** The dongle's demodulated sound (used when it does not already reach the card). */
    fun ecouteSdr(pcm: ShortArray, n: Int, rate: Int) {
        if (!actif || source == CARTE) return
        if (source == AUTO && runCatching { sdrDansCarte() }.getOrDefault(false)) return
        pousse(pcm, n, rate, SDR)
    }

    private fun pousse(pcm: ShortArray, n: Int, rate: Int, src: String) {
        if (rate < 8_000) return
        val f = FloatArray(n) { pcm[it] / 32768f }
        sonDepuisMs = horloge(); sourceVue = src
        if (!fil) { traite(Bloc(f, rate, src)); return }
        demarreFil()
        // A late machine: the oldest sound goes, the card's thread never waits.
        while (!file.offer(Bloc(f, rate, src))) { if (file.poll() != null) perdus++ }
    }

    private fun demarreFil() {
        if (travail?.isAlive == true) return
        synchronized(this) {
            if (travail?.isAlive == true) return
            travail = Thread({
                while (!Thread.currentThread().isInterrupted && actif) {
                    val b = try { file.poll(500, TimeUnit.MILLISECONDS) } catch (e: InterruptedException) { break } ?: continue
                    runCatching { traite(b) }.onFailure { erreur = it.javaClass.simpleName + (it.message?.let { m -> " : $m" } ?: "") }
                }
            }, "satme-hamdrm").also { it.isDaemon = true; it.priority = Thread.MIN_PRIORITY; it.start() }
        }
    }

    /** Back to the engine's rate (a multiple of 12 kHz): 44.1 kHz (the dongle's sound) goes to 48 kHz, linearly. */
    private fun aRateMoteur(b: Bloc): FloatArray {
        if (b.rate % 12_000 == 0) return b.son
        val pas = b.rate / 48_000.0
        val n = b.son.size
        if (n == 0) return b.son
        // x counts input samples; index -1 is the last sample of the previous block.
        var x = resteRe
        val sortie = ArrayList<Float>((n / pas).toInt() + 2)
        while (x < n - 1) {
            val i = Math.floor(x).toInt(); val f = (x - i).toFloat()
            val s0 = if (i < 0) dernierEch else b.son[i]
            sortie += s0 * (1f - f) + b.son[i + 1] * f
            x += pas
        }
        resteRe = x - n; dernierEch = b.son[n - 1]
        return sortie.toFloatArray()
    }

    @Synchronized private fun traite(b: Bloc) {
        if (!actif) return
        if (flux == null || b.src != fluxSrc || b.rate != fluxRate) {
            fluxSrc = b.src; fluxRate = b.rate; resteRe = 0.0
            flux = FluxHamDrm(if (b.rate % 12_000 == 0) b.rate else 48_000, maxFenetres = 4)
            derniereAnalyse = null; enCours = null; noms.clear()
        }
        val son = aRateMoteur(b)
        val f = flux ?: return
        val touches = f.ajoute(son)
        // A new window gives a new « last » analysis (the display's state).
        f.fenetres.lastOrNull()?.let { w -> if (w.analyse !== derniereAnalyse) { derniereAnalyse = w.analyse; derniereFenetreMs = horloge() } }
        if (touches.isNotEmpty()) { for (o in touches) garde(f, o); enCours = touches.last().takeIf { !it.complet } ?: enCours }
        runCatching { if (enCours?.complet == true) enCours = null }
    }

    /** Ends the stream (a recording played back): what is left is analysed. */
    @Synchronized fun termine() {
        val f = flux ?: return
        for (o in f.termine()) garde(f, o)
        f.fenetres.lastOrNull()?.let { derniereAnalyse = it.analyse; derniereFenetreMs = horloge() }
    }

    private fun arrete() {
        travail?.interrupt(); travail = null; file.clear()
        synchronized(this) { flux = null; derniereAnalyse = null; enCours = null; noms.clear() }
    }

    private fun reprend() { /* nothing to restart: the first block does */ }

    // ------------------------------------------------------------------ files

    private fun stamp(ms: Long) = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    /** Writes (or rewrites, when segments arrived) the file of [o]: received file, JSON, PNG. */
    private fun garde(f: FluxHamDrm, o: AssembleurMot.Objet) {
        val heure = noms.getOrPut(o.transportId) {
            val ind = o.indicatif.ifBlank { f.indicatif }.replace(Regex("[^A-Za-z0-9]"), "").ifBlank { "inconnu" }
            "${stamp(horloge())}_${ind}_${o.transportId}"
        }
        val fichier = FichierRecu.de(o, f.reglage, stamp2iso(horloge())) ?: return
        dossier.mkdirs()
        val ext = fichier.nom.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(5).ifBlank { fichier.format.extension }
        val fich = File(dossier, "$heure.$ext")
        runCatching { fich.writeBytes(fichier.octets) }
        runCatching { File(dossier, "$heure.json").writeText(fichier.json()) }
        val png = File(dossier, "$heure.png")
        val jamais = essaiJp2[heure]
        when (fichier.format) {
            FormatImage.JPEG, FormatImage.PNG -> runCatching { fich.inputStream().use { i -> ImageIO.read(i)?.let { ImageIO.write(it, "png", png) } } }
            FormatImage.JP2, FormatImage.J2K -> {
                // JPEG 2000: through the optional external program, at most once a minute while it grows, once more at the end.
                if (jamais == null || fichier.complet || horloge() - jamais > 60_000L) {
                    essaiJp2[heure] = horloge()
                    runCatching { jp2(fich, png) }
                }
            }
            FormatImage.AUTRE -> {}
        }
        dernierNom = heure
        version++
    }

    private fun stamp2iso(ms: Long) = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    /** The gallery on disk, the newest first. */
    fun galerie(max: Int = 60): JSONArray {
        val a = JSONArray()
        val jsons = dossier.listFiles { x -> x.name.endsWith(".json") }?.sortedByDescending { it.name } ?: return a
        for (j in jsons.take(max)) {
            val o = runCatching { JSONObject(j.readText()) }.getOrNull() ?: continue
            val base = j.name.removeSuffix(".json")
            val fichiers = dossier.listFiles { x -> x.name.startsWith("$base.") && !x.name.endsWith(".json") }?.map { it.name }.orEmpty()
            val png = fichiers.firstOrNull { it.endsWith(".png") }
            val brut = fichiers.firstOrNull { !it.endsWith(".png") }
            o.put("id", base).put("png", png ?: JSONObject.NULL).put("fichier", brut ?: JSONObject.NULL)
            a.put(o)
        }
        return a
    }

    /** A gallery file by its name (no path), null if there is none. */
    fun fichier(nom: String): File? {
        if (nom.isBlank() || nom.contains('/') || nom.contains('\\') || nom.startsWith(".")) return null
        return File(dossier, nom).takeIf { it.isFile && it.canonicalFile.parentFile == dossier.canonicalFile }
    }

    /** Removes a picture (its files) from the gallery. */
    fun supprime(id: String): Boolean {
        if (id.isBlank() || id.contains('/') || id.contains('\\') || id.startsWith(".")) return false
        var n = 0
        dossier.listFiles { x -> x.name.startsWith("$id.") }?.forEach { if (it.delete()) n++ }
        version++
        return n > 0
    }

    // ------------------------------------------------------------------ state for the page

    /** What the receiver is doing, in one word: off, listen (no sound), search, sync, fac, reception. */
    fun phase(): String {
        if (!actif) return "off"
        val maintenant = horloge()
        if (maintenant - sonDepuisMs > 5_000L) return "silence"
        val a = derniereAnalyse
        if (a == null || maintenant - derniereFenetreMs > 100_000L) return "recherche"
        return when {
            a.mscBons > 0 -> "reception"
            a.facBons > 0 -> "fac"
            a.mode != null -> "synchro"
            else -> "recherche"
        }
    }

    fun json(): JSONObject {
        val a = derniereAnalyse
        val f = flux
        val o = JSONObject().put("present", true).put("actif", actif).put("source", source).put("sourceVue", sourceVue)
            .put("phase", phase()).put("version", version).put("perdus", perdus).put("erreur", erreur)
            .put("dossier", dossier.path).put("jp2Externe", jp2Disponible())
        if (a != null && phase() != "off") {
            val r = a.reglage
            o.put("mode", a.mode?.toString() ?: JSONObject.NULL)
                .put("largeur", r?.let { if (it.occupation == 1) 2.5 else 2.3 } ?: JSONObject.NULL)
                .put("qam", r?.qam ?: JSONObject.NULL)
                .put("protection", r?.protection ?: JSONObject.NULL)
                .put("entrelacementLong", r?.entrelacementLong ?: JSONObject.NULL)
                .put("indicatif", (a.indicatif.ifBlank { f?.indicatif.orEmpty() }))
                .put("mer", if (a.snrDb.isNaN()) JSONObject.NULL else Math.round(a.snrDb * 10) / 10.0)
                .put("correlation", Math.round(a.correlation * 100) / 100.0)
                .put("decalageHz", Math.round(a.decalageHz * 10) / 10.0)
                .put("facBons", a.facBons).put("trames", a.trames).put("mscBons", a.mscBons).put("mscTrames", a.msc.size)
                .put("pilotes", a.mode?.let { m -> JSONArray(m.pilotesFreq.toList()) } ?: JSONArray())
                .put("ecartHz", a.mode?.let { Math.round(it.ecart * 10) / 10.0 } ?: 0.0).put("dcHz", Math.round(a.dcHz))
                .put("spectre", JSONArray(a.spectre.map { Math.round(it * 10) / 10.0 }))
                .put("porteuses", JSONArray(listOf(a.porteuses.first, a.porteuses.last)).takeIf { !a.porteuses.isEmpty() } ?: JSONArray())
                .put("constellation", points(a.constellation)).put("constellationFac", points(a.constellationFac))
        }
        if (f != null) o.put("paquets", f.paquets).put("paquetsBons", f.paquetsBons)
        enCours?.let { c ->
            val att = c.attendus
            o.put("image", JSONObject().put("nom", c.nom).put("indicatif", c.indicatif).put("recus", c.recus).put("attendus", att)
                .put("fin", c.total > 0).put("segments", JSONArray((0 until minOf(att, 600)).map { if (c.segments.containsKey(it)) 1 else 0 })))
        }
        return o
    }

    private fun points(p: FloatArray): JSONArray {
        val a = JSONArray()
        for (x in p) a.put(Math.round(x * 1000) / 1000.0)
        return a
    }

    /** The gesture of the page (`POST /api/hamdrm`): on, source, supprime. */
    fun action(q: Map<String, String>): JSONObject {
        q["on"]?.let { actif = it == "1" }
        q["source"]?.let { source = it }
        q["supprime"]?.let { if (!supprime(it)) return JSONObject().put("ok", false).put("erreur", "image introuvable") }
        return JSONObject().put("ok", true)
    }

    fun jp2Disponible(): Boolean = outil("opj_decompress") != null

    companion object {
        const val AUTO = "auto"; const val CARTE = "carte"; const val SDR = "sdr"
        const val CLE_ON = "pc_hamdrm"
        const val CLE_SOURCE = "pc_hamdrm_source"
        /** About a minute and a half of sound at 48 kHz in blocks of ~20 ms: beyond, the oldest goes. */
        const val MAX_BLOCS = 4_500

        /** Where QO-100's narrowband downlink suits HamDRM: dial (USB) in Hz; the signal sits ≈ 350 Hz to 2.9 kHz above. */
        const val DESCENTE_QO100_HZ = 10_489_600_000L

        fun outil(nom: String): File? {
            val chemin = System.getenv("PATH").orEmpty().split(File.pathSeparatorChar)
            val suffixes = if (System.getProperty("os.name").lowercase().contains("win")) listOf("", ".exe") else listOf("")
            for (d in chemin) for (s in suffixes) File(d, nom + s).takeIf { it.isFile && it.canExecute() }?.let { return it }
            return null
        }

        /** JPEG 2000 → PNG by OpenJPEG's `opj_decompress`, when installed (an external program, optional). */
        fun opjDecompress(entree: File, sortie: File): Boolean {
            val exe = outil("opj_decompress") ?: return false
            val tmp = File(sortie.parentFile, sortie.name + ".tmp.png")
            val p = ProcessBuilder(exe.path, "-i", entree.path, "-o", tmp.path).redirectErrorStream(true).start()
            p.inputStream.readBytes()
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); tmp.delete(); return false }
            val ok = p.exitValue() == 0 && tmp.isFile && tmp.length() > 0
            if (ok) { sortie.delete(); tmp.renameTo(sortie) } else tmp.delete()
            return ok
        }
    }
}
