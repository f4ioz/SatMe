/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cw.DecodeurCw
import fr.f4ioz.satcombo.domain.DecodeursMultiples
import fr.f4ioz.satcombo.domain.DecodeursMultiples.Decodeur
import fr.f4ioz.satcombo.domain.TraficQo100
import fr.f4ioz.satcombo.domain.TypeEmissionQo100
import fr.f4ioz.satcombo.plateforme.Stockage
import fr.f4ioz.satcombo.sdr.CanauxSecondaires
import fr.f4ioz.satcombo.sdr.Dsp
import fr.f4ioz.satcombo.sdr.ModeCanal
import fr.f4ioz.satcombo.telemesure.BlocP3
import fr.f4ioz.satcombo.telemesure.DecodeurTelemesure
import org.json.JSONArray
import org.json.JSONObject

/**
 * « Décodeurs multiples » in the QO-100 cockpit: up to four channels taken
 * from the receiver's IQ besides the main one, each with its decoder. Off by
 * default: then nothing here runs and the single decoder of the cockpit is
 * fed by the main receiver as before.
 *
 * - **FT8/FT4, CW, PSK31 and RTTY** get a decoder of their own per channel
 *   (PSK31 and RTTY write stamped lines; RTTY takes the dock's settings).
 * - **SSTV and voice to text** have one engine each (one picture, one helper
 *   process): a channel holding one feeds it in place of the main receiver.
 * - **Balise BPSK**: the middle beacon's telemetry, decoded per channel
 *   (one at most); the cockpit's « Balise » panel shows its frames.
 * - **« Écouter »** on a channel: its sound replaces the main one (speaker,
 *   browsers, Son tab); the others stay silent.
 *
 * Receive only: nothing here transmits.
 */
