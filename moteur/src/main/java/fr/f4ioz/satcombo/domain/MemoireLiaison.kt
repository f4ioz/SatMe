/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.plateforme.PortSerie
import org.json.JSONObject

/**
 * The rig's last connection, kept to be opened again at the next start, and the
 * way of finding its port again.
 *
 * A port number (« index ») changes with the plugging: the same IC-9700 is port 3
 * one day and port 5 the next, and a remembered number once pointed at another
 * rig's cable and keyed it. So what is kept is the adapter's identity (its serial
 * number: « IC-9700 13012155 A », or ID_SERIAL_SHORT « IC-9700_13012155_A » on
 * Linux) and the port's place among the adapter's own; the number is looked up
 * again each time. Nothing here opens anything or transmits.
 */
object MemoireLiaison {

    /** A rig connection as asked: the model and, for each side, the adapter and the port within it. */
    data class Poste(
        val modele: String,
        val cle: String = "",
        val port: Int = 0,
        val baud: Int = 0,
        val cleTx: String = "",
        val portTx: Int = 0,
        val rxIc705: Boolean = false,
        val txIc705: Boolean = false,
        val bandeTx: Int = 0,
    )

    fun versJson(p: Poste): String = JSONObject().put("modele", p.modele).put("cle", p.cle).put("port", p.port).put("baud", p.baud)
        .put("cleTx", p.cleTx).put("portTx", p.portTx).put("rxIc705", p.rxIc705).put("txIc705", p.txIc705).put("bandeTx", p.bandeTx).toString()

    fun deJson(s: String?): Poste? {
        if (s.isNullOrBlank()) return null
        val o = runCatching { JSONObject(s) }.getOrNull() ?: return null
        val m = o.optString("modele").takeIf { it.isNotBlank() } ?: return null
        return Poste(m, o.optString("cle"), o.optInt("port"), o.optInt("baud"), o.optString("cleTx"), o.optInt("portTx"),
            o.optBoolean("rxIc705"), o.optBoolean("txIc705"), o.optInt("bandeTx"))
    }

    /** An adapter's name, spelled one way: « IC-9700_13012155_A » and « IC-9700 13012155 A » are the same. */
    fun norme(s: String?): String = s.orEmpty().trim().lowercase().replace('_', ' ').replace(Regex("\\s+"), " ")

    /**
     * The port now holding adapter [cle]'s port number [port], null when that adapter (or that port of it) is not
     * plugged: never another adapter's, whatever its number.
     */
    fun retrouve(liste: List<PortSerie>, cle: String, port: Int): PortSerie? {
        if (cle.isBlank()) return null
        val n = norme(cle)
        return liste.firstOrNull { norme(it.cle) == n && it.port == port }
    }

    /** What a try came to. */
    sealed class Essai {
        object Connecte : Essai()
        /** The adapter is not (yet) plugged. */
        object Absent : Essai()
        data class Echec(val raison: String) : Essai()
        /** Somebody connected by hand meanwhile: nothing more is tried. */
        object Annule : Essai()
    }

    /** Where an automatic reconnection stands, for the page. */
    data class Etat(val etat: String, val texte: String = "", val essai: Int = 0, val sur: Int = 0)

    /** The waits before each try (ms): at once, then spaced, the last ones a minute apart. */
    val DELAIS_MS = listOf(0L, 5_000L, 15_000L, 30_000L, 60_000L)

    /**
     * Tries again after each wait of [delais] until one connects, one is cancelled, or the list ends (a clean give-up:
     * the last reason said). [attend] sleeps (the tests' clock), [maj] says where it stands.
     */
    suspend fun reconnecte(delais: List<Long> = DELAIS_MS, attend: suspend (Long) -> Unit, essai: suspend (Int) -> Essai, maj: (Etat) -> Unit): Etat {
        var dernier = Etat("abandon", "")
        for ((i, d) in delais.withIndex()) {
            if (d > 0) { maj(Etat("attente", "", i, delais.size)); attend(d) }
            maj(Etat("essai", "", i + 1, delais.size))
            when (val r = essai(i + 1)) {
                Essai.Connecte -> return Etat("ok", "", i + 1, delais.size).also(maj)
                Essai.Annule -> return Etat("annule", "", i + 1, delais.size).also(maj)
                Essai.Absent -> dernier = Etat("abandon", "absent", i + 1, delais.size)
                is Essai.Echec -> dernier = Etat("abandon", r.raison, i + 1, delais.size)
            }
        }
        return dernier.also(maj)
    }
}
