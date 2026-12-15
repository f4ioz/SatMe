/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.CivController
import fr.f4ioz.satcombo.cat.Ic9700Sim
import fr.f4ioz.satcombo.cat.PosteCat
import fr.f4ioz.satcombo.cat.PosteCatCiv
import fr.f4ioz.satcombo.data.SatPosition
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.domain.DecalageAudio
import fr.f4ioz.satcombo.domain.Doppler
import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.domain.Ft8Signal
import fr.f4ioz.satcombo.ft.EnregistrementFt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * FT4 at a pass's closest point (RS-44, 11 December 2026: nothing decoded above ~28 Hz/s). The loop used the position of the
 * last second, published late when the station was busy, so the rig was moved by steps of tens of Hz, more than one FT4 tone
 * (20.83 Hz). A synthetic pass on a simulated IC-9700, with the position refreshed every second but 0 to 1.5 s late, and loop
 * rounds as slow as the real CI-V (45 ms a frame, plus the other reads of the round):
 *  - before: the downlink written from that position;
 *  - after: aimed by the range rate of the instant ([MondeCat.vitesseRadialeA]) half a write ahead, and the gap left taken
 *    out of the decoder's audio ([StationCat.decalageAudioHz]).
 */
class StationCatDopplerFinTest {

    /** RS-44 like: linear, inverting, V up, U down. */
    private val lineaire = Transmitter("Linear transponder", "USB", 145_935_000L, 145_995_000L,
        435_610_000L, 435_670_000L, invert = true, alive = true, type = "Transponder")

    private val repos = 435_640_000L
    private val v = 7.0
    private val tca = 1_000_000_000L

    private class Monde(val poste: PosteCat, val t: Transmitter, var repos: Long?) : MondeCat {
        var rrTic = 0.0
        var frais: ((Long) -> Double)? = null
        override fun vitesseRadialeA(tMs: Long) = frais?.invoke(tMs)
        override fun dopplerFin() = true
        override fun connecte() = true
        override fun poste() = poste
        override fun emetSeul() = false
        override fun aprsEnEmission() = false
        override fun satellite() = SatPosition(180.0, 40.0, 1500.0, rrTic, 1300.0, 0.0, 0.0, true)
        override fun catnum() = 44909
        override fun transpondeur() = t
        override fun sousHorizonAussi() = false
        override fun calibrationHz() = 0L
        override fun decalageTxHz() = 0L
        override fun poseDecalageTx(hz: Long) {}
        override fun decalageRxHz() = 0L
        override fun modeCw() = false
        override fun maintienDoppler() = false
        override fun dopplerRx() = true
        override fun moletteTxDecalage() = false
        override fun txSuitVite() = false
        override fun modelePoste() = "IC9700"
        override fun inversionForcee(): Boolean? = null
        override fun ctcssChoisi() = 0
        override fun ctcssAuto() = true
        override fun repos() = repos
        override fun poseRepos(hz: Long) { repos = hz }
        override fun posteRx(satHz: Long) = satHz
        override fun satDepuisPoste(posteHz: Long) = posteHz
        override fun posteTx(satHz: Long) = satHz
        override fun satDepuisPosteTx(posteHz: Long) = posteHz
    }

    /** What a simulated pass left: the dial after each round (when the rig had it), the uplink, and the loop. */
    private class Passe(val tours: List<Long>, val dial: List<Long>, val montee: List<Long>, val ecritures: Int,
                        val st: StationCat, val distanceKm: Double, val latenceMs: Long)

    private fun rr(tMs: Long, d: Double): Double { val s = (tMs - tca) / 1000.0; return v * v * s / sqrt(d * d + v * v * s * s) }
    private fun ideale(tMs: Long, d: Double): Double = repos * (1.0 - rr(tMs, d) / Doppler.C_KM_S)

