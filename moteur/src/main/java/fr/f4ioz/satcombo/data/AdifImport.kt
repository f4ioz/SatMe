/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.data

import fr.f4ioz.satcombo.domain.Indicatifs
import java.util.Calendar
import java.util.TimeZone

/**
 * Reads an ADIF file and keeps only what helps guessing.
 *
 * The "from Wavelog" half of the round trip, deliberately thin: **QSOs are
 * not imported**, only a prediction index — callsign, grid square, contact
 * count, last date. Full contacts would be a second source of truth to
 * reconcile; the reference log stays local.
 *
 * The parser is deliberately tolerant: third-party ADIF always has something
 * odd (wrong field length, chatty header, odd case). What cannot be read is
 * counted and skipped, never fatal.
 */
object AdifImport {

    /** What an import produced, and what it left out. */
    class Bilan(
        val contacts: List<Indicatifs.Contact>,
        val enregistrementsLus: Int,
        val sansIndicatif: Int,
        val sansDate: Int,
    ) {
        val retenus: Int get() = contacts.size

        /**
         * Number of **distinct callsigns**, not contacts: the only figure that
         * says what the keypad gained. 38 QSOs with one station add one entry.
         */
        val indicatifs: Int get() = contacts.distinctBy { it.indicatif }.size

        /** Dropped for lack of callsign or date: what was lost, and why. */
        val ecartes: Int get() = sansIndicatif + sansDate
    }

    /**
     * An ADIF field: `<TAG:length>value`, optional type ignored. The length is
     * authoritative, even when the value contains spaces or angle brackets.
     */
    private val CHAMP = Regex("<([A-Za-z0-9_]+):(\\d+)(?::[A-Za-z])?>", RegexOption.IGNORE_CASE)

    /** Splits a record into tag → value pairs. */
    fun champs(enregistrement: String): Map<String, String> {
        val out = HashMap<String, String>()
        var i = 0
        while (true) {
            val m = CHAMP.find(enregistrement, i) ?: break
            val nom = m.groupValues[1].uppercase()
            val longueur = m.groupValues[2].toIntOrNull() ?: 0
            val debut = m.range.last + 1
            // Length past the end of text: take what remains rather than throw.
            // A truncated callsign beats a lost import.
            // ADIF counts UTF-8 bytes (« São Paulo » is 10): the value ends after that many bytes; a writer that counted
            // characters instead is read too (the end that lands on the next tag wins, the bytes first).
            val parChars = (debut + longueur).coerceAtMost(enregistrement.length)
            var parOctets = debut; var o = 0
            while (parOctets < enregistrement.length && o < longueur) { o += enregistrement[parOctets].toString().toByteArray(Charsets.UTF_8).size; parOctets++ }
            fun bord(i: Int) = enregistrement.substring(i).trimStart().let { it.isEmpty() || it.startsWith("<") }
            val fin = if (parOctets != parChars && !bord(parOctets) && bord(parChars)) parChars else parOctets
            if (longueur > 0) out[nom] = enregistrement.substring(debut, fin)
            i = fin
        }
        return out
    }

    /**
     * ADIF date and time to an instant. `QSO_DATE` has eight digits, `TIME_ON`
     * six or four. Always UTC by definition: the phone's time zone would shift
     * the whole history by an hour or two.
     */
    fun instant(date: String, heure: String): Long? {
        val d = date.trim()
        if (d.length != 8 || !d.all { it.isDigit() }) return null
        val brut = heure.trim()
        if (brut.length != 4 && brut.length != 6) return null
        if (!brut.all { it.isDigit() }) return null
        val h = brut.padEnd(6, '0')
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        c.clear()
        c.set(
            d.substring(0, 4).toInt(),
            d.substring(4, 6).toInt() - 1,
            d.substring(6, 8).toInt(),
            h.substring(0, 2).toInt(),
            h.substring(2, 4).toInt(),
            h.substring(4, 6).toInt(),
        )
        return c.timeInMillis
    }

