/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.phonie.EpellationRadio
import fr.f4ioz.satcombo.demo.PagePc

import fr.f4ioz.satcombo.demo.ApiJournalSstv
import fr.f4ioz.satcombo.demo.PageJournal
import fr.f4ioz.satcombo.demo.ReponseWeb
import fr.f4ioz.satcombo.domain.CadreSstv
import fr.f4ioz.satcombo.domain.Doppler
import fr.f4ioz.satcombo.domain.EnveloppeAudio
import fr.f4ioz.satcombo.domain.JournalFt
import fr.f4ioz.satcombo.domain.JournalPassage
import fr.f4ioz.satcombo.domain.LiaisonsFt
import fr.f4ioz.satcombo.domain.StationsFt
import fr.f4ioz.satcombo.domain.JournalPaquet
import fr.f4ioz.satcombo.i18n.t
import fr.f4ioz.satcombo.location.Maidenhead
import fr.f4ioz.satcombo.telemesure.AssemblageVoix
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * The phone's journal page, served by the PC from its own passes: the same
 * page ([PageJournal]), the same answers as the phone's (`JournalWeb`) —
 * the list, a pass whole, its stations, the accelerated replay, the map
 * tiles, the sound and the pictures. Made here: a moment's sound (WAV);
 * pictures, GIFs and videos are drawn by the phone only for now.
 */
class JournalWebPc(private val j: JournalPc, private val station: StationPc, private val dossier: File) {

    /** The passes kept (a contact's pass, its rotor path). */
    fun passages() = j.passages()

    /** The passes' reception summaries (signal, time heard, decodes, against the usual), set by Main. */
    @Volatile var bilans: BilanReceptionPc? = null

    /** The page, opened at once (no code on this PC) and without the phone-only links. */
    fun page(): String = PageJournal.html()
        .replace("<script>", "<script>window.SATME_PC=true;try{localStorage.setItem('satme-cle','pc')}catch(e){}</script>\n<style>${PagePc.STYLE_BARRE}</style>\n<script>")
        // The PC's header above the journal, the same as on its other pages.
        .replace("<div id=\"page\" class=\"cache\">", "<div id=\"page\" class=\"cache\">" + PagePc.barre("journal") + "<script>${PagePc.SCRIPT_BARRE}</script>")
        // Its words are the phone's: said here of the PC.
        .let { h -> TEXTES_PC.entries.fold(h) { acc, (cle, pc) -> acc.replace(js(fr.f4ioz.satcombo.i18n.t(cle)), js(fr.f4ioz.satcombo.i18n.t(pc))) } }

    /** The page's words that speak of the phone, and the PC's in their place. */
    private val TEXTES_PC = mapOf("pj_sous" to "pc_pj_sous", "pj_aucun" to "pc_pj_aucun", "pw_pupitre" to "pc_pj_station",
        "pj_echec" to "pc_pj_echec", "pj_en_cours" to "pc_pj_en_cours", "pw_hors_ligne" to "pc_pj_hors_ligne",
        "pj_options_aide" to "pc_pj_options_aide")

    /** A received picture by its name: only a PNG of the SSTV folder, never another file. */
    private fun imageSstv(nom: String): File? =
        File(dossier, "sstv").let { d -> File(d, File(nom).name) }.takeIf { it.isFile && it.name.endsWith(".png") }

