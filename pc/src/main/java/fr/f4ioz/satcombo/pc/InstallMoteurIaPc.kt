/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.i18n.t
import fr.f4ioz.satcombo.i18n.tf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A NVIDIA card: its name and its memory (MiB). */
data class GpuIa(val nom: String, val mib: Int)

/**
 * What the optional AI engines' installers do to the machine, behind one door: the real one ([OutilsInstallIaReels]),
 * or a fake that writes small files in a temporary folder ([OutilsInstallIaSimules], the tests and a page tried without
 * downloading anything).
 */
interface OutilsInstallIa {
    /** The NVIDIA card (nvidia-smi), null when none answers. */
    fun gpu(): GpuIa?
    /** Bytes free on the disk of [f] (its nearest existing parent). */
    fun libre(f: File): Long
    /** Downloads [url] into [dest], going on from what [dest] already holds (HTTP Range); [progres] the bytes now in [dest]. */
    fun telecharge(url: String, dest: File, progres: (Long) -> Unit, annule: () -> Boolean)
    /** Runs [cmd], each line of its output to [ligne]; its exit code (−1: cancelled). */
    fun lance(cmd: List<String>, env: Map<String, String>, dossier: File?, ligne: (String) -> Unit, annule: () -> Boolean): Int
    /** A program on the PATH, null when absent. */
    fun trouve(nom: String): String?
    /** A GET's body, null when nothing answers (or not 2xx). */
    fun get(url: String, delaiMs: Int = 4000): String?
    /** A request with a JSON body, its answer line by line to [ligne] (Ollama's streams); false when it failed. */
    fun envoie(url: String, corps: String, methode: String = "POST", ligne: (String) -> Unit = {}, annule: () -> Boolean = { false }): Boolean
    /** A server left running beside SatMe-PC (Ollama), its output appended to [journal]. */
    fun demarre(cmd: List<String>, env: Map<String, String>, journal: File): Process?
}

/** Cancelled by the user: the step stops, what was done is kept for « Reprendre ». */
class AnnuleIa : RuntimeException("annulé")

/**
 * One optional AI engine of SatMe-PC that SatMe can install itself, in steps: each step is recorded once done
 * (`moteurs-ia/<id>.json` in SatMe's folder), a download goes on from its `.part` after a cut, every file is checked
 * (SHA-256, or the git blob's SHA-1 for Hugging Face's small files) before it is kept, nothing is ever written over an
 * install made by hand (found without SatMe's record: « installé à la main », left as it is, never removed).
 */
abstract class MoteurIa(val id: String, val racine: File, protected val o: OutilsInstallIa) {

    class Licence(val nom: String, val licence: String, val url: String, val note: String = "") {
        fun json(): JSONObject = JSONObject().put("nom", nom).put("licence", licence).put("url", url).put("note", note)
    }

    /** A file to fetch: where it goes ([chemin], under the step's folder), where from, its size, its print (« sha256:… » or « git:… »). */
    class Fichier(val chemin: String, val url: String, val octets: Long, val empreinte: String)

    /** A step: [octets] its weight in the progress (what it downloads); [faite] true when what it makes is already there. */
    class Etape(val id: String, val libelle: String, val octets: Long = 0, val faite: () -> Boolean = { false }, val fait: () -> Unit)

    enum class Statut { ABSENT, INSTALLE, MANUEL, PARTIEL, ETRANGER }

    abstract val nom: String
    /** What SatMe installs (versions, revisions). */
    abstract val version: String
    abstract val licences: List<Licence>
    /** About what is downloaded, and what it takes on the disk once installed. */
    abstract val telechargeOctets: Long
    abstract val disqueOctets: Long
    /** The card's memory it needs (0: the processor will do). */
    open val vramMinMib: Int = 0
    /** Where it is installed. */
    abstract val dossier: File
    /** The engine works as it is now (whoever installed it). */
    abstract fun utilisable(): Boolean
    /** The engine as SatMe installs it is there, in [dossier]. */
    open fun utilisableIci(): Boolean = utilisable()
    /** Why it cannot be installed by SatMe on this system (platform), null when it can. */
    open fun refusPlateforme(): String? = null
    /** What is missing on the system before starting (a program to install with its exact command), null when nothing. */
    open fun prerequis(): String? = null
    /** What was found, in words (a version, « Ollama du système »…), "" when nothing to say. */
    open fun detail(): String = ""
    /** The steps, worked out when the installation starts. */
    protected abstract fun etapes(): List<Etape>
    /** Before the folder goes (a server stopped, a model taken back). */
    protected open fun avantSuppression() {}
    /** A command for those who prefer to install it themselves (shown, never run), "" when none. */
    open fun commandeManuelle(): String = ""