    /**
     * Reads a whole file.
     *
     * @param satellitesSeulement keep only `PROP_MODE=SAT` contacts. True by
     *   default: the index serves during a pass, and VHF contest stations would
     *   only push down the ones you will actually hear.
     */
    fun lit(
        texte: String,
        filtre: String = fr.f4ioz.satcombo.domain.FiltreMoisson.SAT,
    ): Bilan {
        // The header ends with <EOH> when present; without one, it is all body.
        val corps = texte.split(Regex("<EOH>", RegexOption.IGNORE_CASE)).let {
            if (it.size > 1) it.drop(1).joinToString("<EOH>") else it[0]
        }

        val out = ArrayList<Indicatifs.Contact>()
        var lus = 0
        var sansIndicatif = 0
        var sansDate = 0

        corps.split(Regex("<EOR>", RegexOption.IGNORE_CASE)).forEach { bloc ->
            if (!bloc.contains('<')) return@forEach
            val f = champs(bloc)
            if (f.isEmpty()) return@forEach
            lus++

            // The operator's filter. Wavelog can only filter the satellite band
            // on its side; everything else is filtered here.
            if (!fr.f4ioz.satcombo.domain.FiltreMoisson.retient(
                    filtre, f["PROP_MODE"].orEmpty(),
                    f["MODE"].orEmpty(), f["BAND"].orEmpty())
            ) return@forEach

            val call = f["CALL"].orEmpty().trim().uppercase()
            if (call.isEmpty()) { sansIndicatif++; return@forEach }

            val quand = instant(f["QSO_DATE"].orEmpty(), f["TIME_ON"].orEmpty())
            if (quand == null) { sansDate++; return@forEach }

            out.add(
                Indicatifs.Contact(
                    indicatif = call,
                    locator = f["GRIDSQUARE"].orEmpty().trim().uppercase(),
                    quandMs = quand,
                    satellite = f["SAT_NAME"].orEmpty().trim(),
                    // Nearly every contact in a real log carries a name: the most
                    // useful field after the grid square, read at a glance mid-pass.
                    nom = f["NAME"].orEmpty().trim(),
                )
            )
        }
        return Bilan(out, lus, sansIndicatif, sansDate)
    }

    /** A satellite contact of the online log, all it says (to rebuild its pass and log it here). */
    data class ContactEnLigne(
        val indicatif: String, val quandMs: Long, val satellite: String,
        val locator: String = "", val monLocator: String = "", val mode: String = "",
        val freqMhz: Double = 0.0, val freqRxMhz: Double = 0.0,
        val rstEnvoye: String = "", val rstRecu: String = "", val nom: String = "", val qth: String = "",
        /** The station's grid line ("JN06,JN16"): MY_VUCC_GRIDS, or a list found in MY_GRIDSQUARE. */
        val monGrilles: String = "",
        /** Its contest and portable fields ([ChampsAdif] tags → value), those present. */
        val champs: Map<String, String> = emptyMap(),
    ) {
        /** [e] (the contact built from this one) with its contest and portable fields. */
        fun complete(e: LogEntry): LogEntry = if (champs.isEmpty()) e else ChampsAdif.avec(e, champs)
    }

    /**
     * A contact without its own square takes its station location's [carre].
     * That square may be a grid line ("JN06,JN16": Wavelog lets a location
     * span several squares): it then fills the grid-line field, not the
     * locator — eleven contacts once came in with "JN06,JN16" as locator and
     * went back out as an invalid MY_GRIDSQUARE.
     */
    fun avecLieu(q: ContactEnLigne, carre: String): ContactEnLigne {
        if (q.monLocator.isNotBlank()) return q
        val c = carre.trim().uppercase()
        if (!Adif.estUneGrille(c)) return q.copy(monLocator = c)
        val g = Adif.grilles(c)
        return q.copy(monGrilles = q.monGrilles.ifBlank { if (g.size >= 2) g.joinToString(",") else "" },
            monLocator = if (g.size == 1) g[0] else "")
    }

