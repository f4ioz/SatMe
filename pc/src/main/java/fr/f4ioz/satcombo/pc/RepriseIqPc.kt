/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.sstv.DemodCanalSstv
import fr.f4ioz.satcombo.sstv.RedecodageSstv
import fr.f4ioz.satcombo.sstv.SstvMeta
import fr.f4ioz.satcombo.sstv.SstvMode
import kotlin.math.abs

/**
 * A QO-100 picture decoded again from its start, from the transponder's IQ kept ([CanauxSstvPc]'s ring), at the
 * frequency found at its end: for the decoder hearing the receiver ([SstvPc]), when its sound jumped during the
 * picture —
 * - (a) the receiver recentred on an SSTV the search found (« Aller écouter », the automatic recentring): the
 *   picture's start, heard before, is in the IQ kept;
 * - (b) its fine tuning or the LNB's calibration moved more than [SAUT_HZ] while it came;
 * - (c) its dial was stepped during the picture (the analyser's wheel, the SSTV dial): its steps added up, or where
 *   it ended, more than [SAUT_HZ] — even when the decoder followed them.
 *
 * From a picture's first line on (or from the recentring), the IQ around where the decoder listens is kept apart
 * ([CanauxSstvPc.ombre], a baseband of 11 025 S/s); at the picture's end, when its sound jumped, that baseband is
 * heard at the dial the receiver ended on ([DemodCanalSstv.son]: no jump in it), decoded again as recordings are
 * ([RedecodageSstv], the tuning error followed along the picture) and kept as its « _r2 » beside the live one
 * ([SstvPc.gardeReprise]); the gallery shows the better mark, as for any picture decoded again.
 *
 * - (c) « redécodage auto pour optimiser »: any picture ended (the main decoder's, the second one's, a channel's)
 *   whose header the ring still held when it began, its live mark under [NOTE_SUFFIT], is decoded again so too —
 *   from its header, at the tuning error the live decoder measured on its sync pulses, the error followed along the
 *   picture and its clock's error (ppm) applied.
 *
 * **Where it starts, how it is tuned, whether it is kept** (QO-100, 27/12/2026 13:05: a reprise begun on the previous
 * picture's end, its clock found 300 ppm off and its tones 101 Hz, the new picture 70 rows down): the kept band is cut
 * a little before the live picture's row 0 ([SstvMeta.SstvShot.ligne0Ms]), its header looked for there only, else
 * row 0 put on the line the pulses give nearest to it; the clock searched only near what the live decoder measured
 * ([MARGE_PPM]), the tones' error read within [MARGE_ACCORD_HZ]; and a reprise that marks lower than the live picture,
 * or sits shifted from it, is dropped ([SstvPc.jugeReprise]): the gallery never shows it instead.
 *
 * One at a time for all of them ([FILE]: one thread of the lowest priority, the others wait their turn); never in
 * the live decoders' way. Receive only.
 */