    /** Refusals from outside: the demonstration, a pass near (its words), set by [MoteursIaPc]. */
    @Volatile var refusDemo: () -> String? = { null }
    @Volatile var occupe: () -> String? = { null }
    /** Seconds between two looks while waiting for a pass to end. */
    @Volatile var pauseMs = 5000L

    // ---------------------------------------------------------------- the record

    val fichierEtat: File get() = File(racine, "moteurs-ia/$id.json")

    fun enregistre(): JSONObject? = runCatching { JSONObject(fichierEtat.readText(Charsets.UTF_8)) }.getOrNull()

    @Synchronized private fun ecrit(e: JSONObject) {
        fichierEtat.parentFile.mkdirs()
        val tmp = File(fichierEtat.parentFile, fichierEtat.name + ".tmp")
        tmp.writeText(e.toString(1), Charsets.UTF_8)
        if (!tmp.renameTo(fichierEtat)) { fichierEtat.delete(); tmp.renameTo(fichierEtat) }
    }

    private fun faites(): Set<String> = enregistre()?.optJSONArray("faites")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty()

    private fun marqueFaite(e: String) {
        val r = enregistre() ?: JSONObject()
        val a = r.optJSONArray("faites") ?: JSONArray()
        if ((0 until a.length()).none { a.optString(it) == e }) a.put(e)
        ecrit(r.put("faites", a))
    }

    open fun statut(): Statut {
        val r = enregistre()
        return when {
            r != null && r.has("fini") && utilisableIci() -> Statut.INSTALLE
            r != null -> Statut.PARTIEL
            utilisable() -> Statut.MANUEL
            dossier.isDirectory && (dossier.list()?.isNotEmpty() == true) -> Statut.ETRANGER
            else -> Statut.ABSENT
        }
    }

    // ---------------------------------------------------------------- the run

    @Volatile var enCours = false; private set
    @Volatile var pause = ""; private set
    @Volatile var etape = ""; private set
    @Volatile var etapeN = 0; private set
    @Volatile var etapes = 0; private set
    @Volatile var erreur = ""; private set
    @Volatile var annule = false; private set
    @Volatile var fini = false; private set
    @Volatile private var octetsBase = 0L
    @Volatile private var octetsEtape = 0L
    @Volatile private var octetsTotal = 0L
    private val journal = ArrayDeque<String>()

    fun lignes(): List<String> = synchronized(journal) { journal.toList() }
    protected fun note(l: String) { if (l.isBlank()) return; synchronized(journal) { journal.addLast(l.take(300)); while (journal.size > 60) journal.removeFirst() } }
    /** The bytes of the step under way (its downloads). */
    protected fun avance(octets: Long) { octetsEtape = octets }

    fun progres(): Double = if (octetsTotal <= 0) 0.0 else ((octetsBase + octetsEtape).toDouble() / octetsTotal).coerceIn(0.0, 1.0)

    /** What is still to put on the disk (the folder's present size taken off). */
    open fun restantOctets(): Long = (disqueOctets - taille(dossier)).coerceAtLeast(0L)

    /** Where the disk's free space is looked at. */
    protected open fun disque(): File = dossier

