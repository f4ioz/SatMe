/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

/**
 * What « Traduction parlée » says, sieved: a voice reading out what the recogniser invented on noise, a phrase said twice
 * because a station repeated it, or a word guessed in the hiss is worse than silence.
 *
 * Per segment, beyond [FiltrePhonie] (its sensitivity set by the level): the phrases Whisper writes under silent video,
 * a segment too short and not sure enough, a text that is only filler or punctuation. Then the text is tightened (a word or
 * a short phrase said four times running is said once; « CQ » keeps two), and a phrase heard again within [DOUBLON_MS] —
 * the same words, or nearly — is not said again.
 *
 * Three levels, one setting: « léger » (keeps faint and short speech), « normal », « strict » (only what the engine is sure of).
 */
class FiltreParole(@Volatile var niveau: Niveau = Niveau.NORMAL, private val horloge: () -> Long = System::currentTimeMillis) {

    enum class Niveau(val cle: String, val nom: String,
                      /** [FiltrePhonie.garde]'s sensitivity (1 keeps the faint, 0 strict). */
                      val sensibilite: Double,
                      /** A segment shorter than this (s)… */
                      val dureeMinS: Double,
                      /** …is kept only above this confidence (exp of its mean log-probability). */
                      val confianceCourt: Double,
                      /** Any segment under this confidence goes. */
                      val confianceMin: Double) {
        LEGER("leger", "léger", 0.7, 0.4, 0.35, 0.20),
        NORMAL("normal", "normal", 0.5, 0.8, 0.50, 0.33),
        STRICT("strict", "strict", 0.3, 1.2, 0.65, 0.50);

        companion object {
            fun de(cle: String?): Niveau = entries.firstOrNull { it.cle == cle } ?: NORMAL
        }
    }

    /** Why a segment was put aside (for the counts shown and the bench). */
    enum class Raison { MOTEUR, INVENTEE, COURT, INCERTAIN, VIDE, DOUBLON }

    /** How many were put aside, by reason. */
    val ecartes: Map<Raison, Int> get() = synchronized(compte) { HashMap(compte) }
    private val compte = HashMap<Raison, Int>()
    private fun note(r: Raison) = synchronized(compte) { compte[r] = (compte[r] ?: 0) + 1 }

    /** The segments worth saying, each judged alone (no memory of what came before). */
    fun garde(m: List<ProtocolePhonie.Morceau>): List<ProtocolePhonie.Morceau> = m.filter { garde(it) }

    fun garde(m: ProtocolePhonie.Morceau): Boolean {
        val n = niveau
        val raison = raison(m, n)
        if (raison != null) note(raison)
        return raison == null
    }

    /** Why [m] is not said at level [n], null when it is. */
    fun raison(m: ProtocolePhonie.Morceau, n: Niveau = niveau): Raison? {
        val norm = FiltrePhonie.normalise(m.texte)
        if (norm.isBlank() || norm.split(' ').all { it in REMPLISSAGE }) return Raison.VIDE
        if (inventee(norm)) return Raison.INVENTEE
        if (!FiltrePhonie.garde(m, n.sensibilite)) return Raison.MOTEUR
        val conf = Math.exp(m.avgLogprob.coerceAtMost(0.0))
        if (conf < n.confianceMin) return Raison.INCERTAIN
        if (m.finS - m.debutS < n.dureeMinS && conf < n.confianceCourt) return Raison.COURT
        return null
    }

    // ------------------------------------------------------------------ the same phrase twice

    private class Dit(val mots: List<String>, val ms: Long, val cle: String)
    private val recents = ArrayDeque<Dit>()

    /**
     * Whether [texte] (from [cle]: a source, a station) repeats a phrase said within [DOUBLON_MS]: the same words, or four in
     * five of them in common. Remembered when it is not. Short ham phrases (« 73 », « QSL ») are said again: they answer.
     */
    @Synchronized fun doublon(texte: String, cle: String = ""): Boolean {
        val maintenant = horloge()
        while (recents.isNotEmpty() && maintenant - recents.first().ms > DOUBLON_MS) recents.removeFirst()
        val mots = FiltrePhonie.normalise(texte).split(' ').filter { it.isNotEmpty() }
        if (mots.isEmpty()) return true
        val repete = mots.size >= MOTS_DOUBLON && recents.any { it.cle == cle && ressemble(it.mots, mots) }
        if (repete) { note(Raison.DOUBLON); return true }
        recents.addLast(Dit(mots, maintenant, cle))
        while (recents.size > 30) recents.removeFirst()
        return false
    }