class CanauxPc(
    private val stockage: Stockage,
    private val sstv: SstvPc? = null,
    private val phonie: PhoniePc? = null,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    /** The option, off by default. */
    var actif: Boolean
        get() = stockage.getBoolean(CLE_ON, false)
        set(v) { stockage.edit().putBoolean(CLE_ON, v).apply(); if (!v) synchronized(this) { postes.values.forEach { it.ferme() }; postes.clear() } }

    @Volatile var liste: List<DecodeursMultiples.Canal> = DecodeursMultiples.lit(stockage.getString(CLE_LISTE, "[]"))
        private set

    /** The RTTY settings (speed, shift, sense), the dock's. */
    @Volatile var reglagesRtty: () -> fr.f4ioz.satcombo.clavier.DecodeurRtty.Reglages = { fr.f4ioz.satcombo.clavier.DecodeurRtty.Reglages() }

    /** My callsign, for the FT8 decoders (what a QSO lets them expect). */
    @Volatile var indicatif: () -> String = { "" }

    /** A decoder turned on when a channel needs it (the SSTV decoder, voice to text when installed). */
    @Volatile var allume: (Decodeur) -> Unit = { d ->
        if (d == Decodeur.SSTV) sstv?.let { if (!it.actif) it.actif = true }
        if (d == Decodeur.PHONIE) phonie?.let { p -> if (!p.actif && runCatching { p.install.python(p.python) != null }.getOrDefault(false)) p.actif = true }
    }

    /** Each beacon frame decoded, for the local log (set by [TelemesurePc]). */
    @Volatile var auTrame: (DecodeurTelemesure.Trame) -> Unit = {}

    /** The signal processing, run by the receiver's thread. */
    val dsp = CanauxSecondaires()

    /** What one channel has decoded. */
    private inner class Poste(val canal: DecodeursMultiples.Canal) {
        val ft8: Ft8Pc? = if (canal.decodeur == Decodeur.FT8 || canal.decodeur == Decodeur.FT4)
            Ft8Pc(horloge).also { f ->
                f.indicatif = indicatif()
                f.demarre(canal.decodeur.nom)
                f.auDecode = { l -> l.firstOrNull()?.let { note(it.texte, l.size) } }
            } else null
        var cw: DecodeurCw? = null
        var psk: fr.f4ioz.satcombo.clavier.DecodeurPsk31? = null
        var rtty: fr.f4ioz.satcombo.clavier.DecodeurRtty? = null
        val journal: fr.f4ioz.satcombo.clavier.JournalClavier? =
            if (canal.decodeur == Decodeur.PSK31 || canal.decodeur == Decodeur.RTTY) fr.f4ioz.satcombo.clavier.JournalClavier(horloge) else null
        private fun texte(s: String) {
            journal?.ajoute(s)
            if (s.isNotBlank()) { dernierMs = horloge(); decodes++ }
            dernier = journal?.fin(60).orEmpty()
        }
        val balise: DecodeurTelemesure? = if (canal.decodeur == Decodeur.BALISE)
            DecodeurTelemesure(DecodeurTelemesure.Profil.QO100, Dsp.AUDIO_RATE, horloge = horloge) { t ->
                if (t.valide) note(BlocP3.texte(t.donnees).firstOrNull().orEmpty().take(60))
                runCatching { auTrame(t) }
            } else null
        val texteCw = StringBuilder()
        @Volatile var dernier = ""
        @Volatile var dernierMs = 0L
        @Volatile var decodes = 0

        fun note(t: String, n: Int = 1) { dernier = t; dernierMs = horloge(); decodes += n }

        fun ecoute(pcm: ShortArray, n: Int) {
            when (canal.decodeur) {
                Decodeur.FT8, Decodeur.FT4 -> ft8?.ecoute(pcm, n, Dsp.AUDIO_RATE)
                Decodeur.CW -> {
                    val d = cw ?: DecodeurCw(Dsp.AUDIO_RATE, { s ->
                        synchronized(texteCw) {
                            if (s == " " && (texteCw.isEmpty() || texteCw.last() == ' ')) return@synchronized
                            texteCw.append(s)
                            if (texteCw.length > 300) texteCw.delete(0, texteCw.length - 300)
                            if (s != " ") { dernierMs = horloge(); decodes++ }
                            dernier = texteCw.toString().takeLast(60).trim()
                        }
                    }).also { cw = it }
                    d.ecoute(pcm, n)
                }
                Decodeur.PSK31 -> (psk ?: fr.f4ioz.satcombo.clavier.DecodeurPsk31(Dsp.AUDIO_RATE, { texte(it) },
                    DecodeursMultiples.AUDIO_PSK31_HZ.toDouble()).also { psk = it }).ecoute(pcm, n)
                Decodeur.RTTY -> {
                    val d = rtty ?: fr.f4ioz.satcombo.clavier.DecodeurRtty(Dsp.AUDIO_RATE, { texte(it) },
                        DecodeursMultiples.AUDIO_RTTY_HZ.toDouble(), reglagesRtty()).also { rtty = it }
                    val r = reglagesRtty()
                    if (d.reglages != r.borne()) d.reglages = r
                    d.ecoute(pcm, n)
                }
                Decodeur.SSTV -> sstv?.ecouteSdr(pcm, n, Dsp.AUDIO_RATE)
                Decodeur.PHONIE -> phonie?.ecouteSdr(pcm, n, Dsp.AUDIO_RATE, null)
                Decodeur.BALISE -> balise?.traite(pcm, n)
                Decodeur.AUCUN -> {}
            }
        }

        fun ferme() { ft8?.ferme() }
    }

    private val postes = HashMap<Int, Poste>()

    // ------------------------------------------------------------ the receiver's side (its thread)

    /** Channels to run for a block, given the panorama's axis at the PLL (null: off, or not on QO-100). */
    fun cibles(axe: Pair<Double, Double>?): List<CanauxSecondaires.Cible> {
        if (axe == null || !actif) return emptyList()
        val sens = if (axe.second < 0) -1 else 1
        return liste.map { CanauxSecondaires.Cible(it.id, DecodeursMultiples.decalage(it.cadranHz, axe.first, sens), it.mode) }
    }

    private var ecouteBuf = ShortArray(0)
    private var ecouteN = 0

    /** A channel's audio for this block ([Dsp.AUDIO_RATE]). */
    fun recoit(id: Int, pcm: ShortArray, n: Int) {
        val c = liste.firstOrNull { it.id == id } ?: return
        val p = synchronized(this) { postes[id] ?: Poste(c).also { postes[id] = it } }
        runCatching { p.ecoute(pcm, n) }
        if (c.ecoute) {
            if (ecouteBuf.size < ecouteN + n) ecouteBuf = ecouteBuf.copyOf(ecouteN + n)
            System.arraycopy(pcm, 0, ecouteBuf, ecouteN, n); ecouteN += n
        }
    }

    /**
     * After the block: the sound of the channel heard instead of the main one
     * (its buffer, its count), or null when none is. Taken once.
     */
    fun prendEcoute(): Pair<ShortArray, Int>? {
        if (ecouteN == 0) return null
        val r = ecouteBuf to ecouteN
        ecouteN = 0
        return r
    }

    /** The beacon channel's dial and decoder, or null when there is none (or the option is off). */
    fun balise(): Pair<DecodeursMultiples.Canal, DecodeurTelemesure?>? {
        val c = liste.firstOrNull { it.decodeur == Decodeur.BALISE }?.takeIf { actif } ?: return null
        return c to synchronized(this) { postes[c.id]?.balise }
    }

    /** True while a channel feeds the SSTV decoder: the main receiver then does not. */
    /** The slot of the FT8 (15 s) or FT4 (7.5 s) channels, null with none: FT8's last second is FT4's too. */
    fun creneauMs(): Long? = when {
        !actif -> null
        liste.any { it.decodeur == Decodeur.FT8 } -> 15_000L
        liste.any { it.decodeur == Decodeur.FT4 } -> 7_500L
        else -> null
    }

    fun tientSstv(): Boolean = actif && liste.any { it.decodeur == Decodeur.SSTV }
    /** True while a channel feeds voice to text: the main receiver then does not. */
    fun tientPhonie(): Boolean = actif && liste.any { it.decodeur == Decodeur.PHONIE }
    /** True while a channel replaces the main sound. */
    fun tientSon(): Boolean = actif && liste.any { it.ecoute }
    /** The dial of the voice channel (for the transcript's frequency), or null. */
    fun cadranPhonie(): Long? = liste.firstOrNull { it.decodeur == Decodeur.PHONIE }?.cadranHz?.takeIf { actif && tourne }

    /** Set by the receiver each block: the channels run now (the receiver on QO-100, the option on, some channel). */
    @Volatile var tourne = false

    /** The SSTV channel's dial, or null. */
    fun cadranSstv(): Long? = liste.firstOrNull { it.decodeur == Decodeur.SSTV }?.cadranHz

    /** The SSTV automatic tuning moves the SSTV channel's dial by [hz]; its decoder keeps the picture under way. */
    fun decaleSstv(hz: Int) {
        val c = liste.firstOrNull { it.decodeur == Decodeur.SSTV } ?: return
        liste = liste.map { if (it.id == c.id) it.copy(cadranHz = it.cadranHz + hz) else it }
        stockage.edit().putString(CLE_LISTE, DecodeursMultiples.json(liste).toString()).apply()
    }

    // ------------------------------------------------------------ load, and « Décoder tout le transpondeur »

    @Volatile private var nsCumul = 0L
    @Volatile private var brutCumul = 0L
    /** Share of one core the channels took on the receiver's thread, over the last ~5 s (null: not measured yet). */
    @Volatile var charge: Double? = null
        private set

    /** From the receiver's thread: [ns] spent on the channels for [nBrut] raw samples. */
    fun noteCharge(ns: Long, nBrut: Int) {
        nsCumul += ns; brutCumul += nBrut
        val dureeNs = brutCumul * 1e9 / Dsp.RTL_RATE
        if (dureeNs >= 5e9) { charge = nsCumul / dureeNs; nsCumul = 0; brutCumul = 0 }
    }

    /** « Décoder tout le transpondeur »: SatMe places channels on what the waterfall shows. Off by default. */
    var tout: Boolean
        get() = stockage.getBoolean(CLE_TOUT, false)
        set(v) {
            stockage.edit().putBoolean(CLE_TOUT, v).apply()
            if (v) { if (!actif) actif = true }
            else synchronized(this) { if (autos.isNotEmpty()) { val l = liste.filter { it.id !in autos }; autos = emptySet(); garde(l) } }
        }

    /** The channels SatMe placed (the others were set by hand and stay). */
    @Volatile var autos: Set<Int> = (stockage.getString(CLE_AUTOS, "") ?: "").split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
        private set(v) { field = v; stockage.edit().putString(CLE_AUTOS, v.sorted().joinToString(",")).apply() }
    private val vuDansPlan = HashMap<Int, Long>()
    @Volatile private var dernierPlan = 0L
    @Volatile var plafond = DecodeursMultiples.plafondAuto(Runtime.getRuntime().availableProcessors(), null, 0)
        private set
    @Volatile private var plafondBaisseMs = 0L

    /** The cores this machine has (the tests set another). */
    @Volatile var coeurs: () -> Int = { Runtime.getRuntime().availableProcessors() }

    /**
     * The waterfall's signals (where the receiver hears them) turned into
     * channels, every [PLAN_MS] at most; a channel that left the plan stays
     * [RETENU_MS] (a CW station between two overs). Nothing when the option is off.
     */
    fun ajusteAuto(vus: List<DecodeursMultiples.Vu>, phonieActive: Boolean) {
        if (!tout) return
        val t = horloge()
        if (t - dernierPlan < PLAN_MS) return
        dernierPlan = t
        synchronized(this) {
            val avant = autos
            val p = DecodeursMultiples.plafondAuto(coeurs(), charge, avant.size)
            // Lowered: held a while, or it would climb back at once.
            if (p < plafond) { plafond = p; plafondBaisseMs = t }
            else if (p > plafond && t - plafondBaisseMs > REMONTE_MS) plafond = p
            val plan = DecodeursMultiples.planAuto(vus, plafond, phonieActive)
            for (c in liste) if (c.id in avant && plan.any { it.first == c.decodeur && kotlin.math.abs(it.second - c.cadranHz) < 150 }) vuDansPlan[c.id] = t
            val retenus = avant.filter { t - (vuDansPlan[it] ?: t) < RETENU_MS }.toSet()
            var (l, ids) = DecodeursMultiples.appliqueAuto(liste, avant, plan, retenus)
            // Over the ceiling (lowered by the load): the oldest automatic ones not in the plan go first.
            while (ids.size > plafond) {
                val k = ids.minByOrNull { vuDansPlan[it] ?: 0L } ?: break
                l = l.filter { it.id != k }; ids = ids - k
            }
            ids.forEach { if (it !in vuDansPlan) vuDansPlan[it] = t }
            vuDansPlan.keys.retainAll(ids)
            if (ids != autos) autos = ids
            if (l != liste) garde(l)
        }
    }

    /**
     * What the channels decoded lately, each at the centre of what it heard
     * (sky Hz, the receiver's frame): FT8/FT4 lines at their tones, CW,
     * PSK31 and RTTY text at their note, the voice channel's last over.
     */
    fun decodes(): List<TypeEmissionQo100.Decode> {
        if (!actif) return emptyList()
        val t = horloge()
        val out = ArrayList<TypeEmissionQo100.Decode>()
        for (c in liste) {
            val p = synchronized(this) { postes[c.id] } ?: continue
            when (c.decodeur) {
                Decodeur.FT8, Decodeur.FT4 -> p.ft8?.entendus?.asSequence()?.takeWhile { t - it.tranche < 60_000L }?.forEach { e ->
                    val g = if (c.decodeur == Decodeur.FT4) TypeEmissionQo100.Genre.FT4 else TypeEmissionQo100.Genre.FT8
                    // The base tone plus half the 8 × 6.25 Hz (FT4: 4 × 20.8 Hz) span.
                    out += TypeEmissionQo100.Decode(c.cadranHz + e.frequenceHz + (if (g == TypeEmissionQo100.Genre.FT4) 41 else 22), g, e.texte, e.tranche, e.appelant)
                }
                Decodeur.CW -> if (p.dernier.isNotBlank()) out += TypeEmissionQo100.Decode(c.cadranHz + TraficQo100.NOTE_CW_HZ, TypeEmissionQo100.Genre.CW, p.dernier, p.dernierMs)
                Decodeur.PSK31 -> if (p.dernier.isNotBlank()) out += TypeEmissionQo100.Decode(c.cadranHz + (p.psk?.frequenceHz?.let { Math.round(it) } ?: DecodeursMultiples.AUDIO_PSK31_HZ),
                    TypeEmissionQo100.Genre.PSK, p.dernier, p.dernierMs)
                Decodeur.RTTY -> if (p.dernier.isNotBlank()) out += TypeEmissionQo100.Decode(c.cadranHz + (p.rtty?.frequenceHz?.let { Math.round(it) } ?: DecodeursMultiples.AUDIO_RTTY_HZ),
                    TypeEmissionQo100.Genre.RTTY, p.dernier, p.dernierMs)
                Decodeur.PHONIE -> phonie?.takeIf { it.actif }?.derniere()?.takeIf { it.freqHz == c.cadranHz }?.let { b ->
                    out += TypeEmissionQo100.Decode(c.cadranHz + 1_500, TypeEmissionQo100.Genre.PHONIE, b.texte, b.t, null, b.langue, b.probaLangue)
                }
                else -> {}
            }
        }
        return out
    }

    // ------------------------------------------------------------ the page's side

    private fun garde(l: List<DecodeursMultiples.Canal>) {
        liste = l
        stockage.edit().putString(CLE_LISTE, DecodeursMultiples.json(l).toString()).apply()
        synchronized(this) {
            val ids = l.associateBy { it.id }
            postes.entries.removeIf { (k, p) -> (ids[k]?.let { it.decodeur != p.canal.decodeur || it.cadranHz != p.canal.cadranHz || it.mode != p.canal.mode } ?: true).also { if (it) p.ferme() } }
        }
        l.forEach { allume(it.decodeur) }
    }

    /**
     * The page's gestures (`/api/canaux/…`): option, ajoute (hz = the
     * signal's centre, classe the classifier's, decodeur), retire, ecoute,
     * regle, prereglage (nom, cw and blu: the signals seen), vide.
     */
    fun action(chemin: String, q: Map<String, String>): JSONObject {
        val ok = JSONObject().put("ok", true)
        when (chemin.removePrefix("/api/canaux").trim('/')) {
            "option" -> { if (q["on"] != "1") tout = false; actif = q["on"] == "1" }
            "tout" -> tout = q["on"] == "1"
            "ajoute" -> {
                val hz = q["hz"]?.toLongOrNull() ?: return erreur("fréquence manquante")
                val classe = q["classe"]?.takeIf { it.isNotBlank() }
                val d = Decodeur.de(q["decodeur"]) ?: DecodeursMultiples.decodeurDe(classe)
                val cadran = q["cadran"]?.toLongOrNull() ?: DecodeursMultiples.cadranPour(d, hz, classe)
                val mode = q["mode"]?.let { m -> runCatching { ModeCanal.valueOf(m) }.getOrNull() } ?: d.mode
                val r = DecodeursMultiples.ajoute(liste, cadran, d, mode)
                r.erreur?.let { return erreur(it) }
                if (!actif) actif = true
                garde(r.liste)
                return ok.put("id", r.id)
            }
            "retire" -> garde(DecodeursMultiples.retire(liste, q["id"]?.toIntOrNull() ?: 0))
            "ecoute" -> garde(DecodeursMultiples.ecoute(liste, q["id"]?.toIntOrNull() ?: 0, q["on"] == "1"))
            "regle" -> {
                val r = DecodeursMultiples.regle(liste, q["id"]?.toIntOrNull() ?: 0, Decodeur.de(q["decodeur"]),
                    q["mode"]?.let { m -> runCatching { ModeCanal.valueOf(m) }.getOrNull() }, q["hz"]?.toLongOrNull())
                r.erreur?.let { return erreur(it) }
                garde(r.liste)
            }
            "prereglage" -> {
                val l = DecodeursMultiples.prereglage(q["nom"].orEmpty(), q["cw"]?.toLongOrNull(), q["blu"]?.toLongOrNull(),
                    q["ecoute"]?.toLongOrNull() ?: 0L) ?: return erreur("préréglage inconnu")
                if (!actif) actif = true
                garde(l)
            }
            "vide" -> { tout = false; garde(emptyList()) }
            else -> return erreur("geste inconnu")
        }
        return ok
    }

    private fun erreur(m: String) = JSONObject().put("ok", false).put("erreur", m)

    /** The option, the channels with their level and last decode, the presets. */
    fun json(): JSONObject {
        val etats = dsp.etats()
        val l = liste
        val a = JSONArray()
        for (c in l) {
            val e = etats[c.id]
            val p = synchronized(this) { postes[c.id] }
            val o = JSONObject().put("id", c.id).put("auto", c.id in autos).put("hz", c.cadranHz).put("decodeur", c.decodeur.cle).put("nom", c.decodeur.nom)
                .put("mode", c.mode.name).put("ecoute", c.ecoute).put("couleur", c.decodeur.couleur)
                .put("niveau", e?.let { Math.round(it.niveauDb * 10) / 10.0 } ?: JSONObject.NULL)
                .put("crete", e?.let { Math.round(it.crete * 100) / 100.0 } ?: 0.0)
                .put("horsBande", e?.horsBande ?: false).put("loin", e?.parLeLoin ?: false)
                .put("actifRx", e != null)
            when (c.decodeur) {
                Decodeur.SSTV -> if (sstv?.actif != true) o.put("info", "décodage SSTV coupé (onglet SSTV)") else sstv.etat.value.let { s ->
                    o.put("dernier", if (s.mode.isNotEmpty()) s.mode + " · " + s.lignes + "/" + s.hauteur + " lignes" else if (s.derniere.isNotEmpty()) "dernière image : " + s.derniere else "")
                }
                Decodeur.PHONIE -> if (phonie?.actif != true) o.put("info", "Phonie → texte coupé ou non installé (Réglages)") else phonie.derniere()?.takeIf { it.freqHz == c.cadranHz }?.let { b -> o.put("dernier", b.texte.take(120)).put("dernierMs", b.t) }
                else -> if (p != null) o.put("dernier", p.dernier).put("dernierMs", p.dernierMs).put("decodes", p.decodes)
            }
            p?.journal?.let { j -> o.put("lignes", j.json(40, indicatif())) }
            p?.psk?.let { d -> o.put("ouvert", d.ouvert).put("qualite", Math.round(d.qualite * 100)).put("audio", Math.round(d.frequenceHz)) }
            p?.rtty?.let { d -> o.put("ouvert", d.ouvert).put("qualite", Math.round(d.qualite * 100)).put("audio", Math.round(d.frequenceHz)) }
            p?.ft8?.let { f -> o.put("lignes", JSONArray(f.entendus.take(6).map { e2 -> JSONObject().put("t", e2.tranche).put("texte", e2.texte).put("db", e2.rapportDb).put("hz", e2.frequenceHz) })) }
            a.put(o)
        }
        return JSONObject().put("option", actif).put("max", DecodeursMultiples.MAX).put("canaux", a)
            .put("tout", tout).put("plafond", plafond).put("coeurs", coeurs())
            .put("charge", charge?.let { Math.round(it * 1000) / 10.0 } ?: JSONObject.NULL)
            .put("portee", CANAL_PORTEE_HZ)
            .put("prereglages", JSONArray(DecodeursMultiples.PREREGLAGES.map { (k, v) -> JSONObject().put("cle", k).put("nom", v) }))
            .put("decodeurs", JSONArray(Decodeur.entries.map { JSONObject().put("cle", it.cle).put("nom", it.nom).put("couleur", it.couleur).put("mode", it.mode.name) }))
    }

    companion object {
        const val CLE_ON = "pc_canaux"
        const val CLE_LISTE = "pc_canaux_liste"
        const val CLE_TOUT = "pc_canaux_tout"
        const val CLE_AUTOS = "pc_canaux_autos"
        /** The automatic plan, made again at most this often. */
        const val PLAN_MS = 15_000L
        /** A channel out of the plan stays this long. */
        const val RETENU_MS = 90_000L
        /** A ceiling lowered by the load climbs back after this. */
        const val REMONTE_MS = 300_000L
        /** How far from the PLL a channel is heard (Hz): the page shades what lies beyond. */
        val CANAL_PORTEE_HZ = fr.f4ioz.satcombo.sdr.CanalSecondaire.PORTEE_HZ.toLong()
    }
}