    /** Every satellite contact (PROP_MODE=SAT, or a SAT_NAME) of an ADIF, in full. */
    fun contactsEnLigne(texte: String): List<ContactEnLigne> {
        val corps = texte.split(Regex("<EOH>", RegexOption.IGNORE_CASE), 2).let { if (it.size == 2) it[1] else texte }
        val out = ArrayList<ContactEnLigne>()
        corps.split(Regex("<EOR>", RegexOption.IGNORE_CASE)).forEach { bloc ->
            if (!bloc.contains('<')) return@forEach
            val f = champs(bloc)
            val sat = f["SAT_NAME"].orEmpty().trim()
            if (sat.isEmpty() && !f["PROP_MODE"].orEmpty().equals("SAT", true)) return@forEach
            val call = f["CALL"].orEmpty().trim().uppercase()
            val quand = instant(f["QSO_DATE"].orEmpty(), f["TIME_ON"].orEmpty()) ?: return@forEach
            if (call.isEmpty() || sat.isEmpty()) return@forEach
            // **A grid line in a GRIDSQUARE field** ("JN06,JN16", seen in real
            // logs) is not a locator: it goes to the grid-line field, never to
            // the square — it would come back out as an invalid MY_GRIDSQUARE.
            // The other station's line stays a list in its locator field, which
            // the export turns back into VUCC_GRIDS.
            val monCarre = f["MY_GRIDSQUARE"].orEmpty().trim().uppercase()
            val monGrilles = Adif.grilles(f["MY_VUCC_GRIDS"].orEmpty())
                .ifEmpty { if (Adif.estUneGrille(monCarre)) Adif.grilles(monCarre) else emptyList() }
            val sonCarre = f["GRIDSQUARE"].orEmpty().trim().uppercase()
            val saGrille = Adif.grilles(f["VUCC_GRIDS"].orEmpty())
                .ifEmpty { if (Adif.estUneGrille(sonCarre)) Adif.grilles(sonCarre) else emptyList() }
            out += ContactEnLigne(call, quand, sat,
                locator = if (saGrille.size >= 2) saGrille.joinToString(",") else if (Adif.estUneGrille(sonCarre)) "" else sonCarre,
                monLocator = if (Adif.estUneGrille(monCarre)) "" else monCarre,
                monGrilles = if (monGrilles.size >= 2) monGrilles.joinToString(",") else "",
                mode = f["SUBMODE"].orEmpty().ifBlank { f["MODE"].orEmpty() }.trim().uppercase(),
                freqMhz = f["FREQ"]?.trim()?.toDoubleOrNull() ?: 0.0,
                freqRxMhz = f["FREQ_RX"]?.trim()?.toDoubleOrNull() ?: 0.0,
                rstEnvoye = f["RST_SENT"].orEmpty().trim(), rstRecu = f["RST_RCVD"].orEmpty().trim(),
                nom = f["NAME"].orEmpty().trim(), qth = f["QTH"].orEmpty().trim(),
                champs = ChampsAdif.deAdif(f))
        }
        return out.sortedBy { it.quandMs }
    }
    /** Every contact of an ADIF, terrestrial or satellite, in full ([entrees]), and what was left out. */
    class Contacts(val entrees: List<LogEntry>, val lus: Int, val sansIndicatif: Int, val sansDate: Int)

