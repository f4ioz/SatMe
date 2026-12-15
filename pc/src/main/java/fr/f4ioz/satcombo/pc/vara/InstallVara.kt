/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/** A program left running (the modem). */
interface TacheVara { val vivante: Boolean; fun arrete() }

/** What the assistant asks of the machine: the real one ([SystemeReel]) or a made-up one (tests, demonstration). */
interface SystemeVara {
    fun existe(f: File): Boolean
    /** Makes folder [f] and its parents (Wine creates its prefix only when the parent folder exists). */
    fun creeDossier(f: File): Boolean
    /** The files of [dossier] (not its sub-folders), or none. */
    fun fichiers(dossier: File): List<File>
    /** Is the command [nom] on the PATH? */
    fun commande(nom: String): Boolean
    /** Runs [cmd] to its end, each line of its output to [ligne]: its exit code, or -1 when it could not run or ran out of time. */
    fun execute(cmd: List<String>, env: Map<String, String>, delaiS: Long, ligne: (String) -> Unit): Int
    /** Starts [cmd] and leaves it running. */
    fun demarre(cmd: List<String>, env: Map<String, String>): TacheVara?
    /** Unpacks the programs (`.exe`) of [zip] into [vers]; the files written. */
    fun dezippe(zip: File, vers: File): List<File>
    fun ecrit(f: File, texte: String)
}

class SystemeReel : SystemeVara {
    override fun existe(f: File) = f.exists()
    override fun creeDossier(f: File) = f.isDirectory || f.mkdirs()
    override fun fichiers(dossier: File) = dossier.listFiles()?.filter { it.isFile }.orEmpty()
    override fun commande(nom: String) = System.getenv("PATH").orEmpty().split(File.pathSeparator).any { it.isNotEmpty() && File(it, nom).canExecute() }

    private fun processus(cmd: List<String>, env: Map<String, String>) = ProcessBuilder(cmd).redirectErrorStream(true).also { it.environment().putAll(env) }

    override fun execute(cmd: List<String>, env: Map<String, String>, delaiS: Long, ligne: (String) -> Unit): Int = runCatching {
        val p = processus(cmd, env).start()
        p.outputStream.close()
        val lecteur = Thread({ runCatching { p.inputStream.bufferedReader().forEachLine(ligne) } }, "vara-install-sortie").apply { isDaemon = true; start() }
        if (!p.waitFor(delaiS, TimeUnit.SECONDS)) { p.destroyForcibly(); return -1 }
        lecteur.join(2_000)
        p.exitValue()
    }.getOrElse { ligne(it.message ?: it.toString()); -1 }

    override fun demarre(cmd: List<String>, env: Map<String, String>): TacheVara? = runCatching {
        val p = processus(cmd, env).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        object : TacheVara { override val vivante get() = p.isAlive; override fun arrete() { p.destroy() } }
    }.getOrNull()

    override fun dezippe(zip: File, vers: File): List<File> {
        vers.mkdirs()
        val ecrits = ArrayList<File>()
        ZipFile(zip).use { z ->
            for (e in z.entries()) {
                // Only programs, by their bare name: nothing can be written outside [vers].
                val nom = e.name.substringAfterLast('/').substringAfterLast('\\')
                if (e.isDirectory || !nom.lowercase().endsWith(".exe") || e.size > 400L * 1024 * 1024) continue
                val f = File(vers, nom)
                z.getInputStream(e).use { i -> f.outputStream().use { i.copyTo(it) } }
                ecrits += f
            }
        }
        return ecrits
    }

    override fun ecrit(f: File, texte: String) { f.parentFile?.mkdirs(); f.writeText(texte, Charsets.ISO_8859_1) }
}

