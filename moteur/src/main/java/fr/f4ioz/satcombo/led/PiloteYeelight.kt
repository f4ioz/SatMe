/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.led

import org.json.JSONArray
import org.json.JSONObject

/**
 * A Yeelight light strip driven over the LAN (« Yeelight WiFi Light Inter-Operation Specification »: TCP 55443, one JSON line per command).
 * Display only: it lights a lamp, nothing here touches the radio. The strip is a single colour for its whole length.
 *
 * Pure logic (no socket): the network is behind [CanalYeelight]. The driver keeps what the effects want ([demande], the last one wins),
 * sends it at no more than one command a second (the lamp's own limit is about 60 a minute outside its music mode), saves the state the
 * strip was in before the first effect and puts it back when the last effect ends or the interface is switched off.
 */
interface CanalYeelight {
    /** Sends [ligne] (a command, without its line end) and returns the reply carrying [id]; throws when the link is broken. */
    fun requete(ligne: String, id: Int): JSONObject
    fun ferme()
}

/** One step of a colour flow: [dureeMs] to go to [rgb] at [lum] % (the lamp fades during the step). */
data class Pas(val dureeMs: Int, val rgb: Int, val lum: Int)

/** What the lamp must show. */
sealed class Consigne {
    /** A fixed colour. */
    data class Fixe(val rgb: Int, val lum: Int) : Consigne()
    /** A colour flow of [compte] state changes (0: until another order), the lamp staying on the last one. */
    data class Sequence(val pas: List<Pas>, val compte: Int) : Consigne() {
        val dureeMs: Long get() = if (compte <= 0 || pas.isEmpty()) Long.MAX_VALUE else (0 until compte).sumOf { pas[it % pas.size].dureeMs.toLong() }
    }
}

/** The lamp as the `get_prop` command reads it. */
data class EtatBande(val allumee: Boolean, val lum: Int, val rgb: Int, val ct: Int, val modeBlanc: Boolean) {
    fun texte(): String = if (!allumee) "éteinte" else "allumée, $lum %, " + (if (modeBlanc) Yeelight.nomBlanc(ct) else Yeelight.nomCouleur(rgb))
}

object Yeelight {
    const val PORT = 55443
    const val ECART_MS = 1_000L

    fun commande(id: Int, methode: String, params: List<Any>): String = JSONObject().put("id", id).put("method", methode).put("params", JSONArray(params)).toString()

    /** `start_cf` parameters: the flow as « duration,mode,value,brightness » steps (mode 1 = RGB). The lamp keeps its last colour at the end (action 1). */
    fun parametresFlux(s: Consigne.Sequence): List<Any> =
        listOf(s.compte, 1, s.pas.joinToString(",") { "${it.dureeMs.coerceAtLeast(50)},1,${it.rgb and 0xFFFFFF},${it.lum.coerceIn(1, 100)}" })

    /** The orders that put [c] on the lamp: a single `set_scene` (it also switches the lamp on), or a `start_cf`. */
    fun commandes(c: Consigne): List<Pair<String, List<Any>>> = when (c) {
        is Consigne.Fixe -> listOf("set_scene" to listOf("color", c.rgb and 0xFFFFFF, c.lum.coerceIn(1, 100)))
        is Consigne.Sequence -> listOf("set_power" to listOf("on", "smooth", 200), "start_cf" to parametresFlux(c))
    }

    /** The orders that put the saved state back. */
    fun retour(e: EtatBande): List<Pair<String, List<Any>>> = when {
        !e.allumee -> listOf("set_power" to listOf("off", "smooth", 500))
        e.modeBlanc -> listOf("set_scene" to listOf("ct", e.ct.coerceIn(1700, 6500), e.lum.coerceIn(1, 100)))
        else -> listOf("set_scene" to listOf("color", e.rgb and 0xFFFFFF, e.lum.coerceIn(1, 100)))
    }

    val PROPRIETES = listOf("power", "bright", "rgb", "ct", "color_mode", "hue", "sat")

    /** Reads a `get_prop` reply (the values come as strings, in the order asked). */
    fun lisEtat(reponse: JSONObject): EtatBande? {
        val r = reponse.optJSONArray("result") ?: return null
        if (r.length() < 5) return null
        val lum = r.optString(1).toIntOrNull() ?: return null
        return EtatBande(r.optString(0) == "on", lum.coerceIn(1, 100), r.optString(2).toIntOrNull() ?: 0xFFFFFF, r.optString(3).toIntOrNull() ?: 4000, r.optString(4) == "2")
    }

