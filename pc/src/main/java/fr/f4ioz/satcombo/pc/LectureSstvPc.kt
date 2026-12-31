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
import fr.f4ioz.satcombo.sstv.ElementsImage
import fr.f4ioz.satcombo.sstv.LecteurTexte
import fr.f4ioz.satcombo.sstv.LecturesSstv
import fr.f4ioz.satcombo.sstv.SstvMeta
import fr.f4ioz.satcombo.sstv.SstvMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.imageio.ImageIO

/**
 * Each SSTV picture read once it is received: who sent it, to whom, the
 * grid square, the report and the text written in it ([LecteurTexte],
 * [ElementsImage], [LecturesSstv]) — beside the picture in the gallery,
 * searched there, given to « ↩ Répondre » and to the web site. One at a
 * time in the background, a few seconds after the picture so that its FSK
 * callsign is there too; the older ones only while nothing arrives.
 *
 * Kept in `sstv-lus.json`; the pictures and their sidecars are not touched.
 */
class LectureSstvPc(
    private val stockage: Stockage,
    dossierSatme: File,
    private val images: () -> File,
    private val carnet: () -> Collection<String> = { emptyList() },
    private val moi: () -> String = { "" },
    /** A pass, a picture arriving, a contact under way: the older pictures wait. */
    private val occupe: () -> Boolean = { false },
    private val horloge: () -> Long = System::currentTimeMillis,
    val lecteur: LecteurSstvPc = LecteurSstvPc(dossierSatme),
    /** What reads a picture (a test's own). */
    private val lit: ((IntArray, Int, Int) -> List<LecteurTexte.Ligne>)? = null,
    private val journal: (String) -> Unit = {},
    /** The wait before a picture just received is read. */
    private val attenteMs: Long = 5_000L,
) {
    private val fichier = File(dossierSatme, "sstv-lus.json")
    private val memoire = LecturesSstv()
    private val texte = LecteurTexte(lecteur)
    private val fil = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "satme-sstv-lecture").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    /** The older pictures still to read, oldest first. */
    private val arriere = java.util.concurrent.ConcurrentLinkedDeque<String>()
    private val enAttente = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** Pictures that could not be read: not tried again in this run. */
    private val illisibles = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile private var total = 0
    @Volatile private var charge = false
    @Volatile private var modifie = false
    @Volatile private var ecritMs = 0L
    /** Changes with what is known: the page asks again. */
    @Volatile var version = 0L; private set
    @Volatile var derniere = ""; private set
    @Volatile var erreur = ""; private set

    var actif: Boolean
        get() = stockage.getBoolean("sstv_lecture", true)
        set(v) { stockage.edit().putBoolean("sstv_lecture", v).apply() }

    private fun pret() = actif && (lit != null || lecteur.installe())

    /** Starts looking for pictures not read yet (those of the last hours, however they were made). */
    fun demarre() {
        fil.execute { runCatching { chargeDisque() } }
        fil.scheduleWithFixedDelay({ runCatching { tic() }.onFailure { erreur = it.message ?: it.javaClass.simpleName } }, 10, 5, TimeUnit.SECONDS)
    }

    fun arrete() { fil.shutdown(); if (modifie) runCatching { ecrit() } }

    /** A picture just received: read shortly, then [apres] (at once when nothing reads; never later than [DELAI_MAX_MS]). */
    fun recue(nom: String, apres: () -> Unit = {}) {
        if (!pret()) { apres(); return }
        val dit = AtomicBoolean(false)
        fun finit() { if (dit.compareAndSet(false, true)) runCatching(apres) }
        enAttente += nom
        fil.schedule({ try { lis(nom) } finally { enAttente -= nom; finit() } }, attenteMs, TimeUnit.MILLISECONDS)
        delais.schedule({ finit() }, DELAI_MAX_MS, TimeUnit.MILLISECONDS)
    }

    private val delais = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "satme-sstv-lecture-delai").apply { isDaemon = true } }

    /** What picture [nom] says, or null: not read, or nothing in it. */
    fun elements(nom: String): ElementsImage.Elements? = memoire.fiche(nom)?.elements?.takeIf { !it.vide }

    /** The sender of [nom] when it is sure, else "". */
    fun emetteurSur(nom: String): String = elements(nom)?.takeIf { it.surete >= ElementsImage.Surete.SUR }?.emetteur.orEmpty()

    /** The pictures already received, read too (those of the last [jours]; 0: all). */
    fun relis(jours: Int = 0): Int {
        val depuis = if (jours > 0) horloge() - jours * 86_400_000L else 0L
        val l = noms().filter { n -> memoire.fiche(n) == null && n !in arriere && quand(n) >= depuis }.sortedBy { quand(it) }
        arriere.addAll(l); total = arriere.size
        return l.size
    }

    private fun quand(nom: String) = SstvMeta.parseName(nom).timeMs
    private fun noms(): List<String> = images().list { _, n -> n.startsWith("SatMe_SSTV_") && n.endsWith(".png") }.orEmpty().toList()

    // ------------------------------------------------------------------ in the background

    private var balayeMs = 0L
    private var refaitMs = 0L
    private var refaitVersion = 0L

    private fun tic() {
        if (!charge) return
        val t = horloge()
        if (pret() && t - balayeMs > BALAYAGE_MS) {
            balayeMs = t
            val la = noms()
            val present = la.toHashSet()
            memoire.toutes().map { it.nom }.filter { it !in present }.takeIf { it.isNotEmpty() }?.let { memoire.retire(it); change() }
            // Made some other way (decoded again from the IQ, put together): read like the others. An FSK callsign come late: heard.
            for (n in la) {
                if (t - quand(n) > RECENT_MS || n in illisibles) continue
                val f = memoire.fiche(n)
                if (f == null) { if (n !in enAttente && t - File(images(), n).lastModified() > 5_000L) lis(n) }
                else if (f.idFin.isEmpty()) meta(n).idFin.takeIf { it.isNotEmpty() }?.let { id -> if (memoire.identifie(n, id, moi(), ::auCarnet).isNotEmpty()) change() }
            }
        }
        // Callsigns known since then settle the doubtful ones read before them.
        if (arriere.isEmpty() && version != refaitVersion && t - refaitMs > REFAIT_MS) {
            if (memoire.refait(moi(), ::auCarnet).isNotEmpty()) change()
            refaitMs = t
            refaitVersion = version
        }
        // The older ones: a few at a time, nothing else going on.
        val debut = System.nanoTime()
        while (pret() && arriere.isNotEmpty() && !runCatching(occupe).getOrDefault(true) && System.nanoTime() - debut < 4_000_000_000L) {
            val n = arriere.poll() ?: break
            if (memoire.fiche(n) == null) lis(n)
            if (arriere.isEmpty()) { total = 0; memoire.refait(moi(), ::auCarnet); change() }
        }
        if (modifie && t - ecritMs > (if (arriere.isEmpty()) 5_000L else 60_000L)) ecrit()
    }

    private fun meta(nom: String): SstvMeta.SstvShot =
        SstvMeta.decode(nom, runCatching { File(images(), SstvMeta.sidecarName(nom)).readText(Charsets.UTF_8) }.getOrNull())

    @Volatile private var carnetVu: Pair<Long, Set<String>> = 0L to emptySet()
    private fun auCarnet(base: String): Boolean {
        val t = horloge()
        if (t - carnetVu.first > 600_000L) carnetVu = t to runCatching { carnet().mapTo(HashSet()) { ElementsImage.base(it.uppercase()) } }.getOrDefault(HashSet())
        return base in carnetVu.second
    }

    private fun litImage(px: IntArray, w: Int, h: Int) = lit?.invoke(px, w, h) ?: texte.lis(px, w, h)

    private class Image(val px: IntArray, val w: Int, val h: Int)
    private fun image(nom: String): Image? = runCatching { ImageIO.read(File(images(), nom)) }.getOrNull()
        ?.let { Image(it.getRGB(0, 0, it.width, it.height, null, 0, it.width), it.width, it.height) }

    private fun lis(nom: String) {
        try {
            val i = image(nom) ?: run { illisibles += nom; return }
            val m = meta(nom)
            val hMode = maxOf(i.h, SstvMode.byName(m.mode)?.height ?: i.h)
            val lignes = litImage(i.px, i.w, i.h)
            val entiere = m.complete && i.h == hMode && !hautPerdu(i)
            val c = memoire.ajoute(nom, m.timeMs, m.satName, i.h, entiere, lignes, LecturesSstv.signature(i.px, i.w, i.h, hMode), m.idFin, moi(), ::auCarnet)
            moyenne(c.first(), i)
            erreur = ""; derniere = nom
            change()
        } catch (e: Throwable) {
            illisibles += nom; erreur = e.message ?: e.javaClass.simpleName
            runCatching { journal("SSTV : lecture de $nom impossible : $erreur") }
        }
    }

    /** Its first rows never received (one grey): what they said is not known. */
    private fun hautPerdu(i: Image): Boolean = i.h > 8 && (0 until 6).all { y -> (0 until i.w).all { x -> i.px[y * i.w + x] and 0xFFFFFF == 0x808080 } }

    /** The same picture received many times and never clear enough: their mean read. */
    private fun moyenne(f: LecturesSstv.Fiche, i: Image) {
        val copies = memoire.pourMoyenne(f) ?: return
        val l = copies.takeLast(LecturesSstv.COPIES_MAX).mapNotNull { image(it.nom) }.filter { it.w == i.w && it.h == i.h }
        if (l.size < 4) return
        memoire.ajouteMoyenne(copies, litImage(LecturesSstv.moyenne(l.map { it.px }, i.w, i.h), i.w, i.h), moi())
    }

    // ------------------------------------------------------------------ kept

    private fun change() { modifie = true; version++ }
    private fun chargeDisque() { if (fichier.isFile) memoire.charge(fichier.readText()); charge = true; version++ }
    private fun ecrit() {
        val part = File(fichier.path + ".part")
        part.writeText(memoire.json())
        java.nio.file.Files.move(part.toPath(), fichier.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        modifie = false; ecritMs = horloge()
    }

    // ------------------------------------------------------------------ the page

    /** The reader's state; with [avecImages], what each picture says. */
    fun json(avecImages: Boolean): JSONObject = lecteur.etat().put("ok", true).put("actif", actif).put("version", version)
        .put("lues", memoire.toutes().size).put("reste", arriere.size).also { if (!lecteur.enCours && total > 0) it.put("total", total) }.put("erreurLecture", erreur).also { o ->
            if (avecImages) o.put("images", JSONObject().also { m -> memoire.toutes().forEach { f -> if (!f.elements.vide) m.put(f.nom, json(f.elements)) } })
        }

    private fun json(e: ElementsImage.Elements) = JSONObject().put("e", e.emetteur).put("s", e.surete.code).put("x", e.texte).also { o ->
        if (e.correspondants.isNotEmpty()) o.put("c", JSONArray(e.correspondants))
        if (e.locators.isNotEmpty()) o.put("l", JSONArray(e.locators))
        if (e.report.isNotEmpty()) o.put("r", e.report)
        if (e.parCopies) o.put("p", true)
    }

    /** A page's action: null when done, else why not. */
    fun action(quoi: String, p: (String) -> String): String? = when (quoi) {
        "installer" -> if (lecteur.installe { relis(JOURS_INSTALLATION) }) null else "installation déjà en cours"
        "supprimer" -> { arriere.clear(); total = 0; if (lecteur.supprime(runCatching(gardeMoteur).getOrDefault(true))) null else "installation en cours" }
        "actif" -> { actif = p("on") == "1"; null }
        "relire" -> if (!lecteur.installe()) "lecteur non installé" else { relis(0); null }
        "arreter" -> { arriere.clear(); total = 0; null }
        else -> "inconnu"
    }

    /** ONNX Runtime also serves the denoiser. */
    @Volatile var gardeMoteur: () -> Boolean = { true }

    companion object {
        private const val DELAI_MAX_MS = 30_000L
        private const val BALAYAGE_MS = 30_000L
        private const val REFAIT_MS = 5 * 60_000L
        private const val RECENT_MS = 3 * 3_600_000L
        /** Once installed: the pictures of the last weeks are read by themselves. */
        const val JOURS_INSTALLATION = 45
    }
}