/**
 * The installation of VARA SAT under Wine, step by step, and its launch (after TellusMe's, which ran the same way for
 * VARA HF; here checked on a made-up prefix on 2026-12-07: the installer of « VARA SAT v4.4.5 setup.zip » put
 * `C:\VARA SAT\VARASAT.exe` there):
 *
 * 1. **paquets**: Wine (32 bits), winetricks and cabextract. They need the administrator: SatMe gives the command,
 *    the operator runs it.
 * 2. **préfixe**: a Wine folder of SatMe's own (32 bits, Windows 7) with what VARA needs (`vb6run`, `pdh_nt4`,
 *    `comdlg32ocx`). The folder is made before `wineboot` (Wine does not make a prefix's parents).
 * 3. **installateur**: VARA is closed software that is not redistributed; the operator downloads its archive from the
 *    author's page, SatMe finds it in the downloads folder (or the file the operator chose).
 * 4. **modem**: the installer is run (`/SILENT`).
 * 5. **prêt**: the modem is started and stopped by SatMe. Under Wine, VARA does not take its ports back after one
 *    closes: it is restarted before each new link.
 *
 * Nothing here keys a transmitter: the modem is started, never commanded.
 */
class InstallVara(
    private val base: File,
    private val sys: SystemeVara = SystemeReel(),
    private val telechargements: List<File> = listOf("Téléchargements", "Downloads", "Bureau", "Desktop").map { File(System.getProperty("user.home"), it) },
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    val prefixe = File(base, "prefixe")
    private val marque = File(prefixe, "satme-vara.pret")
    private val journal = ArrayDeque<String>()
    /** The archive the operator chose when it is not in the downloads folder. */
    @Volatile var archiveChoisie: File? = null
    /** The step being run (« prefixe », « modem »), null when idle. */
    @Volatile var tache: String? = null; private set
    @Volatile var erreur: String = ""; private set
    @Volatile private var modem: TacheVara? = null

    fun note(l: String) = synchronized(journal) { journal.addLast(l.take(300)); while (journal.size > 80) journal.removeFirst() }
    private fun env(plus: Map<String, String> = emptyMap()) = mapOf("WINEPREFIX" to prefixe.absolutePath, "WINEARCH" to "win32", "WINEDEBUG" to "-all") + plus

    /** What the machine lacks: Wine and its tools. */
    fun manquants(): List<String> = buildList {
        if (!sys.commande("wine")) add("wine")
        if (!sys.existe(File("/usr/lib/i386-linux-gnu/wine")) && !sys.existe(File("/usr/lib/wine/i386-unix")) && !sys.existe(File("/usr/lib32/wine"))) add("wine32")
        if (!sys.commande("winetricks")) add("winetricks")
        if (!sys.commande("cabextract")) add("cabextract")
        if (!sys.commande("pactl")) add("pulseaudio-utils")
    }

    fun prefixePret() = sys.existe(marque)
    fun programme(): File? = File(prefixe, "drive_c/$DOSSIER/$EXE").takeIf { sys.existe(it) }

    /** The installer's archive: « VARA SAT v4.4.5  setup.zip » (not VARA HF, FM, Chat nor Terminal), the chosen one first, else the newest name. */
    fun archive(): File? = archiveChoisie?.takeIf { sys.existe(it) } ?: telechargements.flatMap { sys.fichiers(it) }.filter { estArchive(it.name) }.maxByOrNull { it.name }
    fun enMarche() = modem?.vivante ?: false

    /** What is left to do: « paquets », « prefixe », « installateur », « modem » or « pret ». */
    fun etape(): String = when {
        programme() != null && manquants().none { it == "wine" || it == "wine32" } -> "pret"
        manquants().isNotEmpty() -> "paquets"
        !prefixePret() -> "prefixe"
        archive() == null -> "installateur"
        else -> "modem"
    }

    private fun travaille(nom: String, f: () -> String?): String? {
        synchronized(this) { if (tache != null) return "déjà en cours : $tache"; tache = nom }
        erreur = ""
        Thread({
            val e = runCatching(f).getOrElse { it.message ?: it.toString() }
            if (e != null) { erreur = e; note("✗ $e") }
            tache = null
        }, "vara-install").apply { isDaemon = true; start() }
        return null
    }

    /** Runs the step that is left (not « paquets » nor « installateur », which are the operator's): null when started. */
    fun prepare(): String? = when (etape()) {
        "paquets" -> "il manque ${manquants().joinToString(", ")} : lancer d'abord la commande indiquée dans un terminal"
        "installateur" -> "archive d'installation de VARA SAT introuvable dans le dossier des téléchargements : la choisir"
        "prefixe" -> travaille("prefixe") {
            note("Préparation du dossier Wine de SatMe (quelques minutes)…")
            if (!sys.creeDossier(base)) return@travaille "impossible de créer le dossier ${base.path}"
            if (sys.execute(listOf("nice", "-n", "19", "wineboot", "-u"), env(), 600, ::note) != 0) return@travaille "Wine n'a pas pu préparer son dossier"
            note("Composants Windows nécessaires à VARA (téléchargés par winetricks)…")
            if (sys.execute(listOf("nice", "-n", "19", "winetricks", "-q") + COMPOSANTS, env(), 1_800, ::note) != 0) return@travaille "winetricks n'a pas pu installer ${COMPOSANTS.joinToString(" ")}"
            sys.ecrit(marque, COMPOSANTS.joinToString(" ")); note("✓ Dossier Wine prêt."); null
        }
        "modem" -> travaille("modem") {
            val zip = archive() ?: return@travaille "archive introuvable"
            note("Installation de VARA SAT depuis ${zip.name}…")
            val exe = sys.dezippe(zip, File(base, "installateur")).firstOrNull { "setup" in it.name.lowercase() } ?: return@travaille "pas d'installateur dans ${zip.name}"
            sys.execute(listOf("nice", "-n", "19", "wine", exe.absolutePath, "/SILENT"), env(), 900, ::note)
            if (programme() == null) return@travaille "$EXE n'est pas apparu après l'installation"
            note("✓ VARA SAT installé."); null
        }
        else -> null
    }

    /** Starts the modem on the virtual cards ([entree]: what it listens to; [sortie]: where it speaks), stopping a previous one; null when started. */
    fun lance(entree: String, sortie: String, port: Int = LienVara.PORT): String? {
        val exe = programme() ?: return "VARA SAT n'est pas installé"
        arrete()
        regleCarteSon(exe, port)
        val t = sys.demarre(listOf("wine", exe.absolutePath), env(mapOf("PULSE_SOURCE" to entree, "PULSE_SINK" to sortie))) ?: return "Wine n'a pas pu lancer VARA SAT"
        modem = t
        note("VARA SAT lancé.")
        // An unregistered VARA: its « Free Trial » window is answered « Continue to Evaluate » for the operator (a real machine only).
        if (sys is SystemeReel) VeilleEvaluationVara(exe, { modem === t && t.vivante }, ::note).lance()
        return null
    }

    /**
     * The modem's own sound card choice, written in its configuration before it starts, so that no « Setup » window
     * has to be filled: under Wine the PulseAudio driver shows one input and one output that follow PULSE_SOURCE and
     * PULSE_SINK ([lance]). (Seen with VARA HF 4.9.3 under TellusMe: with these names empty, « MISSING SOUNDCARD ».)
     */
    private fun regleCarteSon(exe: File, port: Int = LienVara.PORT) {
        val ini = File(exe.parentFile, exe.nameWithoutExtension + ".ini")
        val e = "Input Device Name=$CARTE_ENTREE"; val s = "Output Device Name=$CARTE_SORTIE"
        // Its own command port (the data port is the next one): TellusMe's modem (VARA HF or Mercury) keeps 8300/8301,
        // and two modems cannot share them (seen 07/12: SatMe-PC talking to TellusMe's Mercury, VARA SAT without a port).
        val tcp = "TCP Command Port=$port"
        if (!sys.existe(ini)) { sys.ecrit(ini, "[Soundcard]\r\n$e\r\n$s\r\n[Setup]\r\n$tcp\r\n"); return }
        runCatching {
            val avant = ini.readText(Charsets.ISO_8859_1)
            var apres = avant.split("\r\n").joinToString("\r\n") { l -> when { l.startsWith("Input Device Name=") -> e; l.startsWith("Output Device Name=") -> s; l.startsWith("TCP Command Port=") -> tcp; else -> l } }
            if (!apres.contains(tcp)) apres = if (apres.contains("[Setup]")) apres.replace("[Setup]", "[Setup]\r\n$tcp") else apres.trimEnd() + "\r\n[Setup]\r\n$tcp\r\n"
            if (apres != avant) { ini.writeText(apres, Charsets.ISO_8859_1); note("Carte son et port ($port) de VARA réglés.") }
        }
    }

    fun arrete() {
        val m = modem ?: return
        modem = null
        m.arrete()
        // The folder is SatMe's own: everything Wine runs in it is the modem.
        sys.execute(listOf("wineserver", "-k"), env(), 20) {}
        note("VARA SAT arrêté.")
    }

    fun json(): JSONObject {
        val manque = manquants()
        return JSONObject().put("etape", etape()).put("tache", tache ?: JSONObject.NULL).put("erreur", erreur)
            .put("manque", JSONArray(manque)).put("commande", if (manque.isEmpty()) "" else COMMANDE_PAQUETS)
            .put("prefixe", prefixePret()).put("enMarche", enMarche()).put("page", PAGE_AUTEUR)
            .put("programme", programme()?.path ?: JSONObject.NULL).put("archive", archive()?.name ?: JSONObject.NULL)
            .put("journal", JSONArray(synchronized(journal) { journal.toList() }))
    }

    companion object {
        /** Where the installer puts VARA SAT (seen on 2026-12-07 with v4.4.5). */
        const val DOSSIER = "VARA SAT"
        const val EXE = "VARASAT.exe"
        /** The one input and the one output Wine's PulseAudio driver shows to Windows programs. */
        const val CARTE_ENTREE = "PulseAudio Input"
        const val CARTE_SORTIE = "PulseAudio Output"
        /** From the VarAC handbook and the community's Wine recipes (docs/VARA.fr.md of TellusMe): the VB6 runtime, the NT4 `pdh.dll` VARA wants, the common dialogs, Windows 7. */
        val COMPOSANTS = listOf("vb6run", "pdh_nt4", "comdlg32ocx", "win7")
        const val COMMANDE_PAQUETS = "sudo dpkg --add-architecture i386 && sudo apt update && sudo apt install -y wine wine32:i386 winetricks cabextract pulseaudio-utils"
        const val PAGE_AUTEUR = "https://rosmodem.wordpress.com/"

        /** Is [nom] the VARA SAT installer archive? The author's page also offers VARA HF, FM, Chat and Terminal beside it. */
        fun estArchive(nom: String): Boolean {
            val n = nom.lowercase().replace('_', ' ')
            return n.endsWith(".zip") && n.startsWith("vara") && "setup" in n && Regex("\\bsat\\b").containsMatchIn(n)
        }
    }
}

