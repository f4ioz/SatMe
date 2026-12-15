/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.FusionGp
import fr.f4ioz.satcombo.data.LectureElements
import fr.f4ioz.satcombo.data.OmmParser
import fr.f4ioz.satcombo.data.ServeurGp
import fr.f4ioz.satcombo.data.Sources
import fr.f4ioz.satcombo.data.TleSource
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.data.Transmitter
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The satellites (orbital elements) and their transmitters, for the PC.
 *
 * **AMSAT only for the elements**: its JSON bulletin (names "AO-07"…) and its
 * TLE file, which is often fresher; the transmitters from SatNOGS DB. Both
 * are kept on disk: the station starts and predicts without a network.
 * CelesTrak is never asked from here ([interdit]).
 */
class Catalogue(
    private val dossier: File,
    private val client: OkHttpClient = clientParDefaut,
    /** False: the disk only, nothing downloaded (the tests). */
    val enLigne: Boolean = true
) {

    /** Where the downloads are kept (also the AMSAT status page). */
    val dossierCache: File? get() = dossier

    private val fichierGp = File(dossier, "amsat-gp.json")
    private val fichierTle = File(dossier, "amsat-tle.txt")
    /** Elements AMSAT does not carry (the METEOR-M picture satellites), from SatNOGS DB. */
    private val fichierSatnogs = File(dossier, "satnogs-tle.txt")
    private val dossierEmetteurs = File(dossier, "emetteurs")
    private val emetteurs = java.util.concurrent.ConcurrentHashMap<Int, List<Transmitter>>()

    /**
     * What to download, as on the phone: the sources ticked (AMSAT's bulletin
     * alone by default), through the SatMe GP server first (gp.f4ioz.fr), or
     * through it only. CelesTrak is never asked from here, the server only.
     */
    data class Choix(val sources: Set<String> = Sources.DEFAULT_IDS, val serveur: String = ServeurGp.DEFAUT, val seul: Boolean = false)

    @Volatile var choix = Choix()

    /** « Mes satellites » (typed by hand) and the transmitters of the GP server's group « extra »: they come before the catalogues'. */
    /** The « Fréquences FT4/FT8 » presets, each a transmitter of its satellite ([emetteurs]). */
    val prereglages = PrereglagesFtPc(dossier)

    val mes = MesSatellites(dossier, { u -> runCatching { telecharge(u) }.getOrNull() }, { choix.serveur })

    /** Each source's last good answer, as it came. */
    private val dossierSources = File(dossier, "sources")
    private fun fichierSource(id: String) = File(dossierSources, id.replace(':', '_') + ".txt")
    private val fait = File(dossierSources, "fait")

    /** The server's groups beyond the base sources, as last seen: kept for the start without a network. */
    private val fichierGroupes = File(dossier, "gp-index.json")

    init { runCatching { Sources.duServeur = Sources.groupesDuServeur(fichierGroupes.readText()) } }

    /**
     * The groups the SatMe GP server offers (its index): the new ones become sources to tick. [sauf]: only when
     * the copy on disk is older than [ageMaxMs]. Nothing changes when the server does not answer.
     */
    fun actualiseGroupes(ageMaxMs: Long = 0L) {
        val base = ServeurGp.normalise(choix.serveur)
        if (!enLigne || base.isEmpty()) return
        if (ageMaxMs > 0 && fichierGroupes.isFile && System.currentTimeMillis() - fichierGroupes.lastModified() < ageMaxMs) return
        val t = runCatching { telecharge(ServeurGp.index(base)) }.getOrNull() ?: return
        val l = Sources.groupesDuServeur(t)
        Sources.duServeur = l
        runCatching { dossier.mkdirs(); fichierGroupes.writeText(t) }
    }

    /** The sources wanted now: those chosen, then the METEOR-M AMSAT lacks (their LRPT pictures). */
    private fun voulues(c: Choix): List<TleSource> =
        Sources.aTelecharger(c.sources) + SATNOGS_EN_PLUS.map { TleSource("plus:$it", "METEOR #$it", Sources.satnogsNumero(it)) }

    /** The satellites known now: the catalogues' from the disk (empty before the first download), « Mes satellites » over them (same number: theirs). */
    fun satellites(): List<TleEntry> {
        val perso = mes.elements(); val base = satellitesBase()
        if (perso.isEmpty()) return base
        val numeros = perso.map { it.catalogNumber }.toSet()
        return (base.filter { it.catalogNumber !in numeros } + perso).sortedBy { it.name.uppercase() }
    }

    /**
     * A satellite just launched is first listed under a temporary number that *follows* its real one ([numeroSuivi]): when both are in
     * the list, only the real number stays (its transmitters are still read under the temporary one), else the satellite shows twice.
     */
    private fun sansDoublonTemporaire(l: List<TleEntry>): List<TleEntry> {
        val suivis = runCatching { org.json.JSONObject(fichierSuivis.readText()) }.getOrNull() ?: return l
        val presents = l.map { it.catalogNumber }.toSet()
        val temporaires = presents.mapNotNull { n -> suivis.optInt(n.toString(), 0).takeIf { it > 0 && it != n && it in presents } }.toSet()
        return if (temporaires.isEmpty()) l else l.filter { it.catalogNumber !in temporaires }
    }

    private fun satellitesBase(): List<TleEntry> {
        val listes = voulues(choix).mapNotNull { s -> fichierSource(s.id).takeIf { it.isFile }?.let { f -> runCatching { lis(f.readText()) }.getOrNull() } }
        if (listes.isNotEmpty()) {
            val fusion = FusionGp.fusionne(listes)
            // The group « extra » is kept by hand: its names win over the catalogues' (a satellite just launched is « TBA » or a
            // launch designation in SatNOGS, which comes first once ticked and would hide « UNNE-1B » from the search).
            val noms = if ("extra" !in choix.sources) emptyMap() else
                fichierSource("extra").takeIf { it.isFile }?.let { f -> runCatching { lis(f.readText()) }.getOrNull() }.orEmpty()
                    .filter { it.name.isNotBlank() }.associate { it.catalogNumber to it.name }
            // Same name, another number (SatNOGS still lists a satellite under its temporary number while « extra » holds the real one):
            // the one kept by hand stays, the other would show twice.
            val nomsExtra = noms.values.map { it.trim().uppercase() }.toSet()
            val sansDoublon = if (noms.isEmpty()) fusion else fusion.filter { e -> e.catalogNumber in noms || e.name.trim().uppercase() !in nomsExtra }
            val nommee = if (noms.isEmpty()) sansDoublon else sansDoublon.map { e -> noms[e.catalogNumber]?.let { n -> e.copy(name = n) } ?: e }
            return sansDoublonTemporaire(nommee).sortedBy { it.name.uppercase() }
        }
        return ancien()
    }

    /** What a version before the sources' choice kept (AMSAT's two files, SatNOGS' METEOR). */
    private fun ancien(): List<TleEntry> {
        val amsat = fusionne(
            runCatching { OmmParser.parse(fichierGp.readText()) }.getOrDefault(emptyList()),
            runCatching { lisTle(fichierTle.readText()) }.getOrDefault(emptyList()))
        // SatNOGS' only for what AMSAT lacks: AMSAT's names and elements first.
        val connus = amsat.map { it.catalogNumber }.toSet()
        val autres = runCatching { lisTle(fichierSatnogs.readText()) }.getOrDefault(emptyList()).filter { it.catalogNumber !in connus }
        return (amsat + autres).sortedBy { it.name.uppercase() }
    }

    /** Age of the elements on disk (ms), null when there are none. */
    fun age(maintenant: Long = System.currentTimeMillis()): Long? =
        (fait.takeIf { it.isFile } ?: fichierGp.takeIf { it.isFile })?.let { maintenant - it.lastModified() }

    /** The sources chosen are not those on disk (a source ticked since): download again. */
    fun choixChange(): Boolean = runCatching { fait.readText().trim() }.getOrDefault("") != signature(choix)

    private fun signature(c: Choix) = (c.sources.sorted() + ServeurGp.normalise(c.serveur) + c.seul.toString()).joinToString(",")

    /**
     * Downloads each source chosen, the SatMe GP server first, the source
     * itself next unless the server only is wanted; what was on disk stays
     * for a source that does not answer. Returns a word for the operator.
     */
    fun rafraichis(): String {
        val c = choix
        dossierSources.mkdirs()
        actualiseGroupes()
        val serveur = ServeurGp.normalise(c.serveur)
        var parServeur = 0; var directes = 0
        val muettes = ArrayList<String>()
        for (s in voulues(c)) {
            val adresses = ServeurGp.adresses(c.serveur, s, c.seul).filterNot(::interdit)
            var lu: Pair<String, String>? = null
            for (a in adresses) {
                val t = runCatching { telecharge(a) }.getOrNull() ?: continue
                if (lis(t).isNotEmpty() || (s.id == "extra" && t.trim() == "[]")) { lu = a to t; break }
            }
            if (lu == null) {
                // A picture satellite the server does not know yet is not worth a word each.
                if (':' !in s.id || s.id.startsWith("plus:")) muettes += s.label
                continue
            }
            fichierSource(s.id).writeText(lu.second)
            if (serveur.isNotEmpty() && lu.first.startsWith(serveur)) parServeur++ else directes++
        }
        if (parServeur + directes > 0) fait.writeText(signature(c))
        runCatching { mes.actualise(); mes.actualiseExtra(c.sources); connus = null }
        val n = satellites().size
        val ou = when {
            parServeur + directes == 0 -> return "aucune source ne répond : éléments du disque gardés" + (if (muettes.isEmpty()) "" else " (" + muettes.joinToString(", ") + ")")
            directes == 0 -> serveur.removePrefix("https://").removePrefix("http://")
            parServeur == 0 -> "les sources elles-mêmes"
            else -> serveur.removePrefix("https://").removePrefix("http://") + " et les sources"
        }
        return "éléments à jour : $n satellites ($ou)" + (if (muettes.isEmpty()) "" else " · sans réponse : " + muettes.joinToString(", "))
    }

    /** SatNOGS DB's satellites that follow another NORAD number (a new satellite listed under a temporary one): followed → listed under. */
    private val fichierSuivis = File(dossier, "satnogs-suivis.json")

    /**
     * The number SatNOGS DB lists [catnum]'s transmitters under, when it is not [catnum] itself: a satellite just
     * launched is first entered under a temporary number (Luča-1: 98449) and *follows* its real one (67287).
     * The list is asked again when older than a day.
     */
    private fun numeroSuivi(catnum: Int): Int? {
        val vieux = !fichierSuivis.isFile || System.currentTimeMillis() - fichierSuivis.lastModified() > 24 * 3_600_000L
        if (vieux) runCatching {
            val m = suivis(telecharge("https://db.satnogs.org/api/satellites/?format=json"))
            dossier.mkdirs()
            fichierSuivis.writeText(org.json.JSONObject(m.mapKeys { it.key.toString() }).toString())
        }
        return runCatching { org.json.JSONObject(fichierSuivis.readText()).optInt(catnum.toString(), 0) }.getOrDefault(0).takeIf { it > 0 }
    }

    /**
     * The transmitters of a satellite: typed by hand and the server's « extra » first, then SatNOGS DB's, then its FT4/FT8 presets last: the
     * first of the list is what a satellite followed starts on, and a fixed preset (435.611 for RS-44) must not be that, nor what the log writes.
     */
    fun emetteurs(catnum: Int): List<Transmitter> {
        val sn = emetteursSatnogs(catnum)
        return mes.emetteurs(catnum) + sn + fr.f4ioz.satcombo.data.PrereglageFt.transmitters(catnum, prereglages.toutes(), sn)
    }

    /** « Mes satellites » changed: what is kept about the transmitters is read again. */
    fun persoChange() { connus = null }

    /** The transmitters of a satellite, from SatNOGS DB (then from disk). */
    private fun emetteursSatnogs(catnum: Int): List<Transmitter> {
        emetteurs[catnum]?.let { return it }
        dossierEmetteurs.mkdirs()
        val f = File(dossierEmetteurs, "$catnum.json")
        fun adresse(n: Int) = "https://db.satnogs.org/api/transmitters/?satellite__norad_cat_id=$n&format=json"
        var texte = runCatching { telecharge(adresse(catnum)) }.getOrNull()
        if (texte != null && lisEmetteurs(texte).isEmpty()) {
            // Nothing under this number: perhaps under the temporary one the satellite still has there.
            numeroSuivi(catnum)?.let { autre -> runCatching { telecharge(adresse(autre)) }.getOrNull()?.takeIf { lisEmetteurs(it).isNotEmpty() }?.let { texte = it } }
        }
        texte?.let { runCatching { f.writeText(it) } }
        val l = (texte ?: runCatching { f.readText() }.getOrNull())?.let { lisEmetteurs(it) }.orEmpty()
        if (texte != null) { if (emetteurs.put(catnum, l) != l) connus = null }
        return l
    }

    /**
     * Every satellite's transmitters already known (asked this run, or kept on
     * disk), nothing downloaded: what the SDR scale may mark. Read again at
     * most once a minute.
     */
    fun emetteursConnus(maintenant: Long = System.currentTimeMillis()): Map<Int, List<Transmitter>> {
        connus?.let { (t, m) -> if (maintenant - t in 0 until 60_000L) return m }
        val m = HashMap<Int, List<Transmitter>>()
        dossierEmetteurs.listFiles { f -> f.name.endsWith(".json") }?.forEach { f ->
            val n = f.name.removeSuffix(".json").toIntOrNull() ?: return@forEach
            runCatching { lisEmetteurs(f.readText()) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { m[n] = it }
        }
        m.putAll(emetteurs)
        for ((n, l) in mes.emetteursConnus()) m[n] = l + m[n].orEmpty()
        connus = maintenant to m
        return m
    }
    @Volatile private var connus: Pair<Long, Map<Int, List<Transmitter>>>? = null

    private fun telecharge(url: String): String {
        require(!interdit(url)) { "source interdite : $url" }
        check(enLigne) { "hors ligne" }
        val req = Request.Builder().url(url).header("User-Agent", fr.f4ioz.satcombo.data.AgentHttp.USER_AGENT).build()
        client.newCall(req).execute().use { r ->
            check(r.isSuccessful) { "HTTP ${r.code}" }
            return r.body?.string().orEmpty()
        }
    }

    companion object {
        const val AMSAT_GP = "https://newark192.amsat.org/gpdata/current/daily-bulletin.json"
        const val AMSAT_TLE = "https://www.amsat.org/tle/current/nasabare.txt"

        /** Asked from SatNOGS DB as AMSAT's bulletin lacks them: METEOR-M2-3 and M2-4 (LRPT pictures). */
        val SATNOGS_EN_PLUS = listOf(57166, 59051)

        /** SatNOGS DB's elements: [{"tle0": name, "tle1", "tle2", …}] ([LectureElements]). */
        fun lisTleSatnogs(json: String): List<TleEntry> = LectureElements.tleSatnogs(json)

        /** Elements of any source, the format recognised: OMM JSON, SatNOGS' TLE in JSON, or TLE; usable ones only ([LectureElements]). */
        fun lis(texte: String): List<TleEntry> = LectureElements.lis(texte)

        /** CelesTrak refuses this station's address: never asked from the PC. */
        fun interdit(url: String): Boolean = url.contains("celestrak", ignoreCase = true)

        private val clientParDefaut by lazy {
            OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
        }

        /** A TLE file: name, line 1, line 2, again and again ([LectureElements]). */
        fun lisTle(texte: String): List<TleEntry> = LectureElements.tle(texte)

        /**
         * One satellite per number: the name of the JSON bulletin (AMSAT's
         * "AO-07"), the freshest elements of the two.
         */
        fun fusionne(gp: List<TleEntry>, tle: List<TleEntry>): List<TleEntry> {
            val parNumero = LinkedHashMap<Int, TleEntry>()
            for (e in gp) parNumero[e.catalogNumber] = e
            for (e in tle) {
                val a = parNumero[e.catalogNumber]
                parNumero[e.catalogNumber] = when {
                    a == null -> e
                    (e.epochMs ?: 0L) > (a.epochMs ?: 0L) -> e.copy(name = a.name)
                    else -> a
                }
            }
            return parNumero.values.sortedBy { it.name.uppercase() }
        }

        /** SatNOGS DB's satellites list (`/api/satellites/`): the numbers that follow another one, followed → listed under. */
        fun suivis(json: String): Map<Int, Int> = runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val suit = o.optInt("norad_follow_id", 0); val cat = o.optInt("norad_cat_id", 0)
                if (suit > 0 && cat > 0 && suit != cat) suit to cat else null
            }.toMap()
        }.getOrDefault(emptyMap())

        /** SatNOGS transmitters: active first, those with a downlink before the others. */
        fun lisEmetteurs(json: String): List<Transmitter> = runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                fun hz(k: String) = o.optLong(k, -1).takeIf { it > 0 }
                Transmitter(
                    description = o.optString("description", "Transmitter"),
                    mode = o.optString("mode").takeIf { it.isNotBlank() && it != "null" },
                    uplinkLowHz = hz("uplink_low"), uplinkHighHz = hz("uplink_high"),
                    downlinkLowHz = hz("downlink_low"), downlinkHighHz = hz("downlink_high"),
                    invert = o.optBoolean("invert", false), alive = o.optBoolean("alive", false),
                    type = o.optString("type", "Transmitter"),
                    baud = o.optDouble("baud", Double.NaN).takeIf { it.isFinite() && it > 0 })
            }.sortedWith(compareByDescending<Transmitter> { it.alive }.thenByDescending { it.downlinkLowHz != null })
        }.getOrDefault(emptyList())
    }
}