    /**
     * From 90 s before the closest point to 28 s after, its Doppler moving [picHzS] at the most. [coutCiv]: each round lasts as long as its
     * frames (45 ms each) plus 100 ms of pause and 50–250 ms of other reads; false: rounds of fixed random lengths, whatever is
     * written (to compare two runs round for round).
     */
    private fun passe(frais: Boolean, picHzS: Double, graine: Long, coutCiv: Boolean = true, latenceMs: Long = LATENCE_MS): Passe = runBlocking {
        val d = repos * v * v / (picHzS * Doppler.C_KM_S)
        val sim = Ic9700Sim()
        val civ = CivController().apply { pacingMs = 0L; attach(sim) }
        val m = Monde(PosteCatCiv(civ), lineaire, repos)
        if (frais) m.frais = { rr(it, d) }
        var t = tca - 90_000L
        val st = StationCat(m, horloge = { t })
        val r = java.util.Random(graine)
        // The position: computed every second plus a stall, published a little after.
        var calcule = t; var publie = t
        m.rrTic = rr(t, d)
        val tours = ArrayList<Long>(); val dial = ArrayList<Long>(); val montee = ArrayList<Long>()
        var ecritures = 0
        // The decoder's gaps are kept a minute: the run ends soon after the window measured.
        while (t < tca + 28_000L) {
            while (publie <= t) {
                m.rrTic = rr(calcule, d)
                calcule = publie + 1000L + (if (r.nextDouble() < 0.35) r.nextInt(1500) else 0)
                publie = calcule + r.nextInt(300)
            }
            val avant = sim.received.size
            st.tour()
            val recus = sim.received.subList(avant, sim.received.size)
            if (recus.any { it.size > 4 && (it[4].toInt() and 0xFF) == 0x05 }) ecritures++
            tours += t; dial += sim.mainHz; montee += sim.subHz
            t += 100L + 50 + r.nextInt(200) + (if (coutCiv) recus.size * 45L else 0L)
        }
        Passe(tours, dial, montee, ecritures, st, d, latenceMs)
    }

    /** The dial at [tMs]: the last round's value, the rig having it [Passe.latenceMs] after the round began. */
    private fun Passe.dialA(tMs: Long): Long? {
        var i = -1
        for (k in tours.indices) { if (tours[k] + latenceMs <= tMs) i = k else break }
        return if (i < 0) null else dial[i]
    }

    private class Mesure(val marcheMaxHz: Double, val marcheMoyHz: Double, val ecartMaxHz: Double, val residuMaxHz: Double, val ecrituresParS: Double, val residuHorsPct: Double)

    /** Over ±[fenetreS] around the closest point: the dial's steps, its gap to the ideal, what is left after the decoder's correction. */
    private fun Passe.mesure(fenetreS: Int = 27): Mesure {
        val de = tca - fenetreS * 1000L; val a = tca + fenetreS * 1000L
        val marches = ArrayList<Double>()
        for (k in 1 until tours.size) if (tours[k] in de..a && dial[k] != dial[k - 1]) marches += abs((dial[k] - dial[k - 1]).toDouble())
        var ecart = 0.0; var residu = 0.0; var n = 0; var hors = 0
        var tMs = de
        while (tMs <= a) {
            val dl = dialA(tMs)
            if (dl != null) {
                // USB: the audio moves against the dial.
                val vu = -(dl - ideale(tMs, distanceKm))
                ecart = maxOf(ecart, abs(vu))
                val r = abs(vu + (st.decalageAudioHz(tMs) ?: 0.0))
                residu = maxOf(residu, r); n++; if (r > 3.0) hors++
            }
            tMs += 10L
        }
        val parS = ecritures / ((tours.last() - tours.first()) / 1000.0)
        return Mesure(marches.maxOrNull() ?: 0.0, if (marches.isEmpty()) 0.0 else marches.average(), ecart, residu, parS, 100.0 * hors / maxOf(1, n))
    }

    private fun Mesure.texte() = String.format(java.util.Locale.US, "marche max %.1f Hz (moy. %.1f), écart max %.1f Hz, résidu décodeur max %.1f Hz (%.1f %% du temps > 3 Hz), %.2f écritures/s",
        marcheMaxHz, marcheMoyHz, ecartMaxHz, residuMaxHz, residuHorsPct, ecrituresParS)

