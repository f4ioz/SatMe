/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.Stockage
import fr.f4ioz.satcombo.sstv.ProgrammeSstv
import fr.f4ioz.satcombo.sstv.ReglesSstvPoste
import fr.f4ioz.satcombo.sstv.SstvMode
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * An SSTV picture sent through the rig: the sound made here ([ProgrammeSstv], at [cadence]), into the rig's USB card,
 * the PTT held by the rig chain SatMe already has ([EmissionPostePc]: its one client, its watchdog, its time-out, its
 * QO-100 and band guards) — as the FT8, JT65 and CW senders do. On top: [ReglesSstvPoste] (confirmation, callsign,
 * frequency, the ISS, the satellite sub-bands, the level, the time-out against the picture's length).
 *
 * **One click, one picture**: [demarre] needs the page's confirmation; once sent, the key is released and nothing else
 * starts. ARRÊT ([arrete]) or any guard releases the key at once. The demonstration never keys: it paces the sound and
 * throws it away.
 */
class EmissionSstvPostePc(
    private val stockage: Stockage,
    private val poste: Poste?,
    private val indicatif: () -> String,
    /** The rig's transmit frequency (Hz), null when unknown. */
    private val frequenceTx: () -> Long?,
    private val horloge: () -> Long = System::currentTimeMillis,
    /** True: nothing keyed, the sound paced and dropped (the demonstration). */
    private val simule: () -> Boolean = { ModeDemo.actif },
    val cadence: Int = 48_000,
) {
    /** The rig's TX as this sender sees it ([EmissionPostePc] in SatMe-PC, a fake one in the tests). */
    interface Poste {
        fun refus(): String?
        fun appuie(client: String): String?
        fun vie(client: String)
        fun relache(raison: String)
        fun tenuPar(client: String): Boolean
        fun raisonEtat(): String
        fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String?
        /** The rig chain's time-out (s). */
        fun totS(): Int
    }

    /** [EmissionPostePc] seen as a [Poste]. */
    class DuPc(private val p: EmissionPostePc) : Poste {
        override fun refus() = p.refus()
        override fun appuie(client: String) = p.appuie(client, false, "")
        override fun vie(client: String) { p.vie(client) }
        override fun relache(raison: String) = p.relache(raison)
        override fun tenuPar(client: String) = p.poste.tenuPar(client)
        override fun raisonEtat(): String = p.poste.etat.raison
        override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int) = p.sonInterne(client, pcm, n, taux)
        override fun totS() = p.totMin * 60
    }

    /** The sound's level into the rig (dB below full scale). */
    var niveauDb: Int
        get() = stockage.getInt("sstv_tx_poste_niveau", -12).coerceIn(ReglesSstvPoste.NIVEAU_MIN_DB, ReglesSstvPoste.NIVEAU_MAX_DB)
        set(v) { stockage.edit().putInt("sstv_tx_poste_niveau", v.coerceIn(ReglesSstvPoste.NIVEAU_MIN_DB, ReglesSstvPoste.NIVEAU_MAX_DB)).apply() }

    private class Envoi(val pcm: ShortArray, val mode: String, val debutSonMs: Long, val simule: Boolean, val surQuoi: String) {
        @Volatile var pousses = 0
        @Volatile var finSonMs = 0L
    }

    @Volatile private var enCours: Envoi? = null
    @Volatile var raison = ""; private set
    @Volatile var erreur = ""; private set
    /** Called once a picture is out (or cut): true when sent whole. */
    @Volatile var aLaFin: ((Boolean, String) -> Unit)? = null

    val emet: Boolean get() = enCours != null

    /** Why a [secondes]-long picture may not go out now, or null (the page shows it before any click). */
    fun refus(secondes: Double, versSatellite: Boolean, confirme: Boolean = true): String? {
        val sim = simule()
        if (!sim) {
            val p = poste ?: return "pas de poste pour émettre (Réglages › Poste et rotor)"
            p.refus()?.let { return it }
        }
        return ReglesSstvPoste.refus(ReglesSstvPoste.Demande(if (sim) frequenceTx() ?: DEMO_HZ else frequenceTx(), secondes, indicatif(), niveauDb,
            if (sim) DEMO_TOT_S else poste!!.totS(), versSatellite, confirme))
    }

    /**
     * Sends [px] in [mode] (the callsign in FSK after it when [fsk]): from a confirmed click only. Null once the key is
     * down (or the simulation started), else why not.
     */
    @Synchronized
    fun demarre(mode: SstvMode, px: IntArray, fsk: String?, confirme: Boolean, versSatellite: Boolean): String? {
        if (!confirme) return "émission non confirmée"
        if (enCours != null) return "déjà en émission"
        val prog = ProgrammeSstv(listOf(mode to px), cadence, fsk = fsk)
        refus(prog.secondes, versSatellite, confirme)?.let { erreur = it; return it }
        val pcm = ShortArray(prog.totalEchantillons.toInt())
        var o = 0
        val buf = ShortArray(4096)
        while (o < pcm.size) { val n = prog(buf); if (n <= 0) break; val k = minOf(n, pcm.size - o); System.arraycopy(buf, 0, pcm, o, k); o += k }
        val a = Math.pow(10.0, niveauDb / 20.0)
        for (i in pcm.indices) pcm[i] = Math.round(pcm[i] * a).toInt().toShort()
        val sim = simule()
        if (!sim) {
            val p = poste ?: return "pas de poste pour émettre"
            val r = runCatching { p.appuie(CLIENT) }.getOrElse { it.message ?: "erreur" }
            if (r != null) { erreur = "PTT refusé : $r"; return erreur }
        }
        val f = frequenceTx()
        enCours = Envoi(pcm, mode.name, horloge() + DELAI_PTT_MS, sim, if (f != null) "%.4f MHz".format(java.util.Locale.FRANCE, f / 1e6) else "")
        raison = ""; erreur = ""
        return null
    }

    /** ARRÊT, a guard, the page gone: the key released first. */
    @Synchronized
    fun arrete(pourquoi: String = "arrêt demandé") {
        val e = enCours ?: return
        enCours = null
        if (!e.simule) runCatching { poste?.relache("SSTV : $pourquoi") }
        raison = pourquoi
        runCatching { aLaFin?.invoke(false, pourquoi) }
    }

    /** Often (every 20 ms): the rig's guards, the sound paced to the rig, the end. */
    fun tic() {
        val e = enCours ?: return
        val t = horloge()
        if (!e.simule) {
            val p = poste ?: return arrete("pas de poste")
            p.vie(CLIENT)
            if (!p.tenuPar(CLIENT)) { arrete("PTT relâché : " + p.raisonEtat().ifBlank { "garde du poste" }); return }
        }
        if (t >= e.debutSonMs) {
            val voulu = (((t - e.debutSonMs + AVANCE_SON_MS) * cadence) / 1000).toInt().coerceAtMost(e.pcm.size)
            while (e.pousses < voulu) {
                val k = minOf(voulu - e.pousses, BLOC)
                if (!e.simule) poste!!.sonInterne(CLIENT, e.pcm.copyOfRange(e.pousses, e.pousses + k), k, cadence)?.let { err -> arrete("son vers le poste : $err"); return }
                e.pousses += k
            }
        }
        if (e.pousses >= e.pcm.size) {
            if (e.finSonMs == 0L) e.finSonMs = t
            if (t - e.finSonMs >= QUEUE_MS) fini(e)
        }
    }

    @Synchronized private fun fini(e: Envoi) {
        if (enCours !== e) return
        enCours = null
        if (!e.simule) runCatching { poste?.relache("fin de l'image SSTV") }
        raison = "image envoyée"
        runCatching { aLaFin?.invoke(true, raison) }
    }

    fun demarreBoucle() {
        thread(isDaemon = true, name = "satme-sstv-tx-poste") { while (true) { runCatching { tic() }; Thread.sleep(20) } }
    }

    fun json(): JSONObject {
        val e = enCours
        val o = JSONObject().put("emet", e != null).put("niveau", niveauDb).put("raison", raison).put("erreur", erreur)
            .put("simule", simule()).put("poste", poste != null)
            .put("mhz", frequenceTx()?.let { it / 1e6 } ?: JSONObject.NULL)
        if (e != null) o.put("progres", if (e.pcm.isEmpty()) 1.0 else e.pousses.toDouble() / e.pcm.size).put("mode", e.mode).put("sur", e.surQuoi)
            .put("dureeS", Math.round(e.pcm.size.toDouble() / cadence)).put("ecouleS", maxOf(0L, (horloge() - e.debutSonMs) / 1000))
        return o
    }

    companion object {
        const val CLIENT = "satme-sstv"
        const val DELAI_PTT_MS = 300L
        const val AVANCE_SON_MS = 80L
        const val QUEUE_MS = 300L
        const val BLOC = 960
        /** The demonstration's rig, on 2 m outside the satellite sub-band. */
        const val DEMO_HZ = 145_500_000L
        const val DEMO_TOT_S = 600
    }
}
