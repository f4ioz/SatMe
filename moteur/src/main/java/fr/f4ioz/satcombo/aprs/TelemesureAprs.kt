/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

/**
 * APRS telemetry (APRS 1.01 chapter 13, and the Base91 form of APRS 1.2):
 * the measures a station sends ("T#005,199,000,255,073,123,01101001": a
 * sequence, up to five analogue values, eight bits), and what it says of
 * them in messages to itself (PARM. the names, UNIT. the units, EQNS. the
 * a·x² + b·x + c of each analogue channel, BITS. the sense of each bit and
 * a title). Pure functions: the page's graphs, the tests.
 */
object TelemesureAprs {

    const val ANALOGIQUES = 5
    const val BITS = 8
    /** The same measure heard again (direct, then through a digipeater) within this time is one point. */
    const val DOUBLON_MS = 10 * 60_000L

    data class Mesure(val sequence: String, val valeurs: List<Double?>, val bits: List<Boolean>?)

    data class Equation(val a: Double = 0.0, val b: Double = 1.0, val c: Double = 0.0) {
        fun de(x: Double): Double = a * x * x + b * x + c
    }

    /** What a station says of its channels: 5 analogue then 8 bits (names, units), the equations, the bits' active level, a title. */
    data class Definition(
        val noms: List<String> = emptyList(),
        val unites: List<String> = emptyList(),
        val equations: List<Equation> = emptyList(),
        val sens: List<Boolean> = emptyList(),
        val titre: String = "",
    ) {
        fun nom(i: Int): String = noms.getOrNull(i)?.takeIf { it.isNotBlank() } ?: if (i < ANALOGIQUES) "A" + (i + 1) else "B" + (i - ANALOGIQUES + 1)
        fun unite(i: Int): String = unites.getOrNull(i).orEmpty()
        fun equation(i: Int): Equation = equations.getOrNull(i) ?: Equation()
        /** Is bit [i] (0..7) active when it reads [v]? */
        fun actif(i: Int, v: Boolean): Boolean = v == (sens.getOrNull(i) ?: true)
        val vide: Boolean get() = noms.isEmpty() && unites.isEmpty() && equations.isEmpty() && sens.isEmpty() && titre.isEmpty()
    }

    /** One measure of a station: as sent ([brutes]) and through its equations ([valeurs]); [bits] true = active. */
    data class Point(val quand: Long, val sequence: String, val brutes: List<Double?>, val valeurs: List<Double?>, val bits: List<Boolean>?)

    data class Serie(val station: String, val definition: Definition, val points: List<Point>)

    /** A "T#…" report, or null. Empty or unreadable analogue fields are null; fewer than five are accepted. */
    fun lit(info: String): Mesure? {
        if (!info.startsWith("T#")) return null
        val champs = info.substring(2).trimEnd('\r', '\n').split(',')
        if (champs.size < 2) return null
        val seq = champs[0].trim()
        if (seq.isEmpty() || seq.length > 5) return null
        val ana = ArrayList<Double?>()
        var i = 1
        while (i < champs.size && ana.size < ANALOGIQUES) {
            val c = champs[i].trim()
            // The bits come sixth; a station with fewer channels sends them sooner.
            if (c.length >= BITS && c.take(BITS).all { it == '0' || it == '1' } && i == champs.size - 1) break
            ana += c.toDoubleOrNull()?.takeIf { it.isFinite() }
            i++
        }
        val b = champs.getOrNull(i)?.trim()?.take(BITS)?.takeIf { it.length == BITS && it.all { c -> c == '0' || c == '1' } }?.map { it == '1' }
        if (ana.all { it == null } && b == null) return null
        return Mesure(seq, ana, b)
    }

    /**
     * The Base91 telemetry at the end of a position's comment: "|ss1122…|",
     * two characters a value (sequence, one to five analogue values, then
     * the eight bits when seven pairs are there). Null when there is none.
     */
    fun litBase91(commentaire: String): Mesure? {
        val m = Regex("\\|([!-{]{4,14})\\|(?:![^!]{3}!)?\\s*$").find(commentaire) ?: return null
        val s = m.groupValues[1]
        if (s.length % 2 != 0) return null
        val v = s.chunked(2).map { (it[0] - '!') * 91 + (it[1] - '!') }
        val avecBits = v.size == 7
        val ana = v.drop(1).take(ANALOGIQUES).map { it.toDouble() }
        val bits = if (avecBits) (0 until BITS).map { (v[6] shr it) and 1 == 1 } else null
        return Mesure(v[0].toString(), ana, bits)
    }