    /**
     * Starts (or takes up again) the installation in the background; null when started, else why not, in words:
     * already there (by hand or by SatMe), a folder not SatMe's, the licences not accepted, no card or too small a one,
     * too little room, a pass near, a program missing (with the command to install it).
     */
    @Synchronized fun installe(accepte: Boolean): String? {
        if (enCours) return t("mia_deja_en_cours")
        refusDemo()?.let { return it }
        refusPlateforme()?.let { return it }
        when (statut()) {
            Statut.MANUEL -> return t("mia_deja_manuel")
            Statut.INSTALLE -> return t("mia_deja_installe")
            Statut.ETRANGER -> return tf("mia_etranger", dossier.absolutePath)
            else -> {}
        }
        if (!accepte) return t("mia_licence_a_accepter")
        refusMateriel()?.let { return it }
        prerequis()?.let { return it }
        occupe()?.let { return tf("mia_passage", it) }
        // A repair (installed once, something gone since): every step looked at again; what is there is not fetched twice.
        val r = enregistre()?.also { if (it.has("fini")) it.put("faites", JSONArray()) }
            ?: JSONObject().put("moteur", id).put("debut", System.currentTimeMillis()).put("faites", JSONArray())
        ecrit(r.put("version", version).put("licencesAcceptees", System.currentTimeMillis()).put("dossier", dossier.absolutePath).also { it.remove("fini") })
        enCours = true; erreur = ""; annule = false; fini = false; pause = ""; etape = t("mia_preparation"); octetsBase = 0; octetsEtape = 0
        synchronized(journal) { journal.clear() }
        thread(isDaemon = true, name = "satme-mia-$id") { deroule() }
        return null
    }

    /** No card, too small a one, too little room: why not, else null. */
    fun refusMateriel(): String? {
        if (vramMinMib > 0) {
            val g = o.gpu() ?: return tf("mia_gpu_absent", nom, goCarte(vramMinMib))
            if (g.mib < vramMinMib) return tf("mia_gpu_petit", nom, g.nom, goCarte(g.mib), goCarte(vramMinMib))
        }
        val besoin = restantOctets() + MARGE_DISQUE
        val ou = existant(disque())
        val libre = o.libre(ou)
        if (libre < besoin) return tf("mia_disque", go(besoin), go(libre), ou.absolutePath)
        return null
    }

    private fun deroule() {
        try {
            val es = etapes()
            etapes = es.size
            octetsTotal = es.sumOf { it.octets }.coerceAtLeast(1)
            val deja = faites()
            for ((i, e) in es.withIndex()) {
                if (annule) throw AnnuleIa()
                attendLibre()
                etapeN = i + 1; etape = e.libelle; octetsEtape = 0
                if (e.id in deja || e.faite()) { note("✓ " + e.libelle); octetsBase += e.octets; continue }
                note("— " + e.libelle)
                e.fait()
                if (annule) throw AnnuleIa()
                marqueFaite(e.id)
                octetsBase += e.octets; octetsEtape = 0
            }
            ecrit((enregistre() ?: JSONObject()).put("fini", System.currentTimeMillis()))
            etape = t("mia_installe"); fini = true
            note(t("mia_installe"))
        } catch (x: AnnuleIa) {
            erreur = ""; etape = t("mia_annule"); note(t("mia_annule"))
        } catch (x: Throwable) {
            erreur = x.message ?: x.javaClass.simpleName
            note(erreur)
        } finally { enCours = false; pause = "" }
    }

    /** A pass under way or near: the next step waits (nothing heavy runs beside a pass). */
    private fun attendLibre() {
        while (true) {
            val r = occupe() ?: break
            pause = r
            if (annule) throw AnnuleIa()
            Thread.sleep(pauseMs)
        }
        pause = ""
    }

    fun annule() { if (enCours) annule = true }

    /** Takes away what SatMe installed (never an install made by hand); null when done, else why not. */
    @Synchronized fun desinstalle(): String? {
        if (enCours) return t("mia_deja_en_cours")
        if (enregistre() == null) return if (utilisable()) t("mia_manuel_garde") else t("mia_rien")
        avantSuppression()
        if (dossier.exists() && !supprimeSous(dossier, racine)) return tf("mia_suppression_echec", dossier.absolutePath)
        fichierEtat.delete()
        fini = false; erreur = ""; etape = ""
        return null
    }

    // ---------------------------------------------------------------- helpers for the steps

