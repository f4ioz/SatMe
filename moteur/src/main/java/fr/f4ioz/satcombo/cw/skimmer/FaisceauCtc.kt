/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * What the neural reader may expect on a trace — a **moderate** bias, never
 * a list to choose from: [mots] the words likely now (the calls believed
 * on the band lately, the trace's own, the calls of its QSO, this
 * station's), [connu] the known calls (MASTER.SCP, the logbook).
 */
class ContexteCw(val mots: Set<String> = emptySet(), val connu: ((String) -> Boolean)? = null) {
    /** Every beginning of a word of [mots]. */
    val prefixes: Set<String> = HashSet<String>().also { s -> for (w in mots) for (i in 1..w.length) s += w.substring(0, i) }
}

/**
 * **CTC prefix beam search** with a character language model and a
 * context bias, written here from the algorithm's description: at each
 * output step the [largeur] likeliest texts are kept (each with its
 * probability of ending on a blank or on its last character), extended by
 * the characters the network finds possible at that step; a text's score
 * is the network's ln probability, plus [alpha] × the language model's
 * ([ModeleLangueCw]), plus [beta] a character (so the model does not just
 * prefer short texts), plus the bias:
 *
 * - a word that is the beginning of a word of the context ([ContexteCw.mots])
 *   earns [biaisPrefixe] a character, given back if it leaves it, and
 *   [biaisMot] once whole;
 * - a word of a call's shape that the known calls hold earns [biaisConnu].
 *
 * Moderate: a character the network sees clearly is never overruled (the
 * network's probabilities are sharp — a few nats against a bias of one), a
 * call absent from the context stays as read; where the network hesitates
 * (5 or H, a dit lost) the language and the context decide. Each output
 * character comes with its first step and its confidence (the network's
 * probability over its steps).
 */
class FaisceauCtc(
    val lm: ModeleLangueCw = ModeleLangueCw.standard(),
    val largeur: Int = 10,
    val alpha: Float = 0.2f,
    val beta: Float = 0.25f,
    val biaisPrefixe: Float = 0.4f,
    val biaisMot: Float = 1.0f,
    val biaisConnu: Float = 0.6f,
    /** A character below this probability at a step is not tried there. */
    val seuil: Float = 2e-3f,
) {
    /** A character of the best text: its class, its first step, its confidence. */
    class Car(val classe: Int, val debut: Int, val conf: Float)

    private class Noeud(val parent: Noeud?, val classe: Int, var debut: Int, val ctx: Long, val lm: Float, val n: Int, val mot: String,
                        val biais: Float, val pendant: Float) {
        var enfants: HashMap<Int, Noeud>? = null
        var vu = -2
        var pb = NEG; var pnb = NEG
        var nb = NEG; var nnb = NEG
    }

    /** The best text of [p] ([t] steps of [k] probabilities, the blank first), with [ctx] its bias. */
    fun decode(p: FloatArray, k: Int, ctx: ContexteCw? = null): List<Car> {
        val t = p.size / k
        val racine = Noeud(null, 0, 0, lm.debut, 0f, 0, "", 0f, 0f)
        racine.pb = 0.0
        var beams = listOf(racine)
        val lp = FloatArray(k)
        val cands = IntArray(k)
        for (s in 0 until t) {
            var nc = 0
            for (c in 0 until k) { val v = p[s * k + c]; lp[c] = ln(max(v, 1e-12f)); if (c > 0 && v >= seuil) cands[nc++] = c }
            val suivants = ArrayList<Noeud>(beams.size * (nc + 1))
            fun touche(n: Noeud) { if (n.vu != s) { n.vu = s; n.nb = NEG; n.nnb = NEG; suivants += n } }
            for (b in beams) {
                val tot = lse(b.pb, b.pnb)
                // A blank: the same text.
                touche(b); b.nb = lse(b.nb, tot + lp[0])
                // Its last character again: the same text (no blank between).
                if (b.classe > 0) b.nnb = lse(b.nnb, b.pnb + lp[b.classe])
                for (i in 0 until nc) {
                    val c = cands[i]
                    val e = enfant(b, c, s, ctx)
                    val neuf = e.vu != s
                    touche(e)
                    if (neuf && e.pb == NEG && e.pnb == NEG) e.debut = s
                    // The same character twice needs a blank between.
                    e.nnb = lse(e.nnb, (if (c == b.classe) b.pb else tot) + lp[c])
                }
            }
            for (n in suivants) { n.pb = n.nb; n.pnb = n.nnb }
            beams = suivants.sortedByDescending { score(it) }.take(largeur)
            // Those left out start afresh if they come back.
            for (n in suivants) if (n !in beams) { n.pb = NEG; n.pnb = NEG }
        }
        val best = beams.maxByOrNull { score(it) } ?: return emptyList()
        val chemin = ArrayList<Noeud>()
        var n: Noeud? = best
        while (n != null && n.parent != null) { chemin += n; n = n.parent }
        chemin.reverse()
        // Each character placed where the network sees it (its first step as the likeliest class, else its likeliest
        // step) between its node's birth and the next one's: the place the greedy reading gives, so that the windows,
        // which overlap, agree on it.
        val r = ArrayList<Car>(chemin.size)
        for ((i, x) in chemin.withIndex()) {
            val fin = maxOf(x.debut + 1, chemin.getOrNull(i + 1)?.debut ?: t)
            val d = place(p, k, x.classe, x.debut, minOf(fin, t))
            r += Car(x.classe, d, confiance(p, k, x.classe, d, fin))
        }
        return r
    }

    /** The first step of [debut, fin) where [c] is the likeliest class, else the step where it is likeliest. */
    private fun place(p: FloatArray, k: Int, c: Int, debut: Int, fin: Int): Int {
        var best = debut; var bp = -1f
        for (i in debut until fin) {
            val v = p[i * k + c]
            var arg = true
            for (j in 0 until k) if (j != c && p[i * k + j] > v) { arg = false; break }
            if (arg) return i
            if (v > bp) { bp = v; best = i }
        }
        return best
    }

    private fun score(n: Noeud): Double = lse(n.pb, n.pnb) + alpha * n.lm + beta * n.n + n.biais

    /** The text of [b] and the character [c] (made once, kept: the same text reached again is the same node). */
    private fun enfant(b: Noeud, c: Int, s: Int, ctx: ContexteCw?): Noeud {
        val m = b.enfants ?: HashMap<Int, Noeud>(4).also { b.enfants = it }
        m[c]?.let { return it }
        val lmv = b.lm + lm.logp(b.ctx, c)
        var biais = b.biais; var pendant = b.pendant
        val mot: String
        if (c == ModeleLangueCw.ESPACE) {
            mot = ""
            if (ctx != null && b.mot.isNotEmpty()) {
                when {
                    b.mot in ctx.mots -> biais += biaisMot
                    else -> {
                        biais -= pendant
                        if (ctx.connu != null && b.mot.length >= 3 && ValidationIndicatifs.forme(b.mot) && ctx.connu.invoke(b.mot)) biais += biaisConnu
                    }
                }
            }
            pendant = 0f
        } else {
            mot = if (b.mot.length < 16) b.mot + ModeleCw.ALPHABET[c] else b.mot
            if (ctx != null) {
                if (mot in ctx.prefixes) { biais += biaisPrefixe; pendant += biaisPrefixe }
                else if (pendant > 0f) { biais -= pendant; pendant = 0f }
            }
        }
        return Noeud(b, c, s, lm.suivant(b.ctx, c), lmv, b.n + 1, mot, biais, pendant).also { m[c] = it }
    }

    companion object {
        private const val NEG = Double.NEGATIVE_INFINITY

        private fun lse(a: Double, b: Double): Double = when {
            a == NEG -> b
            b == NEG -> a
            a > b -> a + ln(1 + exp(b - a))
            else -> b + ln(1 + exp(a - b))
        }

        /** The network's mean probability of [c] over its run from [debut] (the steps it leads; at least its first). */
        fun confiance(p: FloatArray, k: Int, c: Int, debut: Int, fin: Int): Float {
            var s = 0.0; var n = 0
            for (i in debut until minOf(fin, p.size / k)) {
                var arg = 0; var m = p[i * k]
                for (j in 1 until k) if (p[i * k + j] > m) { m = p[i * k + j]; arg = j }
                if (arg == c) { s += p[i * k + c]; n++ } else if (n > 0) break
            }
            return if (n == 0) p.getOrElse(debut * k + c) { 0f } else (s / n).toFloat()
        }
    }
}