    fun nomCouleur(rgb: Int): String {
        val r = (rgb shr 16 and 255) / 255.0; val g = (rgb shr 8 and 255) / 255.0; val b = (rgb and 255) / 255.0
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val d = mx - mn
        if (mx < 0.08) return "noir"
        if (d < 0.12) return "blanc"
        var h = when (mx) { r -> 60 * (((g - b) / d) % 6); g -> 60 * ((b - r) / d + 2); else -> 60 * ((r - g) / d + 4) }
        if (h < 0) h += 360
        return when {
            h < 15 || h >= 345 -> "rouge"; h < 45 -> "orange"; h < 70 -> "jaune"; h < 160 -> "vert"; h < 200 -> "cyan"
            h < 255 -> "bleu"; h < 290 -> "violet"; else -> "rose"
        }
    }

    fun nomBlanc(ct: Int) = when { ct < 3000 -> "blanc chaud"; ct < 4800 -> "blanc neutre"; else -> "blanc froid" }

    /** HSV (hue 0–360, saturation and value 0–1) to a 0xRRGGBB integer. */
    fun hsv(h: Double, s: Double, v: Double): Int {
        val hh = ((h % 360) + 360) % 360 / 60; val c = v * s; val x = c * (1 - Math.abs(hh % 2 - 1)); val m = v - c
        val (r, g, b) = when (hh.toInt()) { 0 -> Triple(c, x, 0.0); 1 -> Triple(x, c, 0.0); 2 -> Triple(0.0, c, x); 3 -> Triple(0.0, x, c); 4 -> Triple(x, 0.0, c); else -> Triple(c, 0.0, x) }
        fun p(f: Double) = Math.round((f + m) * 255).toInt().coerceIn(0, 255)
        return p(r) shl 16 or (p(g) shl 8) or p(b)
    }

    /** One answer of the lamps to the SSDP search (`M-SEARCH`, search target `wifi_bulb`): where it listens. */
    data class Trouvee(val adresse: String, val modele: String, val nom: String)

    const val RECHERCHE_SSDP = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1982\r\nMAN: \"ssdp:discover\"\r\nST: wifi_bulb\r\n\r\n"

    fun analyseSsdp(texte: String): Trouvee? {
        val champs = texte.lines().mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()
        val lieu = champs["location"]?.removePrefix("yeelight://")?.takeIf { champs["location"]!!.startsWith("yeelight://") } ?: return null
        if (!fr.f4ioz.satcombo.horloge.AdresseAwtrix.valide(lieu)) return null
        return Trouvee(lieu, champs["model"].orEmpty(), champs["name"].orEmpty())
    }
}