    /** Runs [cmd] at the lowest priority (Linux), fails with its last line on a non-zero exit. */
    protected fun lance(cmd: List<String>, env: Map<String, String> = ENV, dossier: File? = null, filtre: (String) -> Boolean = { false }) {
        val c = if (OutilsPc.windows) cmd else PhoniePc.prioriteBasse(cmd)
        note("$ " + cmd.joinToString(" "))
        var derniere = ""
        val code = o.lance(c, env, dossier, { l -> if (!filtre(l) && l.isNotBlank()) { note(l); derniere = l } }, { annule })
        if (annule) throw AnnuleIa()
        if (code != 0) throw IllegalStateException(tf("mia_commande_echec", cmd.firstOrNull()?.let { File(it).name } ?: "?", code, derniere))
    }

    /** Fetches [fichiers] into [dans] (each checked, each kept only when right); what is there at its size is not fetched again. */
    protected fun telechargeTout(fichiers: List<Fichier>, dans: File) {
        var faits = 0L
        for (f in fichiers) {
            if (annule) throw AnnuleIa()
            val dest = File(dans, f.chemin)
            if (dest.isFile && dest.length() == f.octets) { faits += f.octets; avance(faits); continue }
            dest.parentFile.mkdirs()
            val part = File(dest.parentFile, dest.name + ".part")
            if (part.isFile && part.length() > f.octets) part.delete()
            note(tf("mia_telecharge", f.chemin, go(f.octets)))
            val base = faits
            o.telecharge(f.url, part, { n -> avance(base + n) }, { annule })
            if (annule) throw AnnuleIa()
            if (part.length() != f.octets) throw IllegalStateException(tf("mia_taille_fausse", f.chemin, part.length(), f.octets))
            if (!empreinteOk(part, f.empreinte)) { part.delete(); throw IllegalStateException(tf("mia_somme_fausse", f.chemin)) }
            if (!part.renameTo(dest)) { dest.delete(); if (!part.renameTo(dest)) throw IllegalStateException(tf("mia_ecriture", dest.absolutePath)) }
            faits += f.octets; avance(faits)
        }
    }

    /** The lines « <sha256>  <name> » of the weights fetched, for the folder's SHA256-poids.txt. */
    protected fun listeEmpreintes(fichiers: List<Fichier>): String =
        fichiers.filter { it.empreinte.startsWith("sha256:") }.joinToString("") { it.empreinte.removePrefix("sha256:") + "  " + it.chemin + "\n" }

    /** A file of SatMe-PC's resources written into [dest] (exec: made executable). */
    protected fun ressource(chemin: String, dest: File, exec: Boolean = false) {
        val b = MoteurIa::class.java.getResourceAsStream("/moteurs-ia/$chemin")?.use { it.readBytes() }
            ?: throw IllegalStateException("$chemin manque dans SatMe-PC")
        dest.parentFile.mkdirs()
        dest.writeBytes(b)
        if (exec) dest.setExecutable(true, false)
    }

    fun json(): JSONObject {
        val s = statut()
        val cmdMan = commandeManuelle()
        return JSONObject().put("id", id).put("nom", nom).put("version", version).put("statut", s.name.lowercase())
            .put("detail", detail()).put("installe", s == Statut.INSTALLE || s == Statut.MANUEL).put("utilisable", utilisable())
            .put("desinstallable", enregistre() != null && !enCours).put("enCours", enCours).put("pause", pause).put("etape", etape)
            .put("etapeN", etapeN).put("etapes", etapes).put("progres", progres()).put("erreur", erreur).put("fini", fini)
            .put("lignes", JSONArray(lignes().takeLast(12))).put("telecharge", go(telechargeOctets)).put("disque", go(disqueOctets))
            .put("telechargeOctets", telechargeOctets).put("vramMin", if (vramMinMib > 0) goCarte(vramMinMib) else "")
            .put("refus", refusPlateforme() ?: if (s == Statut.ETRANGER) tf("mia_etranger", dossier.absolutePath) else "")
            .put("dossier", dossier.absolutePath).put("commande", cmdMan)
            .put("licences", JSONArray(licences.map { it.json() }))
    }

