/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * **What the operator corrected by hand, learned on this computer only.** A word of an over clicked and mended
 * ([ConversationsCw.corrigeMot]) can be remembered here: « read X, was Y ». Next time the same reading comes
 * ([bonPour]) it is written as Y at once, and a callsign corrected is a call the conversations trust ([appels]).
 *
 * **Nothing leaves this computer**: the only file is [fichier] (`corrections-cw.json` in the program's own folder), no
 * network code is here, and the file is never part of what the site receives. Each correction is kept only when the
 * operator ticked « remember » at that click ([apprends] is not called otherwise); [oublie] and [videTout] forget.
 * The journal of the last [MAX_JOURNAL] corrections (what was read, what it was, the speed and level, the surrounding
 * words) is a local training set for later: the operator exports it himself if he wants to.
 */
class CorrectionsCw(private val horloge: () -> Long = System::currentTimeMillis) {
    class Regle(val lu: String, var bon: String, var n: Int, var tMs: Long)
    class Ligne(val tMs: Long, val lu: String, val bon: String, val hz: Int, val wpm: Int, val niveauDb: Int, val conf: String, val contexte: String)

    private val regles = LinkedHashMap<String, Regle>()
    private val journal = ArrayList<Ligne>()
    private var fichier: File? = null
    private var sale = false

    /** Reads [f] (if it exists) and keeps writing to it. */
    @Synchronized fun lie(f: File) {
        fichier = f
        runCatching {
            if (!f.isFile) return
            val o = JSONObject(f.readText(Charsets.UTF_8))
            val m = o.optJSONArray("regles") ?: JSONArray()
            for (i in 0 until m.length()) m.getJSONObject(i).let { r -> regles[r.getString("lu")] = Regle(r.getString("lu"), r.getString("bon"), r.optInt("n", 1), r.optLong("t")) }
            val j = o.optJSONArray("journal") ?: JSONArray()
            for (i in 0 until j.length()) j.getJSONObject(i).let { l ->
                journal += Ligne(l.optLong("t"), l.optString("lu"), l.optString("bon"), l.optInt("hz"), l.optInt("wpm"), l.optInt("db"), l.optString("conf"), l.optString("ctx"))
            }
        }
    }

    /** Remembers « read [lu], was [bon] » (and the surroundings, for the local training set). */
    @Synchronized fun apprends(lu: String, bon: String, hz: Int = 0, wpm: Int = 0, niveauDb: Int = 0, conf: String = "", contexte: String = ""): Boolean {
        val l = propre(lu); val b = propre(bon)
        if (l.isEmpty() || b.isEmpty() || l == b) return false
        val r = regles[l]
        if (r == null) regles[l] = Regle(l, b, 1, horloge())
        else { if (r.bon == b) r.n++ else { r.bon = b; r.n = 1 }; r.tMs = horloge() }
        journal += Ligne(horloge(), l, b, hz, wpm, niveauDb, conf.take(40), contexte.take(120))
        while (journal.size > MAX_JOURNAL) journal.removeAt(0)
        while (regles.size > MAX_REGLES) regles.remove(regles.keys.first())
        sale = true; ecris()
        return true
    }

    /** What [lu] was corrected to before, or null. */
    @Synchronized fun bonPour(lu: String): String? = regles[lu]?.bon

    /** The callsigns corrected (their shape alone says they are calls): the conversations trust them. */
    @Synchronized fun appels(estAppel: (String) -> Boolean): Set<String> = regles.values.map { it.bon }.filter(estAppel).toSet()

    @Synchronized fun oublie(lu: String) { if (regles.remove(propre(lu)) != null) { sale = true; ecris() } }
    @Synchronized fun videTout() { regles.clear(); journal.clear(); sale = true; ecris() }
    @Synchronized fun taille(): Int = regles.size

    @Synchronized fun json(): JSONObject = JSONObject().put("n", regles.size).put("journal", journal.size).put("local", true)
        .put("regles", JSONArray(regles.values.sortedByDescending { it.tMs }.map { JSONObject().put("lu", it.lu).put("bon", it.bon).put("n", it.n).put("t", it.tMs) }))

    /** The local training set as text, one correction per line (read, was, speed, level, context): the operator saves it himself. */
    @Synchronized fun exporte(): String = journal.joinToString("\n", postfix = "\n") { l ->
        "%d\t%s\t%s\t%d\t%d\t%d\t%s".format(java.util.Locale.ROOT, l.tMs, l.lu, l.bon, l.wpm, l.niveauDb, l.hz, l.contexte)
    }

    private fun propre(s: String) = s.trim().uppercase().filter { it.isLetterOrDigit() || it in "/?.,=+-" }.take(24)

    private fun ecris() {
        val f = fichier ?: return
        if (!sale) return
        runCatching {
            val o = JSONObject().put("version", 1)
                .put("regles", JSONArray(regles.values.map { JSONObject().put("lu", it.lu).put("bon", it.bon).put("n", it.n).put("t", it.tMs) }))
                .put("journal", JSONArray(journal.map { JSONObject().put("t", it.tMs).put("lu", it.lu).put("bon", it.bon).put("hz", it.hz).put("wpm", it.wpm).put("db", it.niveauDb).put("conf", it.conf).put("ctx", it.contexte) }))
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp"); tmp.writeText(o.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(f)) { f.writeText(o.toString(), Charsets.UTF_8); tmp.delete() }
            sale = false
        }
    }

    companion object { const val MAX_JOURNAL = 500; const val MAX_REGLES = 2000 }
}