class RepriseIqPc(
    private val canaux: CanauxSstvPc,
    private val sstv: SstvPc,
    private val horloge: () -> Long = System::currentTimeMillis,
) : SstvPc.Reprise {

    /** Where the decoder listens on QO-100 now (sky Hz), null when not on the receiver ([RechercheLargeSstvPc.principalCiel]). */
    @Volatile var principalHz: () -> Long? = { null }
    /** The LNB's calibration now (Hz). */
    @Volatile var calageHz: () -> Long = { 0L }
    /** Where the work runs (one low-priority thread; the tests: at once). */
    @Volatile var execute: (Runnable) -> Unit = FILE

    private var ombre: Int? = null
    private var afc0 = 0L
    private var calage0 = 0L
    private var saut = false
    // The receiver's steps during the picture, all added up (tones' Hz), and where it listened at its start (sky Hz).
    private var bouge = 0.0
    private var principal0: Long? = null
    private var sautMs = 0L

    private fun afc(): Long = runCatching { sstv.cibleAfc(SstvPc.SDR)?.position() }.getOrNull() ?: 0L

    @Synchronized override fun debut(debutMs: Long) {
        // The picture the receiver was just moved onto, started on it (« prise en route »): its IQ kept from before the move stays.
        if (saut && ombre != null && horloge() - sautMs < PRISE_MS) return
        ombre?.let { canaux.ombreAnnule(it) }
        ombre = null; saut = false; bouge = 0.0; principal0 = null
        val hz = runCatching { principalHz() }.getOrNull() ?: return
        principal0 = hz
        ombre = canaux.ombre(hz, debutMs - AVANT_MS)
        afc0 = afc(); calage0 = runCatching { calageHz() }.getOrDefault(0L)
    }

    /**
     * (a) The receiver recentred onto [hz] (sky; null: where it listens now): the picture there began before it, in
     * the IQ kept; it is decoded again at its end.
     */
    @Synchronized fun signaleSaut(hz: Long?) {
        val h = hz ?: runCatching { principalHz() }.getOrNull() ?: return
        ombre?.let { canaux.ombreAnnule(it) }
        ombre = canaux.ombre(h, horloge() - Math.round(canaux.recul() * 1000))
        afc0 = afc(); calage0 = runCatching { calageHz() }.getOrDefault(0L)
        saut = true; sautMs = horloge()
    }

    @Synchronized override fun fin(nom: String?, shot: SstvMeta.SstvShot?, mode: SstvMode, correctionHz: Double, ppm: Double) {
        val id = ombre ?: return
        ombre = null
        val hzFin = runCatching { principalHz() }.getOrNull()
        // (c) The dial itself moved (the analyser's wheel, the SSTV dial): its steps, even when they come back, or where it ended.
        val aSaute = saut || abs(afc() - afc0) > SAUT_HZ || abs(runCatching { calageHz() }.getOrDefault(0L) - calage0) > SAUT_HZ ||
            bouge > SAUT_HZ || (hzFin != null && principal0 != null && abs(hzFin - principal0!!) > SAUT_HZ)
        saut = false; bouge = 0.0
        // Else: its header in the ring, its mark short of excellent — the gallery's mark, read on the file kept, its lost
        // rows counted: the very one the reprise is judged against (QO-100, 27/12/2026 17:28: started on the live
        // decoder's 91, judged against the gallery's 95, dropped without a word).
        val noteDirect = nom?.let { n -> runCatching { sstv.noteImage(n) }.getOrNull() }
            ?: runCatching { sstv.qualite()?.let { it.noteFinale ?: it.noteEstimee } }.getOrNull()
        val entiere = canaux.ombreEntiere(id) == true
        val auto = !aSaute && entiere && (noteDirect == null || noteDirect < NOTE_SUFFIT)
        if (!(aSaute || auto) || nom == null || shot == null || hzFin == null) {
            canaux.ombreAnnule(id)
            // Why none was tried, said beside the picture (not for a picture already excellent: nothing to say).
            if (nom != null && !aSaute && (noteDirect == null || noteDirect < NOTE_SUFFIT)) runCatching {
                sstv.noteReprise(nom, noteDirect, null, if (hzFin == null) "non tentée : le décodeur n’écoutait plus QO-100 à la fin de l’image"
                    else if (!entiere) "non tentée : l’IQ gardé ne remontait pas jusqu’à son en-tête" else "non tentée")
            }
            return
        }
        runCatching { sstv.journal(if (aSaute) "SSTV : le son de $nom a sauté pendant l’image, nouveau décodage depuis l’IQ gardé"
            else "SSTV : $nom (note ${noteDirect ?: "?"}) décodée de nouveau depuis l’IQ gardé, en-tête compris, pour l’améliorer") }
        execute(Runnable {
            runCatching {
                val b = canaux.ombreFin(id) ?: return@runCatching
                if (b.n < b.rate * 2) { sstv.journal("SSTV : $nom, trop peu d’IQ gardé pour la décoder de nouveau (${b.n / b.rate} s)")
                    sstv.noteReprise(nom, noteDirect, null, "impossible : trop peu d’IQ gardé (${b.n / b.rate} s)"); return@runCatching }
                // The stream's frequencies moved with each new calibration: followed piece by piece. Where the picture sits
                // in the kept band: where it was at its start (the receiver on it then), or where the end says (the dial
                // and the live decoder's error at the end, the calibration's moves taken back) — the one that decodes best.
                val calageFin = b.calagesApres.lastOrNull() ?: b.calage0
                val fin0 = (hzFin - b.cadranHz).toDouble() + (calageFin - b.calage0)
                val bases = listOf(0.0, fin0 + correctionHz, fin0).fold(ArrayList<Double>()) { l, x -> if (l.none { abs(it - x) < 20.0 }) l += x; l }
                // Where its row 0 sits in the kept band (samples): the live decoder's, on the same clock as the IQ kept.
                // The band cut a little before it: nothing of the picture before (its end, its pulses) is decoded.
                val l0 = if (shot.ligne0Ms > 0L) (shot.ligne0Ms - b.debutMs) * b.rate / 1000.0 else Double.NaN
                val connu = !l0.isNaN() && l0 >= 0.0 && l0 < b.n - 2.0 * b.rate
                val coupe = if (connu) (l0 - AVANT_LIGNE0_MS * b.rate / 1000.0).toInt().coerceIn(0, b.n) else 0
                // Its clock: what the live decoder measured, give or take a little (unknown: within its own threshold).
                val centre = if (ppm.isNaN()) 0.0 else ppm
                val rayon = if (ppm.isNaN()) RAYON_INCONNU_PPM else MARGE_PPM
                val o = RedecodageSstv.optionsPour(0.0, centre, rayon, MARGE_ACCORD_HZ, if (connu) l0 - coupe else Double.NaN)
                var r: RedecodageSstv.Resultat? = null; var pcm = ShortArray(0); var kr = 0.0
                for (k in bases) {
                    val p = DemodCanalSstv.son(b.bi, b.bq, b.n, b.rate, k, b.ruptures, DoubleArray(b.ruptures.size) { k + (b.calage0 - b.calagesApres[it]) })
                        .let { if (coupe > 0) it.copyOfRange(coupe, it.size) else it }
                    val x = runCatching { RedecodageSstv.decode(p, b.rate, mode, o) }.getOrNull() ?: continue
                    if (r == null || x.syncs > r.syncs) { r = x; pcm = p; kr = k }
                }
                if (r == null) { sstv.journal("SSTV : $nom, aucune image retrouvée dans l’IQ gardé (${b.n / b.rate} s)")
                    sstv.noteReprise(nom, noteDirect, null, "impossible : aucune image retrouvée dans l’IQ gardé"); return@runCatching }
                // Worse than the live picture, or shifted from it: dropped, never shown instead of it — and said so.
                val v = runCatching { sstv.verdictReprise(shot, r) }.getOrNull()
                val non = v?.raison
                if (non != null) { sstv.journal("SSTV : $nom, nouveau décodage depuis l’IQ écarté : $non")
                    sstv.noteReprise(nom, v?.noteDirect, v?.noteReprise, "écartée : $non"); return@runCatching }
                // Its frequency: where it was at its start.
                val hz = b.cadranHz + Math.round(kr + r.ecartHz)
                val n = sstv.gardeReprise(shot, r, pcm, b.rate, hz)
                sstv.noteReprise(nom, v?.noteDirect ?: noteDirect, v?.noteReprise, if (n != null) "gardée : $n" + (v?.noteReprise?.let { " (note $it" + (v?.noteDirect?.let { d -> " contre $d" } ?: "") + ")" } ?: "")
                    else "impossible : fichier non écrit")
                runCatching { sstv.journal("SSTV : $nom décodée de nouveau depuis l’IQ gardé, à ${RechercheLargeSstvPc.mhz(hz)} MHz" + (n?.let { " ($it)" } ?: "")) }
            }.onFailure { e -> runCatching { sstv.journal("SSTV : $nom, nouveau décodage depuis l’IQ impossible : " + (e.message ?: e.javaClass.simpleName))
                sstv.noteReprise(nom, noteDirect, null, "impossible : " + (e.message ?: e.javaClass.simpleName)) } }
        })
    }

    @Synchronized override fun annule() {
        ombre?.let { canaux.ombreAnnule(it) }
        ombre = null; saut = false; bouge = 0.0
    }

    /** (c) The receiver stepped during the picture (the decoder followed it, [fr.f4ioz.satcombo.sstv.SuiviVfoSstv]). */
    @Synchronized override fun mouvement(hz: Double) { bouge += abs(hz) }

    companion object {
        /** The fine tuning or the calibration moved more than this during a picture: its sound jumped. */
        const val SAUT_HZ = 60L
        /** The IQ kept from this long before the picture's first line (its header). */
        const val AVANT_MS = 3_000L
        /** The kept band cut this long before the live picture's row 0 (its header and a margin for the clocks). */
        const val AVANT_LIGNE0_MS = 3_500L
        /** The clock searched this far each side of what the live decoder measured, ppm (sound card and receiver differ a little). */
        const val MARGE_PPM = 150.0
        /** The live decoder measured no clock: searched this far each side of none, ppm (its own correction threshold). */
        const val RAYON_INCONNU_PPM = 1_000.0
        /** The tones' error read on the pulses within this, Hz: the band is heard where the live decoder found the picture. */
        const val MARGE_ACCORD_HZ = 50.0
        /** A picture starting this soon after a recentring is the one moved onto: its IQ kept from before is not dropped. */
        const val PRISE_MS = 10_000L
        /** A live picture marked this or more is not decoded again (c). */
        const val NOTE_SUFFIT = 97
        /** The pictures decoded again, one at a time, all decoders together. */
        val FILE: (Runnable) -> Unit by lazy { fr.f4ioz.satcombo.sstv.RedecodageAuto.filBas("sstv-reprise-iq") }
    }
}
