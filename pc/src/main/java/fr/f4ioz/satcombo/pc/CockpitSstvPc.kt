/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.Stockage
import fr.f4ioz.satcombo.sstv.CompositionSstv
import fr.f4ioz.satcombo.sstv.CompositionSstv.Composition
import fr.f4ioz.satcombo.sstv.ReglesSstvRf
import fr.f4ioz.satcombo.sstv.RetourSstv
import fr.f4ioz.satcombo.sstv.SstvEncoder
import fr.f4ioz.satcombo.sstv.SstvMeta
import fr.f4ioz.satcombo.sstv.SstvMode
import org.json.JSONArray
import org.json.JSONObject
import java.awt.image.BufferedImage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.imageio.ImageIO

/**
 * The SSTV cockpit's transmitting side (SSTV tab, right column): ① a source, ② a composition drawn by [RenduSstvPc],
 * ③ a mode and a way — the Pluto or the bladeRF ([EmissionSstvPc], QO-100 included) or the rig ([EmissionSstvPostePc])
 * —, ④ a queue of pictures made ready. Templates (« CQ », « Réponse », « 73 » and the operator's), the pictures pasted,
 * the queue, the pictures sent and their history live in [dossier] (SatMe-PC's data).
 *
 * **Every transmission is one click and one confirmation of the operator** ([emet] needs `confirme`): a picture of the
 * queue goes when asked, and when it is out nothing else starts — no chaining, no timer. [arrete] stops either way.
 * During a Pluto transmission to QO-100 the decoder hears the downlink: the picture received meanwhile is set beside
 * the one sent ([retour]).
 */
