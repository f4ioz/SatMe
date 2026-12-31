/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.horloge.AdresseAwtrix
import fr.f4ioz.satcombo.led.CanalYeelight
import fr.f4ioz.satcombo.led.ContexteLed
import fr.f4ioz.satcombo.led.EffetsLed
import fr.f4ioz.satcombo.led.OptionsLed
import fr.f4ioz.satcombo.led.PiloteYeelight
import fr.f4ioz.satcombo.led.Yeelight
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** The TCP link to a Yeelight lamp (port 55443 unless the address says another): one command, its reply; the lamp's own notifications are skipped. */
class CanalYeelightTcp(hote: String, port: Int) : CanalYeelight {
    private val socket = Socket().apply { connect(InetSocketAddress(hote, port), 1_500); soTimeout = 2_000; tcpNoDelay = true }
    private val lecteur = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))

    override fun requete(ligne: String, id: Int): JSONObject {
        socket.getOutputStream().apply { write((ligne + "\r\n").toByteArray(Charsets.UTF_8)); flush() }
        val limite = System.currentTimeMillis() + 4_000L
        while (System.currentTimeMillis() < limite) {
            val l = try { lecteur.readLine() } catch (e: SocketTimeoutException) { throw IOException("pas de réponse") } ?: throw IOException("liaison fermée")
            val o = runCatching { JSONObject(l) }.getOrNull() ?: continue
            if (o.optInt("id", -1) == id) return o
        }
        throw IOException("pas de réponse")
    }

    override fun ferme() { runCatching { socket.close() } }

    companion object {
        /** « host » or « host:port »; null when the address is not a local one. */
        fun ouvre(adresse: String): CanalYeelightTcp? {
            if (!AdresseAwtrix.valide(adresse)) return null
            val hote = adresse.trim().substringBefore(':'); val port = adresse.trim().substringAfter(':', "").toIntOrNull() ?: Yeelight.PORT
            return try { CanalYeelightTcp(hote, port) } catch (e: Exception) { null }
        }
    }
}

/** The search for the lamps on the network (SSDP). Never run by itself: only on a click of the operator, and not in the demonstration. */
object DecouverteYeelight {
    fun cherche(cible: InetSocketAddress = InetSocketAddress("239.255.255.250", 1982), delaiMs: Int = 2_500): List<Yeelight.Trouvee> {
        val trouvees = LinkedHashMap<String, Yeelight.Trouvee>()
        DatagramSocket().use { s ->
            s.soTimeout = 300
            val m = Yeelight.RECHERCHE_SSDP.toByteArray(Charsets.US_ASCII)
            s.send(DatagramPacket(m, m.size, cible))
            val fin = System.currentTimeMillis() + delaiMs
            val tampon = ByteArray(2048)
            while (System.currentTimeMillis() < fin) {
                val p = DatagramPacket(tampon, tampon.size)
                try { s.receive(p) } catch (e: SocketTimeoutException) { continue }
                Yeelight.analyseSsdp(String(p.data, 0, p.length, Charsets.UTF_8))?.let { trouvees.putIfAbsent(it.adresse, it) }
            }
        }
        return trouvees.values.toList()
    }
}

/**
 * A Yeelight light strip as the station's mood light, set in Réglages › Interfaces. Off until the operator ticks « Activer », and each effect
 * has its own box (all unticked). Display only: it reads the station and lights a lamp; it is never in the way of a transmission (its own
 * thread, nothing waits for it). The strip's state is saved before the first effect and put back after the last one.
 */
