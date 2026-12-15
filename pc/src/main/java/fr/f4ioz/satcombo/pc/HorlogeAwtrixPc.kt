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
import fr.f4ioz.satcombo.horloge.ClientAwtrix
import fr.f4ioz.satcombo.horloge.ContenusHorloge
import fr.f4ioz.satcombo.horloge.ContexteHorloge
import fr.f4ioz.satcombo.horloge.DetecteurEvenements
import fr.f4ioz.satcombo.horloge.OptionsHorloge
import fr.f4ioz.satcombo.horloge.ReglagesAwtrix
import fr.f4ioz.satcombo.horloge.TeleverseIcones
import fr.f4ioz.satcombo.horloge.TransportAwtrix
import fr.f4ioz.satcombo.horloge.TransportHttpAwtrix
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The Ulanzi TC001 desktop clock (AWTRIX 3 firmware) as the radio station's display: the next pass and its countdown (with Kepler), the
 * rig's frequency (Doppler), the contacts of the day, the FT4 stations calling, the UTC time, a sign when on the air, three small
 * indicators (TX, automatic transmission on, a CAT or rotor fault), short messages (an AOS, a contact written, a caller, a STOP) and now
 * and then a mascot's joke. Off until the operator ticks « Activer » **and** the « Horloge » module is on; display only — no sound, nothing
 * sent to the radio. The clock's own settings are changed only by « Appliquer le profil station », after the original ones were saved
 * (`horloge-awtrix-avant.json`), and « Rétablir » puts them back.
 */
