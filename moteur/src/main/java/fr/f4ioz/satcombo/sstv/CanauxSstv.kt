/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.domain.Qo100
import kotlin.math.abs

/**
 * Several SSTV pictures received at once on QO-100: the rules of the SSTV
 * channels SatMe-PC opens by itself on the transponder's IQ, each with its
 * own decoder, when the search over the whole transponder
 * ([RechercheTransponderSstv]) confirms a picture away from the main
 * decoder's tuning.
 *
 * - opened only more than [LOIN_PRINCIPAL_HZ] from where the main decoder
 *   listens (closer, it hears it itself), never within [ECART_HZ] of another
 *   channel nor of a beacon, at most [limite] at once (the setting, 0..[MAX]);
 * - never a second one on the same station: within [DOUBLON_HZ] of an open
 *   channel with a neighbouring cadence ([voisines]), a picture seen is that
 *   channel's (the search's first estimates wander by a few kHz) — but a
 *   channel whose decoder holds a picture knows where its station is
 *   ([Ouvert.stationHz]): a picture seen more than [DEUX_STATIONS_HZ] from it
 *   is another station, which gets a channel of its own;
 * - closed when its picture is over and nothing follows for [SILENCE_MS]
 *   (nothing at all decoded since it opened: the same) — never while the
 *   search still sees its cadence on its frequency;
 * - the machine not keeping up: the most recent one closed first.
 *
 * Pure logic, receive only: nothing here moves the receiver nor transmits.
 */
object CanauxSstv {

    /** Channels at most, whatever the setting: the SSTV tab has four places, the main decoder's and three. */
    const val MAX = 3
    /** Channels at most while « QO-100 en parallèle » listens (a pass): it takes one of the three places. */
    const val MAX_AVEC_PARALLELE = 2
    /** The setting « Canaux SSTV simultanés » when never chosen. */
    const val DEFAUT = 2
    /** Never two channels (nor a channel and a beacon) closer than this: one signal. */
    const val ECART_HZ = 1_500L
    /** A picture this close to the main decoder's dial is the main decoder's. */
    const val LOIN_PRINCIPAL_HZ = 2_000L
    /** A channel whose picture is over closes after this long with nothing following. */
    const val SILENCE_MS = 60_000L
    /** A channel closed with nothing decodable: its frequency left alone that long (a false find coming back each minute). */
    const val QUARANTAINE_MS = 10 * 60_000L
    /** A channel that has decoded nothing at all this long after it began listening, though seen, is a false find. */
    const val FAUSSE_ALERTE_MS = 150_000L
    /** A picture seen this close to an open channel, its cadence a neighbour's, is the same station (27/12: 10 489,625 and ,630 MHz, one station). */
    const val DOUBLON_HZ = 6_000L
    /**
     * Farther than this from the station a channel is decoding (a USB channel's width: their pictures do not overlap),
     * a picture seen is another station's, whatever its cadence.
     */
    const val DEUX_STATIONS_HZ = 2_700L

    /** An open channel, as the rules see it: its dial (sky Hz), when it opened, its decoder's last picture activity, a picture under way. */
    data class Ouvert(val id: Int, val cadranHz: Long, val ouvertMs: Long, val activiteMs: Long, val decode: Boolean,
                      /** Its cadence when it opened ("" unknown) and when the search last saw it on its frequency (0 never). */
                      val mode: String = "", val vuMs: Long = 0L,
                      /** Its picture under way: where its station's dial really is (its dial and its decoder's tuning error), null none. */
                      val stationHz: Long? = null)

    /** Why a picture seen at [cadranHz] gets no channel; null: it may have one. */
    enum class Refus(val texte: String) {
        COUPE("canaux SSTV coupés (réglage à 0)"),
        PLEIN("tous les canaux SSTV sont pris"),
        PRINCIPAL("le décodeur principal l’écoute déjà"),
        DEJA("un canal l’écoute déjà"),
        BALISE("trop près d’une balise"),
        HORS("hors du transpondeur"),
        QUARANTAINE("fréquence en quarantaine : un canal n’y a rien trouvé de décodable il y a moins de 10 min"),
    }

    /** [n] brought within 0..[MAX]. */
    fun borne(n: Int): Int = n.coerceIn(0, MAX)

    /** The channels allowed now: the setting [limite], at most [MAX_AVEC_PARALLELE] while the parallel decoder listens. */
    fun limiteEffective(limite: Int, parallele: Boolean): Int = minOf(borne(limite), if (parallele) MAX_AVEC_PARALLELE else MAX)