    /** Is [texte] (a message's text) one of the four definitions? */
    fun estDefinition(texte: String): Boolean = listOf("PARM.", "UNIT.", "EQNS.", "BITS.").any { texte.startsWith(it) }

    /** [d] with what the message [texte] says ("PARM.…", "UNIT.…", "EQNS.…", "BITS.…"); [d] itself when it says nothing. */
    fun definit(d: Definition, texte: String): Definition {
        val t = texte.trimEnd('\r', '\n')
        val corps = t.drop(5)
        return when {
            t.startsWith("PARM.") -> d.copy(noms = corps.split(',').map { it.trim() }.take(ANALOGIQUES + BITS))
            t.startsWith("UNIT.") -> d.copy(unites = corps.split(',').map { it.trim() }.take(ANALOGIQUES + BITS))
            t.startsWith("EQNS.") -> {
                val n = corps.split(',').map { it.trim().toDoubleOrNull() }
                d.copy(equations = (0 until ANALOGIQUES).map { i ->
                    val a = n.getOrNull(3 * i); val b = n.getOrNull(3 * i + 1); val c = n.getOrNull(3 * i + 2)
                    // A channel left out, or all zeros (no equation given): the raw value.
                    if (a == null || b == null || c == null || (a == 0.0 && b == 0.0 && c == 0.0)) Equation() else Equation(a, b, c)
                })
            }
            t.startsWith("BITS.") -> {
                val b = corps.take(BITS)
                if (b.length != BITS || b.any { it != '0' && it != '1' }) d
                else d.copy(sens = b.map { it == '1' }, titre = corps.drop(BITS).removePrefix(",").trim().take(23))
            }
            else -> d
        }
    }

    private fun cle(indicatif: String) = indicatif.trim().uppercase()

    /** The measure a frame carries, either form. */
    fun mesure(p: Paquet): Mesure? = when (p.type) {
        TypeAprs.TELEMETRIE -> lit(p.trame.texte)
        TypeAprs.POSITION, TypeAprs.METEO -> if ('|' in p.commentaire) litBase91(p.commentaire) else null
        else -> null
    }

    /** The stations that sent measures among [paquets], with how many frames and the last time. */
    fun stations(paquets: List<Paquet>): Map<String, Pair<Int, Long>> {
        val r = HashMap<String, Pair<Int, Long>>()
        for (p in paquets) {
            if (mesure(p) == null) continue
            val k = cle(p.source); val v = r[k]
            r[k] = ((v?.first ?: 0) + 1) to maxOf(v?.second ?: 0L, p.quand)
        }
        return r
    }

    /** [station]'s measures in time order with its definitions, read from [paquets] (any order). */
    fun serie(station: String, paquets: List<Paquet>): Serie {
        val k = cle(station)
        var d = Definition()
        val tries = paquets.sortedBy { it.quand }
        // The definitions first, whenever they came: a point heard before its EQNS still reads right.
        for (p in tries) {
            val texte = p.message ?: continue
            if (p.type == TypeAprs.MESSAGE && cle(p.destinataire.orEmpty()) == k && estDefinition(texte)) d = definit(d, texte)
        }
        val points = ArrayList<Point>()
        for (p in tries) {
            if (cle(p.source) != k) continue
            val m = mesure(p) ?: continue
            val prec = points.lastOrNull { it.sequence == m.sequence }
            if (prec != null && p.quand - prec.quand < DOUBLON_MS) continue
            points += Point(p.quand, m.sequence, m.valeurs, m.valeurs.mapIndexed { i, x -> x?.let { d.equation(i).de(it) } },
                m.bits?.mapIndexed { i, b -> d.actif(i, b) })
        }
        return Serie(k, d, points)
    }
}