/**
 * A made-up machine for the tests and the demonstration: nothing is installed and nothing runs; each step
 * « succeeds » and leaves the files the real one would. [paquets]: Wine and its tools are « there ».
 */
class SystemeSimule(var paquets: Boolean = false) : SystemeVara {
    val fichiers = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    val lancees = java.util.concurrent.CopyOnWriteArrayList<Pair<List<String>, Map<String, String>>>()
    @Volatile var tourne = false
    val dossiers = java.util.concurrent.CopyOnWriteArrayList<String>()
    override fun creeDossier(f: File): Boolean { dossiers += f.path; return true }

    override fun existe(f: File) = f.path in fichiers || (paquets && (f.path == "/usr/lib/i386-linux-gnu/wine"))
    override fun fichiers(dossier: File) = fichiers.map { File(it) }.filter { it.parentFile == dossier }
    override fun commande(nom: String) = paquets
    override fun execute(cmd: List<String>, env: Map<String, String>, delaiS: Long, ligne: (String) -> Unit): Int {
        lancees += cmd to env
        val c = cmd.filter { it != "nice" && it != "-n" && it != "19" }
        val prefixe = env["WINEPREFIX"] ?: return 1
        when (c.first()) {
            "wineboot" -> ligne("(simulation) dossier Wine créé")
            "winetricks" -> c.drop(2).forEach { ligne("(simulation) $it") }
            "wine" -> fichiers += File(prefixe, "drive_c/${InstallVara.DOSSIER}/${InstallVara.EXE}").path
            "wineserver" -> tourne = false
        }
        return 0
    }
    override fun demarre(cmd: List<String>, env: Map<String, String>): TacheVara {
        lancees += cmd to env; tourne = true
        return object : TacheVara { override val vivante get() = tourne; override fun arrete() { tourne = false } }
    }
    override fun dezippe(zip: File, vers: File) = listOf(File(vers, "VARA SAT setup (Run as Administrator).exe"))
    override fun ecrit(f: File, texte: String) { fichiers += f.path }
}