    @Synchronized fun oublie() { recents.clear() }

    companion object {
        /** A phrase is not said twice within this. */
        const val DOUBLON_MS = 20_000L
        /** Shorter phrases (« 73 », « QSL QSL ») are always said. */
        const val MOTS_DOUBLON = 3

        /** Fillers that make no phrase alone. */
        val REMPLISSAGE = setOf("euh", "heu", "hum", "hmm", "mmm", "ah", "eh", "oh", "uh", "um", "erm", "ehm", "ahh", "ooh", "aah")

        /**
         * More of what Whisper writes on noise (beyond [FiltrePhonie.INVENTEES]): subtitle credits it saw under films,
         * normalised. « sous titrage stf » came out for two minutes of an ISS pass's hiss (bench of 2026-12-07).
         */
        val INVENTEES = listOf("sous titrage stf", "sous titrage st 501", "sous titres realises para", "merci a tous et a bientot",
            "merci d avoir suivi", "merci de nous avoir suivis", "a la prochaine", "on se retrouve", "n hesitez pas a vous abonner",
            "abonne toi", "laissez un commentaire", "i ll see you in the next", "don t forget to subscribe", "subtitles by the amara org community",
            "ondertiteling door", "ondertitels ingediend door", "bis zum nachsten mal", "copyright", "www", "http")

        fun inventee(norm: String): Boolean {
            val n = " $norm "
            return FiltrePhonie.inventee(norm) || INVENTEES.any { n.contains(" $it ") }
        }

        /** The same words, or [a] and [b] sharing four words in five (order kept: the longest common run of words). */
        fun ressemble(a: List<String>, b: List<String>): Boolean {
            if (a == b) return true
            val l = lcs(a, b)
            return l * 5 >= 4 * maxOf(a.size, b.size)
        }

        private fun lcs(a: List<String>, b: List<String>): Int {
            val t = Array(a.size + 1) { IntArray(b.size + 1) }
            for (i in a.indices.reversed()) for (j in b.indices.reversed())
                t[i][j] = if (a[i] == b[j]) t[i + 1][j + 1] + 1 else maxOf(t[i + 1][j], t[i][j + 1])
            return t[0][0]
        }

        private val UNITE = Regex("[^\\s,;.!?…]+(?:\\s+[^\\s,;.!?…]+){0,2}")

        /**
         * [texte] tightened for the voice: a word or a phrase of up to three words said [REPETE] times running or more (« roger,
         * roger, roger, roger », « 5, 5, 5, 5, 5 ») is said once — « CQ » twice. The rest is untouched.
         */
        fun resserre(texte: String): String {
            var t = texte
            for (taille in 1..3) t = resserre(t, taille)
            return t.replace(Regex("\\s{2,}"), " ").replace(Regex("\\s+([,.;!?])"), "$1").replace(Regex(",(\\s*,)+"), ",").trim()
        }

        const val REPETE = 3

        private fun resserre(texte: String, taille: Int): String {
            // Words with what follows each (spaces, commas…), to put back what is kept as it was.
            val mots = Regex("([^\\s,;.!?…]+)([\\s,;.!?…]*)").findAll(texte).map { it.groupValues[1] to it.groupValues[2] }.toList()
            if (mots.size < taille * REPETE) return texte
            val n = mots.map { FiltrePhonie.normalise(it.first) }
            val sortie = StringBuilder(texte.length)
            // What came before the first word (a dash, a quote).
            sortie.append(texte.substring(0, texte.indexOf(mots[0].first)))
            var i = 0
            while (i < mots.size) {
                var k = 1
                while (i + (k + 1) * taille <= mots.size && (0 until taille).all { n[i + k * taille + it] == n[i + it] && n[i + it].isNotEmpty() }) k++
                if (k >= REPETE) {
                    val garde = if (taille == 1 && n[i] == "cq") 2 else 1
                    for (r in 0 until garde) for (j in 0 until taille) {
                        val (m, apres) = mots[i + r * taille + j]
                        sortie.append(m).append(if (r == garde - 1 && j == taille - 1) mots[i + k * taille - 1].second else apres)
                    }
                    i += k * taille
                } else {
                    sortie.append(mots[i].first).append(mots[i].second)
                    i++
                }
            }
            return sortie.toString()
        }
    }
}