    /**
     * May a channel open on a picture whose dial is [cadranHz] (sky Hz)? [ouverts] the channels open,
     * [principalHz] where the main decoder listens on QO-100 (null: it does not), [limite] the setting.
     */
    fun refus(cadranHz: Long, ouverts: List<Ouvert>, principalHz: Long?, limite: Int, mode: String = "",
              /** Frequencies in quarantine now (sky Hz). */
              quarantaine: List<Long> = emptyList()): Refus? {
        val l = borne(limite)
        if (l == 0) return Refus.COUPE
        if (!Qo100.NB.contientDescente(cadranHz)) return Refus.HORS
        if (balise(cadranHz)) return Refus.BALISE
        if (principalHz != null && abs(cadranHz - principalHz) <= LOIN_PRINCIPAL_HZ) return Refus.PRINCIPAL
        if (ouverts.any { abs(it.cadranHz - cadranHz) <= ECART_HZ }) return Refus.DEJA
        if (meme(cadranHz, mode, ouverts) != null) return Refus.DEJA
        if (quarantaine.any { abs(it - cadranHz) <= ECART_HZ }) return Refus.QUARANTAINE
        if (ouverts.size >= l) return Refus.PLEIN
        return null
    }

    /** A picture's band (its dial to 3 kHz above) within [ECART_HZ] of a beacon. */
    fun balise(cadranHz: Long): Boolean = listOf(Qo100.BALISE_BASSE_HZ, Qo100.BALISE_MEDIANE_HZ, Qo100.BALISE_HAUTE_HZ, Qo100.BALISE_MULTIMEDIA_HZ)
        .any { b -> b in (cadranHz - ECART_HZ)..(cadranHz + 3_000L + ECART_HZ) }

    /**
     * The open channel that a picture seen at [cadranHz] with cadence [mode] belongs to: the nearest within [ECART_HZ],
     * else within [DOUBLON_HZ] with a neighbouring cadence ([voisines]); null: another station.
     */
    fun meme(cadranHz: Long, mode: String, ouverts: List<Ouvert>): Ouvert? =
        ouverts.filter {
            // Its picture's station known: another one beyond [DEUX_STATIONS_HZ], whatever the cadence.
            val st = it.stationHz
            if (it.decode && st != null && abs(st - cadranHz) > DEUX_STATIONS_HZ && abs(it.cadranHz - cadranHz) > DEUX_STATIONS_HZ) false
            else abs(it.cadranHz - cadranHz) <= ECART_HZ || (abs(it.cadranHz - cadranHz) <= DOUBLON_HZ && voisines(it.mode, mode))
        }.minByOrNull { abs(it.cadranHz - cadranHz) }

    /**
     * Two cadences the search may give for one station: their line (or line pair) periods within a third of each
     * other — Martin M1's 446 ms and Scottie S1's 428, PD 50's 388; Robot 36's 150 is another. Unknown: neighbours.
     */
    fun voisines(a: String, b: String): Boolean {
        val pa = SstvMode.byName(a)?.blockMs ?: return true
        val pb = SstvMode.byName(b)?.blockMs ?: return true
        return maxOf(pa, pb) / minOf(pa, pb) <= 4.0 / 3.0
    }

    /**
     * The channels to close at [maintenant]: their picture over and nothing for [SILENCE_MS] — nothing decoded, and
     * the search no longer seeing its cadence on its frequency, for that long.
     */
    fun aFermer(ouverts: List<Ouvert>, maintenant: Long): List<Int> =
        ouverts.filter { !it.decode && maintenant - maxOf(it.activiteMs, it.ouvertMs, it.vuMs) >= SILENCE_MS }.map { it.id }

    /**
     * The channels the main decoder now listens to (within [ECART_HZ] of [principalHz]): closed, the main decoder has
     * the signal (never two decoders on one).
     */
    fun sousPrincipal(ouverts: List<Ouvert>, principalHz: Long?): List<Int> =
        if (principalHz == null) emptyList() else ouverts.filter { abs(it.cadranHz - principalHz) <= ECART_HZ }.map { it.id }

    /** Over the setting (lowered), or the machine not keeping up: the most recent one goes first. */
    fun plusRecent(ouverts: List<Ouvert>): Int? = ouverts.maxWithOrNull(compareBy<Ouvert> { it.ouvertMs }.thenBy { it.id })?.id

    /** The channels beyond [limite], the most recent first. */
    fun enTrop(ouverts: List<Ouvert>, limite: Int): List<Int> {
        val n = ouverts.size - borne(limite)
        if (n <= 0) return emptyList()
        return ouverts.sortedWith(compareByDescending<Ouvert> { it.ouvertMs }.thenByDescending { it.id }).take(n).map { it.id }
    }
}