    /**
     * Stage 1 (the dial) and stage 3 (the decoder's copy). Measured on 11/12 rounds of ~0.5 s at the fastest (2 writes a second):
     * the steps are the Doppler's rate times the round, about one tone at 40 Hz/s; aimed half a write ahead, the dial stays within
     * a tone of the ideal instead of up to six. What is left is taken out of the decoder's copy exactly when the loop's clock
     * and the sound agree (residual 0); [le_ft4_se_lit_au_plus_proche] shows how much disagreement it bears.
     */
    @Test
    fun au_plus_proche_le_poste_suit_et_le_decodeur_n_a_plus_de_marche() {
        for (pic in listOf(40.0, 80.0)) {
            val avant = (1L..3L).map { passe(false, pic, it).mesure() }
            val apres = (1L..3L).map { passe(true, pic, it).mesure() }
            val cale = (1L..3L).map { passe(true, pic, it, latenceMs = 0L).mesure() }
            println("pic $pic Hz/s, avant : " + avant.joinToString(" | ") { it.texte() })
            println("pic $pic Hz/s, après (latence $LATENCE_MS ms) : " + apres.joinToString(" | ") { it.texte() })
            println("pic $pic Hz/s, après (latence 0) : " + cale.joinToString(" | ") { it.texte() })
            // Before: steps of more than one tone, the dial several tones off.
            assertTrue("avant, marche > un ton", avant.all { it.marcheMaxHz > TON_FT4 })
            assertTrue("avant, écart > 2 tons", avant.all { it.ecartMaxHz > 2 * TON_FT4 })
            // After: the dial four times closer to the ideal; within a tone at 40 Hz/s.
            for (k in 0..2) assertTrue("après, écart ÷ 4", apres[k].ecartMaxHz < avant[k].ecartMaxHz / 4)
            if (pic == 40.0) assertTrue("après, écart < un ton", apres.all { it.ecartMaxHz < TON_FT4 })
            // The decoder's copy: no step left when the clocks agree.
            assertTrue("résidu, horloges d'accord", cale.all { it.residuMaxHz < 1.0 })
            // The CAT's load: three writes (pairs) a second at the most.
            assertTrue("charge CAT", (apres + cale).all { it.ecrituresParS <= 3.0 })
        }
    }

    /** The uplink, round for round, is the same with or without the fine aim: only the downlink's value changes. */
    @Test
    fun la_montee_ne_change_pas() {
        for (g in 1L..3L) {
            val a = passe(false, 40.0, g, coutCiv = false)
            val b = passe(true, 40.0, g, coutCiv = false)
            assertEquals(a.tours, b.tours)
            assertEquals("montée, tour par tour", a.montee, b.montee)
            assertTrue("la descente, elle, change", a.dial != b.dial)
        }
    }

    /**
     * The decoder's bench: an FT4 slot at the closest point (40 Hz/s), its audio moved by the steps the rig really made in the
     * simulated pass. Before (old loop) and after stage 1 alone, then with the steps taken out ([DecalageAudio]).
     */
    @Test
    fun le_ft4_se_lit_au_plus_proche() {
        val texte = "CQ F5LMG IN88"
        val avant = passe(false, 40.0, 7L)
        val apres = passe(true, 40.0, 7L)
        fun lus(p: Passe, corrige: Boolean): Int = (0 until 6).count { k ->
            val debut = tca - 12_000L + k * 3_750L
            val decale: (Double) -> Double = { s -> val tMs = debut + Math.round(s * 1000.0); -((p.dialA(tMs) ?: repos) - ideale(tMs, p.distanceKm)) }
            val a = EnregistrementFt.fabrique(debut, 7.5, 12_000, listOf(EnregistrementFt.Emission(texte, "FT4", debut, 1500.0, -12.0, 0.5)),
                graine = 11L + k, decalage = decale)
            val b = if (corrige) DecalageAudio.applique(a, 12_000.0, debut, p.st::decalageAudioHz) else a
            Ft8Decodeur.decode(b, 12_000.0, Ft8Signal.FT4, profondeur = Ft8Decodeur.Profondeur.PROFONDE).any { it.message.brut == texte }
        }
        val l0 = lus(avant, false); val l1 = lus(apres, false); val l2 = lus(apres, true)
        // How far the sound may be off the loop's clock: the write's instant against the samples' (the slots' « calage »).
        val parRetard = listOf(0L, 20L, 60L, 100L).associateWith { lus(passe(true, 40.0, 7L, latenceMs = it), true) }
        // Control: no steps at all.
        val propre = (0 until 3).count { k -> val debut = tca + k * 7_500L
            val a = EnregistrementFt.fabrique(debut, 7.5, 12_000, listOf(EnregistrementFt.Emission(texte, "FT4", debut, 1500.0, -12.0, 0.5)), graine = 11L + k)
            Ft8Decodeur.decode(a, 12_000.0, Ft8Signal.FT4, profondeur = Ft8Decodeur.Profondeur.PROFONDE).any { it.message.brut == texte } }
        println("FT4 à 40 Hz/s, −12 dB, 6 tranches (latence $LATENCE_MS ms) : avant $l0, étage 1 seul $l1, étages 1+3 $l2 ; " +
            "étages 1+3 selon le retard du son " + parRetard + " ; témoin sans marche $propre/3")
        assertEquals("témoin", 3, propre)
        assertTrue("avant: guère lu", l0 <= 1)
        assertTrue("étages 1+3: lu", l2 >= 5)
        assertTrue("jusqu'à 60 ms de retard", parRetard.filterKeys { it <= 60L }.values.all { it >= 5 })
    }