    /**
     * Every record of [texte] as a [LogEntry] — the logbook's own import, shared by SatMe-PC and TellusMe (one
     * format, the same fields both ways: what [Adif.export] writes comes back the same). A record without a callsign
     * or a readable date is counted and skipped, never fatal. Nothing is merged here: the caller decides (FusionCarnet).
     */
    fun entrees(texte: String): Contacts {
        val corps = texte.split(Regex("<EOH>", RegexOption.IGNORE_CASE), 2).let { if (it.size == 2) it[1] else texte }
        val out = ArrayList<LogEntry>()
        var lus = 0; var sansIndicatif = 0; var sansDate = 0
        corps.split(Regex("<EOR>", RegexOption.IGNORE_CASE)).forEach { bloc ->
            if (!bloc.contains('<')) return@forEach
            val f = champs(bloc)
            if (f.isEmpty()) return@forEach
            lus++
            val call = f["CALL"].orEmpty().trim().uppercase()
            if (call.isEmpty()) { sansIndicatif++; return@forEach }
            val quand = instant(f["QSO_DATE"].orEmpty(), f["TIME_ON"].orEmpty())
            if (quand == null) { sansDate++; return@forEach }
            val fin = instant(f["QSO_DATE_OFF"].orEmpty().ifBlank { f["QSO_DATE"].orEmpty() }, f["TIME_OFF"].orEmpty())?.takeIf { it > quand } ?: 0L
            fun mhz(k: String) = f[k]?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.0
            // FREQ is what the station transmits on, FREQ_RX what it listens on; a terrestrial contact has one of them.
            val tx = mhz("FREQ"); val rx = mhz("FREQ_RX").takeIf { it > 0.0 } ?: tx
            // The finer name: FT4 (MFSK/FT4), USB or LSB (SSB/USB) — read back by Adif.modeOf to the same pair.
            val mode = f["SUBMODE"].orEmpty().trim().ifBlank { f["MODE"].orEmpty().trim() }.uppercase()
            val sonCarre = f["GRIDSQUARE"].orEmpty().trim().uppercase()
            val saGrille = Adif.grilles(f["VUCC_GRIDS"].orEmpty())
            val monCarre = f["MY_GRIDSQUARE"].orEmpty().trim().uppercase()
            val monGrilles = Adif.grilles(f["MY_VUCC_GRIDS"].orEmpty())
            val e = LogEntry(timeMs = quand, satName = f["SAT_NAME"].orEmpty().trim(), catnum = 0, azimuthDeg = 0.0,
                elevationDeg = f["ANT_EL"]?.trim()?.toDoubleOrNull() ?: -1.0,
                myLocator = if (Adif.estUneGrille(monCarre)) "" else monCarre,
                myGrids = if (monGrilles.size >= 2) monGrilles.joinToString(",") else "",
                callsign = call,
                theirLocator = if (saGrille.size >= 2) saGrille.joinToString(",") else if (Adif.estUneGrille(sonCarre)) "" else sonCarre,
                note = f["COMMENT"].orEmpty().trim().ifBlank { f["NOTES"].orEmpty().trim() },
                nom = f["NAME"].orEmpty().trim(), qth = f["QTH"].orEmpty().trim(), courriel = f["EMAIL"].orEmpty().trim(),
                mode = mode, rstSent = f["RST_SENT"].orEmpty().trim(), rstRcvd = f["RST_RCVD"].orEmpty().trim(),
                downlinkMhz = rx, uplinkMhz = tx.takeIf { it > 0.0 } ?: rx,
                swl = f["SWL"].orEmpty().trim().equals("Y", true), finMs = fin,
                propMode = f["PROP_MODE"].orEmpty().trim().uppercase().takeUnless { it == "SAT" }.orEmpty(),
                puissanceW = f["TX_PWR"]?.trim()?.replace(',', '.')?.removeSuffix("W")?.removeSuffix("w")?.trim()?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.0,
                origine = f[Adif.TAG_ORIGINE].orEmpty().trim(), enreg = f[Adif.TAG_ENREG].orEmpty().trim())
            out += ChampsAdif.deAdif(f).let { if (it.isEmpty()) e else ChampsAdif.avec(e, it) }
        }
        return Contacts(out, lus, sansIndicatif, sansDate)
    }
}