    // Small pictures, kept: the moments' list asks for them each time it is drawn.
    private val vignettes = object : LinkedHashMap<String, ByteArray>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, ByteArray>?) = size > 120
    }
    private fun vignette(f: File, w: Int): ByteArray? = synchronized(vignettes) {
        val cle = f.name + "@" + w + "@" + f.lastModified()
        vignettes[cle] ?: PlancheRenduPc.charge(f, w)?.let { PlancheRenduPc.jpeg(PlancheRenduPc.rgb(it), 0.85f) }?.also { vignettes[cle] = it }
    }

    private fun js(s: String): String = buildString {
        for (ch in s) when {
            ch == '"' -> append("\\\""); ch == '\\' -> append("\\\\"); ch == '<' -> append("\\u003c"); ch < ' ' -> append(' ')
            else -> append(ch)
        }
    }

    /** What each pass holds (the list's badges and filter), kept until its files change. */
    private val contenu = ContenuPassagesPc(dossier)

    /** The pass report's routes (`/rapport…`), when SatMe-PC gives them. */
    @Volatile var rapport: RapportPc? = null

    /** The SSTV sheet (its events, corrections, montage): the SSTV versions and the report's panels read through it (set by Main). */
    @Volatile var planche: PlancheWebPc? = null

    /** The pass's SSTV versions and the report's panels ([ApiJournalSstv], the phone's too). */
    val sstv = ApiJournalSstv(object : ApiJournalSstv.Plateforme {
        override fun source() = planche?.source
        override fun planches() = planche?.planches().orEmpty()
        override fun passage(id: String) = j.passage(id)
        override fun enregistre(e: JournalPassage.Entree) { j.rangement.enregistre(e) }
        override fun images(e: JournalPassage.Entree) = j.liens(e).images
        override fun reunirAvec(nom: String) = sstvPc?.partenaire(nom)?.fileName
        override fun reunit(nom: String) = sstvPc?.let { x -> x.partenaire(nom)?.let { x.reunit(nom, it.fileName) } ?: Result.failure(IllegalStateException("pas_de_partenaire")) }
    })

    /** The pulses of pictures left undecoded in the recordings (set by Main): the explorer's « SSTV non décodée ? » marks. */
    @Volatile var zonesEnreg: ZonesEnregPc? = null

    /** The live SSTV, for « Réunir » (set by Main). */
    @Volatile var sstvPc: SstvPc? = null

    /** A GENESIS voice message made into a WAV ([TelemesurePc.voixWav]), by its name (set by Main). */
    @Volatile var voixWav: ((String) -> File?)? = null

    /** A voice message (its `.json`) given to « Phonie → texte »: null when queued, else why not (set by Main). */
    @Volatile var transcritVoix: ((org.json.JSONObject) -> String?)? = null

    /** What a GENESIS satellite sent during a pass: telemetry made readable, SSDV pictures ([GenesisJournalPc]) (set by Main). */
    @Volatile var genesis: GenesisJournalPc? = null
    /** An SSDV picture as it stands (missing blocks hatched), by its key (set by Main). */
    @Volatile var ssdvImage: ((String) -> ByteArray?)? = null
    /** A pass's recordings read again by the GENESIS decoder: null when started, else why not (set by Main). */
    @Volatile var relireGenesis: ((JournalPassage.Entree) -> String?)? = null
    /** The read-again's progress (set by Main). */
    @Volatile var etatRelecture: (() -> org.json.JSONObject)? = null

    /** Whether a pass's satellite sends GENESIS (its SatNOGS transmitter says so; set by Main). */
    @Volatile var satelliteGenesis: (JournalPassage.Entree) -> Boolean = { false }
    init { contenu.satelliteGenesis = { e -> satelliteGenesis(e) } }

    /**
     * The pass's digital zones and voices ([JournalPc.zones]); a GENESIS satellite's pass (its transmitter says so,
     * or its frames were decoded) has its digital zones named GENESIS, at the rate its frames were heard at.
     */
    private fun zones(e: JournalPassage.Entree, refait: Boolean = false): List<fr.f4ioz.satcombo.domain.ZonesNumeriques.Zone> {
        val z = j.zones(e, refait)
        val g = genesis ?: return z
        val (entendu, debit) = runCatching { g.resume(e) }.getOrDefault(false to null)
        return if (entendu || runCatching { satelliteGenesis(e) }.getOrDefault(false)) fr.f4ioz.satcombo.domain.ZonesNumeriques.genesis(z, debit) else z
    }

    /** The pass's SSDV pictures growing packet by packet, for the video. */
    private fun ssdvVideo(e: JournalPassage.Entree): List<RenduPc.SsdvPassage> = runCatching {
        val g = genesis ?: return emptyList()
        g.etapes(e).filter { it.recus.isNotEmpty() }.map { x ->
            val total = runCatching { g.total(x.cle) }.getOrDefault(0)
            // Its growth worked out once (not read again for each frame of the video), each state drawn once.
            val ph = g.photo(x.cle)
            RenduPc.SsdvPassage(x.titre, x.recus, x.avant, total) { tt -> ph?.let { g.image(it, x.avant, x.ici(tt)) } }
        }
    }.getOrDefault(emptyList())

    /**
     * For the pass's report: each GENESIS frame read (« TLM »: its kind, its main values; a BBS frame its messages),
     * each voice message (« VOIX »: what was written down), each SSDV picture as the pass left it.
     */
    fun rapportGenesis(e: JournalPassage.Entree): Pair<List<fr.f4ioz.satcombo.domain.RapportPassage.Evenement>, List<fr.f4ioz.satcombo.domain.RapportPassage.Image>> {
        val Ev = fr.f4ioz.satcombo.domain.RapportPassage::Evenement
        val g = genesis ?: return emptyList<fr.f4ioz.satcombo.domain.RapportPassage.Evenement>() to emptyList()
        val o = g.json(e, false)
        val evts = ArrayList<fr.f4ioz.satcombo.domain.RapportPassage.Evenement>()
        val tlm = o.getJSONArray("tlm")
        for (i in 0 until tlm.length()) {
            val f = tlm.getJSONObject(i)
            val bbs = f.optJSONArray("bbs")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("de").isNotBlank() }
                .joinToString(" · ") { it.optString("de") + " : " + it.optString("m") } }.orEmpty()
            evts += Ev(f.getLong("t"), "TLM", f.optString("nom"), bbs.ifBlank { f.optString("resume") })
        }
        runCatching { contenu.voix(e) }.getOrDefault(emptyList()).forEach { v ->
            evts += Ev(v.message.optLong("debut"), "VOIX", v.texte.ifBlank { "message de " + (v.message.optJSONArray("recus")?.length() ?: 0) + " paquets (pas encore transcrit)" },
                listOf(v.langue, v.traduction).filter { it.isNotBlank() }.joinToString(" · "))
        }
        val ims = ArrayList<fr.f4ioz.satcombo.domain.RapportPassage.Image>()
        val ss = o.getJSONArray("ssdv")
        for (i in 0 until ss.length()) {
            val x = ss.getJSONObject(i)
            val b = runCatching { g.jpegA(e, x.getString("cle"), e.finMs + 120_000L) }.getOrNull() ?: continue
            val etat = if (x.optBoolean("complete")) "complète" else "partielle " + x.optInt("recus") + "/" + x.optInt("total") + " paquets"
            ims += fr.f4ioz.satcombo.domain.RapportPassage.Image(x.optLong("de"), "SSDV " + x.optString("titre") + " · " + etat + " · " +
                x.optJSONArray("ici")?.length() + " entendus pendant ce passage", "image/jpeg", b, "SSDV_" + x.getString("cle") + ".jpg")
        }
        return evts to ims
    }

    private fun genesisJson(e: JournalPassage.Entree): String = runCatching {
        genesis?.json(e, fr.f4ioz.satcombo.i18n.I18n.current() == fr.f4ioz.satcombo.i18n.Lang.EN)?.toString()
    }.getOrNull() ?: "{\"tlm\":[],\"ssdv\":[]}"

    /** The pass's GENESIS voice messages for the page: name, start, last packet, length, packets, the missing ones, what was written down. */
    private fun voixJson(e: JournalPassage.Entree): String = contenu.voix(e).joinToString(",", "[", "]") { v ->
        val o = v.message
        val manquants = o.optJSONArray("manquants") ?: org.json.JSONArray()
        "{\"nom\":\"${js(o.optString("nom"))}\",\"de\":${o.optLong("debut")},\"a\":${maxOf(o.optLong("debut"), o.optLong("miseAJour"))}," +
            "\"duree\":${o.optDouble("duree", 0.0)},\"recus\":${o.optJSONArray("recus")?.length() ?: 0},\"manquants\":$manquants," +
            "\"texte\":\"${js(v.texte)}\",\"traduction\":\"${js(v.traduction.ifBlank { traductionsVoix()[o.optString("nom")].orEmpty() })}\"," +
            "\"langue\":\"${js(v.langue)}\",\"tradErr\":\"${js(tradVoixErreur[o.optString("nom")].orEmpty())}\"}"
    }

    // ---- « Traduire en anglais » : the voice messages' written texts translated into English, kept (nothing translated twice)

    /** Where the English translations of the voice messages are kept (`nom` → text). */
    private fun fichierTradVoix() = File(dossier, "journal/traductions-voix.json")
    private fun traductionsVoix(): Map<String, String> = runCatching {
        val o = org.json.JSONObject(fichierTradVoix().readText()); o.keys().asSequence().associateWith { o.optString(it) }
    }.getOrDefault(emptyMap())
    private val tradVoixErreur = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val tradVoixEnCours = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Translates into English the written texts of the pass's voice messages ([nom]: that one only), in the background, with the subtitles' engine
     * ([moteurSt]); the result is kept in [fichierTradVoix]. Answers at once: `ok`, or `raison` (moteur, occupe, vide).
     */
    private fun traduisVoix(e: JournalPassage.Entree, nom: String): ReponseWeb {
        val fabrique = moteurSt ?: return json("{\"ok\":false,\"raison\":\"moteur\"}")
        val deja = traductionsVoix()
        val a = contenu.voix(e).filter { (nom.isBlank() || it.message.optString("nom") == nom) && it.texte.isNotBlank() && it.traduction.isBlank() &&
            !deja.containsKey(it.message.optString("nom")) }
        if (a.isEmpty()) return json("{\"ok\":false,\"raison\":\"vide\"}")
        if (!tradVoixEnCours.compareAndSet(false, true)) return json("{\"ok\":false,\"raison\":\"occupe\"}")
        a.forEach { tradVoixErreur.remove(it.message.optString("nom")) }
        kotlin.concurrent.thread(name = "JournalWebPc-traduis", isDaemon = true) {
            var moteur: MoteurPhonie? = null
            try {
                for ((k, v) in a.withIndex()) {
                    val n = v.message.optString("nom")
                    val de = v.langue.trim().lowercase().take(3)
                    when {
                        de.isEmpty() -> tradVoixErreur[n] = "langue"
                        de == "en" -> tradVoixErreur[n] = "deja"
                        else -> {
                            if (moteur == null) moteur = fabrique(0.5).also { it.demarre() }
                            val x = moteur.traduit(-(900_000L + k), listOf(v.texte), de, "en")?.firstOrNull()?.trim()
                            if (x.isNullOrEmpty()) tradVoixErreur[n] = "echec"
                            else synchronized(tradVoixEnCours) {
                                val o = org.json.JSONObject(traductionsVoix()).put(n, x)
                                fichierTradVoix().apply { parentFile.mkdirs() }.writeText(o.toString())
                            }
                        }
                    }
                }
            } catch (x: Throwable) {
                a.forEach { tradVoixErreur.putIfAbsent(it.message.optString("nom"), "moteur") }
            } finally {
                runCatching { moteur?.arrete() }
                tradVoixEnCours.set(false)
            }
        }
        return json("{\"ok\":true}")
    }

    /** A pass's voice messages: their start (first packet heard) and the length of their speech (ms). */
    private fun voixDe(e: JournalPassage.Entree): List<Pair<Long, Long>> = runCatching {
        contenu.voix(e).map { v -> v.message.optLong("debut") to Math.round(v.message.optDouble("duree", 0.0) * 1000) }
    }.getOrDefault(emptyList())

    /** A pass's voice messages made into sound at [rate] Hz, each at its start, for the video. */
    private fun voixSon(e: JournalPassage.Entree, rate: Int): List<Pair<Long, ShortArray>> = runCatching {
        contenu.voix(e).mapNotNull { v ->
            val w = voixWav?.invoke(v.message.optString("nom"))?.let { fr.f4ioz.satcombo.sstv.SstvSon.litWav(it) } ?: return@mapNotNull null
            val (pcm, de) = w
            if (pcm.isEmpty() || de <= 0) return@mapNotNull null
            val n = (pcm.size.toLong() * rate / de).toInt()
            v.message.optLong("debut") to ShortArray(n) { i ->
                val x = i.toDouble() * de / rate; val k = x.toInt().coerceAtMost(pcm.size - 1); val f = x - k
                val b = pcm[minOf(k + 1, pcm.size - 1)]
                (pcm[k] * (1 - f) + b * f).toInt().toShort()
            }
        }
    }.getOrDefault(emptyList())

    private fun json(s: String) = ReponseWeb("200 OK", "application/json; charset=utf-8", s.toByteArray())
    private val NON = ReponseWeb("404 Not Found", "application/json; charset=utf-8", "{\"ok\":false}".toByteArray())
    /** Around a heard stretch, kept at the heard pace too (ms): a voice not cut at its first syllable. */
    private val ENTENDU_AUTOUR_MS = 2_000L
    private fun d(v: Double) = "%.2f".format(Locale.US, v)

    private class Travail(@Volatile var progres: Float = 0f, @Volatile var fichier: File? = null, @Volatile var fini: Boolean = false,
                          /** An FT8/FT4 re-reading: how many messages it found (-1: not one, or failed). */
                          @Volatile var trouves: Int = -1,
                          /** What it found, as JSON for the page (the digital zones' decodes, the zones found). */
                          @Volatile var resultat: String? = null)
    private val travaux = ConcurrentHashMap<String, Travail>()

    private fun opt(p: (String) -> String, nom: String, defaut: Boolean) = when (p(nom)) { "1" -> true; "0" -> false; else -> defaut }

    // The phone's journal settings, read the same way.
    private val s get() = station.settings
    private fun flashS() = s.journalFlashS.let { if (it <= 0) 3 else it }
    private fun affSstv() = s.journalFlashS > 0 && s.journalAffSstv

    private fun segments(e: JournalPassage.Entree, marques: List<JournalPassage.Marque>, p: (String) -> String): List<JournalPassage.Segment> {
        val avant = (p("avant").toIntOrNull() ?: s.journalAvantS).coerceIn(0, 120)
        val apres = (p("apres").toIntOrNull() ?: s.journalApresQsoS).coerceIn(0, 300)
        val rapide = (p("rapide").toIntOrNull() ?: s.journalRapide).coerceIn(2, 100)
        val activite = if (opt(p, "surActivite", s.journalActivite)) j.activite(e) else emptyList()
        return JournalPassage.segments(e.debutMs, e.finMs,
            JournalPassage.plagesNormales(marques, e.debutMs, e.finMs, avant * 1000L, apres * 1000L, activite,
                apresSstvMs = if (opt(p, "sstv", affSstv())) flashS() * 1000L else 0L,
                emissions = e.emissions, avantTxMs = s.journalAvantTxS * 1000L, apresTxMs = s.journalApresTxS * 1000L), rapide)
    }

    /** The RX frequency at rest, moment by moment (CAT readings, Doppler taken off); else each contact's. */
    private fun frequences(e: JournalPassage.Entree, l: JournalPc.Liens): List<Pair<Long, Long>> {
        val sat = station.etat.value.satellites.firstOrNull { it.catalogNumber == e.catnum }
        val obs = Maidenhead.centre(e.locator)?.let { fr.f4ioz.satcombo.data.Observer(it.first, it.second) } ?: station.etat.value.observateur
        val lus = e.points.filter { it.dlHz != null }
        val parCat = if (sat != null && obs != null && lus.isNotEmpty()) runCatching {
            val rr = fr.f4ioz.satcombo.domain.PassPredictor().rangeRates(sat, obs, lus.map { it.tMs })
            lus.mapIndexed { i, pt -> pt.tMs to Doppler.restFromDownlink(pt.dlHz!!, rr[i]) }
        }.getOrDefault(emptyList()) else emptyList()
        return parCat.ifEmpty { l.qsos.filter { it.downlinkMhz > 0 }.map { it.timeMs to Math.round(it.downlinkMhz * 1e6) } }
    }

    /**
     * One request of the journal page. [route] is what follows `/journal`;
     * [p] reads a parameter; [corps] writes the request's body (a sound, a
     * picture) to a file, false when there is none or it is too large.
     */
    fun sert(route: String, p: (String) -> String): ReponseWeb = sert(route, p) { false }

    fun sert(route: String, p: (String) -> String, methode: String = "GET", corps: (File) -> Boolean): ReponseWeb = runCatching {
        if (route == "/rapport" || route.startsWith("/rapport/")) return rapport?.sert(route.removePrefix("/rapport"), p) ?: NON
        if (route.startsWith("/sstv")) return sstv.sert(route, p, methode) ?: NON
        when (route) {
            // ---- the picture or logo laid over the films: sent (the body), read back (for the page's preview), taken off
            "/logo/envoie" -> {
                val tmp = File.createTempFile("satme-logo", ".img", File(dossier, "tmp").apply { mkdirs() })
                try {
                    if (!corps(tmp)) return json("{\"ok\":false,\"erreur\":\"${js(t("pj_n_trop_gros"))}\"}")
                    val err = LogoFilmPc.enregistre(tmp, fichierLogo)
                    json(if (err == null) "{\"ok\":true}" else "{\"ok\":false,\"erreur\":\"${js(t("pj_logo_pas_image"))}\"}")
                } finally { tmp.delete() }
            }
            // ---- the film's subtitles: what is kept for the passes, written down (the local engine, offline), the lines for the page's preview
            "/soustitres/etat" -> {
                val es = idsDe(p)
                json("{\"moteur\":${moteurSt != null},\"occupe\":${stEnCours.get()},\"trad\":${tradStEnCours.get()},\"tradErr\":\"${js(tradStErreur.get())}\",\"passages\":" + es.joinToString(",", "[", "]") { e ->
                    val l = SousTitresPc.lit(fichierSt(e))
                    "{\"id\":\"${js(e.id)}\",\"enregistre\":${j.morceaux(e).isNotEmpty()},\"pret\":${l != null},\"nb\":${l?.repliques?.size ?: 0},\"cible\":\"${js(l?.cible.orEmpty())}\"}" } + "}")
            }
            "/soustitres/liste" -> {
                val epel = p("epel") != "0"
                val l = lisSousTitres(idsDe(p), epel)
                // The callsigns and squares (their places in the text): shown in colour when the option is on.
                fun marques(t: String) = if (!epel) "[]" else EpellationRadio.reperes(t).joinToString(",", "[", "]") { "[${it.debut},${it.fin}]" }
                json("{\"repliques\":" + l.joinToString(",", "[", "]") { "{\"de\":${it.deMs},\"a\":${it.aMs},\"t\":\"${js(it.texte)}\",\"x\":\"${js(it.traduction)}\",\"c\":${it.confiance},\"mt\":${marques(it.texte)},\"mx\":${marques(it.traduction)}}" } + "}")
            }
            // The written lines translated into English (all, or the one beginning at « de » ms), kept in the pass's subtitle file.
            "/soustitres/traduis" -> traduisSousTitres(idsDe(p), p("de").toLongOrNull())
            "/soustitres/prepare" -> prepareSousTitres(idsDe(p), p("trad") == "1", p("epel") != "0", ((p("sens").toDoubleOrNull() ?: 50.0) / 100.0).coerceIn(0.0, 1.0),
                p("net") != "0", p("langue").trim().lowercase().take(3))
            // A bundled font for the preview's @font-face (nothing fetched from outside).
            "/police" -> fr.f4ioz.satcombo.sstv.PlanchePolices.de(p("f"))?.let { fr.f4ioz.satcombo.sstv.PlanchePolices.octets(it) }
                ?.let { ReponseWeb("200 OK", "font/ttf", it, "Cache-Control: max-age=86400\r\n") } ?: NON
            // The three presets of the zones' look.
            "/soustitres/modeles" -> json(org.json.JSONObject().also { o -> SousTitresPc.modeles().forEach { (k, v) -> o.put(k, org.json.JSONObject().put("orig", v.orig.json()).put("trad", v.trad.json())) } }.toString())
            // ---- the music under the film, from the user's own file (kept here, its name beside): sent, taken off, asked about
            "/musique/envoie" -> {
                val tmp = File.createTempFile("satme-musique", ".img", File(dossier, "tmp").apply { mkdirs() })
                try {
                    if (!corps(tmp)) return json("{\"ok\":false,\"erreur\":\"${js(t("pj_n_trop_gros"))}\"}")
                    val ff = RenduPc.ffmpeg() ?: return json("{\"ok\":false,\"erreur\":\"ffmpeg\"}")
                    // Read by ffmpeg before it is kept: a sound, or refused.
                    val essai = MusiqueFilmPc.decode(ff, tmp, 8000, 3.0)
                    if (essai == null || essai.isEmpty()) return json("{\"ok\":false,\"erreur\":\"${js(t("pj_mus_pas_son"))}\"}")
                    fichierMusique.parentFile.mkdirs(); tmp.copyTo(fichierMusique, overwrite = true)
                    File(dossier, "journal/musique-film.nom").writeText(p("nom").take(80), Charsets.UTF_8)
                    json("{\"ok\":true}")
                } finally { tmp.delete() }
            }
            "/musique/efface" -> { fichierMusique.delete(); File(dossier, "journal/musique-film.nom").delete(); json("{\"ok\":true}") }
            "/musique/etat" -> json("{\"ok\":${fichierMusique.isFile},\"nom\":\"${js(runCatching { File(dossier, "journal/musique-film.nom").readText(Charsets.UTF_8) }.getOrDefault(""))}\"}")
            // ---- the background music made here by the optional engine (ACE-Step): what there is, a piece asked, cancelled, heard, deleted
            "/musique/ia" -> json(musiqueIaEtat())
            "/musique/ia/genere" -> {
                val st = MusiqueGenereePc.style(p("style")) ?: return json("{\"ok\":false,\"raison\":\"style\"}")
                val r = musiqueIa.genere(st, p("duree").toIntOrNull()?.takeIf { it in MusiqueGenereePc.DUREES } ?: 30, p("nom").trim().ifBlank { t("pj_musia_st_" + st.id) })
                json(if (r == null) "{\"ok\":true}" else "{\"ok\":false,\"raison\":\"${js(if (r == "absent" || r == "deja") r else "refus")}\",\"message\":\"${js(r)}\"}")
            }
            "/musique/ia/annule" -> { musiqueIa.annule(); json("{\"ok\":true}") }
            "/musique/ia/supprime" -> json("{\"ok\":${musiqueIa.supprime(p("id"))}}")
            "/musique/ia/morceau" -> musiqueIa.morceau(p("id"))?.let { ReponseWeb("200 OK", "audio/wav", it.fichier.readBytes()) } ?: NON
            // Where the sound is kept whole when the radio's noise is lowered (the preview's volume follows it).
            "/parole" -> json("{\"parole\":" + zonesParole(idsDe(p)).joinToString(",", "[", "]") { "[${it.first},${it.last}]" } + "}")
            "/gardes" -> json("{\"gardes\":" + gardesBruit(idsDe(p)).joinToString(",", "[", "]") { "[${it.first},${it.last}]" } + "}")
            // One frame of a mascot's opening (or closing, « fin » 1), for the page's preview: the same frames as the film's.
            "/intro/image" -> {
                val r = IntroFilmPc.reglage(p("intro"), p("introStyle"), p("introS"), true, p("introBulle"), p("introTexte")) ?: return NON
                val e = j.passage(p("id")) ?: idsDe(p).firstOrNull() ?: return NON
                val info = IntroFilmPc.Info(e.satName, s.callsign, e.locator, java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(e.debutMs)), p("titre").trim().take(120))
                val k = p("k").toIntOrNull() ?: 0
                val img = if (p("fin") == "1") IntroFilmPc.imageOutro(k.coerceIn(0, IntroFilmPc.nbOutro() - 1), r, info, 640, 360) else IntroFilmPc.image(k.coerceIn(0, IntroFilmPc.nbImages(r) - 1), r, info, 640, 360)
                val o = java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(img, "png", o)
                ReponseWeb("200 OK", "image/png", o.toByteArray(), "Cache-Control: no-store\r\n")
            }
            "/logo/efface" -> { fichierLogo.delete(); LogoFilmPc.origine(fichierLogo).delete(); json("{\"ok\":true}") }
            // Trimming and background removal, always from the original kept beside the picture (« rogner », « fond », « tol », « pip » = RRGGBB).
            "/logo/traite" -> {
                val r = LogoFilmPc.Reglages(p("rogner") == "1", p("fond") == "1", p("tol").toIntOrNull() ?: 20, p("pip").takeIf { it.length == 6 }?.toIntOrNull(16))
                json(if (LogoFilmPc.applique(fichierLogo, r)) "{\"ok\":true}" else "{\"ok\":false,\"erreur\":\"${js(t("pj_logo_pas_image"))}\"}")
            }
            "/logo/orig" -> LogoFilmPc.origine(fichierLogo).let { o -> if (o.isFile) ReponseWeb("200 OK", "image/png", o.readBytes()) else if (fichierLogo.isFile) ReponseWeb("200 OK", "image/png", fichierLogo.readBytes()) else NON }
            "/logo" -> if (fichierLogo.isFile) ReponseWeb("200 OK", "image/png", fichierLogo.readBytes()) else NON
            // ---- a pass from nothing: its satellite and times, then its sound, pictures and contacts
            "/nouveau/satellites" -> json(org.json.JSONArray(station.etat.value.satellites.sortedBy { it.name.uppercase() }
                .map { org.json.JSONObject().put("nom", it.name).put("catnum", it.catalogNumber) }).toString())
            "/nouveau/passages" -> json(fr.f4ioz.satcombo.demo.ApiCalculs.passagesFinisJson(j.passagesPasses(p("catnum").toIntOrNull() ?: 0)).toString())
            "/nouveau/cree" -> {
                val e = j.cree(p("catnum").toIntOrNull() ?: 0, p("aos").toLongOrNull() ?: 0L, p("los").toLongOrNull() ?: 0L)
                    ?: return json("{\"ok\":false,\"erreur\":\"${js(t("pj_n_refus"))}\"}")
                json("{\"ok\":true,\"id\":\"${js(e.id)}\"}")
            }
            "/nouveau/son", "/nouveau/image" -> {
                val e = j.passage(p("id")) ?: return NON
                val ext = if (route == "/nouveau/son") fr.f4ioz.satcombo.domain.NouveauPassage.extensionSon(p("nom"))
                    ?: return json("{\"ok\":false,\"erreur\":\"WAV ou MP3\"}") else "img"
                val tmp = File.createTempFile("satme-import", ".$ext", File(dossier, "tmp").apply { mkdirs() })
                try {
                    if (!corps(tmp)) return json("{\"ok\":false,\"erreur\":\"${js(t("pj_n_trop_gros"))}\"}")
                    val t0 = p("t").toLongOrNull() ?: e.debutMs
                    val err = if (route == "/nouveau/son") j.ajouteSon(e, t0, tmp, ext) else j.ajouteImage(e, t0, p("mode").trim(), tmp)
                    json(if (err == null) "{\"ok\":true}" else "{\"ok\":false,\"erreur\":\"${js(err)}\"}")
                } finally { tmp.delete() }
            }
            "/nouveau/contact" -> {
                val e = j.passage(p("id")) ?: return NON
                val t0 = p("t").toLongOrNull() ?: ((e.debutMs + e.finMs) / 2)
                // Who it is: QRZ as for any contact (name, town, e-mail where the log knows nothing).
                // QRZ out of reach never stops the contact: it is written without its record.
                val fiche = p("c").takeIf { it.isNotBlank() }?.let { runCatching { kotlinx.coroutines.runBlocking { j.ficheQrz(it) } }.getOrNull() }?.takeIf { it.erreur.isBlank() && !it.vide }
                val c = j.ajouteContact(e, t0, p("c"), p("l"), p("rs"), p("rr"), p("n"), p("md"), p("nm"), p("qth"), fiche)
                // Why it was not written: the real reason, not always the callsign.
                val pourquoi = when {
                    p("c").isBlank() -> t("pj_n_indicatif")
                    station.etat.value.satellites.none { it.catalogNumber == e.catnum } -> t("pj_n_sat_inconnu")
                    else -> t("pj_n_refuse")
                }
                json(if (c != null) "{\"ok\":true}" else "{\"ok\":false,\"erreur\":\"${js(pourquoi)}\"}")
            }
            // A pass taken out of the journal (asked on the page first): its entry only — its recordings,
            // SSTV pictures and the log's contacts stay where they are.
            "/supprime" -> {
                if (methode != "POST") return ReponseWeb("400 Bad Request", "application/json", "{\"ok\":false}".toByteArray())
                val e = j.passage(p("id")) ?: return NON
                j.rangement.supprime(e); j.ft.oublie(e)
                json("{\"ok\":true}")
            }
            "/liste" -> {
                val l = j.passages().sortedByDescending { it.debutMs }
                val tous = j.liens(l)
                val contenus = contenu.resumes(l, tous)
                json("{\"utc\":${s.useUtc},\"indicatif\":\"${js(s.callsign)}\",\"passages\":" + l.joinToString(",", "[", "]") { e ->
                    val k = tous.getValue(e.id)
                    "{\"id\":\"${js(e.id)}\",\"sat\":\"${js(e.satName)}\",\"de\":${e.debutMs},\"a\":${e.finMs}," +
                        "\"el\":${Math.round(e.elMax)},\"son\":${e.enregistrements.isNotEmpty()}," +
                        "\"q\":${k.qsos.size},\"i\":${k.images.size},\"r\":${k.trames.size},\"s\":0,\"cat\":${e.avecCat},\"sm\":${e.signal.isNotEmpty()}," +
                        "\"rec\":${e.reconstitue},\"auto\":\"${js(e.auto)}\"," +
                        (bilans?.pour(e.id)?.let { (court, tout, v) -> "\"b\":\"${js(court)}\",\"bt\":\"${js(tout)}\",\"bv\":\"$v\"," } ?: "") +
                        "\"c\":${fr.f4ioz.satcombo.domain.ContenuPassage.json(contenus[e.id].orEmpty())}}"
                } + "}")
            }
            "/passage" -> {
                val e = j.passage(p("id")) ?: return NON
                // Its reception summary, when it has none yet (a pass older than the summaries) or when the pass is of the last day (a contact
                // logged, a picture kept since): worked out aside, shown in the list next time.
                bilans?.demande(e, force = System.currentTimeMillis() - e.finMs < 86_400_000L)
                val l = j.liens(e)
                val marques = j.marques(l)
                json(buildString {
                    append("{\"id\":\"${js(e.id)}\",\"sat\":\"${js(e.satName)}\",\"de\":${e.debutMs},\"a\":${e.finMs}")
                    append(",\"loc\":\"${js(e.locator)}\",\"tp\":\"${js(e.transpondeur)}\",\"el\":${Math.round(e.elMax)}")
                    append(",\"utc\":${s.useUtc},\"indicatif\":\"${js(s.callsign)}\",\"avant\":${s.journalAvantS}")
                    append(",\"pts\":").append(e.points.joinToString(",", "[", "]") { "[${it.tMs},${d(it.az)},${d(it.el)}" + (it.ulHz?.let { u -> ",$u" } ?: "") + "]" })
                    append(",\"prevue\":").append(j.prevue(e).joinToString(",", "[", "]") { "[${d(it.first)},${d(it.second)}]" })
                    append(",\"marques\":").append(marques.joinToString(",", "[", "]") { m ->
                        "{\"k\":\"${m.type}\",\"de\":${m.debutMs},\"a\":${m.finMs},\"t\":\"${js(m.texte)}\",\"d\":\"${js(m.details)}\"," +
                            "\"iss\":${m.viaIss},\"f\":\"${js(m.fichier?.let { File(it).name } ?: "")}\"" +
                            (if (m.lat != null && m.lon != null) ",\"lat\":${m.lat},\"lon\":${m.lon}" else "") + "}"
                    })
                    append(",\"sol\":").append(j.traceSol(e).joinToString(",", "[", "]") {
                        "[${it.tMs},${"%.3f".format(Locale.US, it.lat)},${"%.3f".format(Locale.US, it.lon)},${Math.round(it.altKm)}]" })
                    append(",\"solp\":").append(j.traceSolPrevue(e).joinToString(",", "[", "]") {
                        "[${it.tMs},${"%.3f".format(Locale.US, it.lat)},${"%.3f".format(Locale.US, it.lon)},${Math.round(it.altKm)}]" })
                    Maidenhead.centre(e.locator)?.let { (la, lo) -> append(",\"qth\":[$la,$lo]") }
                    append(",\"sons\":").append(j.morceaux(e).withIndex().joinToString(",", "[", "]") { (i, m) ->
                        "{\"n\":$i,\"nom\":\"${js(m.f.name)}\",\"o\":${m.origine},\"an\":${m.annonce},\"du\":${m.dureeMs}}" })
                    append(",\"sig\":").append(e.signal.joinToString(",", "[", "]") { "[${it.tMs},${it.s}]" })
                    append(",\"freq\":").append(frequences(e, l).joinToString(",", "[", "]") { "[${it.first},${it.second}]" })
                    append(",\"ft\":").append(ftJson(e, l)).append(",\"ftc\":").append(ftcJson(e, l)).append(",\"lia\":").append(liaJson(e, l)).append(",\"ftAff\":").append(ftAffJson(e.options.ft))
                        .append(",\"siteFt\":").append(runCatching { siteFtPret() }.getOrDefault(false))
                    append(",\"voix\":").append(voixJson(e)).append(",\"voixTexte\":").append(transcritVoix != null).append(",\"voixTrad\":").append(moteurSt != null)
                    append(",\"genesis\":").append(genesisJson(e)).append(",\"relire\":").append(relireGenesis != null && e.enregistrements.isNotEmpty())
                    append(",\"doppler\":").append(station.dossierDoppler?.let { fr.f4ioz.satcombo.domain.JournalDoppler.duPassage(it, e.satName, e.debutMs, e.finMs) }
                        .orEmpty().joinToString(",", "[", "]") { "\"${js(it.name)}\"" })
                    append("}")
                })
            }
            "/fiches" -> {
                val e = j.passage(p("id")) ?: return NON
                json(j.fiches(j.liens(e)).entries.joinToString(",", "{", "}") { (k, v) ->
                    "\"${js(k)}\":{\"nom\":\"${js(v.nom)}\",\"qth\":\"${js(v.qth)}\",\"pays\":\"${js(v.pays)}\",\"loc\":\"${js(v.locator)}\"}" })
            }
            "/segments" -> {
                val e = j.passage(p("id")) ?: return NON
                json(segments(e, j.marques(j.liens(e)), p).joinToString(",", "[", "]") { "[${it.deMs},${it.aMs},${it.vitesse}]" })
            }
            "/reglages" -> json("{\"avant\":${s.journalAvantS},\"apres\":${s.journalApresQsoS},\"rapide\":${s.journalRapide}," +
                "\"accelere\":${s.journalAccelere},\"surActivite\":${s.journalActivite},\"sstv\":${affSstv()}," +
                "\"fiches\":${s.journalAffFiches},\"smetre\":${s.journalAffSmetre},\"freq\":${s.journalAffFreq}," +
                "\"locator\":${s.journalAffLocator},\"tx\":${s.journalAffTx},\"res\":\"${js(s.journalVideoRes)}\"," +
                "\"ouverture\":${s.journalOuverture},\"recap\":${s.journalRecap},\"paquetQsos\":${s.journalPaquetQsos}," +
                "\"cadreSstv\":\"${js(CadreSstv.lit(s.journalCadreSstv)?.texte() ?: "")}\"}")
            // The SSTV picture placed with the mouse on the page (v: "x,y,l"), or back to by itself (v empty).
            "/cadreSstv" -> {
                s.journalCadreSstv = CadreSstv.lit(p("v"))?.texte() ?: ""
                json("{\"ok\":true,\"cadreSstv\":\"${js(s.journalCadreSstv)}\"}")
            }
            "/tuile" -> {
                val z = p("z").toIntOrNull() ?: return NON; val x = p("x").toIntOrNull() ?: return NON; val y = p("y").toIntOrNull() ?: return NON
                val f = tuile(z, x, y) ?: return NON
                ReponseWeb("200 OK", "image/png", fichier = f, entetes = "Cache-Control: max-age=604800\r\n")
            }
            "/activite" -> {
                val e = j.passage(p("id")) ?: return NON
                json(j.activite(e).joinToString(",", "[", "]") { "[${it.first},${it.last}]" })
            }
            // The recording's FT4/FT8 waterfall (the replay's panel): rows of the whole file, one block.
            "/cascade" -> {
                val e = j.passage(p("id")) ?: return NON
                val m = j.morceaux(e).getOrNull(p("n").toIntOrNull() ?: -1) ?: return NON
                json(CascadeJournal.json(m.f))
            }
            "/son" -> {
                val e = j.passage(p("id")) ?: return NON
                val m = j.morceaux(e).getOrNull(p("n").toIntOrNull() ?: -1) ?: return NON
                ReponseWeb("200 OK", "audio/wav", fichier = m.f)
            }
            // The audio explorer: a recording's shape (min/max pairs, never the WAV) and what is known of the pass, in one answer.
            // « de » / « a » (ms from the recording's start): a zoom asks the same recording again, finer.
            // « Décoder cette zone en SSTV »: the SSTV decoder on a zone marked in the recording (« de », « a »: pass times, ms).
            "/sstv-zone" -> {
                val e = j.passage(p("id")) ?: return NON
                val m = j.morceaux(e).getOrNull(p("n").toIntOrNull() ?: -1) ?: return NON
                val x = sstvPc ?: return NON
                val de = p("de").toLongOrNull() ?: return NON; val a = p("a").toLongOrNull() ?: return NON
                val z = fr.f4ioz.satcombo.sstv.ZonesSstvPerdues.aDecoder(fr.f4ioz.satcombo.sstv.ZonesSstvPerdues.Zone(de - m.origine, a - m.origine, "", 0), m.dureeMs)
                val err = x.redecode(m.f, null, z)
                json(if (err == null) "{\"ok\":true}" else "{\"ok\":false,\"erreur\":\"${js(err)}\"}")
            }
            "/audio/explore" -> {
                val e = j.passage(p("id")) ?: return NON
                val m = j.morceaux(e).getOrNull(p("n").toIntOrNull() ?: -1) ?: return NON
                json(explorationAudio(e, m, p("de").toLongOrNull() ?: 0L, p("a").toLongOrNull() ?: m.dureeMs, p("b").toIntOrNull() ?: 1600))
            }
            // With the pass (id): the version its pictures show (as received, corrected, fused).
            "/image" -> {
                val f = (p("id").takeIf { it.isNotBlank() }?.let { sstv.image(it, File(p("f")).name) }) ?: imageSstv(p("f")) ?: return NON
                ReponseWeb("200 OK", "image/png", fichier = f)
            }
            // A picture of the pass, small, for its row among the moments (the page asked, nothing answered: 22/10).
            "/vignette" -> {
                val f = (p("id").takeIf { it.isNotBlank() }?.let { sstv.image(it, File(p("f")).name) }) ?: imageSstv(p("f")) ?: return NON
                val b = vignette(f, p("w").toIntOrNull()?.coerceIn(80, 800) ?: 160) ?: return NON
                ReponseWeb("200 OK", "image/jpeg", b, "Cache-Control: max-age=3600\r\n")
            }
            "/fabrique" -> {
                val e = j.passage(p("id")) ?: return NON
                p("quoi").takeIf { it in setOf("son", "image", "gif", "video", "paquet", "tableau") } ?: return json("{\"ok\":false,\"raison\":\"telephone\"}")
                // The one editor's engine, a session of this pass ([fabriqueEditeur]). The phone's words read as they always
                // were: « avant » / « apres » the accelerated replay's seconds around a contact, « carte=1 » the map, no
                // margin unless asked (AOS to LOS), the sound unless refused, no format the phone's 3:4.
                fabriqueEditeur(listOf(e)) { k ->
                    when (k) {
                        "margeAvant", "margeApres" -> p(k).ifBlank { "0" }
                        "accAvant" -> p("avant"); "accApres" -> p("apres"); "avant", "apres" -> ""
                        "vue" -> vueDemandee(p, "ciel")
                        "avecSon" -> p(k).ifBlank { "1" }
                        "carteId" -> p(k).ifBlank { e.id }
                        else -> p(k)
                    }
                }
            }
            // The editor's files, one pass or several (ids): an MP4 (with the sound when asked), a GIF, a picture, the sound, the pass files.
            "/fabrique-session" -> {
                val es = SessionRenduPc.parametres(p).ids.mapNotNull { j.passage(it) }.distinctBy { it.id }.sortedBy { it.debutMs }.take(150)
                if (es.isEmpty()) return json("{\"ok\":false,\"raison\":\"vide\"}")
                // The session's older words: on the globe unless a view is asked; « avant » / « apres » its margins (ms).
                fabriqueEditeur(es) { k -> when (k) { "vue" -> vueDemandee(p, "globe"); else -> p(k) } }
            }
            // The timeline the video will have, asked with the same words as « /fabrique-session »: the page plays its preview on it.
            "/chronologie" -> {
                val es = SessionRenduPc.parametres(p).ids.mapNotNull { j.passage(it) }.distinctBy { it.id }.sortedBy { it.debutMs }.take(150)
                if (es.isEmpty()) return json("{\"ok\":false,\"raison\":\"vide\"}")
                chronologie(es) { k -> when (k) { "vue" -> vueDemandee(p, "globe"); else -> p(k) } }
            }
            // The closing card as the video ends on it ([BilanPc]), asked with the same words: the page's preview shows it.
            "/bilan" -> {
                val es = SessionRenduPc.parametres(p).ids.mapNotNull { j.passage(it) }.distinctBy { it.id }.sortedBy { it.debutMs }.take(150)
                if (es.isEmpty()) return NON
                val session = sessionEditeur(es, SessionRenduPc.parametres(p), "video", null) { k -> when (k) { "vue" -> vueDemandee(p, "globe"); else -> p(k) } }
                val (w, h) = session.format?.let { RenduPc.tailleVideo(it) } ?: RenduPc.tailleVideo(session.paysage, session.resolution)
                val o = java.io.ByteArrayOutputStream()
                javax.imageio.ImageIO.write(SessionRenduPc.bilan(session, w, h), "png", o)
                ReponseWeb("200 OK", "image/png", o.toByteArray(), "Cache-Control: no-store\r\n")
            }
            // The FT8/FT4 panel as placed on the page, kept with each pass asked (« ids », else « id »).
            "/ft/choix" -> {
                val ids = p("ids").split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf(p("id")) }
                val es = ids.mapNotNull { j.passage(it) }.ifEmpty { return NON }
                var a = JournalFt.Affichage.DEFAUT
                for (e in es) {
                    a = JournalFt.Affichage.depuis(p, e.options.ft)
                    if (a != e.options.ft) j.rangement.enregistre(e.copy(options = e.options.copy(ft = a)))
                }
                json("{\"ok\":true,\"ftAff\":${ftAffJson(a)}}")
            }
            // The pass's recordings read again by SatMe's FT8/FT4 decoder (« mode »), in the background (« /travail »).
            "/ft/redecode" -> {
                val e = j.passage(p("id")) ?: return NON
                val m = j.morceaux(e).ifEmpty { return json("{\"ok\":false,\"raison\":\"son\"}") }
                // FT4, FT8, or both (the page's « FT4 + FT8 », and its default: the mode is rarely known after the fact).
                val mode = when (p("mode").uppercase()) { "FT4" -> "FT4"; "FT8" -> "FT8"; else -> "FT4+FT8" }
                val (n, t) = travail()
                kotlin.concurrent.thread(name = "JournalWebPc-ft", isDaemon = true) {
                    val k = runCatching { j.ft.redecode(e, m, JournalPc.decodeur, mode) { t.progres = it } }
                        .onFailure { System.err.println("journal : FT de ${e.id} : $it") }.getOrDefault(-1)
                    t.trouves = k; t.progres = 1f; t.fini = true
                }
                json("{\"ok\":true,\"travail\":\"$n\"}")
            }
            "/travail" -> {
                val t = travaux[p("n")] ?: return NON
                json("{\"fini\":${t.fini},\"progres\":${t.progres},\"ok\":${t.fichier != null || t.trouves >= 0},\"trouves\":${t.trouves},\"nom\":\"${js(t.fichier?.name ?: "")}\",\"taille\":${t.fichier?.length() ?: 0}" +
                    (t.resultat?.let { ",\"resultat\":$it" } ?: "") + "}")
            }
            // The digital zones of the pass's recordings (FT4, FT8, other narrow bursts) and its voices (PHONIE), worked out once and kept.
            "/numerique" -> {
                val e = j.passage(p("id")) ?: return NON
                json(zonesJson(zones(e)))
            }
            // « Rechercher le numérique »: the recordings scanned again, every zone found read by the FT4 and FT8
            // decoders, what they find kept with the pass; in the background (« /travail »: « resultat » the zones).
            "/numerique/cherche" -> {
                val e = j.passage(p("id")) ?: return NON
                val m = j.morceaux(e).ifEmpty { return json("{\"ok\":false,\"raison\":\"son\"}") }
                val (n, t) = travail()
                kotlin.concurrent.thread(name = "JournalWebPc-num", isDaemon = true) {
                    runCatching {
                        t.progres = 0.02f
                        val toutes = zones(e, refait = true)
                        // GENESIS's bursts are its frames (read by its own decoder), not FT4/FT8 to look for.
                        val zs = toutes.filter { it.mode != fr.f4ioz.satcombo.domain.ZonesNumeriques.PHONIE && !fr.f4ioz.satcombo.domain.ZonesNumeriques.estGenesis(it.mode) }
                        t.progres = 0.1f
                        var k = 0
                        zs.forEachIndexed { i, z ->
                            k += j.ft.stretch(e, m, JournalPc.decodeur, z.debutMs, z.finMs, modesZone(z)) { t.progres = 0.1f + 0.9f * (i + it) / zs.size }.size
                        }
                        t.resultat = zonesJson(toutes); t.trouves = k
                    }.onFailure { System.err.println("journal : numérique de ${e.id} : $it") }
                    t.progres = 1f; t.fini = true
                }
                json("{\"ok\":true,\"travail\":\"$n\"}")
            }
            // One zone (« de », « a », UTC ms) read now by the decoders (« mode »: FT4, FT8, else both); its messages
            // kept with the pass and given back (« resultat »: slot, mode, dB, dt, Hz, message).
            "/numerique/decode" -> {
                val e = j.passage(p("id")) ?: return NON
                val de = p("de").toLongOrNull() ?: return NON; val a = p("a").toLongOrNull() ?: return NON
                if (a <= de || a - de > 3 * 3_600_000L) return NON
                val m = j.morceaux(e).ifEmpty { return json("{\"ok\":false,\"raison\":\"son\"}") }
                val (n, t) = travail()
                kotlin.concurrent.thread(name = "JournalWebPc-num", isDaemon = true) {
                    runCatching {
                        val l = j.ft.stretch(e, m, JournalPc.decodeur, de, a, JournalFtPc.modes(p("mode"))) { t.progres = it }
                        t.resultat = decodesJson(l); t.trouves = l.size
                    }.onFailure { System.err.println("journal : zone de ${e.id} : $it") }
                    t.progres = 1f; t.fini = true
                }
                json("{\"ok\":true,\"travail\":\"$n\"}")
            }
            // The pass's FT8/FT4 messages to the web site (« Publication web », « Passages FT8/FT4 »: by hand, unless « Jamais »).
            "/numerique/publie" -> {
                val e = j.passage(p("id")) ?: return NON
                if (j.ft.duPassage(e).isEmpty()) return json("{\"ok\":false,\"erreur\":\"aucun message FT8/FT4 gardé avec ce passage\"}")
                val err = runCatching { publieFt(e.id) }.getOrElse { it.message ?: "échec" }
                json(org.json.JSONObject().put("ok", err == null).put(if (err == null) "message" else "erreur", err ?: "dans la file d’envoi vers le site").toString())
            }
            // ---- the GENESIS voice messages of a pass (Codec2, receive only): heard, and written down on a gesture
            "/voix" -> {
                val c2 = AssemblageVoix.fichier(dossier, p("nom")) ?: return NON
                if (p("format") == "c2") return ReponseWeb("200 OK", "application/octet-stream", fichier = c2,
                    entetes = "Content-Disposition: attachment; filename=\"${c2.name}\"\r\n")
                ReponseWeb("200 OK", "audio/wav", fichier = voixWav?.invoke(c2.nameWithoutExtension) ?: return NON)
            }
            // ---- what a GENESIS satellite sent: an SSDV picture as it stands, the pass's recordings read again on a gesture
            "/ssdv" -> {
                val c = p("img").takeIf { fr.f4ioz.satcombo.telemesure.AssemblageSsdv.idValide(it) } ?: return NON
                // As a pass showed it at « t » (its packets heard by then bright, the earlier passes' darkened): fixed, kept.
                val tt = p("t").toLongOrNull()
                val e = if (tt != null) j.passage(p("id")) else null
                if (tt != null && e != null) {
                    val b = runCatching { genesis?.jpegA(e, c, tt) }.getOrNull() ?: return NON
                    return ReponseWeb("200 OK", "image/jpeg", b, "Cache-Control: private, max-age=3600\r\n")
                }
                ReponseWeb("200 OK", "image/jpeg", ssdvImage?.invoke(c) ?: return NON, "Cache-Control: no-cache\r\n")
            }
            "/genesis" -> {
                val e = j.passage(p("id")) ?: return NON
                json(genesisJson(e))
            }
            "/genesis/relire" -> {
                if (methode != "POST") return ReponseWeb("400 Bad Request", "application/json", "{\"ok\":false}".toByteArray())
                val e = j.passage(p("id")) ?: return NON
                val err = relireGenesis?.invoke(e) ?: if (relireGenesis == null) "absent" else null
                json(if (err == null) "{\"ok\":true}" else "{\"ok\":false,\"erreur\":\"${js(err)}\"}")
            }
            "/genesis/relecture" -> json((etatRelecture?.invoke() ?: org.json.JSONObject()).toString())
            "/voix/liste" -> {
                val e = j.passage(p("id")) ?: return NON
                json(voixJson(e))
            }
            "/journal/traduis" -> {
                if (methode != "POST") return ReponseWeb("400 Bad Request", "application/json", "{\"ok\":false}".toByteArray())
                val e = j.passage(p("id")) ?: return NON
                traduisVoix(e, p("nom"))
            }
            "/voix/transcrit" -> {
                if (methode != "POST") return ReponseWeb("400 Bad Request", "application/json", "{\"ok\":false}".toByteArray())
                val o = AssemblageVoix.fichier(dossier, p("nom"), ".json")?.let { runCatching { org.json.JSONObject(it.readText()) }.getOrNull() } ?: return NON
                val err = transcritVoix?.invoke(o) ?: if (transcritVoix == null) "absent" else null
                json(if (err == null) "{\"ok\":true}" else "{\"ok\":false,\"erreur\":\"${js(err)}\"}")
            }
            // The pass's contacts and CQs between FT4/FT8 stations, as a CSV file.
            "/contacts-ft" -> {
                val e = j.passage(p("id")) ?: return NON
                val csv = LiaisonsFt.csv(liaisons(e, j.liens(e)), p("en") == "1")
                ReponseWeb("200 OK", "text/csv; charset=utf-8", csv.toByteArray(Charsets.UTF_8),
                    entetes = "Content-Disposition: attachment; filename=\"contacts-${e.satName.replace(Regex("[^A-Za-z0-9]+"), "-")}-${e.debutMs / 1000}.csv\"\r\n")
            }
            // A Doppler/CAT log (CSV), by its name.
            "/doppler" -> {
                val f = station.dossierDoppler?.let { fr.f4ioz.satcombo.domain.JournalDoppler.fichier(it, p("nom")) } ?: return NON
                ReponseWeb("200 OK", "text/csv; charset=utf-8", fichier = f, entetes = "Content-Disposition: attachment; filename=\"${f.name}\"\r\n")
            }
            "/fichier" -> {
                val f = travaux[p("n")]?.fichier ?: return NON
                val type = when (f.extension) { "png" -> "image/png"; "gif" -> "image/gif"; "mp4" -> "video/mp4"; "zip" -> JournalPaquet.TYPE; else -> "audio/wav" }
                ReponseWeb("200 OK", type, fichier = f,
                    entetes = if (p("voir") == "1") "" else "Content-Disposition: attachment; filename=\"${f.name}\"\r\n")
            }
            else -> NON
        }
    }.getOrElse { json("{\"ok\":false,\"raison\":\"${js(it.javaClass.simpleName)}\"}") }

    /**
     * The pass's FT8/FT4 messages for the page: slot (« t »), mode, dB, dt, Hz, message (« x »), who calls (« de »), the
     * square (« lo »), a CQ (« c »), my callsign in it (« mi »), a station of the pass's contacts (« q »), the flag and country.
     */
    private fun ftJson(e: JournalPassage.Entree, l: JournalPc.Liens): String {
        val moi = s.callsign; val qsos = l.qsos.map { it.callsign }
        return j.ft.duPassage(e).joinToString(",", "[", "]") { d ->
            val o = org.json.JSONObject().put("t", d.tMs).put("m", d.mode).put("db", d.db).put("dt", d.dt).put("hz", d.hz).put("x", d.message)
            d.appelant?.let { o.put("de", it) }; d.locator?.let { o.put("lo", it) }
            if (JournalFt.estCq(d)) o.put("c", 1)
            if (JournalFt.pourMoi(d, moi)) o.put("mi", 1)
            if (JournalFt.avecQso(d, qsos)) o.put("q", 1)
            d.appelant?.let { c -> fr.f4ioz.satcombo.domain.Dxcc.entite(c)?.let { x -> o.put("py", x.nom).put("iso", x.iso).put("dr", fr.f4ioz.satcombo.domain.Dxcc.emoji(x)) } }
            o.toString()
        }
    }

    /** The FT4/FT8 stations placed on the map and the globe: [de, fin, lat, lon, callsign, locator, kind] ([StationsFt]). */
    private fun ftcJson(e: JournalPassage.Entree, l: JournalPc.Liens): String =
        StationsFt.presences(j.ft.duPassage(e), s.callsign, l.qsos.map { it.callsign }) { Maidenhead.centre(it) }.joinToString(",", "[", "]") { p ->
            org.json.JSONArray().put(p.deMs).put(p.finMs).put(Math.round(p.lat * 1e4) / 1e4).put(Math.round(p.lon * 1e4) / 1e4)
                .put(p.indicatif).put(p.locator).put(p.genre).toString()
        }

    /** The pass's FT4/FT8 links between stations, contacts and CQs ([LiaisonsFt]); the log's locators known from the start. */
    private fun liaisons(e: JournalPassage.Entree, l: JournalPc.Liens): LiaisonsFt.Resultat =
        LiaisonsFt.analyse(j.ft.duPassage(e), s.callsign, l.qsos.filter { it.theirLocator.isNotBlank() }.associate { it.callsign.trim().uppercase() to it.theirLocator.trim().uppercase() },
            j.ft.locatorsDuJour(e)) { Maidenhead.centre(it) }

    private fun iso(c: String) = runCatching { fr.f4ioz.satcombo.domain.Dxcc.entite(c)?.iso.orEmpty() }.getOrDefault("")

    /** {l: the links [de, fin, tx, rx, txLat, txLon, rxLat, rxLon], c: the contacts (… messages, sides heard, where locator A and B came from), q: the CQs (… where the locator came from)}. */
    private fun liaJson(e: JournalPassage.Entree, l: JournalPc.Liens): String {
        val r = liaisons(e, l)
        fun d(x: Double?) = x?.let { Math.round(it * 1e4) / 1e4 } ?: org.json.JSONObject.NULL
        val o = org.json.JSONObject()
        o.put("l", org.json.JSONArray(r.liens.map { k -> org.json.JSONArray().put(k.deMs).put(k.finMs).put(k.tx).put(k.rx).put(d(k.txLat)).put(d(k.txLon)).put(d(k.rxLat)).put(d(k.rxLon)) }))
        o.put("c", org.json.JSONArray(r.contacts.map { c ->
            org.json.JSONArray().put(c.debutMs).put(c.finMs).put(c.a).put(c.b).put(c.locA).put(c.locB).put(c.distanceKm ?: org.json.JSONObject.NULL).put(c.mode)
                .put(org.json.JSONArray(c.etapes)).put(c.complet).put(c.avecMoi).put(iso(c.a)).put(iso(c.b)).put(c.messages).put(c.cotes).put(c.origA).put(c.origB) }))
        o.put("q", org.json.JSONArray(r.cqs.map { c ->
            org.json.JSONArray().put(c.premiereMs).put(c.derniereMs).put(c.qui).put(c.locator).put(c.nb).put(org.json.JSONArray(c.repondus)).put(c.moi).put(iso(c.qui)).put(c.orig) }))
        return o.toString()
    }

    private fun ftAffJson(a: JournalFt.Affichage) = "{\"aff\":${a.affiche},\"cadre\":\"${a.cadre?.texte() ?: ""}\",\"op\":${a.opacite},\"haut\":${a.recentEnHaut}}"

    /** The view asked: the globe (« vue=globe »), the map (« vue=carte » or the phone's « carte=1 »), the sky; else [defaut]. */
    private fun vueDemandee(p: (String) -> String, defaut: String): String = when (p("vue").trim()) {
        "globe" -> "globe"; "ciel" -> if (p("carte") == "1") "carte" else "ciel"; "carte" -> "carte"
        else -> if (p("carte") == "1") "carte" else defaut
    }

    private fun travail(): Pair<String, Travail> {
        val n = "t" + System.currentTimeMillis().toString(36) + (100..999).random()
        val t = Travail(); travaux[n] = t
        if (travaux.size > 20) travaux.keys.sorted().take(travaux.size - 20).forEach { travaux.remove(it) }
        return n to t
    }

    /**
     * The editor's files, the same for one pass or several ([SessionRenduPc], its passes one after another): each
     * from « margeAvant » ms before its AOS to « margeApres » ms after its LOS (« avant » / « apres » the session's
     * older words; 30 s by default), or the stretch chosen (« de » / « a ») in real time; in the view asked (« vue »:
     * ciel, carte, globe), the format asked (« format »: paysage 16:9, telephone 9:16, else the phone's 3:4), the SSTV
     * picture and the report's panels where the page placed them. The accelerated replay (« accelere »: its
     * « rapide », « accAvant » / « accApres » s around a contact, « surActivite ») sets the paces in the passes.
     * « son »: the passes' recordings over their windows one after the other; « paquet »: the pass file, a ZIP of
     * them for several.
     */
    private fun fabriqueEditeur(tous: List<JournalPassage.Entree>, p: (String) -> String): ReponseWeb {
        val q = SessionRenduPc.parametres(p)
        val quoi = p("quoi").trim().takeIf { it in setOf("video", "gif", "image", "son", "paquet", "tableau") } ?: "video"
        if (quoi == "video" && RenduPc.ffmpeg() == null) return json("{\"ok\":false,\"raison\":\"ffmpeg\"}")
        val de = p("de").toLongOrNull(); val a = p("a").toLongOrNull()
        val morceau = if (de != null && a != null && a > de && quoi != "image" && quoi != "paquet") de..a else null
        val es = tous.filter { SessionRenduPc.touche(it, q.avant, q.apres, morceau) }
        if (es.isEmpty()) return json("{\"ok\":false,\"raison\":\"vide\"}")
        if (quoi == "tableau") return fabriqueTableau(es, q, p)
        val (n, t) = travail()
        // What the page asked, in the log: the squelch (« att »), the sound, the stretch, the markers (to see at once what an export was given).
        System.err.println("journal : export $quoi de ${es.size} passage(s) : att=${p("att")} attN=${p("attN")} sil=${p("sil").length} act=${p("act").length} sup=${p("sup").length} autoOff=${p("autoOff")} avecSon=${p("avecSon")} morceau=${morceau != null} marq=${p("marq").isNotEmpty()} mus=${p("mus")} accelere=${p("accelere")}")
        kotlin.concurrent.thread(name = "JournalWebPc", isDaemon = true) {
            val sortie = File(dossier, "exports").apply { mkdirs() }
            val sons = HashMap<Int, fr.f4ioz.satcombo.domain.SonPassage>()
            t.fichier = runCatching {
                val ext = when (quoi) { "gif" -> ".gif"; "image" -> ".png"; "son" -> ".wav"; "paquet" -> ".zip"; else -> ".mp4" }
                val sorte = if (quoi == "image" || morceau != null) "moment" else if (es.size == 1) "passage" else "session"
                val nom = "SatMe_" + es[0].satName.replace(Regex("[^A-Za-z0-9-]"), "-") + "_" +
                    java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                        .format(java.util.Date(if (quoi == "image") q.instant ?: es[0].debutMs else morceau?.first ?: es[0].debutMs)) + "Z_" + sorte +
                    (q.titre?.take(30)?.replace(Regex("[^A-Za-z0-9-]"), "-")?.let { "_$it" } ?: "") + ext
                val f = File(sortie, nom)
                if (quoi == "paquet") return@runCatching paquets(es, opt(p, "contacts", s.journalPaquetQsos), sortie, f) { t.progres = it }
                val fenetres = es.map { e -> (e.debutMs - q.avant)..(e.finMs + q.apres) }
                    .map { w -> morceau?.let { m -> maxOf(w.first, m.first)..minOf(w.last, m.last) } ?: w }
                if (quoi == "son") return@runCatching wavBoutABout(es, fenetres, sortie, f)
                val session = sessionEditeur(es, q, quoi, morceau, p)
                val avecSon = session.son
                // Each pass's sound over its window, the pass whole at least (a stretch outside what was recorded: silent).
                val debuts = HashMap<Int, Long>()
                if (avecSon) es.forEachIndexed { i, e ->
                    val m = j.morceaux(e); if (m.isEmpty()) return@forEachIndexed
                    val d0 = minOf(session.fenetres[i].first, e.debutMs)
                    fr.f4ioz.satcombo.domain.SonPassage.fabrique(m, d0, maxOf(session.fenetres[i].last, e.finMs), sortie, JournalPc.decodeur)?.let { sons[i] = it; debuts[i] = d0 }
                }
                // The GENESIS voice messages laid over at their time (heard even without a recording of the pass).
                val rate = sons.values.firstOrNull()?.rate ?: 48_000
                val voix = if (avecSon) es.flatMap { voixSon(it, rate) } else emptyList()
                val son = if (sons.isEmpty() && voix.isEmpty()) null else SessionRenduPc.Son(sons, debuts, rate, voix)
                when (quoi) {
                    "gif" -> SessionRenduPc.gif(session, f) { t.progres = it }
                    "image" -> SessionRenduPc.png(session, q.instant ?: es[0].debutMs, f)
                    else -> SessionRenduPc.video(session, f, son, sortie) { t.progres = it }
                }
            }.onFailure { System.err.println("journal : $quoi de ${es.size} passage(s) : $it"); it.printStackTrace() }.getOrNull()
            sons.values.forEach { it.close() }
            if (quoi == "video") t.fichier?.let { f -> runCatching { videoFaite(f) } }
            t.progres = 1f; t.fini = true
        }
        return json("{\"ok\":true,\"travail\":\"$n\",\"passages\":${es.size}}")
    }

    /**
     * Only the table of the pass's FT4/FT8 contacts and CQs as pictures: every contact and CQ, a page per picture (one PNG, or a ZIP of PNGs), or one
     * tall picture ([p] « tabUne »), the dark card or a light one to print (« tabClair »), the frame the export's format gives.
     */
    private fun fabriqueTableau(es: List<JournalPassage.Entree>, q: SessionRenduPc.Parametres, p: (String) -> String): ReponseWeb {
        val pg: (String) -> String = { k -> when (k) { "tabFt" -> "1"; "lia" -> "0"; else -> p(k) } }
        val scenes = es.map { e -> scene(e, null, q.titre, true, pg) }
        if (scenes.none { sc -> sc.liaisons?.let { it.contacts.isNotEmpty() || it.cqs.isNotEmpty() } == true }) return json("{\"ok\":false,\"raison\":\"tabvide\"}")
        val (n, t) = travail()
        kotlin.concurrent.thread(name = "JournalWebPc", isDaemon = true) {
            t.fichier = runCatching { ContactsFtPc.exporte(scenes, p("tabUne") == "1", p("tabClair") == "1", File(dossier, "exports")) { t.progres = it } }
                .onFailure { System.err.println("journal : tableau de ${es.size} passage(s) : $it") }.getOrNull()
            t.progres = 1f; t.fini = true
        }
        return json("{\"ok\":true,\"travail\":\"$n\",\"passages\":${es.size}}")
    }

    /**
     * The editor's session as the files play it, from the page's words [p] ([q] read from them): the same for the
     * video, the GIF, the picture and the timeline the page previews ([chronologie]) — they cannot differ.
     */
    private fun sessionEditeur(es: List<JournalPassage.Entree>, q: SessionRenduPc.Parametres, quoi: String, morceau: LongRange?,
                               p: (String) -> String): SessionRenduPc.Session {
        val vue = p("vue")
        val carteId = p("carteId")
        val scenes = es.map { e ->
            // The map as framed on the page: for the pass it was framed on, the others framed to themselves.
            val pg: (String) -> String = { k ->
                when (k) {
                    "carte" -> if (vue == "carte") "1" else "0"
                    "avant" -> p("accAvant"); "apres" -> p("accApres")
                    "mcx", "mcy", "zc", "cw", "ch" -> if (carteId.isEmpty() || carteId == e.id) p(k) else ""
                    else -> p(k)
                }
            }
            scene(e, morceau, q.titre, quoi == "image", pg).also { sc -> sc.horsTrace = { tt -> j.positionA(e, tt) } }
        }
        // The companions, seen from the first pass's station, each its colour (as on the page).
        val e0 = es[0]
        val autres = if (vue != "globe") emptyList() else q.autres.filter { it != e0.satName }.mapIndexed { i, nomA ->
            GlobeRenduPc.Autre(nomA, java.awt.Color(GlobeRenduPc.COULEURS_AUTRES[i % GlobeRenduPc.COULEURS_AUTRES.size])) { tt -> j.positionDe(nomA, e0, tt) }
        }
        val avecSon = q.son && quoi == "video"
        // The lines moved by the film's own setting (« stDec », ms): the same for the preview, the video and the real time they are heard at.
        val soustitres = if (p("st") != "1" || quoi == "son") emptyList()
            else SousTitresPc.decale(lisSousTitres(es, p("epel") == "1"), (p("stDec").toLongOrNull() ?: 0L).coerceIn(-10_000L, 10_000L))
        val accelere = if (morceau == null && quoi != "image" && opt(p, "accelere", false)) scenes.flatMap { it.segments.orEmpty() }.let { base ->
            // Corrected by hand (« act »: kept at ×1, « sup »: sped up, « autoOff »: the automatic ones set aside).
            val act = SessionRenduPc.zonesSilence(p("act")).first; val sup = SessionRenduPc.zonesSilence(p("sup")).first
            if (act.isEmpty() && sup.isEmpty() && p("autoOff") != "1") base
            else SessionRenduPc.corrigeSegments(base, act, sup, p("autoOff") == "1", (p("rapide").toIntOrNull() ?: s.journalRapide).coerceIn(2, 100)) } else null
        return SessionRenduPc.Session(scenes, q.mode, q.v, q.titre, q.vignettes,
            ouverture = opt(p, "ouverture", s.journalOuverture), recap = opt(p, "recap", s.journalRecap) && morceau == null, transition = q.transition,
            zHors = q.zHors, zPassage = q.zPassage, autres = autres, tachesAutres = q.tachesAutres, son = avecSon, avant = q.avant, apres = q.apres,
            morceau = morceau, accelere = accelere, lecture = q.lecture, camera = if (vue == "globe") q.camera else "espace", bilan = q.bilan,
            // Where each pass's recordings are: heard there, sped up to ×4 at most (« Son accéléré »).
            sonAccelere = q.sonAccelere, enregistres = if (!avecSon) emptyList() else es.flatMap { e ->
                j.morceaux(e).map { m -> (m.origine + m.annonce)..(m.origine + m.dureeMs) } },
            // Held down to ×4 only where something is heard (the recordings' activity, a little around it): elsewhere the paces chosen.
            entendus = if (!avecSon || !q.sonAccelere) null else es.flatMap { e -> j.activite(e).map { (it.first - ENTENDU_AUTOUR_MS)..(it.last + ENTENDU_AUTOUR_MS) } },
            // The GENESIS voice messages: heard in real time at their moment.
            voix = if (!avecSon) emptyList() else es.flatMap { e -> voixDe(e).map { (t, d) -> (t - 1_000L)..(t + d + 2_000L) } } + SousTitresPc.plages(soustitres),
            // The picture or logo the user chose, over every frame (« logo » 1, its place, width and opacity).
            logo = LogoFilmPc.depuis(p, fichierLogo),
            // The free texts written over the film (« txt »: a JSON list).
            textes = TexteFilmPc.depuis(p("txt")),
            // The subtitles asked (« st » 1, « stMode »): the lines of these passes written down earlier; each one's span is heard in real time to be read.
            soustitres = soustitres, stStyle = SousTitresPc.style(p("stz")), stSurligne = p("epel") == "1",
            // The music under the film (« mus » 1: its level « musN » %, lowered under a voice unless « musDuck » 0) and the fade through black (« fondu » 1).
            musique = if (p("mus") != "1" || quoi != "video") null else {
                // A piece of the library (made here by AI: credited on the closing card unless refused), else the file chosen by hand.
                val ia = musiqueIa.morceau(p("musId"))
                val f = ia?.fichier ?: fichierMusique.takeIf { it.isFile }
                f?.let { MusiqueFilmPc.Reglage(it, ((p("musN").toFloatOrNull() ?: 25f) / 100f).coerceIn(0.02f, 1f), p("musDuck") != "0", if (ia != null && p("musCredit") != "0") t("pj_musia_credit") else null) }
            },
            // Where speech is (« musParole », on unless 0): the music full outside, lowered under it.
            parole = if (avecSon && quoi == "video" && p("mus") == "1" && p("musParole") != "0") zonesParole(es).takeIf { it.isNotEmpty() } else null,
            fondu = p("fondu") == "1" && quoi == "video",
            // The two markers (« marq »): the pass begins and ends where the user put them, the replay fast before and after.
            marqueurs = SessionRenduPc.marqueurs(p("marq")),
            // The radio's noise lowered (« att » 1, by « attN » %) where there is no voice nor data, with the sound asked.
            attenuation = if (p("att") == "1" && avecSon && quoi == "video") ((p("attN").toFloatOrNull() ?: 70f) / 100f).coerceIn(0f, 1f) else 0f,
            gardes = if (p("att") == "1" && avecSon && quoi == "video") gardesBruit(es) else emptyList(),
            // The zones drawn by hand (« sil »): cut, or kept whole; cut by the same amount (« attN »).
            silences = if (avecSon && quoi == "video") SessionRenduPc.zonesSilence(p("sil")).first else emptyList(),
            gardesMan = if (avecSon && quoi == "video") SessionRenduPc.zonesSilence(p("sil")).second else emptyList(),
            silQuantite = ((p("attN").toFloatOrNull() ?: 100f) / 100f).coerceIn(0f, 1f),
            // The animated opening with a mascot (« intro »: gamma, kepler or doppler; « introStyle »; « introS » 3, 6 or 10 s; « outro » 1).
            intro = if (quoi == "video") IntroFilmPc.reglage(p("intro"), p("introStyle"), p("introS"), p("outro") == "1", p("introBulle"), p("introTexte")) else null)
    }

    /**
     * The video's timeline for the page (« /chronologie »), from the same words as « /fabrique-session »: its frames a
     * second, the cards' frames before and after, each frame's real time (the first, then the steps), which pass and
     * what kind (« p » in a pass, « e » between two, « t » turning to the next), the paces' stretches, its length.
     */
    private fun chronologie(tous: List<JournalPassage.Entree>, p: (String) -> String): ReponseWeb {
        val q = SessionRenduPc.parametres(p)
        val de = p("de").toLongOrNull(); val a = p("a").toLongOrNull()
        val morceau = if (de != null && a != null && a > de) de..a else null
        val es = tous.filter { SessionRenduPc.touche(it, q.avant, q.apres, morceau) }
        if (es.isEmpty()) return json("{\"ok\":false,\"raison\":\"vide\"}")
        val session = sessionEditeur(es, q, "video", morceau, p)
        return json(SessionRenduPc.json(SessionRenduPc.chronologie(session), session))
    }

    /**
     * The passes' recordings over their windows, one after the other (a second of silence between two), as one
     * WAV at the first one's rate; a pass without a recording left out. Null when none has one.
     */
    private fun wavBoutABout(es: List<JournalPassage.Entree>, fenetres: List<LongRange>, travail: File, f: File): File? {
        val parts = es.indices.mapNotNull { i ->
            val m = j.morceaux(es[i]).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            fr.f4ioz.satcombo.domain.SonPassage.fabrique(m, fenetres[i].first, fenetres[i].last, travail, JournalPc.decodeur)?.let { it to fenetres[i].first }
        }
        if (parts.isEmpty()) return null
        try {
            val rate = parts[0].first.rate
            val sources = parts.mapIndexed { k, (sp, d0) ->
                val src = SessionRenduPc.auTaux(sp.source(d0, null, 0), sp.rate, rate)
                if (k == 0) src else SessionRenduPc.suite(fr.f4ioz.satcombo.domain.SourcePcm.de(ShortArray(rate)), src)
            }
            RenduPc.ecritWav(sources.reduce { x, y -> SessionRenduPc.suite(x, y) }, rate, f)
            return f
        } finally { parts.forEach { it.first.close() } }
    }

    /** The pass file of one pass; of several, theirs in one ZIP (each opened on its own by a phone or another SatMe-PC). */
    private fun paquets(es: List<JournalPassage.Entree>, avecContacts: Boolean, sortie: File, f: File, progres: (Float) -> Unit): File {
        if (es.size == 1) return paquet(es[0], avecContacts, sortie, progres)
        java.util.zip.ZipOutputStream(f.outputStream().buffered()).use { z ->
            es.forEachIndexed { i, e ->
                val un = paquet(e, avecContacts, sortie) { x -> progres((i + x) / es.size) }
                try {
                    z.putNextEntry(java.util.zip.ZipEntry(un.name)); un.inputStream().use { it.copyTo(z) }; z.closeEntry()
                } finally { un.delete() }
            }
        }
        return f
    }

    /**
     * The pass file, as the phone makes it ([JournalPaquet]): the pass, its
     * recordings (MP3, as the phone keeps them, with their .info and their
     * time), its SSTV pictures and their sidecars, its contacts when asked —
     * a phone or another SatMe-PC opens it.
     */
    private fun paquet(e: JournalPassage.Entree, avecContacts: Boolean, sortie: File, progres: (Float) -> Unit): File {
        val tmp = File(sortie, "paquet-" + System.nanoTime()).apply { mkdirs() }
        try {
            val fichiers = ArrayList<Pair<String, File>>()
            val ff = RenduPc.ffmpeg()
            val sons = j.morceaux(e).map { it.f }.distinct()
            sons.forEachIndexed { i, wav ->
                progres(0.8f * i / sons.size.coerceAtLeast(1))
                if (ff == null) return@forEachIndexed
                val mp3 = File(tmp, wav.name.substringBeforeLast('.') + ".mp3")
                val pr = ProcessBuilder(ff, "-y", "-loglevel", "error", "-i", wav.absolutePath, "-codec:a", "libmp3lame", "-q:a", "4", mp3.absolutePath)
                    .redirectErrorStream(true).start()
                pr.inputStream.readBytes(); pr.waitFor()
                if (mp3.isFile && mp3.length() > 0) {
                    // The phone places a recording by its file's time (its end) and its length.
                    mp3.setLastModified(wav.lastModified())
                    val info = File(tmp, mp3.name.substringBeforeLast('.') + ".info")
                    info.writeText("locator=" + s.manualLocator.trim() + "\nannonce=0\n"); info.setLastModified(wav.lastModified())
                    fichiers += "recordings" to mp3; fichiers += "recordings" to info
                }
            }
            val l = j.liens(e)
            for ((png, shot) in l.images) {
                fichiers += "sstv" to png
                File(png.parentFile, fr.f4ioz.satcombo.sstv.SstvMeta.sidecarName(png.name)).takeIf { it.isFile }?.let { fichiers += "sstv" to it }
            }
            progres(0.9f)
            val f = File(sortie, JournalPaquet.nom(e))
            f.outputStream().buffered().use { o -> JournalPaquet.emballe(o, e, fichiers, contacts = if (avecContacts) l.qsos else emptyList()) }
            return f
        } finally { tmp.deleteRecursively() }
    }

    /** What a picture, a GIF or a video shows, from the page's options (else the settings). */
    private fun scene(e: JournalPassage.Entree, moment: LongRange?, titre: String?, image: Boolean, p: (String) -> String): RenduPc.Scene {
        val l = j.liens(e)
        // Each SSTV picture as the pass chose it (as received by default), « corrigée » said only when asked.
        val montrees = runCatching { sstv.montrees(e) }.getOrDefault(emptyMap())
        val marques = sstv.marques(e, j.marques(l), montrees)
        val elements = e.options.elements.values.any { it.actif }
        // The globe (vue=globe, style=…): the page sends carte=0 with it.
        val globe = GlobeRenduPc.styleDemande(p("vue"), p("style"))
        return RenduPc.Scene(e, j.prevue(e), marques, s.callsign, flashS(),
            affSstv = opt(p, "sstv", affSstv()), affFiches = opt(p, "fiches", s.journalAffFiches),
            affSmetre = opt(p, "smetre", s.journalAffSmetre), affFreq = opt(p, "freq", s.journalAffFreq), affTx = opt(p, "tx", s.journalAffTx),
            ouverture = opt(p, "ouverture", s.journalOuverture) && !image, recap = opt(p, "recap", s.journalRecap) && moment == null && !image,
            fiches = j.fiches(l),
            segments = moment?.let { listOf(JournalPassage.Segment(it.first, it.last, 1)) }
                ?: if (!image && opt(p, "accelere", false)) segments(e, marques, p) else null,
            titreExtrait = titre?.trim()?.ifBlank { null },
            frequences = frequences(e, l), resolution = p("res").takeIf { it in setOf("XS", "M", "HD") } ?: s.journalVideoRes,
            surCarte = p("carte") == "1" && globe == null, sol = j.traceSol(e), qth = Maidenhead.centre(e.locator),
            surGlobe = globe != null, styleGlobe = globe ?: GlobeRenduPc.DEFAUT, optionsGlobe = GlobeRenduPc.options(p), police = LegendePc.police(p), fuseau = LegendePc.fuseau(p),
            etiquetteQth = if (opt(p, "locator", s.journalAffLocator)) listOf(s.callsign, e.locator).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null } else null,
            vueVue = run {
                val cx = p("mcx").toDoubleOrNull(); val cy = p("mcy").toDoubleOrNull(); val z = p("zc").toDoubleOrNull(); val cw = p("cw").toFloatOrNull()
                if (cx != null && cy != null && z != null && cw != null && cw > 0f) JournalPassage.VueCarte(cx, cy, z) to cw else null
            },
            cadreSstv = cadreSstv(p("cadreSstv")),
            // The FT8/FT4 panel as the page shows it (its words), else as kept with the pass.
            ft = j.ft.duPassage(e), affFt = JournalFt.Affichage.depuis(p, e.options.ft), ftMoi = s.callsign, ftQsos = l.qsos.map { it.callsign }.toSet(),
            paysage = p("format") == "paysage", vertical = p("format") == "telephone", cielEntier = p("format").isNotEmpty(),
            tuile = { z, x, y -> tuile(z, x, y)?.let { f -> runCatching { javax.imageio.ImageIO.read(f) }.getOrNull() } },
            options = e.options, donnees = if (elements) runCatching { sstv.donnees(e) }.getOrNull() else null,
            etiquettes = sstv.etiquettes(e, montrees), ssdv = ssdvVideo(e),
            ftc = if (p("ftc") == "1") StationsFt.presences(j.ft.duPassage(e), s.callsign, l.qsos.map { it.callsign }) { Maidenhead.centre(it) } else emptyList(),
            ftcMode = p("ftcMode").takeIf { it in setOf("indicatif", "locator", "les-deux") } ?: "indicatif",
            liaisons = if (p("lia") == "1" || p("tabFt") == "1") liaisons(e, l) else null, affLiens = p("lia") == "1", tableauFt = p("tabFt") == "1",
            casc = if (p("casc") == "1") j.morceaux(e).mapNotNull { m -> CascadeJournal.lignes(m.f)?.let { CascadeVideoPc.Piece(m.origine, it) } } else null,
            cascPlace = CascadeVideoPc.Place(p("cascX").toFloatOrNull() ?: 0.02f, p("cascY").toFloatOrNull() ?: 0.38f, p("cascL").toFloatOrNull() ?: 0.46f, p("cascH").toFloatOrNull() ?: 0.58f))
    }

    /** The SSTV picture's place sent with a request ("auto": by itself), else the one kept. */
    private fun cadreSstv(v: String): CadreSstv? = if (v.isBlank()) CadreSstv.lit(s.journalCadreSstv) else CadreSstv.lit(v)

    /** The shapes already worked out for the whole of a recording (kept in memory only: nothing is written beside the sound). */
    private val formes = object : LinkedHashMap<String, EnveloppeAudio.Resultat>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, EnveloppeAudio.Resultat>?) = size > 12
    }

    /** The recording's envelope over [deMs, aMs) in [cases] cases, as the audio explorer's answer, with the pass's markers. */
    private fun explorationAudio(e: JournalPassage.Entree, m: fr.f4ioz.satcombo.domain.SonPassage.Morceau, deMs: Long, aMs: Long, cases: Int): String {
        val nb = cases.coerceIn(100, 4000)
        val de = deMs.coerceIn(0L, m.dureeMs); val a = aMs.coerceIn(de + 1L, maxOf(m.dureeMs, de + 1L))
        val cle = "${m.f.path}|${m.f.length()}|${m.f.lastModified()}|$de|$a|$nb"
        val forme = synchronized(formes) { formes[cle] } ?: run {
            var mesure: EnveloppeAudio.Mesure? = null
            JournalPc.decodeur.decode(m.f) { pcm, n, rate -> (mesure ?: EnveloppeAudio.Mesure(rate, de, a, nb).also { mesure = it }).ajoute(pcm, n) }
            (mesure?.resultat() ?: EnveloppeAudio.Mesure(1000, 0, 1, nb).resultat()).also { synchronized(formes) { formes[cle] = it } }
        }
        return "{\"ok\":true,\"o\":${m.origine},\"du\":${m.dureeMs},\"de\":$de,\"a\":$a,${EnveloppeAudio.json(forme)},\"marques\":" +
            marquesAudio(e, m.origine, m.origine + m.dureeMs, m.f).joinToString(",", "[", "]") + "}"
    }

    /**
     * What is already known of the pass and falls inside [debut, fin) (absolute ms), as { k, de, a, l }: the pass's AOS, closest
     * point and LOS, the digital zones and the FT4/FT8 messages, the contacts, APRS frames, SSTV pictures and bookmarks, the
     * moments the station transmitted, and where a voice was heard.
     */
    private fun marquesAudio(e: JournalPassage.Entree, debut: Long, fin: Long, fichier: File? = null): List<String> {
        val l = ArrayList<Pair<Long, String>>()
        fun ajoute(k: String, de: Long, a: Long, texte: String) {
            if (a < debut || de > fin) return
            l += de to "{\"k\":\"$k\",\"de\":$de,\"a\":$a,\"l\":\"${js(texte.take(60))}\"}"
        }
        ajoute("aos", e.debutMs, e.debutMs, "AOS")
        e.points.maxByOrNull { it.el }?.takeIf { it.el > 0.0 }?.let { ajoute("tca", it.tMs, it.tMs, "TCA " + Math.round(it.el) + "°") }
        ajoute("los", e.finMs, e.finMs, "LOS")
        runCatching { j.marques(j.liens(e)) }.getOrDefault(emptyList()).forEach { mq ->
            ajoute(mq.type.name.lowercase(), mq.debutMs, maxOf(mq.finMs, mq.debutMs), mq.texte)
        }
        runCatching { j.zones(e) }.getOrDefault(emptyList()).forEach { z ->
            if (z.mode == "PHONIE") ajoute("phonie", z.debutMs, z.finMs, z.libelle) else ajoute("num", z.debutMs, z.finMs, z.libelle)
        }
        runCatching { j.ft.duPassage(e) }.getOrDefault(emptyList()).take(600).forEach { d ->
            ajoute("ft", d.tMs, d.tMs + 13_000L, d.mode + " " + (d.appelant ?: d.message))
        }
        e.emissions.forEach { ajoute("tx", it.deMs, it.aMs, "TX") }
        // Pulses of a picture where none was decoded: from the recording's pulses (looked for in the background once, at the lowest priority).
        if (fichier != null) runCatching { zonesEnreg?.zones(fichier) }.getOrNull().orEmpty().forEach { z ->
            ajoute("sperdu", debut + z.debutMs, debut + z.finMs, z.mode)
        }
        runCatching { zonesParole(listOf(e)) }.getOrDefault(emptyList()).forEach { ajoute("parole", it.first, it.last, "") }
        return l.sortedBy { it.first }.map { it.second }
    }

    private fun idsDe(p: (String) -> String) = p("ids").split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(150)
        .mapNotNull { j.passage(it) }.sortedBy { it.debutMs }

    /** Where a pass's subtitles are kept. */
    private fun fichierSt(e: JournalPassage.Entree) = SousTitresPc.fichier(File(dossier, "journal/soustitres"), e.id)

    /** The speech engine for the subtitles (set by Main: its own copy of « Phonie → texte »'s, at the lowest priority); null: none. */
    @Volatile var moteurSt: ((Double) -> MoteurPhonie)? = null
    /** What it is told ([traduire]: with the translation). */
    @Volatile var reglagesSt: (Boolean, Boolean) -> SousTitresPc.Reglages = { _, _ -> SousTitresPc.Reglages("", "") }
    private val stEnCours = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * The subtitles of the passes' recordings written down, one pass after another, kept ([fichierSt]); one job at a time
     * (the engine is heavy), seen through « /travail » (« trouves »: the lines written, -1 when it failed, « resultat »: why).
     */
    /**
     * The lines of the passes [es], each kept as written then; with [epel] their words heard put through the spelling's reading again
     * (the lines written before it existed get it too: nothing is written to the file).
     */
    private fun lisSousTitres(es: List<JournalPassage.Entree>, epel: Boolean): List<SousTitresPc.Replique> {
        val corrige = if (epel) reglagesSt(false, true).corrige else null
        return es.flatMap { e ->
            val lu = SousTitresPc.lit(fichierSt(e)) ?: return@flatMap emptyList()
            if (corrige == null) lu.repliques
            else lu.repliques.map { r -> SousTitresPc.Replique(r.deMs, r.aMs, runCatching { corrige(r.texte, lu.langue) }.getOrDefault(r.texte), r.traduction, r.confiance) }
        }.sortedBy { it.deMs }
    }

    private val tradStEnCours = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Why the last translation of the lines failed (moteur, langue, deja, echec); blank when it went well. */
    private val tradStErreur = java.util.concurrent.atomic.AtomicReference("")

    /**
     * The written lines of the passes [es] without a translation put into English ([de]: only the one beginning at that time), in the background,
     * by the subtitles' engine ([moteurSt]); each file is written again with them (kept: nothing translated twice). Answers at once:
     * `ok`, or `raison` (moteur, occupe, vide).
     */
    private fun traduisSousTitres(es: List<JournalPassage.Entree>, de: Long?): ReponseWeb {
        val fabrique = moteurSt ?: return json("{\"ok\":false,\"raison\":\"moteur\"}")
        val a = es.mapNotNull { e -> SousTitresPc.lit(fichierSt(e))?.let { e to it } }
            .filter { (_, l) -> l.repliques.any { (de == null || it.deMs == de) && it.texte.isNotBlank() && it.traduction.isBlank() } }
        if (a.isEmpty()) return json("{\"ok\":false,\"raison\":\"vide\"}")
        if (!tradStEnCours.compareAndSet(false, true)) return json("{\"ok\":false,\"raison\":\"occupe\"}")
        tradStErreur.set("")
        kotlin.concurrent.thread(name = "JournalWebPc-traduis-st", isDaemon = true) {
            var moteur: MoteurPhonie? = null
            try {
                for ((e, l) in a) {
                    val langue = l.langue.trim().lowercase().take(3).let { if (it.isEmpty() || it == "tou" || it == "aut") "fr" else it }
                    if (langue == "en") { tradStErreur.set("deja"); continue }
                    val idx = l.repliques.indices.filter { (de == null || l.repliques[it].deMs == de) && l.repliques[it].texte.isNotBlank() && l.repliques[it].traduction.isBlank() }
                    if (moteur == null) moteur = fabrique(0.5).also { it.demarre() }
                    val x = SousTitresPc.traduitLignes(moteur, -900_000L, idx.map { l.repliques[it].texte }, langue, "en")
                    if (x == null || x.any { it.isBlank() }) { tradStErreur.set("echec"); continue }
                    val neuf = l.repliques.toMutableList()
                    idx.forEachIndexed { k, i -> val r = neuf[i]; neuf[i] = SousTitresPc.Replique(r.deMs, r.aMs, r.texte, x[k].trim(), r.confiance) }
                    fichierSt(e).writeText(SousTitresPc.json(neuf, l.cible.ifBlank { "en" }, l.langue), Charsets.UTF_8)
                }
            } catch (x: Throwable) { tradStErreur.set("moteur")
            } finally { runCatching { moteur?.arrete() }; tradStEnCours.set(false) }
        }
        return json("{\"ok\":true}")
    }

    private fun prepareSousTitres(es: List<JournalPassage.Entree>, traduire: Boolean, epel: Boolean, sens: Double, net: Boolean = true, langueP: String = ""): ReponseWeb {
        val fabrique = moteurSt ?: return json("{\"ok\":false,\"raison\":\"moteur\"}")
        if (es.isEmpty()) return json("{\"ok\":false,\"raison\":\"vide\"}")
        if (!stEnCours.compareAndSet(false, true)) return json("{\"ok\":false,\"raison\":\"occupe\"}")
        val (n, t) = travail()
        kotlin.concurrent.thread(name = "JournalWebPc-soustitres", isDaemon = true) {
            var moteur: MoteurPhonie? = null
            try {
                val avec = es.filter { j.morceaux(it).isNotEmpty() }
                if (avec.isEmpty()) throw IllegalStateException("aucun enregistrement de ces passages")
                moteur = fabrique(sens).also { it.demarre() }
                val base = reglagesSt(traduire, epel)
                val sortie = File(dossier, "tmp").apply { mkdirs() }
                var total = 0
                avec.forEachIndexed { i, e ->
                    val m = j.morceaux(e)
                    val d0 = m.minOf { it.origine }; val a0 = m.maxOf { it.origine + it.dureeMs }
                    val sp = fr.f4ioz.satcombo.domain.SonPassage.fabrique(m, d0, a0, sortie, JournalPc.decodeur) ?: return@forEachIndexed
                    try {
                        val r = SousTitresPc.reglagesPassage(base, e.catnum, net, langueP, sens)
                        val l = SousTitresPc.ecrit(sp.source(d0, null, 0), sp.rate, d0, moteur, r, progres = { x -> t.progres = (i + x) / avec.size }, dureeMs = a0 - d0)
                        fichierSt(e).also { it.parentFile.mkdirs() }.writeText(SousTitresPc.json(l, r.cible, r.langue), Charsets.UTF_8)
                        total += l.size
                    } finally { sp.close() }
                }
                t.trouves = total
            } catch (x: Exception) {
                System.err.println("journal : sous-titres : $x")
                t.trouves = -1; t.resultat = "{\"erreur\":\"${js((x.message ?: x.toString()).take(300))}\"}"
            } finally {
                runCatching { moteur?.arrete() }
                stEnCours.set(false); t.progres = 1f; t.fini = true
            }
        }
        return json("{\"ok\":true,\"travail\":\"$n\",\"passages\":${es.size}}")
    }

    /** The optional music engine (ACE-Step): its script as set (« pc_musique_script ») or beside SatMe's data; never in the demo. */
    val musiqueIa = MusiqueGenereePc(File(dossier, "journal/musique"),
        { station.stockage.getString("pc_musique_script", null)?.trim()?.takeIf { it.isNotEmpty() }?.let { File(it) } ?: File(dossier, "musique/genere.sh") },
        { occupeMusique() })

    /** Why a piece cannot be made now: a pass under way or within 10 minutes (the followed one and the next), in the script's own words. */
    private fun occupeMusique(): String? {
        val maintenant = System.currentTimeMillis(); val e = station.etat.value
        return (listOfNotNull(e.passage) + e.passagesSuivi).firstOrNull { it.aosEpochMs - MusiqueGenereePc.MARGE_MS <= maintenant && maintenant <= it.losEpochMs + 60_000L }
            ?.let { "Refus : passage de ${it.satName} dans ${maxOf(0L, (it.aosEpochMs - maintenant) / 60_000L)} min (ou en cours)." }
    }

    private fun musiqueIaEtat(): String {
        val o = org.json.JSONObject().put("dispo", musiqueIa.disponible())
        o.put("styles", org.json.JSONArray(MusiqueGenereePc.STYLES.map { it.id })).put("durees", org.json.JSONArray(MusiqueGenereePc.DUREES))
        o.put("bibliotheque", org.json.JSONArray(musiqueIa.bibliotheque().map { it.json() }))
        musiqueIa.travail?.let { w -> o.put("travail", org.json.JSONObject().put("etat", w.etat).put("message", w.message).put("style", w.style).put("progres", musiqueIa.progres().toDouble()).put("id", w.id)) }
        return o.toString()
    }

    /**
     * Where the sound of the passes is worth keeping whole (real time, ms): where the recordings show activity, the digital zones and
     * voices, the pictures, contacts and packets, the GENESIS voices and the subtitles' lines, each a second around; merged.
     */
    private fun gardesBruit(es: List<JournalPassage.Entree>): List<LongRange> {
        val l = ArrayList<LongRange>()
        for (e in es) {
            runCatching { l += j.activite(e) }
            runCatching { l += j.zones(e).map { it.debutMs..it.finMs } }
            runCatching { l += j.marques(j.liens(e)).filter { it.type != JournalPassage.TypeMarque.SIGNET }.map { it.debutMs..it.finMs } }
            runCatching { l += voixDe(e).map { (t, d) -> t..(t + d) } }
            runCatching { l += SousTitresPc.lit(fichierSt(e))?.repliques.orEmpty().map { it.deMs..it.aMs } }
        }
        val tri = l.map { (it.first - 1_000L)..(it.last + 1_000L) }.sortedBy { it.first }
        val out = ArrayList<LongRange>()
        for (r in tri) { val d = out.lastOrNull(); if (d != null && r.first <= d.last) out[out.size - 1] = d.first..maxOf(d.last, r.last) else out += r }
        return out
    }

    /** Where speech is in the passes (real time, ms): the subtitles' lines and voice messages, else the voice zones; merged. */
    private fun zonesParole(es: List<JournalPassage.Entree>): List<LongRange> {
        val rep = ArrayList<LongRange>(); val voix = ArrayList<LongRange>(); val ph = ArrayList<LongRange>()
        for (e in es) {
            runCatching { rep += SousTitresPc.lit(fichierSt(e))?.repliques.orEmpty().map { it.deMs..it.aMs } }
            runCatching { voix += voixDe(e).map { (t, d) -> t..(t + d) } }
            runCatching { ph += j.zones(e).filter { it.mode == "PHONIE" }.map { it.debutMs..it.finMs } }
        }
        val z = MusiqueFilmPc.zonesParole(rep, voix, ph)
        if (z.isNotEmpty()) return z
        // Nothing written down: the sound itself (a voice's syllables, not the energy).
        return MusiqueFilmPc.zonesParole(es.flatMap { runCatching { j.paroleSignal(it) }.getOrDefault(emptyList()) }, emptyList(), emptyList())
    }

    /** The music chosen for the films (the user's own file, as it was). */
    private val fichierMusique get() = File(dossier, "journal/musique-film.dat")

    /** The picture or logo chosen for the films, kept as a PNG in the data folder. */
    private val fichierLogo get() = File(dossier, "journal/logo-film.png")

    /** Told of each video made by the editor (« Réglages › Envoyer vers un site web »). */
    @Volatile var videoFaite: (File) -> Unit = {}
    /**
     * A pass's FT8/FT4 messages put in « Publication web »'s queue (`ft8-passage`, [SitePc.Genre.FT8]): null when
     * queued, else why not (set by Main; without a site, it says so).
     */
    @Volatile var publieFt: (String) -> String? = { "« Publication web » n’est pas en place" }
    /** Whether a pass's FT8/FT4 can go to the site now (the module on, the site ready, not « Jamais »), for the page's button. */
    @Volatile var siteFtPret: () -> Boolean = { false }

    /** The zones for the page: start, end (UTC ms), mode (FT4, FT8, NUM, PHONIE), label, bursts (a voice: seconds), low and high Hz. */
    private fun zonesJson(l: List<fr.f4ioz.satcombo.domain.ZonesNumeriques.Zone>): String = org.json.JSONArray(l.map { z ->
        org.json.JSONObject().put("de", z.debutMs).put("a", z.finMs).put("m", z.mode).put("l", z.libelle).put("n", z.salves)
            .put("bas", z.basHz.toInt()).put("haut", z.hautHz.toInt())
    }).toString()

    /** A zone's messages for the page: slot (« t »), mode, dB, dt, Hz, message (« x »), who calls (« de »). */
    private fun decodesJson(l: List<JournalFt.Decode>): String = org.json.JSONArray(l.map { d ->
        org.json.JSONObject().put("t", d.tMs).put("m", d.mode).put("db", d.db).put("dt", d.dt).put("hz", d.hz).put("x", d.message)
            .also { o -> d.appelant?.let { o.put("de", it) } }
    }).toString()

    /** What a zone is read in: FT8 first when it says FT8, else FT4 first, both always (a zone's label is a guess). */
    private fun modesZone(z: fr.f4ioz.satcombo.domain.ZonesNumeriques.Zone) =
        if (z.mode == fr.f4ioz.satcombo.domain.ZonesNumeriques.FT8) listOf("FT8", "FT4") else listOf("FT4", "FT8")

    private val client by lazy { okhttp3.OkHttpClient() }

    /** An OpenStreetMap tile, kept a month on disk, fetched with SatMe's user agent. */
    fun tuile(z: Int, x: Int, y: Int): File? {
        if (z !in 0..16) return null
        val n = 1 shl z
        if (y !in 0 until n) return null
        val xw = ((x % n) + n) % n
        val f = File(dossier, "tuiles/$z/$xw/$y.png")
        if (f.isFile && System.currentTimeMillis() - f.lastModified() < 30L * 86_400_000L) return f
        return runCatching {
            val req = okhttp3.Request.Builder().url("https://tile.openstreetmap.org/$z/$xw/$y.png")
                .header("User-Agent", fr.f4ioz.satcombo.data.AgentHttp.USER_AGENT).build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val b = r.body?.bytes() ?: return@use null
                f.parentFile?.mkdirs()
                val tmp = File(f.parentFile, f.name + ".part"); tmp.writeBytes(b); tmp.renameTo(f)
                f
            }
        }.getOrNull() ?: f.takeIf { it.isFile }
    }
}