    /**
     * The same bench with the sound dated as SatMe-PC dates it (12/12/2026): the card's blocks of 42.7 ms (the sawtooth measured)
     * at 23 998.9 Hz real, arriving with a realistic jitter, 19 minutes into the listening. Each slot's origin given to the
     * correction is off the truth by what each way of dating gives: before, the boundary (FT8, or FT4 without its lead-in);
     * samples counted from the start; after, [fr.f4ioz.satcombo.domain.HorlogeSon].
     */
    @Test
    fun le_ft4_se_lit_avec_le_son_date_par_l_horloge_du_son() {
        val texte = "CQ F5LMG IN88"
        val p = passe(true, 40.0, 7L)
        val flux = fr.f4ioz.satcombo.domain.HorlogeSonTest.flux(20 * 60.0, parBloc = 1024)
        val h = fr.f4ioz.satcombo.domain.HorlogeSon(fr.f4ioz.satcombo.domain.HorlogeSonTest.NOMINALE)
        val t0 = flux.arrivee[0] - flux.parBloc * 1000.0 / fr.f4ioz.satcombo.domain.HorlogeSonTest.NOMINALE
        val ancien = ArrayList<Double>(); val compte = ArrayList<Double>(); val nouveau = ArrayList<Double>()
        var numero = -1L
        for (k in flux.fin.indices) {
            h.bloc(flux.parBloc, flux.arrivee[k])
            val n = flux.arrivee[k] / 7_500L
            if (n == numero) continue
            numero = n
            if (flux.fin[k] - flux.fin[0] < 19 * 60_000.0 || ancien.size >= 6) continue
            ancien += n * 7_500.0 - flux.fin[k]
            compte += t0 + (k + 1) * flux.parBloc * 1000.0 / fr.f4ioz.satcombo.domain.HorlogeSonTest.NOMINALE - flux.fin[k]
            nouveau += h.instantMs((k + 1L) * flux.parBloc)!! - flux.fin[k]
        }
        fun lus(erreurs: List<Double>): Int = (0 until 6).count { k ->
            val debut = tca - 12_000L + k * 3_750L
            val decale: (Double) -> Double = { s -> val tMs = debut + Math.round(s * 1000.0); -((p.dialA(tMs) ?: repos) - ideale(tMs, p.distanceKm)) }
            val a = EnregistrementFt.fabrique(debut, 7.5, 12_000, listOf(EnregistrementFt.Emission(texte, "FT4", debut, 1500.0, -12.0, 0.5)),
                graine = 11L + k, decalage = decale)
            val b = DecalageAudio.applique(a, 12_000.0, debut + Math.round(erreurs[k]), p.st::decalageAudioHz)
            Ft8Decodeur.decode(b, 12_000.0, Ft8Signal.FT4, profondeur = Ft8Decodeur.Profondeur.PROFONDE).any { it.message.brut == texte }
        }
        fun ms(l: List<Double>) = l.joinToString(" ") { String.format(java.util.Locale.US, "%.0f", it) }
        val l0 = lus(ancien); val l1 = lus(compte); val l2 = lus(nouveau)
        println("FT4 à 40 Hz/s, −12 dB, son daté à 19 min : avant (limite) $l0/6 [${ms(ancien)} ms], " +
            "échantillons comptés $l1/6 [${ms(compte)} ms], HorlogeSon $l2/6 [${ms(nouveau)} ms]")
        assertTrue("HorlogeSon: lu", l2 >= 5)
        assertTrue("HorlogeSon: pas moins que la limite", l2 >= l0)
    }

    companion object {
        const val TON_FT4 = 20.833
        /** The rig has a write this long after the loop noted it (unknown to the loop; it notes the time once the rig acknowledged). */
        const val LATENCE_MS = 30L
    }
}
