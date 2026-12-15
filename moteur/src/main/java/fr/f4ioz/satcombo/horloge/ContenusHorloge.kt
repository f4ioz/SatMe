/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.horloge

import java.util.Locale

/** The next pass (or the one under way) as the clock needs it. */
data class PassageHorloge(val nom: String, val aosMs: Long, val losMs: Long)

/**
 * What the station knows, for the clock: filled by SatMe-PC from its state, by TellusMe from its own (leave out what does not apply: a
 * terrestrial station has no pass). Nothing here is sent anywhere by itself.
 */
data class ContexteHorloge(
    val maintenantMs: Long,
    val demo: Boolean = false,
    val passage: PassageHorloge? = null,
    val elevationDeg: Double? = null,
    val rxHz: Long? = null, val txHz: Long? = null, val mode: String? = null,
    val qsoJour: Int = 0, val dernierQso: String? = null,
    val stationsFt: Int = 0, val cqFt: Int = 0,
    /** The callers waiting, most pressed first: callsign and the seconds before the satellite is lost for them (null: unknown). */
    val appelants: List<Pair<String, Long?>> = emptyList(),
    val emission: Boolean = false, val autoActive: Boolean = false, val probleme: Boolean = false,
    /** A counter the station raises at each STOP. */
    val stops: Int = 0,
    /** A free line for the terrestrial station (e.g. the last APRS message), shown as its own app when not null. */
    val ligneLibre: String? = null,
    /** The followed satellite's look-angles now (null outside a pass), the Doppler shift on the downlink (Hz), the station's callsign and locator. */
    val azimutDeg: Double? = null, val dopplerHz: Long? = null, val indicatif: String? = null, val locator: String? = null,
    /** The local time zone (for the time and the date when the operator does not want UTC). */
    val fuseau: java.util.TimeZone = java.util.TimeZone.getDefault(),
)

/** What to show: one box each. */
data class OptionsHorloge(
    val passage: Boolean = true, val freq: Boolean = true, val qso: Boolean = true, val ft4: Boolean = true, val indicateurs: Boolean = true,
    /** The time and the date in UTC (the station's time for the digital modes), else in the local time. */
    val utc: Boolean = true, val tx: Boolean = true,
    /** The mascots' icons on the left of the apps (unticked: the whole width for the text). */
    val icones: Boolean = true,
    val azel: Boolean = true, val station: Boolean = false, val doppler: Boolean = true,
    /** The text style: « normal », « degrade » (a gradient) or « arcenciel » (a colour a letter). */
    val style: String = "normal",
    /** The scroll speed, % of the clock's own. */
    val vitesse: Int = 100,
    /** During a pass of the followed satellite: one fixed page (elevation bar, elevation, time left), no other app, no message but a contact written and STOP. */
    val passageFixe: Boolean = true,
    val notifAos5: Boolean = true, val notifAos: Boolean = true, val notifQso: Boolean = true, val notifAppel: Boolean = true, val notifStop: Boolean = true,
    /** The mascots' short jokes, now and then (switch off to keep the clock serious). */
    val humour: Boolean = true,
    /** « SatMe prêt » when it starts, « À bientôt » when it stops. */
    val salutations: Boolean = true,
    /** The seconds each app stays, by app name (default 5). */
    val durees: Map<String, Int> = emptyMap(),
) {
    fun duree(nom: String) = (durees[nom] ?: 5).coerceIn(2, 30)
}

data class Contenus(val apps: List<AppHorloge>, val retire: List<String>, val indicateurs: List<Indicateur>, val notifications: List<Notification> = emptyList())

object ContenusHorloge {
    const val APP_PASSAGE = "satme_passage"
    const val APP_FREQ = "satme_freq"
    const val APP_QSO = "satme_qso"
    const val APP_FT = "satme_ft"
    const val APP_LIBRE = "satme_libre"
    const val APP_HEURE = "satme_heure"
    const val APP_DATE = "satme_date"
    const val APP_TX = "satme_tx"
    const val APP_AZEL = "satme_azel"
    const val APP_STATION = "satme_station"
    const val APP_DOPPLER = "satme_doppler"
    val TOUTES = listOf(APP_HEURE, APP_DATE, APP_PASSAGE, APP_AZEL, APP_FREQ, APP_DOPPLER, APP_QSO, APP_FT, APP_STATION, APP_LIBRE, APP_TX)