    companion object {
        /** Kept free beyond what the engine takes. */
        const val MARGE_DISQUE = 1_000_000_000L
        val ENV = mapOf("PYTHONIOENCODING" to "utf-8", "PYTHONUNBUFFERED" to "1", "PYTHONNOUSERSITE" to "1",
            "PIP_DISABLE_PIP_VERSION_CHECK" to "1", "HF_HUB_DISABLE_TELEMETRY" to "1", "OMP_THREAD_LIMIT" to "1")

        fun go(octets: Long): String = String.format(java.util.Locale.ROOT, "%.1f Go", octets / 1e9).replace('.', if (fr.f4ioz.satcombo.i18n.I18n.current() == fr.f4ioz.satcombo.i18n.Lang.EN) '.' else ',')
            .let { if (fr.f4ioz.satcombo.i18n.I18n.current() == fr.f4ioz.satcombo.i18n.Lang.EN) it.replace("Go", "GB") else it }

        /** A card's memory as sold (7800 or 8192 MiB: « 8 Go »). */
        fun goCarte(mib: Int): String = ((mib + 400) / 1024).toString() + if (fr.f4ioz.satcombo.i18n.I18n.current() == fr.f4ioz.satcombo.i18n.Lang.EN) " GB" else " Go"

        fun existant(f: File): File { var x: File? = f.absoluteFile; while (x != null && !x.exists()) x = x.parentFile; return x ?: File("/") }

        fun sha256(f: File): String = hache(f, "SHA-256", null)

        /** Git's print of a file (what Hugging Face gives for its small files): SHA-1 of « blob <size>\0 » and the bytes. */
        fun gitBlob(f: File): String = hache(f, "SHA-1", "blob ${f.length()}\u0000".toByteArray())

        private fun hache(f: File, algo: String, entete: ByteArray?): String {
            val md = MessageDigest.getInstance(algo)
            entete?.let { md.update(it) }
            f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        fun empreinteOk(f: File, empreinte: String): Boolean = when {
            empreinte.startsWith("sha256:") -> sha256(f) == empreinte.removePrefix("sha256:")
            empreinte.startsWith("git:") -> gitBlob(f) == empreinte.removePrefix("git:")
            else -> false
        }

        /** A folder's size on disk, links not followed. */
        fun taille(f: File): Long = if (!f.exists()) 0L else runCatching {
            Files.walk(f.toPath()).use { w -> w.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }.mapToLong { Files.size(it) }.sum() }
        }.getOrDefault(0L)

        /** Deletes [dossier] — only when it lies inside [racine], links removed as links (never what they point to). */
        fun supprimeSous(dossier: File, racine: File): Boolean {
            val d = dossier.canonicalFile; val r = racine.canonicalFile
            if (d == r || !d.path.startsWith(r.path + File.separator)) return false
            return runCatching {
                Files.walkFileTree(dossier.absoluteFile.toPath(), object : SimpleFileVisitor<Path>() {
                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult { Files.delete(file); return FileVisitResult.CONTINUE }
                    override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult { Files.delete(dir); return FileVisitResult.CONTINUE }
                })
                true
            }.getOrDefault(false)
        }

        /** The machine's processor, as the release files name it. */
        fun arch(): String = when (System.getProperty("os.arch").orEmpty().lowercase()) { "amd64", "x86_64" -> "amd64"; "aarch64", "arm64" -> "arm64"; else -> System.getProperty("os.arch").orEmpty() }
        val linux: Boolean get() = System.getProperty("os.name").orEmpty().startsWith("Linux")
    }
}

/** The real tools: HTTP with Range, processes, nvidia-smi. */
class OutilsInstallIaReels : OutilsInstallIa {