class CockpitSstvPc(
    private val stockage: Stockage,
    val dossier: File,
    private val indicatif: () -> String,
    private val locator: () -> String,
    private val pluto: EmissionSstvPc?,
    private val poste: EmissionSstvPostePc?,
    /** The pictures received (the gallery's), and a picture's file by its name. */
    private val recues: () -> List<SstvMeta.SstvShot> = { emptyList() },
    private val fichierRecu: (String) -> File? = { null },
    /** A picture's quality mark in the gallery (0–100), when known. */
    private val noteRecue: (String) -> Int? = { null },
    private val planche: (String) -> BufferedImage? = { null },
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    init { listOf("sources", "envoyees").forEach { File(dossier, it).mkdirs() } }

    // ------------------------------------------------------------ sources

    /** The picture behind [src] (« mire », « planche:… », « recue:… », « collee:… », « fichier:/… »), or null. */
    fun source(src: String, w: Int, h: Int): BufferedImage? {
        if (!CompositionSstv.srcValide(src)) return null
        val (k, v) = src.substringBefore(':') to src.substringAfter(':', "")
        return when (k) {
            "mire" -> MirePc.carte(w, h, indicatif().trim().uppercase(), locator(), "SatMe")
            "planche" -> planche(v)
            "recue" -> fichierRecu(v)?.takeIf { it.isFile }?.let { lis(it) }
            "collee" -> File(File(dossier, "sources"), v).takeIf { it.isFile }?.let { lis(it) }
            "fichier" -> File(v).takeIf { it.isFile && it.extension.lowercase() in IMAGES && it.length() < OCTETS_MAX }?.let { lis(it) }
            else -> null
        }
    }

    private fun lis(f: File): BufferedImage? = runCatching { ImageIO.read(f) }.getOrNull()

    /** A picture pasted or dropped on the page: kept as PNG, its source name back (« collee:… »), or why not. */
    fun colle(octets: ByteArray): Result<String> = runCatching {
        require(octets.size in 1..OCTETS_MAX) { "image trop grosse (15 Mo au plus)" }
        val b = ImageIO.read(octets.inputStream()) ?: error("ce n'est pas une image lisible (PNG, JPEG, GIF, BMP)")
        // Kept no bigger than needed for the largest mode, cropping included.
        val k = minOf(1.0, 2048.0 / maxOf(b.width, b.height))
        val r = if (k < 1.0) EmissionSstvPc.ajuste(b, Math.round(b.width * k).toInt(), Math.round(b.height * k).toInt()) else b
        val nom = java.util.UUID.randomUUID().toString().replace("-", "").take(20) + ".png"
        ImageIO.write(r, "png", File(File(dossier, "sources"), nom))
        "collee:$nom"
    }

    // ------------------------------------------------------------ drawing

    fun valeurs(t: Long = horloge()) = CompositionSstv.Valeurs(indicatif(), locator(), t)

    fun mode(c: Composition): SstvMode = SstvMode.byName(c.mode) ?: SstvMode.ALL.first()

    /** What would be sent now for [c] (RGB pixels, callsign band included): the one drawing ([RenduSstvPc.final]). */
    fun rendu(c: Composition, t: Long = horloge()): IntArray = RenduSstvPc.final(c, mode(c), valeurs(t), ::source)

    fun apercuPng(c: Composition): ByteArray = mode(c).let { m -> RenduSstvPc.png(rendu(c), m.width, m.height) }

    // ------------------------------------------------------------ templates

    private val fModeles = File(dossier, "modeles.json")

    /** The templates: those given at first, then the operator's (one of theirs with the same name replaces it). */
    fun modeles(): Map<String, Composition> {
        val m = LinkedHashMap(CompositionSstv.MODELES)
        runCatching { JSONObject(fModeles.readText()) }.getOrNull()?.let { o -> for (k in o.keys()) o.optJSONObject(k)?.let { m[k] = CompositionSstv.lis(it) } }
        return m
    }

    @Synchronized fun enregistreModele(nom: String, c: Composition): String? {
        val n = nom.trim().replace(Regex("[\\u0000-\\u001F]"), "").take(40)
        if (n.isEmpty()) return "un nom pour le modèle"
        val o = runCatching { JSONObject(fModeles.readText()) }.getOrDefault(JSONObject())
        if (!o.has(n) && o.length() >= MODELES_MAX) return "$MODELES_MAX modèles au plus"
        o.put(n, CompositionSstv.json(c.copy(dx = "", rst = "", loc = "", repondA = "", vignette = c.vignette?.let { v -> v.copy(src = v.src.takeUnless { it.startsWith("recue:") }.orEmpty()) })))
        ecrit(fModeles, o.toString(1))
        return null
    }

    /** One of the operator's templates removed (one given at first comes back as it was). */
    @Synchronized fun supprimeModele(nom: String) {
        val o = runCatching { JSONObject(fModeles.readText()) }.getOrNull() ?: return
        o.remove(nom); ecrit(fModeles, o.toString(1))
    }

    // ------------------------------------------------------------ ↩ Répondre

    /** What is written in a received picture ([LectureSstvPc]): its sender when sure, its square. */
    @Volatile var lecture: (String) -> Pair<String, String>? = { null }

    /** The composition answering the received picture [nom]: its FSK callsign (else the one read in it), its report, its thumbnail; null when unknown. */
    fun repondre(nom: String, note: Int? = null): Composition? {
        if (!CompositionSstv.srcValide("recue:$nom")) return null
        val f = fichierRecu(nom)?.takeIf { it.isFile } ?: return null
        val meta = File(f.parentFile, SstvMeta.sidecarName(f.name))
        val shot = SstvMeta.decode(f.name, if (meta.isFile) meta.readText(Charsets.UTF_8) else null)
        val lu = runCatching { lecture(f.name) }.getOrNull()
        val avec = if (shot.idFin.isBlank() && lu != null) shot.copy(idFin = lu.first) else shot
        return CompositionSstv.reponse(avec, note ?: noteRecue(f.name), modeles()["Réponse"] ?: CompositionSstv.MODELES.getValue("Réponse"),
            loc = lu?.second.orEmpty())
    }

    // ------------------------------------------------------------ the queue

    class Element(val id: String, val c: Composition, val creeMs: Long, var etat: String = "prete", var quandMs: Long = 0L, var note: String = "")

    private val fFile = File(dossier, "file.json")
    private val file: MutableList<Element> = lit()

    private fun lit(): MutableList<Element> = runCatching {
        val a = JSONArray(fFile.readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            Element(o.getString("id"), CompositionSstv.lis(o.getJSONObject("c")), o.optLong("cree"),
                // A transmission cut by a restart is not « en cours » any more.
                o.optString("etat", "prete").let { if (it == "encours") "coupee" else it }, o.optLong("quand"), o.optString("note"))
        }.toMutableList()
    }.getOrDefault(mutableListOf())

    private fun garde() {
        ecrit(fFile, JSONArray(file.map { e -> JSONObject().put("id", e.id).put("c", CompositionSstv.json(e.c)).put("cree", e.creeMs)
            .put("etat", e.etat).put("quand", e.quandMs).put("note", e.note) }).toString())
    }

    @Synchronized fun ajoute(c: Composition): String? {
        if (file.count { it.etat == "prete" } >= FILE_MAX) return null
        val id = java.lang.Long.toString(horloge(), 36) + "-" + (100 + file.size)
        file += Element(id, c, horloge())
        // The pictures sent stay at hand for a while, the oldest leave.
        file.removeAll(file.filter { it.etat != "prete" && it.id != enCours?.id }.dropLast(EMISES_GARDEES))
        garde()
        return id
    }

    @Synchronized fun retire(id: String) { if (enCours?.id != id && file.removeAll { it.id == id }) garde() }

    /** The pictures already sent (or cut) taken out of the queue. */
    @Synchronized fun videEnvoyees() { if (file.removeAll { it.etat != "prete" && it.id != enCours?.id }) garde() }

    @Synchronized fun element(id: String): Element? = file.firstOrNull { it.id == id }

    // ------------------------------------------------------------ the transmission

    /** The way: « pluto » (the Pluto or the bladeRF, as chosen in the Pluto's settings) or « poste » (the rig). */
    var voie: String
        get() = stockage.getString("sstv_cockpit_voie", "pluto").takeIf { it in VOIES } ?: "pluto"
        set(v) { if (v in VOIES) stockage.edit().putString("sstv_cockpit_voie", v).apply() }

    private class Envoi(val id: String, val voie: String, val debutMs: Long, val mode: SstvMode, val px: IntArray, val png: String,
                        val dest: String, val qo100: Boolean, val secondes: Double)

    @Volatile private var enCours: Envoi? = null
    @Volatile private var dernier: Envoi? = null
    @Volatile var message = ""; private set

    val emet: Boolean get() = (enCours?.voie == "poste" && poste?.emet == true) || (enCours?.voie == "pluto" && pluto?.etat?.emet == true)

    /** The programme's length for [c] (s): the picture, then its FSK id. */
    fun secondes(c: Composition): Double = SstvEncoder.seconds(mode(c)) + (if (c.fsk) 0.8 else 0.0)

    /** Why [c] may not go out by [v] in the context [ctx] (« air », « sat », « int », « charge »), or null: shown before any click. */
    fun refus(c: Composition, v: String, ctx: String): String? {
        val s = secondes(c)
        return when (v) {
            "poste" -> if (poste == null) "pas de poste pour émettre" else poste.refus(s, ctx == "sat")
            else -> if (pluto == null) "pas d'ADALM-PLUTO ni de bladeRF" else ReglesSstvRf.refus(pluto.demande(true, ctx == "int", ctx == "charge", ctx == "sat", s + (if (pluto.cwId) 4.0 else 0.0)))
        }
    }

    /**
     * Sends the queue's picture [id] by [v], from the operator's confirmed click ([confirme]); [ctx] as on the Pluto's
     * card. Null once sent off, else why not. Never anything after it: the next picture waits for its own click.
     */
    @Synchronized
    fun emet(id: String, v: String, confirme: Boolean, ctx: String = "air"): String? {
        if (!confirme) return "émission non confirmée"
        if (v !in VOIES) return "voie inconnue"
        if (emet || pluto?.etat?.emet == true || poste?.emet == true) return "une émission SSTV est déjà en cours : ARRÊT d'abord"
        val e = element(id) ?: return "image introuvable dans la file"
        val c = e.c
        val m = mode(c)
        val t = horloge()
        val px = runCatching { rendu(c, t) }.getOrElse { return "image impossible : " + (it.message ?: "erreur") }
        val fsk = if (c.fsk) indicatif().trim().uppercase() else null
        val err = when (v) {
            "poste" -> if (poste == null) "pas de poste pour émettre" else poste.demarre(m, px, fsk, true, ctx == "sat")
            else -> if (pluto == null) "pas d'ADALM-PLUTO ni de bladeRF" else pluto.demarre(true, ctx == "int", ctx == "charge", ctx == "sat", impose = m to px, fsk = fsk)
        }
        if (err != null) { message = err; return err }
        val png = "SatMe_SSTV_TX_" + stamp(t) + ".png"
        runCatching { File(File(dossier, "envoyees"), png).writeBytes(RenduSstvPc.png(px, m.width, m.height)) }
        val qo = v == "pluto" && ctx == "sat" && pluto?.etat?.frequenceHz?.let { ReglesSstvRf.versQo100(it) } == true
        val n = Envoi(id, v, t, m, px, png, c.dx, qo, secondes(c))
        enCours = n; dernier = n; retourCache = null
        e.etat = "encours"; e.quandMs = t; e.note = ""
        garde()
        message = "en émission : " + m.name + (if (v == "poste") " par le poste" else " par " + (pluto?.etat?.emetteur?.libelle ?: "le Pluto"))
        return null
    }

    /** ARRÊT: whatever is being sent, either way, stops now. */
    fun arrete(raison: String = "arrêt demandé") {
        runCatching { poste?.arrete(raison) }
        runCatching { if (pluto?.etat?.emet == true) pluto.arrete(raison) }
        tic()
    }

    /** Each second (and on the rig's end): a transmission over is written in the history, its picture marked. */
    @Synchronized fun tic() {
        val n = enCours ?: return
        val encore = if (n.voie == "poste") poste?.emet == true else pluto?.etat?.emet == true
        if (encore) return
        enCours = null
        val raison = if (n.voie == "poste") poste?.raison.orEmpty() else pluto?.etat?.raison.orEmpty()
        val entier = raison == "image envoyée"
        element(n.id)?.let { it.etat = if (entier) "envoyee" else "coupee"; it.note = raison; garde() }
        message = if (entier) "image envoyée" else "émission arrêtée : $raison"
        val o = JSONObject().put("t", n.debutMs).put("fichier", n.png).put("mode", n.mode.name).put("voie", n.voie)
            .put("dest", n.dest).put("entier", entier).put("raison", raison).put("qo100", n.qo100)
            .put("hz", if (n.voie == "pluto") pluto?.etat?.frequenceHz ?: 0L else 0L)
        synchronized(fHisto) { runCatching { fHisto.appendText(o.toString() + "\n") } }
    }

    // ------------------------------------------------------------ history

    private val fHisto = File(dossier, "historique.jsonl")

    fun historique(n: Int = 40): List<JSONObject> = runCatching {
        fHisto.readLines().takeLast(n).mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.reversed()
    }.getOrDefault(emptyList())

    fun envoyee(nom: String): File? = File(File(dossier, "envoyees"), File(nom).name).takeIf { it.isFile && it.name.startsWith("SatMe_SSTV_TX_") }

    // ------------------------------------------------------------ the return check (QO-100)

    @Volatile private var retourCache: Pair<String, JSONObject>? = null

    /**
     * The last Pluto transmission to QO-100 against the picture decoded from the downlink meanwhile (the same mode,
     * received from its start to two minutes after its end): null when none.
     */
    fun retour(): JSONObject? {
        val n = dernier ?: return null
        if (!n.qo100) return null
        val fin = n.debutMs + (n.secondes * 1000).toLong() + 120_000L
        val r = recues().filter { it.timeMs in n.debutMs..fin && SstvMode.byName(it.mode) == n.mode }.maxByOrNull { it.timeMs }
            ?: return JSONObject().put("envoyee", n.png).put("attente", horloge() < fin)
        retourCache?.let { (k, o) -> if (k == r.fileName) return o }
        val f = fichierRecu(r.fileName)?.takeIf { it.isFile } ?: return null
        val b = lis(f) ?: return null
        val e = RetourSstv.compare(n.px, n.mode.width, n.mode.height, EmissionSstvPc.pixels(b), b.width, b.height)
        val o = JSONObject().put("envoyee", n.png).put("recue", r.fileName).put("note", e.note).put("dx", e.decalageX).put("dy", e.decalageY)
            .put("dr", e.dr).put("dg", e.dg).put("db", e.db).put("couleur", e.couleur)
        retourCache = r.fileName to o
        return o
    }

    // ------------------------------------------------------------ for the page

    /** Its state; with [mode] (and [fsk]), « compo » says how long the page's picture lasts and why it may not go, by each way. */
    fun json(mode: String? = null, fsk: Boolean = false): JSONObject {
        tic()
        val n = enCours
        val o = JSONObject().put("ok", true).put("voie", voie).put("emet", emet).put("message", message)
            .put("indicatif", indicatif().trim().uppercase()).put("locator", locator().trim().uppercase())
            .put("modes", JSONArray(SstvMode.ALL.map { JSONObject().put("nom", it.name).put("w", it.width).put("h", it.height).put("s", Math.round(SstvEncoder.seconds(it))) }))
            .put("modeles", JSONObject().also { j -> modeles().forEach { (k, c) -> j.put(k, CompositionSstv.json(c)) } })
            .put("ordre", JSONArray(modeles().keys.toList()))
            .put("propres", JSONArray(runCatching { JSONObject(fModeles.readText()).keys().asSequence().toList() }.getOrDefault(emptyList<String>())))
            .put("champs", JSONArray(CompositionSstv.CHAMPS))
        val ctxs = listOf("air", "sat", "int", "charge")
        o.put("file", JSONArray(synchronized(this) { file.toList() }.map { e ->
            val j = JSONObject().put("id", e.id).put("c", CompositionSstv.json(e.c)).put("cree", e.creeMs).put("etat", e.etat)
                .put("quand", e.quandMs).put("note", e.note).put("s", Math.round(secondes(e.c)))
            j
        }))
        mode?.let { SstvMode.byName(it) }?.let { m ->
            val c = Composition(mode = m.name, fsk = fsk)
            val j = JSONObject().put("mode", m.name).put("fsk", fsk).put("s", Math.round(secondes(c)))
                .put("refus_poste_air", refus(c, "poste", "air") ?: "").put("refus_poste_sat", refus(c, "poste", "sat") ?: "")
            for (k in ctxs) j.put("refus_pluto_$k", refus(c, "pluto", k) ?: "")
            o.put("compo", j)
        }
        if (n != null) {
            o.put("enCours", JSONObject().put("id", n.id).put("voie", n.voie).put("mode", n.mode.name).put("debut", n.debutMs).put("envoyee", n.png)
                .put("progres", if (n.voie == "poste") poste?.json()?.optDouble("progres", 0.0) ?: 0.0 else pluto?.json()?.optDouble("progres", 0.0) ?: 0.0))
        }
        o.put("poste", poste?.json() ?: JSONObject.NULL)
        o.put("historique", JSONArray(historique()))
        o.put("retour", retour() ?: JSONObject.NULL)
        return o
    }

    private fun ecrit(f: File, s: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(s); if (!tmp.renameTo(f)) { f.writeText(s); tmp.delete() }
    }

    private fun stamp(t: Long) = SimpleDateFormat("yyyyMMdd'_'HHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(t))

    companion object {
        val VOIES = setOf("pluto", "poste")
        val IMAGES = setOf("png", "jpg", "jpeg", "gif", "bmp")
        const val OCTETS_MAX = 15 * 1024 * 1024
        const val FILE_MAX = 12
        const val EMISES_GARDEES = 8
        const val MODELES_MAX = 30
    }
}