    const val ICONE_LOGO = "satme_logo"
    const val ICONE_GAMMA = "satme_gamma"
    const val ICONE_KEPLER = "satme_kepler"
    const val ICONE_DOPPLER = "satme_doppler"
    const val ICONE_ALERTE = "satme_alerte"
    const val ICONE_OK = "satme_ok"
    const val ICONE_APPEL = "satme_appel"

    const val BLEU = 0x4DA3FF
    const val VERT = 0x3DDC84
    const val AMBRE = 0xFFB454
    const val CYAN = 0x3FE0C8
    const val BLANC = 0xE8F0F7
    const val VIOLET = 0xC792FF
    const val ROUGE = 0xFF3B30

    /** « 4:03 », « 1h12 » for a countdown. */
    fun compte(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) "${s / 3600}h" + String.format(Locale.US, "%02d", (s % 3600) / 60) else "${s / 60}:" + String.format(Locale.US, "%02d", s % 60)
    }

    private fun mhz(hz: Long) = String.format(Locale.US, "%.3f", hz / 1e6)

    fun construit(c: ContexteHorloge, o: OptionsHorloge): Contenus {
        val apps = ArrayList<AppHorloge>(); val retire = ArrayList<String>()
        val demo = if (c.demo) " (démo)" else ""
        // The operator's look: no icon on the left when unticked (the « TX » sign keeps its own), the text style and the scroll speed (not on a state colour: amber, red).
        fun habille(a: AppHorloge): AppHorloge {
            var r = a
            if (!o.icones && r.nom != APP_TX) r = r.copy(icone = null)
            if (r.dessin == null && r.nom != APP_TX && r.couleur != AMBRE && r.couleur != ROUGE) {
                if (o.style == "arcenciel") r = r.copy(arcEnCiel = true)
                else if (o.style == "degrade") r = r.copy(degrade = (r.couleur ?: BLANC) to BLEU)
            }
            return if (o.vitesse != 100) r.copy(vitesse = o.vitesse) else r
        }
        fun pose(nom: String, voulu: Boolean, a: AppHorloge?) { if (voulu && a != null) apps += habille(a) else retire += nom }

        // A pass under way and followed: the loop gives way to one fixed page (the only one kept; the others are taken off).
        if (passageFixe(c, o)) {
            val reste = c.passage!!.losMs - c.maintenantMs
            apps += AppHorloge(APP_PASSAGE, c.passage.nom + " El " + Math.round(c.elevationDeg!!) + " LOS " + compte(reste) + demo, couleurElevation(c.elevationDeg), null, o.duree(APP_PASSAGE),
                dessin = dessinPassage(c.elevationDeg, reste), rapide = true)
            retire += TOUTES.filter { it != APP_PASSAGE }
            return Contenus(apps, retire, indicateursDe(c, o))
        }
        pose(APP_PASSAGE, o.passage, c.passage?.let { p ->
            val dedans = c.maintenantMs in p.aosMs..p.losMs
            if (c.maintenantMs > p.losMs) null
            else if (dedans) {
                val reste = p.losMs - c.maintenantMs
                val avance = ((c.maintenantMs - p.aosMs) * 100 / (p.losMs - p.aosMs).coerceAtLeast(1)).toInt()
                AppHorloge(APP_PASSAGE, p.nom + (c.elevationDeg?.let { " El " + Math.round(it) + "°" } ?: "") + " LOS " + compte(reste) + demo,
                    if (reste < 60_000) AMBRE else VERT, ICONE_KEPLER, o.duree(APP_PASSAGE), progression = avance)
            } else AppHorloge(APP_PASSAGE, p.nom + " AOS " + compte(p.aosMs - c.maintenantMs) + demo, BLEU, ICONE_KEPLER, o.duree(APP_PASSAGE))
        })
        pose(APP_FREQ, o.freq, c.rxHz?.let { rx ->
            AppHorloge(APP_FREQ, "RX " + mhz(rx) + (c.txHz?.let { " TX " + mhz(it) } ?: "") + (c.mode?.takeIf { it.isNotBlank() }?.let { " $it" } ?: "") + demo, CYAN, ICONE_DOPPLER, o.duree(APP_FREQ))
        })
        pose(APP_QSO, o.qso, if (c.qsoJour > 0) AppHorloge(APP_QSO, "QSO " + c.qsoJour + (c.dernierQso?.takeIf { it.isNotBlank() }?.let { " $it" } ?: "") + demo, BLANC, ICONE_OK, o.duree(APP_QSO)) else null)
        pose(APP_FT, o.ft4, if (c.stationsFt > 0 || c.cqFt > 0) {
            val presse = c.appelants.firstOrNull()
            AppHorloge(APP_FT, "FT " + c.stationsFt + " st " + c.cqFt + " CQ" + (presse?.let { " " + it.first + (it.second?.let { s -> " " + compte(s * 1000) } ?: "") } ?: "") + demo,
                VIOLET, if (presse != null) ICONE_APPEL else ICONE_GAMMA, o.duree(APP_FT))
        } else null)
        pose(APP_LIBRE, true, c.ligneLibre?.takeIf { it.isNotBlank() }?.let { AppHorloge(APP_LIBRE, it + demo, BLANC, ICONE_GAMMA, o.duree(APP_LIBRE)) })
        // Time and date: the clock's own apps are switched off (the station profile), these two replace them, in UTC or in the local time.
        apps += habille(AppHorloge(APP_HEURE, heure(c, o), if (o.utc) CYAN else BLANC, ICONE_LOGO, o.duree(APP_HEURE), progression = secondes(c, o) * 100 / 60))
        apps += habille(date(c, o))
        // More to read: the look-angles during a pass, the Doppler shift, the station's own callsign and locator.
        pose(APP_AZEL, o.azel, if (c.azimutDeg != null && c.elevationDeg != null) AppHorloge(APP_AZEL, "AZ " + Math.round(c.azimutDeg) + " EL " + Math.round(c.elevationDeg) + demo, BLEU, ICONE_KEPLER, o.duree(APP_AZEL)) else null)
        pose(APP_DOPPLER, o.doppler, if (c.dopplerHz != null && c.rxHz != null) AppHorloge(APP_DOPPLER, "DOP " + (if (c.dopplerHz >= 0) "+" else "-") + String.format(Locale.US, "%.1f", Math.abs(c.dopplerHz) / 1000.0) + "K" + demo, CYAN, ICONE_DOPPLER, o.duree(APP_DOPPLER)) else null)
        pose(APP_STATION, o.station, c.indicatif?.takeIf { it.isNotBlank() }?.let { AppHorloge(APP_STATION, it + (c.locator?.takeIf { l -> l.isNotBlank() }?.let { l -> " " + l.take(6) } ?: ""), BLANC, ICONE_GAMMA, o.duree(APP_STATION)) })
        // On the air: a discreet sign among the apps (and the red indicator).
        pose(APP_TX, o.tx, if (c.emission) AppHorloge(APP_TX, "TX" + demo, ROUGE, ICONE_ALERTE, 3, 10) else null)

        return Contenus(apps, retire, indicateursDe(c, o))
    }

    private fun indicateursDe(c: ContexteHorloge, o: OptionsHorloge) = if (!o.indicateurs) emptyList() else listOf(
        Indicateur(1, if (c.emission) ROUGE else null),
        Indicateur(2, if (c.autoActive) AMBRE else null),
        Indicateur(3, if (c.probleme) ROUGE else null),
    )

    // ------------------------------------------------------------ the fixed pass page

    /** True when the fixed page replaces the loop: the option, a pass under way and the followed satellite's elevation known. */
    fun passageFixe(c: ContexteHorloge, o: OptionsHorloge): Boolean =
        o.passageFixe && c.passage != null && c.elevationDeg != null && c.maintenantMs in c.passage.aosMs..c.passage.losMs

    /** The elevation bar, bottom to top: green (low) through lime, yellow, amber and orange to red (high). */
    val ECHELLE_ELEVATION = intArrayOf(0x3DDC84, 0x7ED957, 0xB8E04A, 0xFFE14A, 0xFFB454, 0xFF8A30, 0xFF5A28, 0xFF3B30)

    /** Lit rows of the 8-pixel bar for an elevation (0–90°): 1 at least (the satellite is up), 8 at the zenith. */
    fun rangeesElevation(el: Double): Int = Math.round(el.coerceIn(0.0, 90.0) / 90.0 * 8).toInt().coerceIn(1, 8)

    /** The colour of the highest lit row: the figure takes it. */
    fun couleurElevation(el: Double): Int = ECHELLE_ELEVATION[rangeesElevation(el) - 1]

    /** The time left, « 4:03 » (the pass never lasts an hour), amber under a minute. */
    fun texteLos(resteMs: Long): String = compte(resteMs)
    fun couleurLos(resteMs: Long): Int = if (resteMs < 60_000) AMBRE else BLANC

    /** The page's drawing (AWTRIX `draw`): the bar on the left (2 px wide, unlit rows dark), the elevation figure beside it, the time left on the right. */
    fun dessinPassage(el: Double, resteMs: Long): String {
        val n = rangeesElevation(el)
        val o = StringBuilder("[")
        for (i in 0 until 8) {
            val couleur = if (i < n) ECHELLE_ELEVATION[i] else FOND_BARRE
            o.append("{\"df\":[0,").append(7 - i).append(",2,1,\"").append(ClientAwtrix.hex(couleur)).append("\"]},")
        }
        val los = texteLos(resteMs)
        o.append("{\"dt\":[4,1,\"").append(Math.round(el.coerceIn(0.0, 90.0))).append("\",\"").append(ClientAwtrix.hex(couleurElevation(el))).append("\"]},")
        o.append("{\"dt\":[").append(32 - 4 * los.length + 1).append(",1,\"").append(los).append("\",\"").append(ClientAwtrix.hex(couleurLos(resteMs))).append("\"]}]")
        return o.toString()
    }
    const val FOND_BARRE = 0x14202E

    /** The callsign of a contact just written, flashing (it fits 32 px up to 8 letters, else it scrolls slowly). */
    fun flashContact(indicatif: String): Notification {
        val i = indicatif.trim().uppercase().take(16)
        return if (i.length <= 8) Notification(i, VERT, null, 5, clignoteMs = 300) else Notification(i, VERT, null, 8, vitesse = 60)
    }

    private fun calendrier(c: ContexteHorloge, o: OptionsHorloge) = java.util.Calendar.getInstance(if (o.utc) java.util.TimeZone.getTimeZone("UTC") else c.fuseau).apply { timeInMillis = c.maintenantMs }

    fun heure(c: ContexteHorloge, o: OptionsHorloge): String = calendrier(c, o).let { String.format(Locale.US, "%02d:%02d", it.get(java.util.Calendar.HOUR_OF_DAY), it.get(java.util.Calendar.MINUTE)) }
    private fun secondes(c: ContexteHorloge, o: OptionsHorloge) = calendrier(c, o).get(java.util.Calendar.SECOND)

    private val MOIS = listOf("JAN", "FEV", "MAR", "AVR", "MAI", "JUN", "JUL", "AOU", "SEP", "OCT", "NOV", "DEC")

    /** « 16 NOV » beside a little calendar: drawn (the day in white, the month in the colour of the zone). */
    fun date(c: ContexteHorloge, o: OptionsHorloge): AppHorloge {
        val k = calendrier(c, o)
        val jour = String.format(Locale.US, "%02d", k.get(java.util.Calendar.DAY_OF_MONTH))
        // With the calendar on the left, or centred without it (the whole width).
        val x1 = if (o.icones) 10 else 4; val x2 = if (o.icones) 19 else 15
        val dessin = "[" + (if (o.icones) SpritesHorloge.bitmap(SpritesHorloge.CALENDRIER_IMAGE) + "," else "") + "{\"dt\":[$x1,1,\"$jour\",\"" + ClientAwtrix.hex(BLANC) + "\"]},{\"dt\":[$x2,1,\"" + MOIS[k.get(java.util.Calendar.MONTH)] + "\",\"" +
            ClientAwtrix.hex(if (o.utc) CYAN else BLEU) + "\"]}]"
        return AppHorloge(APP_DATE, "$jour " + MOIS[k.get(java.util.Calendar.MONTH)], BLANC, null, o.duree(APP_DATE), dessin = dessin)
    }

    fun bienvenue() = Notification("SATME PRET", CYAN, ICONE_GAMMA, 4)
    fun auRevoir() = Notification("A BIENTOT", CYAN, ICONE_GAMMA, 3)

    /** The mascots' jokes (short, capitals as the clock writes): one every [PAUSE_HUMOUR_MS] at most. */
    val BLAGUES = listOf(
        Triple(ICONE_GAMMA, BLEU, "GAMMA: JE MESURE, JE NE JUGE PAS"),
        Triple(ICONE_KEPLER, AMBRE, "KEPLER: J'AVAIS PREVU CE PASSAGE"),
        Triple(ICONE_DOPPLER, CYAN, "DOPPLER: JE MONTE PUIS JE DESCENDS"),
        Triple(ICONE_KEPLER, AMBRE, "KEPLER: OU SONT MES LUNETTES ?"),
        Triple(ICONE_GAMMA, BLEU, "GAMMA: TOUT EST PASSIF ICI"),
        Triple(ICONE_DOPPLER, CYAN, "DOPPLER: ECOUTEZ, CA GLISSE"),
        Triple(ICONE_KEPLER, AMBRE, "KEPLER: 73 ET BONNES ORBITES"),
    )
    const val PAUSE_HUMOUR_MS = 20 * 60_000L
}

