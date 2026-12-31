/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.GardeQo100
import fr.f4ioz.satcombo.domain.SstvQo100
import fr.f4ioz.satcombo.domain.TableConversion
import fr.f4ioz.satcombo.domain.TraficQo100
import fr.f4ioz.satcombo.domain.UsageConversion
import org.json.JSONArray
import org.json.JSONObject

/**
 * SSTV off QO-100 in one gesture, with what exists already: the cockpit's
 * reception ([TraficQo100Pc]: the receiver started on QO-100, USB, its sound
 * to the decoders), the pilot's dial and calibration, the SSTV decoder. And
 * the receiving chain said in words: which receiver, its LNB's oscillator,
 * where it is tuned, the calibration.
 *
 * Receives only: nothing here transmits, writes the rig or touches a
 * transmit chain (the dial is set as « proposed »: no uplink is sent).
 */
class SstvQo100Pc(private val station: StationPc, private val sdr: SdrPc?, private val son: SonStation?,
                  private val trafic: TraficQo100Pc?, private val qo100: Qo100Pc?) {

    /** The dial the operator kept for pictures (sky Hz; 0: [SstvQo100.CADRAN_DEFAUT_HZ]). */
    var cadranGarde: Long
        get() = station.stockage.getLong(CLE_CADRAN, 0L)
        set(v) { station.stockage.edit().putLong(CLE_CADRAN, v).apply() }

    private fun cadranVoulu(): Long {
        val q = station.qo100.etat.value
        return SstvQo100.cadran(q.descenteHz, if (q.aLaCle) station.settings.qo100ModeCarnet else "", cadranGarde)
    }

    /** The receiver's name with what tells it from another: its tuner, its serial number or its address. */
    private fun recepteur(d: SdrPc): String {
        val e = d.etat.value
        val (nom, qui) = when (d.recepteur) {
            SdrPc.PLUTO -> "ADALM-PLUTO" to d.plutoHote
            SdrPc.BLADERF -> "bladeRF 2.0" to d.infoBladerf.carte?.serie?.takeIf { it.isNotBlank() }?.let { "n° $it" }.orEmpty()
            SdrPc.BB60 -> "Signal Hound BB60" to d.bb60Serie.takeIf { it > 0 }?.let { "n° $it" }.orEmpty()
            SdrPc.NOEUD -> "SDR du SatMe-Node" to ""
            SdrPc.FI_POSTE -> "FI de l'IC-9700" to ""
            SdrPc.FICHIER -> "Fichier I/Q (relecture)" to ""
            SdrPc.GENERATEUR -> "Générateur d'essai (aucun matériel)" to ""
            // rtl_tcp gives the tuner, never the dongle's serial number: its address tells which one it is.
            else -> "clé RTL-SDR" to "rtl_tcp ${d.hote}:${d.port}"
        }
        return listOf(nom, e.tuner.takeIf { it.isNotBlank() && !nom.startsWith(it) && it != nom }.orEmpty(), qui).filter { it.isNotBlank() }.distinct().joinToString(" · ")
    }

    /** The state for the page: the chain, whether it is ready, where pictures are tuned, what the decoder hears. */
    fun json(): JSONObject {
        val q = station.qo100.etat.value
        val cadran = cadranVoulu()
        val ciel = cadran + q.calageHz
        val bande = TableConversion.bande(station.bandes(), ciel, UsageConversion.SDR)
        // No hardware (generator, recording) or the rig's IF: no LNB in front, the receiver is where the sky is.
        val direct = sdr != null && (sdr.fictif || sdr.recepteur in setOf(SdrPc.GENERATEUR, SdrPc.FICHIER, SdrPc.FI_POSTE))
        val ol = if (direct) 0L else bande?.olHz ?: 0L
        val inverse = !direct && bande?.inverse == true
        val accord = SstvQo100.accordRecepteur(cadran, q.calageHz, ol, inverse)
        val r = SstvQo100.reglage(sdr != null, ol, accord, if (direct) 0L..Long.MAX_VALUE else sdr?.gammeHz ?: LongRange.EMPTY)
        val actif = sdr?.etat?.value?.actif == true
        val recoit = actif && q.aLaCle
        val x = son?.sstv
        val parSdr = x != null && (x.sourceActive == SstvPc.SDR || (x.sourceActive == SstvPc.CARTE && son?.son?.etat?.value?.appareil == SdrPc.NOM_SOURCE))
        val auto = qo100?.auto
        val ecart = qo100?.suivi?.dernier?.takeIf { System.currentTimeMillis() - it.t < 60_000L }?.let { Math.round(it.ecartHz) }
        val nom = sdr?.let { recepteur(it) }.orEmpty()
        val o = JSONObject().put("present", sdr != null).put("reglage", r.name.lowercase()).put("conseil", SstvQo100.conseil(r, accord))
            .put("recepteur", nom).put("actif", actif).put("recoit", recoit)
            .put("ol", ol).put("inverse", inverse).put("ligne", if (direct) "" else bande?.nom.orEmpty()).put("direct", direct)
            .put("accord", accord).put("calage", q.calageHz).put("calageAuto", auto ?: JSONObject.NULL).put("ecartBalise", ecart ?: JSONObject.NULL)
            .put("cadran", cadran).put("cadranActuel", q.descenteHz).put("cadranGarde", cadranGarde).put("cadranDefaut", SstvQo100.CADRAN_DEFAUT_HZ)
            .put("surCadran", recoit && q.descenteHz == cadran).put("largeur", SstvQo100.LARGEUR_HZ)
            .put("mode", sdr?.takeIf { recoit }?.modeEffectif().orEmpty())
            .put("sstv", x?.actif == true).put("source", x?.source.orEmpty()).put("sourceSdr", recoit && (parSdr || x?.paralleleEcoute() == true))
            .put("geste", x?.gesteQo100 == true || son?.sstvQo100?.demandeQo100 == true)
            .put("raison", if (!recoit) "" else if (x?.paralleleEcoute() == true) "décodeur « QO-100 en parallèle », le principal reste libre pour les passages" else x?.raisonQo100().orEmpty())
            .put("chaine", if (sdr == null) "" else SstvQo100.ligne(nom, ol, inverse, accord, q.calageHz, auto))
        if (son != null) o.put("parallele", parallele(son, recoit))
        // The main decoder's marks (one source: the gallery's once kept, the live estimate beside it) and its reprise's outcome.
        x?.let { o.put("principalNotes", it.notesJson()) }
        // « Tout le transpondeur »: a picture seen elsewhere on QO-100, for the « QO-100 en parallèle » card.
        son?.rechercheLarge?.let { o.put("large", it.json()) }
        // « Canaux SSTV simultanés »: the channels open, for their small cards.
        son?.canauxSstv?.let { o.put("canaux", it.json()) }
        return o
    }

    /**
     * « QO-100 en parallèle » for its card: on, hearing QO-100 now, or why not (the main decoder on it itself), the
     * picture under way, the last one, its continuous recording.
     */
    private fun parallele(s: SonStation, recoit: Boolean): JSONObject {
        val p = s.sstvQo100
        val e = p.etat.value
        val ec = p.ecoute()
        val principal = s.sstv
        // The main decoder on QO-100 itself: the receiver's sound, directly or through the card that is the receiver.
        val principalQo = recoit && principal.actif && (principal.sourceActive == SstvPc.SDR ||
            (principal.sourceActive == SstvPc.CARTE && runCatching { principal.carteEstLaCle() }.getOrDefault(false))) &&
            principal.ecoute().depuisMs in 0..SstvPc.SON_VU_MS
        return JSONObject().put("actif", p.actif).put("sstv", principal.actif).put("ecoute", principal.paralleleEcoute())
            .put("principal", principalQo).put("demande", p.demandeQo100)
            .put("mode", e.mode).put("lignes", e.lignes).put("hauteur", e.hauteur).put("progres", ec.progres.toDouble())
            .put("niveau", ec.niveau.toDouble()).put("version", e.version).put("gardees", e.gardees).put("erreur", e.erreur)
            .put("derniere", e.derniere).put("derniereMs", p.derniereImageMs)
            .put("enregistrement", s.continuQo100Nom)
            .put("notes", p.notesJson())
    }

    /**
     * « SSTV QO-100 »: the reception started on QO-100 (the cockpit's own gesture), the dial on the pictures' frequency
     * (the calibration on the beacon applied by the pilot, as for any dial), USB, a width for pictures, the SSTV decoder on
     * and fed by the receiver. What was done is said line by line; `ok` false with the reason when the receiver does not start.
     */
    @Synchronized fun ecoute(): JSONObject {
        val d = sdr ?: return JSONObject().put("ok", false).put("erreur", SstvQo100.conseil(SstvQo100.Reglage.SANS_RECEPTEUR, 0L))
        val t = trafic ?: return JSONObject().put("ok", false).put("erreur", "le cockpit QO-100 n'est pas disponible ici")
        val s = son ?: return JSONObject().put("ok", false).put("erreur", "pas de décodeur SSTV ici")
        val avant = json()
        if (avant.getString("reglage") != "pret") return JSONObject().put("ok", false).put("erreur", avant.getString("conseil")).put("reglage", avant.getString("reglage"))
        val fait = mutableListOf<String>()
        val cadran = cadranVoulu()
        // Proposed, not tuned by hand: the dial is heard, no uplink is written anywhere.
        station.qo100.descente(cadran, GardeQo100.Origine.PROPOSEE)
        t.demarre()?.let { return JSONObject().put("ok", false).put("erreur", it) }
        // USB whatever the mode chosen before (LSB, NFM would give no picture).
        if (d.modeEffectif() != "USB") d.modeChoisi = "USB"
        val largeur = SstvQo100.largeur(station.settings.sdrBandwidthHz)
        if (station.settings.sdrBandwidthHz != largeur) station.settings.sdrBandwidthHz = largeur
        station.settings.qo100ModeCarnet = SstvQo100.MODE_CARNET
        fait += "réception QO-100 par " + recepteur(d)
        fait += "cadran " + TraficQo100.khz(cadran) + " MHz, USB, " + largeur + " Hz"
        val q = station.qo100.etat.value
        fait += "calage du LNB : " + (if (q.calageHz > 0) "+" else "") + q.calageHz + " Hz" +
            (if (qo100?.auto == true) ", tenu sur la balise" else ", non suivi (Calage › Calage automatique)")
        // « QO-100 en parallèle »: the second decoder takes QO-100, the main one stays free for the passes.
        val par = s.sstvQo100.actif
        if (par) s.sstvQo100.demandeQo100 = true else s.sstv.gesteQo100 = true
        if (!s.sstvActif) s.sstvActif = true
        fait += if (!par) "décodeur SSTV en marche, à l'écoute du récepteur" + (if (s.sstv.source == SstvPc.CARTE) " (le réglage « carte son » est gardé pour la suite)" else "")
            else if (s.sstv.source == SstvPc.SDR) "décodeur SSTV en marche sur le récepteur (source « clé SDR » choisie)"
            else "décodeur « QO-100 en parallèle » à l'écoute du récepteur, le décodeur principal reste libre pour les passages"
        return JSONObject().put("ok", true).put("fait", JSONArray(fait)).put("cadran", cadran)
    }

    /** « Garder ce cadran »: where QO-100 is tuned now becomes the pictures' dial (0 or outside the transponder: back to the default). */
    fun garde(hz: Long?): JSONObject {
        val v = hz ?: station.qo100.etat.value.descenteHz
        cadranGarde = if (v > 0L && fr.f4ioz.satcombo.domain.Qo100.NB.contientDescente(v)) v else 0L
        return JSONObject().put("ok", true).put("cadranGarde", cadranGarde)
    }

    companion object {
        const val CLE_CADRAN = "pc_qo100_sstv_hz"
    }
}