class BandeYeelightPc(
    private val stockage: Stockage,
    private val contexte: () -> ContexteLed,
    private val enDemo: () -> Boolean = { false },
    private val ouvre: (String) -> CanalYeelight? = { CanalYeelightTcp.ouvre(it) },
    private val horloge: () -> Long = System::currentTimeMillis,
    private val recherche: () -> List<Yeelight.Trouvee> = { DecouverteYeelight.cherche() },
) {
    var actif: Boolean
        get() = stockage.getBoolean(CLE_ACTIF, false)
        set(v) { stockage.edit().putBoolean(CLE_ACTIF, v).apply() }
    var adresse: String
        get() = stockage.getString(CLE_ADRESSE, "") ?: ""
        set(v) { stockage.edit().putString(CLE_ADRESSE, v.trim()).apply() }

    private val effets = EffetsLed()
    private val pilote = PiloteYeelight({ ouvre(adresse) }, horloge, memoire = object : fr.f4ioz.satcombo.led.MemoirePose {
        override fun lis() = stockage.getString(CLE_POSE, null)
        override fun ecris(v: String?) { stockage.edit().putString(CLE_POSE, v).apply() }
    })
    @Volatile private var recherchee = ""

    private fun cle(nom: String) = "pc_led_opt_$nom"
    fun options(): OptionsLed = OptionsLed(
        emission = stockage.getBoolean(cle("emission"), false), passage = stockage.getBoolean(cle("passage"), false),
        compte = stockage.getBoolean(cle("compte"), false), appel = stockage.getBoolean(cle("appel"), false), nouveau = stockage.getBoolean(cle("nouveau"), false),
        lumMax = stockage.getInt("pc_led_lummax", 60).coerceIn(1, 100),
    )

    private fun utilisable() = !enDemo() && AdresseAwtrix.valide(adresse)

    /** The loop: a look every quarter second, at most one order a second to the lamp. Its own thread, never the station's. */
    fun demarreBoucle() {
        kotlin.concurrent.thread(isDaemon = true, name = "satme-led") { while (true) { runCatching { tour() }; Thread.sleep(250) } }
        Runtime.getRuntime().addShutdownHook(Thread { runCatching { pilote.arrete() } })
    }

    internal fun tour() {
        val t = horloge()
        if (!utilisable()) { pilote.demande(null); if (pilote.aSauvegarde) pilote.tic(false); return }
        val voulu = actif
        val essai = effets.essaiEnCours(t)
        if (voulu) pilote.demande(effets.consigne(contexte().copy(maintenantMs = t), options()))
        else if (essai) pilote.demande(effets.consigne(ContexteLed(t), OptionsLed(lumMax = options().lumMax)))
        else pilote.demande(null)
        pilote.tic(voulu)
        pilote.appliquee()?.let { effets.flashApplique(it.first, it.second) }
    }

    /** What the page shows. */
    fun json(): JSONObject {
        val o = options(); val opts = JSONObject()
        for (n in OptionsLed.NOMS) opts.put(n, stockage.getBoolean(cle(n), false))
        return JSONObject().put("present", true).put("ok", true).put("actif", actif).put("adresse", adresse)
            .put("valide", AdresseAwtrix.valide(adresse)).put("demo", enDemo()).put("options", opts).put("lumMax", o.lumMax)
            .put("etat", if (enDemo()) "démonstration : aucune bande n'est contactée" else if (adresse.isBlank()) "pas d'adresse" else pilote.texteEtat())
            .put("trouvees", recherchee)
    }

    /** The page's orders (this PC's own page only): `actif`, `adresse`, `opt_<nom>`, `lummax`, `essai`, `lire`, `cherche`. */
    fun action(q: Map<String, String>, local: Boolean): JSONObject {
        fun non(m: String) = JSONObject().put("ok", false).put("erreur", m)
        if (!local) return non("ce réglage se fait depuis la page de ce PC, pas à distance")
        q["adresse"]?.let { a ->
            if (a.isNotBlank() && !AdresseAwtrix.valide(a)) return non("adresse refusée : une adresse du réseau local (192.168.x.x, 10.x.x.x, 172.16–31.x.x)")
            adresse = a; pilote.demandeLecture()
        }
        q["actif"]?.let { actif = it == "1" }
        for (n in OptionsLed.NOMS) q["opt_$n"]?.let { stockage.edit().putBoolean(cle(n), it == "1").apply() }
        q["lummax"]?.toIntOrNull()?.let { stockage.edit().putInt("pc_led_lummax", it.coerceIn(1, 100)).apply() }
        if (q["lire"] == "1") { if (!utilisable()) return non(if (enDemo()) "démonstration : aucune bande n'est contactée" else "pas d'adresse valide pour la bande"); pilote.demandeLecture() }
        if (q["essai"] == "1") {
            if (!utilisable()) return non(if (enDemo()) "démonstration : aucune bande n'est contactée" else "pas d'adresse valide pour la bande")
            effets.essai(horloge(), options().lumMax); pilote.demandeLecture()
        }
        if (q["cherche"] == "1") {
            if (enDemo()) return non("démonstration : aucune recherche sur le réseau")
            val l = runCatching { recherche() }.getOrElse { return non("recherche impossible : " + (it.message ?: it.javaClass.simpleName)) }
            recherchee = if (l.isEmpty()) "aucune bande trouvée (la commande par le réseau local doit être activée dans l'application Yeelight)"
                else l.joinToString(" ; ") { it.adresse + (if (it.nom.isNotBlank()) " (${it.nom})" else if (it.modele.isNotBlank()) " (${it.modele})" else "") }
            return json().put("trouveesListe", JSONArray(l.map { it.adresse }))
        }
        return json()
    }

    companion object {
        const val CLE_ACTIF = "pc_led_actif"
        const val CLE_ADRESSE = "pc_led_adresse"
        const val CLE_POSE = "pc_led_pose"
    }
}
