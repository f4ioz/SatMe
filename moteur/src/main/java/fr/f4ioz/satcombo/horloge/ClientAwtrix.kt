/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.horloge

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * A display clock running AWTRIX 3 (Ulanzi TC001, 32×8 pixels), driven over its HTTP API: **display only** — custom apps, notifications
 * (never with a sound), the three colour indicators. Never a setting, a reboot, an update or a sound: those endpoints are not here.
 *
 * Common to SatMe-PC and TellusMe; no dependency on `pc`. The client is synchronous and clocked from outside: a caller's own
 * thread calls [tic] every few hundred milliseconds ([tic] may wait up to the transport's timeout, so never on a main loop).
 */

/** An address the clock may have: a private IPv4 (192.168.x.x, 10.x.x.x, 172.16–31.x.x, loopback) or a « .local » name. */
object AdresseAwtrix {
    fun valide(hote: String): Boolean {
        var h = hote.trim().lowercase()
        // An optional « :port » (the clock listens on 80; a test server does not).
        if (h.count { it == ':' } == 1) {
            val port = h.substringAfter(':').toIntOrNull() ?: return false
            if (port !in 1..65535) return false
            h = h.substringBefore(':')
        }
        if (h.isEmpty() || h.length > 80 || h.any { it.isWhitespace() || it == '/' || it == '@' || it == '?' || it == '#' || it == ':' }) return false
        if (h == "localhost") return true
        if (h.endsWith(".local")) return h.length > 6 && h.dropLast(6).all { it.isLetterOrDigit() || it == '-' || it == '.' || it == '_' }
        val p = h.split('.')
        if (p.size != 4 || p.any { it.isEmpty() || it.length > 3 || !it.all(Char::isDigit) || it.toInt() > 255 }) return false
        val a = p[0].toInt(); val b = p[1].toInt()
        return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
    }

    /** The base address (`http://host[:port]`) of a valid host. */
    fun base(hote: String): String = "http://" + hote.trim()
}

/** What may be shown. */
sealed class ContenuHorloge

/** A custom app of the loop: [vie] seconds without an update and it disappears (the clock never keeps a stale line). */
data class AppHorloge(val nom: String, val texte: String, val couleur: Int? = null, val icone: String? = null, val duree: Int = 5, val vie: Int = 30,
                      /** 0–100: a thin bar under the text (the pass from AOS to LOS, the seconds of the minute). */ val progression: Int? = null,
                      /** The drawing instead of a text (the `draw` array of the API, as JSON): the date app. */ val dessin: String? = null,
                      /** Text in a gradient between two colours. */ val degrade: Pair<Int, Int>? = null,
                      /** Every letter in another colour of the spectrum. */ val arcEnCiel: Boolean = false,
                      /** Scroll speed, % of the clock's own (100: not sent). */ val vitesse: Int = 100,
                      /** A drawing that changes every few seconds (the fixed pass page): sent again after [ClientAwtrix.ECART_RAPIDE_MS] instead of [ClientAwtrix.ECART_APP_MS]. */ val rapide: Boolean = false) : ContenuHorloge() {
    init { require(nom.matches(Regex("[A-Za-z0-9_]{1,32}"))) { "nom d'application : lettres, chiffres, _" } }

    fun json(): String {
        val o = JSONObject()
        if (dessin != null) o.put("draw", JSONArray(dessin)) else o.put("text", texte.take(MAX_TEXTE))
        couleur?.let { o.put("color", ClientAwtrix.hex(it)) }
        icone?.let { o.put("icon", it) }
        if (dessin == null) { if (arcEnCiel) o.put("rainbow", true) else degrade?.let { o.put("gradient", JSONArray(listOf(ClientAwtrix.hex(it.first), ClientAwtrix.hex(it.second)))) } }
        if (vitesse != 100) o.put("scrollSpeed", vitesse.coerceIn(20, 300))
        o.put("duration", duree.coerceIn(1, 60))
        if (vie > 0) o.put("lifetime", vie)
        progression?.let { o.put("progress", it.coerceIn(0, 100)); couleur?.let { c -> o.put("progressC", ClientAwtrix.hex(c)) }; o.put("progressBC", "#1A2A40") }
        return o.toString()
    }

    companion object { const val MAX_TEXTE = 80 }
}

/** A one-time message over the loop, for [duree] seconds, silent. */
data class Notification(val texte: String, val couleur: Int? = null, val icone: String? = null, val duree: Int = 5,
                        /** The text blinks (AWTRIX `blinkText`, ms), null: steady. */ val clignoteMs: Int? = null,
                        /** Scroll speed, % of the clock's own (100: not sent). */ val vitesse: Int = 100) : ContenuHorloge() {
    fun json(): String {
        val o = JSONObject().put("text", texte.take(AppHorloge.MAX_TEXTE))
        couleur?.let { o.put("color", ClientAwtrix.hex(it)) }
        icone?.let { o.put("icon", it) }
        clignoteMs?.let { o.put("blinkText", it.coerceIn(100, 2000)) }
        if (vitesse != 100) o.put("scrollSpeed", vitesse.coerceIn(20, 300))
        o.put("duration", duree.coerceIn(1, 30)).put("stack", true).put("wakeup", false)
        return o.toString()
    }
}

/** One of the three small indicators (1 upper right, 2 right, 3 lower right): [couleur] null switches it off. */
data class Indicateur(val n: Int, val couleur: Int?, val clignoteMs: Int? = null) : ContenuHorloge() {
    init { require(n in 1..3) }

    fun json(): String {
        if (couleur == null) return JSONObject().put("color", "0").toString()
        val o = JSONObject().put("color", JSONArray(listOf((couleur shr 16) and 0xFF, (couleur shr 8) and 0xFF, couleur and 0xFF)))
        clignoteMs?.let { o.put("blink", it.coerceIn(100, 5000)) }
        return o.toString()
    }
}

/** Takes an app off the loop. */
data class RetireApp(val nom: String) : ContenuHorloge()

/** How a request reaches the clock: the HTTP status, or an exception (unreachable, timeout). */
interface TransportAwtrix {
    fun post(url: String, corps: String): Int
    fun get(url: String): String?
    /** A file put in the clock's flash (its web file manager: `POST /edit`, a multipart form): the HTTP status. */
    fun envoieFichier(url: String, chemin: String, octets: ByteArray): Int = throw UnsupportedOperationException("pas de dépôt de fichier")
}

/** The real transport: OkHttp, short timeouts. */
class TransportHttpAwtrix(private val delaiMs: Long = 2_000L) : TransportAwtrix {
    private val client = OkHttpClient.Builder().callTimeout(delaiMs, TimeUnit.MILLISECONDS).connectTimeout(delaiMs, TimeUnit.MILLISECONDS)
        .readTimeout(delaiMs, TimeUnit.MILLISECONDS).retryOnConnectionFailure(false).build()
    private val json = "application/json; charset=utf-8".toMediaType()

    override fun post(url: String, corps: String): Int =
        client.newCall(Request.Builder().url(url).post(corps.toRequestBody(json)).build()).execute().use { it.code }

    override fun get(url: String): String? =
        client.newCall(Request.Builder().url(url).get().build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }

    /**
     * The multipart form written by hand: OkHttp's builder adds a `Content-Length` header to the file part, and the clock's file manager then
     * keeps a stray CR LF at the head of the file (a GIF that no longer starts with « GIF8 » crashes the clock when it plays it).
     */
    override fun envoieFichier(url: String, chemin: String, octets: ByteArray): Int {
        val limite = "SatMe" + java.lang.Long.toHexString(System.nanoTime())
        val tete = "--$limite\r\nContent-Disposition: form-data; name=\"data\"; filename=\"$chemin\"\r\nContent-Type: application/octet-stream\r\n\r\n"
        val corps = tete.toByteArray(Charsets.ISO_8859_1) + octets + "\r\n--$limite--\r\n".toByteArray(Charsets.ISO_8859_1)
        return client.newCall(Request.Builder().url(url).post(corps.toRequestBody("multipart/form-data; boundary=$limite".toMediaType())).build()).execute().use { it.code }
    }
}

class ClientAwtrix(
    private val transport: TransportAwtrix,
    private val adresse: () -> String,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    /** The state, for the page: [joignable] null before any try. */
    data class Etat(val joignable: Boolean?, val depuisMs: Long, val envoyes: Int, val erreur: String, val enAttente: Int)

    private class Voulu(val url: String, val corps: String, val vie: Int, val garde: Boolean, val ecartMs: Long = ECART_APP_MS)
    private class Envoye(val corps: String, val t: Long)

    private val verrou = Any()
    private val voulus = LinkedHashMap<String, Voulu>()
    private val dernier = HashMap<String, Envoye>()
    private val notifs = ArrayDeque<Notification>()
    private var dernierEnvoiMs = 0L
    private var prochainEssaiMs = 0L
    private var delaiRepriseMs = DELAI_MIN_MS
    private var joignable: Boolean? = null
    private var depuisMs = 0L
    private var envoyes = 0
    private var erreur = ""

    // -------------------------------------------------------------- what is wanted

    /** The app as it should be now (the last one wins; nothing is sent twice for the same text, but kept alive). */
    fun app(a: AppHorloge) = synchronized(verrou) { voulus["app:" + a.nom] = Voulu("/api/custom?name=" + a.nom, a.json(), a.vie, true, if (a.rapide) ECART_RAPIDE_MS else ECART_APP_MS) }

    fun retire(nom: String) = synchronized(verrou) { voulus["app:$nom"] = Voulu("/api/custom?name=$nom", "", 0, false) }

    fun indicateur(i: Indicateur) = synchronized(verrou) { voulus["ind:" + i.n] = Voulu("/api/indicator" + i.n, i.json(), 0, true) }

    /** A one-time message: kept in a short queue (the oldest are dropped past [NOTIFS_MAX]). */
    fun notifie(n: Notification) = synchronized(verrou) { notifs.addLast(n); while (notifs.size > NOTIFS_MAX) notifs.removeFirst() }

    /** Everything this program put on the clock is to be taken off (the module was switched off): apps off, indicators out. */
    fun nettoie() = synchronized(verrou) {
        notifs.clear()
        for ((k, v) in voulus.entries.toList()) {
            if (k.startsWith("app:") && v.garde) voulus[k] = Voulu(v.url, "", 0, false)
            if (k.startsWith("ind:") && v.corps != Indicateur(k.substring(4).toInt(), null).json()) voulus[k] = Voulu(v.url, Indicateur(k.substring(4).toInt(), null).json(), 0, false)
        }
    }

    /** True when something is still to be sent (a clean-up in progress, notifications waiting). */
    fun occupe(): Boolean = synchronized(verrou) { notifs.isNotEmpty() || voulus.any { (k, v) -> !v.garde && dernier.containsKey(k) } }

    /** A one-off silent message, now, not queued: the test button. Returns null when shown, else why not. */
    fun teste(texte: String = "SatMe", duree: Int = 3): String? {
        val h = adresse()
        if (!AdresseAwtrix.valide(h)) return "adresse refusée : une adresse du réseau local (192.168.x.x, 10.x.x.x, 172.16–31.x.x ou un nom .local)"
        return try {
            val code = transport.post(AdresseAwtrix.base(h) + "/api/notify", Notification(texte, 0x3FE0C8, null, duree).json())
            if (code in 200..299) null else "l'horloge a répondu $code"
        } catch (e: Exception) { "injoignable : " + (e.message ?: e.javaClass.simpleName) }
    }

    /** The clock's firmware version (GET /api/stats), null when it does not say. */
    fun version(): String? {
        val h = adresse(); if (!AdresseAwtrix.valide(h)) return null
        return runCatching { JSONObject(transport.get(AdresseAwtrix.base(h) + "/api/stats").orEmpty()).optString("version").ifEmpty { null } }.getOrNull()
    }

    // -------------------------------------------------------------- sending

    /**
     * Sends at most one request, if one is due: at most one a second in all, an app's change at least [ECART_APP_MS] after its last send,
     * an unchanged app again at the half of its life (the clock drops it when it is not fed), an indicator when it changes. Unreachable:
     * the wait doubles from 5 s to 60 s, and everything is sent again once it answers. Returns true when a request was made.
     */
    fun tic(): Boolean {
        val h = adresse()
        if (!AdresseAwtrix.valide(h)) { synchronized(verrou) { erreur = if (h.isBlank()) "pas d'adresse" else "adresse refusée (réseau local seulement)" }; return false }
        val t = horloge()
        val choix: Triple<String?, String, String>? = synchronized(verrou) {
            if (t < prochainEssaiMs || t - dernierEnvoiMs < ECART_MIN_MS) return@synchronized null
            if (notifs.isNotEmpty()) return@synchronized Triple(null, "/api/notify", notifs.first().json())
            for ((k, v) in voulus) {
                val e = dernier[k]
                if (!v.garde) { if (e != null) return@synchronized Triple(k, v.url, v.corps) else continue }
                // An indicator never lit stays as it is (not our business to put it out).
                if (e == null && k.startsWith("ind:") && v.corps == EXTINCTION) continue
                val change = e == null || e.corps != v.corps
                val ecart = if (k.startsWith("app:")) v.ecartMs else 0L
                val du = (change && (e == null || t - e.t >= ecart)) || (!change && v.vie > 0 && t - e.t >= v.vie * 500L)
                if (du) return@synchronized Triple(k, v.url, v.corps)
            }
            null
        }
        if (choix == null) return false
        val (cle, chemin, corps) = choix
        require(!ReglagesAwtrix.interdit(chemin)) { "chemin interdit : $chemin" }
        synchronized(verrou) { dernierEnvoiMs = t }
        return try {
            val code = transport.post(AdresseAwtrix.base(h) + chemin, corps)
            synchronized(verrou) {
                if (code !in 200..299) throw java.io.IOException("réponse $code")
                if (joignable != true) dernier.clear()
                joignable = true; depuisMs = t; erreur = ""; delaiRepriseMs = DELAI_MIN_MS; envoyes++
                if (cle == null) notifs.removeFirstOrNull()
                else if (voulus[cle]?.garde == false) { voulus.remove(cle); dernier.remove(cle) }
                else dernier[cle] = Envoye(corps, t)
            }
            true
        } catch (e: Exception) {
            synchronized(verrou) {
                if (joignable != false) depuisMs = t
                joignable = false; erreur = e.message ?: e.javaClass.simpleName
                prochainEssaiMs = t + delaiRepriseMs; delaiRepriseMs = (delaiRepriseMs * 2).coerceAtMost(DELAI_MAX_MS)
            }
            true
        }
    }

    fun etat(): Etat = synchronized(verrou) { Etat(joignable, depuisMs, envoyes, erreur, notifs.size + voulus.size) }

    /** « connectée », « injoignable depuis 2 min », « pas encore essayée ». */
    fun texteEtat(t: Long = horloge()): String = synchronized(verrou) {
        when (joignable) {
            true -> "connectée"
            false -> "injoignable depuis " + duree(t - depuisMs) + (if (erreur.isNotBlank()) " (" + erreur.take(60) + ")" else "")
            null -> if (erreur.isNotBlank()) erreur else "pas encore essayée"
        }
    }

    private fun duree(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s < 90) "$s s" else if (s < 5400) "${s / 60} min" else "${s / 3600} h" }

    companion object {
        const val ECART_MIN_MS = 1_000L
        const val ECART_APP_MS = 5_000L
        const val ECART_RAPIDE_MS = 2_000L
        const val DELAI_MIN_MS = 5_000L
        const val DELAI_MAX_MS = 60_000L
        const val NOTIFS_MAX = 5
        private val EXTINCTION = Indicateur(1, null).json()

        fun hex(rgb: Int) = String.format("#%06X", rgb and 0xFFFFFF)
    }
}
