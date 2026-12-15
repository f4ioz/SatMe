/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.Jt65
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * JT65 reception on the PC's sound (the EME tab): the minute of audio kept at 12 kHz, handed to [Jt65.decode] when the UTC minute
 * ends, the messages read kept with their time, offset, tone offset and signal-to-noise ratio. Off until switched on; read only.
 */
class Jt65Pc(private val stockage: Stockage?, private val horloge: () -> Long = System::currentTimeMillis) {

    /** A message read: the minute it was sent in (epoch ms), the text, DT (s), the sync tone's offset (Hz), the S/N (dB, 2500 Hz scale). */
    /** The log's contacts: marks what was heard (already worked in EME, a country or a square not worked yet). Set by Main. */
    @Volatile var contacts: () -> List<fr.f4ioz.satcombo.data.LogEntry> = { emptyList() }
    @Volatile private var marquesMs = 0L
    @Volatile private var emeFaits: Set<String> = emptySet()
    @Volatile private var paysFaits: Set<String> = emptySet()
    @Volatile private var carresFaits: Set<String> = emptySet()

    private fun marques() {
        if (horloge() - marquesMs < 10_000L) return
        marquesMs = horloge()
        val l = runCatching(contacts).getOrDefault(emptyList())
        emeFaits = l.filter { it.propMode == "EME" }.map { it.callsign.uppercase().substringBefore('/') }.toHashSet()
        paysFaits = l.mapNotNull { fr.f4ioz.satcombo.domain.Dxcc.entite(it.callsign)?.nom }.toHashSet()
        carresFaits = l.mapNotNull { it.theirLocator.trim().uppercase().take(4).takeIf { s -> s.length == 4 } }.toHashSet()
    }

    data class Entendu(val minuteMs: Long, val texte: String, val dtS: Double, val dfHz: Double, val snrDb: Double, val sousMode: String, val moyenne: Int = 1)

    /** The callsign and the locator of this station (for the messages worth looking for), and the correspondent asked for (set by Main and the page). */
    @Volatile var moi: () -> String = { "" }
    @Volatile var carre: () -> String = { "" }
    @Volatile var dxDemande: String = ""

    /** What did not decode, kept to be added to the next minutes' (same offset and delay): the energies of one signal over several minutes. */
    private class Moy(val dfHz: Double, val dtS: Double, val inverse: Boolean, var somme: Array<DoubleArray>, var n: Int, var dernierMs: Long)
    private val pool = ArrayList<Moy>()

    /**
     * The messages worth looking for (the deep search): the callsigns heard in the last three hours, worked in EME and asked for, in the
     * forms an EME exchange takes (CQ, a call to this station, a reply, RO, RRR, 73), with the locators known.
     */
    private fun candidatsProfonds(): List<String> {
        val a = moi().trim().uppercase(); val g = carre().trim().uppercase().take(4)
        if (a.isBlank()) return emptyList()
        val appels = LinkedHashMap<String, String>()   // call -> locator ("" unknown)
        val maintenant = horloge()
        for (e in entendus) {
            if (maintenant - e.minuteMs > 3 * 3_600_000L) continue
            val mots = e.texte.removeSuffix(" OOO").split(' ')
            val grille = mots.firstOrNull { Regex("[A-R]{2}[0-9]{2}").matches(it) } ?: ""
            for (w in mots) if (Regex("[A-Z0-9]{1,3}[0-9][A-Z]{1,3}").matches(w) && w != a) appels.merge(w, grille) { x, y -> if (x.isBlank()) y else x }
        }
        for (c in runCatching(contacts).getOrDefault(emptyList())) if (c.propMode == "EME") appels.merge(c.callsign.uppercase(), c.theirLocator.uppercase().take(4)) { x, y -> if (x.isBlank()) y else x }
        dxDemande.trim().uppercase().takeIf { it.length >= 3 }?.let { appels.merge(it, "") { x, y -> if (x.isBlank()) y else x } }
        val out = ArrayList<String>()
        for ((c, l) in appels.entries.take(60)) {
            if (l.length == 4) { out += "CQ $c $l"; out += "$a $c $l" }
            out += "CQ $c"
            for (fin in listOf("RO", "RRR", "73")) { out += "$c $a $fin"; out += "$a $c $fin" }
            if (g.length == 4) out += "$c $a $g"
            out += "$c $a"; out += "$a $c"
        }
        return out
    }

