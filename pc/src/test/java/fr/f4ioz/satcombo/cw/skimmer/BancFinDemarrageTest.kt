/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The fine decoder alone (the channel and the fast decoder's speed read once, the frames kept), on the real clips and on
 * the large bench's made-up scenes: how fast it learns the sender. `BANC_FIN_N` scenes per set (default 40).
 */
class BancFinDemarrageTest {
    private class Trames(val h: FloatArray, val point: Double)

    private fun trames(iq: FloatArray, hz: Double): Trames {
        val rapide = DecodeurRapide({ _, _ -> }, 20.0)
        val canal = CanalCw()
        val c = CanaliseurCw(BancCw.FS)
        val buf = FloatArray(CanaliseurCw.N_CANAL)
        val suiveur = BancCw.Suiveur(hz, c)
        var point = 0.0
        val tr = ArrayList<Float>()
        c.echantillons(iq, iq.size / 2) {
            suiveur.bloc(buf)
            canal.echantillons(suiveur.classique, 0, CanaliseurCw.N_CANAL / 2) { p -> rapide.trame(p); tr += p; if (point == 0.0 && rapide.fiable) point = rapide.pointTrames }
            canal.suisPoint(rapide.pointTrames, rapide.verrouille)
        }
        return Trames(tr.toFloatArray(), point)
    }

    private fun lisFin(t: Trames): String {
        val sb = StringBuilder()
        val fine = DecodeurFin({ c, _ -> sb.append(c) }, DecodeurFin.choisisPoint(t.h, indice = t.point.takeIf { it > 0 }))
        fine.amorce(t.h)
        for (p in t.h) fine.trame(p)
        fine.purge()
        return sb.toString()
    }

    private fun lisRapide(t: Trames): String {
        val sb = StringBuilder()
        val r = DecodeurRapide({ c, _ -> sb.append(c) }, 20.0)
        for (p in t.h) r.trame(p)
        return sb.toString()
    }

    private class Ens(val nom: String) {
        val m = BancCw.Mesure(); val r = BancCw.Mesure()
    }

    private fun ens(nom: String, items: List<Triple<String, Trames, Pair<String?, List<String>>>>, detail: Boolean) {
        val e = Ens(nom)
        for ((id, t, ref) in items) {
            val f = lisFin(t); val r = lisRapide(t)
            val mf = BancCw.mesure(f, ref.first, ref.second); val mr = BancCw.mesure(r, ref.first, ref.second)
            e.m.ajoute(mf); e.r.ajoute(mr)
            if (detail && mf.cer() > 0.9) println("  LONG $id\n   REF ${ref.first}\n   FIN ${BancCw.normalise(f)}")
            if (detail) println("  SC %-45s FIN %5.1f RAP %5.1f".format(id, 100 * mf.cer(), 100 * mr.cer()) + (if (ref.first!!.length < 80) " | REF ${ref.first} | FIN ${BancCw.normalise(f)} | RAP ${BancCw.normalise(r)}" else ""))
        }
        println("FINDEM %-12s fin CER %5.1f %% indicatifs %d/%d faux %d | rapide CER %5.1f %% indicatifs %d/%d".format(nom, 100 * e.m.cer(), e.m.appelsOk, e.m.appels, e.m.faux, 100 * e.r.cer(), e.r.appelsOk, e.r.appels))
    }

    @Test fun mesure() {
        val clips = BancCw.clipsReels()
        assumeTrue(clips.isNotEmpty())
        ens("reels", clips.map { Triple(it.id, trames(it.iq, it.hz), it.ref to it.appels) }, true)
        val n = (System.getenv("BANC_FIN_N") ?: "40").toInt()
        val g = BancCwGrandTest()
        val jeux = (System.getenv("BANC_FIN_JEU") ?: "reglage,validation").split(',')
        if ("reglage" in jeux) ens("reglage", (0 until n).map { 1000L + 13 * it }.map { s -> g.scene(s).let { Triple(it.id, trames(it.iq, 700.0), it.ref to it.appels) } }, System.getenv("BANC_FIN_DETAIL") == "1")
        if ("profond" in jeux) ens("profond", (0 until n / 2).map { 5000L + 11 * it }.map { s -> g.scene(s, true).let { Triple(it.id, trames(it.iq, 700.0), it.ref to it.appels) } }, false)
        if ("validation" in jeux) ens("validation", (0 until n).map { 70000L + 17 * it }.map { s -> g.scene(s).let { Triple(it.id, trames(it.iq, 700.0), it.ref to it.appels) } }, false)
    }
}