/**
 * The short messages: each raised once, when the station's state crosses a line (AOS in five minutes, the AOS itself, a contact written,
 * a caller who was not there, a STOP). Starts silent: what is already true at the first look is not announced.
 */
class DetecteurEvenements {
    private var vu = false
    private var qsoAvant = 0
    private var dernierQsoAvant: String? = null
    private var appelantsAvant: Set<String> = emptySet()
    private var stopsAvant = 0
    private val annonces5 = HashSet<Long>()
    private val annoncesAos = HashSet<Long>()
    private var derniereBlagueMs = 0L
    private var rang = 0

    fun evenements(c: ContexteHorloge, o: OptionsHorloge): List<Notification> {
        val l = ArrayList<Notification>()
        val appelants = c.appelants.map { it.first }.toSet()
        // On the fixed pass page only a contact written and a STOP get through (the rest is not announced later either).
        val fixe = ContenusHorloge.passageFixe(c, o)
        if (vu) {
            c.passage?.let { p ->
                val dans = p.aosMs - c.maintenantMs
                if (fixe) { if (dans in 1..300_000L) annonces5 += p.aosMs; annoncesAos += p.aosMs }
                if (o.notifAos5 && dans in 1..300_000L && annonces5.add(p.aosMs)) l += Notification("AOS 5 MIN " + p.nom, ContenusHorloge.BLEU, ContenusHorloge.ICONE_KEPLER)
                if (o.notifAos && c.maintenantMs >= p.aosMs && c.maintenantMs <= p.losMs && annoncesAos.add(p.aosMs)) l += Notification("AOS " + p.nom, ContenusHorloge.VERT, ContenusHorloge.ICONE_KEPLER)
            }
            if (o.notifQso && c.qsoJour > qsoAvant && !c.dernierQso.isNullOrBlank() && c.dernierQso != dernierQsoAvant) l += if (fixe) ContenusHorloge.flashContact(c.dernierQso) else Notification("QSO " + c.dernierQso + " NOTE", ContenusHorloge.VERT, ContenusHorloge.ICONE_OK)
            if (o.notifAppel && !fixe) for (a in c.appelants.map { it.first }) if (a !in appelantsAvant) l += Notification(a + " M'APPELLE", ContenusHorloge.VIOLET, ContenusHorloge.ICONE_APPEL)
            if (o.notifStop && c.stops > stopsAvant) l += Notification("STOP", ContenusHorloge.ROUGE, ContenusHorloge.ICONE_ALERTE)
        } else {
            // The first look: what already happened is not news (a pass under way, calls already there).
            c.passage?.let { p -> if (p.aosMs - c.maintenantMs <= 300_000L) annonces5 += p.aosMs; if (c.maintenantMs >= p.aosMs) annoncesAos += p.aosMs }
        }
        if (o.humour && !fixe && derniereBlagueMs > 0 && c.maintenantMs - derniereBlagueMs >= ContenusHorloge.PAUSE_HUMOUR_MS && !c.emission) {
            val (icone, couleur, texte) = ContenusHorloge.BLAGUES[rang++ % ContenusHorloge.BLAGUES.size]
            l += Notification(texte, couleur, icone, 6); derniereBlagueMs = c.maintenantMs
        } else if (derniereBlagueMs == 0L) derniereBlagueMs = c.maintenantMs
        vu = true; qsoAvant = c.qsoJour; dernierQsoAvant = c.dernierQso; appelantsAvant = appelants; stopsAvant = c.stops
        return l
    }
}