/** The driver. Called from one thread only ([tic]); [demande] and the read-outs may be used from any. */
class PiloteYeelight(
    private val fabrique: () -> CanalYeelight?,
    private val horloge: () -> Long = System::currentTimeMillis,
    private val ecartMs: Long = Yeelight.ECART_MS,
) {
    @Volatile private var voulu: Consigne? = null
    @Volatile private var lectureDemandee = false
    private var canal: CanalYeelight? = null
    private var applique: Consigne? = null
    private var appliqueMs = 0L
    private var avant: EtatBande? = null
    private var file: ArrayDeque<Pair<String, List<Any>>> = ArrayDeque()
    private var fileCible: Any? = null
    private var dernierEnvoiMs = Long.MIN_VALUE / 2
    private var pauseJusqueMs = 0L
    private var dernierEtatMs = Long.MIN_VALUE / 2
    private var id = 0

    /** Each command sent, for the tests and the page's diagnosis (kept short). */
    @Volatile var envoyees = 0; private set
    @Volatile var etatLu: EtatBande? = null; private set
    @Volatile var joignable: Boolean? = null; private set
    @Volatile var erreur: String = ""; private set
    val aSauvegarde: Boolean get() = avant != null
    /** What the lamp has taken and when (every order of it sent), for the effects that last a given time. */
    fun appliquee(): Pair<Consigne, Long>? = applique?.let { it to appliqueMs }

    /** What the lamp must show now; null: the lamp must be as it was before any effect. The last order wins. */
    fun demande(c: Consigne?) { voulu = c }
    fun demandeLecture() { lectureDemandee = true }

    /** One look. [surveille]: read the lamp's state now and then, even without an effect. */
    fun tic(surveille: Boolean) {
        val t = horloge()
        if (t < pauseJusqueMs) return
        val v = voulu
        if (v != null) { versLaConsigne(v, t); return }
        if (avant != null || applique != null) { versLeRetour(t); return }
        file.clear(); fileCible = null
        if (lectureDemandee || (surveille && t - dernierEtatMs >= 15_000L)) { if (lis(t)) lectureDemandee = false }
        else if (!surveille) ferme()
    }

    private fun versLaConsigne(v: Consigne, t: Long) {
        if (v == applique && file.isEmpty()) return
        if (t - dernierEnvoiMs < ecartMs) return
        if (avant == null) { if (lis(t)) avant = etatLu; return }
        if (fileCible != v) {
            fileCible = v; file.clear()
            // A colour flow still running (an endless pulse, a flash not over) is stopped before another colour is set.
            if (applique is Consigne.Sequence && t - appliqueMs < (applique as Consigne.Sequence).dureeMs.coerceAtMost(Long.MAX_VALUE / 2) + 500) file.addLast("stop_cf" to emptyList())
            file.addAll(Yeelight.commandes(v))
        }
        if (envoieProchaine(t) && file.isEmpty()) { applique = v; appliqueMs = t }
    }

    private fun versLeRetour(t: Long) {
        if (t - dernierEnvoiMs < ecartMs) return
        val a = avant
        if (a == null) { applique = null; return }
        if (fileCible != a) {
            fileCible = a; file.clear()
            val s = applique
            if (s is Consigne.Sequence && t - appliqueMs < s.dureeMs.coerceAtMost(Long.MAX_VALUE / 2) + 500) file.addLast("stop_cf" to emptyList())
            file.addAll(Yeelight.retour(a))
        }
        if (envoieProchaine(t) && file.isEmpty()) { avant = null; applique = null; fileCible = null }
    }

    /** Sends the head of the queue; true when it was taken. */
    private fun envoieProchaine(t: Long): Boolean {
        val (m, p) = file.firstOrNull() ?: return true
        val rep = ordre(t, m, p) ?: return false
        if (rep.has("error")) {
            erreur = rep.optJSONObject("error")?.optString("message").orEmpty()
            if (erreur.contains("quota", true)) { pauseJusqueMs = t + 5_000L; return false }
        } else erreur = ""
        file.removeFirst()
        return true
    }

    /** Reads the lamp. True when it answered. */
    private fun lis(t: Long): Boolean {
        if (t - dernierEnvoiMs < ecartMs) return false
        val rep = ordre(t, "get_prop", Yeelight.PROPRIETES) ?: return false
        dernierEtatMs = t
        etatLu = Yeelight.lisEtat(rep)
        return etatLu != null
    }

    /** One command now (the caller has checked the pace). Null when the link failed; it is opened again at the next try. */
    private fun ordre(t: Long, methode: String, params: List<Any>): JSONObject? {
        val c = canal ?: fabrique()?.also { canal = it }
        if (c == null) { joignable = false; pauseJusqueMs = t + 3_000L; return null }
        dernierEnvoiMs = t
        return try {
            val r = c.requete(Yeelight.commande(++id, methode, params), id)
            envoyees++; joignable = true; r
        } catch (e: Exception) {
            joignable = false; erreur = e.message ?: e.javaClass.simpleName
            ferme(); applique = null; file.clear(); fileCible = null; pauseJusqueMs = t + 3_000L; null
        }
    }

    private fun ferme() { runCatching { canal?.ferme() }; canal = null }

    /** The program stops: the saved state is put back at once, whatever the pace (a few commands at most). */
    fun arrete() {
        voulu = null
        val a = avant
        if (a != null) {
            runCatching {
                val c = canal ?: fabrique()
                if (c != null) {
                    canal = c
                    if (applique is Consigne.Sequence) c.requete(Yeelight.commande(++id, "stop_cf", emptyList()), id)
                    for ((m, p) in Yeelight.retour(a)) c.requete(Yeelight.commande(++id, m, p), id)
                    avant = null; applique = null
                }
            }
        }
        ferme()
    }

    /** What the page says. */
    fun texteEtat(): String = when (joignable) {
        null -> "pas encore lue"
        false -> "ne répond pas" + (if (erreur.isNotBlank()) " ($erreur)" else "")
        else -> "répond" + (etatLu?.let { " : " + it.texte() } ?: "")
    }
}
