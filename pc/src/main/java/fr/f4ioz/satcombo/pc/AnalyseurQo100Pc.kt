/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.PanadapterQo100
import fr.f4ioz.satcombo.domain.PanoramaQo100
import fr.f4ioz.satcombo.domain.Qo100
import fr.f4ioz.satcombo.sdr.Dsp
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.lang.management.ManagementFactory
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The QO-100 analyser's lines (`/api/qo100/analyseur/ws`): the receiver's
 * raw IQ kept in a short ring while a page watches, a fine FFT (8k to 64k
 * points, as the page's zoom asks) on a thread of low priority, each page's
 * view sent as one byte a column (dB, quantised) over its WebSocket, and once
 * a second the floor, the beacons and what it costs.
 *
 * Nothing runs while no page is connected: the receiver's loop only tests a
 * list. Receive only: nothing here transmits nor tunes.
 */
class AnalyseurQo100Pc(private val sdr: SdrPc, private val horloge: () -> Long = System::currentTimeMillis) {

    private val anneauI = FloatArray(ANNEAU)
    private val anneauQ = FloatArray(ANNEAU)
    /** Samples written since the receiver's PLL last moved. */
    private var ecrits = 0L
    private var pllAnneau = 0L
    private val verrou = Any()

    /** A page watching: its view, its pace, its socket. */
    inner class Client(private val sortie: OutputStream) {
        @Volatile var basHz = Qo100.REGLETTE_BAS_HZ.toDouble()
        @Volatile var hautHz = Qo100.REGLETTE_HAUT_HZ.toDouble()
        @Volatile var colonnes = 1024
        @Volatile var vitesse = 10
        var derniereMs = 0L
        var etatMs = 0L
        var numero = 0L
        var fft = PanadapterQo100.FFT_MIN
        var plancher = Float.NaN
        fun ecrit(b: ByteArray): Boolean = synchronized(this) { runCatching { sortie.write(b); sortie.flush() }.isSuccess }

        /** `{"bas":…, "haut":…, "n":…, "v":…}` from the page; what is missing stays. */
        fun regle(m: JSONObject) {
            if (m.has("bas") && m.has("haut")) {
                val (b, h) = PanadapterQo100.fenetre(m.optDouble("bas"), m.optDouble("haut"))
                basHz = b; hautHz = h
            }
            if (m.has("n")) colonnes = m.optInt("n", colonnes).coerceIn(64, 4096)
            if (m.has("v")) vitesse = m.optInt("v", vitesse).coerceIn(1, VITESSE_MAX)
        }
    }

    private val clients = CopyOnWriteArrayList<Client>()
    @Volatile private var fil: Thread? = null
    @Volatile private var chargeCpu = 0.0
    @Volatile private var lignesParS = 0.0
    @Volatile private var tailles: List<Int> = emptyList()

    /** From the receiver's loop: copied into the ring, never waiting, and only while a page watches. */
    fun recoit(b8: ByteArray?, b16: ShortArray?, n: Int, pll: Long) {
        if (clients.isEmpty() || n <= 0) return
        synchronized(verrou) {
            if (pll != pllAnneau) { pllAnneau = pll; ecrits = 0 }
            var p = Math.floorMod(ecrits, ANNEAU.toLong()).toInt()
            val m = n / 2
            if (b16 != null) for (k in 0 until m) {
                anneauI[p] = b16[2 * k] / 32768f; anneauQ[p] = b16[2 * k + 1] / 32768f
                if (++p == ANNEAU) p = 0
            } else if (b8 != null) for (k in 0 until m) {
                anneauI[p] = ((b8[2 * k].toInt() and 0xff) - 127.5f) / 127.5f; anneauQ[p] = ((b8[2 * k + 1].toInt() and 0xff) - 127.5f) / 127.5f
                if (++p == ANNEAU) p = 0
            }
            ecrits += m
        }
    }

    /** A page's WebSocket, opened already (101 sent): its view read, its lines sent by the analysis thread, until it closes. */
    fun sert(c: Socket) {
        runCatching { c.tcpNoDelay = true; c.soTimeout = 0 }
        val e = c.getInputStream()
        val cl = Client(c.getOutputStream())
        if (!cl.ecrit(WebSocketPc.texte(JSONObject().put("t", "bonjour").put("cadence", Dsp.RTL_RATE)
                .put("fftMin", PanadapterQo100.FFT_MIN).put("fftMax", PanadapterQo100.FFT_MAX).toString()))) return
        clients += cl
        demarreFil()
        try {
            while (true) {
                val t = WebSocketPc.litTrame(e) ?: break
                when (t.opcode) {
                    WebSocketPc.TEXTE -> runCatching { JSONObject(String(t.donnees, Charsets.UTF_8)) }.getOrNull()?.let { cl.regle(it) }
                    WebSocketPc.PING -> cl.ecrit(WebSocketPc.trame(WebSocketPc.PONG, t.donnees))
                    WebSocketPc.FERMETURE -> { cl.ecrit(WebSocketPc.trame(WebSocketPc.FERMETURE, t.donnees.copyOf(minOf(2, t.donnees.size)))); break }
                }
            }
        } finally {
            clients.remove(cl)
            runCatching { c.close() }
        }
    }

    private fun demarreFil() {
        if (fil?.isAlive == true) return
        synchronized(this) {
            if (fil?.isAlive == true) return
            fil = Thread({ boucle() }, "satme-qo100-analyseur").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
        }
    }

    /** What the analyser costs, for the page and the sound's checks. */
    fun json(): JSONObject = JSONObject().put("clients", clients.size).put("actif", fil?.isAlive == true)
        .put("cpu", Math.round(chargeCpu * 10) / 10.0).put("lignes", Math.round(lignesParS * 10) / 10.0)
        .put("fft", JSONArray(tailles))

    private fun boucle() {
        val mx = ManagementFactory.getThreadMXBean()
        val cpuOk = runCatching { mx.isCurrentThreadCpuTimeSupported }.getOrDefault(false)
        val copieI = FloatArray(ANNEAU)
        val copieQ = FloatArray(ANNEAU)
        val spectres = HashMap<Int, PanadapterQo100.Spectre>()
        val vusParTaille = HashMap<Int, Long>()
        val zooms = HashMap<Int, PanadapterQo100.ZoomBande>()
        var debutMesure = horloge()
        var cpu0 = if (cpuOk) mx.currentThreadCpuTime else 0L
        var lignes = 0
        var dernierClient = horloge()
        while (true) {
            val t = horloge()
            if (clients.isNotEmpty()) dernierClient = t else if (t - dernierClient > 3_000L) break
            val dus = clients.filter { t - it.derniereMs >= 1000L / it.vitesse }
            if (dus.isEmpty()) { Thread.sleep(5); continue }
            // The ring copied out (a fraction of a millisecond): the FFTs run without holding the receiver's loop.
            val dispoAnneau = synchronized(verrou) { minOf(ecrits, ANNEAU.toLong()).toInt() }
            if (dispoAnneau < PanadapterQo100.FFT_MIN) { Thread.sleep(20); continue }
            val cadence = Dsp.RTL_RATE.toDouble()
            // A narrow view (under 25 kHz) in baseband, decimated: its own line; the others share a whole-band FFT by size.
            val zoomes = dus.filter { PanadapterQo100.facteurZoom(it.hautHz - it.basHz, cadence) > 1 }
            val parTaille = (dus - zoomes.toSet()).groupBy { c ->
                var n = PanadapterQo100.tailleFft(c.hautHz - c.basHz, c.colonnes, cadence)
                while (n > dispoAnneau) n = n shr 1
                n
            }
            val besoin = (parTaille.keys.map { n -> n + (SEGMENTS_MAX - 1) * (n / 2) } +
                zoomes.map { c -> zoom(PanadapterQo100.facteurZoom(c.hautHz - c.basHz, cadence), zooms).besoin }).maxOrNull()?.coerceAtMost(ANNEAU) ?: continue
            val dispo: Int; val pll: Long; val total: Long
            synchronized(verrou) {
                total = ecrits; pll = pllAnneau
                dispo = minOf(ecrits, besoin.toLong()).toInt()
                val debut = Math.floorMod(ecrits - dispo, ANNEAU.toLong()).toInt()
                val a = minOf(dispo, ANNEAU - debut)
                System.arraycopy(anneauI, debut, copieI, 0, a); System.arraycopy(anneauQ, debut, copieQ, 0, a)
                if (a < dispo) { System.arraycopy(anneauI, 0, copieI, a, dispo - a); System.arraycopy(anneauQ, 0, copieQ, a, dispo - a) }
            }
            val axe = if (pll > 0 && dispo >= PanadapterQo100.FFT_MIN) runCatching { sdr.axeQo100(pll) }.getOrNull() else null
            if (axe == null) { Thread.sleep(20); continue }
            val (centre, etendue) = axe
            sdr.demandePanorama()
            tailles = (parTaille.keys + zoomes.map { c -> zoom(PanadapterQo100.facteurZoom(c.hautHz - c.basHz, cadence), zooms).taille }).sorted()
            val lignesAvant = lignes
            var grand: PanadapterQo100.Spectre? = null
            var plancherGrand = Float.NaN
            fun envoie(c: Client, plancher: Float, n: Int, cols: FloatArray) {
                c.fft = n; c.plancher = plancher
                val ligne = PanadapterQo100.ligne(c.numero++, c.basHz, c.hautHz, plancher, n, cols, etendue < 0)
                if (!c.ecrit(WebSocketPc.trame(WebSocketPc.BINAIRE, ligne))) clients.remove(c)
                c.derniereMs = t
                lignes++
            }
            for ((n, cs) in parTaille) {
                val sp = spectres.getOrPut(n) { PanadapterQo100.Spectre(n) }
                // As many half-overlapped segments as fresh samples since this size's last line (1 to 8).
                val frais = (total - (vusParTaille[n] ?: 0L)).coerceIn(0L, dispo.toLong()).toInt()
                vusParTaille[n] = total
                val segs = (1 + (frais - n).coerceAtLeast(0) / (n / 2)).coerceIn(1, SEGMENTS_MAX)
                if (!sp.calcule(copieI, copieQ, dispo, dispo, segs, ANNEAU)) continue
                val r = PanadapterQo100.cases(n, centre, etendue, Qo100.REGLETTE_BAS_HZ.toDouble(), Qo100.REGLETTE_HAUT_HZ.toDouble())
                val plancher = PanadapterQo100.plancher(sp.db, r.first, r.last).takeIf { !it.isNaN() } ?: PanadapterQo100.plancher(sp.db)
                if (grand == null || n > grand.taille) { grand = sp; plancherGrand = plancher }
                for (c in cs) envoie(c, plancher, n, PanoramaQo100.colonnes(sp.db, centre, etendue, c.colonnes, Math.round(c.basHz), Math.round(c.hautHz))
                    ?: FloatArray(c.colonnes) { PanoramaQo100.HORS })
            }
            for (c in zoomes) {
                val z = zoom(PanadapterQo100.facteurZoom(c.hautHz - c.basHz, cadence), zooms)
                val milieu = (c.basHz + c.hautHz) / 2
                val sens = if (etendue < 0) -1.0 else 1.0
                if (!z.calcule(copieI, copieQ, dispo, (milieu - centre) * sens, cadence)) continue
                val large = sens * cadence / z.facteur
                // The floor on the filter's passband (±0.3 of the new rate), whatever the view shows.
                val plancher = PanadapterQo100.plancher(z.db, (z.taille * 0.2).toInt(), (z.taille * 0.8).toInt())
                envoie(c, plancher, z.taille, PanoramaQo100.colonnes(z.db, milieu, large, c.colonnes, Math.round(c.basHz), Math.round(c.hautHz))
                    ?: FloatArray(c.colonnes) { PanoramaQo100.HORS })
            }
            // Too few samples yet (just after a zoom, a new PLL): wait for more rather than spin.
            if (lignes == lignesAvant) Thread.sleep(10)
            // Once a second: the floor, the beacons' offsets (from the whole band's FFT, when one ran), the cost.
            val g = grand
            for (c in dus) if (t - c.etatMs >= 1_000L && c.numero > 0) {
                c.etatMs = t
                val o = JSONObject().put("t", "etat").put("plancher", Math.round(c.plancher * 10) / 10.0)
                    .put("fft", c.fft).put("cpu", Math.round(chargeCpu * 10) / 10.0).put("lignes", Math.round(lignesParS * 10) / 10.0)
                if (g != null) {
                    val bal = JSONArray()
                    for ((cle, hz) in listOf("basse" to Qo100.BALISE_BASSE_HZ, "haute" to Qo100.BALISE_HAUTE_HZ)) {
                        val e = PanadapterQo100.ecartBalise(g.db, centre, etendue, hz, 1_500.0, plancherGrand)
                        bal.put(JSONObject().put("cle", cle).put("hz", hz).put("ecart", e?.let { Math.round(it) } ?: JSONObject.NULL))
                    }
                    val m = runCatching { sdr.mesureBalise() }.getOrNull()
                    bal.put(JSONObject().put("cle", "mediane").put("hz", Qo100.BALISE_MEDIANE_HZ)
                        .put("ecart", m?.ecartArrondiHz ?: JSONObject.NULL).put("rapport", m?.let { Math.round(it.rapportDb * 10) / 10.0 } ?: JSONObject.NULL))
                    o.put("balises", bal)
                }
                c.ecrit(WebSocketPc.texte(o.toString()))
            }
            if (t - debutMesure >= 5_000L) {
                val cpu1 = if (cpuOk) mx.currentThreadCpuTime else 0L
                chargeCpu = (cpu1 - cpu0) / 1e6 / (t - debutMesure) * 100.0
                lignesParS = lignes * 1000.0 / (t - debutMesure)
                cpu0 = cpu1; debutMesure = t; lignes = 0
            }
        }
        chargeCpu = 0.0; lignesParS = 0.0; tailles = emptyList()
    }

    private fun zoom(facteur: Int, zooms: HashMap<Int, PanadapterQo100.ZoomBande>) =
        zooms.getOrPut(facteur) { PanadapterQo100.ZoomBande(PanadapterQo100.tailleZoom(facteur, ANNEAU), facteur) }

    companion object {
        /** The ring: half a second at the receiver's rate (a 64k FFT's segments, a narrow view's 4 Hz bins). */
        const val ANNEAU = 1 shl 19
        const val SEGMENTS_MAX = 8
        const val VITESSE_MAX = 25
    }
}