    override fun gpu(): GpuIa? = runCatching {
        val p = ProcessBuilder("nvidia-smi", "--query-gpu=name,memory.total", "--format=csv,noheader,nounits").redirectErrorStream(true).start()
        val s = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(10, TimeUnit.SECONDS) || p.exitValue() != 0) return@runCatching null
        s.lineSequence().mapNotNull { l -> l.split(',').takeIf { it.size >= 2 }?.let { GpuIa(it[0].trim(), it[1].trim().toIntOrNull() ?: 0) } }.maxByOrNull { it.mib }
    }.getOrNull()

    override fun libre(f: File): Long = MoteurIa.existant(f).usableSpace

    override fun telecharge(url: String, dest: File, progres: (Long) -> Unit, annule: () -> Boolean) {
        var u = URI(url)
        var sauts = 0
        while (true) {
            val deja = if (dest.isFile) dest.length() else 0L
            val c = u.toURL().openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000; c.readTimeout = 120_000
            c.setRequestProperty("User-Agent", "SatMe-PC")
            if (deja > 0) c.setRequestProperty("Range", "bytes=$deja-")
            val code = c.responseCode
            if (code in 300..399 && sauts < 8) { u = u.resolve(c.getHeaderField("Location")); c.disconnect(); sauts++; continue }
            if (code == 416) { c.disconnect(); return }
            if (code != 200 && code != 206) throw IllegalStateException("HTTP $code : $url")
            val ajoute = code == 206
            var n = if (ajoute) deja else 0L
            c.inputStream.use { i -> java.io.FileOutputStream(dest, ajoute).use { out ->
                val b = ByteArray(1 shl 16)
                while (true) {
                    if (annule()) return
                    val k = i.read(b); if (k < 0) break
                    out.write(b, 0, k); n += k; progres(n)
                }
            } }
            return
        }
    }

    override fun lance(cmd: List<String>, env: Map<String, String>, dossier: File?, ligne: (String) -> Unit, annule: () -> Boolean): Int {
        val pb = ProcessBuilder(cmd).redirectErrorStream(true)
        pb.environment().putAll(env)
        dossier?.let { pb.directory(it) }
        val p = pb.start()
        p.outputStream.close()
        val veille = thread(isDaemon = true) {
            while (p.isAlive) {
                if (annule()) { runCatching { p.descendants().forEach { it.destroyForcibly() } }; p.destroyForcibly(); break }
                Thread.sleep(300)
            }
        }
        runCatching { p.inputStream.bufferedReader(Charsets.UTF_8).forEachLine(ligne) }
        val code = p.waitFor()
        veille.join(1000)
        return if (annule()) -1 else code
    }

    override fun trouve(nom: String): String? = OutilsPc.trouve(nom)

    override fun get(url: String, delaiMs: Int): String? = runCatching {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        c.connectTimeout = minOf(delaiMs, 3000); c.readTimeout = delaiMs
        if (c.responseCode !in 200..299) null else c.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
    }.getOrNull()

    override fun envoie(url: String, corps: String, methode: String, ligne: (String) -> Unit, annule: () -> Boolean): Boolean = runCatching {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = 300_000
        c.requestMethod = methode; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(corps.toByteArray(Charsets.UTF_8)) }
        if (c.responseCode !in 200..299) { ligne(runCatching { c.errorStream?.use { String(it.readBytes()) } }.getOrNull().orEmpty()); return@runCatching false }
        c.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
            while (true) { if (annule()) { c.disconnect(); return@runCatching false }; val l = r.readLine() ?: break; ligne(l) }
        }
        true
    }.getOrDefault(false)

    override fun demarre(cmd: List<String>, env: Map<String, String>, journal: File): Process? = runCatching {
        journal.parentFile.mkdirs()
        val pb = ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(journal))
        pb.environment().putAll(env)
        pb.start().also { it.outputStream.close() }
    }.getOrNull()
}

/**
 * Fake tools: nothing downloaded, nothing installed. A « download » writes the bytes [MoteursIaPc.contenuSimule] gives
 * for that address, a command writes what the step looks for (a venv's python, an extracted archive), a fake Ollama answers.
 * For the tests, and for a page tried with SATME_MOTEURS_IA_SIMULE=1.
 */