class HorlogeAwtrixPc(
    private val stockage: Stockage,
    private val dossier: File,
    private val contexte: () -> ContexteHorloge,
    private val moduleActif: () -> Boolean,
    private val transport: TransportAwtrix = TransportHttpAwtrix(),
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    var actif: Boolean
        get() = stockage.getBoolean(CLE_ACTIF, false)
        set(v) { stockage.edit().putBoolean(CLE_ACTIF, v).apply() }
    var adresse: String
        get() = stockage.getString(CLE_ADRESSE, "") ?: ""
        set(v) { stockage.edit().putString(CLE_ADRESSE, v.trim()).apply() }

    private val client = ClientAwtrix(transport, { adresse }, horloge)
    private val detecteur = DetecteurEvenements()
    private val fichierAvant get() = File(dossier, FICHIER_AVANT)
    @Volatile private var etaitActif = false
    @Volatile private var etaitJoignable = false
    @Volatile private var versionLue: String? = null
    @Volatile private var texteIcones = ""
    @Volatile private var texteProfil = ""
    @Volatile private var dernierApercu: List<JSONObject> = emptyList()
    @Volatile private var enCours = false

    private fun cleOption(nom: String) = "pc_horloge_opt_$nom"
    private fun option(nom: String, defaut: Boolean) = stockage.getBoolean(cleOption(nom), defaut)
    private fun cleDuree(nom: String) = "pc_horloge_duree_$nom"

    fun options(): OptionsHorloge = OptionsHorloge(
        passage = option("passage", true), freq = option("freq", true), qso = option("qso", true), ft4 = option("ft4", true),
        indicateurs = option("indicateurs", true), utc = option("utc", true), tx = option("tx", true),
        passageFixe = option("passageFixe", true), notifAos5 = option("notifAos5", true), notifAos = option("notifAos", true), notifQso = option("notifQso", true),
        notifAppel = option("notifAppel", true), notifStop = option("notifStop", true), humour = option("humour", true), salutations = option("salutations", true),
        icones = option("icones", true), azel = option("azel", true), station = option("station", false), doppler = option("doppler", true),
        style = (stockage.getString("pc_horloge_style", "normal") ?: "normal").takeIf { it in STYLES } ?: "normal",
        vitesse = stockage.getInt("pc_horloge_vitesse", 100).coerceIn(50, 200),
        durees = ContenusHorloge.TOUTES.associateWith { stockage.getInt(cleDuree(it), 5) },
    )

    private val BOOLEENS = listOf("passage", "passageFixe", "freq", "qso", "ft4", "indicateurs", "utc", "tx", "notifAos5", "notifAos", "notifQso", "notifAppel", "notifStop", "humour", "salutations", "icones", "azel", "station", "doppler")
    /** What is ticked when nothing was chosen yet: all, but the callsign and locator line. */
    private val FAUX_D_ORIGINE = setOf("station")

    /** The loop: one look a second, at most one request. Never blocks the station (its own thread). */
    fun demarreBoucle() {
        kotlin.concurrent.thread(isDaemon = true, name = "satme-horloge") {
            while (true) { runCatching { tour() }; Thread.sleep(500) }
        }
    }

    internal fun tour() {
        val voulu = actif && moduleActif() && AdresseAwtrix.valide(adresse)
        if (voulu) {
            val o = options()
            if (!etaitActif) {
                etaitActif = true
                installeIcones()
                if (o.salutations) client.notifie(ContenusHorloge.bienvenue())
            }
            val c = contexte()
            val r = ContenusHorloge.construit(c, o)
            dernierApercu = r.apps.map { JSONObject().put("nom", it.nom).put("texte", it.texte).put("couleur", ClientAwtrix.hex(it.couleur ?: 0xFFFFFF)).put("icone", it.icone ?: "").put("duree", it.duree) }
            for (a in r.apps) client.app(a)
            for (n in r.retire) client.retire(n)
            for (i in r.indicateurs) client.indicateur(i)
            for (n in detecteur.evenements(c, o)) client.notifie(n)
            client.tic()
            // A clock that has just come back (restart, power cut) shows its own apps again until its switches are saved: out of the loop again (station profile applied only).
            val joignable = client.etat().joignable == true
            if (joignable && !etaitJoignable && avant() != null) ReglagesAwtrix.masqueApplicationsNatives(transport, AdresseAwtrix.base(adresse))
            etaitJoignable = joignable
        } else {
            if (etaitActif) {
                etaitActif = false
                // The apps and indicators put out, then the goodbye (if wanted and the clock is there).
                client.nettoie()
                if (options().salutations) client.notifie(ContenusHorloge.auRevoir())
            }
            if (client.occupe()) client.tic()
        }
    }

    private fun installeIcones() {
        val h = adresse
        val (n, erreur) = runCatching { TeleverseIcones.assure(transport, AdresseAwtrix.base(h)) }.getOrElse { 0 to (it.message ?: "erreur") }
        texteIcones = erreur ?: if (n > 0) "$n icônes des mascottes installées" else "icônes des mascottes en place"
    }

    /** The saved original state, read back; null when there is none or it is unusable. */
    fun avant(): JSONObject? = runCatching { JSONObject(fichierAvant.readText()) }.getOrNull()?.takeIf { ReglagesAwtrix.utilisable(it) }

    /** What the page shows. */
    fun json(): JSONObject {
        val o = options()
        val opts = JSONObject(); for (k in BOOLEENS) opts.put(k, option(k, k !in FAUX_D_ORIGINE))
        val durees = JSONObject(); for (a in ContenusHorloge.TOUTES) durees.put(a, o.duree(a))
        return JSONObject().put("present", true).put("ok", true)
            .put("actif", actif).put("adresse", adresse).put("valide", AdresseAwtrix.valide(adresse)).put("module", moduleActif())
            .put("etat", client.texteEtat(horloge())).put("version", versionLue ?: JSONObject.NULL)
            .put("icones", texteIcones).put("profil", texteProfil).put("sauvegarde", avant() != null)
            .put("options", opts).put("style", o.style).put("vitesse", o.vitesse).put("durees", durees).put("apps", JSONArray(ContenusHorloge.TOUTES))
            .put("apercu", JSONArray(dernierApercu))
    }

    /** The page's orders (this PC's own page only): `actif`, `adresse`, `opt_<nom>`, `duree_<app>`, `test`, `profil`, `retablir`, `redemarre` + `confirme`. */
    fun action(q: Map<String, String>, local: Boolean): JSONObject {
        fun non(m: String) = JSONObject().put("ok", false).put("erreur", m)
        if (!local) return non("ce réglage se fait depuis la page de ce PC, pas à distance")
        q["adresse"]?.let { a -> if (a.isNotBlank() && !AdresseAwtrix.valide(a)) return non("adresse refusée : une adresse du réseau local (192.168.x.x, 10.x.x.x, 172.16–31.x.x ou un nom .local)"); adresse = a }
        q["actif"]?.let { actif = it == "1" }
        for (k in BOOLEENS) q["opt_$k"]?.let { stockage.edit().putBoolean(cleOption(k), it == "1").apply() }
        q["style"]?.takeIf { it in STYLES }?.let { stockage.edit().putString("pc_horloge_style", it).apply() }
        q["vitesse"]?.toIntOrNull()?.let { stockage.edit().putInt("pc_horloge_vitesse", it.coerceIn(50, 200)).apply() }
        for (a in ContenusHorloge.TOUTES) q["duree_$a"]?.toIntOrNull()?.let { stockage.edit().putInt(cleDuree(a), it.coerceIn(2, 30)).apply() }
        val base = AdresseAwtrix.base(adresse)
        if (q["test"] == "1") {
            client.teste()?.let { return non(it).put("etat", client.texteEtat(horloge())) }
            versionLue = client.version()
        }
        if (q["profil"] == "1") {
            if (!AdresseAwtrix.valide(adresse)) return non("pas d'adresse valide pour l'horloge")
            // The original state first, kept once: never overwritten by a later one (it would be ours).
            if (avant() == null) {
                val s = ReglagesAwtrix.sauvegarde(transport, base, horloge())
                if (!ReglagesAwtrix.utilisable(s)) return non("l'horloge ne livre pas ses réglages : rien n'est changé")
                dossier.mkdirs(); fichierAvant.writeText(s.toString(1))
            }
            installeIcones()
            val r = ReglagesAwtrix.applique(transport, base, ReglagesAwtrix.PROFIL_STATION)
            texteProfil = r.texte()
            // The clock's own time and date out of the loop at once (their switches count after the next restart).
            ReglagesAwtrix.masqueApplicationsNatives(transport, base)?.let { texteProfil += " ; applications d'origine non masquées : $it" }
            versionLue = client.version()
            return (if (r.erreur.isEmpty()) JSONObject().put("ok", true) else non(r.erreur)).put("dit", texteProfil).put("horloge", json())
        }
        if (q["retablir"] == "1") {
            val a = avant() ?: return non("pas de sauvegarde des réglages d'origine")
            val r = ReglagesAwtrix.retablit(transport, base, a)
            texteProfil = "réglages d'origine remis : " + r.texte()
            return (if (r.erreur.isEmpty()) JSONObject().put("ok", true) else non(r.erreur)).put("dit", texteProfil).put("horloge", json())
        }
        if (q["redemarre"] == "1") {
            if (q["confirme"] != "1") return non("le redémarrage demande une confirmation")
            ReglagesAwtrix.redemarre(transport, base)?.let { return non(it) }
            return JSONObject().put("ok", true).put("dit", "l'horloge redémarre (quelques secondes)").put("horloge", json())
        }
        return json()
    }

    private var ecranMs = Long.MIN_VALUE / 2
    private var ecranTexte = "[]"

    /**
     * The clock's own screen (`GET /api/screen`: 256 colours, 32×8) for the page's emulation, read at most every 700 ms (the clock's server is
     * small) and only while the module is on; `[]` when there is nothing to show.
     */
    @Synchronized fun ecran(): String {
        if (!actif || !AdresseAwtrix.valide(adresse)) return "[]"
        val t = horloge()
        if (t - ecranMs < 700L) return ecranTexte
        ecranMs = t
        ecranTexte = runCatching { transport.get(AdresseAwtrix.base(adresse) + "/api/screen") }.getOrNull()?.takeIf { it.trimStart().startsWith("[") } ?: "[]"
        return ecranTexte
    }

    companion object {
        val STYLES = setOf("normal", "degrade", "arcenciel")
        const val CLE_ACTIF = "pc_horloge_actif"
        const val CLE_ADRESSE = "pc_horloge_adresse"
        const val FICHIER_AVANT = "horloge-awtrix-avant.json"
    }
}
