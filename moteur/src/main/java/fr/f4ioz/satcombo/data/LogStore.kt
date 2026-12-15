/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.data

import org.json.JSONArray
import org.json.JSONObject

/** A minimal logged contact: time + satellite + pointing, no callsign (yet). */
data class LogEntry(
    val timeMs: Long,
    val satName: String,
    val catnum: Int,
    val azimuthDeg: Double,
    val elevationDeg: Double,
    val myLocator: String = "",
    /**
     * Every big square the station legitimately sits in when it operates close
     * to a grid line: "JN18,JN19", or four of them on a corner. Comma-separated
     * 4-character squares, the first one being ours. Empty when the site is
     * comfortably inside a single square.
     */
    val myGrids: String = "",
    val callsign: String = "",
    val theirLocator: String = "",
    val note: String = "",
    /**
     * What the directory tells about the other station: name, city, email.
     * From QRZ or typed; Wavelog has a field for each, otherwise they must be
     * filled in one by one on its screen.
     */
    val nom: String = "",
    val qth: String = "",
    val courriel: String = "",
    /** Mode as given by the transponder or chosen by hand: FM, USB… */
    val mode: String = "",
    /** Sent and received reports. Empty until the operator enters them. */
    val rstSent: String = "",
    val rstRcvd: String = "",
    /** Nominal downlink and uplink in MHz, for BAND and SAT_MODE. */
    val downlinkMhz: Double = 0.0,
    val uplinkMhz: Double = 0.0,
    /**
     * When this contact was uploaded to the online log, or 0.
     *
     * Without it every upload would resend the whole log, and Wavelog does not
     * deduplicate. A timestamp rather than a flag: it can say "uploaded
     * yesterday" and restore order if the remote log loses something.
     */
    val envoyeMs: Long = 0L,
    /**
     * Where [theirLocator] came from: typed, suggested from memory, or unknown.
     * Cannot be rebuilt later, and tells whether the database or the typing
     * was wrong.
     */
    val locatorOrigine: String = "",
    /**
     * Held back from the automatic upload: the operator saw something wrong
     * and wants to fix it before it reaches the online log (EnvoiAuto).
     */
    val retenu: Boolean = false,
    /**
     * The record's fields as the online log took them (JSON, [fr.f4ioz.satcombo.domain.ModifEnvoi]):
     * an edit after the upload shows against it. Empty: not uploaded, or uploaded before SatMe kept it.
     */
    val envoiAdif: String = "",
    // ---- Contest and portable fields (ADIF 3.1.6), all empty by default ----
    // Written to disk, ADIF and the online log only when set; [ChampsAdif]
    // lists them once for every place that reads or writes them.
    /** CONTEST_ID: the contest, as the ADIF Contest ID enumeration names it ("CQ-WW-SSB"). */
    val contestId: String = "",
    /** STX / SRX: serial numbers sent and received (≥ 0). */
    val stx: Int? = null,
    val srx: Int? = null,
    /** STX_STRING / SRX_STRING: the rest of the exchange, Cabrillo style, when no field of its own holds it. */
    val stxString: String = "",
    val srxString: String = "",
    /** OPERATOR and STATION_CALLSIGN of this contact, when they differ from the station's (a /P activation, a club call). */
    val operateur: String = "",
    val stationCallsign: String = "",
    /** MY_SIG / MY_SIG_INFO, SIG / SIG_INFO: a special activity ("POTA", "WWFF"…) and its reference. */
    val mySig: String = "",
    val mySigInfo: String = "",
    val sig: String = "",
    val sigInfo: String = "",
    /** POTA references, ours and theirs: "FR-0012" or a comma-separated list ("K-0817,K-4566@US-WY"). */
    val myPotaRef: String = "",
    val potaRef: String = "",
    /** WWFF references ("FFF-1234"). */
    val myWwffRef: String = "",
    val wwffRef: String = "",
    /** SOTA references ("F/AB-123"). */
    val mySotaRef: String = "",
    val sotaRef: String = "",
    /** IOTA designators ("EU-064"). */
    val myIota: String = "",
    val iota: String = "",
    /** CQZ / ITUZ of the other station when known better than its prefix tells (1–40, 1–90). */
    val cqz: Int? = null,
    val ituz: Int? = null,
    /** Contest exchanges: PRECEDENCE, CHECK (Sweepstakes), CLASS (Field Day), ARRL_SECT, STATE, CNTY; MY_STATE ours. */
    val precedence: String = "",
    val check: String = "",
    val classe: String = "",
    val arrlSect: String = "",
    val state: String = "",
    val cnty: String = "",
    val myState: String = "",
    // ---- The logbook of listening (TellusMe, 2026-11-08), all optional ----
    // An older qso_log.json reads as it is (none of them set); SatMe-PC ignores
    // them until it shows them. Written to disk only when set.
    /**
     * A station **heard**, not a contact made (ADIF `SWL=Y`): listening, no
     * report sent. **Never uploaded to an online log nor to the site** —
     * [Adif.enregistrement], the one-record builder of every upload, gives nothing for it.
     */
    val swl: Boolean = false,
    /** When the contact ended (QSO_DATE_OFF / TIME_OFF), or 0: unknown, the same as [timeMs]. */
    val finMs: Long = 0L,
    /** The transmit power in watts (TX_PWR), or 0: unknown. */
    val puissanceW: Double = 0.0,
    /** PROP_MODE of a contact that is not a satellite one: "EME" for a moonbounce contact, "" when none. */
    val propMode: String = "",
    /**
     * Where the contact was taken from: "skimmer", "texte-cw", "ft8", "ft4", "cluster", "aprs", "phonie",
     * "main" (typed)… (APP_TELLUSME_ORIGINE). Empty: unknown (written before 2026-11-08).
     */
    val origine: String = "",
    /** The recording it belongs to: the file's name, and « @seconds » into it when known (APP_TELLUSME_ENREG). */
    val enreg: String = "",
)