    var actif: Boolean
        get() = stockage?.getBoolean("pc_jt65_actif", false) ?: actifMem
        set(v) { actifMem = v; stockage?.edit()?.putBoolean("pc_jt65_actif", v)?.apply(); if (!v) { ecrit = 0; minute = -1 } }
    private var actifMem = false

    /** 1, 2 or 4: sub-mode A, B or C (the tone spacing). B is the usual one on 144 MHz. */
    var sousMode: Int
        get() = (stockage?.getInt("pc_jt65_m", 2) ?: 2).let { if (it == 1 || it == 2 || it == 4) it else 2 }
        set(v) { if (v == 1 || v == 2 || v == 4) stockage?.edit()?.putInt("pc_jt65_m", v)?.apply() }

    @Volatile var entendus: List<Entendu> = emptyList()
        private set
    @Volatile var erreur = ""; private set
    @Volatile var niveau = 0f; private set
    @Volatile var dernierDecodeMs = 0L; private set
    @Volatile var dureeDecodeMs = 0L; private set

    private val tampon = FloatArray(TAMPON)
    private var ecrit = 0
    private var minute = -1L
    private var facteur = 1
    private var somme = 0
    private var dansSomme = 0
    private val enAttente = AtomicInteger()
    private val fil = Executors.newSingleThreadExecutor { r -> Thread(r, "satme-jt65").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    /** The sound card's block (every block): kept while listening, the minute decoded when it ends. */
    @Synchronized fun ecoute(pcm: ShortArray, n: Int, rate: Int) {
        if (!actif) return
        facteur = Math.round(rate / RATE.toDouble()).toInt().coerceAtLeast(1)
        val t = horloge()
        val m = t / 60_000L
        if (m != minute) {
            val plein = tampon.copyOf(ecrit)
            val debutMinute = (m - 1) * 60_000L
            val etaitPremiere = minute < 0
            minute = m; ecrit = 0; somme = 0; dansSomme = 0
            // The minute just over, whole enough (the first one, cut, is dropped).
            if (!etaitPremiere && plein.size >= 50 * RATE) soumet(plein, debutMinute)
        }
        var pic = 0
        for (i in 0 until n) {
            val v = pcm[i].toInt()
            if (kotlin.math.abs(v) > pic) pic = kotlin.math.abs(v)
            somme += v; dansSomme++
            if (dansSomme < facteur) continue
            if (ecrit < tampon.size) tampon[ecrit++] = somme / facteur / 32768f
            somme = 0; dansSomme = 0
        }
        niveau = pic / 32768f
    }

    private fun soumet(x: FloatArray, debutMinute: Long) {
        // A loaded PC: a minute still waiting is not joined by another.
        if (enAttente.get() > 1) return
        enAttente.incrementAndGet()
        val m = sousMode
        fil.execute {
            try {
                val t0 = System.currentTimeMillis()
                val cand = runCatching { candidatsProfonds() }.getOrDefault(emptyList())
                val res = runCatching { Jt65.decodeDetaille(x, RATE, m, 250.0, 6, cand) }.onFailure { erreur = it.message ?: "erreur" }.getOrNull()
                val nom = "JT65" + when (m) { 1 -> "A"; 4 -> "C"; else -> "B" }
                val nouveaux = ArrayList<Entendu>()
                res?.decodes?.forEach { nouveaux += Entendu(debutMinute, it.texte, Math.round(it.dtS * 10) / 10.0, Math.round(it.dfHz).toDouble(), it.snrDb, nom) }
                // What did not decode is added to the same offset's earlier minutes: a signal too weak for one minute may be read in two or three.
                res?.echecs?.forEach { e -> moyenne(e, debutMinute, m, cand, nom)?.let { nouveaux += it } }
                dureeDecodeMs = System.currentTimeMillis() - t0
                dernierDecodeMs = horloge()
                if (nouveaux.isNotEmpty()) synchronized(this) { entendus = (nouveaux.distinctBy { it.texte } + entendus).take(MAX) }
            } finally { enAttente.decrementAndGet() }
        }
    }

    /** Adds a failed candidate to the pool's entry of the same offset and delay (or opens one); the entry read when its sum decodes. */
    private fun moyenne(e: Jt65.Candidat, debutMinute: Long, m: Int, cand: List<String>, nom: String): Entendu? {
        synchronized(pool) {
            pool.removeAll { debutMinute - it.dernierMs > 8 * 60_000L }
            val p = pool.firstOrNull { it.inverse == e.inverse && Math.abs(it.dfHz - e.dfHz) < 3.5 && Math.abs(it.dtS - e.dtS) < 0.3 && it.dernierMs != debutMinute }
            if (p == null) {
                if (pool.size >= 40) pool.removeAt(0)
                pool += Moy(e.dfHz, e.dtS, e.inverse, Array(63) { e.en[it].copyOf() }, 1, debutMinute)
                return null
            }
            for (s in 0 until 63) for (t in 0 until 64) p.somme[s][t] += e.en[s][t]
            p.n++; p.dernierMs = debutMinute
            val r = Jt65.lisEnergies(p.somme, m, cand) ?: return null
            pool.remove(p)
            return Entendu(debutMinute, r.first + (if (p.inverse) " OOO" else ""), Math.round(p.dtS * 10) / 10.0, Math.round(p.dfHz).toDouble(), r.second, nom, p.n)
        }
    }

    /**
     * How far the PC's clock is from the stations': the median DT (s) of what was read in the last 15 minutes, or null when there is
     * too little. A transmitter whose clock is a second off is not read.
     */
    fun decalageHorloge(): Double? {
        val l = entendus.filter { horloge() - it.minuteMs < 15 * 60_000L }.map { it.dtS }.sorted()
        return if (l.size >= 3) l[l.size / 2] else null
    }

    fun json(): JSONObject = JSONObject().put("ok", true).put("actif", actif).put("sousMode", sousMode).put("niveau", Math.round(niveau * 1000) / 1000.0)
        .put("erreur", erreur).put("dureeDecodeMs", dureeDecodeMs).put("dernierDecodeMs", dernierDecodeMs)
        .put("horloge", decalageHorloge()?.let { Math.round(it * 10) / 10.0 } ?: JSONObject.NULL)
        .put("entendus", JSONArray(entendus.take(80).map { e ->
            marques()
            // Who sent it: the second callsign of « A B GRID » (the first of a CQ).
            val mots = e.texte.split(' ')
            val de = if (mots.firstOrNull() == "CQ" || mots.firstOrNull() == "QRZ") mots.getOrNull(1)?.takeIf { it.any { c -> c.isDigit() } && it.length > 3 } ?: mots.getOrNull(2) else mots.getOrNull(1)
            val grille = mots.firstOrNull { Regex("[A-R]{2}[0-9]{2}").matches(it) }
            val base = de?.uppercase()?.substringBefore('/')
            val pays = base?.let { fr.f4ioz.satcombo.domain.Dxcc.entite(it) }?.nom
            JSONObject().put("t", e.minuteMs).put("texte", e.texte).put("dt", e.dtS).put("df", e.dfHz).put("snr", e.snrDb).put("mode", e.sousMode).put("moyenne", e.moyenne)
                .put("de", de ?: "").put("deja", base != null && base in emeFaits)
                .put("nouveauPays", pays != null && paysFaits.isNotEmpty() && pays !in paysFaits).put("pays", pays ?: "")
                .put("nouveauCarre", grille != null && carresFaits.isNotEmpty() && grille !in carresFaits) }))

    companion object {
        const val RATE = 12_000
        const val TAMPON = 61 * RATE
        const val MAX = 200
    }
}