open class OutilsInstallIaSimules(
    var carte: GpuIa? = GpuIa("Carte simulée", 12288),
    var libreOctets: Long = Long.MAX_VALUE / 4,
    /** Milliseconds a fake step takes (0 in the tests). */
    var lenteurMs: Long = 0,
) : OutilsInstallIa {
    /** Addresses whose download writes wrong bytes (a checksum test). */
    val corrompues = mutableSetOf<String>()
    /** A download that stops halfway once, as a cut connection (resume test). */
    val coupees = mutableSetOf<String>()
    /** Commands (their first word's name) that fail. */
    val echouent = mutableSetOf<String>()
    val telechargees = mutableListOf<String>()
    val commandes = mutableListOf<List<String>>()
    /** Programs « on the PATH ». */
    val programmes = mutableSetOf("python3.12", "tar", "zstd")
    /** The fake Ollama: running, its models. */
    @Volatile var ollamaEnMarche = false
    val modelesOllama = mutableListOf<String>()
    val supprimesOllama = mutableListOf<String>()

    override fun gpu(): GpuIa? = carte
    override fun libre(f: File): Long = libreOctets

    override fun telecharge(url: String, dest: File, progres: (Long) -> Unit, annule: () -> Boolean) {
        synchronized(telechargees) { telechargees += url }
        val tout = MoteursIaPc.contenuSimule(url).let { if (url in corrompues) it.copyOf().also { b -> if (b.isNotEmpty()) b[0] = (b[0] + 1).toByte() } else it }
        val deja = if (dest.isFile) dest.length().toInt().coerceAtMost(tout.size) else 0
        val fin = if (coupees.remove(url)) maxOf(deja, tout.size / 2) else tout.size
        java.io.FileOutputStream(dest, true).use { it.write(tout, deja, fin - deja) }
        if (lenteurMs > 0) Thread.sleep(lenteurMs)
        progres(fin.toLong())
        if (fin < tout.size) throw IOException("connexion coupée (simulée)")
    }

    override fun lance(cmd: List<String>, env: Map<String, String>, dossier: File?, ligne: (String) -> Unit, annule: () -> Boolean): Int {
        val c = cmd.dropWhile { File(it).name in setOf("nice", "ionice") || it == "-n" || it == "19" || it == "-c3" }
        synchronized(commandes) { commandes += c }
        if (lenteurMs > 0) Thread.sleep(lenteurMs)
        if (annule()) return -1
        if (c.isEmpty() || File(c[0]).name in echouent) { ligne("échec simulé"); return 1 }
        val i = c.indexOf("venv")
        if (c.size > i + 1 && i > 0 && c[i - 1] == "-m") File(c[i + 1], "bin/python").apply { parentFile.mkdirs(); writeText("#!/bin/sh\n"); setExecutable(true) }
        if (File(c[0]).name == "tar") {
            val dir = File(c[c.indexOf("-C") + 1])
            if (c.any { it.contains("ollama") }) File(dir, "bin/ollama").apply { parentFile.mkdirs(); writeText("#!/bin/sh\n"); setExecutable(true) }
            else File(dir, "ACE-Step-simule/pyproject.toml").apply { parentFile.mkdirs(); writeText("[project]\nname = \"ace-step\"\n") }
        }
        ligne("ok (simulé) : " + c.joinToString(" ").take(120))
        return 0
    }

    override fun trouve(nom: String): String? = if (nom in programmes) "/usr/bin/$nom" else null

    override fun get(url: String, delaiMs: Int): String? = when {
        !ollamaEnMarche -> null
        url.endsWith("/api/version") -> "{\"version\":\"0.40.15\"}"
        url.endsWith("/api/tags") -> JSONObject().put("models", JSONArray(synchronized(modelesOllama) { modelesOllama.toList() }.map {
            JSONObject().put("name", it).put("digest", if (it == MoteurOllamaIa.MODELE_DEFAUT) MoteurOllamaIa.DIGEST_DEFAUT else "0") })).toString()
        else -> null
    }

    override fun envoie(url: String, corps: String, methode: String, ligne: (String) -> Unit, annule: () -> Boolean): Boolean {
        if (!ollamaEnMarche) return false
        val m = runCatching { JSONObject(corps).optString("model") }.getOrDefault("")
        if (url.endsWith("/api/delete")) { synchronized(modelesOllama) { modelesOllama.remove(m) }; supprimesOllama += m; return true }
        if (!url.endsWith("/api/pull")) return false
        for (k in 1..4) {
            if (annule()) return false
            if (lenteurMs > 0) Thread.sleep(lenteurMs)
            ligne(JSONObject().put("status", "pulling a99b7f83").put("digest", "sha256:a99b").put("total", 4000).put("completed", k * 1000).toString())
        }
        ligne("{\"status\":\"success\"}")
        synchronized(modelesOllama) { if (m !in modelesOllama) modelesOllama += m }
        return true
    }

    override fun demarre(cmd: List<String>, env: Map<String, String>, journal: File): Process? { ollamaEnMarche = true; synchronized(commandes) { commandes += cmd }; return null }
}