/** Persists quick log entries to disk (`qso_log.json`: the phone's files, the PC's folder). */
class LogStore(private val file: java.io.File) {

    fun load(): List<LogEntry> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                LogEntry(
                    timeMs = o.getLong("t"),
                    satName = o.optString("s"),
                    catnum = o.optInt("c"),
                    azimuthDeg = o.optDouble("az"),
                    elevationDeg = o.optDouble("el"),
                    myLocator = o.optString("ml"),
                    myGrids = o.optString("mg"),
                    callsign = o.optString("cs"),
                    theirLocator = o.optString("tl"),
                    note = o.optString("n"),
                    mode = o.optString("md"),
                    rstSent = o.optString("rs"),
                    rstRcvd = o.optString("rr"),
                    downlinkMhz = o.optDouble("dl", 0.0),
                    uplinkMhz = o.optDouble("ul", 0.0),
                    envoyeMs = o.optLong("ev", 0L),
                    locatorOrigine = o.optString("lo"),
                    nom = o.optString("nm"),
                    qth = o.optString("qt"),
                    courriel = o.optString("em"),
                    retenu = o.optBoolean("rt", false),
                    envoiAdif = o.optString("es"),
                    swl = o.optBoolean("sw", false),
                    finMs = o.optLong("fin", 0L),
                    puissanceW = o.optDouble("pw", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                    propMode = o.optString("pm"),
                    origine = o.optString("or"),
                    enreg = o.optString("en"),
                ).let { e -> o.optJSONObject("x")?.let { ChampsAdif.deJson(e, it) } ?: e }
            }
        }.getOrDefault(emptyList())
    }

    fun save(entries: List<LogEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(JSONObject().apply {
                put("t", e.timeMs); put("s", e.satName); put("c", e.catnum)
                put("az", e.azimuthDeg); put("el", e.elevationDeg); put("n", e.note)
                put("ml", e.myLocator); put("cs", e.callsign); put("tl", e.theirLocator)
                put("mg", e.myGrids)
                put("md", e.mode); put("rs", e.rstSent); put("rr", e.rstRcvd)
                put("dl", e.downlinkMhz); put("ul", e.uplinkMhz)
                put("ev", e.envoyeMs)
                put("lo", e.locatorOrigine)
                put("nm", e.nom); put("qt", e.qth); put("em", e.courriel)
                if (e.retenu) put("rt", true)
                if (e.envoiAdif.isNotEmpty()) put("es", e.envoiAdif)
                // The listening logbook's keys, only when set: a file without them is the file of before.
                if (e.swl) put("sw", true)
                if (e.finMs > 0L) put("fin", e.finMs)
                if (e.puissanceW > 0.0) put("pw", e.puissanceW)
                if (e.propMode.isNotEmpty()) put("pm", e.propMode)
                if (e.origine.isNotEmpty()) put("or", e.origine)
                if (e.enreg.isNotEmpty()) put("en", e.enreg)
                // Contest and portable fields in one object, only when one is set:
                // an older version reads the file and ignores the key.
                ChampsAdif.json(e)?.let { put("x", it) }
            })
        }
        runCatching { file.writeText(arr.toString()) }
    }

    fun add(entry: LogEntry): List<LogEntry> {
        val list = load().toMutableList()
        list.add(0, entry)   // newest first
        save(list)
        return list
    }

    fun update(
        timeMs: Long, callsign: String, theirLocator: String, note: String,
        mode: String, rstSent: String, rstRcvd: String
    ): List<LogEntry> {
        val list = load().map {
            if (it.timeMs == timeMs) it.copy(
                callsign = callsign, theirLocator = theirLocator, note = note,
                mode = mode, rstSent = rstSent, rstRcvd = rstRcvd) else it
        }
        save(list)
        return list
    }

    /** A contact changed as [change] says (all its fields, name and town included). */
    fun update(timeMs: Long, change: (LogEntry) -> LogEntry): List<LogEntry> {
        val list = load().map { if (it.timeMs == timeMs) change(it) else it }
        save(list)
        return list
    }

    /**
     * Names a pending entry and takes it out of the queue. [origine] is written
     * only here: the only moment that information still exists.
     */
    /**
     * Changes a contact's satellite. The name is fixed at creation from the
     * selected satellite; when wrong (selection changed by mistake, contact
     * from a neighbouring pass) it skews the log, ADIF and worked squares.
     */
    fun changeSatellite(
        timeMs: Long, satName: String, catnum: Int,
        az: Double? = null, el: Double? = null, nouvelleHeure: Long? = null,
    ): List<LogEntry> {
        val list = load().map {
            if (it.timeMs == timeMs) it.copy(
                satName = satName, catnum = catnum,
                // Azimuth and elevation belong to satellite + time: recompute
                // them, or they mean nothing.
                azimuthDeg = az ?: it.azimuthDeg,
                elevationDeg = el ?: it.elevationDeg,
                timeMs = nouvelleHeure ?: it.timeMs)
            else it
        }
        save(list)
        return list
    }

    fun nomme(
        timeMs: Long, callsign: String, theirLocator: String, origine: String,
        rstSent: String = "", rstRcvd: String = "",
    ): List<LogEntry> {
        val list = load().map {
            if (it.timeMs == timeMs) it.copy(
                callsign = callsign, theirLocator = theirLocator,
                locatorOrigine = origine,
                // An empty field does not erase an existing report: naming and
                // reporting can come in either order.
                rstSent = rstSent.ifBlank { it.rstSent },
                rstRcvd = rstRcvd.ifBlank { it.rstRcvd }) else it
        }
        save(list)
        return list
    }

    /**
     * Changes an entry's time and recomputes its geometry. The time is the
     * entry's key, so the entry is rewritten; azimuth and elevation must
     * follow, or they describe another moment.
     */
    fun redate(ancienMs: Long, nouveauMs: Long, azDeg: Double, elDeg: Double): List<LogEntry> {
        val list = load().map {
            if (it.timeMs == ancienMs)
                it.copy(timeMs = nouveauMs, azimuthDeg = azDeg, elevationDeg = elDeg)
            else it
        }.sortedByDescending { it.timeMs }
        save(list)
        return list
    }

    fun delete(timeMs: Long): List<LogEntry> {
        val list = load().filterNot { it.timeMs == timeMs }
        save(list)
        return list
    }

    /** Several contacts at once (a selection), written once. */
    fun delete(times: Set<Long>): List<LogEntry> {
        val list = load().filterNot { it.timeMs in times }
        save(list)
        return list
    }

    /**
     * Marks a contact as uploaded. Written at once, not at the end of the
     * batch: an interruption keeps the work done instead of redoing it — and
     * creating duplicates in Wavelog, which does not deduplicate.
     */
    /** Holds a contact back from the automatic upload, or releases it. */
    fun retiens(timeMs: Long, retenu: Boolean): List<LogEntry> {
        val list = load().map { if (it.timeMs == timeMs) it.copy(retenu = retenu) else it }
        save(list)
        return list
    }

    fun marqueEnvoye(timeMs: Long, quandMs: Long, envoiAdif: String? = null): List<LogEntry> {
        val list = load().map { if (it.timeMs == timeMs) it.copy(envoyeMs = quandMs, envoiAdif = envoiAdif ?: it.envoiAdif) else it }
        save(list)
        return list
    }

    /** What the online log has of a contact now (after a correction there, or kept at the first edit). */
    fun fixeEnvoi(timeMs: Long, envoiAdif: String): List<LogEntry> {
        val list = load().map { if (it.timeMs == timeMs) it.copy(envoiAdif = envoiAdif) else it }
        save(list)
        return list
    }

    /**
     * ADIF of the whole log; [station] goes into STATION_CALLSIGN.
     *
     * **An entry without a callsign is not a contact.** The remote log rejects
     * or misfiles it, and LoTW can do nothing with it. The rule used to test the
     * "to be named" queue flag, which let anonymous compass marks through. The
     * callsign decides, and only it.
     */
    fun toAdif(station: String = "", nomsLotw: Boolean = true): String =
        Adif.export(load().filter { it.callsign.isNotBlank() }, station, nomsLotw = nomsLotw)

    companion object {

        /**
         * ADIF of a selection of entries (whole log or activation). Built by
         * [Adif], which has no Android dependency and is tested on the JVM.
         */
        fun toAdif(entries: List<LogEntry>, station: String = "", nomsLotw: Boolean = true): String =
            Adif.export(entries, station, nomsLotw = nomsLotw)
    }
}
